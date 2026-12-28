package com.deltanexus.system.server.handler;

import com.deltanexus.system.network.packet.C2SSpawnerAdminActionPacket;
import com.deltanexus.system.network.packet.C2SSpawnerAdminRequestPacket;
import com.deltanexus.system.server.SpawnerAdminService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** 31期 P2：SpawnerHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class SpawnerHandlers {

    private SpawnerHandlers() {
    }

    public static void handleSpawnerAdminAction(C2SSpawnerAdminActionPacket msg, ServerPlayer player) {
        SpawnerAdminService.handle(player, msg);
    }

    public static void handleSpawnerAdminRequest(C2SSpawnerAdminRequestPacket msg, ServerPlayer player) {
        SpawnerAdminService.sendSnapshot(player);
    }
}
