package com.deltanexus.system.loot;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.resources.ResourceLocation;

/**
 * 战利品表（0.6.0Beta W12，v4：「只服务绑定方块」）。
 *
 * <p>一张表 = 一组顶层节点（{@link #lootList()}，通常是集合），<b>不带任何触发语义</b>：</p>
 * <ul>
 *   <li>v3 的 {@code auto_loot} / {@code break_and_respawn} / {@code global} /
 *       {@code loot_conditions} / {@code triggers_default} 已删除，读到时<b>直接丢弃</b>；</li>
 *   <li>表只能通过方块实体 capability（{@link LootBinding}）挂到某个方块上，右键该方块打开
 *       54 格战利品容器界面逐格搜刮。</li>
 * </ul>
 *
 * <p>v4 JSON（{@code tables.<id>} 的内容，id 由 map 键给出）：</p>
 * <pre>{@code
 * {
 *   "display_name": "补给箱",     // 可选：容器界面标题（缺省回落到表 id）
 *   "reset_seconds": 600,          // 可选：搜空后多少秒重置（0 = 永不重置，可反复搜）
 *   "global": false,               // 可选：重置是否全服共享（false = 每人独立）
 *   "loot_list":[ {"type":"collection", ...} ]
 * }
 * }</pre>
 *
 * <p><b>W19 新增三个表级字段</b>（用户 m01413 第 5 条：冷却间隔与提示、容器标题可配置）：</p>
 * <ul>
 *   <li>{@code display_name}：绑定容器打开时标题栏显示的文字（动态名称写字面量，见 AGENTS §3.7）；</li>
 *   <li>{@code reset_seconds}：容器被搜空后进入冷却的秒数，冷却结束自动清空「已搜过」记录，
 *       同一容器可以再搜一遍；{@code 0} 表示不冷却（搜空就是搜空，永不再刷新）；</li>
 *   <li>{@code global}：{@code true} = 冷却与「已搜格」全服共享（先到先得，别人搜过的格子你也看到是空的）；
 *       {@code false} = 每个玩家独立进度（默认）。</li>
 * </ul>
 *
 * <p><b>W19</b>：v1 {@code entries[]} / v2 {@code collections[]} + 表级 {@code rolls} 的迁移
 * 已彻底删除——只认 {@code loot_list}。0.6.0 未发布，不需要兼容任何旧存档；读到没有
 * {@code loot_list} 的表就是空表（不报错、不猜结构）。</p>
 */
/**
 * 战利品表（0.6.0Beta W12，v4：「只服务绑定方块」）。
 *
 * @param id            表 id（map 键）
 * @param lootList      顶层节点（通常是集合）
 * @param displayName   容器界面标题；空白表示「没有自定义标题」（回落到表 id）
 * @param resetSeconds  时间冷却模式下的重置秒数；{@code 0} = 永不重置
 * @param global        是否全服 / 全队共享（{@code false} = 每人独立）
 * @param resetMode     刷新方式：按时间冷却 / 每局一次 / 永不刷新
 * @param autoBindBlocks 自动绑定目标：方块 id（如 {@code minecraft:chest}）或带 {@code #} 的方块标签
 *                       （如 {@code #minecraft:chests}）；玩家右键这些方块时自动绑定到本表
 */
