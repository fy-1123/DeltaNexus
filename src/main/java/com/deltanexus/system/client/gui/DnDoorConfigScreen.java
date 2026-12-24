package com.deltanexus.system.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.deltanexus.system.client.door.ClientDoorConfigState;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SDoorEditPacket;
import com.deltanexus.system.network.packet.S2CDoorConfigPacket;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * 门禁配置页（B12-B，用户 m14724 第 3 条：移除 ModularUI）。
 *
 * <p><b>它是什么</b>：两页——「受管门」（登记/删除门、切换一次性、看每扇门认哪些卡）与
 * 「卡定义」（增删改卡）。配置权威在服务端的 {@code doors.json}，本界面读
 * {@link ClientDoorConfigState}、发 {@link C2SDoorEditPacket} 的六个静态工厂。</p>
 *
 * <p><b>★ 为什么不做成 schema 页</b>：{@code CfgSchemas} 里没有 {@code door} 页——门禁的数据形状是
 * 「坐标 → 卡 id 列表」的二维结构（门的 key 是「维度|x,y,z」），不是能平铺成字段树的 JSON，
 * 硬套 schema 会得到一页只能看不能改的表。所以它从 B2 起就是独立界面，B12-B 只是换了渲染层。</p>
 *
 * <p><b>★ 所有编辑都走服务端回包</b>：客户端<b>不</b>自行增删列表。理由是门禁的判定在服务端
 * （{@code DoorService}），本地先改再被拒会出现「界面显示受管、实际不认」的错位——
 * 这个错位在门禁上是安全问题（玩家以为门锁了，其实没锁）。</p>
 */
public class DnDoorConfigScreen extends Screen implements DnScreenFeedback {

    // ================================================================ 几何

    private static final int PANEL_W = 400;
    private static final int PANEL_H = 280;
    private static final int PAD = 8;
    private static final int TAB_H = 16;
    private static final int TAB_COUNT = 2;
    private static final int ROW_H = 16;
    private static final int FIELD_H = 16;
    private static final int FIELD_W = 150;
    private static final int BTN_H = 14;
    private static final int STATUS_H = 16;
    /** 列表顶（相对面板）：玻璃标题带 24 + 标签页 16 + 两页各自的字段区。 */
    private static final int LIST_TOP = 104;
    private static final int LIST_HEIGHT = PANEL_H - LIST_TOP - STATUS_H - PAD;

    /** 页索引。 */
    private static final int PAGE_DOORS = 0;
    private static final int PAGE_CARDS = 1;

    private static final Component[] TAB_LABELS = {
            Component.translatable("msg.dn.config.door.tab.doors"),
            Component.translatable("msg.dn.config.door.tab.cards")
    };

    // ================================================================ 状态

    private int currentPage = PAGE_DOORS;
    private int panelX;
    private int panelY;
    private String statusText = "";
    private int renderedVersion = -1;

    private int scroll;
    private boolean draggingBar;
    private int dragStartY;
    private int dragStartScroll;

    /** 「登记这些卡」输入框（第一页）。 */
    private EditBox cardsBox;
    /** 卡定义四个输入框（第二页）：id / 耐久 / 物品 id。 */
    private EditBox cardIdBox;
    private EditBox cardUsesBox;
    private EditBox cardItemBox;

    /** 第二页的卡类型（三个循环值，不走输入框）。 */
    private String cardKind = "permanent";

    private static final String[] CARD_KINDS = {"permanent", "once", "durable"};

    /** 标签页的起始 x（{@link DnConfigChrome#tabs} 算出来的，命中用同一份）。 */
    private int[] tabXs = new int[0];

    public DnDoorConfigScreen() {
        super(Component.translatable("msg.dn.config.door.title"));
    }

