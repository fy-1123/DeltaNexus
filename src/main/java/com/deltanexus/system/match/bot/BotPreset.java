package com.deltanexus.system.match.bot;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 人机预设（B14-B，用户 m21880）：一组「用哪个干员、什么难度、带多少人」的模板。
 *
 * <p><b>为什么要有预设而不是直接写进战局</b>：用户要求「管理员可以配置人机预设，每个对局还可以配置
 * 填充的人机预设池」——预设是<b>跨战局复用</b>的东西（同一套「重甲狙击手」可以被三个战局引用），
 * 而战局里只放一个<b>预设 id 池</b>。改预设 = 改所有引用它的战局，这是管理员想要的语义。</p>
 *
 * <p><b>难度是怎么实现的</b>：DFS 的人机难度不是实体上的字段，而是
 * {@code com.rzy.dealt_force_skills.ai.operative.OperativeSettings} 里那 12 个全局键
 * （{@code max_health} / {@code armor} / {@code attack_damage} / {@code damage_bonus} …）。
 * 全局键每 tick 会覆写所有实体，所以<b>不能</b>改全局配置来给一局单独调难度
 * （同时开两局会互相污染）。本类的 {@link #attributes()} 是「相对倍率」，
 * 由 {@link BotFillService} 在造完实体后直接写 {@code entity.getAttribute(...).setBaseValue(...)}，
 * 每个实体各自一份，互不影响。</p>
 *
 * <p><b>为什么难度用倍率而不是绝对值</b>：DFS 自己的 {@code operatives.*} 配置会被管理员按服务器
 * 整体调过；预设如果写死绝对值，服主调了 DFS 配置后人机全变成预设里的数字，等于把两套配置打架。
 * 倍率则永远「在服主调好的基础上」再放大/缩小，两层配置各管各的。</p>
 *
 * <p>本类零 MC 依赖（纯数据 + 纯函数），可直接在 GameTest 里构造与断言。</p>
 */
public final class BotPreset {

    /** 预设 id 的合法字符上限（进 JSON 键、进指令参数、进日志）。 */
    public static final int MAX_ID_LENGTH = 48;
    /** 单个预设一次最多带多少人机（防手滑写 999）。 */
    public static final int MAX_COUNT = 64;
    /** 权重上限（相对值，实际概率 = weight / 池内权重和）。 */
    public static final int MAX_WEIGHT = 1000;
    /** 难度倍率的合法区间（低于 0.05 等于不刷，高于 5 倍会让服务器卡死）。 */
    public static final double MIN_SCALE = 0.05D;
    public static final double MAX_SCALE = 5.0D;

    /** 预设 id（小写、去空白；进 JSON 与指令）。 */
    private final String id;
    /** 显示名（可为空 → 界面回落到 id）。 */
    private final String displayName;
    /** DFS 干员 id，形如 {@code dealt_force_skills:assault/d_wolf}；空白表示让 DFS 自己挑。 */
    private final String characterId;
    /** 一次填充带多少人（1..{@value #MAX_COUNT}）。 */
    private final int count;
    /** 池内被抽中的相对权重（1..{@value #MAX_WEIGHT}）。 */
    private final int weight;
    /** 相对难度倍率（{@link #MIN_SCALE}..{@link #MAX_SCALE}）。 */
    private final double difficultyScale;
    /** 额外的属性倍率覆盖（键 = DFS 属性名，值 = 倍率），空表表示只用 {@link #difficultyScale}。 */
    private final Map<String, Double> attributes;

    /**
     * 全参构造器（紧凑语义：全部字段在这里收敛到合法区间，绝不抛异常）。
     *
     * @param id              预设 id（null/空白 → 抛 {@link IllegalArgumentException}，因为无 id 无法被引用）
     * @param displayName     显示名（null → 空串）
     * @param characterId     DFS 干员 id（null → 空串，表示让 DFS 自己挑）
     * @param count           人数（夹 1..{@value #MAX_COUNT}）
     * @param weight          权重（夹 1..{@value #MAX_WEIGHT}）
     * @param difficultyScale 难度倍率（夹 {@link #MIN_SCALE}..{@link #MAX_SCALE}；非有限值回落 1.0）
     * @param attributes      额外属性倍率（null → 空表；非法值丢弃）
     */
    public BotPreset(@Nullable String id,
                     @Nullable String displayName,
                     @Nullable String characterId,
                     int count,
                     int weight,
                     double difficultyScale,
                     @Nullable Map<String, Double> attributes) {
        String normalizedId = normalizeId(id);
        if (normalizedId.isEmpty()) {
            throw new IllegalArgumentException("人机预设缺少 id");
        }
        this.id = normalizedId;
        this.displayName = displayName == null ? "" : displayName.trim();
        this.characterId = characterId == null ? "" : characterId.trim();
        this.count = clampInt(count, 1, MAX_COUNT);
        this.weight = clampInt(weight, 1, MAX_WEIGHT);
        this.difficultyScale = clampScale(difficultyScale);
        this.attributes = sanitizeAttributes(attributes);
    }

    /**
     * 便捷构造：只要 id / 干员 / 人数，其余取默认（权重 1、难度 1.0）。
     *
     * @param id          预设 id
     * @param characterId DFS 干员 id
     * @param count       人数
     * @return 预设实例
     */
    public static BotPreset of(String id, @Nullable String characterId, int count) {
        return new BotPreset(id, "", characterId, count, 1, 1.0D, null);
    }

    // ------------------------------------------------------------------
    // 访问器
    // ------------------------------------------------------------------

    /** @return 预设 id（小写、去空白，永不为空） */
    public String id() {
        return id;
    }

    /** @return 显示名；可能为空串（界面应回落到 {@link #id()}） */
    public String displayName() {
        return displayName;
    }

    /** @return DFS 干员 id；可能为空串（表示让 DFS 自己挑一个能当人机的） */
    public String characterId() {
        return characterId;
    }

    /** @return 一次填充带多少人（1..{@value #MAX_COUNT}） */
    public int count() {
        return count;
    }

    /** @return 池内被抽中的相对权重（1..{@value #MAX_WEIGHT}） */
    public int weight() {
        return weight;
    }

    /** @return 相对难度倍率（{@link #MIN_SCALE}..{@link #MAX_SCALE}） */
    public double difficultyScale() {
        return difficultyScale;
    }

    /** @return 额外属性倍率覆盖（不可变；键为 DFS 属性名） */
    public Map<String, Double> attributes() {
        return attributes;
    }

    /**
     * 取某个 DFS 属性的最终倍率：{@link #attributes()} 里有就用它，否则用 {@link #difficultyScale()}。
     *
     * <p>这样管理员既能「一键整体调难度」（只改 {@code difficulty_scale}），
     * 也能「单独把血调厚、伤害不动」（在 {@code attributes} 里只写 {@code max_health}）。</p>
     *
     * @param attribute DFS 属性名（{@code max_health} / {@code armor} / {@code attack_damage} …）
     * @return 该属性的倍率（恒为 {@link #MIN_SCALE}..{@link #MAX_SCALE} 内的有限值）
     */
    public double scaleOf(@Nullable String attribute) {
        if (attribute == null || attribute.isBlank()) {
            return difficultyScale;
        }
        Double override = attributes.get(attribute.trim().toLowerCase(Locale.ROOT));
        return override == null ? difficultyScale : clampScale(override);
    }

    // ------------------------------------------------------------------
    // 派生副本（B14-B 指令入口用：改一项、其余原样）
    // ------------------------------------------------------------------

    /**
     * 换一个 DFS 干员。
     *
     * <p>为什么用「派生副本」而不是 setter：预设表整体不可变（{@code volatile Map} 替换），
     * 就地改字段会让别的线程读到半成品，也让「改完写盘失败要回滚」变得没法做。</p>
     *
     * @param value 新干员 id（null/空白 = 让 DFS 自选）
     * @return 新实例
     */
    public BotPreset withCharacter(@Nullable String value) {
        return new BotPreset(id, displayName, value, count, weight, difficultyScale, attributes);
    }

    /**
     * 换人数。
     *
     * @param value 新人数（夹 1..{@value #MAX_COUNT}）
     * @return 新实例
     */
    public BotPreset withCount(int value) {
        return new BotPreset(id, displayName, characterId, value, weight, difficultyScale, attributes);
    }

    /**
     * 换权重。
     *
     * @param value 新权重（夹 1..{@value #MAX_WEIGHT}）
     * @return 新实例
     */
    public BotPreset withWeight(int value) {
        return new BotPreset(id, displayName, characterId, count, value, difficultyScale, attributes);
    }

    /**
     * 换整体难度倍率。
     *
     * @param value 新倍率（夹 {@link #MIN_SCALE}..{@link #MAX_SCALE}）
     * @return 新实例
     */
    public BotPreset withDifficultyScale(double value) {
        return new BotPreset(id, displayName, characterId, count, weight, value, attributes);
    }

    /**
     * 换显示名。
     *
     * @param value 新显示名（null/空白 → 空串，界面回落到 id）
     * @return 新实例
     */
    public BotPreset withDisplayName(@Nullable String value) {
        return new BotPreset(id, value, characterId, count, weight, difficultyScale, attributes);
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /**
     * 归一化预设 id：trim + 小写 + 空白换下划线。
     *
     * <p>id 会进 JSON 键、进指令参数、进日志，因此必须是稳定的 ASCII 小写串；
     * 允许中文（管理员可能写「重甲兵」），但空白一律换成 {@code _} 以免指令参数被切开。</p>
     *
     * @param raw 原始 id（可为 null）
     * @return 归一化结果；null/空白返回空串
     */
    public static String normalizeId(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        if (trimmed.length() > MAX_ID_LENGTH) {
            trimmed = trimmed.substring(0, MAX_ID_LENGTH);
        }
        return trimmed;
    }

    /**
     * @param value 任意 double
     * @return 夹到 {@link #MIN_SCALE}..{@link #MAX_SCALE} 的有限值；非有限值回落 1.0
     */
    public static double clampScale(double value) {
        if (!Double.isFinite(value)) {
            return 1.0D;
        }
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, value));
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static Map<String, Double> sanitizeAttributes(@Nullable Map<String, Double> raw) {
        if (raw == null || raw.isEmpty()) {
            return Map.of();
        }
        Map<String, Double> clean = new LinkedHashMap<>();
        for (Map.Entry<String, Double> entry : raw.entrySet()) {
            if (entry == null || entry.getKey() == null) {
                continue;
            }
            String key = entry.getKey().trim().toLowerCase(Locale.ROOT);
            Double value = entry.getValue();
            if (key.isEmpty() || value == null || !Double.isFinite(value)) {
                continue;
            }
            clean.put(key, clampScale(value));
        }
        return Map.copyOf(clean);
    }

    /**
     * @param presets 预设表（可为 null）
     * @return 池内权重和（空池返回 0）
     */
    public static int totalWeight(@Nullable List<BotPreset> presets) {
        if (presets == null || presets.isEmpty()) {
            return 0;
        }
        int sum = 0;
        for (BotPreset preset : presets) {
            if (preset != null) {
                sum += preset.weight();
            }
        }
        return sum;
    }

    @Override
    public String toString() {
        return "BotPreset[" + id + ", " + characterId + " x" + count + ", w" + weight
                + ", x" + difficultyScale + "]";
    }
}
