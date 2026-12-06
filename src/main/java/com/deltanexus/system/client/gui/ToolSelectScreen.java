package com.deltanexus.system.client.gui;

import java.util.List;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.tool.ToolSelectKinds;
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
 * 撤离点标记棒的撤离点、战局棒的战局、刷兵点棒的刷兵器、炸弹安放点棒的两步
 * （刷兵器 → 点位组）。本界面只做三件事：画列表、滚轮滚动、点选回传
 * {@link C2SToolSelectPacket}。</p>
 *
 * <p><b>交互</b>：</p>
 * <ul>
 *   <li>点一行 = 立刻回传服务端；除炸弹安放点第一步（{@code KIND_BOMB_SPAWNER}）外，
 *       点完即关闭界面（服务端返回的提示会以动作栏文字显示）；</li>
 *   <li>炸弹安放点第一步点完后界面<b>不</b>关：服务端会紧接着推第二步的选项，
 *       本界面被新的实例原地替换（列表变成点位组）；</li>
 *   <li>滚轮滚动、Esc 关闭、点面板外关闭。</li>
 * </ul>
 *
 * <p><b>样式</b>：复用 {@link DnUiTheme}（战术面板 + 金色悬停框 + 深色列表底），
 * 与工作台/仓库/子弹等级轮盘保持一致；标题与行文本全部走语言键，不在客户端写死文案。</p>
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
    private static final int ROW_BACKGROUND = DnTokens.withAlpha(DnTokens.BG_BASE, 0x66);

    /** 列表底 / 行底（隔行，制造斑马纹）。 */
    private static final int ROW_BACKGROUND_ALT = DnTokens.withAlpha(DnTokens.BG_RAISED, 0x44);

    /** 当前已选行的高亮底。 */
    private static final int ROW_CURRENT = DnTokens.ACCENT_DIM;

    /** 悬停行的高亮底。 */
    private static final int ROW_HOVER = DnTokens.HIGHLIGHT;

    /** 面板外遮罩。 */
    private static final int BACKDROP = DnTokens.SCRIM;

    // 语言键（zh_cn / en_us 需补；见 build/w9b-tool-report.md）
    private static final String KEY_EMPTY = "gui.dn.tool.select.empty";
    private static final String KEY_HINT = "gui.dn.tool.select.hint";
    private static final String KEY_CURRENT = "gui.dn.tool.select.current";

    private final S2CToolSelectOptionsPacket packet;
    private final List<Option> options;

    /** 当前已选值快照（{@code packet} 为 null 时为空串，避免渲染期 NPE）。 */
    private final String current;

    /** 列表滚动偏移（像素）。 */
    private int scroll;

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
        int wanted = MAX_PANEL_W;
        // 长 id（刷兵器名 / 表 id）给宽一点，但别超出屏幕
        for (Option option : options) {
            int need = this.font.width(labelOf(option)) + 28;
            if (need > wanted) {
                wanted = need;
            }
        }
        return Math.max(MIN_PANEL_W, Math.min(wanted, this.width - 40));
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
        if (!DnUiTheme.inRect(mouseX, mouseY, x + 4, top, w - 14, bottom - top)) {
            return -1;
        }
        int index = (int) ((mouseY - top + scroll) / ROW_H);
        return index >= 0 && index < options.size() ? index : -1;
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
        DnUiTheme.drawPanel(gg, this.font, x, y, w, h, this.title);

        int top = listTop();
        int bottom = listBottom();
        int hovered = rowAt(mouseX, mouseY);

        if (options.isEmpty()) {
            Component empty = Component.translatable(KEY_EMPTY);
            DnUiTheme.drawStringWithShadow(gg, this.font, empty,
                    x + (w - this.font.width(empty)) / 2, top + viewHeight() / 2 - 4,
                    DnUiTheme.TEXT_MUTED);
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
                    gg.fill(x + 4, rowY, x + w - 14, rowY + 1, DnUiTheme.HOVER_BORDER);
                    gg.fill(x + 4, rowY + ROW_H - 2, x + w - 14, rowY + ROW_H - 1,
                            DnUiTheme.HOVER_BORDER);
                }
                // 当前已选：左侧金色小方块
                if (isCurrent) {
                    gg.fill(x + 6, rowY + 6, x + 10, rowY + 12, DnUiTheme.HOVER_BORDER);
                }

                String label = labelOf(option);
                String id = option.id();
                int textX = x + 14;
                int textColor = isCurrent ? DnUiTheme.HOVER_BORDER
                        : (isHover ? DnUiTheme.TEXT_PRIMARY : DnUiTheme.TEXT_MUTED);
                if (!id.equals(label)) {
                    // 有独立显示名：左侧名称、右侧灰色 id
                    int idW = this.font.width(id);
                    int roomForLabel = w - 28 - idW - 8;
                    if (roomForLabel > 24 && idW < w / 2) {
                        DnUiTheme.drawStringWithShadow(gg, this.font,
                                DnUiTheme.truncatePx(this.font, label, roomForLabel),
                                textX, rowY + 5, textColor);
                        DnUiTheme.drawStringWithShadow(gg, this.font,
                                DnUiTheme.truncatePx(this.font, id, w / 2),
                                x + w - 18 - idW, rowY + 5, DnUiTheme.TEXT_MUTED);
                        continue;
                    }
                }
                DnUiTheme.drawStringWithShadow(gg, this.font,
                        DnUiTheme.truncatePx(this.font, label, w - 34), textX, rowY + 5, textColor);
            }

            int max = maxScroll();
            if (max > 0) {
                int viewH = viewHeight();
                int thumbH = DnUiTheme.thumbHeight(viewH, options.size() * ROW_H, 12);
                int thumbY = DnUiTheme.thumbY(top, viewH, thumbH, scroll, max);
                DnUiTheme.drawScrollbar(gg, x + w - 10, top, bottom, thumbY, thumbH, false);
            }
        }

        // 底栏：当前已选 + 操作提示
        int footerY = bottom + 6;
        if (!current.isEmpty()) {
            DnUiTheme.drawStringWithShadow(gg, this.font,
                    Component.translatable(KEY_CURRENT, current),
                    x + 11, footerY, DnUiTheme.SECTION_TEXT);
        }
        Component hint = Component.translatable(KEY_HINT);
        DnUiTheme.drawStringWithShadow(gg, this.font, hint,
                x + (w - this.font.width(hint)) / 2, footerY + 11, DnUiTheme.TEXT_MUTED);
    }

    /**
     * 一行要显示的名字：有 {@code labelKey} 就翻译（翻译缺失时回退 id），否则直接 id。
     */
    private String labelOf(Option option) {
        if (option == null) {
            return "";
        }
        String key = option.labelKey();
        if (key == null || key.isBlank()) {
            return option.id();
        }
        String translated = Component.translatable(key).getString();
        if (translated == null || translated.isBlank() || translated.equals(key)) {
            return option.id();
        }
        // 名称后面不再叠中文/英文标签，保持列表紧凑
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
            if (!DnUiTheme.inRect(mouseX, mouseY, panelX(), panelY(), panelWidth(), panelHeight())) {
                this.onClose();
                return true;
            }
            return false;
        }
        Option option = options.get(index);
        PacketHandler.sendToServer(new C2SToolSelectPacket(
                packet.kind(), packet.hand(), option.id()));
        if (!stepContinues()) {
            this.onClose();
        }
        return true;
    }

    /**
     * 点选后界面是否应该继续开着（等服务端推下一批选项）。
     *
     * <p>W12 起多步流程变多（撤离点 → 编辑菜单 → 形状/需求/时间、刷兵器 → 录入模式、
     * 爆破战局 → 点位组、世界规则 维度 → 功能），但 {@code isIntermediate()} 只在
     * {@code S2CToolSelectOptionsPacket} 里按 kind 判断，那边由主分支维护、本轮不改；
     * 所以这里叠加 {@link ToolSelectKinds#isIntermediate(int)} 的同一份判定。
     * 两步都对结果没影响（服务端推新列表时 {@code setScreen} 会直接换掉本界面），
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
