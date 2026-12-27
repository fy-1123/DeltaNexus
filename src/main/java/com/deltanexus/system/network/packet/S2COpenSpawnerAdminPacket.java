package com.deltanexus.system.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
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
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle());
    }

    /** 客户端处理（专用服务端不加载）。 */
    @OnlyIn(Dist.CLIENT)
    private static final class ClientHandler {

        private ClientHandler() {
        }

        static void handle() {
            com.deltanexus.system.client.config.ClientConfigCommand.openSpawnerAdminPage();
        }
    }
}
