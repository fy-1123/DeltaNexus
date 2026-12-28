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
        // 30 期：原版「1 行箱子」高度是 114 + 1*18 = 132（原来写 133，标签与底边都差 1px）；
        // 菜单槽位是 18 / 50 / 68 / 86 / 108，正好对齐这个高度。
        this.imageHeight = 132;
        this.inventoryLabelY = this.imageHeight - 94;
    }

    // 30 期：删掉 render 覆写——AbstractContainerScreen.render 已经依次做 renderBackground → renderBg → 控件 → renderTooltip，
    // 原覆写再调一次 renderBackground 会把背景 / 模糊叠两遍。

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = (this.width - this.imageWidth) / 2;
        int y = (this.height - this.imageHeight) / 2;
        // 30 期：generic_54 是 6 行（222 高）图集，直接按 132 高 blit 会把玩家背包底图裁掉、只剩箱子区。
        // 按原版单行箱子的拼法分三段贴：顶栏 18 + 一行箱格 18 + 玩家区（源图 126 起，高 96）= 132。
        graphics.blit(TEXTURE, x, y, 0, 0, this.imageWidth, 18);
        graphics.blit(TEXTURE, x, y + 18, 0, 18, this.imageWidth, 18);
        graphics.blit(TEXTURE, x, y + 36, 0, 126, this.imageWidth, 96);
    }

    /** 原版箱子界面底图。 */
    private static final net.minecraft.resources.ResourceLocation TEXTURE =
            new net.minecraft.resources.ResourceLocation("minecraft", "textures/gui/container/generic_54.png");
}
