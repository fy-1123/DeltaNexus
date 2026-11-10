package com.deltanexus.system.test;

import com.deltanexus.system.compat.dfs.DfsWorkbenchCompat;
import com.deltanexus.system.compat.dfs.DfsWorkbenchConfig;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

/**
 * DFS 改枪台兑换规则（兑换比 + 兑换上下限）回归测试（0.6.0Beta）。
 *
 * <p><b>环境前提</b>：GameTest 运行环境没有安装 dealt_force_skills（DFS 硬依赖 tacz），
 * 所以本组用例只验证两件事：</p>
 * <ol>
 *   <li><b>纯算术</b>：{@link DfsWorkbenchConfig} 的三个复算方法与 DFS 原版公式在默认值下
 *       <b>逐位一致</b>，改配置后按预期变化，五个物理硬上限（穿透 / 多重射击 / 击退抗性 /
 *       护甲穿透 / 射速）始终不受配置影响；</li>
 *   <li><b>降级</b>：DFS 不在场时 {@link DfsWorkbenchCompat} 一律「不接管」且绝不抛异常，
 *       不能因为本模组装了就把别人的改枪台弄崩。</li>
 * </ol>
 *
 * <p>用例只对 {@code Rules} 显式传参，不依赖全局单例；唯一的全局改动
 * （{@code overrideForTests}）在 {@code finally} 里复位，避免污染同批次其它用例。</p>
 */
public final class DfsWorkbenchTests {

    /** GameTest 需要实例化测试类，因此构造器必须公有。 */
    public DfsWorkbenchTests() {
    }

    /** 注册到 GameTest 注册表（由 {@code DeltaNexus} 构造器接线）。 */
    public static void register() {
        GameTestRegistry.register(DfsWorkbenchTests.class);
    }

    // ------------------------------------------------------------------
    // 一、默认值 = DFS 原版
    // ------------------------------------------------------------------

