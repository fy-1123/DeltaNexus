package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.client.door.ClientDoorConfigState;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SDoorConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SDoorEditPacket;
import com.deltanexus.system.network.packet.S2CDoorConfigPacket;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 门禁配置全屏页（17 期重构：与特勤处同款子标签「受管门」「门禁卡」，左右 master-detail）。
 *
 * <p>左侧搜索 + 列表，右侧属性/详情；所有增删改都发 {@link C2SDoorEditPacket}，
 * 客户端不自行改列表，等服务器回 {@code S2CDoorConfigPacket} 刷新
 * {@link ClientDoorConfigState}。ESC 先关弹窗/录入表单，否则回设置页。</p>
 */
public class DnDoorConfigScreen extends Screen implements DnScreenFeedback {

    // ================================================================ 几何

    private static final int PAD = 8;
    private static final int GAP = 8;
    private static final int ROW_H = 20;
    private static final int FIELD_H = 14;
    private static final int BTN_H = 18;
    private static final int STATUS_H = 14;
    private static final int SCROLLBAR_W = 6;
    private static final int LABEL_W = 64;
    private static final int CHIP_H = 14;
    private static final int PICK_W = 66;
    private static final int TOOL_BTN_W = 84;

    private static final int PAGE_DOORS = 0;
    private static final int PAGE_CARDS = 1;
    private static final String[] CARD_KINDS = {"permanent", "once", "durable"};

    // ================================================================ 状态

    private int page = PAGE_DOORS;
    private int renderedVersion = -1;
    private int doorScroll;
    private int cardScroll;
    private boolean draggingBar;
    private int dragStartY;
    private int dragStartScroll;
    private String selectedDoorKey = "";
    private String selectedCardId = "";
    private String doorSearch = "";
    private String cardSearch = "";
    private String statusText = "";
    private int statusColor = DnTokens.TEXT_SECONDARY;
    private boolean confirmDeleteDoor;
    private boolean confirmDeleteCard;
    private boolean addDoorOpen;
    private String addCustom = "";
    private boolean addOnce;
    private final Set<String> addCards = new LinkedHashSet<>();

    /** 卡定义编辑草稿（选中某张卡或新建卡时装入）。 */
    private String draftCardId = "";
    private String draftCardName = "";
    private String draftCardUses = "1";
    private String draftCardItem = "";
    private String draftKind = "permanent";

    private final Map<String, EditBox> boxes = new LinkedHashMap<>();
    private final Map<String, int[]> fieldRects = new LinkedHashMap<>();
    private final Map<String, String> fieldLabels = new LinkedHashMap<>();
    private final Map<String, int[]> hits = new LinkedHashMap<>();

    private final ItemPickerDialog picker = new ItemPickerDialog(this,
            Component.translatable("gui.dn.door.card.pick_item"), this::applyPickedItem);

    // 布局
    private int top;
    private int leftX;
    private int leftY;
    private int leftW;
    private int leftH;
    private int rightX;
    private int rightY;
    private int rightW;
    private int rightH;
    private int listX;
    private int listY;
    private int listW;
    private int listH;
    private int rx;
    private int rw;
    private int dialogX;
    private int dialogY;
    private int dialogW;
    private int dialogH;
    private int dialogChipTop;

    private DnDoorConfigScreen(int page) {
        super(Component.translatable("gui.dn.door.title"));
        this.page = page == PAGE_CARDS ? PAGE_CARDS : PAGE_DOORS;
    }

    /** 打开本界面（默认「受管门」页）。 */
    public static void open() {
        open(PAGE_DOORS);
    }

