package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.client.match.ClientMatchState;
import com.deltanexus.system.client.match.ClientValueState;
import com.deltanexus.system.client.party.ClientPartyState;
import com.deltanexus.system.match.core.MatchLobbyEntry;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchStatus;
import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SMatchJoinPacket;
import com.deltanexus.system.network.packet.C2SLoadoutOpenPacket;
import com.deltanexus.system.network.packet.C2SMatchListQueryPacket;
import com.deltanexus.system.network.packet.C2SMatchLeavePacket;
import com.deltanexus.system.network.packet.C2SMatchReadyPacket;
import com.deltanexus.system.network.packet.C2SMatchValueQueryPacket;
import com.deltanexus.system.network.packet.C2SPartyActionPacket;
import com.deltanexus.system.network.packet.C2SPartyListQueryPacket;
import com.deltanexus.system.network.packet.S2CMatchJoinResultPacket;
import com.deltanexus.system.network.packet.S2CPartyListPacket;
import com.deltanexus.system.network.packet.S2CPartyStatePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 开始游戏页（0.6.16 15期改版）：战局详情 + 队伍面板（并进本页，不再有独立队伍页签）+
 * 右下角操作区「战局选择 / 战备 / 匹配（准备 / 取消）」。
 *
 * <p>数据全部只读缓存：战局列表 {@link ClientMatchState}、准入价值 {@link ClientValueState}、
 * 队伍 {@link ClientPartyState}。所有动作只发意图包，服务端才是事实源。</p>
 *
 * <p>「战局选择」打开居中的战局选择面板（列表行复用原列布局），点一行选中并查询该局准入价值，
 * 再点一次关闭；ESC 先关面板、面板没开时关界面；R 刷新列表 / 价值 / 队伍。</p>
 */
public class MatchLobbyScreen extends Screen {

    // ---------------- 战局列表 / 选择面板列布局 ----------------
    private static final int ROW_H = 24;
    private static final int VISIBLE_ROWS = 6;
    private static final int COL_TEXT = 8;
    private static final int COL_NAME_W = 116;
    private static final int COL_TEAM = 130;
    private static final int COL_TEAM_W = 54;
    private static final int COL_SELF = 188;
    private static final int COL_STATUS = 250;
    private static final int COL_PLAYERS = 322;
    private static final int COL_TIME_INSET = 8;

    // ---------------- 通用 ----------------
    private static final int BTN_H = 20;
    private static final int BTN_GAP = 6;
    private static final int HEADER_BAR_H = DnConfigChrome.HEADER_BAR_H;
    private static final int MARGIN = 12;
    private static final int PANEL_GAP = 12;

    // ---------------- 队伍面板 ----------------
    private static final int PARTY_ROW_H = 18;
    private static final int PARTY_ROW_GAP = 2;
    private static final int PARTY_VISIBLE_ROWS = 5;
    private static final int PARTY_ROW_INSET = 8;
    private static final int PARTY_ROW_TEXT_X = 8;
    private static final int PARTY_SECTION_H = DnConfigChrome.SECTION_H;
    private static final int PARTY_PAD = 8;

    // ---------------- 布局（每帧重算） ----------------
    private int raidX, raidY, raidW, raidH;
    private int partyX, partyY, partyW, partyH;
    private int dockY;
    private int selectX, selectW;
    private int loadoutX, loadoutW;
    private int matchX, matchW;
    private int pickX, pickY, pickW, pickH;
    private int listX, listY, listW, listH;

    private MatchType type;
    private int scrollRow;
    private int selectedIndex = -1;
    private int hoveredRow = -1;
    /** 「战局选择」面板是否打开。 */
    private boolean pickerOpen;

    // 队伍面板滚动 / 选中状态
    private int partyListScroll;
    private int selectedParty = -1;
    private int hoveredParty = -1;
    private int pendingScroll;

    private long lastAutoRefreshMs;
    private static final long AUTO_REFRESH_MS = 2000L;

    private final Component titleText;

    public MatchLobbyScreen() {
        this(MatchType.RAID);
    }

    public MatchLobbyScreen(MatchType type) {
        super(titleOf(type));
        this.type = type == null ? MatchType.RAID : type;
        this.titleText = titleOf(this.type);
    }

    /** 打开开始游戏页（客户端快捷键 / 顶栏 / 指令都走这里）。 */
    public static void open() {
        open(MatchType.RAID);
    }

