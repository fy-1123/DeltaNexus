package com.deltanexus.system.mixin.dfs;

import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 「禁用可进入地区」—— 把 DFS 的图1（{@code HomeScreen}，标题「可进入地区」）整个封掉
 * （用户 m12193 + m12387，B11 第 5 条补丁）。
 *
 * <p><b>用户拍板的语义</b>：图1 = 可进入地区、图2 = 开始游戏页；「禁用图一」= 那个界面
 * <b>用不了</b>；被禁用的界面改成<b>纯色底（不画内容）</b>；如果「禁用图一」开着、
 * 「搜打撤战局」开关又是关的，那就只剩一块纯色背景。</p>
 *
 * <p><b>三个注入点，各管一件事</b>：</p>
 * <ul>
 *   <li>{@code m_88315_}（= {@code render}）HEAD 取消：只铺一块纯色底，
 *       标题、地区卡片、访客列表、按钮<b>一个都不画</b>。取消掉原方法意味着
 *       连 {@code super.render}（也就是所有 {@code renderable} 子控件）都不会跑，
 *       所以不需要逐个去 hide 控件。</li>
 *   <li>{@code m_6050_}（= {@code mouseClicked}）HEAD 返回 {@code true}：
 *       吞掉所有点击。返回 {@code true} 而不是 {@code false} 是有意的——
 *       {@code false} 会让事件继续冒泡给父屏幕，可能出现「明明禁用了却关掉了界面」这类怪事。</li>
 *   <li>{@code m_86600_}（= {@code tick}）HEAD 取消：这个界面每 40 tick 会给服务端发一次
 *       快照请求（{@code send(0, NONE, 0)}）。界面都不给看了，没必要继续打服务端。</li>
 * </ul>
 *
 * <p><b>为什么还要在 {@code DfsStartGameMixin} 里拦入口</b>：只把界面画成纯色的话，
 * 玩家点「无目标」还是能进去，看到一块纯色底会以为是 bug。所以那边在
 * {@code isNoTargetClicked} 命中时直接吞掉点击，<b>连界面都不打开</b>——
 * 「用不了」应该是「进不去」，而不是「进去看到一块黑」。
 * 这里的三个注入点是第二道保险（例如玩家已经停在该界面时管理员才把开关打开）。</p>
 *
 * <p><b>{@code @Pseudo} / {@code require = 0} / {@code remap = false}</b>：与
 * {@code DfsWorkbenchDataMixin} 同一套理由——DFS 是软依赖，目标类缺失或版本不同时
 * 静默跳过；{@code m_88315_} 这类名字虽然是 SRG 形式，但这里是 DFS 编译产物里的真实方法名，
 * 不在本模组 refmap 内，走 remap 会被改错。</p>
 *
 * <p><b>放 {@code "client"} 数组</b>：本类引用 {@code GuiGraphics}，专用服务端不该加载。</p>
 */
@Pseudo
@Mixin(targets = "com.rzy.dealt_force_skills.client.screen.HomeScreen", remap = false)
public class DfsHomeMixin {

    /** 纯色底的填充色：沿用 DFS 这个界面自己的背景色 {@code -15853543}（{@code 0xFF0E0F19}）。 */
    private static final int SOLID_BG = 0xFF0E0F19;

    /**
     * 禁用时只铺纯色底，不画任何内容。
     *
     * <p>用窗口的 GUI 尺寸铺满（这个界面本来就是一整屏），而不是从 {@code GuiGraphics} 猜。</p>
     *
     * <p><b>两个开关的组合</b>（用户 m12193 原话「如果即禁用了图一搜打撤战局开关又是关的，
     * 那么就显示纯色背景」）：</p>
     * <ul>
     *   <li>只禁用图1、战局仍开 → 纯色底 + 一行「可进入地区已被禁用」+ 一行原因；</li>
     *   <li>禁用图1 且战局也关 → <b>只剩纯色底，一个字都不画</b>。</li>
     * </ul>
     */
    @Inject(method = "m_88315_", at = @At("HEAD"), cancellable = true, require = 0)
    private void dn$solidOnly(GuiGraphics graphics, int mouseX, int mouseY, float partialTick,
                              CallbackInfo ci) {
        try {
            if (!DfsLinkConfig.homeDisabled()) {
                return;
            }
            if (graphics == null) {
                return;
            }
            net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
            if (minecraft == null) {
                return;
            }
            int width = minecraft.getWindow().getGuiScaledWidth();
            int height = minecraft.getWindow().getGuiScaledHeight();
            graphics.fill(0, 0, width, height, SOLID_BG);

            // 战局开关也关着 = 用户要的「纯色背景」，一个字都不画。
            if (!DfsLinkConfig.raidEnabled()) {
                ci.cancel();
                return;
            }
            net.minecraft.client.gui.Font font = minecraft.font;
            if (font != null) {
                net.minecraft.network.chat.Component title =
                        net.minecraft.network.chat.Component.translatable(
                                "gui.dn.dfs.home_disabled.title");
                net.minecraft.network.chat.Component line =
                        net.minecraft.network.chat.Component.translatable(
                                "gui.dn.dfs.home_disabled.line");
                graphics.drawCenteredString(font, title, width / 2, height / 2 - 10, 0xFFE0E0E0);
                graphics.drawCenteredString(font, line, width / 2, height / 2 + 6, 0xFF9AA3B2);
            }
            ci.cancel();
        } catch (Throwable ignored) {
            // 注入点绝不抛：抛了就是把 DFS 的界面打崩。放行原渲染，行为与未装本模组一致。
        }
    }

    /** 禁用时吞掉所有点击（返回 true = 已处理，不再冒泡）。 */
    @Inject(method = "m_6050_", at = @At("HEAD"), cancellable = true, require = 0)
    private void dn$swallowClick(double mouseX, double mouseY, int button,
                                 CallbackInfoReturnable<Boolean> cir) {
        try {
            if (DfsLinkConfig.homeDisabled()) {
                cir.setReturnValue(true);
            }
        } catch (Throwable ignored) {
            // 同上：静默放行。
        }
    }

    /** 禁用时不再每 40 tick 向服务端要一次快照。 */
    @Inject(method = "m_86600_", at = @At("HEAD"), cancellable = true, require = 0)
    private void dn$skipTick(CallbackInfo ci) {
        try {
            if (DfsLinkConfig.homeDisabled()) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // 同上：静默放行。
        }
    }
}
