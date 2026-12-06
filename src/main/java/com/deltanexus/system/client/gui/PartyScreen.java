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
 * 队伍界面（0.6.0Beta B11a，用户 m08885 第 2 条；默认键 G；B12-C 按设计令牌重画）。
 *
 * <p>两种形态，由「我到底在不在队里」决定，不设页签：</p>
 * <ul>
 *   <li><b>未入队</b>：上半是「有哪些队」（队长名 / 人数 / 是否自动分队），点一行选中，
 *       底部「申请加入」；另有「建队」按钮。选中的队满了就不给申请（按钮置灰）。</li>
 *   <li><b>已入队</b>：上半是成员列表（队长第一行，标「队长」；每个成员右边显示准备状态），
 *       中间是待审批申请（只有队长看得到「批准 / 拒绝」按钮），底部是动作行：
 *       队长 = 自动分队开关 / 解散 / 关闭；队员 = 准备 / 离开 / 关闭。</li>
 * </ul>
 *
 * <p><b>为什么所有动作都只是发包</b>：谁能批、谁能踢、能不能建第二个队、队伍满没满，
 * 全部由服务端 {@code PartyManager} 判定。客户端只发意图，状态永远等
 * {@link S2CPartyStatePacket} 回来再画——本地乐观更新在「点了但没权限」时会让按钮
 * 闪一下又弹回去，比不响应更让人困惑。</p>
 *
 * <p><b>刷新策略</b>：打开时查一次；每次动作后服务端会主动把新状态推给全队，
 * 所以界面不需要轮询。{@code R} 键可手动重拉（与大厅一致）。</p>
 *
 * <p><b>B12-C 重画</b>（用户 m16874）：原来本类自带五个颜色字面量，其中
 * {@code ROW_BG_SELECTED = 0xFF2E4A2E} 是<b>深绿</b>——与本模组的单金强调色体系直接冲突
 * （全模组只有它一处绿），而且绿在色相上离「危险红」比离「强调金」更远，选中态反而不醒目。
 * 现在颜色全部来自 {@link DnTokens}、行与按钮全部走 {@link DnConfigChrome}：
 * 选中 = 暗金底 + 左侧 2px 金条，与大厅 / 终端 / 配置编辑器一致。</p>
 */
public final class PartyScreen extends Screen {

    // ---------------- 版面常量 ----------------
    private static final int PANEL_W = 400;
    private static final int PANEL_H = 300;
    private static final int PAD = 8;
    private static final int HEADER_H = DnConfigChrome.HEADER_BAR_H;
    private static final int ROW_H = 18;
    private static final int ROW_GAP = 2;
    private static final int SECTION_H = DnConfigChrome.SECTION_H;
    private static final int BTN_H = 20;
    private static final int BTN_GAP = 6;
    private static final int VISIBLE_ROWS = 5;
    /** 行内右侧留白（人数、状态字都从这里往回算）。 */
    private static final int ROW_INSET = 8;
    /** 行内文字左缩进（让出左侧选中金条）。 */
    private static final int ROW_TEXT_X = 8;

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

    /** 底部三枚按钮的单枚宽度（绘制与命中共用）。 */
    private int bottomBtnW() {
        return (bodyW() - BTN_GAP * 2) / 3;
    }

