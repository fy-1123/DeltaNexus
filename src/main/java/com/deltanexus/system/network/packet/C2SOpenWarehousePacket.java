package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端：请求打开仓库（B 键 / /dn open warehouse）。
 */
public class C2SOpenWarehousePacket {

    public C2SOpenWarehousePacket() {
    }

    public static void encode(C2SOpenWarehousePacket msg, FriendlyByteBuf buf) {
    }

    public static C2SOpenWarehousePacket decode(FriendlyByteBuf buf) {
        return new C2SOpenWarehousePacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.WarehouseHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SOpenWarehousePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
