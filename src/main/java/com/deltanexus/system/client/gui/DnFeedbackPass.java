package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.mixin.GuiAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 界面内反馈层（0.5.1Beta，修复 P2）——把动作栏文本重绘到全屏界面之上。
 *
 * <p>vanilla 的 {@code GameRenderer} 在绘制 Screen 之前先绘制 HUD，动作栏文本位于
 * {@code screenHeight - 68}；特勤处 / 工作台等自绘界面面板会盖住该区域，导致
 * 「缺少材料」等提示看不见。这里在 {@code ScreenEvent.Render.Post}（最低优先级）
 * 把当前动作栏文本重绘到界面顶部居中。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT)
public final class DnFeedbackPass {

    private DnFeedbackPass() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderPost(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof DnScreenFeedback)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        GuiAccessor acc = (GuiAccessor) mc.gui;
        Component msg = acc.dn$overlayMessage();
        if (msg == null || acc.dn$overlayMessageTime() <= 0) {
            return;
        }
        GuiGraphics gg = event.getGuiGraphics();
        int sw = event.getScreen().width;
        int textW = mc.font.width(msg);
        int x = (sw - textW) / 2;
        int y = 34;
        // ★ B12-D：动作栏提示也走设计令牌（底色是面板底、描边用信息蓝、文字用主文字色）。
        gg.fill(x - 6, y - 4, x + textW + 6, y + 12,
                DnTokens.withAlpha(DnTokens.BG_BASE, 0xE0));
        gg.renderOutline(x - 6, y - 4, textW + 12, 16, DnTokens.INFO);
        gg.drawString(mc.font, msg, x, y, DnTokens.TEXT_PRIMARY, false);
    }
}
