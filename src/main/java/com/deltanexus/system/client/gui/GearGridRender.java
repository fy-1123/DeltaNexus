package com.deltanexus.system.client.gui;

import com.deltanexus.system.client.GearClientState;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.grid.GridClassConfig;
import com.deltanexus.system.grid.GridEntry;
import com.deltanexus.system.grid.GridSize;
import com.deltanexus.system.grid.GridStore;
import com.deltanexus.system.grid.InventoryGridHandler;
import com.deltanexus.system.grid.StoreContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.Map;
import com.deltanexus.system.common.DnUiLayout;
import com.deltanexus.system.common.PlayerLayout;

/**
 * 胸挂 / 背包网格渲染管线（0.5.1Beta）：底框、物品、命中、悬停高亮、提示框。
 *
 * <p>0.5.0Beta 里这套管线被抄了三份——{@link DnInventoryScreen}、{@link WarehouseScreen}、
 * {@link GearWindowOverlay}——五条负载循环逐字相同，只有坐标来源与步距不同。本类收敛为唯一实现，
 * 几何全部由 {@link SlotXY} 回调决定（格子以 16×16 内容原点给出，步距由调用方传入）。</p>
 *
 * <p><b>两条入口</b>：</p>
 * <ul>
 *   <li>按 {@link GearKind}（背包 / 仓库界面：网格属于玩家装备栏，未装备时画「未装备」缺失块或不命中）；</li>
 *   <li>按 {@link StoreContainer}（浮动装备窗口：内容是服务端下发的任意一层网格，没有 GearKind，
 *       也不需要缺失块）。</li>
 * </ul>
 *
 * <p><b>刻意不做的统一</b>：</p>
 * <ul>
 *   <li>步距与纵向偏移由调用方传入（{@code pitch} / {@code offsetY}）：类塔克夫界面用
 *       {@link DnUiLayout#SLOT_PITCH}，{@link PlayerLayout} 同值但独立别名，窗口覆盖层另有自己的 PITCH；</li>
 *   <li>命中测试保留两条实现路径（见 {@link #cellAt} 的 {@code raycast} 参数）：界面走逐格遍历，
 *       浮动窗口走除法反算；两者在界内同解、越界同返回 -1，但改掉任何一方都会牵动各自既有的边界语义；</li>
 *   <li>悬停高亮与提示框是两个独立方法而非一个：0.5.0Beta 里它们是<b>两个渲染 pass</b>
 *       （高亮在物品层、提示在最上层且叠了 {@code TOOLTIP_Z}），合并会改变遮挡关系；</li>
 *   <li>{@link DnInventoryScreen#OFFSCREEN}（-20000）与 {@link WarehouseScreen} 的 -1000 同名不同义，
 *       与本类无关，不在此归一。</li>
 * </ul>
 *
 * <p>坐标系：所有回调都必须返回<b>与渲染相同的坐标空间</b>。{@code DnInventoryScreen} 在
 * {@code uiScale} 缩放下调用，因此它传入的必须是已经除过 scale 的逻辑坐标，本类不做任何缩放。</p>
 */
public final class GearGridRender {

    private GearGridRender() {
    }

    /**
     * 网格几何：把格内坐标（列 / 行）转成屏幕坐标。
     *
     * <p>{@code x(col)} 只依赖列号（各列等距），{@code y(row)} 只依赖行号——
     * 这与三处调用点的既有几何一致（行高恒为 pitch，纵向偏移已在 lambda 里并入）。</p>
     *
     * <p>本接口有两个抽象方法，<b>不能</b>标 {@code @FunctionalInterface}。</p>
     */
    public interface SlotXY {

        /** 列号 → 格子左边界 x（内容原点）。 */
        int x(int col);

        /** 行号 → 格子上边界 y（内容原点）。 */
        int y(int row);
    }

    // ==================================================================
    // 按 GearKind（玩家装备网格）
    // ==================================================================

    /**
     * 网格底框 + 已装备物品底图。未装备时画「未装备」缺失块并返回。
     *
     * <p>只画底框，物品本体由 {@link #drawItems} 在另一个 pass 画——这是调用点原有的分层，
     * 合并到一次调用会改变「物品压在底框之上」的次序。</p>
     *
     * @param kind    胸挂 / 背包
     * @param offsetY 网格首行 y（相对面板内容顶）
     * @param pitch   格步距
     * @param xy      几何回调
     */
    public static void drawSection(GuiGraphics gg, Font font, GearKind kind, int offsetY, int pitch, SlotXY xy) {
        StoreContainer box = equippedContainer(kind);
        if (box == null) {
            DnUiTheme.drawMissingGear(gg, font,
                    Component.translatable(kind == GearKind.RIG
                            ? "gui.dn.gear.empty_rig" : "gui.dn.gear.empty_backpack"),
                    xy.x(0), xy.y(offsetY), sectionBarWidth());
            return;
        }
        drawSection(gg, box, offsetY, pitch, xy);
    }

