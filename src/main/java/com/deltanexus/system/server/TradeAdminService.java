package com.deltanexus.system.server;

import com.deltanexus.system.network.packet.C2STradeAdminActionPacket;
import com.deltanexus.system.network.packet.C2STradeAdminSettingsPacket;
import com.deltanexus.system.network.packet.S2CTradeAdminStatePacket;
import com.deltanexus.system.trade.ItemSpec;
import com.deltanexus.system.trade.PricePolicy;
import com.deltanexus.system.trade.TradeCategory;
import com.deltanexus.system.trade.TradeConfig;
import com.deltanexus.system.trade.TradeGood;
import com.deltanexus.system.trade.TradeStockStore;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 交易行管理服务端逻辑（0.6.25，设置 → 交易行管理）。
 *
 * <p>界面动作与指令同一套数据源：{@link TradeConfig}（设置 / 分类 / 商品）、{@link TradeStockStore}（库存）、
 * {@link TradeService}（补货与目录广播）。所有修改都要求 OP2 + 功能可用，成功后落盘并广播交易目录。</p>
 */
public final class TradeAdminService {

    /** 与 {@code /dn trade} 写操作同一口径的权限检查。 */
    public static boolean canEdit(ServerPlayer player) {
        return player != null && PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
    }

    /** 构造一份界面快照。 */
    public static S2CTradeAdminStatePacket snapshot(boolean editable) {
        TradeConfig cfg = TradeConfig.get();
        TradeConfig.Settings s = cfg.settings();
        List<TradeCategory> cats = cfg.categoriesSnapshot();
        List<S2CTradeAdminStatePacket.Cat> catRows = new ArrayList<>(cats.size());
        for (TradeCategory c : cats) {
            catRows.add(new S2CTradeAdminStatePacket.Cat(c.id == null ? "" : c.id, c.name == null ? "" : c.name));
        }
        List<TradeGood> goods = new ArrayList<>(cfg.goodsSnapshot());
        goods.sort(Comparator.comparing((TradeGood g) -> g.categoryId == null ? "" : g.categoryId)
                .thenComparing(g -> g.id == null ? "" : g.id));
        List<S2CTradeAdminStatePacket.Good> goodRows = new ArrayList<>(goods.size());
        for (TradeGood g : goods) {
            PricePolicy buyPolicy = g.buyPolicy();
            goodRows.add(new S2CTradeAdminStatePacket.Good(
                    g.id == null ? "" : g.id,
                    g.categoryId == null ? "" : g.categoryId,
                    g.displayName() == null ? "" : g.displayName(),
                    g.spec == null || g.spec.item == null ? "" : g.spec.item,
                    g.spec == null || g.spec.matchMode == null ? "" : g.spec.matchMode.key,
                    g.spec == null ? 0 : g.spec.unitCount,
                    g.enabled, g.buyable,
                    TradeStockStore.get(g.id),
                    g.stockMin, g.stockMax, g.blockBelowMin,
                    buyPolicy == null ? "" : buyPolicy.describe(),
                    g.sell == null ? "" : g.sell.describe(),
                    g.market == null ? "" : g.market.describe()));
        }
        return new S2CTradeAdminStatePacket(s.multiplier, s.feedRefreshIntervalS, s.evalTimeoutMs,
                s.sellEnabled, s.sellSpreadGuard == null ? "warn" : s.sellSpreadGuard, s.refillAmount,
                s.emptyRefillEnabled, s.emptyRefillAmount, s.emptyRefillIntervalS,
                s.timerRefillEnabled, s.timerRefillAmount, s.timerRefillIntervalS,
                catRows, goodRows, editable);
    }

    // ---- 全局设置 ----

    /** 保存 12 项全局设置（范围夹取后写入并落盘、广播目录）。 */
    public static void applySettings(ServerPlayer player, C2STradeAdminSettingsPacket msg) {
        TradeConfig cfg = TradeConfig.get();
        TradeConfig.Settings s = cfg.settings();
        s.multiplier = clampDouble(msg.multiplier, 0.01D, 1000.0D, 1.0D);
        s.feedRefreshIntervalS = clampInt(msg.feedRefreshIntervalS, 1, 86400, 600);
        s.evalTimeoutMs = clampInt(msg.evalTimeoutMs, 1, 1000, 20);
        s.sellEnabled = msg.sellEnabled;
        s.sellSpreadGuard = normalizeGuard(msg.sellSpreadGuard);
        s.refillAmount = clampInt(msg.refillAmount, 1, 1_000_000, 1);
        s.emptyRefillEnabled = msg.emptyRefillEnabled;
        s.emptyRefillAmount = clampInt(msg.emptyRefillAmount, 1, 1_000_000, 1);
        s.emptyRefillIntervalS = clampInt(msg.emptyRefillIntervalS, 1, 86400, 60);
        s.timerRefillEnabled = msg.timerRefillEnabled;
        s.timerRefillAmount = clampInt(msg.timerRefillAmount, 1, 1_000_000, 1);
        s.timerRefillIntervalS = clampInt(msg.timerRefillIntervalS, 1, 86400, 600);
        cfg.saveNow();
        broadcast(player);
        ServerFeedback.hotbar(player, "msg.dn.trade_admin.settings_saved");
    }

