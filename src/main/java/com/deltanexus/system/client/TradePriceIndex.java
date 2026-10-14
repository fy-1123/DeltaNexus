package com.deltanexus.system.client;

import com.deltanexus.system.network.packet.SyncTradeCatalogPacket;
import com.deltanexus.system.trade.ItemSpec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户端「展示价格」索引（0.5.1Beta 虚 lore 改造）。
 *
 * <p>与 {@link TradeSellIndex} 同构：把目录里<b>任一带有效价</b>的商品按物品注册 id 分桶，
 * 桶内按匹配优先级 full_nbt &gt; partial_nbt &gt; id 排序，索引按
 * {@link TradeClientState#revision()} 缓存，目录不变则零重建。</p>
 *
 * <p>命中口径与服务端交易行求价一致：取匹配优先级最高的商品，
 * 再按 market → sell → buy 取首个有效价（{@code >= 0}）。</p>
 */
public final class TradePriceIndex {

    /** 索引条目：三个方向的展示价（-1 = 无值）+ 匹配优先级 + 规格。 */
    private record Entry(long marketPrice, long sellPrice, long buyPrice, int priority, ItemSpec spec) {
    }

    private static volatile TradePriceIndex instance;
    private static volatile long builtRevision = Long.MIN_VALUE;

    private final Map<String, List<Entry>> byItem;
    private final long revision;

    private TradePriceIndex(Map<String, List<Entry>> byItem, long revision) {
        this.byItem = byItem;
        this.revision = revision;
    }

    /** 取当前目录对应的索引（目录修订号变化才重建）。 */
    public static TradePriceIndex get() {
        long rev = TradeClientState.revision();
        TradePriceIndex idx = instance;
        if (idx != null && idx.revision == rev) {
            return idx;
        }
        synchronized (TradePriceIndex.class) {
            if (instance != null && instance.revision == rev) {
                return instance;
            }
            Map<String, List<Entry>> map = new HashMap<>();
            for (SyncTradeCatalogPacket.Good g : TradeClientState.goods()) {
                if (g.itemId == null || g.itemId.isEmpty()) {
                    continue;
                }
                // 三个方向都无有效价（未上架 / 定价不可用）→ 不进索引
                if (g.marketPrice < 0 && g.sellPrice < 0 && g.buyPrice < 0) {
                    continue;
                }
                ItemSpec spec = new ItemSpec();
                spec.item = g.itemId;
                spec.nbt = g.nbt == null ? "" : g.nbt;
                spec.unitCount = Math.max(1, g.unitCount);
                spec.matchMode = ItemSpec.MatchMode.parse(g.matchMode);
                for (Map.Entry<String, ItemSpec.KeyRule> e : g.matchKeys.entrySet()) {
                    ItemSpec.KeyRule r = e.getValue();
                    spec.matchKeys.put(e.getKey(), new ItemSpec.KeyRule(
                            r == null || r.op == null ? ItemSpec.KeyOp.EXACT : r.op,
                            r == null || r.value == null ? "" : r.value));
                }
                spec.durabilityEnabled = g.durabilityEnabled;
                spec.durabilityOp = g.durabilityOp == null ? "=" : g.durabilityOp;
                spec.durabilityValue = g.durabilityValue;
                int priority = switch (spec.matchMode) {
                    case FULL_NBT -> 3;
                    case PARTIAL_NBT -> 2;
                    default -> 1;
                };
                map.computeIfAbsent(g.itemId, k -> new ArrayList<>())
                        .add(new Entry(g.marketPrice, g.sellPrice, g.buyPrice, priority, spec));
            }
            map.values().forEach(list -> list.sort((a, b) -> Integer.compare(b.priority(), a.priority())));
            instance = new TradePriceIndex(map, rev);
            builtRevision = rev;
            return instance;
        }
    }

    /**
     * 求物品的展示价格：匹配优先级最高者，按 market → sell → buy 取首个有效价。
     *
     * @return 有效展示价；无匹配或无有效价时返回 -1
     */
    public long price(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return -1;
        }
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (key == null) {
            return -1;
        }
        List<Entry> list = byItem.get(key.toString());
        if (list == null) {
            return -1;
        }
        for (Entry e : list) {
            if (!e.spec().matches(stack)) {
                continue;
            }
            if (e.marketPrice() >= 0) {
                return e.marketPrice();
            }
            if (e.sellPrice() >= 0) {
                return e.sellPrice();
            }
            if (e.buyPrice() >= 0) {
                return e.buyPrice();
            }
        }
        return -1;
    }
}
