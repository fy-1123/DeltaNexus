package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.client.map.ClientMapConfigState;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SMapConfigActionPacket;
import com.deltanexus.system.network.packet.S2CMapConfigPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;

/**
 * 地图配置面板（B12-F，用户 m00001 / m00262 / m00776）。
 *
 * <p><b>入口</b>：{@code J} 键（OP2 才操作得动，服务端还会再判一次）。</p>
 *
 * <p>两级页面：</p>
 * <ul>
 *   <li><b>首页</b>：顶部「新建地图」，下面是全部地图卡片；点卡片进入一级配置页。</li>
 *   <li><b>一级配置页</b>：同一页里放边界 A/B、出生点列表、撤离点列表；出生点/撤离点
 *       都直接在当前页增删、传送、切形状，不跳子页面。</li>
 * </ul>
 *
 * <p>静态文案走 {@link DnConfigChrome#text(String, String)}，颜色全部来自 {@link DnTokens}。</p>
 */
public class MapConfigScreen extends Screen {

    private static final int PANEL_W = 640;
    private static final int PANEL_H = 380;
    private static final int ROW_H = 18;
    private static final int CARD_H = 42;
    private static final int VISIBLE_CARDS = 5;
    private static final int VISIBLE_POINTS = 4;
    private static final int BTN_H = 18;
    private static final int COL_W = 298;
    private static final int COL_GAP = 12;

    private int panelX, panelY;
    private float uiScale = 1.0F;
    private float originX;
    private float originY;
    private int homeScroll;
    private int spawnScroll;
    private int extractScroll;
    private String detailId = "";
    private int selectedExtract = -1;
    private boolean pendingCreateExtract;
    private EditBox radiusBox;

    /** 从撤离点棒 / 其他界面直接打开某战局某撤离点的详细配置（34 期）。 */
    private static String pendingDetailRaid = "";
    private static String pendingDetailPoint = "";
    private String detailPendingPoint = "";

    /** 打开管理员页并直接进入该撤离点的「详细配置」表单。 */
    public static void openExtractDetail(String raidId, String pointId) {
        pendingDetailRaid = raidId == null ? "" : raidId;
        pendingDetailPoint = pointId == null ? "" : pointId;
        Minecraft.getInstance().setScreen(new MapConfigScreen());
    }

    // ------------------------------------------------------------------
    // 坐标编辑浮层（用户 m13190 反馈 1 期第 2 条：「这些我想要可以直接编辑坐标」）
    //
    // 面板上边界 A/B、出生点、撤离点 A/B 原来都是只读文本，只能「站到那儿点记录」。
    // 点「改坐标」弹这三个输入框，回车把 x/y/z 一次发给服务端（bounds_a_set /
    // bounds_b_set / spawn_set / extract_box_set / extract_center_set）。
    // ------------------------------------------------------------------
    private static final int COORD_W = 236;
    private static final int COORD_H = 108;
    private static final int COORD_BOX_W = 62;
    /** 边界行「改 A / 改 B」按钮：这一行只有 14 px 空隙（见 {@link #renderDetail}）。 */
    private static final int EDIT_H = 14;
    /** 相对 {@code panelY} 的偏移——面板位置是实例字段，不能写成静态常量。 */
    private static final int EDIT_BOUNDS_DY = 49;

    private String coordAction = "";
    private int coordIndex = -1;
    private String coordPointId = "";
    private String coordLabel = "";
    private EditBox coordXBox;
    private EditBox coordYBox;
    private EditBox coordZBox;

    public MapConfigScreen() {
        super(Component.translatableWithFallback("gui.dn.mapcfg.title", "地图配置"));
    }

    public static void open() {
        Minecraft.getInstance().setScreen(new MapConfigScreen());
    }

    public void selectAfterCreate(String id) {
        detailId = id == null ? "" : id;
        selectedExtract = -1;
        send("list");
    }

    @Override
    protected void init() {
        uiScale = Math.max(0.35F, Math.min(0.86F,
                Math.min((width - 8.0F) / PANEL_W, (height - 8.0F) / PANEL_H)));
        originX = (width - PANEL_W * uiScale) / 2.0F;
        originY = (height - PANEL_H * uiScale) / 2.0F;
        panelX = 0;
        panelY = 0;
        radiusBox = new EditBox(font, 0, 0, 54, BTN_H,
                Component.translatableWithFallback("gui.dn.mapcfg.radius", "半径"));
        radiusBox.setMaxLength(6);
        radiusBox.setVisible(false);
        radiusBox.setBordered(false);
        radiusBox.setTextColor(DnTokens.GLASS_TEXT);
        radiusBox.setTextColorUneditable(DnTokens.GLASS_TEXT_FAINT);
        coordXBox = newCoordBox();
        coordYBox = newCoordBox();
        coordZBox = newCoordBox();
        if (!pendingDetailRaid.isEmpty()) {
            detailId = pendingDetailRaid;
            detailPendingPoint = pendingDetailPoint;
            pendingDetailRaid = "";
            pendingDetailPoint = "";
            send("extract_detail_open", -1, detailPendingPoint, "", 0.0D);
        }
        send("list");
    }

    /** 坐标浮层里的一个输入框；三个框只差位置，其余属性一致。 */
    private EditBox newCoordBox() {
        EditBox box = new EditBox(font, 0, 0, COORD_BOX_W, BTN_H,
                Component.translatableWithFallback("gui.dn.mapcfg.coord_title", "编辑坐标"));
        box.setMaxLength(12);
        box.setVisible(false);
        box.setBordered(false);
        box.setTextColor(DnTokens.GLASS_TEXT);
        box.setTextColorUneditable(DnTokens.GLASS_TEXT_FAINT);
        return box;
    }

    private static List<S2CMapConfigPacket.Entry> entries() {
        return ClientMapConfigState.entries();
    }

    /** 当前一级配置页展示的地图 id；世界预览渲染用（空串表示首页）。 */
    public String previewMapId() {
        return detailId;
    }

    private S2CMapConfigPacket.Entry detailEntry() {        if (detailId.isEmpty()) {
            return null;
        }
        for (S2CMapConfigPacket.Entry entry : entries()) {
            if (entry.id().equals(detailId)) {
                return entry;
            }
        }
        return null;
    }

    private void send(String action) {
        send(action, -1, "", "", 0.0D);
    }

    private void send(String action, int index, String pointId, String shape, double value) {
        send(action, index, pointId, shape, value, 0.0D, 0.0D);
    }

