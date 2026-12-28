package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.client.map.ClientMapConfigState;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SMapConfigActionPacket;
import com.deltanexus.system.network.packet.S2CMapConfigPacket;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;

/**
 * 地图图形编辑器（26 期反馈）：把一张战局地图的出生点与撤离点画成俯视 2D 线框，直接拖动。
 *
 * <p><b>视图口径</b>：俯视 XZ 平面，X 向右、Z 向下（即「北朝上」），1 块方块 = {@code viewScale} 像素。
 * 世界坐标到面板坐标只在 {@link #wxToLocal} / {@link #wzToLocal} 两处换算，所有命中测试与绘制
 * 都走同一套换算，避免「画的位置和点得到的位置对不上」。</p>
 *
 * <p><b>能做什么</b>：滚轮缩放、右键或空白处拖动平移、「适应视图」一键框住所有点；点标记选中，
 * 拖动把手改坐标：出生点=方块标记（拖自身）、矩形撤离点=中心十字（整体平移）+ 两个对角把手
 * （各自缩放）、圆柱撤离点=中心十字（平移）+ 边缘把手（半径）；「添加出生点 / 添加撤离点」
 * 切到放置模式后点空白处放点；选中撤离点时右侧可改出现概率（0~1，1 为必出）。</p>
 *
 * <p><b>动作映射</b>（全部走 {@code C2SMapConfigActionPacket}，服务端 {@code MapConfigService}
 * 落盘后广播全量快照，本界面每帧从 {@link ClientMapConfigState} 读最新数据）：
 * spawn_place / extract_place / spawn_set / del_spawn / del_extract /
 * extract_min_set / extract_max_set / extract_box_center / extract_center_set /
 * extract_radius / extract_chance。</p>
 */
public final class RaidMapEditorScreen extends Screen implements DnScreenFeedback {

    private static final int PANEL_W = 780;
    private static final int PANEL_H = 480;
    private static final int HEADER_H = DnConfigChrome.HEADER_BAR_H;
    private static final int BTN_H = 18;
    private static final int CANVAS_X = 8;
    private static final int CANVAS_Y = HEADER_H + 8;
    private static final int TOOLBAR_W = 156;
    private static final int CANVAS_W = PANEL_W - CANVAS_X * 2 - 8 - TOOLBAR_W;
    private static final int CANVAS_H = PANEL_H - CANVAS_Y - 24;
    private static final int TOOLBAR_X = CANVAS_X + CANVAS_W + 8;

    private static final int ADD_SPAWN_Y = CANVAS_Y;
    private static final int ADD_EXTRACT_Y = CANVAS_Y + 22;
    private static final int DELETE_Y = CANVAS_Y + 44;
    private static final int FIT_Y = CANVAS_Y + 66;
    private static final int ZOOM_Y = CANVAS_Y + 88;
    private static final int ZOOM_W = 75;
    private static final int SEL_Y = CANVAS_Y + 112;
    private static final int CHANCE_Y = CANVAS_Y + 130;
    private static final int CHANCE_BOX_W = 58;
    private static final int APPLY_W = 52;
    private static final int HINT_Y = CANVAS_Y + 160;

    private static final int MODE_NONE = 0;
    private static final int MODE_SPAWN = 1;
    private static final int MODE_EXTRACT = 2;

    private static final double MIN_SCALE = 0.02D;
    private static final double MAX_SCALE = 32.0D;
    private static final double MIN_RADIUS = 1.0D;
    private static final double MAX_RADIUS = 64.0D;

    private final Screen parent;
    private final String mapId;

    private float uiScale;
    private float originX;
    private float originY;

    // 视图
    private boolean fitPending = true;
    private double viewCenterX;
    private double viewCenterZ;
    private double viewScale = 1.0D;

    private int mode = MODE_NONE;

    // 当前选中
    private String selKind = "";
    private int selSpawn = -1;
    private String selExtract = "";

    // 拖拽
    private String dragKind = "";
    private String dragExtract = "";
    private int dragSpawnIndex = -1;
    private boolean dragMoved;
    private double dragOffsetX;
    private double dragOffsetZ;
    private double dragPanMouseX;
    private double dragPanMouseY;
    private double dragPanCenterX;
    private double dragPanCenterZ;
    private double previewA;
    private double previewB;
    private double previewRadius;

    private EditBox chanceBox;

    public RaidMapEditorScreen(Screen parent, String mapId) {
        super(Component.translatableWithFallback("gui.dn.mapedit.title", "地图配置 · 图形编辑"));
        this.parent = parent;
        this.mapId = mapId == null ? "" : mapId;
    }

    @Override
    protected void init() {
        uiScale = Math.max(0.35F, Math.min(0.86F,
                Math.min((width - 8.0F) / PANEL_W, (height - 8.0F) / PANEL_H)));
        originX = (width - PANEL_W * uiScale) / 2.0F;
        originY = (height - PANEL_H * uiScale) / 2.0F;
        chanceBox = new EditBox(font, 0, 0, CHANCE_BOX_W, BTN_H,
                Component.translatableWithFallback("gui.dn.mapedit.chance", "概率"));
        chanceBox.setMaxLength(6);
        chanceBox.setBordered(false);
        chanceBox.setVisible(false);
        chanceBox.setTextColor(DnTokens.GLASS_TEXT);
        chanceBox.setTextColorUneditable(DnTokens.GLASS_TEXT_FAINT);
    }

    private static Component text(String key, String fallback, Object... args) {
        return Component.translatableWithFallback(key, fallback, args);
    }