public record LootTable(String id, List<LootNode> lootList, String displayName,
                        long resetSeconds, boolean global, ResetMode resetMode,
                        List<String> autoBindBlocks) {

    // 当前配置版本。
    public static final int VERSION = 4;

    /** 单张表自动绑定目标数量上限。 */
    public static final int MAX_AUTO_BIND = 128;

    /** 顶层节点数量上限。 */
    public static final int MAX_ROOT_NODES = 256;

    /** 每张表叶子条目上限。 */
    public static final int MAX_ENTRIES = 4096;

    /** 重置秒数上限（24 小时）：防呆，避免误填一个天文数字变成「永不重置」的隐式语义。 */
    public static final long MAX_RESET_SECONDS = 86_400L;

    /** 刷新方式：按时间冷却（{@code reset_seconds}）/ 每局一次 / 永不刷新。 */
    public enum ResetMode {
        TIME("time"),
        MATCH("match"),
        NEVER("never");

        private final String id;

        ResetMode(String id) {
            this.id = id;
        }

        /** @return 配置与网络里使用的稳定 id：time / match / never */
        public String id() {
            return id;
        }

        /**
         * 解析配置文本 {@code reset_mode}。
         *
         * @param raw 文本（大小写不敏感，允许首尾空白）
         * @return 对应枚举；空白或未知值返回 {@code null}
         */
        public static ResetMode parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            String key = raw.trim().toLowerCase(java.util.Locale.ROOT);
            for (ResetMode mode : values()) {
                if (mode.id.equals(key)) {
                    return mode;
                }
            }
            return null;
        }
    }

    /** 旧 JSON 兼容：没有 {@code reset_mode} 时按秒数推导（&gt;0 视为时间冷却，否则永不刷新）。 */
    private static ResetMode modeFromSeconds(long resetSeconds) {
        return resetSeconds > 0L ? ResetMode.TIME : ResetMode.NEVER;
    }

    /**
     * 两参数便捷构造（不带标题、不冷却、每人独立）——兼容 W12~W18 的既有调用点。
     *
     * @param id       表 id
     * @param lootList 顶层节点
     */
    public LootTable(String id, List<LootNode> lootList) {
        this(id, lootList, null, 0L, false, ResetMode.NEVER, List.of());
    }

    /**
     * 五参数构造（不指定刷新方式）：{@code resetSeconds > 0} 视为时间冷却，否则永不刷新。
     */
    public LootTable(String id, List<LootNode> lootList, String displayName, long resetSeconds, boolean global) {
        this(id, lootList, displayName, resetSeconds, global, modeFromSeconds(resetSeconds), List.of());
    }

    /** 六参数构造（不带自动绑定目标）。 */
    public LootTable(String id, List<LootNode> lootList, String displayName, long resetSeconds,
                     boolean global, ResetMode resetMode) {
        this(id, lootList, displayName, resetSeconds, global, resetMode, List.of());
    }

    /**
     * 规范化一个自动绑定目标。
     *
     * @param raw 原始文本（方块 id，可省略命名空间；或 {@code #} 方块标签）
     * @return 规范化目标（小写、{@code namespace:path} 形式）；空白或非法返回 {@code null}
     */
    public static String normalizeBindTarget(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) {
            return null;
        }
        boolean tag = text.startsWith("#");
        String body = tag ? text.substring(1).trim() : text;
        if (body.isEmpty()) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(body);
        if (id == null) {
            return null;
        }
        return tag ? "#" + id : id.toString();
    }

    /**
     * 把逗号 / 分号 / 换行分隔的文本解析成自动绑定目标列表。
     *
     * @param raw 原始文本
     * @return 规范化后的目标列表（非法项跳过）
     */
    public static List<String> parseBindTargets(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String part : raw.split("[,，;；\\n\\r]+")) {
            String target = normalizeBindTarget(part);
            if (target != null) {
                out.add(target);
            }
        }
        return out;
    }

    /** 把目标列表逐项规范化、去重（保持顺序），上限 {@link #MAX_AUTO_BIND}。 */
    private static List<String> normalizeBindTargets(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> kept = new LinkedHashSet<>();
        for (String item : raw) {
            String target = normalizeBindTarget(item);
            if (target != null) {
                kept.add(target);
                if (kept.size() >= MAX_AUTO_BIND) {
                    break;
                }
            }
        }
        return List.copyOf(kept);
    }

    public LootTable {
        id = id == null || id.isBlank() ? "unnamed" : id.trim();
        displayName = displayName == null || displayName.isBlank() ? null : displayName.trim();
        resetSeconds = Math.min(Math.max(0L, resetSeconds), MAX_RESET_SECONDS);
        ResetMode mode = resetMode == null ? modeFromSeconds(resetSeconds) : resetMode;
        if (mode != ResetMode.TIME) {
            // 每局一次 / 永不刷新都不使用秒数，统一归一为 0，避免 JSON 里留着过期秒数
            resetSeconds = 0L;
        } else if (resetSeconds <= 0L) {
            mode = ResetMode.NEVER;
        }
        resetMode = mode;
        autoBindBlocks = normalizeBindTargets(autoBindBlocks);
        if (lootList == null) {
            lootList = List.of();
        } else {
            List<LootNode> kept = new ArrayList<>(Math.min(lootList.size(), MAX_ROOT_NODES));
            for (LootNode node : lootList) {
                if (node == null) {
                    continue;
                }
                if (kept.size() >= MAX_ROOT_NODES) {
                    DeltaNexus.LOGGER.warn("[DN] 战利品表 {} 顶层节点超过 {} 条，已截断",
                            id, MAX_ROOT_NODES);
                    break;
                }
                kept.add(node);
            }
            lootList = List.copyOf(kept);
        }
    }

    /** @return 是否配了自定义容器标题（{@code false} 时调用方回落到表 id / 兜底翻译键） */
    public boolean hasDisplayName() {
        return displayName != null && !displayName.isBlank();
    }

    /** @return 是否启用「按时间冷却」自动重置（仅 {@code resetMode == TIME} 且秒数 &gt; 0） */
    public boolean resets() {
        return resetMode == ResetMode.TIME && resetSeconds > 0L;
    }

    /** @return 是否「每局一次」：本局内搜空后该容器不再刷新，下一局开局 / 上局结束时清空 */
    public boolean matchOnce() {
        return resetMode == ResetMode.MATCH;
    }

    /** @return 刷新方式 id：time / match / never（用于网络与配置） */
    public String resetModeId() {
        return resetMode.id();
    }

    /**
     * @return 表中全部叶子条目（递归展开）
     */
    public List<LootEntry> entries() {
        List<LootEntry> out = new ArrayList<>();
        collectEntries(this, out);
        return List.copyOf(out);
    }

    /**
     * @return 叶子条目数量
     */
    public int entryCount() {
        return entries().size();
    }

    /**
     * @return 集合节点数量（递归）
     */
    public int collectionCount() {
        return countCollections(lootList);
    }

    /**
     * @return 顶层节点数量
     */
    public int rootNodeCount() {
        return lootList.size();
    }

    /**
     * @return 是否没有任何可抽取内容
     */
    public boolean isEmpty() {
        return lootList.isEmpty();
    }

    /**
     * 按 v4 JSON 形状写回（不含 id —— id 是 map 键；不含任何触发字段）。
     *
     * <p>只写非默认值：{@code display_name} 没配就不写、{@code reset_seconds} 为 0 就不写、
     * {@code global} 为 false 就不写——保持默认配置与手写配置都干净。</p>
     *
     * @return JSON 对象
     */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        if (hasDisplayName()) {
            json.addProperty("display_name", displayName);
        }
        if (resetMode != ResetMode.NEVER) {
            json.addProperty("reset_mode", resetMode.id());
        }
        if (resetMode == ResetMode.TIME && resetSeconds > 0L) {
            json.addProperty("reset_seconds", resetSeconds);
        }
        if (global) {
            json.addProperty("global", true);
        }
        if (!autoBindBlocks.isEmpty()) {
            JsonArray binds = new JsonArray();
            for (String target : autoBindBlocks) {
                binds.add(target);
            }
            json.add("auto_bind", binds);
        }
        JsonArray nodes = new JsonArray();
        for (LootNode node : lootList) {
            if (node != null) {
                nodes.add(node.toJson());
            }
        }
        json.add("loot_list", nodes);
        return json;
    }

    /**
     * 按 v4 JSON 解析战利品表（容错；只认 {@code loot_list}）。
     *
     * <p><b>W19</b>：v1 {@code entries[]}、v2 {@code collections[]} + 表级 {@code rolls} 的迁移
     * 代码已全部删除。表里没有 {@code loot_list} 就是空表，不再猜旧结构。</p>
     *
     * @param json       表对象（null → null）
     * @param fallbackId 文件 / map 键名（JSON 里没有 id 时使用）
     * @return 表；JSON 不是对象时返回 {@code null}
     */
    public static LootTable fromJson(JsonObject json, String fallbackId) {
        if (json == null) {
            return null;
        }
        String id = LootJson.str(json, "id");
        if (id == null) {
            id = fallbackId;
        }
        String displayName = LootJson.str(json, "display_name");
        long resetSeconds = LootJson.longOr(json, "reset_seconds", 0L);
        boolean global = LootJson.boolOr(json, "global", false);
        ResetMode resetMode = ResetMode.parse(LootJson.str(json, "reset_mode"));
        if (resetMode == null) {
            // 兼容旧配置：没有 reset_mode 时按 reset_seconds 推导
            resetMode = modeFromSeconds(resetSeconds);
        }
        try {
            List<LootNode> nodes = new ArrayList<>();
            collectRootNodes(json, "loot_list", nodes);
            return new LootTable(id, nodes, displayName, resetSeconds, global, resetMode, readAutoBind(json));
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 战利品表 {} 解析失败，已回退为最小表：{}", id, e.toString());
            return new LootTable(id, List.of(), displayName, resetSeconds, global, resetMode);
        }
    }

    /** 读取 {@code auto_bind}：数组或逗号分隔字符串都接受（坏项跳过）。 */
    private static List<String> readAutoBind(JsonObject json) {
        JsonElement element = json.get("auto_bind");
        if (element == null || element.isJsonNull()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                if (child != null && child.isJsonPrimitive()) {
                    out.add(child.getAsString());
                }
            }
        } else if (element.isJsonPrimitive()) {
            out.addAll(parseBindTargets(element.getAsString()));
        }
        return out;
    }

    /**
     * @param id 表 id
     * @return 最小合法表（空 loot_list）
     */
    public static LootTable defaults(String id) {
        return new LootTable(id, List.of());
    }

    /**
     * 生成默认配置里的示例表 JSON（{@code example} 表）。
     *
     * <p>示例里带上 {@code display_name} 与 {@code reset_seconds}，让管理员第一次打开
     * {@code loot/tables.json} 就知道这两个字段怎么用（用户 m01413 第 5 条：标题要可配置、
     * 要有冷却间隔）。</p>
     *
     * <p><b>0.6.23（反馈 21）</b>：示例里不再带 {@code command} 掉落（原来是
     * {@code say %player% 摸到了战利品}）——新地图第一次开箱就被一条全服聊天暴露，
     * 用户反馈这并不是他们想要的默认体验。管理员仍可自己加 kind=command 的词条。</p>
     *
     * @return JSON 对象
     */
    public static JsonObject explicitExampleTableJson() {
        LootCollection main = new LootCollection("main", 100.0D, 1, 3, false, List.of(
                LootEntry.item("minecraft:bread", 1, 2, 100.0D),
                LootEntry.item("minecraft:iron_ingot", 1, 3, 50.0D),
                LootEntry.currency(10L, 20L, 100.0D)));
        LootCollection treasure = new LootCollection("treasure", 15.0D, 1, 1, false, List.of(
                LootEntry.item("minecraft:diamond", 1, 1, 40.0D)));
        return new LootTable("example", List.of(main, treasure), "示例补给箱", 600L, false).toJson();
    }

    /**
     * 生成指定 id 的默认表 JSON（最小合法表）。
     *
     * @param id 表 id
     * @return JSON 对象
     */
    public static JsonObject defaultJson(String id) {
        return defaults(id).toJson();
    }

    private static void collectRootNodes(JsonObject json, String key, List<LootNode> out) {
        JsonArray array = LootJson.array(json, key);
        if (array == null) {
            return;
        }
        for (JsonElement element : array) {
            if (element == null || !element.isJsonObject()) {
                continue;
            }
            LootNode node = LootCollection.parseChild(element.getAsJsonObject(), 0);
            if (node != null) {
                out.add(node);
            }
        }
    }

    private static void collectEntries(LootTable table, List<LootEntry> out) {
        for (LootNode node : table.lootList()) {
            if (node instanceof LootEntry entry) {
                out.add(entry);
            } else if (node instanceof LootCollection collection) {
                out.addAll(collection.leafEntries());
            }
        }
    }

    private static int countCollections(List<LootNode> nodes) {
        int count = 0;
        for (LootNode node : nodes) {
            if (node instanceof LootCollection collection) {
                count++;
                count += countCollections(collection.lootList());
            }
        }
        return count;
    }
}
