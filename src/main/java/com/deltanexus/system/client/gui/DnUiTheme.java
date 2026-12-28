package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.compat.DfsCompat;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import com.deltanexus.system.common.DnUiLayout;

/**
 * 类塔克夫界面主题（0.5.0Beta，B12-B 起配色改由 {@link DnTokens} 统一供给）。
 *
 * <p>配色与绘制方式保持二进制一致（含半透明通道）：
 * 半透明深色战术面板 + 1px 立体边、分组标签条 + 行尾延伸线、稀有度着色槽位、
 * 空槽底、金色悬停框、缺失装备提示块、生命 / 饥饿 / 护甲迷你指示。</p>
 *
 * <h2>★ B12-B：常量全部改成 {@link DnTokens} 的别名（用户 m14724 第 2 条）</h2>
 *
 * <p>以前本类与 {@link DnPanelTheme} 各持一套色值，<b>同一语义的值不一样</b>——主文本一个
 * {@code 0xF0F2F8}、一个 {@code 0xE0E6F0}；金色一个叫 {@code HOVER_BORDER} 是 {@code 0xFFE3B653}、
 * 一个叫 {@code GOLD} 是 {@code 0xFFE0A0}。tacz_armory 报告 §6 第 1 条点名的正是这个问题
 * （7 套主题类、14 个色值跨类重复、338 个硬编码 ARGB）。</p>
 *
 * <p>现在<b>唯一真源是 {@link DnTokens}</b>，本类只保留常量名做别名——25 个界面的调用点
 * {@code DnUiTheme.TEXT_PRIMARY} 一行都不用改（编译期内联，运行时零开销），
 * 要调色只改 {@link DnTokens} 一处。</p>
 *
 * <p><b>为什么保留本类而不直接删掉换 {@code DnTokens}</b>：本类还承载 25 个绘制方法
 * （{@code drawPanelShell} / {@code drawSectionLabel} / {@code drawSlotFrame} …），
 * 这些是「怎么画」而不是「用什么色」；拆开会让 25 个界面同时改 import 与调用前缀，
 * 收益是零。真要合并，等绘制方法也迁到 {@code DnDraw} 之后再做。</p>
 */
public final class DnUiTheme {

    /** 世界背景遮罩（未配置背景图时的纯色底）。别名 → {@link DnTokens#BG_BASE}。 */
    public static final int WORLD_BACKGROUND = DnTokens.BG_BASE;
    /**
     * 面板底。别名 → {@link DnTokens#BG_BASE}。
     *
     * <p>★ 原来是 {@code 0x65101920}（alpha 只有 {@code 0x65}），全屏自绘界面下会透出樱花树和草地
     * ——用户 m13850「还是有轻微错位」的截图里整块面板几乎全透明。现在换成不透明底，
     * 需要半透明的地方由调用方自己 {@link DnTokens#withAlpha}。</p>
     */
    public static final int PANEL_BACKGROUND = DnTokens.BG_BASE;
    /** 标题条 / 标签条底。别名 → {@link DnTokens#BG_HEADER}。 */
    public static final int HEADER_BACKGROUND = DnTokens.BG_HEADER;
    /** 槽位底（常规）。别名 → {@link DnTokens#SLOT_BG}。 */
    public static final int SLOT_BACKGROUND = DnTokens.SLOT_BG;

