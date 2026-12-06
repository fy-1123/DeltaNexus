package com.deltanexus.system.client.gui;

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
import com.deltanexus.system.network.packet.C2SMatchLeavePacket;
import com.deltanexus.system.network.packet.C2SMatchListQueryPacket;
import com.deltanexus.system.network.packet.C2SMatchReadyPacket;
import com.deltanexus.system.network.packet.C2SMatchValueQueryPacket;
import com.deltanexus.system.network.packet.S2CMatchJoinResultPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;

/**
 * 战局大厅界面（0.6.0Beta W12：搜打撤 / 爆破共用一个界面骨架）。
 *
 * <p><b>W15 D5 入口拆分</b>：界面内不再有页签，一次只显示一个系统——{@link #open(MatchType)}
 * 决定打开哪个：搜打撤大厅（{@code MatchType.RAID}）走 {@code M} 键 / {@code /dn raid}，
 * 爆破大厅（{@code MatchType.BOMB}）走独立的「爆破大厅」键位（默认未绑定）/ {@code /dn bomb}。
 * 标题仍按系统显示（{@code gui.dn.raid.title} / {@code gui.dn.bomb.title}）。服务端把
 * 「全部 enabled 定义 + 状态」下发到 {@link ClientMatchState}（按系统分表缓存），本界面只读缓存渲染。</p>
 *
 * <p><b>与 W1 旧版的差异</b>：</p>
 * <ul>
 *   <li>条目类型 {@code MatchSummary} → {@link MatchLobbyEntry}：名称是配置里的<b>字面量</b>
 *       （{@code display_name}，旧翻译键已由服务端回退成 id），界面不再翻译；</li>
 *   <li>列表列从「阶段」改成三态「未开始 / 进行中 / 已结束」{@link MatchStatus}；</li>
 *   <li>「加入」只看服务端算好的 {@link MatchLobbyEntry#joinable()}：<b>未开始且未满即可加入</b>
 *       （B10c 起；服务端会在无实例时自动开一局），进行中也必须还在中途加入窗口内——
 *       窗口判断不重复在客户端写一份；</li>
 * </ul>
 *
 * <p><b>风格</b>（B12-C 重画，用户 m16874）：面板 / 标题带 / 分组标题 / 行 / 按钮 / 滚动条
 * 全部走 {@link DnConfigChrome}，颜色全部来自 {@link DnTokens}——与终端（{@link TerminalScreen}）、
 * 队伍（{@link PartyScreen}）、战备（{@link LoadoutScreen}）四个高频界面共用同一套 chrome。
 * 本类依旧<b>不自带任何颜色字面量</b>。版面居中：{@code panelX = (width - PANEL_W) / 2}。</p>
 *
 * <p><b>B12-C 的两处可见改动</b>：① 选中行从「标题条底色 + 整圈金框」改成「暗金底 + 左侧 2px 金条」——
 * 一列六行每行都描一圈金框会变成栅格，比内容本身更抢眼；② 列表列偏移收进常量
 * （{@link #COL_TEAM} / {@link #COL_SELF} / {@link #COL_STATUS} / {@link #COL_PLAYERS}），
 * 原来散在 {@code renderRow} 里的 {@code rowX + 128} 这类魔法数改一处就能挪整列。</p>
 *
 * <p><b>文案</b>：静态文案走 {@code Component.translatableWithFallback(键, 中文兜底)}，
 * 这样即使语言文件还没补上新键也不会渲染出裸键名；战局名称本身是配置字面量，不参与翻译。
 * {@code ESC} 关闭、{@code R} 刷新、滚轮滚动列表。</p>
 */
public class MatchLobbyScreen extends Screen {

    // ---------------- 版面常量 ----------------
    /** 主面板宽 × 高（W12 加宽到 440 给「状态」列让位）。 */
    private static final int PANEL_W = 440;
    private static final int PANEL_H = 260;
    /** 列表左右内边距 8，故列表宽 = 面板宽 - 16。 */
    private static final int LIST_W = PANEL_W - 16;
    /** 每行高。 */
    private static final int ROW_H = 24;
    /** 可视行数（列表高 = 6 * 24 = 144）。 */
    private static final int VISIBLE_ROWS = 6;
    /** 底部按钮高。 */
    private static final int BTN_H = 20;
    /** 按钮间距。 */
    private static final int BTN_GAP = 6;
    /** 底部按钮个数：刷新 / 战备 / 加入（队长时是「开始」）/ 准备 / 离开 / 关闭。 */
    private static final int BUTTON_COUNT = 6;
    private static final int BTN_REFRESH = 0;
    private static final int BTN_LOADOUT = 1;
    private static final int BTN_JOIN = 2;
    private static final int BTN_READY = 3;
    private static final int BTN_LEAVE = 4;
    private static final int BTN_CLOSE = 5;

