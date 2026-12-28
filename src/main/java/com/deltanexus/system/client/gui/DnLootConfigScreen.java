package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.client.loot.ClientLootConfigState;
import com.deltanexus.system.loot.LootCollection;
import com.deltanexus.system.loot.LootEntry;
import com.deltanexus.system.loot.LootNode;
import com.deltanexus.system.loot.LootTable;
import com.deltanexus.system.loot.LootTreeEdit;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SLootConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SLootTableDetailRequestPacket;
import com.deltanexus.system.network.packet.C2SLootTableEditPacket;
import com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket;
import com.deltanexus.system.network.packet.C2SSetLootTableLootListPacket;
import com.deltanexus.system.network.packet.S2CLootTablesPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 战利品表全屏编辑器（17 期重构：左树右属性）。
 *
 * <p>布局：顶栏下方标题行（表下拉 + 刷新）→ 左侧条目树（工具条 + 树）→ 右侧属性面板
 * （选中节点改节点；未选中节点改表级字段）→ 底部状态条。ESC 回设置页。</p>
 *
 * <p>写入模型：节点编辑只改本地草稿（{@code roots}），「应用修改」更新草稿，
 * 「保存条目」把整棵树发给服务端（{@link C2SSetLootTableLootListPacket}）；
 * 表级字段走 {@link C2SSetLootTableFieldsPacket}。</p>
 */
public class DnLootConfigScreen extends Screen implements DnScreenFeedback {

    private static final int PAD = 8;
    private static final int GAP = 8;
    private static final int ROW_H = 16;
    private static final int FIELD_H = 14;
    private static final int BTN_H = 18;
    private static final int TOOLBAR_H = 18;
    private static final int ADD_W = 42;
    private static final int REMOVE_W = 54;
    private static final int LABEL_W = 52;
    private static final int INDENT = 10;
    private static final int TITLE_H = 24;
    private static final int STATUS_H = 14;
    private static final int SCROLLBAR_W = 6;
    private static final int PICK_W = 60;
    private static final int DROPDOWN_ROWS = 8;
    private static final int DROPDOWN_ROW_H = 18;

    private final Map<String, EditBox> boxes = new LinkedHashMap<>();
    private final Map<String, int[]> fieldRects = new LinkedHashMap<>();
    private final Map<String, String> fieldLabels = new LinkedHashMap<>();
    private final Map<String, int[]> hits = new LinkedHashMap<>();
    private final Set<String> collapsed = new HashSet<>();
    private final ItemPickerDialog picker = new ItemPickerDialog(this,
            Component.translatable("gui.dn.loot.pick_item"), this::applyPickedItem);

    private List<LootNode> roots = List.of();
    private List<Integer> selectedPath;
    private String selectedTable = "";
    private String wantedTable = "";
    private String draftTable = "";
    private String loadedJson;
    private String requestedDetail = "";
    private boolean dirty;
    private boolean dropdownOpen;
    private boolean newTableOpen;
    private boolean confirmDelete;
    private boolean draggingTreeScroll;
    private int treeScroll;
    private int dropdownScroll;
    private String statusText = "";
    private int statusColor = DnTokens.TEXT_SECONDARY;

    /** 不落盘的小开关草稿（点「应用修改」/「保存」时读）。 */
    private boolean tableGlobal;
    /** 刷新方式草稿：time / match / never，点一行在三档间循环。 */
    private String tableResetMode = "never";
    private boolean collRollForEach;
    private boolean entryTiered;
    private boolean entryAutoEnchant;
    private boolean entryGenerateName;

    // 布局
    private int top;
    private int titleY;
    private int contentY;
    private int contentBottom;
    private int leftX;
    private int leftY;
    private int leftW;
    private int leftH;
    private int rightX;
    private int rightY;
    private int rightW;
    private int rightH;
    private int toolbarY;
    private int treeX;
    private int treeY;
    private int treeW;
    private int treeH;
    private int tableBtnX;
    private int tableBtnY;
    private int tableBtnW;
    private int tableBtnH;
    private int refreshBtnX;
    private int refreshBtnY;
    private int refreshBtnW;
    private int refreshBtnH;
    private int rx;
    private int rw;
    private int dropX;
    private int dropY;
    private int dropW;
    private int dropRowTop;
    private int dropShown;
    private int dropNewY;
    private int dropDelY;
    private int dropH;
    private int dialogX;
    private int dialogY;
    private int dialogW;
    private int dialogH;

    private DnLootConfigScreen() {
        super(Component.translatable("gui.dn.loot.title"));
    }

    public static void open() {
        open("");
    }

    /**
     * 打开本界面并默认选中指定表。
     *
     * @param tableId 要默认选中的表 id（空串 = 取清单第一张）
     */
    public static void open(String tableId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        DnLootConfigScreen screen = new DnLootConfigScreen();
        screen.wantedTable = tableId == null ? "" : tableId.trim();
        mc.setScreen(screen);
    }

    // ================================================================ 生命周期

    @Override
    protected void init() {
        DnShellNav.requestAdmin();
        syncClientState();
        rebuildFields();
    }

