package com.deltanexus.system.loot;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import com.deltanexus.system.DeltaNexus;

/**
 * 战利品集合节点（0.6.0Beta W9，v3：PhatLoots 语义，可嵌套）。
 *
 * <p>两种抽取模式：</p>
 * <ul>
 *   <li>{@code roll_for_each = true}：遍历子项，每个子项按各自 {@code probability}
 *       <b>独立判定</b>是否发放；</li>
 *   <li>{@code roll_for_each = false}（默认）：先随机 {@code lower_number_of_loots ..
 *       upper_number_of_loots} 次，每次以子项 {@code probability} 为<b>权重</b>加权随机挑一个发放
 *       （允许重复）——这是 PhatLoots 的默认语义。</li>
 * </ul>
 *
 * <p>v3 JSON：</p>
 * <pre>{@code
 * {"type":"collection","name":"main","probability":100.0,
 *  "lower_number_of_loots":1,"upper_number_of_loots":3,"roll_for_each":false,
 *  "loot_list":[ ... ]}
 * }</pre>
 */
public record LootCollection(String name, double probability,
                             int lowerNumberOfLoots, int upperNumberOfLoots,
                             boolean rollForEach, List<LootNode> lootList)
        implements LootNode {

    /** 嵌套深度上限（防止手写 JSON 无限套娃）。 */
    public static final int MAX_DEPTH = 8;

    /** 单个集合子项数量上限。 */
    public static final int MAX_CHILDREN = 4096;

    /** 抽取次数上限（防止手写超大 upper_number_of_loots 卡服）。 */
    public static final int MAX_LOOTS = 4096;

    /** 默认抽取次数下界。 */
    public static final int DEFAULT_LOWER = 1;

    /** 默认抽取次数上界。 */
    public static final int DEFAULT_UPPER = 1;

    public LootCollection {
        name = name == null || name.isBlank() ? "collection" : name.trim();
        probability = LootJson.clamp(probability, 0.0D, 100.0D);
        lowerNumberOfLoots = LootJson.clamp(lowerNumberOfLoots, 0, MAX_LOOTS);
        upperNumberOfLoots = LootJson.clamp(upperNumberOfLoots, 0, MAX_LOOTS);
        if (lowerNumberOfLoots > upperNumberOfLoots) {
            // W13：手写 JSON 下界 > 上界时按「交换」归一（旧行为），而不是把上界抬到下界
            int swap = lowerNumberOfLoots;
            lowerNumberOfLoots = upperNumberOfLoots;
            upperNumberOfLoots = swap;
        }
        if (lootList == null) {
            lootList = List.of();
        } else {
            List<LootNode> kept = new ArrayList<>(Math.min(lootList.size(), MAX_CHILDREN));
            for (LootNode node : lootList) {
                if (node == null) {
                    continue;
                }
                if (kept.size() >= MAX_CHILDREN) {
                    DeltaNexus.LOGGER.warn("[DN] 战利品集合 {} 子项超过 {} 条，已截断",
                            name, MAX_CHILDREN);
                    break;
                }
                kept.add(node);
            }
            lootList = List.copyOf(kept);
        }
    }

    /** @return 概率百分比（0..100） */
    @Override
    public double probability() {
        return probability;
    }

    /** @return 展示名（集合名） */
    @Override
    public String displayName() {
        return name;
    }

    /**
     * @return 抽取次数下界
     */
    public int minLoots() {
        return lowerNumberOfLoots;
    }

    /**
     * @return 抽取次数上界
     */
    public int maxLoots() {
        return upperNumberOfLoots;
    }

    /**
     * @return 集合内全部叶子条目（递归，顺序稳定）
     */
    public List<LootEntry> leafEntries() {
        List<LootEntry> out = new ArrayList<>();
        collectLeaves(this, out);
        return List.copyOf(out);
    }

    /**
     * 按 v3 JSON 形状写回。
     *
     * @return JSON 对象
     */
    @Override
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("type", "collection");
        json.addProperty("name", name);
        json.addProperty("probability", probability);
        json.addProperty("lower_number_of_loots", lowerNumberOfLoots);
        json.addProperty("upper_number_of_loots", upperNumberOfLoots);
        json.addProperty("roll_for_each", rollForEach);
        JsonArray children = new JsonArray();
        for (LootNode node : lootList) {
            children.add(node.toJson());
        }
        json.add("loot_list", children);
        return json;
    }

    /**
     * 按 v3 JSON 解析集合（容错；同时兼容 v2 的 {@code entries}/{@code collections} 写法）。
     *
     * @param json  集合对象（null → null）
     * @param depth 当前嵌套深度（根为 0）
     * @return 集合；深度超限 / 非法返回 {@code null}
     */
    public static LootCollection fromJson(JsonObject json, int depth) {
        if (json == null) {
            return null;
        }
        if (depth > MAX_DEPTH) {
            DeltaNexus.LOGGER.warn("[DN] 战利品集合嵌套超过 {} 层，已跳过", MAX_DEPTH);
            return null;
        }
        try {
            String name = LootJson.str(json, "name");
            double probability = parseProbability(json);
            int lower = LootJson.intOr(json, "lower_number_of_loots",
                    LootJson.intOr(json, "min_loots", DEFAULT_LOWER));
            int upper = LootJson.intOr(json, "upper_number_of_loots",
                    LootJson.intOr(json, "max_loots", lower));
            boolean rollForEach = LootJson.boolOr(json, "roll_for_each", false);
            List<LootNode> children = new ArrayList<>();
            collectChildren(json, "loot_list", depth, children);
            collectChildren(json, "collections", depth, children);
            collectChildren(json, "entries", depth, children);
            return new LootCollection(name, probability, lower, upper, rollForEach, children);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 战利品集合解析失败，已跳过：{}", e.toString());
            return null;
        }
    }

    /**
     * 解析一个子节点（集合或叶子）。
     *
     * @param child 子节点对象（null → null）
     * @param depth 当前深度（本节点的父深度）
     * @return 节点；非法 {@code null}
     */
    public static LootNode parseChild(JsonObject child, int depth) {
        if (child == null) {
            return null;
        }
        String type = LootJson.str(child, "type");
        if (type == null) {
            type = LootJson.str(child, "kind");
        }
        if ("collection".equalsIgnoreCase(type)) {
            return fromJson(child, depth + 1);
        }
        if (type == null) {
            // 兼容 v1/v2：没有 type 字段时按关键字推断
            if (child.has("loot_list") || child.has("collections") || child.has("entries")
                    || child.has("min_loots") || child.has("lower_number_of_loots")) {
                return fromJson(child, depth + 1);
            }
            return LootEntry.fromJson(child);
        }
        return LootEntry.fromJson(child);
    }

    private static void collectChildren(JsonObject json, String key, int depth,
                                        List<LootNode> out) {
        JsonArray array = LootJson.array(json, key);
        if (array == null) {
            return;
        }
        for (com.google.gson.JsonElement element : array) {
            if (element == null || !element.isJsonObject()) {
                continue;
            }
            LootNode node = parseChild(element.getAsJsonObject(), depth);
            if (node != null) {
                out.add(node);
            }
        }
    }

    private static double parseProbability(JsonObject json) {
        if (json.has("probability")) {
            return LootJson.clamp(LootJson.doubleOr(json, "probability", 100.0D), 0.0D, 100.0D);
        }
        if (json.has("chance")) {
            return LootJson.clamp(LootJson.doubleOr(json, "chance", 1.0D) * 100.0D, 0.0D, 100.0D);
        }
        return 100.0D;
    }

    private static void collectLeaves(LootCollection collection, List<LootEntry> out) {
        for (LootNode node : collection.lootList()) {
            if (node instanceof LootEntry entry) {
                out.add(entry);
            } else if (node instanceof LootCollection nested) {
                collectLeaves(nested, out);
            }
        }
    }
}
