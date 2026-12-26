package com.deltanexus.system.client.hud;

import com.deltanexus.system.client.gui.DnConfigChrome;
import com.deltanexus.system.client.gui.DnHubScreen;
import com.deltanexus.system.client.gui.DnTokens;
import com.deltanexus.system.client.gui.ExtractPromptOverlay;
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
 * 界面自绘（不用会被拉伸的 vanilla Button，白透玻璃画法见 {@link DnConfigChrome}），逐项编辑
 * {@link DnHudConfig}：</p>
 * <ul>
 *   <li>总开关 {unified}（只控制右上角战局面板）；</li>
 *   <li>锚点（左上/右上/左下/右下，点击循环）；</li>
 *   <li>像素偏移（方向键微调，±64 夹取）；</li>
 *   <li>面板宽度（左右点击减/加）；</li>
 *   <li>撤离点范围框 / 标记图标 / 撤离点内提示框三个开关；</li>
 *   <li>撤离点内提示框的位置偏移（X/Y）与缩放百分比（左右点击减/加），也可以直接拖动屏幕上的
 *       提示框预览来调整位置（0.6.23）；</li>
 *   <li>各 HUD 元素的独立开关。</li>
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

    /** 预览倒计时秒数（01:30）。 */
    private static final int PREVIEW_SECONDS = 90;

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
    /** 上一帧鼠标位置（屏幕绝对坐标），只给按钮悬停态用。 */
    private int hoverX = -1;
    private int hoverY = -1;

    /** 0.6.23：是否正在拖动提示框预览。 */
    private boolean draggingPrompt;
    private double dragGrabX;
    private double dragGrabY;

    @Override
    protected void init() {
        this.panelH = TITLE_H + 6 + ROW_H * (10 + HudElement.values().length) + FOOTER_H + PAD;
        this.panelX = (this.width - PANEL_W) / 2;
        this.panelY = (this.height - panelH) / 2;
        this.draggingPrompt = false;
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

        // 4) 偏移重置
        hits.add(new Hit(x, rowY, PANEL_W - 2 * x, ROW_H, () -> {
            config.setOffset(0, 0);
            config.save();
        }));
        rowY += ROW_H;

        // 5) 撤离点范围框开关（B11，用户 m08885 第 6 条）
        hits.add(new Hit(x, rowY, PANEL_W - 2 * x, ROW_H, () -> {
            config.setExtractShowRange(!config.extractShowRange());
            config.save();
        }));
        rowY += ROW_H;

        // 6) 标记图标开关（B11）
        hits.add(new Hit(x, rowY, PANEL_W - 2 * x, ROW_H, () -> {
            config.setExtractShowMarker(!config.extractShowMarker());
            config.save();
        }));
        rowY += ROW_H;

        // 7) 撤离点内提示框开关（0.6.21）
        hits.add(new Hit(x, rowY, PANEL_W - 2 * x, ROW_H, () -> {
            config.setExtractShowPrompt(!config.extractShowPrompt());
            config.save();
        }));
        rowY += ROW_H;

        // 8) 提示框 X 偏移 -/+
        hits.add(new Hit(x + 130, rowY, BTN_W, ROW_H, () -> {
            config.setExtractPromptOffset(config.extractPromptOffsetX() - 8, config.extractPromptOffsetY());
            config.save();
        }));
        hits.add(new Hit(x + 150, rowY, BTN_W, ROW_H, () -> {
            config.setExtractPromptOffset(config.extractPromptOffsetX() + 8, config.extractPromptOffsetY());
            config.save();
        }));
        rowY += ROW_H;

        // 9) 提示框 Y 偏移 -/+
        hits.add(new Hit(x + 130, rowY, BTN_W, ROW_H, () -> {
            config.setExtractPromptOffset(config.extractPromptOffsetX(), config.extractPromptOffsetY() - 8);
            config.save();
        }));
        hits.add(new Hit(x + 150, rowY, BTN_W, ROW_H, () -> {
            config.setExtractPromptOffset(config.extractPromptOffsetX(), config.extractPromptOffsetY() + 8);
            config.save();
        }));
        rowY += ROW_H;

        // 10) 提示框缩放 -/+
        hits.add(new Hit(x + 130, rowY, BTN_W, ROW_H, () -> {
            config.setExtractPromptScalePercent(config.extractPromptScalePercent() - 10);
            config.save();
        }));
        hits.add(new Hit(x + 150, rowY, BTN_W, ROW_H, () -> {
            config.setExtractPromptScalePercent(config.extractPromptScalePercent() + 10);
            config.save();
        }));
        rowY += ROW_H;

        // 11+) 元素开关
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
        this.hoverX = mouseX;
        this.hoverY = mouseY;
        // 全屏压暗 + 白透玻璃面板，避免编辑器后面的世界闪动干扰阅读。
        graphics.fill(0, 0, this.width, this.height, DnTokens.GLASS_SCRIM);
        DnConfigChrome.glassPanel(graphics, panelX, panelY, PANEL_W, panelH);
        DnConfigChrome.glassHeader(graphics, panelX, panelY, PANEL_W, TITLE_H);
        DnConfigChrome.glassTitle(graphics, this.font, panelX + 4, panelY, PANEL_W - 8, TITLE_H,
                Component.translatable("gui.dn.hud.title"));

        int rowY = panelY + TITLE_H + 6;
        int x = panelX + TEXT_LEFT;

        // 1) unified
        drawToggleRow(graphics, x, rowY, "gui.dn.hud.unified", config.unified());
        rowY += ROW_H;

        // 2) 锚点
        drawRow(graphics, x, rowY,
                Component.translatable("gui.dn.hud.anchor"),
                Component.translatable("gui.dn.hud.anchor." + config.anchor().id()),
                DnTokens.GLASS_TEXT);
        rowY += ROW_H;

        // 3) 数值行（右侧 - / + 框）
        drawStepper(graphics, x, rowY, "gui.dn.hud.panel_width", Integer.toString(config.panelWidth()));
        rowY += ROW_H;

        // 4) 偏移（方向键调整，点击行重置）
        drawRow(graphics, x, rowY,
                Component.translatable("gui.dn.hud.offset"),
                Component.literal(config.offsetX() + ", " + config.offsetY()),
                DnTokens.GLASS_TEXT);
        rowY += ROW_H;

        // 5) 撤离点范围框开关（B11）
        drawToggleRow(graphics, x, rowY, "gui.dn.hud.extract_range", config.extractShowRange());
        rowY += ROW_H;

        // 6) 标记图标开关（B11）
        drawToggleRow(graphics, x, rowY, "gui.dn.hud.extract_marker", config.extractShowMarker());
        rowY += ROW_H;

        // 7) 撤离点内提示框开关（0.6.21）
        drawToggleRow(graphics, x, rowY, "gui.dn.hud.extract_prompt", config.extractShowPrompt());
        rowY += ROW_H;

        // 8) 提示框 X 偏移
        drawStepper(graphics, x, rowY, "gui.dn.hud.prompt_offset_x",
                signedPx(config.extractPromptOffsetX()));
        rowY += ROW_H;

        // 9) 提示框 Y 偏移
        drawStepper(graphics, x, rowY, "gui.dn.hud.prompt_offset_y",
                signedPx(config.extractPromptOffsetY()));
        rowY += ROW_H;

        // 10) 提示框缩放
        drawStepper(graphics, x, rowY, "gui.dn.hud.prompt_scale",
                config.extractPromptScalePercent() + "%");
        rowY += ROW_H;

        // 11+) 元素开关
        for (HudElement element : HudElement.values()) {
            boolean on = config.enabled(element);
            drawRow(graphics, x, rowY,
                    Component.translatable(element.langKey()),
                    Component.translatable(on ? "gui.dn.hud.on" : "gui.dn.hud.off"),
                    on ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT_FAINT);
            rowY += ROW_H;
        }

        graphics.drawString(this.font, Component.translatable("gui.dn.hud.footer"),
                panelX + PAD, panelY + panelH - FOOTER_H,
                DnTokens.GLASS_TEXT_FAINT, false);
        // 0.6.23：提示框预览（可拖动；画在面板之上，避免被面板挡住）
        ExtractPromptOverlay.renderPreview(graphics, this.width, this.height, config, PREVIEW_SECONDS);
    }

    private static String signedPx(int value) {
        return value > 0 ? "+" + value + " px" : value + " px";
    }

    private void drawToggleRow(GuiGraphics graphics, int x, int y, String labelKey, boolean on) {
        drawRow(graphics, x, y,
                Component.translatable(labelKey),
                Component.translatable(on ? "gui.dn.hud.on" : "gui.dn.hud.off"),
                on ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT_FAINT);
    }

    private void drawRow(GuiGraphics graphics, int x, int y, Component label, Component value,
                         int valueColor) {
        graphics.drawString(this.font, label, x, y + 4, DnTokens.GLASS_TEXT, false);
        int valueWidth = this.font.width(value);
        graphics.drawString(this.font, value,
                panelX + PANEL_W - TEXT_LEFT - valueWidth, y + 4, valueColor, false);
    }

    private void drawStepper(GuiGraphics graphics, int x, int y, String labelKey, String value) {
        graphics.drawString(this.font, Component.translatable(labelKey), x, y + 4,
                DnTokens.GLASS_TEXT, false);
        int minusX = panelX + TEXT_LEFT + 130;
        DnConfigChrome.glassButton(graphics, this.font, minusX - 2, y, BTN_W, ROW_H,
                Component.literal("-"),
                DnConfigChrome.inRect(hoverX, hoverY, minusX - 2, y, BTN_W, ROW_H), true);
        int plusX = panelX + TEXT_LEFT + 150;
        DnConfigChrome.glassButton(graphics, this.font, plusX - 2, y, BTN_W, ROW_H,
                Component.literal("+"),
                DnConfigChrome.inRect(hoverX, hoverY, plusX - 2, y, BTN_W, ROW_H), true);
        int valueWidth = this.font.width(value);
        graphics.drawString(this.font, value,
                panelX + PANEL_W - TEXT_LEFT - valueWidth, y + 4, DnTokens.GLASS_ACCENT, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && ExtractPromptOverlay.hitTest(mouseX, mouseY, this.width, this.height, config)) {
            // 0.6.23：按住提示框预览开始拖动
            this.draggingPrompt = true;
            this.dragGrabX = mouseX - ExtractPromptOverlay.leftOf(this.width, config);
            this.dragGrabY = mouseY - ExtractPromptOverlay.topOf(this.height, config);
            return true;
        }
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
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingPrompt && button == 0) {
            ExtractPromptOverlay.moveBoxTo(config, this.width, this.height,
                    mouseX - dragGrabX, mouseY - dragGrabY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.draggingPrompt && button == 0) {
            this.draggingPrompt = false;
            config.save();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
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
        DnHubScreen.open();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
