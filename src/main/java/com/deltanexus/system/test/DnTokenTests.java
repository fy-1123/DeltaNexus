package com.deltanexus.system.test;

import com.deltanexus.system.client.gui.DnPanelTheme;
import com.deltanexus.system.client.gui.DnTokens;
import com.deltanexus.system.client.gui.DnUiTheme;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

/**
 * 设计令牌（{@link DnTokens}）的不变量回归测试。
 *
 * <h2>为什么这类测试值得写（用户 m14724 第 2 条）</h2>
 *
 * <p>参考文档 {@code C:\CodeSpace\TEMP\tacz_armory_ui_report.md} 第 6 节点名的前两个问题——
 * 「设计 token 分散」与「红色语义冲突」——都是<b>肉眼看着正常、用久了才发现</b>的那类缺陷：
 * 金色在 6 个类里各定义一遍、品质最高档和危险色撞成同一个红。这类东西没法靠看截图发现，
 * 但写成断言就是一次性的：改色的人立刻知道踩了哪条线。</p>
 *
 * <h2>这里断言什么</h2>
 *
 * <ol>
 *   <li><b>开关填充 ≠ 边框</b>（AGENTS.md §3 第 15 条的 W18 事故：填充 = 边框会让 16 行开关
 *       连成一片黄，数不清开了几个）；</li>
 *   <li><b>语义色两两不同</b>——强调金 / 危险红 / 警告黄 / 成功绿 / 信息蓝 五个值互不相等，
 *       避免「好东西」和「不能点」长得一样；</li>
 *   <li><b>品质最高档不与危险色撞</b>（报告 §6 第 8 条）；</li>
 *   <li><b>对比度</b>——主文本对分区底 ≥ 7:1（AAA）、弱文本 ≥ 4.5:1（AA）；</li>
 *   <li><b>别名一致性</b>——{@link DnUiTheme} 与 {@link DnPanelTheme} 的常量必须真的等于
 *       {@link DnTokens} 的值（防止有人只改了别名声明、以为改到了真源）；</li>
 *   <li><b>{@code worldColor} 的透明度</b>——必须等于 {@link DnTokens#SCRIM} 的 alpha，
 *       防止有人改回 {@code 0x50}（那是用户 m13850 截图里「面板几乎全透明」的根因）。</li>
 * </ol>
 *
 * <p>纯整型比较，不需要客户端，所以能跑在 {@code runGameTestServer} 里。</p>
 */
public final class DnTokenTests {

    /** WCAG AAA 对正文的门槛。 */
    private static final double AAA = 7.0;

    /** WCAG AA 对正文的门槛。 */
    private static final double AA = 4.5;

    /** GameTest 需要实例化测试类，因此构造器必须公有。 */
    public DnTokenTests() {
    }

    /** 注册到 GameTest 注册表（由 {@code DeltaNexus} 构造器接线）。 */
    public static void register() {
        GameTestRegistry.register(DnTokenTests.class);
    }

    /** 开关的填充色与边框色必须不同（W18 事故）。 */
    private void run_toggleFillDiffersFromEdge(GameTestHelper helper) {
        check(helper, DnTokens.TOGGLE_ON_BG != DnTokens.TOGGLE_ON_EDGE,
                "开态填充与边框同色：16 行开关会连成一片黄（W18 事故）");
        check(helper, DnTokens.TOGGLE_OFF_BG != DnTokens.TOGGLE_OFF_EDGE,
                "关态填充与边框同色：关着的开关看不出边界");
        check(helper, DnTokens.TOGGLE_ON_BG != DnTokens.TOGGLE_OFF_BG,
                "开态与关态的填充同色：分不清开没开");
    }

    /** 玻璃界面的开关同样要求填充 != 边框（W18 事故的浅色版）。 */
    private void run_glassToggleFillDiffersFromEdge(GameTestHelper helper) {
        check(helper, DnTokens.GLASS_TOGGLE_ON_BG != DnTokens.GLASS_TOGGLE_ON_EDGE,
                "玻璃开态填充与边框同色：浅底上多开几个开关会连成一片金块");
        check(helper, DnTokens.GLASS_TOGGLE_OFF_BG != DnTokens.GLASS_TOGGLE_OFF_EDGE,
                "玻璃关态填充与边框同色：关着的开关在玻璃底上看不出边界");
        check(helper, DnTokens.GLASS_TOGGLE_ON_BG != DnTokens.GLASS_TOGGLE_OFF_BG,
                "玻璃开态与关态填充同色：分不清开没开");
    }

    /** 五个语义色必须两两不同。 */
    private void run_semanticColorsAreDistinct(GameTestHelper helper) {
        int[] values = {
                DnTokens.ACCENT,
                DnTokens.DANGER,
                DnTokens.WARN,
                DnTokens.SUCCESS,
                DnTokens.INFO,
        };
        String[] names = {"ACCENT", "DANGER", "WARN", "SUCCESS", "INFO"};
        for (int i = 0; i < values.length; i++) {
            for (int j = i + 1; j < values.length; j++) {
                check(helper, values[i] != values[j],
                        "语义色 " + names[i] + " 与 " + names[j] + " 撞成同一个值");
            }
        }
    }