    public static void open(MatchType type) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.setScreen(new MatchLobbyScreen(type)));
    }

    private static Component titleOf(MatchType type) {
        // 0.6.16（15期）：顶栏首页叫「开始游戏」；保留旧键兜底
        return Component.translatableWithFallback("gui.dn.hub.match.title", "开始游戏");
    }

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    @Override
    protected void init() {
        super.init();
        layout();
        scrollRow = 0;
        if (selectedIndex >= ClientMatchState.entries(type).size()) {
            selectedIndex = -1;
        }
        if (!ClientMatchState.arrived(type) || ClientMatchState.entries(type).isEmpty()) {
            sendListQuery(type);
        }
        sendValueQuery(null);
        // 15期：队伍并进本页，进来就拉一次队伍列表
        if (minecraft != null && minecraft.player != null) {
            PacketHandler.sendToServer(new C2SPartyListQueryPacket());
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 每帧按窗口、顶栏高度与字体宽度重算版面。 */
    private void layout() {
        int top = DnShellNav.barHeight();
        int totalW = Math.max(320, Math.min(width - MARGIN * 2, 1080));
        int contentX = (width - totalW) / 2;
        int contentY = top + 10;

        // 右下角操作区（dock）：从右往左排「匹配 / 战备 / 战局选择」
        dockY = height - 12 - BTN_H;
        int panelsH = Math.max(120, dockY - 10 - contentY);

        selectW = Math.max(84, font.width(Component.translatable("gui.dn.match.pick").getString()) + 28);
        loadoutW = Math.max(70, font.width(Component.translatable("gui.dn.match.loadout").getString()) + 32);
        matchW = Math.max(104, font.width(actionLabel(ClientMatchState.hasSelf(), ClientPartyState.hasParty(),
                ClientPartyState.hasParty() && ClientPartyState.isOwner(playerUuid())).getString()) + 40);
        matchX = contentX + totalW - matchW;
        loadoutX = matchX - BTN_GAP - loadoutW;
        selectX = loadoutX - BTN_GAP - selectW;

        int leftW = (int) (totalW * 0.52);
        if (totalW < 520) {
            leftW = totalW;
        }
        leftW = Math.max(180, Math.min(leftW, totalW - 180 - PANEL_GAP));
        raidX = contentX;
        raidY = contentY;
        raidW = leftW;
        raidH = panelsH;
        partyX = contentX + leftW + PANEL_GAP;
        partyY = contentY;
        partyW = Math.max(0, totalW - leftW - PANEL_GAP);
        partyH = panelsH;

        // 战局选择面板（居中）
        pickW = Math.max(300, Math.min(width - 48, 560));
        pickH = Math.min(height - 24, 46 + VISIBLE_ROWS * ROW_H + 24);
        pickX = (width - pickW) / 2;
        pickY = Math.max(top + 8, (height - pickH) / 2);
        listX = pickX + 8;
        listY = pickY + 42;
        listW = pickW - 16;
        listH = VISIBLE_ROWS * ROW_H;
    }

    @Override
    public void tick() {
        super.tick();
        long now = System.currentTimeMillis();
        if (now - lastAutoRefreshMs < AUTO_REFRESH_MS) {
            return;
        }
        lastAutoRefreshMs = now;
        sendListQuery(type);
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        layout();
        renderBackground(gg);
        List<MatchLobbyEntry> entries = ClientMatchState.entries(type);
        clampSelection(entries);
        hoveredRow = -1;

        renderRaidPanel(gg, entries);
        renderPartyPanel(gg, mouseX, mouseY);
        renderDock(gg, entries, mouseX, mouseY);

        if (pickerOpen) {
            renderPicker(gg, entries, mouseX, mouseY);
        }

        super.render(gg, mouseX, mouseY, partialTick);
        // 0.6.15：常驻顶栏（最后画）
        DnShellNav.render(gg, font, width, this, DnShellNav.MATCH, mouseX, mouseY);
    }

    /** 左面板：开始游戏标题 + 自己的状态 + 当前选中战局详情 + 错误 / 准入价值行。 */
    private void renderRaidPanel(GuiGraphics gg, List<MatchLobbyEntry> entries) {
        DnConfigChrome.panel(gg, raidX, raidY, raidW, raidH);
        DnConfigChrome.headerBar(gg, raidX, raidY, raidW, HEADER_BAR_H);
        DnConfigChrome.titleInBar(gg, font, raidX, raidY, raidW, HEADER_BAR_H, this.titleText);
        renderSelfStatus(gg, raidX, raidW);

        int x = raidX + 12;
        int w = raidW - 24;
        int y = raidY + HEADER_BAR_H + 10;
        MatchLobbyEntry entry = selected(entries);
        if (entry == null) {
            gg.drawString(font, Component.translatable("gui.dn.match.none_selected").getString(),
                    x, y + 8, DnTokens.TEXT_MUTED, false);
            gg.drawString(font, Component.translatable("gui.dn.match.none_selected_hint").getString(),
                    x, y + 24, DnTokens.TEXT_FAINT, false);
        } else {
            String name = DnConfigChrome.ellipsize(font, entry.displayName(), w);
            gg.drawString(font, name, x, y, DnTokens.ACCENT_BRIGHT, false);
            y += 20;
            String status = statusLabel(entry.status()).getString() + " · " + phaseLabel(entry.phase()).getString();
            gg.drawString(font, status, x, y, statusColor(entry.status()), false);
            y += 14;
            String players = entry.playersText();
            if (entry.hasTeamLimits()) {
                players = players + " · " + entry.teamSize() + "~" + entry.teamMaxSize();
            }
            gg.drawString(font, players, x, y, DnTokens.TEXT_SECONDARY, false);
            y += 14;
            String time = countdownText(entry.secondsLeft());
            gg.drawString(font, time, x, y, DnTokens.TEXT_FAINT, false);
            y += 14;
            String blockKey = blockReasonKey(entry);
            if (!blockKey.isEmpty()) {
                gg.drawString(font, DnConfigChrome.ellipsize(font, Component.translatable(blockKey).getString(), w),
                        x, y, DnTokens.WARN, false);
            }
        }
        // 底部：错误行 + 准入价值行
        renderError(gg, x, raidY + raidH - 30, w);
        renderValueLine(gg, x, raidY + raidH - 18, w);
    }

    /** 标题条右端：已在局内显示战局展示名 + 准备状态，否则显示「未加入战局」。 */
    private void renderSelfStatus(GuiGraphics gg, int panelX, int panelW) {
        Component text;
        int color;
        if (ClientMatchState.hasSelf()) {
            text = Component.translatable("gui.dn.match.self",
                    selfMatchDisplayName(),
                    Component.translatable(ClientMatchState.ready()
                            ? "gui.dn.match.ready_on" : "gui.dn.match.ready_off"));
            color = DnTokens.ACCENT;
        } else {
            text = Component.translatable("gui.dn.match.self_none");
            color = DnTokens.TEXT_FAINT;
        }
        String label = DnConfigChrome.ellipsize(font, text.getString(), panelW - 120);
        int ty = raidY + (HEADER_BAR_H - font.lineHeight) / 2 + 1;
        gg.drawString(font, label, panelX + panelW - 9 - font.width(label), ty, color, false);
    }

    private static String selfMatchDisplayName() {
        String selfId = ClientMatchState.selfMatchId();
        if (selfId == null || selfId.isBlank()) {
            return "";
        }
        for (MatchType t : MatchType.values()) {
            for (MatchLobbyEntry entry : ClientMatchState.entries(t)) {
                if (selfId.equals(entry.id())) {
                    String name = entry.displayName();
                    return name == null || name.isBlank() ? selfId : name;
                }
            }
        }
        return selfId;
    }

    // ---------------- 战局选择面板 ----------------

    private void renderPicker(GuiGraphics gg, List<MatchLobbyEntry> entries, int mouseX, int mouseY) {
        gg.fill(0, DnShellNav.barHeight(), width, height, DnTokens.SCRIM);
        DnConfigChrome.panel(gg, pickX, pickY, pickW, pickH);
        DnConfigChrome.headerBar(gg, pickX, pickY, pickW, HEADER_BAR_H);
        DnConfigChrome.titleInBar(gg, font, pickX, pickY, pickW, HEADER_BAR_H,
                Component.translatable("gui.dn.match.pick"));
        DnConfigChrome.sectionHeader(gg, font, listX, pickY + 26, listW,
                Component.translatable("gui.dn.match.section.list"));
        hoveredRow = rowIndexAt(mouseX, mouseY, entries.size());
        renderList(gg, entries, mouseX, mouseY);
        gg.drawString(font, Component.translatable("gui.dn.match.pick_hint").getString(),
                pickX + 10, pickY + pickH - 16, DnTokens.TEXT_FAINT, false);
        if (hoveredRow >= 0 && hoveredRow < entries.size()) {
            MatchLobbyEntry entry = entries.get(hoveredRow);
            String blockKey = blockReasonKey(entry);
            if (!blockKey.isEmpty()) {
                gg.renderTooltip(font, Component.translatable(blockKey), mouseX, mouseY);
            } else {
                gg.renderTooltip(font, Component.translatable("gui.dn.match.tip.value",
                        valueText(entry.minValue()), valueText(entry.maxValue())), mouseX, mouseY);
            }
        }
    }

    private void renderList(GuiGraphics gg, List<MatchLobbyEntry> entries, int mouseX, int mouseY) {
        if (entries.isEmpty()) {
            String empty = Component.translatable("gui.dn.match.empty").getString();
            gg.drawString(font, empty, listX + (listW - font.width(empty)) / 2, listY + 40,
                    DnTokens.TEXT_MUTED, false);
            String hint = Component.translatable("gui.dn.match.empty_hint").getString();
            gg.drawString(font, hint, listX + (listW - font.width(hint)) / 2, listY + 56,
                    DnTokens.TEXT_FAINT, false);
            return;
        }

        int maxScroll = maxScroll(entries.size());
        scrollRow = Math.max(0, Math.min(maxScroll, scrollRow));

        gg.enableScissor(listX, listY, listX + listW, listY + listH);
        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int index = scrollRow + row;
            if (index >= entries.size()) {
                break;
            }
            renderRow(gg, entries.get(index), index, listX, listY + row * ROW_H);
        }
        gg.disableScissor();

        if (maxScroll > 0) {
            DnConfigChrome.scrollbar(gg, listX + listW - 4, listY, listH,
                    entries.size() * ROW_H, scrollRow * ROW_H, false);
        }
    }

    private void renderRow(GuiGraphics gg, MatchLobbyEntry entry, int index, int rowX, int rowY) {
        boolean selected = index == selectedIndex;
        boolean hovered = index == hoveredRow;
        boolean self = ClientMatchState.hasSelf() && ClientMatchState.selfMatchId().equals(entry.id());

        DnConfigChrome.listRow(gg, rowX, rowY, listW, ROW_H - 1, hovered, selected || self);

        int textY = rowY + (ROW_H - font.lineHeight) / 2 + 1;

        String name = DnConfigChrome.ellipsize(font, entry.displayName(), COL_NAME_W);
        gg.drawString(font, name, rowX + COL_TEXT, textY,
                self ? DnTokens.ACCENT_BRIGHT : DnTokens.TEXT_PRIMARY, false);

        String blockKey = blockReasonKey(entry);
        if (!blockKey.isEmpty()) {
            String text = DnConfigChrome.ellipsize(font,
                    Component.translatable(blockKey).getString(), COL_TEAM_W);
            gg.drawString(font, text, rowX + COL_TEAM, textY, DnTokens.WARN, false);
        } else if (ClientPartyState.hasParty()) {
            int partySize = ClientPartyState.members().size();
            boolean fits = entry.teamSize() <= 0 || partySize >= entry.teamSize();
            boolean tooBig = entry.teamMaxSize() > 0 && partySize > entry.teamMaxSize();
            String text = DnConfigChrome.ellipsize(font,
                    Component.translatable("gui.dn.match.row_party", partySize).getString(),
                    COL_TEAM_W);
            gg.drawString(font, text, rowX + COL_TEAM, textY,
                    fits && !tooBig ? DnTokens.TEXT_FAINT : DnTokens.WARN, false);
        }

        if (self) {
            boolean isReady = ClientMatchState.ready();
            gg.drawString(font,
                    Component.translatable(isReady ? "gui.dn.match.ready_on" : "gui.dn.match.ready_off")
                            .getString(),
                    rowX + COL_SELF, textY,
                    isReady ? DnTokens.SUCCESS : DnTokens.TEXT_FAINT, false);
        }

        gg.drawString(font, statusLabel(entry.status()).getString(),
                rowX + COL_STATUS, textY, statusColor(entry.status()), false);

        String playersText = entry.playersText();
        if (entry.hasTeamLimits()) {
            playersText = playersText + " · " + entry.teamSize() + "~" + entry.teamMaxSize();
        }
        gg.drawString(font, playersText, rowX + COL_PLAYERS, textY, DnTokens.TEXT_FAINT, false);

        String countdown = countdownText(entry.secondsLeft());
        int countdownColor = entry.secondsLeft() > 0 && entry.secondsLeft() <= 10
                ? DnTokens.WARN : DnTokens.TEXT_FAINT;
        gg.drawString(font, countdown,
                rowX + listW - COL_TIME_INSET - font.width(countdown), textY, countdownColor, false);
    }

    private static String blockReasonKey(MatchLobbyEntry entry) {
        if (ClientPartyState.hasParty() && !ClientMatchState.hasSelf()) {
            int partySize = ClientPartyState.members().size();
            if (entry.teamSize() > 1 && partySize < entry.teamSize()) {
                return "gui.dn.match.block.party_too_small";
            }
            if (entry.teamMaxSize() > 0 && partySize > entry.teamMaxSize()) {
                return "gui.dn.match.block.party_too_large";
            }
        }
        String reason = entry.blockReason();
        if (reason == null || reason.isEmpty()) {
            return "";
        }
        return com.deltanexus.system.match.party.PartyGate.shortKey(reason);
    }

    private void renderError(GuiGraphics gg, int x, int y, int w) {
        String error = ClientMatchState.lastError();
        if (error == null || error.isEmpty()) {
            return;
        }
        String full = error + valueDetailSuffix();
        String label = DnConfigChrome.ellipsize(font,
                Component.translatable("gui.dn.match.error", full).getString(), w);
        gg.drawString(font, label, x, y, DnTokens.DANGER, false);
    }

    private void renderValueLine(GuiGraphics gg, int x, int y, int w) {
        if (!ClientValueState.received()) {
            gg.drawString(font, Component.translatable("gui.dn.match.value_none").getString(),
                    x, y, DnTokens.TEXT_FAINT, false);
            return;
        }
        ClientValueState.Value value = ClientValueState.value();
        String label = Component.translatable("gui.dn.match.value").getString();
        String range = valueText(value.total())
                + " / " + valueText(value.min())
                + (value.max() > 0L ? " ~ " + valueText(value.max()) : "");
        int color = value.allowed() ? DnTokens.ACCENT : DnTokens.WARN;
        gg.drawString(font, label, x, y, DnTokens.TEXT_FAINT, false);
        gg.drawString(font, range, x + w - font.width(range), y, color, false);
    }

    // ---------------- 队伍面板 ----------------

    private void renderPartyPanel(GuiGraphics gg, int mouseX, int mouseY) {
        if (partyW < 80) {
            return;
        }
        DnConfigChrome.panel(gg, partyX, partyY, partyW, partyH);
        DnConfigChrome.headerBar(gg, partyX, partyY, partyW, HEADER_BAR_H);
        boolean hasParty = ClientPartyState.hasParty();
        Component ptitle = Component.translatable("gui.dn.party.title");
        if (hasParty) {
            ptitle = ptitle.copy().append("  " + ClientPartyState.members().size() + "/" + ClientPartyState.maxSize());
        }
        DnConfigChrome.titleInBar(gg, font, partyX, partyY, partyW, HEADER_BAR_H, ptitle);
        int x = partyBodyX();
        int w = partyBodyW();
        int y = partyY + HEADER_BAR_H + 8;
        if (hasParty) {
            renderPartyMembers(gg, x, y, w, mouseX, mouseY);
        } else {
            renderPartyList(gg, x, y, w, mouseX, mouseY);
        }
    }

    private int partyBodyX() {
        return partyX + PARTY_PAD;
    }

    private int partyBodyW() {
        return Math.max(40, partyW - PARTY_PAD * 2);
    }

    private int partyBtnY() {
        return partyY + partyH - BTN_H - PARTY_PAD;
    }

    private int partyBtnW() {
        return Math.max(30, (partyBodyW() - BTN_GAP) / 2);
    }

    private int partyBtnX(int index) {
        return partyBodyX() + index * (partyBtnW() + BTN_GAP);
    }

    private boolean inPartyBtn(double mouseX, double mouseY, int index) {
        return DnConfigChrome.inRect(mouseX, mouseY, partyBtnX(index), partyBtnY(), partyBtnW(), BTN_H);
    }

    private void renderPartyMembers(GuiGraphics gg, int x, int y, int w, int mouseX, int mouseY) {
        UUID self = playerUuid();
        boolean owner = ClientPartyState.isOwner(self);
        List<S2CPartyStatePacket.Member> members = ClientPartyState.members();
        int rowX = x + 2;
        int rowW = w - 4;
        for (S2CPartyStatePacket.Member member : members) {
            if (y + PARTY_ROW_H > partyBtnY() - 6) {
                break;
            }
            boolean ownerRow = ClientPartyState.isOwner(member.uuid());
            DnConfigChrome.listRow(gg, rowX, y, rowW, PARTY_ROW_H, false, ownerRow);
            int textY = y + (PARTY_ROW_H - font.lineHeight) / 2 + 1;
            String name = ownerRow
                    ? member.name() + "  [" + Component.translatable("gui.dn.party.owner").getString() + "]"
                    : member.name();
            int nameColor = member.online() ? DnTokens.TEXT_PRIMARY : DnTokens.TEXT_FAINT;
            gg.drawString(font, DnConfigChrome.ellipsize(font, name, rowW - 70),
                    rowX + PARTY_ROW_TEXT_X, textY, nameColor, false);
            String status;
            int statusColor;
            if (!member.online()) {
                status = Component.translatable("gui.dn.party.offline").getString();
                statusColor = DnTokens.TEXT_FAINT;
            } else if (ownerRow) {
                status = "";
                statusColor = DnTokens.TEXT_MUTED;
            } else if (member.ready()) {
                status = Component.translatable("gui.dn.party.ready").getString();
                statusColor = DnTokens.SUCCESS;
            } else {
                status = Component.translatable("gui.dn.party.unready").getString();
                statusColor = DnTokens.WARN;
            }
            if (!status.isEmpty()) {
                gg.drawString(font, status, rowX + rowW - PARTY_ROW_INSET - font.width(status),
                        textY, statusColor, false);
            }
            y += PARTY_ROW_H + PARTY_ROW_GAP;
        }

        if (owner) {
            List<S2CPartyStatePacket.Pending> pending = ClientPartyState.pending();
            y += 4;
            y = DnConfigChrome.sectionHeader(gg, font, rowX, y, rowW,
                    Component.translatable("gui.dn.party.pending").copy().append("  " + pending.size()));
            if (pending.isEmpty()) {
                DnConfigChrome.hint(gg, font, rowX, y, rowW, Component.translatable("gui.dn.party.no_pending"));
            } else {
                int room = Math.max(0, (partyBtnY() - 6 - y) / (PARTY_ROW_H + PARTY_ROW_GAP));
                int maxScroll = Math.max(0, pending.size() - room);
                pendingScroll = Math.max(0, Math.min(pendingScroll, maxScroll));
                for (int i = 0; i < room; i++) {
                    int index = pendingScroll + i;
                    if (index >= pending.size()) {
                        break;
                    }
                    renderPendingRow(gg, pending.get(index), rowX, y + i * (PARTY_ROW_H + PARTY_ROW_GAP),
                            rowW, mouseX, mouseY);
                }
            }
        }
        renderPartyButtons(gg, owner, mouseX, mouseY);
    }

    private void renderPendingRow(GuiGraphics gg, S2CPartyStatePacket.Pending pending,
                                  int x, int y, int w, int mouseX, int mouseY) {
        DnConfigChrome.listRow(gg, x, y, w, PARTY_ROW_H, false, false);
        int textY = y + (PARTY_ROW_H - font.lineHeight) / 2 + 1;
        gg.drawString(font, DnConfigChrome.ellipsize(font, pending.name(), w - 130),
                x + PARTY_ROW_TEXT_X, textY, DnTokens.TEXT_PRIMARY, false);
        int btnW = 48;
        int btnH = PARTY_ROW_H - 4;
        int btnTop = y + 2;
        int approveX = x + w - btnW * 2 - 12;
        DnConfigChrome.button(gg, font, approveX, btnTop, btnW, btnH,
                Component.translatable("gui.dn.party.approve"),
                DnConfigChrome.inRect(mouseX, mouseY, approveX, btnTop, btnW, btnH), true);
        int denyX = approveX + btnW + 4;
        DnConfigChrome.dangerButton(gg, font, denyX, btnTop, btnW, btnH,
                Component.translatable("gui.dn.party.deny"),
                DnConfigChrome.inRect(mouseX, mouseY, denyX, btnTop, btnW, btnH));
    }

    private void renderPartyList(GuiGraphics gg, int x, int y, int w, int mouseX, int mouseY) {
        DnConfigChrome.hint(gg, font, x, y, w, Component.translatable("gui.dn.party.none"));
        y += PARTY_SECTION_H;
        DnConfigChrome.hint(gg, font, x, y, w, Component.translatable("gui.dn.party.list_hint"));
        y += PARTY_SECTION_H;
        List<S2CPartyListPacket.Entry> entries = ClientPartyState.list();
        if (entries.isEmpty()) {
            DnConfigChrome.hint(gg, font, x, y, w, Component.translatable("gui.dn.party.list_empty"));
        } else {
            int rowX = x + 2;
            int rowW = w - 4;
            int maxScroll = Math.max(0, entries.size() - PARTY_VISIBLE_ROWS);
            partyListScroll = Math.max(0, Math.min(partyListScroll, maxScroll));
            hoveredParty = partyRowAt(mouseX, mouseY, rowX, y, rowW,
                    Math.min(PARTY_VISIBLE_ROWS, entries.size() - partyListScroll));
            for (int i = 0; i < PARTY_VISIBLE_ROWS; i++) {
                int index = partyListScroll + i;
                if (index >= entries.size()) {
                    break;
                }
                int rowY = y + i * (PARTY_ROW_H + PARTY_ROW_GAP);
                S2CPartyListPacket.Entry entry = entries.get(index);
                boolean selected = index == selectedParty;
                DnConfigChrome.listRow(gg, rowX, rowY, rowW, PARTY_ROW_H, i == hoveredParty, selected);
                int textY = rowY + (PARTY_ROW_H - font.lineHeight) / 2 + 1;
                String name = DnConfigChrome.ellipsize(font, entry.ownerName(), rowW - 70);
                gg.drawString(font, name, rowX + PARTY_ROW_TEXT_X, textY,
                        selected ? DnTokens.ACCENT_BRIGHT : DnTokens.TEXT_PRIMARY, false);
                String count = entry.memberCount() + "/" + entry.maxSize();
                boolean full = entry.memberCount() >= entry.maxSize();
                int countX = rowX + rowW - PARTY_ROW_INSET - font.width(count);
                gg.drawString(font, count, countX, textY,
                        full ? DnTokens.WARN : DnTokens.TEXT_SECONDARY, false);
                if (entry.autoAssign()) {
                    String mark = Component.translatable("gui.dn.party.auto_on").getString();
                    int markX = countX - 8 - font.width(mark);
                    if (markX > rowX + PARTY_ROW_TEXT_X) {
                        gg.drawString(font, mark, markX, textY, DnTokens.TEXT_FAINT, false);
                    }
                }
            }
        }
        renderPartyButtons(gg, false, mouseX, mouseY);
    }

    private void renderPartyButtons(GuiGraphics gg, boolean owner, int mouseX, int mouseY) {
        int y = partyBtnY();
        int bw = partyBtnW();
        if (ClientPartyState.hasParty()) {
            if (owner) {
                boolean auto = ClientPartyState.autoAssign();
                DnConfigChrome.button(gg, font, partyBtnX(0), y, bw, BTN_H,
                        Component.translatable("gui.dn.party.btn_auto").copy().append(" ")
                                .append(Component.translatable(auto ? "gui.dn.party.auto_on" : "gui.dn.party.auto_off")),
                        inPartyBtn(mouseX, mouseY, 0), true);
                DnConfigChrome.dangerButton(gg, font, partyBtnX(1), y, bw, BTN_H,
                        Component.translatable("gui.dn.party.disband"), inPartyBtn(mouseX, mouseY, 1));
            } else {
                boolean ready = ClientPartyState.isReady(playerUuid());
                DnConfigChrome.button(gg, font, partyBtnX(0), y, bw, BTN_H,
                        Component.translatable(ready ? "gui.dn.party.btn_unready" : "gui.dn.party.btn_ready"),
                        inPartyBtn(mouseX, mouseY, 0), true);
                DnConfigChrome.dangerButton(gg, font, partyBtnX(1), y, bw, BTN_H,
                        Component.translatable("gui.dn.party.leave"), inPartyBtn(mouseX, mouseY, 1));
            }
        } else {
            DnConfigChrome.button(gg, font, partyBtnX(0), y, bw, BTN_H,
                    Component.translatable("gui.dn.party.create"), inPartyBtn(mouseX, mouseY, 0), true);
            S2CPartyListPacket.Entry sel = selectedPartyEntry();
            boolean canApply = sel != null && sel.memberCount() < sel.maxSize();
            DnConfigChrome.button(gg, font, partyBtnX(1), y, bw, BTN_H,
                    Component.translatable("gui.dn.party.apply"), inPartyBtn(mouseX, mouseY, 1), canApply);
        }
    }

    // ---------------- 右下角操作区 ----------------

    private void renderDock(GuiGraphics gg, List<MatchLobbyEntry> entries, int mouseX, int mouseY) {
        boolean hasSelf = ClientMatchState.hasSelf();
        boolean inParty = ClientPartyState.hasParty();
        boolean leader = inParty && ClientPartyState.isOwner(playerUuid());
        boolean partyReady = !inParty || !leader || ClientPartyState.allOthersReady();
        MatchLobbyEntry target = joinTarget(entries);
        boolean canJoin = target != null && !hasSelf && target.joinable() && partyReady;
        boolean canAction;
        if (hasSelf) {
            canAction = true;
        } else if (inParty && !leader) {
            canAction = true;
        } else {
            canAction = canJoin;
        }
        DnConfigChrome.button(gg, font, selectX, dockY, selectW, BTN_H,
                Component.translatable("gui.dn.match.pick"),
                DnConfigChrome.inRect(mouseX, mouseY, selectX, dockY, selectW, BTN_H), true);
        DnConfigChrome.button(gg, font, loadoutX, dockY, loadoutW, BTN_H,
                Component.translatable("gui.dn.match.loadout"),
                DnConfigChrome.inRect(mouseX, mouseY, loadoutX, dockY, loadoutW, BTN_H), !hasSelf);
        DnConfigChrome.button(gg, font, matchX, dockY, matchW, BTN_H,
                actionLabel(hasSelf, inParty, leader),
                DnConfigChrome.inRect(mouseX, mouseY, matchX, dockY, matchW, BTN_H), canAction);
    }

    private static Component actionLabel(boolean hasSelf, boolean inParty, boolean leader) {
        if (hasSelf) {
            if (inParty && !leader) {
                return Component.translatableWithFallback("gui.dn.match.cancel_ready", "取消准备");
            }
            return Component.translatableWithFallback("gui.dn.match.cancel_match", "取消匹配");
        }
        if (inParty && !leader) {
            return Component.translatableWithFallback("gui.dn.match.ready", "准备");
        }
        return Component.translatableWithFallback("gui.dn.match.match", "匹配");
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // 0.6.15：常驻顶栏优先消费点击
        if (DnShellNav.mouseClicked(this, DnShellNav.MATCH, mouseX, mouseY, button)) {
            return true;
        }
        layout();
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        List<MatchLobbyEntry> entries = ClientMatchState.entries(type);
        if (pickerOpen) {
            int row = rowIndexAt(mouseX, mouseY, entries.size());
            if (row >= 0) {
                selectedIndex = row;
                hoveredRow = -1;
                pickerOpen = false;
                sendValueQuery(entries.get(row).id());
                return true;
            }
            if (!DnConfigChrome.inRect(mouseX, mouseY, pickX, pickY, pickW, pickH)) {
                pickerOpen = false;
            }
            return true;
        }
        if (DnConfigChrome.inRect(mouseX, mouseY, selectX, dockY, selectW, BTN_H)) {
            pickerOpen = true;
            hoveredRow = -1;
            return true;
        }
        if (DnConfigChrome.inRect(mouseX, mouseY, loadoutX, dockY, loadoutW, BTN_H)) {
            pressLoadout();
            return true;
        }
        if (DnConfigChrome.inRect(mouseX, mouseY, matchX, dockY, matchW, BTN_H)) {
            pressAction(entries);
            return true;
        }
        if (DnConfigChrome.inRect(mouseX, mouseY, partyX, partyY, partyW, partyH)) {
            clickPartyPanel(mouseX, mouseY);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** 点「战备」：与旧 BTN_LOADOUT 相同，已在局内时禁用。 */
    private void pressLoadout() {
        if (ClientMatchState.hasSelf()) {
            return;
        }
        if (Minecraft.getInstance().player != null) {
            PacketHandler.sendToServer(new C2SLoadoutOpenPacket());
        }
    }

    /** 队伍面板点击处理。 */
    private void clickPartyPanel(double mouseX, double mouseY) {
        UUID self = playerUuid();
        if (ClientPartyState.hasParty()) {
            int x = partyBodyX() + 2;
            int w = partyBodyW() - 4;
            int y = partyY + HEADER_BAR_H + 8;
            boolean owner = ClientPartyState.isOwner(self);
            y += ClientPartyState.members().size() * (PARTY_ROW_H + PARTY_ROW_GAP);
            if (owner) {
                y += 4 + PARTY_SECTION_H;
                List<S2CPartyStatePacket.Pending> pending = ClientPartyState.pending();
                int room = Math.max(0, (partyBtnY() - 6 - y) / (PARTY_ROW_H + PARTY_ROW_GAP));
                int btnW = 48;
                int btnH = PARTY_ROW_H - 4;
                int approveX = x + w - btnW * 2 - 12;
                for (int i = 0; i < room; i++) {
                    int index = pendingScroll + i;
                    if (index >= pending.size()) {
                        break;
                    }
                    int rowY = y + i * (PARTY_ROW_H + PARTY_ROW_GAP) + 2;
                    if (DnConfigChrome.inRect(mouseX, mouseY, approveX, rowY, btnW, btnH)) {
                        send(new C2SPartyActionPacket(C2SPartyActionPacket.ACTION_APPROVE,
                                pending.get(index).uuid().toString()));
                        return;
                    }
                    if (DnConfigChrome.inRect(mouseX, mouseY, approveX + btnW + 4, rowY, btnW, btnH)) {
                        send(new C2SPartyActionPacket(C2SPartyActionPacket.ACTION_DENY,
                                pending.get(index).uuid().toString()));
                        return;
                    }
                }
            }
            if (inPartyBtn(mouseX, mouseY, 0)) {
                if (owner) {
                    send(C2SPartyActionPacket.flag(C2SPartyActionPacket.ACTION_SET_AUTO_ASSIGN,
                            !ClientPartyState.autoAssign()));
                } else {
                    send(C2SPartyActionPacket.flag(C2SPartyActionPacket.ACTION_SET_READY,
                            !ClientPartyState.isReady(self)));
                }
                return;
            }
            if (inPartyBtn(mouseX, mouseY, 1)) {
                send(C2SPartyActionPacket.simple(owner
                        ? C2SPartyActionPacket.ACTION_DISBAND : C2SPartyActionPacket.ACTION_LEAVE));
            }
            return;
        }
        // 未入队：队伍列表 + 建队 / 申请加入
        List<S2CPartyListPacket.Entry> entries = ClientPartyState.list();
        int x = partyBodyX() + 2;
        int w = partyBodyW() - 4;
        int y = partyY + HEADER_BAR_H + 8 + PARTY_SECTION_H * 2;
        int row = partyRowAt(mouseX, mouseY, x, y, w,
                Math.min(PARTY_VISIBLE_ROWS, Math.max(0, entries.size() - partyListScroll)));
        if (row >= 0) {
            selectedParty = partyListScroll + row;
            return;
        }
        if (inPartyBtn(mouseX, mouseY, 0)) {
            send(C2SPartyActionPacket.simple(C2SPartyActionPacket.ACTION_CREATE));
            return;
        }
        if (inPartyBtn(mouseX, mouseY, 1)) {
            S2CPartyListPacket.Entry selected = selectedPartyEntry();
            if (selected != null && selected.memberCount() < selected.maxSize()) {
                send(new C2SPartyActionPacket(C2SPartyActionPacket.ACTION_APPLY, selected.id()));
            }
        }
    }

    private int partyRowAt(double mouseX, double mouseY, int rowX, int top, int rowW, int rows) {
        if (mouseX < rowX || mouseX > rowX + rowW) {
            return -1;
        }
        int offset = (int) (mouseY - top);
        if (offset < 0) {
            return -1;
        }
        int index = offset / (PARTY_ROW_H + PARTY_ROW_GAP);
        if (index >= rows) {
            return -1;
        }
        if (offset - index * (PARTY_ROW_H + PARTY_ROW_GAP) > PARTY_ROW_H) {
            return -1;
        }
        return index;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (pickerOpen) {
                pickerOpen = false;
                return true;
            }
            this.onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_R) {
            sendListQuery(type);
            sendValueQuery(null);
            if (Minecraft.getInstance().player != null) {
                PacketHandler.sendToServer(new C2SPartyListQueryPacket());
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        layout();
        int step = (int) Math.round(delta);
        if (pickerOpen) {
            List<MatchLobbyEntry> entries = ClientMatchState.entries(type);
            int maxScroll = maxScroll(entries.size());
            if (maxScroll > 0 && DnConfigChrome.inRect(mouseX, mouseY, listX, listY, listW, listH)) {
                scrollRow = Math.max(0, Math.min(maxScroll, scrollRow - step));
                return true;
            }
            return false;
        }
        if (DnConfigChrome.inRect(mouseX, mouseY, partyX, partyY, partyW, partyH)) {
            if (ClientPartyState.hasParty()) {
                List<S2CPartyStatePacket.Pending> pending = ClientPartyState.pending();
                if (!pending.isEmpty()) {
                    pendingScroll = Math.max(0, Math.min(Math.max(0, pending.size() - 1),
                            pendingScroll - step));
                    return true;
                }
                return false;
            }
            List<S2CPartyListPacket.Entry> entries = ClientPartyState.list();
            int maxScroll = Math.max(0, entries.size() - PARTY_VISIBLE_ROWS);
            partyListScroll = Math.max(0, Math.min(maxScroll, partyListScroll - step));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    // ------------------------------------------------------------------
    // 动作：只发意图包，判定与状态迁移都在服务端
    // ------------------------------------------------------------------

    private void pressAction(List<MatchLobbyEntry> entries) {
        if (ClientMatchState.hasSelf()) {
            boolean inParty = ClientPartyState.hasParty();
            boolean leader = inParty && ClientPartyState.isOwner(playerUuid());
            if (!inParty || leader) {
                PacketHandler.sendToServer(new C2SMatchLeavePacket());
                return;
            }
            ClientMatchState.setReady(false);
            PacketHandler.sendToServer(new C2SMatchReadyPacket(false));
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        boolean inParty = ClientPartyState.hasParty();
        boolean leader = inParty && ClientPartyState.isOwner(minecraft.player.getUUID());
        if (inParty && !leader) {
            boolean next = !ClientPartyState.isReady(minecraft.player.getUUID());
            PacketHandler.sendToServer(C2SPartyActionPacket.flag(
                    C2SPartyActionPacket.ACTION_SET_READY, next));
            return;
        }
        MatchLobbyEntry target = joinTarget(entries);
        if (target != null && target.joinable() && canStartFromParty()) {
            ClientMatchState.clearJoinResult();
            ClientMatchState.setReady(false);
            PacketHandler.sendToServer(new C2SMatchJoinPacket(target.id()));
        }
    }

    private MatchLobbyEntry joinTarget(List<MatchLobbyEntry> entries) {
        MatchLobbyEntry selected = selected(entries);
        if (selected != null && selected.joinable()) {
            return selected;
        }
        for (MatchLobbyEntry entry : entries) {
            if (entry != null && entry.joinable()) {
                return entry;
            }
        }
        return null;
    }

    private static boolean canStartFromParty() {
        if (!ClientPartyState.hasParty()) {
            return true;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!ClientPartyState.isOwner(mc.player == null ? null : mc.player.getUUID())) {
            return false;
        }
        return ClientPartyState.allOthersReady();
    }

    private static UUID playerUuid() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? null : mc.player.getUUID();
    }

    private static void send(C2SPartyActionPacket packet) {
        if (Minecraft.getInstance().player != null) {
            PacketHandler.sendToServer(packet);
        }
    }

    private S2CPartyListPacket.Entry selectedPartyEntry() {
        List<S2CPartyListPacket.Entry> entries = ClientPartyState.list();
        if (selectedParty < 0 || selectedParty >= entries.size()) {
            return null;
        }
        return entries.get(selectedParty);
    }

    private static void sendListQuery(MatchType type) {
        if (Minecraft.getInstance().player == null) {
            return;
        }
        PacketHandler.sendToServer(new C2SMatchListQueryPacket(type));
    }

    private static void sendValueQuery(String matchId) {
        if (Minecraft.getInstance().player == null) {
            return;
        }
        PacketHandler.sendToServer(matchId == null || matchId.isEmpty()
                ? C2SMatchValueQueryPacket.instance()
                : new C2SMatchValueQueryPacket(matchId));
    }

    // ------------------------------------------------------------------
    // 坐标 / 数据辅助
    // ------------------------------------------------------------------

    private int rowIndexAt(double mouseX, double mouseY, int size) {
        if (!DnConfigChrome.inRect(mouseX, mouseY, listX, listY, listW, listH)) {
            return -1;
        }
        int index = scrollRow + (int) ((mouseY - listY) / ROW_H);
        return index >= 0 && index < size ? index : -1;
    }

    private int maxScroll(int size) {
        return Math.max(0, size - VISIBLE_ROWS);
    }

    private void clampSelection(List<MatchLobbyEntry> entries) {
        if (selectedIndex >= entries.size()) {
            selectedIndex = entries.size() - 1;
        }
    }

    private MatchLobbyEntry selected(List<MatchLobbyEntry> entries) {
        if (selectedIndex < 0 || selectedIndex >= entries.size()) {
            return null;
        }
        return entries.get(selectedIndex);
    }

    private static String countdownText(int secondsLeft) {
        if (secondsLeft <= 0) {
            return Component.translatable("gui.dn.match.time_none").getString();
        }
        return String.format(Locale.ROOT, "%d:%02d", secondsLeft / 60, secondsLeft % 60);
    }

    public static String valueText(long value) {
        if (value >= Long.MAX_VALUE) {
            return Component.translatable("gui.dn.match.value_unlimited").getString();
        }
        return String.format(Locale.ROOT, "%,d", Math.max(0L, value));
    }

    private static String valueDetailSuffix() {
        ClientMatchState.JoinResult result = ClientMatchState.joinResult();
        if (result == null || result.success()
                || !S2CMatchJoinResultPacket.REASON_VALUE.equals(result.reasonKey())) {
            return "";
        }
        return " " + Component.translatable("msg.dn.match.fail.value.detail",
                valueText(result.carriedValue()), valueText(result.minValue()), valueText(result.maxValue()))
                .getString();
    }

    private static int statusColor(MatchStatus status) {
        if (status == null) {
            return DnTokens.TEXT_FAINT;
        }
        return switch (status) {
            case RUNNING -> DnTokens.ACCENT;
            case NOT_STARTED -> DnTokens.WARN;
            default -> DnTokens.TEXT_FAINT;
        };
    }

    // ------------------------------------------------------------------
    // 文案（GUI 与 /dn raid 共用）
    // ------------------------------------------------------------------

    public static Component typeLabel(MatchType type) {
        if (type == null) {
            return Component.translatable("gui.dn.match.type.unknown");
        }
        return Component.translatable("gui.dn.match.type." + type.name().toLowerCase(Locale.ROOT));
    }

    public static Component typeBadge(MatchType type) {
        return Component.translatable("gui.dn.match.type_badge", typeLabel(type));
    }

    public static Component statusLabel(MatchStatus status) {
        MatchStatus value = status == null ? MatchStatus.NOT_STARTED : status;
        return switch (value) {
            case RUNNING -> Component.translatableWithFallback("gui.dn.match.status.running", "进行中");
            case ENDED -> Component.translatableWithFallback("gui.dn.match.status.ended", "已结束");
            default -> Component.translatableWithFallback("gui.dn.match.status.not_started", "未开始");
        };
    }

    public static Component phaseLabel(MatchPhase phase) {
        if (phase == null) {
            return Component.translatable("gui.dn.match.phase.unknown");
        }
        return Component.translatable("gui.dn.match.phase." + phase.name().toLowerCase(Locale.ROOT));
    }

    public static Component phaseLabel(int ordinal) {
        MatchPhase[] phases = MatchPhase.values();
        if (ordinal < 0 || ordinal >= phases.length) {
            return Component.translatable("gui.dn.match.phase.unknown");
        }
        return phaseLabel(phases[ordinal]);
    }
}
