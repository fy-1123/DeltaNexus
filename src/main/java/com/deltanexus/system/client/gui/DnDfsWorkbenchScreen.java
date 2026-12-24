package com.deltanexus.system.client.gui;

import java.util.ArrayList;
import java.util.List;

import com.deltanexus.system.client.dfs.ClientDfsWorkbenchState;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SSetDfsWorkbenchConfigPacket;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * DFS 改枪台兑换规则配置页（B12-B，用户 m14724 第 3 条：移除 ModularUI）。
 *
 * <p><b>它是什么</b>：四个字段——总开关、兑换比（降 1 步换多少点）、最多降低百分比、最多提升百分比。
 * 配置权威在服务端的 {@code dfs_workbench.json}，本界面读 {@link ClientDfsWorkbenchState}、
 * 发 {@link C2SSetDfsWorkbenchConfigPacket}。</p>
 *
 * <p><b>★ 开关改动立即提交，数字改动要按「保存」</b>：这是照旧版
 * （{@code DfsWorkbenchConfigScreen}）的行为刻意保留的——开关是布尔，玩家点一下心里就当它已经生效，
 * 若还要求再点保存，很容易出现「开了但没保存」的错觉；数字是连续量，边敲边发会把中间态
 * （{@code "1"} 打到一半的 {@code "-"}）当成配置写进去。</p>
 *
 * <p><b>「恢复原版」不是清空</b>：它把四个值写成 DFS 自己的出厂语义
 * （关总开关 / 兑换比 2 / 最多降低 75% / 提升沿用原公式 {@code -2}），并立刻提交。
 * 这三个数字是 DFS 原版行为，不是我们编的默认值。</p>
 */
public class DnDfsWorkbenchScreen extends Screen implements DnScreenFeedback {

    // ================================================================ 几何

    private static final int PANEL_W = 360;
    private static final int PANEL_H = 200;
    private static final int PAD = 8;
    private static final int ROW_H = 20;
    private static final int LABEL_W = 120;
    private static final int FIELD_W = 120;
    private static final int FIELD_H = 16;
    private static final int TOGGLE_SIZE = 14;
    private static final int BTN_H = 18;
    private static final int STATUS_H = 16;

    /** 开关行顶（相对面板）。 */
    private static final int TOGGLE_TOP = 40;

    /** 第一个数字行的顶（相对面板）。 */
    private static final int FIRST_ROW_TOP = 60;

    /** DFS 原版行为：降 1 步换 2 点、最多降 75%、提升沿用原公式（-2 表示走原版公式）。 */
    private static final String VANILLA_GAIN = "2";
    private static final String VANILLA_SACRIFICE = "75";
    private static final String VANILLA_IMPROVE = "-2";

    // ================================================================ 状态

    /** 三个数字输入框，顺序：兑换比 / 最多降低 / 最多提升（与 {@link #text(int)} 的下标一致）。 */
    private final List<EditBox> boxes = new ArrayList<>();

    private int panelX;
    private int panelY;
    private String statusText = "";
    private int renderedVersion = -1;

    public DnDfsWorkbenchScreen() {
        super(Component.translatable("msg.dn.config.dfs.title"));
    }

