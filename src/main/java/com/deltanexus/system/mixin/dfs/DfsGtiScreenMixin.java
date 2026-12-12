package com.deltanexus.system.mixin.dfs;

import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 「特勤处开关」（用户 m20931，B14-A 第一个开关）：开启后直接禁用 DFS 的特勤处界面。
 *
 * <p><b>用户原话</b>：<i>「添加功能：特勤处开关，开启后直接禁用dfs特勤处界面，包括换角色」</i>。
 * 后半句「包括换角色」由 {@link DfsReselectMixin} 承担（拦 {@code DFGUI_MAIN.openToOperator()}），
 * 本类只负责「特勤处界面」本身。</p>
 *
 * <p><b>拦哪个方法</b>：DFS 的特勤处入口是
 * {@code com.rzy.dealt_force_skills.client.screen.GtiSpecialOperationsScreen}
 * （一个只有两个按钮的小界面：{@code gti.base} → 特勤处基地、{@code gti.market} → 交易行）。
 * 它唯一的打开方式是那个类自己的 {@code public static void open()}：
 * {@code Minecraft.getInstance().setScreen(new GtiSpecialOperationsScreen())}。
 * 全仓只有 {@code network/S2C_OpenGtiSpecialOperations} 一处调用它，
 * 而 {@code ClientPacketFacades} 里还有一个同名转发壳（走 {@code ClientPacketBridge.invoke}
 * 反射到同一个 {@code open}）——两条路最终都落在同一个 {@code open()} 上，
 * <b>所以拦这一个方法就够了</b>。</p>
 *
 * <p><b>为什么不在 {@code S2C_OpenGtiSpecialOperations} 上拦</b>：那是网络包，
 * 拦它等于改协议语义；而且 {@code ClientPacketFacades} 那条反射路径不经过包类。
 * 拦界面入口是最小、最贴近「禁用这个界面」字面意思的位置。</p>
 *
 * <p><b>为什么不拦 {@code SpecialOperationsBaseScreen}</b>：那是<b>战局内</b>的主界面，
 * 不是特勤处。用户说的是「特勤处界面」，砸掉战局主界面会连带把正常玩法打掉。</p>
 *
 * <p><b>为什么拦的是 {@code open()} 而不是构造器</b>：构造器是 {@code private}，
 * 只有 {@code open()} 会调它；拦 {@code open()} 语义更清楚，也不会在别的类
 * 复用构造器时误伤。</p>
 *
 * <p><b>{@code @Pseudo} + 字符串 {@code targets} + {@code require = 0} + {@code remap = false}</b>
 * 四条是软依赖 Mixin 的唯一写法（与 {@link DfsStartGameMixin} 一致）：
 * DFS 未安装时目标类不存在，静默跳过而不是让客户端启动失败；
 * {@code open} 是 DFS 自己的方法名，不在本模组 refmap 里，走 remap 会被改错。</p>
 *
 * <p><b>放 {@code "client"} 数组</b>：目标类是客户端界面类，专用服务端不该加载本 Mixin。</p>
 */
@Pseudo
@Mixin(targets = "com.rzy.dealt_force_skills.client.screen.GtiSpecialOperationsScreen", remap = false)
public class DfsGtiScreenMixin {

    /**
     * 开关打开时吞掉 {@code open()}，界面不出现。
     *
     * <p>{@code ci.cancel()} 让整个静态方法直接返回——{@code setScreen} 不会执行，
     * 玩家看到的仍是原来那个界面（通常是他按 GTI 入口之前所在的地方）。
     * 这里<b>不弹提示</b>：管理员主动关掉的功能，静默比每次点都弹一句更符合预期。</p>
     */
    @Inject(method = "open", at = @At("HEAD"), cancellable = true, require = 0)
    private static void dn$blockGtiScreen(CallbackInfo ci) {
        try {
            if (DfsLinkConfig.specialOpsDisabled()) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // 注入点绝不抛：抛了就是把 DFS 的界面入口打崩。静默放行，DFS 原行为不变。
        }
    }
}
