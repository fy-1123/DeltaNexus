package com.deltanexus.system.config.schema;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 服务端 schema 与配置文件的桥（0.6.0Beta B7）。
 *
 * <p>负责三件事：</p>
 * <ol>
 *   <li><b>取快照</b>：{@link #snapshot(String, String)} 按页面 id + 可选文件 id 读出现有 JSON；</li>
 *   <li><b>写回</b>：{@link #applyEdits(String, String, List)} 把客户端发来的一批 {@code (path, value)} 写进 JSON，
 *       跑模块自己的往返校验，通过才落盘；</li>
 *   <li><b>重载</b>：{@link #reloadFor(String)} 落盘后调对应配置类的 {@code reload()}。</li>
 * </ol>
 *
 * <p><b>为什么校验靠「往返」而不是自己逐字段查</b>：配置语义分散在十几个模块里（比如战局的
 * {@code spawn_strategy} 只认三个值、弹甲矩阵的等级必须能在 tiers 里找到），把这些规则搬进 schema
 * 等于把每个模块重写一遍，而且以后改一处规则要改两处。这里改成：写盘<b>前</b>拿新 JSON 喂给模块自己的
 * {@code fromJson}，解析不出或往返丢字段就拒绝。代价是校验粒度粗一点（只报「解析失败」），
 * 但保证「游戏内改出来的文件」与「手改的文件」走完全相同的合法性判定。</p>
 *
 * <p><b>文件白名单</b>：所有路径都从 {@link ConfigPaths} 拼出来，客户端只能改 schema 里声明过的页面；
 * 文件 id 额外做字符过滤（只允许字母数字下划线连字符），防目录穿越。</p>
 */
public final class CfgSchemaProvider {

    /** 多文件页面（如战局、爆破）允许的文件 id 长度上限。 */
    private static final int MAX_FILE_ID = 64;
    /** 字典键名长度上限。 */
    private static final int MAX_MAP_KEY = 128;

    private CfgSchemaProvider() {
    }

    // ================================================================ 快照

    /**
     * 取一份配置的当前内容。
     *
     * @param pageId 页面 id（见 {@link CfgSchemas#pageIds()}）
     * @param fileId 多文件页面的文件 id（如战局 id）；单文件页面传空串
     * @return 当前 JSON；文件不存在时返回该模块的默认 JSON（保证界面不会一片空白）
     */
    public static JsonObject snapshot(String pageId, String fileId) {
        CfgSchema schema = CfgSchemas.byPage(pageId);
        if (schema == null || !schema.hasFile()) {
            return new JsonObject();
        }
        Path path = resolve(schema, fileId);
        if (path == null) {
            return new JsonObject();
        }
        JsonObject existing = JsonConfigWriter.readJson(path);
        if (existing != null) {
            return existing;
        }
        // 文件不存在：回落到默认（写盘仍要玩家点保存，不偷偷生成）
        JsonObject defaults = defaultFor(pageId);
        return defaults == null ? new JsonObject() : defaults;
    }

    /**
     * 列出多文件页面下所有可选文件 id（不含扩展名）。
     *
     * @param pageId 页面 id
     * @return 排序后的文件 id 列表；单文件页面返回只含一个空串的列表
     */
    public static List<String> listFileIds(String pageId) {
        CfgSchema schema = CfgSchemas.byPage(pageId);
        if (schema == null || !schema.hasFile()) {
            return List.of("");
        }
        if (!schema.file().endsWith("/")) {
            return List.of("");
        }
        Path dir = resolveDir(schema);
        if (dir == null || !Files.isDirectory(dir)) {
            return List.of("");
        }
        List<String> out = new ArrayList<>();
        try (var stream = Files.list(dir)) {
            stream.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
                    .map(p -> p.getFileName().toString())
                    .map(name -> name.substring(0, name.length() - ".json".length()))
                    .sorted()
                    .forEach(out::add);
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 列出配置目录失败：{}", dir, e);
        }
        return out.isEmpty() ? List.of("") : List.copyOf(out);
    }

    // ================================================================ 写回

    /**
     * 一批编辑的结果。
     *
     * @param ok     是否成功落盘
     * @param errors 失败原因（玩家可读）；成功时为空表
     * @param json   落盘后的最新内容（成功与否都返回，方便客户端立刻刷新界面）
     */
    public record Result(boolean ok, List<String> errors, JsonObject json) {
        static Result fail(String message, JsonObject json) {
            return new Result(false, List.of(message), json == null ? new JsonObject() : json);
        }

        static Result ok(JsonObject json) {
            return new Result(true, List.of(), json == null ? new JsonObject() : json);
        }
    }

    /** 单条编辑：路径 + 客户端发来的原始字符串。 */
    public record Edit(String path, String value) {
    }

    /**
     * 把一批编辑写进配置文件。
     *
     * <p>流程：读现有 → 逐条按 schema 里的字段类型转值并夹范围 → 模块往返校验 → 通过才写盘 → 重载。</p>
     *
     * @param pageId 页面 id
     * @param fileId 文件 id（单文件页面传空串）
     * @param edits  编辑列表
     * @return 结果（含落盘后的最新内容）
     */
    public static Result applyEdits(String pageId, String fileId, List<Edit> edits) {
        CfgSchema schema = CfgSchemas.byPage(pageId);
        if (schema == null) {
            return Result.fail("未知配置页: " + pageId, null);
        }
        if (schema.readonly()) {
            return Result.fail("该配置页为只读", null);
        }
        if (!schema.hasFile()) {
            return Result.fail("该配置页不支持直接写文件", null);
        }
        Path path = resolve(schema, fileId);
        if (path == null) {
            return Result.fail("配置文件路径不合法", null);
        }
        JsonObject json = JsonConfigWriter.readJson(path);
        if (json == null) {
            json = defaultFor(pageId);
        }
        if (json == null) {
            json = new JsonObject();
        }

        // 逐条写入。路径先按 schema 里的字段定义找类型，找不到就按字符串写。
        for (Edit edit : edits) {
            if (edit == null || edit.path() == null || edit.path().isBlank()) {
                continue;
            }
            CfgField field = findField(schema.fields(), edit.path());
            if (field == null) {
                // schema 里没有这个路径：拒绝，避免客户端被篡改后往文件里乱写
                return Result.fail("未知配置项: " + edit.path(), json);
            }
            JsonElement value = CfgJsonPath.valueOf(field.type(), edit.value());
            if (value == null) {
                return Result.fail("配置项 " + edit.path() + " 的值不合法: " + edit.value(), json);
            }
            CfgJsonPath.set(json, edit.path(), CfgJsonPath.clamp(field, value));
        }

        // 模块往返校验：解析不出就说明这份文件已经坏了，不能落盘
        String problem = roundTripProblem(pageId, json);
        if (problem != null) {
            return Result.fail(problem, json);
        }

        JsonConfigWriter.writeJsonNow(path, json);
        reloadFor(pageId);
        return Result.ok(JsonConfigWriter.readJson(path));
    }

    /**
     * 数组增删。
     *
     * @param pageId   页面 id
     * @param fileId   文件 id
     * @param arrayPath 数组路径（schema 里必须有一个 LIST 字段对应它）
     * @param index    删除的下标；{@code -1} 表示追加
     * @return 结果
     */
    public static Result mutateArray(String pageId, String fileId, String arrayPath, int index) {
        CfgSchema schema = CfgSchemas.byPage(pageId);
        if (schema == null || !schema.hasFile()) {
            return Result.fail("未知配置页: " + pageId, null);
        }
        Path path = resolve(schema, fileId);
        if (path == null) {
            return Result.fail("配置文件路径不合法", null);
        }
        CfgField field = findField(schema.fields(), arrayPath);
        if (field == null || field.type() != CfgFieldType.LIST) {
            return Result.fail("不是可增删的数组: " + arrayPath, null);
        }
        JsonObject json = JsonConfigWriter.readJson(path);
        if (json == null) {
            json = defaultFor(pageId);
        }
        if (json == null) {
            json = new JsonObject();
        }
        boolean elementIsObject = field.element() != null && field.element().type() == CfgFieldType.OBJECT;
        boolean changed = index < 0
                ? CfgJsonPath.appendElement(json, arrayPath, elementIsObject) >= 0
                : CfgJsonPath.removeElement(json, arrayPath, index);
        if (!changed) {
            return Result.fail("数组操作失败: " + arrayPath, json);
        }
        String problem = roundTripProblem(pageId, json);
        if (problem != null) {
            return Result.fail(problem, json);
        }
        JsonConfigWriter.writeJsonNow(path, json);
        reloadFor(pageId);
        return Result.ok(JsonConfigWriter.readJson(path));
    }

    /**
     * 字典（{@code MAP}）增删一个键（0.6.0Beta B7）。
     *
     * <p>语义与 {@link #mutateArray} 对齐，只是「下标」换成「键」：</p>
     * <ul>
     *   <li>键已存在 → 删除；</li>
     *   <li>键不存在 → 新增，初始值取 schema 里 {@code value} 子字段的默认值（空对象 / 0 / "" / false）。</li>
     * </ul>
     *
     * <p><b>为什么不提供「改名」</b>：改名 = 删旧键 + 加新键，两步之间崩溃会丢数据。界面上的做法是
     * 「删掉再新增一个」，用户能看见结果，失败也不会留下半个状态。</p>
     */
    public static Result mutateMapKey(String pageId, String fileId, String mapPath, String key) {
        CfgSchema schema = CfgSchemas.byPage(pageId);
        if (schema == null || !schema.hasFile()) {
            return Result.fail("未知配置页: " + pageId, null);
        }
        Path path = resolve(schema, fileId);
        if (path == null) {
            return Result.fail("配置文件路径不合法", null);
        }
        CfgField field = findField(schema.fields(), mapPath);
        if (field == null || field.type() != CfgFieldType.MAP) {
            return Result.fail("不是可增删的字典: " + mapPath, null);
        }
        String cleanKey = key == null ? "" : key.trim();
        if (cleanKey.isEmpty() || cleanKey.length() > MAX_MAP_KEY) {
            return Result.fail("键名不合法（1–" + MAX_MAP_KEY + " 字符）: " + key, null);
        }
        JsonObject json = JsonConfigWriter.readJson(path);
        if (json == null) {
            json = defaultFor(pageId);
        }
        if (json == null) {
            json = new JsonObject();
        }
        boolean changed = CfgJsonPath.mapKeys(json, mapPath).contains(cleanKey)
                ? CfgJsonPath.removeMapKey(json, mapPath, cleanKey)
                : CfgJsonPath.putMapKey(json, mapPath, cleanKey, defaultValueOf(field));
        if (!changed) {
            return Result.fail("字典操作失败: " + mapPath + "[" + cleanKey + "]", json);
        }
        String problem = roundTripProblem(pageId, json);
        if (problem != null) {
            return Result.fail(problem, json);
        }
        JsonConfigWriter.writeJsonNow(path, json);
        reloadFor(pageId);
        return Result.ok(JsonConfigWriter.readJson(path));
    }

    /**
     * 按 schema 里的元素类型造一个「空」初始值（新增数组项 / 字典项时用）。
     *
     * <p>对象给空对象而不是 null：{@code CfgJsonPath.set} 遇到中途缺失的对象会自动建，
     * 但 null 元素会让界面在渲染这一项时拿到 null 值，白白多一条空分支。</p>
     */
    private static com.google.gson.JsonElement defaultValueOf(CfgField container) {
        CfgField element = container.element();
        if (element == null) {
            return new JsonObject();
        }
        return switch (element.type()) {
            case BOOL -> new com.google.gson.JsonPrimitive(false);
            case INT -> new com.google.gson.JsonPrimitive(0);
            case DOUBLE -> new com.google.gson.JsonPrimitive(0.0D);
            case STRING, ENUM -> new com.google.gson.JsonPrimitive("");
            case OBJECT -> {
                // 对象元素：把子字段按各自默认值填好，界面一打开就是可编辑状态
                JsonObject obj = new JsonObject();
                for (CfgField child : element.children()) {
                    if (child.path() != null && !child.path().isBlank()) {
                        obj.add(child.key(), defaultValueOf(child));
                    }
                }
                yield obj;
            }
            case LIST -> new com.google.gson.JsonArray();
            case MAP -> new JsonObject();
        };
    }

    // ================================================================ 内部
    /**
     * 按 schema 拼出真实文件路径。
     *
     * @return 路径；不合法返回 {@code null}
     */
    private static Path resolve(CfgSchema schema, String fileId) {
        Path base = resolveDir(schema);
        if (base == null) {
            return null;
        }
        String file = schema.file();
        if (file.endsWith("/")) {
            String id = sanitize(fileId);
            if (id.isEmpty()) {
                return null;
            }
            return base.resolve(id + ".json");
        }
        return base.resolve(file);
    }

    /** schema 的模块目录。 */
    private static Path resolveDir(CfgSchema schema) {
        ConfigPaths.Module module = moduleOf(schema.module());
        if (module == null) {
            return null;
        }
        return ConfigPaths.standard().dir(module);
    }

    /** 模块名 → 枚举；未知返回 {@code null}。 */
    private static ConfigPaths.Module moduleOf(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return ConfigPaths.Module.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /** 文件 id 只允许字母数字下划线连字符（防目录穿越）。 */
    private static String sanitize(String fileId) {
        if (fileId == null) {
            return "";
        }
        String trimmed = fileId.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_FILE_ID) {
            return "";
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '-';
            if (!ok) {
                return "";
            }
        }
        return trimmed;
    }

    /** 在字段树里按路径找字段（路径要完全相等）。 */
    private static CfgField findField(List<CfgField> fields, String path) {
        for (CfgField field : fields) {
            if (path.equals(field.path())) {
                return field;
            }
            CfgField nested = findField(field.children(), path);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    /**
     * 模块自己的往返校验。
     *
     * @return {@code null} = 通过；否则是玩家可读的错误说明
     */
    private static String roundTripProblem(String pageId, JsonObject json) {
        try {
            switch (pageId) {
                case "worldrules": {
                    // 17 位必须都读得出来；缺键会回落 true，不算错。
                    // WorldRuleConfig 没有静态 fromJson（它自己管单例 + 缓存），
                    // 所以这里只做结构校验：default 必须是对象、每个已知位必须是布尔。
                    JsonElement defaults = json.get("default");
                    if (defaults != null && !defaults.isJsonObject()) {
                        return "world_rules.json 的 default 必须是对象";
                    }
                    if (defaults != null) {
                        JsonObject obj = defaults.getAsJsonObject();
                        for (com.deltanexus.system.match.worldrule.WorldFeature feature
                                : com.deltanexus.system.match.worldrule.WorldFeature.values()) {
                            JsonElement bit = obj.get(feature.id());
                            if (bit != null && (!bit.isJsonPrimitive()
                                    || !bit.getAsJsonPrimitive().isBoolean())) {
                                return "世界规则 " + feature.id() + " 必须是 true 或 false";
                            }
                        }
                    }
                    return null;
                }
                case "dfs": {
                    com.deltanexus.system.compat.dfs.DfsWorkbenchConfig.Rules rules =
                            com.deltanexus.system.compat.dfs.DfsWorkbenchConfig.fromJson(json);
                    return rules == null ? "DFS 配置解析失败" : null;
                }
                case "matchglobal": {
                    return com.deltanexus.system.match.core.MatchGlobalConfig.fromJson(json, null) == null
                            ? "战局全局配置解析失败" : null;
                }
                case "value": {
                    return com.deltanexus.system.value.ItemValueConfig.fromJson(json) == null
                            ? "物品价值配置解析失败" : null;
                }
                case "puzzle": {
                    return com.deltanexus.system.container.PuzzleContainerConfig.fromJson(json, null) == null
                            ? "解谜容器配置解析失败" : null;
                }
                case "raid": {
                    // 战局解析需要一个 id；文件里没有 id 时用占位，只校验结构
                    String id = json.has("id") && json.get("id").isJsonPrimitive()
                            ? json.get("id").getAsString() : "probe";
                    return com.deltanexus.system.match.raid.RaidDefinition.fromJson(json, id) == null
                            ? "战局配置解析失败" : null;
                }
                case "bomb": {
                    String id = json.has("id") && json.get("id").isJsonPrimitive()
                            ? json.get("id").getAsString() : "probe";
                    return com.deltanexus.system.match.bomb.BombDefinition.fromJson(json, id) == null
                            ? "爆破配置解析失败" : null;
                }
                case "trade": {
                    // TradeConfig.reload() 只打 WARN、不返回错误，所以这里自己校验：
                    // 两类数组必须存在且元素是对象，商品必须带非空 id——无 id 的商品会被静默丢弃，
                    // 玩家会以为「保存成功了但东西没了」。
                    return tradeStructureProblem(json);
                }
                default:
                    // 其余页面没有专门的 fromJson，靠 JSON 合法性兜底（能读出 JsonObject 就算合法）
                    return null;
            }
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 配置往返校验失败：{}", pageId, e);
            return "配置解析失败：" + e.getClass().getSimpleName();
        }
    }

    /**
     * 交易行配置的结构校验。
     *
     * <p>{@code TradeConfig.reload()} 遇到坏条目只打 WARN 并跳过，不会报错——玩家在通用配置页
     * 保存后如果商品被静默丢掉，会以为是自己填错了。所以这里提前把「会被丢掉的条目」判出来。</p>
     */
    private static String tradeStructureProblem(JsonObject json) {
        for (String key : new String[] {"categories", "goods"}) {
            JsonElement element = json.get(key);
            if (element == null || element.isJsonNull()) {
                // 缺省 = 空目录，合法
                continue;
            }
            if (!element.isJsonArray()) {
                return key + " 必须是数组";
            }
            int index = 0;
            for (JsonElement item : element.getAsJsonArray()) {
                if (!item.isJsonObject()) {
                    return key + "[" + index + "] 必须是对象";
                }
                JsonObject obj = item.getAsJsonObject();
                JsonElement id = obj.get("id");
                if (id == null || !id.isJsonPrimitive() || id.getAsString().isBlank()) {
                    return key + "[" + index + "] 缺少 id";
                }
                index++;
            }
        }
        return null;
    }

    /** 页面 id → 该模块的默认 JSON（文件不存在时用）。 */
    private static JsonObject defaultFor(String pageId) {
        try {
            switch (pageId) {
                case "extract":
                    return com.deltanexus.system.extract.ExtractConfig.defaultJson();
                case "loot":
                    return com.deltanexus.system.loot.LootConfig.defaultJson();
                case "ballistic":
                    return com.deltanexus.system.bullet.BulletConfig.defaultJson();
                case "magazines":
                    return com.deltanexus.system.bullet.MagazineConfig.defaultJson();
                case "puzzle":
                    return com.deltanexus.system.container.PuzzleContainerConfig.defaultJson();
                case "value":
                    return com.deltanexus.system.value.ItemValueConfig.defaultJson();
                case "matchglobal":
                    return com.deltanexus.system.match.core.MatchGlobalConfig.defaults().toJson();
                case "worldrules":
                    return com.deltanexus.system.match.worldrule.WorldRuleConfig.get().toJson();
                case "dfs":
                    return com.deltanexus.system.compat.dfs.DfsWorkbenchConfig.toJson(
                            com.deltanexus.system.compat.dfs.DfsWorkbenchConfig.Rules.DEFAULT);
                default:
                    return new JsonObject();
            }
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 取默认配置失败：{}", pageId, e);
            return new JsonObject();
        }
    }

    /** 落盘后重载对应模块（与 Web 编辑器的 {@code configReloadModule} 同一套）。 */
    private static void reloadFor(String pageId) {
        try {
            switch (pageId) {
                case "raid":
                    com.deltanexus.system.match.core.MatchRegistry.reload();
                    break;
                case "bomb":
                    com.deltanexus.system.match.bomb.BombCatalog.reload();
                    break;
                case "matchglobal":
                    com.deltanexus.system.match.core.MatchGlobalConfig.reload();
                    break;
                case "extract":
                    com.deltanexus.system.extract.ExtractConfig.reload();
                    break;
                case "loot":
                    com.deltanexus.system.loot.LootConfig.reload();
                    break;
                case "worldrules":
                    com.deltanexus.system.match.worldrule.WorldRuleConfig.get().reload();
                    com.deltanexus.system.match.worldrule.WorldRuleService.reload();
                    break;
                case "value":
                    com.deltanexus.system.value.ItemValueConfig.reload();
                    break;
                case "ballistic":
                    com.deltanexus.system.ballistic.BallisticConfig.reload();
                    com.deltanexus.system.bullet.BulletConfig.reload();
                    break;
                case "magazines":
                    com.deltanexus.system.bullet.MagazineConfig.reload();
                    break;
                case "puzzle":
                    com.deltanexus.system.container.PuzzleContainerConfig.reload();
                    break;
                case "dfs":
                    com.deltanexus.system.compat.dfs.DfsWorkbenchConfig.reload();
                    break;
                case "trade":
                    // TradeConfig 是单例实例方法（不是静态 reload），改完必须走它重读文件
                    com.deltanexus.system.trade.TradeConfig.get().reload();
                    break;
                default:
                    // 其余页面没有独立 reload（静态配置或懒加载），不需要处理
                    break;
            }
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 配置重载失败：{}", pageId, e);
        }
    }
}