    /** 打开本界面并定位到指定页：0=受管门，1=门禁卡。 */
    public static void open(int page) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        minecraft.setScreen(new DnDoorConfigScreen(page));
    }

    // ================================================================ 生命周期

    @Override
    protected void init() {
        DnShellNav.requestAdmin();
        PacketHandler.sendToServer(new C2SDoorConfigRequestPacket());
        this.renderedVersion = -1;
        this.rebuildFields();
    }

    @Override
    public void tick() {
        if (ClientDoorConfigState.version() != this.renderedVersion) {
            this.renderedVersion = ClientDoorConfigState.version();
            this.syncSelection();
            this.rebuildFields();
        }
    }

    private void syncSelection() {
        if (!this.selectedDoorKey.isEmpty() && ClientDoorConfigState.door(this.selectedDoorKey) == null) {
            this.selectedDoorKey = "";
            this.confirmDeleteDoor = false;
        }
        if (!this.selectedCardId.isEmpty() && ClientDoorConfigState.card(this.selectedCardId) == null) {
            this.selectedCardId = "";
            this.clearCardDraft();
            this.confirmDeleteCard = false;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ================================================================ 草稿

    private void loadCardDraft(S2CDoorConfigPacket.CardRow row) {
        this.draftCardId = row.id();
        this.draftCardName = row.displayName();
        this.draftCardUses = Integer.toString(Math.max(1, row.uses()));
        this.draftCardItem = row.itemId();
        this.draftKind = kindOrDefault(row.kind());
    }

    private void clearCardDraft() {
        this.draftCardId = "";
        this.draftCardName = "";
        this.draftCardUses = "1";
        this.draftCardItem = "";
        this.draftKind = "permanent";
    }

    private static String kindOrDefault(String kind) {
        for (String k : CARD_KINDS) {
            if (k.equals(kind)) {
                return kind;
            }
        }
        return "permanent";
    }

    // ================================================================ 字段与布局

    private void rebuildFields() {
        for (EditBox box : new ArrayList<>(this.boxes.values())) {
            this.removeWidget(box);
        }
        this.boxes.clear();
        this.computeLayout();
        this.buildBoxes();
    }

    private void computeLayout() {
        this.hits.clear();
        this.fieldRects.clear();
        this.fieldLabels.clear();
        this.top = DnShellNav.barHeight() + DnShellNav.subBarHeight();
        int contentTop = this.top + 6;
        int contentBottom = this.height - STATUS_H - 2;
        this.leftX = PAD;
        this.leftY = contentTop;
        this.leftW = Math.max(240, Math.min(460, (int) ((this.width - PAD * 2 - GAP) * 0.38)));
        this.leftH = Math.max(60, contentBottom - this.leftY);
        this.rightX = this.leftX + this.leftW + GAP;
        this.rightY = this.leftY;
        this.rightW = Math.max(220, this.width - this.rightX - PAD);
        this.rightH = this.leftH;
        this.rx = this.rightX + 10;
        this.rw = Math.max(120, this.rightW - 20);

        this.listX = this.leftX + 8;
        this.listY = this.leftY + 32;
        this.listW = Math.max(60, this.leftW - 16 - SCROLLBAR_W);
        this.listH = Math.max(30, this.leftH - 32 - 8);

        int searchW = Math.max(40, this.leftW - 16 - TOOL_BTN_W - 6);
        if (this.page == PAGE_DOORS) {
            this.addSearchField("door.search", this.leftX + 8, this.leftY + 8, searchW);
            this.hits.put("door.add", new int[]{this.leftX + this.leftW - 8 - TOOL_BTN_W, this.leftY + 6,
                    TOOL_BTN_W, BTN_H});
            this.layoutDoorDetail();
        } else {
            this.addSearchField("card.search", this.leftX + 8, this.leftY + 8, searchW);
            this.hits.put("card.add", new int[]{this.leftX + this.leftW - 8 - TOOL_BTN_W, this.leftY + 6,
                    TOOL_BTN_W, BTN_H});
            this.layoutCardDetail();
        }
        if (this.page == PAGE_DOORS && this.addDoorOpen) {
            this.layoutAddDialog();
        }
    }

    private void addSearchField(String key, int x, int y, int w) {
        this.fieldRects.put(key, new int[]{x, y, w, FIELD_H});
        this.fieldLabels.put(key, "");
    }

    private void addField(String key, String label, int y) {
        this.fieldRects.put(key, new int[]{this.rx + LABEL_W, y, Math.max(30, this.rw - LABEL_W), FIELD_H});
        this.fieldLabels.put(key, label);
    }

    private void layoutDoorDetail() {
        S2CDoorConfigPacket.DoorRow row = this.selectedDoor();
        if (row == null) {
            return;
        }
        int y = this.rightY + 68;
        int x = this.rx;
        for (String id : this.cardIdUnion(row.cards())) {
            int w = Math.min(this.rw, this.font.width(id) + 26);
            if (x > this.rx && x + w > this.rx + this.rw) {
                x = this.rx;
                y += CHIP_H + 4;
            }
            this.hits.put("door.chip:" + id, new int[]{x, y, w, CHIP_H});
            x += w + 4;
        }
        int rows = y > this.rightY + 68 ? (y - this.rightY - 68) / (CHIP_H + 4) + 1 : 1;
        y = this.rightY + 68 + rows * (CHIP_H + 4) + 4;
        this.hits.put("door.once", new int[]{this.rx, y, this.rw, 14});
        y += 24;
        this.hits.put("door.delete", new int[]{this.rx, y, Math.min(150, this.rw), BTN_H});
    }

    /** 可选的卡 id：先卡定义表，再补上门上已绑但定义已丢的 id。 */
    private List<String> cardIdUnion(List<String> bound) {
        Set<String> out = new LinkedHashSet<>();
        for (S2CDoorConfigPacket.CardRow def : ClientDoorConfigState.cards()) {
            out.add(def.id());
        }
        out.addAll(bound);
        return new ArrayList<>(out);
    }

    private void layoutCardDetail() {
        int y = this.rightY + 26;
        this.addField("card.id", lbl("gui.dn.door.card.id", "卡 id"), y);
        y += 18;
        this.addField("card.name", lbl("gui.dn.door.card.name", "显示名"), y);
        y += 18;
        int kw = Math.max(48, (this.rw - 8) / 3);
        this.hits.put("kind.permanent", new int[]{this.rx, y, kw, BTN_H});
        this.hits.put("kind.once", new int[]{this.rx + kw + 4, y, kw, BTN_H});
        this.hits.put("kind.durable", new int[]{this.rx + (kw + 4) * 2, y, Math.max(40, this.rw - (kw + 4) * 2),
                BTN_H});
        y += BTN_H + 6;
        if ("durable".equals(this.draftKind)) {
            this.addField("card.uses", lbl("gui.dn.door.card.uses", "耐久"), y);
        } else {
            this.hits.put("kind.uses.hint", new int[]{this.rx, y, this.rw, FIELD_H});
        }
        y += FIELD_H + 4;
        this.addField("card.item", lbl("gui.dn.door.card.item", "外壳物品"), y);
        int[] ir = this.fieldRects.get("card.item");
        ir[2] = Math.max(30, ir[2] - PICK_W - 4);
        this.hits.put("card.pick", new int[]{ir[0] + ir[2] + 4, ir[1], PICK_W, FIELD_H});
        y += FIELD_H + 8;
        int bw = (this.rw - 6) / 2;
        this.hits.put("card.save", new int[]{this.rx, y, bw, BTN_H});
        this.hits.put("card.give", new int[]{this.rx + bw + 6, y, Math.max(40, this.rw - bw - 6), BTN_H});
        y += BTN_H + 6;
        this.hits.put("card.delete", new int[]{this.rx, y, Math.min(150, this.rw), BTN_H});
    }

    private void layoutAddDialog() {
        this.dialogW = Math.min(460, this.width - 40);
        this.dialogChipTop = 44;
        int x = 14;
        int rows = 0;
        for (S2CDoorConfigPacket.CardRow def : ClientDoorConfigState.cards()) {
            int w = Math.min(this.dialogW - 28, this.font.width(def.id()) + 26);
            if (x > 14 && x + w > this.dialogW - 14) {
                x = 14;
                rows++;
            }
            x += w + 4;
        }
        if (x > 14) {
            rows++;
        }
        int contentRows = Math.max(1, rows);
        int customY = this.dialogChipTop + contentRows * (CHIP_H + 4) + 4;
        int onceY = customY + FIELD_H + 6;
        int btnY = onceY + 22;
        this.dialogH = btnY + BTN_H + 8;
        this.dialogX = (this.width - this.dialogW) / 2;
        this.dialogY = (this.height - this.dialogH) / 2;
        this.fieldRects.put("add.custom", new int[]{this.dialogX + 14 + LABEL_W, this.dialogY + customY,
                Math.max(40, this.dialogW - 28 - LABEL_W - 66), FIELD_H});
        this.fieldLabels.put("add.custom", lbl("gui.dn.door.add.custom", "手填卡 id"));
        this.hits.put("add.custom.add", new int[]{this.dialogX + this.dialogW - 14 - 60,
                this.dialogY + customY - 2, 60, BTN_H});
        this.hits.put("add.once", new int[]{this.dialogX + 14, this.dialogY + onceY, this.dialogW - 28, 14});
        this.hits.put("add.confirm", new int[]{this.dialogX + this.dialogW - 14 - 70,
                this.dialogY + btnY, 70, BTN_H});
        this.hits.put("add.cancel", new int[]{this.dialogX + this.dialogW - 14 - 70 - 6 - 70,
                this.dialogY + btnY, 70, BTN_H});
        x = 14;
        int y = this.dialogChipTop;
        for (S2CDoorConfigPacket.CardRow def : ClientDoorConfigState.cards()) {
            int w = Math.min(this.dialogW - 28, this.font.width(def.id()) + 26);
            if (x > 14 && x + w > this.dialogW - 14) {
                x = 14;
                y += CHIP_H + 4;
            }
            this.hits.put("add.chip:" + def.id(), new int[]{this.dialogX + x, this.dialogY + y, w, CHIP_H});
            x += w + 4;
        }
    }

    private void buildBoxes() {
        boolean dialogLayer = this.page == PAGE_DOORS && this.addDoorOpen;
        for (Map.Entry<String, int[]> en : this.fieldRects.entrySet()) {
            String key = en.getKey();
            boolean isDialogField = key.startsWith("add.");
            if (dialogLayer != isDialogField && !isDialogField) {
                // 录入表单打开时，底下的页面输入框不建（避免盖到弹窗上）；页面上没有 add.* 字段
                if (dialogLayer) {
                    continue;
                }
            }
            if (!dialogLayer && isDialogField) {
                continue;
            }
            int[] r = en.getValue();
            EditBox box = new EditBox(this.font, r[0], r[1], r[2], FIELD_H, Component.empty());
            box.setBordered(false);
            box.setMaxLength(maxLen(key));
            box.setValue(initialValue(key));
            box.setTextColor(DnTokens.TEXT_PRIMARY);
            box.setTextColorUneditable(DnTokens.TEXT_FAINT);
            box.setResponder(v -> this.onFieldChanged(key, v));
            this.addRenderableWidget(box);
            this.boxes.put(key, box);
        }
    }

    private static int maxLen(String key) {
        return switch (key) {
            case "card.item" -> 128;
            case "card.id", "card.name", "card.search", "door.search", "add.custom" -> 64;
            case "card.uses" -> 6;
            default -> 64;
        };
    }

    private String initialValue(String key) {
        return switch (key) {
            case "door.search" -> this.doorSearch;
            case "card.search" -> this.cardSearch;
            case "add.custom" -> this.addCustom;
            case "card.id" -> this.selectedCardId.isEmpty() ? "" : this.draftCardId;
            case "card.name" -> this.draftCardName;
            case "card.uses" -> this.draftCardUses;
            case "card.item" -> this.draftCardItem;
            default -> "";
        };
    }

    private void onFieldChanged(String key, String value) {
        switch (key) {
            case "door.search" -> {
                this.doorSearch = value == null ? "" : value;
                this.doorScroll = 0;
            }
            case "card.search" -> {
                this.cardSearch = value == null ? "" : value;
                this.cardScroll = 0;
            }
            case "add.custom" -> this.addCustom = value == null ? "" : value;
            case "card.id" -> this.draftCardId = value == null ? "" : value;
            case "card.name" -> this.draftCardName = value == null ? "" : value;
            case "card.uses" -> this.draftCardUses = value == null ? "" : value;
            case "card.item" -> this.draftCardItem = value == null ? "" : value;
            default -> {
            }
        }
    }

    // ================================================================ 数据

    private S2CDoorConfigPacket.DoorRow selectedDoor() {
        return this.selectedDoorKey.isEmpty() ? null : ClientDoorConfigState.door(this.selectedDoorKey);
    }

    private S2CDoorConfigPacket.CardRow selectedCard() {
        return this.selectedCardId.isEmpty() ? null : ClientDoorConfigState.card(this.selectedCardId);
    }

    private List<S2CDoorConfigPacket.DoorRow> filteredDoors() {
        List<S2CDoorConfigPacket.DoorRow> out = new ArrayList<>();
        String q = this.doorSearch.trim().toLowerCase(Locale.ROOT);
        for (S2CDoorConfigPacket.DoorRow row : ClientDoorConfigState.doors()) {
            if (q.isEmpty() || doorMatches(row, q)) {
                out.add(row);
            }
        }
        return out;
    }

    private static boolean doorMatches(S2CDoorConfigPacket.DoorRow row, String q) {
        if (row.dimension().toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        if ((row.x() + "," + row.y() + "," + row.z()).contains(q)
                || (row.x() + " " + row.y() + " " + row.z()).contains(q)) {
            return true;
        }
        for (String card : row.cards()) {
            if (card.toLowerCase(Locale.ROOT).contains(q)) {
                return true;
            }
        }
        return false;
    }

    private List<S2CDoorConfigPacket.CardRow> filteredCards() {
        List<S2CDoorConfigPacket.CardRow> out = new ArrayList<>();
        String q = this.cardSearch.trim().toLowerCase(Locale.ROOT);
        for (S2CDoorConfigPacket.CardRow row : ClientDoorConfigState.cards()) {
            if (q.isEmpty() || row.id().toLowerCase(Locale.ROOT).contains(q)
                    || row.displayName().toLowerCase(Locale.ROOT).contains(q)
                    || row.itemId().toLowerCase(Locale.ROOT).contains(q)
                    || row.kind().toLowerCase(Locale.ROOT).contains(q)) {
                out.add(row);
            }
        }
        return out;
    }

    private int rowCount() {
        return this.page == PAGE_DOORS ? this.filteredDoors().size() : this.filteredCards().size();
    }

    private int maxScroll() {
        return Math.max(0, this.rowCount() * ROW_H - this.listH);
    }

    private boolean inList(double mouseX, double mouseY) {
        return mouseX >= this.listX && mouseX <= this.listX + this.listW + SCROLLBAR_W
                && mouseY >= this.listY && mouseY < this.listY + this.listH;
    }

    // ================================================================ 渲染

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        this.computeLayout();
        gg.fill(0, 0, this.width, this.height, DnTokens.BG_BASE);
        if (this.page == PAGE_DOORS) {
            this.renderDoors(gg, mouseX, mouseY);
            if (this.addDoorOpen) {
                this.renderAddDialog(gg, mouseX, mouseY);
            }
        } else {
            this.renderCards(gg, mouseX, mouseY);
        }
        String footer = this.statusText;
        int color = this.statusColor;
        if (footer.isEmpty()) {
            footer = this.page == PAGE_DOORS ? lbl("gui.dn.door.footer.doors", "点左边选中门，右侧切换卡 / 一次性 / 删除。")
                    : lbl("gui.dn.door.footer.cards", "点左边选中卡，右侧改定义；保存 / 发卡 / 删除都会发给服务端。");
            color = DnTokens.TEXT_FAINT;
        }
        DnUiTheme.drawString(gg, this.font, DnConfigChrome.ellipsize(this.font, footer, this.width - PAD * 2 - 8),
                PAD + 4, this.height - STATUS_H + 1, color);
        super.render(gg, mouseX, mouseY, partialTick);
        DnShellNav.render(gg, this.font, this.width, this, DnShellNav.SETTINGS, mouseX, mouseY);
        DnShellNav.renderSubBar(gg, this.font, this.width,
                this.page == PAGE_CARDS ? DnShellNav.SUB_CARDS : DnShellNav.SUB_DOORS, mouseX, mouseY);
        this.picker.render(gg, mouseX, mouseY);
    }

    private void renderDoors(GuiGraphics gg, int mouseX, int mouseY) {
        DnConfigChrome.glassPanel(gg, this.leftX, this.leftY, this.leftW, this.leftH);
        int[] sr = this.fieldRects.get("door.search");
        if (sr != null) {
            gg.fill(sr[0], sr[1], sr[0] + sr[2], sr[1] + sr[3], DnTokens.BG_RAISED);
            gg.renderOutline(sr[0], sr[1], sr[2], sr[3], DnTokens.BORDER_STRONG);
            if (this.doorSearch.isEmpty()) {
                DnUiTheme.drawString(gg, this.font,
                        DnConfigChrome.ellipsize(this.font, lbl("gui.dn.door.search.doors", "搜索门（维度 / 坐标 / 卡 id）"),
                                sr[2] - 6), sr[0] + 3, sr[1] + 3, DnTokens.TEXT_FAINT);
            }
        }
        this.drawHitButton(gg, "door.add", lbl("gui.dn.door.add_looked", "＋准星录入"), mouseX, mouseY, true, false);

        List<S2CDoorConfigPacket.DoorRow> rows = this.filteredDoors();
        int contentH = rows.size() * ROW_H;
        int max = Math.max(0, contentH - this.listH);
        if (this.doorScroll > max) {
            this.doorScroll = max;
        }
        if (rows.isEmpty()) {
            String msg = ClientDoorConfigState.received()
                    ? lbl("gui.dn.door.doors.empty", "还没有受管门，点「＋准星录入」登记一扇。")
                    : lbl("gui.dn.door.loading", "正在从服务端读取门禁配置…");
            DnUiTheme.drawString(gg, this.font, DnConfigChrome.ellipsize(this.font, msg, this.listW - 8),
                    this.listX + 4, this.listY + 6, DnTokens.TEXT_FAINT);
        } else {
            gg.enableScissor(this.listX, this.listY, this.listX + this.listW, this.listY + this.listH);
            try {
                for (int i = 0; i < rows.size(); i++) {
                    int ry = this.listY + i * ROW_H - this.doorScroll;
                    if (ry + ROW_H <= this.listY || ry >= this.listY + this.listH) {
                        continue;
                    }
                    this.renderDoorRow(gg, rows.get(i), ry, mouseX, mouseY);
                }
            } finally {
                gg.disableScissor();
            }
            DnConfigChrome.glassScrollbar(gg, this.listX + this.listW + 2, this.listY, this.listH,
                    contentH, this.doorScroll, this.draggingBar && this.page == PAGE_DOORS);
        }
        this.renderDoorDetail(gg, mouseX, mouseY);
    }

    private void renderDoorRow(GuiGraphics gg, S2CDoorConfigPacket.DoorRow row, int ry,
                               int mouseX, int mouseY) {
        boolean selected = row.key().equals(this.selectedDoorKey);
        boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, this.listX, ry, this.listW, ROW_H - 1);
        if (selected) {
            gg.fill(this.listX, ry, this.listX + this.listW, ry + ROW_H - 1, DnTokens.GLASS_CARD_SELECTED);
        } else if (hovered) {
            gg.fill(this.listX, ry, this.listX + this.listW, ry + ROW_H - 1, DnTokens.GLASS_CARD_HOVER);
        }
        String right = row.cards().size() + " " + lbl("gui.dn.door.cards_unit", "张卡")
                + (row.onceOnly() ? " · " + lbl("gui.dn.door.once.tag", "一次性") : "");
        int rwText = this.font.width(right);
        String where = shortDim(row.dimension()) + "  " + row.x() + "," + row.y() + "," + row.z();
        DnUiTheme.drawString(gg, this.font,
                DnConfigChrome.ellipsize(this.font, where, Math.max(20, this.listW - rwText - 14)),
                this.listX + 4, ry + 6, selected ? DnTokens.ACCENT_BRIGHT : DnTokens.TEXT_PRIMARY);
        DnUiTheme.drawString(gg, this.font, right, this.listX + this.listW - rwText - 4, ry + 6,
                DnTokens.TEXT_MUTED);
    }

    private void renderDoorDetail(GuiGraphics gg, int mouseX, int mouseY) {
        DnConfigChrome.glassPanel(gg, this.rightX, this.rightY, this.rightW, this.rightH);
        S2CDoorConfigPacket.DoorRow row = this.selectedDoor();
        if (row == null) {
            DnUiTheme.drawString(gg, this.font, lbl("gui.dn.door.select_door", "从左边选一扇门查看 / 编辑。"),
                    this.rx, this.rightY + 12, DnTokens.TEXT_FAINT);
            return;
        }
        DnUiTheme.drawString(gg, this.font, lbl("gui.dn.door.detail.pos", "位置"),
                this.rx, this.rightY + 8, DnTokens.TEXT_MUTED);
        DnUiTheme.drawString(gg, this.font, DnConfigChrome.ellipsize(this.font, row.dimension(), this.rw),
                this.rx, this.rightY + 22, DnTokens.TEXT_PRIMARY);
        DnUiTheme.drawString(gg, this.font, row.x() + ", " + row.y() + ", " + row.z(),
                this.rx, this.rightY + 36, DnTokens.TEXT_PRIMARY);
        DnUiTheme.drawString(gg, this.font, lbl("gui.dn.door.detail.cards", "门禁卡（点击切换）"),
                this.rx, this.rightY + 54, DnTokens.TEXT_MUTED);
        List<String> ids = this.cardIdUnion(row.cards());
        if (ids.isEmpty()) {
            DnUiTheme.drawString(gg, this.font, lbl("gui.dn.door.hint.no_cards", "还没有卡定义，先去「门禁卡」新建一张。"),
                    this.rx, this.rightY + 70, DnTokens.TEXT_FAINT);
        }
        for (String id : ids) {
            int[] r = this.hits.get("door.chip:" + id);
            if (r == null) {
                continue;
            }
            boolean active = row.cards().contains(id);
            boolean hover = DnConfigChrome.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3]);
            this.drawChip(gg, id, r, active, hover, true);
        }
        this.drawToggleRow(gg, mouseX, mouseY, "door.once", row.onceOnly(),
                lbl("gui.dn.door.detail.once", "只用一次性卡"));
        String delLabel = this.confirmDeleteDoor ? lbl("gui.dn.door.detail.delete_confirm", "再点一次确认删除受管门")
                : lbl("gui.dn.door.detail.delete", "删除受管门");
        this.drawHitButton(gg, "door.delete", delLabel, mouseX, mouseY, true, true);
    }

    private void renderCards(GuiGraphics gg, int mouseX, int mouseY) {
        DnConfigChrome.glassPanel(gg, this.leftX, this.leftY, this.leftW, this.leftH);
        int[] sr = this.fieldRects.get("card.search");
        if (sr != null) {
            gg.fill(sr[0], sr[1], sr[0] + sr[2], sr[1] + sr[3], DnTokens.BG_RAISED);
            gg.renderOutline(sr[0], sr[1], sr[2], sr[3], DnTokens.BORDER_STRONG);
            if (this.cardSearch.isEmpty()) {
                DnUiTheme.drawString(gg, this.font,
                        DnConfigChrome.ellipsize(this.font, lbl("gui.dn.door.search.cards", "搜索卡（id / 显示名 / 物品）"),
                                sr[2] - 6), sr[0] + 3, sr[1] + 3, DnTokens.TEXT_FAINT);
            }
        }
        this.drawHitButton(gg, "card.add", lbl("gui.dn.door.new_card", "＋新建卡"), mouseX, mouseY, true, false);

        List<S2CDoorConfigPacket.CardRow> rows = this.filteredCards();
        int contentH = rows.size() * ROW_H;
        int max = Math.max(0, contentH - this.listH);
        if (this.cardScroll > max) {
            this.cardScroll = max;
        }
        if (rows.isEmpty()) {
            String msg = ClientDoorConfigState.received()
                    ? lbl("gui.dn.door.cards.empty", "还没有卡定义，点「＋新建卡」建一张。")
                    : lbl("gui.dn.door.loading", "正在从服务端读取门禁配置…");
            DnUiTheme.drawString(gg, this.font, DnConfigChrome.ellipsize(this.font, msg, this.listW - 8),
                    this.listX + 4, this.listY + 6, DnTokens.TEXT_FAINT);
        } else {
            gg.enableScissor(this.listX, this.listY, this.listX + this.listW, this.listY + this.listH);
            try {
                for (int i = 0; i < rows.size(); i++) {
                    int ry = this.listY + i * ROW_H - this.cardScroll;
                    if (ry + ROW_H <= this.listY || ry >= this.listY + this.listH) {
                        continue;
                    }
                    S2CDoorConfigPacket.CardRow row = rows.get(i);
                    boolean selected = row.id().equals(this.selectedCardId);
                    boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, this.listX, ry, this.listW, ROW_H - 1);
                    if (selected) {
                        gg.fill(this.listX, ry, this.listX + this.listW, ry + ROW_H - 1, DnTokens.GLASS_CARD_SELECTED);
                    } else if (hovered) {
                        gg.fill(this.listX, ry, this.listX + this.listW, ry + ROW_H - 1, DnTokens.GLASS_CARD_HOVER);
                    }
                    ItemStack icon = stackFor(row.itemId());
                    if (!icon.isEmpty()) {
                        gg.renderItem(icon, this.listX + 2, ry + 2);
                    }
                    String text = row.id() + "  [" + kindLabel(row.kind())
                            + ("durable".equals(row.kind()) ? " ×" + Math.max(1, row.uses()) : "") + "]"
                            + (row.displayName().isEmpty() || row.displayName().equals(row.id())
                            ? "" : "  " + row.displayName());
                    DnUiTheme.drawString(gg, this.font,
                            DnConfigChrome.ellipsize(this.font, text, this.listW - 24),
                            this.listX + 20, ry + 6, selected ? DnTokens.ACCENT_BRIGHT : DnTokens.TEXT_PRIMARY);
                }
            } finally {
                gg.disableScissor();
            }
            DnConfigChrome.glassScrollbar(gg, this.listX + this.listW + 2, this.listY, this.listH,
                    contentH, this.cardScroll, this.draggingBar && this.page == PAGE_CARDS);
        }
        this.renderCardDetail(gg, mouseX, mouseY);
    }

    private void renderCardDetail(GuiGraphics gg, int mouseX, int mouseY) {
        DnConfigChrome.glassPanel(gg, this.rightX, this.rightY, this.rightW, this.rightH);
        S2CDoorConfigPacket.CardRow row = this.selectedCard();
        DnUiTheme.drawString(gg, this.font, row == null
                        ? lbl("gui.dn.door.card.new", "新建卡")
                        : lbl("gui.dn.door.card.edit", "编辑卡"),
                this.rx, this.rightY + 8, DnTokens.TEXT_MUTED);
        this.drawFieldFrames(gg, "card.");
        int[] hint = this.hits.get("kind.uses.hint");
        if (hint != null) {
            DnUiTheme.drawString(gg, this.font, lbl("gui.dn.door.card.uses_hint", "种类选「耐久」时才用得上耐久值"),
                    this.rx, hint[1] + 3, DnTokens.TEXT_FAINT);
        }
        this.drawHitButton(gg, "kind.permanent", kindPrefix("permanent") + kindLabel("permanent"), mouseX, mouseY, true, false);
        this.drawHitButton(gg, "kind.once", kindPrefix("once") + kindLabel("once"), mouseX, mouseY, true, false);
        this.drawHitButton(gg, "kind.durable", kindPrefix("durable") + kindLabel("durable"), mouseX, mouseY, true, false);
        this.drawHitButton(gg, "card.pick", lbl("gui.dn.door.card.pick_item", "选择…"), mouseX, mouseY, true, false);
        this.drawHitButton(gg, "card.save", lbl("gui.dn.door.card.save", "保存卡"), mouseX, mouseY, true, false);
        this.drawHitButton(gg, "card.give", lbl("gui.dn.door.card.give", "发我一张"), mouseX, mouseY, true, false);
        String delLabel = this.confirmDeleteCard ? lbl("gui.dn.door.card.delete_confirm", "再点一次确认删除卡")
                : lbl("gui.dn.door.card.delete", "删除卡");
        this.drawHitButton(gg, "card.delete", delLabel, mouseX, mouseY, !this.selectedCardId.isEmpty(), true);
        String hint2 = lbl("gui.dn.door.card.id_hint", "改 id 会另存为新卡；已有卡保持 id 不变只需改其他字段。");
        DnUiTheme.drawString(gg, this.font,
                DnConfigChrome.ellipsize(this.font, hint2, this.rw),
                this.rx, this.rightY + this.rightH - 12, DnTokens.TEXT_FAINT);
    }

    private void drawFieldFrames(GuiGraphics gg, String prefix) {
        for (Map.Entry<String, int[]> en : this.fieldRects.entrySet()) {
            if (!en.getKey().startsWith(prefix)) {
                continue;
            }
            int[] r = en.getValue();
            gg.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], DnTokens.BG_RAISED);
            gg.renderOutline(r[0], r[1], r[2], r[3], DnTokens.BORDER_STRONG);
            String label = this.fieldLabels.getOrDefault(en.getKey(), "");
            if (!label.isEmpty()) {
                DnUiTheme.drawString(gg, this.font,
                        DnConfigChrome.ellipsize(this.font, label, LABEL_W - 4),
                        this.rx, r[1] + 3, DnTokens.TEXT_SECONDARY);
            }
        }
    }

    private void renderAddDialog(GuiGraphics gg, int mouseX, int mouseY) {
        gg.fill(0, 0, this.width, this.height, DnTokens.SCRIM);
        DnConfigChrome.glassPanel(gg, this.dialogX, this.dialogY, this.dialogW, this.dialogH);
        DnConfigChrome.glassTitle(gg, this.font, this.dialogX, this.dialogY, this.dialogW, 22,
                Component.literal(lbl("gui.dn.door.add.title", "录入受管门")));
        DnUiTheme.drawString(gg, this.font,
                DnConfigChrome.ellipsize(this.font, lbl("gui.dn.door.add.hint", "先在游戏里把准星对准要托管的门，再点确认录入。"),
                        this.dialogW - 28),
                this.dialogX + 14, this.dialogY + 28, DnTokens.TEXT_FAINT);
        boolean any = false;
        for (Map.Entry<String, int[]> en : this.hits.entrySet()) {
            if (!en.getKey().startsWith("add.chip:")) {
                continue;
            }
            any = true;
            String id = en.getKey().substring("add.chip:".length());
            int[] r = en.getValue();
            boolean active = this.addCards.contains(id);
            boolean hover = DnConfigChrome.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3]);
            this.drawChip(gg, id, r, active, hover, true);
        }
        if (!any) {
            DnUiTheme.drawString(gg, this.font, lbl("gui.dn.door.add.no_defs", "还没有卡定义，可在下面手填卡 id。"),
                    this.dialogX + 14, this.dialogY + this.dialogChipTop + 2, DnTokens.TEXT_FAINT);
        }
        int[] cr = this.fieldRects.get("add.custom");
        if (cr != null) {
            gg.fill(cr[0], cr[1], cr[0] + cr[2], cr[1] + cr[3], DnTokens.BG_RAISED);
            gg.renderOutline(cr[0], cr[1], cr[2], cr[3], DnTokens.BORDER_STRONG);
            DnUiTheme.drawString(gg, this.font,
                    DnConfigChrome.ellipsize(this.font, this.fieldLabels.getOrDefault("add.custom", ""), LABEL_W - 4),
                    this.dialogX + 14, cr[1] + 3, DnTokens.TEXT_SECONDARY);
        }
        this.drawHitButton(gg, "add.custom.add", lbl("gui.dn.door.add.add_card", "加入"), mouseX, mouseY, true, false);
        this.drawToggleRow(gg, mouseX, mouseY, "add.once", this.addOnce, lbl("gui.dn.door.add.once", "只用一次性卡"));
        this.drawHitButton(gg, "add.confirm", lbl("gui.dn.door.add.confirm", "确认录入"), mouseX, mouseY, true, false);
        this.drawHitButton(gg, "add.cancel", lbl("gui.dn.door.add.cancel", "取消"), mouseX, mouseY, true, false);
    }

    private void drawChip(GuiGraphics gg, String id, int[] r, boolean active, boolean hover, boolean toggleMark) {
        int bg = active ? DnTokens.GLASS_CARD_SELECTED
                : hover ? DnTokens.GLASS_CARD_HOVER : DnTokens.BG_RAISED;
        gg.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], bg);
        gg.renderOutline(r[0], r[1], r[2], r[3], active ? DnTokens.BORDER_STRONG : DnTokens.BORDER_FAINT);
        String text = id + (toggleMark ? (active ? "  ×" : "  +") : "");
        DnUiTheme.drawString(gg, this.font, DnConfigChrome.ellipsize(this.font, text, r[2] - 8),
                r[0] + 4, r[1] + (r[3] - 8) / 2, active ? DnTokens.ACCENT_BRIGHT : DnTokens.TEXT_PRIMARY);
    }

    private void drawHitButton(GuiGraphics gg, String key, String label, int mouseX, int mouseY,
                               boolean enabled, boolean danger) {
        int[] r = this.hits.get(key);
        if (r == null) {
            return;
        }
        boolean hover = DnConfigChrome.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3]);
        if (danger) {
            DnConfigChrome.glassDangerButton(gg, this.font, r[0], r[1], r[2], r[3], Component.literal(label),
                    hover && enabled);
        } else {
            DnConfigChrome.glassButton(gg, this.font, r[0], r[1], r[2], r[3], Component.literal(label),
                    hover, enabled);
        }
    }

    private void drawToggleRow(GuiGraphics gg, int mouseX, int mouseY, String key, boolean value, String label) {
        int[] r = this.hits.get(key);
        if (r == null) {
            return;
        }
        boolean hover = DnConfigChrome.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3]);
        DnConfigChrome.glassToggle(gg, r[0], r[1] + (r[3] - 12) / 2, 12, value, hover);
        DnUiTheme.drawString(gg, this.font, label, r[0] + 17, r[1] + (r[3] - 8) / 2, DnTokens.TEXT_SECONDARY);
    }

    // ================================================================ 输入

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (this.picker.isOpen()) {
            this.picker.mouseClicked(mouseX, mouseY, button);
            return true;
        }
        if (this.page == PAGE_DOORS && this.addDoorOpen) {
            if (button == 0) {
                this.clickAddDialog(mouseX, mouseY);
            }
            return true;
        }
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (DnShellNav.mouseClicked(this, DnShellNav.SETTINGS, mouseX, mouseY, button)) {
            return true;
        }
        String sub = DnShellNav.subTabAt(this.font,
                this.page == PAGE_CARDS ? DnShellNav.SUB_CARDS : DnShellNav.SUB_DOORS, mouseX, mouseY);
        if (sub != null) {
            int want = DnShellNav.SUB_CARDS.equals(sub) ? PAGE_CARDS : PAGE_DOORS;
            if (want != this.page) {
                this.page = want;
                this.statusText = "";
                this.confirmDeleteDoor = false;
                this.confirmDeleteCard = false;
                this.rebuildFields();
            }
            return true;
        }
        if (mouseY >= this.top) {
            if (this.maxScroll() > 0 && DnConfigChrome.inRect(mouseX, mouseY,
                    this.listX + this.listW + 2, this.listY, SCROLLBAR_W + 2, this.listH)) {
                this.draggingBar = true;
                this.dragStartY = (int) mouseY;
                this.dragStartScroll = this.page == PAGE_DOORS ? this.doorScroll : this.cardScroll;
                return true;
            }
            return this.page == PAGE_DOORS ? this.clickDoors(mouseX, mouseY) : this.clickCards(mouseX, mouseY);
        }
        return true;
    }

    private boolean clickDoors(double mouseX, double mouseY) {
        if (this.hit("door.add", mouseX, mouseY)) {
            this.addDoorOpen = true;
            this.addOnce = false;
            this.addCards.clear();
            this.addCustom = "";
            this.statusText = "";
            this.confirmDeleteDoor = false;
            this.rebuildFields();
            return true;
        }
        if (this.inList(mouseX, mouseY) && mouseX <= this.listX + this.listW) {
            int index = (int) ((mouseY - this.listY + this.doorScroll) / ROW_H);
            List<S2CDoorConfigPacket.DoorRow> rows = this.filteredDoors();
            if (index >= 0 && index < rows.size()) {
                S2CDoorConfigPacket.DoorRow row = rows.get(index);
                if (!row.key().equals(this.selectedDoorKey)) {
                    this.selectedDoorKey = row.key();
                    this.confirmDeleteDoor = false;
                    this.statusText = "";
                }
                return true;
            }
        }
        S2CDoorConfigPacket.DoorRow row = this.selectedDoor();
        if (row == null) {
            return super.mouseClicked(mouseX, mouseY, 0);
        }
        for (Map.Entry<String, int[]> en : this.hits.entrySet()) {
            if (!en.getKey().startsWith("door.chip:")) {
                continue;
            }
            int[] r = en.getValue();
            if (DnConfigChrome.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3])) {
                String id = en.getKey().substring("door.chip:".length());
                List<String> next = new ArrayList<>(row.cards());
                if (!next.remove(id)) {
                    next.add(id);
                }
                PacketHandler.sendToServer(C2SDoorEditPacket.setCards(row.dimension(), row.x(), row.y(), row.z(), next));
                this.setStatus(lbl("gui.dn.door.requesting", "已发送请求，等待服务端执行…"), DnTokens.TEXT_SECONDARY);
                this.confirmDeleteDoor = false;
                return true;
            }
        }
        if (this.hit("door.once", mouseX, mouseY)) {
            PacketHandler.sendToServer(C2SDoorEditPacket.setOnce(row.dimension(), row.x(), row.y(), row.z(),
                    !row.onceOnly()));
            this.setStatus(lbl("gui.dn.door.requesting", "已发送请求，等待服务端执行…"), DnTokens.TEXT_SECONDARY);
            return true;
        }
        if (this.hit("door.delete", mouseX, mouseY)) {
            if (!this.confirmDeleteDoor) {
                this.confirmDeleteDoor = true;
                return true;
            }
            this.confirmDeleteDoor = false;
            PacketHandler.sendToServer(C2SDoorEditPacket.remove(row.dimension(), row.x(), row.y(), row.z()));
            this.selectedDoorKey = "";
            this.setStatus(lbl("gui.dn.door.requesting", "已发送请求，等待服务端执行…"), DnTokens.TEXT_SECONDARY);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, 0);
    }

    private boolean clickCards(double mouseX, double mouseY) {
        if (this.hit("card.add", mouseX, mouseY)) {
            this.selectedCardId = "";
            this.clearCardDraft();
            this.confirmDeleteCard = false;
            this.statusText = "";
            this.rebuildFields();
            return true;
        }
        if (this.inList(mouseX, mouseY) && mouseX <= this.listX + this.listW) {
            int index = (int) ((mouseY - this.listY + this.cardScroll) / ROW_H);
            List<S2CDoorConfigPacket.CardRow> rows = this.filteredCards();
            if (index >= 0 && index < rows.size()) {
                S2CDoorConfigPacket.CardRow row = rows.get(index);
                if (!row.id().equals(this.selectedCardId)) {
                    this.selectedCardId = row.id();
                    this.loadCardDraft(row);
                    this.confirmDeleteCard = false;
                    this.statusText = "";
                    this.rebuildFields();
                }
                return true;
            }
        }
        if (this.hit("card.pick", mouseX, mouseY)) {
            this.picker.open();
            return true;
        }
        for (String kind : CARD_KINDS) {
            if (this.hit("kind." + kind, mouseX, mouseY)) {
                if (!kind.equals(this.draftKind)) {
                    this.draftKind = kind;
                    this.rebuildFields();
                }
                return true;
            }
        }
        if (this.hit("card.save", mouseX, mouseY)) {
            this.saveCard();
            return true;
        }
        if (this.hit("card.give", mouseX, mouseY)) {
            this.giveCard();
            return true;
        }
        if (this.hit("card.delete", mouseX, mouseY)) {
            this.deleteCard();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, 0);
    }

    private void clickAddDialog(double mouseX, double mouseY) {
        if (this.hit("add.cancel", mouseX, mouseY)) {
            this.addDoorOpen = false;
            this.addCustom = "";
            this.rebuildFields();
            return;
        }
        if (this.hit("add.confirm", mouseX, mouseY)) {
            this.confirmAddDoor();
            return;
        }
        if (this.hit("add.custom.add", mouseX, mouseY)) {
            String v = this.addCustom.trim().toLowerCase(Locale.ROOT);
            if (!v.isEmpty()) {
                this.addCards.add(v);
                this.addCustom = "";
                EditBox box = this.boxes.get("add.custom");
                if (box != null) {
                    box.setValue("");
                }
            }
            return;
        }
        if (this.hit("add.once", mouseX, mouseY)) {
            this.addOnce = !this.addOnce;
            return;
        }
        for (Map.Entry<String, int[]> en : this.hits.entrySet()) {
            if (!en.getKey().startsWith("add.chip:")) {
                continue;
            }
            int[] r = en.getValue();
            if (DnConfigChrome.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3])) {
                String id = en.getKey().substring("add.chip:".length());
                if (!this.addCards.remove(id)) {
                    this.addCards.add(id);
                }
                return;
            }
        }
    }

    // ================================================================ 动作

    private void confirmAddDoor() {
        if (this.addCards.isEmpty()) {
            this.setStatus(lbl("gui.dn.door.add.empty_cards", "至少选一张卡"), DnTokens.DANGER);
            return;
        }
        PacketHandler.sendToServer(C2SDoorEditPacket.addLooked(new ArrayList<>(this.addCards), this.addOnce));
        this.addDoorOpen = false;
        this.addCustom = "";
        this.setStatus(lbl("gui.dn.door.requesting", "已发送请求，等待服务端执行…"), DnTokens.TEXT_SECONDARY);
        this.rebuildFields();
    }

    private void saveCard() {
        String id = this.draftCardId.trim().toLowerCase(Locale.ROOT);
        if (id.isEmpty()) {
            this.setStatus(lbl("gui.dn.door.card.id_required", "卡 id 不能为空"), DnTokens.DANGER);
            return;
        }
        int uses = parseUses(this.draftCardUses);
        PacketHandler.sendToServer(C2SDoorEditPacket.setCard(id, this.draftCardName.trim(), this.draftKind,
                uses, this.draftCardItem.trim()));
        this.draftCardId = id;
        this.selectedCardId = id;
        this.setStatus(lbl("gui.dn.door.requesting", "已发送请求，等待服务端执行…"), DnTokens.TEXT_SECONDARY);
    }

    private void giveCard() {
        String id = this.draftCardId.trim().toLowerCase(Locale.ROOT);
        if (id.isEmpty()) {
            this.setStatus(lbl("gui.dn.door.card.id_required", "卡 id 不能为空"), DnTokens.DANGER);
            return;
        }
        PacketHandler.sendToServer(C2SDoorEditPacket.giveCard(id, 1));
        this.setStatus(lbl("gui.dn.door.requesting", "已发送请求，等待服务端执行…"), DnTokens.TEXT_SECONDARY);
    }

    private void deleteCard() {
        if (this.selectedCardId.isEmpty()) {
            return;
        }
        if (!this.confirmDeleteCard) {
            this.confirmDeleteCard = true;
            return;
        }
        this.confirmDeleteCard = false;
        PacketHandler.sendToServer(C2SDoorEditPacket.removeCard(this.selectedCardId));
        this.selectedCardId = "";
        this.clearCardDraft();
        this.setStatus(lbl("gui.dn.door.requesting", "已发送请求，等待服务端执行…"), DnTokens.TEXT_SECONDARY);
        this.rebuildFields();
    }

    private void applyPickedItem(String itemId, String nbt) {
        this.draftCardItem = itemId == null ? "" : itemId;
        EditBox box = this.boxes.get("card.item");
        if (box != null) {
            box.setValue(this.draftCardItem);
        }
    }

    private void setStatus(String text, int color) {
        this.statusText = text == null ? "" : text;
        this.statusColor = color;
    }

    private boolean hit(String key, double mouseX, double mouseY) {
        int[] r = this.hits.get(key);
        return r != null && DnConfigChrome.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3]);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        this.draggingBar = false;
        if (this.picker.isOpen()) {
            this.picker.mouseReleased(mouseX, mouseY, button);
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.picker.isOpen()) {
            this.picker.mouseDragged(mouseX, mouseY, button, dragX, dragY);
            return true;
        }
        if (this.draggingBar) {
            int max = this.maxScroll();
            if (max <= 0) {
                return true;
            }
            float ratio = (float) ((mouseY - this.listY - 8.0D) / Math.max(1.0D, this.listH - 16.0D));
            int want = clamp((int) (ratio * max), 0, max);
            if (this.page == PAGE_DOORS) {
                this.doorScroll = want;
            } else {
                this.cardScroll = want;
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (this.picker.isOpen()) {
            this.picker.mouseScrolled(mouseX, mouseY, delta);
            return true;
        }
        if (this.page == PAGE_DOORS && this.addDoorOpen) {
            return true;
        }
        if (this.inList(mouseX, mouseY)) {
            int max = this.maxScroll();
            if (this.page == PAGE_DOORS) {
                this.doorScroll = clamp(this.doorScroll - (int) (delta * ROW_H * 2), 0, max);
            } else {
                this.cardScroll = clamp(this.cardScroll - (int) (delta * ROW_H * 2), 0, max);
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.picker.isOpen()) {
            this.picker.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (this.page == PAGE_DOORS && this.addDoorOpen) {
                this.addDoorOpen = false;
                this.addCustom = "";
                this.statusText = "";
                this.rebuildFields();
                return true;
            }
            DnHubScreen.open();
            return true;
        }
        for (EditBox box : this.boxes.values()) {
            if (box.isFocused()) {
                return box.keyPressed(keyCode, scanCode, modifiers);
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (this.picker.isOpen()) {
            this.picker.charTyped(codePoint, modifiers);
            return true;
        }
        for (EditBox box : this.boxes.values()) {
            if (box.isFocused()) {
                return box.charTyped(codePoint, modifiers);
            }
        }
        return super.charTyped(codePoint, modifiers);
    }

    // ================================================================ 工具

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int parseUses(String raw) {
        try {
            return Math.max(1, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }

    private static String shortDim(String dimension) {
        String dim = dimension == null ? "" : dimension;
        int colon = dim.indexOf(':');
        return colon >= 0 ? dim.substring(colon + 1) : dim;
    }

    private String kindLabel(String kind) {
        return switch (kind) {
            case "once" -> lbl("gui.dn.door.kind.once", "一次性");
            case "durable" -> lbl("gui.dn.door.kind.durable", "耐久");
            default -> lbl("gui.dn.door.kind.permanent", "永久");
        };
    }

    private String kindPrefix(String kind) {
        return kind.equals(this.draftKind) ? "● " : "○ ";
    }

    private static ItemStack stackFor(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return ItemStack.EMPTY;
        }
        ResourceLocation rl = ResourceLocation.tryParse(itemId.trim());
        if (rl == null) {
            return ItemStack.EMPTY;
        }
        Item item = ForgeRegistries.ITEMS.getValue(rl);
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    private static String lbl(String key, String fallback) {
        return DnConfigChrome.text(key, fallback);
    }
}
