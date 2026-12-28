package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.tool.ToolSelectKinds;
import com.deltanexus.system.tool.ToolSelectionService;
import com.deltanexus.system.network.packet.C2SToolSelectPacket;
import com.deltanexus.system.network.packet.S2CToolPanelPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket.Option;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 配置辅助物品的「选择界面」（0.6.0Beta W9-B，客户端）。
 *
 * <p>两种数据来源：</p>
 * <ul>
 *   <li>{@link S2CToolSelectOptionsPacket}：单列表界面（战利品绑定器、战局棒、传送棒等）；</li>
 *   <li>{@link S2CToolPanelPacket}：带标签页的面板（32 期：撤离点 / 世界规则 / 刷兵点棒），
 *       标题栏下方画标签栏，一次显示当前页的选项；点选后服务端处理完再推新面板并停在指定页。</li>
 * </ul>
 *
 * <p>本界面只做三件事：画列表、滚轮滚动、点选回传 {@link C2SToolSelectPacket}。</p>
 *
 * <p><b>样式</b>：白透玻璃（{@link DnConfigChrome} 的 glass 系列），与地图配置面板一致；
 * 标题与行文本全部走语言键，不在客户端写死文案。</p>
 */
public class ToolSelectScreen extends Screen implements DnScreenFeedback {

    /** 行高（含 1px 间隔）。 */
    private static final int ROW_H = 18;

    /** 面板最大宽度。 */
    private static final int MAX_PANEL_W = 340;

    /** 面板最小宽度。 */
    private static final int MIN_PANEL_W = 200;

    /** 列表可视区最大高度。 */
    private static final int MAX_VIEW_H = 150;

    /** 标签按钮高度。 */
    private static final int TAB_H = 16;

    /** 标签按钮间距（与 {@link DnConfigChrome#glassTabs} 内部 gap 一致）。 */
    private static final int TAB_GAP = 2;

    /** 标签栏与下方列表的间距。 */
    private static final int TAB_BAR_GAP = 4;

    /** 标签栏顶部相对面板顶部的偏移（标题栏 24 + 2）。 */
    private static final int TAB_BAR_TOP = 26;

    /** 列表底 / 行底（未选中）。 */
    private static final int ROW_BACKGROUND = DnTokens.GLASS_CARD;

    /** 列表底 / 行底（隔行，制造斑马纹）。 */
    private static final int ROW_BACKGROUND_ALT = DnTokens.withAlpha(DnTokens.GLASS_CARD, 0x1A);

    /** 当前已选行的高亮底。 */
    private static final int ROW_CURRENT = DnTokens.GLASS_CARD_SELECTED;

    /** 悬停行的高亮底。 */
    private static final int ROW_HOVER = DnTokens.GLASS_CARD_HOVER;

    /** 面板外遮罩。 */
    private static final int BACKDROP = DnTokens.GLASS_SCRIM;

    private static final String KEY_EMPTY = "gui.dn.tool.select.empty";
    private static final String KEY_HINT = "gui.dn.tool.select.hint";
    private static final String KEY_CURRENT = "gui.dn.tool.select.current";

    /** 语言键形状（小写段 + 至少一个点）：不匹配的 labelKey 视为服务端下发的可读字面量。 */
    private static final Pattern LANG_KEY = Pattern.compile("[a-z0-9_]+(\\.[a-z0-9_]+)+");

    private final S2CToolSelectOptionsPacket packet;
    private final List<Option> options;
    private final String current;

    private final S2CToolPanelPacket panel;
    private final List<S2CToolPanelPacket.Tab> tabs;
    private final String summary;
    private final int hand;

    /** 当前标签页下标（面板模式）。 */
    private int active;

    /** 列表滚动偏移（像素）。 */
    private int scroll;

    /** 30 期性能：选择发包节流（上一帧 120ms 内重复点击忽略）。 */
    private long lastSelectMs;

