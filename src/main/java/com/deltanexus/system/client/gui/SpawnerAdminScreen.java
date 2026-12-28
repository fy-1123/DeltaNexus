package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.client.config.ClientSpawnerAdminState;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SSpawnerAdminActionPacket;
import com.deltanexus.system.network.packet.S2CSpawnerAdminPacket;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 「刷怪器管理」管理员页（0.6.28，设置 → 刷怪器管理）。
 *
 * <p>三页签：刷兵器（列表 + 详情编辑 + 试运行）、点池与点组（全局点列表 + 选中点编辑 + 点组）、
 * 俯视画布（点位置拖动、半径圆、缩放平移、加/删点）。所有写入都走 {@code C2SSpawnerAdminActionPacket}，
 * 服务端校验落盘后回 {@link S2CSpawnerAdminPacket} 全量快照，本界面每帧从
 * {@link ClientSpawnerAdminState} 读最新数据。</p>
 *
 * <p><b>编辑方式</b>：输入框聚焦时 Enter 提交当前字段、Esc 取消；不聚焦时 Enter 不做事，
 * 「保存」按钮把当前选中刷兵器所有字段一次性提交（只发改过的）。</p>
 */
public final class SpawnerAdminScreen extends Screen implements DnScreenFeedback {

    private static final int PANEL_W = 800;
    private static final int PANEL_H = 480;
    private static final int HEADER_H = DnConfigChrome.HEADER_BAR_H;
    private static final int BTN_H = 18;
    private static final int FIELD_H = 16;
    private static final int PAD = 8;

    private static final int TABS_X = PAD;
    private static final int TABS_Y = HEADER_H + 6;
    private static final int TABS_H = 20;
    private static final int TABS_W = PANEL_W - PAD * 2;
    private static final int CONTENT_Y = TABS_Y + 26;
    private static final int CONTENT_H = PANEL_H - CONTENT_Y - 24;

    // ---- 页签 0：刷兵器 ----
    private static final int LIST_X = PAD;
    private static final int LIST_W = 170;
    private static final int SEARCH_Y = CONTENT_Y + 4;
    private static final int ROW_Y0 = CONTENT_Y + 26;
    private static final int ROW_H = 18;
    private static final int ROW_AREA_H = CONTENT_H - 26 - 26;
    private static final int LIST_BTN_Y = CONTENT_Y + CONTENT_H - 22;
    private static final int DETAIL_X = LIST_X + LIST_W + 8;
    private static final int D_ROW0 = CONTENT_Y + 4;
    private static final int D_ROW_STEP = 22;
    private static final int D_LABEL_X = DETAIL_X + 6;
    private static final int D_FIELD_X = DETAIL_X + 108;
    private static final int D_FIELD_W = 330;

    // ---- 页签 1：点池与点组 ----
    private static final int POOL_LIST_X = PAD;
    private static final int POOL_LIST_W = 260;
    private static final int POOL_ROW_Y0 = CONTENT_Y + 22;
    private static final int POOL_BTN_Y = CONTENT_Y + CONTENT_H - 22;
    private static final int PEDIT_X = POOL_LIST_X + POOL_LIST_W + 8;
    private static final int PEDIT_W = 182;
    private static final int GROUP_X = PEDIT_X + PEDIT_W + 8;
    private static final int GROUP_W = PANEL_W - GROUP_X - PAD;
    private static final int GROUP_BTN1_Y = CONTENT_Y + 26;
    private static final int GROUP_BTN2_Y = GROUP_BTN1_Y + 22;
    private static final int GROUP_ROW_Y0 = GROUP_BTN2_Y + 26;

    // ---- 页签 2：俯视画布 ----
    private static final int CANVAS_X = PAD;
    private static final int CANVAS_Y = CONTENT_Y;
    private static final int CANVAS_H = CONTENT_H;
    private static final int TOOLBAR_W = 156;
    private static final int CANVAS_W = PANEL_W - PAD * 2 - 8 - TOOLBAR_W;
    private static final int TOOLBAR_X = CANVAS_X + CANVAS_W + 8;
    private static final int T_FIT_Y = CANVAS_Y;
    private static final int T_ZOOM_Y = CANVAS_Y + 24;
    private static final int T_ADD_Y = CANVAS_Y + 50;
    private static final int T_DEL_Y = CANVAS_Y + 74;
    private static final int T_SEL_Y = CANVAS_Y + 100;
    private static final int T_RAD_Y = CANVAS_Y + 126;
    private static final int T_HINT_Y = CANVAS_Y + 154;

    private static final double MIN_SCALE = 0.02D;
    private static final double MAX_SCALE = 32.0D;

    private static final String[] TAB_KEYS = {
            "gui.dn.spawnadmin.tab.spawners", "gui.dn.spawnadmin.tab.pool", "gui.dn.spawnadmin.tab.canvas"
    };
    private static final String[] TAB_FALLBACK = {"刷兵器", "点池与点组", "俯视画布"};

    private final Screen parent;
    private float uiScale;
    private float originX;
    private float originY;
    private int tab;

    private String selectedSpawner = "";
    private String selectedPoint = "";
    private String selectedGroup = "";
    private String searchText = "";

    private int spawnerScroll;
    private int pointScroll;
    private int groupScroll;

    // 画布视图
    private boolean fitPending = true;
    private double viewCenterX;
    private double viewCenterZ;
    private double viewScale = 1.0D;

    // 画布拖动
    private String dragKind = "";
    private String dragPoint = "";
    private boolean dragMoved;
    private double dragOffsetX;
    private double dragOffsetZ;
    private double dragPanMouseX;
    private double dragPanMouseY;
    private double dragPanCenterX;
    private double dragPanCenterZ;
    private double previewX;
    private double previewZ;

    // 输入框
    private EditBox searchBox;
    private EditBox entityBox;
    private EditBox countBox;
    private EditBox refsBox;
    private EditBox poolBox;
    private EditBox difficultyBox;
    private EditBox playerMinBox;
    private EditBox particleBox;
    private EditBox soundBox;
    private EditBox commandsBox;
    private EditBox maxAttemptsBox;
    private EditBox pxBox;
    private EditBox pyBox;
    private EditBox pzBox;
    private EditBox prBox;
    private EditBox pointRadiusBox;
    private final List<EditBox> allBoxes = new ArrayList<>();

    private long appliedVersion = -1L;
    private String appliedKey = "";

    // 删除类动作的二次确认（30 期）：第一次点只记下动作并把按钮文案换成确认态，
    // 同一个动作 4 秒内再点一次才真正发包——误点一次不再直接删掉刷兵器/点位/点组。
    private static final long CONFIRM_WINDOW_MS = 4000L;
    private String pendingDelete = "";
    private long pendingDeleteAt = 0L;

    public SpawnerAdminScreen(Screen parent) {
        super(Component.translatableWithFallback("gui.dn.spawnadmin.title", "刷怪器管理"));
        this.parent = parent;
    }

