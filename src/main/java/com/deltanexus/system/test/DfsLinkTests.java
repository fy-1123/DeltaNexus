package com.deltanexus.system.test;

import com.deltanexus.system.compat.dfs.DfsLinkBridge;
import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

/**
 * DFS 联动用例（0.6.0Beta B11 第 5 条，用户 m08885 第 5 条）。
 *
 * <p>全部是纯逻辑断言，不依赖 DFS 是否安装、不依赖客户端：</p>
 * <ul>
 *   <li>{@link DfsLinkConfig} 是「内存快照 + JSON 往返」的纯配置类；</li>
 *   <li>{@link DfsLinkBridge} 的注册路径在 DFS 未安装时直接返回 {@code false}，
 *       反射部分只有 DFS 在场才会走——所以这里只断言「不崩、不误判」。</li>
 * </ul>
 *
 * <p><b>为什么不测「DFS 设置页签真的出现了」</b>：那要客户端 + 真实 DFS + 真实 GUI，
 * GameTest 的假玩家没有连接对象，也打不开 Screen。这条只能真实客户端手测。</p>
 *
 * <p><b>每条用例结尾都要 {@link DfsLinkConfig#resetForTests()}</b>：
 * 配置类是静态单例，不还原会让「关掉开关」的那条用例污染后面的所有用例。</p>
 */
public class DfsLinkTests {

    public static void register() {
        GameTestRegistry.register(DfsLinkTests.class);
    }

    // ------------------------------------------------------------------
    // 默认值与内存读写
    // ------------------------------------------------------------------

