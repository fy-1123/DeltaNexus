package com.deltanexus.system.server.handler;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SAdminItemActionPacket;
import com.deltanexus.system.network.packet.C2SAdminItemQueryPacket;
import com.deltanexus.system.server.AdminItemService;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** 31期 P2：AdminItemHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class AdminItemHandlers {

    private AdminItemHandlers() {
    }

    public static void handleAdminItemAction(C2SAdminItemActionPacket msg, ServerPlayer player) {
        if (!AdminItemHandlers.isAdmin(player)) {
            PacketHandler.sendToPlayer(player, AdminItemService.denied(msg.itemId, msg.nbt));
            return;
        }
        PacketHandler.sendToPlayer(player, AdminItemService.handle(player, msg));
    }

    public static void handleAdminItemQuery(C2SAdminItemQueryPacket msg, ServerPlayer player) {
        if (!isAdmin(player)) {
            PacketHandler.sendToPlayer(player, AdminItemService.denied(msg.itemId, msg.nbt));
            return;
        }
        PacketHandler.sendToPlayer(player, AdminItemService.query(msg.itemId, msg.nbt));
    }

/** 管理员口径：功能未被禁用 且 有 OP2。 */

    public static boolean isAdmin(net.minecraft.server.level.ServerPlayer player) {
        return PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
    
    }
}
