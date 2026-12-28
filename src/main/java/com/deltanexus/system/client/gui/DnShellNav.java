package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import java.util.ArrayList;
import java.util.List;

import com.deltanexus.system.client.compat.DfsOperatorEntry;
import com.deltanexus.system.client.match.ClientMatchState;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SHubPermissionQueryPacket;
import com.deltanexus.system.network.packet.C2SOpenWarehousePacket;
import com.deltanexus.system.network.packet.C2STradeOpenPacket;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;

/**
 * 常驻顶栏（Delta Force 式大厅：所有功能页在同一个顶栏里切换）。
 *
 * <p>0.6.15 的 8+7 个页签被用户嫌「太臃肿了」（15期），0.6.16 收成五个页签：
 * 开始游戏 / 仓库 /（干员，装了 DFS 且没禁用特勤处时才有）/ 交易行 / 特勤处，
 * 右侧单独一枚齿轮「设置」。HUD 编辑器与全部管理员配置都收进设置页
 * （{@link DnHubScreen}）；工作台并进特勤处做子标签；队伍并进开始游戏页。</p>
 *
 * <p><b>为什么不是「一个大容器屏内嵌子屏」</b>：{@code GuiGraphics.enableScissor} 不吃 pose 平移
 * （只把原始坐标乘 guiScale），在子屏外 translate 会让所有裁剪框错位；容器屏还会牵涉
 * {@code AbstractContainerScreen.onClose} 的 closeContainer 语义。所以采用「每页仍是真实屏幕 + 共享顶栏」
 * ——点击页签时：容器屏只发关闭包并复位 containerMenu（不走 {@code setScreen(null)}，
 * 否则 MouseHandler.grabMouse() 会把光标吸回屏幕中心），再 setScreen 打开目标页。</p>
 *
 * <p>颜色全部来自 {@link DnTokens}（{@code build/check-ui-tokens.py} 会拦截字面量）。</p>
 */
public final class DnShellNav {

    // ---------------- 页签 key ----------------
    public static final String MATCH = "match";
    public static final String WAREHOUSE = "warehouse";
    public static final String OPERATOR = "operator";
    public static final String TRADE = "trade";
    public static final String SPECIAL = "special";
    public static final String SETTINGS = "settings";

    // ---------------- 特勤处子标签 key ----------------
    public static final String SUB_OPS = "ops";
    public static final String SUB_CRAFT = "craft";
    public static final String SUB_DOORS = "doors";
    public static final String SUB_CARDS = "cards";
    private static final String[] SUB_TABS = {SUB_OPS, SUB_CRAFT};
    private static final String[] DOOR_TABS = {SUB_DOORS, SUB_CARDS};
    private static final int SUB_H = 22;
    private static final int SUB_PAD = 10;
    private static final int SUB_GAP = 6;
    private static final int SUB_MIN_W = 64;

    // ---------------- 版面常量 ----------------
    private static final int PAD = 10;
    private static final int BRAND_GAP = 10;
    private static final int ROW_H = 20;
    private static final int ROW_GAP = 4;
    private static final int BAR_PAD_V = 6;
    private static final int ADMIN_GAP = 8;
    private static final int MIN_TAB_W = 24;
    private static final int TAB_PAD = 14;
    private static final int GEAR_W = 9;
    private static final int GEAR_GAP = 4;
    private static final String BRAND = "DeltaNexus";

    // ---------------- 管理员权限（服务端回包） ----------------
    private static boolean serverAdmin;
    private static boolean serverAdminKnown;
    /** 最近一次发出权限询问的屏幕：同一屏幕只问一次，避免每帧发包。 */
    private static Screen lastAdminQueryScreen;

    // ---------------- 布局缓存 ----------------
    private static int cachedW = -1;
    private static boolean cachedAdmin;
    private static boolean cachedOperator;
    private static Font cachedFont;
    private static int barH;
    private static int brandWidth;
    private static final List<int[]> rects = new ArrayList<>();
    private static final List<String> rectKeys = new ArrayList<>();
    private static final int[] gearRect = new int[4];

    private DnShellNav() {
    }

    // ================================================================ 权限

    /** 发权限询问包并把「已知」状态清掉（下一次回包决定设置页里是否展示管理员配置）。 */
    public static void requestAdmin() {
        serverAdminKnown = false;
        PacketHandler.sendToServer(new C2SHubPermissionQueryPacket());
    }

