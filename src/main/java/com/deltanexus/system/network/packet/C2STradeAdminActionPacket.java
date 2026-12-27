package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.ServerFeedback;
import com.deltanexus.system.server.TradeAdminService;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：交易行管理动作（0.6.25）。
 *
 * <p>{@code action} ∈ {stock_add, stock_set, refill_all, refill_category, good_enable, good_buyable,
 * good_remove, good_add_hand, cat_add, cat_rename, cat_remove}；{@code id}/{@code text} 为对应标识与文本，
 * {@code intValue}/{@code doubleValue}/{@code boolValue} 为数值/开关参数。服务端校验后执行并回发最新快照。</p>
 */
public class C2STradeAdminActionPacket {

    public final String action;
    public final String id;
    public final String text;
    public final int intValue;
    public final double doubleValue;
    public final boolean boolValue;

    public C2STradeAdminActionPacket(String action, String id, String text, int intValue, double doubleValue,
                                     boolean boolValue) {
        this.action = action == null ? "" : action;
        this.id = id == null ? "" : id;
        this.text = text == null ? "" : text;
        this.intValue = intValue;
        this.doubleValue = doubleValue;
        this.boolValue = boolValue;
    }

    public static void encode(C2STradeAdminActionPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.action, 64);
        buf.writeUtf(msg.id, 256);
        buf.writeUtf(msg.text, 512);
        buf.writeInt(msg.intValue);
        buf.writeDouble(msg.doubleValue);
        buf.writeBoolean(msg.boolValue);
    }

    public static C2STradeAdminActionPacket decode(FriendlyByteBuf buf) {
        return new C2STradeAdminActionPacket(buf.readUtf(64), buf.readUtf(256), buf.readUtf(512),
                buf.readInt(), buf.readDouble(), buf.readBoolean());
    }

    public static void handle(C2STradeAdminActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            boolean editable = TradeAdminService.canEdit(player);
            if (!editable) {
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.no_permission");
            } else if (!TradeAdminService.applyAction(player, msg)) {
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.fail");
            }
            PacketHandler.sendToPlayer(player, TradeAdminService.snapshot(editable));
        });
    }
}
