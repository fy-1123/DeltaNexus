package com.deltanexus.system.client.gui;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.GearWindowState;
import com.deltanexus.system.grid.GearConfig;
import com.deltanexus.system.grid.GridEntry;
import com.deltanexus.system.grid.GridStore;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SOpenGearWindowPacket;
import com.deltanexus.system.network.packet.C2SGearWindowClickPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Arrays;
import java.util.List;

/**
 * 装备窗口覆盖层（0.5.0Beta 嵌套补丁）——Windows 风格的浮动窗口。
 *
 * <p>只在类塔克夫界面（背包 / 容器 / 仓库）之上叠加：按住标题栏拖动、右上角按钮关闭、
 * 窗口内网格可交互（左键取放、右键取半/放一、Shift 转移），服务端权威。<b>右键</b>点击
 * 窗口内的装备物品继续下沉打开下一层窗口。</p>
 *
 * <p>窗口以屏幕 GUI 坐标绘制（不随界面缩放），因此大小恒定，像桌面窗口一样浮动在界面上方。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT)
public final class GearWindowOverlay {

    /** 关闭按钮边长。 */
    private static final int CLOSE_SIZE = 10;
    /** 浮动窗口整体 z 偏移（盖住槽位物品 / 跨格大图标 / 提示框，见 {@link #renderWindow}）。 */
    private static final int WINDOW_Z = 900;

    private static GearWindowState.Window dragging;
    private static int dragOffsetX;
    private static int dragOffsetY;

    private GearWindowOverlay() {
    }

    /** 该界面是否承载窗口（类塔克夫容器界面）。 */
    private static boolean applies(Screen screen) {
        if (!com.deltanexus.system.config.ClientUiConfig.featuresEnabled()) {
            return false;
        }
        return screen instanceof BackpackScreen
                || screen instanceof DnContainerScreen
                || screen instanceof WarehouseScreen;
    }

    /**
     * 界面打开 / 重排：只在切换到的界面仍是「承载窗口的容器屏」时清空旧窗口。
     *
     * <p>30 期：原实现对<b>所有</b> Screen（包括聊天 / 暂停 / 设置 / 提示框）无条件 clear，
     * 结果一开设置或按 E 关聊天浮窗就没了；现在只对 {@link #applies} 的界面清。</p>
     */
    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!applies(event.getScreen())) {
            return;
        }
        GearWindowState.clear();
        dragging = null;
    }

    // ==================================================================
    // 渲染
    // ==================================================================

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (!applies(event.getScreen()) || GearWindowState.windows().isEmpty()) {
            return;
        }
        GuiGraphics gg = event.getGuiGraphics();
        double mx = event.getMouseX();
        double my = event.getMouseY();
        for (GearWindowState.Window w : GearWindowState.windows()) {
            renderWindow(gg, w, mx, my);
        }
    }

    private static void renderWindow(GuiGraphics gg, GearWindowState.Window w, double mx, double my) {
        Minecraft mc = Minecraft.getInstance();
        int x = w.x;
        int y = w.y;
        int width = GearWindowState.width(w);
        int height = GearWindowState.height(w);

        // 浮动窗口必须盖住下层界面的一切内容：槽位物品 z≈150、跨格大图标 z≈550、悬停提示 z≈400。
        // 整窗上抬 WINDOW_Z（窗口内的背景墙 / 大图标 / 提示框再各自叠加自己的 z），
        // 配合人物预览后的深度清理，窗口才真正「在最上面」。
        gg.pose().pushPose();
        gg.pose().translate(0, 0, WINDOW_Z);

        DnUiTheme.drawPanelShell(gg, x, y, width, height);
        gg.fill(x + 1, y + 1, x + width - 1, y + GearWindowState.TITLE_H, DnUiTheme.HEADER_BACKGROUND);
        String title = w.gear.isEmpty() ? Component.translatable("gui.dn.gear_window.title").getString()
                : w.gear.getHoverName().getString();
        DnUiTheme.drawString(gg, mc.font, title, x + 6, y + 4, DnUiTheme.TEXT_PRIMARY);

        // 关闭按钮（右上角）
        int closeX = closeX(w);
        int closeY = closeY(w);
        boolean overClose = inRect(mx, my, closeX, closeY, CLOSE_SIZE, CLOSE_SIZE);
        gg.fill(closeX, closeY, closeX + CLOSE_SIZE, closeY + CLOSE_SIZE,
                overClose ? DnUiTheme.TEXT_WARNING : DnUiTheme.PANEL_BACKGROUND);
        DnUiTheme.drawString(gg, mc.font, Component.translatable("gui.dn.gear_window.close").getString(),
                closeX + 3, closeY + 1, DnUiTheme.TEXT_PRIMARY);

        // 网格底框与物品（内容是服务端下发的任意一层网格，没有 GearKind：走容器重载）
        GearGridRender.drawSection(gg, w.container, 0, GearWindowState.PITCH, gridXY(w));
        GearGridRender.drawItems(gg, mc.font, w.container, 0, GearWindowState.PITCH, gridXY(w));

        // 悬停高亮与提示（本窗口的命中保持除法反算：cellAt(w,mx,my) 的既有语义不变）
        GearGridRender.showHover(gg, w.container, 0, GearWindowState.PITCH, gridXY(w), mx, my, true);
        GearGridRender.showTooltip(gg, mc.font, w.container, 0, GearWindowState.PITCH, gridXY(w), mx, my, true);
        gg.pose().popPose();
    }

    /**
     * 窗口网格几何：列 → {@code gridX + col * PITCH}，行 → {@code gridY + row * PITCH}。
     *
     * <p>窗口网格首行就是 {@code gridY(w)}，没有额外纵向偏移，因此管线里的 {@code offsetY} 传 0。
     * 坐标已是屏幕坐标（窗口自身不缩放）。</p>
     */
    private static GearGridRender.SlotXY gridXY(GearWindowState.Window w) {
        int gx = GearWindowState.gridX(w);
        int gy = GearWindowState.gridY(w);
        return new GearGridRender.SlotXY() {
            @Override
            public int x(int col) {
                return gx + col * GearWindowState.PITCH;
            }

            @Override
            public int y(int row) {
                return gy + row * GearWindowState.PITCH;
            }
        };
    }

    // ==================================================================
    // 交互
    // ==================================================================

    @SubscribeEvent
    public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.isCanceled() || !applies(event.getScreen())) {
            return;
        }
        List<GearWindowState.Window> windows = GearWindowState.windows();
        for (int i = windows.size() - 1; i >= 0; i--) {
            GearWindowState.Window w = windows.get(i);
            int x = w.x;
            int y = w.y;
            int width = GearWindowState.width(w);
            int height = GearWindowState.height(w);
            if (!inRect(event.getMouseX(), event.getMouseY(), x, y, width, height)) {
                continue;
            }
            // 命中即置顶
            windows.remove(i);
            windows.add(w);

            if (inRect(event.getMouseX(), event.getMouseY(), closeX(w), closeY(w), CLOSE_SIZE, CLOSE_SIZE)) {
                if (event.getButton() == 0) {
                    GearWindowState.remove(w.rootType, w.rootRef, w.path, true);
                }
                event.setCanceled(true);
                return;
            }
            if (event.getButton() == 0 && event.getMouseY() < y + GearWindowState.TITLE_H) {
                dragging = w;
                dragOffsetX = (int) event.getMouseX() - x;
                dragOffsetY = (int) event.getMouseY() - y;
                event.setCanceled(true);
                return;
            }
            if (event.getButton() == 0 || event.getButton() == 1) {
                int cell = cellAt(w, event.getMouseX(), event.getMouseY());
                if (cell >= 0) {
                    handleCellPress(w, cell, event.getButton(), Screen.hasShiftDown());
                }
            }
            // 窗口范围内的其它点击一律吞掉，避免透传到下层界面
            event.setCanceled(true);
            return;
        }
    }

    @SubscribeEvent
    public static void onMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (dragging == null) {
            return;
        }
        boolean wasDragging = event.getButton() == 0;
        dragging = null;
        if (wasDragging) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        if (dragging == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int w = GearWindowState.width(dragging);
        int h = GearWindowState.height(dragging);
        dragging.x = clamp((int) event.getMouseX() - dragOffsetX, 0, Math.max(0, sw - w));
        dragging.y = clamp((int) event.getMouseY() - dragOffsetY, 0, Math.max(0, sh - h));
        event.setCanceled(true);
    }

    /** 窗口内网格点击：右键装备物品下钻打开子窗口，其余即时派发（左键取放、右键取半、Shift 转移）。 */
    private static void handleCellPress(GearWindowState.Window w, int cell, int button, boolean shift) {
        GridStore store = w.container.store();
        int anchor = store.anchorAt(cell);
        int target = anchor >= 0 ? anchor : cell;
        GridEntry entry = store.entryAt(target);
        if (button == 1 && !shift && entry != null && !entry.isEmpty() && GearConfig.isGear(entry.stack())) {
            PacketHandler.sendToServer(new C2SOpenGearWindowPacket(
                    w.rootType, w.rootRef, append(w.path, target)));
            return;
        }
        PacketHandler.sendToServer(new C2SGearWindowClickPacket(
                w.rootType, w.rootRef, w.path, target, button, shift));
    }

    // ==================================================================
    // 几何
    // ==================================================================

    private static int closeX(GearWindowState.Window w) {
        return w.x + GearWindowState.width(w) - CLOSE_SIZE - 4;
    }

    private static int closeY(GearWindowState.Window w) {
        return w.y + 3;
    }

    /**
     * 返回窗口网格内命中的格号（未命中 -1）。
     *
     * <p>保持<b>除法反算</b>语义（{@code raycast = true}）：窗口可被拖动到任意位置，反算一次比
     * 逐格遍历便宜；判定式与原实现逐字一致（列 / 行越界即 -1）。</p>
     */
    private static int cellAt(GearWindowState.Window w, double mx, double my) {
        return GearGridRender.cellAt(w.container, 0, GearWindowState.PITCH, gridXY(w), mx, my, true);
    }

    private static int[] append(int[] path, int cell) {
        int[] next = Arrays.copyOf(path, path.length + 1);
        next[path.length] = cell;
        return next;
    }

    private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return DnUiTheme.inRect(mx, my, x, y, w, h);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