    /** 主文本。别名 → {@link DnTokens#TEXT_PRIMARY}。 */
    public static final int TEXT_PRIMARY = DnTokens.TEXT_PRIMARY;
    /** 次级文本。别名 → {@link DnTokens#TEXT_MUTED}。 */
    public static final int TEXT_MUTED = DnTokens.TEXT_MUTED;
    /** 警告文本。别名 → {@link DnTokens#WARN}。 */
    public static final int TEXT_WARNING = DnTokens.WARN;
    /** 分组标签文本。别名 → {@link DnTokens#TEXT_SECONDARY}。 */
    public static final int SECTION_TEXT = DnTokens.TEXT_SECONDARY;
    /** 战术标签文本。别名 → {@link DnTokens#TEXT_SECONDARY}。 */
    public static final int TACTICAL_TEXT = DnTokens.TEXT_SECONDARY;
    /** 文字投影。别名 → {@link DnTokens#TEXT_SHADOW}。 */
    private static final int TEXT_SHADOW = DnTokens.TEXT_SHADOW;
    /** 面板立体亮边（上 / 左）：{@code drawPanelShell} 与内嵌凹槽共用。别名 → {@link DnTokens#BORDER_STRONG}。 */
    public static final int EDGE_LIGHT = DnTokens.BORDER_STRONG;
    /** 面板立体暗边（下 / 右）。别名 → {@link DnTokens#BORDER_FAINT}。 */
    public static final int EDGE_DARK = DnTokens.BORDER_FAINT;
    /** 悬停 / 强调边框（金）：也用于「当前目标」这类需要抢眼的位置。别名 → {@link DnTokens#ACCENT}。 */
    public static final int HOVER_BORDER = DnTokens.ACCENT;

    private DnUiTheme() {
    }

    /**
     * 世界遮罩色：保留传入色的 RGB，统一压到 {@link DnTokens#SCRIM} 的不透明度。
     *
     * <p>★ B12-B 把不透明度从 {@code 0x50} 提到 {@code 0xC8}：全屏自绘界面下面板底原来是
     * {@code 0x65}，两层半透明叠起来等于没有底，用户 m13850 的截图里樱花树清楚透上来。
     * 现在遮罩够深，即使界面里某块忘了铺底也不会看不清字。</p>
     */
    public static int worldColor(int argb) {
        return DnTokens.scrim(argb);
    }

    // ------------------------------------------------------------------
    // 面板
    // ------------------------------------------------------------------

    /** 战术面板外壳：半透明底 + 上/左亮边 + 下/右暗边。 */
    public static void drawPanelShell(GuiGraphics gg, int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        gg.fill(x, y, x + w, y + h, PANEL_BACKGROUND);
        gg.fill(x, y, x + w, y + 1, EDGE_LIGHT);
        gg.fill(x, y, x + 1, y + h, EDGE_LIGHT);
        gg.fill(x + w - 1, y, x + w, y + h, EDGE_DARK);
        gg.fill(x, y + h - 1, x + w, y + h, EDGE_DARK);
    }

    /** 面板 + 标题条强调块 + 标题文字（带标题的面板统一入口）。 */
    public static void drawPanel(GuiGraphics gg, Font font, int x, int y, int w, int h, Component title) {
        drawPanel(gg, font, x, y, w, h, title, TEXT_PRIMARY);
    }

    /** 面板 + 标题条强调块 + 标题文字（可指定标题颜色，如安全箱禁用时红色警示）。 */
    public static void drawPanel(GuiGraphics gg, Font font, int x, int y, int w, int h,
                                Component title, int titleColor) {
        drawPanelShell(gg, x, y, w, h);
        gg.fill(x + 3, y + 3, x + w - 3, y + 24, HEADER_BACKGROUND);
        gg.fill(x + 3, y + 24, x + w - 3, y + 25, DnTokens.BORDER_FAINT);
        gg.fill(x + 6, y + 6, x + w - 6, y + 10, DnTokens.HIGHLIGHT);
        gg.fill(x + 6, y + 20, x + w - 6, y + 21, DnTokens.BORDER_STRONG);
        drawString(gg, font, title, x + 11, y + 8, titleColor);
    }

    // ------------------------------------------------------------------
    // 战术标签 / 缺失装备 / 空块
    // ------------------------------------------------------------------

