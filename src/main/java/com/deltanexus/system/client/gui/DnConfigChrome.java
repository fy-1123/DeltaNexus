package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * 配置类界面的共用绘制/命中工具（B12-B，用户 m14724 第 3 条：移除 ModularUI）。
 *
 * <p><b>为什么单独抽一层</b>：移除 ModularUI 后要自己写五个配置界面
 * （{@link DnConfigScreen} 通用 schema 渲染器 + 世界规则 / 战利品 / 门禁 / DFS 改枪台四个专用页）。
 * 如果每个都自带一套「画按钮 / 画开关 / 画标签页 / 画滚动条」，就会出现 tacz_armory 报告 §6 第 1、6 条
 * 点名的那种结构：<b>四套绘制层并存、同一个色值在六个地方各写一遍</b>。所以这里收成一份静态工具，
 * 所有配置界面的视觉与命中判定都从这走，颜色一律来自 {@link DnTokens}。</p>
 *
 * <p><b>绘制与命中共用同一份算式</b>：{@link #button} / {@link #toggle} 只画，
 * 命中判定在 {@link #inRect}；调用方两处必须传同样的 x/y/w/h。这是战备界面
 * （{@code LoadoutScreen} 底部三按钮曾只铺满左栏却从 {@code leftPos + RIG_X} 起画）踩过的坑，
 * 不要把尺寸散在两处。</p>
 *
 * <p><b>不负责滚动状态</b>：滚动偏移、拖拽中标志都由各界面自己持有，这里只提供
 * {@link #scrollbar} 的画法与 {@link #thumbHeight} / {@link #thumbY} 的几何。</p>
 */
public final class DnConfigChrome {

    /**
     * 面板顶部标题带高度（B12-C 起四个高频界面共用）。
     *
     * <p>终端 / 队伍 / 大厅 / 战备原来各自用 {@code DnUiTheme.drawPanel} 或
     * {@code drawPanelShell} + 手画分隔线，宽度和颜色都不一致。收成一条后，
     * 「标题带 24px」成为共同节奏。</p>
     */
    public static final int HEADER_BAR_H = 24;

    /** 面板内部的分组标题行高（「战局」「成员」「待审批」）。 */
    public static final int SECTION_H = 14;

    private DnConfigChrome() {
    }

    // ================================================================ 命中

    /** 点是否落在矩形内（左闭右开，与 {@code GuiGraphics.fill} 的语义一致）。 */
    public static boolean inRect(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    // ================================================================ 面板

    /**
     * 画面板底 + 1px 描边 + 顶部高光线。
     *
     * <p>三层：不透明底色（{@link DnTokens#BG_BASE}，挡住世界）→ 面板色（{@link DnTokens#BG_SURFACE}）
     * → 顶部 1px 高光。★ 不能只画半透明面板色：{@code DnUiTheme.PANEL_BACKGROUND} 的 alpha 只有
     * {@code 0x65}，全屏自绘下会透出草地与樱花树（用户 m13850 截图里的现象）。</p>
     */
    public static void panel(GuiGraphics gg, int x, int y, int w, int h) {
        gg.fill(x, y, x + w, y + h, DnTokens.BG_BASE);
        gg.fill(x + 1, y + 1, x + w - 1, y + h - 1, DnTokens.BG_SURFACE);
        gg.fill(x + 1, y + 1, x + w - 1, y + 2, DnTokens.HIGHLIGHT);
        gg.renderOutline(x, y, w, h, DnTokens.BORDER);
    }

    /** 白透玻璃面板（地图配置面板用；用户 m00932 要求学 TACZ-CS 的白透玻璃）。 */
    public static void glassPanel(GuiGraphics gg, int x, int y, int w, int h) {
        gg.fillGradient(x, y, x + w, y + h, DnTokens.GLASS_PANEL_TOP, DnTokens.GLASS_PANEL_BOTTOM);
        gg.renderOutline(x, y, w, h, DnTokens.GLASS_EDGE);
        gg.fill(x + 1, y + 1, x + w - 1, y + 2, DnTokens.GLASS_EDGE);
    }

    /** 白透玻璃标题带（不画文字）。 */
    public static void glassHeader(GuiGraphics gg, int x, int y, int w, int h) {
        gg.fill(x, y, x + w, y + h, DnTokens.GLASS_HEADER);
        gg.fill(x, y + h - 1, x + w, y + h, DnTokens.GLASS_EDGE_FAINT);
    }

    /** 白透玻璃标题（左侧 2px 深金竖条 + 深色文字）。 */
    public static int glassTitle(GuiGraphics gg, Font font, int x, int y, int w, int h, Component text) {
        gg.fill(x, y + 4, x + 2, y + h - 5, DnTokens.GLASS_ACCENT);
        int tx = x + 8;
        String label = ellipsize(font, text.getString(), w - 12);
        int ty = y + (h - font.lineHeight) / 2 + 1;
        gg.drawString(font, label, tx, ty, DnTokens.GLASS_ACCENT, false);
        return tx + font.width(label);
    }

    /** 白透玻璃按钮：浅白底 + 白描边 + 深色字；悬停提亮，禁用变淡。 */
    public static void glassButton(GuiGraphics gg, Font font, int x, int y, int w, int h,
                                   Component label, boolean hovered, boolean enabled) {
        int bg = !enabled ? DnTokens.GLASS_BUTTON_DISABLED
                : hovered ? DnTokens.GLASS_BUTTON_HOVER : DnTokens.GLASS_BUTTON;
        gg.fill(x, y, x + w, y + h, bg);
        gg.renderOutline(x, y, w, h, DnTokens.GLASS_EDGE);
        String text = ellipsize(font, label.getString(), w - 4);
        gg.drawString(font, text, x + (w - font.width(text)) / 2,
                y + (h - font.lineHeight) / 2 + 1,
                enabled ? DnTokens.GLASS_TEXT : DnTokens.GLASS_TEXT_FAINT, false);
    }

    // ================================================================ 玻璃控件

    /**
     * 玻璃面板里的分组标题（深金字 + 发丝线）。
     *
     * <p>与 {@link #sectionHeader} 的差别只在配色：暗色版用 {@code TEXT_SECONDARY} + {@code ACCENT}，
     * 浅底上要压深一档才够对比（{@code GLASS_TEXT_SECONDARY} + {@code GLASS_ACCENT}）。</p>
     *
     * @return 下一行的 y
     */
    public static int glassSectionHeader(GuiGraphics gg, Font font, int x, int y, int w, Component text) {
        gg.fill(x, y + 2, x + 2, y + SECTION_H - 3, DnTokens.GLASS_ACCENT);
        int tx = x + 7;
        String label = ellipsize(font, text.getString(), w - 10);
        int ty = y + (SECTION_H - font.lineHeight) / 2 + 1;
        gg.drawString(font, label, tx, ty, DnTokens.GLASS_TEXT_SECONDARY, false);
        int lineX = tx + font.width(label) + 6;
        if (lineX < x + w) {
            int lineY = ty + font.lineHeight / 2;
            gg.fill(lineX, lineY, x + w, lineY + 1, DnTokens.GLASS_EDGE_FAINT);
        }
        return y + SECTION_H;
    }

    /**
     * 玻璃面板里的开关。
     *
     * <p>★ <b>填充与边框必须不同色</b>（W18 事故，见 {@link #toggle}）：开态是浅金底 + 深金框，
     * 关态是半透明白底 + 灰框。{@code DnTokenTests} 有断言守着
     * {@code GLASS_TOGGLE_ON_BG != GLASS_TOGGLE_ON_EDGE}。</p>
     */
    public static void glassToggle(GuiGraphics gg, int x, int y, int size, boolean value, boolean hovered) {
        int bg = value
                ? (hovered ? DnTokens.GLASS_TOGGLE_ON_HOVER_BG : DnTokens.GLASS_TOGGLE_ON_BG)
                : (hovered ? DnTokens.GLASS_TOGGLE_OFF_HOVER_BG : DnTokens.GLASS_TOGGLE_OFF_BG);
        int edge = value ? DnTokens.GLASS_TOGGLE_ON_EDGE : DnTokens.GLASS_TOGGLE_OFF_EDGE;
        gg.fill(x, y, x + size, y + size, bg);
        gg.renderOutline(x, y, size, size, edge);
        if (value) {
            int inset = Math.max(2, size / 4);
            gg.fill(x + inset, y + inset, x + size - inset, y + size - inset,
                    DnTokens.GLASS_TOGGLE_ON_EDGE);
        }
    }

    /** 玻璃面板里的危险动作按钮（删除类，深红字；悬停填满红底）。 */
    public static void glassDangerButton(GuiGraphics gg, Font font, int x, int y, int w, int h,
                                         Component label, boolean hovered) {
        gg.fill(x, y, x + w, y + h, hovered ? DnTokens.GLASS_DANGER : DnTokens.GLASS_BUTTON);
        gg.renderOutline(x, y, w, h, hovered ? DnTokens.GLASS_DANGER : DnTokens.GLASS_EDGE);
        String text = ellipsize(font, label.getString(), w - 4);
        int tx = x + (w - font.width(text)) / 2;
        int ty = y + (h - font.lineHeight) / 2 + 1;
        gg.drawString(font, text, tx, ty,
                hovered ? DnTokens.GLASS_BUTTON_HOVER_TEXT : DnTokens.GLASS_DANGER, false);
    }

    /**
     * 玻璃面板里的一排标签页。
     *
     * <p>选中页 = 浅金底 {@code GLASS_CARD_SELECTED} + 深金框 + 底部 2px 金线；其余页 = 半透明白底
     * + 白框。★ 选中与未选中是两套显式配色，不依赖控件默认态（理由见 {@link #tabs}）。</p>
     *
     * @return 各标签页起始 x（命中用 {@link #tabHit} + {@link #tabWidth}）
     */
    public static int[] glassTabs(GuiGraphics gg, Font font, int x, int y, int w, int h,
                                  Component[] labels, int current, int mouseX, int mouseY) {
        int count = labels == null ? 0 : labels.length;
        int[] xs = new int[count];
        if (count == 0 || w <= 0) {
            return xs;
        }
        int gap = 2;
        int each = (w - gap * (count - 1)) / count;
        for (int i = 0; i < count; i++) {
            int tx = x + i * (each + gap);
            xs[i] = tx;
            boolean selected = i == current;
            boolean hovered = inRect(mouseX, mouseY, tx, y, each, h);
            int bg = selected ? DnTokens.GLASS_CARD_SELECTED
                    : hovered ? DnTokens.GLASS_BUTTON_HOVER : DnTokens.GLASS_BUTTON;
            int edge = selected ? DnTokens.GLASS_TOGGLE_ON_EDGE : DnTokens.GLASS_EDGE;
            gg.fill(tx, y, tx + each, y + h, bg);
            gg.renderOutline(tx, y, each, h, edge);
            if (selected) {
                gg.fill(tx, y + h - 2, tx + each, y + h, DnTokens.GLASS_TOGGLE_ON_EDGE);
            }
            String text = ellipsize(font, labels[i].getString(), each - 4);
            int lx = tx + (each - font.width(text)) / 2;
            int ly = y + (h - font.lineHeight) / 2 + 1;
            gg.drawString(font, text, lx, ly,
                    selected ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT_FAINT, false);
        }
        return xs;
    }

    /** 玻璃面板里的滚动条（内容不足一屏时不画）。 */
    public static void glassScrollbar(GuiGraphics gg, int x, int top, int viewH, int contentH,
                                      int offset, boolean dragging) {
        if (contentH <= viewH) {
            return;
        }
        int thumbH = thumbHeight(viewH, contentH, 12);
        int ty = thumbY(top, viewH, thumbH, offset, contentH - viewH);
        gg.fill(x, top, x + 4, top + viewH, DnTokens.GLASS_SCROLL_TRACK);
        gg.fill(x, ty, x + 4, ty + thumbH,
                dragging ? DnTokens.GLASS_SCROLL_THUMB_DRAG : DnTokens.GLASS_SCROLL_THUMB);
    }

    /** 画标题行（左对齐，金色）。返回下一行的 y。 */
    public static int title(GuiGraphics gg, Font font, int x, int y, int w, Component text) {
        gg.drawString(font, text, x, y, DnTokens.ACCENT, false);
        gg.fill(x, y + font.lineHeight + 2, x + w, y + font.lineHeight + 3, DnTokens.BORDER_FAINT);
        return y + font.lineHeight + 6;
    }

    /** 画一行说明文字（弱色，超宽截断）。 */
    public static void hint(GuiGraphics gg, Font font, int x, int y, int w, Component text) {
        gg.drawString(font, ellipsize(font, text.getString(), w), x, y, DnTokens.TEXT_FAINT, false);
    }

    /** 画面板顶部标题带（不含文字，文字由调用方用 {@link #titleInBar} 画）。 */
    public static void headerBar(GuiGraphics gg, int x, int y, int w, int h) {
        gg.fill(x, y, x + w, y + h, DnTokens.BG_HEADER);
        gg.fill(x, y + h - 1, x + w, y + h, DnTokens.BORDER_FAINT);
    }

    /**
     * 在标题带里画标题（左侧 2px 金色竖条 + 金色文字）。
     *
     * @return 标题文字实际占用的右边界（调用方接着画右侧状态字要用）
     */
    public static int titleInBar(GuiGraphics gg, Font font, int x, int y, int w, int h, Component text) {
        gg.fill(x, y + 4, x + 2, y + h - 5, DnTokens.ACCENT);
        int tx = x + 8;
        String label = ellipsize(font, text.getString(), w - 12);
        int ty = y + (h - font.lineHeight) / 2 + 1;
        gg.drawString(font, label, tx, ty, DnTokens.ACCENT, false);
        return tx + font.width(label);
    }

    /**
     * 画一行列表行（默认卡片底 / 悬停提亮 / 选中暗金 + 左侧 2px 金条）。
     *
     * <p><b>为什么不用整圈描边</b>：一列十几行每行都描一圈，视觉上会变成表格栅格，
     * 比内容本身更抢眼（tacz_armory 报告 §6 点名的「面板套面板」）。这里只用底色区分层次，
     * 底部一根发丝线负责分隔，选中态靠左侧金条 + 暗金底一眼可辨。</p>
     *
     * @param selected 选中行（{@code ACCENT_DIM} 底 + 左侧金条）；优先级高于 {@code hovered}
     */
    public static void listRow(GuiGraphics gg, int x, int y, int w, int h,
                               boolean hovered, boolean selected) {
        int bg = selected ? DnTokens.ACCENT_DIM
                : hovered ? DnTokens.BG_RAISED_HOVER : DnTokens.BG_RAISED;
        gg.fill(x, y, x + w, y + h, bg);
        if (selected) {
            gg.fill(x, y, x + 2, y + h, DnTokens.ACCENT);
        }
        gg.fill(x, y + h - 1, x + w, y + h, DnTokens.BORDER_FAINT);
    }

    /**
     * 画一个分组标题（左侧 2px 金色短竖条 + 次级文字），返回下一行的 y。
     *
     * <p>与 {@link #titleInBar} 的区别：这个是<b>面板内部</b>的分组（「战局」「成员」「待审批」），
     * 高度只有 {@value #SECTION_H}px，右侧补一根发丝线把剩余宽度填满。</p>
     */
    public static int sectionHeader(GuiGraphics gg, Font font, int x, int y, int w, Component text) {
        gg.fill(x, y + 2, x + 2, y + SECTION_H - 3, DnTokens.ACCENT);
        int tx = x + 7;
        String label = ellipsize(font, text.getString(), w - 10);
        int ty = y + (SECTION_H - font.lineHeight) / 2 + 1;
        gg.drawString(font, label, tx, ty, DnTokens.TEXT_SECONDARY, false);
        int lineX = tx + font.width(label) + 6;
        if (lineX < x + w) {
            int lineY = ty + font.lineHeight / 2;
            gg.fill(lineX, lineY, x + w, lineY + 1, DnTokens.BORDER_FAINT);
        }
        return y + SECTION_H;
    }

    // ================================================================ 按钮

    /**
     * 画一枚按钮（不处理点击，命中用 {@link #inRect} 传同一组 x/y/w/h）。
     *
     * @param active {@code false} 时整枚变灰且不响应（调用方自己判）
     */
    public static void button(GuiGraphics gg, Font font, int x, int y, int w, int h,
                              Component label, boolean hovered, boolean active) {
        int bg = !active ? DnTokens.BG_RAISED_DISABLED
                : hovered ? DnTokens.BG_RAISED_HOVER : DnTokens.BG_RAISED;
        int edge = !active ? DnTokens.BORDER_FAINT
                : hovered ? DnTokens.ACCENT : DnTokens.BORDER;
        gg.fill(x, y, x + w, y + h, bg);
        gg.renderOutline(x, y, w, h, edge);
        String text = ellipsize(font, label.getString(), w - 4);
        int tx = x + (w - font.width(text)) / 2;
        int ty = y + (h - font.lineHeight) / 2 + 1;
        gg.drawString(font, text, tx, ty, active ? DnTokens.TEXT_PRIMARY : DnTokens.TEXT_FAINT, false);
    }

    /** 画一枚危险动作按钮（删除类，红字）。 */
    public static void dangerButton(GuiGraphics gg, Font font, int x, int y, int w, int h,
                                    Component label, boolean hovered) {
        int bg = hovered ? DnTokens.DANGER : DnTokens.BG_RAISED;
        gg.fill(x, y, x + w, y + h, bg);
        gg.renderOutline(x, y, w, h, hovered ? DnTokens.DANGER : DnTokens.BORDER);
        String text = ellipsize(font, label.getString(), w - 4);
        int tx = x + (w - font.width(text)) / 2;
        int ty = y + (h - font.lineHeight) / 2 + 1;
        gg.drawString(font, text, tx, ty, hovered ? DnTokens.BG_BASE : DnTokens.DANGER, false);
    }

    /**
     * 画一枚开关（12~14 px 方框）。
     *
     * <p>★ <b>填充色与边框色必须不同</b>（W18 事故，用户 m02470：「勾选框的边框颜色要和勾选颜色不同，
     * 不然 config world 的界面连着一片黄色方块」）。{@link DnTokens} 里
     * {@code TOGGLE_ON_BG = ACCENT_DIM} 与 {@code TOGGLE_ON_EDGE = ACCENT} 是刻意分开的，
     * {@code DnTokenTests} 有断言守着，改色时不要合并。</p>
     */
    public static void toggle(GuiGraphics gg, int x, int y, int size, boolean value, boolean hovered) {
        int bg = value
                ? (hovered ? DnTokens.TOGGLE_ON_HOVER_BG : DnTokens.TOGGLE_ON_BG)
                : (hovered ? DnTokens.TOGGLE_OFF_HOVER_BG : DnTokens.TOGGLE_OFF_BG);
        int edge = value ? DnTokens.TOGGLE_ON_EDGE : DnTokens.TOGGLE_OFF_EDGE;
        gg.fill(x, y, x + size, y + size, bg);
        gg.renderOutline(x, y, size, size, edge);
        if (value) {
            // 开态再加一枚 4×4 内芯，远看是「点亮」而不是「一块金」。
            int inset = Math.max(2, size / 4);
            gg.fill(x + inset, y + inset, x + size - inset, y + size - inset, DnTokens.ACCENT);
        }
    }

    // ================================================================ 标签页
    /**
     * 画一排标签页按钮。
     *
     * <p>★ <b>当前页与其余页必须是两套显式配色</b>：ModularUI 时代把「当前页」映射到控件的常规态，
     * 结果主题一改就画反（用户 m11649：「当前的是金色的，非当前是灰的，反了」）。
     * 这里不依赖任何控件的默认态，直接按 {@code index == current} 选色。</p>
     *
     * @return 各标签页的起始 x（调用方做命中用）
     */
    public static int[] tabs(GuiGraphics gg, Font font, int x, int y, int w, int h,
                             Component[] labels, int current, int mouseX, int mouseY) {
        int count = labels == null ? 0 : labels.length;
        int[] xs = new int[count];
        if (count == 0 || w <= 0) {
            return xs;
        }
        int gap = 2;
        int each = (w - gap * (count - 1)) / count;
        for (int i = 0; i < count; i++) {
            int tx = x + i * (each + gap);
            xs[i] = tx;
            boolean selected = i == current;
            boolean hovered = inRect(mouseX, mouseY, tx, y, each, h);
            int bg = selected ? DnTokens.ACCENT_DIM
                    : hovered ? DnTokens.BG_RAISED_HOVER : DnTokens.BG_RAISED;
            int edge = selected ? DnTokens.ACCENT : DnTokens.BORDER;
            gg.fill(tx, y, tx + each, y + h, bg);
            gg.renderOutline(tx, y, each, h, edge);
            if (selected) {
                // 选中页底部一条 2px 金线，鼠标停在别处也能一眼看出在哪页。
                gg.fill(tx, y + h - 2, tx + each, y + h, DnTokens.ACCENT);
            }
            String text = ellipsize(font, labels[i].getString(), each - 4);
            int lx = tx + (each - font.width(text)) / 2;
            int ly = y + (h - font.lineHeight) / 2 + 1;
            gg.drawString(font, text, lx, ly, selected ? DnTokens.ACCENT_BRIGHT : DnTokens.TEXT_MUTED, false);
        }
        return xs;
    }

    /** 点中了第几个标签页；没命中返回 {@code -1}。 */
    public static int tabHit(int[] xs, int each, int y, int h, double mouseX, double mouseY) {
        if (xs == null || mouseX < 0) {
            return -1;
        }
        if (mouseY < y || mouseY >= y + h) {
            return -1;
        }
        for (int i = 0; i < xs.length; i++) {
            if (mouseX >= xs[i] && mouseX < xs[i] + each) {
                return i;
            }
        }
        return -1;
    }

    /** {@link #tabs} 里每枚标签页的实际宽度（调用方算命中区要用同一份算式）。 */
    public static int tabWidth(int w, int count) {
        if (count <= 0) {
            return 0;
        }
        return (w - 2 * (count - 1)) / count;
    }

    // ================================================================ 滚动条

    /** 滑块高（内容不足一屏时返回整条高）。 */
    public static int thumbHeight(int viewH, int contentH, int minH) {
        if (contentH <= viewH || contentH <= 0) {
            return viewH;
        }
        int raw = (int) ((long) viewH * viewH / contentH);
        return Math.max(minH, Math.min(viewH, raw));
    }

    /** 滑块顶 y（{@code offset} 已夹到 {@code [0, maxOffset]}）。 */
    public static int thumbY(int top, int viewH, int thumbH, int offset, int maxOffset) {
        if (maxOffset <= 0) {
            return top;
        }
        int travel = viewH - thumbH;
        int clamped = Math.max(0, Math.min(maxOffset, offset));
        return top + (int) ((long) travel * clamped / maxOffset);
    }

    /** 画滚动条（只在内容超出一屏时画）。 */
    public static void scrollbar(GuiGraphics gg, int x, int top, int viewH, int contentH,
                                 int offset, boolean dragging) {
        if (contentH <= viewH) {
            return;
        }
        int thumbH = thumbHeight(viewH, contentH, 12);
        int ty = thumbY(top, viewH, thumbH, offset, contentH - viewH);
        gg.fill(x, top, x + 4, top + viewH, DnTokens.SCROLL_TRACK);
        gg.fill(x, ty, x + 4, ty + thumbH,
                dragging ? DnTokens.SCROLL_THUMB_DRAG : DnTokens.SCROLL_THUMB);
    }

    // ================================================================ 文字

    /** 按像素宽截断并补省略号（超宽时）。 */
    public static String ellipsize(Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0) {
            return "";
        }
        if (font.width(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "…";
        int budget = maxWidth - font.width(ellipsis);
        if (budget <= 0) {
            return ellipsis;
        }
        StringBuilder sb = new StringBuilder();
        int used = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            int cw = font.width(String.valueOf(ch));
            if (used + cw > budget) {
                break;
            }
            sb.append(ch);
            used += cw;
        }
        return sb.append(ellipsis).toString();
    }

    /**
     * 翻译键取文案，取不到就回落给定兜底。
     *
     * <p>为什么不直接用 {@code Component.translatable(...)}：没装对应语言时原版会把裸键画到界面上，
     * 而配置页有一半键是可选的（{@code labelKey} 允许为空串）。</p>
     */
    public static String text(String key, String fallback) {
        if (key == null || key.isEmpty()) {
            return fallback == null ? "" : fallback;
        }
        String translated = Component.translatable(key).getString();
        return translated.equals(key) ? (fallback == null ? key : fallback) : translated;
    }
}