    /** 品质最高档不能与危险色撞（报告 §6 第 8 条）。 */
    private void run_legendaryDiffersFromDanger(GameTestHelper helper) {
        check(helper, DnTokens.QUALITY_LEGENDARY != DnTokens.DANGER,
                "品质最高档与危险色撞色：玩家分不清「好东西」和「不能点」");
        check(helper, DnTokens.QUALITY_LEGENDARY != DnTokens.ACCENT,
                "品质最高档与强调金同色：金框会盖掉品质信息");
        int[] qualities = {
                DnTokens.QUALITY_COMMON,
                DnTokens.QUALITY_UNCOMMON,
                DnTokens.QUALITY_RARE,
                DnTokens.QUALITY_EPIC,
                DnTokens.QUALITY_LEGENDARY,
        };
        for (int i = 0; i < qualities.length; i++) {
            for (int j = i + 1; j < qualities.length; j++) {
                check(helper, qualities[i] != qualities[j],
                        "品质第 " + i + " 档与第 " + j + " 档同色");
            }
        }
    }

    /** 文本对底色的对比度：主文本 AAA、弱文本 AA。 */
    private void run_textContrastMeetsWcag(GameTestHelper helper) {
        int[] backgrounds = {DnTokens.BG_BASE, DnTokens.BG_SURFACE, DnTokens.BG_RAISED};
        String[] names = {"BG_BASE", "BG_SURFACE", "BG_RAISED"};
        for (int i = 0; i < backgrounds.length; i++) {
            double primary = contrast(DnTokens.TEXT_PRIMARY, backgrounds[i]);
            check(helper, primary >= AAA,
                    "TEXT_PRIMARY 对 " + names[i] + " 只有 " + round(primary) + ":1，不到 AAA 的 7:1");
            double secondary = contrast(DnTokens.TEXT_SECONDARY, backgrounds[i]);
            check(helper, secondary >= AA,
                    "TEXT_SECONDARY 对 " + names[i] + " 只有 " + round(secondary) + ":1，不到 AA 的 4.5:1");
            double muted = contrast(DnTokens.TEXT_MUTED, backgrounds[i]);
            check(helper, muted >= AA,
                    "TEXT_MUTED 对 " + names[i] + " 只有 " + round(muted) + ":1，不到 AA 的 4.5:1");
            double faint = contrast(DnTokens.TEXT_FAINT, backgrounds[i]);
            check(helper, faint >= AA,
                    "TEXT_FAINT 对 " + names[i] + " 只有 " + round(faint) + ":1，不到 AA 的 4.5:1"
                            + "（弱是层次，不是可读性的豁免）");
            double accent = contrast(DnTokens.ACCENT, backgrounds[i]);
            check(helper, accent >= AA,
                    "ACCENT 对 " + names[i] + " 只有 " + round(accent) + ":1，不到 AA 的 4.5:1");
        }
    }

    /** 别名必须真的等于真源（防止只改声明、以为改到了 DnTokens）。 */
    private void run_themeAliasesMatchTokens(GameTestHelper helper) {
        check(helper, DnUiTheme.TEXT_PRIMARY == DnTokens.TEXT_PRIMARY, "DnUiTheme.TEXT_PRIMARY 不是别名");
        check(helper, DnUiTheme.TEXT_MUTED == DnTokens.TEXT_MUTED, "DnUiTheme.TEXT_MUTED 不是别名");
        check(helper, DnUiTheme.TEXT_WARNING == DnTokens.WARN, "DnUiTheme.TEXT_WARNING 不是别名");
        check(helper, DnUiTheme.PANEL_BACKGROUND == DnTokens.BG_BASE, "DnUiTheme.PANEL_BACKGROUND 不是别名");
        check(helper, DnUiTheme.HOVER_BORDER == DnTokens.ACCENT, "DnUiTheme.HOVER_BORDER 不是别名");
        check(helper, DnUiTheme.EDGE_LIGHT == DnTokens.BORDER_STRONG, "DnUiTheme.EDGE_LIGHT 不是别名");

        check(helper, DnPanelTheme.ACCENT == DnTokens.ACCENT, "DnPanelTheme.ACCENT 不是别名（应已从青蓝改金）");
        check(helper, DnPanelTheme.GOLD == DnTokens.ACCENT, "DnPanelTheme.GOLD 不是别名");
        check(helper, DnPanelTheme.TEXT_MAIN == DnTokens.TEXT_PRIMARY, "DnPanelTheme.TEXT_MAIN 不是别名");
        check(helper, DnPanelTheme.TEXT_DIM == DnTokens.TEXT_MUTED, "DnPanelTheme.TEXT_DIM 不是别名");
        check(helper, DnPanelTheme.TEXT_RED == DnTokens.DANGER, "DnPanelTheme.TEXT_RED 不是别名");
        check(helper, DnPanelTheme.TEXT_GREEN == DnTokens.SUCCESS, "DnPanelTheme.TEXT_GREEN 不是别名");
    }