    /** 带一整组坐标的发包（x/y/z 一次到齐，服务端一次落盘）。 */
    private void send(String action, int index, String pointId, String shape,
                      double x, double y, double z) {
        // list 不需要当前地图（detailId 为空时 detailEntry() 一定是 null）；
        // 以前先取 entry 再发包，导致首次打开 J 根本不请求列表，只有新建地图后才刷出来。
        if ("list".equals(action)) {
            PacketHandler.sendToServer(new C2SMapConfigActionPacket(
                    "list", "", "", "", false, -1, "", "", 0.0D));
            return;
        }
        S2CMapConfigPacket.Entry entry = detailEntry();
        if (entry == null) {
            return;
        }
        boolean enabled = entry.enabled();
        if ("set_enabled".equals(action)) {
            enabled = !enabled;
        }
        PacketHandler.sendToServer(new C2SMapConfigActionPacket(
                action, entry.id(), entry.name(), entry.dimension(), enabled,
                index, pointId, shape, x, y, z));
    }

    // ------------------------------------------------------------------
    // 坐标编辑浮层
    // ------------------------------------------------------------------

    /**
     * 打开坐标浮层。
     *
     * @param action   提交时用的动作名（{@code bounds_a_set} / {@code bounds_b_set} /
     *                 {@code spawn_set} / {@code extract_box_set} / {@code extract_center_set}）
     * @param index    出生点序号；其它动作用 -1
     * @param pointId  撤离点 id；其它动作用空串
     * @param label    浮层标题里显示的「改的是哪一行」
     */
    private void openCoordEditor(String action, int index, String pointId, String label,
                                 double x, double y, double z) {
        coordAction = action;
        coordIndex = index;
        coordPointId = pointId;
        coordLabel = label;
        coordXBox.setValue(fmt(x));
        coordYBox.setValue(fmt(y));
        coordZBox.setValue(fmt(z));
        coordXBox.setVisible(true);
        coordYBox.setVisible(true);
        coordZBox.setVisible(true);
        layoutCoordEditor();
        radiusBox.setFocused(false);
        coordXBox.setFocused(true);
        coordXBox.setCursorPosition(coordXBox.getValue().length());
    }

    /**
     * 给三个输入框定位。
     *
     * <p>绘制与命中检测必须共用这一份算式——{@code mouseClicked} 可能发生在
     * 本帧 {@code render} 之前（打开浮层的那一次点击之后紧接着就是一帧），
     * 不在这里先摆好位置，第一次点击会落在 (0,0)。</p>
     */
    private void layoutCoordEditor() {
        int cx = panelX + (PANEL_W - COORD_W) / 2;
        int cy = panelY + (PANEL_H - COORD_H) / 2;
        int rowY = cy + 42;
        int gap = 6;
        EditBox[] boxes = {coordXBox, coordYBox, coordZBox};
        for (int i = 0; i < boxes.length; i++) {
            boxes[i].setX(cx + 8 + i * (COORD_BOX_W + gap));
            boxes[i].setY(rowY);
        }
    }

    private void closeCoordEditor() {
        coordAction = "";
        coordIndex = -1;
        coordPointId = "";
        coordLabel = "";
        for (EditBox box : new EditBox[]{coordXBox, coordYBox, coordZBox}) {
            if (box != null) {
                box.setFocused(false);
                box.setVisible(false);
            }
        }
    }

    private boolean coordEditorOpen() {
        return coordXBox != null && coordXBox.isVisible();
    }

    private void renderCoordEditor(GuiGraphics gg, double mouseX, double mouseY) {
        int cx = panelX + (PANEL_W - COORD_W) / 2;
        int cy = panelY + (PANEL_H - COORD_H) / 2;
        // 浮层下面压一层暗幕，避免和面板文字糊在一起。
        gg.fill(panelX, panelY, panelX + PANEL_W, panelY + PANEL_H, DnTokens.GLASS_SCRIM);
        DnConfigChrome.glassPanel(gg, cx, cy, COORD_W, COORD_H);
        DnConfigChrome.glassHeader(gg, cx, cy, COORD_W, DnConfigChrome.HEADER_BAR_H);
        DnConfigChrome.glassTitle(gg, font, cx, cy, COORD_W, DnConfigChrome.HEADER_BAR_H,
                text("gui.dn.mapcfg.coord_title", "编辑坐标"));
        gg.drawString(font, DnConfigChrome.ellipsize(font, coordLabel, COORD_W - 16),
                cx + 8, cy + 28, DnTokens.GLASS_TEXT_SECONDARY, false);

        int rowY = cy + 42;
        int gap = 6;
        layoutCoordEditor();
        EditBox[] boxes = {coordXBox, coordYBox, coordZBox};
        for (int i = 0; i < boxes.length; i++) {
            EditBox box = boxes[i];
            int bx = box.getX();
            int by = box.getY();
            gg.fill(bx - 2, by - 2, bx + box.getWidth() + 2, by + box.getHeight() + 2,
                    DnTokens.GLASS_BUTTON);
            gg.renderOutline(bx - 2, by - 2, box.getWidth() + 4, box.getHeight() + 4,
                    box.isFocused() ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_EDGE);
            box.render(gg, (int) mouseX, (int) mouseY, 0);
        }
        gg.drawString(font, text("gui.dn.mapcfg.coord_hint", "x / y / z，回车保存").getString(),
                cx + 8, rowY + BTN_H + 6, DnTokens.GLASS_TEXT_FAINT, false);

        int btnW = 60;
        int btnY = cy + COORD_H - BTN_H - 8;
        boolean saveHover = DnConfigChrome.inRect(mouseX, mouseY, cx + COORD_W - 2 * btnW - 14,
                btnY, btnW, BTN_H);
        DnConfigChrome.glassButton(gg, font, cx + COORD_W - 2 * btnW - 14, btnY, btnW, BTN_H,
                text("gui.dn.mapcfg.save", "保存"), saveHover, true);
        boolean cancelHover = DnConfigChrome.inRect(mouseX, mouseY, cx + COORD_W - btnW - 8,
                btnY, btnW, BTN_H);
        DnConfigChrome.glassButton(gg, font, cx + COORD_W - btnW - 8, btnY, btnW, BTN_H,
                text("gui.dn.mapcfg.cancel", "取消"), cancelHover, true);
    }

    /** 读三个框里的数并提交；任一个解析不了就原样留在浮层里让玩家改。 */
    private void submitCoordEditor() {
        double x;
        double y;
        double z;
        try {
            x = Double.parseDouble(coordXBox.getValue().trim());
            y = Double.parseDouble(coordYBox.getValue().trim());
            z = Double.parseDouble(coordZBox.getValue().trim());
        } catch (NumberFormatException e) {
            return;
        }
        send(coordAction, coordIndex, coordPointId, "", x, y, z);
        closeCoordEditor();
    }

