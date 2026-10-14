package com.deltanexus.system.server;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.api.IPlayerData;
import com.deltanexus.system.common.FormatUtil;
import com.deltanexus.system.grid.GearData;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.grid.GridEntry;
import com.deltanexus.system.grid.GridStore;
import com.deltanexus.system.grid.InventoryGridHandler;
import com.deltanexus.system.grid.StoreContainer;
import com.deltanexus.system.menu.WarehouseMenu;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2STradeSellPacket;
import com.deltanexus.system.network.packet.OpenScreenPacket;
import com.deltanexus.system.network.packet.SyncTradeCatalogPacket;
import com.deltanexus.system.trade.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * 交易行服务端核心（0.2.0Beta）。
 *
 * <p>买入流水线（v1 唯一玩家操作方向）：</p>
 * <ol>
 *   <li>校验：商品存在且上架、可买入、库存 &gt; 0、未低于“缺货阻断线”（{@code block_below_min} 且
 *       stockMin&gt;0 时须 stock &gt; stockMin，一次购买上限 = stock - stockMin）；</li>
 *   <li>求价：按商品买入价策略求值（fixed/formula/code，JS 沙箱），乘全局倍率向下取整且 ≥ 1；
 *       0/负/异常 = 定价不可用，禁止交易并记日志；</li>
 *   <li>货币：沿用 {@link CurrencyManager} 当前货币，不足即拒绝；</li>
 *   <li>空间：把“unitCount×qty”拆成合法堆叠，用
 *       {@link com.deltanexus.system.grid.InventoryGridHandler#placeIntoWarehouse placeIntoWarehouse(simulate)}
 *       逐份做格式背包兼容的空间预演，放不下即拒绝购买并提示（不落入背包、不丢弃）；</li>
 *   <li>结算：扣钱 → 真实落库（每份落主格并写占位物）→ 扣减运行时库存 → 重发目录给买家。</li>
 * </ol>
 *
 * <p>补货（0.5.1Beta）：全局（全部在售商品）/ 分类 / 空货（库存为 0 时自动）/ 定时（按间隔自动）
 * 四种方式，数量与间隔都由 {@link TradeConfig.Settings} 配置；补货一律受商品
 * {@link TradeGood#stockMax} 上限夹取（上限 -1 = 不限，0 不是合法上限），批量补货只落盘一次。</p>
 *
 * <p>消息一律 {@code msg.dn.trade.*} 文案键（语言文件），反馈用热栏 toast。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID)
public final class TradeService {

    // ---- 买入状态码（SyncTradeCatalogPacket.Good.buyCode） ----
    /** 可购买（buyPrice/buyLimit 有效）。 */
    public static final int BUY_OK = 0;
    /** 缺货（stock == 0）。 */
    public static final int BUY_OUT_OF_STOCK = 1;
    /** 库存低于下限（缺货阻断线）。 */
    public static final int BUY_LOW_STOCK = 2;
    /** 定价不可用（策略缺失/求值失败）。 */
    public static final int BUY_PRICE_UNAVAILABLE = 3;
    /** 不可购买（未上架/未启用/规格非法/策略缺失）。 */
    public static final int BUY_NOT_BUYABLE = 4;

    /** 未配置/无值（sell/market 与 buy 的价格列）。 */
    public static final int PRICE_NONE = 1;

    /**
     * 买入状态码（{@code SyncTradeCatalogPacket.Good.buyCode}）→ 管理端展示文案。
     *
     * <p>{@link #BUY_OK} 不在此映射内：调用方需自行展示价格（如 /dn trade price show）。</p>
     */
    public static String buyCodeLabel(int code) {
        return switch (code) {
            case BUY_OUT_OF_STOCK -> "缺货";
            case BUY_LOW_STOCK -> "低于下限(限购0)";
            case BUY_PRICE_UNAVAILABLE -> "定价不可用";
            default -> "不可购买";
        };
    }

    private TradeService() {
    }

    // ------------------------------------------------------------------
    // 打开
    // ------------------------------------------------------------------

    /** 打开交易行（/dn open trade、按键、C2S 同源；服务端权限权威）。 */
    public static void open(ServerPlayer player) {
        if (player == null) {
            return;
        }
        if (!DnGate.check(player, DnGate.Feature.TRADE, "msg.dn.perm.denied.trade")) {
            return;
        }
        sendSync(player);
        PacketHandler.sendToPlayer(player, new OpenScreenPacket(
                OpenScreenPacket.SCREEN_TRADE, "", "", player.hasPermissions(4)));
    }

    // ------------------------------------------------------------------
    // 目录同步
    // ------------------------------------------------------------------

    /** 计算并下发目录快照给单个玩家。 */
    public static void sendSync(ServerPlayer player) {
        PacketHandler.sendToPlayer(player, buildCatalog());
    }

    public static void sendSyncToAll(net.minecraft.server.MinecraftServer server) {
        if (server == null) {
            return;
        }
        SyncTradeCatalogPacket packet = buildCatalog();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PacketHandler.sendToPlayer(p, packet);
        }
    }

    /** 构建目录快照（服务端求值价格，客户端只读展示）。 */
    public static SyncTradeCatalogPacket buildCatalog() {
        TradeConfig cfg = TradeConfig.get();
        String feedJson = buildFeedJson();
        long feedFp = feedFingerprint(feedJson);
        long now = System.currentTimeMillis();

        List<SyncTradeCatalogPacket.Category> categories = new ArrayList<>();
        for (TradeCategory c : cfg.categoriesSnapshot()) {
            categories.add(new SyncTradeCatalogPacket.Category(c.id, c.name));
        }

        List<SyncTradeCatalogPacket.Good> goods = new ArrayList<>();
        for (TradeGood g : cfg.goodsSnapshot()) {
            int stock = TradeStockStore.get(g.id);
            boolean listed = g.isListed();
            java.util.Map<String, ItemSpec.KeyRule> keys = g.spec.matchKeys;
            String modeKey = g.spec.matchMode.key;

            // 卖出价 / 市场参考（与买入解耦：只回收、不上架的商品同样可卖）
            Quote sellQuote = listed ? quoteFor(g, "sell", feedJson, feedFp) : Quote.NONE;
            long sellPrice = sellQuote.price;
            int sellCode = sellQuote.code;
            Quote marketQuote = listed ? quoteFor(g, "market", feedJson, feedFp) : Quote.NONE;
            long marketPrice = marketQuote.price;
            int marketCode = marketQuote.code;

            boolean buyable = listed && g.buyable && g.buy != null && g.buy.isValid();
            long buyPrice = -1;
            int buyCode = BUY_NOT_BUYABLE;
            int limit = 0;
            if (buyable) {
                int reserved = (g.blockBelowMin && g.stockMin > 0) ? g.stockMin : 0;
                limit = Math.max(0, stock - reserved);
                if (stock <= 0) {
                    buyCode = BUY_OUT_OF_STOCK;
                    limit = 0;
                } else if (limit <= 0) {
                    buyCode = BUY_LOW_STOCK;
                } else {
                    Eval r = evalPrice(g, "buy", 1, feedJson, feedFp);
                    if (r.ok) {
                        buyCode = BUY_OK;
                        buyPrice = r.price;
                    } else {
                        buyCode = BUY_PRICE_UNAVAILABLE;
                        limit = 0;
                    }
                }
            }
            goods.add(new SyncTradeCatalogPacket.Good(
                    g.id, g.categoryId, g.displayName(), g.spec.item, g.spec.nbt,
                    g.spec.unitCount, modeKey, keys,
                    g.spec.durabilityEnabled, g.spec.durabilityOp, g.spec.durabilityValue,
                    stock, g.stockMin, g.stockMax, g.blockBelowMin,
                    buyable, buyPrice, buyCode, limit, sellPrice, sellCode, marketPrice, marketCode));
        }
        return new SyncTradeCatalogPacket(categories, goods, now);
    }

    /** 单方向展示价（{@code price < 0} = 无值）。 */
    private record Quote(long price, int code) {
        /** 无有效价：价格列 -1 + {@link #PRICE_NONE}。 */
        static final Quote NONE = new Quote(-1, PRICE_NONE);
    }

    /**
     * 求「目录展示价」：仅当商品已上架且该方向策略有效时求值，
     * 成功取 {@code BUY_OK} + 单价，失败/不满足保持 {@link #Quote#NONE}。
     */
    private static Quote quoteFor(TradeGood g, String dir, String feedJson, long feedFp) {
        PricePolicy policy = switch (dir) {
            case "sell" -> g.sell;
            case "market" -> g.market;
            default -> g.buy;
        };
        if (policy == null || !policy.isValid()) {
            return Quote.NONE;
        }
        Eval r = evalPrice(g, dir, 1, feedJson, feedFp);
        return r.ok ? new Quote(r.price, BUY_OK) : Quote.NONE;
    }

    // ------------------------------------------------------------------
    // 买入
    // ------------------------------------------------------------------

    /** 尝试买入（服务端权威；C2S 在主线程执行）。 */
    public static void buy(ServerPlayer player, String goodId, int qty) {
        if (player == null) {
            return;
        }
        if (!DnGate.check(player, DnGate.Feature.TRADE, "msg.dn.perm.denied.trade")) {
            return;
        }
        TradeConfig cfg = TradeConfig.get();
        TradeGood g = cfg.good(goodId);
        if (g == null || !g.isListed() || !g.buyable || g.buy == null || !g.buy.isValid()) {
            msg(player, "msg.dn.trade.buy.not_buyable");
            return;
        }
        executeBuy(player, g, qty, new PlayerBuyFeedback(player));
    }

    /**
     * 内部买入（无权限校验；供特勤处「补全缺失材料」等系统路径调用）。
     * 与 {@link #buy} 同流水线：库存/缺货线/求价/货币/空间预演 → 结算 → 扣库存，
     * 物品落入仓库。数量自动收敛到可买上限；任一环节不满足即返回 0（未成交）。
     *
     * @return 实际买入数量（0 = 未成交）
     */
    public static int buyInternal(ServerPlayer player, TradeGood g, int qty) {
        if (player == null || g == null || qty <= 0) {
            return 0;
        }
        if (!g.isListed() || !g.buyable || g.buy == null || !g.buy.isValid()) {
            return 0;
        }
        return executeBuy(player, g, qty, null);
    }

    /**
     * 买入反馈通道：{@code buy}（玩家主动买入）用消息实现，内部买入传 {@code null}（全静默）。
     * {@link #sync()} 默认不做事（玩家版覆写为实现），故内部买入无需额外实现。
     */
    public interface BuyFeedback {
        /** 热栏一条 {@code msg.dn.trade.*} 文案。 */
        void message(String key, Object... args);

        /** 需要客户端刷新目录时调用（默认不做事）。 */
        default void sync() {
        }
    }

    /** 玩家主动买入的反馈实现（热栏 toast + 目录重发）。 */
    private static final class PlayerBuyFeedback implements BuyFeedback {
        private final ServerPlayer player;

        PlayerBuyFeedback(ServerPlayer player) {
            this.player = player;
        }

        @Override
        public void message(String key, Object... args) {
            ServerFeedback.hotbar(player, key, args);
        }

        @Override
        public void sync() {
            TradeService.sendSync(player);
        }
    }

    /**
     * 买入流水线本体（{@code buy} 与 {@link #buyInternal} 共用）：
     * 库存/缺货线校验 → 数量钳制 → 求价 → 货币/空间预演 → 结算 → 扣库存。
     *
     * <p>两条路径的差异全部由 {@code fb} 承载：</p>
     * <ul>
     *   <li>{@code fb != null}（玩家买入）：数量先钳到 [1, 100000]，超上限报
     *       {@code msg.dn.trade.buy.too_many} 并放弃；缺货/低于下限/定价不可用/乘算溢出/货币不足/空间不足/
     *       落库失败都会发消息（其中缺货、低于下限、定价不可用、落库失败还会重发目录）；
     *       成交写 INFO 日志 {@code "[DN] 交易行成交 …"}；</li>
     *   <li>{@code fb == null}（内部买入）：数量静默收敛到可买上限，任一环节不满足直接返回 0；
     *       落库失败只改日志前缀 {@code "[DN] 内部买入落库意外失败 …"} 后继续。</li>
     * </ul>
     *
     * @return 实际成交量（0 = 未成交）
     */
    private static int executeBuy(ServerPlayer player, TradeGood g, int qty, @Nullable BuyFeedback fb) {
        int stock = TradeStockStore.get(g.id);
        if (stock <= 0) {
            if (fb != null) {
                fb.message("msg.dn.trade.buy.out_of_stock");
                fb.sync();
            }
            return 0;
        }
        int reserved = (g.blockBelowMin && g.stockMin > 0) ? g.stockMin : 0;
        int limit = stock - reserved;
        if (limit <= 0) {
            if (fb != null) {
                fb.message("msg.dn.trade.buy.low_stock", stock, g.stockMin);
                fb.sync();
            }
            return 0;
        }
        if (fb != null) {
            qty = Math.max(1, Math.min(qty, 100_000));
            if (qty > limit) {
                fb.message("msg.dn.trade.buy.too_many", limit);
                return 0;
            }
        } else {
            qty = Math.min(qty, limit);
            if (qty <= 0) {
                return 0;
            }
        }

        // 求价（按本次数量做单价求值；支持按量计价公式）
        String feedJson = buildFeedJson();
        long feedFp = feedFingerprint(feedJson);
        Eval r = evalPrice(g, "buy", qty, feedJson, feedFp);
        if (!r.ok) {
            if (fb != null) {
                DeltaNexus.LOGGER.warn("[DN] 交易行买入被拒 {}：商品 {} ({}) 定价不可用: {}",
                        player.getGameProfile().getName(), g.id, r.error);
                fb.message("msg.dn.trade.buy.price_unavailable");
                fb.sync();
            }
            return 0;
        }
        long total;
        try {
            total = Math.multiplyExact(r.price, qty);
        } catch (ArithmeticException e) {
            if (fb != null) {
                fb.message("msg.dn.trade.buy.price_unavailable");
            }
            return 0;
        }

        // 货币/空间预演（先不扣钱）
        if (fb != null) {
            if (!CurrencyManager.isUsable()) {
                fb.message("msg.dn.trade.buy.no_currency");
                return 0;
            }
            if (!CurrencyManager.canAfford(player, total)) {
                fb.message("msg.dn.trade.buy.no_money", FormatUtil.compact(total));
                return 0;
            }
        } else if (!CurrencyManager.isUsable() || !CurrencyManager.canAfford(player, total)) {
            return 0;
        }
        List<ItemStack> payload = buildPayload(g.spec, qty);
        for (ItemStack stack : payload) {
            if (!InventoryGridHandler.placeIntoWarehouse(player, stack, true).isEmpty()) {
                if (fb != null) {
                    fb.message("msg.dn.trade.buy.no_space");
                }
                return 0;
            }
        }

        // 结算
        if (!CurrencyManager.spend(player, total)) {
            if (fb != null) {
                fb.message("msg.dn.trade.buy.no_money", FormatUtil.compact(total));
            }
            return 0;
        }
        for (ItemStack stack : payload) {
            ItemStack left = InventoryGridHandler.placeIntoWarehouse(player, stack, false);
            if (!left.isEmpty()) {
                // 理论不可达（预演已通过）；防御性兜底：退入背包，仍失败则掉落并告警
                if (fb != null) {
                    DeltaNexus.LOGGER.error("[DN] 交易行落库意外失败 {} 商品 {} 剩余 {}",
                            player.getGameProfile().getName(), g.id, left.getCount());
                } else {
                    DeltaNexus.LOGGER.error("[DN] 内部买入落库意外失败 {} 商品 {} 剩余 {}",
                            player.getGameProfile().getName(), g.id, left.getCount());
                }
                ItemStack rest = player.getInventory().add(left) ? ItemStack.EMPTY : left;
                if (!rest.isEmpty()) {
                    player.drop(rest, false);
                }
                if (fb != null) {
                    fb.sync();
                    return 0;
                }
            }
        }
        TradeStockStore.consume(g.id, qty);
        refreshOpenWarehouse(player);
        if (fb != null) {
            fb.message("msg.dn.trade.buy.ok", g.displayName(), qty, FormatUtil.compact(total));
            fb.sync();
            DeltaNexus.LOGGER.info("[DN] 交易行成交 {}：{} x{} = {}（单价 {}，库存 {}→{}）",
                    player.getGameProfile().getName(), g.id, qty, total, r.price, stock, stock - qty);
        }
        return qty;
    }

    /** 拆分成合法堆叠（每份 ≤ 最大堆叠；总量 = unitCount × qty）。 */
    private static List<ItemStack> buildPayload(ItemSpec spec, int qty) {
        long totalItems = (long) spec.unitCount * qty;
        List<ItemStack> out = new ArrayList<>();
        ItemStack proto = spec.buildStack(1);
        if (proto.isEmpty()) {
            return out;
        }
        int max = proto.getMaxStackSize();
        while (totalItems > 0) {
            int chunk = (int) Math.min(max, totalItems);
            ItemStack stack = spec.buildStack(chunk);
            if (stack.isEmpty()) {
                break;
            }
            out.add(stack);
            totalItems -= chunk;
        }
        return out;
    }

    /** 若买家开着仓库菜单则广播槽位（仓库内容仅经菜单槽位同步到客户端）。 */
    private static void refreshOpenWarehouse(ServerPlayer player) {
        if (player.containerMenu instanceof WarehouseMenu wm) {
            wm.broadcastChanges();
        }
    }

    // ------------------------------------------------------------------
    // 卖出（仓库界面回收）
    // ------------------------------------------------------------------

    /** 卖出计划项（source：0=仓库 1=背包 2=安全箱 3=胸挂 4=背包）。 */
    private record SellPlan(TradeGood good, int source, int slot, int qty, long unitPrice) {
    }

    /** 装备网格来源（胸挂 / 背包）对应的种类；非装备来源返回 null。 */
    @Nullable
    private static GearKind gearKindOf(int source) {
        return switch (source) {
            case C2STradeSellPacket.SOURCE_RIG -> GearKind.RIG;
            case C2STradeSellPacket.SOURCE_BACKPACK -> GearKind.BACKPACK;
            default -> null;
        };
    }

    /** 已装备装备的网格内容（未装备 / 非装备来源返回 null）。 */
    @Nullable
    private static GridStore gearStoreOf(ServerPlayer player, int source) {
        GearKind kind = gearKindOf(source);
        return kind == null ? null : GearData.read(GearService.equipped(player, kind));
    }

    /** 来源是否有效（含解锁校验）。 */
    private static boolean isValidSellSource(ServerPlayer player, IPlayerData data, int source, int slot) {
        if (slot < 0) {
            return false;
        }
        GearKind kind = gearKindOf(source);
        if (kind != null) {
            GridStore s = gearStoreOf(player, source);
            return s != null && slot < s.size();
        }
        return switch (source) {
            case C2STradeSellPacket.SOURCE_INVENTORY -> slot < 36;
            case C2STradeSellPacket.SOURCE_SAFE_BOX ->
                    slot < data.getSafeBoxHandler().getSlots() && data.isSafeSlotUnlocked(slot);
            default -> slot < data.getCapacity() && data.isSlotUnlocked(slot);
        };
    }

    /** 读取来源槽位物品。 */
    private static ItemStack readSellSource(ServerPlayer player, IPlayerData data, int source, int slot) {
        if (!isValidSellSource(player, data, source, slot)) {
            return ItemStack.EMPTY;
        }
        GearKind kind = gearKindOf(source);
        if (kind != null) {
            GridStore s = gearStoreOf(player, source);
            GridEntry en = s == null ? null : s.entryAt(slot);
            return en == null || en.isEmpty() ? ItemStack.EMPTY : en.stack().copy();
        }
        return switch (source) {
            case C2STradeSellPacket.SOURCE_INVENTORY -> player.getInventory().getItem(slot);
            case C2STradeSellPacket.SOURCE_SAFE_BOX -> data.getSafeBoxHandler().getStackInSlot(slot);
            default -> data.getWarehouseItem(slot);
        };
    }

    /** 写回来源槽位。 */
    private static void writeSellSource(ServerPlayer player, IPlayerData data, int source, int slot, ItemStack stack) {
        GearKind kind = gearKindOf(source);
        if (kind != null) {
            ItemStack gear = GearService.equipped(player, kind);
            if (gear.isEmpty()) {
                return;
            }
            GridStore store = GearData.read(gear);
            if (store == null) {
                return;
            }
            StoreContainer box = new StoreContainer(store, changed -> GearService.commit(gear, changed));
            if (stack.isEmpty()) {
                box.removeItem(slot, 64);
            } else {
                box.setItem(slot, stack.copy());
            }
            return;
        }
        switch (source) {
            case C2STradeSellPacket.SOURCE_INVENTORY -> player.getInventory().setItem(slot, stack);
            case C2STradeSellPacket.SOURCE_SAFE_BOX -> data.getSafeBoxHandler().setStackInSlot(slot, stack);
            default -> data.setWarehouseItem(slot, stack);
        }
    }

    /** 原件回滚键（source + slot）。 */
    private static long originKey(int source, int slot) {
        return ((long) source << 32) | (slot & 0xFFFFFFFFL);
    }

    /**
     * 仓库界面卖出（服务端权威）：逐项校验槽位/物品/匹配/库存上限/价差/价格，
     * 扣物 → 付款 → 加库存 → arrange 清理占位物 → 刷新视口与余额；失败项跳过并汇总。
     */
    public static void sell(ServerPlayer player, List<C2STradeSellPacket.Entry> entries) {
        if (player == null || entries == null || entries.isEmpty()) {
            return;
        }
        if (!DnGate.check(player, DnGate.Feature.TRADE, "msg.dn.perm.denied.trade")) {
            return;
        }
        if (!TradeConfig.get().settings().sellEnabled) {
            msg(player, "msg.dn.trade.sell.disabled");
            return;
        }
        IPlayerData data = ManufacturingService.data(player);
        if (data == null) {
            return;
        }
        String feedJson = buildFeedJson();
        long feedFp = feedFingerprint(feedJson);
        List<TradeGood> goods = TradeConfig.get().goodsSnapshot();

        List<SellPlan> plans = new ArrayList<>();
        Map<String, Integer> skipReasons = new java.util.LinkedHashMap<>();
        java.util.Set<String> spreadWarned = new java.util.HashSet<>();
        long total = 0L;

        for (C2STradeSellPacket.Entry e : entries) {
            int source = e.source;
            int slot = e.slot;
            if (!isValidSellSource(player, data, source, slot)) {
                bump(skipReasons, "槽位无效");
                continue;
            }
            ItemStack stack = readSellSource(player, data, source, slot);
            if (stack.isEmpty() || InventoryGridHandler.isSlave(stack)) {
                bump(skipReasons, "物品已变化");
                continue;
            }
            int qty = Math.min(Math.max(1, e.qty), stack.getCount());
            TradeGood g = bestSellGood(goods, stack);
            if (g == null) {
                bump(skipReasons, "不可回收");
                continue;
            }
            int stock = TradeStockStore.get(g.id);
            // stockMax < 0（默认 -1）= 不限回收量；> 0 时库存达到上限即停止回收（0 不是合法上限）。
            if (g.stockMax > 0 && stock >= g.stockMax) {
                bump(skipReasons, "回收已满");
                continue;
            }
            Eval r = evalPrice(g, "sell", qty, feedJson, feedFp);
            if (!r.ok) {
                bump(skipReasons, "价格不可用");
                continue;
            }
            // 套利保护：卖出价 ≥ 买入价
            String guard = TradeConfig.get().settings().sellSpreadGuard;
            if (!"off".equals(guard) && g.buyable && g.buy != null && g.buy.isValid()) {
                Eval buyUnit = evalPrice(g, "buy", 1, feedJson, feedFp);
                if (buyUnit.ok && r.price >= buyUnit.price) {
                    if ("block".equals(guard)) {
                        bump(skipReasons, "价差保护");
                        continue;
                    }
                    if (spreadWarned.add(g.id)) {
                        DeltaNexus.LOGGER.warn("[DN] 交易行价差告警：商品 {} 卖出价 {} ≥ 买入价 {}，"
                                + "存在买→卖套利（sell_spread_guard=warn）", g.id, r.price, buyUnit.price);
                    }
                }
            }
            long sub;
            try {
                sub = Math.multiplyExact(r.price, qty);
            } catch (ArithmeticException ex) {
                bump(skipReasons, "金额过大");
                continue;
            }
            total += sub;
            plans.add(new SellPlan(g, source, slot, qty, r.price));
        }

        if (plans.isEmpty()) {
            msg(player, "msg.dn.trade.sell.none");
            reportSkipped(player, skipReasons);
            return;
        }
        // 收款能力/上限预检（计分板为 int 分数）
        if ("scoreboard".equals(CurrencyManager.type())
                && CurrencyManager.getBalance(player) + total > Integer.MAX_VALUE) {
            msg(player, "msg.dn.trade.sell.amount_overflow");
            return;
        }
        if (!CurrencyManager.canPay(player, total)) {
            msg(player, "msg.dn.trade.sell.no_currency");
            return;
        }

        // 扣物（记录原件用于付款失败回滚；此时尚未 arrange，槽位内容可直接还原）
        Map<Long, ItemStack> originals = new java.util.LinkedHashMap<>();
        Map<String, Integer> stockAdd = new java.util.LinkedHashMap<>();
        int soldUnits = 0;
        long actualTotal = 0L;
        for (SellPlan p : plans) {
            ItemStack cur = readSellSource(player, data, p.source, p.slot);
            if (cur.isEmpty() || !p.good.spec.matches(cur)) {
                bump(skipReasons, "物品已变化");
                continue;
            }
            int take = Math.min(p.qty, cur.getCount());
            if (take <= 0) {
                continue;
            }
            originals.putIfAbsent(originKey(p.source, p.slot), cur.copy());
            ItemStack rest = cur.copy();
            rest.shrink(take);
            writeSellSource(player, data, p.source, p.slot, rest.isEmpty() ? ItemStack.EMPTY : rest);
            stockAdd.merge(p.good.id, take, Integer::sum);
            soldUnits += take;
            actualTotal += p.unitPrice * take;
        }
        if (soldUnits <= 0) {
            msg(player, "msg.dn.trade.sell.none");
            reportSkipped(player, skipReasons);
            return;
        }
        // 付款（失败则原样还原物品，不动库存/占位物）
        if (!CurrencyManager.pay(player, actualTotal)) {
            originals.forEach((key, stack) ->
                    writeSellSource(player, data, (int) (key >> 32), (int) (key & 0xFFFFFFFFL), stack));
            syncGearAfterSell(player, plans);
            player.inventoryMenu.broadcastChanges();
            msg(player, "msg.dn.trade.sell.refunded");
            DeltaNexus.LOGGER.error("[DN] 交易行卖出付款失败，已还原 {} 件（玩家 {}）",
                    soldUnits, player.getGameProfile().getName());
            return;
        }
        // 成交：加库存 + 整理占位物（仓库/安全箱）+ 刷新视口/背包/余额
        stockAdd.forEach((id, n) -> TradeStockStore.add(id, n));
        InventoryGridHandler.arrange(player, data.getWarehouseHandler());
        InventoryGridHandler.arrange(player, data.getSafeBoxHandler());
        refreshOpenWarehouse(player);
        player.inventoryMenu.broadcastChanges();
        ManufacturingService.syncSafeBox(player);
        ManufacturingService.sendSyncWarehouse(player);
        syncGearAfterSell(player, plans);
        msg(player, "msg.dn.trade.sell.ok", soldUnits, FormatUtil.compact(actualTotal));
        reportSkipped(player, skipReasons);
        DeltaNexus.LOGGER.info("[DN] 交易行回收 {}：{} 件 = {}（货币 {}）",
                player.getGameProfile().getName(), soldUnits, actualTotal, CurrencyManager.type());
    }

    /** 卖出涉及装备网格时，把改动后的网格整份同步回客户端（否则胸挂/背包界面仍是旧内容）。 */
    private static void syncGearAfterSell(ServerPlayer player, List<SellPlan> plans) {
        boolean rig = false;
        boolean backpack = false;
        for (SellPlan p : plans) {
            if (p.source == C2STradeSellPacket.SOURCE_RIG) {
                rig = true;
            } else if (p.source == C2STradeSellPacket.SOURCE_BACKPACK) {
                backpack = true;
            }
        }
        if (rig) {
            GearService.sendSync(player, GearKind.RIG);
        }
        if (backpack) {
            GearService.sendSync(player, GearKind.BACKPACK);
        }
    }

    private static void bump(Map<String, Integer> map, String reason) {
        map.merge(reason, 1, Integer::sum);
    }

    private static void reportSkipped(ServerPlayer player, Map<String, Integer> reasons) {
        if (reasons.isEmpty()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        reasons.forEach((k, v) -> {
            if (sb.length() > 0) {
                sb.append("，");
            }
            sb.append(k).append(' ').append(v).append(" 件");
        });
        int skipped = reasons.values().stream().mapToInt(Integer::intValue).sum();
        msg(player, "msg.dn.trade.sell.skipped", skipped, sb.toString());
    }

    /**
     * 匹配"最适合回收该物品"的商品：优先级 full_nbt &gt; partial_nbt &gt; id，
     * 同级取配置顺序靠前者；要求商品已上架且卖出价策略有效。
     */
    public static TradeGood bestSellGood(List<TradeGood> goods, ItemStack stack) {
        return bestMatch(goods, stack, g -> g.isListed() && g.sell != null && g.sell.isValid());
    }

    /**
     * 匹配"最适合买入该物品"的商品：优先级 full_nbt &gt; partial_nbt &gt; id，
     * 同级取配置顺序靠前者；要求商品已上架、可买入且买入价策略有效。
     */
    public static TradeGood bestBuyGood(List<TradeGood> goods, ItemStack stack) {
        return bestMatch(goods, stack, g -> g.isListed() && g.buyable && g.buy != null && g.buy.isValid());
    }

    /**
     * 在候选商品中取「NBT 特异性优先级」最高者：full_nbt(3) &gt; partial_nbt(2) &gt; id(1)，
     * 同级取列表顺序靠前者（严格 {@code >}，先到先得）。
     *
     * @param eligible 该用途的商品资格谓词（上架 / 可卖 / 可买 / 价格策略有效等）
     * @return 命中最优商品；无候选返回 null
     */
    @Nullable
    private static TradeGood bestMatch(List<TradeGood> goods, ItemStack stack, Predicate<TradeGood> eligible) {
        TradeGood best = null;
        int bestPriority = 0;
        for (TradeGood g : goods) {
            if (!eligible.test(g)) {
                continue;
            }
            if (!g.spec.matches(stack)) {
                continue;
            }
            int priority = switch (g.spec.matchMode) {
                case FULL_NBT -> 3;
                case PARTIAL_NBT -> 2;
                default -> 1;
            };
            if (priority > bestPriority) {
                best = g;
                bestPriority = priority;
            }
        }
        return best;
    }

    private static final class Eval {
        final boolean ok;
        final long price;
        final String error;

        Eval(boolean ok, long price, String error) {
            this.ok = ok;
            this.price = price;
            this.error = error;
        }
    }

    /** 单方向单价求值（结果已乘全局倍率并 floor；失败 ok=false）。feedFp = feedJson 的指纹。 */
    private static Eval evalPrice(TradeGood g, String direction, int qty, @Nullable String feedJson, long feedFp) {
        // feed 快照变化：旧求值结果整体失效（key 含 stock/qty/时间，其余由 policy 身份守卫）
        if (feedFp != lastFeedFp) {
            PRICE_CACHE.clear();
            lastFeedFp = feedFp;
        }
        PricePolicy policy = switch (direction) {
            case "sell" -> g.sell;
            case "market" -> g.market;
            default -> g.buy;
        };
        if (policy == null || !policy.isValid()) {
            return new Eval(false, -1, "missing policy");
        }
        int stock = TradeStockStore.get(g.id);
        java.time.ZonedDateTime now = java.time.ZonedDateTime.now();
        int hour = now.getHour();
        int weekday = now.getDayOfWeek().getValue();
        int day = now.getDayOfMonth();

        // 内容寻址缓存：命中即与"即时重算"等价（FIXED 模式极廉价，不走缓存）
        PriceKey key = new PriceKey(g.id, direction, stock, qty, hour, weekday, day);
        CachedPrice hit = PRICE_CACHE.get(key);
        if (hit != null && hit.policy == policy) {
            return hit.ok ? new Eval(true, hit.price, null) : new Eval(false, -1, hit.error);
        }

        PriceEngine.Input in = new PriceEngine.Input();
        in.goodId = g.id;
        in.displayName = g.displayName();
        in.stock = stock;
        in.stockMin = g.stockMin;
        in.stockMax = g.stockMax;
        in.unitCount = g.spec.unitCount;
        in.qty = qty;
        in.direction = direction;
        in.hour = hour;
        in.weekday = weekday;
        in.day = day;

        try {
            double raw = PriceEngine.eval(policy, in, feedJson, TradeConfig.get().settings().evalTimeoutMs);
            if (!Double.isFinite(raw) || raw < 1.0) {
                return cacheAndEval(key, new CachedPrice(policy, false, -1, "non-positive or non-finite: " + raw));
            }
            double mult = TradeConfig.get().settings().multiplier;
            long price = (long) Math.floor(raw * (mult > 0 ? mult : 1.0));
            if (price < 1) {
                return cacheAndEval(key, new CachedPrice(policy, false, -1, "below 1 after multiplier"));
            }
            return cacheAndEval(key, new CachedPrice(policy, true, price, null));
        } catch (PriceEngine.EvalException e) {
            return cacheAndEval(key, new CachedPrice(policy, false, -1, e.getMessage()));
        }
    }

    /** 有界写入缓存并返回对应 Eval（结果只在缓存未超限时入缓存，绝不替换已有条目导致无限膨胀）。 */
    private static Eval cacheAndEval(PriceKey key, CachedPrice c) {
        if (PRICE_CACHE.size() < PRICE_CACHE_MAX) {
            PRICE_CACHE.put(key, c);
        }
        return c.ok ? new Eval(true, c.price, null) : new Eval(false, -1, c.error);
    }

    /** 汇聚全部外部源快照并序列化为 JS ctx.feeds 字面量。 */
    /** feed 快照记忆化 TTL：窗口内多次打开/成交不重复抓网、不改指纹，价格缓存才能命中。 */
    private static final long FEED_TTL_MS = 3000L;
    private static volatile long feedBuiltAt = Long.MIN_VALUE;
    private static volatile String feedCacheJson = null;

    private static String buildFeedJson() {
        long now = System.currentTimeMillis();
        if (now - feedBuiltAt < FEED_TTL_MS && feedCacheJson != null) {
            return feedCacheJson;
        }
        List<FeedSnapshot> snaps = new ArrayList<>();
        for (MarketFeed feed : TradeFeedRegistry.all()) {
            snaps.add(feed.snapshot());
        }
        String json = PriceEngine.buildFeedsJson(snaps);
        feedCacheJson = json;
        feedBuiltAt = now;
        return json;
    }

    // ------------------------------------------------------------------
    // Feed 定时刷新（服务端 tick；由各 feed 自行决定是否异步抓网）
    // ------------------------------------------------------------------

    private static final Map<String, Long> LAST_REFRESH = new ConcurrentHashMap<>();
    private static long lastTick = 0;

    // ------------------------------------------------------------------
    // 价格求值缓存（内容寻址；商品多 + 重复打开/成交后重发目录时避免重复跑 JS）
    // ------------------------------------------------------------------
    // key 捕获全部求值输入（stock/qty/时分日 + 方向）；policy 身份守卫配置热重载；
    // feed 内容变化用全局指纹整表失效。命中即与"即时重算"完全等价，无过期风险。
    private static final java.util.Map<PriceKey, CachedPrice> PRICE_CACHE = new ConcurrentHashMap<>();
    private static final int PRICE_CACHE_MAX = 200_000;
    /** 上次参与求值的 feed 指纹（变化则整体失效缓存）。 */
    private static volatile long lastFeedFp = Long.MIN_VALUE;

    /** 价格求值缓存键（不含 feed——feed 用全局指纹统一失效；不含配置——policy 身份守卫）。 */
    private static record PriceKey(String goodId, String direction, int stock, int qty,
                                   int hour, int weekday, int day) {
    }

    private static final class CachedPrice {
        /** 求值所用策略实例：配置热重载后同一 good 的策略为不同实例，据此判失效。 */
        final PricePolicy policy;
        final boolean ok;
        final long price;
        final String error;

        CachedPrice(PricePolicy policy, boolean ok, long price, String error) {
            this.policy = policy;
            this.ok = ok;
            this.price = price;
            this.error = error;
        }
    }

    /** FNV-1a 64：用廉价强指纹识别 feed 快照是否变化（一次构建只算一次）。 */
    private static long feedFingerprint(String s) {
        if (s == null) {
            return 0L;
        }
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x100000001b3L;
        }
        return h;
    }

    /** 服务器停止：把防反跳中的库存/定义立即刷盘（避免关服瞬间丢库存）。 */
    @SubscribeEvent
    public static void onServerStopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        try {
            TradeStockStore.saveNow();
            TradeConfig.get().saveNow();
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 交易行关服刷盘失败: {}", e.getMessage());
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastTick < 1000) {
            return;
        }
        lastTick = now;
        int intervalS = TradeConfig.get().settings().feedRefreshIntervalS;
        long intervalMs = Math.max(1, intervalS) * 1000L;
        for (MarketFeed feed : TradeFeedRegistry.all()) {
            Long last = LAST_REFRESH.get(feed.id());
            if (last != null && now - last < intervalMs) {
                continue;
            }
            LAST_REFRESH.put(feed.id(), now);
            try {
                feed.refreshIfStale(intervalMs);
            } catch (Exception e) {
                DeltaNexus.LOGGER.warn("[DN] 交易行源 '{}' 刷新异常: {}", feed.id(), e.getMessage());
            }
        }
        autoRefill(event.getServer(), now);
    }

    // ------------------------------------------------------------------
    // 补货（手动 / 自动）
    // ------------------------------------------------------------------

    /** 补货统计：实际有入库的商品数、入库单位总量、因达上限被跳过的商品数。 */
    public record RefillReport(int goods, long units, int capped) {

        /** 指令/日志用一行描述。 */
        public String describe() {
            return "补货 " + goods + " 件商品 / +" + units + " 单位"
                    + (capped > 0 ? "（" + capped + " 件已达上限）" : "");
        }
    }

    /**
     * 批量补货：给给定商品各补 {@code amount}，受各自 {@link TradeGood#stockMax} 夹取
     * （上限 -1 = 不限；上限已达则跳过），一次性落盘。
     *
     * @param amount 每件商品的补货量（&lt;1 按 1 处理）
     */
    public static RefillReport refill(Iterable<TradeGood> list, int amount) {
        int per = Math.max(1, amount);
        Map<String, Integer> deltas = new LinkedHashMap<>();
        int capped = 0;
        for (TradeGood g : list) {
            if (g == null || g.id == null || g.id.isEmpty()) {
                continue;
            }
            int add = per;
            if (g.stockMax > 0) {
                add = Math.min(add, Math.max(0, g.stockMax - TradeStockStore.get(g.id)));
                if (add <= 0) {
                    capped++;
                    continue;
                }
            }
            deltas.merge(g.id, add, Integer::sum);
        }
        if (deltas.isEmpty()) {
            return new RefillReport(0, 0L, capped);
        }
        long units = TradeStockStore.addAll(deltas);
        return new RefillReport(deltas.size(), units, capped);
    }

    /** 全局补货：全部在售商品（{@link TradeGood#isListed()}）。 */
    public static RefillReport refillAll(int amount) {
        return refill(listed(TradeConfig.get().goodsSnapshot()), amount);
    }

    /** 分类补货：该分类下全部在售商品。 */
    public static RefillReport refillCategory(String categoryId, int amount) {
        return refill(listed(TradeConfig.get().goodsOfCategory(categoryId)), amount);
    }

    /** 空货补货：库存为 0 的在售商品。 */
    public static RefillReport refillEmpty(int amount) {
        List<TradeGood> empty = new ArrayList<>();
        for (TradeGood g : TradeConfig.get().goodsSnapshot()) {
            if (g.isListed() && TradeStockStore.get(g.id) <= 0) {
                empty.add(g);
            }
        }
        return refill(empty, amount);
    }

    /** 过滤出在售商品（停用 / 规格非法的商品不参与自动补货）。 */
    private static List<TradeGood> listed(List<TradeGood> src) {
        List<TradeGood> out = new ArrayList<>();
        for (TradeGood g : src) {
            if (g.isListed()) {
                out.add(g);
            }
        }
        return out;
    }

    /** 定时补货 / 空货补货的下次触发时刻（毫秒；-1 = 尚未初始化）。 */
    private static long nextTimerRefillMs = -1L;
    private static long nextEmptyRefillMs = -1L;

    /**
     * 自动补货：由 {@link #onServerTick} 每秒驱动。
     *
     * <p>首次触发在「开服后一个完整间隔」之后（避免重启瞬间刷一轮）；间隔与数量每次实时读配置，
     * 改设置立即生效。两种模式都只处理在售商品，且只有在真有库存变化时才向客户端重发目录。</p>
     */
    private static void autoRefill(MinecraftServer server, long now) {
        TradeConfig.Settings s = TradeConfig.get().settings();
        if (nextTimerRefillMs < 0) {
            nextTimerRefillMs = now + Math.max(1, s.timerRefillIntervalS) * 1000L;
        }
        if (nextEmptyRefillMs < 0) {
            nextEmptyRefillMs = now + Math.max(1, s.emptyRefillIntervalS) * 1000L;
        }
        if (s.timerRefillEnabled && now >= nextTimerRefillMs) {
            nextTimerRefillMs = now + Math.max(1, s.timerRefillIntervalS) * 1000L;
            RefillReport r = refillAll(s.timerRefillAmount);
            if (r.units() > 0) {
                sendSyncToAll(server);
                DeltaNexus.LOGGER.info("[DN] 交易行定时补货：{}（每 {}s，每次 {}）",
                        r.describe(), s.timerRefillIntervalS, s.timerRefillAmount);
            }
        }
        if (s.emptyRefillEnabled && now >= nextEmptyRefillMs) {
            nextEmptyRefillMs = now + Math.max(1, s.emptyRefillIntervalS) * 1000L;
            RefillReport r = refillEmpty(s.emptyRefillAmount);
            if (r.units() > 0) {
                sendSyncToAll(server);
                DeltaNexus.LOGGER.info("[DN] 交易行空货补货：{}（每 {}s 检查，每次 {}）",
                        r.describe(), s.emptyRefillIntervalS, s.emptyRefillAmount);
            }
        }
    }

    // ------------------------------------------------------------------
    // 反馈
    // ------------------------------------------------------------------

    /** 热栏提示（转发 {@link ServerFeedback#hotbar}；保留方法供 network 层调用）。 */
    public static void msg(ServerPlayer player, String key, Object... args) {
        ServerFeedback.hotbar(player, key, args);
    }

    /** 日志辅助：格式化 Debug（/dn trade debug 输出用，后续指令轮补）。 */
    public static String currencyLabel() {
        return CurrencyManager.type();
    }
}
