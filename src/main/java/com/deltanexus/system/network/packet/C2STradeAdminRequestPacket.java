package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.TradeAdminService;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求「交易行管理」快照（0.6.25，设置 → 交易行管理）。
 *
 * <p>请求者无 OP2 时仍回包（界面只读）；与基本设置同一套口径。</p>
 */
public class C2STradeAdminRequestPacket {

    public C2STradeAdminRequestPacket() {
    }

    public static void encode(C2STradeAdminRequestPacket msg, FriendlyByteBuf buf) {
    }

    public static C2STradeAdminRequestPacket decode(FriendlyByteBuf buf) {
        return new C2STradeAdminRequestPacket();
    }

    public static void handle(C2STradeAdminRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            boolean editable = TradeAdminService.canEdit(player);
            PacketHandler.sendToPlayer(player, TradeAdminService.snapshot(editable));
        });
    }
}