    // ==================================================================
    // 按 StoreContainer（浮动装备窗口 / 任意一层网格）
    // ==================================================================

    /**
     * 网格底框（跳过被跨格足迹覆盖的格；锚点格画稀有度底框，空格画普通底框）。
     *
     * <p>与 0.5.0Beta 的 {@code drawStorageSection} 底框循环、{@code GearWindowOverlay} 的网格底框循环
     * 逐行为同一实现。</p>
     */
    public static void drawSection(GuiGraphics gg, StoreContainer box, int offsetY, int pitch, SlotXY xy) {
        GridStore store = box.store();
        int cols = Math.max(1, store.width());
        for (int cell = 0; cell < store.size(); cell++) {
            if (box.isCovered(cell)) {
                continue;
            }
            int x = xy.x(cell % cols);
            int y = xy.y(offsetY + (cell / cols) * pitch);
            GridEntry entry = store.entryAt(cell);
            if (entry != null && !entry.isEmpty()) {
                DnUiTheme.drawRaritySlot(gg, x, y, entry.stack());
            } else {
                DnUiTheme.drawSlotBackdrop(gg, x, y);
            }
        }
    }

    /**
     * 网格物品本体（遍历锚点表，1x1 或 NxN 跨格）。
     *
     * @param font 原版物品数量角标的字体：仓库 / 背包界面传自身的 {@code font} 字段，
     *             浮动窗口传 {@code Minecraft.getInstance().font}
     */
    public static void drawItems(GuiGraphics gg, Font font, StoreContainer box, int offsetY, int pitch, SlotXY xy) {
        GridStore store = box.store();
        int cols = Math.max(1, store.width());
        for (Map.Entry<Integer, GridEntry> e : store.entries().entrySet()) {
            GridEntry entry = e.getValue();
            if (entry == null || entry.isEmpty()) {
                continue;
            }
            int anchor = e.getKey();
            drawEntry(gg, font, entry, xy.x(anchor % cols), xy.y(offsetY + (anchor / cols) * pitch));
        }
    }

    /** 网格物品本体（字体取 {@code Minecraft.getInstance().font}）。 */
    public static void drawItems(GuiGraphics gg, StoreContainer box, int offsetY, int pitch, SlotXY xy) {
        drawItems(gg, Minecraft.getInstance().font, box, offsetY, pitch, xy);
    }

    /** 命中测试（见 {@link #cellAt} 的 {@code raycast} 说明）。未命中返回 -1。 */
    public static int cellAt(StoreContainer box, int offsetY, int pitch, SlotXY xy,
                             double mouseX, double mouseY, boolean raycast) {
        GridStore store = box.store();
        int cols = Math.max(1, store.width());
        if (raycast) {
            int col = (int) Math.floor((mouseX - xy.x(0)) / pitch);
            int row = (int) Math.floor((mouseY - xy.y(offsetY)) / pitch);
            if (col < 0 || col >= cols || row < 0 || row >= store.rows()) {
                return -1;
            }
            return row * cols + col;
        }
        for (int cell = 0; cell < store.size(); cell++) {
            int x = xy.x(cell % cols);
            int y = xy.y(offsetY + (cell / cols) * pitch);
            if (DnUiTheme.inRect(mouseX, mouseY, x, y, pitch, pitch)) {
                return cell;
            }
        }
        return -1;
    }

    /** 悬停金框（锚点格；见 {@link #showHover}）。 */
    public static void showHover(GuiGraphics gg, StoreContainer box, int offsetY, int pitch,
                                 SlotXY xy, double mouseX, double mouseY, boolean raycast) {
        int show = anchorCellAt(box, offsetY, pitch, xy, mouseX, mouseY, raycast);
        if (show < 0) {
            return;
        }
        int cols = Math.max(1, box.store().width());
        DnUiTheme.drawSlotHover(gg, xy.x(show % cols), xy.y(offsetY + (show / cols) * pitch));
    }

    /** 悬停提示框（锚点格的物品；空锚点不画）。 */
    public static void showTooltip(GuiGraphics gg, Font font, StoreContainer box, int offsetY, int pitch,
                                   SlotXY xy, double mouseX, double mouseY, boolean raycast) {
        int show = anchorCellAt(box, offsetY, pitch, xy, mouseX, mouseY, raycast);
        if (show < 0) {
            return;
        }
        GridEntry entry = box.store().entryAt(show);
        if (entry != null && !entry.isEmpty()) {
            gg.renderTooltip(font, entry.stack(), (int) mouseX, (int) mouseY);
        }
    }

    // ==================================================================
    // 按 GearKind 的其余入口（等价于「先取装备容器，再走上面那套」）
    // ==================================================================

    /** 网格物品本体（未装备时直接返回）。 */
    public static void drawItems(GuiGraphics gg, Font font, GearKind kind, int offsetY, int pitch, SlotXY xy) {
        StoreContainer box = equippedContainer(kind);
        if (box != null) {
            drawItems(gg, font, box, offsetY, pitch, xy);
        }
    }