    /** 30 期性能：面板宽度缓存（按屏幕宽度失效，避免每帧对每个选项反复量文本）。 */
    private int cachedPanelW = -1;
    private int cachedPanelForWidth = -1;

    public ToolSelectScreen(S2CToolSelectOptionsPacket packet) {
        this(packet, null);
    }

    public ToolSelectScreen(S2CToolPanelPacket panel) {
        this(null, panel);
    }

    private ToolSelectScreen(S2CToolSelectOptionsPacket packet, S2CToolPanelPacket panel) {
        super(Component.translatable(titleKeyOf(packet, panel)));
        this.packet = packet;
        this.panel = panel;
        this.options = packet == null ? List.of() : packet.options();
        this.current = packet == null || packet.current() == null ? "" : packet.current();
        this.tabs = panel == null ? List.of() : panel.tabs();
        this.summary = panel == null || panel.summary() == null ? "" : panel.summary();
        this.hand = panel != null ? panel.hand() : (packet == null ? 0 : packet.hand());
        this.active = activeStart(panel);
    }

    private static String titleKeyOf(S2CToolSelectOptionsPacket packet, S2CToolPanelPacket panel) {
        if (panel != null) {
            return panel.titleKey();
        }
        return packet == null ? "" : packet.titleKey();
    }

