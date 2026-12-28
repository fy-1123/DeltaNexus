package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import java.util.ArrayList;
import java.util.List;

import com.deltanexus.system.client.worldrule.ClientWorldRuleState;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldSystem;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SSetWorldRulePacket;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 游戏内世界功能开关页（B12-B，用户 m14724 第 3 条：移除 ModularUI）。
 *
 * <p><b>它是什么</b>：把 {@link WorldFeature} 的 15 位开关按
 * {@link WorldSystem} 分成「通用 / 搜打撤」两组列出来（B13-A 删爆破后只剩两组），点一下即时生效。
 * 配置权威在服务端的 {@code world_rules.json}，本界面只读 {@link ClientWorldRuleState} 的位图、
 * 只发 {@code C2SSetWorldRulePacket}。</p>
 *
 * <p><b>★ 分组只影响展示，不影响位序</b>：位图位序由 {@link WorldFeature} 的枚举序决定
 * （{@code 1L << feature.ordinal()}），本页的三组只是把同一个枚举按 {@code system()} 铺开。
 * 重排枚举会让所有已存的 {@code world_rules.json} 位图错位——这条在 {@code WorldFeature} 的
 * javadoc 里也写着，改之前先读那段。</p>
 *
 * <p><b>★ 为什么不用 schema 渲染器</b>：{@code CfgSchemas.worldRules()} 那一页是
 * 「读 {@code world_rules.json} 的原始字段」（含 version 与位图整数），面向的是「把文件编辑对」；
 * 而这一页面向的是「我想关掉交易」——直接给 15 个带人话名字的开关。
 * 两套入口指向同一份文件，但语义不同，B7 起就是这样分的，不要合并。</p>
 *
 * <p><b>乐观更新</b>：点开关时先本地翻位（界面立刻变），再发包；服务端回 {@code S2CWorldRulesPacket}
 * 会整体覆盖，所以失败时界面会自己弹回去。这样做的理由是开关是低频操作、延迟感知明显，
 * 而「翻错了被回包纠正」的代价远小于「点了半秒没反应」。</p>
 */
public class DnWorldRuleScreen extends Screen implements DnScreenFeedback {

    // ================================================================ 几何

    private static final int PANEL_W = 340;
    private static final int PAD = 8;
    private static final int ROW_H = 18;
    private static final int TOGGLE_SIZE = 12;
    private static final int GROUP_H = 16;
    private static final int GROUP_GAP = 6;
    private static final int STATUS_H = 16;

    /** 面板高：标题 + 两行说明 + 两组（组头 + 组内行）+ 状态行 + 内边距。 */
    private static final int PANEL_H = 320;

    // ================================================================ 状态

    /** 展平后的行：{@code feature == null} 表示组标题行。 */
    private static final class Row {
        final WorldSystem group;
        final WorldFeature feature;
        int y;

        Row(WorldSystem group, WorldFeature feature) {
            this.group = group;
            this.feature = feature;
        }

        int height() {
            return this.feature == null ? GROUP_H : ROW_H;
        }
    }

    private final List<Row> rows = new ArrayList<>();

    private int panelX;
    private int panelY;
    /** 顶栏让出的高度（DnShellNav.barHeight()；0 表示无顶栏）。 */
    private int navH;
    private int scroll;
    private int contentH;
    private int listTop;
    private int listHeight;

    private boolean draggingBar;
    private int dragStartY;
    private int dragStartScroll;

    private String statusText = "";

    public DnWorldRuleScreen() {
        super(Component.translatable("msg.dn.config.world.title"));
    }

