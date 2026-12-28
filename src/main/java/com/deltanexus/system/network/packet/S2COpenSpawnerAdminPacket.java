package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ClientPacketRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：打开刷怪器管理页（0.6.28，{@code /dn spawner admin}）。
 */
public class S2COpenSpawnerAdminPacket {

    public S2COpenSpawnerAdminPacket() {
    }

    public static void encode(S2COpenSpawnerAdminPacket msg, FriendlyByteBuf buf) {
    }

    public static S2COpenSpawnerAdminPacket decode(FriendlyByteBuf buf) {
        return new S2COpenSpawnerAdminPacket();
    }

    public static void handle(S2COpenSpawnerAdminPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientPacketRegistry.dispatch(msg));
    }
}
