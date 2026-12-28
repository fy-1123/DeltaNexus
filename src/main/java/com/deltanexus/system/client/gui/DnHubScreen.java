package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import java.util.ArrayList;
import java.util.List;

import com.deltanexus.system.client.config.ClientConfigCommand;
import com.deltanexus.system.client.hud.HudEditorScreen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * 设置页（0.6.13 功能大厅 → 0.6.15 全屏网格 → 0.6.16 收进顶栏右侧的齿轮「设置」）。
 *
 * <p>15期用户原话：<i>「太臃肿了，只留：开始游戏、仓库、（干员）、交易行、特勤处，以及右侧来一个
 * 设置（齿轮）；……HUD编辑器移到设置，其他的也移到设置」</i>。所以这里不再有「玩家 / 管理员」页签，
 * 而是两个分组：<b>玩家</b>（HUD 编辑器）与<b>管理员</b>（地图配置 / 物品属性 / 世界规则 / 战利品表 /
 * 门禁配置 / DFS 改枪台 / 其他配置页；权限回包未到或非 OP2 时不显示）。「其他配置页」点开
 * 本页的 16 页网格视图（{@link #openPages()}），ESC 先退回设置再退回开始游戏。</p>
 *
 * <p>每个入口仍是独立屏幕（{@link DnShellNav} 的共享顶栏方案），本页只负责列入口与点击。</p>
 */
public class DnHubScreen extends Screen {

    private static final int PAD = 12;
    private static final int HEADER_H = DnConfigChrome.HEADER_BAR_H;
    private static final int SECTION_H = 16;
    private static final int CARD_H = 54;
    private static final int CARD_GAP = 8;
    private static final int MIN_CARD_W = 150;
    private static final int MAX_COLS = 4;
    private static final int SCROLL_STEP = 18;
    private static final int SCROLLBAR_GAP = 8;
    private static final String KEY_TITLE = "gui.dn.hub.settings.title";
    private static final String KEY_SECTION_PLAYER = "gui.dn.hub.section.player";
    private static final String KEY_SECTION_ADMIN = "gui.dn.hub.section.admin";
    private static final String KEY_FALLBACK_TITLE = "gui.dn.hub.title";

    /** 一张入口卡片。 */
    private record Card(String section, String title, String desc, Runnable action) {
    }

    private boolean pagesView;
    private int scroll;

    // 本帧 / 当前布局的卡片热区（内容坐标，未减 scroll）
    private final List<int[]> cardRects = new ArrayList<>();
    private final List<Runnable> rectActions = new ArrayList<>();
    private int contentTop;
    private int contentBottom;
    private int contentLeft;
    private int contentWidth;
    private int contentHeight;

    public DnHubScreen() {
        super(Component.translatable(KEY_FALLBACK_TITLE));
    }

    // ================================================================ 打开

    /** 打开设置页。 */
    public static void open() {
        openInto(false);
    }

    /** 打开「其他配置页」网格视图（设置页里点「其他配置页」卡片）。 */
    public static void openPages() {
        openInto(true);
    }

    private static void openInto(boolean pages) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        DnShellNav.requestAdmin();
        DnHubScreen hub = new DnHubScreen();
        hub.pagesView = pages;
        hub.scroll = 0;
        minecraft.setScreen(hub);
    }

    /** 服务端回包入口（由 {@code S2CHubPermissionPacket} 在客户端线程调用）。 */
    public static void applyServerAdmin(boolean admin) {
        DnShellNav.applyServerAdmin(admin);
    }

    private boolean isAdmin() {
        return DnShellNav.isAdmin();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ================================================================ 卡片清单

    private List<Card> buildCards() {
        List<Card> out = new ArrayList<>();
        if (pagesView) {
            for (String id : ClientConfigCommand.pageIds()) {
                String title = DnConfigChrome.text("msg.dn.config.page." + id, id);
                String desc = DnConfigChrome.text("msg.dn.config.page." + id + ".desc", "");
                out.add(new Card("gui.dn.hub.pages.title", title, desc,
                        () -> ClientConfigCommand.openGenericPage(id, "")));
            }
            return out;
        }
        out.add(new Card(KEY_SECTION_PLAYER,
                DnConfigChrome.text("gui.dn.hub.hud.title", "HUD"),
                DnConfigChrome.text("gui.dn.hub.hud.desc", ""),
                () -> {
                    Minecraft minecraft = Minecraft.getInstance();
                    if (minecraft != null) {
                        minecraft.setScreen(new HudEditorScreen());
                    }
                }));
        if (isAdmin()) {
            out.add(new Card(KEY_SECTION_ADMIN,
                    DnConfigChrome.text("gui.dn.hub.mapcfg.title", "mapcfg"),
                    DnConfigChrome.text("gui.dn.hub.mapcfg.desc", ""),
                    MapConfigScreen::open));
            out.add(new Card(KEY_SECTION_ADMIN,
                    DnConfigChrome.text("gui.dn.hub.items.title", "items"),
                    DnConfigChrome.text("gui.dn.hub.items.desc", ""),
                    AdminItemScreen::open));
            out.add(new Card(KEY_SECTION_ADMIN,
                    DnConfigChrome.text("gui.dn.hub.worldrules.title", "worldrules"),
                    DnConfigChrome.text("gui.dn.hub.worldrules.desc", ""),
                    () -> ClientConfigCommand.openWorldPage()));
            out.add(new Card(KEY_SECTION_ADMIN,
                    DnConfigChrome.text("gui.dn.hub.basic.title", "basic"),
                    DnConfigChrome.text("gui.dn.hub.basic.desc", ""),
                    () -> ClientConfigCommand.openBasicPage()));
            out.add(new Card(KEY_SECTION_ADMIN,
                    DnConfigChrome.text("gui.dn.hub.tradeadmin.title", "tradeadmin"),
                    DnConfigChrome.text("gui.dn.hub.tradeadmin.desc", ""),
                    () -> ClientConfigCommand.openTradeAdminPage()));
            out.add(new Card(KEY_SECTION_ADMIN,
                    DnConfigChrome.text("gui.dn.hub.spawner.title", "spawner"),
                    DnConfigChrome.text("gui.dn.hub.spawner.desc", ""),
                    () -> ClientConfigCommand.openSpawnerAdminPage()));
            out.add(new Card(KEY_SECTION_ADMIN,
                    DnConfigChrome.text("gui.dn.hub.loot.title", "loot"),
                    DnConfigChrome.text("gui.dn.hub.loot.desc", ""),
                    () -> ClientConfigCommand.openLootPage()));
            out.add(new Card(KEY_SECTION_ADMIN,
                    DnConfigChrome.text("gui.dn.hub.door.title", "door"),
                    DnConfigChrome.text("gui.dn.hub.door.desc", ""),
                    () -> ClientConfigCommand.openDoorPage()));
            out.add(new Card(KEY_SECTION_ADMIN,
                    DnConfigChrome.text("gui.dn.hub.dfs.title", "dfs"),
                    DnConfigChrome.text("gui.dn.hub.dfs.desc", ""),
                    () -> ClientConfigCommand.openDfsPage()));
            out.add(new Card(KEY_SECTION_ADMIN,
                    DnConfigChrome.text("gui.dn.hub.pages.title", "pages"),
                    DnConfigChrome.text("gui.dn.hub.pages.desc", ""),
                    DnHubScreen::openPages));
        }
        return out;
    }

    // ================================================================ 布局

    private void rebuildLayout() {
        int barH = DnShellNav.barHeight();
        contentTop = barH + HEADER_H + 8;
        contentBottom = height - 22;
        contentLeft = PAD;
        contentWidth = Math.max(60, width - PAD * 2 - SCROLLBAR_GAP);
        cardRects.clear();
        rectActions.clear();

        List<Card> cards = buildCards();
        int cols = Math.max(1, Math.min(MAX_COLS,
                (contentWidth + CARD_GAP) / (MIN_CARD_W + CARD_GAP)));
        int cardW = (contentWidth - CARD_GAP * (cols - 1)) / cols;

        int y = contentTop;
        int col = 0;
        int bottom = contentTop;
        String lastSection = null;
        for (Card card : cards) {
            if (!card.section().equals(lastSection)) {
                // 换分组：先把上一组的半行收尾，再留分组间距 + 新分组标题高度
                if (lastSection != null) {
                    if (col > 0) {
                        y += CARD_H + CARD_GAP;
                    }
                    y += CARD_GAP + 4;
                }
                lastSection = card.section();
                y += SECTION_H;
                col = 0;
            }
            if (col >= cols) {
                y += CARD_H + CARD_GAP;
                col = 0;
            }
            int x = contentLeft + col * (cardW + CARD_GAP);
            cardRects.add(new int[]{x, y, cardW, CARD_H});
            rectActions.add(card.action());
            bottom = y + CARD_H;
            col++;
        }
        contentHeight = Math.max(0, bottom - contentTop);
        int maxScroll = maxScroll();
        scroll = Math.max(0, Math.min(maxScroll, scroll));
    }

    private int maxScroll() {
        return Math.max(0, contentHeight - (contentBottom - contentTop));
    }

    // ================================================================ 渲染

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        int barH = DnShellNav.barHeight();
        gg.fill(0, 0, width, height, DnTokens.GLASS_SCRIM);
        DnConfigChrome.glassPanel(gg, 0, barH, width, height - barH);
        DnConfigChrome.glassHeader(gg, 0, barH, width, HEADER_H);
        DnConfigChrome.glassTitle(gg, font, 0, barH, width, HEADER_H,
                Component.translatable(pagesView ? "gui.dn.hub.pages.title" : KEY_TITLE));

        rebuildLayout();
        List<Card> cards = buildCards();

        gg.enableScissor(contentLeft, contentTop, contentLeft + contentWidth + SCROLLBAR_GAP, contentBottom);
        String lastSection = null;
        for (int i = 0; i < cards.size() && i < cardRects.size(); i++) {
            Card card = cards.get(i);
            int[] r = cardRects.get(i);
            int ry = r[1] - scroll;
            if (!card.section().equals(lastSection)) {
                lastSection = card.section();
                DnConfigChrome.glassSectionHeader(gg, font, contentLeft,
                        ry - SECTION_H, contentWidth, Component.translatable(card.section()));
            }
            boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, r[0], ry, r[2], r[3]);
            drawCard(gg, r[0], ry, r[2], card, hovered);
        }
        gg.disableScissor();
        DnConfigChrome.glassScrollbar(gg, contentLeft + contentWidth + 2, contentTop,
                contentBottom - contentTop, contentHeight, scroll, false);

        String hintKey = pagesView ? "gui.dn.hub.hint.pages" : "gui.dn.hub.hint.settings";
        String hint = DnConfigChrome.text(hintKey, "");
        if (!hint.isEmpty()) {
            int hy = height - 15;
            gg.drawString(font, hint, (width - font.width(hint)) / 2, hy,
                    DnTokens.GLASS_TEXT_SECONDARY, false);
        }

        super.render(gg, mouseX, mouseY, partialTick);
        DnShellNav.render(gg, font, width, this, DnShellNav.SETTINGS, mouseX, mouseY);
    }

    private void drawCard(GuiGraphics gg, int x, int y, int w, Card card, boolean hovered) {
        gg.fill(x, y, x + w, y + CARD_H, hovered ? DnTokens.GLASS_CARD_HOVER : DnTokens.GLASS_CARD);
        gg.renderOutline(x, y, w, CARD_H, DnTokens.GLASS_EDGE);
        gg.fill(x, y + 6, x + 2, y + CARD_H - 6, DnTokens.GLASS_ACCENT);
        gg.drawString(font, DnConfigChrome.ellipsize(font, card.title(), w - 16),
                x + 10, y + 10, DnTokens.GLASS_TEXT, false);
        gg.drawString(font, DnConfigChrome.ellipsize(font, card.desc(), w - 16),
                x + 10, y + 28, DnTokens.GLASS_TEXT_FAINT, false);
    }

    // ================================================================ 输入

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (DnShellNav.mouseClicked(this, DnShellNav.SETTINGS, mouseX, mouseY, button)) {
            return true;
        }
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        rebuildLayout();
        for (int i = 0; i < cardRects.size() && i < rectActions.size(); i++) {
            int[] r = cardRects.get(i);
            int ry = r[1] - scroll;
            if (DnConfigChrome.inRect(mouseX, mouseY, r[0], ry, r[2], r[3])) {
                Runnable action = rectActions.get(i);
                if (action != null) {
                    action.run();
                }
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (mouseY >= contentTop && mouseY < contentBottom) {
            int before = scroll;
            scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.round(delta) * SCROLL_STEP));
            if (scroll != before || maxScroll() > 0) {
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (pagesView) {
                pagesView = false;
                scroll = 0;
            } else {
                MatchLobbyScreen.open(com.deltanexus.system.match.core.MatchType.RAID);
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
