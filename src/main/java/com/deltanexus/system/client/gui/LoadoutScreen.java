package com.deltanexus.system.client.gui;

import com.deltanexus.system.client.TradeClientState;
import com.deltanexus.system.client.loadout.ClientLoadoutState;
import com.deltanexus.system.common.FormatUtil;
import com.deltanexus.system.common.NbtMatcher;
import com.deltanexus.system.menu.LoadoutMenu;
import com.deltanexus.system.server.LoadoutService;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SLoadoutApplyPacket;
import com.deltanexus.system.network.packet.C2SLoadoutBuyPacket;
import com.deltanexus.system.network.packet.C2SLoadoutSavePacket;
import com.deltanexus.system.network.packet.SyncTradeCatalogPacket;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;

/**
 * 行前战备界面（B11c，用户 m08885 第 4 条）：一屏之内把「配装」和「买装」做完。
 *
 * <p>左边是身上这一套（胸挂网格 / 背包网格 / 口袋 / 快捷栏 / 主背包，全部是
 * {@link LoadoutMenu} 的真实槽位，拖拽走原版通道）；右边是交易行的快捷购买面板，
 * 点一件商品会先弹确认框再下单；底部三个按钮是「上次起装 / 保存当前起装 / 关闭」。</p>
 *
 * <p><b>为什么买装要弹确认框</b>（用户原话「涉及购买的要弹窗提示」）：交易行的价格是浮动的，
 * 快捷购买又在配装界面里、离「点一下」只差一次点击，不确认很容易误购。
 * 弹窗里把<b>单价、数量、总价</b>三样都摆出来，玩家在扣钱之前能看清这一下要花多少。</p>
 *
 * <p>界面本身不持有任何权威状态：装备内容来自 {@code SyncGearPacket} 的影子容器，
 * 「上次起装」有没有存过来自 {@code S2CLoadoutStatePacket}，价格与库存来自
 * {@code SyncTradeCatalogPacket}。所有写操作都发网络包，等回执再刷新。</p>
 */
