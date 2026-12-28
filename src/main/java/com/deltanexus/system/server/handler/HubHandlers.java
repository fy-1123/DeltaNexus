package com.deltanexus.system.server.handler;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SHubPermissionQueryPacket;
import com.deltanexus.system.network.packet.S2CHubPermissionPacket;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** 31期 P2：HubHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class HubHandlers {

    private HubHandlers() {
    }

    public static void handleHubPermissionQuery(C2SHubPermissionQueryPacket msg, ServerPlayer player) {
        PacketHandler.sendToPlayer(player,
                                new S2CHubPermissionPacket(PermissionManager.canUseFeatures(player)
                                        && player.hasPermissions(2)));
    }
}
