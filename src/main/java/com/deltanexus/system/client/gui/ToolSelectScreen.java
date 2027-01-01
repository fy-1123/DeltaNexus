package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import java.util.List;
import java.util.regex.Pattern;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.tool.ToolSelectKinds;
import com.deltanexus.system.network.packet.C2SToolSelectPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket.Option;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 配置辅助物品的「单列表选择界面」（0.6.0Beta W9-B，33 期收口）。
 *
 * <p>用于只需要选一个目标的辅助物品：战利品绑定器、战局出生点棒、传送棒、试抽棒、门卡棒。
 * 三根配置棒（撤离点 / 世界规则 / 刷兵点）33 期起改走单页表单 {@link ToolFormScreen}。</p>
 *
 * <p>本界面只做三件事：画列表、滚轮滚动、点选回传 {@link C2SToolSelectPacket}。
 * 样式为白透玻璃（{@link DnConfigChrome} 的 glass 系列），标题与行文本全部走语言键 / 服务端下发值。</p>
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

    private int headerHeight() {
        return 28;
    }

    private int panelWidth() {
        if (cachedPanelW >= 0 && cachedPanelForWidth == this.width) {
            return cachedPanelW;
        }
        int wanted = MAX_PANEL_W;
        for (Option option : options) {
            int need = optionNeed(option);
            if (need > wanted) {
                wanted = need;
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
        int rows = Math.max(1, options.size());
        return Math.min(MAX_VIEW_H, rows * ROW_H);
    }

    private int panelHeight() {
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
                if (isCurrent) {
                    gg.fill(x + 6, rowY + 6, x + 10, rowY + 12, DnTokens.GLASS_ACCENT);
                }

                String label = labelOf(option);
                String value = valueOf(option);
                int textX = x + 14;
                int contentRight = x + w - 20;
                int textColor = isCurrent ? DnTokens.GLASS_ACCENT
                        : (isHover ? DnTokens.GLASS_TEXT : DnTokens.GLASS_TEXT_SECONDARY);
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

    /** 一行要显示的名字：语言键就翻译（缺失回退 id），不像语言键的字面量直接显示。 */
    private String labelOf(Option option) {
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

    /** 一行右侧显示的当前值（语言键翻译，字面量原样）。 */
    private String valueOf(Option option) {
        if (option == null) {
            return "";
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
            if (!DnConfigChrome.inRect(mouseX, mouseY, panelX(), panelY(), panelWidth(), panelHeight())) {
                this.onClose();
                return true;
            }
            return false;
        }
        Option option = options.get(index);
        long now = System.currentTimeMillis();
        if (now - lastSelectMs < 120L) {
            return true;
        }
        lastSelectMs = now;
        PacketHandler.sendToServer(new C2SToolSelectPacket(packet.kind(), packet.hand(), option.id()));
        if (!ToolSelectKinds.isIntermediate(packet.kind())) {
            this.onClose();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (maxScroll() <= 0) {
            return super.mouseScrolled(mouseX, mouseY, delta);
        }
        int step = (int) Math.round(delta * ROW_H * 2);
        scroll = Math.max(0, Math.min(maxScroll(), scroll - step));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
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

    /** 当前列表（只读，便于调试/测试）。 */
    public List<Option> visibleOptions() {
        return options;
    }
}
