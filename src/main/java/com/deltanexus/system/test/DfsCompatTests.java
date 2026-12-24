package com.deltanexus.system.test;

import com.deltanexus.system.compat.DfsCompat;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/**
 * {@link DfsCompat} 软依赖反射桥测试（0.6.0Beta W6-B / 方案 §九）。
 *
 * <p><b>环境前提</b>：GameTest 运行环境<b>没有安装</b> dealt_force_skills（DFS 硬依赖 tacz，
 * 开发环境不包含），因此本组用例全部验证「未安装时降级」语义：</p>
 * <ul>
 *   <li>{@link DfsCompat#isLoaded()} 为 {@code false}；</li>
 *   <li>体力读取返回 {@code -1}、干员读取返回 {@code null}、技能重置返回 {@code false}；</li>
 *   <li><b>任何方法都不抛异常</b>（反射 Class.forName 失败被吞掉）；</li>
 *   <li>缓存与 {@link DfsCompat#clearCacheForTests()} 行为可复测。</li>
 * </ul>
 *
 * <p>需要真实 {@link ServerPlayer} 的用例沿用
 * {@code ExtractServiceTests#makeTestPlayer} 的方式直接构造（不走登录流程，
 * 避免登录同步包在没有真实 channel 的 mock 连接上 NPE）。</p>
 */
public final class DfsCompatTests {

    /** GameTest 需要实例化测试类，因此构造器必须公有（不能是 private）。 */
    public DfsCompatTests() {
    }

    /** 注册到 GameTest 注册表（由 {@code DeltaNexus} 构造器接线）。 */
    public static void register() {
        GameTestRegistry.register(DfsCompatTests.class);
    }

    // ------------------------------------------------------------------
    // 用例
    // ------------------------------------------------------------------

    /** 未安装 DFS 时 {@link DfsCompat#isLoaded()} 必须为 {@code false}。 */
    private void run_dfsNotInstalled(GameTestHelper helper) {
        check(helper, !DfsCompat.isLoaded(),
                "测试环境未安装 dealt_force_skills，DfsCompat.isLoaded() 应为 false");
        check(helper, !DfsCompat.isLoaded(),
                "DfsCompat.isLoaded() 结果应被缓存且稳定为 false");
    }

    /** 体力读取在未安装时返回 -1 且绝不抛异常（含 null 玩家）。 */
    private void run_staminaUnavailable(GameTestHelper helper) {
        check(helper, DfsCompat.staminaPercent(null) == -1,
                "null 玩家的体力百分比应为 -1");
        ServerPlayer player = makeTestPlayer(helper);
        check(helper, DfsCompat.staminaPercent(player) == -1,
                "未安装 DFS 时体力百分比应为 -1");
        // 重复调用验证缓存路径也不抛异常。
        check(helper, DfsCompat.staminaPercent(player) == -1,
                "重复读取体力仍应安全返回 -1");
    }

    /** 技能重置在未安装时返回 false 且绝不抛异常。 */
    private void run_resetSkillsUnavailable(GameTestHelper helper) {
        check(helper, !DfsCompat.resetSkills(null),
                "null 玩家的技能重置应返回 false");
        ServerPlayer player = makeTestPlayer(helper);
        check(helper, !DfsCompat.resetSkills(player),
                "未安装 DFS 时技能重置应返回 false");
    }

    /** 干员 id / 名称读取在未安装时返回 null 且绝不抛异常。 */
    private void run_characterUnavailable(GameTestHelper helper) {
        check(helper, DfsCompat.selectedCharacterId(null) == null,
                "null 玩家的干员 id 应为 null");
        check(helper, DfsCompat.selectedCharacterName(null) == null,
                "null 玩家的干员名应为 null");
        ServerPlayer player = makeTestPlayer(helper);
        check(helper, DfsCompat.selectedCharacterId(player) == null,
                "未安装 DFS 时干员 id 应为 null");
        check(helper, DfsCompat.selectedCharacterName(player) == null,
                "未安装 DFS 时干员名应为 null");
    }

    /** 未安装状态下的探测缓存：多次调用结果一致且不抛异常。 */
    private void run_probeCacheStable(GameTestHelper helper) {
        boolean first = DfsCompat.isLoaded();
        boolean second = DfsCompat.isLoaded();
        boolean third = DfsCompat.isLoaded();
        check(helper, first == second && second == third,
                "isLoaded() 多次调用结果应一致（缓存生效）");
        check(helper, !first, "测试环境 isLoaded() 应为 false");
        ServerPlayer player = makeTestPlayer(helper);
        for (int i = 0; i < 3; i++) {
            check(helper, DfsCompat.staminaPercent(player) == -1,
                    "缓存路径下体力读取仍应为 -1（第 " + (i + 1) + " 次）");
        }
    }

    /** {@link DfsCompat#clearCacheForTests()} 后可重新探测，降级语义不变。 */
    private void run_clearCacheReProbe(GameTestHelper helper) {
        ServerPlayer player = makeTestPlayer(helper);
        DfsCompat.clearCacheForTests();
        check(helper, !DfsCompat.isLoaded(),
                "清缓存后重新探测仍应为未安装");
        check(helper, DfsCompat.staminaPercent(player) == -1,
                "清缓存后体力读取仍应安全返回 -1");
        check(helper, !DfsCompat.resetSkills(player),
                "清缓存后技能重置仍应返回 false 且不抛异常");
        check(helper, DfsCompat.selectedCharacterId(player) == null,
                "清缓存后干员 id 仍应为 null");
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /**
     * 构造一个不经过登录流程的 {@link ServerPlayer}（同 {@code ExtractServiceTests}）。
     */
    private static ServerPlayer makeTestPlayer(GameTestHelper helper) {
        ServerLevel level = (ServerLevel) helper.getLevel();
        return new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), "test-mock-player"));
    }

    private static void check(GameTestHelper helper, boolean ok, String message) {
        if (!ok) {
            helper.fail(message);
        }
    }

    // ---------------- 合并后的用例（精简 @GameTest 数量） ----------------

    /** 合并用例：dfsNotInstalled / staminaUnavailable / resetSkillsUnavailable / characterUnavailable（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void dfsUnavailableSemantics(GameTestHelper helper) {
        run_dfsNotInstalled(helper);
        run_staminaUnavailable(helper);
        run_resetSkillsUnavailable(helper);
        run_characterUnavailable(helper);
        helper.succeed();
    }

    /** 合并用例：probeCacheStable / clearCacheReProbe（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void dfsProbeAndCacheReset(GameTestHelper helper) {
        run_probeCacheStable(helper);
        run_clearCacheReProbe(helper);
        helper.succeed();
    }
}
