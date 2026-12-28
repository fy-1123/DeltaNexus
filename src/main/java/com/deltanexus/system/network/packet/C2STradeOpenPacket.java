package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端：请求打开交易行（未绑定按键 / 客户端 UI 入口同源）。
 * 服务端在 {@link TradeService#open(ServerPlayer)} 做权限校验并下发目录 + 开屏。
 */
public class C2STradeOpenPacket {

    public C2STradeOpenPacket() {
    }

    public static void encode(C2STradeOpenPacket msg, FriendlyByteBuf buf) {
    }

    public static C2STradeOpenPacket decode(FriendlyByteBuf buf) {
        return new C2STradeOpenPacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.TradeHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2STradeOpenPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
