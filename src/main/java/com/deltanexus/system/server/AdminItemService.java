package com.deltanexus.system.server;

import com.deltanexus.system.grid.GearConfig;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.grid.GridSize;
import com.deltanexus.system.grid.ItemSizeConfig;
import com.deltanexus.system.network.packet.C2SAdminItemActionPacket;
import com.deltanexus.system.network.packet.S2CAdminItemStatePacket;
import com.deltanexus.system.network.packet.S2CAdminItemStatePacket.Cat;
import com.deltanexus.system.network.packet.S2CAdminItemStatePacket.Good;
import com.deltanexus.system.trade.ItemSpec;
import com.deltanexus.system.trade.PricePolicy;
import com.deltanexus.system.trade.TradeCategory;
import com.deltanexus.system.trade.TradeConfig;
import com.deltanexus.system.trade.TradeGood;
import com.deltanexus.system.value.ItemValueService;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 管理员物品属性后台的服务端逻辑（0.6.14）。
 *
 * <p>一个物品的「属性」在本模组分散在三处：占格尺寸 {@link ItemSizeConfig}、装备容器
 * {@link GearConfig}、交易行商品 {@link TradeConfig}。本服务把它们按物品 id 聚合成一份
 * 快照，并提供写入动作；权限校验在包里做，这里只负责业务（便于以后写服务端测试直接调）。</p>
 */
public final class AdminItemService {

    public static final String ACTION_SIZE_SET = "size_set";
    public static final String ACTION_SIZE_CLEAR = "size_clear";
    public static final String ACTION_GEAR_SET = "gear_set";
    public static final String ACTION_GEAR_CLEAR = "gear_clear";
    public static final String ACTION_TRADE_ADD = "trade_add";

    /** 固定价上限（与交易行数值范围保持同一量级，防止录入离谱值）。 */
    public static final double MAX_PRICE = 1_000_000_000D;

    private AdminItemService() {
    }

    // ================================================================ 查询

    /** 查询某物品的当前状态（提示为空）。 */
    public static S2CAdminItemStatePacket query(String itemId) {
        return buildState(itemId, true, "", "");
    }

    /** 无权限回包：仍带上该物品的状态结构，界面不会卡在加载中。 */
    public static S2CAdminItemStatePacket denied(String itemId) {
        return buildState(itemId, false, "msg.dn.itemadmin.no_perm", "");
    }

    // ================================================================ 动作

    /** 处理一次修改动作，并回带最新快照。 */
    public static S2CAdminItemStatePacket handle(ServerPlayer player, C2SAdminItemActionPacket msg) {
        String id = normalizeId(msg.itemId);
        Item item = itemOf(id);
        if (item == null) {
            return buildState(id, false, "msg.dn.itemadmin.item_invalid", id);
        }
        String action = msg.action == null ? "" : msg.action.trim().toLowerCase(Locale.ROOT);
        return switch (action) {
            case ACTION_SIZE_SET -> sizeSet(id, item, msg.w, msg.h);
            case ACTION_SIZE_CLEAR -> sizeClear(id, item);
            case ACTION_GEAR_SET -> gearSet(id, item, msg.kind, msg.w, msg.h);
            case ACTION_GEAR_CLEAR -> gearClear(id, item);
            case ACTION_TRADE_ADD -> tradeAdd(player, id, item, msg);
            default -> buildState(id, false, "msg.dn.itemadmin.action_invalid", action);
        };
    }

    private static S2CAdminItemStatePacket sizeSet(String id, Item item, int w, int h) {
        int cw = clampDim(w);
        int ch = clampDim(h);
        ItemSizeConfig.setSize(id, cw, ch);
        ManufacturingService.broadcastGridConfig();
        return buildState(id, true, "msg.dn.itemadmin.size_set", cw + "×" + ch);
    }

    private static S2CAdminItemStatePacket sizeClear(String id, Item item) {
        boolean removed = ItemSizeConfig.removeSize(id);
        if (!removed) {
            return buildState(id, false, "msg.dn.itemadmin.size_not_custom", id);
        }
        ManufacturingService.broadcastGridConfig();
        return buildState(id, true, "msg.dn.itemadmin.size_clear", "");
    }

    private static S2CAdminItemStatePacket gearSet(String id, Item item, String kindId, int w, int h) {
        GearKind kind = GearKind.byId(kindId);
        if (kind == null) {
            return buildState(id, false, "msg.dn.itemadmin.gear_kind_invalid", kindId == null ? "" : kindId);
        }
        GridSize def = kind.defaultSize();
        int gw = w <= 0 ? def.w() : w;
        int gh = h <= 0 ? def.h() : h;
        GridSize max = kind.maxSize();
        gw = Math.max(1, Math.min(9, Math.min(max.w(), gw)));
        gh = Math.max(1, Math.min(9, Math.min(max.h(), gh)));
        if (!GearConfig.set(item, kind, new GridSize(gw, gh))) {
            return buildState(id, false, "msg.dn.itemadmin.failed", "");
        }
        return buildState(id, true, "msg.dn.itemadmin.gear_set", kind.id() + " " + gw + "×" + gh);
    }