    // ---------------- 列表列偏移（B12-C：从 renderRow 的魔法数收上来） ----------------
    /** 行内文字左缩进（让出左侧选中金条）。 */
    private static final int COL_TEXT = 8;
    /** 名称列可用宽度。 */
    private static final int COL_NAME_W = 116;
    /** 队伍徽标 / 阻塞原因列。 */
    private static final int COL_TEAM = 130;
    /** 队伍徽标 / 阻塞原因列可用宽度。 */
    private static final int COL_TEAM_W = 54;
    /** 自己的准备状态列。 */
    private static final int COL_SELF = 188;
    /** 状态列。 */
    private static final int COL_STATUS = 250;
    /** 人数列。 */
    private static final int COL_PLAYERS = 322;
    /** 倒计时右侧留白。 */
    private static final int COL_TIME_INSET = 8;

    // ---------------- 版面（init 时计算） ----------------
    private int panelX, panelY;
    private int listX, listY, listH;
    private int btnY, btnW;

    /** 本界面显示的系统（RAID = 搜打撤大厅，BOMB = 爆破大厅；W15 起不再有页签切换）。 */
    private MatchType type;

    /** 列表滚动到的首行下标（滚轮 / 列表超过 {@link #VISIBLE_ROWS} 行时用）。 */
    private int scrollRow;
    /** 当前选中的战局下标（-1 = 未选中）。 */
    private int selectedIndex = -1;
    /** 本帧鼠标悬停的行下标（-1 = 没有）。 */
    private int hoveredRow = -1;

    /**
     * 上次主动拉列表的时间戳（毫秒）。
     *
     * <p><b>B10d（用户 m06261「人数还是 0/16」）</b>：服务端现在会在加入/准备/离开时主动
     * {@code broadcast} 列表，但「别人在别的界面里准备」「服务端重启后实例状态变化」这些
     * 事件本界面收不到广播时序保证。这里加一条低频兜底轮询——界面开着时每
     * {@link #AUTO_REFRESH_MS} 毫秒补拉一次，代价是一个小包，换来人数不会长期停在旧值。</p>
     */
    private long lastAutoRefreshMs;

    /** 大厅开着时的自动刷新间隔（毫秒）。取 2 秒：比人眼察觉的「卡住」短，又不至于刷爆带宽。 */
    private static final long AUTO_REFRESH_MS = 2000L;

    /** 标题带高度（B12-C 起四个高频界面共用，见 {@link DnConfigChrome#HEADER_BAR_H}）。 */
    private static final int HEADER_BAR_H = DnConfigChrome.HEADER_BAR_H;

    /** 标题（自己存一份，不依赖 {@code Screen} 内部字段的可见性）。 */
    private final Component titleText;

    /** 默认打开搜打撤大厅（兼容 W1 的旧调用点）。 */
    public MatchLobbyScreen() {
        this(MatchType.RAID);
    }

    /**
     * @param type 要显示的系统（null 视为 {@link MatchType#RAID}）
     */
    public MatchLobbyScreen(MatchType type) {
        super(titleOf(type));
        this.type = type == null ? MatchType.RAID : type;
        this.titleText = titleOf(this.type);
    }

    /** 打开搜打撤大厅（客户端快捷键 / {@code /dn raid} 都走这里）。 */
    public static void open() {
        open(MatchType.RAID);
    }

    /**
     * 打开某个系统的大厅。
     *
     * @param type 系统（null 视为 {@link MatchType#RAID}）
     */
    public static void open(MatchType type) {
        Minecraft mc = Minecraft.getInstance();
        // 切到客户端线程再 setScreen，避免从命令执行栈直接改界面状态。
        mc.execute(() -> mc.setScreen(new MatchLobbyScreen(type)));
    }

