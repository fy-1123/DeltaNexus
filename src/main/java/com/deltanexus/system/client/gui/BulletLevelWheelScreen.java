package com.deltanexus.system.client.gui;

import com.deltanexus.system.bullet.BulletConfig;
import com.deltanexus.system.bullet.BulletTier;
import com.deltanexus.system.bullet.BulletText;
import com.deltanexus.system.client.ClientBulletState;
import com.deltanexus.system.client.bullet.TaczClientReload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * 子弹轮盘（W10 需求③：长按换弹键打开，松开确认；W13 #7 起按「弹种 × 等级」列出）。
 *
 * <p><b>W13 #7</b>：子弹身份 = {@code (弹种 id, 等级)}。同一等级可以有多条不同数值的 tier
 * （{@code bullets.json} 用 {@code items[]} 区分），所以轮盘的每一格是「一种弹种的一个等级」，
 * 徽章上先显示等级、再显示弹种简称；两个同等级不同弹种各占一格、数值各按自己那条 tier 展示，
 * 不会混为一谈。</p>
 *
 * <p>列表来源：{@link ClientBulletState#wheelEntries(int)} —— 服务端下发了可用条目时直接列条目
 * （只列真正能装上的）；旧服务端/无 TACZ 时回退为 {@code 1..max_level} 的纯等级条目，行为与旧版一致。</p>
 *
 * <p>轮盘只在没有其它界面的情况下由 {@code client/bullet/BulletReloadKeyHandler} 打开，
 * 因此不会和网格背包里的 R（{@code KeyBindings.ROTATE_ITEM}）互相干扰。</p>
 */
public class BulletLevelWheelScreen extends Screen implements DnScreenFeedback {

    /** 徽章中心所在圆的半径。 */
    private static final int RING_RADIUS = 78;
    /** 徽章边长（偶数便于居中）。 */
    private static final int BADGE = 22;
    /** 指示圆环上小点的角度步长（度）。 */
    private static final int RING_DOT_STEP_DEG = 3;
    /** 指示圆点上小点的边长。 */
    private static final int RING_DOT_SIZE = 2;
    /** 中央面板宽度（弹种简称可能较长，略放宽）。 */
    private static final int PANEL_W = 168;

    /** 全屏压暗。 */
    private static final int COLOR_DIM = 0xC8000000;
    /** 圆环上的点。 */
    private static final int COLOR_RING = 0x66A8B0B6;
    /** 徽章底色（有弹 / 无弹）。 */
    private static final int COLOR_BADGE = 0xC0202428;
    private static final int COLOR_BADGE_LOCKED = 0x80404448;
    /** 徽章描边（有弹 / 悬停 / 无弹）。 */
    private static final int COLOR_BADGE_EDGE = 0xFF6E7A82;
    private static final int COLOR_AVAILABLE = 0xFFE3B653;
    private static final int COLOR_LOCKED_TEXT = 0xFF7E888E;

    /** 触发轮盘的那个键（松开即确认）。 */
    private final int holdKeyCode;
    /** 轮盘列出的条目（每条 = 弹种 + 等级，升序）。 */
    private List<ClientBulletState.AmmoEntry> entries = List.of();
    /** 每格是否有可用弹药（仅用于配色提示）。 */
    private boolean[] available = new boolean[0];
    /** 每格徽章中心坐标。 */
    private int[] badgeX = new int[0];
    private int[] badgeY = new int[0];
    /** 当前指向的条目下标（{-1} = 未指向任何一条）。 */
    private int hovered = -1;

    /**
     * @param holdKeyCode 触发轮盘的按键（GLFW key code），用于判断松开
     */
    public BulletLevelWheelScreen(int holdKeyCode) {
        super(Component.translatable("gui.dn.bullet.wheel.title"));
        this.holdKeyCode = holdKeyCode;
    }

    @Override
    protected void init() {
        super.init();
        this.entries = ClientBulletState.wheelEntries(BulletConfig.get().maxLevel());
        int count = this.entries.size();
        this.available = new boolean[count];
        this.badgeX = new int[count];
        this.badgeY = new int[count];

        int[] owned = ClientBulletState.availableLevels();
        boolean serverEntries = ClientBulletState.hasAmmoEntries();
        int centerX = this.width / 2;
        int centerY = this.height / 2;
        for (int i = 0; i < count; i++) {
            ClientBulletState.AmmoEntry entry = this.entries.get(i);
            // 服务端下发的条目本身就是「背包里真实可用」的；旧等级列表则按等级比对
            this.available[i] = serverEntries || contains(owned, entry.level());
            // 从正上方开始顺时针排布
            double angle = -Math.PI / 2.0D + (Math.PI * 2.0D * i) / count;
            this.badgeX[i] = centerX + (int) Math.round(Math.cos(angle) * RING_RADIUS);
            this.badgeY[i] = centerY + (int) Math.round(Math.sin(angle) * RING_RADIUS);
        }
        this.hovered = initialHover();
    }

    /** 初始指向：当前选中条目 → 最高可用条目 → 第一条。 */
    private int initialHover() {
        if (this.entries.isEmpty()) {
            return -1;
        }
        String selectedAmmo = ClientBulletState.selectedAmmoId();
        int selectedLevel = ClientBulletState.selectedLevel();
        for (int i = 0; i < this.entries.size(); i++) {
            if (this.entries.get(i).matches(selectedAmmo, selectedLevel)) {
                return i;
            }
        }
        for (int i = this.entries.size() - 1; i >= 0; i--) {
            if (this.available[i]) {
                return i;
            }
        }
        return 0;
    }

    private static boolean contains(int[] values, int level) {
        if (values == null) {
            return false;
        }
        for (int value : values) {
            if (value == level) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, this.width, this.height, COLOR_DIM);
        int centerX = this.width / 2;
        int centerY = this.height / 2;

        // 1) 圆环指示点
        for (int deg = 0; deg < 360; deg += RING_DOT_STEP_DEG) {
            double rad = Math.toRadians(deg);
            int dotX = centerX + (int) Math.round(Math.cos(rad) * RING_RADIUS);
            int dotY = centerY + (int) Math.round(Math.sin(rad) * RING_RADIUS);
            graphics.fill(dotX, dotY, dotX + RING_DOT_SIZE, dotY + RING_DOT_SIZE, COLOR_RING);
        }

        // 2) 条目徽章
        for (int i = 0; i < this.entries.size(); i++) {
            drawBadge(graphics, i);
        }

        // 3) 中央信息面板
        int panelW = PANEL_W;
        int panelH = 46;
        int panelX = centerX - panelW / 2;
        int panelY = centerY - panelH / 2;
        DnUiTheme.drawPanelShell(graphics, panelX, panelY, panelW, panelH);
        graphics.drawCenteredString(this.font, Component.translatable("gui.dn.bullet.wheel.title"),
                centerX, panelY + 6, DnUiTheme.TEXT_PRIMARY);
        ClientBulletState.AmmoEntry hoveredEntry = hoveredEntry();
        Component levelLine = hoveredEntry != null
                ? levelLine(hoveredEntry)
                : Component.translatable("gui.dn.bullet.wheel.hint");
        graphics.drawCenteredString(this.font, levelLine, centerX, panelY + 19,
                hoveredEntry != null ? COLOR_AVAILABLE : DnUiTheme.TEXT_MUTED);
        graphics.drawCenteredString(this.font, Component.translatable("gui.dn.bullet.wheel.hint"),
                centerX, panelY + 31, DnUiTheme.TEXT_MUTED);

        // 4) 悬停条目的关键数值（穿透 + 两个倍率）：同等级不同弹种各按自己那条 tier 展示
        if (hoveredEntry != null) {
            BulletTier tier = BulletConfig.get().tierFor(hoveredEntry.ammoId(), hoveredEntry.level());
            // W11：分级数值改为「相对当前枪械伤害的倍率」，这里用 ×N 展示，避免误读成固定伤害
            String stats = String.format("穿透 %s   肉伤 %s   护甲 %s",
                    BulletText.formatStat(tier.armorPenetration()),
                    BulletText.multiplier(tier.fleshDamageMultiplier()),
                    BulletText.multiplier(tier.armorDamageMultiplier()));
            DnUiTheme.drawStringWithShadow(graphics, this.font, stats,
                    centerX - panelW / 2, panelY + panelH + 8, DnUiTheme.TEXT_MUTED);
        }
    }

    /** 悬停的条目（未指向 → {@code null}）。 */
    private ClientBulletState.AmmoEntry hoveredEntry() {
        return this.hovered >= 0 && this.hovered < this.entries.size()
                ? this.entries.get(this.hovered) : null;
    }

    /** 中央面板的「弹种 + 等级」行；弹种为空时退回旧的「N 级」文案。 */
    private Component levelLine(ClientBulletState.AmmoEntry entry) {
        Component levelText = Component.translatable("gui.dn.bullet.wheel.level", entry.level());
        if (entry.ammoId().isEmpty()) {
            return levelText;
        }
        // 弹种简称用方括号前缀，避免新增语言键也便于不同语言下辨认
        return Component.literal("[" + shortAmmoName(entry.ammoId()) + "] ").append(levelText);
    }

    private void drawBadge(GuiGraphics graphics, int index) {
        boolean hover = index == this.hovered;
        boolean owned = this.available[index];
        int x = this.badgeX[index] - BADGE / 2;
        int y = this.badgeY[index] - BADGE / 2;
        graphics.fill(x, y, x + BADGE, y + BADGE, owned ? COLOR_BADGE : COLOR_BADGE_LOCKED);
        int edge = hover ? DnUiTheme.HOVER_BORDER : (owned ? COLOR_AVAILABLE : COLOR_BADGE_EDGE);
        // 描边（四条边各 1px；悬停时 2px）
        int thick = hover ? 2 : 1;
        graphics.fill(x, y, x + BADGE, y + thick, edge);
        graphics.fill(x, y + BADGE - thick, x + BADGE, y + BADGE, edge);
        graphics.fill(x, y, x + thick, y + BADGE, edge);
        graphics.fill(x + BADGE - thick, y, x + BADGE, y + BADGE, edge);
        ClientBulletState.AmmoEntry entry = this.entries.get(index);
        int color = owned ? DnUiTheme.TEXT_PRIMARY : COLOR_LOCKED_TEXT;

        String ammoName = shortAmmoName(entry.ammoId());
        if (ammoName.isEmpty()) {
            graphics.drawCenteredString(this.font, Component.literal(Integer.toString(entry.level())),
                    this.badgeX[index], this.badgeY[index] - this.font.lineHeight / 2, color);
            return;
        }
        // 两行：等级在上、弹种简称在下（22px 高刚好容纳两行 9px 字体）
        graphics.drawCenteredString(this.font, Component.literal(Integer.toString(entry.level())),
                this.badgeX[index], this.badgeY[index] - this.font.lineHeight, color);
        String clipped = DnUiTheme.truncatePx(this.font, ammoName, BADGE - 2);
        graphics.drawCenteredString(this.font, Component.literal(clipped),
                this.badgeX[index], this.badgeY[index] + 1, color);
    }

    /**
     * 弹种 id 的短名：去掉命名空间与 TACZ 的 {@code ammo_} 前缀，过长时保留尾部。
     *
     * <p>例：{@code tacz:308} → {@code 308}；{@code tacz:ammo_9mm} → {@code 9mm}。</p>
     */
    private static String shortAmmoName(String ammoId) {
        if (ammoId == null || ammoId.isBlank()) {
            return "";
        }
        String path = ammoId;
        int colon = path.indexOf(':');
        if (colon >= 0 && colon + 1 < path.length()) {
            path = path.substring(colon + 1);
        }
        if (path.startsWith("ammo_")) {
            path = path.substring("ammo_".length());
        }
        return path;
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        this.hovered = nearestBadge(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int index = nearestBadge(mouseX, mouseY);
        if (index < 0) {
            return false;
        }
        this.hovered = index;
        confirm();
        return true;
    }

    /** 光标最近的徽章（超出 1.2 倍徽章尺寸则视为未指向）。 */
    private int nearestBadge(double mouseX, double mouseY) {
        int best = -1;
        double bestDist = (BADGE * 1.2D) * (BADGE * 1.2D);
        for (int i = 0; i < this.entries.size(); i++) {
            double dx = mouseX - this.badgeX[i];
            double dy = mouseY - this.badgeY[i];
            double dist = dx * dx + dy * dy;
            if (dist <= bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        return best;
    }

    @Override
    public void tick() {
        Minecraft mc = this.minecraft;
        if (mc == null) {
            return;
        }
        if (!InputConstants.isKeyDown(mc.getWindow().getWindow(), this.holdKeyCode)) {
            // 松开换弹键 = 确认当前指向的条目（未指向任何一条则只关闭轮盘）
            confirm();
        }
    }

    /** 确认并请求换弹：先同步选中条目，再由客户端触发 TACZ 换弹（动画/音效只在客户端）。 */
    private void confirm() {
        ClientBulletState.AmmoEntry entry = hoveredEntry();
        onClose();
        if (entry != null) {
            // 选级包在 TaczClientReload 内部先发出，随后才触发 TACZ 换弹（TCP 保序 → 服务端按新选择装填）
            TaczClientReload.selectThenReload(entry.ammoId(), entry.level());
        }
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(null);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