    /** 出厂默认必须是「搜打撤战局开」（用户原话「默认开」）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raidEnabledDefaultsOn(GameTestHelper helper) {
        DfsLinkConfig.resetForTests();

        check(helper, DfsLinkConfig.DEFAULT_RAID_ENABLED, "出厂默认必须是开");
        check(helper, DfsLinkConfig.get() != null, "get() 不得返回 null");
        check(helper, DfsLinkConfig.raidEnabled(), "默认状态下 raidEnabled() 应为 true");
        check(helper, DfsLinkConfig.get().raidEnabled() == DfsLinkConfig.raidEnabled(),
                "get().raidEnabled() 与 raidEnabled() 必须一致");
        check(helper, DfsLinkConfig.path() != null, "path() 不得返回 null");
        check(helper, DfsLinkConfig.path().getFileName().toString().equals(DfsLinkConfig.FILE_NAME),
                "配置文件名应为 " + DfsLinkConfig.FILE_NAME);

        DfsLinkConfig.resetForTests();
        helper.succeed();
    }

    /** 关掉再打开，内存快照必须跟着变。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raidEnabledTogglesInMemory(GameTestHelper helper) {
        DfsLinkConfig.resetForTests();

        DfsLinkConfig.setRaidEnabled(false);
        check(helper, !DfsLinkConfig.raidEnabled(), "关掉后应为 false");

        DfsLinkConfig.setRaidEnabled(true);
        check(helper, DfsLinkConfig.raidEnabled(), "再打开后应为 true");

        // overrideForTests(null) 必须归一成默认值，不能把 rules 置空
        DfsLinkConfig.overrideForTests(null);
        check(helper, DfsLinkConfig.get() != null, "overrideForTests(null) 应回落默认值");
        check(helper, DfsLinkConfig.raidEnabled(), "overrideForTests(null) 后应为默认的 true");

        DfsLinkConfig.resetForTests();
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // JSON 往返
    // ------------------------------------------------------------------

    /** 序列化必须写出 version + raid_enabled + home_takeover 三个键，且反序列化能读回来。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configRoundTripsThroughJson(GameTestHelper helper) {
        JsonObject off = DfsLinkConfig.toJson(new DfsLinkConfig.Rules(false, false, false, false));
        check(helper, off.has("version"), "JSON 应含 version");
        check(helper, off.get("version").getAsInt() == DfsLinkConfig.VERSION, "version 应等于常量");
        check(helper, off.has("raid_enabled"), "JSON 应含 raid_enabled");
        check(helper, !off.get("raid_enabled").getAsBoolean(), "写出的值应为 false");
        check(helper, off.has("home_takeover"), "JSON 应含 home_takeover");

        DfsLinkConfig.Rules back = DfsLinkConfig.fromJson(off);
        check(helper, !back.raidEnabled(), "往返后 raidEnabled 应为 false");
        check(helper, !back.homeTakeover(), "往返后 homeTakeover 应为 false");

        JsonObject on = DfsLinkConfig.toJson(new DfsLinkConfig.Rules(true, true, false, false));
        DfsLinkConfig.Rules backOn = DfsLinkConfig.fromJson(on);
        check(helper, backOn.raidEnabled(), "往返后 raidEnabled 应为 true");
        check(helper, backOn.homeTakeover(), "往返后 homeTakeover 应为 true");

        // B14-A 两个新开关也必须往返（用户 m20931）。
        check(helper, off.has("special_ops_disabled"), "JSON 应含 special_ops_disabled");
        check(helper, off.has("unlimited_reselect"), "JSON 应含 unlimited_reselect");
        JsonObject both = DfsLinkConfig.toJson(new DfsLinkConfig.Rules(true, true, true, true));
        DfsLinkConfig.Rules backBoth = DfsLinkConfig.fromJson(both);
        check(helper, backBoth.specialOpsDisabled(), "往返后 specialOpsDisabled 应为 true");
        check(helper, backBoth.unlimitedReselect(), "往返后 unlimitedReselect 应为 true");

        // 两个开关互不影响：一条开一条关也必须原样回来。
        JsonObject mixed = DfsLinkConfig.toJson(new DfsLinkConfig.Rules(true, false, false, false));
        DfsLinkConfig.Rules backMixed = DfsLinkConfig.fromJson(mixed);
        check(helper, backMixed.raidEnabled(), "混合态：raidEnabled 应为 true");
        check(helper, !backMixed.homeTakeover(), "混合态：homeTakeover 应为 false");

        helper.succeed();
    }

    /** 缺字段 / null / 空对象一律回落默认值，绝不抛异常。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configToleratesBrokenJson(GameTestHelper helper) {
        DfsLinkConfig.Rules fromNull = DfsLinkConfig.fromJson(null);
        check(helper, fromNull != null, "fromJson(null) 不得返回 null");
        check(helper, fromNull.raidEnabled() == DfsLinkConfig.DEFAULT_RAID_ENABLED,
                "fromJson(null) 应回落默认值");
        check(helper, fromNull.homeTakeover() == DfsLinkConfig.DEFAULT_HOME_TAKEOVER,
                "fromJson(null) 的 homeTakeover 应回落默认值");

        DfsLinkConfig.Rules fromEmpty = DfsLinkConfig.fromJson(new JsonObject());
        check(helper, fromEmpty.raidEnabled() == DfsLinkConfig.DEFAULT_RAID_ENABLED,
                "缺 raid_enabled 时应回落默认值");
        check(helper, fromEmpty.homeTakeover() == DfsLinkConfig.DEFAULT_HOME_TAKEOVER,
                "缺 home_takeover 时应回落默认值");
        check(helper, fromEmpty.specialOpsDisabled() == DfsLinkConfig.DEFAULT_SPECIAL_OPS_DISABLED,
                "缺 special_ops_disabled 时应回落默认值");
        check(helper, fromEmpty.unlimitedReselect() == DfsLinkConfig.DEFAULT_UNLIMITED_RESELECT,
                "缺 unlimited_reselect 时应回落默认值");

        // toJson(null) 同样归一
        JsonObject safe = DfsLinkConfig.toJson(null);
        check(helper, safe.has("raid_enabled"), "toJson(null) 也应写出 raid_enabled");
        check(helper, safe.get("raid_enabled").getAsBoolean(), "toJson(null) 应写默认的 true");
        check(helper, safe.has("home_takeover"), "toJson(null) 也应写出 home_takeover");
        check(helper, safe.get("home_takeover").getAsBoolean(),
                "toJson(null) 的 home_takeover 应写默认的 true（装上就接管 DFS 家园入口）");

        helper.succeed();
    }

    /**
     * 两个开关必须<b>各自独立</b>：改一个不能把另一个重置回默认值。
     *
     * <p>这条来自一个很容易犯的错——{@code setRaidEnabled} 曾经写成
     * {@code save(new Rules(enabled))}，多一个字段之后那样写会把 {@code homeTakeover}
     * 悄悄清成 {@code false}。用户关掉了「接管可进入地区」，随后在 DFS 页签里动了一下
     * 「搜打撤战局」，接管就自己又打开了，且没有任何提示。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void switchesAreIndependent(GameTestHelper helper) {
        try {
            DfsLinkConfig.overrideForTests(new DfsLinkConfig.Rules(true, false, false, false));

            DfsLinkConfig.setHomeTakeover(true);
            check(helper, DfsLinkConfig.homeTakeover(), "setHomeTakeover(true) 后应为 true");
            check(helper, DfsLinkConfig.raidEnabled(), "改 home 不应动到 raid");

            DfsLinkConfig.setRaidEnabled(false);
            check(helper, !DfsLinkConfig.raidEnabled(), "setRaidEnabled(false) 后应为 false");
            check(helper, DfsLinkConfig.homeTakeover(), "改 raid 不应把 home 重置回默认值");

            DfsLinkConfig.setHomeTakeover(false);
            check(helper, !DfsLinkConfig.homeTakeover(), "setHomeTakeover(false) 后应为 false");

            // B14-A 两个新开关同样必须各自独立（用户 m20931）。
            DfsLinkConfig.setSpecialOpsDisabled(true);
            check(helper, DfsLinkConfig.specialOpsDisabled(), "setSpecialOpsDisabled(true) 后应为 true");
            check(helper, !DfsLinkConfig.unlimitedReselect(), "改 special 不应动到 reselect");
            DfsLinkConfig.setUnlimitedReselect(true);
            check(helper, DfsLinkConfig.unlimitedReselect(), "setUnlimitedReselect(true) 后应为 true");
            check(helper, DfsLinkConfig.specialOpsDisabled(), "改 reselect 不应把 special 重置");
            DfsLinkConfig.setSpecialOpsDisabled(false);
            check(helper, !DfsLinkConfig.specialOpsDisabled(), "setSpecialOpsDisabled(false) 后应为 false");
            check(helper, DfsLinkConfig.unlimitedReselect(), "改 special 不应把 reselect 重置");
            check(helper, !DfsLinkConfig.raidEnabled(), "改 home 不应把 raid 重置回默认值");
        } finally {
            DfsLinkConfig.resetForTests();
        }
        helper.succeed();
    }

    /**
     * 「接管可进入地区」的生效判据是<b>两个开关的合取</b>（B11-5e，用户 m13853）。
     *
     * <p>{@link DfsLinkConfig#homeTakeoverActive()} = {@code homeTakeover() && raidEnabled()}。
     * 为什么不是只看 {@code homeTakeover()}：战局总开关关着时，战局大厅里每一个战局都是灰按钮，
     * 把玩家从 DFS 的界面劫持到一个什么都点不了的大厅，比不接管更糟。</p>
     *
     * <p>这条用例守住三件事：① 出厂默认就是「接管 + 战局开」；② 单独关掉战局 → 接管随之失效；
     * ③ 单独关掉接管 → 战局开关不受影响（两个开关仍各自独立，别写成互相写回）。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void homeTakeoverGatesOnRaid(GameTestHelper helper) {
        DfsLinkConfig.resetForTests();
        try {
            check(helper, DfsLinkConfig.DEFAULT_HOME_TAKEOVER, "出厂默认必须是「接管可进入地区」");
            check(helper, DfsLinkConfig.homeTakeover(), "默认状态下 homeTakeover() 应为 true");
            check(helper, DfsLinkConfig.homeTakeoverActive(), "战局也开着时接管必须生效");

            // ② 关掉战局 → 接管失效（但 home 自己的开关没被改）
            DfsLinkConfig.setRaidEnabled(false);
            check(helper, !DfsLinkConfig.homeTakeoverActive(),
                    "战局总开关关着时不许接管（大厅里全是灰按钮）");
            check(helper, DfsLinkConfig.homeTakeover(),
                    "关战局不能顺手把 home_takeover 也改掉");

            // ③ 恢复战局、单独关接管 → 战局开关不受影响
            DfsLinkConfig.setRaidEnabled(true);
            DfsLinkConfig.setHomeTakeover(false);
            check(helper, !DfsLinkConfig.homeTakeoverActive(), "接管关掉后必须失效");
            check(helper, DfsLinkConfig.raidEnabled(), "关接管不能顺手把 raid_enabled 也改掉");
        } finally {
            DfsLinkConfig.resetForTests();
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 桥的降级行为
    // ------------------------------------------------------------------

    /**
     * DFS 不在场时 {@code register()} 必须安静地返回 {@code false}，且不缓存「失败」以外的状态。
     *
     * <p>GameTest 跑在专用服务端，永远没有 DFS 的客户端类——这正是要断言的降级路径：
     * 缺库时不能抛异常、不能误报成功。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bridgeDegradesWithoutDfs(GameTestHelper helper) {
        DfsLinkBridge.clearCacheForTests();

        boolean ok = DfsLinkBridge.register();
        check(helper, !ok || DfsLinkBridge.registered(),
                "register() 返回 true 时必须真的注册上了");

        // 无论 DFS 在不在，查询接口都不能崩
        DfsLinkBridge.registered();
        check(helper, DfsLinkBridge.MOD_ID.equals("deltanexus"), "注册用的 modId 必须是 deltanexus");
        check(helper, DfsLinkBridge.PATH_RAID_ENABLED.equals("raid_enabled"),
                "开关路径必须是 raid_enabled（DFS 页签语言键的后缀）");
        check(helper, DfsLinkBridge.PATH_HOME_TAKEOVER.equals("home_takeover"),
                "第二个开关路径必须是 home_takeover（B11-5e 把 home_disabled 改名了）");
        check(helper, !DfsLinkBridge.PATH_HOME_TAKEOVER.equals("home_disabled"),
                "旧键名 home_disabled 已作废，别写回去");

        DfsLinkBridge.clearCacheForTests();
        helper.succeed();
    }

    // ------------------------------------------------------------------

    /** 与 {@code PartyTests} / {@code LoadoutTests} 同款断言：失败即抛，框架会记成用例红。 */
    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