    /** 渲染 / 点击时如果还不知道管理员权限，就为当前屏幕问一次（每屏一次，不每帧发包）。 */
    private static void ensureAdminKnown(Screen current) {
        if (serverAdminKnown || current == null) {
            return;
        }
        if (lastAdminQueryScreen != current) {
            lastAdminQueryScreen = current;
            requestAdmin();
        }
    }

    /** 服务端回包入口（由 {@code S2CHubPermissionPacket} 在客户端线程调用）。 */
    public static void applyServerAdmin(boolean admin) {
        serverAdmin = admin;
        serverAdminKnown = true;
        // 设置页的管理员分区会增减 → 强制下一次重排
        cachedW = -1;
    }

    /** 回包是否已到（设置页在「已知非管理员」时才不画管理员分区）。 */
    public static boolean adminKnown() {
        return serverAdminKnown;
    }

    /**
     * 管理员页签只在 OP2 上出现（真正的权限校验仍在服务端各包）。
     *
     * <p>服务端回包到达前先退回客户端权限字段（单人会话可用）；专用服务器上回包到达后
     * 一律以服务端计算的结果为准。</p>
     */
    public static boolean isAdmin() {
        if (serverAdminKnown) {
            return serverAdmin;
        }
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft != null && minecraft.player != null && minecraft.player.hasPermissions(2);
    }

    // ================================================================ 布局