    /**
     * 默认规则必须与 DFS 原版逐位一致：负步进给 2 点、正步进扣 1 点、
     * 最多降低 75%、提升上限走各属性自己的原版公式。
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void defaultsMatchVanilla(GameTestHelper helper) {
        DfsWorkbenchConfig.Rules r = DfsWorkbenchConfig.Rules.DEFAULT;

        // 兑换比：[-1, 1, 0] → 2 - 1 + 0 = 1
        int[] alloc = {-1, 1, 0};
        check(helper, DfsWorkbenchConfig.balance(alloc, 3, r) == 1,
                "默认兑换比下 [-1,1,0] 应为 1，实际 " + DfsWorkbenchConfig.balance(alloc, 3, r));
        // 只用负步进：[-2] → 4
        check(helper, DfsWorkbenchConfig.balance(new int[]{-2}, 1, r) == 4,
                "默认兑换比下 [-2] 应为 4");
        // 只用正步进：超支为负
        check(helper, DfsWorkbenchConfig.balance(new int[]{3}, 1, r) == -3,
                "默认兑换比下 [3] 应为 -3（超支）");

        // 降低上限：relative 属性 0.75 / step 0.01 → 75 步
        check(helper, DfsWorkbenchConfig.sacrificeLimit(1.0D, true, 0.01D, r) == 75,
                "默认降低上限应为 75 步，实际 " + DfsWorkbenchConfig.sacrificeLimit(1.0D, true, 0.01D, r));
        // 绝对属性：baseline 10 × 0.75 / step 0.5 → 15 步
        check(helper, DfsWorkbenchConfig.sacrificeLimit(10.0D, false, 0.5D, r) == 15,
                "默认降低上限（绝对属性）应为 15 步");

        // 提升上限：非 inverse → 1024 硬上限
        check(helper, DfsWorkbenchConfig.improvementLimit("DURABILITY", 1.0D, true, false, 0.01D, r) == 1024,
                "默认提升上限（非 inverse）应为 1024");
        // inverse + relative：0.95 / 0.1 → 9 步
        check(helper, DfsWorkbenchConfig.improvementLimit("CHARGE_TIME", 1.0D, true, true, 0.1D, r) == 9,
                "默认提升上限（inverse+relative）应为 9 步，实际 "
                        + DfsWorkbenchConfig.improvementLimit("CHARGE_TIME", 1.0D, true, true, 0.1D, r));

        helper.succeed();
    }

    /** 总开关关闭后，即使填了自定义值也必须完全走原版。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void disabledFallsBackToVanilla(GameTestHelper helper) {
        DfsWorkbenchConfig.Rules off = new DfsWorkbenchConfig.Rules(false, 7.0D, 10.0D, 10.0D);

        check(helper, DfsWorkbenchConfig.balance(new int[]{-1}, 1, off) == 2,
                "总开关关闭后兑换比应回到原版 2");
        check(helper, DfsWorkbenchConfig.sacrificeLimit(1.0D, true, 0.01D, off) == 75,
                "总开关关闭后降低上限应回到原版 75 步");
        check(helper, DfsWorkbenchConfig.improvementLimit("CHARGE_TIME", 1.0D, true, true, 0.1D, off) == 9,
                "总开关关闭后提升上限应回到原版公式");

        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 二、可配置项生效
    // ------------------------------------------------------------------

    /** 兑换比可配置：1 = 1:1、3 = 1 步换 3 点、0 = 降多少都不给点。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void exchangeGainConfigurable(GameTestHelper helper) {
        DfsWorkbenchConfig.Rules one = new DfsWorkbenchConfig.Rules(true, 1.0D, 75.0D, -2.0D);
        check(helper, DfsWorkbenchConfig.balance(new int[]{-1}, 1, one) == 1,
                "兑换比 1 时 [-1] 应为 1");
        check(helper, DfsWorkbenchConfig.balance(new int[]{-4}, 1, one) == 4,
                "兑换比 1 时 [-4] 应为 4");

        DfsWorkbenchConfig.Rules three = new DfsWorkbenchConfig.Rules(true, 3.0D, 75.0D, -2.0D);
        check(helper, DfsWorkbenchConfig.balance(new int[]{-1}, 1, three) == 3,
                "兑换比 3 时 [-1] 应为 3");
        // 正步进永远只扣 1 点，与兑换比无关
        check(helper, DfsWorkbenchConfig.balance(new int[]{2}, 1, three) == -2,
                "兑换比 3 时正步进仍按 1 点/步扣，[2] 应为 -2");

        DfsWorkbenchConfig.Rules zero = new DfsWorkbenchConfig.Rules(true, 0.0D, 75.0D, -2.0D);
        check(helper, DfsWorkbenchConfig.balance(new int[]{-5}, 1, zero) == 0,
                "兑换比 0 时降低不产生点数");

        helper.succeed();
    }

    /** 降低上限可配置：50% 就是原版的一半，100% 就是全降光。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void sacrificePercentConfigurable(GameTestHelper helper) {
        DfsWorkbenchConfig.Rules half = new DfsWorkbenchConfig.Rules(true, 2.0D, 50.0D, -2.0D);
        check(helper, DfsWorkbenchConfig.sacrificeLimit(1.0D, true, 0.01D, half) == 50,
                "50% 时 relative 属性应允许 50 步，实际 "
                        + DfsWorkbenchConfig.sacrificeLimit(1.0D, true, 0.01D, half));
        check(helper, DfsWorkbenchConfig.sacrificeLimit(10.0D, false, 0.5D, half) == 10,
                "50% 时绝对属性应允许 10 步，实际 "
                        + DfsWorkbenchConfig.sacrificeLimit(10.0D, false, 0.5D, half));

        DfsWorkbenchConfig.Rules full = new DfsWorkbenchConfig.Rules(true, 2.0D, 100.0D, -2.0D);
        check(helper, DfsWorkbenchConfig.sacrificeLimit(1.0D, true, 0.01D, full) == 100,
                "100% 时 relative 属性应允许 100 步");

        // 0% = 一步都不许降
        DfsWorkbenchConfig.Rules none = new DfsWorkbenchConfig.Rules(true, 2.0D, 0.0D, -2.0D);
        check(helper, DfsWorkbenchConfig.sacrificeLimit(1.0D, true, 0.01D, none) == 0,
                "0% 时不允许任何降低");

        helper.succeed();
    }

    /** {@code -1} = 无限：降低/提升上限都直接给到 1024 步硬上限。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void unlimitedMeansHardCap(GameTestHelper helper) {
        DfsWorkbenchConfig.Rules r = new DfsWorkbenchConfig.Rules(true, 2.0D, -1.0D, -1.0D);
        check(helper, r.sacrificeUnlimited(), "-1 应被识别为「降低无限」");
        check(helper, r.improveUnlimited(), "-1 应被识别为「提升无限」");
        check(helper, DfsWorkbenchConfig.sacrificeLimit(1.0D, true, 0.01D, r) == DfsWorkbenchConfig.STEP_HARD_CAP,
                "降低无限时应返回 1024 步硬上限");
        check(helper, DfsWorkbenchConfig.improvementLimit("CHARGE_TIME", 1.0D, true, true, 0.1D, r)
                        == DfsWorkbenchConfig.STEP_HARD_CAP,
                "提升无限时应返回 1024 步硬上限");

        helper.succeed();
    }

    /** 提升上限可配置：{@code -2} 沿用原版、50 只允许一半。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void improvePercentConfigurable(GameTestHelper helper) {
        DfsWorkbenchConfig.Rules vanilla = new DfsWorkbenchConfig.Rules(true, 2.0D, 75.0D, -2.0D);
        check(helper, !vanilla.customImprove(),
                "-2 应被视为「沿用原版」，不算自定义");

        DfsWorkbenchConfig.Rules half = new DfsWorkbenchConfig.Rules(true, 2.0D, 75.0D, 50.0D);
        check(helper, half.customImprove(), "50 应被识别为自定义提升上限");
        // inverse + relative：0.5 / 0.1 → 5 步
        check(helper, DfsWorkbenchConfig.improvementLimit("CHARGE_TIME", 1.0D, true, true, 0.1D, half) == 5,
                "提升 50% 时 inverse+relative 应允许 5 步，实际 "
                        + DfsWorkbenchConfig.improvementLimit("CHARGE_TIME", 1.0D, true, true, 0.1D, half));
        // 非 inverse：0.5 / 0.01 → 50 步（默认是 1024）
        check(helper, DfsWorkbenchConfig.improvementLimit("DURABILITY", 1.0D, true, false, 0.01D, half) == 50,
                "提升 50% 时非 inverse 应允许 50 步，实际 "
                        + DfsWorkbenchConfig.improvementLimit("DURABILITY", 1.0D, true, false, 0.01D, half));

        helper.succeed();
    }

    /** 五个物理硬上限（穿透 / 多重射击 / 击退抗性 / 护甲穿透 / 射速）不受配置影响。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void physicalCapsIgnoreConfig(GameTestHelper helper) {
        // 故意用极端配置：无限 + 兑换比 100
        DfsWorkbenchConfig.Rules wild = new DfsWorkbenchConfig.Rules(true, 100.0D, -1.0D, -1.0D);

        check(helper, DfsWorkbenchConfig.improvementLimit("PIERCING", 10.0D, false, false, 1.0D, wild) == 117,
                "穿透上限应恒为 127 - baseline = 117");
        check(helper, DfsWorkbenchConfig.improvementLimit("MULTISHOT", 1.0D, false, false, 1.0D, wild) == 16,
                "多重射击上限应恒为 16");
        check(helper, DfsWorkbenchConfig.improvementLimit("KNOCKBACK", 0.0D, false, false, 0.1D, wild) == 10,
                "击退抗性上限应恒为 (1 - baseline) / step = 10");
        check(helper, DfsWorkbenchConfig.improvementLimit("GUN_ARMOR", 0.5D, false, false, 0.05D, wild) == 20,
                "护甲穿透上限应恒为 (1 / baseline - 1) / step = 20");
        check(helper, DfsWorkbenchConfig.improvementLimit("GUN_RPM", 600.0D, false, false, 0.05D, wild) == 180,
                "射速上限应恒为 (6000 / baseline - 1) / step = 180");

        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 三、边界与 JSON
    // ------------------------------------------------------------------

    /** 非法输入一律安全返回：长度不符 / 单值越界 / baseline 非正 / step 非正。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void invalidInputsAreSafe(GameTestHelper helper) {
        DfsWorkbenchConfig.Rules r = DfsWorkbenchConfig.Rules.DEFAULT;

        check(helper, DfsWorkbenchConfig.balance(null, 3, r) == Integer.MIN_VALUE,
                "null 分配应返回 MIN_VALUE");
        check(helper, DfsWorkbenchConfig.balance(new int[]{1, 2}, 3, r) == Integer.MIN_VALUE,
                "长度不符应返回 MIN_VALUE");
        check(helper, DfsWorkbenchConfig.balance(new int[]{1025}, 1, r) == Integer.MIN_VALUE,
                "单值超 1024 应返回 MIN_VALUE");
        check(helper, DfsWorkbenchConfig.balance(new int[]{-1025}, 1, r) == Integer.MIN_VALUE,
                "单值低过 -1024 应返回 MIN_VALUE");

        check(helper, DfsWorkbenchConfig.sacrificeLimit(0.0D, true, 0.01D, r) == 0,
                "baseline 为 0 时降低上限应为 0");
        check(helper, DfsWorkbenchConfig.sacrificeLimit(1.0D, true, 0.0D, r) == 0,
                "step 为 0 时降低上限应为 0");
        check(helper, DfsWorkbenchConfig.sacrificeLimit(Double.NaN, true, 0.01D, r) == 0,
                "baseline 为 NaN 时降低上限应为 0");
        check(helper, DfsWorkbenchConfig.improvementLimit(null, 1.0D, true, true, 0.1D, r) >= 0,
                "statName 为 null 时提升上限不应为负");

        helper.succeed();
    }

    /** 构造器夹取：离谱数值不能把 DFS 弄坏。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void rulesClampOutOfRange(GameTestHelper helper) {
        DfsWorkbenchConfig.Rules high = new DfsWorkbenchConfig.Rules(true, 99999.0D, 99999.0D, 99999.0D);
        check(helper, high.exchangeGain() == DfsWorkbenchConfig.MAX_EXCHANGE_GAIN,
                "兑换比应被夹到 " + DfsWorkbenchConfig.MAX_EXCHANGE_GAIN + "，实际 " + high.exchangeGain());
        check(helper, high.sacrificePercent() == DfsWorkbenchConfig.MAX_PERCENT,
                "降低百分比应被夹到 " + DfsWorkbenchConfig.MAX_PERCENT);
        check(helper, high.improvePercent() == DfsWorkbenchConfig.MAX_PERCENT,
                "提升百分比应被夹到 " + DfsWorkbenchConfig.MAX_PERCENT);

        DfsWorkbenchConfig.Rules low = new DfsWorkbenchConfig.Rules(true, -50.0D, -999.0D, -999.0D);
        check(helper, low.exchangeGain() == DfsWorkbenchConfig.MIN_EXCHANGE_GAIN,
                "兑换比应被夹到 " + DfsWorkbenchConfig.MIN_EXCHANGE_GAIN);
        check(helper, low.sacrificePercent() == DfsWorkbenchConfig.MIN_PERCENT,
                "降低百分比应被夹到 " + DfsWorkbenchConfig.MIN_PERCENT);
        check(helper, low.improvePercent() == DfsWorkbenchConfig.MIN_PERCENT,
                "提升百分比应被夹到 " + DfsWorkbenchConfig.MIN_PERCENT);

        DfsWorkbenchConfig.Rules nan = new DfsWorkbenchConfig.Rules(true, Double.NaN, Double.NaN, Double.NaN);
        check(helper, nan.exchangeGain() == DfsWorkbenchConfig.DEFAULT_EXCHANGE_GAIN,
                "NaN 兑换比应回落默认值");
        check(helper, nan.sacrificePercent() == DfsWorkbenchConfig.DEFAULT_SACRIFICE_PERCENT,
                "NaN 降低百分比应回落默认值");

        helper.succeed();
    }

    /** JSON 往返：写出 → 读回，五个键与值都不变。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void jsonRoundTrip(GameTestHelper helper) {
        DfsWorkbenchConfig.Rules original = new DfsWorkbenchConfig.Rules(true, 3.0D, 50.0D, 25.0D);
        JsonObject json = DfsWorkbenchConfig.toJson(original);
        check(helper, json.has("version") && json.get("version").getAsInt() == DfsWorkbenchConfig.VERSION,
                "toJson 应写出版本号 " + DfsWorkbenchConfig.VERSION);
        check(helper, json.has("enabled") && json.get("enabled").getAsBoolean(),
                "toJson 应写出 enabled");
        check(helper, json.has("exchange_gain") && json.get("exchange_gain").getAsDouble() == 3.0D,
                "toJson 应写出 exchange_gain = 3");
        check(helper, json.has("sacrifice_percent") && json.get("sacrifice_percent").getAsDouble() == 50.0D,
                "toJson 应写出 sacrifice_percent = 50");
        check(helper, json.has("improve_percent") && json.get("improve_percent").getAsDouble() == 25.0D,
                "toJson 应写出 improve_percent = 25");

        DfsWorkbenchConfig.Rules back = DfsWorkbenchConfig.fromJson(json);
        check(helper, back.equals(original),
                "JSON 往返后 Rules 应相等：原 " + original + "，回 " + back);

        // 缺字段回落默认
        DfsWorkbenchConfig.Rules empty = DfsWorkbenchConfig.fromJson(new JsonObject());
        check(helper, empty.equals(DfsWorkbenchConfig.Rules.DEFAULT),
                "空对象应回落 DEFAULT，实际 " + empty);
        check(helper, DfsWorkbenchConfig.fromJson(null).equals(DfsWorkbenchConfig.Rules.DEFAULT),
                "null 应回落 DEFAULT");

        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 四、软依赖降级（测试环境没有 DFS）
    // ------------------------------------------------------------------

    /**
     * DFS 不在场时桥层一律「不接管」且绝不抛异常。
     *
     * <p>这条是安全底线：装了 DeltaNexus 但没装 DFS 的服主，改枪台相关代码路径必须完全静默。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void compatDegradesWithoutDfs(GameTestHelper helper) {
        check(helper, !DfsWorkbenchCompat.dfsLoaded(),
                "测试环境未安装 DFS，dfsLoaded() 应为 false");
        check(helper, DfsWorkbenchCompat.statCount() == -1,
                "未安装 DFS 时 statCount() 应为 -1，实际 " + DfsWorkbenchCompat.statCount());
        check(helper, !DfsWorkbenchCompat.active(),
                "未安装 DFS 时 active() 应为 false");
        check(helper, !DfsWorkbenchCompat.overrideBalance(),
                "未安装 DFS 时不应接管兑换比");
        check(helper, !DfsWorkbenchCompat.overrideSacrifice(),
                "未安装 DFS 时不应接管降低上限");
        check(helper, !DfsWorkbenchCompat.overrideImprove(),
                "未安装 DFS 时不应接管提升上限");

        // 直接调用复算入口也不能炸（statCount = -1 → MIN_VALUE；stat 为 null → 0）
        check(helper, DfsWorkbenchCompat.balance(new int[]{-1}) == Integer.MIN_VALUE,
                "未解析到 statCount 时 balance 应返回 MIN_VALUE");
        check(helper, DfsWorkbenchCompat.sacrificeLimit(null, 1.0D) == 0,
                "stat 为 null 时 sacrificeLimit 应为 0");
        check(helper, DfsWorkbenchCompat.improvementLimit(null, 1.0D) == 0,
                "stat 为 null 时 improvementLimit 应为 0");

        helper.succeed();
    }

    /** 全局单例覆盖后可读到新值，复位后回到默认（不写盘）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void overrideForTestsRoundTrip(GameTestHelper helper) {
        DfsWorkbenchConfig.Rules before = DfsWorkbenchConfig.get();
        try {
            DfsWorkbenchConfig.overrideForTests(new DfsWorkbenchConfig.Rules(true, 4.0D, 20.0D, 10.0D));
            check(helper, DfsWorkbenchConfig.get().exchangeGain() == 4.0D,
                    "overrideForTests 后兑换比应为 4");
            check(helper, DfsWorkbenchConfig.get().customGain(),
                    "兑换比偏离默认应被识别为自定义");
            check(helper, DfsWorkbenchConfig.balance(new int[]{-1}, 1, DfsWorkbenchConfig.get()) == 4,
                    "覆盖后 balance 应按新兑换比算");
        } finally {
            DfsWorkbenchConfig.overrideForTests(before);
        }
        check(helper, DfsWorkbenchConfig.get().equals(before),
                "复位后应回到覆盖前的规则");

        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static void check(GameTestHelper helper, boolean ok, String message) {
        if (!ok) {
            helper.fail(message);
        }
    }
}
