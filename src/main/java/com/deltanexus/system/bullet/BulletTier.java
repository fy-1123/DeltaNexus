package com.deltanexus.system.bullet;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 子弹等级定义（W7「子弹分级 / 混合弹夹 / 逐发等级」；W11 改为「× 枪械基础伤害」倍率）。
 *
 * <p>等级与子弹物品 id <b>解耦</b>：同一种 TACZ 弹药物品（{@code tacz:ammo}）可以携带任意等级，
 * 等级记录在每一发子弹的 NBT（{@link BulletAmmoNbt#TIER_TAG}）上，而不是物品 id 上。
 * 本记录描述「等级 → 数值」的一端，数值口径是<b>倍率</b>（用户反馈：应当基于当前枪械伤害的倍率，
 * 而不是固定值；固定值在 30 伤害的枪和 100 伤害的枪上表现完全不同）：</p>
 *
 * <ul>
 *   <li>{@code armorPenetration}：护甲穿透（用于按穿透/防护判定，供扩展公式使用，非倍率）；</li>
 *   <li>{@code armorDamageMultiplier}：护甲伤害倍率（× 本次命中的基础伤害，再 × 矩阵护甲倍率）；</li>
 *   <li>{@code fleshDamageMultiplier}：肉伤倍率（× 本次命中的基础伤害，再 × 矩阵肉伤倍率）。</li>
 * </ul>
 *
 * <p>{@code items}/{@code tags} 是可选的「默认等级映射」：未写 NBT 等级的普通弹药堆
 * （例如从创造模式/战利品里拿到的 TACZ 原版弹药）按这里的物品 id / 标签匹配取默认等级；
 * 一旦玩家手动切换等级或装填，逐发 NBT 优先于本映射。</p>
 *
 * <p><b>JSON 迁移</b>：旧版 {@code armor_damage}（基准护甲伤害）/ {@code flesh_damage}
 * （基准肉伤）两个绝对数值键仍然可读，分别按 {@code /3.0} 与 {@code /20.0} 折算成倍率
 * （这是旧默认值 3.0 / 20.0 对应的「1 倍」口径）；写成新文件时只输出新键，不再写旧键。</p>
 *
 * <p>纯逻辑（不触碰任何 Minecraft 类），可直接 GameTest。</p>
 *
 * @param id                    等级 id（管理端可读标识，如 {@code tier_3}）
 * @param level                 等级数值（1 起，{@link #MIN_LEVEL}..{@link #MAX_LEVEL}）
 * @param armorPenetration      护甲穿透（≥0）
 * @param armorDamageMultiplier 护甲伤害倍率（≥0）
 * @param fleshDamageMultiplier 肉伤倍率（≥0）
 * @param items                 默认等级映射的物品 id 列表（可为空）
 * @param tags                  默认等级映射的物品标签列表（可为空）
 */
public record BulletTier(String id, int level, double armorPenetration, double armorDamageMultiplier,
                         double fleshDamageMultiplier, List<String> items, List<String> tags) {

    /** 最低等级。 */
    public static final int MIN_LEVEL = 1;

    /** 最高等级（与弹甲分级 {@code AmmoTier.MAX_LEVEL} 对齐）。 */
    public static final int MAX_LEVEL = 16;

    /** 数值字段上限，防止异常配置把伤害放大到不可控。 */
    public static final double MAX_STAT = 1000.0D;

    /** 旧版「护甲伤害」键折算倍率时的除数（旧默认值 3.0 视为 1 倍）。 */
    public static final double LEGACY_ARMOR_DAMAGE_BASE = 3.0D;

    /** 旧版「肉伤」键折算倍率时的除数（旧默认值 20.0 视为 1 倍）。 */
    public static final double LEGACY_FLESH_DAMAGE_BASE = 20.0D;

    /**
     * 内置默认等级：穿透 {@code 10×级}、护甲伤害倍率 {@code 0.5+0.1×(级-1)}、
     * 肉伤倍率 {@code 0.6+0.1×(级-1)}。
     *
     * @param level 等级（自动夹取到 1..16）
     * @return 默认等级定义
     */
    public static BulletTier defaultTier(int level) {
        int lv = clampLevel(level);
        return new BulletTier("tier_" + lv, lv, 10.0D * lv,
                defaultArmorDamageMultiplier(lv), defaultFleshDamageMultiplier(lv),
                List.of(), List.of());
    }

    /** 默认护甲伤害倍率：{@code 0.5 + 0.1 × (level - 1)}。 */
    public static double defaultArmorDamageMultiplier(int level) {
        return 0.5D + 0.1D * (clampLevel(level) - 1);
    }

    /** 默认肉伤倍率：{@code 0.6 + 0.1 × (level - 1)}。 */
    public static double defaultFleshDamageMultiplier(int level) {
        return 0.6D + 0.1D * (clampLevel(level) - 1);
    }

    public BulletTier {
        id = id == null || id.isBlank() ? "tier_" + clampLevel(level) : id.trim();
        level = clampLevel(level);
        armorPenetration = clampStat(armorPenetration);
        armorDamageMultiplier = clampMultiplier(armorDamageMultiplier);
        fleshDamageMultiplier = clampMultiplier(fleshDamageMultiplier);
        items = copyList(items);
        tags = copyList(tags);
    }

    /**
     * 解析 JSON（字段全部可选，缺省回落默认值）。
     *
     * <p>键 {@code armor_damage_multiplier}/{@code flesh_damage_multiplier} 优先；
     * 缺失时读旧键 {@code armor_damage}/{@code flesh_damage} 并折算成倍率
     * （{@code /3.0}、{@code /20.0}，负值夹到 0），实现旧配置无痛迁移。</p>
     *
     * @param json 单个等级对象，{@code null} 视为 1 级默认
     * @return 解析结果，永不为 {@code null}
     */
    public static BulletTier fromJson(JsonObject json) {
        if (json == null) {
            return defaultTier(MIN_LEVEL);
        }
        int level = (int) doubleOr(json, "level", MIN_LEVEL);
        int clamped = clampLevel(level);
        String id = strOr(json, "id", "tier_" + clamped);
        double armorPenetration = doubleOr(json, "armor_penetration", 10.0D * clamped);
        double armorMultiplier = multiplierOr(json, "armor_damage_multiplier",
                "armor_damage", LEGACY_ARMOR_DAMAGE_BASE, defaultArmorDamageMultiplier(clamped));
        double fleshMultiplier = multiplierOr(json, "flesh_damage_multiplier",
                "flesh_damage", LEGACY_FLESH_DAMAGE_BASE, defaultFleshDamageMultiplier(clamped));
        return new BulletTier(id, level, armorPenetration, armorMultiplier, fleshMultiplier,
                stringList(json, "items"), stringList(json, "tags"));
    }

    /** 序列化为 JSON（写默认配置与 Web 保存共用；只写倍率新键，不再写旧键）。 */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("level", level);
        json.addProperty("armor_penetration", armorPenetration);
        json.addProperty("armor_damage_multiplier", armorDamageMultiplier);
        json.addProperty("flesh_damage_multiplier", fleshDamageMultiplier);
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
        return json;
    }

    /** 等级夹取：{@link #MIN_LEVEL}..{@link #MAX_LEVEL}。 */
    public static int clampLevel(int level) {
        if (level < MIN_LEVEL) {
            return MIN_LEVEL;
        }
        return Math.min(MAX_LEVEL, level);
    }

    /** 数值夹取：{@code NaN}/负值 → 0，超上限截断。 */
    public static double clampStat(double value) {
        if (Double.isNaN(value) || value < 0.0D) {
            return 0.0D;
        }
        return Math.min(MAX_STAT, value);
    }

    /** 倍率夹取：语义同 {@link #clampStat(double)}，单独命名便于调用点自解释。 */
    public static double clampMultiplier(double value) {
        return clampStat(value);
    }

    private static List<String> copyList(List<String> source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        List<String> copy = new ArrayList<>(source.size());
        for (String value : source) {
            if (value != null && !value.isBlank()) {
                copy.add(value.trim());
            }
        }
        return Collections.unmodifiableList(copy);
    }

    /**
     * 读倍率：新键优先；缺新键时读旧绝对数值键并按 {@code divisor} 折算；都没有 → 默认倍率。
     *
     * @param json       等级对象
     * @param key        新键（倍率）
     * @param legacyKey  旧键（绝对数值）
     * @param divisor    旧值 → 倍率的除数
     * @param fallback   新键与旧键都缺失时的默认倍率
     * @return 倍率（已夹取 ≥0）
     */
    private static double multiplierOr(JsonObject json, String key, String legacyKey,
                                       double divisor, double fallback) {
        if (json.has(key)) {
            return clampMultiplier(doubleOr(json, key, fallback));
        }
        if (json.has(legacyKey)) {
            double legacy = doubleOr(json, legacyKey, divisor);
            double converted = divisor <= 0.0D ? legacy : legacy / divisor;
            return clampMultiplier(converted);
        }
        return clampMultiplier(fallback);
    }

    /** 读取字符串数组（元素非字符串或空 → 跳过）。 */
    static List<String> stringList(JsonObject json, String key) {
        if (json == null || !json.has(key) || !json.get(key).isJsonArray()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        JsonArray array = json.getAsJsonArray(key);
        for (JsonElement element : array) {
            try {
                if (element != null && element.isJsonPrimitive()) {
                    String text = element.getAsString();
                    if (text != null && !text.isBlank()) {
                        result.add(text.trim());
                    }
                }
            } catch (RuntimeException ignored) {
                // 单条非法元素跳过，不影响整份配置
            }
        }
        return result;
    }

    /** 读取字符串（缺失/非法 → 默认值）。 */
    static String strOr(JsonObject json, String key, String fallback) {
        if (json == null || !json.has(key)) {
            return fallback;
        }
        try {
            String text = json.get(key).getAsString();
            return text == null || text.isBlank() ? fallback : text;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /** 读取 double（缺失/非法/NaN → 默认值）。 */
    static double doubleOr(JsonObject json, String key, double fallback) {
        if (json == null || !json.has(key)) {
            return fallback;
        }
        try {
            double value = json.get(key).getAsDouble();
            return Double.isNaN(value) || Double.isInfinite(value) ? fallback : value;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /** 读取 int（缺失/非法 → 默认值）。 */
    static int intOr(JsonObject json, String key, int fallback) {
        if (json == null || !json.has(key)) {
            return fallback;
        }
        try {
            return json.get(key).getAsInt();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /** 读取 boolean（缺失/非法 → 默认值）。 */
    static boolean boolOr(JsonObject json, String key, boolean fallback) {
        if (json == null || !json.has(key)) {
            return fallback;
        }
        try {
            return json.get(key).getAsBoolean();
        } catch (RuntimeException e) {
            return fallback;
        }
    }
}