    /** 战术标签条：左端强调块 + 圆角底 + 投影文字。 */
    public static void drawTacticalLabel(GuiGraphics gg, Font font, Component text, int x, int y, int w) {
        String label = font.substrByWidth(text, Math.max(1, w - 12)).getString();
        int width = Math.min(w, Math.max(44, font.width(label) + 12));
        gg.fill(x, y - 3, x + width, y + 11, HEADER_BACKGROUND);
        gg.fill(x, y - 3, x + 1, y + 11, DnTokens.TACTICAL_BAR);
        drawString(gg, font, label, x + 5, y, TACTICAL_TEXT);
    }

    /** 缺失装备提示块。 */
    public static void drawMissingGear(GuiGraphics gg, Font font, Component text, int x, int y, int w) {
        String label = font.substrByWidth(text, Math.max(1, w - 34)).getString();
        int blockW = Math.min(w - 4, Math.max(112, font.width(label) + 30));
        int px = x + (w - blockW) / 2;
        int py = y + 13;
        gg.fill(px, py, px + blockW, py + 26, DnTokens.MISSING_BG);
        gg.fill(px, py, px + blockW, py + 1, DnTokens.MISSING_EDGE);
        gg.fill(px, py + 25, px + blockW, py + 26, DnTokens.MISSING_EDGE);
        gg.fill(px, py, px + 1, py + 26, DnTokens.MISSING_EDGE);
        gg.fill(px + blockW - 1, py, px + blockW, py + 26, DnTokens.MISSING_EDGE);
        drawString(gg, font, label, px + 14, py + 8, DnTokens.MISSING_TEXT);
    }

    /** 空块提示：浅底 + 上下暗边 + 居中文字。 */
    public static void drawEmptyBlock(GuiGraphics gg, Font font, Component text, int x, int y, int w) {
        String label = text.getString();
        int blockW = Math.min(w - 18, Math.max(112, font.width(label) + 24));
        int h = 18;
        gg.fill(x, y, x + blockW, y + h, DnTokens.EMPTY_BLOCK_BG);
        gg.fill(x, y, x + blockW, y + 1, DnTokens.EMPTY_BLOCK_EDGE);
        gg.fill(x, y + h - 1, x + blockW, y + h, DnTokens.EMPTY_BLOCK_EDGE);
        int tx = x + (blockW - font.width(label)) / 2;
        drawString(gg, font, label, tx, y + 5, DnTokens.EMPTY_BLOCK_TEXT);
    }

    /** 迷你状态指示：3x3 影 + 3x3 彩块。 */
    public static void drawMiniIndicator(GuiGraphics gg, int x, int y, int color) {
        gg.fill(x, y, x + 3, y + 3, TEXT_SHADOW);
        gg.fill(x + 1, y + 1, x + 4, y + 4, color);
    }

