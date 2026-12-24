package com.deltanexus.system.mixin;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 输入框文字<b>去掉阴影</b>（用户 m13190 反馈 1 期第 3 条）。
 *
 * <p><b>用户原话</b>：<i>「重影看到怪怪的，不要加粗或者什么」</i>（截图
 * {@code 2026-12-19_13-33-30}，战局详细配置页的 {@code factory} 一行）。</p>
 *
 * <p><b>★ 根因（javap 取证，不是猜的）</b>：{@code EditBox.renderWidget} 里的三处文字绘制
 * 全部走 {@code GuiGraphics.drawString(Font, ..., int, int, int)} 这个 5 参重载，
 * 而该重载的字节码在 offset 8-9 是 {@code iconst_1 → drawString(..., Z)}——
 * <b>阴影是硬编码 {@code true} 的，{@code EditBox} 没有任何开关</b>：</p>
 * <pre>
 * // EditBox.renderWidget 字节码（forge-1.20.1-47.4.10 mapped）
 * 354: invokevirtual GuiGraphics.drawString:(Font;FormattedCharSequence;III)I   // 正文前半
 * 496: invokevirtual GuiGraphics.drawString:(Font;FormattedCharSequence;III)I   // 正文后半
 * 537: invokevirtual GuiGraphics.drawString:(Font;Component;III)I               // hint
 * 571: invokevirtual GuiGraphics.drawString:(Font;String;III)I                  // suggestion
 * 635: invokevirtual GuiGraphics.drawString:(Font;String;III)I                  // 光标 "_"
 * </pre>
 *
 * <p><b>为什么在本模组的浅色玻璃底上特别难看</b>：阴影是「右下各 1px 的同色深压」，
 * 深色底上根本看不见，白透玻璃底上就变成第二层字——用户说的「重影」「加粗」都是它。</p>
 *
 * <p><b>为什么用 {@code @Redirect} 而不是自写 {@code DnEditBox}</b>：本模组有
 * 二十多个界面各自 {@code new EditBox(...)}（战局详细配置一页就有几十个），
 * 换类要逐处改且以后新页面容易漏。{@code @Redirect} 在 {@code EditBox} 自己身上改一次，
 * <b>全模组所有输入框同时生效</b>，新页面天然继承。</p>
 *
 * <p><b>{@code require = 0}</b>：这是原版类，不是软依赖；但万一以后升级 MC 改了
 * {@code renderWidget} 的实现，宁可静默退化成「有阴影」也不让客户端启动失败。</p>
 *
 * <p><b>放 {@code "client"} 数组</b>：{@code GuiGraphics} / {@code EditBox} 都是纯客户端类，
 * 专用服务端不该加载本 Mixin。</p>
 */
@Mixin(EditBox.class)
public class EditBoxShadowMixin {

    /** {@code FormattedCharSequence} 正文（两处调用共用同一个重定向）。 */
    @Redirect(method = "renderWidget",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;drawString"
                            + "(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;III)I"),
            require = 0)
    private int dn$noShadowCharSequence(GuiGraphics graphics, Font font,
                                        FormattedCharSequence text, int x, int y, int color) {
        return graphics.drawString(font, text, x, y, color, false);
    }

    /** hint 文本。 */
    @Redirect(method = "renderWidget",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;drawString"
                            + "(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)I"),
            require = 0)
    private int dn$noShadowComponent(GuiGraphics graphics, Font font,
                                     Component text, int x, int y, int color) {
        return graphics.drawString(font, text, x, y, color, false);
    }

    /** suggestion 与光标下划线（两处 String 调用共用）。 */
    @Redirect(method = "renderWidget",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;drawString"
                            + "(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)I"),
            require = 0)
    private int dn$noShadowString(GuiGraphics graphics, Font font,
                                  String text, int x, int y, int color) {
        return graphics.drawString(font, text, x, y, color, false);
    }
}