    public static void open() {
        if (Minecraft.getInstance() != null) {
            Minecraft.getInstance().setScreen(new SpawnerAdminScreen(null));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        uiScale = Math.max(0.35F, Math.min(0.86F,
                Math.min((width - 8.0F) / PANEL_W, (height - 8.0F) / PANEL_H)));
        originX = (width - PANEL_W * uiScale) / 2.0F;
        originY = (height - PANEL_H * uiScale) / 2.0F;
        allBoxes.clear();
        searchBox = makeBox(48);
        searchBox.setValue(searchText);
        entityBox = makeBox(128);
        countBox = makeBox(32);
        refsBox = makeBox(1024);
        poolBox = makeBox(512);
        difficultyBox = makeBox(128);
        playerMinBox = makeBox(6);
        particleBox = makeBox(128);
        soundBox = makeBox(128);
        commandsBox = makeBox(1024);
        maxAttemptsBox = makeBox(4);
        pxBox = makeBox(12);
        pyBox = makeBox(12);
        pzBox = makeBox(12);
        prBox = makeBox(12);
        pointRadiusBox = makeBox(12);
    }

    private EditBox makeBox(int maxLength) {
        EditBox box = new EditBox(font, 0, 0, 10, 12, Component.empty());
        box.setMaxLength(maxLength);
        box.setBordered(false);
        box.setVisible(false);
        box.setTextColor(DnTokens.GLASS_TEXT);
        box.setTextColorUneditable(DnTokens.GLASS_TEXT_FAINT);
        allBoxes.add(box);
        return box;
    }

    private static Component text(String key, String fallback, Object... args) {
        return Component.translatableWithFallback(key, fallback, args);
    }

    private static String fmt(double d) {
        if (Math.abs(d - Math.rint(d)) < 1e-6) {
            return String.valueOf((long) Math.rint(d));
        }
        return String.format(Locale.ROOT, "%.2f", d).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private void send(String action, String target, String field, String value) {
        if (!ClientSpawnerAdminState.editable()) {
            return;
        }
        PacketHandler.sendToServer(new C2SSpawnerAdminActionPacket(action, target, field, value, ""));
    }

    private void send(String action, String target) {
        send(action, target, "", "");
    }

    // ------------------------------------------------------------------
    // 数据同步
    // ------------------------------------------------------------------

    private void validateSelection() {
        List<S2CSpawnerAdminPacket.SpawnerInfo> spawners = ClientSpawnerAdminState.spawners();
        if (ClientSpawnerAdminState.spawner(selectedSpawner) == null) {
            selectedSpawner = spawners.isEmpty() ? "" : spawners.get(0).name();
        }
        if (ClientSpawnerAdminState.point(selectedPoint) == null) {
            List<S2CSpawnerAdminPacket.PointInfo> points = ClientSpawnerAdminState.points();
            selectedPoint = points.isEmpty() ? "" : points.get(0).name();
        }
        if (ClientSpawnerAdminState.group(selectedGroup) == null) {
            List<S2CSpawnerAdminPacket.GroupInfo> groups = ClientSpawnerAdminState.groups();
            selectedGroup = groups.isEmpty() ? "" : groups.get(0).name();
        }
    }

    private void syncBoxes() {
        int ver = ClientSpawnerAdminState.version();
        String key = tab + "|" + selectedSpawner + "|" + selectedPoint + "|" + selectedGroup + "|"
                + ClientSpawnerAdminState.editable();
        if (ver == appliedVersion && key.equals(appliedKey)) {
            return;
        }
        appliedVersion = ver;
        appliedKey = key;
        boolean editable = ClientSpawnerAdminState.editable();
        for (EditBox b : allBoxes) {
            b.setEditable(editable);
        }
        searchBox.setEditable(true);

        S2CSpawnerAdminPacket.SpawnerInfo s = ClientSpawnerAdminState.spawner(selectedSpawner);
        if (s != null) {
            setIfUnfocused(entityBox, s.entity());
            setIfUnfocused(countBox, s.count());
            setIfUnfocused(refsBox, s.refs());
            setIfUnfocused(poolBox, s.pool());
            setIfUnfocused(difficultyBox, s.difficulty());
            setIfUnfocused(playerMinBox, String.valueOf(s.playerMin()));
            setIfUnfocused(particleBox, s.particle());
            setIfUnfocused(soundBox, s.sound());
            setIfUnfocused(commandsBox, s.commands());
            setIfUnfocused(maxAttemptsBox, String.valueOf(s.maxAttempts()));
        }
        S2CSpawnerAdminPacket.PointInfo p = ClientSpawnerAdminState.point(selectedPoint);
        if (p != null) {
            setIfUnfocused(pxBox, fmt(p.x()));
            setIfUnfocused(pyBox, fmt(p.y()));
            setIfUnfocused(pzBox, fmt(p.z()));
            setIfUnfocused(prBox, fmt(p.radius()));
            setIfUnfocused(pointRadiusBox, fmt(p.radius()));
        }
    }

    private void setIfUnfocused(EditBox box, String value) {
        if (!box.isFocused()) {
            box.setValue(value == null ? "" : value);
        }
    }

    // ------------------------------------------------------------------
    // 视图换算（页签 2 画布）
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

    private void fitView() {
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;
        boolean any = false;
        for (S2CSpawnerAdminPacket.PointInfo p : ClientSpawnerAdminState.points()) {
            double r = Math.max(p.radius(), 2.0D);
            minX = Math.min(minX, p.x() - r);
            maxX = Math.max(maxX, p.x() + r);
            minZ = Math.min(minZ, p.z() - r);
            maxZ = Math.max(maxZ, p.z() + r);
            any = true;
        }
        if (!any) {
            viewCenterX = minecraft != null && minecraft.player != null ? minecraft.player.getX() : 0.0D;
            viewCenterZ = minecraft != null && minecraft.player != null ? minecraft.player.getZ() : 0.0D;
            viewScale = 2.0D;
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

    private double gridStep() {
        double[] steps = {1, 2, 4, 8, 16, 32, 64, 128, 256, 512, 1024};
        for (double s : steps) {
            if (s * viewScale >= 24.0D) {
                return s;
            }
        }
        return 2048.0D;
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

        validateSelection();
        syncBoxes();

        gg.pose().pushPose();
        gg.pose().translate(originX, originY, 0);
        gg.pose().scale(uiScale, uiScale, 1);

        DnConfigChrome.glassPanel(gg, 0, 0, PANEL_W, PANEL_H);
        DnConfigChrome.glassHeader(gg, 0, 0, PANEL_W, HEADER_H);
        DnConfigChrome.glassTitle(gg, font, 0, 0, PANEL_W, HEADER_H,
                text("gui.dn.spawnadmin.title", "刷怪器管理"));
        int backW = 50;
        int backX = PANEL_W - 10 - backW;
        DnConfigChrome.glassButton(gg, font, backX, 7, backW, BTN_H,
                text("gui.dn.spawnadmin.back", "返回"),
                DnConfigChrome.inRect(mx, my, backX, 7, backW, BTN_H), true);

        Component[] labels = new Component[TAB_KEYS.length];
        for (int i = 0; i < TAB_KEYS.length; i++) {
            labels[i] = text(TAB_KEYS[i], TAB_FALLBACK[i]);
        }
        DnConfigChrome.glassTabs(gg, font, TABS_X, TABS_Y, TABS_W, TABS_H, labels, tab, (int) mx, (int) my);

        for (EditBox b : allBoxes) {
            b.setVisible(false);
        }
        switch (tab) {
            case 0 -> renderSpawnersTab(gg, mx, my);
            case 1 -> renderPoolTab(gg, mx, my);
            default -> renderCanvasTab(gg, mx, my);
        }
        renderMessage(gg);
        gg.pose().popPose();
    }

    private void renderMessage(GuiGraphics gg) {
        String key = ClientSpawnerAdminState.messageKey();
        String arg = ClientSpawnerAdminState.messageArg();
        if (key.isEmpty() && arg.isEmpty()) {
            return;
        }
        String text;
        if (key.isEmpty()) {
            text = ChatFormatting.stripFormatting(arg);
        } else if (arg.isEmpty()) {
            text = Component.translatableWithFallback(key, key).getString();
        } else {
            text = Component.translatableWithFallback(key, "%s", arg).getString();
        }
        gg.drawString(font, DnConfigChrome.ellipsize(font, text, PANEL_W - 24),
                PAD + 2, PANEL_H - 14, DnTokens.GLASS_TEXT_SECONDARY, false);
    }

    // ---- 输入框绘制 ----

    private void renderBox(GuiGraphics gg, EditBox box, int x, int y, int w, double mouseX, double mouseY) {
        gg.fill(x, y, x + w, y + FIELD_H, DnTokens.BG_SURFACE);
        gg.renderOutline(x, y, w, FIELD_H, box.isFocused() ? DnTokens.ACCENT : DnTokens.BORDER);
        box.setX(x + 3);
        box.setY(y + 2);
        box.setWidth(w - 6);
        box.setHeight(12);
        box.setVisible(true);
        box.render(gg, (int) mouseX, (int) mouseY, 0);
    }

    private void renderRow(GuiGraphics gg, String labelKey, String fallback, String suffix, int y) {
        gg.drawString(font, text(labelKey, fallback).getString() + (suffix == null ? "" : suffix),
                D_LABEL_X, y + 4, DnTokens.GLASS_TEXT_SECONDARY, false);
    }

    // ---- 页签 0 ----

    private void renderSpawnersTab(GuiGraphics gg, double mouseX, double mouseY) {
        // 左侧列表
        gg.fill(LIST_X, CONTENT_Y, LIST_X + LIST_W, CONTENT_Y + CONTENT_H, DnTokens.BG_SURFACE);
        gg.renderOutline(LIST_X, CONTENT_Y, LIST_W, CONTENT_H, DnTokens.BORDER);
        renderBox(gg, searchBox, LIST_X + 4, SEARCH_Y, LIST_W - 8, mouseX, mouseY);
        String keyword = searchText.trim().toLowerCase(Locale.ROOT);
        List<S2CSpawnerAdminPacket.SpawnerInfo> visible = new ArrayList<>();
        for (S2CSpawnerAdminPacket.SpawnerInfo s : ClientSpawnerAdminState.spawners()) {
            if (keyword.isEmpty() || s.name().toLowerCase(Locale.ROOT).contains(keyword)
                    || s.entity().toLowerCase(Locale.ROOT).contains(keyword)) {
                visible.add(s);
            }
        }
        int maxRows = Math.max(1, ROW_AREA_H / ROW_H);
        spawnerScroll = clamp(spawnerScroll, 0, Math.max(0, visible.size() - maxRows));
        int end = Math.min(visible.size(), spawnerScroll + maxRows);
        for (int i = spawnerScroll; i < end; i++) {
            S2CSpawnerAdminPacket.SpawnerInfo s = visible.get(i);
            int rowY = ROW_Y0 + (i - spawnerScroll) * ROW_H;
            boolean sel = s.name().equals(selectedSpawner);
            boolean hover = DnConfigChrome.inRect(mouseX, mouseY, LIST_X + 3, rowY, LIST_W - 6, ROW_H);
            gg.fill(LIST_X + 3, rowY, LIST_X + LIST_W - 3, rowY + ROW_H - 1,
                    sel ? DnTokens.GLASS_CARD_SELECTED : hover ? DnTokens.GLASS_CARD_HOVER : DnTokens.BG_SURFACE);
            gg.fill(LIST_X + 3, rowY + 4, LIST_X + 6, rowY + ROW_H - 5,
                    s.enabled() ? DnTokens.SUCCESS : DnTokens.TEXT_FAINT);
            gg.drawString(font, DnConfigChrome.ellipsize(font, s.name(), LIST_W - 22),
                    LIST_X + 10, rowY + 4, DnTokens.GLASS_TEXT, false);
        }
        // 列表底部按钮
        int bw = (LIST_W - 14) / 2;
        boolean editable = ClientSpawnerAdminState.editable();
        DnConfigChrome.glassButton(gg, font, LIST_X + 4, LIST_BTN_Y, bw, BTN_H,
                text("gui.dn.spawnadmin.new", "新建"),
                DnConfigChrome.inRect(mouseX, mouseY, LIST_X + 4, LIST_BTN_Y, bw, BTN_H), editable);
        DnConfigChrome.glassButton(gg, font, LIST_X + 8 + bw, LIST_BTN_Y, bw, BTN_H,
                deleteLabel("spawner:" + selectedSpawner, "gui.dn.spawnadmin.delete", "删除"),
                DnConfigChrome.inRect(mouseX, mouseY, LIST_X + 8 + bw, LIST_BTN_Y, bw, BTN_H),
                editable && ClientSpawnerAdminState.spawner(selectedSpawner) != null);

        // 右侧详情
        S2CSpawnerAdminPacket.SpawnerInfo s = ClientSpawnerAdminState.spawner(selectedSpawner);
        int dx = DETAIL_X;
        int dw = PANEL_W - dx - PAD;
        gg.fill(dx, CONTENT_Y, dx + dw, CONTENT_Y + CONTENT_H, DnTokens.BG_SURFACE);
        gg.renderOutline(dx, CONTENT_Y, dw, CONTENT_H, DnTokens.BORDER);
        if (s == null) {
            gg.drawString(font, text("gui.dn.spawnadmin.empty", "还没有刷兵器，点左下角「新建」").getString(),
                    dx + 10, D_ROW0 + 4, DnTokens.GLASS_TEXT_FAINT, false);
            return;
        }
        // 行 0：启用 / 试运行
        int y0 = dRow(0);
        DnConfigChrome.glassButton(gg, font, dx + 6, y0, 74, BTN_H,
                text("gui.dn.spawnadmin.enabled", "启用") ,
                DnConfigChrome.inRect(mouseX, mouseY, dx + 6, y0, 74, BTN_H), editable);
        gg.drawString(font, s.enabled() ? "ON" : "OFF", dx + 84, y0 + 5,
                s.enabled() ? DnTokens.GLASS_SUCCESS : DnTokens.GLASS_TEXT_FAINT, false);
        DnConfigChrome.glassButton(gg, font, dx + 126, y0, 74, BTN_H,
                text("gui.dn.spawnadmin.dry_run", "试运行"),
                DnConfigChrome.inRect(mouseX, mouseY, dx + 126, y0, 74, BTN_H), editable);
        gg.drawString(font, DnConfigChrome.ellipsize(font, s.name(), 200), dx + 212, y0 + 5,
                DnTokens.GLASS_TEXT, false);

        // 行 1..10 文本框
        int y1 = dRow(1);
        renderRow(gg, "gui.dn.spawnadmin.field.entity", "实体 ID", "", y1);
        renderBox(gg, entityBox, D_FIELD_X, y1, D_FIELD_W, mouseX, mouseY);
        int y2 = dRow(2);
        renderRow(gg, "gui.dn.spawnadmin.field.count", "数量", "", y2);
        renderBox(gg, countBox, D_FIELD_X, y2, 110, mouseX, mouseY);
        int y3 = dRow(3);
        renderRow(gg, "gui.dn.spawnadmin.field.refs", "点位引用", "", y3);
        renderBox(gg, refsBox, D_FIELD_X, y3, D_FIELD_W, mouseX, mouseY);
        int y4 = dRow(4);
        renderRow(gg, "gui.dn.spawnadmin.field.pool", "实体池", "", y4);
        renderBox(gg, poolBox, D_FIELD_X, y4, D_FIELD_W, mouseX, mouseY);
        int y5 = dRow(5);
        renderRow(gg, "gui.dn.spawnadmin.field.difficulty", "难度", "", y5);
        renderBox(gg, difficultyBox, D_FIELD_X, y5, 200, mouseX, mouseY);
        int y6 = dRow(6);
        renderRow(gg, "gui.dn.spawnadmin.field.player_min", "最少人数", "", y6);
        renderBox(gg, playerMinBox, D_FIELD_X, y6, 70, mouseX, mouseY);
        int y7 = dRow(7);
        renderRow(gg, "gui.dn.spawnadmin.field.particle", "粒子", "", y7);
        renderBox(gg, particleBox, D_FIELD_X, y7, 240, mouseX, mouseY);
        int y8 = dRow(8);
        renderRow(gg, "gui.dn.spawnadmin.field.sound", "音效", "", y8);
        renderBox(gg, soundBox, D_FIELD_X, y8, 240, mouseX, mouseY);
        int y9 = dRow(9);
        renderRow(gg, "gui.dn.spawnadmin.field.commands", "生成命令", "", y9);
        renderBox(gg, commandsBox, D_FIELD_X, y9, D_FIELD_W, mouseX, mouseY);
        int y10 = dRow(10);
        renderRow(gg, "gui.dn.spawnadmin.field.max_attempts", "尝试次数", "", y10);
        renderBox(gg, maxAttemptsBox, D_FIELD_X, y10, 70, mouseX, mouseY);

        // 安全开关
        int y11 = dRow(11);
        gg.drawString(font, text("gui.dn.spawnadmin.field.safety", "安全").getString(),
                D_LABEL_X, y11 + 5, DnTokens.GLASS_TEXT_SECONDARY, false);
        int sx = D_FIELD_X;
        String[] safetyKeys = {"require_solid_ground", "avoid_lava", "avoid_water"};
        String[] safetyFall = {"实心地面", "避岩浆", "避液体"};
        boolean[] safetyVal = {s.requireSolidGround(), s.avoidLava(), s.avoidWater()};
        for (int i = 0; i < 3; i++) {
            int bw2 = 96;
            int bx = sx + i * (bw2 + 4);
            gg.fill(bx, y11, bx + bw2, y11 + BTN_H,
                    safetyVal[i] ? DnTokens.GLASS_TOGGLE_ON_BG : DnTokens.GLASS_TOGGLE_OFF_BG);
            gg.renderOutline(bx, y11, bw2, BTN_H,
                    DnConfigChrome.inRect(mouseX, mouseY, bx, y11, bw2, BTN_H)
                            ? (safetyVal[i] ? DnTokens.GLASS_TOGGLE_ON_EDGE : DnTokens.ACCENT)
                            : (safetyVal[i] ? DnTokens.GLASS_TOGGLE_ON_EDGE : DnTokens.GLASS_TOGGLE_OFF_EDGE));
            gg.drawString(font, text("gui.dn.spawnadmin.safety." + safetyKeys[i], safetyFall[i]).getString(),
                    bx + 6, y11 + 5, safetyVal[i] ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT_SECONDARY, false);
        }

        // 行为标签
        int y12 = dRow(12);
        gg.drawString(font, text("gui.dn.spawnadmin.field.tags", "行为").getString(),
                D_LABEL_X, y12 + 5, DnTokens.GLASS_TEXT_SECONDARY, false);
        String[] tagKeys = {"glowing", "persistent", "silent", "no_ai"};
        String[] tagFall = {"发光", "持久", "静音", "无AI"};
        boolean[] tagVal = {s.glowing(), s.persistent(), s.silent(), s.noAi()};
        for (int i = 0; i < 4; i++) {
            int bw2 = 70;
            int bx = D_FIELD_X + i * (bw2 + 4);
            gg.fill(bx, y12, bx + bw2, y12 + BTN_H,
                    tagVal[i] ? DnTokens.GLASS_TOGGLE_ON_BG : DnTokens.GLASS_TOGGLE_OFF_BG);
            gg.renderOutline(bx, y12, bw2, BTN_H,
                    DnConfigChrome.inRect(mouseX, mouseY, bx, y12, bw2, BTN_H)
                            ? (tagVal[i] ? DnTokens.GLASS_TOGGLE_ON_EDGE : DnTokens.ACCENT)
                            : (tagVal[i] ? DnTokens.GLASS_TOGGLE_ON_EDGE : DnTokens.GLASS_TOGGLE_OFF_EDGE));
            gg.drawString(font, text("gui.dn.spawnadmin.tag." + tagKeys[i], tagFall[i]).getString(),
                    bx + 5, y12 + 5, tagVal[i] ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT_SECONDARY, false);
        }

        // 保存按钮 + 提示
        int y13 = dRow(13);
        DnConfigChrome.glassButton(gg, font, dx + 6, y13, 90, BTN_H,
                text("gui.dn.spawnadmin.save", "保存"),
                DnConfigChrome.inRect(mouseX, mouseY, dx + 6, y13, 90, BTN_H), editable);
        gg.drawString(font, text("gui.dn.spawnadmin.hint", "输入框回车提交单字段，「保存」提交全部改动").getString(),
                dx + 102, y13 + 5, DnTokens.GLASS_TEXT_FAINT, false);
    }

    private static int dRow(int i) {
        return D_ROW0 + i * D_ROW_STEP;
    }

    // ---- 页签 1 ----

    private void renderPoolTab(GuiGraphics gg, double mouseX, double mouseY) {
        boolean editable = ClientSpawnerAdminState.editable();
        // 点列表
        gg.fill(POOL_LIST_X, CONTENT_Y, POOL_LIST_X + POOL_LIST_W, CONTENT_Y + CONTENT_H, DnTokens.BG_SURFACE);
        gg.renderOutline(POOL_LIST_X, CONTENT_Y, POOL_LIST_W, CONTENT_H, DnTokens.BORDER);
        gg.drawString(font, text("gui.dn.spawnadmin.pool.title", "全局点池（%s）",
                String.valueOf(ClientSpawnerAdminState.points().size())).getString(),
                POOL_LIST_X + 6, CONTENT_Y + 5, DnTokens.GLASS_ACCENT, false);
        List<S2CSpawnerAdminPacket.PointInfo> points = ClientSpawnerAdminState.points();
        int maxRows = Math.max(1, (POOL_BTN_Y - 12 - POOL_ROW_Y0) / ROW_H);
        pointScroll = clamp(pointScroll, 0, Math.max(0, points.size() - maxRows));
        int pEnd = Math.min(points.size(), pointScroll + maxRows);
        for (int i = pointScroll; i < pEnd; i++) {
            S2CSpawnerAdminPacket.PointInfo p = points.get(i);
            int rowY = POOL_ROW_Y0 + (i - pointScroll) * ROW_H;
            boolean sel = p.name().equals(selectedPoint);
            boolean hover = DnConfigChrome.inRect(mouseX, mouseY, POOL_LIST_X + 3, rowY, POOL_LIST_W - 6, ROW_H);
            gg.fill(POOL_LIST_X + 3, rowY, POOL_LIST_X + POOL_LIST_W - 3, rowY + ROW_H - 1,
                    sel ? DnTokens.GLASS_CARD_SELECTED : hover ? DnTokens.GLASS_CARD_HOVER : DnTokens.BG_SURFACE);
            gg.fill(POOL_LIST_X + 3, rowY + 4, POOL_LIST_X + 6, rowY + ROW_H - 5,
                    p.enabled() ? DnTokens.SUCCESS : DnTokens.TEXT_FAINT);
            String label = p.name() + "  (" + fmt(p.x()) + ", " + fmt(p.y()) + ", " + fmt(p.z()) + ") r" + fmt(p.radius());
            gg.drawString(font, DnConfigChrome.ellipsize(font, label, POOL_LIST_W - 18),
                    POOL_LIST_X + 10, rowY + 4, DnTokens.GLASS_TEXT, false);
        }
        int bw = (POOL_LIST_W - 14) / 2;
        DnConfigChrome.glassButton(gg, font, POOL_LIST_X + 4, POOL_BTN_Y, bw, BTN_H,
                text("gui.dn.spawnadmin.point.add", "加点(当前位置)"),
                DnConfigChrome.inRect(mouseX, mouseY, POOL_LIST_X + 4, POOL_BTN_Y, bw, BTN_H), editable);
        DnConfigChrome.glassButton(gg, font, POOL_LIST_X + 8 + bw, POOL_BTN_Y, bw, BTN_H,
                deleteLabel("point:" + selectedPoint, "gui.dn.spawnadmin.point.delete", "删点"),
                DnConfigChrome.inRect(mouseX, mouseY, POOL_LIST_X + 8 + bw, POOL_BTN_Y, bw, BTN_H),
                editable && ClientSpawnerAdminState.point(selectedPoint) != null);

        // 选中点编辑
        S2CSpawnerAdminPacket.PointInfo p = ClientSpawnerAdminState.point(selectedPoint);
        gg.fill(PEDIT_X, CONTENT_Y, PEDIT_X + PEDIT_W, CONTENT_Y + CONTENT_H, DnTokens.BG_SURFACE);
        gg.renderOutline(PEDIT_X, CONTENT_Y, PEDIT_W, CONTENT_H, DnTokens.BORDER);
        if (p == null) {
            gg.drawString(font, text("gui.dn.spawnadmin.point.empty", "没有点位").getString(),
                    PEDIT_X + 6, CONTENT_Y + 8, DnTokens.GLASS_TEXT_FAINT, false);
        } else {
            int fy = POOL_ROW_Y0;
            gg.drawString(font, DnConfigChrome.ellipsize(font, p.name(), PEDIT_W - 12),
                    PEDIT_X + 6, CONTENT_Y + 5, DnTokens.GLASS_ACCENT, false);
            String[] labels = {"X", "Y", "Z", "半径"};
            EditBox[] boxes = {pxBox, pyBox, pzBox, prBox};
            for (int i = 0; i < 4; i++) {
                int y = fy + i * 24;
                gg.drawString(font, labels[i], PEDIT_X + 6, y + 4, DnTokens.GLASS_TEXT_SECONDARY, false);
                renderBox(gg, boxes[i], PEDIT_X + 46, y, PEDIT_W - 52, mouseX, mouseY);
            }
            int btnY = fy + 4 * 24 + 6;
            DnConfigChrome.glassButton(gg, font, PEDIT_X + 6, btnY, (PEDIT_W - 16) / 2, BTN_H,
                    text("gui.dn.spawnadmin.apply", "应用"),
                    DnConfigChrome.inRect(mouseX, mouseY, PEDIT_X + 6, btnY, (PEDIT_W - 16) / 2, BTN_H), editable);
            DnConfigChrome.glassButton(gg, font, PEDIT_X + 10 + (PEDIT_W - 16) / 2, btnY,
                    (PEDIT_W - 16) / 2, BTN_H,
                    text(p.enabled() ? "gui.dn.spawnadmin.point.disable" : "gui.dn.spawnadmin.point.enable",
                            p.enabled() ? "停用" : "启用"),
                    DnConfigChrome.inRect(mouseX, mouseY, PEDIT_X + 10 + (PEDIT_W - 16) / 2, btnY,
                            (PEDIT_W - 16) / 2, BTN_H), editable);
        }

        // 点组
        gg.fill(GROUP_X, CONTENT_Y, GROUP_X + GROUP_W, CONTENT_Y + CONTENT_H, DnTokens.BG_SURFACE);
        gg.renderOutline(GROUP_X, CONTENT_Y, GROUP_W, CONTENT_H, DnTokens.BORDER);
        gg.drawString(font, text("gui.dn.spawnadmin.group.title", "点组（%s）",
                String.valueOf(ClientSpawnerAdminState.groups().size())).getString(),
                GROUP_X + 6, CONTENT_Y + 5, DnTokens.GLASS_ACCENT, false);
        int gbw = (GROUP_W - 14) / 2;
        DnConfigChrome.glassButton(gg, font, GROUP_X + 4, GROUP_BTN1_Y, gbw, BTN_H,
                text("gui.dn.spawnadmin.group.new", "新建组"),
                DnConfigChrome.inRect(mouseX, mouseY, GROUP_X + 4, GROUP_BTN1_Y, gbw, BTN_H), editable);
        DnConfigChrome.glassButton(gg, font, GROUP_X + 8 + gbw, GROUP_BTN1_Y, gbw, BTN_H,
                deleteLabel("group:" + selectedGroup, "gui.dn.spawnadmin.group.delete", "删除组"),
                DnConfigChrome.inRect(mouseX, mouseY, GROUP_X + 8 + gbw, GROUP_BTN1_Y, gbw, BTN_H),
                editable && ClientSpawnerAdminState.group(selectedGroup) != null);
        DnConfigChrome.glassButton(gg, font, GROUP_X + 4, GROUP_BTN2_Y, gbw, BTN_H,
                text("gui.dn.spawnadmin.group.add_member", "加入选中点"),
                DnConfigChrome.inRect(mouseX, mouseY, GROUP_X + 4, GROUP_BTN2_Y, gbw, BTN_H),
                editable && ClientSpawnerAdminState.group(selectedGroup) != null
                        && ClientSpawnerAdminState.point(selectedPoint) != null);
        DnConfigChrome.glassButton(gg, font, GROUP_X + 8 + gbw, GROUP_BTN2_Y, gbw, BTN_H,
                text("gui.dn.spawnadmin.group.remove_member", "移出选中点"),
                DnConfigChrome.inRect(mouseX, mouseY, GROUP_X + 8 + gbw, GROUP_BTN2_Y, gbw, BTN_H),
                editable && ClientSpawnerAdminState.group(selectedGroup) != null
                        && ClientSpawnerAdminState.point(selectedPoint) != null);

        List<S2CSpawnerAdminPacket.GroupInfo> groups = ClientSpawnerAdminState.groups();
        int gMax = Math.max(1, (CONTENT_Y + CONTENT_H - 10 - GROUP_ROW_Y0) / ROW_H);
        groupScroll = clamp(groupScroll, 0, Math.max(0, groups.size() - gMax));
        int gEnd = Math.min(groups.size(), groupScroll + gMax);
        for (int i = groupScroll; i < gEnd; i++) {
            S2CSpawnerAdminPacket.GroupInfo g = groups.get(i);
            int rowY = GROUP_ROW_Y0 + (i - groupScroll) * ROW_H;
            boolean sel = g.name().equals(selectedGroup);
            boolean hover = DnConfigChrome.inRect(mouseX, mouseY, GROUP_X + 3, rowY, GROUP_W - 6, ROW_H);
            gg.fill(GROUP_X + 3, rowY, GROUP_X + GROUP_W - 3, rowY + ROW_H - 1,
                    sel ? DnTokens.GLASS_CARD_SELECTED : hover ? DnTokens.GLASS_CARD_HOVER : DnTokens.BG_SURFACE);
            String members = String.join(", ", g.members());
            String label = g.name() + "  " + (members.isEmpty() ? "" : ": " + members);
            gg.drawString(font, DnConfigChrome.ellipsize(font, label, GROUP_W - 14),
                    GROUP_X + 8, rowY + 4, DnTokens.GLASS_TEXT, false);
        }
    }

    // ---- 页签 2 ----

    private void renderCanvasTab(GuiGraphics gg, double mouseX, double mouseY) {
        gg.fill(CANVAS_X, CANVAS_Y, CANVAS_X + CANVAS_W, CANVAS_Y + CANVAS_H, DnTokens.BG_BASE);
        gg.renderOutline(CANVAS_X, CANVAS_Y, CANVAS_W, CANVAS_H, DnTokens.BORDER);
        if (fitPending) {
            fitView();
            fitPending = false;
        }
        renderGrid(gg);
        boolean editable = ClientSpawnerAdminState.editable();

        List<String> refs = resolvedRefs();
        List<S2CSpawnerAdminPacket.PointInfo> points = ClientSpawnerAdminState.points();
        // 选中的刷兵器引用的点先描一圈
        for (S2CSpawnerAdminPacket.PointInfo p : points) {
            if (!refs.contains(p.name())) {
                continue;
            }
            double cx = wxToLocal(p.x());
            double cz = wzToLocal(p.z());
            if (!inCanvas(cx, cz, 260)) {
                continue;
            }
            int r = (int) Math.max(4.0, p.radius() * viewScale) + 6;
            drawRing(gg, cx, cz, r, 28, DnTokens.GLASS_ACCENT);
        }
        for (int i = points.size() - 1; i >= 0; i--) {
            S2CSpawnerAdminPacket.PointInfo p = points.get(i);
            double cx = p.name().equals(dragKind.equals("point") ? dragPoint : "") && dragMoved
                    ? wxToLocal(previewX) : wxToLocal(p.x());
            double cz = p.name().equals(dragKind.equals("point") ? dragPoint : "") && dragMoved
                    ? wzToLocal(previewZ) : wzToLocal(p.z());
            if (!inCanvas(cx, cz, 260)) {
                continue;
            }
            int color = !p.enabled() ? DnTokens.TEXT_FAINT
                    : p.name().equals(selectedPoint) ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_SUCCESS;
            int r = (int) Math.max(3.0, p.radius() * viewScale);
            if (r > 2) {
                drawRing(gg, cx, cz, r, 24, color);
            }
            gg.fill((int) cx - 3, (int) cz - 3, (int) cx + 4, (int) cz + 4, color);
            gg.drawString(font, DnConfigChrome.ellipsize(font, p.name(), 70),
                    (int) cx + 6, (int) cz - 10, color, false);
        }

        // 工具栏
        gg.fill(TOOLBAR_X, CANVAS_Y, TOOLBAR_X + TOOLBAR_W, CANVAS_Y + CANVAS_H, DnTokens.BG_SURFACE);
        gg.renderOutline(TOOLBAR_X, CANVAS_Y, TOOLBAR_W, CANVAS_H, DnTokens.BORDER);
        int btnW = TOOLBAR_W - 12;
        int bx = TOOLBAR_X + 6;
        DnConfigChrome.glassButton(gg, font, bx, T_FIT_Y, btnW, BTN_H,
                text("gui.dn.spawnadmin.canvas.fit", "适应视图"),
                DnConfigChrome.inRect(mouseX, mouseY, bx, T_FIT_Y, btnW, BTN_H), true);
        int half = (btnW - 4) / 2;
        DnConfigChrome.glassButton(gg, font, bx, T_ZOOM_Y, half, BTN_H,
                text("gui.dn.spawnadmin.canvas.zoom_in", "放大"),
                DnConfigChrome.inRect(mouseX, mouseY, bx, T_ZOOM_Y, half, BTN_H), true);
        DnConfigChrome.glassButton(gg, font, bx + half + 4, T_ZOOM_Y, half, BTN_H,
                text("gui.dn.spawnadmin.canvas.zoom_out", "缩小"),
                DnConfigChrome.inRect(mouseX, mouseY, bx + half + 4, T_ZOOM_Y, half, BTN_H), true);
        DnConfigChrome.glassButton(gg, font, bx, T_ADD_Y, btnW, BTN_H,
                text("gui.dn.spawnadmin.point.add", "加点(当前位置)"),
                DnConfigChrome.inRect(mouseX, mouseY, bx, T_ADD_Y, btnW, BTN_H), editable);
        DnConfigChrome.glassButton(gg, font, bx, T_DEL_Y, btnW, BTN_H,
                deleteLabel("point:" + selectedPoint, "gui.dn.spawnadmin.point.delete", "删点"),
                DnConfigChrome.inRect(mouseX, mouseY, bx, T_DEL_Y, btnW, BTN_H),
                editable && ClientSpawnerAdminState.point(selectedPoint) != null);

        S2CSpawnerAdminPacket.PointInfo sel = ClientSpawnerAdminState.point(selectedPoint);
        if (sel != null) {
            gg.drawString(font, DnConfigChrome.ellipsize(font,
                            text("gui.dn.spawnadmin.canvas.selected", "选中：%s", sel.name()).getString(),
                            btnW),
                    bx, T_SEL_Y, DnTokens.GLASS_ACCENT, false);
            gg.drawString(font, DnConfigChrome.ellipsize(font,
                            "(" + fmt(sel.x()) + ", " + fmt(sel.y()) + ", " + fmt(sel.z()) + ")", btnW),
                    bx, T_SEL_Y + 12, DnTokens.GLASS_TEXT_SECONDARY, false);
            gg.drawString(font, text("gui.dn.spawnadmin.point.radius", "半径").getString(),
                    bx, T_RAD_Y + 4, DnTokens.GLASS_TEXT_SECONDARY, false);
            renderBox(gg, pointRadiusBox, bx + 32, T_RAD_Y, 62, mouseX, mouseY);
            DnConfigChrome.glassButton(gg, font, bx + 98, T_RAD_Y, 46, BTN_H,
                    text("gui.dn.spawnadmin.apply", "应用"),
                    DnConfigChrome.inRect(mouseX, mouseY, bx + 98, T_RAD_Y, 46, BTN_H), editable);
        }
        String[] hints = {
                text("gui.dn.spawnadmin.canvas.hint1", "拖动点改位置；右键或空白处拖动平移").getString(),
                text("gui.dn.spawnadmin.canvas.hint2", "滚轮缩放；点工具条的「加点」会在当前位置生成点").getString()
        };
        for (int i = 0; i < hints.length; i++) {
            gg.drawString(font, DnConfigChrome.ellipsize(font, hints[i], btnW),
                    bx, T_HINT_Y + i * 12, DnTokens.GLASS_TEXT_FAINT, false);
        }
    }

    private boolean inCanvas(double cx, double cz, int margin) {
        return cx >= CANVAS_X - margin && cx <= CANVAS_X + CANVAS_W + margin
                && cz >= CANVAS_Y - margin && cz <= CANVAS_Y + CANVAS_H + margin;
    }

    private void renderGrid(GuiGraphics gg) {
        double step = gridStep();
        double left = localToWorldX(CANVAS_X);
        double right = localToWorldX(CANVAS_X + CANVAS_W);
        double top = localToWorldZ(CANVAS_Y);
        double bottom = localToWorldZ(CANVAS_Y + CANVAS_H);
        double startX = Math.ceil(left / step) * step;
        for (double wx = startX; wx <= right; wx += step) {
            int lx = (int) wxToLocal(wx);
            if (lx >= CANVAS_X && lx < CANVAS_X + CANVAS_W) {
                gg.fill(lx, CANVAS_Y, lx + 1, CANVAS_Y + CANVAS_H, DnTokens.BORDER_FAINT);
            }
        }
        double startZ = Math.ceil(top / step) * step;
        for (double wz = startZ; wz <= bottom; wz += step) {
            int ly = (int) wzToLocal(wz);
            if (ly >= CANVAS_Y && ly < CANVAS_Y + CANVAS_H) {
                gg.fill(CANVAS_X, ly, CANVAS_X + CANVAS_W, ly + 1, DnTokens.BORDER_FAINT);
            }
        }
    }

    private void drawRing(GuiGraphics gg, double cx, double cz, int r, int segments, int color) {
        for (int i = 0; i < segments; i++) {
            double a = Math.PI * 2.0D * i / segments;
            int x = (int) Math.round(cx + Math.cos(a) * r);
            int y = (int) Math.round(cz + Math.sin(a) * r);
            if (x >= CANVAS_X && x < CANVAS_X + CANVAS_W && y >= CANVAS_Y && y < CANVAS_Y + CANVAS_H) {
                gg.fill(x, y, x + 2, y + 2, color);
            }
        }
    }

    private List<String> resolvedRefs() {
        List<String> out = new ArrayList<>();
        S2CSpawnerAdminPacket.SpawnerInfo s = ClientSpawnerAdminState.spawner(selectedSpawner);
        if (s == null) {
            return out;
        }
        for (String ref : s.refs().split("[,;\\s]+")) {
            String t = ref.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (t.startsWith("g:") || t.startsWith("group:")) {
                String gname = t.startsWith("g:") ? t.substring(2) : t.substring("group:".length());
                S2CSpawnerAdminPacket.GroupInfo g = ClientSpawnerAdminState.group(gname);
                if (g != null) {
                    out.addAll(g.members());
                }
            } else {
                out.add(t);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 交互
    // ------------------------------------------------------------------

    /** 删除按钮文案：待确认态显示「再点一次确认」，否则用原语言键。 */
    private Component deleteLabel(String token, String labelKey, String fallback) {
        if (isArmed(token)) {
            return text("gui.dn.spawnadmin.delete_confirm", "再点一次确认");
        }
        return text(labelKey, fallback);
    }

    private boolean isArmed(String token) {
        return token.equals(pendingDelete) && !token.endsWith(":")
                && System.currentTimeMillis() - pendingDeleteAt <= CONFIRM_WINDOW_MS;
    }

    /**
     * 删除类动作的二次确认：同一个动作 4 秒内点第二次才执行 {@code action}；
     * 第一次只进入确认态（按钮文案变化），不改变选中项。
     */
    private void confirmDelete(String token, Runnable action) {
        if (isArmed(token)) {
            pendingDelete = "";
            action.run();
            return;
        }
        pendingDelete = token;
        pendingDeleteAt = System.currentTimeMillis();
    }

    private EditBox focusedBox() {
        for (EditBox b : allBoxes) {
            if (b.isVisible() && b.isFocused()) {
                return b;
            }
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double lx = (mouseX - originX) / uiScale;
        double ly = (mouseY - originY) / uiScale;

        int backW = 50;
        int backX = PANEL_W - 10 - backW;
        if (DnConfigChrome.inRect(lx, ly, backX, 7, backW, BTN_H)) {
            minecraft.setScreen(parent);
            return true;
        }
        int each = DnConfigChrome.tabWidth(TABS_W, TAB_KEYS.length);
        int hit = DnConfigChrome.tabHit(tabXs(), each, TABS_Y, TABS_H, lx, ly);
        if (hit >= 0) {
            tab = hit;
            return true;
        }
        if (clickBoxes(lx, ly, button)) {
            return true;
        }
        return switch (tab) {
            case 0 -> clickSpawnersTab(lx, ly, button);
            case 1 -> clickPoolTab(lx, ly, button);
            default -> clickCanvasTab(lx, ly, button);
        };
    }

    private int[] tabXs() {
        int[] xs = new int[TAB_KEYS.length];
        int each = DnConfigChrome.tabWidth(TABS_W, TAB_KEYS.length);
        for (int i = 0; i < xs.length; i++) {
            xs[i] = TABS_X + i * (each + 2);
        }
        return xs;
    }

    private boolean clickBoxes(double lx, double ly, int button) {
        for (EditBox b : allBoxes) {
            if (!b.isVisible()) {
                continue;
            }
            if (DnConfigChrome.inRect(lx, ly, b.getX() - 3, b.getY() - 3, b.getWidth() + 6, b.getHeight() + 6)) {
                for (EditBox o : allBoxes) {
                    if (o != b) {
                        o.setFocused(false);
                    }
                }
                b.setFocused(true);
                b.mouseClicked(lx, ly, button);
                return true;
            }
        }
        for (EditBox b : allBoxes) {
            if (b.isVisible()) {
                b.setFocused(false);
            }
        }
        return false;
    }

    // ---- 页签 0 点击 ----

    private boolean clickSpawnersTab(double lx, double ly, int button) {
        boolean editable = ClientSpawnerAdminState.editable();
        if (searchBox.isVisible() && DnConfigChrome.inRect(lx, ly, LIST_X + 4, SEARCH_Y, LIST_W - 8, FIELD_H)) {
            searchBox.setFocused(true);
            searchBox.mouseClicked(lx, ly, button);
            return true;
        }
        // 行点击
        if (DnConfigChrome.inRect(lx, ly, LIST_X + 3, ROW_Y0, LIST_W - 6, ROW_AREA_H)) {
            int row = (int) ((ly - ROW_Y0) / ROW_H);
            String keyword = searchText.trim().toLowerCase(Locale.ROOT);
            List<S2CSpawnerAdminPacket.SpawnerInfo> visible = new ArrayList<>();
            for (S2CSpawnerAdminPacket.SpawnerInfo s : ClientSpawnerAdminState.spawners()) {
                if (keyword.isEmpty() || s.name().toLowerCase(Locale.ROOT).contains(keyword)
                        || s.entity().toLowerCase(Locale.ROOT).contains(keyword)) {
                    visible.add(s);
                }
            }
            int idx = spawnerScroll + row;
            if (idx >= 0 && idx < visible.size()) {
                selectedSpawner = visible.get(idx).name();
                return true;
            }
            return true;
        }
        // 新建 / 删除
        int bw = (LIST_W - 14) / 2;
        if (DnConfigChrome.inRect(lx, ly, LIST_X + 4, LIST_BTN_Y, bw, BTN_H)) {
            if (editable) {
                selectedSpawner = generateName(ClientSpawnerAdminState.spawners().stream()
                        .map(S2CSpawnerAdminPacket.SpawnerInfo::name).toList(), "s");
                send("create", selectedSpawner, "minecraft:zombie", "");
            }
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, LIST_X + 8 + bw, LIST_BTN_Y, bw, BTN_H)) {
            String name = selectedSpawner;
            if (ClientSpawnerAdminState.spawner(name) != null) {
                confirmDelete("spawner:" + name, () -> {
                    selectedSpawner = "";
                    send("delete", name);
                });
            }
            return true;
        }
        S2CSpawnerAdminPacket.SpawnerInfo s = ClientSpawnerAdminState.spawner(selectedSpawner);
        if (s == null) {
            return super.mouseClicked(lx, ly, button);
        }
        int dx = DETAIL_X;
        int y0 = dRow(0);
        if (DnConfigChrome.inRect(lx, ly, dx + 6, y0, 74, BTN_H)) {
            send("toggle_enabled", selectedSpawner);
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, dx + 126, y0, 74, BTN_H)) {
            send("dry_run", selectedSpawner);
            return true;
        }
        // 安全 / 行为开关
        int y11 = dRow(11);
        String[] safetyKeys = {"require_solid_ground", "avoid_lava", "avoid_water"};
        for (int i = 0; i < 3; i++) {
            int bx = D_FIELD_X + i * (96 + 4);
            if (DnConfigChrome.inRect(lx, ly, bx, y11, 96, BTN_H)) {
                send("toggle_safety", selectedSpawner, safetyKeys[i], "");
                return true;
            }
        }
        int y12 = dRow(12);
        String[] tagKeys = {"glowing", "persistent", "silent", "no_ai"};
        for (int i = 0; i < 4; i++) {
            int bx = D_FIELD_X + i * (70 + 4);
            if (DnConfigChrome.inRect(lx, ly, bx, y12, 70, BTN_H)) {
                send("toggle_tag", selectedSpawner, tagKeys[i], "");
                return true;
            }
        }
        // 保存
        int y13 = dRow(13);
        if (DnConfigChrome.inRect(lx, ly, dx + 6, y13, 90, BTN_H)) {
            saveAllSpawner(s);
            return true;
        }
        return super.mouseClicked(lx, ly, button);
    }

    private static String generateName(List<String> existing, String prefix) {
        for (int n = 1; n < 10000; n++) {
            String name = prefix + n;
            if (!existing.contains(name)) {
                return name;
            }
        }
        return prefix + "_new";
    }

    private void saveAllSpawner(S2CSpawnerAdminPacket.SpawnerInfo s) {
        if (!ClientSpawnerAdminState.editable()) {
            return;
        }
        String target = selectedSpawner;
        if (!entityBox.getValue().trim().equals(s.entity())) {
            send("set_entity", target, "", entityBox.getValue().trim());
        }
        if (!countBox.getValue().trim().equals(s.count())) {
            send("set_count", target, "", countBox.getValue().trim());
        }
        if (!refsBox.getValue().trim().equals(s.refs())) {
            send("set_refs", target, "", refsBox.getValue().trim());
        }
        if (!poolBox.getValue().trim().equals(s.pool())) {
            send("set_pool", target, "", poolBox.getValue().trim());
        }
        if (!difficultyBox.getValue().trim().equals(s.difficulty())) {
            send("set_difficulty", target, "", difficultyBox.getValue().trim());
        }
        if (!playerMinBox.getValue().trim().equals(String.valueOf(s.playerMin()))) {
            send("set_player_min", target, "", playerMinBox.getValue().trim());
        }
        if (!particleBox.getValue().trim().equals(s.particle())) {
            send("set_particle", target, "", particleBox.getValue().trim());
        }
        if (!soundBox.getValue().trim().equals(s.sound())) {
            send("set_sound", target, "", soundBox.getValue().trim());
        }
        if (!commandsBox.getValue().trim().equals(s.commands())) {
            send("set_commands", target, "", commandsBox.getValue().trim());
        }
        if (!maxAttemptsBox.getValue().trim().equals(String.valueOf(s.maxAttempts()))) {
            send("set_max_attempts", target, "", maxAttemptsBox.getValue().trim());
        }
    }

    // ---- 页签 1 点击 ----

    private boolean clickPoolTab(double lx, double ly, int button) {
        boolean editable = ClientSpawnerAdminState.editable();
        // 点行
        if (DnConfigChrome.inRect(lx, ly, POOL_LIST_X + 3, POOL_ROW_Y0, POOL_LIST_W - 6,
                POOL_BTN_Y - 12 - POOL_ROW_Y0)) {
            int row = (int) ((ly - POOL_ROW_Y0) / ROW_H);
            int idx = pointScroll + row;
            List<S2CSpawnerAdminPacket.PointInfo> points = ClientSpawnerAdminState.points();
            if (idx >= 0 && idx < points.size()) {
                selectedPoint = points.get(idx).name();
            }
            return true;
        }
        // 加点 / 删点
        int bw = (POOL_LIST_W - 14) / 2;
        if (DnConfigChrome.inRect(lx, ly, POOL_LIST_X + 4, POOL_BTN_Y, bw, BTN_H)) {
            if (editable) {
                send("point_add", "", "", "");
            }
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, POOL_LIST_X + 8 + bw, POOL_BTN_Y, bw, BTN_H)) {
            if (ClientSpawnerAdminState.point(selectedPoint) != null) {
                String point = selectedPoint;
                confirmDelete("point:" + point, () -> send("point_delete", point));
            }
            return true;
        }
        // 点编辑按钮
        S2CSpawnerAdminPacket.PointInfo p = ClientSpawnerAdminState.point(selectedPoint);
        if (p != null) {
            int btnY = POOL_ROW_Y0 + 4 * 24 + 6;
            int bw2 = (PEDIT_W - 16) / 2;
            if (DnConfigChrome.inRect(lx, ly, PEDIT_X + 6, btnY, bw2, BTN_H)) {
                send("point_move", selectedPoint, "", pxBox.getValue().trim() + " "
                        + pyBox.getValue().trim() + " " + pzBox.getValue().trim());
                send("point_radius", selectedPoint, "", prBox.getValue().trim());
                return true;
            }
            if (DnConfigChrome.inRect(lx, ly, PEDIT_X + 10 + bw2, btnY, bw2, BTN_H)) {
                send("point_toggle", selectedPoint);
                return true;
            }
        }
        // 组按钮
        int gbw = (GROUP_W - 14) / 2;
        if (DnConfigChrome.inRect(lx, ly, GROUP_X + 4, GROUP_BTN1_Y, gbw, BTN_H)) {
            if (editable) {
                List<String> existing = ClientSpawnerAdminState.groups().stream()
                        .map(S2CSpawnerAdminPacket.GroupInfo::name).toList();
                String name = generateName(existing, "g");
                selectedGroup = name;
                send("group_add", name);
            }
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, GROUP_X + 8 + gbw, GROUP_BTN1_Y, gbw, BTN_H)) {
            if (ClientSpawnerAdminState.group(selectedGroup) != null) {
                String g = selectedGroup;
                confirmDelete("group:" + g, () -> {
                    if (g.equals(selectedGroup)) {
                        selectedGroup = "";
                    }
                    send("group_delete", g);
                });
            }
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, GROUP_X + 4, GROUP_BTN2_Y, gbw, BTN_H)) {
            if (ClientSpawnerAdminState.group(selectedGroup) != null
                    && ClientSpawnerAdminState.point(selectedPoint) != null) {
                send("group_member_add", selectedGroup, "", selectedPoint);
            }
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, GROUP_X + 8 + gbw, GROUP_BTN2_Y, gbw, BTN_H)) {
            if (ClientSpawnerAdminState.group(selectedGroup) != null
                    && ClientSpawnerAdminState.point(selectedPoint) != null) {
                send("group_member_remove", selectedGroup, "", selectedPoint);
            }
            return true;
        }
        // 组行
        if (DnConfigChrome.inRect(lx, ly, GROUP_X + 3, GROUP_ROW_Y0, GROUP_W - 6,
                CONTENT_Y + CONTENT_H - 10 - GROUP_ROW_Y0)) {
            int row = (int) ((ly - GROUP_ROW_Y0) / ROW_H);
            int idx = groupScroll + row;
            List<S2CSpawnerAdminPacket.GroupInfo> groups = ClientSpawnerAdminState.groups();
            if (idx >= 0 && idx < groups.size()) {
                selectedGroup = groups.get(idx).name();
            }
            return true;
        }
        return super.mouseClicked(lx, ly, button);
    }

    // ---- 页签 2 点击 ----

    private boolean clickCanvasTab(double lx, double ly, int button) {
        boolean editable = ClientSpawnerAdminState.editable();
        int bx = TOOLBAR_X + 6;
        int btnW = TOOLBAR_W - 12;
        if (DnConfigChrome.inRect(lx, ly, bx, T_FIT_Y, btnW, BTN_H)) {
            fitPending = true;
            return true;
        }
        int half = (btnW - 4) / 2;
        if (DnConfigChrome.inRect(lx, ly, bx, T_ZOOM_Y, half, BTN_H)) {
            zoomAt(1.25D, CANVAS_X + CANVAS_W / 2.0D, CANVAS_Y + CANVAS_H / 2.0D);
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, bx + half + 4, T_ZOOM_Y, half, BTN_H)) {
            zoomAt(0.8D, CANVAS_X + CANVAS_W / 2.0D, CANVAS_Y + CANVAS_H / 2.0D);
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, bx, T_ADD_Y, btnW, BTN_H)) {
            if (editable) {
                send("point_add", "", "", "");
            }
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, bx, T_DEL_Y, btnW, BTN_H)) {
            if (editable && ClientSpawnerAdminState.point(selectedPoint) != null) {
                String point = selectedPoint;
                confirmDelete("point:" + point, () -> send("point_delete", point));
            }
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, bx + 98, T_RAD_Y, 46, BTN_H)) {
            if (editable && ClientSpawnerAdminState.point(selectedPoint) != null) {
                send("point_radius", selectedPoint, "", pointRadiusBox.getValue().trim());
            }
            return true;
        }
        if (!DnConfigChrome.inRect(lx, ly, CANVAS_X, CANVAS_Y, CANVAS_W, CANVAS_H)) {
            return super.mouseClicked(lx, ly, button);
        }
        // 点命中
        if (button == 0) {
            List<S2CSpawnerAdminPacket.PointInfo> points = ClientSpawnerAdminState.points();
            for (int i = points.size() - 1; i >= 0; i--) {
                S2CSpawnerAdminPacket.PointInfo p = points.get(i);
                double cx = wxToLocal(p.x());
                double cz = wzToLocal(p.z());
                if (Math.abs(lx - cx) <= 9.0D && Math.abs(ly - cz) <= 9.0D) {
                    selectedPoint = p.name();
                    dragKind = "point";
                    dragPoint = p.name();
                    dragMoved = false;
                    dragOffsetX = localToWorldX(lx) - p.x();
                    dragOffsetZ = localToWorldZ(ly) - p.z();
                    previewX = p.x();
                    previewZ = p.z();
                    return true;
                }
            }
        }
        // 平移
        dragKind = "pan";
        dragMoved = false;
        dragPanMouseX = lx;
        dragPanMouseY = ly;
        dragPanCenterX = viewCenterX;
        dragPanCenterZ = viewCenterZ;
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!dragKind.isEmpty() && tab == 2) {
            double lx = (mouseX - originX) / uiScale;
            double ly = (mouseY - originY) / uiScale;
            if ("pan".equals(dragKind)) {
                double dx = lx - dragPanMouseX;
                double dy = ly - dragPanMouseY;
                viewCenterX = dragPanCenterX - dx / viewScale;
                viewCenterZ = dragPanCenterZ - dy / viewScale;
                dragMoved = true;
                return true;
            }
            if ("point".equals(dragKind)) {
                double wx = localToWorldX(lx);
                double wz = localToWorldZ(ly);
                previewX = wx - dragOffsetX;
                previewZ = wz - dragOffsetZ;
                if (Math.abs(wx - (previewX + dragOffsetX)) > 1e-9D || dragMoved) {
                    dragMoved = true;
                }
                dragMoved = true;
                return true;
            }
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if ("point".equals(dragKind) && dragMoved && tab == 2) {
            S2CSpawnerAdminPacket.PointInfo p = ClientSpawnerAdminState.point(dragPoint);
            if (p != null && ClientSpawnerAdminState.editable()) {
                send("point_move", dragPoint, "", fmt(previewX) + " " + fmt(p.y()) + " " + fmt(previewZ));
            }
        }
        dragKind = "";
        dragPoint = "";
        dragMoved = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        double lx = (mouseX - originX) / uiScale;
        double ly = (mouseY - originY) / uiScale;
        if (tab == 2 && DnConfigChrome.inRect(lx, ly, CANVAS_X, CANVAS_Y, CANVAS_W, CANVAS_H)) {
            zoomAt(delta > 0 ? 1.2D : 0.833D, lx, ly);
            return true;
        }
        if (tab == 0 && DnConfigChrome.inRect(lx, ly, LIST_X, CONTENT_Y, LIST_W, CONTENT_H)) {
            spawnerScroll = Math.max(0, spawnerScroll - (int) Math.signum(delta));
            return true;
        }
        if (tab == 1 && DnConfigChrome.inRect(lx, ly, POOL_LIST_X, CONTENT_Y, POOL_LIST_W, CONTENT_H)) {
            pointScroll = Math.max(0, pointScroll - (int) Math.signum(delta));
            return true;
        }
        if (tab == 1 && DnConfigChrome.inRect(lx, ly, GROUP_X, CONTENT_Y, GROUP_W, CONTENT_H)) {
            groupScroll = Math.max(0, groupScroll - (int) Math.signum(delta));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        EditBox focused = focusedBox();
        if (focused != null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                focused.setFocused(false);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                submitBox(focused);
                focused.setFocused(false);
                return true;
            }
            if (focused.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            minecraft.setScreen(parent);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void submitBox(EditBox box) {
        if (box == searchBox) {
            searchText = box.getValue();
            spawnerScroll = 0;
            return;
        }
        if (!ClientSpawnerAdminState.editable()) {
            return;
        }
        String value = box.getValue().trim();
        if (box == entityBox) {
            send("set_entity", selectedSpawner, "", value);
        } else if (box == countBox) {
            send("set_count", selectedSpawner, "", value);
        } else if (box == refsBox) {
            send("set_refs", selectedSpawner, "", value);
        } else if (box == poolBox) {
            send("set_pool", selectedSpawner, "", value);
        } else if (box == difficultyBox) {
            send("set_difficulty", selectedSpawner, "", value);
        } else if (box == playerMinBox) {
            send("set_player_min", selectedSpawner, "", value);
        } else if (box == particleBox) {
            send("set_particle", selectedSpawner, "", value);
        } else if (box == soundBox) {
            send("set_sound", selectedSpawner, "", value);
        } else if (box == commandsBox) {
            send("set_commands", selectedSpawner, "", value);
        } else if (box == maxAttemptsBox) {
            send("set_max_attempts", selectedSpawner, "", value);
        } else if (box == pxBox || box == pyBox || box == pzBox || box == prBox) {
            send("point_move", selectedPoint, "", pxBox.getValue().trim() + " "
                    + pyBox.getValue().trim() + " " + pzBox.getValue().trim());
            if (box == prBox) {
                send("point_radius", selectedPoint, "", value);
            }
        } else if (box == pointRadiusBox) {
            send("point_radius", selectedPoint, "", value);
        }
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        EditBox focused = focusedBox();
        if (focused != null) {
            if (focused.charTyped(codePoint, modifiers)) {
                if (focused == searchBox) {
                    searchText = focused.getValue();
                }
                return true;
            }
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            minecraft.setScreen(parent != null ? parent : new DnHubScreen());
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