    /** 当前顶栏高度（各页据此在 y 方向让出顶栏）；窗口尺寸 / 字体 / 干员页签变化时自动重排。 */
    public static int barHeight() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return 0;
        }
        ensureLayout(minecraft.font, minecraft.getWindow().getGuiScaledWidth());
        return barH;
    }

    private static String[] playerTabs(boolean operator) {
        if (operator) {
            return new String[]{MATCH, WAREHOUSE, OPERATOR, TRADE, SPECIAL};
        }
        return new String[]{MATCH, WAREHOUSE, TRADE, SPECIAL};
    }

    private static void ensureLayout(Font font, int width) {
        if (font == null) {
            return;
        }
        boolean admin = isAdmin();
        boolean operator = DfsOperatorEntry.available();
        if (cachedW == width && cachedAdmin == admin && cachedOperator == operator
                && cachedFont == font && barH > 0) {
            return;
        }
        cachedW = width;
        cachedAdmin = admin;
        cachedOperator = operator;
        cachedFont = font;
        rects.clear();
        rectKeys.clear();

        brandWidth = font.width(BRAND);
        int startX = PAD + brandWidth + BRAND_GAP;

        // 右侧齿轮按钮：齿轮图标 + 「设置」
        String gearLabel = label(SETTINGS);
        int gearW = Math.max(24, GEAR_W + GEAR_GAP + font.width(gearLabel) + 12);
        int gearX = Math.max(startX, width - PAD - gearW);
        gearRect[0] = gearX;
        gearRect[1] = BAR_PAD_V;
        gearRect[2] = gearW;
        gearRect[3] = ROW_H;

        String[] tabs = playerTabs(operator);
        int available = Math.max(1, gearX - ADMIN_GAP - startX);
        int[] widths = new int[tabs.length];
        int total = 0;
        for (int i = 0; i < tabs.length; i++) {
            widths[i] = Math.max(MIN_TAB_W, font.width(label(tabs[i])) + TAB_PAD);
            total += widths[i];
        }
        total += ROW_GAP * (tabs.length - 1);
        if (total > available) {
            int each = Math.max(18, (available - ROW_GAP * (tabs.length - 1)) / tabs.length);
            for (int i = 0; i < tabs.length; i++) {
                widths[i] = Math.min(widths[i], each);
            }
        }
        int x = startX;
        for (int i = 0; i < tabs.length; i++) {
            rects.add(new int[]{x, BAR_PAD_V, widths[i], ROW_H});
            rectKeys.add(tabs[i]);
            x += widths[i] + ROW_GAP;
        }
        barH = BAR_PAD_V * 2 + ROW_H;
    }

    private static String label(String key) {
        return DnConfigChrome.text("gui.dn.hub." + key + ".title", key);
    }

    /**
     * 干员页是否在战局内被禁用（20期反馈：「在局内，这个也应该被禁用」）。
     *
     * <p>玩家处在自己的战局里（{@code QUEUED}/{@code PREPARING}/{@code RUNNING}/{@code SETTLING}）时，
     * 顶栏「干员」页签不可切、{@link OperatorScreen#open()} 也不打开；战局结束（{@code clearSelf}）自动恢复。</p>
     */
    public static boolean operatorLocked() {
        return ClientMatchState.hasSelf()
                && MatchPhase.byOrdinal(ClientMatchState.selfPhaseOrdinal()).isActive();
    }

    // ================================================================ 渲染

    /**
     * 画顶栏（各页在自身最后一步调用，保证盖在页面内容之上）。
     *
     * @param current   当前屏幕
     * @param activeKey 当前页的页签 key（高亮用；设置页传 {@link #SETTINGS}）
     */
    public static void render(GuiGraphics gg, Font font, int width, Screen current, String activeKey,
                              int mouseX, int mouseY) {
        ensureAdminKnown(current);
        ensureLayout(font, width);
        if (barH <= 0) {
            return;
        }
        DnConfigChrome.glassHeader(gg, 0, 0, width, barH);
        // 品牌字
        gg.drawString(font, BRAND, PAD, BAR_PAD_V + (ROW_H - font.lineHeight) / 2 + 1,
                DnTokens.GLASS_ACCENT, false);
        int sepX = PAD + brandWidth + BRAND_GAP / 2;
        gg.fill(sepX, BAR_PAD_V + 3, sepX + 1, barH - BAR_PAD_V - 3, DnTokens.GLASS_EDGE_FAINT);

        for (int i = 0; i < rects.size(); i++) {
            int[] r = rects.get(i);
            String key = rectKeys.get(i);
            boolean selected = key.equals(activeKey);
            boolean locked = OPERATOR.equals(key) && operatorLocked();
            boolean hovered = !locked && DnConfigChrome.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3]);
            int bg = selected ? DnTokens.GLASS_CARD_SELECTED
                    : hovered ? DnTokens.GLASS_BUTTON_HOVER : DnTokens.GLASS_HEADER;
            drawTab(gg, font, r[0], r[1], r[2], r[3], bg, selected, hovered, label(key),
                    locked ? DnTokens.GLASS_TEXT_FAINT
                            : selected ? DnTokens.GLASS_ACCENT
                            : hovered ? DnTokens.GLASS_TEXT : DnTokens.GLASS_TEXT_SECONDARY);
        }

        // 右侧齿轮（设置）
        drawGearButton(gg, font, mouseX, mouseY, activeKey);
    }

    private static void drawTab(GuiGraphics gg, Font font, int x, int y, int w, int h, int bg,
                                boolean selected, boolean hovered, String text, int color) {
        if (selected) {
            gg.fill(x, y, x + w, y + h, bg);
            gg.renderOutline(x, y, w, h, DnTokens.GLASS_EDGE);
            gg.fill(x, y + h - 2, x + w, y + h, DnTokens.GLASS_TOGGLE_ON_EDGE);
        } else if (hovered) {
            gg.fill(x, y, x + w, y + h, bg);
            gg.renderOutline(x, y, w, h, DnTokens.GLASS_EDGE);
        }
        String label = DnConfigChrome.ellipsize(font, text, w - 4);
        gg.drawString(font, label, x + (w - font.width(label)) / 2,
                y + (h - font.lineHeight) / 2 + 1, color, false);
    }

    private static void drawGearButton(GuiGraphics gg, Font font, int mouseX, int mouseY, String activeKey) {
        boolean selected = SETTINGS.equals(activeKey);
        boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, gearRect[0], gearRect[1], gearRect[2], gearRect[3]);
        int bg = selected ? DnTokens.GLASS_CARD_SELECTED
                : hovered ? DnTokens.GLASS_BUTTON_HOVER : DnTokens.GLASS_HEADER;
        int color = selected ? DnTokens.GLASS_ACCENT
                : hovered ? DnTokens.GLASS_TEXT : DnTokens.GLASS_TEXT_SECONDARY;
        drawTab(gg, font, gearRect[0], gearRect[1], gearRect[2], gearRect[3], bg, selected, hovered, "", color);
        int gx = gearRect[0] + 6;
        int gy = gearRect[1] + (gearRect[3] - GEAR_W) / 2;
        drawGear(gg, gx, gy, color, bg);
        String text = label(SETTINGS);
        int tx = gx + GEAR_W + GEAR_GAP;
        gg.drawString(font, text, tx, gearRect[1] + (gearRect[3] - font.lineHeight) / 2 + 1, color, false);
    }

    private static void drawGear(GuiGraphics gg, int x, int y, int color, int bg) {
        gg.fill(x + 2, y + 1, x + 7, y + 8, color);
        gg.fill(x + 1, y + 2, x + 8, y + 7, color);
        gg.fill(x + 4, y, x + 5, y + 9, color);
        gg.fill(x, y + 4, x + 9, y + 5, color);
        gg.fill(x + 3, y + 3, x + 6, y + 6, bg);
        gg.fill(x + 4, y + 4, x + 5, y + 5, color);
    }

    // ================================================================ 输入

    /**
     * 处理顶栏上的左键点击。返回 true 表示这次点击已被顶栏消费（页签切换 / 点在栏内空白处）。
     */
    public static boolean mouseClicked(Screen current, String activeKey, double mouseX, double mouseY,
                                       int button) {
        if (button != 0 || current == null) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return false;
        }
        ensureAdminKnown(current);
        ensureLayout(minecraft.font, current.width);
        if (mouseY < 0 || mouseY >= barH) {
            return false;
        }
        for (int i = 0; i < rects.size(); i++) {
            int[] r = rects.get(i);
            if (DnConfigChrome.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3])) {
                String key = rectKeys.get(i);
                // 战局内干员页签被禁用：吞掉点击但不切换
                if (OPERATOR.equals(key) && operatorLocked()) {
                    return true;
                }
                if (!key.equals(activeKey)) {
                    openTab(key, current);
                }
                return true;
            }
        }
        if (DnConfigChrome.inRect(mouseX, mouseY, gearRect[0], gearRect[1], gearRect[2], gearRect[3])) {
            if (!SETTINGS.equals(activeKey)) {
                openTab(SETTINGS, current);
            }
            return true;
        }
        return true;
    }

    // ================================================================ 特勤处子标签

    /** 特勤处子标签栏高度（设施升级 / 制作台）。 */
    public static int subBarHeight() {
        return SUB_H;
    }

    private static String[] subTabs(String activeKey) {
        return SUB_DOORS.equals(activeKey) || SUB_CARDS.equals(activeKey) ? DOOR_TABS : SUB_TABS;
    }

    private static String subLabel(String key) {
        if (SUB_DOORS.equals(key) || SUB_CARDS.equals(key)) {
            return DnConfigChrome.text("gui.dn.door.tab." + key, key);
        }
        return DnConfigChrome.text("gui.dn.special.tab." + key, key);
    }

    private static int subTabWidth(Font font, String key) {
        return Math.max(SUB_MIN_W, font.width(subLabel(key)) + 24);
    }

    /**
     * 画特勤处子标签栏（紧贴顶栏下方）。
     *
     * @param activeKey {@link #SUB_OPS} 或 {@link #SUB_CRAFT}
     */
    public static void renderSubBar(GuiGraphics gg, Font font, int width, String activeKey,
                                    int mouseX, int mouseY) {
        ensureLayout(font, width);
        int top = barH;
        gg.fill(0, top, width, top + SUB_H, DnTokens.GLASS_HEADER);
        gg.fill(0, top + SUB_H - 1, width, top + SUB_H, DnTokens.GLASS_EDGE_FAINT);
        int x = SUB_PAD;
        for (String key : subTabs(activeKey)) {
            int w = subTabWidth(font, key);
            boolean selected = key.equals(activeKey);
            boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, x, top + 2, w, SUB_H - 4);
            drawTab(gg, font, x, top + 2, w, SUB_H - 4,
                    selected ? DnTokens.GLASS_CARD_SELECTED
                            : hovered ? DnTokens.GLASS_BUTTON_HOVER : DnTokens.GLASS_HEADER,
                    selected, hovered, subLabel(key),
                    selected ? DnTokens.GLASS_ACCENT : hovered ? DnTokens.GLASS_TEXT : DnTokens.GLASS_TEXT_SECONDARY);
            x += w + SUB_GAP;
        }
    }

    /** 处理特勤处子标签栏上的左键点击；返回 true 表示已被消费。 */
    public static boolean mouseClickedSubBar(Screen current, String activeKey, double mouseX, double mouseY,
                                             int button) {
        if (button != 0 || current == null) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return false;
        }
        ensureLayout(minecraft.font, current.width);
        if (mouseY < barH || mouseY >= barH + SUB_H) {
            return false;
        }
        int x = SUB_PAD;
        for (String key : subTabs(activeKey)) {
            int w = subTabWidth(minecraft.font, key);
            if (DnConfigChrome.inRect(mouseX, mouseY, x, barH + 2, w, SUB_H - 4)) {
                if (!key.equals(activeKey)) {
                    openSubTab(key, current);
                }
                return true;
            }
            x += w + SUB_GAP;
        }
        return true;
    }

    /**
     * 切页时关掉容器菜单但不让光标回屏幕中心：{@code player.closeContainer()} 会走
     * {@code clientSideCloseContainer() -> setScreen(null) -> MouseHandler.grabMouse()}，把光标吸到正中。
     * 这里只发关闭包并在客户端把 containerMenu 复位成 inventoryMenu，旧屏由随后 setScreen(新屏) 的 removed() 清理。
     */
    private static void closeContainerQuietly(Minecraft minecraft, Screen current) {
        if (current instanceof AbstractContainerScreen<?> acs && minecraft.player != null
                && minecraft.player.connection != null) {
            minecraft.player.connection.send(new ServerboundContainerClosePacket(acs.getMenu().containerId));
            minecraft.player.containerMenu = minecraft.player.inventoryMenu;
        }
    }

    /**
     * 命中子标签栏时返回该子标签的 key（同组内：特勤处 ops/craft，门禁 doors/cards）；
     * 没命中返回 {@code null}。供单屏内自带子页面的界面使用（如门禁配置）。
     */
    public static String subTabAt(Font font, String activeKey, double mouseX, double mouseY) {
        int top = barH;
        if (mouseY < top || mouseY >= top + SUB_H) {
            return null;
        }
        int x = SUB_PAD;
        for (String key : subTabs(activeKey)) {
            int w = subTabWidth(font, key);
            if (DnConfigChrome.inRect(mouseX, mouseY, x, top + 2, w, SUB_H - 4)) {
                return key;
            }
            x += w + SUB_GAP;
        }
        return null;
    }

    /** 切到特勤处的子标签（设施升级 / 制作台）。 */
    public static void openSubTab(String key, Screen current) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || key == null) {
            return;
        }
        closeContainerQuietly(minecraft, current);
        if (SUB_OPS.equals(key)) {
            SpecialOpsScreen.open();
        } else if (SUB_CRAFT.equals(key)) {
            WorkbenchScreen.open();
        } else if (SUB_DOORS.equals(key) || SUB_CARDS.equals(key)) {
            DnDoorConfigScreen.open(SUB_CARDS.equals(key) ? 1 : 0);
        }
    }

    // ================================================================ 跳转

    /** H 键 / 首页入口：询问权限后打开开始游戏页（顶栏首页）。 */
    public static void openHome() {
        requestAdmin();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        closeContainerQuietly(minecraft, minecraft.screen);
        MatchLobbyScreen.open(com.deltanexus.system.match.core.MatchType.RAID);
    }

    /** 从 {@code current} 切到某个页签对应的页面。 */
    public static void openTab(String key, Screen current) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || key == null) {
            return;
        }
        closeContainerQuietly(minecraft, current);
        switch (key) {
            case MATCH -> MatchLobbyScreen.open(com.deltanexus.system.match.core.MatchType.RAID);
            case WAREHOUSE -> PacketHandler.sendToServer(new C2SOpenWarehousePacket());
            case OPERATOR -> {
                if (!operatorLocked()) {
                    OperatorScreen.open();
                }
            }
            case TRADE -> PacketHandler.sendToServer(new C2STradeOpenPacket());
            case SPECIAL -> SpecialOpsScreen.open();
            case SETTINGS -> DnHubScreen.open();
            default -> {
            }
        }
    }

    /** 是否是可渲染的页签 key。 */
    public static boolean isTab(String key) {
        if (key == null) {
            return false;
        }
        return MATCH.equals(key) || WAREHOUSE.equals(key) || OPERATOR.equals(key)
                || TRADE.equals(key) || SPECIAL.equals(key) || SETTINGS.equals(key);
    }

    /** 供页签标签翻译之外的其他用途（保留 Component 形式，避免各页重复拼接键）。 */
    public static Component componentLabel(String key) {
        return Component.translatable("gui.dn.hub." + key + ".title");
    }
}
