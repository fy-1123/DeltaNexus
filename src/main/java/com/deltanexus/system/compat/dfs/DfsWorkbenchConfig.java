package com.deltanexus.system.compat.dfs;

import com.deltanexus.system.common.JsonReads;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonObject;

import java.nio.file.Path;
import java.util.Locale;

/**
 * DFS（{@code dealt_force_skills}）改枪台的兑换规则配置。
 *
 * <p>DFS 原版把三条规则硬编码在自己的字节码里：</p>
 * <ul>
 *   <li><b>兑换比</b>：{@code WorkbenchData.balance(int[])} 里 {@code value<0 ? -2L*value : -value}
 *       —— 降低 1 步换得 2 点、提升 1 步消耗 1 点。</li>
 *   <li><b>降低上限</b>：{@code WorkbenchStat.sacrificeLimit(double)} 里的 {@code .75}
 *       —— 最多降低 baseline 的 75%。</li>
 *   <li><b>提升上限</b>：{@code WorkbenchStat.improvementLimit(double)} 里
 *       {@code if(!inverse)return 1024;} 与 {@code relative?.95:baseline-.05}
 *       —— 非逆向属性 1024 步封顶、逆向属性 95% 封顶。</li>
 * </ul>
 *
 * <p>本类把这三条变成可配置项，并由 {@code com.deltanexus.system.mixin.dfs.*} 下的 Mixin
 * 在运行时改写 DFS 的返回值。DFS 未安装时本类照常工作（只是没人来读），
 * 因此<b>本类不 import 任何 {@code com.rzy.dealt_force_skills.*} 类型</b>，
 * 与 {@link com.deltanexus.system.compat.DfsCompat} 的软依赖约定一致。</p>
 *
 * <p>全部限值计算都放在本类的静态纯函数里（不依赖 Minecraft），
 * 便于 GameTest 与自包含测试直接断言，Mixin 只负责「算完把值塞回去」。</p>
 */
public final class DfsWorkbenchConfig {

    /** 配置文件名（位于 {@code config/deltanexus/dfs/}）。 */
    public static final String FILE_NAME = "dfs_workbench.json";

    /** 配置结构版本；将来字段改名时用于迁移。 */
    public static final int VERSION = 1;

    /** 默认兑换比：降低 1 步换得 2 点（= DFS 原版）。 */
    public static final double DEFAULT_EXCHANGE_GAIN = 2.0D;

    /** 默认降低上限：baseline 的 75%（= DFS 原版）。 */
    public static final double DEFAULT_SACRIFICE_PERCENT = 75.0D;

    /** 默认提升上限：沿用 DFS 原版公式（非逆向 1024 步、逆向 95%）。 */
    public static final double DEFAULT_IMPROVE_PERCENT = -2.0D;

    /** {@code improve_percent} 的哨兵值：沿用 DFS 原版公式（默认）。 */
    public static final double IMPROVE_VANILLA = -2.0D;

    /** 上下限字段的哨兵值：不额外限制（仍受 DFS 内部 ±1024 步硬上限约束）。 */
    public static final double UNLIMITED = -1.0D;

    /** DFS 内部写死的步数硬上限（{@code balance} 的合法区间是 -1024..1024）。 */
    public static final int STEP_HARD_CAP = 1024;

    /** 兑换比的合法区间（0 = 降低不换点，1024 = 极端慷慨）。 */
    public static final double MIN_EXCHANGE_GAIN = 0.0D;
    public static final double MAX_EXCHANGE_GAIN = 1024.0D;

    /** 百分比字段的合法区间（含哨兵 -1 / -2）。 */
    public static final double MIN_PERCENT = -2.0D;
    public static final double MAX_PERCENT = 1000.0D;

    /** 配置路径（首次访问时求值，与其它 Config 一致）。 */
    private static final Path PATH = ConfigPaths.standard().resolve(ConfigPaths.Module.DFS, FILE_NAME);

    /** 当前生效的规则；{@code reload()} 整体替换，读方无需加锁。 */
    private static volatile Rules rules = Rules.DEFAULT;