    /** 两套主题的强调色必须已经合流（以前一个是青蓝一个是金）。 */
    private void run_accentColorsConverged(GameTestHelper helper) {
        check(helper, DnUiTheme.HOVER_BORDER == DnPanelTheme.ACCENT,
                "DnUiTheme 的金与 DnPanelTheme 的强调色不是同一个值：界面之间观感会断");
    }

    /**
     * 世界遮罩的透明度必须与 {@link DnTokens#SCRIM} 一致（防止改回 {@code 0x50}）。
     *
     * <p>★ <b>为什么断言 {@code DnTokens.scrim} 而不是 {@code DnUiTheme.worldColor}</b>：
     * {@code DnUiTheme} 是纯客户端类（它 {@code import} 了 {@code LocalPlayer}、{@code GuiGraphics}
     * 等客户端类型），在 {@code runGameTestServer} 的专用服务端里一被<b>真正调用</b>就会
     * {@code RuntimeDistCleaner} 拦下，报
     * {@code Attempted to load class net/minecraft/client/player/LocalPlayer for invalid dist DEDICATED_SERVER}。
     * 本文件里那些「别名一致性」断言之所以没事，是因为 {@code static final int} 常量在编译期
     * 就被内联成了字面量，根本不会触发类加载——而方法调用会。
     * {@code DnUiTheme.worldColor} 现在只是一句 {@code return DnTokens.scrim(argb);}，
     * 所以断言真源就够了，委托层在客户端编译期已经保证。</p>
     */
    private void run_worldScrimUsesTokenAlpha(GameTestHelper helper) {
        int expected = DnTokens.SCRIM >>> 24;
        int actual = DnTokens.scrim(0xFFFFFF) >>> 24;
        check(helper, actual == expected,
                "scrim 的透明度是 " + actual + "，应为 " + expected + "（0x50 太浅，樱花树会透上来）");
        check(helper, expected >= 0xB0,
                "世界遮罩透明度 " + expected + " 太浅，全屏界面下面会透出世界画面");
    }

    /** 派生工具的自洽性：{@code scrim} 保留 RGB、{@code withAlpha} 覆盖 alpha、{@code mix} 端点精确。 */
    private void run_derivedHelpersAreConsistent(GameTestHelper helper) {
        int scrimmed = DnTokens.scrim(0x123456);
        check(helper, (scrimmed & 0xFFFFFF) == 0x123456, "scrim 改掉了 RGB");
        check(helper, (scrimmed >>> 24) == (DnTokens.SCRIM >>> 24), "scrim 的 alpha 不是 SCRIM 的");

        check(helper, DnTokens.withAlpha(0xFF112233, 0x80) == 0x80112233, "withAlpha 结果不对");
        check(helper, DnTokens.withAlpha(0xFF112233, -5) == 0x00112233, "withAlpha 没把负数夹到 0");
        check(helper, DnTokens.withAlpha(0xFF112233, 999) == 0xFF112233, "withAlpha 没把超界夹到 255");

        check(helper, DnTokens.mix(0xFF000000, 0xFFFFFFFF, 0) == 0xFF000000, "mix t=0 不等于 a");
        check(helper, DnTokens.mix(0xFF000000, 0xFFFFFFFF, 255) == 0xFFFFFFFF, "mix t=255 不等于 b");
    }

    // ---------------- 工具 ----------------

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    /** WCAG 相对亮度。 */
    private static double luminance(int argb) {
        double r = channel((argb >> 16) & 0xFF);
        double g = channel((argb >> 8) & 0xFF);
        double b = channel(argb & 0xFF);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double channel(int value) {
        double v = value / 255.0;
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /** WCAG 对比度（前景 vs 背景）。 */
    private static double contrast(int fg, int bg) {
        double a = luminance(fg);
        double b = luminance(bg);
        double hi = Math.max(a, b);
        double lo = Math.min(a, b);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static String round(double value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }

    // ---------------- 合并后的用例（精简 @GameTest 数量） ----------------

    /** 合并用例：toggleFillDiffersFromEdge / glassToggleFillDiffersFromEdge / semanticColorsAreDistinct / legendaryDiffersFromDanger（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void toggleAndSemanticTokens(GameTestHelper helper) {
        run_toggleFillDiffersFromEdge(helper);
        run_glassToggleFillDiffersFromEdge(helper);
        run_semanticColorsAreDistinct(helper);
        run_legendaryDiffersFromDanger(helper);
        helper.succeed();
    }

    /** 合并用例：textContrastMeetsWcag / themeAliasesMatchTokens / accentColorsConverged（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void textContrastAndAliases(GameTestHelper helper) {
        run_textContrastMeetsWcag(helper);
        run_themeAliasesMatchTokens(helper);
        run_accentColorsConverged(helper);
        helper.succeed();
    }

    /** 合并用例：worldScrimUsesTokenAlpha / derivedHelpersAreConsistent（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void scrimAndDerivedHelpers(GameTestHelper helper) {
        run_worldScrimUsesTokenAlpha(helper);
        run_derivedHelpersAreConsistent(helper);
        helper.succeed();
    }
}
