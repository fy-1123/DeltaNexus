package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.client.TradeClientState;
import com.deltanexus.system.client.loadout.ClientLoadoutState;
import com.deltanexus.system.common.FormatUtil;
import com.deltanexus.system.common.NbtMatcher;
import com.deltanexus.system.menu.LoadoutEquipSlot;
import com.deltanexus.system.menu.LoadoutMenu;
import com.deltanexus.system.menu.LoadoutSlot;
import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.server.LoadoutService;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SLoadoutApplyPacket;
import com.deltanexus.system.network.packet.C2SLoadoutBuyPacket;
import com.deltanexus.system.network.packet.C2SLoadoutSavePacket;
import com.deltanexus.system.network.packet.SyncTradeCatalogPacket;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 行前战备界面（B11c，用户 m08885 第 4 条）：一屏之内把「配装」和「买装」做完。
 *
 * <p>左边是身上这一套：<b>中间一个玩家模型，四周四个装备槽</b>（头盔 / 胸甲 / 胸挂 / 背包，
 * 用户 m12796 参照图2 指定的形态），下面是胸挂网格 / 背包网格 / 口袋 / 快捷栏 / 主背包，
 * 全部是 {@link LoadoutMenu} 的真实槽位，拖拽走原版通道；右边是交易行的快捷购买面板，
 * 点一件商品会先弹确认框再下单；底部三个按钮是「上次起装 / 保存当前起装 / 关闭」。</p>
 *
 * <h2>★ 坐标系（踩过的坑，改这个文件前必读）</h2>
 * <p>这个界面里混着两套坐标系，搞混过一次（用户 m12796「UI错位(图1)」）：</p>
 * <ul>
 *   <li>{@link #renderLabels} 由原版 {@code AbstractContainerScreen.render} 在
 *       {@code pushPose + translate(leftPos, topPos)} <b>之内</b>调用（字节码实证：translate 在
 *       offset 53-73，renderLabels 在 offset 201，popPose 在 519），所以它内部写<b>面板相对坐标</b>，
 *       <b>不能</b>再加 {@code leftPos/topPos}。</li>
 *   <li>{@code render()} 里 {@code super.render(...)} <b>之后</b>自己调用的
 *       {@link #renderBottomButtons} / {@link #renderConfirm} 已经出了那个 translate，
 *       所以它们<b>必须</b>自己加 {@code leftPos/topPos}，否则就会像图1 那样画到屏幕左上角去。</li>
 *   <li>鼠标坐标：{@code mouseX/mouseY} 是屏幕坐标，先除以 {@link #uiScale} 得到
 *       「逻辑屏幕坐标」（原版槽位命中用的就是这套，所以必须原样传给 {@code super}）；
 *       再减 {@code leftPos/topPos} 才是面板坐标，自绘控件的命中判定用这一套。</li>
 * </ul>
 *
 * <p><b>为什么买装要弹确认框</b>（用户原话「涉及购买的要弹窗提示」）：交易行的价格是浮动的，
 * 快捷购买又在配装界面里、离「点一下」只差一次点击，不确认很容易误购。
 * 弹窗里把<b>单价、数量、总价</b>三样都摆出来，玩家在扣钱之前能看清这一下要花多少。</p>
 *
 * <p><b>交易行为什么按槽位筛选</b>（用户 m12796 原话「交易行是在点击头盔，护甲，背包，胸挂
 * 检查所有符合指定类型的商品」）：点中某个装备槽后，右侧只列<b>这个槽能装的东西</b>，
 * 买完直接落到那个槽里。判定统一走 {@link LoadoutSlot#accepts}——头盔胸甲问原版
 * {@code ItemStack#canEquip}，胸挂背包问 {@code GearConfig.kindOf}，与真正能不能放进去
 * 是同一套规则，不会出现「列表里有、点下去放不进」。</p>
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
    /** 商品列表的顶部（相对面板）。分类行 34..50，筛选行 52..70。 */
    private static final int GOODS_TOP = 72;
    /** 确认弹窗尺寸。 */
    private static final int CONFIRM_W = 220;
    private static final int CONFIRM_H = 104;
    /** 统一提示层的 z 抬升量（与 {@link GearScreen} 一致）。 */
    private static final int TOOLTIP_Z = 1000;
    /** 一次最多买几件（与服务端 {@code C2SLoadoutBuyPacket.MAX_QTY} 一致）。 */
    private static final int MAX_QTY = 64;
    /** 玩家模型的绘制缩放（与原版背包界面同量级）。 */
    private static final int MODEL_SCALE = 48;
    /** 标题带高度（与终端 / 队伍 / 大厅共用，见 {@link DnConfigChrome#HEADER_BAR_H}）。 */
    private static final int HEADER_BAR_H = DnConfigChrome.HEADER_BAR_H;

    private int panelW;
    private int panelH;
    private float uiScale = 1f;

    /** 左侧内容区宽度（由菜单按装备实际宽度算出）。 */
    private int leftW;
    /** 右侧交易面板左上角（相对面板）。 */
    private int tradeX;
    /** 装备区整块的左边距（相对面板，居中算出来）。 */
    private int equipOrigin;

    /** 当前选中的分类下标（0 = 第一个分类）。 */
    private int categoryIndex;
    /** 商品列表滚动行。 */
    private int goodsScroll;
    /** 当前选中的装备槽（null = 不筛选，列全部分类的商品）。 */
    @Nullable
    private LoadoutSlot selectedSlot;

    /** 30 期性能：无槽位过滤时的可见商品缓存（按目录 revision + 分类失效）。 */
    private long goodsCacheRevision = Long.MIN_VALUE;
    private String goodsCacheCategory;
    private List<SyncTradeCatalogPacket.Good> goodsCache = List.of();
    /** 30 期性能：物品图标栈缓存（按目录 revision 失效）。 */
    private long stackCacheRevision = Long.MIN_VALUE;
    private final java.util.Map<String, ItemStack> stackCache = new java.util.HashMap<>();

    /** 确认弹窗：待确认的商品（null = 没弹）。 */
    private SyncTradeCatalogPacket.Good pending;
    /** 确认弹窗里的数量。 */
    private int pendingQty = 1;
    /** 底部状态行。 */
    private String statusLine = "";
    /**
     * 点过「保存当前起装」、正在等服务端回执（用户 m13853）。
     *
     * <p>为什么不在点击时直接 {@code onClose()} + 回 DFS：保存要落仓库、要算「存了几件」，
     * 服务端还没回话就把界面关了，玩家会先看到一帧空世界、再看到 DFS 页，中间那段是黑的。
     * 记下意图，等 {@link com.deltanexus.system.client.loadout.ClientLoadoutState#revision()}
     * 变了（= 回执到了）再一起做「关界面 + 回 DFS」。</p>
     */
    private boolean pendingReturnToDfs;
    /** 点保存那一刻的回执版本号；回执把它推高就说明本次保存已经落盘。 */
    private int saveRevision = -1;

    public LoadoutScreen(LoadoutMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
    }

    @Override
    protected void init() {
        this.leftW = menu.panelWidth();
        this.equipOrigin = LoadoutMenu.equipOriginX(leftW);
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
        // B12-C：面板本体走共用 chrome（不透明底 + 1px 冷灰描边 + 顶部高光线），
        // 标题带由 renderLabels 里的 headerBar/titleInBar 画——本方法只负责容器底与分栏线。
        DnConfigChrome.panel(gg, x, y, panelW, panelH);

        // 左右分栏线
        gg.fill(x + leftW + 2, y + 22, x + leftW + 3, y + panelH - 2, DnTokens.BORDER_FAINT);

        // 装备区底色：给模型一个落脚的地方，也让四个槽看起来是「围着人」而不是散在地上。
        // 用不透明的 BG_SURFACE——半透明槽底叠在它上面才有层次，不会留一块更亮的洞。
        int ex = x + equipOrigin;
        int ey = y + LoadoutMenu.EQUIP_TOP;
        gg.fill(ex - 3, ey - 3, ex + LoadoutMenu.EQUIP_W + 3, ey + LoadoutMenu.EQUIP_H, DnTokens.BG_SURFACE);

        // 玩家模型（画在槽位底之前：模型只占中间那一块，槽位不会盖到它）
        renderPlayerModel(gg, mouseX, mouseY);

        // 槽位底
        for (Slot slot : this.menu.slots) {
            if (slot == null) {
                continue;
            }
            DnUiTheme.drawSlotBackdrop(gg, x + slot.x, y + slot.y);
        }

        // 选中 / 悬停的装备槽描边
        renderEquipHighlights(gg, mouseX, mouseY);
    }

    /**
     * 中间那个玩家模型。
     *
     * <p><b>★ 画完必须清深度缓冲</b>：原版 {@code renderEntityInInventory} 把模型画在 {@code z=50}
     * 附近并写深度，深度测试是 LEQUAL，后画的 GUI 面板/提示框在被模型覆盖处会被判成
     * 「在模型后面」而整块丢弃——表现是人物盖住窗口。{@code DnUiTheme.drawPlayerPreview}
     * 里已经踩过这个坑并写了同样的两行，这里照抄。</p>
     */
    private void renderPlayerModel(GuiGraphics gg, int mouseX, int mouseY) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) {
            return;
        }
        int cx = this.leftPos + LoadoutMenu.modelCenterX(equipOrigin);
        int feet = this.topPos + LoadoutMenu.modelFeetY();
        // 鼠标是逻辑屏幕坐标，模型要面板坐标，所以先减 leftPos/topPos 再算朝向
        float lookX = (float) (cx - (mouseX - this.leftPos));
        float lookY = (float) ((feet - 24) - (mouseY - this.topPos));
        InventoryScreen.renderEntityInInventoryFollowsMouse(
                gg, cx, feet, MODEL_SCALE, lookX, lookY, mc.player);
        gg.flush();
        RenderSystem.clear(256, Minecraft.ON_OSX);
    }

    /** 四个装备槽的选中 / 悬停描边。 */
    private void renderEquipHighlights(GuiGraphics gg, int mouseX, int mouseY) {
        for (LoadoutSlot kind : LoadoutSlot.values()) {
            int sx = this.leftPos + menu.equipSlot(kind).x;
            int sy = this.topPos + menu.equipSlot(kind).y;
            boolean selected = selectedSlot == kind;
            boolean hovered = mouseX >= sx && mouseX < sx + 18 && mouseY >= sy && mouseY < sy + 18;
            if (selected) {
                DnUiTheme.drawSlotHover(gg, sx - 1, sy - 1);
            } else if (hovered) {
                DnUiTheme.drawSlotHover(gg, sx, sy);
            }
        }
    }

    @Override
    protected void renderLabels(GuiGraphics gg, int mouseX, int mouseY) {
        // ---- 标题（面板坐标；gg 已被原版 translate 到 leftPos/topPos）----
        // ★ 原版把屏幕坐标的 mouseX/mouseY 原样传进来，自绘控件要面板坐标，这里先减一次。
        int hx = mouseX - this.leftPos;
        int hy = mouseY - this.topPos;
        DnConfigChrome.headerBar(gg, 0, 0, panelW, HEADER_BAR_H);
        DnConfigChrome.titleInBar(gg, this.font, 0, 0, panelW, HEADER_BAR_H,
                Component.translatable("gui.dn.loadout.title"));

        // ---- 装备区：四个槽的标签 ----
        for (LoadoutSlot kind : LoadoutSlot.values()) {
            LoadoutEquipSlot slot = menu.equipSlot(kind);
            // 装备槽标签只有 26px 可用宽度，走纯文字（sectionHeader 的金色短竖条会挤掉文字）。
            gg.drawString(this.font, Component.translatable(kind.labelKey()).getString(),
                    slot.x, slot.y - 11, DnTokens.TEXT_SECONDARY, false);
        }

        // ---- 两个装备网格的标题 ----
        gg.drawString(this.font, Component.translatable("gui.dn.gear.rig").getString(),
                LoadoutMenu.RIG_X, LoadoutMenu.GEAR_TOP - 11, DnTokens.TEXT_SECONDARY, false);
        gg.drawString(this.font, Component.translatable("gui.dn.gear.backpack").getString(),
                LoadoutMenu.BACKPACK_X, LoadoutMenu.GEAR_TOP - 11, DnTokens.TEXT_SECONDARY, false);

        // ---- 玩家区标题（组间距由 LoadoutMenu.GROUP_GAP 保证，不再压叠）----
        gg.drawString(this.font, Component.translatable("gui.dn.loadout.pockets").getString(),
                LoadoutMenu.RIG_X, menu.playerTop() - 11, DnTokens.TEXT_SECONDARY, false);
        gg.drawString(this.font, Component.translatable("gui.dn.loadout.hotbar").getString(),
                LoadoutMenu.RIG_X, menu.hotbarY() - 11, DnTokens.TEXT_SECONDARY, false);

        // ---- 右侧交易面板 ----
        DnConfigChrome.sectionHeader(gg, this.font, tradeX + PAD, 20, TRADE_W - PAD * 2,
                Component.translatable("gui.dn.loadout.trade"));
        renderCategoryRow(gg, hx, hy);
        renderFilterRow(gg);
        renderGoods(gg, hx, hy);

        // ---- 底部状态行 ----
        if (!statusLine.isEmpty()) {
            gg.drawString(this.font,
                    DnConfigChrome.ellipsize(this.font, statusLine, leftW - LoadoutMenu.RIG_X),
                    LoadoutMenu.RIG_X, panelH - BTN_H - PAD * 2 - 10, DnTokens.WARN, false);
        }
    }

    /** 分类切换行（← 分类名 →）。 */
    private void renderCategoryRow(GuiGraphics gg, int hoverX, int hoverY) {
        List<SyncTradeCatalogPacket.Category> cats = TradeClientState.categories();
        int x = tradeX + PAD;
        int w = TRADE_W - PAD * 2;
        DnConfigChrome.button(gg, font, x, 34, w, 16,
                Component.literal(categoryLabel(cats)),
                DnConfigChrome.inRect(hoverX, hoverY, x, 34, w, 16), !cats.isEmpty());
    }

    /**
     * 筛选行：显示当前选中的装备槽（或「全部」）。
     *
     * <p>这一行是这个界面里<b>唯一</b>说明「为什么商品只剩这些」的地方——用户点了槽位之后
     * 列表会突然变短，没有这一行会以为是交易行没数据。</p>
     */
    private void renderFilterRow(GuiGraphics gg) {
        int x = tradeX + PAD;
        int w = TRADE_W - PAD * 2;
        String text = selectedSlot == null
                ? Component.translatable("gui.dn.loadout.filter.all").getString()
                : Component.translatable("gui.dn.loadout.filter.only",
                        Component.translatable(selectedSlot.labelKey()).getString()).getString();
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, text, w), x, 56,
                selectedSlot == null ? DnTokens.TEXT_FAINT : DnTokens.ACCENT, false);
    }

    private String categoryLabel(List<SyncTradeCatalogPacket.Category> cats) {
        if (cats.isEmpty()) {
            return Component.translatable("gui.dn.loadout.trade.empty").getString();
        }
        int idx = Math.max(0, Math.min(categoryIndex, cats.size() - 1));
        return "< " + cats.get(idx).name + " >";
    }

    /** 商品列表。{@code hoverX/hoverY} 是面板坐标。 */
    private void renderGoods(GuiGraphics gg, int hoverX, int hoverY) {
        List<SyncTradeCatalogPacket.Good> goods = visibleGoods();
        int x = tradeX + PAD;
        int w = TRADE_W - PAD * 2;
        if (goods.isEmpty()) {
            String empty = Component.translatable(selectedSlot == null
                    ? "gui.dn.loadout.trade.no_goods"
                    : "gui.dn.loadout.trade.no_goods_slot").getString();
            gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, empty, w),
                    x, GOODS_TOP + 4, DnTokens.TEXT_FAINT, false);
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
            int y = GOODS_TOP + row * ROW_H;
            boolean usable = g.buyCode == 0;
            boolean hovered = DnConfigChrome.inRect(hoverX, hoverY, x, y, w, ROW_H - 1);
            DnConfigChrome.listRow(gg, x, y, w, ROW_H - 1, hovered, false);
            ItemStack icon = itemStackOf(g);
            if (!icon.isEmpty()) {
                gg.renderItem(icon, x + 1, y);
            }
            String name = DnConfigChrome.ellipsize(this.font, g.displayName, w - 58);
            gg.drawString(this.font, name, x + 19, y + 5,
                    usable ? DnTokens.TEXT_PRIMARY : DnTokens.TEXT_FAINT, false);
            String price = usable
                    ? FormatUtil.plain(g.buyPrice)
                    : Component.translatable("gui.dn.loadout.trade.locked").getString();
            int priceW = this.font.width(price);
            gg.drawString(this.font, price, x + w - priceW - 2, y + 5,
                    usable ? DnTokens.ACCENT : DnTokens.TEXT_FAINT, false);
        }
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        gg.fill(0, 0, this.width, this.height, DnTokens.SCRIM);
        gg.pose().pushPose();
        gg.pose().scale(uiScale, uiScale, 1f);
        int sx = (int) (mouseX / uiScale);
        int sy = (int) (mouseY / uiScale);
        super.render(gg, sx, sy, partialTick);
        DnUiTheme.drawHoveredSlot(gg, this.hoveredSlot, this.leftPos, this.topPos);
        // ★ 这两个在 super.render 之后（pose 已 pop），必须自己加 leftPos/topPos
        renderBottomButtons(gg, sx, sy);
        if (pending != null) {
            renderConfirm(gg, sx, sy);
        }
        gg.pose().popPose();
    }

    /**
     * 每帧检查「保存回执到了没」，到了就关界面并回<b>搜打撤大厅</b>（用户 m13853 / m13190 第 8 条）。
     *
     * <p><b>为什么是搜打撤大厅而不是 DFS 开始游戏页</b>：用户原话是
     * <i>「怎么点他跳转到 dfs 的特勤处，我要跳到 raid 界面」</i>。原来的
     * {@code DfsScreens.openStartGameScreen()} 把玩家丢回 DFS 自己的开始游戏页，
     * 那正是「特勤处」那一套壳；保存完起装之后玩家真正要做的下一件事是<b>匹配进图</b>，
     * 所以应该落在本模组的搜打撤大厅 {@link MatchLobbyScreen}。</p>
     *
     * <p><b>为什么要先 {@code onClose()} 再开新界面</b>：{@code onClose()} 会走原版的
     * 「关菜单 + 回到上一屏」流程（发 {@code ServerboundContainerClosePacket}、把
     * {@code minecraft.screen} 置回 {@code null}）。不先关就 {@code setScreen}，
     * 服务端那边会认为容器还开着，下一次开战备界面时槽位号可能对不上。</p>
     *
     * <p><b>★ 为什么是 {@code containerTick} 而不是 {@code tick}</b>：
     * {@code AbstractContainerScreen.tick()} 是 <b>{@code public final}</b>
     * （javap 实测 `public final void tick();` / `protected void containerTick();`），
     * 覆写 {@code tick()} 直接编译失败（「无法覆盖 final 方法」）。
     * 原版在 {@code tick()} 里判「菜单还开着」之后才调 {@code containerTick()}，
     * 所以这里挂 {@code containerTick()} 语义上更准——界面已经关了就不该再跑这段逻辑。</p>
     */
    @Override
    protected void containerTick() {
        super.containerTick();
        if (!pendingReturnToDfs || ClientLoadoutState.revision() == saveRevision) {
            return;
        }
        // 回执到了（保存已落盘）：先按原版流程关掉容器，再回搜打撤大厅。
        pendingReturnToDfs = false;
        onClose();
        // ★ open(...) 内部走 mc.execute，从 containerTick 调用是安全的；它会接管屏幕。
        MatchLobbyScreen.open(MatchType.RAID);
    }

    // ---- 底部三按钮的几何：绘制与命中必须共用同一份算式 ----

    /**
     * 底部按钮的左边（面板坐标）。
     *
     * <p><b>★ 这一条踩过坑</b>（用户 m13850「还是有轻微错位」）：原来三个按钮只铺满左侧
     * 内容区（{@code leftW}），却从 {@code leftPos + RIG_X} 起画，于是它们跨过左右分栏线、
     * 一直顶到交易面板底下；而按钮宽度又是按 {@code leftW} 算的，三条加起来还没面板宽，
     * 右边就空出一大块。现在改成<b>横跨整块面板</b>并左右各留 {@code PAD}——按钮是这一屏
     * 的全局动作（上次起装 / 保存 / 关闭），不属于左半边。</p>
     */
    private int bottomButtonX(int index) {
        int w = bottomButtonW();
        return PAD + index * (w + BTN_GAP);
    }

    /** 单个按钮宽度（横跨面板，左右各留 PAD，中间两条 BTN_GAP）。 */
    private int bottomButtonW() {
        return (panelW - PAD * 2 - BTN_GAP * 2) / 3;
    }

    /** 底部按钮的顶边（面板坐标）。 */
    private int bottomButtonY() {
        return panelH - BTN_H - PAD;
    }

    /** 底部三按钮。{@code mouseX/mouseY} 是逻辑屏幕坐标（与绘制同空间）。 */
    private void renderBottomButtons(GuiGraphics gg, int mouseX, int mouseY) {
        int y = this.topPos + bottomButtonY();
        int w = bottomButtonW();
        boolean hasSnapshot = ClientLoadoutState.hasSnapshot();
        String apply = Component.translatable("gui.dn.loadout.btn_apply").getString();
        String save = Component.translatable("gui.dn.loadout.btn_save").getString();
        String close = Component.translatable("gui.dn.loadout.btn_close").getString();
        for (int i = 0; i < 3; i++) {
            int bx = this.leftPos + bottomButtonX(i);
            boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, bx, y, w, BTN_H);
            boolean active = i != 0 || hasSnapshot;
            DnConfigChrome.button(gg, this.font, bx, y, w, BTN_H,
                    Component.literal(i == 0 ? apply : i == 1 ? save : close), hovered, active);
        }
    }

    /** 购买确认弹窗。{@code mouseX/mouseY} 是逻辑屏幕坐标。 */
    private void renderConfirm(GuiGraphics gg, int mouseX, int mouseY) {
        int x = this.leftPos + (panelW - CONFIRM_W) / 2;
        int y = this.topPos + (panelH - CONFIRM_H) / 2;
        // 先压暗整块面板，让弹窗成为唯一焦点
        gg.fill(this.leftPos, this.topPos, this.leftPos + panelW, this.topPos + panelH,
                DnTokens.withAlpha(DnTokens.BG_BASE, 0xA0));
        DnConfigChrome.panel(gg, x, y, CONFIRM_W, CONFIRM_H);
        DnConfigChrome.headerBar(gg, x, y, CONFIRM_W, HEADER_BAR_H);
        DnConfigChrome.titleInBar(gg, this.font, x, y, CONFIRM_W, HEADER_BAR_H,
                Component.translatable("gui.dn.loadout.confirm.title"));

        String name = DnConfigChrome.ellipsize(this.font, pending.displayName, CONFIRM_W - PAD * 2);
        gg.drawString(this.font, name, x + PAD, y + 30, DnTokens.TEXT_PRIMARY, false);
        gg.drawString(this.font,
                DnConfigChrome.ellipsize(this.font, Component.translatable(
                        "gui.dn.loadout.confirm.unit", FormatUtil.plain(pending.buyPrice)).getString(),
                        CONFIRM_W - PAD * 2),
                x + PAD, y + 44, DnTokens.TEXT_FAINT, false);
        gg.drawString(this.font,
                DnConfigChrome.ellipsize(this.font, Component.translatable(
                        "gui.dn.loadout.confirm.total",
                        FormatUtil.plain(pending.buyPrice * pendingQty)).getString(),
                        CONFIRM_W - PAD * 2),
                x + PAD, y + 56, DnTokens.ACCENT, false);

        // 数量行：- N +
        int qtyY = y + 70;
        DnConfigChrome.button(gg, this.font, x + PAD, qtyY, 16, 14, Component.literal("-"),
                DnConfigChrome.inRect(mouseX, mouseY, x + PAD, qtyY, 16, 14), pendingQty > 1);
        gg.drawString(this.font, Integer.toString(pendingQty),
                x + PAD + 22, qtyY + 3, DnTokens.TEXT_PRIMARY, false);
        DnConfigChrome.button(gg, this.font, x + PAD + 44, qtyY, 16, 14, Component.literal("+"),
                DnConfigChrome.inRect(mouseX, mouseY, x + PAD + 44, qtyY, 16, 14),
                pendingQty < buyLimit());

        // 确认 / 取消（取消走危险色，确认走强调金——与大厅「解散 / 离开」同一套语义）
        int btnW = (CONFIRM_W - PAD * 3) / 2;
        int btnY = y + CONFIRM_H - 22;
        DnConfigChrome.button(gg, this.font, x + PAD, btnY, btnW, 16,
                Component.translatable("gui.dn.loadout.confirm.ok"),
                DnConfigChrome.inRect(mouseX, mouseY, x + PAD, btnY, btnW, 16), true);
        DnConfigChrome.dangerButton(gg, this.font, x + PAD * 2 + btnW, btnY, btnW, 16,
                Component.translatable("gui.dn.loadout.confirm.cancel"),
                DnConfigChrome.inRect(mouseX, mouseY, x + PAD * 2 + btnW, btnY, btnW, 16));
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
        // 逻辑屏幕坐标（原版槽位命中用这套，必须原样传给 super）
        double sx = mouseX / uiScale;
        double sy = mouseY / uiScale;
        // 面板坐标（自绘控件命中用这套）
        double mx = sx - this.leftPos;
        double my = sy - this.topPos;

        if (pending != null) {
            return clickConfirm(mx, my);
        }
        if (button == 0 && clickEquipSlot(sx, sy)) {
            // 点装备槽：只切筛选，同时让原版继续处理这一下（拖物品进来照样有效）
            super.mouseClicked(sx, sy, button);
            return true;
        }
        if (button == 0 && clickTradePanel(mx, my)) {
            return true;
        }
        if (button == 0 && clickBottomButtons(mx, my)) {
            return true;
        }
        return super.mouseClicked(sx, sy, button);
    }

    /**
     * 点中某个装备槽 → 切换交易行的筛选。
     *
     * <p>用 {@code hoveredSlot}（原版按逻辑屏幕坐标算好的）而不是自己再算一遍矩形，
     * 这样槽位位置将来挪动也不会和命中判定脱节。</p>
     */
    private boolean clickEquipSlot(double sx, double sy) {
        Slot hovered = this.hoveredSlot;
        if (!(hovered instanceof LoadoutEquipSlot equip)) {
            return false;
        }
        LoadoutSlot kind = equip.kind();
        selectedSlot = selectedSlot == kind ? null : kind;
        goodsScroll = 0;
        statusLine = "";
        return true;
    }

    /** 底部三按钮（面板坐标）。几何与 {@link #renderBottomButtons} 共用同一份算式。 */
    private boolean clickBottomButtons(double mx, double my) {
        int y = bottomButtonY();
        int w = bottomButtonW();
        if (my < y || my >= y + BTN_H) {
            return false;
        }
        if (DnConfigChrome.inRect(mx, my, bottomButtonX(0), y, w, BTN_H)) {
            if (!ClientLoadoutState.hasSnapshot()) {
                statusLine = Component.translatable("gui.dn.loadout.hint.no_snapshot").getString();
                return true;
            }
            PacketHandler.sendToServer(new C2SLoadoutApplyPacket());
            return true;
        }
        if (DnConfigChrome.inRect(mx, my, bottomButtonX(1), y, w, BTN_H)) {
            if (pendingReturnToDfs && ClientLoadoutState.revision() == saveRevision) {
                return true;
            }
            PacketHandler.sendToServer(new C2SLoadoutSavePacket());
            // ★ 用户 m13853：「点击保存起装之后应该返回 dfs 开始游戏界面」。
            // 回 DFS 的动作挂在服务端回执上（见 tick），这里只记一个「等回执」的意图：
            // 直接 onClose() 会先关界面再等包，玩家会看到一帧空世界。
            pendingReturnToDfs = true;
            saveRevision = ClientLoadoutState.revision();
            statusLine = Component.translatable("gui.dn.loadout.hint.saving").getString();
            return true;
        }
        if (DnConfigChrome.inRect(mx, my, bottomButtonX(2), y, w, BTN_H)) {
            onClose();
            return true;
        }
        return false;
    }

    /** 交易面板：分类行 / 商品行（面板坐标）。 */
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
        if (my < GOODS_TOP || my >= GOODS_TOP + VISIBLE_ROWS * ROW_H) {
            return false;
        }
        int row = (int) ((my - GOODS_TOP) / ROW_H);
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

    /** 确认弹窗内的点击（面板坐标）。 */
    private boolean clickConfirm(double mx, double my) {
        int x = (panelW - CONFIRM_W) / 2;
        int y = (panelH - CONFIRM_H) / 2;
        if (!DnConfigChrome.inRect(mx, my, x, y, CONFIRM_W, CONFIRM_H)) {
            pending = null;
            return true;
        }
        int qtyY = y + 70;
        if (DnConfigChrome.inRect(mx, my, x + PAD, qtyY, 16, 14)) {
            pendingQty = Math.max(1, pendingQty - 1);
            return true;
        }
        if (DnConfigChrome.inRect(mx, my, x + PAD + 44, qtyY, 16, 14)) {
            pendingQty = Math.min(buyLimit(), pendingQty + 1);
            return true;
        }
        int btnW = (CONFIRM_W - PAD * 3) / 2;
        int btnY = y + CONFIRM_H - 22;
        if (DnConfigChrome.inRect(mx, my, x + PAD, btnY, btnW, 16)) {
            PacketHandler.sendToServer(new C2SLoadoutBuyPacket(
                    pending.id, pendingQty, targetSlot()));
            pending = null;
            return true;
        }
        if (DnConfigChrome.inRect(mx, my, x + PAD * 2 + btnW, btnY, btnW, 16)) {
            pending = null;
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (pending != null) {
            return true;
        }
        double sx = mouseX / uiScale - this.leftPos;
        double sy = mouseY / uiScale - this.topPos;
        int x = tradeX + PAD;
        int w = TRADE_W - PAD * 2;
        if (DnConfigChrome.inRect(sx, sy, x, GOODS_TOP, w, VISIBLE_ROWS * ROW_H)) {
            int maxScroll = Math.max(0, visibleGoods().size() - VISIBLE_ROWS);
            goodsScroll = Math.max(0, Math.min(goodsScroll - (int) Math.signum(delta), maxScroll));
            return true;
        }
        return super.mouseScrolled(mouseX / uiScale, mouseY / uiScale, delta);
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

    /**
     * 当前可见的商品：先按分类，再按选中的装备槽。
     *
     * <p>两级过滤的顺序有讲究——先分类再槽位，是为了让「分类」这个显式选择保持最高优先级：
     * 玩家切到「医疗」分类后又点了头盔槽，如果槽位过滤把分类结果清空，他看到的是
     * 「这个分类里没有头盔」，而不是「所有分类里的头盔」。</p>
     */
    private List<SyncTradeCatalogPacket.Good> visibleGoods() {
        List<SyncTradeCatalogPacket.Good> all = TradeClientState.goods();
        List<SyncTradeCatalogPacket.Category> cats = TradeClientState.categories();
        String catId = null;
        if (!cats.isEmpty()) {
            int idx = Math.max(0, Math.min(categoryIndex, cats.size() - 1));
            catId = cats.get(idx).id;
        }
        // 30 期性能：无槽位过滤时按目录 revision + 分类缓存可见列表，避免每帧重建。
        long rev = TradeClientState.revision();
        if (selectedSlot == null && rev == goodsCacheRevision
                && java.util.Objects.equals(catId, goodsCacheCategory)) {
            return goodsCache;
        }
        var player = Minecraft.getInstance().player;
        List<SyncTradeCatalogPacket.Good> out = new ArrayList<>();
        for (SyncTradeCatalogPacket.Good g : all) {
            if (catId != null && !catId.equals(g.categoryId)) {
                continue;
            }
            if (selectedSlot != null && !selectedSlot.accepts(itemStackOf(g), player)) {
                continue;
            }
            out.add(g);
        }
        if (selectedSlot == null) {
            goodsCacheRevision = rev;
            goodsCacheCategory = catId;
            goodsCache = out;
        }
        return out;
    }

    /** 买完往哪个槽落：选中了装备槽就落到那个槽，否则走自动（口袋 → 快捷栏）。 */
    private int targetSlot() {
        if (selectedSlot == null) {
            return LoadoutService.SLOT_AUTO;
        }
        return switch (selectedSlot) {
            case HEAD -> LoadoutService.SLOT_HEAD;
            case CHEST -> LoadoutService.SLOT_CHEST;
            case RIG -> LoadoutService.SLOT_RIG;
            case BACKPACK -> LoadoutService.SLOT_BACKPACK;
        };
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
        if (g == null || g.itemId == null || g.itemId.isEmpty()) {
            return ItemStack.EMPTY;
        }
        long rev = TradeClientState.revision();
        if (rev != stackCacheRevision) {
            stackCache.clear();
            stackCacheRevision = rev;
        }
        String key = g.itemId + '\u0000' + (g.nbt == null ? "" : g.nbt);
        ItemStack cached = stackCache.get(key);
        if (cached != null) {
            return cached;
        }
        ItemStack stack = ItemStack.EMPTY;
        var item = ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(g.itemId));
        if (item != null) {
            stack = new ItemStack(item, 1);
            if (g.nbt != null && !g.nbt.isEmpty()) {
                var tag = NbtMatcher.parseTag(g.nbt);
                if (tag != null) {
                    stack.setTag(tag);
                }
            }
        }
        stackCache.put(key, stack);
        return stack;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
