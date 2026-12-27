package com.deltanexus.system.network.packet;

import com.deltanexus.system.client.config.ClientTradeAdminState;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：「交易行管理」界面快照（0.6.25，设置 → 交易行管理）。
 *
 * <p>含全局设置（{@code TradeConfig.Settings} 全部 12 项）、分类列表、商品列表（含实时库存与价格策略描述）
 * 与 {@code editable}（请求者是否 OP2）。所有修改走专用动作包 / 设置包，服务端处理后重发本包刷新界面。</p>
 */
public class S2CTradeAdminStatePacket {

    /** 分类行。 */
    public record Cat(String id, String name) {
    }

    /** 商品行（含实时库存与三方向价格描述）。 */
    public record Good(String id, String categoryId, String displayName, String itemId, String matchMode,
                       int unitCount, boolean enabled, boolean buyable, int stock, int stockMin, int stockMax,
                       boolean blockBelowMin, String buyPrice, String sellPrice, String marketPrice) {
    }

    public final double multiplier;
    public final int feedRefreshIntervalS;
    public final int evalTimeoutMs;
    public final boolean sellEnabled;
    public final String sellSpreadGuard;
    public final int refillAmount;
    public final boolean emptyRefillEnabled;
    public final int emptyRefillAmount;
    public final int emptyRefillIntervalS;
    public final boolean timerRefillEnabled;
    public final int timerRefillAmount;
    public final int timerRefillIntervalS;
    public final List<Cat> categories;
    public final List<Good> goods;
    public final boolean editable;

    public S2CTradeAdminStatePacket(double multiplier, int feedRefreshIntervalS, int evalTimeoutMs,
                                    boolean sellEnabled, String sellSpreadGuard, int refillAmount,
                                    boolean emptyRefillEnabled, int emptyRefillAmount, int emptyRefillIntervalS,
                                    boolean timerRefillEnabled, int timerRefillAmount, int timerRefillIntervalS,
                                    List<Cat> categories, List<Good> goods, boolean editable) {
        this.multiplier = multiplier;
        this.feedRefreshIntervalS = feedRefreshIntervalS;
        this.evalTimeoutMs = evalTimeoutMs;
        this.sellEnabled = sellEnabled;
        this.sellSpreadGuard = sellSpreadGuard;
        this.refillAmount = refillAmount;
        this.emptyRefillEnabled = emptyRefillEnabled;
        this.emptyRefillAmount = emptyRefillAmount;
        this.emptyRefillIntervalS = emptyRefillIntervalS;
        this.timerRefillEnabled = timerRefillEnabled;
        this.timerRefillAmount = timerRefillAmount;
        this.timerRefillIntervalS = timerRefillIntervalS;
        this.categories = categories == null ? List.of() : List.copyOf(categories);
        this.goods = goods == null ? List.of() : List.copyOf(goods);
        this.editable = editable;
    }

    public static void encode(S2CTradeAdminStatePacket msg, FriendlyByteBuf buf) {
        buf.writeDouble(msg.multiplier);
        buf.writeInt(msg.feedRefreshIntervalS);
        buf.writeInt(msg.evalTimeoutMs);
        buf.writeBoolean(msg.sellEnabled);
        buf.writeUtf(msg.sellSpreadGuard == null ? "warn" : msg.sellSpreadGuard, 16);
        buf.writeInt(msg.refillAmount);
        buf.writeBoolean(msg.emptyRefillEnabled);
        buf.writeInt(msg.emptyRefillAmount);
        buf.writeInt(msg.emptyRefillIntervalS);
        buf.writeBoolean(msg.timerRefillEnabled);
        buf.writeInt(msg.timerRefillAmount);
        buf.writeInt(msg.timerRefillIntervalS);
        buf.writeVarInt(msg.categories.size());
        for (Cat c : msg.categories) {
            buf.writeUtf(c.id == null ? "" : c.id, 128);
            buf.writeUtf(c.name == null ? "" : c.name, 256);
        }
        buf.writeVarInt(msg.goods.size());
        for (Good g : msg.goods) {
            buf.writeUtf(g.id == null ? "" : g.id, 128);
            buf.writeUtf(g.categoryId == null ? "" : g.categoryId, 128);
            buf.writeUtf(g.displayName == null ? "" : g.displayName, 256);
            buf.writeUtf(g.itemId == null ? "" : g.itemId, 256);
            buf.writeUtf(g.matchMode == null ? "" : g.matchMode, 32);
            buf.writeInt(g.unitCount);
            buf.writeBoolean(g.enabled);
            buf.writeBoolean(g.buyable);
            buf.writeInt(g.stock);
            buf.writeInt(g.stockMin);
            buf.writeInt(g.stockMax);
            buf.writeBoolean(g.blockBelowMin);
            buf.writeUtf(g.buyPrice == null ? "" : g.buyPrice, 256);
            buf.writeUtf(g.sellPrice == null ? "" : g.sellPrice, 256);
            buf.writeUtf(g.marketPrice == null ? "" : g.marketPrice, 256);
        }
        buf.writeBoolean(msg.editable);
    }

    public static S2CTradeAdminStatePacket decode(FriendlyByteBuf buf) {
        double multiplier = buf.readDouble();
        int feedRefreshIntervalS = buf.readInt();
        int evalTimeoutMs = buf.readInt();
        boolean sellEnabled = buf.readBoolean();
        String sellSpreadGuard = buf.readUtf(16);
        int refillAmount = buf.readInt();
        boolean emptyRefillEnabled = buf.readBoolean();
        int emptyRefillAmount = buf.readInt();
        int emptyRefillIntervalS = buf.readInt();
        boolean timerRefillEnabled = buf.readBoolean();
        int timerRefillAmount = buf.readInt();
        int timerRefillIntervalS = buf.readInt();
        int catN = buf.readVarInt();
        List<Cat> categories = new ArrayList<>(Math.min(catN, 1024));
        for (int i = 0; i < catN; i++) {
            categories.add(new Cat(buf.readUtf(128), buf.readUtf(256)));
        }
        int goodN = buf.readVarInt();
        List<Good> goods = new ArrayList<>(Math.min(goodN, 8192));
        for (int i = 0; i < goodN; i++) {
            goods.add(new Good(buf.readUtf(128), buf.readUtf(128), buf.readUtf(256), buf.readUtf(256),
                    buf.readUtf(32), buf.readInt(), buf.readBoolean(), buf.readBoolean(),
                    buf.readInt(), buf.readInt(), buf.readInt(), buf.readBoolean(),
                    buf.readUtf(256), buf.readUtf(256), buf.readUtf(256)));
        }
        boolean editable = buf.readBoolean();
        return new S2CTradeAdminStatePacket(multiplier, feedRefreshIntervalS, evalTimeoutMs, sellEnabled,
                sellSpreadGuard, refillAmount, emptyRefillEnabled, emptyRefillAmount, emptyRefillIntervalS,
                timerRefillEnabled, timerRefillAmount, timerRefillIntervalS, categories, goods, editable);
    }

    public static void handle(S2CTradeAdminStatePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    @OnlyIn(Dist.CLIENT)
    private static final class ClientHandler {

        private ClientHandler() {
        }

        static void handle(S2CTradeAdminStatePacket msg) {
            ClientTradeAdminState.set(msg);
        }
    }
}