    private static Component text(String key, String fallback, Object... args) {
        return Component.translatableWithFallback(key, fallback, args);
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        renderBackground(gg);
        // 再压一层暗幕：玻璃面板本身是浅色，不加这层在大白天/雪原上会刺眼。
        gg.fill(0, 0, width, height, DnTokens.GLASS_SCRIM);
        applyPendingSelection();
        // 把「正在看哪张图」同步给世界渲染器：面板关掉 / 回到首页之后全息框还要继续画（m13190 第 5 条，
        // 2026-12-20 反馈 2 期第 2 条：以前回首页会把记忆清成空串，全息框跟着消失）。
        // 只在真的进了某张图的详情页且变了才写，避免每帧都碰 volatile。
        if (!detailId.isEmpty() && !detailId.equals(ClientMapConfigState.previewId())) {
            ClientMapConfigState.previewId(detailId);
        }
        S2CMapConfigPacket.Entry entry = detailEntry();
        if (entry == null) {
            detailId = "";
        }
        float mx = (mouseX - originX) / uiScale;
        float my = (mouseY - originY) / uiScale;
        gg.pose().pushPose();
        gg.pose().translate(originX, originY, 0);
        gg.pose().scale(uiScale, uiScale, 1);
        if (detailId.isEmpty()) {
            renderHome(gg, mx, my);
        } else {
            renderDetail(gg, mx, my, entry);
        }

        if (ClientMapConfigState.messageAtMs() > 0L) {
            String key = ClientMapConfigState.messageKey();
            Component msgComp = ClientMapConfigState.messageArg().isEmpty()
                    ? text(key, key)
                    : Component.translatable(key, ClientMapConfigState.messageArg());
            String msg = msgComp.getString();
            int color = ClientMapConfigState.ok() ? DnTokens.GLASS_TEXT_SECONDARY : DnTokens.GLASS_DANGER;
            gg.drawString(font, DnConfigChrome.ellipsize(font, msg, PANEL_W - 24),
                    panelX + 12, panelY + PANEL_H - 14, color, false);
        }
        if (coordEditorOpen()) {
            renderCoordEditor(gg, mx, my);
        }
        gg.pose().popPose();
    }

    private void applyPendingSelection() {
        if (!pendingCreateExtract) {
            return;
        }
        S2CMapConfigPacket.Entry entry = detailEntry();
        if (entry == null || entry.extractList().isEmpty()) {
            return;
        }
        selectedExtract = entry.extractList().size() - 1;
        extractScroll = Math.max(0, selectedExtract - VISIBLE_POINTS + 1);
        pendingCreateExtract = false;
    }

    // ------------------------------------------------------------------
    // 首页
    // ------------------------------------------------------------------

    private void renderHome(GuiGraphics gg, double mouseX, double mouseY) {
        DnConfigChrome.glassPanel(gg, panelX, panelY, PANEL_W, PANEL_H);
        DnConfigChrome.glassHeader(gg, panelX, panelY, PANEL_W, DnConfigChrome.HEADER_BAR_H);
        DnConfigChrome.glassTitle(gg, font, panelX, panelY, PANEL_W, DnConfigChrome.HEADER_BAR_H,
                text("gui.dn.mapcfg.title", "地图配置"));

        int newW = 90;
        int newX = panelX + PANEL_W - newW - 10;
        int newY = panelY + 7;
        boolean newHover = DnConfigChrome.inRect(mouseX, mouseY, newX, newY, newW, BTN_H);
        DnConfigChrome.glassButton(gg, font, newX, newY, newW, BTN_H,
                text("gui.dn.mapcfg.new", "新建地图"), newHover, true);

        List<S2CMapConfigPacket.Entry> list = entries();
        int listY = panelY + 36;
        int cardW = PANEL_W - 20;
        for (int i = 0; i < VISIBLE_CARDS; i++) {
            int index = homeScroll + i;
            if (index >= list.size()) {
                break;
            }
            S2CMapConfigPacket.Entry entry = list.get(index);
            int y = listY + i * (CARD_H + 4);
            boolean hover = DnConfigChrome.inRect(mouseX, mouseY, panelX + 10, y, cardW, CARD_H);
            gg.fill(panelX + 10, y, panelX + 10 + cardW, y + CARD_H,
                    hover ? DnTokens.GLASS_CARD_HOVER : DnTokens.GLASS_CARD);
            gg.drawString(font, DnConfigChrome.ellipsize(font, entry.name(), cardW - 20),
                    panelX + 18, y + 6, DnTokens.GLASS_TEXT, false);
            String sub = entry.dimension() + "  ·  "
                    + text("gui.dn.mapcfg.summary", "出生点 %s / 撤离点 %s")
                    .getString().formatted(entry.spawns(), entry.extracts());
            gg.drawString(font, DnConfigChrome.ellipsize(font, sub, cardW - 20),
                    panelX + 18, y + 20, DnTokens.GLASS_TEXT_SECONDARY, false);
            String state = entry.running()
                    ? text("gui.dn.mapcfg.running", "运行中").getString()
                    : entry.enabled()
                    ? text("gui.dn.mapcfg.enabled", "已启用").getString()
                    : text("gui.dn.mapcfg.disabled", "已停用").getString();
            gg.drawString(font, state, panelX + 18, y + 31,
                    entry.running() ? DnTokens.SUCCESS : DnTokens.GLASS_TEXT_FAINT, false);
            if (entry.hasBounds()) {
                gg.drawString(font, text("gui.dn.mapcfg.bounds_short", "有边界").getString(),
                        panelX + 10 + cardW - 58, y + 6, DnTokens.GLASS_TEXT_FAINT, false);
            }
        }
        if (list.isEmpty()) {
            gg.drawString(font, text("gui.dn.mapcfg.empty", "还没有地图，点右上角新建").getString(),
                    panelX + 16, listY + 8, DnTokens.GLASS_TEXT_FAINT, false);
        }
        if (list.size() > VISIBLE_CARDS) {
            gg.drawString(font, text("gui.dn.mapcfg.scroll", "滚轮滚动").getString(),
                    panelX + PANEL_W - 70, panelY + PANEL_H - 28, DnTokens.GLASS_TEXT_FAINT, false);
        }
    }

    // ------------------------------------------------------------------
    // 一级配置页
    // ------------------------------------------------------------------

