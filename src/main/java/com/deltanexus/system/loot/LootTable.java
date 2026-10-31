package com.deltanexus.system.loot;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.deltanexus.system.DeltaNexus;

/**
 * 战利品表（0.6.0Beta W12，v4：「只服务绑定方块」）。
 *
 * <p>一张表 = 一组顶层节点（{@link #lootList()}，通常是集合），<b>不再带任何触发语义</b>：</p>
 * <ul>
 *   <li>v3 的 {@code auto_loot} / {@code break_and_respawn} / {@code global} /
 *       {@code loot_conditions} / {@code triggers_default} 已全部删除，读旧配置时<b>静默忽略</b>；
 *   </li>
 *   <li>表只能通过世界存档绑定（{@link LootBinding}）挂到某个方块上，右键该方块打开
 *       54 格战利品容器界面逐格搜刮。</li>
 * </ul>
 *
 * <p>v4 JSON（{@code tables.<id>} 的内容，id 由 map 键给出）：</p>
 * <pre>{@code
 * {"loot_list":[ {"type":"collection", ...} ]}
 * }</pre>
 *
 * <p>兼容：v1 {@code entries[]}、v2 {@code collections[]} + 表级 {@code rolls} 仍会被迁移成
 * {@code loot_list}，首次写盘即 {@code version:4}。</p>
 */
public record LootTable(String id, List<LootNode> lootList) {

    /** 当前配置版本。 */
    public static final int VERSION = 4;

    /** 顶层节点数量上限。 */
    public static final int MAX_ROOT_NODES = 256;

    /** 每张表叶子条目上限。 */
    public static final int MAX_ENTRIES = 4096;

    public LootTable {
        id = id == null || id.isBlank() ? "unnamed" : id.trim();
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
     * @return JSON 对象
     */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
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
     * 按 v4 JSON 解析战利品表（容错；兼容 v1/v2 结构迁移）。
     *
     * <p>v3 遗留的 {@code auto_loot} / {@code break_and_respawn} / {@code global} /
     * {@code loot_conditions} / {@code triggers_default} 字段<b>只读不存</b>：
     * 旧配置可以正常加载，但触发语义被忽略，下次写盘时这些字段不再出现。</p>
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
        try {
            List<LootNode> nodes = new ArrayList<>();
            collectRootNodes(json, "loot_list", nodes);
            boolean hasExplicitLootList = !nodes.isEmpty();
            if (!hasExplicitLootList) {
                // v2：collections[]
                collectRootNodes(json, "collections", nodes);
            }
            int[] rolls = LootJson.intRange(json, "rolls", "min", "max");
            if (hasExplicitLootList) {
                // v4 表级不再有 rolls，读到的旧字段忽略
            } else if (!nodes.isEmpty()) {
                // v2：表级 rolls 只是「重复抽取」包装；rolls 为默认 1..1 时保持原集合结构，
                // 避免多套一层集合节点（迁移后集合数是可断言的稳定契约）
                int lower = Math.max(0, rolls == null ? 1 : rolls[0]);
                int upper = Math.max(lower, rolls == null ? 1 : rolls[1]);
                if (lower != 1 || upper != 1) {
                    nodes = List.of(new LootCollection("migrated", 100.0D, lower, upper, false, nodes));
                }
            } else {
                // v1：entries[] —— 旧语义是「每个条目独立按概率判定」，表级 rolls 直接合并进集合
                List<LootNode> entries = new ArrayList<>();
                collectRootNodes(json, "entries", entries);
                if (!entries.isEmpty()) {
                    int lower = Math.max(0, rolls == null ? 1 : rolls[0]);
                    int upper = Math.max(lower, rolls == null ? 1 : rolls[1]);
                    nodes.add(new LootCollection("legacy", 100.0D, lower, upper, true, entries));
                }
            }
            return new LootTable(id, nodes);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 战利品表 {} 解析失败，已回退为最小表：{}", id, e.toString());
            return new LootTable(id, List.of());
        }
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
     * @return JSON 对象
     */
    public static JsonObject explicitExampleTableJson() {
        LootCollection main = new LootCollection("main", 100.0D, 1, 3, false, List.of(
                LootEntry.item("minecraft:bread", 1, 2, 100.0D),
                LootEntry.item("minecraft:iron_ingot", 1, 3, 50.0D),
                LootEntry.currency(10L, 20L, 100.0D),
                LootEntry.command("say %player% 摸到了战利品", 10.0D)));
        LootCollection treasure = new LootCollection("treasure", 15.0D, 1, 1, false, List.of(
                LootEntry.item("minecraft:diamond", 1, 1, 40.0D)));
        return new LootTable("example", List.of(main, treasure)).toJson();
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
