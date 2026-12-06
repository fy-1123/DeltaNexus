package com.deltanexus.system.client.points;

import java.util.List;
import java.util.Locale;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.gui.DnTokens;
import com.deltanexus.system.client.gui.DnUiTheme;
import com.deltanexus.system.network.packet.PointMarkersTypes.MarkerPoint;
import com.deltanexus.system.tool.PointProjection;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 点位世界叠加层（0.6.0Beta W12 点位显示系统）。
 *
 * <p>把 {@link ClientPointMarkers} 里缓存的点位画在<b>世界坐标对应的屏幕位置</b>上：
 * 出生点（金）、撤离点（绿）、C4 下包点（红）、拆包点（蓝）、购买区（琥珀）、刷兵点（灰）。
 * 每个标记画一个实心小方块 + 类型缩写 + 配置 id + 距离，颜色与图例都用
 * {@code PointMarkersTypes#colorOf} / {@link ClientPointMarkers#typeText}。</p>
 *
 * <p><b>投影</b>：{@link PointProjection#project} 做「相对摄像机 → 摄像机局部空间 → 透视压屏」，
 * 只看前方（深度 &gt; {@link PointProjection#MIN_DEPTH}）且落在屏幕内的点位；
 * 超出 {@link ClientPointMarkers#MAX_RANGE} 格、维度不一致或本地隐藏时整块不画。</p>
 *
 * <p><b>纪律</b>：本类只读客户端缓存，不引用任何服务端类，也不改游戏状态；绘制统一走
 * {@link DnUiTheme#drawStringWithShadow}（带阴影，天空/雪地/岩浆上都看得清）。
 * 通过 {@code RegisterGuiOverlaysEvent} 自注册，无需在 {@code ClientEvents} 里接线。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class PointMarkersOverlay {

    /** 注册到 Forge 的覆盖层 id（全局唯一）。 */
    private static final String OVERLAY_ID = "dn_point_markers";

    /** 标记本体半径（像素）。 */
    private static final int MARK_RADIUS = 2;

    /** 标签与标记之间的偏移（像素）。 */
    private static final int LABEL_DX = 5;
    private static final int LABEL_DY = -4;

    /** 同一屏幕位置附近多少像素内只画最近的一个（避免重叠糊成一片）。 */
    private static final double MIN_SEPARATION = 14.0D;

    private PointMarkersOverlay() {
    }

    /**
     * 注册叠加层（{@code RegisterGuiOverlaysEvent}，mod 总线，自动调用）。
     *
     * @param event 注册事件
     */
    @SubscribeEvent
    public static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll(OVERLAY_ID, (gui, graphics, partialTick, screenWidth, screenHeight) ->
                render(graphics, screenWidth, screenHeight));
    }

    /**
     * 渲染入口（{@link #onRegisterGuiOverlays} 的 lambda 调用）。
     *
     * @param graphics      绘制上下文
     * @param screenWidth   屏幕宽
     * @param screenHeight  屏幕高
     */
    static void render(GuiGraphics graphics, int screenWidth, int screenHeight) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.player == null || minecraft.level == null
                || minecraft.options == null || minecraft.options.hideGui) {
            return;
        }
        Camera camera = minecraft.gameRenderer == null ? null : minecraft.gameRenderer.getMainCamera();
        if (camera == null || !camera.isInitialized()) {
            return;
        }
        double camX = camera.getPosition().x;
        double camY = camera.getPosition().y;
        double camZ = camera.getPosition().z;
        List<MarkerPoint> points = ClientPointMarkers.drawn(camX, camY, camZ);
        if (points.isEmpty()) {
            return;
        }
        org.joml.Quaternionf rotation = camera.rotation();
        double fov = minecraft.options.fov().get();
        Font font = minecraft.font;
        // 已画过的屏幕位置（去重叠：同位置只保留距离最近的，先画的远点被挤掉）
        java.util.List<double[]> drawnAt = new java.util.ArrayList<>(points.size());
        for (MarkerPoint point : points) {
            double dx = point.x() - camX;
            double dy = point.y() - camY;
            double dz = point.z() - camZ;
            PointProjection.Screen screen = PointProjection.project(dx, dy, dz,
                    rotation.x, rotation.y, rotation.z, rotation.w, fov, screenWidth, screenHeight);
            if (!screen.visible()) {
                continue;
            }
            boolean tooClose = false;
            for (double[] other : drawnAt) {
                if (Math.abs(other[0] - screen.x()) < MIN_SEPARATION
                        && Math.abs(other[1] - screen.y()) < MIN_SEPARATION) {
                    tooClose = true;
                    break;
                }
            }
            if (tooClose) {
                continue;
            }
            drawnAt.add(new double[]{screen.x(), screen.y()});
            drawMarker(graphics, font, point, screen,
                    PointProjection.distance(dx, dy, dz));
        }
    }

    /** 画一个标记：实心方块 + 外发光边 + 标签（类型 编号 距离）。 */
    private static void drawMarker(GuiGraphics graphics, Font font, MarkerPoint point,
                                   PointProjection.Screen screen, double distance) {
        int x = (int) Math.round(screen.x());
        int y = (int) Math.round(screen.y());
        int color = point.color();
        // 半透明外框（让标记在亮背景上也有轮廓），再画实心本体。
        // ★ B12-D：外框色改成从 DnTokens 派生，与世界遮罩同一语义。
        graphics.fill(x - MARK_RADIUS - 1, y - MARK_RADIUS - 1,
                x + MARK_RADIUS + 2, y + MARK_RADIUS + 2,
                DnTokens.withAlpha(DnTokens.BG_BASE, 0x80));
        graphics.fill(x - MARK_RADIUS, y - MARK_RADIUS, x + MARK_RADIUS + 1, y + MARK_RADIUS + 1, color);
        // 竖直刻度线：方便从远处一眼定位（视觉上像一根短标杆）
        graphics.fill(x, y - MARK_RADIUS - 6, x + 1, y - MARK_RADIUS - 1, color);

        String label = ClientPointMarkers.typeText(point.type());
        if (!point.label().isEmpty()) {
            label = label + " " + point.label();
        }
        String text = label + " " + PointProjection.formatDistance(distance);
        int textY = y + LABEL_DY;
        int width = font.width(text);
        int textX = Math.max(1, Math.min(x + LABEL_DX, graphics.guiWidth() - width - 1));
        DnUiTheme.drawStringWithShadow(graphics, font, text, textX, textY, color);
    }

    /**
     * 点位数量摘要（调试/命令回显用）。
     *
     * @return 例 {@code "12 (EXT 3, C4 2)"}
     */
    public static String summary() {
        List<MarkerPoint> points = ClientPointMarkers.markers();
        if (points.isEmpty()) {
            return "0";
        }
        int extract = 0;
        int bomb = 0;
        for (MarkerPoint point : points) {
            if (point.type() == com.deltanexus.system.network.packet.PointMarkersTypes.TYPE_EXTRACT) {
                extract++;
            } else if (point.type() == com.deltanexus.system.network.packet.PointMarkersTypes.TYPE_BOMB_PLANT
                    || point.type() == com.deltanexus.system.network.packet.PointMarkersTypes.TYPE_BOMB_DEFUSE) {
                bomb++;
            }
        }
        return String.format(Locale.ROOT, "%d (EXT %d, C4 %d)", points.size(), extract, bomb);
    }
}
