package com.deltanexus.system.client.hud;

import com.deltanexus.system.client.gui.DnTokens;
import com.deltanexus.system.client.gui.DnUiTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * W7 模块二：统一 HUD 布局编辑器（客户端界面，无服务端交互）。
 *
 * <p>入口：客户端命令 {@code /dn hud}，或按键 {@code key.dn.open_hud_editor}（默认不绑定）。
 * 界面自绘（不用会被拉伸的 vanilla Button，配色沿用 {@link DnUiTheme}），逐项编辑
 * {@link DnHudConfig}：</p>
 * <ul>
 *   <li>总开关 {unified}（只控制右上角战局面板）；</li>
 *   <li>锚点（左上/右上/左下/右下，点击循环）；</li>
 *   <li>像素偏移（方向键微调，±64 夹取；子弹等级小框也跟随它微调）；</li>
 *   <li>面板宽度、撤离点分页大小、自动翻页间隔（左右点击减/加）；</li>
 *   <li>三个元素（战局/撤离点/子弹等级）的独立开关。</li>
 * </ul>
 *
 * <p>关闭界面时自动写盘（展开格式，位置 {@code config/deltanexus/core/hud.json}），
 * 因此不需要额外的「保存」按钮。</p>
 */
public final class HudEditorScreen extends Screen {

    private static final int PANEL_W = 320;
    private static final int PAD = 8;
    private static final int ROW_H = 16;
    private static final int TITLE_H = 18;
    private static final int FOOTER_H = 14;
    private static final int BTN_W = 16;

    private static final int TEXT_LEFT = 12;

    private final DnHudConfig config = DnHudConfig.get();
    private final List<Hit> hits = new ArrayList<>();

    public HudEditorScreen() {
        super(Component.translatable("gui.dn.hud.title"));
    }

    /** 可点击区域（相对面板左上角）。 */
    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private int panelX;
    private int panelY;
    private int panelH;

    @Override
    protected void init() {
        this.panelH = TITLE_H + 6 + ROW_H * 13 + FOOTER_H + PAD;
        this.panelX = (this.width - PANEL_W) / 2;
        this.panelY = (this.height - panelH) / 2;
        rebuildHits();
    }