    @Override
    public void tick() {
        syncClientState();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 与客户端缓存对表：自动选表、拉详情、无脏改动时同步草稿。 */
    private void syncClientState() {
        if (!wantedTable.isEmpty() && ClientLootConfigState.find(wantedTable) != null
                && !wantedTable.equals(selectedTable)) {
            String target = wantedTable;
            wantedTable = "";
            selectTableInternal(target);
            return;
        }
        if (selectedTable.isEmpty()) {
            List<S2CLootTablesPacket.Row> rows = ClientLootConfigState.rows();
            if (rows.isEmpty()) {
                return;
            }
            selectTableInternal(rows.get(0).tableId());
            return;
        }
        if (ClientLootConfigState.find(selectedTable) == null) {
            selectedTable = "";
            draftTable = "";
            loadedJson = null;
            requestedDetail = "";
            roots = List.of();
            selectedPath = null;
            dirty = false;
            rebuildFields();
            return;
        }
        if (!ClientLootConfigState.hasDetail(selectedTable)) {
            if (!requestedDetail.equals(selectedTable)) {
                requestedDetail = selectedTable;
                PacketHandler.sendToServer(new C2SLootTableDetailRequestPacket(selectedTable));
            }
            return;
        }
        String json = ClientLootConfigState.detail(selectedTable);
        if (!selectedTable.equals(draftTable) || (!dirty && !Objects.equals(json, loadedJson))) {
            loadDraft();
        }
    }

    private void selectTableInternal(String id) {
        selectedTable = id == null ? "" : id;
        selectedPath = null;
        dirty = false;
        draftTable = "";
        loadedJson = null;
        requestedDetail = "";
        dropdownOpen = false;
        newTableOpen = false;
        confirmDelete = false;
        treeScroll = 0;
        collapsed.clear();
        roots = List.of();
        rebuildFields();
        syncClientState();
    }

    private void loadDraft() {
        String json = ClientLootConfigState.detail(selectedTable);
        roots = LootTreeEdit.parse(json == null ? "[]" : json);
        loadedJson = json == null ? "" : json;
        draftTable = selectedTable;
        dirty = false;
        selectedPath = null;
        collapsed.clear();
        treeScroll = 0;
        rebuildFields();
    }

    // ================================================================ 布局

    private void rebuildFields() {
        for (EditBox box : new ArrayList<>(boxes.values())) {
            removeWidget(box);
        }
        boxes.clear();
        computeLayout();
        buildFieldWidgets();
    }

    private void computeLayout() {
        hits.clear();
        fieldRects.clear();
        fieldLabels.clear();
        top = DnShellNav.barHeight();
        titleY = top + 6;
        contentY = top + TITLE_H;
        contentBottom = height - STATUS_H - 2;
        leftX = PAD;
        leftY = contentY + 2;
        leftW = Math.max(240, Math.min(460, (int) ((width - PAD * 2 - GAP) * 0.42)));
        leftH = Math.max(40, contentBottom - leftY);
        rightX = leftX + leftW + GAP;
        rightY = leftY;
        rightW = Math.max(200, width - rightX - PAD);
        rightH = leftH;

        int titleW = this.font.width(lbl("gui.dn.loot.title", "战利品表"));
        tableBtnX = leftX + titleW + 14;
        tableBtnY = titleY - 2;
        tableBtnW = Math.max(120, Math.min(280, width - tableBtnX - 80));
        tableBtnH = 18;
        refreshBtnX = tableBtnX + tableBtnW + 6;
        refreshBtnY = titleY - 2;
        refreshBtnW = 52;
        refreshBtnH = 18;
        hits.put("table.dropdown", new int[]{tableBtnX, tableBtnY, tableBtnW, tableBtnH});
        hits.put("table.refresh", new int[]{refreshBtnX, refreshBtnY, refreshBtnW, refreshBtnH});

        if (newTableOpen) {
            dialogW = 300;
            dialogH = 100;
            dialogX = (width - dialogW) / 2;
            dialogY = (height - dialogH) / 2;
            int fx = dialogX + LABEL_W + 14;
            fieldRects.put("new_id", new int[]{fx, dialogY + 38, dialogW - LABEL_W - 30, FIELD_H});
            fieldLabels.put("new_id", lbl("gui.dn.loot.new_id", "表 id"));
            hits.put("dialog.create", new int[]{dialogX + dialogW - 136, dialogY + 66, 58, 18});
            hits.put("dialog.cancel", new int[]{dialogX + dialogW - 72, dialogY + 66, 58, 18});
            return;
        }

        toolbarY = leftY + 24;
        int bx = leftX + 8;
        hits.put("add.item", new int[]{bx, toolbarY, ADD_W, TOOLBAR_H});
        bx += ADD_W + 3;
        hits.put("add.command", new int[]{bx, toolbarY, ADD_W, TOOLBAR_H});
        bx += ADD_W + 3;
        hits.put("add.currency", new int[]{bx, toolbarY, ADD_W, TOOLBAR_H});
        bx += ADD_W + 3;
        hits.put("add.collection", new int[]{bx, toolbarY, ADD_W, TOOLBAR_H});
        bx += ADD_W + 3;
        int delW = Math.min(REMOVE_W, Math.max(30, leftX + leftW - 8 - bx));
        hits.put("node.remove", new int[]{bx, toolbarY, delW, TOOLBAR_H});
        treeX = leftX + 6;
        treeY = toolbarY + TOOLBAR_H + 6;
        treeW = leftW - 12 - SCROLLBAR_W;
        treeH = Math.max(20, leftY + leftH - treeY - 6);

        layoutRight();

        if (dropdownOpen) {
            List<S2CLootTablesPacket.Row> rows = ClientLootConfigState.rows();
            dropX = tableBtnX;
            dropY = tableBtnY + tableBtnH + 1;
            dropW = Math.max(tableBtnW, 240);
            dropShown = Math.max(0, Math.min(rows.size(), DROPDOWN_ROWS));
            dropRowTop = dropY + 4;
            dropNewY = dropRowTop + dropShown * DROPDOWN_ROW_H + 4;
            dropDelY = dropNewY + DROPDOWN_ROW_H;
            dropH = dropDelY + DROPDOWN_ROW_H + 4 - dropY;
        }
    }

    private void layoutRight() {
        rx = rightX + 10;
        rw = Math.max(100, rightW - 20);
        LootNode node = selectedNode();
        S2CLootTablesPacket.Row row = selectedRow();
        int y = rightY + 26;
        if (node instanceof LootCollection c) {
            addField("c_name", lbl("msg.dn.config.loot.edit.name", "集合名"), y);
            y += 18;
            addField("c_prob", lbl("msg.dn.config.loot.edit.probability", "概率 %"), y);
            y += 18;
            addField("c_min", lbl("msg.dn.config.loot.edit.lower", "最少抽取"), y);
            y += 18;
            addField("c_max", lbl("msg.dn.config.loot.edit.upper", "最多抽取"), y);
            y += 18;
            hits.put("coll.roll", new int[]{rx, y, rw, 14});
            y += 22;
            int bw = (rw - 6) / 2;
            hits.put("node.apply", new int[]{rx, y, bw, BTN_H});
            hits.put("node.save", new int[]{rx + bw + 6, y, rw - bw - 6, BTN_H});
        } else if (node instanceof LootEntry e) {
            y += 14;
            switch (e.kind()) {
                case ITEM -> {
                    addField("e_item", lbl("gui.dn.loot.f.item", "物品"), y);
                    int[] ir = fieldRects.get("e_item");
                    ir[2] = Math.max(30, ir[2] - PICK_W - 4);
                    hits.put("pick.item", new int[]{ir[0] + ir[2] + 4, ir[1], PICK_W, FIELD_H});
                    y += 18;
                    addField("e_prob", lbl("msg.dn.config.loot.edit.probability", "概率 %"), y);
                    y += 18;
                    addField("e_count_min", lbl("msg.dn.config.loot.edit.count_min", "最少数量"), y);
                    y += 18;
                    addField("e_count_max", lbl("msg.dn.config.loot.edit.count_max", "最多数量"), y);
                    y += 18;
                    addField("e_nbt", "NBT", y);
                    y += 18;
                    addField("e_name", lbl("gui.dn.loot.f.name", "显示名"), y);
                    y += 18;
                    addField("e_lore", "Lore", y);
                    y += 18;
                    int tw = (rw - 8) / 3;
                    hits.put("entry.tiered", new int[]{rx, y, tw, 14});
                    hits.put("entry.auto_enchant", new int[]{rx + tw + 4, y, tw, 14});
                    hits.put("entry.generate_name", new int[]{rx + (tw + 4) * 2, y, rw - (tw + 4) * 2, 14});
                    y += 22;
                }
                case CURRENCY -> {
                    addField("e_prob", lbl("msg.dn.config.loot.edit.probability", "概率 %"), y);
                    y += 18;
                    addField("e_amt_min", lbl("msg.dn.config.loot.edit.amount_min", "最少金额"), y);
                    y += 18;
                    addField("e_amt_max", lbl("msg.dn.config.loot.edit.amount_max", "最多金额"), y);
                    y += 18;
                    addField("e_name", lbl("gui.dn.loot.f.name", "显示名"), y);
                    y += 18;
                }
                case COMMAND -> {
                    addField("e_prob", lbl("msg.dn.config.loot.edit.probability", "概率 %"), y);
                    y += 18;
                    addField("e_cmd", lbl("msg.dn.config.loot.edit.command", "指令"), y);
                    y += 18;
                    addField("e_name", lbl("gui.dn.loot.f.name", "显示名"), y);
                    y += 18;
                }
            }
            int bw = (rw - 6) / 2;
            hits.put("node.apply", new int[]{rx, y, bw, BTN_H});
            hits.put("node.save", new int[]{rx + bw + 6, y, rw - bw - 6, BTN_H});
        } else if (row != null) {
            addField("t_name", lbl("msg.dn.config.loot.display_name", "容器标题"), y);
            y += 18;
            addField("t_autobind", lbl("gui.dn.loot.auto_bind", "自动绑定"), y);
            y += 18;
            addField("t_reset", lbl("msg.dn.config.loot.reset_seconds", "搜空冷却"), y);
            y += 22;
            hits.put("table.reset_mode", new int[]{rx, y, rw, 14});
            y += 20;
            hits.put("table.global", new int[]{rx, y, rw, 14});
            y += 20;
            hits.put("table.save", new int[]{rx, y, rw, BTN_H});
        }
    }

    private void addField(String key, String label, int y) {
        fieldRects.put(key, new int[]{rx + LABEL_W, y, Math.max(30, rw - LABEL_W), FIELD_H});
        fieldLabels.put(key, label);
    }

    private void buildFieldWidgets() {
        LootNode node = selectedNode();
        S2CLootTablesPacket.Row row = selectedRow();
        if (node instanceof LootCollection c) {
            collRollForEach = c.rollForEach();
        }
        if (node instanceof LootEntry e && e.kind() == LootEntry.Kind.ITEM) {
            entryTiered = e.tiered();
            entryAutoEnchant = e.autoEnchant();
            entryGenerateName = e.generateName();
        }
        tableGlobal = row != null && row.global();
        tableResetMode = row == null ? "never" : normalizeResetMode(row.resetMode(), row.resetSeconds());
        for (Map.Entry<String, int[]> en : fieldRects.entrySet()) {
            int[] r = en.getValue();
            EditBox box = new EditBox(this.font, r[0], r[1], r[2], FIELD_H, Component.empty());
            box.setBordered(false);
            box.setMaxLength(maxLen(en.getKey()));
            box.setValue(initial(en.getKey(), node, row));
            box.setTextColor(DnTokens.TEXT_PRIMARY);
            box.setTextColorUneditable(DnTokens.TEXT_FAINT);
            addRenderableWidget(box);
            boxes.put(en.getKey(), box);
        }
        if (newTableOpen && boxes.containsKey("new_id")) {
            boxes.get("new_id").setFocused(true);
        }
    }

    private static int maxLen(String key) {
        return switch (key) {
            case "e_nbt" -> 4096;
            case "e_lore" -> 2048;
            case "e_cmd" -> 512;
            case "t_autobind" -> 4096;
            case "t_name", "e_name", "c_name", "e_item", "new_id" -> 128;
            default -> 24;
        };
    }

    private String initial(String key, LootNode node, S2CLootTablesPacket.Row row) {
        return switch (key) {
            case "t_name" -> row == null ? "" : row.displayName();
            case "t_autobind" -> row == null ? "" : row.autoBind();
            case "t_reset" -> row == null ? "0" : Long.toString(row.resetSeconds());
            case "new_id" -> "";
            case "c_name" -> node instanceof LootCollection c ? c.name() : "";
            case "c_prob" -> fmt(node == null ? 0.0D : node.probability());
            case "c_min" -> node instanceof LootCollection c ? Integer.toString(c.minLoots()) : "1";
            case "c_max" -> node instanceof LootCollection c ? Integer.toString(c.maxLoots()) : "1";
            case "e_prob" -> node == null ? "100" : fmt(node.probability());
            case "e_item" -> node instanceof LootEntry e && e.itemId() != null ? e.itemId() : "";
            case "e_count_min" -> node instanceof LootEntry e ? Integer.toString(e.countMin()) : "1";
            case "e_count_max" -> node instanceof LootEntry e ? Integer.toString(e.countMax()) : "1";
            case "e_nbt" -> node instanceof LootEntry e && e.nbt() != null ? e.nbt() : "";
            case "e_name" -> node instanceof LootEntry e && e.name() != null ? e.name() : "";
            case "e_lore" -> node instanceof LootEntry e ? String.join(" | ", e.lore()) : "";
            case "e_amt_min" -> node instanceof LootEntry e ? Long.toString(e.amountMin()) : "0";
            case "e_amt_max" -> node instanceof LootEntry e ? Long.toString(e.amountMax()) : "0";
            case "e_cmd" -> node instanceof LootEntry e && e.command() != null ? e.command() : "";
            default -> "";
        };
    }

    // ================================================================ 渲染

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        computeLayout();
        gg.fill(0, 0, this.width, this.height, DnTokens.BG_BASE);
        DnUiTheme.drawString(gg, font, lbl("gui.dn.loot.title", "战利品表"), leftX + 2, titleY, DnTokens.ACCENT);
        String tableLabel = lbl("gui.dn.loot.table", "表：")
                + (selectedTable.isEmpty() ? lbl("gui.dn.loot.table.none", "（未选表）") : selectedTable);
        DnConfigChrome.glassButton(gg, font, tableBtnX, tableBtnY, tableBtnW, tableBtnH,
                Component.literal(DnConfigChrome.ellipsize(font, tableLabel, tableBtnW - 8)),
                hit("table.dropdown", mouseX, mouseY), true);
        DnConfigChrome.glassButton(gg, font, refreshBtnX, refreshBtnY, refreshBtnW, refreshBtnH,
                Component.literal(lbl("gui.dn.loot.refresh", "刷新")), hit("table.refresh", mouseX, mouseY), true);

        if (newTableOpen) {
            renderNewTableDialog(gg, mouseX, mouseY);
        } else {
            renderLeft(gg, mouseX, mouseY);
            renderRight(gg, mouseX, mouseY);
        }
        if (!statusText.isEmpty()) {
            DnUiTheme.drawString(gg, font, DnConfigChrome.ellipsize(font, statusText, width - PAD * 2 - 8),
                    PAD + 4, height - STATUS_H + 1, statusColor);
        }
        super.render(gg, mouseX, mouseY, partialTick);
        DnShellNav.render(gg, font, width, this, DnShellNav.SETTINGS, mouseX, mouseY);
        if (dropdownOpen && !newTableOpen) {
            renderDropdown(gg, mouseX, mouseY);
        }
        picker.render(gg, mouseX, mouseY);
    }