    /** 左面板生命 / 饥饿 / 护甲读数（仓库/背包/容器共用）。 */
    public static void drawPlayerStatus(GuiGraphics gg, Font font, int panelX, int panelY) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return;
        }
        String[] texts = {
                Component.translatable("gui.dn.status.health",
                        (int) Math.ceil(p.getHealth()),
                        (int) Math.ceil(p.getMaxHealth())).getString(),
                Component.translatable("gui.dn.status.hunger",
                        p.getFoodData().getFoodLevel(), 20).getString(),
                Component.translatable("gui.dn.status.armor",
                        p.getArmorValue(), 20).getString()};
        int[] colors = {DnTokens.STAT_HEALTH, DnTokens.STAT_HUNGER, DnTokens.STAT_ARMOR};
        int x = panelX + 5;
        int y0 = panelY + 222;
        for (int i = 0; i < texts.length; i++) {
            int y = y0 + i * 10;
            drawMiniIndicator(gg, x, y + 3, colors[i]);
            gg.drawString(font, texts[i], x + 6, y, colors[i], false);
        }
    }

    /**
     * 左面板第 4 行：DFS 体力条（0.6.0Beta W6-B / 方案 §九）。
     *
     * <p>布局与 {@link #drawPlayerStatus} 对齐：左端「体力」语言键，右侧百分比，
     * 中间 40×3 细条。颜色沿用主题常量（正常 {@link #HOVER_BORDER}，
     * 体力 {@code <= 30} 用 {@link #TEXT_WARNING}，{@code <= 10} 按系统时间相位闪烁）。</p>
     *
     * <p><b>软依赖</b>：未安装 dealt_force_skills 或体力不可用（{@link DfsCompat#staminaPercent}
     * 返回 {@code -1}）时<b>整行不画</b>，不占位、不影响原布局。</p>
     *
     * @param gfx   绘制上下文
     * @param mc    客户端实例（取其 {@code font} 与 {@code player}）
     * @param x     行左端 x
     * @param y     行基线 y（与 {@code drawPlayerStatus} 的行距 10 对齐）
     * @param width 该行可用宽度（百分比右对齐到 {@code x + width}）
     */
    public static void drawStaminaRow(GuiGraphics gfx, Minecraft mc, int x, int y, int width) {
        if (gfx == null || mc == null || mc.font == null || width <= 0) {
            return;
        }
        if (!DfsCompat.isLoaded()) {
            return;
        }
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }
        int percent = DfsCompat.staminaPercent(player);
        if (percent < 0) {
            return;
        }
        int color = percent <= 30 ? TEXT_WARNING : HOVER_BORDER;
        if (percent <= 10) {
            // 濒危闪烁：2Hz 相位在警告色与次级色之间交替。
            boolean bright = (System.currentTimeMillis() / 250L & 1L) == 0L;
            color = bright ? TEXT_WARNING : TEXT_MUTED;
        }
        Font font = mc.font;
        String label = Component.translatable("gui.dn.status.stamina").getString();
        gfx.drawString(font, label, x, y, color, false);

        int barW = 40;
        int barY = y + 3;
        int barX = x + font.width(label) + 5;
        String value = percent + "%";
        int valueX = Math.max(barX + barW + 5, x + width - font.width(value));
        gfx.fill(barX, barY, barX + barW, barY + 3, SLOT_BACKGROUND);
        int filled = Math.round(barW * (percent / 100.0F));
        if (filled > 0) {
            gfx.fill(barX, barY, barX + filled, barY + 3, color);
        }
        gfx.drawString(font, value, valueX, y, color, false);
    }

    /**
     * 左面板人物预览。
     *
     * <p><b>深度缓冲清理（修复「人物预览压在装备窗口/提示框上」）</b>：原版
     * {@code renderEntityInInventory} 把角色模型画在 {@code z=50} 附近（模型自身在 z 轴跨越
     * ±尺寸），因此模型会往深度缓冲写入<b>比 GUI 平面更靠前</b>的深度值。GUI 的绘制顺序是
     * 「先画人物、后画其它」，但深度测试（LEQUAL）会让后画的面板/装备窗口/悬停提示在被模型
     * 覆盖处被判为「在模型后面」而丢弃——看起来就是人物预览盖住了窗口。</p>
     *
     * <p>人物预览是本帧 GUI 中唯一需要 3D 深度的内容，画完即清一次深度缓冲，
     * 之后绘制的一切 GUI（面板、槽位物品、装备窗口、提示框）就不再被模型遮挡。</p>
     */
    public static void drawPlayerPreview(GuiGraphics gg, int panelX, int panelY, int mouseX, int mouseY) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || mc.getEntityRenderDispatcher() == null) {
            return;
        }
        int px = panelX + 65;
        int py = panelY + 207;
        InventoryScreen.renderEntityInInventoryFollowsMouse(gg, px, py, 58,
                (float) (px - mouseX), (float) ((py - 90) - mouseY), mc.player);
        // 先把已排队的 GUI 批次刷出去（原版实体渲染后已 flush，这里只做保险），再清深度：
        // 之后绘制的任何 GUI 都不会再被角色模型挡住。
        gg.flush();
        RenderSystem.clear(256, Minecraft.ON_OSX);
    }

    // ------------------------------------------------------------------
    // 槽位
    // ------------------------------------------------------------------

    /** 槽位框：外亮边 → 暗环 → 内亮环 → 内部底色（4 层内缩填充）。 */
    public static void drawSlotFrame(GuiGraphics gg, int x, int y) {
        int x0 = x - 1;
        int y0 = y - 1;
        int x1 = x0 + DnUiLayout.SLOT_SIZE;
        int y1 = y0 + DnUiLayout.SLOT_SIZE;
        gg.fill(x0, y0, x1, y1, DnTokens.SLOT_FRAME_OUTER);
        gg.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, DnTokens.SLOT_FRAME_DARK);
        gg.fill(x0 + 2, y0 + 2, x1 - 2, y1 - 2, DnTokens.SLOT_FRAME_MID);
        gg.fill(x0 + 3, y0 + 3, x1 - 3, y1 - 3, DnTokens.SLOT_FRAME_INNER);
    }

    /** 槽位悬停高亮。 */
    public static void drawSlotHover(GuiGraphics gg, int x, int y) {
        gg.fill(x - 1, y - 1, x + 17, y, HOVER_BORDER);
        gg.fill(x - 1, y + 16, x + 17, y + 17, HOVER_BORDER);
        gg.fill(x - 1, y, x, y + 16, HOVER_BORDER);
        gg.fill(x + 16, y, x + 17, y + 16, HOVER_BORDER);
    }

    /**
     * 菜单槽位的悬停金框（背包 / 仓库 / 容器 / 装备界面共用的唯一入口）。
     *
     * <p>只画鼠标当前悬停的那个槽位：调用方直接传原版 {@code AbstractContainerScreen} 的
     * {@code hoveredSlot}（未悬停为 {@code null}），避免各界面各写一套坐标命中测试。
     * 槽位惰性（未解锁 / 未激活）时不画，与原版渲染口径一致。</p>
     *
     * @param slot    当前悬停槽位（{@code null} = 未悬停）
     * @param guiLeft 槽位坐标 → 界面坐标的横向偏移（原版传 {@code leftPos}；dn 全屏自绘界面传 0）
     * @param guiTop  同上，纵向偏移
     */
    public static void drawHoveredSlot(GuiGraphics gg, @Nullable Slot slot, int guiLeft, int guiTop) {
        if (slot == null || !slot.isActive()) {
            return;
        }
        drawSlotHover(gg, guiLeft + slot.x, guiTop + slot.y);
    }

    /** 按物品稀有度着色的槽位底：物品为空时用常规底色。 */
    public static void drawRaritySlot(GuiGraphics gg, int x, int y, ItemStack stack) {
        int bg = SLOT_BACKGROUND;
        if (stack != null && !stack.isEmpty()) {
            bg = switch (stack.getRarity()) {
                case UNCOMMON -> DnTokens.RARITY_UNCOMMON_BG;
                case RARE -> DnTokens.RARITY_RARE_BG;
                case EPIC -> DnTokens.RARITY_EPIC_BG;
                default -> SLOT_BACKGROUND;
            };
        }
        gg.fill(x, y, x + 16, y + 16, bg);
        gg.fill(x - 1, y - 1, x + 17, y, DnTokens.SLOT_EDGE);
        gg.fill(x - 1, y + 16, x + 17, y + 17, DnTokens.SLOT_EDGE);
        gg.fill(x - 1, y, x, y + 16, DnTokens.SLOT_EDGE);
        gg.fill(x + 16, y, x + 17, y + 16, DnTokens.SLOT_EDGE);
    }

    /** 槽位底（16x16 内填充 + 1px 深色描边）。 */
    public static void drawSlotBackdrop(GuiGraphics gg, int x, int y) {
        drawRaritySlot(gg, x, y, ItemStack.EMPTY);
    }

    // ------------------------------------------------------------------
    // 分组标签 / 文本
    // ------------------------------------------------------------------

    /** 分组标签条：标题块 + 行尾延伸线（保证至少 minW 宽）。
     *  用 {@code getString()} 取纯文本，避免组件自带样式覆盖 textColor。 */
    public static void drawSectionLabel(GuiGraphics gg, Font font, Component text,
                                       int x, int y, int minW, int textColor) {
        String label = text.getString();
        int top = y - 4;
        int bottom = top + 18;
        int width = Math.max(font.width(label) + 22, minW);
        gg.fill(x - 3, top, x - 3 + width, bottom, HEADER_BACKGROUND);
        gg.fill(x - 3, bottom - 1, x - 3 + width, bottom, DnTokens.BORDER_FAINT);
        drawString(gg, font, label, x + 5, y, textColor);
        // 行尾延伸线（首段 x+6+文本宽+10 起，最长 96）
        int lineX = x + 6 + font.width(label) + 10;
        int lineW = Mth.clamp(x - 3 + width - 6 - lineX, 0, 96);
        if (lineW > 0) {
            gg.fill(lineX, y + 4, lineX + lineW, y + 5, DnTokens.BORDER_FAINT);
        }
    }

    /**
     * 重绘光标上的物品（在网格渲染之后的提示层里调用）。
     *
     * <p>原版把光标物品画在 z≈382，而网格里的跨格大图标在 z≈550——拖动物品经过这类格子时，
     * 光标物品会被大图标盖住。调用方已把 z 抬到网格内容之上，这里直接按光标位置重绘一次即可
     * （随后绘制的提示框仍在它之上，与手感一致）。</p>
     */
    public static void redrawCarriedItem(GuiGraphics gg, Font font, ItemStack carried, int mouseX, int mouseY) {
        if (carried == null || carried.isEmpty()) {
            return;
        }
        gg.renderItem(carried, mouseX - 8, mouseY - 8);
        gg.renderItemDecorations(font, carried, mouseX - 8, mouseY - 8);
    }

    /**
     * 带投影的文字。
     *
     * <p>★ B12-C 修正（用户 m17177 截图反馈「有时候有一些字看起来像 2 层字叠起来」）：
     * 这里**以前**是「先在 (x+1, y+1) 用不透明的近黑 {@code TEXT_SHADOW} 再画一遍同样的字，
     * 然后画正色」——等于同一段文字叠了两层，中文笔画密（横多、竖多），两层错开 1px
     * 之后每一笔都被撑粗一倍，看起来就是重影。
     *
     * <p>现在改用原版 {@code Font} 自带的投影：{@code drawString(..., shadow = true)}。
     * 原版的投影不是「再画一遍」，而是把字形按 <b>25% 亮度</b> 重绘到 {@code (x+1, y+1)}，
     * 且只画每个字形的最右列 / 最下行（{@code Font$GlyphRenderTypes} 与
     * {@code BakedGlyph#renderType(Font.DisplayMode.SEE_THROUGH)} 决定的），
     * 所以笔画不会变粗，视觉上是一层淡淡的暗边。同时它用 {@code color & 0xFCFCFC >> 2}
     * 从文字色派生阴影色，**不再需要 {@code TEXT_SHADOW} 这个常量**。
     */
    public static void drawStringWithShadow(GuiGraphics gg, Font font, Component text, int x, int y, int color) {
        drawStringWithShadow(gg, font, text.getString(), x, y, color);
    }

    /** 带投影的纯文本（投影走原版 {@code Font} 自带的 25% 亮度重绘，不是硬叠一层）。 */
    public static void drawStringWithShadow(GuiGraphics gg, Font font, String text, int x, int y, int color) {
        gg.drawString(font, text, x, y, color, true);
    }

    // ------------------------------------------------------------------
    // 无阴影文字（0.6.16：界面深色底上原版投影会发糊，所有 GUI 统一走这里）
    // ------------------------------------------------------------------

    /** 界面用无阴影文本（组件）。{@code shadow = false}。 */
    public static void drawString(GuiGraphics gg, Font font, Component text, int x, int y, int color) {
        gg.drawString(font, text, x, y, color, false);
    }

    /** 界面用无阴影文本（字符串）。{@code shadow = false}。 */
    public static void drawString(GuiGraphics gg, Font font, String text, int x, int y, int color) {
        gg.drawString(font, text, x, y, color, false);
    }

    /** 界面用水平居中无阴影文本（字符串）。{@code centerX} 是中心点。 */
    public static void drawCenteredString(GuiGraphics gg, Font font, String text, int centerX, int y, int color) {
        gg.drawString(font, text, centerX - font.width(text) / 2, y, color, false);
    }

    /** 界面用水平居中无阴影文本（组件）。{@code centerX} 是中心点。 */
    public static void drawCenteredString(GuiGraphics gg, Font font, Component text, int centerX, int y, int color) {
        drawCenteredString(gg, font, text.getString(), centerX, y, color);
    }

    // ------------------------------------------------------------------
    // 通用工具（0.5.1Beta：此前在多个界面里各抄一份）
    // ------------------------------------------------------------------

    /** 点是否落在矩形内（左闭右开）。所有界面的命中判定统一走这里。 */
    public static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** 按字符数截断（超长补省略号；不依赖字体度量）。 */
    public static String truncateChar(String s, int maxChars) {
        if (s == null) {
            return "";
        }
        return s.length() <= maxChars ? s : s.substring(0, Math.max(0, maxChars));
    }

    /** 按像素宽度截断（超长先留出省略号宽度再截，末尾补“…”）。 */
    public static String truncatePx(Font font, String s, int maxPx) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        return font.width(s) <= maxPx ? s : font.plainSubstrByWidth(s, Math.max(0, maxPx - 4)) + "…";
    }

    /**
     * 货币类型显示名（{@code scoreboard}/{@code vault}/{@code playerpoints}/{@code nexus}
     * 用翻译键，其余按物品货币）。
     *
     * @param currencyType 服务端同步的货币类型；{@code null} 由调用方自行决定默认值
     */
    public static String currencyLabel(@Nullable String currencyType) {
        if (currencyType == null) {
            return "";
        }
        if ("scoreboard".equals(currencyType) || "vault".equals(currencyType)
                || "playerpoints".equals(currencyType) || "nexus".equals(currencyType)) {
            return Component.translatable("gui.dn.currency." + currencyType).getString();
        }
        return Component.translatable("gui.dn.currency.item").getString();
    }

    // ------------------------------------------------------------------
    // 滚动条
    // ------------------------------------------------------------------

    /** 滚动条轨道底。 */
    private static final int SCROLL_TRACK = DnTokens.SCROLL_TRACK;
    /** 滚动条滑块（常态）。 */
    private static final int SCROLL_THUMB = DnTokens.SCROLL_THUMB;
    /** 滚动条滑块（拖拽中）。 */
    private static final int SCROLL_THUMB_DRAG = DnTokens.SCROLL_THUMB_DRAG;

    /** 滑块高度：按可视 / 内容比例缩放，并保证不小于 {@code minH}。 */
    public static int thumbHeight(int viewH, int contentH, int minH) {
        return Math.min(viewH, Math.max(minH, viewH * viewH / Math.max(viewH, contentH)));
    }

    /** 滑块纵向位置：按滚动进度在轨道内线性插值。 */
    public static int thumbY(int top, int viewH, int thumbH, int offset, int max) {
        return top + (max == 0 ? 0
                : (int) Math.round((double) offset / (double) max * (double) (viewH - thumbH)));
    }

    /** 绘制滚动条（轨道 + 滑块）。调用方负责在无滚动余量时提前返回。 */
    public static void drawScrollbar(GuiGraphics gg, int x, int y0, int y1,
                                     int thumbY, int thumbH, boolean dragging) {
        gg.fill(x, y0, x + 4, y1, SCROLL_TRACK);
        gg.fill(x, thumbY, x + 4, thumbY + thumbH, dragging ? SCROLL_THUMB_DRAG : SCROLL_THUMB);
    }
}