    /** 系统 → 大厅标题（新键 + 中文兜底，语言文件由 Lead 补）。 */
    private static Component titleOf(MatchType type) {
        if (type == MatchType.BOMB) {
            return Component.translatableWithFallback("gui.dn.bomb.title", "爆破大厅");
        }
        return Component.translatableWithFallback("gui.dn.raid.title", "搜打撤大厅");
    }

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    @Override
    protected void init() {
        super.init();
        panelX = (width - PANEL_W) / 2;
        panelY = (height - PANEL_H) / 2;

        listX = panelX + 8;
        listY = panelY + 50;
        listH = VISIBLE_ROWS * ROW_H;

        btnY = panelY + PANEL_H - BTN_H - 8;
        btnW = (LIST_W - BTN_GAP * (BUTTON_COUNT - 1)) / BUTTON_COUNT;

        scrollRow = 0;
        // 窗口缩放会重跑 init：尽量保留选中项，只把越界下标丢掉。
        if (selectedIndex >= ClientMatchState.entries(type).size()) {
            selectedIndex = -1;
        }

        // 缓存为空（还没收到过本系统列表 / 上次结果为空）时主动拉一次，避免开界面干等。
        if (!ClientMatchState.arrived(type) || ClientMatchState.entries(type).isEmpty()) {
            sendListQuery(type);
        }
        // W3-C：进来就查一次准入价值（服务端统一口径算总价值 + 当前战局上下限）。
        sendValueQuery(null);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * 低频自动刷新（B10d）。
     *
     * <p>只在「界面开着且缓存里已经有数据」时补拉，避免和 {@link #init()} 的首次请求打架；
     * 服务端的主动广播仍是主路径，这里只是兜底。</p>
     */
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
        renderBackground(gg);

        DnConfigChrome.panel(gg, panelX, panelY, PANEL_W, PANEL_H);
        DnConfigChrome.headerBar(gg, panelX, panelY, PANEL_W, HEADER_BAR_H);
        DnConfigChrome.titleInBar(gg, font, panelX, panelY, PANEL_W, HEADER_BAR_H, this.titleText);
        // 右端放「自己所在战局」状态（标题带内右对齐）。
        renderSelfStatus(gg);

        DnConfigChrome.sectionHeader(gg, font, listX, panelY + 28, LIST_W,
                Component.translatable("gui.dn.match.section.list"));

        List<MatchLobbyEntry> entries = ClientMatchState.entries(type);
        clampSelection(entries);
        hoveredRow = rowIndexAt(mouseX, mouseY, entries.size());

        renderList(gg, entries, mouseX, mouseY);
        renderError(gg);
        renderValueLine(gg);
        renderButtons(gg, entries, mouseX, mouseY);

        // 行的准入价值区间提示（minValue / maxValue；不限时显示翻译占位）。
        // B11b：不能加入时，提示里先说清原因（那是玩家最想知道的一句），再补价值区间。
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

        super.render(gg, mouseX, mouseY, partialTick);
    }

    /** 标题条右端：已在局内显示战局展示名 + 准备状态，否则显示「未加入战局」。 */
    private void renderSelfStatus(GuiGraphics gg) {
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
        String label = DnConfigChrome.ellipsize(font, text.getString(), PANEL_W - 210);
        int ty = panelY + (HEADER_BAR_H - font.lineHeight) / 2 + 1;
        gg.drawString(font, label, panelX + PANEL_W - 9 - font.width(label), ty, color, false);
    }

    /**
     * @return 自己所在战局的展示名：优先配置里的 {@code display_name}（列表已下发时），
     *         列表还没到时回退内部 id（W14：界面不再优先暴露英文内部 id）
     */
    private static String selfMatchDisplayName() {
        String selfId = ClientMatchState.selfMatchId();
        if (selfId == null || selfId.isBlank()) {
            return "";
        }
        for (MatchType type : MatchType.values()) {
            for (MatchLobbyEntry entry : ClientMatchState.entries(type)) {
                if (selfId.equals(entry.id())) {
                    String name = entry.displayName();
                    return name == null || name.isBlank() ? selfId : name;
                }
            }
        }
        return selfId;
    }

    /** 战局列表：空列表画提示；否则逐行 +（超长时）右侧滚动条。 */
    private void renderList(GuiGraphics gg, List<MatchLobbyEntry> entries, int mouseX, int mouseY) {
        if (entries.isEmpty()) {
            String empty = Component.translatable("gui.dn.match.empty").getString();
            gg.drawString(font, empty, listX + (LIST_W - font.width(empty)) / 2, listY + 40,
                    DnTokens.TEXT_MUTED, false);
            String hint = Component.translatable("gui.dn.match.empty_hint").getString();
            gg.drawString(font, hint, listX + (LIST_W - font.width(hint)) / 2, listY + 56,
                    DnTokens.TEXT_FAINT, false);
            return;
        }

        int maxScroll = maxScroll(entries.size());
        scrollRow = Math.max(0, Math.min(maxScroll, scrollRow));

        gg.enableScissor(listX, listY, listX + LIST_W, listY + listH);
        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int index = scrollRow + row;
            if (index >= entries.size()) {
                break;
            }
            renderRow(gg, entries.get(index), index, listX, listY + row * ROW_H);
        }
        gg.disableScissor();

        if (maxScroll > 0) {
            DnConfigChrome.scrollbar(gg, listX + LIST_W - 4, listY, listH,
                    entries.size() * ROW_H, scrollRow, false);
        }
    }