    private static S2CAdminItemStatePacket gearClear(String id, Item item) {
        if (!GearConfig.remove(item)) {
            return buildState(id, false, "msg.dn.itemadmin.gear_not_registered", id);
        }
        return buildState(id, true, "msg.dn.itemadmin.gear_clear", "");
    }

    private static S2CAdminItemStatePacket tradeAdd(ServerPlayer player, String id, Item item,
                                                    C2SAdminItemActionPacket msg) {
        String categoryId = msg.categoryId == null ? "" : msg.categoryId.trim();
        if (categoryId.isEmpty() || !TradeConfig.get().hasCategory(categoryId)) {
            return buildState(id, false, "msg.dn.itemadmin.trade_category_missing", categoryId);
        }
        String goodId = msg.goodId == null ? "" : msg.goodId.trim();
        if (goodId.isEmpty() || goodId.length() > 64 || !goodId.matches("[A-Za-z0-9_.\\-]+")) {
            return buildState(id, false, "msg.dn.itemadmin.trade_good_id_invalid", goodId);
        }
        if (TradeConfig.get().hasGood(goodId)) {
            return buildState(id, false, "msg.dn.itemadmin.trade_exists", goodId);
        }
        double price = msg.price;
        if (!Double.isFinite(price) || price < 1D || price > MAX_PRICE) {
            return buildState(id, false, "msg.dn.itemadmin.trade_price_invalid", "");
        }
        String display = msg.displayName == null ? "" : msg.displayName.trim();
        if (display.length() > 64) {
            return buildState(id, false, "msg.dn.itemadmin.failed", "");
        }
        TradeGood good = new TradeGood();
        good.id = goodId;
        good.categoryId = categoryId;
        good.spec.item = id;
        good.spec.nbt = "";
        good.spec.unitCount = 1;
        good.spec.matchMode = ItemSpec.MatchMode.ID;
        good.buyable = true;
        good.enabled = true;
        good.displayName = display;
        PricePolicy buy = new PricePolicy(PricePolicy.Mode.FIXED);
        buy.value = price;
        good.buy = buy;
        TradeConfig.get().goodsMutable().put(goodId, good);
        TradeConfig.get().saveDebounced();
        if (player != null && player.getServer() != null) {
            TradeService.sendSyncToAll(player.getServer());
        }
        return buildState(id, true, "msg.dn.itemadmin.trade_added", goodId);
    }

    // ================================================================ 内部

    private static S2CAdminItemStatePacket buildState(String rawItemId, boolean ok, String messageKey,
                                                      String messageArg) {
        ResourceLocation key = ResourceLocation.tryParse(rawItemId == null ? "" : rawItemId.trim());
        String normalized = key == null ? "" : key.toString();
        Item item = key == null ? null : ForgeRegistries.ITEMS.getValue(key);
        boolean valid = item != null && item != Items.AIR;
        if (!valid) {
            return new S2CAdminItemStatePacket(ok, messageKey, messageArg, normalized, false,
                    1, 1, false, "", 0, 0, categories(), List.of(), 1L);
        }
        GridSize size = ItemSizeConfig.sizeOf(item);
        boolean custom = ItemSizeConfig.allCustom().containsKey(normalized);
        GearConfig.GearSpec spec = GearConfig.specOf(item);
        String gearKind = spec == null || spec.kind() == null ? "" : spec.kind().id();
        int gearW = spec == null ? 0 : spec.size().w();
        int gearH = spec == null ? 0 : spec.size().h();
        long suggested = 1L;
        try {
            suggested = Math.max(1L, ItemValueService.unitValue(new ItemStack(item)));
        } catch (Throwable ignored) {
            // 价值服务异常不应影响后台打开
        }
        List<Good> goods = new ArrayList<>();
        for (TradeGood g : TradeConfig.get().goodsSnapshot()) {
            if (g != null && normalized.equals(g.spec.item)) {
                goods.add(new Good(g.id, g.displayName(), g.enabled));
                if (goods.size() >= S2CAdminItemStatePacket.MAX_GOODS) {
                    break;
                }
            }
        }
        return new S2CAdminItemStatePacket(ok, messageKey, messageArg, normalized, true,
                size.w(), size.h(), custom, gearKind, gearW, gearH, categories(), goods, suggested);
    }

    private static List<Cat> categories() {
        List<Cat> out = new ArrayList<>();
        for (TradeCategory c : TradeConfig.get().categoriesSnapshot()) {
            if (c == null || c.id == null || c.id.isBlank()) {
                continue;
            }
            out.add(new Cat(c.id, c.displayName()));
            if (out.size() >= S2CAdminItemStatePacket.MAX_CATEGORIES) {
                break;
            }
        }
        return out;
    }

    private static String normalizeId(String raw) {
        ResourceLocation key = ResourceLocation.tryParse(raw == null ? "" : raw.trim());
        return key == null ? "" : key.toString();
    }

    private static Item itemOf(String normalizedId) {
        ResourceLocation key = ResourceLocation.tryParse(normalizedId == null ? "" : normalizedId);
        if (key == null) {
            return null;
        }
        Item item = ForgeRegistries.ITEMS.getValue(key);
        return item == null || item == Items.AIR ? null : item;
    }

    private static int clampDim(int v) {
        return Math.max(1, Math.min(9, v));
    }
}