    /** 第 {@code index} 枚底部按钮的左边界（绘制与命中共用）。 */
    private int bottomBtnX(int index) {
        return bodyX() + index * (bottomBtnW() + BTN_GAP);
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, DnTokens.SCRIM);
        DnConfigChrome.panel(graphics, panelX(), panelY(), PANEL_W, PANEL_H);
        DnConfigChrome.headerBar(graphics, panelX(), panelY(), PANEL_W, HEADER_H);
        DnConfigChrome.titleInBar(graphics, font, panelX(), panelY(), PANEL_W, HEADER_H,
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
        int y = panelY() + HEADER_H + PAD;

        // 两行引导语：第一行是「你现在没有队」，第二行才是「怎么进队」。
        DnConfigChrome.hint(graphics, font, x, y, bodyW(), Component.translatable(KEY_NO_PARTY));
        y += SECTION_H;
        DnConfigChrome.hint(graphics, font, x, y, bodyW(), Component.translatable(KEY_LIST_HINT));
        y += SECTION_H;

        List<S2CPartyListPacket.Entry> entries = ClientPartyState.list();
        if (entries.isEmpty()) {
            DnConfigChrome.hint(graphics, font, x, y, bodyW(), Component.translatable(KEY_LIST_EMPTY));
        } else {
            int maxScroll = Math.max(0, entries.size() - VISIBLE_ROWS);
            listScroll = Math.max(0, Math.min(listScroll, maxScroll));
            hoveredParty = rowAt(mouseX, mouseY, y, Math.min(VISIBLE_ROWS, entries.size() - listScroll));
            for (int i = 0; i < VISIBLE_ROWS; i++) {
                int index = listScroll + i;
                if (index >= entries.size()) {
                    break;
                }
                renderPartyRow(graphics, entries.get(index), x, y + i * (ROW_H + ROW_GAP),
                        index == selectedParty, i == hoveredParty);
            }
        }

        // 底部按钮：建队 / 申请加入 / 关闭
        S2CPartyListPacket.Entry selected = selectedEntry(entries);
        boolean canApply = selected != null && selected.memberCount() < selected.maxSize();
        int btnW = bottomBtnW();
        DnConfigChrome.button(graphics, font, bottomBtnX(0), btnY(), btnW, BTN_H,
                Component.translatable(KEY_BTN_CREATE), inBtn(mouseX, mouseY, 0), true);
        DnConfigChrome.button(graphics, font, bottomBtnX(1), btnY(), btnW, BTN_H,
                Component.translatable(KEY_BTN_APPLY), inBtn(mouseX, mouseY, 1), canApply);
        DnConfigChrome.button(graphics, font, bottomBtnX(2), btnY(), btnW, BTN_H,
                Component.translatable(KEY_BTN_CLOSE), inBtn(mouseX, mouseY, 2), true);
    }

    /** 队伍列表的一行：队长名 + 人数 + 自动分队标记。 */
    private void renderPartyRow(GuiGraphics graphics, S2CPartyListPacket.Entry entry,
                                int x, int y, boolean selected, boolean hovered) {
        DnConfigChrome.listRow(graphics, x, y, bodyW(), ROW_H, hovered, selected);

        int textY = y + (ROW_H - font.lineHeight) / 2 + 1;
        String name = DnConfigChrome.ellipsize(font, entry.ownerName(), bodyW() - 130);
        graphics.drawString(font, name, x + ROW_TEXT_X, textY,
                selected ? DnTokens.ACCENT_BRIGHT : DnTokens.TEXT_PRIMARY, false);

        // 自动分队标记放在人数左边，两者都从右端往回排，互不覆盖。
        int right = x + bodyW() - ROW_INSET;
        boolean full = entry.memberCount() >= entry.maxSize();
        String count = entry.memberCount() + "/" + entry.maxSize();
        int countX = right - font.width(count);
        graphics.drawString(font, count, countX, textY,
                full ? DnTokens.WARN : DnTokens.TEXT_SECONDARY, false);

        if (entry.autoAssign()) {
            String mark = Component.translatable(KEY_AUTO_ON).getString();
            int markX = countX - 8 - font.width(mark);
            if (markX > x + ROW_TEXT_X) {
                graphics.drawString(font, mark, markX, textY, DnTokens.TEXT_FAINT, false);
            }
        }
    }