    private void renderDetail(GuiGraphics gg, double mouseX, double mouseY,
                              S2CMapConfigPacket.Entry entry) {
        DnConfigChrome.glassPanel(gg, panelX, panelY, PANEL_W, PANEL_H);
        DnConfigChrome.glassHeader(gg, panelX, panelY, PANEL_W, DnConfigChrome.HEADER_BAR_H);
        DnConfigChrome.glassTitle(gg, font, panelX, panelY, PANEL_W, DnConfigChrome.HEADER_BAR_H,
                text("gui.dn.mapcfg.detail", "地图配置 · %s", entry.name()));

        int backW = 50;
        int backX = panelX + PANEL_W - 10 - backW;
        boolean backHover = DnConfigChrome.inRect(mouseX, mouseY, backX, panelY + 7, backW, BTN_H);
        DnConfigChrome.glassButton(gg, font, backX, panelY + 7, backW, BTN_H,
                text("gui.dn.mapcfg.back", "返回"), backHover, true);

        int bx = panelX + 12;
        int by = panelY + 30;
        int bw = 92;
        boolean aHover = DnConfigChrome.inRect(mouseX, mouseY, bx, by, bw, BTN_H);
        DnConfigChrome.glassButton(gg, font, bx, by, bw, BTN_H,
                text("gui.dn.mapcfg.corner_a", "记录边界 A"), aHover, true);
        boolean bHover = DnConfigChrome.inRect(mouseX, mouseY, bx + bw + 6, by, bw, BTN_H);
        DnConfigChrome.glassButton(gg, font, bx + bw + 6, by, bw, BTN_H,
                text("gui.dn.mapcfg.corner_b", "记录边界 B"), bHover, true);
        boolean eHover = DnConfigChrome.inRect(mouseX, mouseY, bx + 2 * (bw + 6), by, bw, BTN_H);
        DnConfigChrome.glassButton(gg, font, bx + 2 * (bw + 6), by, bw, BTN_H,
                entry.enabled() ? text("gui.dn.mapcfg.disable", "停用") : text("gui.dn.mapcfg.enable", "启用"),
                eHover, true);
        boolean dHover = DnConfigChrome.inRect(mouseX, mouseY, bx + 3 * (bw + 6), by, bw, BTN_H);
        DnConfigChrome.glassButton(gg, font, bx + 3 * (bw + 6), by, bw, BTN_H,
                text("gui.dn.mapcfg.delete", "删除地图"), dHover, !entry.running());
        boolean advHover = DnConfigChrome.inRect(mouseX, mouseY,
                bx + 4 * (bw + 6), by, bw + 30, BTN_H);
        DnConfigChrome.glassButton(gg, font, bx + 4 * (bw + 6), by, bw + 30, BTN_H,
                text("gui.dn.mapcfg.advanced", "完整配置"), advHover, true);
        int visualX = bx + 5 * (bw + 6) + 36;
        boolean visualHover = DnConfigChrome.inRect(mouseX, mouseY, visualX, by, 96, BTN_H);
        DnConfigChrome.glassButton(gg, font, visualX, by, 96, BTN_H,
                text("gui.dn.mapedit.open", "图形编辑"), visualHover, true);

        String boundsText = entry.hasBounds()
                ? text("gui.dn.mapcfg.bounds_ab", "A: %s, %s, %s   B: %s, %s, %s",
                        fmt(entry.minX()), fmt(entry.minY()), fmt(entry.minZ()),
                        fmt(entry.maxX()), fmt(entry.maxY()), fmt(entry.maxZ())).getString()
                : text("gui.dn.mapcfg.bounds_none", "边界未设置").getString();
        // 边界行右侧两个「改坐标」按钮：直接改 A/B，不必再站到那儿记录（m13190 第 2 条）。
        // 高度用 EDIT_H 而不是 BTN_H：这一行上面压着「记录边界」按钮行（+30..+48），
        // 下面紧挨队伍数行（+64），只有 +50..+63 这 14 px 是空的。
        int editW = 46;
        int editAX = panelX + PANEL_W - 12 - 2 * editW - 6;
        int editBX = panelX + PANEL_W - 12 - editW;
        gg.drawString(font, DnConfigChrome.ellipsize(font, boundsText, PANEL_W - 24 - 2 * editW - 14),
                panelX + 12, panelY + 52, DnTokens.GLASS_TEXT_FAINT, false);
        DnConfigChrome.glassButton(gg, font, editAX, panelY + EDIT_BOUNDS_DY, editW, EDIT_H,
                text("gui.dn.mapcfg.edit_a", "改 A"),
                DnConfigChrome.inRect(mouseX, mouseY, editAX, panelY + EDIT_BOUNDS_DY, editW, EDIT_H), entry.hasBounds());
        DnConfigChrome.glassButton(gg, font, editBX, panelY + EDIT_BOUNDS_DY, editW, EDIT_H,
                text("gui.dn.mapcfg.edit_b", "改 B"),
                DnConfigChrome.inRect(mouseX, mouseY, editBX, panelY + EDIT_BOUNDS_DY, editW, EDIT_H), entry.hasBounds());

        // 队伍数量 / 每队人数（m01479）：两个上下限都要能在 J 面板里直接改。
        int ty = panelY + 64;
        gg.drawString(font, text("gui.dn.mapcfg.team_teams", "队伍数上限 %s", entry.teamMaxTeams()).getString(),
                bx, ty + 4, DnTokens.GLASS_TEXT_SECONDARY, false);
        teamButton(gg, mouseX, mouseY, bx + 92, ty, "-");
        teamButton(gg, mouseX, mouseY, bx + 112, ty, "+");
        gg.drawString(font, text("gui.dn.mapcfg.team_size", "每队人数上限 %s", entry.teamMaxSize()).getString(),
                bx + 210, ty + 4, DnTokens.GLASS_TEXT_SECONDARY, false);
        teamButton(gg, mouseX, mouseY, bx + 318, ty, "-");
        teamButton(gg, mouseX, mouseY, bx + 338, ty, "+");

        int colY = panelY + 84;
        renderSpawns(gg, mouseX, mouseY, entry, panelX + 12, colY);
        renderExtracts(gg, mouseX, mouseY, entry, panelX + 12 + COL_W + COL_GAP, colY);
    }

