package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import org.lwjgl.glfw.GLFW;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SToolSelectPacket;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 配置辅助物品选择界面里的「数值输入」子界面（28期反馈）。
 *
 * <p>撤离点的等待 / 开启 / 停留 / 倒计时、出现概率、每局最多次数不再只给固定档位或步进按钮，
 * 选中「自定义」类选项时弹本界面输入任意整数（只允许数字，范围由服务端选项 id 给定）。</p>
 *
 * <p>确认后回传 {@code field=value}（例如 {@code warmup=600} / {@code probability=35} /
 * {@code maxopens=5}），服务端校验并重推上一层菜单；Esc / 取消回到父选择界面。</p>
 */
public class ToolNumberInputScreen extends Screen {

    private static final int PANEL_W = 320;
    private static final int PANEL_H = 152;
    private static final int INPUT_MAX_LENGTH = 6;

    private final int kind;
    private final int hand;
    private final String field;
    private final String label;
    private final String current;
    private final int min;
    private final int max;
    private final Screen parent;

    private EditBox box;
    private int panelX;
    private int panelY;
    private float uiScale = 1.0F;
    private float originX;
    private float originY;
    private String error = "";

    /**
     * @param kind    当前选择的 kind（{@code KIND_EXTRACT_TIME} 等）
     * @param hand    手持槽位 ordinal
     * @param field   字段名（warmup / open / stay / round / probability / maxopens）
     * @param label   标题（选项的可读名）
     * @param current 当前值（填进输入框）
     * @param min     允许最小值
     * @param max     允许最大值
     * @param parent  取消后返回的界面
     */
    public ToolNumberInputScreen(int kind, int hand, String field, String label, String current,
                                 int min, int max, Screen parent) {
        super(Component.literal(label == null ? "" : label));
        this.kind = kind;
        this.hand = hand;
        this.field = field == null ? "" : field;
        this.label = label == null ? "" : label;
        this.current = current == null ? "" : current;
        this.min = min;
        this.max = max;
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        uiScale = Math.max(0.35F, Math.min(0.86F,
                Math.min((width - 8.0F) / PANEL_W, (height - 8.0F) / PANEL_H)));
        originX = (width - PANEL_W * uiScale) / 2.0F;
        originY = (height - PANEL_H * uiScale) / 2.0F;
        panelX = 0;
        panelY = 0;
        box = new EditBox(font, panelX + 12, panelY + 58, PANEL_W - 24, 18,
                Component.translatableWithFallback("gui.dn.tool.input.title", "输入数值"));
        box.setMaxLength(INPUT_MAX_LENGTH);
        box.setBordered(false);
        box.setTextColor(DnTokens.GLASS_TEXT);
        box.setFilter(text -> text.isEmpty()
                || (min < 0 ? text.matches("-?\\d*") : text.chars().allMatch(Character::isDigit)));
        box.setValue(current);
        box.setFocused(true);
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        renderBackground(gg);
        gg.fill(0, 0, width, height, DnTokens.GLASS_SCRIM);
        float mx = (mouseX - originX) / uiScale;
        float my = (mouseY - originY) / uiScale;
        gg.pose().pushPose();
        gg.pose().translate(originX, originY, 0);
        gg.pose().scale(uiScale, uiScale, 1);
        DnConfigChrome.glassPanel(gg, panelX, panelY, PANEL_W, PANEL_H);
        DnConfigChrome.glassHeader(gg, panelX, panelY, PANEL_W, DnConfigChrome.HEADER_BAR_H);
        DnConfigChrome.glassTitle(gg, font, panelX, panelY, PANEL_W, DnConfigChrome.HEADER_BAR_H,
                Component.literal(label));

        String curLine = Component.translatableWithFallback("gui.dn.tool.input.current",
                "当前值：%s", current).getString();
        gg.drawString(font, DnConfigChrome.ellipsize(font, curLine, PANEL_W - 24),
                panelX + 12, panelY + 30, DnTokens.GLASS_TEXT_SECONDARY, false);
        String rangeLine = Component.translatableWithFallback("gui.dn.tool.input.range",
                "有效范围：%s ~ %s", String.valueOf(min), String.valueOf(max)).getString();
        gg.drawString(font, DnConfigChrome.ellipsize(font, rangeLine, PANEL_W - 24),
                panelX + 12, panelY + 42, DnTokens.GLASS_TEXT_FAINT, false);

        if (box != null) {
            int bx = box.getX();
            int by = box.getY();
            gg.fill(bx - 2, by - 2, bx + box.getWidth() + 2, by + box.getHeight() + 2,
                    DnTokens.GLASS_BUTTON);
            gg.renderOutline(bx - 2, by - 2, box.getWidth() + 4, box.getHeight() + 4,
                    DnTokens.GLASS_EDGE);
            box.render(gg, (int) mx, (int) my, partialTick);
        }

        int bw = (PANEL_W - 36) / 2;
        int by = panelY + 92;
        boolean okHover = DnConfigChrome.inRect(mx, my, panelX + 12, by, bw, 20);
        DnConfigChrome.glassButton(gg, font, panelX + 12, by, bw, 20,
                Component.translatableWithFallback("gui.dn.tool.input.confirm", "确认"), okHover, true);
        boolean cancelHover = DnConfigChrome.inRect(mx, my, panelX + 24 + bw, by, bw, 20);
        DnConfigChrome.glassButton(gg, font, panelX + 24 + bw, by, bw, 20,
                Component.translatableWithFallback("gui.dn.tool.input.cancel", "取消"), cancelHover, true);

        String bottom = error.isEmpty()
                ? Component.translatableWithFallback("gui.dn.tool.input.hint",
                        "输入后按回车确认 · Esc 取消").getString()
                : error;
        int color = error.isEmpty() ? DnTokens.GLASS_TEXT_FAINT : DnTokens.GLASS_DANGER;
        gg.drawString(font, DnConfigChrome.ellipsize(font, bottom, PANEL_W - 24),
                panelX + 12, panelY + 126, color, false);
        gg.pose().popPose();
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (box != null && box.isFocused() && box.charTyped(codePoint, modifiers)) {
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            confirm();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (box != null && box.isFocused() && box.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        float mx = (float) ((mouseX - originX) / uiScale);
        float my = (float) ((mouseY - originY) / uiScale);
        int bw = (PANEL_W - 36) / 2;
        int by = panelY + 92;
        if (DnConfigChrome.inRect(mx, my, panelX + 12, by, bw, 20)) {
            confirm();
            return true;
        }
        if (DnConfigChrome.inRect(mx, my, panelX + 24 + bw, by, bw, 20)) {
            onClose();
            return true;
        }
        if (DnConfigChrome.inRect(mx, my, panelX, panelY, PANEL_W, PANEL_H)) {
            if (box != null) {
                box.mouseClicked(mx, my, button);
            }
            return true;
        }
        onClose();
        return true;
    }

    /** 校验并回传 {@code field=value}；成功后关掉本界面等服务端重推菜单。 */
    private void confirm() {
        if (box == null || field.isEmpty()) {
            error = invalidText();
            return;
        }
        int value;
        try {
            value = Integer.parseInt(box.getValue().trim());
        } catch (RuntimeException e) {
            error = invalidText();
            return;
        }
        if (value < min || value > max) {
            error = invalidText();
            return;
        }
        PacketHandler.sendToServer(new C2SToolSelectPacket(kind, hand, field + "=" + value));
        if (this.minecraft != null) {
            this.minecraft.setScreen(null);
        }
    }

    private String invalidText() {
        return Component.translatableWithFallback("gui.dn.tool.input.invalid",
                "请输入 %s ~ %s 之间的整数", String.valueOf(min), String.valueOf(max)).getString();
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(parent);
        }
    }
}