    /** 打开本界面（唯一入口，{@code ClientConfigCommand} 调它）。 */
    public static void open() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        minecraft.setScreen(new DnWorldRuleScreen());
    }

    // ================================================================ 生命周期

    @Override
    protected void init() {
        super.init();
        this.panelX = (this.width - PANEL_W) / 2;
        this.navH = DnShellNav.barHeight();
        // 30 期：接上常驻顶栏后，面板整体让出顶栏高度（矮窗口下允许贴到顶栏下沿，不压顶栏）。
        this.panelY = Math.max(this.navH + 2, this.navH + (this.height - this.navH - PANEL_H) / 2);
        // 玻璃标题带 24 + 两行说明（维度 / 提示）后再留 4px 间隙。
        this.listTop = this.panelY + DnConfigChrome.HEADER_BAR_H + 30;
        this.listHeight = PANEL_H - (DnConfigChrome.HEADER_BAR_H + 30) - STATUS_H - PAD;
        this.buildRows();
        this.layout();
    }

    @Override
    public void tick() {
        super.tick();
        // 30 期：行结构只在 init 里建，内容高不随 tick 变化；每 tick layout() 纯属浪费，改成只在滚动越界时夹一下。
        this.scroll = clampScroll(this.scroll);
    }

    /**
     * 按「通用 → 搜打撤」铺行（B13-A 删爆破后只剩两组）。
     *
     * <p>★ 组内顺序必须保持 {@link WorldFeature#values()} 的枚举序：位图位序即枚举序，
     * 界面顺序跟着走，管理员在界面上看到的相邻两项在文件里也相邻。</p>
     */
    private void buildRows() {
        this.rows.clear();
        for (WorldSystem group : new WorldSystem[] {WorldSystem.BOTH, WorldSystem.RAID}) {
            List<WorldFeature> members = new ArrayList<>();
            for (WorldFeature feature : WorldFeature.values()) {
                // BOTH 组收「归属为 BOTH」的功能；RAID 组收自己专属的。
                // 注意不能直接用 feature.inSystem(group)：inSystem(BOTH) 对任何功能都为真，
                // 三个组会各列一遍全部 15 项（B7 首跑就是这么红的）。
                if (feature.system() == group) {
                    members.add(feature);
                }
            }
            if (members.isEmpty()) {
                continue;
            }
            this.rows.add(new Row(group, null));
            for (WorldFeature feature : members) {
                this.rows.add(new Row(group, feature));
            }
        }
    }

    private void layout() {
        int y = 0;
        for (Row row : this.rows) {
            row.y = y;
            y += row.height() + (row.feature == null ? GROUP_GAP : 0);
        }
        this.contentH = y;
        this.scroll = clampScroll(this.scroll);
    }

    private int clampScroll(int value) {
        int max = Math.max(0, this.contentH - this.listHeight);
        return Math.max(0, Math.min(max, value));
    }

    // ================================================================ 渲染

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        gg.fill(0, 0, this.width, this.height, DnTokens.GLASS_SCRIM);
        DnConfigChrome.glassPanel(gg, this.panelX, this.panelY, PANEL_W, PANEL_H);
        DnConfigChrome.glassHeader(gg, this.panelX, this.panelY, PANEL_W, DnConfigChrome.HEADER_BAR_H);
        DnConfigChrome.glassTitle(gg, this.font, this.panelX, this.panelY, PANEL_W,
                DnConfigChrome.HEADER_BAR_H, Component.translatable("msg.dn.config.world.title"));

        int y = this.panelY + DnConfigChrome.HEADER_BAR_H + 4;
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font,
                        Component.translatable("msg.dn.config.world.dimension", currentDimensionId()).getString(),
                        PANEL_W - PAD * 2),
                this.panelX + PAD, y, DnTokens.GLASS_TEXT_SECONDARY, false);
        y += this.font.lineHeight + 2;
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font,
                        Component.translatable("msg.dn.config.world.hint").getString(), PANEL_W - PAD * 2),
                this.panelX + PAD, y, DnTokens.GLASS_TEXT_FAINT, false);

        this.renderRows(gg, mouseX, mouseY);
        this.renderScrollbar(gg);

        if (!this.statusText.isEmpty()) {
            gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, this.statusText, PANEL_W - PAD * 2),
                    this.panelX + PAD, this.panelY + PANEL_H - STATUS_H + 2, DnTokens.GLASS_TEXT_SECONDARY, false);
        }
        super.render(gg, mouseX, mouseY, partialTick);
        DnShellNav.render(gg, this.font, this.width, this, DnShellNav.SETTINGS, mouseX, mouseY);
    }

    private void renderRows(GuiGraphics gg, int mouseX, int mouseY) {
        int x = this.panelX + PAD;
        int w = PANEL_W - PAD * 2;
        int bottom = this.listTop + this.listHeight;
        gg.enableScissor(this.panelX + 1, this.listTop, this.panelX + PANEL_W - 1, bottom);
        try {
            for (Row row : this.rows) {
                int ry = this.listTop + row.y - this.scroll;
                if (ry + row.height() < this.listTop || ry > bottom) {
                    continue;
                }
                if (row.feature == null) {
                    this.renderGroupHeader(gg, row.group, ry);
                } else {
                    this.renderFeatureRow(gg, row.feature, x, ry, w, mouseX, mouseY);
                }
            }
        } finally {
            gg.disableScissor();
        }
    }

    private void renderGroupHeader(GuiGraphics gg, WorldSystem group, int ry) {
        int x = this.panelX + PAD;
        int w = PANEL_W - PAD * 2;
        gg.fill(x, ry, x + w, ry + GROUP_H - 2, DnTokens.GLASS_CARD);
        gg.fill(x, ry, x + 2, ry + GROUP_H - 2, DnTokens.GLASS_ACCENT);
        gg.drawString(this.font, Component.translatable("msg.dn.world.system." + group.id()),
                x + 6, ry + 4, DnTokens.GLASS_ACCENT, false);
    }

    private void renderFeatureRow(GuiGraphics gg, WorldFeature feature, int x, int ry, int w,
                                  int mouseX, int mouseY) {
        boolean enabled = ClientWorldRuleState.isEnabled(feature);
        boolean hovered = DnConfigChrome.inRect(mouseX, mouseY,
                x, ry, w, ROW_H - 2) && inListViewport(mouseY);
        if (hovered) {
            gg.fill(x, ry, x + w, ry + ROW_H - 2, DnTokens.GLASS_CARD_HOVER);
        }
        int toggleX = x + 6;
        int toggleY = ry + (ROW_H - 2 - TOGGLE_SIZE) / 2;
        DnConfigChrome.toggle(gg, toggleX, toggleY, TOGGLE_SIZE, enabled, hovered);

        String label = DnConfigChrome.text("gui.dn.tool.feature." + feature.id(), feature.id());
        int textX = toggleX + TOGGLE_SIZE + 8;
        int budget = x + w - textX - 42;
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, label, budget),
                textX, ry + (ROW_H - 2 - this.font.lineHeight) / 2 + 1,
                enabled ? DnTokens.GLASS_TEXT : DnTokens.GLASS_TEXT_FAINT, false);
        String state = Component.translatable(enabled ? "gui.dn.cfg.on" : "gui.dn.cfg.off").getString();
        gg.drawString(this.font, state, x + w - 6 - this.font.width(state),
                ry + (ROW_H - 2 - this.font.lineHeight) / 2 + 1,
                enabled ? DnTokens.GLASS_SUCCESS : DnTokens.GLASS_TEXT_FAINT, false);
    }

    private boolean inListViewport(double mouseY) {
        return mouseY >= this.listTop && mouseY < this.listTop + this.listHeight;
    }

    private void renderScrollbar(GuiGraphics gg) {
        DnConfigChrome.scrollbar(gg, this.panelX + PANEL_W - 6, this.listTop, this.listHeight,
                this.contentH, this.scroll, this.draggingBar);
    }

    // ================================================================ 输入

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && DnShellNav.mouseClicked(this, DnShellNav.SETTINGS, mouseX, mouseY, button)) {
            return true;
        }
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        // 滚动条：整条 8px 宽都算命中区（4px 的画法太窄，鼠标不好抓）。
        int barX = this.panelX + PANEL_W - 8;
        if (this.contentH > this.listHeight
                && DnConfigChrome.inRect(mouseX, mouseY, barX, this.listTop, 8, this.listHeight)) {
            this.draggingBar = true;
            this.dragStartY = (int) mouseY;
            this.dragStartScroll = this.scroll;
            return true;
        }
        if (inListViewport(mouseY)) {
            for (Row row : this.rows) {
                if (row.feature == null) {
                    continue;
                }
                int ry = this.listTop + row.y - this.scroll;
                int x = this.panelX + PAD;
                int w = PANEL_W - PAD * 2;
                if (DnConfigChrome.inRect(mouseX, mouseY, x, ry, w, ROW_H - 2)) {
                    this.flip(row.feature);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /**
     * 翻一位并通知服务端。
     *
     * <p>本地先翻（乐观更新）再发包：{@link ClientWorldRuleState#set(long)} 只改客户端位图，
     * 真正的权威仍在服务端；服务端回包会整体覆盖，所以失败时界面自己弹回。</p>
     */
    private void flip(WorldFeature feature) {
        boolean now = !ClientWorldRuleState.isEnabled(feature);
        long mask = ClientWorldRuleState.mask();
        long bit = 1L << feature.ordinal();
        ClientWorldRuleState.set(now ? (mask | bit) : (mask & ~bit));
        PacketHandler.sendToServer(new C2SSetWorldRulePacket(currentDimensionId(), feature.id(), now));
        String label = DnConfigChrome.text("gui.dn.tool.feature." + feature.id(), feature.id());
        this.statusText = Component.translatable("msg.dn.config.world.set", label,
                Component.translatable(now ? "gui.dn.cfg.on" : "gui.dn.cfg.off").getString()).getString();
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        this.draggingBar = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingBar) {
            int max = Math.max(0, this.contentH - this.listHeight);
            int travel = Math.max(1, this.listHeight - DnConfigChrome.thumbHeight(this.listHeight, this.contentH, 12));
            this.scroll = clampScroll(this.dragStartScroll
                    + (int) (((mouseY - this.dragStartY) * max) / travel));
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        // 30 期：滚轮热区补上 X 判定（原先整屏任何 X 处滚轮都会滚列表，包括顶栏 / 滚动条外）。
        if (inListViewport(mouseY)
                && mouseX >= this.panelX + PAD && mouseX <= this.panelX + PANEL_W - PAD) {
            this.scroll = clampScroll(this.scroll - (int) (delta * ROW_H * 2));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            DnHubScreen.open();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 当前维度 id；拿不到世界时返回 {@code "?"}（与旧版一致）。 */
    private static String currentDimensionId() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.level == null) {
            return "?";
        }
        return minecraft.level.dimension().location().toString();
    }
}
