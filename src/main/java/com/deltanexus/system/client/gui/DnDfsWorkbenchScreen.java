package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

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
 * DFS 联动配置页（B12-B，用户 m14724 第 3 条：移除 ModularUI；0.6.23 反馈 21 并入 dfs_link 四个开关）。
 *
 * <p><b>它是什么</b>：上半是改枪台兑换规则四个字段——总开关、兑换比（降 1 步换多少点）、
 * 最多降低百分比、最多提升百分比；下半是「三角联结」四个开关——搜打撤战局、接管可进入地区、
 * 禁用 DFS 特勤处界面、换角色不需浮木。配置权威在服务端的 {@code dfs_workbench.json} 与
 * {@code dfs_link.json}，本界面读 {@link ClientDfsWorkbenchState}、
 * 发 {@link C2SSetDfsWorkbenchConfigPacket}（八个字段一次全传）。</p>
 *
 * <p><b>★ 开关改动立即提交，数字改动要按「保存」</b>：开关是布尔，玩家点一下心里就当它已经生效；
 * 数字是连续量，边敲边发会把中间态（{@code "1"} 打到一半的 {@code "-"}）当成配置写进去。</p>
 *
 * <p><b>「恢复原版」不是清空</b>：它把改枪台四个值写成 DFS 自己的出厂语义
 * （关总开关 / 兑换比 2 / 最多降低 75% / 提升沿用原公式 {@code -2}），并立刻提交；
 * 下半的联动开关保持不变。</p>
 */
public class DnDfsWorkbenchScreen extends Screen implements DnScreenFeedback {

    // ================================================================ 几何

    private static final int PANEL_W = 360;
    private static final int PANEL_H = 300;
    private static final int PAD = 8;
    private static final int ROW_H = 20;
    private static final int LABEL_W = 120;
    private static final int FIELD_W = 120;
    private static final int FIELD_H = 16;
    private static final int TOGGLE_SIZE = 14;
    private static final int BTN_H = 18;
    private static final int STATUS_H = 16;

    /** 总开关行顶（相对面板）。 */
    private static final int TOGGLE_TOP = 46;

    /** 第一个数字行的顶（相对面板）。 */
    private static final int FIRST_ROW_TOP = 66;

    /** 联动分区标题的顶（相对面板）。 */
    private static final int LINK_TITLE_TOP = 132;

    /** 第一个联动开关行的顶（相对面板），之后每行 +ROW_H。 */
    private static final int LINK_TOP = 152;

