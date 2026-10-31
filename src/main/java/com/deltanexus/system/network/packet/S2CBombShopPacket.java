package com.deltanexus.system.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * S2C：爆破商店目录与「每人每回合限购」剩余次数（0.6.0Beta W4-D，方案 §3.2 / §10.1）。
 *
 * <p>整体替换语义：客户端收到后直接用本列表覆盖本地缓存（空列表 = 清空），
 * 因此不需要增量同步。每次购买成功/失败、回合切换（限购重置）后由 W4-C 的
 * {@code BombShopService} 重新下发一份。</p>
 *
 * <p>{@code remaining < 0} 表示该商品「本回合不限购」（对应配置
 * {@code limit_per_round = 0}），客户端据此显示「不限」而不是 0。</p>
 *
 * <p>接线由 Lead 完成（{@code PacketHandler} 内注册，协议版本 {@code dn4}）。</p>
 */
public final class S2CBombShopPacket {

    /** 单个商店商品条目。 */
    public record Entry(String id, String iconItem, String kind, int price, int remaining) {
    }

    /** 列表长度上限（防御异常数据）。 */
    public static final int MAX_ENTRIES = 128;

    /** 字段长度上限（writeUtf 超长会抛异常，构造器统一截断）。 */
    private static final int MAX_MATCH_ID_LEN = 64;
    private static final int MAX_ENTRY_ID_LEN = 64;
    private static final int MAX_ICON_LEN = 128;
    private static final int MAX_KIND_LEN = 16;
    /** 价格/剩余次数上限，避免负值或异常大数污染客户端。 */
    private static final int MAX_COUNT = 1_000_000;

    /** 所属战局 id；空串表示「不在爆破对局中」，客户端据此清空商店缓存。 */
    public final String matchId;
    /** 商店目录（永不 null）。 */
    public final List<Entry> entries;

    public S2CBombShopPacket(String matchId, List<Entry> entries) {
        this.matchId = clamp(matchId, MAX_MATCH_ID_LEN);
        if (entries == null || entries.isEmpty()) {
            this.entries = List.of();
        } else {
            List<Entry> copy = new ArrayList<>(Math.min(entries.size(), MAX_ENTRIES));
            for (Entry entry : entries) {
                if (entry == null) {
                    continue;
                }
                copy.add(normalize(entry));
                if (copy.size() >= MAX_ENTRIES) {
                    break;
                }
            }
            this.entries = List.copyOf(copy);
        }
    }

    /** 归一化条目：null → 空串、超长截断、价格非负、剩余次数 {@code <0} 归一到 {@code -1}（不限）。 */
    private static Entry normalize(Entry entry) {
        return new Entry(
                clamp(entry.id(), MAX_ENTRY_ID_LEN),
                clamp(entry.iconItem(), MAX_ICON_LEN),
                clamp(entry.kind(), MAX_KIND_LEN),
                Math.max(0, Math.min(MAX_COUNT, entry.price())),
                entry.remaining() < 0 ? -1 : Math.min(MAX_COUNT, entry.remaining()));
    }

    private static String clamp(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    public static void encode(S2CBombShopPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.matchId, MAX_MATCH_ID_LEN);
        buf.writeVarInt(msg.entries.size());
        for (Entry entry : msg.entries) {
            buf.writeUtf(entry.id(), MAX_ENTRY_ID_LEN);
            buf.writeUtf(entry.iconItem(), MAX_ICON_LEN);
            buf.writeUtf(entry.kind(), MAX_KIND_LEN);
            buf.writeVarInt(entry.price());
            // remaining 可能是 -1（不限），VarInt 本身支持负数编码，无需特殊处理。
            buf.writeVarInt(entry.remaining());
        }
    }

    public static S2CBombShopPacket decode(FriendlyByteBuf buf) {
        String matchId = buf.readUtf(MAX_MATCH_ID_LEN);
        int size = buf.readVarInt();
        if (size <= 0) {
            return new S2CBombShopPacket(matchId, List.of());
        }
        size = Math.min(size, MAX_ENTRIES);
        List<Entry> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            String id = buf.readUtf(MAX_ENTRY_ID_LEN);
            String iconItem = buf.readUtf(MAX_ICON_LEN);
            String kind = buf.readUtf(MAX_KIND_LEN);
            int price = buf.readVarInt();
            int remaining = buf.readVarInt();
            entries.add(new Entry(id, iconItem, kind, price, remaining));
        }
        return new S2CBombShopPacket(matchId, entries);
    }

    public static void handle(S2CBombShopPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 仅客户端；服务端不会加载（{@link DnPacket#runOnClient} 包了 DistExecutor）。 */
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CBombShopPacket msg) {
            if (msg.matchId.isEmpty()) {
                com.deltanexus.system.client.bomb.ClientBombState.clearShop();
                return;
            }
            List<com.deltanexus.system.client.bomb.ClientBombState.ShopEntry> mapped =
                    new ArrayList<>(msg.entries.size());
            for (Entry entry : msg.entries) {
                mapped.add(new com.deltanexus.system.client.bomb.ClientBombState.ShopEntry(
                        entry.id(),
                        entry.iconItem(),
                        entry.kind(),
                        entry.price(),
                        entry.remaining()));
            }
            com.deltanexus.system.client.bomb.ClientBombState.setShop(msg.matchId, mapped);
            // 商店刷新成功即视为「上一条购买请求已处理」，清掉命令行提示。
            com.deltanexus.system.client.bomb.ClientBombState.clearLastAction();
        }
    }
}