    /**
     * 命中测试：返回鼠标所在格号（未命中 -1）。
     *
     * @param raycast {@code false} = 逐格遍历（界面：格号必然落在 {@code [0, store.size())}）；
     *                {@code true} = 除法反算列/行再判定（浮动窗口：越界返回 -1）
     */
    public static int cellAt(GearKind kind, int offsetY, int pitch, SlotXY xy,
                             double mouseX, double mouseY, boolean raycast) {
        StoreContainer box = equippedContainer(kind);
        return box == null ? -1 : cellAt(box, offsetY, pitch, xy, mouseX, mouseY, raycast);
    }

    /**
     * 悬停金框（锚点格）。
     *
     * <p>与 {@link #showTooltip} 分开而非合并：0.5.0Beta 的高亮与提示是<b>两个独立的渲染 pass</b>
     * （高亮在物品层、提示在最上层且叠了 {@code TOOLTIP_Z}），合并会改变遮挡关系。</p>
     */
    public static void showHover(GuiGraphics gg, GearKind kind, int offsetY, int pitch,
                                 SlotXY xy, double mouseX, double mouseY, boolean raycast) {
        StoreContainer box = equippedContainer(kind);
        if (box != null) {
            showHover(gg, box, offsetY, pitch, xy, mouseX, mouseY, raycast);
        }
    }

    /** 悬停提示框（锚点格的物品；空锚点不画）。 */
    public static void showTooltip(GuiGraphics gg, Font font, GearKind kind, int offsetY, int pitch,
                                   SlotXY xy, double mouseX, double mouseY, boolean raycast) {
        StoreContainer box = equippedContainer(kind);
        if (box != null) {
            showTooltip(gg, font, box, offsetY, pitch, xy, mouseX, mouseY, raycast);
        }
    }

    // ==================================================================
    // 单件物品
    // ==================================================================

    /**
     * 单件物品绘制：1x1 类色 / 1x1 原版 / NxN 跨格（姿态取 {@link GridEntry#rotated()}）。
     *
     * <p>与 0.5.0Beta 三处 {@code drawEntry} / {@code drawStorageItems} 的物品分支逐字同一实现。</p>
     */
    public static void drawEntry(GuiGraphics gg, GridEntry entry, int x, int y) {
        drawEntry(gg, Minecraft.getInstance().font, entry, x, y);
    }

    /** {@link #drawEntry(GuiGraphics, GridEntry, int, int)} 的显式字体版（界面自带 {@code font} 字段）。 */
    public static void drawEntry(GuiGraphics gg, Font font, GridEntry entry, int x, int y) {
        GridSize size = entry.size();
        InventoryGridHandler.ItemDim dim = new InventoryGridHandler.ItemDim(size.w(), size.h());
        if (dim.is1x1()) {
            if (GridClassConfig.isClassed(entry.stack())) {
                GridClientRendering.renderGridStack(gg, entry.stack(), x, y, dim, false,
                        GridClassConfig.bgOf(entry.stack()));
            } else {
                gg.renderItem(entry.stack(), x, y);
                gg.renderItemDecorations(font, entry.stack(), x, y);
            }
        } else {
            GridClientRendering.renderGridStack(gg, entry.stack(), x, y, dim, entry.rotated());
        }
    }

    // ==================================================================
    // 内部
    // ==================================================================

    /**
     * 胸挂 / 背包的装备容器；<b>未装备返回 null</b>。
     *
     * <p>三处调用点原本都是「{@code GearClientState.equipped(kind).isEmpty()} → 提前返回」，
     * 这里把同一判据收成一个出口，避免在两个入口里各写一遍空判定后各自漂移。</p>
     */
    private static StoreContainer equippedContainer(GearKind kind) {
        return GearClientState.equipped(kind).isEmpty() ? null : GearClientState.container(kind);
    }

    /** 命中格若落在跨格足迹内，重定向到其锚点格；未命中返回 -1。 */
    private static int anchorCellAt(StoreContainer box, int offsetY, int pitch, SlotXY xy,
                                    double mouseX, double mouseY, boolean raycast) {
        int cell = cellAt(box, offsetY, pitch, xy, mouseX, mouseY, raycast);
        if (cell < 0) {
            return -1;
        }
        int anchor = box.store().anchorAt(cell);
        return anchor >= 0 ? anchor : cell;
    }

    /** 网格步距：与 {@link DnUiLayout#SLOT_PITCH} 同值，供调用点省去一次常量选择。 */
    public static int gridPitch() {
        return DnUiLayout.SLOT_PITCH;
    }

    /** 网格区段标签条宽度（与 {@link DnInventoryScreen#sectionBarWidth()} 同值）。 */
    private static int sectionBarWidth() {
        return 168;
    }
}