    private void rebuildHits() {
        hits.clear();
        int rowY = TITLE_H + 6;
        int x = TEXT_LEFT;

        // 1) unified 开关
        hits.add(new Hit(x, rowY, PANEL_W - 2 * x, ROW_H, () -> {
            config.setUnified(!config.unified());
            config.save();
        }));
        rowY += ROW_H;

        // 2) 锚点循环
        hits.add(new Hit(x, rowY, PANEL_W - 2 * x, ROW_H, () -> {
            config.setAnchor(config.anchor().next());
            config.save();
        }));
        rowY += ROW_H;

        // 3) 面板宽度 -/+
        hits.add(new Hit(x + 130, rowY, BTN_W, ROW_H, () -> {
            config.setPanelWidth(config.panelWidth() - 8);
            config.save();
        }));
        hits.add(new Hit(x + 150, rowY, BTN_W, ROW_H, () -> {
            config.setPanelWidth(config.panelWidth() + 8);
            config.save();
        }));
        rowY += ROW_H;

        // 4) 分页大小 -/+
        hits.add(new Hit(x + 130, rowY, BTN_W, ROW_H, () -> {
            config.setExtractPageSize(config.extractPageSize() - 1);
            config.save();
        }));
        hits.add(new Hit(x + 150, rowY, BTN_W, ROW_H, () -> {
            config.setExtractPageSize(config.extractPageSize() + 1);
            config.save();
        }));
        rowY += ROW_H;

        // 5) 翻页间隔 -/+
        hits.add(new Hit(x + 130, rowY, BTN_W, ROW_H, () -> {
            config.setExtractPageIntervalSeconds(config.extractPageIntervalSeconds() - 1);
            config.save();
        }));
        hits.add(new Hit(x + 150, rowY, BTN_W, ROW_H, () -> {
            config.setExtractPageIntervalSeconds(config.extractPageIntervalSeconds() + 1);
            config.save();
        }));
        rowY += ROW_H;

        // 6) 偏移重置
        hits.add(new Hit(x, rowY, PANEL_W - 2 * x, ROW_H, () -> {
            config.setOffset(0, 0);
            config.save();
        }));
        rowY += ROW_H;

        // 7) 撤离点方向箭头开关（B8-4）
        hits.add(new Hit(x, rowY, PANEL_W - 2 * x, ROW_H, () -> {
            config.setExtractShowArrow(!config.extractShowArrow());
            config.save();
        }));
        rowY += ROW_H;

        // 8) 撤离点距离开关（B8-4）
        hits.add(new Hit(x, rowY, PANEL_W - 2 * x, ROW_H, () -> {
            config.setExtractShowDistance(!config.extractShowDistance());
            config.save();
        }));
        rowY += ROW_H;

        // 9) 撤离点范围框开关（B11，用户 m08885 第 6 条）
        hits.add(new Hit(x, rowY, PANEL_W - 2 * x, ROW_H, () -> {
            config.setExtractShowRange(!config.extractShowRange());
            config.save();
        }));
        rowY += ROW_H;

        // 10) 标记图标开关（B11）
        hits.add(new Hit(x, rowY, PANEL_W - 2 * x, ROW_H, () -> {
            config.setExtractShowMarker(!config.extractShowMarker());
            config.save();
        }));
        rowY += ROW_H;

        // 11-13) 三个元素开关
        for (HudElement element : HudElement.values()) {
            HudElement target = element;
            hits.add(new Hit(x, rowY, PANEL_W - 2 * x, ROW_H, () -> {
                config.toggle(target);
                config.save();
            }));
            rowY += ROW_H;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // 全屏压暗 + 面板底色，避免编辑器后面的世界闪动干扰阅读。
        // ★ B12-D：压暗层改成 DnTokens 派生（与其它全屏自绘界面同一套遮罩）。
        graphics.fill(0, 0, this.width, this.height,
                DnTokens.withAlpha(DnTokens.BG_BASE, 0x88));
        DnUiTheme.drawPanelShell(graphics, panelX, panelY, PANEL_W, panelH);
        graphics.fill(panelX + 1, panelY + 1, panelX + PANEL_W - 1, panelY + TITLE_H,
                DnUiTheme.HEADER_BACKGROUND);
        DnUiTheme.drawStringWithShadow(graphics, this.font,
                Component.translatable("gui.dn.hud.title"),
                panelX + PAD, panelY + 5, DnUiTheme.SECTION_TEXT);

        int rowY = panelY + TITLE_H + 6;
        int x = panelX + TEXT_LEFT;

        // 1) unified
        drawRow(graphics, x, rowY,
                Component.translatable("gui.dn.hud.unified"),
                Component.translatable(config.unified() ? "gui.dn.hud.on" : "gui.dn.hud.off"),
                config.unified() ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_MUTED);
        rowY += ROW_H;

        // 2) 锚点
        drawRow(graphics, x, rowY,
                Component.translatable("gui.dn.hud.anchor"),
                Component.translatable("gui.dn.hud.anchor." + config.anchor().id()),
                DnUiTheme.TEXT_PRIMARY);
        rowY += ROW_H;

        // 3-5) 数值行（右侧 - / + 框）
        drawStepper(graphics, x, rowY, "gui.dn.hud.panel_width", Integer.toString(config.panelWidth()));
        rowY += ROW_H;
        drawStepper(graphics, x, rowY, "gui.dn.hud.page_size",
                Integer.toString(config.extractPageSize()));
        rowY += ROW_H;
        drawStepper(graphics, x, rowY, "gui.dn.hud.page_interval",
                Integer.toString(config.extractPageIntervalSeconds()) + "s");
        rowY += ROW_H;

        // 6) 偏移（方向键调整，点击行重置）
        drawRow(graphics, x, rowY,
                Component.translatable("gui.dn.hud.offset"),
                Component.literal(config.offsetX() + ", " + config.offsetY()),
                DnUiTheme.TEXT_PRIMARY);
        rowY += ROW_H;

        // 7-8) 撤离点行增强开关（B8-4：方向箭头 / 距离）
        boolean arrowOn = config.extractShowArrow();
        drawRow(graphics, x, rowY,
                Component.translatable("gui.dn.hud.extract_arrow"),
                Component.translatable(arrowOn ? "gui.dn.hud.on" : "gui.dn.hud.off"),
                arrowOn ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_MUTED);
        rowY += ROW_H;
        boolean distOn = config.extractShowDistance();
        drawRow(graphics, x, rowY,
                Component.translatable("gui.dn.hud.extract_distance"),
                Component.translatable(distOn ? "gui.dn.hud.on" : "gui.dn.hud.off"),
                distOn ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_MUTED);
        rowY += ROW_H;

        // 9-10) 撤离点范围框 / 标记图标开关（B11）
        boolean rangeOn = config.extractShowRange();
        drawRow(graphics, x, rowY,
                Component.translatable("gui.dn.hud.extract_range"),
                Component.translatable(rangeOn ? "gui.dn.hud.on" : "gui.dn.hud.off"),
                rangeOn ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_MUTED);
        rowY += ROW_H;
        boolean markerOn = config.extractShowMarker();
        drawRow(graphics, x, rowY,
                Component.translatable("gui.dn.hud.extract_marker"),
                Component.translatable(markerOn ? "gui.dn.hud.on" : "gui.dn.hud.off"),
                markerOn ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_MUTED);
        rowY += ROW_H;

        // 11-13) 元素开关（战局/撤离点/子弹等级）
        for (HudElement element : HudElement.values()) {
            boolean on = config.enabled(element);
            drawRow(graphics, x, rowY,
                    Component.translatable(element.langKey()),
                    Component.translatable(on ? "gui.dn.hud.on" : "gui.dn.hud.off"),
                    on ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_MUTED);
            rowY += ROW_H;
        }

        DnUiTheme.drawStringWithShadow(graphics, this.font,
                Component.translatable("gui.dn.hud.footer"),
                panelX + PAD, panelY + panelH - FOOTER_H,
                DnUiTheme.TEXT_MUTED);
    }

    private void drawRow(GuiGraphics graphics, int x, int y, Component label, Component value,
                         int valueColor) {
        DnUiTheme.drawStringWithShadow(graphics, this.font, label, x, y + 4, DnUiTheme.TEXT_PRIMARY);
        int valueWidth = this.font.width(value);
        DnUiTheme.drawStringWithShadow(graphics, this.font, value,
                panelX + PANEL_W - TEXT_LEFT - valueWidth, y + 4, valueColor);
    }

    private void drawStepper(GuiGraphics graphics, int x, int y, String labelKey, String value) {
        DnUiTheme.drawStringWithShadow(graphics, this.font,
                Component.translatable(labelKey), x, y + 4, DnUiTheme.TEXT_PRIMARY);
        int minusX = panelX + TEXT_LEFT + 130;
        DnUiTheme.drawSlotFrame(graphics, minusX - 2, y);
        DnUiTheme.drawStringWithShadow(graphics, this.font, "-", minusX + 5, y + 4, DnUiTheme.TEXT_PRIMARY);
        int plusX = panelX + TEXT_LEFT + 150;
        DnUiTheme.drawSlotFrame(graphics, plusX - 2, y);
        DnUiTheme.drawStringWithShadow(graphics, this.font, "+", plusX + 5, y + 4, DnUiTheme.TEXT_PRIMARY);
        int valueWidth = this.font.width(value);
        DnUiTheme.drawStringWithShadow(graphics, this.font, value,
                panelX + PANEL_W - TEXT_LEFT - valueWidth, y + 4, DnUiTheme.HOVER_BORDER);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            double relX = mouseX - panelX;
            double relY = mouseY - panelY;
            for (Hit hit : hits) {
                if (hit.contains(relX, relY)) {
                    hit.action().run();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        int step = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0 ? 8 : 1;
        switch (keyCode) {
            case GLFW.GLFW_KEY_LEFT -> {
                config.setOffset(config.offsetX() - step, config.offsetY());
                return true;
            }
            case GLFW.GLFW_KEY_RIGHT -> {
                config.setOffset(config.offsetX() + step, config.offsetY());
                return true;
            }
            case GLFW.GLFW_KEY_UP -> {
                config.setOffset(config.offsetX(), config.offsetY() - step);
                return true;
            }
            case GLFW.GLFW_KEY_DOWN -> {
                config.setOffset(config.offsetX(), config.offsetY() + step);
                return true;
            }
            default -> {
                return super.keyPressed(keyCode, scanCode, modifiers);
            }
        }
    }

    @Override
    public void onClose() {
        config.save();
        Minecraft.getInstance().setScreen(null);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
