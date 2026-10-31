package com.deltanexus.system.bullet;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 子弹分级配置（W7 模块四「子弹分级 / 混合弹夹 / 逐发等级」）。
 *
 * <p>配置文件：{@code config/deltanexus/ballistic/bullets.json}（与 W6-A 弹甲配置同目录，
 * 沿用 {@link ConfigPaths.Module#BALLISTIC}，Web 编辑器的 ballistic 模块白名单自动覆盖）。</p>
 *
 * <pre>{@code
 * {
 *   "version": 1,
 *   "default_level": 1,
 *   "default_armor_level": 0,
 *   "headshot_multiplier": 1.5,
 *   "limb_multiplier": 0.75,
 *   "tiers": [
 *     { "id": "tier_1", "level": 1, "armor_penetration": 10.0,
 *       "armor_damage_multiplier": 0.5, "flesh_damage_multiplier": 0.6,
 *       "items": ["tacz:ammo"], "tags": [] }
 *   ],
 *   "matrix": [
 *     { "ammo_level": 1, "armor_level": 1, "flesh_multiplier": 0.6, "armor_damage_multiplier": 1.67 }
 *   ]
 * }
 * }</pre>
 *
 * <p><b>等级与子弹 id 解耦</b>：{@code tiers[].items}/{@code tags} 只决定「未写 NBT 等级的普通弹药」
 * 的默认等级；逐发等级由 {@link BulletAmmoNbt} 写在弹药物品 NBT 上，装进弹匣后记录在枪械 NBT 里。</p>
 *
 * <p><b>伤害矩阵</b>（{@code matrix}）：稀疏覆盖表，key =（弹药等级, 护甲等级）。
 * 未配置时按等级差 {@code delta = ammoLevel - armorLevel} 走内置规则：</p>
 * <table border="1">
 *   <caption>默认等级差规则</caption>
 *   <tr><th>delta</th><th>肉伤倍率</th><th>护甲伤害倍率</th><th>含义</th></tr>
 *   <tr><td>≥ 2</td><td>1.00</td><td>1.00</td><td>高级弹打低级甲（完全穿透）</td></tr>
 *   <tr><td>1</td><td>0.90</td><td>1.00</td><td>略高一级</td></tr>
 *   <tr><td>0</td><td>0.60</td><td>1.67</td><td>同级弹打同级甲（部分穿透）</td></tr>
 *   <tr><td>-1</td><td>0.35</td><td>2.00</td><td>低级弹打高级甲（被挡，钝击+吃耐久）</td></tr>
 *   <tr><td>≤ -2</td><td>0.20</td><td>2.67</td><td>远低于护甲等级</td></tr>
 * </table>
 * <p>弹药等级 ≤ 0 或目标身上没有可识别护甲时视为「打肉体」：肉伤倍率 1.0、不产生护甲伤害。</p>
 *
 * <p>容错：JSON 缺失/损坏/字段非法 → 该条规则按「未配置」处理并回落内置默认，任何情况下不抛异常；
 * 配置缓存为 volatile 快照，{@link #reload()} 热重载。</p>
 *
 * <p>纯逻辑（不触碰 Minecraft 类），GameTest 可注入临时目录（{@link #load(Path)}）。</p>
 */
public final class BulletConfig {

    /** 子弹配置文件（位于 ballistic 模块目录）。 */
    public static final String BULLETS_FILE = "bullets.json";

    /** 默认等级（未匹配任何等级定义时的弹药等级）。 */
    public static final int DEFAULT_LEVEL = 1;

    /** 默认护甲等级（0 = 视作无甲，直接打肉体）。 */
    public static final int DEFAULT_ARMOR_LEVEL = 0;

    /** 默认爆头倍率（与 W6-A 规则保持一致）。 */
    public static final double DEFAULT_HEADSHOT_MULTIPLIER = 1.5D;

    /** 默认四肢倍率（与 W6-A 规则保持一致）。 */
    public static final double DEFAULT_LIMB_MULTIPLIER = 0.75D;

    /** 默认等级上限（矩阵表宽 = 等级上限 + 1）。 */
    public static final int DEFAULT_MAX_LEVEL = 6;

    /** 默认是否在弹药 tooltip 显示等级（W7 收尾：用户可配置，默认显示）。 */
    public static final boolean DEFAULT_TIER_TOOLTIP_ENABLED = true;

    /** 默认等级 tooltip 文本格式（{@code %s} = 等级，如 {@code 1级弹}）。 */
    public static final String DEFAULT_TIER_TOOLTIP_FORMAT = "%s级弹";

    /** 默认压弹时长倍率（W10：单发装填耗时 = 换弹时长 ÷ 弹容量 × 本倍率）。 */
    public static final double DEFAULT_RELOAD_TIME_MULTIPLIER = 1.0D;

    /** 压弹时长倍率上限（防止配置手滑把压弹拖到不可玩）。 */
    public static final double MAX_RELOAD_TIME_MULTIPLIER = 20.0D;

    /** 默认长按换弹键阈值（毫秒）：达到后打开等级轮盘，短按直接换弹。 */
    public static final int DEFAULT_RELOAD_KEY_HOLD_MS = 300;

    /** 长按阈值下限（毫秒）。 */
    public static final int MIN_RELOAD_KEY_HOLD_MS = 100;

    /** 长按阈值上限（毫秒）。 */
    public static final int MAX_RELOAD_KEY_HOLD_MS = 2000;

    private static final Gson PRETTY_GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private static final Object LOCK = new Object();
    private static volatile BulletConfig instance;

    private final Path sourceDir;
    private final int defaultLevel;
    private final int defaultArmorLevel;
    private final double headshotMultiplier;
    private final double limbMultiplier;
    private final int maxLevel;
    /** 是否在弹药 tooltip 显示等级（用户可配置）。 */
    private final boolean tierTooltipEnabled;
    /** 等级 tooltip 格式，{@code %s} 替换为等级数字。 */
    private final String tierTooltipFormat;
    private final List<BulletTier> tiers;
    /** 等级 → 定义（重复等级取先出现者）。 */
    private final Map<Integer, BulletTier> byLevel;
    /**
     * 物品 id（小写）→ 该物品的等级定义列表（按配置顺序）。
     *
     * <p>W13 #7（用户反馈「每个弹种的每个等级都要独立倍率」）：同一等级允许出现多条 tier，
     * 用 {@code items[]} 区分弹种；本表让 {@link #tierFor(String, int)} 能按「弹药物品」定位数值。</p>
     */
    private final Map<String, List<BulletTier>> byItem;
    /** 矩阵覆盖：key = (ammoLevel << 8) | armorLevel。 */
    private final Map<Integer, MatrixEntry> matrix;
    /** 压弹时长倍率（W10）。 */
    private final double reloadTimeMultiplier;
    /** 长按 R 键阈值（毫秒，W10）。 */
    private final int reloadKeyHoldMs;
    /** 原版/无 NBT 弹药的等级映射（W10：物品 id 小写 → 等级），空 = 走旧逻辑。 */
    private final Map<String, Integer> vanillaAmmoLevels;

    private BulletConfig(Path sourceDir, int defaultLevel, int defaultArmorLevel,
                         double headshotMultiplier, double limbMultiplier, int maxLevel,
                         boolean tierTooltipEnabled, String tierTooltipFormat,
                         List<BulletTier> tiers, Map<Integer, MatrixEntry> matrix,
                         double reloadTimeMultiplier, int reloadKeyHoldMs,
                         Map<String, Integer> vanillaAmmoLevels) {
        this.sourceDir = sourceDir;
        this.defaultLevel = BulletTier.clampLevel(defaultLevel);
        this.defaultArmorLevel = Math.max(0, defaultArmorLevel);
        this.headshotMultiplier = BulletTier.clampStat(headshotMultiplier);
        this.limbMultiplier = BulletTier.clampStat(limbMultiplier);
        this.maxLevel = Math.max(BulletTier.MIN_LEVEL, maxLevel);
        this.tierTooltipEnabled = tierTooltipEnabled;
        this.tierTooltipFormat = normalizeTooltipFormat(tierTooltipFormat);
        this.tiers = tiers == null ? List.of() : List.copyOf(tiers);
        Map<Integer, BulletTier> map = new HashMap<>();
        for (BulletTier tier : this.tiers) {
            map.putIfAbsent(tier.level(), tier);
        }
        this.byLevel = Collections.unmodifiableMap(map);
        // W13 #7：物品 id → 等级定义列表（同一物品可有多条 tier，同一等级也可被多个物品共用）
        Map<String, List<BulletTier>> itemMap = new HashMap<>();
        for (BulletTier tier : this.tiers) {
            for (String item : tier.items()) {
                String itemKey = normalizeItemId(item);
                if (itemKey.isEmpty()) {
                    continue;
                }
                itemMap.computeIfAbsent(itemKey, k -> new ArrayList<>()).add(tier);
            }
        }
        itemMap.replaceAll((k, v) -> Collections.unmodifiableList(v));
        this.byItem = Collections.unmodifiableMap(itemMap);
        this.matrix = matrix == null ? Map.of() : Map.copyOf(matrix);
        this.reloadTimeMultiplier = clampReloadMultiplier(reloadTimeMultiplier);
        this.reloadKeyHoldMs = clampHoldMs(reloadKeyHoldMs);
        Map<String, Integer> vanilla = new HashMap<>();
        if (vanillaAmmoLevels != null) {
            for (Map.Entry<String, Integer> entry : vanillaAmmoLevels.entrySet()) {
                if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null) {
                    continue;
                }
                int clamped = Math.min(this.maxLevel, BulletTier.clampLevel(entry.getValue()));
                vanilla.put(entry.getKey().trim().toLowerCase(Locale.ROOT), clamped);
            }
        }
        this.vanillaAmmoLevels = Collections.unmodifiableMap(vanilla);
    }

    // ------------------------------------------------------------------
    // 装载 / 路径
    // ------------------------------------------------------------------

    /** 标准目录：{@code config/deltanexus/ballistic/}（与 W6-A 弹甲配置同目录）。 */
    public static Path standardDir() {
        return ConfigPaths.standard().dir(ConfigPaths.Module.BALLISTIC);
    }

    /** 当前配置快照（首次调用懒加载标准目录并补写默认文件）。 */
    public static BulletConfig get() {
        BulletConfig current = instance;
        if (current != null) {
            return current;
        }
        synchronized (LOCK) {
            if (instance == null) {
                instance = loadLocked(standardDir(), true);
            }
            return instance;
        }
    }

    /** 从指定目录装载（不写默认文件；供 GameTest 注入临时目录）。 */
    public static BulletConfig load(Path baseDir) {
        return loadLocked(baseDir == null ? standardDir() : baseDir, false);
    }

    /** 从标准目录热重载（{@code /dn reload}、Web 保存后调用）。 */
    public static BulletConfig reload() {
        return loadLocked(standardDir(), false);
    }

    private static BulletConfig loadLocked(Path baseDir, boolean writeDefault) {
        Path dir = baseDir == null ? standardDir() : baseDir;
        synchronized (LOCK) {
            try {
                if (writeDefault) {
                    writeDefaultIfMissing(dir);
                }
                JsonObject json = JsonConfigWriter.readJson(dir.resolve(BULLETS_FILE));
                BulletConfig loaded = parse(dir, json);
                instance = loaded;
                return loaded;
            } catch (RuntimeException e) {
                DeltaNexus.LOGGER.warn("[DN] 子弹分级配置装载失败，回落内置默认值：{}", e.toString());
                BulletConfig fallback = defaults(dir);
                instance = fallback;
                return fallback;
            }
        }
    }

    /** 解析配置（{@code null} → 全默认）。 */
    static BulletConfig parse(Path dir, JsonObject json) {
        if (json == null) {
            return defaults(dir);
        }
        List<BulletTier> tiers = new ArrayList<>();
        if (json.has("tiers") && json.get("tiers").isJsonArray()) {
            for (JsonElement element : json.getAsJsonArray("tiers")) {
                if (element != null && element.isJsonObject()) {
                    tiers.add(BulletTier.fromJson(element.getAsJsonObject()));
                }
            }
        }
        if (tiers.isEmpty()) {
            tiers.addAll(defaultTiers());
        }
        int maxLevel = DEFAULT_MAX_LEVEL;
        for (BulletTier tier : tiers) {
            maxLevel = Math.max(maxLevel, tier.level());
        }
        Map<Integer, MatrixEntry> matrix = new HashMap<>();
        if (json.has("matrix") && json.get("matrix").isJsonArray()) {
            for (JsonElement element : json.getAsJsonArray("matrix")) {
                if (element != null && element.isJsonObject()) {
                    MatrixEntry entry = MatrixEntry.fromJson(element.getAsJsonObject());
                    if (entry != null) {
                        matrix.put(key(entry.ammoLevel(), entry.armorLevel()), entry);
                    }
                }
            }
        }
        return new BulletConfig(dir,
                BulletTier.intOr(json, "default_level", DEFAULT_LEVEL),
                Math.max(0, BulletTier.intOr(json, "default_armor_level", DEFAULT_ARMOR_LEVEL)),
                BulletTier.doubleOr(json, "headshot_multiplier", DEFAULT_HEADSHOT_MULTIPLIER),
                BulletTier.doubleOr(json, "limb_multiplier", DEFAULT_LIMB_MULTIPLIER),
                maxLevel,
                boolOr(json, "tier_tooltip_enabled", DEFAULT_TIER_TOOLTIP_ENABLED),
                stringOr(json, "tier_tooltip_format", DEFAULT_TIER_TOOLTIP_FORMAT),
                tiers,
                matrix,
                BulletTier.doubleOr(json, "reload_time_multiplier", DEFAULT_RELOAD_TIME_MULTIPLIER),
                BulletTier.intOr(json, "reload_key_hold_ms", DEFAULT_RELOAD_KEY_HOLD_MS),
                parseVanillaAmmoLevels(json));
    }

    /**
     * 解析 {@code vanilla_ammo_levels}（W10）：{@code 物品 id → 等级}。
     *
     * <p>缺失/类型不符/单条非法一律跳过；等级由构造函数夹到 {@code [1, maxLevel]}。
     * 默认空对象 = 保持旧行为（{@code tiers[].items/tags} 匹配，未命中回落
     * {@link #defaultLevel()}，其默认值即 1 级）。</p>
     */
    private static Map<String, Integer> parseVanillaAmmoLevels(JsonObject json) {
        Map<String, Integer> levels = new HashMap<>();
        try {
            if (json == null || !json.has("vanilla_ammo_levels")
                    || !json.get("vanilla_ammo_levels").isJsonObject()) {
                return levels;
            }
            for (Map.Entry<String, JsonElement> entry
                    : json.getAsJsonObject("vanilla_ammo_levels").entrySet()) {
                if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null
                        || !entry.getValue().isJsonPrimitive()) {
                    continue;
                }
                levels.put(entry.getKey(), entry.getValue().getAsInt());
            }
        } catch (RuntimeException ignored) {
            // 非法映射整体按空表处理（等价旧行为）
        }
        return levels;
    }

    /** 压弹时长倍率夹到 {@code [0, MAX_RELOAD_TIME_MULTIPLIER]}；非数值回落 1.0。 */
    private static double clampReloadMultiplier(double multiplier) {
        if (!Double.isFinite(multiplier)) {
            return DEFAULT_RELOAD_TIME_MULTIPLIER;
        }
        return Math.max(0.0D, Math.min(MAX_RELOAD_TIME_MULTIPLIER, multiplier));
    }

    /** 长按阈值夹到 {@code [MIN_RELOAD_KEY_HOLD_MS, MAX_RELOAD_KEY_HOLD_MS]}。 */
    private static int clampHoldMs(int holdMs) {
        return Math.max(MIN_RELOAD_KEY_HOLD_MS, Math.min(MAX_RELOAD_KEY_HOLD_MS, holdMs));
    }

    private static BulletConfig defaults(Path dir) {
        return new BulletConfig(dir, DEFAULT_LEVEL, DEFAULT_ARMOR_LEVEL,
                DEFAULT_HEADSHOT_MULTIPLIER, DEFAULT_LIMB_MULTIPLIER, DEFAULT_MAX_LEVEL,
                DEFAULT_TIER_TOOLTIP_ENABLED, DEFAULT_TIER_TOOLTIP_FORMAT,
                defaultTiers(), defaultMatrix(),
                DEFAULT_RELOAD_TIME_MULTIPLIER, DEFAULT_RELOAD_KEY_HOLD_MS, Map.of());
    }

    /** 读取布尔字段（缺失/类型不符 → 默认值）。 */
    private static boolean boolOr(JsonObject json, String key, boolean fallback) {
        try {
            if (json != null && json.has(key) && json.get(key).isJsonPrimitive()) {
                return json.get(key).getAsBoolean();
            }
        } catch (RuntimeException ignored) {
            // 非法值回落默认
        }
        return fallback;
    }

    /** 读取字符串字段（缺失/空白 → 默认值）。 */
    private static String stringOr(JsonObject json, String key, String fallback) {
        try {
            if (json != null && json.has(key) && json.get(key).isJsonPrimitive()) {
                String value = json.get(key).getAsString();
                if (value != null && !value.isBlank()) {
                    return value;
                }
            }
        } catch (RuntimeException ignored) {
            // 非法值回落默认
        }
        return fallback;
    }

    /** tooltip 格式兜底：空白/不含 {@code %s} 时补成默认格式，避免展示为空。 */
    private static String normalizeTooltipFormat(String format) {
        if (format == null || format.isBlank()) {
            return DEFAULT_TIER_TOOLTIP_FORMAT;
        }
        String trimmed = format.trim();
        return trimmed.contains("%s") ? trimmed : trimmed + " %s";
    }

    /**
     * 默认等级表：1..{@value #DEFAULT_MAX_LEVEL} 级。
     *
     * <p>数值为<b>倍率</b>（× 本次命中的枪械基础伤害）：穿透 {@code 10×级}、
     * 护甲伤害倍率 {@code 0.5+0.1×(级-1)}、肉伤倍率 {@code 0.6+0.1×(级-1)}。</p>
     */
    public static List<BulletTier> defaultTiers() {
        List<BulletTier> tiers = new ArrayList<>();
        for (int level = BulletTier.MIN_LEVEL; level <= DEFAULT_MAX_LEVEL; level++) {
            tiers.add(new BulletTier("tier_" + level, level, 10.0D * level,
                    BulletTier.defaultArmorDamageMultiplier(level),
                    BulletTier.defaultFleshDamageMultiplier(level),
                    List.of("tacz:ammo"), List.of()));
        }
        return Collections.unmodifiableList(tiers);
    }

    /** 默认矩阵：1..6 级弹药 × 1..6 级护甲，按等级差规则生成。 */
    public static Map<Integer, MatrixEntry> defaultMatrix() {
        Map<Integer, MatrixEntry> matrix = new HashMap<>();
        for (int ammo = BulletTier.MIN_LEVEL; ammo <= DEFAULT_MAX_LEVEL; ammo++) {
            for (int armor = BulletTier.MIN_LEVEL; armor <= DEFAULT_MAX_LEVEL; armor++) {
                int delta = ammo - armor;
                double flesh;
                double armorDamage;
                if (delta >= 2) {
                    flesh = 1.00D;
                    armorDamage = 1.00D;
                } else if (delta == 1) {
                    flesh = 0.90D;
                    armorDamage = 1.00D;
                } else if (delta == 0) {
                    flesh = 0.60D;
                    armorDamage = 1.67D;
                } else if (delta == -1) {
                    flesh = 0.35D;
                    armorDamage = 2.00D;
                } else {
                    flesh = 0.20D;
                    armorDamage = 2.67D;
                }
                matrix.put(key(ammo, armor), new MatrixEntry(ammo, armor, flesh, armorDamage));
            }
        }
        return Collections.unmodifiableMap(matrix);
    }

    // ------------------------------------------------------------------
    // 写默认 / 热重载
    // ------------------------------------------------------------------

    /** 标准目录下补齐缺失的 {@code bullets.json}（已存在则跳过）。 */
    public static void writeDefaultIfMissing() {
        writeDefaultIfMissing(standardDir());
    }

    /** 在指定目录补齐 {@code bullets.json}（已存在则跳过，展开格式写入）。 */
    public static void writeDefaultIfMissing(Path baseDir) {
        Path dir = baseDir == null ? standardDir() : baseDir;
        Path file = dir.resolve(BULLETS_FILE);
        if (Files.exists(file)) {
            return;
        }
        try {
            Files.createDirectories(dir);
            Files.writeString(file, PRETTY_GSON.toJson(defaultJson()) + System.lineSeparator(),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 子弹分级默认配置写入失败 {}：{}", file, e.toString());
        }
    }

    /** 默认配置文件内容（{@code tiers} + 6×6 {@code matrix}）。 */
    public static JsonObject defaultJson() {
        JsonObject json = new JsonObject();
        json.addProperty("version", 1);
        json.addProperty("default_level", DEFAULT_LEVEL);
        json.addProperty("default_armor_level", DEFAULT_ARMOR_LEVEL);
        json.addProperty("headshot_multiplier", DEFAULT_HEADSHOT_MULTIPLIER);
        json.addProperty("limb_multiplier", DEFAULT_LIMB_MULTIPLIER);
        json.addProperty("tier_tooltip_enabled", DEFAULT_TIER_TOOLTIP_ENABLED);
        json.addProperty("tier_tooltip_format", DEFAULT_TIER_TOOLTIP_FORMAT);
        // W10：压弹时长倍率（单发装填耗时 = 换弹时长 ÷ 弹容量 × 该倍率）
        json.addProperty("reload_time_multiplier", DEFAULT_RELOAD_TIME_MULTIPLIER);
        // W10：长按换弹键阈值（毫秒，达到后打开等级轮盘）
        json.addProperty("reload_key_hold_ms", DEFAULT_RELOAD_KEY_HOLD_MS);
        // W10：无 NBT 等级的原版弹药映射（物品 id → 等级）；默认空 = 全部按 1 级
        json.add("vanilla_ammo_levels", new JsonObject());
        JsonArray tierArray = new JsonArray();
        for (BulletTier tier : defaultTiers()) {
            tierArray.add(tier.toJson());
        }
        json.add("tiers", tierArray);
        JsonArray matrixArray = new JsonArray();
        Map<Integer, MatrixEntry> matrix = defaultMatrix();
        for (int ammo = BulletTier.MIN_LEVEL; ammo <= DEFAULT_MAX_LEVEL; ammo++) {
            for (int armor = BulletTier.MIN_LEVEL; armor <= DEFAULT_MAX_LEVEL; armor++) {
                MatrixEntry entry = matrix.get(key(ammo, armor));
                if (entry != null) {
                    matrixArray.add(entry.toJson());
                }
            }
        }
        json.add("matrix", matrixArray);
        return json;
    }

    /** 测试用：清空缓存快照。 */
    public static void clearForTests() {
        synchronized (LOCK) {
            instance = null;
        }
    }

    // ------------------------------------------------------------------
    // 只读访问
    // ------------------------------------------------------------------

    /** 配置来源目录。 */
    public Path sourceDir() {
        return sourceDir;
    }

    /** 全部等级定义（不可变）。 */
    public List<BulletTier> tiers() {
        return tiers;
    }

    /** 未匹配/未写 NBT 时的默认等级。 */
    public int defaultLevel() {
        return defaultLevel;
    }

    /** 未识别护甲时的默认护甲等级。 */
    public int defaultArmorLevel() {
        return defaultArmorLevel;
    }

    /** 爆头倍率。 */
    public double headshotMultiplier() {
        return headshotMultiplier;
    }

    /** 四肢倍率。 */
    public double limbMultiplier() {
        return limbMultiplier;
    }

    /** 配置里出现的最大等级（矩阵/等级表宽度）。 */
    public int maxLevel() {
        return maxLevel;
    }

    /** 是否在弹药 tooltip 显示等级（用户可配置）。 */
    public boolean tierTooltipEnabled() {
        return tierTooltipEnabled;
    }

    /** 弹药等级 tooltip 格式（{@code %s} 为等级数字）。 */
    public String tierTooltipFormat() {
        return tierTooltipFormat;
    }

    /**
     * 生成某等级的 tooltip 文本。
     *
     * @param level 弹药等级
     * @return 形如 {@code 3级弹}；格式不含 {@code %s} 时追加在末尾
     */
    public String tierTooltipText(int level) {
        return tierTooltipFormat.replace("%s", Integer.toString(level));
    }

    /** 按等级取定义（缺失时返回按等级生成的默认定义，永不 {@code null}）。 */
    public BulletTier tierByLevel(int level) {
        int clamped = BulletTier.clampLevel(level);
        BulletTier tier = byLevel.get(clamped);
        return tier != null ? tier : BulletTier.defaultTier(clamped);
    }

    /**
     * 按「弹种（弹药物品 id）× 等级」取定义（W13 #7：每个弹种的每个等级都是独立倍率）。
     *
     * <p>回退链：精确 {@code (itemId, level)} → 该物品的默认等级（{@link #defaultLevelOf(String, Set)}）
     * → 按等级全局第一条（{@link #tierByLevel(int)}，旧语义）。旧配置（tiers 未写 {@code items}
     * 或同一等级只有一条）行为完全不变，且永不返回 {@code null}。</p>
     *
     * @param itemId 弹药物品 id（如 {@code tacz:ammo_9mm}；{@code null}/空 = 只按等级，即旧行为）
     * @param level  弹药等级
     * @return 等级定义，永不为 {@code null}
     */
    public BulletTier tierFor(String itemId, int level) {
        int clamped = BulletTier.clampLevel(level);
        String itemKey = normalizeItemId(itemId);
        if (!itemKey.isEmpty()) {
            List<BulletTier> itemTiers = byItem.get(itemKey);
            if (itemTiers != null) {
                for (BulletTier tier : itemTiers) {
                    if (tier.level() == clamped) {
                        return tier;
                    }
                }
                int itemDefault = BulletTier.clampLevel(defaultLevelOf(itemId, null));
                for (BulletTier tier : itemTiers) {
                    if (tier.level() == itemDefault) {
                        return tier;
                    }
                }
            }
        }
        return tierByLevel(clamped);
    }

    /** 某弹种在配置里的全部等级定义（按配置顺序；未配置 → 空列表）。 */
    public List<BulletTier> tiersFor(String itemId) {
        List<BulletTier> itemTiers = byItem.get(normalizeItemId(itemId));
        return itemTiers == null ? List.of() : itemTiers;
    }

    /** 物品 id 规范化（trim + 小写）；{@code null} → {@code ""}。 */
    private static String normalizeItemId(String itemId) {
        return itemId == null ? "" : itemId.trim().toLowerCase(Locale.ROOT);
    }

    /** 压弹时长倍率（W10：单发装填耗时 = 换弹时长 ÷ 弹容量 × 本倍率）。 */
    public double reloadTimeMultiplier() {
        return reloadTimeMultiplier;
    }

    /** 长按 R 键阈值（毫秒，W10：达到后打开等级轮盘）。 */
    public int reloadKeyHoldMs() {
        return reloadKeyHoldMs;
    }

    /** 无 NBT 弹药等级映射（物品 id 小写 → 等级；不可变，可能为空）。 */
    public Map<String, Integer> vanillaAmmoLevels() {
        return vanillaAmmoLevels;
    }

    /**
     * 映射表里该物品的等级（W10）。
     *
     * @param itemId 物品 id（如 {@code minecraft:arrow}；大小写不敏感）
     * @return 映射等级；未配置返回 {@code 0}（调用方自行回落）
     */
    public int vanillaAmmoLevel(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return 0;
        }
        Integer level = vanillaAmmoLevels.get(itemId.trim().toLowerCase(Locale.ROOT));
        return level == null ? 0 : level;
    }

    /**
     * 未写逐发等级时的默认等级。
     *
     * <p>W10 起顺序为：{@code vanilla_ammo_levels}（物品 id 映射）→ {@code tiers[].items}
     * → {@code tiers[].tags} → {@link #defaultLevel()}（默认 1 级）。
     * 映射表默认空，因此旧配置行为完全不变。</p>
     *
     * @param itemId        物品 id（如 {@code tacz:ammo}），可为 {@code null}
     * @param tagLocations  物品标签（去掉 {@code #} 前缀的 location 字符串），可为 {@code null}
     * @return 默认等级（未命中 → {@link #defaultLevel()}）
     */
    public int defaultLevelOf(String itemId, Set<String> tagLocations) {
        int mapped = vanillaAmmoLevel(itemId);
        if (mapped > 0) {
            return mapped;
        }
        if (itemId != null && !itemId.isBlank()) {
            for (BulletTier tier : tiers) {
                for (String candidate : tier.items()) {
                    if (candidate.equalsIgnoreCase(itemId)) {
                        return tier.level();
                    }
                }
            }
        }
        if (tagLocations != null && !tagLocations.isEmpty()) {
            for (BulletTier tier : tiers) {
                for (String tag : tier.tags()) {
                    for (String location : tagLocations) {
                        if (tag.equalsIgnoreCase(location)) {
                            return tier.level();
                        }
                    }
                }
            }
        }
        return defaultLevel;
    }

    /** 矩阵覆盖项（无覆盖 → {@code null}）。 */
    public MatrixEntry matrixEntry(int ammoLevel, int armorLevel) {
        return matrix.get(key(ammoLevel, armorLevel));
    }

    /** 全部矩阵覆盖项（不可变）。 */
    public List<MatrixEntry> matrix() {
        return List.copyOf(matrix.values());
    }

    /**
     * 肉伤倍率（命中护甲时）。
     *
     * <p>{@code armorLevel <= 0} 视为打肉体 → 1.0；否则优先矩阵覆盖，未覆盖按等级差默认规则。</p>
     *
     * @param ammoLevel  弹药等级
     * @param armorLevel 目标护甲等级（0 = 无甲）
     * @return 倍率，恒 ≥0
     */
    public double fleshMultiplier(int ammoLevel, int armorLevel) {
        if (armorLevel <= 0) {
            return 1.0D;
        }
        MatrixEntry entry = matrixEntry(ammoLevel, armorLevel);
        if (entry != null) {
            return entry.fleshMultiplier();
        }
        int delta = ammoLevel - armorLevel;
        if (delta >= 2) {
            return 1.00D;
        }
        if (delta == 1) {
            return 0.90D;
        }
        if (delta == 0) {
            return 0.60D;
        }
        return delta == -1 ? 0.35D : 0.20D;
    }

    /**
     * 护甲伤害倍率（× 本次命中的基础伤害，再乘以子弹等级的 {@code armor_damage_multiplier} 与枪械基础伤害）。
     *
     * <p>{@code armorLevel <= 0} → 0（无甲不产生护甲伤害）。</p>
     *
     * @param ammoLevel  弹药等级
     * @param armorLevel 目标护甲等级
     * @return 倍率，恒 ≥0
     */
    public double armorDamageMultiplier(int ammoLevel, int armorLevel) {
        if (armorLevel <= 0) {
            return 0.0D;
        }
        MatrixEntry entry = matrixEntry(ammoLevel, armorLevel);
        if (entry != null) {
            return entry.armorDamageMultiplier();
        }
        int delta = ammoLevel - armorLevel;
        if (delta >= 1) {
            return 1.00D;
        }
        if (delta == 0) {
            return 1.67D;
        }
        return delta == -1 ? 2.00D : 2.67D;
    }

    private static int key(int ammoLevel, int armorLevel) {
        int armor = Math.max(0, Math.min(0xFF, armorLevel));
        return (BulletTier.clampLevel(ammoLevel) << 8) | armor;
    }

    /**
     * 伤害矩阵覆盖项。
     *
     * @param ammoLevel             弹药等级
     * @param armorLevel            护甲等级
     * @param fleshMultiplier       肉伤倍率
     * @param armorDamageMultiplier 护甲伤害倍率
     */
    public record MatrixEntry(int ammoLevel, int armorLevel, double fleshMultiplier,
                              double armorDamageMultiplier) {

        public MatrixEntry {
            ammoLevel = BulletTier.clampLevel(ammoLevel);
            armorLevel = Math.max(0, armorLevel);
            fleshMultiplier = BulletTier.clampStat(fleshMultiplier);
            armorDamageMultiplier = BulletTier.clampStat(armorDamageMultiplier);
        }

        /** 解析矩阵项（缺 {@code armor_damage_multiplier} 时兼容旧字段 {@code armor_damage}）。 */
        public static MatrixEntry fromJson(JsonObject json) {
            if (json == null || !json.has("ammo_level") || !json.has("armor_level")) {
                return null;
            }
            int ammoLevel = BulletTier.intOr(json, "ammo_level", BulletTier.MIN_LEVEL);
            int armorLevel = BulletTier.intOr(json, "armor_level", 1);
            double flesh = BulletTier.doubleOr(json, "flesh_multiplier", 1.0D);
            double armorDamage = BulletTier.doubleOr(json, "armor_damage_multiplier",
                    BulletTier.doubleOr(json, "armor_damage", 1.0D));
            return new MatrixEntry(ammoLevel, armorLevel, flesh, armorDamage);
        }

        /** 序列化。 */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("ammo_level", ammoLevel);
            json.addProperty("armor_level", armorLevel);
            json.addProperty("flesh_multiplier", fleshMultiplier);
            json.addProperty("armor_damage_multiplier", armorDamageMultiplier);
            return json;
        }
    }
}