public class LoadoutScreen extends AbstractContainerScreen<LoadoutMenu>
        implements DnScreenFeedback, DnOverlayTooltips {

    /** 右侧交易面板宽度。 */
    private static final int TRADE_W = 164;
    /** 面板内边距。 */
    private static final int PAD = 6;
    /** 底部按钮高度。 */
    private static final int BTN_H = 18;
    /** 底部按钮之间的间隙。 */
    private static final int BTN_GAP = 4;
    /** 商品行高。 */
    private static final int ROW_H = 18;
    /** 可见商品行数。 */
    private static final int VISIBLE_ROWS = 8;
    /** 确认弹窗尺寸。 */
    private static final int CONFIRM_W = 220;
    private static final int CONFIRM_H = 104;
    /** 统一提示层的 z 抬升量（与 {@link GearScreen} 一致）。 */
    private static final int TOOLTIP_Z = 1000;
    /** 一次最多买几件（与服务端 {@code C2SLoadoutBuyPacket.MAX_QTY} 一致）。 */
    private static final int MAX_QTY = 64;

    private int panelW;
    private int panelH;
    private float uiScale = 1f;

    /** 左侧内容区宽度（由菜单按装备实际宽度算出）。 */
    private int leftW;
    /** 右侧交易面板左上角（相对面板）。 */
    private int tradeX;

    /** 当前选中的分类下标（0 = 第一个分类）。 */
    private int categoryIndex;
    /** 商品列表滚动行。 */
    private int goodsScroll;

    /** 确认弹窗：待确认的商品（null = 没弹）。 */
    private SyncTradeCatalogPacket.Good pending;
    /** 确认弹窗里的数量。 */
    private int pendingQty = 1;
    /** 底部状态行。 */
    private String statusLine = "";

    public LoadoutScreen(LoadoutMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
    }

    @Override
    protected void init() {
        this.leftW = menu.panelWidth();
        this.tradeX = leftW + PAD;
        this.panelW = leftW + PAD + TRADE_W + PAD;
        this.panelH = menu.panelHeight() + BTN_H + PAD * 2;
        this.imageWidth = panelW;
        this.imageHeight = panelH;
        super.init();
        this.uiScale = Math.min(1f, Math.min(
                this.width / (float) (panelW + 12),
                this.height / (float) (panelH + 12)));
        if (this.uiScale <= 0.1f) {
            this.uiScale = 0.1f;
        }
        this.leftPos = (int) ((this.width / this.uiScale - panelW) / 2);
        this.topPos = (int) ((this.height / this.uiScale - panelH) / 2);
    }

    // ==================================================================
    // 渲染
    // ==================================================================

    @Override
    protected void renderBg(GuiGraphics gg, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;
        // 底板 + 左侧高光 + 标题条（与装备容器界面同一套画法，视觉上属于同一个家族）
        gg.fill(x, y, x + panelW, y + panelH, DnUiTheme.PANEL_BACKGROUND);
        gg.fill(x, y, x + 1, y + panelH, DnUiTheme.EDGE_LIGHT);
        gg.fill(x + 4, y + 4, x + panelW - 4, y + 18, DnUiTheme.HEADER_BACKGROUND);
        gg.fill(x + 4, y + 4, x + 5, y + 18, DnUiTheme.EDGE_DARK);

        // 左右分栏线
        gg.fill(x + leftW + 2, y + 22, x + leftW + 3, y + panelH - 2, DnUiTheme.EDGE_DARK);

        // 槽位底
        for (Slot slot : this.menu.slots) {
            if (slot == null) {
                continue;
            }
            DnUiTheme.drawSlotBackdrop(gg, x + slot.x, y + slot.y);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics gg, int mouseX, int mouseY) {
        DnUiTheme.drawStringWithShadow(gg, this.font,
                Component.translatable("gui.dn.loadout.title"), PAD, 7, DnUiTheme.TEXT_PRIMARY);

        // 两个装备网格的标题
        DnUiTheme.drawSectionLabel(gg, this.font, Component.translatable("gui.dn.gear.rig"),
                LoadoutMenu.RIG_X, LoadoutMenu.GEAR_TOP - 11, 80, DnUiTheme.SECTION_TEXT);
        DnUiTheme.drawSectionLabel(gg, this.font, Component.translatable("gui.dn.gear.backpack"),
                LoadoutMenu.BACKPACK_X, LoadoutMenu.GEAR_TOP - 11, 80, DnUiTheme.SECTION_TEXT);

        // 玩家区标题
        int playerTop = menu.playerTop();
        DnUiTheme.drawSectionLabel(gg, this.font, Component.translatable("gui.dn.loadout.pockets"),
                LoadoutMenu.RIG_X, playerTop - 11, 60, DnUiTheme.SECTION_TEXT);
        DnUiTheme.drawSectionLabel(gg, this.font, Component.translatable("gui.dn.loadout.hotbar"),
                LoadoutMenu.RIG_X, playerTop + LoadoutMenu.CELL + 4 - 11, 60, DnUiTheme.SECTION_TEXT);

        // 右侧交易面板
        DnUiTheme.drawSectionLabel(gg, this.font, Component.translatable("gui.dn.loadout.trade"),
                tradeX + PAD, 22, TRADE_W - PAD * 2, DnUiTheme.SECTION_TEXT);
        renderCategoryRow(gg);
        renderGoods(gg);

        // 底部状态行
        if (!statusLine.isEmpty()) {
            DnUiTheme.drawStringWithShadow(gg, this.font, statusLine,
                    LoadoutMenu.RIG_X, panelH - BTN_H - PAD * 2 - 10, DnUiTheme.TEXT_WARNING);
        }
    }

    /** 分类切换行（← 分类名 →）。 */
    private void renderCategoryRow(GuiGraphics gg) {
        List<SyncTradeCatalogPacket.Category> cats = TradeClientState.categories();
        int y = 34;
        int x = tradeX + PAD;
        int w = TRADE_W - PAD * 2;
        DnPanelTheme.drawButton(gg, this.font, x, y, w, 16,
                categoryLabel(cats), DnPanelTheme.TEXT_MAIN, !cats.isEmpty(), -1, -1);
    }

    private String categoryLabel(List<SyncTradeCatalogPacket.Category> cats) {
        if (cats.isEmpty()) {
            return Component.translatable("gui.dn.loadout.trade.empty").getString();
        }
        int idx = Math.max(0, Math.min(categoryIndex, cats.size() - 1));
        return "< " + cats.get(idx).name + " >";
    }

    /** 商品列表。 */
    private void renderGoods(GuiGraphics gg) {
        List<SyncTradeCatalogPacket.Good> goods = visibleGoods();
        int x = tradeX + PAD;
        int top = 54;
        int w = TRADE_W - PAD * 2;
        if (goods.isEmpty()) {
            DnUiTheme.drawEmptyBlock(gg, this.font,
                    Component.translatable("gui.dn.loadout.trade.no_goods"), x, top, w);
            return;
        }
        int maxScroll = Math.max(0, goods.size() - VISIBLE_ROWS);
        goodsScroll = Math.max(0, Math.min(goodsScroll, maxScroll));
        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int index = goodsScroll + row;
            if (index >= goods.size()) {
                break;
            }
            SyncTradeCatalogPacket.Good g = goods.get(index);
            int y = top + row * ROW_H;
            boolean usable = g.buyCode == 0;
            gg.fill(x, y, x + w, y + ROW_H - 1, DnUiTheme.SLOT_BACKGROUND);
            // 图标
            ItemStack icon = itemStackOf(g);
            if (!icon.isEmpty()) {
                gg.renderItem(icon, x + 1, y);
            }
            // 名称（截断到给价格留出空间）
            String name = DnUiTheme.truncatePx(this.font, g.displayName, w - 58);
            DnUiTheme.drawStringWithShadow(gg, this.font, name, x + 19, y + 5,
                    usable ? DnUiTheme.TEXT_PRIMARY : DnUiTheme.TEXT_MUTED);
            // 价格
            String price = usable
                    ? FormatUtil.plain(g.buyPrice)
                    : Component.translatable("gui.dn.loadout.trade.locked").getString();
            int priceW = this.font.width(price);
            DnUiTheme.drawStringWithShadow(gg, this.font, price, x + w - priceW - 2, y + 5,
                    usable ? DnUiTheme.SECTION_TEXT : DnUiTheme.TEXT_MUTED);
        }
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        gg.fill(0, 0, this.width, this.height, DnUiTheme.worldColor(DnUiTheme.WORLD_BACKGROUND));
        gg.pose().pushPose();
        gg.pose().scale(uiScale, uiScale, 1f);
        int sx = (int) (mouseX / uiScale);
        int sy = (int) (mouseY / uiScale);
        super.render(gg, sx, sy, partialTick);
        DnUiTheme.drawHoveredSlot(gg, this.hoveredSlot, this.leftPos, this.topPos);
        renderBottomButtons(gg, sx, sy);
        if (pending != null) {
            renderConfirm(gg, sx, sy);
        }
        gg.pose().popPose();
    }

    private void renderBottomButtons(GuiGraphics gg, int mouseX, int mouseY) {
        int y = panelH - BTN_H - PAD;
        int w = (leftW - LoadoutMenu.RIG_X * 2 - BTN_GAP * 2) / 3;
        boolean hasSnapshot = ClientLoadoutState.hasSnapshot();
        DnPanelTheme.drawButton(gg, this.font, LoadoutMenu.RIG_X, y, w, BTN_H,
                Component.translatable("gui.dn.loadout.btn_apply").getString(),
                hasSnapshot ? DnPanelTheme.TEXT_MAIN : DnPanelTheme.TEXT_DIM, hasSnapshot, mouseX, mouseY);
        DnPanelTheme.drawButton(gg, this.font, LoadoutMenu.RIG_X + w + BTN_GAP, y, w, BTN_H,
                Component.translatable("gui.dn.loadout.btn_save").getString(),
                DnPanelTheme.TEXT_MAIN, true, mouseX, mouseY);
        DnPanelTheme.drawButton(gg, this.font, LoadoutMenu.RIG_X + (w + BTN_GAP) * 2, y, w, BTN_H,
                Component.translatable("gui.dn.loadout.btn_close").getString(),
                DnPanelTheme.TEXT_MAIN, true, mouseX, mouseY);
    }

    /** 购买确认弹窗。 */
    private void renderConfirm(GuiGraphics gg, int mouseX, int mouseY) {
        int x = (panelW - CONFIRM_W) / 2;
        int y = (panelH - CONFIRM_H) / 2;
        // 先压暗整块面板，让弹窗成为唯一焦点
        gg.fill(0, 0, panelW, panelH, 0xA0000000);
        DnUiTheme.drawPanel(gg, this.font, x, y, CONFIRM_W, CONFIRM_H,
                Component.translatable("gui.dn.loadout.confirm.title"));

        String name = DnUiTheme.truncatePx(this.font, pending.displayName, CONFIRM_W - PAD * 2);
        DnUiTheme.drawStringWithShadow(gg, this.font, name, x + PAD, y + 26, DnUiTheme.TEXT_PRIMARY);
        DnUiTheme.drawStringWithShadow(gg, this.font,
                Component.translatable("gui.dn.loadout.confirm.unit", FormatUtil.plain(pending.buyPrice)),
                x + PAD, y + 40, DnUiTheme.TEXT_MUTED);
        DnUiTheme.drawStringWithShadow(gg, this.font,
                Component.translatable("gui.dn.loadout.confirm.total",
                        FormatUtil.plain(pending.buyPrice * pendingQty)),
                x + PAD, y + 52, DnUiTheme.SECTION_TEXT);

        // 数量行：- N +
        int qtyY = y + 66;
        DnPanelTheme.drawButton(gg, this.font, x + PAD, qtyY, 16, 14, "-",
                DnPanelTheme.TEXT_MAIN, pendingQty > 1, mouseX, mouseY);
        DnUiTheme.drawStringWithShadow(gg, this.font, Integer.toString(pendingQty),
                x + PAD + 22, qtyY + 3, DnUiTheme.TEXT_PRIMARY);
        DnPanelTheme.drawButton(gg, this.font, x + PAD + 44, qtyY, 16, 14, "+",
                DnPanelTheme.TEXT_MAIN, pendingQty < buyLimit(), mouseX, mouseY);

        // 确认 / 取消
        int btnW = (CONFIRM_W - PAD * 3) / 2;
        int btnY = y + CONFIRM_H - 22;
        DnPanelTheme.drawButton(gg, this.font, x + PAD, btnY, btnW, 16,
                Component.translatable("gui.dn.loadout.confirm.ok").getString(),
                DnPanelTheme.TEXT_GREEN, true, mouseX, mouseY);
        DnPanelTheme.drawButton(gg, this.font, x + PAD * 2 + btnW, btnY, btnW, 16,
                Component.translatable("gui.dn.loadout.confirm.cancel").getString(),
                DnPanelTheme.TEXT_RED, true, mouseX, mouseY);
    }

    /** 原版槽位高亮置空（改用统一的悬停金框）。 */
    @Override
    public int getSlotColor(int index) {
        return 0;
    }

    /** 原版时机的提示绘制被接管（见 {@link DnOverlayTooltips}）。 */
    @Override
    protected void renderTooltip(GuiGraphics gg, int mouseX, int mouseY) {
        // 故意留空
    }

    @Override
    public void dnRenderTooltips(GuiGraphics gg, int mouseX, int mouseY) {
        if (com.deltanexus.system.client.GearWindowState.isOverWindow(mouseX, mouseY)) {
            return;
        }
        gg.pose().pushPose();
        gg.pose().scale(uiScale, uiScale, 1f);
        gg.pose().translate(0, 0, TOOLTIP_Z);
        int sx = (int) (mouseX / uiScale);
        int sy = (int) (mouseY / uiScale);
        DnUiTheme.redrawCarriedItem(gg, this.font, this.menu.getCarried(), sx, sy);
        super.renderTooltip(gg, sx, sy);
        gg.pose().popPose();
    }

    // ==================================================================
    // 交互
    // ==================================================================

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double sx = mouseX / uiScale;
        double sy = mouseY / uiScale;
        if (pending != null) {
            return clickConfirm(sx, sy);
        }
        if (button == 0 && clickTradePanel(sx, sy)) {
            return true;
        }
        if (button == 0 && clickBottomButtons(sx, sy)) {
            return true;
        }
        return super.mouseClicked(sx, sy, button);
    }

    /** 底部三按钮。 */
    private boolean clickBottomButtons(double mx, double my) {
        int y = panelH - BTN_H - PAD;
        int w = (leftW - LoadoutMenu.RIG_X * 2 - BTN_GAP * 2) / 3;
        if (my < y || my >= y + BTN_H) {
            return false;
        }
        if (DnUiTheme.inRect(mx, my, LoadoutMenu.RIG_X, y, w, BTN_H)) {
            if (!ClientLoadoutState.hasSnapshot()) {
                statusLine = Component.translatable("gui.dn.loadout.hint.no_snapshot").getString();
                return true;
            }
            PacketHandler.sendToServer(new C2SLoadoutApplyPacket());
            return true;
        }
        int x2 = LoadoutMenu.RIG_X + w + BTN_GAP;
        if (DnUiTheme.inRect(mx, my, x2, y, w, BTN_H)) {
            PacketHandler.sendToServer(new C2SLoadoutSavePacket());
            return true;
        }
        int x3 = LoadoutMenu.RIG_X + (w + BTN_GAP) * 2;
        if (DnUiTheme.inRect(mx, my, x3, y, w, BTN_H)) {
            onClose();
            return true;
        }
        return false;
    }

    /** 交易面板：分类行 / 商品行。 */
    private boolean clickTradePanel(double mx, double my) {
        int x = tradeX + PAD;
        int w = TRADE_W - PAD * 2;
        if (mx < x || mx >= x + w) {
            return false;
        }
        // 分类行：左半上一类、右半下一类
        if (my >= 34 && my < 50) {
            List<SyncTradeCatalogPacket.Category> cats = TradeClientState.categories();
            if (cats.isEmpty()) {
                return false;
            }
            int idx = Math.max(0, Math.min(categoryIndex, cats.size() - 1));
            categoryIndex = mx < x + w / 2
                    ? (idx - 1 + cats.size()) % cats.size()
                    : (idx + 1) % cats.size();
            goodsScroll = 0;
            return true;
        }
        // 商品行
        int top = 54;
        if (my < top || my >= top + VISIBLE_ROWS * ROW_H) {
            return false;
        }
        int row = (int) ((my - top) / ROW_H);
        List<SyncTradeCatalogPacket.Good> goods = visibleGoods();
        int index = goodsScroll + row;
        if (index < 0 || index >= goods.size()) {
            return false;
        }
        SyncTradeCatalogPacket.Good g = goods.get(index);
        if (g.buyCode != 0) {
            statusLine = Component.translatable("gui.dn.loadout.hint.not_buyable").getString();
            return true;
        }
        pending = g;
        pendingQty = 1;
        return true;
    }

    /** 确认弹窗内的点击。 */
    private boolean clickConfirm(double mx, double my) {
        int x = (panelW - CONFIRM_W) / 2;
        int y = (panelH - CONFIRM_H) / 2;
        if (!DnUiTheme.inRect(mx, my, x, y, CONFIRM_W, CONFIRM_H)) {
            pending = null;
            return true;
        }
        int qtyY = y + 66;
        if (DnUiTheme.inRect(mx, my, x + PAD, qtyY, 16, 14)) {
            pendingQty = Math.max(1, pendingQty - 1);
            return true;
        }
        if (DnUiTheme.inRect(mx, my, x + PAD + 44, qtyY, 16, 14)) {
            pendingQty = Math.min(buyLimit(), pendingQty + 1);
            return true;
        }
        int btnW = (CONFIRM_W - PAD * 3) / 2;
        int btnY = y + CONFIRM_H - 22;
        if (DnUiTheme.inRect(mx, my, x + PAD, btnY, btnW, 16)) {
            PacketHandler.sendToServer(new C2SLoadoutBuyPacket(
                    pending.id, pendingQty, LoadoutService.SLOT_AUTO));
            pending = null;
            return true;
        }
        if (DnUiTheme.inRect(mx, my, x + PAD * 2 + btnW, btnY, btnW, 16)) {
            pending = null;
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        double sx = mouseX / uiScale;
        double sy = mouseY / uiScale;
        int x = tradeX + PAD;
        int w = TRADE_W - PAD * 2;
        if (DnUiTheme.inRect(sx, sy, x, 54, w, VISIBLE_ROWS * ROW_H)) {
            int maxScroll = Math.max(0, visibleGoods().size() - VISIBLE_ROWS);
            goodsScroll = Math.max(0, Math.min(goodsScroll - (int) Math.signum(delta), maxScroll));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return super.mouseReleased(mouseX / uiScale, mouseY / uiScale, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return super.mouseDragged(mouseX / uiScale, mouseY / uiScale, button, dragX / uiScale, dragY / uiScale);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (pending != null && keyCode == 256) {
            // Esc 先关弹窗，再按一次才关界面
            pending = null;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    // ==================================================================
    // 数据
    // ==================================================================

    /** 当前分类下的商品（分类为空时返回全部）。 */
    private List<SyncTradeCatalogPacket.Good> visibleGoods() {
        List<SyncTradeCatalogPacket.Good> all = TradeClientState.goods();
        List<SyncTradeCatalogPacket.Category> cats = TradeClientState.categories();
        if (cats.isEmpty()) {
            return all;
        }
        int idx = Math.max(0, Math.min(categoryIndex, cats.size() - 1));
        String catId = cats.get(idx).id;
        List<SyncTradeCatalogPacket.Good> out = new ArrayList<>();
        for (SyncTradeCatalogPacket.Good g : all) {
            if (catId.equals(g.categoryId)) {
                out.add(g);
            }
        }
        return out;
    }

    /** 这一单最多能买几件（受购买上限与数量上限双重限制）。 */
    private int buyLimit() {
        if (pending == null) {
            return 1;
        }
        int limit = pending.buyLimit > 0 ? pending.buyLimit : MAX_QTY;
        return Math.max(1, Math.min(limit, MAX_QTY));
    }

    private ItemStack itemStackOf(SyncTradeCatalogPacket.Good g) {
        ItemStack stack = ItemStack.EMPTY;
        if (g == null || g.itemId == null || g.itemId.isEmpty()) {
            return stack;
        }
        var item = ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(g.itemId));
        if (item == null) {
            return stack;
        }
        stack = new ItemStack(item, 1);
        if (g.nbt != null && !g.nbt.isEmpty()) {
            var tag = NbtMatcher.parseTag(g.nbt);
            if (tag != null) {
                stack.setTag(tag);
            }
        }
        return stack;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
