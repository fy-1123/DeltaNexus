package com.deltanexus.system.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.deltanexus.system.client.loot.ClientLootConfigState;
import com.deltanexus.system.loot.LootCollection;
import com.deltanexus.system.loot.LootEntry;
import com.deltanexus.system.loot.LootNode;
import com.deltanexus.system.loot.LootTable;
import com.deltanexus.system.loot.LootTreeEdit;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket;
import com.deltanexus.system.network.packet.C2SSetLootTableLootListPacket;
import com.deltanexus.system.network.packet.S2CLootTablesPacket;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * 战利品表配置页（B12-B，用户 m14724 第 3 条：移除 ModularUI）。
 *
 * <p><b>它是什么</b>：两页——「表级字段」（容器显示名 / 搜空冷却 / 全服共享）与
 * 「条目树」（PhatLoots 式的递归结构：集合里还能套集合）。配置权威在服务端的
 * {@code loot/tables.json}，本界面读 {@link ClientLootConfigState}，写走
 * {@link C2SSetLootTableFieldsPacket}（表级）与 {@link C2SSetLootTableLootListPacket}（整棵树）。</p>
 *
 * <p><b>★ 为什么条目树整棵一起提交</b>：{@code tables.json} 里的 {@code loot_list} 是一个嵌套 JSON 数组，
 * 服务端没有「按路径改一个节点」的协议——{@link LootTreeEdit} 的 replace / remove / addChild 都是
 * <b>纯函数式的树变换</b>，改完把整棵序列化回去。所以本页的编辑分两步：点一行 → 打开浮层改 →
 * 「确定」只改本地草稿（状态行提示「未提交」）→ 点「提交条目」才发整棵树。
 * 这样做的好处是玩家可以在一次会话里连改好几个节点再一起提交，失败时只丢一次改动。</p>
 *
 * <p><b>★ 空表与「正在读取」必须分开显示</b>：{@code detailLoadedFor} 为空表示还没收到服务端明细，
 * 收到后即使树是空的也显示「这个表还没有条目」。用「树非空」判断加载状态会让空表永远显示
 * 「正在读取…」（B7 的 {@code ClientLootConfigState} javadoc 记过同类坑）。</p>
 */
public class DnLootConfigScreen extends Screen implements DnScreenFeedback {

    // ================================================================ 几何

    private static final int PANEL_W = 400;
    private static final int PANEL_H = 288;
    private static final int PAD = 8;
    private static final int TAB_H = 16;
    private static final int TAB_COUNT = 2;
    private static final int ROW_H = 16;
    private static final int FIELD_H = 16;
    private static final int FIELD_W = 150;
    private static final int BTN_H = 14;
    private static final int STATUS_H = 16;
    private static final int LIST_TOP = 112;
    private static final int LIST_HEIGHT = 116;

    /** 浮层（节点编辑器）。 */
    private static final int DIALOG_W = 300;
    private static final int DIALOG_H = 250;

    private static final int PAGE_FIELDS = 0;
    private static final int PAGE_ENTRIES = 1;

    private static final Component[] TAB_LABELS = {
            Component.translatable("msg.dn.config.loot.tab.fields"),
            Component.translatable("msg.dn.config.loot.tab.entries")
    };

    // ================================================================ 状态

    private int currentPage = PAGE_FIELDS;
    private int panelX;
    private int panelY;
    private String statusText = "";
    private int renderedVersion = -1;

    /** 当前选中的表 id（空 = 还没选）。 */
    private String selectedTable = "";

    /** 表级草稿。 */
    private String draftDisplayName = "";
    private long draftResetSeconds;
    private boolean draftGlobal;

    /** 条目树草稿（{@code null} 表示还没从服务端明细解析出来）。 */
    private List<LootNode> draftRoots;
    private String detailLoadedFor = "";

    /** 当前选中的节点路径（空 = 未选中）。 */
    private List<Integer> selectedPath = List.of();

    private int scroll;
    private boolean draggingBar;
    private int dragStartY;
    private int dragStartScroll;

    private int[] tabXs = new int[0];

    /** 表级输入框。 */
    private EditBox nameBox;
    private EditBox resetBox;

    /** 浮层状态：{@code editingPath == null} 表示浮层关着。 */
    private List<Integer> editingPath;
    private LootEntryDraft draft;

    /** 浮层里的输入框（顺序与 {@link #DIALOG_FIELDS} 一致）。 */
    private final List<EditBox> dialogBoxes = new ArrayList<>();

    public DnLootConfigScreen() {
        super(Component.translatable("msg.dn.config.loot.title"));
    }

    /** 打开本界面（不指定默认选中的表：取清单第一张）。 */
    public static void open() {
        open("");
    }

