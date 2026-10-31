package com.deltanexus.system.ballistic;

import com.deltanexus.system.DeltaNexus;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 护甲分级（0.6.0Beta 模块六 §7.1）。
 *
 * <p>对应 {@code config/deltanexus/ballistic/armor_tiers.json} 中 {@code tiers[]} 的一个元素：</p>
 * <pre>{@code
 * { "id": "armor_2", "level": 2,
 *   "items": ["minecraft:iron_helmet", "..."],   // 物品 id 精确匹配
 *   "tags":  [],                                   // 物品标签匹配（可空）
 *   "head_multiplier": 1.0, "body_multiplier": 1.0, "limb_multiplier": 1.0 }
 * }</pre>
 *
 * <p>部位系数语义：{@code head/body/limb_multiplier} 是<b>护甲分级自身的部位系数</b>，
 * 默认 1.0（中性，不额外放大/缩小）；最终部位倍率 = 方案 rules.json 的
 * {@code headshot_multiplier}/{@code limb_multiplier} × 本分级对应系数。
 * 系数夹取到 [0, 10]，避免配置手滑把伤害清零或放大到不可控。</p>
 *
 * @param id              分级标识（缺省自动生成 {@code armor_<level>}）
 * @param level           分级数值（0..{@link #MAX_LEVEL}）
 * @param items           命中该分级的物品 id 列表（不可变，永不 null）
 * @param tags            命中该分级的物品标签列表（不可变，永不 null）
 * @param headMultiplier  头部伤害系数（默认 1.0）
 * @param bodyMultiplier  躯干伤害系数（默认 1.0）
 * @param limbMultiplier  四肢伤害系数（默认 1.0）
 */
public record ArmorTier(String id, int level, List<String> items, List<String> tags,
                        double headMultiplier, double bodyMultiplier, double limbMultiplier) {

    /** 分级最大值上限。 */
    public static final int MAX_LEVEL = 16;

    /** 部位系数默认值（中性）。 */
    public static final double DEFAULT_HEAD_MULTIPLIER = 1.0D;

    /** 部位系数默认值（中性）。 */
    public static final double DEFAULT_BODY_MULTIPLIER = 1.0D;

    /** 部位系数默认值（中性）。 */
    public static final double DEFAULT_LIMB_MULTIPLIER = 1.0D;

    /** 部位系数上限（防止配置手滑放大到不可控）。 */
    public static final double MAX_PART_MULTIPLIER = 10.0D;

    /** 规范化：id 空白回落 {@code armor_<level>}；level 夹取 [0, MAX_LEVEL]；系数夹取 [0, 10]。 */
    public ArmorTier {
        String safeId = id == null ? "" : id.trim();
        int safeLevel = clampLevel(level);
        if (safeId.isEmpty()) {
            safeId = "armor_" + safeLevel;
        }
        id = safeId;
        level = safeLevel;
        items = immutableStrings(items);
        tags = immutableStrings(tags);
        headMultiplier = clampMultiplier(headMultiplier);
        bodyMultiplier = clampMultiplier(bodyMultiplier);
        limbMultiplier = clampMultiplier(limbMultiplier);
    }

    /**
     * 解析单个分级对象（全容错）。
     *
     * <p>兼容方案文档简写：{@code "tier": 2} / {@code "name": "ballistic.tier.2"}（name 当 id 用）。
     * 缺失部位系数时用 1.0；整体失败仅 warn 并返回 {@code null}。</p>
     *
     * @param json 分级 JSON 对象；{@code null} 直接返回 {@code null}
     * @return 解析结果，失败返回 {@code null}
     */
    public static ArmorTier fromJson(JsonObject json) {
        if (json == null) {
            return null;
        }
        try {
            int level = clampLevel(intOr(json, "level", intOr(json, "tier", 0)));
            String id = strOr(json, "id", strOr(json, "name", null));
            return new ArmorTier(id, level, stringList(json, "items"), stringList(json, "tags"),
                    doubleOr(json, "head_multiplier", DEFAULT_HEAD_MULTIPLIER),
                    doubleOr(json, "body_multiplier", DEFAULT_BODY_MULTIPLIER),
                    doubleOr(json, "limb_multiplier", DEFAULT_LIMB_MULTIPLIER));
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 护甲分级解析失败，已跳过：{}", e.toString());
            return null;
        }
    }

    /** 写回 JSON（与 {@link #fromJson(JsonObject)} 形状一致，供 /dn ballistic 保存）。 */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("level", level);
        JsonArray itemArray = new JsonArray();
        for (String item : items) {
            itemArray.add(item);
        }
        json.add("items", itemArray);
        JsonArray tagArray = new JsonArray();
        for (String tag : tags) {
            tagArray.add(tag);
        }
        json.add("tags", tagArray);
        json.addProperty("head_multiplier", headMultiplier);
        json.addProperty("body_multiplier", bodyMultiplier);
        json.addProperty("limb_multiplier", limbMultiplier);
        return json;
    }

    /** 分级夹取：负数按 0，超过 {@link #MAX_LEVEL} 按上限。 */
    public static int clampLevel(int level) {
        return Math.max(0, Math.min(MAX_LEVEL, level));
    }

    /** 部位系数夹取到 [0, {@link #MAX_PART_MULTIPLIER}]；NaN/负值按 0。 */
    public static double clampMultiplier(double value) {
        if (Double.isNaN(value) || value < 0.0D) {
            return 0.0D;
        }
        return Math.min(MAX_PART_MULTIPLIER, value);
    }

    /** 过滤 null/空白项并转不可变列表；入参 null 返回空列表。 */
    private static List<String> immutableStrings(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>(raw.size());
        for (String value : raw) {
            if (value == null) {
                continue;
            }
            String trimmed = value.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return List.copyOf(result);
    }

    // ------------------------------------------------------------------
    // 容错读取工具（与 RaidDefinition / BombDefinition 同一套写法）
    // ------------------------------------------------------------------

    private static String strOr(JsonObject json, String key, String fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()) {
                String value = element.getAsString();
                if (value != null && !value.trim().isEmpty()) {
                    return value.trim();
                }
            }
        } catch (RuntimeException ignored) {
            // 类型不符按缺省处理
        }
        return fallback;
    }

    private static int intOr(JsonObject json, String key, int fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()) {
                return element.getAsInt();
            }
        } catch (RuntimeException ignored) {
            // 类型不符按缺省处理
        }
        return fallback;
    }

    private static double doubleOr(JsonObject json, String key, double fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()) {
                return element.getAsDouble();
            }
        } catch (RuntimeException ignored) {
            // 类型不符按缺省处理
        }
        return fallback;
    }

    private static List<String> stringList(JsonObject json, String key) {
        if (json == null) {
            return List.of();
        }
        try {
            JsonElement element = json.get(key);
            if (element == null || !element.isJsonArray()) {
                return List.of();
            }
            JsonArray array = element.getAsJsonArray();
            List<String> result = new ArrayList<>(array.size());
            for (JsonElement item : array) {
                if (item != null && item.isJsonPrimitive()) {
                    String value = item.getAsString();
                    if (value != null && !value.trim().isEmpty()) {
                        result.add(value.trim());
                    }
                }
            }
            return List.copyOf(result);
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }
}
