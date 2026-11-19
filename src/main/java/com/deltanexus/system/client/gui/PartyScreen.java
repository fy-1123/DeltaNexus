package com.deltanexus.system.client.gui;

import com.deltanexus.system.client.party.ClientPartyState;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SPartyActionPacket;
import com.deltanexus.system.network.packet.C2SPartyListQueryPacket;
import com.deltanexus.system.network.packet.S2CPartyListPacket;
import com.deltanexus.system.network.packet.S2CPartyStatePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.UUID;

/**
 * 队伍界面（0.6.0Beta B11a，用户 m08885 第 2 条；默认键 G）。
 *
 * <p>两种形态，由「我到底在不在队里」决定，不设页签：</p>
 * <ul>
 *   <li><b>未入队</b>：上半是「有哪些队」（队长名 / 人数 / 是否自动分队），点一行选中，
 *       底部「申请加入」；另有「建队」按钮。选中的队满了就不给申请（按钮置灰）。</li>
 *   <li><b>已入队</b>：上半是成员列表（队长第一行，标「队长」；每个成员右边显示准备状态），
 *       中间是待审批申请（只有队长看得到「批准 / 拒绝」按钮），底部是动作行：
 *       队长 = 自动分队开关 / 转让 / 解散；队员 = 准备 / 离开。</li>
 * </ul>
 *
 * <p><b>为什么所有动作都只是发包</b>：谁能批、谁能踢、能不能建第二个队、队伍满没满，
 * 全部由服务端 {@code PartyManager} 判定。客户端只发意图，状态永远等
 * {@link S2CPartyStatePacket} 回来再画——本地乐观更新在「点了但没权限」时会让按钮
 * 闪一下又弹回去，比不响应更让人困惑。</p>
 *
 * <p><b>刷新策略</b>：打开时查一次；每次动作后服务端会主动把新状态推给全队，
 * 所以界面不需要轮询。{@code R} 键可手动重拉（与大厅一致）。</p>
 */
public final class PartyScreen extends Screen {

    // ---------------- 版面常量 ----------------
    private static final int PANEL_W = 400;
    private static final int PANEL_H = 300;
    private static final int PAD = 8;
    private static final int HEADER_H = 26;
    private static final int ROW_H = 18;
    private static final int ROW_GAP = 2;
    private static final int SECTION_H = 14;
    private static final int BTN_H = 20;
    private static final int BTN_GAP = 6;
    private static final int VISIBLE_ROWS = 5;

    private static final int BACKDROP = 0x99101014;
    private static final int ROW_BG = 0xFF1B222B;
    private static final int ROW_BG_HOVER = 0xFF2A3644;
    private static final int ROW_BG_SELECTED = 0xFF2E4A2E;
    private static final int ROW_EDGE = 0xFF3C4A57;

    // ---------------- 语言键 ----------------
    private static final String KEY_TITLE = "gui.dn.party.title";
    private static final String KEY_NO_PARTY = "gui.dn.party.none";
    private static final String KEY_LIST_HINT = "gui.dn.party.list_hint";
    private static final String KEY_LIST_EMPTY = "gui.dn.party.list_empty";
    private static final String KEY_MEMBERS = "gui.dn.party.members";
    private static final String KEY_PENDING = "gui.dn.party.pending";
    private static final String KEY_NO_PENDING = "gui.dn.party.no_pending";
    private static final String KEY_OWNER = "gui.dn.party.owner";
    private static final String KEY_READY = "gui.dn.party.ready";
    private static final String KEY_UNREADY = "gui.dn.party.unready";
    private static final String KEY_OFFLINE = "gui.dn.party.offline";
    private static final String KEY_AUTO_ON = "gui.dn.party.auto_on";
    private static final String KEY_AUTO_OFF = "gui.dn.party.auto_off";
    private static final String KEY_BTN_CREATE = "gui.dn.party.create";
    private static final String KEY_BTN_APPLY = "gui.dn.party.apply";
    private static final String KEY_BTN_APPROVE = "gui.dn.party.approve";
    private static final String KEY_BTN_DENY = "gui.dn.party.deny";
    private static final String KEY_BTN_LEAVE = "gui.dn.party.leave";
    private static final String KEY_BTN_DISBAND = "gui.dn.party.disband";
    private static final String KEY_BTN_READY = "gui.dn.party.btn_ready";
    private static final String KEY_BTN_UNREADY = "gui.dn.party.btn_unready";
    private static final String KEY_BTN_AUTO = "gui.dn.party.btn_auto";
    private static final String KEY_BTN_CLOSE = "gui.dn.party.close";
    private static final String KEY_FULL = "gui.dn.party.full";