    private DfsWorkbenchConfig() {
    }

    /**
     * 生效中的规则快照。
     *
     * @param enabled         总开关；{@code false} 时 Mixin 完全不介入，走 DFS 原版
     * @param exchangeGain    降低 1 步换得的点数（默认 2.0）
     * @param sacrificePercent 最多降低 baseline 的百分比；{@link #UNLIMITED} = 不额外限制
     * @param improvePercent  最多提升 baseline 的百分比；{@link #IMPROVE_VANILLA} = 沿用 DFS 原版，
     *                        {@link #UNLIMITED} = 不额外限制
     */
    public record Rules(boolean enabled, double exchangeGain, double sacrificePercent, double improvePercent) {

        /** 出厂默认（开启 + DFS 原版数值）。 */
        public static final Rules DEFAULT = new Rules(true, DEFAULT_EXCHANGE_GAIN,
                DEFAULT_SACRIFICE_PERCENT, DEFAULT_IMPROVE_PERCENT);

        /** 完全走 DFS 原版（{@code enabled=false}）。 */
        public static final Rules VANILLA = new Rules(false, DEFAULT_EXCHANGE_GAIN,
                DEFAULT_SACRIFICE_PERCENT, DEFAULT_IMPROVE_PERCENT);

        /** 构造时夹取到合法区间，防止配置文件写出离谱数值把 DFS 弄坏。 */
        public Rules {
            exchangeGain = clamp(exchangeGain, MIN_EXCHANGE_GAIN, MAX_EXCHANGE_GAIN, DEFAULT_EXCHANGE_GAIN);
            sacrificePercent = clamp(sacrificePercent, MIN_PERCENT, MAX_PERCENT, DEFAULT_SACRIFICE_PERCENT);
            improvePercent = clamp(improvePercent, MIN_PERCENT, MAX_PERCENT, DEFAULT_IMPROVE_PERCENT);
        }

        /** 是否启用自定义兑换比（{@code enabled} 且与默认值不同才需要改写）。 */
        public boolean customGain() {
            return enabled && Math.abs(exchangeGain - DEFAULT_EXCHANGE_GAIN) > 1.0E-9D;
        }

        /** 是否启用自定义降低上限。 */
        public boolean customSacrifice() {
            return enabled && Math.abs(sacrificePercent - DEFAULT_SACRIFICE_PERCENT) > 1.0E-9D;
        }

        /** 是否启用自定义提升上限。 */
        public boolean customImprove() {
            return enabled && Math.abs(improvePercent - DEFAULT_IMPROVE_PERCENT) > 1.0E-9D;
        }

        /** 降低上限是否「无限」（{@code -1}）。 */
        public boolean sacrificeUnlimited() {
            return enabled && sacrificePercent < 0.0D && sacrificePercent != IMPROVE_VANILLA;
        }

        /** 提升上限是否「无限」（{@code -1}）。 */
        public boolean improveUnlimited() {
            return enabled && improvePercent < 0.0D && improvePercent != IMPROVE_VANILLA;
        }
    }

    // ------------------------------------------------------------------ 读写

    /** 当前生效的规则（永不返回 {@code null}）。 */
    public static Rules get() {
        return rules;
    }

    /** 配置路径（诊断与 Web 用）。 */
    public static Path path() {
        return PATH;
    }

    /** 从磁盘重读；文件缺失/损坏时回到默认值并重新写一份默认文件。 */
    public static synchronized void reload() {
        JsonObject root = JsonConfigWriter.readJson(PATH);
        if (root == null) {
            rules = Rules.DEFAULT;
            writeDefaultIfMissing();
            return;
        }
        rules = fromJson(root);
    }

    /** 写盘（防反跳）+ 立即生效。 */
    public static synchronized void save(Rules next) {
        Rules safe = next == null ? Rules.DEFAULT : next;
        rules = safe;
        JsonConfigWriter.saveJsonDebounced(PATH, toJson(safe));
    }

    /** 写盘（防反跳）当前生效值。 */
    public static void save() {
        save(rules);
    }