    private void renderSpawns(GuiGraphics gg, double mouseX, double mouseY,
                              S2CMapConfigPacket.Entry entry, int x, int y) {
        gg.drawString(font, text("gui.dn.mapcfg.spawns", "出生点").getString(), x, y, DnTokens.GLASS_TEXT_SECONDARY, false);
        int addW = 100;
        boolean addHover = DnConfigChrome.inRect(mouseX, mouseY, x + COL_W - addW, y - 3, addW, BTN_H);
        DnConfigChrome.glassButton(gg, font, x + COL_W - addW, y - 3, addW, BTN_H,
                text("gui.dn.mapcfg.add_spawn", "+ 当前位置"), addHover, true);

        List<S2CMapConfigPacket.SpawnInfo> spawns = entry.spawnList();
        int startY = y + 20;
        for (int i = 0; i < VISIBLE_POINTS; i++) {
            int index = spawnScroll + i;
            if (index >= spawns.size()) {
                break;
            }
            S2CMapConfigPacket.SpawnInfo spawn = spawns.get(index);
            int rowY = startY + i * (ROW_H + 2);
            boolean hover = DnConfigChrome.inRect(mouseX, mouseY, x, rowY, COL_W, ROW_H);
            gg.fill(x, rowY, x + COL_W, rowY + ROW_H, hover ? DnTokens.GLASS_CARD_HOVER : DnTokens.GLASS_CARD);
            String label = (index + 1) + ". " + fmt(spawn.x()) + ", " + fmt(spawn.y()) + ", " + fmt(spawn.z())
                    + spawnWhitelistLabel(entry, spawn);
            gg.drawString(font, DnConfigChrome.ellipsize(font, label, COL_W - 158), x + 4, rowY + 5,
                    DnTokens.GLASS_TEXT, false);
            int whiteX = x + COL_W - 150;
            DnConfigChrome.glassButton(gg, font, whiteX, rowY, 32, ROW_H,
                    text("gui.dn.mapcfg.spawn_extract", "撤离"),
                    DnConfigChrome.inRect(mouseX, mouseY, whiteX, rowY, 32, ROW_H), true);
            int editX = x + COL_W - 114;
            DnConfigChrome.glassButton(gg, font, editX, rowY, 42, ROW_H,
                    text("gui.dn.mapcfg.edit_coords", "改坐标"),
                    DnConfigChrome.inRect(mouseX, mouseY, editX, rowY, 42, ROW_H), true);
            int tpX = x + COL_W - 68;
            DnConfigChrome.glassButton(gg, font, tpX, rowY, 30, ROW_H,
                    text("gui.dn.mapcfg.tp", "传送"),
                    DnConfigChrome.inRect(mouseX, mouseY, tpX, rowY, 30, ROW_H), true);
            int delX = x + COL_W - 34;
            DnConfigChrome.glassButton(gg, font, delX, rowY, 30, ROW_H,
                    text("gui.dn.mapcfg.del", "删除"),
                    DnConfigChrome.inRect(mouseX, mouseY, delX, rowY, 30, ROW_H), true);
        }
        if (spawns.isEmpty()) {
            gg.drawString(font, text("gui.dn.mapcfg.no_spawns", "没有出生点").getString(),
                    x + 4, startY + 4, DnTokens.GLASS_TEXT_FAINT, false);
        }
        if (spawns.size() > VISIBLE_POINTS) {
            gg.drawString(font, text("gui.dn.mapcfg.scroll", "滚轮滚动").getString(),
                    x + COL_W - 56, y + 6, DnTokens.GLASS_TEXT_FAINT, false);
        }
    }