    /** 打开本界面（唯一入口，{@code ClientConfigCommand} 调它）。 */
    public static void open() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        minecraft.setScreen(new DnDfsWorkbenchScreen());
    }

    // ================================================================ 生命周期

    @Override
    protected void init() {
        super.init();
        this.panelX = (this.width - PANEL_W) / 2;
        this.panelY = (this.height - PANEL_H) / 2;
        this.rebuild();
    }

    @Override
    public void tick() {
        super.tick();
        if (ClientDfsWorkbenchState.version() != this.renderedVersion) {
            this.renderedVersion = ClientDfsWorkbenchState.version();
            // 服务端回包后把输入框刷成磁盘真值（不做本地乐观更新，与旧版一致）。
            this.rebuild();
        }
    }

    /**
     * 重建三个输入框。
     *
     * <p>每次都整批重建而不是「改已有框的值」：{@code EditBox} 没有「静默更新」的入口，
     * 用 {@code setValue} 会把光标弹到行首、打断正在输入的人。界面只在收到服务端快照时重建，
     * 玩家没在敲字，重建是无感的。</p>
     */
    private void rebuild() {
        this.clearWidgets();
        this.boxes.clear();
        this.addNumberBox(fmt(ClientDfsWorkbenchState.exchangeGain()), this.rowY(0));
        this.addNumberBox(fmt(ClientDfsWorkbenchState.sacrificePercent()), this.rowY(1));
        this.addNumberBox(fmt(ClientDfsWorkbenchState.improvePercent()), this.rowY(2));
    }

    private void addNumberBox(String value, int y) {
        EditBox box = new EditBox(this.font, this.panelX + PAD + LABEL_W, y,
                FIELD_W - 4, FIELD_H - 4, Component.literal(value));
        box.setMaxLength(16);
        // 只挡明显非法的字符；真正的范围夹取在服务端（与旧版 setPattern 的宽松口径一致）。
        box.setFilter(s -> s.matches("-?[0-9]*\\.?[0-9]*"));
        box.setValue(value);
        box.setBordered(false);
        box.setTextColor(DnTokens.GLASS_TEXT);
        this.addRenderableWidget(box);
        this.boxes.add(box);
    }

    private int rowY(int index) {
        return this.panelY + FIRST_ROW_TOP + index * ROW_H;
    }

    // ================================================================ 渲染

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        gg.fill(0, 0, this.width, this.height, DnTokens.GLASS_SCRIM);
        DnConfigChrome.glassPanel(gg, this.panelX, this.panelY, PANEL_W, PANEL_H);
        DnConfigChrome.glassHeader(gg, this.panelX, this.panelY, PANEL_W, DnConfigChrome.HEADER_BAR_H);
        DnConfigChrome.glassTitle(gg, this.font, this.panelX, this.panelY, PANEL_W,
                DnConfigChrome.HEADER_BAR_H, Component.translatable("msg.dn.config.dfs.title"));

        int y = this.panelY + DnConfigChrome.HEADER_BAR_H + 4;
        Component hint = ClientDfsWorkbenchState.dfsLoaded()
                ? Component.translatable("msg.dn.config.dfs.hint")
                : Component.translatable("msg.dn.config.dfs.dfs_missing");
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, hint.getString(), PANEL_W - PAD * 2),
                this.panelX + PAD, y, DnTokens.GLASS_TEXT_SECONDARY, false);

        // ---- 总开关（改动立即提交）
        int toggleY = this.panelY + TOGGLE_TOP;
        boolean enabled = ClientDfsWorkbenchState.enabled();
        boolean toggleHover = DnConfigChrome.inRect(mouseX, mouseY,
                this.panelX + PAD, toggleY, LABEL_W + 20, FIELD_H);
        DnConfigChrome.toggle(gg, this.panelX + PAD, toggleY, TOGGLE_SIZE, enabled, toggleHover);
        gg.drawString(this.font, Component.translatable("msg.dn.config.dfs.enabled"),
                this.panelX + PAD + TOGGLE_SIZE + 6,
                toggleY + (TOGGLE_SIZE - this.font.lineHeight) / 2 + 1,
                DnTokens.GLASS_TEXT, false);

        // ---- 三个数字字段的标签 + 输入框底（输入框本体由 EditBox 自己画）
        this.drawNumberRow(gg, 0, "msg.dn.config.dfs.gain");
        this.drawNumberRow(gg, 1, "msg.dn.config.dfs.sacrifice");
        this.drawNumberRow(gg, 2, "msg.dn.config.dfs.improve");

        // ---- 按钮行
        int btnY = this.panelY + PANEL_H - STATUS_H - BTN_H - PAD;
        int btnX = this.panelX + PAD;
        boolean editable = ClientDfsWorkbenchState.editable();
        DnConfigChrome.glassButton(gg, this.font, btnX, btnY, 72, BTN_H,
                Component.translatable("msg.dn.config.dfs.save"),
                DnConfigChrome.inRect(mouseX, mouseY, btnX, btnY, 72, BTN_H), editable);
        DnConfigChrome.glassButton(gg, this.font, btnX + 78, btnY, 96, BTN_H,
                Component.translatable("msg.dn.config.dfs.vanilla"),
                DnConfigChrome.inRect(mouseX, mouseY, btnX + 78, btnY, 96, BTN_H), editable);

        if (!this.statusText.isEmpty()) {
            gg.drawString(this.font,
                    DnConfigChrome.ellipsize(this.font, this.statusText, PANEL_W - PAD * 2),
                    this.panelX + PAD, this.panelY + PANEL_H - STATUS_H + 2, DnTokens.GLASS_TEXT_SECONDARY, false);
        }
        super.render(gg, mouseX, mouseY, partialTick);
    }

    private void drawNumberRow(GuiGraphics gg, int index, String labelKey) {
        int y = this.rowY(index);
        gg.drawString(this.font, Component.translatable(labelKey),
                this.panelX + PAD, y + (FIELD_H - this.font.lineHeight) / 2 + 1,
                DnTokens.GLASS_TEXT_SECONDARY, false);
        int bx = this.panelX + PAD + LABEL_W;
        gg.fill(bx, y, bx + FIELD_W, y + FIELD_H, DnTokens.GLASS_CARD);
        gg.renderOutline(bx, y, FIELD_W, FIELD_H, DnTokens.GLASS_EDGE);
    }

    // ================================================================ 输入

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (!ClientDfsWorkbenchState.editable()) {
            // 无 OP2 时界面只读，连开关都不翻（旧版同样只读）。
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int toggleY = this.panelY + TOGGLE_TOP;
        if (DnConfigChrome.inRect(mouseX, mouseY, this.panelX + PAD, toggleY, LABEL_W + 20, FIELD_H)) {
            this.send(!ClientDfsWorkbenchState.enabled(), this.text(0), this.text(1), this.text(2));
            return true;
        }
        int btnY = this.panelY + PANEL_H - STATUS_H - BTN_H - PAD;
        int btnX = this.panelX + PAD;
        if (DnConfigChrome.inRect(mouseX, mouseY, btnX, btnY, 72, BTN_H)) {
            this.send(ClientDfsWorkbenchState.enabled(), this.text(0), this.text(1), this.text(2));
            return true;
        }
        if (DnConfigChrome.inRect(mouseX, mouseY, btnX + 78, btnY, 96, BTN_H)) {
            this.send(false, VANILLA_GAIN, VANILLA_SACRIFICE, VANILLA_IMPROVE);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** 取第 {@code index} 个输入框的文本（越界返回空串）。 */
    private String text(int index) {
        if (index < 0 || index >= this.boxes.size()) {
            return "";
        }
        return this.boxes.get(index).getValue();
    }

    /**
     * 提交一份配置。
     *
     * <p>解析失败一律回落到 DFS 原版默认值（{@code 2 / 75 / -2}），与旧版
     * {@code DfsWorkbenchConfigScreen.parse} 一致——服务端还会再夹一次范围。</p>
     */
    private void send(boolean enabled, String gain, String sacrifice, String improve) {
        if (!ClientDfsWorkbenchState.editable()) {
            this.statusText = Component.translatable("msg.dn.dfs.workbench.no_permission").getString();
            return;
        }
        PacketHandler.sendToServer(new C2SSetDfsWorkbenchConfigPacket(
                enabled, parse(gain, 2.0D), parse(sacrifice, 75.0D), parse(improve, -2.0D)));
        this.statusText = Component.translatable("msg.dn.config.dfs.requesting").getString();
    }

    /** 空 / 非法 / 非有限一律回落 {@code fallback}。 */
    private static double parse(String raw, double fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            double value = Double.parseDouble(raw.trim());
            return Double.isFinite(value) ? value : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /** 整数不带小数点（{@code 2.0} → {@code 2}），否则原样输出。 */
    private static String fmt(double value) {
        if (value == Math.rint(value) && Math.abs(value) < 1.0E15D) {
            return Long.toString((long) Math.rint(value));
        }
        return Double.toString(value);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            DnHubScreen.open();
            return true;
        }
        for (EditBox box : this.boxes) {
            if (box.isFocused()) {
                return box.keyPressed(keyCode, scanCode, modifiers);
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        for (EditBox box : this.boxes) {
            if (box.isFocused()) {
                return box.charTyped(codePoint, modifiers);
            }
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
