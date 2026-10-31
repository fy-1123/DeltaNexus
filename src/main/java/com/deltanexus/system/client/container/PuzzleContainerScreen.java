package com.deltanexus.system.client.container;

import com.deltanexus.system.client.gui.DnUiTheme;
import com.deltanexus.system.container.PuzzleContainerMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * 解谜容器界面（0.6.0Beta W5-C/W6 收尾）。
 *
 * <p>服务端在解谜成功后才打开 {@link PuzzleContainerMenu}，客户端必须注册一个对应屏幕，
 * 否则收到菜单打开包会因为「没有屏幕」而断连（W5-C 风险 #7）。</p>
 *
 * <p>不依赖贴图：直接按 {@link DnUiTheme} 的战术面板配色画底 + 标题 + 槽位边框，
 * 高度按容器行数自适应（与原版箱子一致的间距）。</p>
 */
public class PuzzleContainerScreen extends AbstractContainerScreen<PuzzleContainerMenu> {

    /** 容器行数（1..6），用于计算面板高度。 */
    private final int rows;

    public PuzzleContainerScreen(PuzzleContainerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        int size = menu.container().getContainerSize();
        this.rows = Math.max(1, (size + 8) / 9);
        // 容器区起点 y=18、每行 18；玩家背包在 rows*18 之后再留 14 的间距（与菜单槽位一致）。
        this.imageWidth = 176;
        this.imageHeight = 18 + rows * 18 + 14 + 3 * 18 + 58 + 10;
        this.inventoryLabelY = 18 + rows * 18 + 14 + 3 * 18 + 2;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int left = (this.width - this.imageWidth) / 2;
        int top = (this.height - this.imageHeight) / 2;
        graphics.fill(left, top, left + this.imageWidth, top + this.imageHeight, DnUiTheme.PANEL_BACKGROUND);
        // 容器槽位底 + 边框（槽位坐标来自菜单：8 + col*18, 18 + row*18）。
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < 9; col++) {
                int x = left + 8 + col * 18;
                int y = top + 18 + row * 18;
                graphics.fill(x - 1, y - 1, x + 17, y + 17, DnUiTheme.SLOT_BACKGROUND);
            }
        }
        // 玩家背包槽位
        int playerTop = top + 18 + rows * 18 + 14;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                int x = left + 8 + col * 18;
                int y = playerTop + row * 18;
                graphics.fill(x - 1, y - 1, x + 17, y + 17, DnUiTheme.SLOT_BACKGROUND);
            }
        }
        for (int col = 0; col < 9; col++) {
            int x = left + 8 + col * 18;
            int y = playerTop + 58;
            graphics.fill(x - 1, y - 1, x + 17, y + 17, DnUiTheme.SLOT_BACKGROUND);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        this.renderTooltip(graphics, mouseX, mouseY);
    }
}