    /** 打开本界面（唯一入口）。 */
    public static void open() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        minecraft.setScreen(new DnDoorConfigScreen());
    }

    // ================================================================ 生命周期

    @Override
    protected void init() {
        super.init();
        this.panelX = (this.width - PANEL_W) / 2;
        this.panelY = (this.height - PANEL_H) / 2;
        this.rebuildFields();
    }

    @Override
    public void tick() {
        super.tick();
        if (ClientDoorConfigState.version() != this.renderedVersion) {
            this.renderedVersion = ClientDoorConfigState.version();
            this.rebuildFields();
        }
    }

    /**
     * 按当前页建输入框。
     *
     * <p>两页的输入框互斥：切页时整批重建，避免「在门页按回车改到了卡定义」。</p>
     */
    private void rebuildFields() {
        this.clearWidgets();
        this.cardsBox = null;
        this.cardIdBox = null;
        this.cardUsesBox = null;
        this.cardItemBox = null;
        if (this.currentPage == PAGE_DOORS) {
            this.cardsBox = this.makeBox(this.panelX + PAD + 90, this.panelY + 46,
                    PANEL_W - PAD * 2 - 90 - 92, "minecraft:iron_key");
        } else {
            this.cardIdBox = this.makeBox(this.panelX + PAD + 90, this.panelY + 46, FIELD_W, "");
            this.cardUsesBox = this.makeBox(this.panelX + PAD + 90, this.panelY + 66, 48, "1");
            this.cardItemBox = this.makeBox(this.panelX + PAD + 148, this.panelY + 66, 110,
                    "minecraft:iron_ingot");
        }
        this.scroll = Math.max(0, Math.min(this.scroll, this.maxScroll()));
    }

    private EditBox makeBox(int x, int y, int w, String initial) {
        EditBox box = new EditBox(this.font, x + 2, y + 2, w - 4, FIELD_H - 4,
                Component.literal(initial));
        box.setMaxLength(128);
        box.setValue(initial);
        box.setBordered(false);
        box.setTextColor(DnTokens.GLASS_TEXT);
        this.addRenderableWidget(box);
        return box;
    }

    // ================================================================ 数据

    private List<S2CDoorConfigPacket.DoorRow> doors() {
        return ClientDoorConfigState.doors();
    }

    private List<S2CDoorConfigPacket.CardRow> cards() {
        return ClientDoorConfigState.cards();
    }

    private int rowCount() {
        return this.currentPage == PAGE_DOORS ? this.doors().size() : this.cards().size();
    }

    private int maxScroll() {
        return Math.max(0, this.rowCount() * ROW_H - LIST_HEIGHT);
    }

    // ================================================================ 渲染

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        gg.fill(0, 0, this.width, this.height, DnTokens.GLASS_SCRIM);
        DnConfigChrome.glassPanel(gg, this.panelX, this.panelY, PANEL_W, PANEL_H);
        DnConfigChrome.glassHeader(gg, this.panelX, this.panelY, PANEL_W, DnConfigChrome.HEADER_BAR_H);
        DnConfigChrome.glassTitle(gg, this.font, this.panelX, this.panelY, PANEL_W,
                DnConfigChrome.HEADER_BAR_H, Component.translatable("msg.dn.config.door.title"));

        this.tabXs = DnConfigChrome.glassTabs(gg, this.font, this.panelX + PAD, this.panelY + 28,
                PANEL_W - PAD * 2, TAB_H, TAB_LABELS, this.currentPage, mouseX, mouseY);

        if (this.currentPage == PAGE_DOORS) {
            this.renderDoorsPage(gg, mouseX, mouseY);
        } else {
            this.renderCardsPage(gg, mouseX, mouseY);
        }

        DnConfigChrome.glassScrollbar(gg, this.panelX + PANEL_W - 6, this.panelY + LIST_TOP,
                LIST_HEIGHT, this.rowCount() * ROW_H, this.scroll, this.draggingBar);

        // 底部一行：有回包状态就显示状态，否则显示本页说明（省掉标题下那行 hint，把高度让给列表）。
        boolean hasStatus = !this.statusText.isEmpty();
        Component footer = hasStatus ? Component.literal(this.statusText)
                : Component.translatable("msg.dn.config.door.hint");
        gg.drawString(this.font,
                DnConfigChrome.ellipsize(this.font, footer.getString(), PANEL_W - PAD * 2),
                this.panelX + PAD, this.panelY + PANEL_H - STATUS_H + 3,
                hasStatus ? DnTokens.GLASS_TEXT_SECONDARY : DnTokens.GLASS_TEXT_FAINT, false);
        super.render(gg, mouseX, mouseY, partialTick);
    }

    private void renderDoorsPage(GuiGraphics gg, int mouseX, int mouseY) {
        int x = this.panelX + PAD;
        // ---- 登记行：卡 id 输入框 + 「瞄准门登记」按钮
        gg.drawString(this.font, Component.translatable("msg.dn.config.door.cards_label"),
                x, this.panelY + 50, DnTokens.GLASS_TEXT_SECONDARY, false);
        int boxW = PANEL_W - PAD * 2 - 90 - 92;
        this.drawFieldBack(gg, x + 90, this.panelY + 46, boxW);
        int addX = x + 90 + boxW + 4;
        DnConfigChrome.glassButton(gg, this.font, addX, this.panelY + 46, 88, FIELD_H,
                Component.translatable("msg.dn.config.door.add_looked"),
                DnConfigChrome.inRect(mouseX, mouseY, addX, this.panelY + 46, 88, FIELD_H), true);
        gg.drawString(this.font,
                DnConfigChrome.ellipsize(this.font,
                        Component.translatable("msg.dn.config.door.doors.hint").getString(),
                        PANEL_W - PAD * 2),
                x, this.panelY + 68, DnTokens.GLASS_TEXT_FAINT, false);

        // ---- 门列表
        List<S2CDoorConfigPacket.DoorRow> rows = this.doors();
        if (rows.isEmpty()) {
            Component empty = Component.translatable(ClientDoorConfigState.received()
                    ? "msg.dn.config.door.doors.empty" : "msg.dn.config.door.loading");
            gg.drawString(this.font,
                    DnConfigChrome.ellipsize(this.font, empty.getString(), PANEL_W - PAD * 2),
                    x, this.panelY + LIST_TOP + 4, DnTokens.GLASS_TEXT_FAINT, false);
            return;
        }
        int top = this.panelY + LIST_TOP;
        int bottom = top + LIST_HEIGHT;
        gg.enableScissor(this.panelX + 1, top, this.panelX + PANEL_W - 1, bottom);
        try {
            for (int i = 0; i < rows.size(); i++) {
                int ry = top + i * ROW_H - this.scroll;
                if (ry + ROW_H < top || ry > bottom) {
                    continue;
                }
                this.renderDoorRow(gg, rows.get(i), x, ry, mouseX, mouseY);
            }
        } finally {
            gg.disableScissor();
        }
    }

    private void renderDoorRow(GuiGraphics gg, S2CDoorConfigPacket.DoorRow row, int x, int ry,
                               int mouseX, int mouseY) {
        int w = PANEL_W - PAD * 2 - 8;
        boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, x, ry, w, ROW_H - 1)
                && inList(mouseY);
        if (hovered) {
            gg.fill(x, ry, x + w, ry + ROW_H - 1, DnTokens.GLASS_CARD_HOVER);
        }
        String where = row.dimension() + "  " + row.x() + "," + row.y() + "," + row.z();
        String cardsText = row.cards().isEmpty() ? "—" : String.join(", ", row.cards());
        int textBudget = w - 8 - 18 - 18 - 40;
        String text = where + "  →  " + cardsText;
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, text, textBudget),
                x + 4, ry + (ROW_H - 1 - this.font.lineHeight) / 2 + 1, DnTokens.GLASS_TEXT, false);
        // 一次性开关
        int onceX = x + w - 36;
        int onceY = ry + (ROW_H - 1 - 12) / 2;
        boolean onceHover = DnConfigChrome.inRect(mouseX, mouseY, onceX, onceY, 14, 12) && inList(mouseY);
        DnConfigChrome.glassToggle(gg, onceX, onceY, 12, row.onceOnly(), onceHover);
        // 删除
        int delX = x + w - 18;
        boolean delHover = DnConfigChrome.inRect(mouseX, mouseY, delX, ry + 1, 16, ROW_H - 3) && inList(mouseY);
        DnConfigChrome.glassDangerButton(gg, this.font, delX, ry + 1, 16, ROW_H - 3,
                Component.literal("×"), delHover);
    }

    private void renderCardsPage(GuiGraphics gg, int mouseX, int mouseY) {
        int x = this.panelX + PAD;
        // ---- 卡 id + 类型
        gg.drawString(this.font, Component.translatable("msg.dn.config.door.card.id"),
                x, this.panelY + 50, DnTokens.GLASS_TEXT_SECONDARY, false);
        this.drawFieldBack(gg, x + 90, this.panelY + 46, FIELD_W);
        int kindX = x + 90 + FIELD_W + 4;
        DnConfigChrome.glassButton(gg, this.font, kindX, this.panelY + 46, 84, FIELD_H,
                Component.literal(this.cardKind),
                DnConfigChrome.inRect(mouseX, mouseY, kindX, this.panelY + 46, 84, FIELD_H), true);

        // ---- 耐久 + 物品 id
        gg.drawString(this.font, Component.translatable("msg.dn.config.door.card.uses"),
                x, this.panelY + 70, DnTokens.GLASS_TEXT_SECONDARY, false);
        this.drawFieldBack(gg, x + 90, this.panelY + 66, 48);
        gg.drawString(this.font, Component.translatable("msg.dn.config.door.card.item"),
                x + 144, this.panelY + 70, DnTokens.GLASS_TEXT_SECONDARY, false);
        this.drawFieldBack(gg, x + 148, this.panelY + 66, 110);

        // ---- 三个动作按钮
        int btnY = this.panelY + 86;
        int bx = x;
        String[] keys = {"msg.dn.config.door.card.save", "msg.dn.config.door.card.remove",
                "msg.dn.config.door.card.give"};
        int[] widths = {64, 64, 72};
        for (int i = 0; i < keys.length; i++) {
            boolean danger = i == 1;
            if (danger) {
                DnConfigChrome.glassDangerButton(gg, this.font, bx, btnY, widths[i], BTN_H,
                        Component.translatable(keys[i]),
                        DnConfigChrome.inRect(mouseX, mouseY, bx, btnY, widths[i], BTN_H));
            } else {
                DnConfigChrome.glassButton(gg, this.font, bx, btnY, widths[i], BTN_H,
                        Component.translatable(keys[i]),
                        DnConfigChrome.inRect(mouseX, mouseY, bx, btnY, widths[i], BTN_H), true);
            }
            bx += widths[i] + 4;
        }

        // ---- 卡列表
        List<S2CDoorConfigPacket.CardRow> rows = this.cards();
        if (rows.isEmpty()) {
            Component empty = Component.translatable(ClientDoorConfigState.received()
                    ? "msg.dn.config.door.cards.empty" : "msg.dn.config.door.loading");
            gg.drawString(this.font,
                    DnConfigChrome.ellipsize(this.font, empty.getString(), PANEL_W - PAD * 2),
                    x, this.panelY + LIST_TOP + 4, DnTokens.GLASS_TEXT_FAINT, false);
            return;
        }
        int top = this.panelY + LIST_TOP;
        int bottom = top + LIST_HEIGHT;
        gg.enableScissor(this.panelX + 1, top, this.panelX + PANEL_W - 1, bottom);
        try {
            for (int i = 0; i < rows.size(); i++) {
                int ry = top + i * ROW_H - this.scroll;
                if (ry + ROW_H < top || ry > bottom) {
                    continue;
                }
                S2CDoorConfigPacket.CardRow row = rows.get(i);
                int w = PANEL_W - PAD * 2 - 8;
                boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, x, ry, w, ROW_H - 1)
                        && inList(mouseY);
                if (hovered) {
                    gg.fill(x, ry, x + w, ry + ROW_H - 1, DnTokens.GLASS_CARD_HOVER);
                }
                String text = row.label() + "  [" + row.kind()
                        + ("durable".equals(row.kind()) ? " ×" + Math.max(1, row.uses()) : "") + "]  "
                        + row.itemId();
                gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, text, w - 8),
                        x + 4, ry + (ROW_H - 1 - this.font.lineHeight) / 2 + 1,
                        DnTokens.GLASS_TEXT, false);
            }
        } finally {
            gg.disableScissor();
        }
    }

    private void drawFieldBack(GuiGraphics gg, int x, int y, int w) {
        gg.fill(x, y, x + w, y + FIELD_H, DnTokens.GLASS_CARD);
        gg.renderOutline(x, y, w, FIELD_H, DnTokens.GLASS_EDGE);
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
        // ---- 标签页
        int each = DnConfigChrome.tabWidth(PANEL_W - PAD * 2, TAB_COUNT);
        int hit = DnConfigChrome.tabHit(this.tabXs, each, this.panelY + 28, TAB_H, mouseX, mouseY);
        if (hit >= 0 && hit != this.currentPage) {
            this.currentPage = hit;
            this.scroll = 0;
            this.statusText = "";
            this.rebuildFields();
            return true;
        }
        // ---- 滚动条（整条 8px 宽都算命中区，4px 的画法太窄）
        int barX = this.panelX + PANEL_W - 8;
        if (this.maxScroll() > 0
                && DnConfigChrome.inRect(mouseX, mouseY, barX, this.panelY + LIST_TOP, 8, LIST_HEIGHT)) {
            this.draggingBar = true;
            this.dragStartY = (int) mouseY;
            this.dragStartScroll = this.scroll;
            return true;
        }
        return this.currentPage == PAGE_DOORS
                ? this.clickDoorsPage(mouseX, mouseY)
                : this.clickCardsPage(mouseX, mouseY);
    }

    private boolean clickDoorsPage(double mouseX, double mouseY) {
        int x = this.panelX + PAD;
        int boxW = PANEL_W - PAD * 2 - 90 - 92;
        int addX = x + 90 + boxW + 4;
        if (DnConfigChrome.inRect(mouseX, mouseY, addX, this.panelY + 46, 88, FIELD_H)) {
            this.addLooked();
            return true;
        }
        if (!this.inList(mouseY)) {
            return super.mouseClicked(mouseX, mouseY, 0);
        }
        List<S2CDoorConfigPacket.DoorRow> rows = this.doors();
        int top = this.panelY + LIST_TOP;
        int w = PANEL_W - PAD * 2 - 8;
        int index = (int) ((mouseY - top + this.scroll) / ROW_H);
        if (index < 0 || index >= rows.size()) {
            return super.mouseClicked(mouseX, mouseY, 0);
        }
        S2CDoorConfigPacket.DoorRow row = rows.get(index);
        int onceX = x + w - 36;
        if (mouseX >= onceX && mouseX < onceX + 16) {
            // 一次性开关：整个行高都算命中区（12px 的框太小，鼠标不好点）。
            PacketHandler.sendToServer(C2SDoorEditPacket.setOnce(
                    row.dimension(), row.x(), row.y(), row.z(), !row.onceOnly()));
            this.statusText = Component.translatable("msg.dn.config.door.requesting").getString();
            return true;
        }
        if (mouseX >= x + w - 18) {
            PacketHandler.sendToServer(C2SDoorEditPacket.remove(
                    row.dimension(), row.x(), row.y(), row.z()));
            this.statusText = Component.translatable("msg.dn.config.door.requesting").getString();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, 0);
    }

    private boolean clickCardsPage(double mouseX, double mouseY) {
        int x = this.panelX + PAD;
        int kindX = x + 90 + FIELD_W + 4;
        if (DnConfigChrome.inRect(mouseX, mouseY, kindX, this.panelY + 46, 84, FIELD_H)) {
            this.cardKind = nextKind(this.cardKind);
            return true;
        }
        int btnY = this.panelY + 86;
        int[] widths = {64, 64, 72};
        int bx = x;
        for (int i = 0; i < widths.length; i++) {
            if (DnConfigChrome.inRect(mouseX, mouseY, bx, btnY, widths[i], BTN_H)) {
                if (i == 0) {
                    this.saveCard();
                } else if (i == 1) {
                    this.removeCard();
                } else {
                    this.giveCard();
                }
                return true;
            }
            bx += widths[i] + 4;
        }
        if (this.inList(mouseY)) {
            List<S2CDoorConfigPacket.CardRow> rows = this.cards();
            int top = this.panelY + LIST_TOP;
            int index = (int) ((mouseY - top + this.scroll) / ROW_H);
            if (index >= 0 && index < rows.size()) {
                // 点整行 = 把该卡填进草稿（旧版同行为）。
                this.fillCardDraft(rows.get(index));
                this.statusText = Component.translatable("msg.dn.config.door.card.picked",
                        rows.get(index).id()).getString();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, 0);
    }

    private static String nextKind(String current) {
        int index = 0;
        for (int i = 0; i < CARD_KINDS.length; i++) {
            if (CARD_KINDS[i].equals(current)) {
                index = i;
                break;
            }
        }
        return CARD_KINDS[(index + 1) % CARD_KINDS.length];
    }

    /** 「瞄准门登记」：把输入框里的卡 id 列表发过去，服务端自己射线取门。 */
    private void addLooked() {
        List<String> ids = splitCards(this.cardsBox == null ? "" : this.cardsBox.getValue());
        if (ids.isEmpty()) {
            this.statusText = Component.translatable("msg.dn.config.door.need_cards").getString();
            return;
        }
        PacketHandler.sendToServer(C2SDoorEditPacket.addLooked(ids));
        this.statusText = Component.translatable("msg.dn.config.door.requesting").getString();
    }

    private void saveCard() {
        String id = this.cardId();
        if (id.isEmpty()) {
            this.statusText = Component.translatable("msg.dn.config.door.card.need_id").getString();
            return;
        }
        PacketHandler.sendToServer(C2SDoorEditPacket.setCard(id, this.cardKind,
                parseUses(this.cardUsesBox == null ? "" : this.cardUsesBox.getValue()),
                this.cardItemBox == null ? "" : this.cardItemBox.getValue().trim()));
        this.statusText = Component.translatable("msg.dn.config.door.requesting").getString();
    }

    private void removeCard() {
        String id = this.cardId();
        if (id.isEmpty()) {
            this.statusText = Component.translatable("msg.dn.config.door.card.need_id").getString();
            return;
        }
        PacketHandler.sendToServer(C2SDoorEditPacket.removeCard(id));
        this.statusText = Component.translatable("msg.dn.config.door.requesting").getString();
    }

    private void giveCard() {
        String id = this.cardId();
        if (id.isEmpty()) {
            this.statusText = Component.translatable("msg.dn.config.door.card.need_id").getString();
            return;
        }
        PacketHandler.sendToServer(C2SDoorEditPacket.giveCard(id, 1));
        this.statusText = Component.translatable("msg.dn.config.door.requesting").getString();
    }

    private String cardId() {
        return this.cardIdBox == null ? "" : this.cardIdBox.getValue().trim().toLowerCase(Locale.ROOT);
    }

    /** 把一行卡定义填进草稿（点整行的行为）。 */
    private void fillCardDraft(S2CDoorConfigPacket.CardRow row) {
        this.cardKind = row.kind();
        if (this.cardIdBox != null) {
            this.cardIdBox.setValue(row.id());
        }
        if (this.cardUsesBox != null) {
            this.cardUsesBox.setValue(Integer.toString(Math.max(1, row.uses())));
        }
        if (this.cardItemBox != null) {
            this.cardItemBox.setValue(row.itemId());
        }
    }

    /** 卡 id 列表按逗号/空白切分，统一小写（与旧版 {@code splitCards} 一致）。 */
    private static List<String> splitCards(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        for (String part : raw.split("[,\\s]+")) {
            String trimmed = part.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }

    /** 耐久：非法或 &lt; 1 一律回落到 1（旧版同口径）。 */
    private static int parseUses(String raw) {
        try {
            return Math.max(1, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        this.draggingBar = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingBar) {
            int max = this.maxScroll();
            int travel = Math.max(1, LIST_HEIGHT - DnConfigChrome.thumbHeight(LIST_HEIGHT, this.rowCount() * ROW_H, 12));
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
            DnHubScreen.open();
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
