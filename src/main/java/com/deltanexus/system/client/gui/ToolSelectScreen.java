package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import java.util.List;
import java.util.regex.Pattern;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.tool.ToolSelectKinds;
import com.deltanexus.system.tool.ToolSelectionService;
import com.deltanexus.system.network.packet.C2SToolSelectPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket.Option;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 配置辅助物品的「选择界面」（0.6.0Beta W9-B，客户端）。
 *
 * <p>数据完全由服务端下发（{@link S2CToolSelectOptionsPacket}）：绑定器的战利品表、
 * 撤离点标记棒的撤离点、战局棒的战局、刷兵点棒的刷兵器。本界面只做三件事：
 * 画列表、滚轮滚动、点选回传 {@link C2SToolSelectPacket}。</p>
 *
 * <p><b>交互</b>：</p>
 * <ul>
 *   <li>点一行 = 立刻回传服务端；多步流程（撤离点编辑、世界规则维度 → 功能）点完
 *       <b>不</b>关界面，服务端紧接着推下一批选项，本界面被新实例原地替换；</li>
 *   <li>滚轮滚动、Esc 关闭、点面板外关闭。</li>
 * </ul>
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

    // ★ B12-D：五个色值改成 DnTokens 别名。
    // ROW_CURRENT 原来是 0x55E3B653（旧强调金的半透明版），与 DnTokens.ACCENT 有细微色差；
    // ROW_HOVER 原来是纯白半透明，与其它界面的「悬停 = 提亮底色」不是同一套做法。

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

    // 语言键（zh_cn / en_us 需补；见 build/w9b-tool-report.md）
    private static final String KEY_EMPTY = "gui.dn.tool.select.empty";
    private static final String KEY_HINT = "gui.dn.tool.select.hint";
    private static final String KEY_CURRENT = "gui.dn.tool.select.current";

    /** 语言键形状（小写段 + 至少一个点）：不匹配的 labelKey 视为服务端下发的可读字面量。 */
    private static final Pattern LANG_KEY = Pattern.compile("[a-z0-9_]+(\\.[a-z0-9_]+)+");

    private final S2CToolSelectOptionsPacket packet;
    private final List<Option> options;

    /** 当前已选值快照（{@code packet} 为 null 时为空串，避免渲染期 NPE）。 */
    private final String current;

    /** 列表滚动偏移（像素）。 */
    private int scroll;

    /** 30 期性能：选择发包节流（上一帧 120ms 内重复点击忽略）。 */
    private long lastSelectMs;

    /** 30 期性能：面板宽度缓存（按屏幕宽度失效，避免每帧对每个选项反复量文本）。 */
    private int cachedPanelW = -1;
    private int cachedPanelForWidth = -1;

    public ToolSelectScreen(S2CToolSelectOptionsPacket packet) {
        super(Component.translatable(packet == null ? "" : packet.titleKey()));
        this.packet = packet;
        this.options = packet == null ? List.of() : packet.options();
        this.current = packet == null || packet.current() == null ? "" : packet.current();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------
    // 几何
    // ------------------------------------------------------------------

    private int panelWidth() {
        if (cachedPanelW >= 0 && cachedPanelForWidth == this.width) {
            return cachedPanelW;
        }
        int wanted = MAX_PANEL_W;
        // 长 id（刷兵器名 / 表 id）给宽一点，但别超出屏幕
        for (Option option : options) {
            int need = this.font.width(labelOf(option)) + 34;
            String value = valueOf(option);
            if (!value.isEmpty()) {
                need += 10 + this.font.width(value);
            }
            if (need > wanted) {
                wanted = need;
            }
        }
        cachedPanelW = Math.max(MIN_PANEL_W, Math.min(wanted, this.width - 40));
        cachedPanelForWidth = this.width;
        return cachedPanelW;
    }

    private int viewHeight() {
        int rows = Math.max(1, options.size());
        return Math.min(MAX_VIEW_H, rows * ROW_H);
    }

    private int panelHeight() {
        return 26 + viewHeight() + 26;
    }

    private int panelX() {
        return (this.width - panelWidth()) / 2;
    }

    private int panelY() {
        return (this.height - panelHeight()) / 2;
    }

    private int listTop() {
        return panelY() + 28;
    }

    private int listBottom() {
        return listTop() + viewHeight();
    }

    private int maxScroll() {
        return Math.max(0, options.size() * ROW_H - viewHeight());
    }

    /** 屏幕鼠标 X → 命中的行下标；未命中返回 -1。 */
    private int rowAt(double mouseX, double mouseY) {
        if (options.isEmpty()) {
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
        if (index < 0 || index >= options.size()) {
            return -1;
        }
        int rowY = top + index * ROW_H - scroll;
        if (rowY < top || rowY + ROW_H > bottom) {
            return -1;
        }
        return index;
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

        int top = listTop();
        int bottom = listBottom();
        int hovered = rowAt(mouseX, mouseY);

        if (options.isEmpty()) {
            Component empty = Component.translatable(KEY_EMPTY);
            gg.drawString(this.font, empty,
                    x + (w - this.font.width(empty)) / 2, top + viewHeight() / 2 - 4,
                    DnTokens.GLASS_TEXT_FAINT, false);
        } else {
            for (int i = 0; i < options.size(); i++) {
                int rowY = top + i * ROW_H - scroll;
                if (rowY + ROW_H <= top || rowY >= bottom) {
                    continue;
                }
                if (rowY < top || rowY + ROW_H > bottom) {
                    // 部分露出的行不画（不做裁剪，避免超出面板）
                    continue;
                }
                Option option = options.get(i);
                boolean isCurrent = !current.isEmpty() && current.equals(option.id());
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
                // 29期反馈：每行右侧直接显示该行当前值（数值 / 形状 / 时长 / 概率 / 次数…），
                // 不再挤在底栏「当前：…」里被截断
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
                        options.size() * ROW_H, scroll, false);
            }
        }

        // 底栏：当前已选 + 操作提示（current 命中某个选项时换成该选项的可读名，避免裸露英文 id）。
        // 行里已经直接列出各字段当前值时，底栏不再重复画「当前：…」（长摘要会被截断又无处可读）。
        int footerY = bottom + 6;
        boolean rowsHaveValues = false;
        for (Option option : options) {
            if (!valueOf(option).isEmpty()) {
                rowsHaveValues = true;
                break;
            }
        }
        if (!current.isEmpty() && !rowsHaveValues) {
            String shown = current;
            for (Option option : options) {
                if (current.equals(option.id())) {
                    shown = labelOf(option);
                    break;
                }
            }
            String line = Component.translatable(KEY_CURRENT, shown).getString();
            gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, line, w - 22),
                    x + 11, footerY, DnTokens.GLASS_TEXT_SECONDARY, false);
        }
        Component hint = Component.translatable(KEY_HINT);
        gg.drawString(this.font, hint,
                x + (w - this.font.width(hint)) / 2, footerY + 11, DnTokens.GLASS_TEXT_FAINT, false);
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
        if (button != 0 || packet == null) {
            return super.mouseClicked(mouseX, mouseY, button);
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
        Option option = options.get(index);
        if (ToolSelectionService.isNumberOption(option.id())) {
            openNumberInput(option);
            return true;
        }
        long now = System.currentTimeMillis();
        if (now - lastSelectMs < 120L) {
            return true;
        }
        lastSelectMs = now;
        PacketHandler.sendToServer(new C2SToolSelectPacket(
                packet.kind(), packet.hand(), option.id()));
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
        if (packet == null || this.minecraft == null) {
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
        this.minecraft.setScreen(new ToolNumberInputScreen(packet.kind(), packet.hand(), parts[1],
                labelBase(option), parts[2], min, max, this));
    }

    /**
     * 点选后界面是否应该继续开着（等服务端推下一批选项）。
     *
     * <p>多步流程（撤离点 → 编辑菜单 → 形状/需求/时间、刷兵器 → 录入模式、
     * 世界规则 维度 → 功能）由 {@link ToolSelectKinds#isIntermediate(int)} 统一判定。
     * 判错对结果没影响（服务端推新列表时 {@code setScreen} 会直接换掉本界面），
     * 只是避免「界面先关再开」闪一下。</p>
     *
     * @return 需要继续停留返回 true
     */
    private boolean stepContinues() {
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
        return options;
    }
}
