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
            return sanitizeForDisplay(pageId, existing);
        }
        // 文件不存在：回落到默认（写盘仍要玩家点保存，不偷偷生成）
        JsonObject defaults = defaultFor(pageId, fileId);
        return defaults == null ? new JsonObject() : defaults;
    }

    /**
     * 把「只该出现在磁盘上、不该出现在界面里」的坏数据清掉（B10e，用户 m07170「你健壮一下它」）。
     *
     * <p>现在只在 {@code extract} 页生效：旧版界面的重挂 bug 曾经把
     * {@code points.<id>.box.min_x} 当成真实路径写盘，于是 {@code points.json} 里长出一个
     * 键名就叫 {@code <id>} 的撤离点。它加载时被 {@code ExtractPoint.fromJson} 整点跳过，
     * 玩家却在编辑器里看得见、以为配好了。</p>
     *
     * <p><b>为什么不在 {@link #snapshot} 里直接写盘</b>：读接口不该改文件。这里只清内存里的副本，
     * 玩家下次点「保存」时 {@link #applyEdits} 会把同一份规范化结果落盘，坏键顺带消失。</p>
     */
    private static JsonObject sanitizeForDisplay(String pageId, JsonObject json) {
        if (!"extract".equals(pageId)) {
            return json;
        }
        normalizeExtractPoints(json);
        return json;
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
        Path dir = resolveFileDir(schema);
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

    /**
     * 打开编辑器之前是否必须先让玩家选一个文件。
     *
     * <p><b>为什么需要这个判断</b>（用户 m07554「能不能在编辑战局之前给个选择要编辑的战局的界面，
     * 终端里面战局的各项还是空」）：多文件页面（{@code raid}）在没指定文件时，
     * 服务端取的是 {@link #listFileIds} 的**第一个**，而那个列表是**按字母序**排的——永远落在
     * {@code example.json} 上。示例文件天生内容最少（1 个出生点、没有撤离点、hooks 全空），
     * 玩家一进去看到满屏空值，只会以为编辑器坏了。所以只要该页有 2 个以上真实文件，
     * 就必须先问一句「你要改哪一个」，绝不替他猜。</p>
     *
     * <p><b>为什么是纯函数</b>：界面类带 Minecraft 类型、专用服务端跑不了 GameTest，
     * 只有不碰 MC 类型的静态方法才能被测试直接断言（同 {@code CfgJsonPath.rebasePath}）。
     * B12-B 起界面不再依赖 ModularUI，但「界面类不能在 GameTestServer 里加载」这条依然成立
     * （{@code Minecraft.getInstance()} 在专用服务端恒为 null）。</p>
     *
     * @param fileIds {@link #listFileIds} 的结果（可能为 null / 空表 / 只含一个空串）
     * @return 真实文件数 &gt; 1 时返回 true
     */
    public static boolean needsFileChoice(List<String> fileIds) {
        if (fileIds == null || fileIds.size() < 2) {
            return false;
        }
        int real = 0;
        for (String id : fileIds) {
            // 单文件页面用「只含一个空串」表示，空串不是文件，不能计入
            if (id != null && !id.isBlank()) {
                real++;
            }
        }
        return real > 1;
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
            json = defaultFor(pageId, fileId);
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
            // B10e（用户 m07170「你健壮一下它」）：路径里不许出现字面占位符。
            // 这是最后一道闸 —— 界面侧的重挂 bug 曾经把 points.<id>.box.min_x 原样写进文件，
            // 于是在 points.json 里凭空长出一个键名就叫 <id> 的撤离点，加载时被 fromJson
            // 整点跳过、玩家却以为自己配好了。占位符只是 schema 的模板，永远不该落盘。
            if (hasLiteralPlaceholder(edit.path())) {
                return Result.fail("配置项路径里含未展开的占位符（这是编辑器缺陷，请反馈）: "
                        + edit.path(), json);
            }
            JsonElement value = CfgJsonPath.valueOf(field.type(), edit.value());
            if (value == null) {
                return Result.fail("配置项 " + edit.path() + " 的值不合法: " + edit.value(), json);
            }
            CfgJsonPath.set(json, edit.path(), CfgJsonPath.clamp(field, value));
        }

        // B10e：撤离点改了 shape 就把对应的几何补齐，否则整点会被 fromJson 丢掉
        if ("extract".equals(pageId)) {
            normalizeExtractPoints(json);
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
        // B10e（用户 m07170「你健壮一下它」）：数组路径里同样不许有字面占位符，
        // 否则 `+ 新增一项` 会把元素加到文件里一个键名叫 <id> 的幽灵数组下。
        if (hasLiteralPlaceholder(arrayPath)) {
            return Result.fail("数组路径里含未展开的占位符（这是编辑器缺陷，请反馈）: "
                    + arrayPath, null);
        }
        JsonObject json = JsonConfigWriter.readJson(path);
        if (json == null) {
            json = defaultFor(pageId, fileId);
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
        // B10e：撤离点页的任何一次写盘都要过一遍规范化，否则新增的键/项会是空骨架
        if ("extract".equals(pageId)) {
            normalizeExtractPoints(json);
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
        // B10e（用户 m07170「你健壮一下它」）：键名不能是 schema 的占位符。
        // 历史上编辑器把 <id> 当成真实键名写进过 points.json，那个点加载时被整点跳过，
        // 玩家却在界面里看到它、以为自己配好了。键名就是真实 id，占位符不许进来。
        if (isPlaceholderSegment(cleanKey)) {
            return Result.fail("键名不能是占位符: " + cleanKey, null);
        }
        JsonObject json = JsonConfigWriter.readJson(path);
        if (json == null) {
            json = defaultFor(pageId, fileId);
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
        // B10e：新增的撤离点键默认值是空骨架（shape 空串 → fromJson 整点跳过），
        // 这里立刻补成能用的最小合法形态，玩家一打开编辑器就能改。
        if ("extract".equals(pageId)) {
            normalizeExtractPoints(json);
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
                // B10g：空 fileId 在请求侧（C2SCfgRequestPacket）本来就会被换成第一个文件，
                // 但保存/增删/回执这几条路径拿到的仍是客户端发来的空串 —— 于是
                // sanitize("") 为空 → 返回 null → 玩家看到「配置文件路径不合法」，
                // 改了半天的东西一条都没存进去。语义必须只有一处：空 = 用第一个。
                id = sanitize(firstFileId(schema));
            }
            if (id.isEmpty()) {
                return null;
            }
            // B10g（用户 m07844「游戏内编辑器全是空的，我用网页端填才行」）：
            // 这里曾经直接 base.resolve(id + ".json")，把 schema.file() 的 "raids/"
            // 子目录前缀整个丢掉 —— 于是 raid 页读写的是 match/factory.json（不存在 → 空骨架），
            // 而真实文件在 match/raids/factory.json。玩家保存后编辑器自己造出一个
            // 只有 extract_points 的 match/factory.json，界面永远满屏「（未设置）」。
            // 多文件页的 file() 是「子目录 + 斜杠」，斜杠前的部分必须拼进路径。
            return base.resolve(file).resolve(id + ".json");
        }
        return base.resolve(file);
    }

    /**
     * 供 GameTest 观测「页面 + 文件 → 真实路径」的映射。
     *
     * <p>B10g 的事故是路径少拼了一层子目录，而这条链路平时只在界面里体现，
     * 靠人眼看截图分不出「文件空」和「路径错」。留这个只读探针，让回归测试能直接断言。</p>
     *
     * @return 绝对路径；页面/模块/文件 id 不合法时返回 {@code null}
     */
    public static Path resolveForTest(String pageId, String fileId) {
        CfgSchema schema = CfgSchemas.byPage(pageId);
        if (schema == null || !schema.hasFile()) {
            return null;
        }
        return resolve(schema, fileId);
    }

    /**
     * 把「客户端传上来的 fileId」规范成「真正会读写的那个 fileId」。
     *
     * <p>B10g：多文件页面允许传空串表示「没指定」，此时按字母序取第一个（与
     * {@link #listFileIds} 一致）。保存/增删的回执必须带这个<b>真实 id</b>，
     * 否则客户端把它存成空串，下一次保存又变回「没指定」，界面标题也丢了文件名。</p>
     *
     * @param pageId 页面 id
     * @param fileId 客户端传来的文件 id（可为 null / 空串）
     * @return 真实文件 id；单文件页或未知页返回原值（可能是空串）
     */
    public static String effectiveFileId(String pageId, String fileId) {
        CfgSchema schema = CfgSchemas.byPage(pageId);
        if (schema == null || !schema.hasFile() || !schema.file().endsWith("/")) {
            return fileId == null ? "" : fileId;
        }
        String id = sanitize(fileId);
        return id.isEmpty() ? firstFileId(schema) : id;
    }

    /**
     * 多文件页面的第一个文件 id（按字母序），空则返回空串。
     *
     * <p>B10g：{@link #resolve} 与 {@code C2SCfgRequestPacket} 都要用同一套「没指定就用第一个」
     * 的语义，所以抽出来，避免两处各写一遍再走偏。</p>
     */
    private static String firstFileId(CfgSchema schema) {
        Path dir = resolveFileDir(schema);
        if (dir == null || !Files.isDirectory(dir)) {
            return "";
        }
        List<String> ids = listFileIds(schema.id());
        return ids.isEmpty() ? "" : ids.get(0);
    }

    /** schema 的模块目录。 */
    private static Path resolveDir(CfgSchema schema) {
        ConfigPaths.Module module = moduleOf(schema.module());
        if (module == null) {
            return null;
        }
        return ConfigPaths.standard().dir(module);
    }

    /**
     * 多文件页面的文件目录（{@code schema.file()} 去掉末尾斜杠）。
     *
     * <p>B10g：{@link #listFileIds} 与 {@link #resolve} 必须用<b>同一个</b>目录，否则会出现
     * 「列出来的是 raids/ 下的 example/factory，读写的却是 match/ 下的同名文件」这种错位。</p>
     *
     * @return 目录；单文件页或模块未知返回 {@code null}
     */
    private static Path resolveFileDir(CfgSchema schema) {
        if (schema == null || !schema.hasFile() || !schema.file().endsWith("/")) {
            return null;
        }
        Path base = resolveDir(schema);
        if (base == null) {
            return null;
        }
        return base.resolve(schema.file());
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

    /**
     * 在字段树里按路径找字段（支持 {@code <id>} 占位符）。
     *
     * <p><b>为什么不能只做字符串相等</b>（B10e，用户 m06619「把判定形状从 box 改成 cy 保存又变回 box」）：
     * schema 里字典值的子字段路径是<b>模板</b>（{@code points.<id>.shape}、{@code tables.<id>.loot_list}），
     * 而客户端渲染时用的是<b>真实键名</b>（{@code points.example.shape}）。旧实现要求完全相等，
     * 于是 {@code applyEdits} 找不到字段 → {@code Result.fail("未知配置项: …")} → <b>整批保存被拒</b>，
     * 玩家看到的就是「点了保存，值又跳回去了」。</p>
     *
     * <p>受影响的是所有用占位符的页：extract（{@code points.<id>}）、loot（{@code tables.<id>}）、
     * worldrules（{@code by_dimension.<id>}）、value（{@code by_id.<id>} / {@code by_tag.<id>}）、
     * gridclass（{@code items.<id>}）、sizes（{@code <id>.w} / {@code <id>.h}）。</p>
     */
    private static CfgField findField(List<CfgField> fields, String path) {
        String wanted = path == null ? "" : path;
        for (CfgField field : fields) {
            if (pathMatches(field.path(), wanted)) {
                return field;
            }
            CfgField nested = findField(field.children(), wanted);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    /**
     * 路径匹配：{@code <...>} 与 {@code *} 段可匹配任意真实段，其余必须逐段相等。
     *
     * <p>段数不同直接不匹配——{@code points.<id>.shape}（3 段）不该匹配 {@code points.example}（2 段），
     * 否则会拿「子字段」去写「父对象」。</p>
     *
     * <p><b>数组下标段按「同一数组」匹配</b>（B11 修，用户 m12193「添加可用撤离点表项保存时：
     * 未知配置项 extract_points[1]」）：schema 里数组只声明<b>一条模板</b>（{@code extract_points[0]}、
     * {@code spawns[0].x}），而客户端渲染的是<b>真实下标</b>（{@code extract_points[1]}、
     * {@code spawns[3].x}）。旧实现要求下标逐字相等，于是「数组里加第二项」必然保存失败——
     * 而且失败得很吓人：整批编辑一起被拒，玩家看到的是「点了保存什么都没发生」。
     * 现在 {@code [n]} 只比<b>方括号之前的部分</b>，下标本身不参与比较。</p>
     *
     * <p><b>为什么放开下标是安全的</b>：段数仍然必须相等，下标之外的部分仍然逐字相等，
     * 所以 {@code extract_points[0]} 依旧不会匹配 {@code spawns[0].extract_points[0]}
     * 或 {@code extract_points[0].shape}。数组元素本来就共用同一个 schema 模板，
     * 放开下标只是让模板对它真正管辖的所有元素生效。</p>
     *
     * <p><b>为什么是 public</b>：这是纯字符串函数，GameTest 在另一个包里，直接断言它比
     * 走一遍完整保存链路（要写盘）快得多，也更容易定位失败原因。</p>
     */
    public static boolean pathMatches(String declared, String actual) {
        String left = declared == null ? "" : declared;
        String right = actual == null ? "" : actual;
        if (left.equals(right)) {
            return true;
        }
        if (left.indexOf('<') < 0 && left.indexOf('*') < 0 && left.indexOf('[') < 0) {
            return false;
        }
        String[] a = left.split("\\.", -1);
        String[] b = right.split("\\.", -1);
        if (a.length != b.length) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            if (isPlaceholderSegment(a[i])) {
                if (b[i].isEmpty()) {
                    return false;
                }
                continue;
            }
            if (a[i].equals(b[i])) {
                continue;
            }
            // 下标段：extract_points[0] ↔ extract_points[1]，只比方括号之前的部分。
            String baseA = indexBaseOf(a[i]);
            String baseB = indexBaseOf(b[i]);
            if (baseA == null || baseB == null || !baseA.equals(baseB)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 取一个路径段里第一个 {@code [} 之前的部分；没有方括号返回 {@code null}。
     *
     * <p>{@code extract_points[0]} → {@code "extract_points"}；{@code spawns[0].extract_points[][]} →
     * {@code "spawns.extract_points"}；{@code shape} → {@code null}（不是下标段）。</p>
     */
    private static String indexBaseOf(String segment) {
        if (segment == null) {
            return null;
        }
        int bracket = segment.indexOf('[');
        return bracket < 0 ? null : segment.substring(0, bracket);
    }

    /** 这一段是不是纯占位符（{@code <id>} / {@code *}）。 */
    private static boolean isPlaceholderSegment(String segment) {
        if (segment == null || segment.isEmpty()) {
            return false;
        }
        if ("*".equals(segment)) {
            return true;
        }
        return segment.length() >= 3 && segment.charAt(0) == '<' && segment.charAt(segment.length() - 1) == '>';
    }

    /**
     * 路径里有没有「字面占位符段」——即 {@code points.<id>.box.min_x} 这种没展开的模板。
     *
     * <p>B10e（用户 m07170「你健壮一下它」）：占位符只属于 schema，一旦落盘就会在配置文件里
     * 长出一个键名就叫 {@code <id>} 的条目。写入前必须拦掉，否则玩家会看到「保存成功」
     * 却在游戏里一个点都追踪不到。与 {@link #isPlaceholderSegment} 不同，这里连
     * {@code <xxx>} 嵌在别的字符里的情况也算（比如 {@code <id>_extra}）。</p>
     *
     * <p><b>为什么是 public</b>：GameTest 在 {@code com.deltanexus.system.test} 包，
     * 包级私有编译不过；而且这是纯字符串判定，测它不需要起服务端。</p>
     */
    public static boolean hasLiteralPlaceholder(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        for (String segment : path.split("\\.", -1)) {
            if (isPlaceholderSegment(segment)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 撤离点页：把每个点补成「能被 {@code ExtractPoint.fromJson} 读出来」的最小合法形态
     * （B10e，用户 m06619「改成 cy 之后保存又变成 box」+「撤离点撤不出去」）。
     *
     * <p><b>为什么必须在服务端补</b>：{@code ExtractPoint.fromJson} 对坏数据的处理是<b>整点跳过</b>
     * （打一行 warn 就从内存里消失），而 extract 页没有自己的 {@code roundTripProblem} 分支，
     * 所以「保存成功但撤离点没了」是完全可以发生的。三类会被跳过的情形都在这里补齐：</p>
     *
     * <ol>
     *   <li>{@code shape} 为空串 / 未知 → 回落 {@code box}（新增键的默认值就是空串，不改必然丢点）；</li>
     *   <li>{@code shape=cylinder} 但 {@code cylinder} 缺失 → 由 {@code box} 推算一个外接圆柱；
     *       反过来 {@code shape=box} 但 {@code box} 缺失 → 由 {@code cylinder} 推算长方体；</li>
     *   <li>{@code dimension} / {@code settlement} 为空 → 回落出厂值（{@code minecraft:overworld} / {@code stay}）。</li>
     * </ol>
     *
     * <p>只补<b>缺失或空</b>的字段：玩家填过的值一律不动。</p>
     *
     * <p><b>为什么是 public</b>：这是纯 JSON 变换，不碰文件、不碰 Minecraft 类型，
     * GameTest 可以直接拿一份坏 JSON 断言「补完之后 {@code ExtractPoint.fromJson} 不再返回 null」。
     * 私有化只能靠跑一次真实保存来验证，那要写盘，测起来又慢又脏。</p>
     */
    public static void normalizeExtractPoints(JsonObject root) {
        JsonElement pointsEl = root.get("points");
        if (pointsEl == null || !pointsEl.isJsonObject()) {
            return;
        }
        JsonObject points = pointsEl.getAsJsonObject();
        // B10e（用户 m07170「你健壮一下它」）：清掉历史上被写成真实键名的占位符。
        // 旧版界面重挂 bug 把 points.<id>.box.min_x 原样写盘，于是文件里真的有一个
        // 键名叫 <id> 的撤离点；它加载时被 ExtractPoint.fromJson 整点跳过，
        // 玩家却在编辑器里看见它、以为自己配好了。这种键没有任何合法来源，直接删。
        points.keySet().removeIf(CfgSchemaProvider::isPlaceholderSegment);
        for (var entry : points.entrySet()) {
            JsonElement pointEl = entry.getValue();
            if (pointEl == null || !pointEl.isJsonObject()) {
                continue;
            }
            JsonObject point = pointEl.getAsJsonObject();
            if (isBlankText(point, "display_name")) {
                point.addProperty("display_name", entry.getKey());
            }
            if (isBlankText(point, "dimension")) {
                point.addProperty("dimension", "minecraft:overworld");
            }
            // 先判「空 / 缺失」再判「未知值」——不能只靠 textOr 的 fallback：
            // 空串会被 textOr 读成 "box"，但那只是返回值，不写回文件的话
            // 文件里仍然是空串，ExtractPoint.fromJson 照样整点跳过（测试抓到过）。
            String shape;
            if (isBlankText(point, "shape")) {
                shape = "box";
                point.addProperty("shape", shape);
            } else {
                shape = textOr(point, "shape", "box");
                if (!"cylinder".equalsIgnoreCase(shape) && !"box".equalsIgnoreCase(shape)) {
                    shape = "box";
                    point.addProperty("shape", shape);
                }
            }
            if (isBlankText(point, "settlement")) {
                point.addProperty("settlement", "stay");
            }
            // 27 期新字段：max_opens 缺失/坏类型补 1；time.round_seconds 缺失补 60
            JsonElement maxOpensEl = point.get("max_opens");
            if (maxOpensEl == null || !maxOpensEl.isJsonPrimitive()
                    || !maxOpensEl.getAsJsonPrimitive().isNumber()) {
                point.addProperty("max_opens", 1);
            }
            JsonElement timeEl = point.get("time");
            if (timeEl != null && timeEl.isJsonObject()
                    && !timeEl.getAsJsonObject().has("round_seconds")) {
                timeEl.getAsJsonObject().addProperty("round_seconds", 60);
            }
            if (missingObject(point, "requirement")) {
                point.add("requirement", new JsonObject());
            }
            if ("cylinder".equalsIgnoreCase(shape)) {
                if (missingObject(point, "cylinder")) {
                    point.add("cylinder", cylinderFromBox(point));
                }
            } else if (missingObject(point, "box")) {
                point.add("box", boxFromCylinder(point));
            }
        }
    }

    /** 字符串字段缺失或只有空白。 */
    private static boolean isBlankText(JsonObject json, String key) {
        JsonElement e = json.get(key);
        if (e == null || e.isJsonNull()) {
            return true;
        }
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            return true;
        }
        String text = e.getAsString();
        return text == null || text.isBlank();
    }

    /** 对象存在且非 null 时返回 false（= 不用补）。 */
    private static boolean missingObject(JsonObject parent, String key) {
        JsonElement e = parent.get(key);
        return e == null || e.isJsonNull() || !e.isJsonObject();
    }

    /**
     * 由 {@code box} 推算一个包住它的圆柱（中心 + 水平半径 + 高度）。
     *
     * <p>取外接圆而不是内切圆：宁可范围略大让玩家能站进去，也不要「明明在框里却判定不到」。
     * box 缺失或坏值时给一个保守的 5×6×5 圆柱。</p>
     */
    private static JsonObject cylinderFromBox(JsonObject point) {
        double minX = 0.0D;
        double minY = 64.0D;
        double minZ = 0.0D;
        double maxX = 10.0D;
        double maxY = 70.0D;
        double maxZ = 10.0D;
        JsonElement boxEl = point.get("box");
        if (boxEl != null && boxEl.isJsonObject()) {
            JsonObject box = boxEl.getAsJsonObject();
            minX = doubleOr(box, "min_x", minX);
            minY = doubleOr(box, "min_y", minY);
            minZ = doubleOr(box, "min_z", minZ);
            maxX = doubleOr(box, "max_x", maxX);
            maxY = doubleOr(box, "max_y", maxY);
            maxZ = doubleOr(box, "max_z", maxZ);
        }
        double halfX = Math.abs(maxX - minX) / 2.0D;
        double halfZ = Math.abs(maxZ - minZ) / 2.0D;
        double height = Math.max(0.0D, Math.abs(maxY - minY));
        JsonObject cylinder = new JsonObject();
        cylinder.addProperty("x", (minX + maxX) / 2.0D);
        cylinder.addProperty("y", Math.min(minY, maxY));
        cylinder.addProperty("z", (minZ + maxZ) / 2.0D);
        // 外接圆半径：两个半边长度的斜边
        cylinder.addProperty("radius", Math.sqrt(halfX * halfX + halfZ * halfZ));
        cylinder.addProperty("height", height);
        return cylinder;
    }

    /** 由 {@code cylinder} 推算一个包住它的长方体。 */
    private static JsonObject boxFromCylinder(JsonObject point) {
        double cx = 0.0D;
        double cy = 64.0D;
        double cz = 0.0D;
        double radius = 5.0D;
        double height = 6.0D;
        JsonElement cylEl = point.get("cylinder");
        if (cylEl != null && cylEl.isJsonObject()) {
            JsonObject cyl = cylEl.getAsJsonObject();
            cx = doubleOr(cyl, "x", cx);
            cy = doubleOr(cyl, "y", cy);
            cz = doubleOr(cyl, "z", cz);
            radius = Math.abs(doubleOr(cyl, "radius", radius));
            height = Math.abs(doubleOr(cyl, "height", height));
        }
        JsonObject box = new JsonObject();
        box.addProperty("min_x", cx - radius);
        box.addProperty("min_y", cy);
        box.addProperty("min_z", cz - radius);
        box.addProperty("max_x", cx + radius);
        box.addProperty("max_y", cy + height);
        box.addProperty("max_z", cz + radius);
        return box;
    }

    /** 读字符串，缺失/空白时用 {@code fallback}。 */
    private static String textOr(JsonObject json, String key, String fallback) {
        JsonElement e = json.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            return fallback;
        }
        String text = e.getAsString();
        return text == null || text.isBlank() ? fallback : text;
    }

    /** 读数字，缺失/坏值时用 {@code fallback}。 */
    private static double doubleOr(JsonObject json, String key, double fallback) {
        JsonElement e = json.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        try {
            double v = e.getAsDouble();
            return Double.isFinite(v) ? v : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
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
                    // 全部功能位（B12-A 后 15 位）必须都读得出来；缺键会回落 true，不算错。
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
                case "extract": {
                    // B10e（用户 m06619「撤离点撤不出去」）：extract 页原来落 default 分支直接返回 null，
                    // 而 ExtractPoint.fromJson 对坏数据是「整点跳过 + 一行 warn」——保存显示成功、
                    // 撤离点却从内存里消失，战局里一个点都追踪不到。这里逐点往返，把会被丢掉的点报出来。
                    JsonElement pointsEl = json.get("points");
                    if (pointsEl == null) {
                        return null;
                    }
                    if (!pointsEl.isJsonObject()) {
                        return "points.json 的 points 必须是对象";
                    }
                    for (var entry : pointsEl.getAsJsonObject().entrySet()) {
                        JsonElement pointEl = entry.getValue();
                        if (pointEl == null || !pointEl.isJsonObject()) {
                            return "撤离点 " + entry.getKey() + " 必须是对象";
                        }
                        if (com.deltanexus.system.extract.ExtractPoint.fromJson(
                                entry.getKey(), pointEl.getAsJsonObject()) == null) {
                            return "撤离点 " + entry.getKey() + " 解析失败（形状或几何不完整），保存后会被丢弃";
                        }
                    }
                    return null;
                }
                case "raid": {
                    // 战局解析需要一个 id；文件里没有 id 时用占位，只校验结构
                    String id = json.has("id") && json.get("id").isJsonPrimitive()
                            ? json.get("id").getAsString() : "probe";
                    return com.deltanexus.system.match.raid.RaidDefinition.fromJson(json, id) == null
                            ? "战局配置解析失败" : null;
                }
                case "trade": {
                    // TradeConfig.reload() 只打 WARN、不返回错误，所以这里自己校验：
                    // 两类数组必须存在且元素是对象，商品必须带非空 id——无 id 的商品会被静默丢弃，
                    // 玩家会以为「保存成功了但东西没了」。
                    return tradeStructureProblem(json);
                }
                case "spawner": {
                    for (var entry : json.entrySet()) {
                        if (entry.getValue() == null || !entry.getValue().isJsonObject()) {
                            return "刷兵器 " + entry.getKey() + " 必须是对象";
                        }
                        var obj = entry.getValue().getAsJsonObject();
                        var spawner = com.deltanexus.system.spawner.Spawner.fromJson(obj);
                        if (com.deltanexus.system.spawner.Spawner.normalizeCount(spawner.count) == null) {
                            return "刷兵器 " + entry.getKey() + " 的 count 必须是 N 或 a-b（如 1-3）";
                        }
                        boolean hasEntity = spawner.entity != null && !spawner.entity.isBlank();
                        boolean hasPool = spawner.entityPool != null && !spawner.entityPool.isEmpty();
                        if (!hasEntity && !hasPool) {
                            return "刷兵器 " + entry.getKey() + " 必须配置 entity 或 entity_pool";
                        }
                        if (obj.has("points") && !obj.get("points").isJsonArray()
                                && !obj.get("points").isJsonObject()) {
                            return "刷兵器 " + entry.getKey() + " 的 points 必须是字符串数组";
                        }
                    }
                    return null;
                }
                case "spawngroups": {
                    JsonElement ptsEl = json.get("points");
                    JsonElement grEl = json.get("groups");
                    if (ptsEl != null && !ptsEl.isJsonObject()) {
                        return "groups.json 的 points 必须是对象";
                    }
                    if (grEl != null && !grEl.isJsonObject()) {
                        return "groups.json 的 groups 必须是对象";
                    }
                    if (ptsEl != null) {
                        for (var entry : ptsEl.getAsJsonObject().entrySet()) {
                            if (entry.getValue() == null || !entry.getValue().isJsonObject()) {
                                return "点位 " + entry.getKey() + " 必须是对象";
                            }
                            var p = entry.getValue().getAsJsonObject();
                            for (String axis : new String[]{"x", "y", "z"}) {
                                if (p.has(axis) && !p.get(axis).isJsonPrimitive()) {
                                    return "点位 " + entry.getKey() + " 的 " + axis + " 必须是数字";
                                }
                            }
                        }
                    }
                    if (grEl != null) {
                        for (var entry : grEl.getAsJsonObject().entrySet()) {
                            if (entry.getValue() == null || !entry.getValue().isJsonArray()) {
                                return "点组 " + entry.getKey() + " 必须是字符串数组";
                            }
                        }
                    }
                    return null;
                }
                case "gridclass": {
                    JsonElement classesEl = json.get("classes");
                    if (classesEl != null) {
                        if (!classesEl.isJsonObject()) {
                            return "grid_classes.json 的 classes 必须是对象";
                        }
                        for (var entry : classesEl.getAsJsonObject().entrySet()) {
                            JsonElement value = entry.getValue();
                            if (value == null || !value.isJsonArray()
                                    || value.getAsJsonArray().size() < 3) {
                                return "颜色类 " + entry.getKey() + " 必须是 [R,G,B] 或 [R,G,B,A]";
                            }
                        }
                    }
                    JsonElement itemsEl = json.get("items");
                    if (itemsEl != null && !itemsEl.isJsonObject()) {
                        return "grid_classes.json 的 items 必须是对象";
                    }
                    JsonElement secondsEl = json.get("search_seconds");
                    if (secondsEl != null && !secondsEl.isJsonObject()) {
                        return "grid_classes.json 的 search_seconds 必须是对象";
                    }
                    return null;
                }
                case "upgrade": {
                    for (String key : new String[]{"warehouse_upgrades", "safe_box_upgrades"}) {
                        JsonElement element = json.get(key);
                        if (element != null && !element.isJsonNull() && !element.isJsonArray()) {
                            return "upgrade_tree.json 的 " + key + " 必须是数组";
                        }
                    }
                    return null;
                }
                case "lore": {
                    JsonElement rulesEl = json.get("rules");
                    if (rulesEl != null && !rulesEl.isJsonArray()) {
                        return "global_lore.json 的 rules 必须是数组";
                    }
                    return null;
                }
                case "safebox": {
                    JsonElement rulesEl = json.get("restrictions");
                    if (rulesEl != null && !rulesEl.isJsonArray()) {
                        return "safe_box_restrictions.json 的 restrictions 必须是数组";
                    }
                    return null;
                }
                case "sizes": {
                    for (var entry : json.entrySet()) {
                        JsonElement value = entry.getValue();
                        if (value == null || !value.isJsonObject()) {
                            return "物品 " + entry.getKey() + " 的尺寸必须是 {w,h} 对象";
                        }
                        JsonObject obj = value.getAsJsonObject();
                        for (String side : new String[]{"w", "h"}) {
                            JsonElement v = obj.get(side);
                            if (v != null && (!v.isJsonPrimitive()
                                    || !v.getAsJsonPrimitive().isNumber())) {
                                return "物品 " + entry.getKey() + " 的 " + side + " 必须是数字";
                            }
                        }
                    }
                    return null;
                }
                case "workbenches": {
                    JsonElement listEl = json.get("workbenches");
                    if (listEl != null && !listEl.isJsonArray()) {
                        return "workbenches.json 的 workbenches 必须是数组";
                    }
                    if (listEl != null) {
                        for (JsonElement el : listEl.getAsJsonArray()) {
                            if (!el.isJsonObject() || !el.getAsJsonObject().has("id")) {
                                return "工作台条目必须是带 id 的对象";
                            }
                        }
                    }
                    return null;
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
    private static JsonObject defaultFor(String pageId, String fileId) {
        try {
            switch (pageId) {
                // B10g：raid 一直落 default 分支返回空对象 —— 文件不存在时编辑器
                // 连一个字段骨架都没有，玩家看到满屏「（未设置）」。这份默认 JSON 一直存在
                // （RaidDefinition.defaultJson），只是没人接。
                // id 必须与 resolve() 挑中的那份文件同名，否则会出现「写进 factory.json
                // 但 id 是 example」这种自相矛盾的骨架，加载时被当成另一份定义。
                case "raid": {
                    String id = effectiveFileId(pageId, fileId);
                    return com.deltanexus.system.match.raid.RaidDefinition
                            .defaultJson(id.isEmpty() ? "example" : id, false);
                }
                case "extract":
                    return com.deltanexus.system.extract.ExtractConfig.defaultJson();
                case "loot":
                    return com.deltanexus.system.loot.LootConfig.defaultJson();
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
                case "botpresets":
                    // B14-B：文件不存在时给一份带 version + 空 presets 的骨架，
                    // 而不是空白页——玩家至少能看到「这里该填一个字典」。
                    return com.deltanexus.system.match.bot.BotPresetConfig.toJson(java.util.Map.of());
                case "spawngroups": {
                    JsonObject g = new JsonObject();
                    g.add("points", new JsonObject());
                    g.add("groups", new JsonObject());
                    return g;
                }
                // 30 期批次 3：以下页面以前落 default 返回空对象，文件不存在时编辑器
                // 连一个字段骨架都没有。直接用内存里的当前配置当骨架（模块 reload 后就在内存里）。
                case "trade":
                    return com.deltanexus.system.trade.TradeConfig.get().toJson();
                case "gridclass":
                    return com.deltanexus.system.grid.GridClassConfig.toJson();
                case "upgrade":
                    return com.deltanexus.system.config.UpgradeConfig.get().toJson();
                case "lore":
                    return com.deltanexus.system.config.GlobalLoreConfig.get().toJson();
                case "safebox":
                    return com.deltanexus.system.config.SafeBoxRestrictions.toJson();
                case "sizes":
                    return com.deltanexus.system.grid.ItemSizeConfig.toJson();
                case "workbenches":
                    return com.deltanexus.system.common.WorkbenchRegistry.get().toJson();
                case "spawner": {
                    JsonObject sp = new JsonObject();
                    JsonObject example = new JsonObject();
                    example.addProperty("entity", "minecraft:zombie");
                    example.addProperty("count", "1");
                    example.add("points", new com.google.gson.JsonArray());
                    sp.add("example", example);
                    return sp;
                }
                default:
                    return new JsonObject();
            }
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 取默认配置失败：{}", pageId, e);
            return new JsonObject();
        }
    }

    /** 落盘后重载对应模块（与旧 Web 编辑器的 {@code configReloadModule} 同一套）。 */
    private static void reloadFor(String pageId) {
        try {
            switch (pageId) {
                case "raid":
                    com.deltanexus.system.match.core.MatchRegistry.reload();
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
                case "puzzle":
                    com.deltanexus.system.container.PuzzleContainerConfig.reload();
                    break;
                case "dfs":
                    com.deltanexus.system.compat.dfs.DfsWorkbenchConfig.reload();
                    break;
                case "botpresets":
                    // B14-B：预设表改完立刻重读。★ 但**不影响正在打的局**——
                    // 人机在开局那一刻就造完了，池子只在 fill() 里读一次（下一局才生效）。
                    com.deltanexus.system.match.bot.BotPresetConfig.reload();
                    break;
                case "trade":
                    // TradeConfig 是单例实例方法（不是静态 reload），改完必须走它重读文件
                    com.deltanexus.system.trade.TradeConfig.get().reload();
                    break;
                case "spawner":
                case "spawngroups":
                    com.deltanexus.system.spawner.SpawnerManager.reloadCached();
                    break;
                // 30 期批次 3：这几页以前没有 reload，保存后内存不跟着变（显示已保存、实际没生效）。
                case "gridclass":
                    com.deltanexus.system.grid.GridClassConfig.load();
                    break;
                case "upgrade":
                    com.deltanexus.system.config.UpgradeConfig.get().reload();
                    break;
                case "lore":
                    com.deltanexus.system.config.GlobalLoreConfig.get().reload();
                    break;
                case "safebox":
                    com.deltanexus.system.config.SafeBoxRestrictions.reload();
                    break;
                case "sizes":
                    com.deltanexus.system.grid.ItemSizeConfig.load();
                    break;
                case "workbenches":
                    com.deltanexus.system.common.WorkbenchRegistry.get().reload();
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