    /** 出生点行的撤离点白名单摘要：空 = 不限制（不显示），否则 [名称/名称]。 */
    private String spawnWhitelistLabel(S2CMapConfigPacket.Entry entry,
                                       S2CMapConfigPacket.SpawnInfo spawn) {
        if (spawn.extractPoints().isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(" [");
        for (int i = 0; i < spawn.extractPoints().size(); i++) {
            if (i > 0) {
                sb.append('/');
            }
            String id = spawn.extractPoints().get(i);
            String name = id;
            for (S2CMapConfigPacket.ExtractInfo extract : entry.extractList()) {
                if (extract.id().equals(id)) {
                    name = extract.name();
                    break;
                }
            }
            sb.append(name);
        }
        return sb.append(']').toString();
    }

    private void renderExtracts(GuiGraphics gg, double mouseX, double mouseY,
                                S2CMapConfigPacket.Entry entry, int x, int y) {
        gg.drawString(font, text("gui.dn.mapcfg.extracts", "撤离点").getString(), x, y,
                DnTokens.GLASS_TEXT_SECONDARY, false);
        int addW = 100;
        boolean addHover = DnConfigChrome.inRect(mouseX, mouseY, x + COL_W - addW, y - 3, addW, BTN_H);
        DnConfigChrome.glassButton(gg, font, x + COL_W - addW, y - 3, addW, BTN_H,
                text("gui.dn.mapcfg.add_extract", "+ 新建撤离点"), addHover, true);

        List<S2CMapConfigPacket.ExtractInfo> extracts = entry.extractList();
        int startY = y + 20;
        int slot = 0;
        for (int i = 0; i < VISIBLE_POINTS; i++) {
            int index = extractScroll + i;
            if (index >= extracts.size()) {
                break;
            }
            S2CMapConfigPacket.ExtractInfo extract = extracts.get(index);
            int rowY = startY + slot * (ROW_H + 2);
            boolean selected = index == selectedExtract;
            boolean hover = DnConfigChrome.inRect(mouseX, mouseY, x, rowY, COL_W, ROW_H);
            gg.fill(x, rowY, x + COL_W, rowY + ROW_H,
                    selected ? DnTokens.GLASS_CARD_SELECTED : hover ? DnTokens.GLASS_CARD_HOVER : DnTokens.GLASS_CARD);
            String shape = "cylinder".equals(extract.shape())
                    ? text("gui.dn.mapcfg.cylinder", "圆柱").getString()
                    : text("gui.dn.mapcfg.box", "箱式").getString();
            String label = (index + 1) + ". " + extract.name() + " [" + shape + "]";
            gg.drawString(font, DnConfigChrome.ellipsize(font, label, COL_W - 158), x + 4, rowY + 5,
                    DnTokens.GLASS_TEXT, false);
            int tw = 34;
            int tpX = x + COL_W - 150;
            int delX = x + COL_W - 113;
            int shapeX = x + COL_W - 76;
            DnConfigChrome.glassButton(gg, font, tpX, rowY, tw, ROW_H,
                    text("gui.dn.mapcfg.tp", "传送"),
                    DnConfigChrome.inRect(mouseX, mouseY, tpX, rowY, tw, ROW_H), true);
            DnConfigChrome.glassButton(gg, font, delX, rowY, tw, ROW_H,
                    text("gui.dn.mapcfg.del", "删除"),
                    DnConfigChrome.inRect(mouseX, mouseY, delX, rowY, tw, ROW_H), true);
            DnConfigChrome.glassButton(gg, font, shapeX, rowY, 70, ROW_H,
                    text("box".equals(extract.shape()) ? "gui.dn.mapcfg.box" : "gui.dn.mapcfg.cylinder",
                            "box".equals(extract.shape()) ? "箱式" : "圆柱"),
                    DnConfigChrome.inRect(mouseX, mouseY, shapeX, rowY, 70, ROW_H), true);
            slot++;
            if (selected) {
                renderExtractParams(gg, mouseX, mouseY, extract, x, startY + slot * (ROW_H + 2));
                slot += 2;
            }
        }
        if (extracts.isEmpty()) {
            gg.drawString(font, text("gui.dn.mapcfg.no_extracts", "没有撤离点").getString(),
                    x + 4, startY + 4, DnTokens.GLASS_TEXT_FAINT, false);
        }
        if (extracts.size() > VISIBLE_POINTS) {
            gg.drawString(font, text("gui.dn.mapcfg.scroll", "滚轮滚动").getString(),
                    x + COL_W - 56, y + 6, DnTokens.GLASS_TEXT_FAINT, false);
        }
    }

    /** 参数行直接挂在当前选中的撤离点下面（用户 m01058）。 */
    private void renderExtractParams(GuiGraphics gg, double mouseX, double mouseY,
                                     S2CMapConfigPacket.ExtractInfo extract, int x, int y) {
        boolean box = !"cylinder".equals(extract.shape());
        // 34 期：详细配置入口（名称 / 启用 / 需求 / 结算 / 时间 / 次数 / 概率 / 坐标）
        DnConfigChrome.glassButton(gg, font, x, y + ROW_H + 2, 64, 15,
                text("gui.dn.mapcfg.extract_detail", "详细配置"),
                DnConfigChrome.inRect(mouseX, mouseY, x, y + ROW_H + 2, 64, 15), true);
        if (box) {
            int bw = 60;
            DnConfigChrome.glassButton(gg, font, x, y, bw, ROW_H,
                    text("gui.dn.mapcfg.extract_corner_a", "设置 A 点"),
                    DnConfigChrome.inRect(mouseX, mouseY, x, y, bw, ROW_H), true);
            DnConfigChrome.glassButton(gg, font, x + bw + 6, y, bw, ROW_H,
                    text("gui.dn.mapcfg.extract_corner_b", "设置 B 点"),
                    DnConfigChrome.inRect(mouseX, mouseY, x + bw + 6, y, bw, ROW_H), true);
            // 「改 A / 改 B」：直接输入坐标，不必站到那儿记录（m13190 第 2 条）。
            int ew = 44;
            int eax = x + 2 * (bw + 6);
            int ebx = eax + ew + 6;
            DnConfigChrome.glassButton(gg, font, eax, y, ew, ROW_H,
                    text("gui.dn.mapcfg.edit_a", "改 A"),
                    DnConfigChrome.inRect(mouseX, mouseY, eax, y, ew, ROW_H), true);
            DnConfigChrome.glassButton(gg, font, ebx, y, ew, ROW_H,
                    text("gui.dn.mapcfg.edit_b", "改 B"),
                    DnConfigChrome.inRect(mouseX, mouseY, ebx, y, ew, ROW_H), true);
            String coords = text("gui.dn.mapcfg.extract_ab_coords", "A: %s, %s, %s   B: %s, %s, %s",
                    fmt(extract.minX()), fmt(extract.minY()), fmt(extract.minZ()),
                    fmt(extract.maxX()), fmt(extract.maxY()), fmt(extract.maxZ())).getString();
            gg.drawString(font, DnConfigChrome.ellipsize(font, coords, COL_W - 70),
                    x + 68, y + ROW_H + 6, DnTokens.GLASS_TEXT_FAINT, false);
            radiusBox.setVisible(false);
            return;
        }
        int bw = 60;
        DnConfigChrome.glassButton(gg, font, x, y, bw, ROW_H,
                text("gui.dn.mapcfg.extract_center", "设置中心"),
                DnConfigChrome.inRect(mouseX, mouseY, x, y, bw, ROW_H), true);
        int cw = 52;
        int editCx = x + bw + 6;
        DnConfigChrome.glassButton(gg, font, editCx, y, cw, ROW_H,
                text("gui.dn.mapcfg.edit_center", "改中心"),
                DnConfigChrome.inRect(mouseX, mouseY, editCx, y, cw, ROW_H), true);
        int labelX = editCx + cw + 8;
        gg.drawString(font, text("gui.dn.mapcfg.radius", "半径").getString(),
                labelX, y + 5, DnTokens.GLASS_TEXT_SECONDARY, false);
        radiusBox.setX(labelX + 30);
        radiusBox.setY(y);
        radiusBox.setVisible(true);
        if (!radiusBox.isFocused()) {
            radiusBox.setValue(fmt(extract.radius()));
        }
        int rx = radiusBox.getX(), ry = radiusBox.getY();
        gg.fill(rx - 2, ry - 2, rx + radiusBox.getWidth() + 2, ry + radiusBox.getHeight() + 2,
                DnTokens.GLASS_BUTTON);
        gg.renderOutline(rx - 2, ry - 2, radiusBox.getWidth() + 4, radiusBox.getHeight() + 4,
                DnTokens.GLASS_EDGE);
        radiusBox.render(gg, (int) mouseX, (int) mouseY, 0);
        int applyX = radiusBox.getX() + radiusBox.getWidth() + 6;
        DnConfigChrome.glassButton(gg, font, applyX, y, 42, ROW_H,
                text("gui.dn.mapcfg.apply", "应用"),
                DnConfigChrome.inRect(mouseX, mouseY, applyX, y, 42, ROW_H), true);
        String center = text("gui.dn.mapcfg.extract_center_coords", "中心: %s, %s, %s   半径: %s",
                fmt(extract.centerX()), fmt(extract.centerY()), fmt(extract.centerZ()),
                fmt(extract.radius())).getString();
        gg.drawString(font, DnConfigChrome.ellipsize(font, center, COL_W - 70),
                x + 68, y + ROW_H + 6, DnTokens.GLASS_TEXT_FAINT, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double lx = (mouseX - originX) / uiScale;
        double ly = (mouseY - originY) / uiScale;
        if (coordEditorOpen()) {
            if (clickCoordEditor(lx, ly, button)) {
                return true;
            }
            // 浮层是模态的：点空白处不做别的事，免得误触到下面的列表。
            return true;
        }
        if (radiusBox != null) {
            radiusBox.setFocused(false);
        }
        if (button != 0) {
            return super.mouseClicked(lx, ly, button);
        }
        if (detailId.isEmpty()) {
            int newW = 90;
            int newX = panelX + PANEL_W - newW - 10;
            if (DnConfigChrome.inRect(lx, ly, newX, panelY + 7, newW, BTN_H)) {
                minecraft.setScreen(new MapCreateScreen(this));
                return true;
            }
            List<S2CMapConfigPacket.Entry> list = entries();
            int listY = panelY + 36;
            for (int i = 0; i < VISIBLE_CARDS; i++) {
                int index = homeScroll + i;
                if (index >= list.size()) {
                    break;
                }
                if (DnConfigChrome.inRect(lx, ly, panelX + 10, listY + i * (CARD_H + 4),
                        PANEL_W - 20, CARD_H)) {
                    detailId = list.get(index).id();
                    selectedExtract = -1;
                    spawnScroll = 0;
                    extractScroll = 0;
                    return true;
                }
            }
            return super.mouseClicked(lx, ly, button);
        }

        S2CMapConfigPacket.Entry entry = detailEntry();
        if (entry == null) {
            detailId = "";
            return true;
        }
        int backW = 50;
        if (DnConfigChrome.inRect(lx, ly, panelX + PANEL_W - 10 - backW, panelY + 7, backW, BTN_H)) {
            detailId = "";
            currentExtract(null);
            return true;
        }
        int bx = panelX + 12;
        int by = panelY + 30;
        int bw = 92;
        if (DnConfigChrome.inRect(lx, ly, bx, by, bw, BTN_H)) {
            send("corner_a");
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, bx + bw + 6, by, bw, BTN_H)) {
            send("corner_b");
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, bx + 2 * (bw + 6), by, bw, BTN_H)) {
            send("set_enabled");
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, bx + 3 * (bw + 6), by, bw, BTN_H) && !entry.running()) {
            send("delete");
            detailId = "";
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, bx + 4 * (bw + 6), by, bw + 30, BTN_H)) {
            RaidDetailConfigScreen.open(entry.id());
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, bx + 5 * (bw + 6) + 36, by, 96, BTN_H)) {
            minecraft.setScreen(new RaidMapEditorScreen(this, entry.id()));
            return true;
        }

        // 边界行右侧的「改 A / 改 B」（与 renderDetail 共用 EDIT_* 常量，别各写一份）。
        int editW = 46;
        int editAX = panelX + PANEL_W - 12 - 2 * editW - 6;
        int editBX = panelX + PANEL_W - 12 - editW;
        if (DnConfigChrome.inRect(lx, ly, editAX, panelY + EDIT_BOUNDS_DY, editW, EDIT_H)) {
            openCoordEditor("bounds_a_set", -1, "",
                    text("gui.dn.mapcfg.bounds_a", "边界 A").getString(),
                    entry.minX(), entry.minY(), entry.minZ());
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, editBX, panelY + EDIT_BOUNDS_DY, editW, EDIT_H)) {
            openCoordEditor("bounds_b_set", -1, "",
                    text("gui.dn.mapcfg.bounds_b", "边界 B").getString(),
                    entry.maxX(), entry.maxY(), entry.maxZ());
            return true;
        }

        int ty = panelY + 64;
        if (DnConfigChrome.inRect(lx, ly, bx + 92, ty, 18, 16)) {
            send("team_max_teams", -1, "", "", entry.teamMaxTeams() - 1);
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, bx + 112, ty, 18, 16)) {
            send("team_max_teams", -1, "", "", entry.teamMaxTeams() + 1);
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, bx + 318, ty, 18, 16)) {
            send("team_max_size", -1, "", "", entry.teamMaxSize() - 1);
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, bx + 338, ty, 18, 16)) {
            send("team_max_size", -1, "", "", entry.teamMaxSize() + 1);
            return true;
        }

        int colY = panelY + 84;
        if (clickSpawns(lx, ly, button, entry, panelX + 12, colY)) {
            return true;
        }
        if (clickExtracts(lx, ly, button, entry, panelX + 12 + COL_W + COL_GAP, colY)) {
            return true;
        }
        return super.mouseClicked(lx, ly, button);
    }

    /** 坐标浮层的点击；返回 true 表示已消费。 */
    private boolean clickCoordEditor(double lx, double ly, int button) {
        int cx = panelX + (PANEL_W - COORD_W) / 2;
        int cy = panelY + (PANEL_H - COORD_H) / 2;
        for (EditBox box : new EditBox[]{coordXBox, coordYBox, coordZBox}) {
            if (box.mouseClicked(lx, ly, button)) {
                coordXBox.setFocused(box == coordXBox);
                coordYBox.setFocused(box == coordYBox);
                coordZBox.setFocused(box == coordZBox);
                return true;
            }
        }
        int btnW = 60;
        int btnY = cy + COORD_H - BTN_H - 8;
        if (DnConfigChrome.inRect(lx, ly, cx + COORD_W - 2 * btnW - 14, btnY, btnW, BTN_H)) {
            submitCoordEditor();
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, cx + COORD_W - btnW - 8, btnY, btnW, BTN_H)) {
            closeCoordEditor();
            return true;
        }
        return DnConfigChrome.inRect(lx, ly, cx, cy, COORD_W, COORD_H);
    }

    private boolean clickSpawns(double mouseX, double mouseY, int button,
                                S2CMapConfigPacket.Entry entry, int x, int y) {
        int addW = 100;
        if (DnConfigChrome.inRect(mouseX, mouseY, x + COL_W - addW, y - 3, addW, BTN_H)) {
            send("add_spawn");
            return true;
        }
        List<S2CMapConfigPacket.SpawnInfo> spawns = entry.spawnList();
        int startY = y + 20;
        for (int i = 0; i < VISIBLE_POINTS; i++) {
            int index = spawnScroll + i;
            if (index >= spawns.size()) {
                break;
            }
            int rowY = startY + i * (ROW_H + 2);
            int whiteX = x + COL_W - 150;
            if (DnConfigChrome.inRect(mouseX, mouseY, whiteX, rowY, 32, ROW_H)) {
                send("spawn_extract_open", index, "", "", 0.0D);
                return true;
            }
            int editX = x + COL_W - 114;
            if (DnConfigChrome.inRect(mouseX, mouseY, editX, rowY, 42, ROW_H)) {
                S2CMapConfigPacket.SpawnInfo spawn = spawns.get(index);
                openCoordEditor("spawn_set", index, "",
                        text("gui.dn.mapcfg.spawn_index", "出生点 %s", String.valueOf(index + 1)).getString(),
                        spawn.x(), spawn.y(), spawn.z());
                return true;
            }
            int tpX = x + COL_W - 68;
            if (DnConfigChrome.inRect(mouseX, mouseY, tpX, rowY, 30, ROW_H)) {
                send("tp_spawn", index, "", "", 0.0D);
                return true;
            }
            int delX = x + COL_W - 34;
            if (DnConfigChrome.inRect(mouseX, mouseY, delX, rowY, 30, ROW_H)) {
                send("del_spawn", index, "", "", 0.0D);
                return true;
            }
        }
        return false;
    }

    private boolean clickExtracts(double mouseX, double mouseY, int button,
                                  S2CMapConfigPacket.Entry entry, int x, int y) {
        int addW = 100;
        if (DnConfigChrome.inRect(mouseX, mouseY, x + COL_W - addW, y - 3, addW, BTN_H)) {
            pendingCreateExtract = true;
            send("add_extract");
            return true;
        }
        List<S2CMapConfigPacket.ExtractInfo> extracts = entry.extractList();
        int startY = y + 20;
        int slot = 0;
        for (int i = 0; i < VISIBLE_POINTS; i++) {
            int index = extractScroll + i;
            if (index >= extracts.size()) {
                break;
            }
            S2CMapConfigPacket.ExtractInfo extract = extracts.get(index);
            int rowY = startY + slot * (ROW_H + 2);
            int tw = 34;
            int tpX = x + COL_W - 150;
            int delX = x + COL_W - 113;
            int shapeX = x + COL_W - 76;
            if (DnConfigChrome.inRect(mouseX, mouseY, tpX, rowY, tw, ROW_H)) {
                send("tp_extract", -1, extract.id(), "", 0.0D);
                return true;
            }
            if (DnConfigChrome.inRect(mouseX, mouseY, delX, rowY, tw, ROW_H)) {
                send("del_extract", -1, extract.id(), "", 0.0D);
                selectedExtract = Math.min(selectedExtract, extracts.size() - 2);
                return true;
            }
            if (DnConfigChrome.inRect(mouseX, mouseY, shapeX, rowY, 70, ROW_H)) {
                String next = "box".equals(extract.shape()) ? "cylinder" : "box";
                send("extract_shape", -1, extract.id(), next, 0.0D);
                return true;
            }
            if (DnConfigChrome.inRect(mouseX, mouseY, x, rowY, COL_W, ROW_H)) {
                selectedExtract = index;
                radiusBox.setFocused(false);
                return true;
            }
            slot++;
            if (index == selectedExtract) {
                int py = startY + slot * (ROW_H + 2);
                if (DnConfigChrome.inRect(mouseX, mouseY, x, py + ROW_H + 2, 64, 15)) {
                    send("extract_detail_open", -1, extract.id(), "", 0.0D);
                    return true;
                }
                boolean box = !"cylinder".equals(extract.shape());
                if (box) {
                    int bw = 60;
                    if (DnConfigChrome.inRect(mouseX, mouseY, x, py, bw, ROW_H)) {
                        send("extract_corner_a", -1, extract.id(), "", 0.0D);
                        return true;
                    }
                    if (DnConfigChrome.inRect(mouseX, mouseY, x + bw + 6, py, bw, ROW_H)) {
                        send("extract_corner_b", -1, extract.id(), "", 0.0D);
                        return true;
                    }
                    int ew = 44;
                    int eax = x + 2 * (bw + 6);
                    int ebx = eax + ew + 6;
                    if (DnConfigChrome.inRect(mouseX, mouseY, eax, py, ew, ROW_H)) {
                        openCoordEditor("extract_box_set", -1, extract.id(),
                                text("gui.dn.mapcfg.extract_name_a", "%s 的 A 点", extract.name()).getString(),
                                extract.minX(), extract.minY(), extract.minZ());
                        return true;
                    }
                    if (DnConfigChrome.inRect(mouseX, mouseY, ebx, py, ew, ROW_H)) {
                        openCoordEditor("extract_box_set", -1, extract.id(),
                                text("gui.dn.mapcfg.extract_name_b", "%s 的 B 点", extract.name()).getString(),
                                extract.maxX(), extract.maxY(), extract.maxZ());
                        return true;
                    }
                } else {
                    int bw = 60;
                    if (DnConfigChrome.inRect(mouseX, mouseY, x, py, bw, ROW_H)) {
                        send("extract_center", -1, extract.id(), "", 0.0D);
                        return true;
                    }
                    int cw = 52;
                    int editCx = x + bw + 6;
                    if (DnConfigChrome.inRect(mouseX, mouseY, editCx, py, cw, ROW_H)) {
                        openCoordEditor("extract_center_set", -1, extract.id(),
                                text("gui.dn.mapcfg.extract_name_center", "%s 的中心", extract.name()).getString(),
                                extract.centerX(), extract.centerY(), extract.centerZ());
                        return true;
                    }
                    if (radiusBox.mouseClicked(mouseX, mouseY, button)) {
                        radiusBox.setFocused(true);
                        return true;
                    }
                    int applyX = radiusBox.getX() + radiusBox.getWidth() + 6;
                    if (DnConfigChrome.inRect(mouseX, mouseY, applyX, py, 42, ROW_H)) {
                        double value;
                        try {
                            value = Double.parseDouble(radiusBox.getValue().trim());
                        } catch (NumberFormatException e) {
                            value = extract.radius();
                        }
                        send("extract_radius", -1, extract.id(), "", value);
                        return true;
                    }
                }
                slot += 2;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        double lx = (mouseX - originX) / uiScale;
        double ly = (mouseY - originY) / uiScale;
        if (detailId.isEmpty()) {
            List<S2CMapConfigPacket.Entry> list = entries();
            int max = Math.max(0, list.size() - VISIBLE_CARDS);
            homeScroll = Math.max(0, Math.min(max, homeScroll - (int) Math.signum(delta)));
            return true;
        }
        S2CMapConfigPacket.Entry entry = detailEntry();
        if (entry == null) {
            return true;
        }
        int leftX = panelX + 12;
        int rightX = panelX + 12 + COL_W + COL_GAP;
        int colY = panelY + 84;
        if (ly >= colY && ly <= panelY + 300) {
            if (lx >= leftX && lx <= leftX + COL_W) {
                int max = Math.max(0, entry.spawnList().size() - VISIBLE_POINTS);
                spawnScroll = Math.max(0, Math.min(max, spawnScroll - (int) Math.signum(delta)));
                return true;
            }
            if (lx >= rightX && lx <= rightX + COL_W) {
                int max = Math.max(0, entry.extractList().size() - VISIBLE_POINTS);
                extractScroll = Math.max(0, Math.min(max, extractScroll - (int) Math.signum(delta)));
                return true;
            }
        }
        return super.mouseScrolled(lx, ly, delta);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (coordEditorOpen()) {
            for (EditBox box : new EditBox[]{coordXBox, coordYBox, coordZBox}) {
                if (box.isFocused() && box.charTyped(codePoint, modifiers)) {
                    return true;
                }
            }
            return true;
        }
        if (radiusBox != null && radiusBox.isFocused() && radiusBox.charTyped(codePoint, modifiers)) {
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (coordEditorOpen()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                closeCoordEditor();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                submitCoordEditor();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_TAB) {
                // Tab 在三个框之间循环，省得每次都要用鼠标点。
                if (coordXBox.isFocused()) {
                    coordXBox.setFocused(false);
                    coordYBox.setFocused(true);
                } else if (coordYBox.isFocused()) {
                    coordYBox.setFocused(false);
                    coordZBox.setFocused(true);
                } else {
                    coordZBox.setFocused(false);
                    coordXBox.setFocused(true);
                }
                return true;
            }
            for (EditBox box : new EditBox[]{coordXBox, coordYBox, coordZBox}) {
                if (box.isFocused() && box.keyPressed(keyCode, scanCode, modifiers)) {
                    return true;
                }
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (!detailId.isEmpty()) {
                detailId = "";
                currentExtract(null);
                radiusBox.setFocused(false);
            } else {
                DnHubScreen.open();
            }
            return true;
        }
        if (radiusBox != null && radiusBox.isFocused()
                && radiusBox.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void currentExtract(S2CMapConfigPacket.ExtractInfo extract) {
        selectedExtract = -1;
        if (radiusBox != null) {
            radiusBox.setValue("");
            radiusBox.setFocused(false);
            radiusBox.setVisible(false);
        }
    }

    private void teamButton(GuiGraphics gg, double mouseX, double mouseY, int x, int y, String label) {
        DnConfigChrome.glassButton(gg, font, x, y, 18, 16, Component.literal(label),
                DnConfigChrome.inRect(mouseX, mouseY, x, y, 18, 16), true);
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
