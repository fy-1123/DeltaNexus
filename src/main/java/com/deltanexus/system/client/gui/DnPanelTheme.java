package com.deltanexus.system.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * 渐变面板主题（0.5.1Beta）。
 *
 * <p>交易行（{@code TradeScreen}）与特种作战 / 升级（{@code SpecialOpsScreen}）这类
 * 「多卡片 + 三态按钮」界面共用的一套配色与绘制基元。此前这 13 个颜色常量和
 * {@code drawPanel} / {@code drawTitle} / {@code drawButton} 三个方法在各界面里逐字复制了多份，
 * 颜色或描边一旦调整就必须同步改多处——统一提取到这里。</p>
 *
 * <p>与 {@link DnUiTheme} 的分工：{@code DnUiTheme} 是背包 / 仓库 / 容器的「战术面板」
 * 配色（带标题条、分组标签、稀有度槽位）；本类是「渐变卡片面板」配色（半透明深色渐变底 +
 * 双描边 + 强调色按钮）。两者配色不同，不要混用。</p>
 */
public final class DnPanelTheme {

    // ---------------- 配色 ----------------

    /** 面板渐变底色（上）。 */
    public static final int PANEL_BG_TOP = 0xF410131A;
    /** 面板渐变底色（下）。 */
    public static final int PANEL_BG_BOTTOM = 0xF40B0D12;
    /** 面板外描边。 */
    public static final int PANEL_BORDER_OUT = 0xFF252B38;
    /** 面板内描边（也用于按钮常态描边）。 */
    public static final int PANEL_BORDER_IN = 0xFF46536B;
    /** 标题下划线。 */
    public static final int TITLE_LINE = 0xFF3E5F7A;
    /** 强调色（高亮描边 / 滚动条）。 */
    public static final int ACCENT = 0xFF66CCFF;
    /** 金色（价格 / 货币读数）。 */
    public static final int GOLD = 0xFFE0A0;
    /** 次级文本。 */
    public static final int TEXT_DIM = 0xFF9AA3B2;
    /** 主文本。 */
    public static final int TEXT_MAIN = 0xFFE0E6F0;
    /** 危险 / 不可用文本。 */
    public static final int TEXT_RED = 0xFFFF6B6B;
    /** 成功 / 可买文本。 */
    public static final int TEXT_GREEN = 0xFF6BD47A;
    /** 列表格底。 */
    public static final int CELL_BG = 0x26FFFFFF;
    /** 列表格悬停底。 */
    public static final int CELL_HOVER = 0x40FFFFFF;
    /** 面板顶部高光（{@link #drawPanel} 用）。 */
    public static final int HIGHLIGHT = 0x30FFFFFF;
    /** 控件底色（上，常态）——按钮与凹槽（进度条底槽等）共用。 */
    public static final int SURFACE_TOP = 0xFF2A3040;
    /** 控件底色（下，常态）——按钮与凹槽共用。 */
    public static final int SURFACE_BOTTOM = 0xFF20242F;
    /** 控件底色（上，悬停）。 */
    public static final int SURFACE_TOP_HOVER = 0xFF3A4655;
    /** 控件底色（下，悬停）。 */
    public static final int SURFACE_BOTTOM_HOVER = 0xFF2E3748;
    /** 控件底色（上，禁用）。 */
    public static final int SURFACE_TOP_DISABLED = 0xFF1A1D26;
    /** 控件底色（下，禁用）。 */
    public static final int SURFACE_BOTTOM_DISABLED = 0xFF14161E;
    /** 禁用描边。 */
    public static final int BORDER_DISABLED = 0xFF303648;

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
        gg.drawCenteredString(font, title, x + w / 2, y + 5, color);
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
        gg.drawCenteredString(font, label, x + w / 2, y + (h - 8) / 2, !active ? TEXT_DIM : textColor);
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