    /**
     * 打开本界面并默认选中指定表。
     *
     * <p>由战利品绑定器的「潜行右键改这张表」入口调用（{@code ClientConfigCommand.openLootFor}）——
     * 玩家是对着某张表点的，进来还要在下拉里再找一遍就白点了。</p>
     *
     * @param tableId 要默认选中的表 id（空串 = 取清单第一张）
     */
    public static void open(String tableId) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        DnLootConfigScreen screen = new DnLootConfigScreen();
        screen.selectedTable = tableId == null ? "" : tableId.trim();
        minecraft.setScreen(screen);
    }

    // ================================================================ 生命周期

    @Override
    protected void init() {
        super.init();
        this.panelX = (this.width - PANEL_W) / 2;
        this.panelY = (this.height - PANEL_H) / 2;
        if (this.selectedTable.isEmpty()) {
            // 首选表由 ClientConfigCommand 提前写进静态状态；这里只做「没指定就取第一张」。
            List<S2CLootTablesPacket.Row> rows = ClientLootConfigState.rows();
            if (!rows.isEmpty()) {
                this.selectTable(rows.get(0).tableId());
            }
        } else {
            this.applyRow(ClientLootConfigState.find(this.selectedTable));
        }
        this.rebuildFields();
    }

    @Override
    public void tick() {
        super.tick();
        this.syncDetail();
        if (ClientLootConfigState.received() && this.selectedTable.isEmpty()) {
            List<S2CLootTablesPacket.Row> rows = ClientLootConfigState.rows();
            if (!rows.isEmpty()) {
                this.selectTable(rows.get(0).tableId());
            }
        }
    }

    /**
     * 服务端明细到达后解析成草稿树。
     *
     * <p>只在「换了表」或「明细第一次到」时解析，避免把玩家正在改的草稿覆盖掉。</p>
     */
    private void syncDetail() {
        if (this.selectedTable.isEmpty()) {
            return;
        }
        if (this.selectedTable.equals(this.detailLoadedFor)) {
            return;
        }
        if (!ClientLootConfigState.hasDetail(this.selectedTable)) {
            return;
        }
        String json = ClientLootConfigState.detail(this.selectedTable);
        this.draftRoots = LootTreeEdit.parse(json);
        this.detailLoadedFor = this.selectedTable;
        this.selectedPath = List.of();
        this.scroll = 0;
    }

    private void selectTable(String tableId) {
        if (tableId == null || tableId.isEmpty() || tableId.equals(this.selectedTable)) {
            return;
        }
        this.selectedTable = tableId;
        this.applyRow(ClientLootConfigState.find(tableId));
        this.draftRoots = null;
        this.detailLoadedFor = "";
        this.selectedPath = List.of();
        this.scroll = 0;
        this.rebuildFields();
    }

    private void applyRow(S2CLootTablesPacket.Row row) {
        if (row == null) {
            this.draftDisplayName = "";
            this.draftResetSeconds = 0L;
            this.draftGlobal = false;
            return;
        }
        this.draftDisplayName = row.displayName();
        this.draftResetSeconds = row.resetSeconds();
        this.draftGlobal = row.global();
    }

    private void rebuildFields() {
        this.clearWidgets();
        this.nameBox = null;
        this.resetBox = null;
        if (this.currentPage != PAGE_FIELDS) {
            return;
        }
        this.nameBox = this.makeBox(this.panelX + PAD + 100, this.panelY + 50, FIELD_W,
                this.draftDisplayName, 64, null);
        this.resetBox = this.makeBox(this.panelX + PAD + 100, this.panelY + 74, 90,
                Long.toString(this.draftResetSeconds), 10, "\\d{0,6}");
    }

    private EditBox makeBox(int x, int y, int w, String value, int maxLength, String regex) {
        EditBox box = new EditBox(this.font, x + 2, y + 2, w - 4, FIELD_H - 4,
                Component.literal(value));
        box.setMaxLength(maxLength);
        if (regex != null) {
            box.setFilter(s -> s.matches(regex));
        }
        box.setValue(value == null ? "" : value);
        box.setBordered(false);
        box.setTextColor(DnTokens.TEXT_PRIMARY);
        this.addRenderableWidget(box);
        return box;
    }

    // ================================================================ 数据

    private int rowCount() {
        if (this.currentPage != PAGE_ENTRIES || this.draftRoots == null) {
            return 0;
        }
        return LootTreeEdit.flatten(this.draftRoots).size();
    }

    private int maxScroll() {
        return Math.max(0, this.rowCount() * ROW_H - LIST_HEIGHT);
    }

    // ================================================================ 渲染

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        gg.fill(0, 0, this.width, this.height, DnTokens.SCRIM);
        DnConfigChrome.panel(gg, this.panelX, this.panelY, PANEL_W, PANEL_H);

        int y = DnConfigChrome.title(gg, this.font, this.panelX + PAD, this.panelY + 6,
                PANEL_W - PAD * 2, Component.translatable("msg.dn.config.loot.title"));
        DnConfigChrome.hint(gg, this.font, this.panelX + PAD, y, PANEL_W - PAD * 2,
                Component.translatable("msg.dn.config.loot.hint"));

        this.renderTableRow(gg, mouseX, mouseY);
        this.tabXs = DnConfigChrome.tabs(gg, this.font, this.panelX + PAD, this.panelY + 70,
                PANEL_W - PAD * 2, TAB_H, TAB_LABELS, this.currentPage, mouseX, mouseY);

        if (this.currentPage == PAGE_FIELDS) {
            this.renderFieldsPage(gg, mouseX, mouseY);
        } else {
            this.renderEntriesPage(gg, mouseX, mouseY);
        }

        if (!this.statusText.isEmpty()) {
            gg.drawString(this.font,
                    DnConfigChrome.ellipsize(this.font, this.statusText, PANEL_W - PAD * 2),
                    this.panelX + PAD, this.panelY + PANEL_H - STATUS_H + 2, DnTokens.TEXT_MUTED, false);
        }
        super.render(gg, mouseX, mouseY, partialTick);
        if (this.editingPath != null) {
            this.renderDialog(gg, mouseX, mouseY);
        }
    }

    private void renderTableRow(GuiGraphics gg, int mouseX, int mouseY) {
        int x = this.panelX + PAD;
        gg.drawString(this.font, Component.translatable("msg.dn.config.loot.table"),
                x, this.panelY + 54, DnTokens.TEXT_MUTED, false);
        String label = this.selectedTable.isEmpty()
                ? Component.translatable("msg.dn.config.loot.no_table").getString()
                : this.selectedTable;
        int pickX = x + 100;
        int pickW = FIELD_W;
        DnConfigChrome.button(gg, this.font, pickX, this.panelY + 50, pickW, FIELD_H,
                Component.literal(label),
                DnConfigChrome.inRect(mouseX, mouseY, pickX, this.panelY + 50, pickW, FIELD_H),
                ClientLootConfigState.rows().size() > 1);
        int refreshX = pickX + pickW + 4;
        DnConfigChrome.button(gg, this.font, refreshX, this.panelY + 50, 56, FIELD_H,
                Component.translatable("msg.dn.config.loot.refresh"),
                DnConfigChrome.inRect(mouseX, mouseY, refreshX, this.panelY + 50, 56, FIELD_H), true);
    }

    private void renderFieldsPage(GuiGraphics gg, int mouseX, int mouseY) {
        int x = this.panelX + PAD;
        int top = this.panelY + LIST_TOP;
        gg.drawString(this.font, Component.translatable("msg.dn.config.loot.display_name"),
                x, top + 2, DnTokens.TEXT_MUTED, false);
        this.drawFieldBack(gg, x + 100, top, FIELD_W);

        gg.drawString(this.font, Component.translatable("msg.dn.config.loot.reset_seconds"),
                x, top + 26, DnTokens.TEXT_MUTED, false);
        this.drawFieldBack(gg, x + 100, top + 24, 90);
        DnConfigChrome.hint(gg, this.font, x + 194, top + 26, PANEL_W - PAD * 2 - 194,
                Component.translatable("msg.dn.config.loot.reset_seconds.hint"));

        // 全服共享开关
        int toggleY = top + 50;
        boolean toggleHover = DnConfigChrome.inRect(mouseX, mouseY, x, toggleY, 120, FIELD_H);
        DnConfigChrome.toggle(gg, x, toggleY + 2, 12, this.draftGlobal, toggleHover);
        gg.drawString(this.font, Component.translatable("msg.dn.config.loot.global"),
                x + 18, toggleY + 3, DnTokens.TEXT_PRIMARY, false);

        int btnY = this.panelY + PANEL_H - STATUS_H - BTN_H - PAD;
        DnConfigChrome.button(gg, this.font, x, btnY, 72, BTN_H,
                Component.translatable("msg.dn.config.loot.save"),
                DnConfigChrome.inRect(mouseX, mouseY, x, btnY, 72, BTN_H),
                !this.selectedTable.isEmpty());
    }

    private void renderEntriesPage(GuiGraphics gg, int mouseX, int mouseY) {
        int x = this.panelX + PAD;
        // ---- 工具栏：新增集合 / 新增条目 / 删除选中 / 提交条目
        int btnY = this.panelY + LIST_TOP - 20;
        String[] keys = {"msg.dn.config.loot.add_collection", "msg.dn.config.loot.add_entry",
                "msg.dn.config.loot.remove_selected", "msg.dn.config.loot.save_entries"};
        int[] widths = {72, 64, 64, 72};
        int bx = x;
        for (int i = 0; i < keys.length; i++) {
            boolean danger = i == 2;
            if (danger) {
                DnConfigChrome.dangerButton(gg, this.font, bx, btnY, widths[i], BTN_H,
                        Component.translatable(keys[i]),
                        DnConfigChrome.inRect(mouseX, mouseY, bx, btnY, widths[i], BTN_H));
            } else {
                DnConfigChrome.button(gg, this.font, bx, btnY, widths[i], BTN_H,
                        Component.translatable(keys[i]),
                        DnConfigChrome.inRect(mouseX, mouseY, bx, btnY, widths[i], BTN_H), true);
            }
            bx += widths[i] + 3;
        }

        int top = this.panelY + LIST_TOP;
        int bottom = top + LIST_HEIGHT;
        if (this.draftRoots == null) {
            Component loading = Component.translatable("msg.dn.config.loot.entries.loading");
            gg.drawString(this.font, loading, x, top + 4, DnTokens.TEXT_FAINT, false);
            return;
        }
        List<LootTreeEdit.FlatNode> flat = LootTreeEdit.flatten(this.draftRoots);
        if (flat.isEmpty()) {
            gg.drawString(this.font, Component.translatable("msg.dn.config.loot.entries.empty"),
                    x, top + 4, DnTokens.TEXT_FAINT, false);
            return;
        }
        gg.enableScissor(this.panelX + 1, top, this.panelX + PANEL_W - 1, bottom);
        try {
            for (int i = 0; i < flat.size(); i++) {
                int ry = top + i * ROW_H - this.scroll;
                if (ry + ROW_H < top || ry > bottom) {
                    continue;
                }
                this.renderEntryRow(gg, flat.get(i), x, ry, mouseX, mouseY);
            }
        } finally {
            gg.disableScissor();
        }
        DnConfigChrome.scrollbar(gg, this.panelX + PANEL_W - 6, top, LIST_HEIGHT,
                flat.size() * ROW_H, this.scroll, this.draggingBar);
    }

    private void renderEntryRow(GuiGraphics gg, LootTreeEdit.FlatNode flat, int x, int ry,
                                int mouseX, int mouseY) {
        int w = PANEL_W - PAD * 2 - 8;
        int indent = flat.depth() * 8;
        boolean selected = flat.path().equals(this.selectedPath);
        boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, x, ry, w, ROW_H - 1)
                && this.inList(mouseY);
        if (selected) {
            gg.fill(x, ry, x + w, ry + ROW_H - 1, DnTokens.ACCENT_DIM);
        } else if (hovered) {
            gg.fill(x, ry, x + w, ry + ROW_H - 1, DnTokens.BG_RAISED);
        }
        if (flat.depth() > 0) {
            gg.fill(x + indent - 4, ry + 2, x + indent - 3, ry + ROW_H - 3, DnTokens.BORDER_FAINT);
        }
        String text = summaryOf(flat.node());
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, text, w - indent - 8),
                x + indent + 2, ry + (ROW_H - 1 - this.font.lineHeight) / 2 + 1,
                selected ? DnTokens.ACCENT_BRIGHT : DnTokens.TEXT_PRIMARY, false);
    }

    private void renderDialog(GuiGraphics gg, int mouseX, int mouseY) {
        int x = this.panelX + (PANEL_W - DIALOG_W) / 2;
        int y = this.panelY + (PANEL_H - DIALOG_H) / 2;
        // 先压暗整块面板，浮层才有「在前面」的观感。
        gg.fill(this.panelX, this.panelY, this.panelX + PANEL_W, this.panelY + PANEL_H,
                DnTokens.withAlpha(DnTokens.BG_BASE, 0xB0));
        DnConfigChrome.panel(gg, x, y, DIALOG_W, DIALOG_H);
        DnConfigChrome.title(gg, this.font, x + PAD, y + 6, DIALOG_W - PAD * 2,
                Component.translatable("msg.dn.config.loot.edit.title"));

        String[] labels = dialogLabels();
        for (int i = 0; i < labels.length; i++) {
            int ly = dialogRowY(y, i);
            gg.drawString(this.font, Component.translatable(labels[i]),
                    x + PAD, ly + 4, DnTokens.TEXT_MUTED, false);
            this.drawFieldBack(gg, x + PAD + 90, ly, DIALOG_W - PAD * 2 - 90);
        }
        // 概率单独一行（小数）
        int probY = dialogRowY(y, labels.length);
        gg.drawString(this.font, Component.translatable("msg.dn.config.loot.edit.probability"),
                x + PAD, probY + 4, DnTokens.TEXT_MUTED, false);
        this.drawFieldBack(gg, x + PAD + 90, probY, 80);

        int btnY = y + DIALOG_H - BTN_H - PAD;
        DnConfigChrome.button(gg, this.font, x + PAD, btnY, 72, BTN_H,
                Component.translatable("msg.dn.config.loot.edit.confirm"),
                DnConfigChrome.inRect(mouseX, mouseY, x + PAD, btnY, 72, BTN_H), true);
        DnConfigChrome.button(gg, this.font, x + PAD + 78, btnY, 72, BTN_H,
                Component.translatable("msg.dn.config.loot.edit.cancel"),
                DnConfigChrome.inRect(mouseX, mouseY, x + PAD + 78, btnY, 72, BTN_H), true);
    }

    private int dialogRowY(int y, int index) {
        return y + 28 + index * 20;
    }

    private void drawFieldBack(GuiGraphics gg, int x, int y, int w) {
        gg.fill(x, y, x + w, y + FIELD_H, DnTokens.BG_RAISED);
        gg.renderOutline(x, y, w, FIELD_H, DnTokens.BORDER_FAINT);
    }

    private boolean inList(double mouseY) {
        int top = this.panelY + LIST_TOP;
        return mouseY >= top && mouseY < top + LIST_HEIGHT;
    }

    // ================================================================ 输入

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (this.editingPath != null) {
            return this.clickDialog(mouseX, mouseY);
        }
        int x = this.panelX + PAD;
        // ---- 表选择（点一下循环到下一张）
        int pickX = x + 100;
        if (DnConfigChrome.inRect(mouseX, mouseY, pickX, this.panelY + 50, FIELD_W, FIELD_H)) {
            this.cycleTable();
            return true;
        }
        int refreshX = pickX + FIELD_W + 4;
        if (DnConfigChrome.inRect(mouseX, mouseY, refreshX, this.panelY + 50, 56, FIELD_H)) {
            this.statusText = Component.translatable("msg.dn.config.loot.refreshing").getString();
            return true;
        }
        // ---- 标签页
        int each = DnConfigChrome.tabWidth(PANEL_W - PAD * 2, TAB_COUNT);
        int hit = DnConfigChrome.tabHit(this.tabXs, each, this.panelY + 70, TAB_H, mouseX, mouseY);
        if (hit >= 0 && hit != this.currentPage) {
            this.currentPage = hit;
            this.scroll = 0;
            this.statusText = "";
            this.rebuildFields();
            return true;
        }
        return this.currentPage == PAGE_FIELDS
                ? this.clickFieldsPage(mouseX, mouseY)
                : this.clickEntriesPage(mouseX, mouseY);
    }

    private void cycleTable() {
        List<S2CLootTablesPacket.Row> rows = ClientLootConfigState.rows();
        if (rows.size() < 2) {
            return;
        }
        int index = 0;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).tableId().equals(this.selectedTable)) {
                index = i;
                break;
            }
        }
        this.selectTable(rows.get((index + 1) % rows.size()).tableId());
    }

    private boolean clickFieldsPage(double mouseX, double mouseY) {
        int x = this.panelX + PAD;
        int top = this.panelY + LIST_TOP;
        if (DnConfigChrome.inRect(mouseX, mouseY, x, top + 50, 120, FIELD_H)) {
            this.draftGlobal = !this.draftGlobal;
            return true;
        }
        int btnY = this.panelY + PANEL_H - STATUS_H - BTN_H - PAD;
        if (DnConfigChrome.inRect(mouseX, mouseY, x, btnY, 72, BTN_H)) {
            this.saveFields();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, 0);
    }

    private boolean clickEntriesPage(double mouseX, double mouseY) {
        int x = this.panelX + PAD;
        int btnY = this.panelY + LIST_TOP - 20;
        int[] widths = {72, 64, 64, 72};
        int bx = x;
        for (int i = 0; i < widths.length; i++) {
            if (DnConfigChrome.inRect(mouseX, mouseY, bx, btnY, widths[i], BTN_H)) {
                switch (i) {
                    case 0 -> this.addNode(true);
                    case 1 -> this.addNode(false);
                    case 2 -> this.removeSelected();
                    default -> this.saveEntries();
                }
                return true;
            }
            bx += widths[i] + 3;
        }
        // ---- 滚动条
        int barX = this.panelX + PANEL_W - 8;
        if (this.maxScroll() > 0
                && DnConfigChrome.inRect(mouseX, mouseY, barX, this.panelY + LIST_TOP, 8, LIST_HEIGHT)) {
            this.draggingBar = true;
            this.dragStartY = (int) mouseY;
            this.dragStartScroll = this.scroll;
            return true;
        }
        // ---- 点行 → 打开浮层
        if (this.inList(mouseY) && this.draftRoots != null) {
            int top = this.panelY + LIST_TOP;
            int index = (int) ((mouseY - top + this.scroll) / ROW_H);
            List<LootTreeEdit.FlatNode> flat = LootTreeEdit.flatten(this.draftRoots);
            if (index >= 0 && index < flat.size()) {
                LootTreeEdit.FlatNode node = flat.get(index);
                this.selectedPath = node.path();
                this.openDialog(node.path());
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, 0);
    }

    private boolean clickDialog(double mouseX, double mouseY) {
        int x = this.panelX + (PANEL_W - DIALOG_W) / 2;
        int y = this.panelY + (PANEL_H - DIALOG_H) / 2;
        int btnY = y + DIALOG_H - BTN_H - PAD;
        if (DnConfigChrome.inRect(mouseX, mouseY, x + PAD, btnY, 72, BTN_H)) {
            this.confirmDialog();
            return true;
        }
        if (DnConfigChrome.inRect(mouseX, mouseY, x + PAD + 78, btnY, 72, BTN_H)) {
            this.closeDialog();
            return true;
        }
        return true;
    }

    // ================================================================ 浮层

    private void openDialog(List<Integer> path) {
        LootNode node = nodeAt(path);
        if (node == null) {
            this.statusText = Component.translatable("msg.dn.config.loot.edit.missing").getString();
            return;
        }
        this.editingPath = path;
        this.draft = new LootEntryDraft(node);
        this.rebuildDialog();
    }

    private void closeDialog() {
        this.editingPath = null;
        this.draft = null;
        this.dialogBoxes.clear();
        this.clearWidgets();
        this.rebuildFields();
    }

    /** 按当前节点类型建浮层输入框。 */
    private void rebuildDialog() {
        this.clearWidgets();
        this.dialogBoxes.clear();
        if (this.draft == null) {
            return;
        }
        int x = this.panelX + (PANEL_W - DIALOG_W) / 2;
        int y = this.panelY + (PANEL_H - DIALOG_H) / 2;
        int fx = x + PAD + 90;
        int fw = DIALOG_W - PAD * 2 - 90;
        for (int i = 0; i < dialogFields(); i++) {
            int ly = dialogRowY(y, i);
            String value = this.draft.value(i);
            EditBox box = new EditBox(this.font, fx + 2, ly + 2, fw - 4, FIELD_H - 4,
                    Component.literal(value));
            box.setMaxLength(128);
            box.setValue(value);
            box.setBordered(false);
            box.setTextColor(DnTokens.TEXT_PRIMARY);
            this.addRenderableWidget(box);
            this.dialogBoxes.add(box);
        }
        // 概率单独一行
        int probY = dialogRowY(y, dialogFields());
        EditBox prob = new EditBox(this.font, fx + 2, probY + 2, 76, FIELD_H - 4,
                Component.literal(Double.toString(this.draft.probability())));
        prob.setMaxLength(8);
        prob.setFilter(s -> s.matches("\\d{0,3}(\\.\\d{0,2})?"));
        prob.setValue(Double.toString(this.draft.probability()));
        prob.setBordered(false);
        prob.setTextColor(DnTokens.TEXT_PRIMARY);
        this.addRenderableWidget(prob);
        this.dialogBoxes.add(prob);
    }

    private void confirmDialog() {
        if (this.draft == null || this.editingPath == null) {
            return;
        }
        for (int i = 0; i < this.dialogBoxes.size(); i++) {
            this.draft.set(i, this.dialogBoxes.get(i).getValue());
        }
        LootNode replacement = this.draft.build();
        this.draftRoots = LootTreeEdit.replace(this.draftRoots, this.editingPath, replacement);
        this.statusText = Component.translatable("msg.dn.config.loot.entries.dirty").getString();
        this.closeDialog();
    }

    /** 浮层要显示几个字段（不含概率）。 */
    private int dialogFields() {
        return dialogLabels().length;
    }

    private String[] dialogLabels() {
        if (this.draft == null) {
            return new String[0];
        }
        return this.draft.labelKeys();
    }

    // ================================================================ 树操作

    private void addNode(boolean collection) {
        if (this.selectedTable.isEmpty() || this.draftRoots == null) {
            this.statusText = Component.translatable("msg.dn.config.loot.entries.loading").getString();
            return;
        }
        LootNode child = collection
                ? new LootCollection("collection", 100.0D, 1, 1, false, List.of())
                : LootEntry.item("minecraft:bread", 1, 1, 100.0D);
        this.draftRoots = LootTreeEdit.addChild(this.draftRoots, parentCollectionPath(), child);
        this.statusText = Component.translatable("msg.dn.config.loot.entries.dirty").getString();
    }

    /**
     * 新节点该挂在哪：选中集合 → 挂进它；选中条目或未选中 → 挂到根层。
     */
    private List<Integer> parentCollectionPath() {
        if (this.selectedPath.isEmpty()) {
            return List.of();
        }
        LootNode node = nodeAt(this.selectedPath);
        return node instanceof LootCollection ? this.selectedPath : List.of();
    }

    private void removeSelected() {
        if (this.selectedPath.isEmpty()) {
            this.statusText = Component.translatable("msg.dn.config.loot.select_hint").getString();
            return;
        }
        this.draftRoots = LootTreeEdit.remove(this.draftRoots, this.selectedPath);
        this.selectedPath = List.of();
        this.statusText = Component.translatable("msg.dn.config.loot.entries.dirty").getString();
    }

    private LootNode nodeAt(List<Integer> path) {
        List<LootNode> level = this.draftRoots;
        LootNode current = null;
        if (path == null) {
            return null;
        }
        for (Integer index : path) {
            if (level == null || index == null || index < 0 || index >= level.size()) {
                return null;
            }
            current = level.get(index);
            level = current instanceof LootCollection collection ? collection.lootList() : null;
        }
        return current;
    }

    // ================================================================ 提交

    private void saveFields() {
        if (this.selectedTable.isEmpty()) {
            this.statusText = Component.translatable("msg.dn.config.loot.no_table").getString();
            return;
        }
        String name = this.nameBox == null ? "" : this.nameBox.getValue();
        long reset = 0L;
        if (this.resetBox != null) {
            try {
                reset = Long.parseLong(this.resetBox.getValue().trim());
            } catch (NumberFormatException ignored) {
                reset = 0L;
            }
        }
        reset = Math.max(0L, Math.min(LootTable.MAX_RESET_SECONDS, reset));
        PacketHandler.sendToServer(new C2SSetLootTableFieldsPacket(
                this.selectedTable, name, reset, this.draftGlobal));
        this.statusText = Component.translatable("msg.dn.config.loot.saved", this.selectedTable).getString();
    }

    private void saveEntries() {
        if (this.selectedTable.isEmpty()) {
            this.statusText = Component.translatable("msg.dn.config.loot.no_table").getString();
            return;
        }
        if (this.draftRoots == null) {
            this.statusText = Component.translatable("msg.dn.config.loot.entries.loading").getString();
            return;
        }
        PacketHandler.sendToServer(new C2SSetLootTableLootListPacket(this.selectedTable,
                LootTreeEdit.toJson(this.draftRoots).toString()));
        this.statusText = Component.translatable("msg.dn.config.loot.entries.saved",
                this.selectedTable).getString();
    }

    // ================================================================ 摘要

    /** 节点摘要：{@code [类型] 主体 · 概率}，集合额外带子项数量。 */
    private static String summaryOf(LootNode node) {
        if (node instanceof LootCollection collection) {
            return Component.translatable("msg.dn.config.loot.kind.collection").getString()
                    + " " + collection.name()
                    + " · " + trimPercent(collection.probability()) + "%"
                    + " · " + collection.minLoots() + "-" + collection.maxLoots() + " 项"
                    + " · " + collection.lootList().size() + " 子";
        }
        if (node instanceof LootEntry entry) {
            String head;
            String body;
            switch (entry.kind()) {
                case CURRENCY -> {
                    head = Component.translatable("msg.dn.config.loot.kind.currency").getString();
                    body = entry.amountMin() + "-" + entry.amountMax();
                }
                case COMMAND -> {
                    head = Component.translatable("msg.dn.config.loot.kind.command").getString();
                    body = entry.command() == null ? "" : entry.command();
                }
                default -> {
                    head = Component.translatable("msg.dn.config.loot.kind.item").getString();
                    body = (entry.itemId() == null ? "" : entry.itemId())
                            + " ×" + entry.countMin() + "-" + entry.countMax();
                }
            }
            return head + " " + body + " · " + trimPercent(entry.probability()) + "%";
        }
        return node.displayName();
    }

    private static String trimPercent(double value) {
        if (value == Math.floor(value)) {
            return Long.toString((long) value);
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }

    // ================================================================ 浮层草稿

    /**
     * 浮层字段草稿。
     *
     * <p>字段集合随节点类型变化：集合用 {@code name / lower / upper}，物品条目用
     * {@code item_id / count_min / count_max}，货币用 {@code amount_min / amount_max}，
     * 指令用 {@code command}。{@link #labelKeys()} 与 {@link #value(int)} / {@link #set(int, String)}
     * 必须<b>按同一个下标顺序</b>，否则改一个字段会写到另一个上去。</p>
     */
    private static final class LootEntryDraft {

        private final LootNode original;
        private double probability;

        private String name = "";
        private int lower = 1;
        private int upper = 1;
        private String itemId = "";
        private int countMin = 1;
        private int countMax = 1;
        private long amountMin;
        private long amountMax;
        private String command = "";

        LootEntryDraft(LootNode original) {
            this.original = original;
            this.probability = original.probability();
            if (original instanceof LootCollection collection) {
                this.name = collection.name();
                this.lower = collection.minLoots();
                this.upper = collection.maxLoots();
            } else if (original instanceof LootEntry entry) {
                this.itemId = entry.itemId() == null ? "" : entry.itemId();
                this.command = entry.command() == null ? "" : entry.command();
                this.countMin = entry.countMin();
                this.countMax = entry.countMax();
                this.amountMin = entry.amountMin();
                this.amountMax = entry.amountMax();
            }
        }

        /** 当前节点该显示哪几行（顺序即 {@link #value(int)} 的下标）。 */
        String[] labelKeys() {
            if (this.original instanceof LootCollection) {
                return new String[] {"msg.dn.config.loot.edit.name",
                        "msg.dn.config.loot.edit.lower", "msg.dn.config.loot.edit.upper"};
            }
            if (this.original instanceof LootEntry entry) {
                return switch (entry.kind()) {
                    case CURRENCY -> new String[] {"msg.dn.config.loot.edit.amount_min",
                            "msg.dn.config.loot.edit.amount_max"};
                    case COMMAND -> new String[] {"msg.dn.config.loot.edit.command"};
                    default -> new String[] {"msg.dn.config.loot.edit.item_id",
                            "msg.dn.config.loot.edit.count_min", "msg.dn.config.loot.edit.count_max"};
                };
            }
            return new String[0];
        }

        String value(int index) {
            if (this.original instanceof LootCollection) {
                return switch (index) {
                    case 0 -> this.name;
                    case 1 -> Integer.toString(this.lower);
                    default -> Integer.toString(this.upper);
                };
            }
            if (this.original instanceof LootEntry entry) {
                return switch (entry.kind()) {
                    case CURRENCY -> index == 0
                            ? Long.toString(this.amountMin) : Long.toString(this.amountMax);
                    case COMMAND -> this.command;
                    default -> switch (index) {
                        case 0 -> this.itemId;
                        case 1 -> Integer.toString(this.countMin);
                        default -> Integer.toString(this.countMax);
                    };
                };
            }
            return "";
        }

        void set(int index, String raw) {
            String text = raw == null ? "" : raw.trim();
            if (this.original instanceof LootCollection) {
                switch (index) {
                    case 0 -> this.name = text;
                    case 1 -> this.lower = intOf(text, 1);
                    default -> this.upper = intOf(text, 1);
                }
                return;
            }
            if (this.original instanceof LootEntry entry) {
                switch (entry.kind()) {
                    case CURRENCY -> {
                        if (index == 0) {
                            this.amountMin = longOf(text);
                        } else {
                            this.amountMax = longOf(text);
                        }
                    }
                    case COMMAND -> this.command = text;
                    default -> {
                        switch (index) {
                            case 0 -> this.itemId = text;
                            case 1 -> this.countMin = intOf(text, 1);
                            default -> this.countMax = intOf(text, 1);
                        }
                    }
                }
            }
        }

        /** 浮层最后一行（概率）的读写。 */
        void probability(double value) {
            this.probability = Math.max(0.0D, Math.min(100.0D, value));
        }

        double probability() {
            return this.probability;
        }

        /**
         * 生成新的节点。
         *
         * <p>集合用 {@link LootCollection} 的紧凑构造器（它会自己做上下界交换与子项截断）；
         * 条目沿用原节点的其余字段（nbt / lore / tiered 等本页没暴露的项保持不变），
         * 避免「改个概率把附魔配置丢了」。</p>
         */
        LootNode build() {
            if (this.original instanceof LootCollection collection) {
                return new LootCollection(this.name.isEmpty() ? collection.name() : this.name,
                        this.probability, this.lower, this.upper, collection.rollForEach(),
                        collection.lootList());
            }
            if (this.original instanceof LootEntry entry) {
                return new LootEntry(entry.id(), entry.kind(), this.probability, this.itemId,
                        this.countMin, this.countMax, this.command,
                        this.amountMin, this.amountMax, entry.nbt(), entry.name(), entry.lore(),
                        entry.tiered(), entry.autoEnchant(), entry.generateName());
            }
            return this.original;
        }

        private static int intOf(String text, int fallback) {
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }

        private static long longOf(String text) {
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        }
    }

    // ================================================================ 滚动 / 键盘

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        this.draggingBar = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingBar) {
            int max = this.maxScroll();
            int travel = Math.max(1, LIST_HEIGHT
                    - DnConfigChrome.thumbHeight(LIST_HEIGHT, this.rowCount() * ROW_H, 12));
            this.scroll = Math.max(0, Math.min(max,
                    this.dragStartScroll + (int) (((mouseY - this.dragStartY) * max) / travel)));
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (this.inList(mouseY)) {
            this.scroll = Math.max(0, Math.min(this.maxScroll(),
                    this.scroll - (int) (delta * ROW_H * 2)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (this.editingPath != null) {
                this.closeDialog();
            } else {
                DnHubScreen.open();
            }
            return true;
        }
        for (var child : this.children()) {
            if (child instanceof EditBox box && box.isFocused()) {
                return box.keyPressed(keyCode, scanCode, modifiers);
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        for (var child : this.children()) {
            if (child instanceof EditBox box && box.isFocused()) {
                return box.charTyped(codePoint, modifiers);
            }
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
