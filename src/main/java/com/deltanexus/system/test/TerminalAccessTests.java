package com.deltanexus.system.test;

import com.deltanexus.system.server.TerminalService;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraftforge.common.util.FakePlayerFactory;

/**
 * P 键终端面板（{@code TerminalScreen}）的准入回归测试。
 *
 * <p>面板里全是配置页（战局 / 战利品 / 弹道 / 世界规则……），普通玩家打开只会看到点不动的东西，
 * 而每个配置包在服务端本来就会再判一次 OP 2——所以把「面板本身」也挡在 OP 2 之外，
 * 让权限判断只有一处在客户端看得见的地方。</p>
 *
 * <p>覆盖两点：</p>
 * <ol>
 *   <li><b>门槛值</b>：0 / 1 不放行，2 / 4 放行（{@code hasPermissions} 语义 = 等级 &gt;= 要求）；</li>
 *   <li><b>服务端拒绝路径</b>：没有 OP 的假玩家请求打开时返回 {@code false}，不给他发任何打开界面的包。</li>
 * </ol>
 */
public final class TerminalAccessTests {

    /** GameTest 需要实例化测试类，因此构造器必须公有。 */
    public TerminalAccessTests() {
    }

    /** 注册到 GameTest 注册表（由 {@code DeltaNexus} 构造器接线）。 */
    public static void register() {
        GameTestRegistry.register(TerminalAccessTests.class);
    }

    /** 门槛值契约：OP 2 起放行，低于 2 一律拒绝。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void requiresOpTwo(GameTestHelper helper) {
        if (TerminalService.REQUIRED_PERMISSION != 2) {
            helper.fail("P 面板门槛应固定为 OP 2，实际 " + TerminalService.REQUIRED_PERMISSION);
            return;
        }
        check(helper, !TerminalService.allowed(0), "权限 0 不该放行");
        check(helper, !TerminalService.allowed(1), "权限 1 不该放行");
        check(helper, TerminalService.allowed(2), "权限 2 应该放行");
        check(helper, TerminalService.allowed(4), "权限 4 应该放行");
        helper.succeed();
    }

    /** 服务端拒绝路径：无 OP 的假玩家请求打开终端时被挡下（返回 false）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void fakePlayerDenied(GameTestHelper helper) {
        var player = FakePlayerFactory.getMinecraft(helper.getLevel());
        check(helper, !player.hasPermissions(TerminalService.REQUIRED_PERMISSION),
                "假玩家不该自带 OP 2");
        check(helper, !TerminalService.requestOpen(player), "无 OP 玩家请求打开终端应被拒绝");
        helper.succeed();
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