    private S2CMapConfigPacket.Entry entry() {
        for (S2CMapConfigPacket.Entry e : ClientMapConfigState.entries()) {
            if (e.id().equals(mapId)) {
                return e;
            }
        }
        return null;
    }

    private void send(String action, int index, String pointId, double x, double y, double z) {
        send(action, index, pointId, "", x, y, z);
    }

    private void send(String action, int index, String pointId, String shape,
                      double x, double y, double z) {
        S2CMapConfigPacket.Entry e = entry();
        if (e == null) {
            return;
        }
        PacketHandler.sendToServer(new C2SMapConfigActionPacket(
                action, e.id(), e.name(), e.dimension(), e.enabled(),
                index, pointId, shape, x, y, z));
    }

    // ------------------------------------------------------------------
    // 视图换算
    // ------------------------------------------------------------------

    private double wxToLocal(double wx) {
        return CANVAS_X + CANVAS_W / 2.0D + (wx - viewCenterX) * viewScale;
    }

    private double wzToLocal(double wz) {
        return CANVAS_Y + CANVAS_H / 2.0D + (wz - viewCenterZ) * viewScale;
    }

    private double localToWorldX(double lx) {
        return viewCenterX + (lx - (CANVAS_X + CANVAS_W / 2.0D)) / viewScale;
    }

    private double localToWorldZ(double ly) {
        return viewCenterZ + (ly - (CANVAS_Y + CANVAS_H / 2.0D)) / viewScale;
    }