    /** 文件不存在时写一份默认配置，返回是否真的写了。 */
    public static synchronized boolean writeDefaultIfMissing() {
        if (java.nio.file.Files.exists(PATH)) {
            return false;
        }
        JsonConfigWriter.writeJsonNow(PATH, toJson(Rules.DEFAULT));
        return true;
    }

    /** 仅供测试：直接覆盖内存值，不写盘。 */
    public static void overrideForTests(Rules next) {
        rules = next == null ? Rules.DEFAULT : next;
    }

    /** 仅供测试：恢复默认值。 */
    public static void resetForTests() {
        rules = Rules.DEFAULT;
    }

    /** 序列化为 JSON（字段名即 Web/指令暴露的键名）。 */
    public static JsonObject toJson(Rules r) {
        Rules safe = r == null ? Rules.DEFAULT : r;
        JsonObject out = new JsonObject();
        out.addProperty("version", VERSION);
        out.addProperty("enabled", safe.enabled());
        out.addProperty("exchange_gain", safe.exchangeGain());
        out.addProperty("sacrifice_percent", safe.sacrificePercent());
        out.addProperty("improve_percent", safe.improvePercent());
        return out;
    }

    /** 从 JSON 解析；缺字段回落默认值。 */
    public static Rules fromJson(JsonObject json) {
        if (json == null) {
            return Rules.DEFAULT;
        }
        return new Rules(
                JsonReads.boolOr(json, "enabled", true),
                JsonReads.doubleOr(json, "exchange_gain", DEFAULT_EXCHANGE_GAIN),
                JsonReads.doubleOr(json, "sacrifice_percent", DEFAULT_SACRIFICE_PERCENT),
                JsonReads.doubleOr(json, "improve_percent", DEFAULT_IMPROVE_PERCENT));
    }

    // ------------------------------------------------------- 纯算术（供 Mixin）

    /**
     * 复算 {@code WorkbenchData.balance(int[])}。
     *
     * <p>返回 {@link Integer#MIN_VALUE} 表示不合法（长度不符或单值越界），
     * 与 DFS 原版语义一致；返回负数表示超支。</p>
     *
     * @param allocation 每个属性一项的有符号步进
     * @param expectedLength {@code WorkbenchStat.values().length}（由调用方给出，避免本类依赖 DFS 类型）
     * @param r 生效规则
     */
    public static int balance(int[] allocation, int expectedLength, Rules r) {
        if (allocation == null || allocation.length != expectedLength) {
            return Integer.MIN_VALUE;
        }
        Rules safe = r == null ? Rules.DEFAULT : r;
        // 总开关关闭 → 兑换比回到 DFS 原版的 2（不是「用配置里的 exchangeGain」）。
        long gain = safe.enabled()
                ? Math.max(0L, Math.round(safe.exchangeGain()))
                : Math.max(0L, Math.round(DEFAULT_EXCHANGE_GAIN));
        long balance = 0L;
        for (int value : allocation) {
            if (value < -STEP_HARD_CAP || value > STEP_HARD_CAP) {
                return Integer.MIN_VALUE;
            }
            balance += value < 0 ? -gain * value : -value;
        }
        return (int) balance;
    }

    /**
     * 复算 {@code WorkbenchStat.sacrificeLimit(double)}。
     *
     * @param baseline 该属性的原始值
     * @param relative 该属性是否按比例计算（{@code WorkbenchStat.relative}）
     * @param step     每步的数值增量（{@code WorkbenchStat.step}）
     * @param r        生效规则
     */
    public static int sacrificeLimit(double baseline, boolean relative, double step, Rules r) {
        if (!Double.isFinite(baseline) || baseline <= 0.0D || !(step > 0.0D)) {
            return 0;
        }
        Rules safe = r == null ? Rules.DEFAULT : r;
        if (!safe.enabled()) {
            return vanillaSacrificeLimit(baseline, relative, step);
        }
        double percent = safe.sacrificePercent();
        if (percent == UNLIMITED) {
            return STEP_HARD_CAP;
        }
        double ratio = Math.max(0.0D, percent) / 100.0D;
        double budget = relative ? ratio : baseline * ratio;
        return clampSteps(budget / step);
    }