    /** 已入队：成员 + 待审批 + 动作行。 */
    private void renderPartyView(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = bodyX();
        int y = panelY() + HEADER_H + PAD;
        UUID self = Minecraft.getInstance().player == null
                ? null : Minecraft.getInstance().player.getUUID();
        boolean owner = ClientPartyState.isOwner(self);

        // --- 成员列表 ---
        List<S2CPartyStatePacket.Member> members = ClientPartyState.members();
        // ★ 不能写成 translatable(KEY_MEMBERS, size, maxSize)：这两个语言键没有 %s 占位符，
        // 多传的参数会被原版静默丢弃，界面上就只剩「成员」两个字、人数消失。
        y = DnConfigChrome.sectionHeader(graphics, font, x, y, bodyW(),
                Component.translatable(KEY_MEMBERS)
                        .append("  " + members.size() + "/" + ClientPartyState.maxSize()));

        for (S2CPartyStatePacket.Member member : members) {
            boolean isOwnerRow = ClientPartyState.isOwner(member.uuid());
            DnConfigChrome.listRow(graphics, x, y, bodyW(), ROW_H, false, isOwnerRow);
            int textY = y + (ROW_H - font.lineHeight) / 2 + 1;

            String name = isOwnerRow
                    ? member.name() + "  [" + Component.translatable(KEY_OWNER).getString() + "]"
                    : member.name();
            int nameColor = member.online() ? DnTokens.TEXT_PRIMARY : DnTokens.TEXT_FAINT;
            graphics.drawString(font, DnConfigChrome.ellipsize(font, name, bodyW() - 130),
                    x + ROW_TEXT_X, textY, nameColor, false);

            // 右侧状态：离线 > 已准备 > 未准备（离线优先级最高——离线的成员准备状态没意义）
            String status;
            int statusColor;
            if (!member.online()) {
                status = Component.translatable(KEY_OFFLINE).getString();
                statusColor = DnTokens.TEXT_FAINT;
            } else if (isOwnerRow) {
                // 队长不显示准备状态：队长的动作是「开始」，不是「准备」
                status = "";
                statusColor = DnTokens.TEXT_MUTED;
            } else if (member.ready()) {
                status = Component.translatable(KEY_READY).getString();
                statusColor = DnTokens.SUCCESS;
            } else {
                status = Component.translatable(KEY_UNREADY).getString();
                statusColor = DnTokens.WARN;
            }
            if (!status.isEmpty()) {
                graphics.drawString(font, status, x + bodyW() - ROW_INSET - font.width(status),
                        textY, statusColor, false);
            }
            y += ROW_H + ROW_GAP;
        }

        // --- 待审批（只有队长看得到） ---
        if (owner) {
            y += 4;
            List<S2CPartyStatePacket.Pending> pending = ClientPartyState.pending();
            y = DnConfigChrome.sectionHeader(graphics, font, x, y, bodyW(),
                    Component.translatable(KEY_PENDING).append("  " + pending.size()));

            if (pending.isEmpty()) {
                DnConfigChrome.hint(graphics, font, x, y, bodyW(),
                        Component.translatable(KEY_NO_PENDING));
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
        DnConfigChrome.listRow(graphics, x, y, bodyW(), ROW_H, false, false);
        int textY = y + (ROW_H - font.lineHeight) / 2 + 1;
        graphics.drawString(font, DnConfigChrome.ellipsize(font, pending.name(), bodyW() - 130),
                x + ROW_TEXT_X, textY, DnTokens.TEXT_PRIMARY, false);

        int btnW = 48;
        int btnH = ROW_H - 4;
        int btnTop = y + 2;
        int approveX = pendingApproveX(x);
        DnConfigChrome.button(graphics, font, approveX, btnTop, btnW, btnH,
                Component.translatable(KEY_BTN_APPROVE),
                DnConfigChrome.inRect(mouseX, mouseY, approveX, btnTop, btnW, btnH), true);
        int denyX = approveX + btnW + 4;
        DnConfigChrome.dangerButton(graphics, font, denyX, btnTop, btnW, btnH,
                Component.translatable(KEY_BTN_DENY),
                DnConfigChrome.inRect(mouseX, mouseY, denyX, btnTop, btnW, btnH));
    }

    /** 待审批行里「批准」按钮的左边界（绘制与命中共用）。 */
    private int pendingApproveX(int bodyLeft) {
        return bodyLeft + bodyW() - 48 * 2 - 12;
    }

    /** 动作行：队长 = 自动分队 / 解散 / 关闭；队员 = 准备 / 离开 / 关闭。 */
    private void renderPartyButtons(GuiGraphics graphics, boolean owner, int mouseX, int mouseY) {
        int btnW = bottomBtnW();
        int y = btnY();

        if (owner) {
            boolean auto = ClientPartyState.autoAssign();
            DnConfigChrome.button(graphics, font, bottomBtnX(0), y, btnW, BTN_H,
                    Component.translatable(KEY_BTN_AUTO)
                            .append(" ")
                            .append(Component.translatable(auto ? KEY_AUTO_ON : KEY_AUTO_OFF)),
                    inBtn(mouseX, mouseY, 0), true);
            DnConfigChrome.dangerButton(graphics, font, bottomBtnX(1), y, btnW, BTN_H,
                    Component.translatable(KEY_BTN_DISBAND), inBtn(mouseX, mouseY, 1));
            DnConfigChrome.button(graphics, font, bottomBtnX(2), y, btnW, BTN_H,
                    Component.translatable(KEY_BTN_CLOSE), inBtn(mouseX, mouseY, 2), true);
        } else {
            UUID self = Minecraft.getInstance().player == null
                    ? null : Minecraft.getInstance().player.getUUID();
            boolean ready = ClientPartyState.isReady(self);
            DnConfigChrome.button(graphics, font, bottomBtnX(0), y, btnW, BTN_H,
                    Component.translatable(ready ? KEY_BTN_UNREADY : KEY_BTN_READY),
                    inBtn(mouseX, mouseY, 0), true);
            DnConfigChrome.dangerButton(graphics, font, bottomBtnX(1), y, btnW, BTN_H,
                    Component.translatable(KEY_BTN_LEAVE), inBtn(mouseX, mouseY, 1));
            DnConfigChrome.button(graphics, font, bottomBtnX(2), y, btnW, BTN_H,
                    Component.translatable(KEY_BTN_CLOSE), inBtn(mouseX, mouseY, 2), true);
        }
    }

    /** 底部第 {@code index} 枚按钮是否被悬停。 */
    private boolean inBtn(double mouseX, double mouseY, int index) {
        return DnConfigChrome.inRect(mouseX, mouseY, bottomBtnX(index), btnY(), bottomBtnW(), BTN_H);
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
        int y = panelY() + HEADER_H + PAD + SECTION_H * 2;
        int row = rowAt(mouseX, mouseY, y,
                Math.min(VISIBLE_ROWS, Math.max(0, entries.size() - listScroll)));
        if (row >= 0) {
            selectedParty = listScroll + row;
            return true;
        }
        if (inBtn(mouseX, mouseY, 0)) {
            send(C2SPartyActionPacket.simple(C2SPartyActionPacket.ACTION_CREATE));
            return true;
        }
        if (inBtn(mouseX, mouseY, 1)) {
            S2CPartyListPacket.Entry selected = selectedEntry(entries);
            if (selected != null && selected.memberCount() < selected.maxSize()) {
                send(new C2SPartyActionPacket(C2SPartyActionPacket.ACTION_APPLY, selected.id()));
            }
            return true;
        }
        if (inBtn(mouseX, mouseY, 2)) {
            onClose();
            return true;
        }
        // 点面板外关闭
        if (!DnConfigChrome.inRect(mouseX, mouseY, panelX(), panelY(), PANEL_W, PANEL_H)) {
            onClose();
            return true;
        }
        return false;
    }

    private boolean clickPartyView(double mouseX, double mouseY) {
        int x = bodyX();
        int y = panelY() + HEADER_H + PAD + SECTION_H;
        UUID self = Minecraft.getInstance().player == null
                ? null : Minecraft.getInstance().player.getUUID();
        boolean owner = ClientPartyState.isOwner(self);

        // 成员行先算出来，才能知道待审批区的起点
        y += ClientPartyState.members().size() * (ROW_H + ROW_GAP);

        if (owner) {
            y += 4 + SECTION_H;
            List<S2CPartyStatePacket.Pending> pending = ClientPartyState.pending();
            int room = Math.max(1, (btnY() - 4 - y) / (ROW_H + ROW_GAP));
            int btnH = ROW_H - 4;
            int approveX = pendingApproveX(x);
            for (int i = 0; i < room; i++) {
                int index = pendingScroll + i;
                if (index >= pending.size()) {
                    break;
                }
                int rowY = y + i * (ROW_H + ROW_GAP) + 2;
                if (DnConfigChrome.inRect(mouseX, mouseY, approveX, rowY, 48, btnH)) {
                    send(new C2SPartyActionPacket(C2SPartyActionPacket.ACTION_APPROVE,
                            pending.get(index).uuid().toString()));
                    return true;
                }
                if (DnConfigChrome.inRect(mouseX, mouseY, approveX + 48 + 4, rowY, 48, btnH)) {
                    send(new C2SPartyActionPacket(C2SPartyActionPacket.ACTION_DENY,
                            pending.get(index).uuid().toString()));
                    return true;
                }
            }
        }

        if (owner) {
            if (inBtn(mouseX, mouseY, 0)) {
                send(C2SPartyActionPacket.flag(C2SPartyActionPacket.ACTION_SET_AUTO_ASSIGN,
                        !ClientPartyState.autoAssign()));
                return true;
            }
            if (inBtn(mouseX, mouseY, 1)) {
                send(C2SPartyActionPacket.simple(C2SPartyActionPacket.ACTION_DISBAND));
                return true;
            }
        } else {
            if (inBtn(mouseX, mouseY, 0)) {
                send(C2SPartyActionPacket.flag(C2SPartyActionPacket.ACTION_SET_READY,
                        !ClientPartyState.isReady(self)));
                return true;
            }
            if (inBtn(mouseX, mouseY, 1)) {
                send(C2SPartyActionPacket.simple(C2SPartyActionPacket.ACTION_LEAVE));
                return true;
            }
        }
        if (inBtn(mouseX, mouseY, 2)) {
            onClose();
            return true;
        }
        if (!DnConfigChrome.inRect(mouseX, mouseY, panelX(), panelY(), PANEL_W, PANEL_H)) {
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