    private static int activeStart(S2CToolPanelPacket panel) {
        if (panel == null || panel.tabs().isEmpty()) {
            return 0;
        }
        List<S2CToolPanelPacket.Tab> list = panel.tabs();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(panel.activeTab())) {
                return i;
            }
        }
        return 0;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------
    // 模式 / 活动页
    // ------------------------------------------------------------------

    private boolean panelMode() {
        return panel != null && !tabs.isEmpty();
    }

    private S2CToolPanelPacket.Tab activeTab() {
        if (tabs.isEmpty()) {
            return null;
        }
        return tabs.get(Math.max(0, Math.min(tabs.size() - 1, active)));
    }

    /** 当前显示的选项列表（面板模式 = 当前标签页的选项）。 */
    private List<Option> options() {
        if (panelMode()) {
            S2CToolPanelPacket.Tab tab = activeTab();
            return tab == null ? List.of() : tab.options();
        }
        return options;
    }

    private String current() {
        if (panelMode()) {
            S2CToolPanelPacket.Tab tab = activeTab();
            return tab == null ? "" : tab.current();
        }
        return current;
    }

    private int kind() {
        if (panelMode()) {
            S2CToolPanelPacket.Tab tab = activeTab();
            return tab == null ? 0 : tab.kind();
        }
        return packet == null ? 0 : packet.kind();
    }

    // ------------------------------------------------------------------
    // 几何
    // ------------------------------------------------------------------

    /**
     * 标签栏按面板宽度折行：一行放不下就换行。
     *
     * @return 每行包含的标签页下标
     */
    private List<List<Integer>> tabRows() {
        List<List<Integer>> rows = new ArrayList<>();
        if (!panelMode()) {
            return rows;
        }
        int barW = tabBarWidth();
        List<Integer> row = new ArrayList<>();
        int used = 0;
        for (int i = 0; i < tabs.size(); i++) {
            int textW = this.font.width(Component.translatable(tabs.get(i).titleKey()));
            int need = Math.max(32, textW + 10);
            int add = row.isEmpty() ? need : need + TAB_GAP;
            if (!row.isEmpty() && used + add > barW) {
                rows.add(row);
                row = new ArrayList<>();
                used = 0;
                add = need;
            }
            row.add(i);
            used += add;
        }
        if (!row.isEmpty()) {
            rows.add(row);
        }
        return rows;
    }

    private int tabBarWidth() {
        return Math.max(0, panelWidth() - 12);
    }

    private int tabBarX() {
        return panelX() + 6;
    }

    private int tabBarTop() {
        return panelY() + TAB_BAR_TOP;
    }

    private int tabBarHeight() {
        if (!panelMode()) {
            return 0;
        }
        int rows = tabRows().size();
        return rows == 0 ? 0 : rows * TAB_H + (rows - 1) * TAB_GAP;
    }

    private int headerHeight() {
        if (panelMode()) {
            return TAB_BAR_TOP + tabBarHeight() + TAB_BAR_GAP;
        }
        return 28;
    }

    private int panelWidth() {
        if (cachedPanelW >= 0 && cachedPanelForWidth == this.width) {
            return cachedPanelW;
        }
        int wanted = MAX_PANEL_W;
        if (panelMode()) {
            for (S2CToolPanelPacket.Tab tab : tabs) {
                int tabNeed = this.font.width(Component.translatable(tab.titleKey())) + 24;
                if (tabNeed > wanted) {
                    wanted = tabNeed;
                }
                for (Option option : tab.options()) {
                    int need = optionNeed(option);
                    if (need > wanted) {
                        wanted = need;
                    }
                }
            }
            if (!summary.isEmpty()) {
                int summaryNeed = this.font.width(summary) + 24;
                if (summaryNeed > wanted) {
                    wanted = summaryNeed;
                }
            }
        } else {
            for (Option option : options) {
                int need = optionNeed(option);
                if (need > wanted) {
                    wanted = need;
                }
            }
        }
        cachedPanelW = Math.max(MIN_PANEL_W, Math.min(wanted, this.width - 40));
        cachedPanelForWidth = this.width;
        return cachedPanelW;
    }

    private int optionNeed(Option option) {
        int need = this.font.width(labelOf(option)) + 34;
        String value = valueOf(option);
        if (!value.isEmpty()) {
            need += 10 + this.font.width(value);
        }
        return need;
    }

    private int viewHeight() {
        int rows = Math.max(1, options().size());
        return Math.min(MAX_VIEW_H, rows * ROW_H);
    }

    private int panelHeight() {
        if (panelMode()) {
            // 26（标题区）+ 标签栏 + 4 + 列表 + 30（摘要 + 提示）
            return TAB_BAR_TOP + tabBarHeight() + TAB_BAR_GAP + viewHeight() + 30;
        }
        return 28 + viewHeight() + 30;
    }

    private int panelX() {
        return (this.width - panelWidth()) / 2;
    }

    private int panelY() {
        return (this.height - panelHeight()) / 2;
    }

    private int listTop() {
        return panelY() + headerHeight();
    }

    private int listBottom() {
        return listTop() + viewHeight();
    }

    private int maxScroll() {
        return Math.max(0, options().size() * ROW_H - viewHeight());
    }

    /** 屏幕鼠标 X → 命中的行下标；未命中返回 -1。 */
    private int rowAt(double mouseX, double mouseY) {
        List<Option> list = options();
        if (list.isEmpty()) {
            return -1;
        }
        int x = panelX();
        int w = panelWidth();
        int top = listTop();
        int bottom = listBottom();
        if (!DnConfigChrome.inRect(mouseX, mouseY, x + 4, top, w - 14, bottom - top)) {
            return -1;
        }
        int index = (int) ((mouseY - top + scroll) / ROW_H);
        if (index < 0 || index >= list.size()) {
            return -1;
        }
        int rowY = top + index * ROW_H - scroll;
        if (rowY < top || rowY + ROW_H > bottom) {
            return -1;
        }
        return index;
    }

    /** 屏幕鼠标 X → 命中的标签页下标；未命中返回 -1。 */
    private int tabAt(double mouseX, double mouseY) {
        if (!panelMode()) {
            return -1;
        }
        List<List<Integer>> rows = tabRows();
        int barW = tabBarWidth();
        int rowY = tabBarTop();
        for (List<Integer> row : rows) {
            int n = row.size();
            int each = DnConfigChrome.tabWidth(barW, n);
            int[] xs = new int[n];
            for (int i = 0; i < n; i++) {
                xs[i] = tabBarX() + i * (each + TAB_GAP);
            }
            int hit = DnConfigChrome.tabHit(xs, each, rowY, TAB_H, mouseX, mouseY);
            if (hit >= 0) {
                return row.get(hit);
            }
            rowY += TAB_H + TAB_GAP;
        }
        return -1;
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        int x = panelX();
        int y = panelY();
        int w = panelWidth();
        int h = panelHeight();

        // 压暗世界（不调 super.render：本界面没有原版控件，且希望列表铺满自绘）
        gg.fill(0, 0, this.width, this.height, BACKDROP);
        DnConfigChrome.glassPanel(gg, x, y, w, h);
        DnConfigChrome.glassHeader(gg, x, y, w, DnConfigChrome.HEADER_BAR_H);
        DnConfigChrome.glassTitle(gg, this.font, x, y, w, DnConfigChrome.HEADER_BAR_H, this.title);

        if (panelMode()) {
            drawTabs(gg, mouseX, mouseY);
        }

        List<Option> list = options();
        String cur = current();
        int top = listTop();
        int bottom = listBottom();
        int hovered = rowAt(mouseX, mouseY);

        if (list.isEmpty()) {
            Component empty = Component.translatable(KEY_EMPTY);
            gg.drawString(this.font, empty,
                    x + (w - this.font.width(empty)) / 2, top + viewHeight() / 2 - 4,
                    DnTokens.GLASS_TEXT_FAINT, false);
        } else {
            for (int i = 0; i < list.size(); i++) {
                int rowY = top + i * ROW_H - scroll;
                if (rowY + ROW_H <= top || rowY >= bottom) {
                    continue;
                }
                if (rowY < top || rowY + ROW_H > bottom) {
                    // 部分露出的行不画（不做裁剪，避免超出面板）
                    continue;
                }
                Option option = list.get(i);
                boolean isCurrent = !cur.isEmpty() && cur.equals(option.id());
                boolean isHover = i == hovered;

                gg.fill(x + 4, rowY, x + w - 14, rowY + ROW_H - 1,
                        isCurrent ? ROW_CURRENT
                                : (i % 2 == 0 ? ROW_BACKGROUND : ROW_BACKGROUND_ALT));
                if (isHover) {
                    gg.fill(x + 4, rowY, x + w - 14, rowY + ROW_H - 1, ROW_HOVER);
                    gg.fill(x + 4, rowY, x + w - 14, rowY + 1, DnTokens.GLASS_ACCENT);
                    gg.fill(x + 4, rowY + ROW_H - 2, x + w - 14, rowY + ROW_H - 1,
                            DnTokens.GLASS_ACCENT);
                }
                // 当前已选：左侧金色小方块
                if (isCurrent) {
                    gg.fill(x + 6, rowY + 6, x + 10, rowY + 12, DnTokens.GLASS_ACCENT);
                }

                String label = labelOf(option);
                String value = valueOf(option);
                int textX = x + 14;
                // 右侧给滚动条留位：文字最右只画到 x + w - 20
                int contentRight = x + w - 20;
                int textColor = isCurrent ? DnTokens.GLASS_ACCENT
                        : (isHover ? DnTokens.GLASS_TEXT : DnTokens.GLASS_TEXT_SECONDARY);
                // 29期反馈：每行右侧直接显示该行当前值（数值 / 形状 / 时长 / 概率 / 次数…）
                int avail = contentRight - textX;
                String shownValue = "";
                int valueW = 0;
                if (!value.isEmpty()) {
                    int budget = Math.max(0, avail - this.font.width(label) - 10);
                    if (budget >= 12) {
                        shownValue = DnConfigChrome.ellipsize(this.font, value, budget);
                        valueW = this.font.width(shownValue);
                    }
                }
                String shownLabel = DnConfigChrome.ellipsize(this.font, label,
                        Math.max(12, avail - (valueW > 0 ? valueW + 10 : 0)));
                gg.drawString(this.font, shownLabel, textX, rowY + 5, textColor, false);
                if (valueW > 0) {
                    gg.drawString(this.font, shownValue, contentRight - valueW, rowY + 5,
                            isHover ? DnTokens.GLASS_TEXT_SECONDARY : DnTokens.GLASS_TEXT_FAINT, false);
                }
            }

            int max = maxScroll();
            if (max > 0) {
                int viewH = viewHeight();
                DnConfigChrome.glassScrollbar(gg, x + w - 10, top, viewH,
                        list.size() * ROW_H, scroll, false);
            }
        }

        // 底栏
        int footerY = bottom + 6;
        if (panelMode()) {
            if (!summary.isEmpty()) {
                gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, summary, w - 22),
                        x + 11, footerY, DnTokens.GLASS_TEXT_SECONDARY, false);
            }
        } else {
            // 当前已选 + 操作提示（current 命中某个选项时换成该选项的可读名，避免裸露英文 id）。
            // 行里已经直接列出各字段当前值时，底栏不再重复画「当前：…」（长摘要会被截断又无处可读）。
            boolean rowsHaveValues = false;
            for (Option option : list) {
                if (!valueOf(option).isEmpty()) {
                    rowsHaveValues = true;
                    break;
                }
            }
            if (!cur.isEmpty() && !rowsHaveValues) {
                String shown = cur;
                for (Option option : list) {
                    if (cur.equals(option.id())) {
                        shown = labelOf(option);
                        break;
                    }
                }
                String line = Component.translatable(KEY_CURRENT, shown).getString();
                gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, line, w - 22),
                        x + 11, footerY, DnTokens.GLASS_TEXT_SECONDARY, false);
            }
        }
        Component hint = Component.translatable(KEY_HINT);
        gg.drawString(this.font, hint,
                x + (w - this.font.width(hint)) / 2, footerY + 11, DnTokens.GLASS_TEXT_FAINT, false);
    }

    /** 画标签栏（按行画，当前页高亮）。 */
    private void drawTabs(GuiGraphics gg, int mouseX, int mouseY) {
        List<List<Integer>> rows = tabRows();
        int barX = tabBarX();
        int barW = tabBarWidth();
        int rowY = tabBarTop();
        for (List<Integer> row : rows) {
            int n = row.size();
            Component[] labels = new Component[n];
            int activeInRow = -1;
            for (int i = 0; i < n; i++) {
                int tabIndex = row.get(i);
                labels[i] = Component.translatable(tabs.get(tabIndex).titleKey());
                if (tabIndex == active) {
                    activeInRow = i;
                }
            }
            DnConfigChrome.glassTabs(gg, this.font, barX, rowY, barW, TAB_H,
                    labels, activeInRow, mouseX, mouseY);
            rowY += TAB_H + TAB_GAP;
        }
    }

    /**
     * 一行要显示的名字。
     *
     * <p>{@code labelKey} 是语言键就翻译（翻译缺失回退 id）；不像语言键的（服务端下发的可读字面量，
     * 如传送点「营地（12.0, 70.0, -3.0）」、门卡显示名）直接显示。当前值另画在行右侧（{@link #valueOf}）。</p>
     */
    private String labelOf(Option option) {
        return labelBase(option);
    }

    /**
     * 一行右侧显示的当前值。
     *
     * <p>数值输入选项取 {@code num:<field>:<current>:<min>:<max>} 里的 current；
     * 其余取服务端下发的 {@code value}（是语言键就翻译，不像语言键就原样显示）。</p>
     */
    private String valueOf(Option option) {
        if (option == null) {
            return "";
        }
        if (ToolSelectionService.isNumberOption(option.id())) {
            String[] parts = option.id().split(":", -1);
            return parts.length >= 5 ? parts[2] : "";
        }
        String raw = option.value();
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String trimmed = raw.trim();
        if (!LANG_KEY.matcher(trimmed).matches()) {
            return trimmed;
        }
        String translated = Component.translatable(trimmed).getString();
        if (translated == null || translated.isBlank() || translated.equals(trimmed)) {
            return trimmed;
        }
        return translated;
    }

    /** 选项的基础显示名（不含数值后缀）。 */
    private String labelBase(Option option) {
        if (option == null) {
            return "";
        }
        String key = option.labelKey();
        if (key == null || key.isBlank()) {
            return option.id();
        }
        if (!LANG_KEY.matcher(key).matches()) {
            return key;
        }
        String translated = Component.translatable(key).getString();
        if (translated == null || translated.isBlank() || translated.equals(key)) {
            return option.id();
        }
        return translated;
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || (packet == null && panel == null)) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (panelMode()) {
            int tab = tabAt(mouseX, mouseY);
            if (tab >= 0) {
                if (tab != active) {
                    active = tab;
                    scroll = 0;
                }
                return true;
            }
        }
        int index = rowAt(mouseX, mouseY);
        if (index < 0) {
            // 点面板外关闭
            if (!DnConfigChrome.inRect(mouseX, mouseY, panelX(), panelY(), panelWidth(), panelHeight())) {
                this.onClose();
                return true;
            }
            return false;
        }
        Option option = options().get(index);
        if (ToolSelectionService.isNumberOption(option.id())) {
            openNumberInput(option);
            return true;
        }
        long now = System.currentTimeMillis();
        if (now - lastSelectMs < 120L) {
            return true;
        }
        lastSelectMs = now;
        PacketHandler.sendToServer(new C2SToolSelectPacket(kind(), hand, option.id()));
        if (!stepContinues()) {
            this.onClose();
        }
        return true;
    }

    /**
     * 数值输入选项（{@code num:<field>:<current>:<min>:<max>}）→ 弹 {@link ToolNumberInputScreen}，
     * 输入确认后回传 {@code field=value}。
     */
    private void openNumberInput(Option option) {
        if (this.minecraft == null) {
            return;
        }
        String[] parts = option.id().split(":", -1);
        if (parts.length < 5) {
            return;
        }
        int min;
        int max;
        try {
            min = Integer.parseInt(parts[3]);
            max = Integer.parseInt(parts[4]);
        } catch (RuntimeException e) {
            return;
        }
        this.minecraft.setScreen(new ToolNumberInputScreen(kind(), hand, parts[1],
                labelBase(option), parts[2], min, max, this));
    }

    /**
     * 点选后界面是否应该继续开着（等服务端推下一批选项）。
     *
     * <p>面板模式（带标签页）一定继续：服务端处理完会推新面板原地刷新。
     * 单列表模式由 {@link ToolSelectKinds#isIntermediate(int)} 统一判定。</p>
     *
     * @return 需要继续停留返回 true
     */
    private boolean stepContinues() {
        if (panelMode()) {
            return true;
        }
        return packet != null && (packet.isIntermediate()
                || ToolSelectKinds.isIntermediate(packet.kind()));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (maxScroll() <= 0) {
            return super.mouseScrolled(mouseX, mouseY, delta);
        }
        // 一次滚 2 行，向上为正
        int step = (int) Math.round(delta * ROW_H * 2);
        scroll = Math.max(0, Math.min(maxScroll(), scroll - step));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Esc 由 Screen 默认走 onClose()
        if (keyCode == 264) { // GLFW_KEY_DOWN
            scroll = Math.max(0, Math.min(maxScroll(), scroll + ROW_H));
            return true;
        }
        if (keyCode == 265) { // GLFW_KEY_UP
            scroll = Math.max(0, Math.min(maxScroll(), scroll - ROW_H));
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(null);
        }
    }

    /** 供 tooltip / 报告引用：当前界面是否还有后续步骤（服务端会继续推选项）。 */
    public boolean isIntermediateStep() {
        return stepContinues();
    }

    /** 当前列表（只读，便于调试/测试）。 */
    public List<Option> visibleOptions() {
        return options();
    }

    /** 当前打开的标签页下标（面板模式；单列表恒 0）。 */
    public int activeTabIndex() {
        return panelMode() ? active : 0;
    }

    /** 标签页数量（单列表为 0）。 */
    public int tabCount() {
        return panelMode() ? tabs.size() : 0;
    }
}
