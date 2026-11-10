package com.deltanexus.system.client.gui;

import com.deltanexus.system.door.KeyPackMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * 钥匙包界面（0.6.0Beta B2）。
 *
 * <p>极简版：不画自定义贴图，直接复用原版容器界面的九宫格背景，只把 9 格摆成一行 +
 * 玩家背包 36 格。理由：{@code AGENTS.md} §5「能静态验证的先静态验证」——先保证能开、
 * 能拿放、只读时点不动，配色留到有目视条件时再调。</p>
 *
 * <p>只读状态下槽位由服务端 {@code KeyPackMenu.KeyPackSlot} 的
 * {@code mayPlace}/{@code mayPickup} 拦住，界面侧不需要额外判断。</p>
 */
public class KeyPackScreen extends AbstractContainerScreen<KeyPackMenu> {

    /** 一行 9 格时的界面宽度（原版 9 列箱子同宽）。 */
    private static final int WIDTH = 176;

    public KeyPackScreen(KeyPackMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = WIDTH;
        this.imageHeight = 133;
        this.inventoryLabelY = this.imageHeight - 94;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = (this.width - this.imageWidth) / 2;
        int y = (this.height - this.imageHeight) / 2;
        // 原版箱子界面底图（通用 176×166 的九宫格，裁到 133 高不会露白）
        graphics.blit(TEXTURE, x, y, 0, 0, this.imageWidth, this.imageHeight);
    }

    /** 原版箱子界面底图。 */
    private static final net.minecraft.resources.ResourceLocation TEXTURE =
            new net.minecraft.resources.ResourceLocation("minecraft", "textures/gui/container/generic_54.png");
}