    /** 未入队时：当前选中的队伍下标（-1 = 未选中）。 */
    private int selectedParty = -1;
    /** 未入队时：队伍列表滚到的首行。 */
    private int listScroll;
    /** 未入队时：本帧鼠标悬停的行。 */
    private int hoveredParty = -1;
    /** 已入队时：待审批列表滚到的首行。 */
    private int pendingScroll;

    private PartyScreen() {
        super(Component.translatable(KEY_TITLE));
    }

    /** 打开界面（在主线程排队，避免从 tick 里直接 setScreen）。 */
    public static void open() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> minecraft.setScreen(new PartyScreen()));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------
    // 几何
    // ------------------------------------------------------------------

    private int panelX() {
        return (width - PANEL_W) / 2;
    }

    private int panelY() {
        return Math.max(2, (height - PANEL_H) / 2);
    }

    private int bodyX() {
        return panelX() + PAD;
    }

    private int bodyW() {
        return PANEL_W - PAD * 2;
    }

    private int btnY() {
        return panelY() + PANEL_H - BTN_H - PAD;
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, BACKDROP);
        DnUiTheme.drawPanel(graphics, font, panelX(), panelY(), PANEL_W, PANEL_H,
                Component.translatable(KEY_TITLE));

        if (ClientPartyState.hasParty()) {
            renderPartyView(graphics, mouseX, mouseY);
        } else {
            renderNoPartyView(graphics, mouseX, mouseY);
        }
    }

    /** 未入队：队伍列表 + 建队 / 申请 / 关闭。 */
    private void renderNoPartyView(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = bodyX();
        int y = panelY() + HEADER_H;

        DnUiTheme.drawStringWithShadow(graphics, font,
                Component.translatable(KEY_NO_PARTY).getString(), x, y, DnUiTheme.TEXT_MUTED);
        y += SECTION_H;

        String hint = Component.translatable(KEY_LIST_HINT).getString();
        DnUiTheme.drawStringWithShadow(graphics, font,
                DnUiTheme.truncatePx(font, hint, bodyW()), x, y, DnUiTheme.TEXT_MUTED);
        y += SECTION_H;

        List<S2CPartyListPacket.Entry> entries = ClientPartyState.list();
        if (entries.isEmpty()) {
            DnUiTheme.drawStringWithShadow(graphics, font,
                    Component.translatable(KEY_LIST_EMPTY).getString(), x, y, DnUiTheme.TEXT_WARNING);
        } else {
            int maxScroll = Math.max(0, entries.size() - VISIBLE_ROWS);
            listScroll = Math.max(0, Math.min(listScroll, maxScroll));
            hoveredParty = rowAt(mouseX, mouseY, y, Math.min(VISIBLE_ROWS, entries.size() - listScroll));
            for (int i = 0; i < VISIBLE_ROWS; i++) {
                int index = listScroll + i;
                if (index >= entries.size()) {
                    break;
                }
                renderPartyRow(graphics, entries.get(index), index, x, y + i * (ROW_H + ROW_GAP),
                        index == selectedParty, i == hoveredParty);
            }
        }

        // 底部按钮：建队 / 申请加入 / 关闭
        S2CPartyListPacket.Entry selected = selectedEntry(entries);
        boolean canApply = selected != null && selected.memberCount() < selected.maxSize();
        int btnW = (bodyW() - BTN_GAP * 2) / 3;
        DnPanelTheme.drawButton(graphics, font, x, btnY(), btnW, BTN_H,
                Component.translatable(KEY_BTN_CREATE).getString(), DnUiTheme.TEXT_PRIMARY,
                true, mouseX, mouseY);
        DnPanelTheme.drawButton(graphics, font, x + btnW + BTN_GAP, btnY(), btnW, BTN_H,
                Component.translatable(KEY_BTN_APPLY).getString(), DnUiTheme.TEXT_PRIMARY,
                canApply, mouseX, mouseY);
        DnPanelTheme.drawButton(graphics, font, x + (btnW + BTN_GAP) * 2, btnY(), btnW, BTN_H,
                Component.translatable(KEY_BTN_CLOSE).getString(), DnUiTheme.TEXT_PRIMARY,
                true, mouseX, mouseY);
    }

    /** 队伍列表的一行：队长名 + 人数 + 自动分队标记。 */
    private void renderPartyRow(GuiGraphics graphics, S2CPartyListPacket.Entry entry, int index,
                                int x, int y, boolean selected, boolean hovered) {
        int bg = selected ? ROW_BG_SELECTED : (hovered ? ROW_BG_HOVER : ROW_BG);
        graphics.fill(x, y, x + bodyW(), y + ROW_H, bg);
        graphics.renderOutline(x, y, bodyW(), ROW_H, hovered ? DnUiTheme.HOVER_BORDER : ROW_EDGE);

        String name = entry.ownerName();
        DnUiTheme.drawStringWithShadow(graphics, font,
                DnUiTheme.truncatePx(font, name, bodyW() - 120), x + 4, y + 5,
                selected ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_PRIMARY);

        boolean full = entry.memberCount() >= entry.maxSize();
        String count = entry.memberCount() + "/" + entry.maxSize();
        DnUiTheme.drawStringWithShadow(graphics, font, count,
                x + bodyW() - 6 - font.width(count), y + 5,
                full ? DnUiTheme.TEXT_WARNING : DnUiTheme.SECTION_TEXT);

        if (entry.autoAssign()) {
            String mark = Component.translatable(KEY_AUTO_ON).getString();
            DnUiTheme.drawStringWithShadow(graphics, font, mark,
                    x + bodyW() - 60 - font.width(mark), y + 5, DnUiTheme.TEXT_MUTED);
        }
    }

    /** 已入队：成员 + 待审批 + 动作行。 */
    private void renderPartyView(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = bodyX();
        int y = panelY() + HEADER_H;
        UUID self = Minecraft.getInstance().player == null
                ? null : Minecraft.getInstance().player.getUUID();
        boolean owner = ClientPartyState.isOwner(self);

        // --- 成员列表 ---
        List<S2CPartyStatePacket.Member> members = ClientPartyState.members();
        String memberTitle = Component.translatable(KEY_MEMBERS).getString()
                + "  " + members.size() + "/" + ClientPartyState.maxSize();
        DnUiTheme.drawStringWithShadow(graphics, font, memberTitle, x, y, DnUiTheme.SECTION_TEXT);
        y += SECTION_H;

        for (S2CPartyStatePacket.Member member : members) {
            boolean isOwnerRow = ClientPartyState.isOwner(member.uuid());
            graphics.fill(x, y, x + bodyW(), y + ROW_H, ROW_BG);
            graphics.renderOutline(x, y, bodyW(), ROW_H, ROW_EDGE);

            String name = isOwnerRow
                    ? member.name() + "  [" + Component.translatable(KEY_OWNER).getString() + "]"
                    : member.name();
            int nameColor = member.online() ? DnUiTheme.TEXT_PRIMARY : DnUiTheme.TEXT_MUTED;
            DnUiTheme.drawStringWithShadow(graphics, font,
                    DnUiTheme.truncatePx(font, name, bodyW() - 120), x + 4, y + 5, nameColor);

            // 右侧状态：离线 > 已准备 > 未准备（离线优先级最高——离线的成员准备状态没意义）
            String status;
            int statusColor;
            if (!member.online()) {
                status = Component.translatable(KEY_OFFLINE).getString();
                statusColor = DnUiTheme.TEXT_MUTED;
            } else if (isOwnerRow) {
                // 队长不显示准备状态：队长的动作是「开始」，不是「准备」
                status = "";
                statusColor = DnUiTheme.TEXT_MUTED;
            } else if (member.ready()) {
                status = Component.translatable(KEY_READY).getString();
                statusColor = DnUiTheme.SECTION_TEXT;
            } else {
                status = Component.translatable(KEY_UNREADY).getString();
                statusColor = DnUiTheme.TEXT_WARNING;
            }
            if (!status.isEmpty()) {
                DnUiTheme.drawStringWithShadow(graphics, font, status,
                        x + bodyW() - 6 - font.width(status), y + 5, statusColor);
            }
            y += ROW_H + ROW_GAP;
        }

        // --- 待审批（只有队长看得到） ---
        if (owner) {
            y += 4;
            List<S2CPartyStatePacket.Pending> pending = ClientPartyState.pending();
            String pendingTitle = Component.translatable(KEY_PENDING).getString()
                    + "  " + pending.size();
            DnUiTheme.drawStringWithShadow(graphics, font, pendingTitle, x, y, DnUiTheme.SECTION_TEXT);
            y += SECTION_H;

            if (pending.isEmpty()) {
                DnUiTheme.drawStringWithShadow(graphics, font,
                        Component.translatable(KEY_NO_PENDING).getString(), x, y, DnUiTheme.TEXT_MUTED);
            } else {
                // 待审批列表最多画到按钮行上方，超出部分靠滚轮
                int room = Math.max(1, (btnY() - 4 - y) / (ROW_H + ROW_GAP));
                int maxScroll = Math.max(0, pending.size() - room);
                pendingScroll = Math.max(0, Math.min(pendingScroll, maxScroll));
                for (int i = 0; i < room; i++) {
                    int index = pendingScroll + i;
                    if (index >= pending.size()) {
                        break;
                    }
                    renderPendingRow(graphics, pending.get(index), x, y + i * (ROW_H + ROW_GAP),
                            mouseX, mouseY);
                }
            }
        }

        renderPartyButtons(graphics, owner, mouseX, mouseY);
    }

    /** 一条待审批申请：名字 + 批准 / 拒绝。 */
    private void renderPendingRow(GuiGraphics graphics, S2CPartyStatePacket.Pending pending,
                                  int x, int y, int mouseX, int mouseY) {
        graphics.fill(x, y, x + bodyW(), y + ROW_H, ROW_BG);
        graphics.renderOutline(x, y, bodyW(), ROW_H, ROW_EDGE);

        DnUiTheme.drawStringWithShadow(graphics, font,
                DnUiTheme.truncatePx(font, pending.name(), bodyW() - 120), x + 4, y + 5,
                DnUiTheme.TEXT_PRIMARY);

        int btnW = 48;
        int approveX = x + bodyW() - btnW * 2 - 8;
        boolean hoverApprove = DnUiTheme.inRect(mouseX, mouseY, approveX, y + 1, btnW, ROW_H - 2);
        DnPanelTheme.drawButton(graphics, font, approveX, y + 1, btnW, ROW_H - 2,
                Component.translatable(KEY_BTN_APPROVE).getString(), DnUiTheme.TEXT_PRIMARY,
                true, hoverApprove ? (int) mouseX : -1, hoverApprove ? (int) mouseY : -1);
        boolean hoverDeny = DnUiTheme.inRect(mouseX, mouseY, approveX + btnW + 4, y + 1,
                btnW, ROW_H - 2);
        DnPanelTheme.drawButton(graphics, font, approveX + btnW + 4, y + 1, btnW, ROW_H - 2,
                Component.translatable(KEY_BTN_DENY).getString(), DnUiTheme.TEXT_WARNING,
                true, hoverDeny ? (int) mouseX : -1, hoverDeny ? (int) mouseY : -1);
    }

    /** 动作行：队长 = 自动分队 / 解散 / 关闭；队员 = 准备 / 离开 / 关闭。 */
    private void renderPartyButtons(GuiGraphics graphics, boolean owner, int mouseX, int mouseY) {
        int x = bodyX();
        int btnW = (bodyW() - BTN_GAP * 2) / 3;

        if (owner) {
            boolean auto = ClientPartyState.autoAssign();
            DnPanelTheme.drawButton(graphics, font, x, btnY(), btnW, BTN_H,
                    Component.translatable(KEY_BTN_AUTO).getString() + " "
                            + Component.translatable(auto ? KEY_AUTO_ON : KEY_AUTO_OFF).getString(),
                    DnUiTheme.TEXT_PRIMARY, true, mouseX, mouseY);
            DnPanelTheme.drawButton(graphics, font, x + btnW + BTN_GAP, btnY(), btnW, BTN_H,
                    Component.translatable(KEY_BTN_DISBAND).getString(), DnUiTheme.TEXT_WARNING,
                    true, mouseX, mouseY);
            DnPanelTheme.drawButton(graphics, font, x + (btnW + BTN_GAP) * 2, btnY(), btnW, BTN_H,
                    Component.translatable(KEY_BTN_CLOSE).getString(), DnUiTheme.TEXT_PRIMARY,
                    true, mouseX, mouseY);
        } else {
            UUID self = Minecraft.getInstance().player == null
                    ? null : Minecraft.getInstance().player.getUUID();
            boolean ready = ClientPartyState.isReady(self);
            DnPanelTheme.drawButton(graphics, font, x, btnY(), btnW, BTN_H,
                    Component.translatable(ready ? KEY_BTN_UNREADY : KEY_BTN_READY).getString(),
                    DnUiTheme.TEXT_PRIMARY, true, mouseX, mouseY);
            DnPanelTheme.drawButton(graphics, font, x + btnW + BTN_GAP, btnY(), btnW, BTN_H,
                    Component.translatable(KEY_BTN_LEAVE).getString(), DnUiTheme.TEXT_WARNING,
                    true, mouseX, mouseY);
            DnPanelTheme.drawButton(graphics, font, x + (btnW + BTN_GAP) * 2, btnY(), btnW, BTN_H,
                    Component.translatable(KEY_BTN_CLOSE).getString(), DnUiTheme.TEXT_PRIMARY,
                    true, mouseX, mouseY);
        }
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    /**
     * @param top 列表首行的 y
     * @param rows 本帧可见行数
     * @return 命中的可见行下标（0 起，相对当前滚动位置）；未命中 -1
     */
    private int rowAt(double mouseX, double mouseY, int top, int rows) {
        if (mouseX < bodyX() || mouseX > bodyX() + bodyW()) {
            return -1;
        }
        int offset = (int) (mouseY - top);
        if (offset < 0) {
            return -1;
        }
        int index = offset / (ROW_H + ROW_GAP);
        if (index >= rows) {
            return -1;
        }
        // 落在行间空隙里不算命中
        if (offset - index * (ROW_H + ROW_GAP) > ROW_H) {
            return -1;
        }
        return index;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (ClientPartyState.hasParty()) {
            return clickPartyView(mouseX, mouseY);
        }
        return clickNoPartyView(mouseX, mouseY);
    }

    private boolean clickNoPartyView(double mouseX, double mouseY) {
        List<S2CPartyListPacket.Entry> entries = ClientPartyState.list();
        int x = bodyX();
        int y = panelY() + HEADER_H + SECTION_H * 2;
        int row = rowAt(mouseX, mouseY, y, Math.min(VISIBLE_ROWS, Math.max(0, entries.size() - listScroll)));
        if (row >= 0) {
            selectedParty = listScroll + row;
            return true;
        }
        int btnW = (bodyW() - BTN_GAP * 2) / 3;
        if (DnUiTheme.inRect(mouseX, mouseY, x, btnY(), btnW, BTN_H)) {
            send(C2SPartyActionPacket.simple(C2SPartyActionPacket.ACTION_CREATE));
            return true;
        }
        if (DnUiTheme.inRect(mouseX, mouseY, x + btnW + BTN_GAP, btnY(), btnW, BTN_H)) {
            S2CPartyListPacket.Entry selected = selectedEntry(entries);
            if (selected != null && selected.memberCount() < selected.maxSize()) {
                send(new C2SPartyActionPacket(C2SPartyActionPacket.ACTION_APPLY, selected.id()));
            }
            return true;
        }
        if (DnUiTheme.inRect(mouseX, mouseY, x + (btnW + BTN_GAP) * 2, btnY(), btnW, BTN_H)) {
            onClose();
            return true;
        }
        // 点面板外关闭
        if (mouseX < panelX() || mouseX > panelX() + PANEL_W
                || mouseY < panelY() || mouseY > panelY() + PANEL_H) {
            onClose();
            return true;
        }
        return false;
    }

    private boolean clickPartyView(double mouseX, double mouseY) {
        int x = bodyX();
        int y = panelY() + HEADER_H + SECTION_H;
        UUID self = Minecraft.getInstance().player == null
                ? null : Minecraft.getInstance().player.getUUID();
        boolean owner = ClientPartyState.isOwner(self);

        // 成员行先算出来，才能知道待审批区的起点
        y += ClientPartyState.members().size() * (ROW_H + ROW_GAP);

        if (owner) {
            y += 4 + SECTION_H;
            List<S2CPartyStatePacket.Pending> pending = ClientPartyState.pending();
            int room = Math.max(1, (btnY() - 4 - y) / (ROW_H + ROW_GAP));
            for (int i = 0; i < room; i++) {
                int index = pendingScroll + i;
                if (index >= pending.size()) {
                    break;
                }
                int rowY = y + i * (ROW_H + ROW_GAP);
                int btnW = 48;
                int approveX = x + bodyW() - btnW * 2 - 8;
                if (DnUiTheme.inRect(mouseX, mouseY, approveX, rowY + 1, btnW, ROW_H - 2)) {
                    send(new C2SPartyActionPacket(C2SPartyActionPacket.ACTION_APPROVE,
                            pending.get(index).uuid().toString()));
                    return true;
                }
                if (DnUiTheme.inRect(mouseX, mouseY, approveX + btnW + 4, rowY + 1,
                        btnW, ROW_H - 2)) {
                    send(new C2SPartyActionPacket(C2SPartyActionPacket.ACTION_DENY,
                            pending.get(index).uuid().toString()));
                    return true;
                }
            }
        }

        int btnW = (bodyW() - BTN_GAP * 2) / 3;
        if (owner) {
            if (DnUiTheme.inRect(mouseX, mouseY, x, btnY(), btnW, BTN_H)) {
                send(C2SPartyActionPacket.flag(C2SPartyActionPacket.ACTION_SET_AUTO_ASSIGN,
                        !ClientPartyState.autoAssign()));
                return true;
            }
            if (DnUiTheme.inRect(mouseX, mouseY, x + btnW + BTN_GAP, btnY(), btnW, BTN_H)) {
                send(C2SPartyActionPacket.simple(C2SPartyActionPacket.ACTION_DISBAND));
                return true;
            }
        } else {
            if (DnUiTheme.inRect(mouseX, mouseY, x, btnY(), btnW, BTN_H)) {
                send(C2SPartyActionPacket.flag(C2SPartyActionPacket.ACTION_SET_READY,
                        !ClientPartyState.isReady(self)));
                return true;
            }
            if (DnUiTheme.inRect(mouseX, mouseY, x + btnW + BTN_GAP, btnY(), btnW, BTN_H)) {
                send(C2SPartyActionPacket.simple(C2SPartyActionPacket.ACTION_LEAVE));
                return true;
            }
        }
        if (DnUiTheme.inRect(mouseX, mouseY, x + (btnW + BTN_GAP) * 2, btnY(), btnW, BTN_H)) {
            onClose();
            return true;
        }
        if (mouseX < panelX() || mouseX > panelX() + PANEL_W
                || mouseY < panelY() || mouseY > panelY() + PANEL_H) {
            onClose();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (ClientPartyState.hasParty()) {
            List<S2CPartyStatePacket.Pending> pending = ClientPartyState.pending();
            if (!pending.isEmpty() && mouseX >= bodyX() && mouseX <= bodyX() + bodyW()) {
                pendingScroll = Math.max(0, Math.min(
                        Math.max(0, pending.size() - 1), pendingScroll - (int) Math.round(delta)));
                return true;
            }
            return super.mouseScrolled(mouseX, mouseY, delta);
        }
        List<S2CPartyListPacket.Entry> entries = ClientPartyState.list();
        int maxScroll = Math.max(0, entries.size() - VISIBLE_ROWS);
        if (maxScroll > 0 && mouseX >= bodyX() && mouseX <= bodyX() + bodyW()) {
            listScroll = Math.max(0, Math.min(maxScroll, listScroll - (int) Math.round(delta)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_R) {
            PacketHandler.sendToServer(new C2SPartyListQueryPacket());
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            minecraft.setScreen(null);
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private void send(C2SPartyActionPacket packet) {
        PacketHandler.sendToServer(packet);
    }

    private S2CPartyListPacket.Entry selectedEntry(List<S2CPartyListPacket.Entry> entries) {
        if (selectedParty < 0 || selectedParty >= entries.size()) {
            return null;
        }
        return entries.get(selectedParty);
    }
}
