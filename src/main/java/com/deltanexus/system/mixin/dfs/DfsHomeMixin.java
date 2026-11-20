package com.deltanexus.system.mixin.dfs;

import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 「禁用可进入地区」—— 把 DFS 的图1（{@code HomeScreen}，标题「可进入地区」）整个封掉
 * （用户 m12193 + m12387，B11 第 5 条补丁）。
 *
 * <p><b>用户拍板的语义</b>：图1 = 可进入地区、图2 = 开始游戏页；「禁用图一」= 那个界面
 * <b>用不了</b>；被禁用的界面改成<b>纯色底（不画内容）</b>；如果「禁用图一」开着、
 * 「搜打撤战局」开关又是关的，那就只剩一块纯色背景。</p>
 *
 * <h2>★ 三个注入点，全部按 {@code javap} 实测的描述符写（2026-11-20 崩服修复）</h2>
 *
 * <p>上一版把「吞点击」挂在 {@code m_6050_} 上，签名称写成 {@code (DDI)Z}——
 * <b>实际 {@code m_6050_} 是 {@code mouseScrolled(DDD)Z}（滚轮），第三个参数是 {@code double}</b>。
 * 描述符对不上，Mixin 在 APPLY 阶段直接抛
 * {@code InvalidInjectionException: Expected (DDD...)V but found (DDI...)V}，
 * 把客户端整个崩掉（崩溃报告 {@code crash-2026-11-20_17.05.25-client.txt}）。</p>
 *
 * <p><b>★ 顺带纠正一个我一直搞错的认知</b>：{@code require = 0} <b>不能</b>防止描述符错误。
 * 它只负责「注入点找不到时静默跳过」；一旦注入点找到了、但回调参数与方法签名不匹配，
 * 照样在 APPLY 阶段抛 {@code InvalidInjectionException}，而且是<b>致命</b>的。
 * 所以软依赖 Mixin 的正确做法是：<b>每次改注入点都拿 {@code javap} 核对一遍真实签名</b>，
 * 不能指望 {@code require = 0} 兜底。</p>
 *
 * <p><b>为什么不用「拦 mouseClicked」而是「清空控件」</b>：{@code HomeScreen} 自己
 * <b>没有覆写 {@code m_6375_}（mouseClicked）</b>——点击是父类 {@code Screen} 分发给
 * {@code children} 里的控件处理的。也就是说「在 HomeScreen 上拦点击」这个注入点
 * 根本不存在（上一版写了，就算签名对也只是 {@code require = 0} 静默跳过）。
 * 改成在 {@code init} 返回后把 {@code renderables} 与 {@code children} 清空：
 * 控件没了，点击和滚轮都无处可分发，比逐个拦方法彻底，而且不依赖任何 DFS 内部方法名。</p>
 *
 * <h2>三个注入点</h2>
 * <ul>
 *   <li>{@code m_88315_ = render(GuiGraphics,int,int,float)} HEAD 取消：只铺一块纯色底，
 *       标题、地区卡片、访客列表、按钮<b>一个都不画</b>。</li>
 *   <li>{@code m_7856_ = init()} RETURN：清空控件列表（见上）。放 RETURN 是因为原方法
 *       体内先调 {@code widgets()} 把按钮加进去，HEAD 清完立刻又被加回来。</li>
 *   <li>{@code m_86600_ = tick()} HEAD 取消：这个界面每 40 tick 会给服务端发一次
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
 * 静默跳过；{@code m_88315_} 这类名字虽然是 SRG 形式，但这里是 DFS 编译产物里的真实
 * 方法名，不在本模组 refmap 内，走 remap 会被改错。</p>
 *
 * <p><b>放 {@code "client"} 数组</b>：本类引用 {@code GuiGraphics} / {@code Screen}，
 * 专用服务端不该加载。</p>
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

    /**
     * 禁用时把控件全部摘掉 —— 点击与滚轮因此无处可分发。
     *
     * <p><b>为什么挂 {@code m_7856_}（{@code init}）的 RETURN 而不是 HEAD</b>：
     * 原方法体第一句就是 {@code widgets()}，HEAD 清完立刻又被加回来，等于没清。</p>
     *
     * <p><b>为什么清两个列表</b>：{@code renderables} 管绘制、{@code children} 管事件分发，
     * 是两个独立的 {@code List}（{@code Screen} 里分别声明），只清一个会出现
     * 「画不出来但点得到」或「看不到也点不到、但滚轮还在动」。</p>
     *
     * <p>用 {@code (Screen)(Object) this} 而不是 {@code @Shadow}：字符串 {@code targets}
     * 形式下没法声明 {@code @Shadow}（同 {@code DfsStartGameMixin} 读私有字段的理由）。</p>
     */
    @Inject(method = "m_7856_", at = @At("RETURN"), require = 0)
    private void dn$stripWidgets(CallbackInfo ci) {
        try {
            if (!DfsLinkConfig.homeDisabled()) {
                return;
            }
            Screen self = (Screen) (Object) this;
            self.renderables.clear();
            // children() 返回的是内部那个 List 本身（javap 确认：getfield children; areturn），
            // 所以能就地清空。用 raw type 是因为它的泛型是 `? extends GuiEventListener`，
            // 直接 clear() 编译不过（通配符不能写）。
            @SuppressWarnings({"rawtypes", "unchecked"})
            java.util.List rawChildren = self.children();
            rawChildren.clear();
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
