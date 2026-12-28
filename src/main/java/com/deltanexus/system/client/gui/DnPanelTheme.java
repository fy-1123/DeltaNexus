package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * 渐变面板主题（0.5.1Beta，B12-B 起配色改由 {@link DnTokens} 统一供给）。
 *
 * <p>交易行（{@code TradeScreen}）与特种作战 / 升级（{@code SpecialOpsScreen}）这类
 * 「多卡片 + 三态按钮」界面共用的一套配色与绘制基元。此前这 20 个颜色常量和
 * {@code drawPanel} / {@code drawTitle} / {@code drawButton} 三个方法在各界面里逐字复制了多份，
 * 颜色或描边一旦调整就必须同步改多处——统一提取到这里。</p>
 *
 * <h2>★ B12-B：常量全部改成 {@link DnTokens} 的别名（用户 m14724 第 2 条）</h2>
 *
 * <p><b>最重要的一处变化：{@link #ACCENT} 从青蓝 {@code 0xFF66CCFF} 改成金色 {@code DnTokens.ACCENT}。</b>
 * 以前这个类主青蓝、{@link DnUiTheme} 主金色，同一个模组两套强调色——背包是金的、交易行是蓝的、
 * 大厅又回到金，玩家在界面之间跳的时候观感是断的。tacz_armory 报告 §2 的做法是<b>全界面单金</b>，
 * 金色只出现在「当前目标 / 可交互」上，不做装饰。现在两套主题合流成一套。</p>
 *
 * <p>其它对齐：{@code TEXT_MAIN} 从 {@code 0xFFE0E6F0} 并到 {@code 0xFFF2F2EF}（与 {@code DnUiTheme.TEXT_PRIMARY}
 * 统一）、{@code TEXT_DIM} 从 {@code 0xFF9AA3B2} 并到 {@code 0xFF9EA4AC}、{@code GOLD} 从 {@code 0xFFE0A0}
 * （一个几乎看不见的暗金）并到 {@link DnTokens#ACCENT}、{@code TEXT_RED} / {@code TEXT_GREEN} 并到
 * {@link DnTokens#DANGER} / {@link DnTokens#SUCCESS}。</p>
 *
 * <p><b>保留本类的原因</b>：它还承载 {@code drawPanel} / {@code drawTitle} / {@code drawButton}
 * 三个绘制方法（「怎么画」），7 个界面的调用点一行都不用改。</p>
 */
public final class DnPanelTheme {

    // ---------------- 配色（全部是 DnTokens 的别名） ----------------

    /** 面板渐变底色（上）。别名 → {@link DnTokens#BG_SURFACE}。 */
    public static final int PANEL_BG_TOP = DnTokens.BG_SURFACE;
    /** 面板渐变底色（下）。别名 → {@link DnTokens#BG_BASE}。 */
    public static final int PANEL_BG_BOTTOM = DnTokens.BG_BASE;
    /** 面板外描边。别名 → {@link DnTokens#BORDER}。 */
    public static final int PANEL_BORDER_OUT = DnTokens.BORDER;
    /** 面板内描边（也用于按钮常态描边）。别名 → {@link DnTokens#BORDER_STRONG}。 */
    public static final int PANEL_BORDER_IN = DnTokens.BORDER_STRONG;
    /** 标题下划线。别名 → {@link DnTokens#ACCENT}（原来是青蓝，现在与强调色统一）。 */
    public static final int TITLE_LINE = DnTokens.ACCENT;
    /**
     * 强调色（高亮描边 / 滚动条）。
     *
     * <p>★ 从青蓝 {@code 0xFF66CCFF} 改成金色。见类 javadoc「最重要的一处变化」。</p>
     */
    public static final int ACCENT = DnTokens.ACCENT;
    /** 金色（价格 / 货币读数）。别名 → {@link DnTokens#ACCENT}。 */
    public static final int GOLD = DnTokens.ACCENT;
    /** 次级文本。别名 → {@link DnTokens#TEXT_MUTED}。 */
    public static final int TEXT_DIM = DnTokens.TEXT_MUTED;
    /** 主文本。别名 → {@link DnTokens#TEXT_PRIMARY}。 */
    public static final int TEXT_MAIN = DnTokens.TEXT_PRIMARY;
    /** 危险 / 不可用文本。别名 → {@link DnTokens#DANGER}。 */
    public static final int TEXT_RED = DnTokens.DANGER;
    /** 成功 / 可买文本。别名 → {@link DnTokens#SUCCESS}。 */
    public static final int TEXT_GREEN = DnTokens.SUCCESS;
    /** 列表格底。别名 → {@link DnTokens#BG_RAISED}。 */
    public static final int CELL_BG = DnTokens.BG_RAISED;
    /** 列表格悬停底。别名 → {@link DnTokens#BG_RAISED_HOVER}。 */
    public static final int CELL_HOVER = DnTokens.BG_RAISED_HOVER;
    /** 面板顶部高光（{@link #drawPanel} 用）。别名 → {@link DnTokens#HIGHLIGHT}。 */
    public static final int HIGHLIGHT = DnTokens.HIGHLIGHT;
    /** 控件底色（上，常态）——按钮与凹槽（进度条底槽等）共用。别名 → {@link DnTokens#BG_RAISED}。 */
    public static final int SURFACE_TOP = DnTokens.BG_RAISED;
    /** 控件底色（下，常态）——按钮与凹槽共用。别名 → {@link DnTokens#BG_RAISED_DISABLED}。 */
    public static final int SURFACE_BOTTOM = DnTokens.BG_RAISED_DISABLED;
    /** 控件底色（上，悬停）。别名 → {@link DnTokens#BG_RAISED_HOVER}。 */
    public static final int SURFACE_TOP_HOVER = DnTokens.BG_RAISED_HOVER;
    /** 控件底色（下，悬停）。别名 → {@link DnTokens#BG_RAISED_HOVER}。 */
    public static final int SURFACE_BOTTOM_HOVER = DnTokens.BG_RAISED_HOVER;
    /** 控件底色（上，禁用）。别名 → {@link DnTokens#BG_RAISED_DISABLED}。 */
    public static final int SURFACE_TOP_DISABLED = DnTokens.BG_RAISED_DISABLED;
    /** 控件底色（下，禁用）。别名 → {@link DnTokens#BG_BASE}。 */
    public static final int SURFACE_BOTTOM_DISABLED = DnTokens.BG_BASE;
    /** 禁用描边。别名 → {@link DnTokens#BORDER_FAINT}。 */
    public static final int BORDER_DISABLED = DnTokens.BORDER_FAINT;

    private DnPanelTheme() {
    }

    // ---------------- 面板 ----------------

    /** 渐变面板：渐变底 + 内外双描边 + 顶部高光。 */
    public static void drawPanel(GuiGraphics gg, int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        gg.fillGradient(x, y, x + w, y + h, PANEL_BG_TOP, PANEL_BG_BOTTOM);
        gg.renderOutline(x, y, w, h, PANEL_BORDER_OUT);
        gg.renderOutline(x + 1, y + 1, w - 2, h - 2, PANEL_BORDER_IN);
        gg.fill(x + 2, y + 2, x + w - 2, y + 3, HIGHLIGHT);
    }

    /** 面板标题：居中文字 + 下划线。 */
    public static void drawTitle(GuiGraphics gg, Font font, int x, int y, int w, String title, int color) {
        DnUiTheme.drawCenteredString(gg, font, title, x + w / 2, y + 5, color);
        gg.fill(x + 8, y + 17, x + w - 8, y + 18, TITLE_LINE);
    }

    /** 面板标题（{@link Component} 重载，内部取纯文本以保证颜色生效）。 */
    public static void drawTitle(GuiGraphics gg, Font font, int x, int y, int w, Component title, int color) {
        drawTitle(gg, font, x, y, w, title.getString(), color);
    }

    // ---------------- 按钮 ----------------

    /**
     * 三态按钮（禁用 / 常态 / 悬停）。
     *
     * @param hovered 由调用方判定（本重载不读鼠标坐标）
     */
    public static void drawButton(GuiGraphics gg, Font font, int x, int y, int w, int h,
                                  String label, boolean hovered, boolean active, int textColor) {
        boolean hot = active && hovered;
        int bgTop = !active ? SURFACE_TOP_DISABLED : hot ? SURFACE_TOP_HOVER : SURFACE_TOP;
        int bgBot = !active ? SURFACE_BOTTOM_DISABLED : hot ? SURFACE_BOTTOM_HOVER : SURFACE_BOTTOM;
        int border = !active ? BORDER_DISABLED : hot ? ACCENT : PANEL_BORDER_IN;
        gg.fillGradient(x, y, x + w, y + h, bgTop, bgBot);
        gg.renderOutline(x, y, w, h, border);
        DnUiTheme.drawCenteredString(gg, font, label, x + w / 2, y + (h - 8) / 2, !active ? TEXT_DIM : textColor);
    }

    /**
     * 三态按钮（就地按鼠标坐标判定悬停）。
     *
     * <p>注意 {@code active &&} 短路：禁用按钮即使鼠标在其上也不显示悬停高亮。</p>
     */
    public static void drawButton(GuiGraphics gg, Font font, int x, int y, int w, int h,
                                  String label, int textColor, boolean active, int mouseX, int mouseY) {
        drawButton(gg, font, x, y, w, h, label,
                DnUiTheme.inRect(mouseX, mouseY, x, y, w, h), active, textColor);
    }
}