    /**
     * 复算 {@code WorkbenchStat.improvementLimit(double)}。
     *
     * <p>PIERCING / MULTISHOT / KNOCKBACK / GUN_ARMOR / GUN_RPM 五条是物理硬上限
     * （穿透 127、多重射击 16、击退抗性 1.0、护甲穿透 1.0、射速 6000 RPM），
     * <b>不受本配置影响</b>，始终走 DFS 原版分支。</p>
     *
     * @param statName {@code WorkbenchStat.name()}
     * @param baseline 该属性的原始值
     * @param relative 该属性是否按比例计算
     * @param inverse  该属性是否「越小越好」（{@code WorkbenchStat.inverse}）
     * @param step     每步的数值增量
     * @param r        生效规则
     */
    public static int improvementLimit(String statName, double baseline, boolean relative, boolean inverse,
                                       double step, Rules r) {
        String name = statName == null ? "" : statName.toUpperCase(Locale.ROOT);
        // 物理硬上限：先算，不受配置影响。
        switch (name) {
            case "PIERCING":
                return Math.max(0, 127 - (int) baseline);
            case "MULTISHOT":
                return 16;
            case "KNOCKBACK":
                return !(step > 0.0D) ? 0 : Math.max(0, (int) Math.floor((1 - baseline) / step + 1.0E-8D));
            case "GUN_ARMOR":
                return baseline > 0.0D && step > 0.0D
                        ? Math.max(0, (int) Math.floor((1 / baseline - 1) / step + 1.0E-8D)) : 0;
            case "GUN_RPM":
                return baseline > 0.0D && step > 0.0D
                        ? Math.max(0, Math.min(STEP_HARD_CAP,
                        (int) Math.floor((6000 / baseline - 1) / step + 1.0E-8D))) : 0;
            default:
                break;
        }
        Rules safe = r == null ? Rules.DEFAULT : r;
        if (!safe.enabled()) {
            return vanillaImprovementLimit(baseline, relative, inverse, step);
        }
        double percent = safe.improvePercent();
        if (percent == IMPROVE_VANILLA) {
            return vanillaImprovementLimit(baseline, relative, inverse, step);
        }
        if (percent == UNLIMITED) {
            return STEP_HARD_CAP;
        }
        if (!(step > 0.0D)) {
            return 0;
        }
        double ratio = Math.max(0.0D, percent) / 100.0D;
        double budget = relative ? ratio : baseline * ratio;
        return clampSteps(budget / step);
    }

    /** DFS 原版的降低上限公式（{@code .75} 硬编码）。 */
    public static int vanillaSacrificeLimit(double baseline, boolean relative, double step) {
        if (!Double.isFinite(baseline) || baseline <= 0.0D || !(step > 0.0D)) {
            return 0;
        }
        return clampSteps((relative ? 0.75D : baseline * 0.75D) / step);
    }

    /** DFS 原版的提升上限公式（不含五个物理硬上限分支）。 */
    public static int vanillaImprovementLimit(double baseline, boolean relative, boolean inverse, double step) {
        if (!inverse) {
            return STEP_HARD_CAP;
        }
        if (!(step > 0.0D)) {
            return 0;
        }
        double budget = relative ? 0.95D : Math.max(0.0D, baseline - 0.05D);
        return clampSteps(budget / step);
    }

    /** {@code floor(steps + 1e-8)} 后夹到 {@code [0, 1024]}。 */
    private static int clampSteps(double steps) {
        if (!Double.isFinite(steps)) {
            return 0;
        }
        int value = (int) Math.floor(steps + 1.0E-8D);
        return Math.max(0, Math.min(STEP_HARD_CAP, value));
    }

    private static double clamp(double value, double min, double max, double fallback) {
        if (!Double.isFinite(value)) {
            return fallback;
        }
        return Math.max(min, Math.min(max, value));
    }
}