    private void renderLeft(GuiGraphics gg, int mouseX, int mouseY) {
        DnConfigChrome.glassPanel(gg, leftX, leftY, leftW, leftH);
        DnUiTheme.drawString(gg, font, lbl("gui.dn.loot.tree.title", "条目树"),
                leftX + 8, leftY + 6, DnTokens.TEXT_MUTED);
        drawHitButton(gg, font, "add.item", lbl("gui.dn.loot.add.item", "+物品"), mouseX, mouseY, true, false);
        drawHitButton(gg, font, "add.command", lbl("gui.dn.loot.add.command", "+指令"), mouseX, mouseY, true, false);
        drawHitButton(gg, font, "add.currency", lbl("gui.dn.loot.add.currency", "+货币"), mouseX, mouseY, true, false);
        drawHitButton(gg, font, "add.collection", lbl("gui.dn.loot.add.collection", "+集合"), mouseX, mouseY, true, false);
        drawHitButton(gg, font, "node.remove", lbl("gui.dn.loot.remove", "删除选中"), mouseX, mouseY, selectedPath != null, true);

        List<LootTreeEdit.FlatNode> rows = visibleFlat();
        int contentH = rows.size() * ROW_H;
        int maxScroll = Math.max(0, contentH - treeH);
        if (treeScroll > maxScroll) {
            treeScroll = maxScroll;
        }
        gg.enableScissor(treeX, treeY, treeX + treeW, treeY + treeH);
        int textY = treeY + 4;
        if (selectedTable.isEmpty()) {
            DnUiTheme.drawString(gg, font, lbl("gui.dn.loot.tree.no_table", "先选或新建一张表"),
                    treeX + 4, textY, DnTokens.TEXT_FAINT);
        } else if (draftTable.isEmpty() && !ClientLootConfigState.hasDetail(selectedTable)) {
            DnUiTheme.drawString(gg, font, lbl("gui.dn.loot.loading", "正在读取条目树…"),
                    treeX + 4, textY, DnTokens.TEXT_FAINT);
        } else if (rows.isEmpty()) {
            DnUiTheme.drawString(gg, font, DnConfigChrome.ellipsize(font,
                    lbl("gui.dn.loot.tree.empty", "这张表还没有条目，点上面的 +物品 加一条"), treeW - 8),
                    treeX + 4, textY, DnTokens.TEXT_FAINT);
        } else {
            int first = treeScroll / ROW_H;
            int last = Math.min(rows.size() - 1, (treeScroll + treeH) / ROW_H);
            for (int i = first; i <= last; i++) {
                LootTreeEdit.FlatNode fn = rows.get(i);
                int y = treeY + i * ROW_H - treeScroll;
                boolean selected = selectedPath != null && selectedPath.equals(fn.path());
                boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, treeX, y, treeW, ROW_H);
                if (selected) {
                    gg.fill(treeX, y, treeX + treeW, y + ROW_H, DnTokens.GLASS_CARD_SELECTED);
                } else if (hovered) {
                    gg.fill(treeX, y, treeX + treeW, y + ROW_H, DnTokens.GLASS_CARD_HOVER);
                }
                int arrowX = treeX + 3 + Math.min(fn.depth(), 8) * INDENT;
                int textX = arrowX + 12;
                if (fn.node() instanceof LootCollection) {
                    boolean collapsedNow = collapsed.contains(pathKey(fn.path()));
                    DnUiTheme.drawString(gg, font, collapsedNow ? "+" : "-", arrowX + 2, y + 4, DnTokens.TEXT_MUTED);
                }
                gg.fill(textX - 4, y + 3, textX - 2, y + ROW_H - 3, nodeColor(fn.node()));
                if (fn.node() instanceof LootEntry en && en.kind() == LootEntry.Kind.ITEM) {
                    ItemStack icon = iconFor(en.itemId());
                    if (!icon.isEmpty()) {
                        gg.renderItem(icon, textX, y);
                        textX += 18;
                    }
                }
                String label = treeLabel(fn.node());
                String summary = treeSummary(fn.node());
                int summaryW = font.width(summary);
                int labelMaxW = Math.max(20, treeX + treeW - textX - summaryW - 10);
                DnUiTheme.drawString(gg, font, DnConfigChrome.ellipsize(font, label, labelMaxW), textX, y + 4,
                        selected ? DnTokens.ACCENT_BRIGHT : DnTokens.TEXT_PRIMARY);
                DnUiTheme.drawString(gg, font, summary, treeX + treeW - summaryW - 2, y + 4, DnTokens.TEXT_MUTED);
            }
        }
        gg.disableScissor();
        if (contentH > treeH) {
            DnConfigChrome.glassScrollbar(gg, treeX + treeW + 2, treeY, treeH, contentH, treeScroll, draggingTreeScroll);
        }
    }

    private void renderRight(GuiGraphics gg, int mouseX, int mouseY) {
        DnConfigChrome.glassPanel(gg, rightX, rightY, rightW, rightH);
        LootNode node = selectedNode();
        S2CLootTablesPacket.Row row = selectedRow();
        String header;
        if (node instanceof LootCollection) {
            header = lbl("gui.dn.loot.header.collection", "节点属性 · 集合");
        } else if (node instanceof LootEntry e) {
            header = lbl("gui.dn.loot.header." + e.kind().name().toLowerCase(Locale.ROOT), "节点属性");
        } else if (row != null) {
            header = lbl("gui.dn.loot.header.table", "表级字段");
        } else {
            header = lbl("gui.dn.loot.header.none", "未选中节点");
        }
        DnUiTheme.drawString(gg, font, header, rightX + 10, rightY + 8, DnTokens.ACCENT);
        if (selectedTable.isEmpty()) {
            DnUiTheme.drawString(gg, font, lbl("gui.dn.loot.no_table", "还没有选表：先在左上方选一张表，或新建表。"),
                    rightX + 10, rightY + 30, DnTokens.TEXT_FAINT);
            return;
        }
        if (node instanceof LootEntry e) {
            DnUiTheme.drawString(gg, font, kindLabel(e), rx, rightY + 28, DnTokens.ACCENT_BRIGHT);
        }
        for (Map.Entry<String, int[]> en : fieldRects.entrySet()) {
            int[] r = en.getValue();
            gg.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], DnTokens.BG_RAISED);
            gg.renderOutline(r[0], r[1], r[2], r[3], DnTokens.BORDER_STRONG);
            DnUiTheme.drawString(gg, font, DnConfigChrome.ellipsize(font, fieldLabels.getOrDefault(en.getKey(), ""), LABEL_W - 4),
                    rx, r[1] + 3, DnTokens.TEXT_SECONDARY);
        }
        if (node instanceof LootCollection) {
            drawToggleRow(gg, mouseX, mouseY, "coll.roll", collRollForEach,
                    lbl("msg.dn.config.loot.edit.roll_for_each", "逐项掷骰"));
            drawHitButton(gg, font, "node.apply", lbl("gui.dn.loot.apply", "应用修改"), mouseX, mouseY, true, false);
            drawHitButton(gg, font, "node.save", lbl("msg.dn.config.loot.save_entries", "保存条目"), mouseX, mouseY, true, false);
        } else if (node instanceof LootEntry e) {
            if (e.kind() == LootEntry.Kind.ITEM) {
                drawToggleRow(gg, mouseX, mouseY, "entry.tiered", entryTiered, lbl("cfg.field.tiered", "分级"));
                drawToggleRow(gg, mouseX, mouseY, "entry.auto_enchant", entryAutoEnchant, lbl("cfg.field.auto_enchant", "自动附魔"));
                drawToggleRow(gg, mouseX, mouseY, "entry.generate_name", entryGenerateName, lbl("cfg.field.generate_name", "自动生成名称"));
                drawHitButton(gg, font, "pick.item", lbl("gui.dn.loot.pick_item", "选择物品…"), mouseX, mouseY, true, false);
            }
            drawHitButton(gg, font, "node.apply", lbl("gui.dn.loot.apply", "应用修改"), mouseX, mouseY, true, false);
            drawHitButton(gg, font, "node.save", lbl("msg.dn.config.loot.save_entries", "保存条目"), mouseX, mouseY, true, false);
        } else if (row != null) {
            String modeLabel = lbl("msg.dn.config.loot.reset_mode", "刷新方式") + ": "
                    + lbl("msg.dn.config.loot.reset_mode." + tableResetMode, tableResetMode);
            drawCycleRow(gg, mouseX, mouseY, "table.reset_mode", modeLabel);
            drawToggleRow(gg, mouseX, mouseY, "table.global", tableGlobal, lbl("msg.dn.config.loot.global", "全服共享"));
            drawHitButton(gg, font, "table.save", lbl("gui.dn.loot.save_table", "保存表设置"), mouseX, mouseY, true, false);
        }
    }

    private void renderDropdown(GuiGraphics gg, int mouseX, int mouseY) {
        List<S2CLootTablesPacket.Row> rows = ClientLootConfigState.rows();
        int maxScroll = Math.max(0, rows.size() - DROPDOWN_ROWS);
        dropdownScroll = Math.max(0, Math.min(dropdownScroll, maxScroll));
        gg.fill(dropX, dropY, dropX + dropW, dropY + dropH, DnTokens.BG_HEADER);
        gg.renderOutline(dropX, dropY, dropW, dropH, DnTokens.BORDER_STRONG);
        for (int i = 0; i < dropShown; i++) {
            int idx = i + dropdownScroll;
            if (idx >= rows.size()) {
                break;
            }
            S2CLootTablesPacket.Row row = rows.get(idx);
            int y = dropRowTop + i * DROPDOWN_ROW_H;
            boolean hover = DnConfigChrome.inRect(mouseX, mouseY, dropX, y, dropW, DROPDOWN_ROW_H);
            boolean sel = row.tableId().equals(selectedTable);
            if (sel) {
                gg.fill(dropX + 2, y, dropX + dropW - 2, y + DROPDOWN_ROW_H, DnTokens.GLASS_CARD_SELECTED);
            } else if (hover) {
                gg.fill(dropX + 2, y, dropX + dropW - 2, y + DROPDOWN_ROW_H, DnTokens.GLASS_CARD_HOVER);
            }
            String title = row.displayName().isEmpty() ? row.tableId() : row.tableId() + "  " + row.displayName();
            DnUiTheme.drawString(gg, font, DnConfigChrome.ellipsize(font, title, dropW - 64), dropX + 6, y + 5,
                    sel ? DnTokens.ACCENT_BRIGHT : DnTokens.TEXT_PRIMARY);
            String count = Integer.toString(row.entryCount());
            DnUiTheme.drawString(gg, font, count, dropX + dropW - 6 - font.width(count), y + 5, DnTokens.TEXT_MUTED);
        }
        if (rows.size() > DROPDOWN_ROWS) {
            DnConfigChrome.glassScrollbar(gg, dropX + dropW - 8, dropRowTop, dropShown * DROPDOWN_ROW_H,
                    rows.size() * DROPDOWN_ROW_H, dropdownScroll, false);
        }
        if (DnConfigChrome.inRect(mouseX, mouseY, dropX, dropNewY, dropW, DROPDOWN_ROW_H)) {
            gg.fill(dropX + 2, dropNewY, dropX + dropW - 2, dropNewY + DROPDOWN_ROW_H, DnTokens.GLASS_CARD_HOVER);
        }
        DnUiTheme.drawString(gg, font, lbl("gui.dn.loot.new_table_row", "＋ 新建表"), dropX + 6, dropNewY + 5, DnTokens.ACCENT);
        if (DnConfigChrome.inRect(mouseX, mouseY, dropX, dropDelY, dropW, DROPDOWN_ROW_H)) {
            gg.fill(dropX + 2, dropDelY, dropX + dropW - 2, dropDelY + DROPDOWN_ROW_H, DnTokens.GLASS_CARD_HOVER);
        }
        String delLabel = confirmDelete ? lbl("gui.dn.loot.delete_confirm", "再点一次确认删除当前表")
                : lbl("gui.dn.loot.delete_table", "删除当前表");
        DnUiTheme.drawString(gg, font, delLabel, dropX + 6, dropDelY + 5, DnTokens.DANGER);
    }

    private void renderNewTableDialog(GuiGraphics gg, int mouseX, int mouseY) {
        gg.fill(0, 0, width, height, DnTokens.SCRIM);
        DnConfigChrome.glassPanel(gg, dialogX, dialogY, dialogW, dialogH);
        DnConfigChrome.glassTitle(gg, font, dialogX, dialogY, dialogW, 22,
                Component.literal(lbl("gui.dn.loot.new_table", "新建表")));
        int[] r = fieldRects.get("new_id");
        if (r != null) {
            gg.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], DnTokens.BG_RAISED);
            gg.renderOutline(r[0], r[1], r[2], r[3], DnTokens.BORDER_STRONG);
            DnUiTheme.drawString(gg, font, fieldLabels.getOrDefault("new_id", ""), dialogX + 14, r[1] + 3, DnTokens.TEXT_SECONDARY);
        }
        DnUiTheme.drawString(gg, font, lbl("gui.dn.loot.new_id_hint", "小写字母 / 数字 / 下划线，1~32 位"),
                dialogX + 14, dialogY + 84, DnTokens.TEXT_FAINT);
        drawHitButton(gg, font, "dialog.create", lbl("gui.dn.loot.create", "创建"), mouseX, mouseY, true, false);
        drawHitButton(gg, font, "dialog.cancel", lbl("gui.dn.loot.cancel", "取消"), mouseX, mouseY, true, false);
    }

    private void drawHitButton(GuiGraphics gg, net.minecraft.client.gui.Font f, String key, String label,
                               int mouseX, int mouseY, boolean enabled, boolean danger) {
        int[] r = hits.get(key);
        if (r == null) {
            return;
        }
        boolean hover = DnConfigChrome.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3]);
        if (danger) {
            DnConfigChrome.glassDangerButton(gg, f, r[0], r[1], r[2], r[3], Component.literal(label), hover && enabled);
        } else {
            DnConfigChrome.glassButton(gg, f, r[0], r[1], r[2], r[3], Component.literal(label), hover, enabled);
        }
    }

    private void drawToggleRow(GuiGraphics gg, int mouseX, int mouseY, String key, boolean value, String label) {
        int[] r = hits.get(key);
        if (r == null) {
            return;
        }
        boolean hover = DnConfigChrome.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3]);
        DnConfigChrome.glassToggle(gg, r[0], r[1] + (r[3] - 12) / 2, 12, value, hover);
        DnUiTheme.drawString(gg, font, label, r[0] + 17, r[1] + (r[3] - 8) / 2, DnTokens.TEXT_SECONDARY);
    }

    /** 三档循环行（点击切换，不是开关）：悬停高亮 + 当前档位文字。 */
    private void drawCycleRow(GuiGraphics gg, int mouseX, int mouseY, String key, String label) {
        int[] r = hits.get(key);
        if (r == null) {
            return;
        }
        boolean hover = DnConfigChrome.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3]);
        if (hover) {
            gg.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], DnTokens.GLASS_CARD_HOVER);
        }
        DnUiTheme.drawString(gg, font, DnConfigChrome.ellipsize(font, label, r[2] - 4),
                r[0] + 2, r[1] + (r[3] - 8) / 2, DnTokens.TEXT_SECONDARY);
    }

    /** 把表摘要里的刷新方式规范成 time / match / never（未知 / 空串按 resetSeconds 推导）。 */
    private static String normalizeResetMode(String mode, long resetSeconds) {
        if ("time".equals(mode) || "match".equals(mode) || "never".equals(mode)) {
            return mode;
        }
        return resetSeconds > 0L ? "time" : "never";
    }

    private static String nextResetMode(String mode) {
        return switch (mode) {
            case "time" -> "match";
            case "match" -> "never";
            default -> "time";
        };
    }

    // ================================================================ 输入

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (picker.isOpen()) {
            picker.mouseClicked(mouseX, mouseY, button);
            return true;
        }
        if (DnShellNav.mouseClicked(this, DnShellNav.SETTINGS, mouseX, mouseY, button)) {
            return true;
        }
        computeLayout();
        if (newTableOpen) {
            if (button == 0) {
                if (hit("dialog.cancel", mouseX, mouseY)
                        || !DnConfigChrome.inRect(mouseX, mouseY, dialogX, dialogY, dialogW, dialogH)) {
                    closeNewTableDialog();
                    return true;
                }
                if (hit("dialog.create", mouseX, mouseY)) {
                    createTable();
                    return true;
                }
            }
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (dropdownOpen) {
            handleDropdownClick(mouseX, mouseY);
            return true;
        }
        if (button == 0) {
            if (mouseX >= treeX + treeW && mouseX <= treeX + treeW + SCROLLBAR_W + 4
                    && mouseY >= treeY && mouseY <= treeY + treeH) {
                draggingTreeScroll = true;
                scrollTreeFromMouse(mouseY);
                return true;
            }
            if (hit("table.dropdown", mouseX, mouseY)) {
                dropdownOpen = true;
                dropdownScroll = 0;
                confirmDelete = false;
                return true;
            }
            if (hit("table.refresh", mouseX, mouseY)) {
                refresh();
                return true;
            }
            if (DnConfigChrome.inRect(mouseX, mouseY, treeX, treeY, treeW, treeH) && !selectedTable.isEmpty()) {
                handleTreeClick(mouseX, mouseY);
                return true;
            }
            if (hit("add.item", mouseX, mouseY)) {
                addNode("item");
                return true;
            }
            if (hit("add.command", mouseX, mouseY)) {
                addNode("command");
                return true;
            }
            if (hit("add.currency", mouseX, mouseY)) {
                addNode("currency");
                return true;
            }
            if (hit("add.collection", mouseX, mouseY)) {
                addNode("collection");
                return true;
            }
            if (hit("node.remove", mouseX, mouseY)) {
                removeSelected();
                return true;
            }
            if (hit("pick.item", mouseX, mouseY)) {
                picker.open();
                return true;
            }
            if (hit("coll.roll", mouseX, mouseY)) {
                collRollForEach = !collRollForEach;
                return true;
            }
            if (hit("entry.tiered", mouseX, mouseY)) {
                entryTiered = !entryTiered;
                return true;
            }
            if (hit("entry.auto_enchant", mouseX, mouseY)) {
                entryAutoEnchant = !entryAutoEnchant;
                return true;
            }
            if (hit("entry.generate_name", mouseX, mouseY)) {
                entryGenerateName = !entryGenerateName;
                return true;
            }
            if (hit("table.reset_mode", mouseX, mouseY)) {
                tableResetMode = nextResetMode(tableResetMode);
                if ("time".equals(tableResetMode)) {
                    boolean[] bad = {false};
                    long cur = readLong("t_reset", 0L, bad);
                    EditBox box = boxes.get("t_reset");
                    if (box != null && (bad[0] || cur <= 0L)) {
                        box.setValue("600");
                    }
                }
                return true;
            }
            if (hit("table.global", mouseX, mouseY)) {
                tableGlobal = !tableGlobal;
                return true;
            }
            if (hit("node.apply", mouseX, mouseY)) {
                applyNode();
                return true;
            }
            if (hit("node.save", mouseX, mouseY)) {
                saveTree();
                return true;
            }
            if (hit("table.save", mouseX, mouseY)) {
                saveTableFields();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (picker.isOpen()) {
            picker.mouseScrolled(mouseX, mouseY, delta);
            return true;
        }
        computeLayout();
        if (dropdownOpen) {
            int max = Math.max(0, ClientLootConfigState.rows().size() - DROPDOWN_ROWS);
            dropdownScroll = clamp(dropdownScroll - (int) Math.signum(delta), 0, max);
            return true;
        }
        if (DnConfigChrome.inRect(mouseX, mouseY, treeX, treeY, treeW + SCROLLBAR_W + 4, treeH)) {
            List<LootTreeEdit.FlatNode> rows = visibleFlat();
            int max = Math.max(0, rows.size() * ROW_H - treeH);
            treeScroll = clamp(treeScroll - (int) Math.signum(delta) * ROW_H * 3, 0, max);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingTreeScroll) {
            scrollTreeFromMouse(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingTreeScroll = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (picker.isOpen()) {
            picker.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (newTableOpen) {
                closeNewTableDialog();
                return true;
            }
            if (dropdownOpen) {
                dropdownOpen = false;
                confirmDelete = false;
                return true;
            }
            DnHubScreen.open();
            return true;
        }
        if (newTableOpen && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            createTable();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (picker.isOpen()) {
            picker.charTyped(codePoint, modifiers);
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    // ================================================================ 交互动作

    private boolean hit(String key, double mouseX, double mouseY) {
        int[] r = hits.get(key);
        return r != null && DnConfigChrome.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3]);
    }

    private void handleTreeClick(double mouseX, double mouseY) {
        List<LootTreeEdit.FlatNode> rows = visibleFlat();
        int idx = (int) ((mouseY - treeY + treeScroll) / ROW_H);
        if (idx < 0 || idx >= rows.size()) {
            return;
        }
        LootTreeEdit.FlatNode fn = rows.get(idx);
        int arrowX = treeX + 3 + Math.min(fn.depth(), 8) * INDENT;
        if (fn.node() instanceof LootCollection && mouseX >= arrowX - 2 && mouseX <= arrowX + 12) {
            String key = pathKey(fn.path());
            if (!collapsed.remove(key)) {
                collapsed.add(key);
            }
            return;
        }
        List<Integer> p = new ArrayList<>(fn.path());
        if (selectedPath != null && selectedPath.equals(p)) {
            selectedPath = null;
        } else {
            selectedPath = p;
        }
        rebuildFields();
    }

    private void handleDropdownClick(double mouseX, double mouseY) {
        List<S2CLootTablesPacket.Row> rows = ClientLootConfigState.rows();
        if (mouseX >= dropX && mouseX < dropX + dropW) {
            if (mouseY >= dropRowTop && mouseY < dropRowTop + dropShown * DROPDOWN_ROW_H) {
                int idx = (int) ((mouseY - dropRowTop) / DROPDOWN_ROW_H) + dropdownScroll;
                if (idx >= 0 && idx < rows.size()) {
                    selectTableInternal(rows.get(idx).tableId());
                    return;
                }
            }
            if (mouseY >= dropNewY && mouseY < dropNewY + DROPDOWN_ROW_H) {
                openNewTableDialog();
                return;
            }
            if (mouseY >= dropDelY && mouseY < dropDelY + DROPDOWN_ROW_H) {
                deleteTable();
                return;
            }
        }
        dropdownOpen = false;
        confirmDelete = false;
    }

    private void openNewTableDialog() {
        newTableOpen = true;
        dropdownOpen = false;
        confirmDelete = false;
        rebuildFields();
    }

    private void closeNewTableDialog() {
        newTableOpen = false;
        rebuildFields();
    }

    private void createTable() {
        EditBox box = boxes.get("new_id");
        String id = box == null ? "" : box.getValue().trim().toLowerCase(Locale.ROOT);
        if (id.isEmpty() || !id.matches("[a-z0-9_]{1,32}")) {
            setStatus(lbl("gui.dn.loot.err_bad_id", "表 id 只能用小写字母、数字、下划线（1~32 位）"), DnTokens.DANGER);
            return;
        }
        PacketHandler.sendToServer(C2SLootTableEditPacket.create(id));
        wantedTable = id;
        newTableOpen = false;
        setStatus(String.format(lbl("gui.dn.loot.sent_create", "已请求新建表 %s"), id), DnTokens.SUCCESS);
        rebuildFields();
    }

    private void deleteTable() {
        if (selectedTable.isEmpty()) {
            dropdownOpen = false;
            return;
        }
        if (!confirmDelete) {
            confirmDelete = true;
            return;
        }
        String id = selectedTable;
        PacketHandler.sendToServer(C2SLootTableEditPacket.delete(id));
        confirmDelete = false;
        dropdownOpen = false;
        selectedTable = "";
        draftTable = "";
        loadedJson = null;
        requestedDetail = "";
        roots = List.of();
        selectedPath = null;
        dirty = false;
        setStatus(String.format(lbl("gui.dn.loot.sent_delete", "已请求删除表 %s"), id), DnTokens.SUCCESS);
        rebuildFields();
    }

    private void refresh() {
        PacketHandler.sendToServer(new C2SLootConfigRequestPacket());
        requestedDetail = "";
        setStatus(lbl("gui.dn.loot.refreshing", "正在重新拉取表清单…"), DnTokens.TEXT_SECONDARY);
    }

    private void addNode(String kind) {
        if (selectedTable.isEmpty() || !ClientLootConfigState.hasDetail(selectedTable)) {
            setStatus(lbl("gui.dn.loot.err_no_table", "先选一张表"), DnTokens.DANGER);
            return;
        }
        List<Integer> parent = new ArrayList<>();
        LootNode node = selectedNode();
        if (node instanceof LootCollection && selectedPath != null) {
            parent = new ArrayList<>(selectedPath);
        }
        int index = parent.isEmpty() ? roots.size()
                : ((LootCollection) nodeAt(roots, parent)).lootList().size();
        LootNode child = switch (kind) {
            case "item" -> LootEntry.item("minecraft:bread", 1, 1, 100.0D);
            case "command" -> LootEntry.command("say hi", 5.0D);
            case "currency" -> LootEntry.currency(50L, 200L, 10.0D);
            default -> new LootCollection("collection", 100.0D, 1, 1, false, List.of());
        };
        roots = LootTreeEdit.addChild(roots, parent, child);
        collapsed.remove(pathKey(parent));
        List<Integer> path = new ArrayList<>(parent);
        path.add(index);
        selectedPath = path;
        dirty = true;
        rebuildFields();
        setStatus(lbl("gui.dn.loot.added", "已添加节点，改完后点「保存条目」"), DnTokens.TEXT_SECONDARY);
    }

    private void removeSelected() {
        if (selectedPath == null || selectedTable.isEmpty()) {
            return;
        }
        roots = LootTreeEdit.remove(roots, selectedPath);
        List<Integer> parent = new ArrayList<>(selectedPath.subList(0, selectedPath.size() - 1));
        selectedPath = parent.isEmpty() ? null : parent;
        dirty = true;
        rebuildFields();
        setStatus(lbl("gui.dn.loot.removed", "已从本地草稿删除，记得点「保存条目」"), DnTokens.TEXT_SECONDARY);
    }

    private boolean applyNode() {
        LootNode node = selectedNode();
        if (node == null) {
            return true;
        }
        boolean[] bad = {false};
        if (node instanceof LootCollection c) {
            String name = readText("c_name", c.name()).trim();
            double prob = readDouble("c_prob", c.probability(), bad);
            int min = readInt("c_min", c.minLoots(), bad);
            int max = readInt("c_max", c.maxLoots(), bad);
            if (bad[0]) {
                setStatus(lbl("gui.dn.loot.err_number", "有数字不合法，未应用"), DnTokens.DANGER);
                return false;
            }
            if (name.isEmpty()) {
                name = c.name();
            }
            replaceSelected(new LootCollection(name, prob, min, max, collRollForEach, c.lootList()));
            setStatus(lbl("gui.dn.loot.applied", "已应用到本地草稿，记得点「保存条目」"), DnTokens.TEXT_SECONDARY);
            return true;
        }
        if (node instanceof LootEntry e) {
            double prob = readDouble("e_prob", e.probability(), bad);
            String itemId = e.itemId();
            String nbt = e.nbt();
            String cmd = e.command();
            int cmin = e.countMin();
            int cmax = e.countMax();
            long amin = e.amountMin();
            long amax = e.amountMax();
            List<String> lore = e.lore();
            String name = e.name();
            boolean tiered = e.tiered();
            boolean autoEnchant = e.autoEnchant();
            boolean generateName = e.generateName();
            switch (e.kind()) {
                case ITEM -> {
                    itemId = readText("e_item", e.itemId() == null ? "" : e.itemId()).trim();
                    cmin = readInt("e_count_min", e.countMin(), bad);
                    cmax = readInt("e_count_max", e.countMax(), bad);
                    String n = readText("e_nbt", e.nbt() == null ? "" : e.nbt()).trim();
                    nbt = n.isEmpty() ? null : n;
                    name = blankToNull(readText("e_name", e.name() == null ? "" : e.name()));
                    lore = parseLore(readText("e_lore", String.join(" | ", e.lore())));
                    tiered = entryTiered;
                    autoEnchant = entryAutoEnchant;
                    generateName = entryGenerateName;
                }
                case CURRENCY -> {
                    amin = readLong("e_amt_min", e.amountMin(), bad);
                    amax = readLong("e_amt_max", e.amountMax(), bad);
                    name = blankToNull(readText("e_name", e.name() == null ? "" : e.name()));
                }
                case COMMAND -> {
                    cmd = readText("e_cmd", e.command() == null ? "" : e.command()).trim();
                    name = blankToNull(readText("e_name", e.name() == null ? "" : e.name()));
                }
            }
            if (bad[0]) {
                setStatus(lbl("gui.dn.loot.err_number", "有数字不合法，未应用"), DnTokens.DANGER);
                return false;
            }
            if (e.kind() == LootEntry.Kind.ITEM && (itemId == null || itemId.isEmpty())) {
                setStatus(lbl("gui.dn.loot.err_item", "物品 id 不能为空"), DnTokens.DANGER);
                return false;
            }
            if (e.kind() == LootEntry.Kind.COMMAND && (cmd == null || cmd.isEmpty())) {
                setStatus(lbl("gui.dn.loot.err_command", "命令不能为空"), DnTokens.DANGER);
                return false;
            }
            replaceSelected(new LootEntry(e.id(), e.kind(), prob, itemId, cmin, cmax, cmd,
                    amin, amax, nbt, name, lore, tiered, autoEnchant, generateName));
            setStatus(lbl("gui.dn.loot.applied", "已应用到本地草稿，记得点「保存条目」"), DnTokens.TEXT_SECONDARY);
            return true;
        }
        return true;
    }

    private void replaceSelected(LootNode updated) {
        if (selectedPath == null) {
            return;
        }
        roots = LootTreeEdit.replace(roots, selectedPath, updated);
        dirty = true;
        rebuildFields();
    }

    private void saveTree() {
        if (selectedTable.isEmpty()) {
            setStatus(lbl("gui.dn.loot.err_no_table", "先选一张表"), DnTokens.DANGER);
            return;
        }
        if (selectedNode() != null && !applyNode()) {
            return;
        }
        String json = LootTreeEdit.toJson(roots).toString();
        PacketHandler.sendToServer(new C2SSetLootTableLootListPacket(selectedTable, json));
        dirty = false;
        loadedJson = json;
        setStatus(lbl("gui.dn.loot.saved_tree", "已发送条目树保存，等待服务器回包"), DnTokens.SUCCESS);
    }

    private void saveTableFields() {
        if (selectedTable.isEmpty()) {
            return;
        }
        boolean[] bad = {false};
        String name = readText("t_name", "").trim();
        long reset = readLong("t_reset", 0L, bad);
        if (bad[0]) {
            setStatus(lbl("gui.dn.loot.err_number", "有数字不合法，未应用"), DnTokens.DANGER);
            return;
        }
        String autoBind = readText("t_autobind", "").trim();
        for (String part : autoBind.split("[,，;；\\n\\r]+")) {
            if (!part.isBlank() && LootTable.normalizeBindTarget(part) == null) {
                setStatus(lbl("gui.dn.loot.err_autobind", "自动绑定里有不合法的方块 id"), DnTokens.DANGER);
                return;
            }
        }
        long seconds = "time".equals(tableResetMode)
                ? Math.max(0L, Math.min(reset, 86_400L)) : 0L;
        PacketHandler.sendToServer(new C2SSetLootTableFieldsPacket(
                selectedTable, name, seconds, tableResetMode, tableGlobal, autoBind));
        setStatus(lbl("gui.dn.loot.saved_table", "已发送表设置保存，等待服务器回包"), DnTokens.SUCCESS);
    }

    private void applyPickedItem(String itemId, String nbt) {
        EditBox itemBox = boxes.get("e_item");
        if (itemBox != null) {
            itemBox.setValue(itemId == null ? "" : itemId);
        }
        EditBox nbtBox = boxes.get("e_nbt");
        if (nbtBox != null) {
            nbtBox.setValue(nbt == null ? "" : nbt);
        }
    }

    private void scrollTreeFromMouse(double mouseY) {
        List<LootTreeEdit.FlatNode> rows = visibleFlat();
        int max = Math.max(0, rows.size() * ROW_H - treeH);
        if (max <= 0) {
            treeScroll = 0;
            return;
        }
        float ratio = (float) ((mouseY - treeY - 8.0D) / Math.max(1.0D, treeH - 16.0D));
        treeScroll = clamp((int) (ratio * max), 0, max);
    }

    // ================================================================ 工具

    private static String lbl(String key, String fallback) {
        return DnConfigChrome.text(key, fallback);
    }

    private static String fmt(double v) {
        if (v == Math.rint(v)) {
            return Long.toString((long) v);
        }
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private String readText(String key, String fallback) {
        EditBox box = boxes.get(key);
        return box == null ? fallback : box.getValue();
    }

    private int readInt(String key, int fallback, boolean[] bad) {
        EditBox box = boxes.get(key);
        if (box == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(box.getValue().trim());
        } catch (Exception e) {
            bad[0] = true;
            return fallback;
        }
    }

    private long readLong(String key, long fallback, boolean[] bad) {
        EditBox box = boxes.get(key);
        if (box == null) {
            return fallback;
        }
        try {
            return Long.parseLong(box.getValue().trim());
        } catch (Exception e) {
            bad[0] = true;
            return fallback;
        }
    }

    private double readDouble(String key, double fallback, boolean[] bad) {
        EditBox box = boxes.get(key);
        if (box == null) {
            return fallback;
        }
        try {
            return Double.parseDouble(box.getValue().trim());
        } catch (Exception e) {
            bad[0] = true;
            return fallback;
        }
    }

    private static String blankToNull(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value.trim();
    }

    private static List<String> parseLore(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String line : raw.split("\\|")) {
            String t = line.trim();
            if (!t.isEmpty()) {
                out.add(t);
                if (out.size() >= LootEntry.MAX_LORE) {
                    break;
                }
            }
        }
        return out;
    }

    private LootNode selectedNode() {
        if (selectedPath == null) {
            return null;
        }
        return nodeAt(roots, selectedPath);
    }

    private static LootNode nodeAt(List<LootNode> roots, List<Integer> path) {
        LootNode cur = null;
        List<LootNode> layer = roots;
        for (int idx : path) {
            if (layer == null || idx < 0 || idx >= layer.size()) {
                return null;
            }
            cur = layer.get(idx);
            layer = cur instanceof LootCollection c ? c.lootList() : null;
        }
        return cur;
    }

    private S2CLootTablesPacket.Row selectedRow() {
        return selectedTable.isEmpty() ? null : ClientLootConfigState.find(selectedTable);
    }

    private List<LootTreeEdit.FlatNode> visibleFlat() {
        List<LootTreeEdit.FlatNode> all = LootTreeEdit.flatten(roots);
        if (collapsed.isEmpty()) {
            return all;
        }
        List<LootTreeEdit.FlatNode> out = new ArrayList<>();
        for (LootTreeEdit.FlatNode fn : all) {
            List<Integer> p = fn.path();
            boolean hidden = false;
            for (int i = 0; i < p.size() - 1; i++) {
                if (collapsed.contains(pathKey(p.subList(0, i + 1)))) {
                    hidden = true;
                    break;
                }
            }
            if (!hidden) {
                out.add(fn);
            }
        }
        return out;
    }

    private static String pathKey(List<Integer> path) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < path.size(); i++) {
            if (i > 0) {
                sb.append('.');
            }
            sb.append(path.get(i));
        }
        return sb.toString();
    }

    private ItemStack iconFor(String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return ItemStack.EMPTY;
        }
        try {
            ResourceLocation rl = ResourceLocation.tryParse(itemId);
            if (rl == null) {
                return ItemStack.EMPTY;
            }
            Item item = ForgeRegistries.ITEMS.getValue(rl);
            return item == null ? ItemStack.EMPTY : new ItemStack(item);
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    private static int nodeColor(LootNode node) {
        if (node instanceof LootCollection) {
            return DnTokens.ACCENT;
        }
        LootEntry e = (LootEntry) node;
        return switch (e.kind()) {
            case ITEM -> DnTokens.QUALITY_UNCOMMON;
            case CURRENCY -> DnTokens.QUALITY_LEGENDARY;
            case COMMAND -> DnTokens.QUALITY_EPIC;
        };
    }

    private static String kindLabel(LootEntry e) {
        return switch (e.kind()) {
            case ITEM -> lbl("msg.dn.config.loot.kind.item", "物品");
            case CURRENCY -> lbl("msg.dn.config.loot.kind.currency", "货币");
            case COMMAND -> lbl("msg.dn.config.loot.kind.command", "指令");
        };
    }

    private static String treeLabel(LootNode node) {
        if (node instanceof LootCollection c) {
            return lbl("msg.dn.config.loot.kind.collection", "集合") + " " + c.name();
        }
        LootEntry e = (LootEntry) node;
        return switch (e.kind()) {
            case ITEM -> lbl("msg.dn.config.loot.kind.item", "物品") + " " + (e.itemId() == null ? "" : e.itemId());
            case CURRENCY -> lbl("msg.dn.config.loot.kind.currency", "货币");
            case COMMAND -> lbl("msg.dn.config.loot.kind.command", "指令");
        };
    }

    private static String treeSummary(LootNode node) {
        if (node instanceof LootCollection c) {
            return fmt(c.probability()) + "% · " + c.minLoots() + "~" + c.maxLoots() + " 项";
        }
        LootEntry e = (LootEntry) node;
        String prob = fmt(e.probability()) + "%";
        return switch (e.kind()) {
            case ITEM -> prob + " · ×" + e.countMin() + (e.countMax() != e.countMin() ? "~" + e.countMax() : "");
            case CURRENCY -> prob + " · " + e.amountMin() + "~" + e.amountMax();
            case COMMAND -> {
                String cmd = e.command() == null ? "" : e.command();
                yield prob + " · " + (cmd.length() > 16 ? cmd.substring(0, 16) + "…" : cmd);
            }
        };
    }

    private void setStatus(String text, int color) {
        this.statusText = text == null ? "" : text;
        this.statusColor = color;
    }
}