    // ---- 动作 ----

    /**
     * 执行一个界面动作；返回 {@code true} 表示已生效（失败时调用方回 {@code msg.dn.trade_admin.fail}）。
     */
    public static boolean applyAction(ServerPlayer player, C2STradeAdminActionPacket msg) {
        String action = msg.action == null ? "" : msg.action;
        String id = msg.id == null ? "" : msg.id.trim();
        String text = msg.text == null ? "" : msg.text.trim();
        TradeConfig cfg = TradeConfig.get();
        switch (action) {
            case "stock_add": {
                TradeGood g = requireGood(id);
                if (g == null) {
                    return false;
                }
                int delta = msg.intValue;
                if (delta == 0) {
                    return false;
                }
                int after = TradeStockStore.add(g.id, delta);
                TradeStockStore.saveDebounced();
                broadcast(player);
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.stock_changed", g.id, after);
                return true;
            }
            case "stock_set": {
                TradeGood g = requireGood(id);
                if (g == null) {
                    return false;
                }
                int after = TradeStockStore.set(g.id, clampInt(msg.intValue, 0, 1_000_000, 0));
                TradeStockStore.saveDebounced();
                broadcast(player);
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.stock_changed", g.id, after);
                return true;
            }
            case "refill_all": {
                int amount = Math.max(1, msg.intValue);
                TradeService.RefillReport r = TradeService.refillAll(amount);
                if (r.units() > 0) {
                    broadcast(player);
                }
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.refilled", r.goods(), r.units());
                return true;
            }
            case "refill_category": {
                if (cfg.category(text) == null) {
                    return false;
                }
                int amount = Math.max(1, msg.intValue);
                TradeService.RefillReport r = TradeService.refillCategory(text, amount);
                if (r.units() > 0) {
                    broadcast(player);
                }
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.refilled", r.goods(), r.units());
                return true;
            }
            case "good_enable": {
                TradeGood g = requireGood(id);
                if (g == null) {
                    return false;
                }
                g.enabled = msg.boolValue;
                commitConfig(player, cfg);
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.good_changed", g.id);
                return true;
            }
            case "good_buyable": {
                TradeGood g = requireGood(id);
                if (g == null) {
                    return false;
                }
                g.buyable = msg.boolValue;
                commitConfig(player, cfg);
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.good_changed", g.id);
                return true;
            }
            case "good_remove": {
                TradeGood g = requireGood(id);
                if (g == null) {
                    return false;
                }
                cfg.goodsMutable().remove(g.id);
                commitConfig(player, cfg);
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.good_removed", g.id);
                return true;
            }
            case "good_add_hand": {
                if (text.isEmpty() || cfg.category(text) == null || id.isEmpty() || cfg.hasGood(id)) {
                    return false;
                }
                HeldItem held = HeldItem.of(player);
                if (held == null) {
                    return false;
                }
                TradeGood g = new TradeGood();
                g.id = id;
                g.categoryId = text;
                g.spec.item = held.id();
                g.spec.nbt = held.nbtOrEmpty();
                g.spec.unitCount = 1;
                g.spec.matchMode = ItemSpec.MatchMode.ID;
                g.buyable = true;
                g.enabled = true;
                cfg.goodsMutable().put(id, g);
                commitConfig(player, cfg);
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.good_added", id, held.id());
                return true;
            }
            case "cat_add": {
                if (id.isEmpty() || cfg.hasCategory(id)) {
                    return false;
                }
                cfg.categoriesMutable().put(id, new TradeCategory(id, text.isEmpty() ? id : text));
                commitConfig(player, cfg);
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.cat_changed");
                return true;
            }
            case "cat_rename": {
                TradeCategory c = cfg.category(id);
                if (c == null) {
                    return false;
                }
                c.name = text;
                commitConfig(player, cfg);
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.cat_changed");
                return true;
            }
            case "cat_remove": {
                TradeCategory c = cfg.category(id);
                if (c == null || !cfg.goodsOfCategory(id).isEmpty()) {
                    return false;
                }
                cfg.categoriesMutable().remove(id);
                commitConfig(player, cfg);
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.cat_changed");
                return true;
            }
            default:
                return false;
        }
    }

    private static TradeGood requireGood(String id) {
        if (id.isEmpty() || !TradeConfig.get().hasGood(id)) {
            return null;
        }
        return TradeConfig.get().good(id);
    }

    private static void commitConfig(ServerPlayer player, TradeConfig cfg) {
        cfg.saveDebounced();
        broadcast(player);
    }

    private static void broadcast(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server != null) {
            TradeService.sendSyncToAll(server);
        }
    }

    private static int clampInt(int v, int min, int max, int fallback) {
        if (v < min || v > max) {
            return v == 0 && min > 0 ? fallback : Math.max(min, Math.min(max, v));
        }
        return v;
    }

    private static double clampDouble(double v, double min, double max, double fallback) {
        if (!Double.isFinite(v)) {
            return fallback;
        }
        return Math.max(min, Math.min(max, v));
    }

    private static String normalizeGuard(String raw) {
        if (raw == null) {
            return "warn";
        }
        String s = raw.trim();
        return switch (s) {
            case "warn", "block", "off" -> s;
            default -> "warn";
        };
    }
}
