package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SMapConfigActionPacket;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.regex.Pattern;

/**
 * 新建地图（B12-F）：id / 名称 / 维度三个输入。
 *
 * <p>创建成功后回到 {@link MapConfigScreen} 并尽量选中新卡片；真正的建盘由服务端
 * {@code MapConfigService.create} 完成（写出厂默认 JSON 再改名称/维度）。</p>
 *
 * <p>用户 m00932：整个面板按屏幕大小缩放，避免超出；输入框同一时间只允许一个聚焦；
 * 视觉改成 TACZ-CS 风格的白透玻璃。</p>
 */
public class MapCreateScreen extends Screen {

    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_-]{1,64}");
    private static final int PANEL_W = 360;
    private static final int PANEL_H = 190;

    private final MapConfigScreen parent;
    private EditBox idBox;
    private EditBox nameBox;
    private EditBox dimBox;
    private int panelX, panelY;
    private float uiScale = 1.0F;
    private float originX;
    private float originY;
    private String error = "";

    public MapCreateScreen(MapConfigScreen parent) {
        super(Component.translatableWithFallback("gui.dn.mapcfg.create.title", "新建地图"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        // 30 期：窗口缩放会重跑 init；先记下旧输入与焦点，重建后还原，避免打了一半的字被清空。
        String prevId = idBox == null ? "" : idBox.getValue();
        String prevName = nameBox == null ? "" : nameBox.getValue();
        String prevDim = dimBox == null ? "" : dimBox.getValue();
        boolean focusId = idBox != null && idBox.isFocused();
        boolean focusName = nameBox != null && nameBox.isFocused();
        boolean focusDim = dimBox != null && dimBox.isFocused();
        int cursorId = idBox == null ? 0 : idBox.getCursorPosition();
        int cursorName = nameBox == null ? 0 : nameBox.getCursorPosition();
        int cursorDim = dimBox == null ? 0 : dimBox.getCursorPosition();
        uiScale = Math.max(0.35F, Math.min(0.86F,
                Math.min((width - 8.0F) / PANEL_W, (height - 8.0F) / PANEL_H)));
        originX = (width - PANEL_W * uiScale) / 2.0F;
        originY = (height - PANEL_H * uiScale) / 2.0F;
        panelX = 0;
        panelY = 0;
        idBox = new EditBox(font, panelX + 12, panelY + 38, PANEL_W - 24, 18,
                Component.translatableWithFallback("gui.dn.mapcfg.create.id", "地图 id"));
        idBox.setMaxLength(64);
        idBox.setBordered(false);
        idBox.setTextColor(DnTokens.GLASS_TEXT);
        nameBox = new EditBox(font, panelX + 12, panelY + 78, PANEL_W - 24, 18,
                Component.translatableWithFallback("gui.dn.mapcfg.create.name", "显示名称"));
        nameBox.setMaxLength(64);
        nameBox.setBordered(false);
        nameBox.setTextColor(DnTokens.GLASS_TEXT);
        dimBox = new EditBox(font, panelX + 12, panelY + 118, PANEL_W - 24, 18,
                Component.translatableWithFallback("gui.dn.mapcfg.create.dimension", "维度 id"));
        dimBox.setMaxLength(96);
        dimBox.setValue(prevDim.isEmpty() ? "minecraft:overworld" : prevDim);
        dimBox.setBordered(false);
        dimBox.setTextColor(DnTokens.GLASS_TEXT);
        if (!prevId.isEmpty()) {
            idBox.setValue(prevId);
            idBox.setCursorPosition(cursorId);
        }
        if (!prevName.isEmpty()) {
            nameBox.setValue(prevName);
            nameBox.setCursorPosition(cursorName);
        }
        dimBox.setCursorPosition(Math.min(cursorDim, dimBox.getValue().length()));
        idBox.setFocused(focusId);
        nameBox.setFocused(focusName);
        dimBox.setFocused(focusDim);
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
                Component.translatableWithFallback("gui.dn.mapcfg.create.title", "新建地图"));

        gg.drawString(font, "id", panelX + 12, panelY + 26, DnTokens.GLASS_TEXT_SECONDARY, false);
        gg.drawString(font, Component.translatableWithFallback("gui.dn.mapcfg.create.name", "显示名称").getString(),
                panelX + 12, panelY + 66, DnTokens.GLASS_TEXT_SECONDARY, false);
        gg.drawString(font, Component.translatableWithFallback("gui.dn.mapcfg.create.dimension", "维度 id").getString(),
                panelX + 12, panelY + 106, DnTokens.GLASS_TEXT_SECONDARY, false);

        int bw = (PANEL_W - 36) / 2;
        boolean createHover = DnConfigChrome.inRect(mx, my, panelX + 12, panelY + 148, bw, 20);
        DnConfigChrome.glassButton(gg, font, panelX + 12, panelY + 148, bw, 20,
                Component.translatableWithFallback("gui.dn.mapcfg.create.confirm", "创建"), createHover, true);
        boolean cancelHover = DnConfigChrome.inRect(mx, my, panelX + 24 + bw, panelY + 148, bw, 20);
        DnConfigChrome.glassButton(gg, font, panelX + 24 + bw, panelY + 148, bw, 20,
                Component.translatableWithFallback("gui.dn.mapcfg.create.cancel", "取消"), cancelHover, true);
        if (!error.isEmpty()) {
            gg.drawString(font, DnConfigChrome.ellipsize(font, error, PANEL_W - 24),
                    panelX + 12, panelY + 174, DnTokens.GLASS_DANGER, false);
        }
        for (EditBox box : new EditBox[]{idBox, nameBox, dimBox}) {
            int bx = box.getX(), by = box.getY();
            gg.fill(bx - 2, by - 2, bx + box.getWidth() + 2, by + box.getHeight() + 2,
                    DnTokens.GLASS_BUTTON);
            gg.renderOutline(bx - 2, by - 2, box.getWidth() + 4, box.getHeight() + 4,
                    DnTokens.GLASS_EDGE);
            box.render(gg, (int) mx, (int) my, partialTick);
        }
        gg.pose().popPose();
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        for (EditBox box : new EditBox[]{idBox, nameBox, dimBox}) {
            if (box.isFocused() && box.charTyped(codePoint, modifiers)) {
                return true;
            }
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double lx = (mouseX - originX) / uiScale;
        double ly = (mouseY - originY) / uiScale;
        int bw = (PANEL_W - 36) / 2;
        if (DnConfigChrome.inRect(lx, ly, panelX + 12, panelY + 148, bw, 20)) {
            create();
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, panelX + 24 + bw, panelY + 148, bw, 20)) {
            onClose();
            return true;
        }
        for (EditBox box : new EditBox[]{idBox, nameBox, dimBox}) {
            box.setFocused(false);
        }
        for (EditBox box : new EditBox[]{idBox, nameBox, dimBox}) {
            if (box.mouseClicked(lx, ly, button)) {
                box.setFocused(true);
                return true;
            }
        }
        return super.mouseClicked(lx, ly, button);
    }

    private void create() {
        String id = idBox.getValue().trim().toLowerCase(java.util.Locale.ROOT);
        if (!ID_PATTERN.matcher(id).matches()) {
            error = Component.translatableWithFallback("gui.dn.mapcfg.create.bad_id",
                    "id 只能用小写字母、数字、下划线、连字符").getString();
            return;
        }
        String name = nameBox.getValue().trim();
        if (name.isEmpty()) {
            name = id;
        }
        String dim = dimBox.getValue().trim();
        if (dim.isEmpty()) {
            dim = "minecraft:overworld";
        }
        PacketHandler.sendToServer(new C2SMapConfigActionPacket("create", id, name, dim, false));
        parent.selectAfterCreate(id);
        onClose();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        for (EditBox box : new EditBox[]{idBox, nameBox, dimBox}) {
            if (box.isFocused() && box.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