    /** 联动开关顺序与 {@link #LINK_KEYS} 下标一致。 */
    private static final String[] LINK_KEYS = {
            "msg.dn.config.dfs.link.raid",
            "msg.dn.config.dfs.link.home",
            "msg.dn.config.dfs.link.special",
            "msg.dn.config.dfs.link.reselect",
    };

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
    /** 30 期：窄 / 矮窗口下整块面板等比缩小（1.0 = 原尺寸），避免 360×300 面板溢出。 */
    private float uiScale = 1.0F;
    private float originX;
    private float originY;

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
        // 30 期：屏幕比 360×300 小时整体缩小（下限 0.35），否则原样居中。
        uiScale = Math.max(0.35F, Math.min(1.0F,
                Math.min((width - 8.0F) / PANEL_W, (height - 8.0F) / PANEL_H)));
        int vw = Math.round(this.width / uiScale);
        int vh = Math.round(this.height / uiScale);
        originX = (this.width - vw * uiScale) / 2.0F;
        originY = (this.height - vh * uiScale) / 2.0F;
        this.panelX = (vw - PANEL_W) / 2;
        this.panelY = (vh - PANEL_H) / 2;
        this.rebuild();
    }

    private int toScreenX(double localX) {
        return (int) Math.floor(originX + localX * uiScale);
    }

    private int toScreenY(double localY) {
        return (int) Math.floor(originY + localY * uiScale);
    }

    private double localX(double mouseX) {
        return (mouseX - originX) / uiScale;
    }

    private double localY(double mouseY) {
        return (mouseY - originY) / uiScale;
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
        // 30 期：窗口缩放 / 服务端回包重建输入框时保留玩家已有输入（可能是正在敲的中间态）；
        // 只有原本没有输入框时才从快照取值。
        String[] keep = new String[3];
        for (int i = 0; i < Math.min(3, this.boxes.size()); i++) {
            keep[i] = this.boxes.get(i).getValue();
        }
        this.clearWidgets();
        this.boxes.clear();
        String[] defaults = {
                fmt(ClientDfsWorkbenchState.exchangeGain()),
                fmt(ClientDfsWorkbenchState.sacrificePercent()),
                fmt(ClientDfsWorkbenchState.improvePercent()),
        };
        for (int i = 0; i < 3; i++) {
            this.addNumberBox(keep[i] != null ? keep[i] : defaults[i], this.rowY(i));
        }
    }

    private void addNumberBox(String value, int y) {
        EditBox box = new EditBox(this.font,
                this.toScreenX(this.panelX + PAD + LABEL_W), this.toScreenY(y),
                Math.max(24, (int) Math.round((FIELD_W - 4) * uiScale)),
                Math.max(9, (int) Math.round((FIELD_H - 4) * uiScale)),
                Component.literal(value));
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

    private int linkRowY(int index) {
        return this.panelY + LINK_TOP + index * ROW_H;
    }

    /** 第 {@code index} 个联动开关的当前服务端快照值。 */
    private static boolean linkValue(int index) {
        return switch (index) {
            case 0 -> ClientDfsWorkbenchState.raidEnabled();
            case 1 -> ClientDfsWorkbenchState.homeTakeover();
            case 2 -> ClientDfsWorkbenchState.specialOpsDisabled();
            default -> ClientDfsWorkbenchState.unlimitedReselect();
        };
    }

    // ================================================================ 渲染

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        gg.fill(0, 0, this.width, this.height, DnTokens.GLASS_SCRIM);
        int mx = (int) Math.floor(this.localX(mouseX));
        int my = (int) Math.floor(this.localY(mouseY));
        gg.pose().pushPose();
        gg.pose().translate(originX, originY, 0);
        gg.pose().scale(uiScale, uiScale, 1.0F);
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

        // ---- 改枪台总开关（改动立即提交）
        int toggleY = this.panelY + TOGGLE_TOP;
        boolean enabled = ClientDfsWorkbenchState.enabled();
        boolean toggleHover = DnConfigChrome.inRect(mx, my,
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

        // ---- 联动开关分区（dfs_link.json，改动立即提交）
        gg.drawString(this.font, Component.translatable("msg.dn.config.dfs.link_title"),
                this.panelX + PAD, this.panelY + LINK_TITLE_TOP,
                DnTokens.GLASS_TEXT_SECONDARY, false);
        for (int i = 0; i < LINK_KEYS.length; i++) {
            int linkY = this.linkRowY(i);
            boolean on = linkValue(i);
            boolean hover = DnConfigChrome.inRect(mx, my,
                    this.panelX + PAD, linkY, LABEL_W + 20, FIELD_H);
            DnConfigChrome.toggle(gg, this.panelX + PAD, linkY, TOGGLE_SIZE, on, hover);
            gg.drawString(this.font, Component.translatable(LINK_KEYS[i]),
                    this.panelX + PAD + TOGGLE_SIZE + 6,
                    linkY + (TOGGLE_SIZE - this.font.lineHeight) / 2 + 1,
                    DnTokens.GLASS_TEXT, false);
        }

        // ---- 按钮行
        int btnY = this.panelY + PANEL_H - STATUS_H - BTN_H - PAD;
        int btnX = this.panelX + PAD;
        boolean editable = ClientDfsWorkbenchState.editable();
        DnConfigChrome.glassButton(gg, this.font, btnX, btnY, 72, BTN_H,
                Component.translatable("msg.dn.config.dfs.save"),
                DnConfigChrome.inRect(mx, my, btnX, btnY, 72, BTN_H), editable);
        DnConfigChrome.glassButton(gg, this.font, btnX + 78, btnY, 96, BTN_H,
                Component.translatable("msg.dn.config.dfs.vanilla"),
                DnConfigChrome.inRect(mx, my, btnX + 78, btnY, 96, BTN_H), editable);

        if (!this.statusText.isEmpty()) {
            gg.drawString(this.font,
                    DnConfigChrome.ellipsize(this.font, this.statusText, PANEL_W - PAD * 2),
                    this.panelX + PAD, this.panelY + PANEL_H - STATUS_H + 2, DnTokens.GLASS_TEXT_SECONDARY, false);
        }
        gg.pose().popPose();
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
        double lx = this.localX(mouseX);
        double ly = this.localY(mouseY);
        if (!ClientDfsWorkbenchState.editable()) {
            // 无 OP2 时界面只读，连开关都不翻（旧版同样只读）。
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int toggleY = this.panelY + TOGGLE_TOP;
        if (DnConfigChrome.inRect(lx, ly, this.panelX + PAD, toggleY, LABEL_W + 20, FIELD_H)) {
            this.sendWith(enabled -> !enabled, links -> links);
            return true;
        }
        // 联动四个开关：点哪个翻哪个，其余保持当前快照值。
        for (int i = 0; i < LINK_KEYS.length; i++) {
            int linkY = this.linkRowY(i);
            if (DnConfigChrome.inRect(lx, ly, this.panelX + PAD, linkY, LABEL_W + 20, FIELD_H)) {
                final int index = i;
                this.sendWith(enabled -> enabled, links -> flip(links, index));
                return true;
            }
        }
        int btnY = this.panelY + PANEL_H - STATUS_H - BTN_H - PAD;
        int btnX = this.panelX + PAD;
        if (DnConfigChrome.inRect(lx, ly, btnX, btnY, 72, BTN_H)) {
            this.sendWith(enabled -> enabled, links -> links);
            return true;
        }
        if (DnConfigChrome.inRect(lx, ly, btnX + 78, btnY, 96, BTN_H)) {
            this.send(false, VANILLA_GAIN, VANILLA_SACRIFICE, VANILLA_IMPROVE, this.linkFlags());
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** 当前四个联动开关的数组（顺序同 {@link #LINK_KEYS}）。 */
    private boolean[] linkFlags() {
        return new boolean[] {
                ClientDfsWorkbenchState.raidEnabled(),
                ClientDfsWorkbenchState.homeTakeover(),
                ClientDfsWorkbenchState.specialOpsDisabled(),
                ClientDfsWorkbenchState.unlimitedReselect(),
        };
    }

    private static boolean[] flip(boolean[] links, int index) {
        boolean[] next = links.clone();
        next[index] = !next[index];
        return next;
    }

    /**
     * 提交一份配置：改枪台总开关可按 {@code enabledFn} 翻转，联动开关可按 {@code linksFn} 修改，
     * 三个数字取当前输入框文本。
     */
    private void sendWith(BooleanToggle enabledFn, LinkToggle linksFn) {
        this.send(enabledFn.applyAsBoolean(ClientDfsWorkbenchState.enabled()),
                this.text(0), this.text(1), this.text(2),
                linksFn.apply(this.linkFlags()));
    }

    /** 改枪台总开关的翻转函数（{@code java.util.function} 没有 BooleanUnaryOperator，自定义一个）。 */
    @FunctionalInterface
    private interface BooleanToggle {
        boolean applyAsBoolean(boolean value);
    }

    /** 联动开关数组的翻转函数。 */
    @FunctionalInterface
    private interface LinkToggle {
        boolean[] apply(boolean[] links);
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
    private void send(boolean enabled, String gain, String sacrifice, String improve, boolean[] links) {
        if (!ClientDfsWorkbenchState.editable()) {
            this.statusText = Component.translatable("msg.dn.dfs.workbench.no_permission").getString();
            return;
        }
        boolean[] safe = links == null || links.length < 4 ? this.linkFlags() : links;
        PacketHandler.sendToServer(new C2SSetDfsWorkbenchConfigPacket(
                enabled, parse(gain, 2.0D), parse(sacrifice, 75.0D), parse(improve, -2.0D),
                safe[0], safe[1], safe[2], safe[3]));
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
