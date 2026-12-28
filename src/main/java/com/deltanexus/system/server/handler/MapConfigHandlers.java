package com.deltanexus.system.server.handler;

import com.deltanexus.system.match.core.MapConfigService;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SMapConfigActionPacket;
import com.deltanexus.system.network.packet.S2CMapConfigPacket;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** 31期 P2：MapConfigHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class MapConfigHandlers {

    private MapConfigHandlers() {
    }

    public static void handleMapConfigAction(C2SMapConfigActionPacket msg, ServerPlayer player) {
        if (!PermissionManager.canUseFeatures(player) || !player.hasPermissions(2)) {
            PacketHandler.sendToPlayer(player, new S2CMapConfigPacket(
                    false, "msg.dn.mapcfg.no_perm", "",
                    java.util.List.of()));
            return;
        }
        ServerPlayer serverPlayer = player;
        MapConfigService.Result result = MapConfigService.handle(
                serverPlayer, msg.action, msg.mapId, msg.name, msg.dimension, msg.enabled,
                msg.index, msg.pointId, msg.shape, msg.value, msg.value2, msg.value3);
        PacketHandler.sendToPlayer(player, new S2CMapConfigPacket(
                result.ok(), result.messageKey(), result.messageArg(), MapConfigService.map(result.entries())));
    }
}