    private void fitView(S2CMapConfigPacket.Entry entry) {
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;
        boolean any = false;
        for (S2CMapConfigPacket.SpawnInfo s : entry.spawnList()) {
            minX = Math.min(minX, s.x());
            maxX = Math.max(maxX, s.x());
            minZ = Math.min(minZ, s.z());
            maxZ = Math.max(maxZ, s.z());
            any = true;
        }
        for (S2CMapConfigPacket.ExtractInfo e : entry.extractList()) {
            if ("cylinder".equals(e.shape())) {
                double r = Math.max(e.radius(), 2.0D);
                minX = Math.min(minX, e.centerX() - r);
                maxX = Math.max(maxX, e.centerX() + r);
                minZ = Math.min(minZ, e.centerZ() - r);
                maxZ = Math.max(maxZ, e.centerZ() + r);
            } else {
                minX = Math.min(minX, e.minX());
                maxX = Math.max(maxX, e.maxX());
                minZ = Math.min(minZ, e.minZ());
                maxZ = Math.max(maxZ, e.maxZ());
            }
            any = true;
        }
        if (entry.hasBounds()) {
            minX = Math.min(minX, entry.minX());
            maxX = Math.max(maxX, entry.maxX());
            minZ = Math.min(minZ, entry.minZ());
            maxZ = Math.max(maxZ, entry.maxZ());
            any = true;
        }
        if (!any) {
            viewCenterX = 0.0D;
            viewCenterZ = 0.0D;
            viewScale = 1.0D;
            return;
        }
        double pad = 8.0D;
        double spanX = Math.max(16.0D, maxX - minX + pad * 2.0D);
        double spanZ = Math.max(16.0D, maxZ - minZ + pad * 2.0D);
        double fit = Math.min((CANVAS_W - 8.0D) / spanX, (CANVAS_H - 8.0D) / spanZ);
        viewScale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, fit));
        viewCenterX = (minX + maxX) / 2.0D;
        viewCenterZ = (minZ + maxZ) / 2.0D;
    }

    private void zoomAt(double factor, double lx, double ly) {
        double wx = localToWorldX(lx);
        double wz = localToWorldZ(ly);
        viewScale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, viewScale * factor));
        viewCenterX = wx - (lx - (CANVAS_X + CANVAS_W / 2.0D)) / viewScale;
        viewCenterZ = wz - (ly - (CANVAS_Y + CANVAS_H / 2.0D)) / viewScale;
    }

    private double placementY(S2CMapConfigPacket.Entry entry) {
        if (!entry.spawnList().isEmpty()) {
            double sum = 0.0D;
            for (S2CMapConfigPacket.SpawnInfo s : entry.spawnList()) {
                sum += s.y();
            }
            return sum / entry.spawnList().size();
        }
        if (entry.hasBounds()) {
            return entry.minY();
        }
        return minecraft != null && minecraft.player != null ? minecraft.player.getY() : 64.0D;
    }

    // ------------------------------------------------------------------
    // 命中测试
    // ------------------------------------------------------------------

    private String hitPart = "";

    private String hitExtract(S2CMapConfigPacket.ExtractInfo e, double lx, double ly) {
        if ("cylinder".equals(e.shape())) {
            double cx = wxToLocal(e.centerX());
            double cz = wzToLocal(e.centerZ());
            double r = Math.max(2.0D, e.radius() * viewScale);
            if (Math.abs(lx - cx) <= 9.0D && Math.abs(ly - cz) <= 9.0D) {
                return "cyl-center";
            }
            if (Math.abs(lx - (cx + r)) <= 9.0D && Math.abs(ly - cz) <= 9.0D) {
                return "cyl-radius";
            }
            double dist = Math.hypot(lx - cx, ly - cz);
            if (Math.abs(dist - r) <= 5.0D) {
                return "cyl-radius";
            }
            if (dist < r) {
                return "cyl-center";
            }
            return "";
        }
        double l = wxToLocal(e.minX());
        double r = wxToLocal(e.maxX());
        double t = wzToLocal(e.minZ());
        double b = wzToLocal(e.maxZ());
        if (Math.abs(lx - l) <= 9.0D && Math.abs(ly - t) <= 9.0D) {
            return "box-min";
        }
        if (Math.abs(lx - r) <= 9.0D && Math.abs(ly - b) <= 9.0D) {
            return "box-max";
        }
        double cx = (l + r) / 2.0D;
        double cz = (t + b) / 2.0D;
        if (Math.abs(lx - cx) <= 9.0D && Math.abs(ly - cz) <= 9.0D) {
            return "box-center";
        }
        if (lx >= l - 4.0D && lx <= r + 4.0D && ly >= t - 4.0D && ly <= b + 4.0D) {
            return "box-center";
        }
        return "";
    }

    private void validateSelection(S2CMapConfigPacket.Entry entry) {
        if ("spawn".equals(selKind) && (selSpawn < 0 || selSpawn >= entry.spawnList().size())) {
            selKind = "";
            selSpawn = -1;
        }
        if ("extract".equals(selKind)) {
            boolean found = false;
            for (S2CMapConfigPacket.ExtractInfo e : entry.extractList()) {
                if (e.id().equals(selExtract)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                selKind = "";
                selExtract = "";
            }
        }
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        renderBackground(gg);
        gg.fill(0, 0, width, height, DnTokens.GLASS_SCRIM);
        float mx = (mouseX - originX) / uiScale;
        float my = (mouseY - originY) / uiScale;
        S2CMapConfigPacket.Entry entry = entry();
        if (entry == null) {
            minecraft.setScreen(parent);
            return;
        }
        ClientMapConfigState.previewId(mapId);
        if (fitPending) {
            fitView(entry);
            fitPending = false;
        }
        gg.pose().pushPose();
        gg.pose().translate(originX, originY, 0);
        gg.pose().scale(uiScale, uiScale, 1);

        DnConfigChrome.glassPanel(gg, 0, 0, PANEL_W, PANEL_H);
        DnConfigChrome.glassHeader(gg, 0, 0, PANEL_W, HEADER_H);
        DnConfigChrome.glassTitle(gg, font, 0, 0, PANEL_W, HEADER_H,
                text("gui.dn.mapedit.title", "地图配置 · 图形编辑 · %s", entry.name()));
        int backW = 50;
        int backX = PANEL_W - 10 - backW;
        DnConfigChrome.glassButton(gg, font, backX, 7, backW, BTN_H,
                text("gui.dn.mapedit.back", "返回"),
                DnConfigChrome.inRect(mx, my, backX, 7, backW, BTN_H), true);

        validateSelection(entry);
        renderCanvas(gg, mx, my, entry);
        renderToolbar(gg, mx, my, entry);
        renderMessage(gg);
        gg.pose().popPose();
    }

    private void renderCanvas(GuiGraphics gg, double mouseX, double mouseY,
                              S2CMapConfigPacket.Entry entry) {
        gg.fill(CANVAS_X, CANVAS_Y, CANVAS_X + CANVAS_W, CANVAS_Y + CANVAS_H, DnTokens.BG_BASE);
        renderGrid(gg);
        if (entry.hasBounds()) {
            renderBounds(gg, entry);
        }
        for (S2CMapConfigPacket.ExtractInfo extract : entry.extractList()) {
            renderExtract(gg, mouseX, mouseY, extract);
        }
        for (int i = 0; i < entry.spawnList().size(); i++) {
            renderSpawn(gg, mouseX, mouseY, i, entry.spawnList().get(i));
        }
        if (entry.spawnList().isEmpty() && entry.extractList().isEmpty()) {
            gg.drawString(font, text("gui.dn.mapedit.empty", "这张图还没有出生点和撤离点").getString(),
                    CANVAS_X + 8, CANVAS_Y + 8, DnTokens.GLASS_TEXT_FAINT, false);
        }
        double wx = localToWorldX(mouseX);
        double wz = localToWorldZ(mouseY);
        String readout = text("gui.dn.mapedit.readout", "x %s  z %s · 1 块 = %s px",
                fmt1(wx), fmt1(wz), fmt1(viewScale)).getString();
        gg.drawString(font, readout, CANVAS_X + 4, CANVAS_Y + CANVAS_H - 11,
                DnTokens.GLASS_TEXT_FAINT, false);
        gg.renderOutline(CANVAS_X, CANVAS_Y, CANVAS_W, CANVAS_H, DnTokens.BORDER);
    }

    private void renderGrid(GuiGraphics gg) {
        double left = localToWorldX(CANVAS_X);
        double right = localToWorldX(CANVAS_X + CANVAS_W);
        double top = localToWorldZ(CANVAS_Y);
        double bottom = localToWorldZ(CANVAS_Y + CANVAS_H);
        double step = 1.0D;
        while (step * viewScale < 28.0D && step < 1.0e9D) {
            step *= 2.0D;
        }
        double gx = Math.floor(left / step) * step;
        for (int guard = 0; guard < 400 && gx <= right; guard++, gx += step) {
            int sx = (int) Math.round(wxToLocal(gx));
            if (sx > CANVAS_X && sx < CANVAS_X + CANVAS_W) {
                gg.fill(sx, CANVAS_Y + 1, sx + 1, CANVAS_Y + CANVAS_H - 1,
                        Math.abs(gx) < 1.0e-9D ? DnTokens.BORDER : DnTokens.BORDER_FAINT);
            }
        }
        double gz = Math.floor(top / step) * step;
        for (int guard = 0; guard < 400 && gz <= bottom; guard++, gz += step) {
            int sz = (int) Math.round(wzToLocal(gz));
            if (sz > CANVAS_Y && sz < CANVAS_Y + CANVAS_H) {
                gg.fill(CANVAS_X + 1, sz, CANVAS_X + CANVAS_W - 1, sz + 1,
                        Math.abs(gz) < 1.0e-9D ? DnTokens.BORDER : DnTokens.BORDER_FAINT);
            }
        }
    }

    private void renderBounds(GuiGraphics gg, S2CMapConfigPacket.Entry entry) {
        int l = (int) Math.round(wxToLocal(entry.minX()));
        int r = (int) Math.round(wxToLocal(entry.maxX()));
        int t = (int) Math.round(wzToLocal(entry.minZ()));
        int b = (int) Math.round(wzToLocal(entry.maxZ()));
        int cl = Math.max(l, CANVAS_X + 1);
        int cr = Math.min(r, CANVAS_X + CANVAS_W - 1);
        int ct = Math.max(t, CANVAS_Y + 1);
        int cb = Math.min(b, CANVAS_Y + CANVAS_H - 1);
        if (cr <= cl || cb <= ct) {
            return;
        }
        gg.renderOutline(cl, ct, Math.max(1, cr - cl), Math.max(1, cb - ct), DnTokens.INFO);
    }

    private void renderSpawn(GuiGraphics gg, double mouseX, double mouseY, int index,
                             S2CMapConfigPacket.SpawnInfo spawn) {
        double wx = spawn.x();
        double wz = spawn.z();
        if ("spawn".equals(dragKind) && dragSpawnIndex == index) {
            wx = previewA;
            wz = previewB;
        }
        double px = wxToLocal(wx);
        double pz = wzToLocal(wz);
        if (px < CANVAS_X - 20 || px > CANVAS_X + CANVAS_W + 20
                || pz < CANVAS_Y - 20 || pz > CANVAS_Y + CANVAS_H + 20) {
            return;
        }
        boolean selected = "spawn".equals(selKind) && selSpawn == index;
        boolean hover = Math.abs(mouseX - px) <= 9.0D && Math.abs(mouseY - pz) <= 9.0D;
        int size = selected ? 10 : 8;
        int sx = (int) Math.round(px);
        int sz = (int) Math.round(pz);
        gg.fill(sx - size / 2, sz - size / 2, sx + size / 2 + 1, sz + size / 2 + 1,
                selected ? DnTokens.GLASS_ACCENT : hover ? DnTokens.ACCENT_BRIGHT : DnTokens.ACCENT);
        gg.renderOutline(sx - size / 2 - 1, sz - size / 2 - 1, size + 2, size + 2,
                selected ? DnTokens.GLASS_ACCENT : DnTokens.BG_BASE);
        String label = (index + 1) + ". " + fmt1(wx) + ", " + fmt1(wz);
        gg.drawString(font, DnConfigChrome.ellipsize(font, label, 150), sx + 8, sz - 4,
                selected ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT_SECONDARY, false);
    }

    private void renderExtract(GuiGraphics gg, double mouseX, double mouseY,
                               S2CMapConfigPacket.ExtractInfo e) {
        double minX = e.minX();
        double minZ = e.minZ();
        double maxX = e.maxX();
        double maxZ = e.maxZ();
        double cx = e.centerX();
        double cz = e.centerZ();
        double radius = e.radius();
        if (dragExtract.equals(e.id())) {
            switch (dragKind) {
                case "box-min" -> {
                    minX = Math.min(previewA, e.maxX());
                    maxX = Math.max(previewA, e.maxX());
                    minZ = Math.min(previewB, e.maxZ());
                    maxZ = Math.max(previewB, e.maxZ());
                }
                case "box-max" -> {
                    minX = Math.min(e.minX(), previewA);
                    maxX = Math.max(e.minX(), previewA);
                    minZ = Math.min(e.minZ(), previewB);
                    maxZ = Math.max(e.minZ(), previewB);
                }
                case "box-center" -> {
                    double dx = previewA - (e.minX() + e.maxX()) / 2.0D;
                    double dz = previewB - (e.minZ() + e.maxZ()) / 2.0D;
                    minX = e.minX() + dx;
                    maxX = e.maxX() + dx;
                    minZ = e.minZ() + dz;
                    maxZ = e.maxZ() + dz;
                }
                case "cyl-center" -> {
                    cx = previewA;
                    cz = previewB;
                }
                case "cyl-radius" -> radius = previewRadius;
                default -> {
                }
            }
        }
        boolean selected = "extract".equals(selKind) && selExtract.equals(e.id());
        String part = hitExtract(e, mouseX, mouseY);
        boolean hover = !part.isEmpty();
        int color = selected ? DnTokens.GLASS_ACCENT
                : hover ? DnTokens.ACCENT
                : e.enabled() ? DnTokens.SUCCESS : DnTokens.GLASS_TEXT_FAINT;
        boolean isBox = !"cylinder".equals(e.shape());
        int canvasRight = CANVAS_X + CANVAS_W;
        int canvasBottom = CANVAS_Y + CANVAS_H;
        if (isBox) {
            double l = wxToLocal(minX);
            double r = wxToLocal(maxX);
            double t = wzToLocal(minZ);
            double b = wzToLocal(maxZ);
            if (r < CANVAS_X || l > canvasRight || b < CANVAS_Y || t > canvasBottom) {
                return;
            }
            int cl = (int) Math.round(Math.max(l, CANVAS_X + 1));
            int cr = (int) Math.round(Math.min(r, canvasRight - 1));
            int ct = (int) Math.round(Math.max(t, CANVAS_Y + 1));
            int cb = (int) Math.round(Math.min(b, canvasBottom - 1));
            gg.fill(cl, ct, cr, cb, DnTokens.GLASS_CARD);
            gg.renderOutline(cl, ct, Math.max(1, cr - cl), Math.max(1, cb - ct), color);
            String label = e.name() + (e.probability() < 0.999D
                    ? "  " + Math.round(e.probability() * 100.0D) + "%" : "");
            int ly = (int) Math.round(t) - 10;
            if (ly < CANVAS_Y + 1) {
                ly = (int) Math.round(t) + 2;
            }
            if (l > CANVAS_X && r < canvasRight) {
                gg.drawString(font, DnConfigChrome.ellipsize(font, label, CANVAS_W - 8),
                        (int) Math.round(l) + 2, ly,
                        selected ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT_SECONDARY, false);
            }
            if (selected) {
                drawHandle(gg, l, t, DnTokens.GLASS_ACCENT);
                drawHandle(gg, r, b, DnTokens.GLASS_ACCENT);
                drawHandle(gg, (l + r) / 2.0D, (t + b) / 2.0D, DnTokens.INFO);
            }
        } else {
            double scx = wxToLocal(cx);
            double scz = wzToLocal(cz);
            double sr = Math.max(2.0D, radius * viewScale);
            if (scx + sr < CANVAS_X || scx - sr > canvasRight
                    || scz + sr < CANVAS_Y || scz - sr > canvasBottom) {
                return;
            }
            int dyFrom = (int) Math.max(-sr, CANVAS_Y + 1 - scz);
            int dyTo = (int) Math.min(sr, canvasBottom - 1 - scz);
            for (int dy = dyFrom; dy <= dyTo; dy++) {
                double dx = Math.sqrt(Math.max(0.0D, sr * sr - (double) dy * dy));
                int y = (int) Math.round(scz + dy);
                if (y < CANVAS_Y + 1 || y >= canvasBottom) {
                    continue;
                }
                drawClippedPixel(gg, scx - dx, scx - dx + 1.0D, y, color);
                drawClippedPixel(gg, scx + dx - 1.0D, scx + dx, y, color);
            }
            String label = e.name() + (e.probability() < 0.999D
                    ? "  " + Math.round(e.probability() * 100.0D) + "%" : "");
            int ly = (int) Math.round(scz - sr) - 10;
            if (ly < CANVAS_Y + 1) {
                ly = (int) Math.round(scz - sr) + 2;
            }
            gg.drawString(font, DnConfigChrome.ellipsize(font, label, CANVAS_W - 8),
                    (int) Math.round(scx - sr) + 2, Math.max(CANVAS_Y + 1, ly),
                    selected ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT_SECONDARY, false);
            if (selected) {
                gg.fill((int) Math.round(scx), (int) Math.round(scz),
                        (int) Math.round(scx + sr), (int) Math.round(scz) + 1, DnTokens.INFO);
                drawHandle(gg, scx, scz, DnTokens.INFO);
                drawHandle(gg, scx + sr, scz, DnTokens.GLASS_ACCENT);
            }
        }
    }

    private void drawClippedPixel(GuiGraphics gg, double fromX, double toX, int y, int color) {
        int x1 = (int) Math.round(Math.max(fromX, CANVAS_X + 1));
        int x2 = (int) Math.round(Math.min(toX, CANVAS_X + CANVAS_W - 1));
        if (x2 > x1) {
            gg.fill(x1, y, x2, y + 1, color);
        }
    }

    private void drawHandle(GuiGraphics gg, double x, double y, int color) {
        int ix = (int) Math.round(x);
        int iy = (int) Math.round(y);
        if (ix < CANVAS_X || ix > CANVAS_X + CANVAS_W || iy < CANVAS_Y || iy > CANVAS_Y + CANVAS_H) {
            return;
        }
        gg.fill(ix - 4, iy - 4, ix + 5, iy + 5, color);
        gg.renderOutline(ix - 5, iy - 5, 10, 10, DnTokens.BG_BASE);
    }

    private void renderToolbar(GuiGraphics gg, double mouseX, double mouseY,
                               S2CMapConfigPacket.Entry entry) {
        int x = TOOLBAR_X;
        int w = TOOLBAR_W;
        toolButton(gg, mouseX, mouseY, x, ADD_SPAWN_Y, w,
                text("gui.dn.mapedit.add_spawn", "添加出生点"), mode == MODE_SPAWN, true);
        toolButton(gg, mouseX, mouseY, x, ADD_EXTRACT_Y, w,
                text("gui.dn.mapedit.add_extract", "添加撤离点"), mode == MODE_EXTRACT, true);
        boolean hasSel = !selKind.isEmpty();
        DnConfigChrome.glassButton(gg, font, x, DELETE_Y, w, BTN_H,
                text("gui.dn.mapedit.delete_sel", "删除选中"),
                DnConfigChrome.inRect(mouseX, mouseY, x, DELETE_Y, w, BTN_H) && hasSel,
                hasSel);
        toolButton(gg, mouseX, mouseY, x, FIT_Y, w,
                text("gui.dn.mapedit.fit", "适应视图"), false, true);
        toolButton(gg, mouseX, mouseY, x, ZOOM_Y, ZOOM_W,
                text("gui.dn.mapedit.zoom_out", "缩小"), false, true);
        toolButton(gg, mouseX, mouseY, x + ZOOM_W + 6, ZOOM_Y, ZOOM_W,
                text("gui.dn.mapedit.zoom_in", "放大"), false, true);

        if (selKind.isEmpty()) {
            gg.drawString(font, text("gui.dn.mapedit.none", "未选择").getString(),
                    x, SEL_Y + 4, DnTokens.GLASS_TEXT_FAINT, false);
        } else if ("spawn".equals(selKind)) {
            gg.drawString(font, text("gui.dn.mapedit.sel_spawn", "已选出生点 #%s",
                    (selSpawn + 1)).getString(), x, SEL_Y + 4, DnTokens.GLASS_ACCENT, false);
        } else {
            gg.drawString(font, DnConfigChrome.ellipsize(font,
                    text("gui.dn.mapedit.sel_extract", "已选撤离点 %s", selExtract).getString(), w - 4),
                    x, SEL_Y + 4, DnTokens.GLASS_ACCENT, false);
        }

        S2CMapConfigPacket.ExtractInfo selectedExtract = "extract".equals(selKind)
                ? findExtract(entry, selExtract) : null;
        if (selectedExtract != null) {
            gg.drawString(font, text("gui.dn.mapedit.chance", "概率").getString(),
                    x, CHANCE_Y + 4, DnTokens.GLASS_TEXT_SECONDARY, false);
            chanceBox.setX(x + 36);
            chanceBox.setY(CHANCE_Y);
            chanceBox.setWidth(CHANCE_BOX_W);
            chanceBox.setVisible(true);
            if (!chanceBox.isFocused()) {
                chanceBox.setValue(fmt2(selectedExtract.probability()));
            }
            gg.fill(chanceBox.getX() - 2, chanceBox.getY() - 2,
                    chanceBox.getX() + chanceBox.getWidth() + 2,
                    chanceBox.getY() + chanceBox.getHeight() + 2, DnTokens.GLASS_BUTTON);
            gg.renderOutline(chanceBox.getX() - 2, chanceBox.getY() - 2,
                    chanceBox.getWidth() + 4, chanceBox.getHeight() + 4, DnTokens.GLASS_EDGE);
            chanceBox.render(gg, (int) mouseX, (int) mouseY, 0);
            int applyX = x + 36 + CHANCE_BOX_W + 6;
            DnConfigChrome.glassButton(gg, font, applyX, CHANCE_Y, APPLY_W, BTN_H,
                    text("gui.dn.mapedit.apply", "应用"),
                    DnConfigChrome.inRect(mouseX, mouseY, applyX, CHANCE_Y, APPLY_W, BTN_H),
                    true);
        } else {
            chanceBox.setVisible(false);
            chanceBox.setFocused(false);
        }

        String hintKey = mode == MODE_SPAWN ? "gui.dn.mapedit.mode_spawn"
                : mode == MODE_EXTRACT ? "gui.dn.mapedit.mode_extract" : "gui.dn.mapedit.mode_none";
        String hint = text(hintKey, "点选标记查看 · 拖拽把手移动/缩放").getString()
                + "\n" + text("gui.dn.mapedit.drag_hint", "拖动把手：中心=移动 · 角点=缩放 · 圆边=半径").getString();
        drawWrapped(gg, hint, x, HINT_Y, w, DnTokens.GLASS_TEXT_FAINT);
    }

    private S2CMapConfigPacket.ExtractInfo findExtract(S2CMapConfigPacket.Entry entry, String id) {
        for (S2CMapConfigPacket.ExtractInfo e : entry.extractList()) {
            if (e.id().equals(id)) {
                return e;
            }
        }
        return null;
    }

    private void toolButton(GuiGraphics gg, double mouseX, double mouseY, int x, int y, int w,
                            Component label, boolean active, boolean enabled) {
        int h = BTN_H;
        boolean hover = DnConfigChrome.inRect(mouseX, mouseY, x, y, w, h);
        gg.fill(x, y, x + w, y + h,
                active ? DnTokens.GLASS_CARD_SELECTED
                        : hover ? DnTokens.GLASS_BUTTON_HOVER : DnTokens.GLASS_BUTTON);
        gg.renderOutline(x, y, w, h, active ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_EDGE);
        String s = DnConfigChrome.ellipsize(font, label.getString(), w - 4);
        gg.drawString(font, s, x + (w - font.width(s)) / 2, y + (h - font.lineHeight) / 2 + 1,
                !enabled ? DnTokens.GLASS_TEXT_FAINT
                        : active ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT, false);
    }

    private void drawWrapped(GuiGraphics gg, String text, int x, int y, int maxWidth, int color) {
        StringBuilder line = new StringBuilder();
        int cy = y;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                gg.drawString(font, line.toString(), x, cy, color, false);
                line.setLength(0);
                cy += font.lineHeight + 2;
                continue;
            }
            if (font.width(line.toString() + c) > maxWidth && line.length() > 0) {
                gg.drawString(font, line.toString(), x, cy, color, false);
                line.setLength(0);
                cy += font.lineHeight + 2;
            }
            line.append(c);
        }
        if (line.length() > 0) {
            gg.drawString(font, line.toString(), x, cy, color, false);
        }
    }

    private void renderMessage(GuiGraphics gg) {
        if (ClientMapConfigState.messageAtMs() <= 0L) {
            return;
        }
        String key = ClientMapConfigState.messageKey();
        Component comp = ClientMapConfigState.messageArg().isEmpty()
                ? text(key, key)
                : Component.translatable(key, ClientMapConfigState.messageArg());
        int color = ClientMapConfigState.ok() ? DnTokens.GLASS_TEXT_SECONDARY : DnTokens.GLASS_DANGER;
        gg.drawString(font, DnConfigChrome.ellipsize(font, comp.getString(), PANEL_W - 24),
                CANVAS_X + 4, PANEL_H - 14, color, false);
    }

    // ------------------------------------------------------------------
    // 交互
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double lx = (mouseX - originX) / uiScale;
        double ly = (mouseY - originY) / uiScale;
        S2CMapConfigPacket.Entry entry = entry();
        if (entry == null) {
            return super.mouseClicked(lx, ly, button);
        }
        if (chanceBox != null && chanceBox.isVisible()) {
            if (chanceBox.mouseClicked(lx, ly, button)) {
                return true;
            }
            chanceBox.setFocused(false);
        }
        int backW = 50;
        int backX = PANEL_W - 10 - backW;
        if (DnConfigChrome.inRect(lx, ly, backX, 7, backW, BTN_H)) {
            minecraft.setScreen(parent);
            return true;
        }
        if (toolbarClick(entry, lx, ly, button)) {
            return true;
        }
        if (!DnConfigChrome.inRect(lx, ly, CANVAS_X, CANVAS_Y, CANVAS_W, CANVAS_H)) {
            return super.mouseClicked(lx, ly, button);
        }
        double wx = localToWorldX(lx);
        double wz = localToWorldZ(ly);
        if (mode == MODE_SPAWN && button == 0) {
            send("spawn_place", -1, "", "", wx, placementY(entry), wz);
            return true;
        }
        if (mode == MODE_EXTRACT && button == 0) {
            send("extract_place", -1, "", "", wx, placementY(entry), wz);
            return true;
        }
        if (button == 1) {
            startPan(lx, ly);
            return true;
        }
        if (button != 0) {
            return super.mouseClicked(lx, ly, button);
        }
        // 1) 出生点优先（画在最上层）
        for (int i = entry.spawnList().size() - 1; i >= 0; i--) {
            S2CMapConfigPacket.SpawnInfo s = entry.spawnList().get(i);
            double px = wxToLocal(s.x());
            double pz = wzToLocal(s.z());
            if (Math.abs(lx - px) <= 9.0D && Math.abs(ly - pz) <= 9.0D) {
                selKind = "spawn";
                selSpawn = i;
                selExtract = "";
                dragKind = "spawn";
                dragSpawnIndex = i;
                dragExtract = "";
                dragMoved = false;
                dragOffsetX = wx - s.x();
                dragOffsetZ = wz - s.z();
                previewA = s.x();
                previewB = s.z();
                return true;
            }
        }
        // 2) 撤离点
        List<S2CMapConfigPacket.ExtractInfo> extracts = entry.extractList();
        for (int i = extracts.size() - 1; i >= 0; i--) {
            S2CMapConfigPacket.ExtractInfo e = extracts.get(i);
            String part = hitExtract(e, lx, ly);
            if (part.isEmpty()) {
                continue;
            }
            selKind = "extract";
            selExtract = e.id();
            selSpawn = -1;
            dragExtract = e.id();
            dragSpawnIndex = -1;
            dragMoved = false;
            dragKind = part;
            if ("box-min".equals(part) || "box-max".equals(part)) {
                previewA = "box-min".equals(part) ? e.minX() : e.maxX();
                previewB = "box-min".equals(part) ? e.minZ() : e.maxZ();
            } else if ("cyl-radius".equals(part)) {
                previewRadius = e.radius();
                dragOffsetX = e.centerX();
                dragOffsetZ = e.centerZ();
            } else {
                double cx = "cylinder".equals(e.shape()) ? e.centerX() : (e.minX() + e.maxX()) / 2.0D;
                double cz = "cylinder".equals(e.shape()) ? e.centerZ() : (e.minZ() + e.maxZ()) / 2.0D;
                if ("cyl-center".equals(part)) {
                    dragKind = "cyl-center";
                } else {
                    dragKind = "box-center";
                }
                previewA = cx;
                previewB = cz;
                dragOffsetX = wx - cx;
                dragOffsetZ = wz - cz;
            }
            return true;
        }
        // 3) 空白处：取消选中 + 拖动平移
        selKind = "";
        selSpawn = -1;
        selExtract = "";
        dragKind = "";
        startPan(lx, ly);
        return true;
    }

    private boolean toolbarClick(S2CMapConfigPacket.Entry entry, double lx, double ly, int button) {
        int x = TOOLBAR_X;
        int w = TOOLBAR_W;
        if (DnConfigChrome.inRect(lx, ly, x, ADD_SPAWN_Y, w, BTN_H)) {
            mode = mode == MODE_SPAWN ? MODE_NONE : MODE_SPAWN;
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, x, ADD_EXTRACT_Y, w, BTN_H)) {
            mode = mode == MODE_EXTRACT ? MODE_NONE : MODE_EXTRACT;
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, x, DELETE_Y, w, BTN_H)) {
            deleteSelected();
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, x, FIT_Y, w, BTN_H)) {
            fitView(entry);
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, x, ZOOM_Y, ZOOM_W, BTN_H)) {
            zoomAt(1.0D / 1.25D, CANVAS_X + CANVAS_W / 2.0D, CANVAS_Y + CANVAS_H / 2.0D);
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, x + ZOOM_W + 6, ZOOM_Y, ZOOM_W, BTN_H)) {
            zoomAt(1.25D, CANVAS_X + CANVAS_W / 2.0D, CANVAS_Y + CANVAS_H / 2.0D);
            return true;
        }
        if ("extract".equals(selKind)) {
            int applyX = x + 36 + CHANCE_BOX_W + 6;
            if (DnConfigChrome.inRect(lx, ly, applyX, CHANCE_Y, APPLY_W, BTN_H)) {
                applyChance();
                return true;
            }
        }
        return false;
    }

    private void startPan(double lx, double ly) {
        dragKind = "pan";
        dragMoved = false;
        dragExtract = "";
        dragSpawnIndex = -1;
        dragPanMouseX = lx;
        dragPanMouseY = ly;
        dragPanCenterX = viewCenterX;
        dragPanCenterZ = viewCenterZ;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragKind.isEmpty()) {
            return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        }
        double lx = (mouseX - originX) / uiScale;
        double ly = (mouseY - originY) / uiScale;
        double wx = localToWorldX(lx);
        double wz = localToWorldZ(ly);
        dragMoved = true;
        switch (dragKind) {
            case "pan" -> {
                viewCenterX = dragPanCenterX - (lx - dragPanMouseX) / viewScale;
                viewCenterZ = dragPanCenterZ - (ly - dragPanMouseY) / viewScale;
            }
            case "spawn", "box-min", "box-max" -> {
                previewA = wx;
                previewB = wz;
            }
            case "box-center", "cyl-center" -> {
                previewA = wx - dragOffsetX;
                previewB = wz - dragOffsetZ;
            }
            case "cyl-radius" -> {
                double radius = Math.hypot(wx - dragOffsetX, wz - dragOffsetZ);
                previewRadius = Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, radius));
            }
            default -> {
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (dragKind.isEmpty()) {
            return super.mouseReleased(mouseX, mouseY, button);
        }
        String kind = dragKind;
        String extractId = dragExtract;
        int spawnIndex = dragSpawnIndex;
        boolean moved = dragMoved;
        dragKind = "";
        dragExtract = "";
        dragSpawnIndex = -1;
        dragMoved = false;
        if (!moved || "pan".equals(kind)) {
            return true;
        }
        S2CMapConfigPacket.Entry entry = entry();
        if (entry == null) {
            return true;
        }
        switch (kind) {
            case "spawn" -> {
                if (spawnIndex >= 0 && spawnIndex < entry.spawnList().size()) {
                    double y = entry.spawnList().get(spawnIndex).y();
                    send("spawn_set", spawnIndex, "", previewA, y, previewB);
                }
            }
            case "box-min", "box-max" -> {
                S2CMapConfigPacket.ExtractInfo e = findExtract(entry, extractId);
                if (e != null) {
                    double y = "box-min".equals(kind) ? e.minY() : e.maxY();
                    send("box-min".equals(kind) ? "extract_min_set" : "extract_max_set",
                            -1, extractId, previewA, y, previewB);
                }
            }
            case "box-center" -> {
                S2CMapConfigPacket.ExtractInfo e = findExtract(entry, extractId);
                if (e != null) {
                    send("extract_box_center", -1, extractId, previewA, e.minY(), previewB);
                }
            }
            case "cyl-center" -> {
                S2CMapConfigPacket.ExtractInfo e = findExtract(entry, extractId);
                if (e != null) {
                    send("extract_center_set", -1, extractId, previewA, e.centerY(), previewB);
                }
            }
            case "cyl-radius" -> {
                send("extract_radius", -1, extractId, previewRadius, 0.0D, 0.0D);
            }
            default -> {
            }
        }
        return true;
    }

    private void applyChance() {
        if (!"extract".equals(selKind) || chanceBox == null) {
            return;
        }
        double value;
        try {
            value = Double.parseDouble(chanceBox.getValue().trim());
        } catch (NumberFormatException ex) {
            return;
        }
        value = Math.max(0.0D, Math.min(1.0D, value));
        send("extract_chance", -1, selExtract, value, 0.0D, 0.0D);
        chanceBox.setFocused(false);
    }

    private void deleteSelected() {
        if ("spawn".equals(selKind)) {
            send("del_spawn", selSpawn, "", 0.0D, 0.0D, 0.0D);
            selKind = "";
            selSpawn = -1;
            dragKind = "";
        } else if ("extract".equals(selKind)) {
            send("del_extract", -1, selExtract, 0.0D, 0.0D, 0.0D);
            selKind = "";
            selExtract = "";
            dragKind = "";
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        double lx = (mouseX - originX) / uiScale;
        double ly = (mouseY - originY) / uiScale;
        if (DnConfigChrome.inRect(lx, ly, CANVAS_X, CANVAS_Y, CANVAS_W, CANVAS_H) && delta != 0.0D) {
            zoomAt(delta > 0.0D ? 1.15D : 1.0D / 1.15D, lx, ly);
            return true;
        }
        return super.mouseScrolled(lx, ly, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (chanceBox != null && chanceBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                chanceBox.setFocused(false);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                applyChance();
                return true;
            }
            if (chanceBox.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (mode != MODE_NONE) {
                mode = MODE_NONE;
                return true;
            }
            minecraft.setScreen(parent);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DELETE || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            deleteSelected();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (chanceBox != null && chanceBox.isFocused()) {
            chanceBox.charTyped(codePoint, modifiers);
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    private static String fmt1(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String fmt2(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
