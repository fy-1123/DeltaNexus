package com.deltanexus.system.client.gui;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.bullet.BulletTaczAccess;
import com.deltanexus.system.client.ClientBulletState;
import com.deltanexus.system.client.hud.DnHudConfig;
import com.deltanexus.system.client.hud.HudElement;
import com.deltanexus.system.compat.TaczRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 子弹等级小框（W15 D2：屏幕左侧、竖直居中的独立小面板）。
 *
 * <p>W15 起子弹等级不再画在右上角的统一 HUD 里，而是单独一块只有<b>等级数字</b>的小框
 * （例如 {@code 3}，取自 {@link ClientBulletState#selectedLevel()}）。位置 = 屏幕左侧、竖直中部，
 * 再叠加 HUD 编辑器的 {@code offsetX/offsetY} 微调，并对四条边做 clamp，屏幕再小也不会越界。</p>
 *
 * <p>显示条件（全部满足才画）：</p>
 * <ul>
 *   <li>HUD 元素 {@link HudElement#BULLET_TIER} 开启（HUD 编辑器里可关）；</li>
 *   <li>TACZ 已加载（{@link TaczRuntime#taczLoaded()}）；</li>
 *   <li>主手或副手拿着 TACZ 枪械（复用 {@link BulletTaczAccess#isGun} 判定，不重复实现）；</li>
 *   <li>服务端已下发当前选中等级（{@code selectedLevel() > 0}）——没有等级时整块不显示。</li>
 * </ul>
 *
 * <p>本类通过 {@code RegisterGuiOverlaysEvent} 在 mod 事件总线上自注册。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class BulletLevelHudOverlay {

    private static final String OVERLAY_ID = "bullet_level_hud";

    private static final int PAD = 4;
    private static final int LINE_H = 9;
    private static final int MARGIN = 6;
    /** 小框最小宽度：个位数等级也能看出是个框，且点击感与其它 HUD 元素一致。 */
    private static final int MIN_W = 16;

    private BulletLevelHudOverlay() {
    }

    @SubscribeEvent
    public static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll(OVERLAY_ID, (gui, graphics, partialTick, screenWidth, screenHeight) ->
                render(graphics, screenWidth, screenHeight));
    }

    private static void render(GuiGraphics graphics, int screenWidth, int screenHeight) {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        if (player == null || minecraft.options.hideGui) {
            return;
        }
        if (!DnHudConfig.get().enabled(HudElement.BULLET_TIER)) {
            return;
        }
        if (!TaczRuntime.taczLoaded()) {
            return;
        }
        int level = ClientBulletState.selectedLevel();
        if (level <= 0) {
            return;
        }
        // 只在手上确实拿着 TACZ 枪械时显示：复用子弹模块的软依赖判定，避免两套逻辑漂移。
        if (!BulletTaczAccess.isGun(player.getMainHandItem())
                && !BulletTaczAccess.isGun(player.getOffhandItem())) {
            return;
        }

        String text = Integer.toString(level);
        var font = minecraft.font;
        int panelWidth = Math.max(MIN_W, font.width(text) + 2 * PAD);
        int panelHeight = font.lineHeight + 2 * PAD;
        // 左侧、竖直中部 + 编辑器偏移；再夹进屏幕，保证小屏幕/大偏移时不越界。
        int x = MARGIN + DnHudConfig.get().offsetX();
        int y = (screenHeight - panelHeight) / 2 + DnHudConfig.get().offsetY();
        x = clamp(x, MARGIN, Math.max(MARGIN, screenWidth - panelWidth - MARGIN));
        y = clamp(y, MARGIN, Math.max(MARGIN, screenHeight - panelHeight - MARGIN));

        DnUiTheme.drawPanelShell(graphics, x, y, panelWidth, panelHeight);
        DnUiTheme.drawStringWithShadow(graphics, font, text,
                x + (panelWidth - font.width(text)) / 2, y + PAD, DnUiTheme.TEXT_PRIMARY);
    }

    private static int clamp(int value, int min, int max) {
        if (value < min) {
            return min;
        }
        return Math.min(value, max);
    }
}
