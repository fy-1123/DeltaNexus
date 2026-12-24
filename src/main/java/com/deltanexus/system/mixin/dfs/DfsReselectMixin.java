package com.deltanexus.system.mixin.dfs;

import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 「特勤处开关」的后半句——<b>包括换角色</b>（用户 m20931）。
 *
 * <p><b>用户原话</b>：<i>「添加功能：特勤处开关，开启后直接禁用dfs特勤处界面，包括换角色」</i>。
 * 前半句「特勤处界面」由 {@link DfsGtiScreenMixin} 拦，本类拦「换角色」。</p>
 *
 * <p><b>★ DFS 的「换角色界面」到底是什么</b>（已实测确认，不是猜的）：
 * 它是 {@code DFGUI_MAIN}（DFS 的主壳）切到<b>「特战干员」页签</b>
 * （{@code OPERATOR_TAB_INDEX = 2}），绘制在 {@code Operator} 类里。
 * 打开它的唯一入口是 {@code DFGUI_MAIN.openToOperator()}：
 * </p>
 * <pre>
 * public static void openToOperator() {
 *     lastSelectedTab = OPERATOR_TAB_INDEX;
 *     StartGameScreen.closeOverlayPanels();
 *     Minecraft.getInstance().setScreen(new DFGUI_MAIN());
 * }
 * </pre>
 *
 * <p>全仓有 <b>8 个调用点</b>，全部落在同一个方法上：
 * {@code CommanderInputHandler:65} / {@code GamblerInputHandler:122} / {@code GhrothInputHandler:49} /
 * {@code LexNinjiaInputHandler:118} / {@code SaeedInputHandler:81} /
 * {@code SpecialOperationsBaseInputHandler:43} / {@code UndeadInputHandler:71} /
 * {@code ClientCharacterSelectionState:358}（服务端回包触发的那个）。
 * <b>拦这一个方法就把 8 条路全堵上了</b>——这正是「包括换角色」想要的。</p>
 *
 * <p><b>为什么拦 {@code openToOperator} 而不是 {@code Operator.render}</b>：
 * 拦绘制只能让界面变空，玩家仍会看到一个只剩边框的壳，而且鼠标还能点。
 * 拦入口才是「禁用」。{@link #dn$blockOperator()} 里 {@code ci.cancel()} 之后
 * {@code setScreen} 不执行，玩家留在原界面。</p>
 *
 * <p><b>★ 为什么不能拦 {@code DFGUI_MAIN.m_7856_}（{@code init}）</b>：
 * {@code DFGUI_MAIN} 同时也是 DFS 的「开始游戏页」和「后勤页」的宿主，
 * 那些页面由 {@code openToLogistics()} 等别的入口打开。拦 init 会把整个 DFS 主壳砸掉，
 * 远超用户要的「特勤处 + 换角色」。</p>
 *
 * <p><b>与 {@link DfsUnlimitedReselectMixin} 的关系</b>：那个管「打开之后要不要付浮木」，
 * 本类管「能不能打开」。<b>本类优先</b>——界面都打不开，就无所谓付不付钱了。</p>
 *
 * <p><b>放 {@code "client"} 数组</b>：{@code DFGUI_MAIN} 是客户端界面类。</p>
 *
 * <p>{@code @Pseudo} + 字符串 {@code targets} + {@code require = 0} + {@code remap = false}
 * 是软依赖 Mixin 的唯一写法（DFS 未安装时静默跳过）。</p>
 */
@Pseudo
@Mixin(targets = "mccfk.DeltaForce.java.client.screen.DFGUI_MAIN", remap = false)
public class DfsReselectMixin {

    /**
     * 开关打开时吞掉「打开换角色页」的请求。
     *
     * <p>静态方法，所以注入方法也必须是 {@code static}；无参数，只收 {@link CallbackInfo}。</p>
     */
    @Inject(method = "openToOperator", at = @At("HEAD"), cancellable = true, require = 0)
    private static void dn$blockOperator(CallbackInfo ci) {
        try {
            if (DfsLinkConfig.specialOpsDisabled()) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // 注入点绝不抛。静默放行，DFS 原行为不变。
        }
    }

    /**
     * 开关打开时吞掉「长按打开 DFS 主壳（开始游戏页）」的请求。
     *
     * <p><b>用户原话</b>（m13190 反馈 1 期第 7 条）：<i>「在禁用了之后长按按键还是可以打开」</i>，
     * 截图落在 {@code DFGUI_MAIN}。</p>
     *
     * <p><b>★ 为什么 {@link #dn$blockOperator} 拦不住它（javap 取证）</b>：
     * 长按和短按走的是<b>两个不同的入口</b>。{@code SpecialOperationsBaseInputHandler.tick}
     * 的字节码：</p>
     * <pre>
     * // 按住 CHARACTER_SELECT 且 mc.screen == null，heldTicks 累加
     * 82: bipush 15
     * 84: if_icmplt 148            // 不足 15 tick 就不算长按
     * 87: iconst_1
     * 88: putstatic longTriggered
     * 91: invokestatic DFGUI_MAIN.openToStart:()V      ← 长按走这里
     * ...
     * // 松开且没触发过长按
     * 126: ifeq 135
     * 129: invokestatic DFGUI_MAIN.openToOperator:()V  ← 短按走这里（已拦）
     * </pre>
     * <p>也就是说：短按进「特战干员」页（{@code openToOperator}），长按进「开始游戏」页
     * （{@code openToStart}）。只拦前者，玩家按住不放照样能打开整个 DFS 主壳——
     * 看起来就是「禁用了还是能开」。</p>
     *
     * <p><b>为什么拦 {@code openToStart} 不会误伤</b>：本注入只在
     * {@link DfsLinkConfig#specialOpsDisabled()} 为真时生效，而该开关的语义是
     * 「禁用 DFS 特勤处界面，包括换角色」——玩家主动要求整块关掉，长按绕过显然属于漏网。</p>
     */
    @Inject(method = "openToStart", at = @At("HEAD"), cancellable = true, require = 0)
    private static void dn$blockStartPage(CallbackInfo ci) {
        try {
            if (DfsLinkConfig.specialOpsDisabled()) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // 注入点绝不抛。静默放行，DFS 原行为不变。
        }
    }
}