    /**
     * 画一行战局。
     *
     * <p>列（从左到右）：战局名称 / 队伍徽标或阻塞原因 / 自己的准备状态 / 状态 /
     * 人数与每队人数门槛 / 倒计时。选中行用标题条底色 + 金框，自己所在行用槽位底色与金色名称区分。</p>
     *
     * <p><b>B11b</b>：名称右侧那一格是「队伍徽标」与「阻塞原因」共用——同一时刻只画一个。
     * 原因优先，因为它解释了为什么这行点不动；而队伍人数不符时，原因本身说的就是队伍的事，
     * 再画一个「队 3/8」只是重复。没有原因且有队伍时才画徽标。</p>
     */
    private void renderRow(GuiGraphics gg, MatchLobbyEntry entry, int index, int rowX, int rowY) {
        boolean selected = index == selectedIndex;
        boolean hovered = index == hoveredRow;
        boolean self = ClientMatchState.hasSelf() && ClientMatchState.selfMatchId().equals(entry.id());

        DnConfigChrome.listRow(gg, rowX, rowY, LIST_W, ROW_H - 1, hovered, selected || self);

        int textY = rowY + (ROW_H - font.lineHeight) / 2 + 1;

        // 名称：服务端已把旧翻译键（match.* / *.name）回退成 id，这里直接画字面量。
        String name = DnConfigChrome.ellipsize(font, entry.displayName(), COL_NAME_W);
        gg.drawString(font, name, rowX + COL_TEXT, textY,
                self ? DnTokens.ACCENT_BRIGHT : DnTokens.TEXT_PRIMARY, false);

        // 队伍徽标 / 阻塞原因（二选一）。
        String blockKey = blockReasonKey(entry);
        if (!blockKey.isEmpty()) {
            // 这一格只有 54px 宽，文案必须截断，否则会压到后面的准备状态列。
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

        // B11a：本图每队人数门槛（配了才显示）。玩家看到「3/8 · 队 4~8」就知道自己
        // 那支 8 人队进这道 4 人上限的图会被拒。
        String playersText = entry.playersText();
        if (entry.hasTeamLimits()) {
            playersText = playersText + " · " + entry.teamSize() + "~" + entry.teamMaxSize();
        }
        gg.drawString(font, playersText, rowX + COL_PLAYERS, textY, DnTokens.TEXT_FAINT, false);

        String countdown = countdownText(entry.secondsLeft());
        int countdownColor = entry.secondsLeft() > 0 && entry.secondsLeft() <= 10
                ? DnTokens.WARN : DnTokens.TEXT_FAINT;
        gg.drawString(font, countdown,
                rowX + LIST_W - COL_TIME_INSET - font.width(countdown), textY, countdownColor, false);
    }

    /**
     * 一行为什么点不动（B11b）：先看「只跟我有关」的队伍问题，再看服务端给的「对所有人都一样」的原因。
     *
     * @param entry 大厅行
     * @return 短文案语言键；空串 = 没有阻塞（或阻塞原因这一列不需要显示）
     */
    private static String blockReasonKey(MatchLobbyEntry entry) {
        // 队伍侧：人数不在本图门槛内。这一条服务端算不了（它不知道是「你」在点），
        // 所以由客户端按自己收到的 teamSize / teamMaxSize 判。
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

    /** 失败原因行（按钮行上方，警告色）；没有错误时不占位。 */
    private void renderError(GuiGraphics gg) {
        String error = ClientMatchState.lastError();
        if (error == null || error.isEmpty()) {
            return;
        }
        // 准入价值失败时补上「当前 / 下限 ~ 上限」明细（回执里有服务端算好的三个数）。
        String full = error + valueDetailSuffix();
        String label = DnConfigChrome.ellipsize(font,
                Component.translatable("gui.dn.match.error", full).getString(), LIST_W);
        gg.drawString(font, label, listX, btnY - 22, DnTokens.DANGER, false);
    }

    /**
     * 准入价值行（W3-C 新增，按钮行上方）：左端标签「准入价值」，右端「当前 / 下限 ~ 上限」。
     *
     * <p>数据来自 {@link ClientValueState}（服务端 {@code S2CMatchValuePacket} 写入，只读展示）；
     * 未收到有效快照时显示 {@code gui.dn.match.value_none}，预计不可入场时用警告色。</p>
     */
    private void renderValueLine(GuiGraphics gg) {
        if (!ClientValueState.received()) {
            gg.drawString(font, Component.translatable("gui.dn.match.value_none").getString(),
                    listX, btnY - 11, DnTokens.TEXT_FAINT, false);
            return;
        }

        ClientValueState.Value value = ClientValueState.value();
        gg.drawString(font, Component.translatable("gui.dn.match.value").getString(),
                listX, btnY - 11, DnTokens.TEXT_FAINT, false);

        // W15 D5：服务端对「无实例/未开始」可能上报 0 或 Long.MAX_VALUE 表示「不限」，
        // 统一走 valueText(...) 渲染，Long.MAX_VALUE 显示 gui.dn.match.value_unlimited（不限），
        // 不再用 ValueCalculator.format 直接打印数字。
        String range = valueText(value.total())
                + " / " + valueText(value.min())
                + (value.max() > 0L ? " ~ " + valueText(value.max()) : "");
        int color = value.allowed() ? DnTokens.ACCENT : DnTokens.WARN;
        gg.drawString(font, range, listX + LIST_W - font.width(range), btnY - 11, color, false);
    }

    /** 底部按钮行：刷新 / 战备 / 加入或开始 / 准备 / 离开 / 关闭。 */
    private void renderButtons(GuiGraphics gg, List<MatchLobbyEntry> entries, int mouseX, int mouseY) {
        boolean hasSelf = ClientMatchState.hasSelf();
        MatchLobbyEntry selected = selected(entries);
        boolean inParty = ClientPartyState.hasParty();
        boolean leader = inParty
                && ClientPartyState.isOwner(Minecraft.getInstance().player == null
                        ? null : Minecraft.getInstance().player.getUUID());
        // 「能不能加入」由服务端算：未开始 / 已结束 / 中途加入窗口已关 / 已满 都是 false。
        // B11b：整队加入只能由队长发起，且必须全员已准备——两条都在客户端镜像一份用于置灰，
        // 服务端仍会独立复核（不信任客户端）。
        boolean partyReady = !inParty || !leader || ClientPartyState.allOthersReady();
        boolean canJoin = selected != null && !hasSelf && selected.joinable() && partyReady;
        boolean canReady = hasSelf && canReadyPhase(ClientMatchState.selfPhaseOrdinal());

        drawButton(gg, BTN_REFRESH, Component.translatable("gui.dn.match.refresh"), true, mouseX, mouseY);
        drawButton(gg, BTN_LOADOUT, Component.translatable("gui.dn.match.loadout"), true, mouseX, mouseY);
        drawButton(gg, BTN_JOIN, Component.translatable(leader
                ? "gui.dn.match.start" : "gui.dn.match.join"), canJoin, mouseX, mouseY);
        drawButton(gg, BTN_READY, Component.translatable(ClientMatchState.ready()
                ? "gui.dn.match.unready" : "gui.dn.match.ready"), canReady, mouseX, mouseY);
        drawButton(gg, BTN_LEAVE, Component.translatable("gui.dn.match.leave"), hasSelf, mouseX, mouseY);
        drawButton(gg, BTN_CLOSE, Component.translatable("gui.dn.match.close"), true, mouseX, mouseY);
    }

    /** 单个按钮：按钮面走 {@link DnConfigChrome#button}（与终端 / 队伍 / 战备同色）。 */
    private void drawButton(GuiGraphics gg, int index, Component label, boolean active,
                            int mouseX, int mouseY) {
        DnConfigChrome.button(gg, font, buttonX(index), btnY, btnW, BTN_H, label,
                DnConfigChrome.inRect(mouseX, mouseY, buttonX(index), btnY, btnW, BTN_H), active);
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        List<MatchLobbyEntry> entries = ClientMatchState.entries(type);
        int row = rowIndexAt(mouseX, mouseY, entries.size());
        if (row >= 0) {
            selectedIndex = row;
            // W3-C：选中战局后查一次该局的准入上下限，价值行右端显示「该局区间」。
            sendValueQuery(entries.get(row).id());
            return true;
        }
        for (int i = 0; i < BUTTON_COUNT; i++) {
            if (DnConfigChrome.inRect(mouseX, mouseY, buttonX(i), btnY, btnW, BTN_H)) {
                pressButton(i, entries);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_R) {
            sendListQuery(type);
            sendValueQuery(null);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        List<MatchLobbyEntry> entries = ClientMatchState.entries(type);
        int maxScroll = maxScroll(entries.size());
        if (maxScroll > 0 && DnConfigChrome.inRect(mouseX, mouseY, listX, listY, LIST_W, listH)) {
            scrollRow = Math.max(0, Math.min(maxScroll, scrollRow - (int) Math.round(delta)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    /** 按钮动作：只发意图包，真正的判定与状态迁移都在服务端（W2-D 起不再做乐观 setSelf）。 */
    private void pressButton(int index, List<MatchLobbyEntry> entries) {
        switch (index) {
            case BTN_REFRESH -> sendListQuery(type);
            case BTN_LOADOUT -> {
                // B11c 起真的开界面：C2SLoadoutOpenPacket → LoadoutService.open → 服务端
                // openMenu 下发真正的 LoadoutMenu（不是 OpenScreenPacket，战备要槽位通道）。
                // 服务端还会再过一遍 DnGate.Feature.GEAR，权限不足时静默不开。
                if (Minecraft.getInstance().player != null) {
                    PacketHandler.sendToServer(new C2SLoadoutOpenPacket());
                }
            }
            case BTN_JOIN -> {
                MatchLobbyEntry selected = selected(entries);
                if (selected != null && !ClientMatchState.hasSelf() && selected.joinable()
                        && canStartFromParty()) {
                    // 不乐观置位：服务端回执（失败原因 / 准入价值）与状态包才是唯一事实。
                    ClientMatchState.clearJoinResult();
                    ClientMatchState.setReady(false);
                    PacketHandler.sendToServer(new C2SMatchJoinPacket(selected.id()));
                }
            }
            case BTN_READY -> {
                if (ClientMatchState.hasSelf()
                        && canReadyPhase(ClientMatchState.selfPhaseOrdinal())) {
                    boolean next = !ClientMatchState.ready();
                    ClientMatchState.setReady(next);
                    PacketHandler.sendToServer(new C2SMatchReadyPacket(next));
                }
            }
            case BTN_LEAVE -> {
                if (ClientMatchState.hasSelf()) {
                    ClientMatchState.clearSelf();
                    PacketHandler.sendToServer(new C2SMatchLeavePacket());
                }
            }
            case BTN_CLOSE -> this.onClose();
            default -> {
            }
        }
    }

    /**
     * 「开始 / 加入」按钮的队伍侧条件（B11b，与服务端 {@code PartyGate} 同语义）。
     *
     * <p>不在队里 → 一律放行（单人开单人局）。在队里但不是队长 → 不许发起
     * （整队进局只能由队长点，否则一个队员能把全队拖进去）。是队长 → 必须除自己外
     * 全员已准备。服务端仍会独立复核一遍，这里只负责别让玩家点了才被拒。</p>
     */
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

    /** 发一次列表查询（未进世界时 service 通道还没建好，直接跳过）。 */
    private static void sendListQuery(MatchType type) {
        if (Minecraft.getInstance().player == null) {
            return;
        }
        PacketHandler.sendToServer(new C2SMatchListQueryPacket(type));
    }

    /**
     * 发一次准入价值查询（W3-C）；{@code matchId} 为空表示“当前战局 / 不限”。
     *
     * <p>服务端回 {@code S2CMatchValuePacket} 后写入 {@link ClientValueState}，界面只读缓存。</p>
     */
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

    /** 第 {@code index} 个底部按钮的左边界。 */
    private int buttonX(int index) {
        return listX + index * (btnW + BTN_GAP);
    }

    /** 鼠标在列表内的行下标（已加上滚动偏移）；不在列表内 / 该行没有数据时返回 -1。 */
    private int rowIndexAt(double mouseX, double mouseY, int size) {
        if (!DnConfigChrome.inRect(mouseX, mouseY, listX, listY, LIST_W, listH)) {
            return -1;
        }
        int index = scrollRow + (int) ((mouseY - listY) / ROW_H);
        return index >= 0 && index < size ? index : -1;
    }

    private int maxScroll(int size) {
        return Math.max(0, size - VISIBLE_ROWS);
    }

    /** 列表变短（例如战局结束被移除）时把选中下标收敛回合法范围。 */
    private void clampSelection(List<MatchLobbyEntry> entries) {
        if (selectedIndex >= entries.size()) {
            selectedIndex = entries.size() - 1;
        }
    }

    /** 当前选中的战局；未选中 / 下标失效时为 null。 */
    private MatchLobbyEntry selected(List<MatchLobbyEntry> entries) {
        if (selectedIndex < 0 || selectedIndex >= entries.size()) {
            return null;
        }
        return entries.get(selectedIndex);
    }

    /** 倒计时文本：{@code 1:23}；没有倒计时时用翻译键占位。 */
    private static String countdownText(int secondsLeft) {
        if (secondsLeft <= 0) {
            return Component.translatable("gui.dn.match.time_none").getString();
        }
        return String.format(Locale.ROOT, "%d:%02d", secondsLeft / 60, secondsLeft % 60);
    }

    /** 准备按钮可用：服务端只接受 IDLE / QUEUED / PREPARING 阶段的准备切换。 */
    private static boolean canReadyPhase(int ordinal) {
        MatchPhase[] phases = MatchPhase.values();
        if (ordinal < 0 || ordinal >= phases.length) {
            return false;
        }
        MatchPhase phase = phases[ordinal];
        return phase == MatchPhase.IDLE || phase == MatchPhase.QUEUED || phase == MatchPhase.PREPARING;
    }

    /** 价值数字格式化：带千分位；{@code Long.MAX_VALUE}（不限）走翻译占位。 */
    public static String valueText(long value) {
        if (value >= Long.MAX_VALUE) {
            return Component.translatable("gui.dn.match.value_unlimited").getString();
        }
        return String.format(Locale.ROOT, "%,d", Math.max(0L, value));
    }

    /** 准入价值失败时追加在错误行后面的明细（不是价值失败则空串）。 */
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

    /** 状态文字颜色：进行中用强调金、未开始用警示黄、已结束压暗。 */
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
    // 文案（GUI 与 /dn raid、/dn bomb 共用，新键统一回报给 Lead）
    // ------------------------------------------------------------------

    /** 系统名（{@code RAID} → {@code gui.dn.match.type.raid}）。 */
    public static Component typeLabel(MatchType type) {
        if (type == null) {
            return Component.translatable("gui.dn.match.type.unknown");
        }
        return Component.translatable("gui.dn.match.type." + type.name().toLowerCase(Locale.ROOT));
    }

    /** 类型徽标（含方括号，中英都由语言文件决定）。 */
    public static Component typeBadge(MatchType type) {
        return Component.translatable("gui.dn.match.type_badge", typeLabel(type));
    }

    /** 三态状态名（新键 + 中文兜底：未开始 / 进行中 / 已结束）。 */
    public static Component statusLabel(MatchStatus status) {
        MatchStatus value = status == null ? MatchStatus.NOT_STARTED : status;
        return switch (value) {
            case RUNNING -> Component.translatableWithFallback("gui.dn.match.status.running", "进行中");
            case ENDED -> Component.translatableWithFallback("gui.dn.match.status.ended", "已结束");
            default -> Component.translatableWithFallback("gui.dn.match.status.not_started", "未开始");
        };
    }

    /** 阶段名（{@code RUNNING} → {@code gui.dn.match.phase.running}）。 */
    public static Component phaseLabel(MatchPhase phase) {
        if (phase == null) {
            return Component.translatable("gui.dn.match.phase.unknown");
        }
        return Component.translatable("gui.dn.match.phase." + phase.name().toLowerCase(Locale.ROOT));
    }

    /** 按 {@code MatchPhase.ordinal()} 取阶段名（服务端状态包只带序号）。 */
    public static Component phaseLabel(int ordinal) {
        MatchPhase[] phases = MatchPhase.values();
        if (ordinal < 0 || ordinal >= phases.length) {
            return Component.translatable("gui.dn.match.phase.unknown");
        }
        return phaseLabel(phases[ordinal]);
    }
}
