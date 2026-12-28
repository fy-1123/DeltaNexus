package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求刷怪器管理快照（0.6.28）。
 */
public class C2SSpawnerAdminRequestPacket {

    public C2SSpawnerAdminRequestPacket() {
    }

    public static void encode(C2SSpawnerAdminRequestPacket msg, FriendlyByteBuf buf) {
    }

    public static C2SSpawnerAdminRequestPacket decode(FriendlyByteBuf buf) {
        return new C2SSpawnerAdminRequestPacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.SpawnerHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SSpawnerAdminRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
