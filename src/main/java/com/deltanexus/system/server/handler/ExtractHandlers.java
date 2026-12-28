package com.deltanexus.system.server.handler;

import com.deltanexus.system.extract.ExtractService;
import com.deltanexus.system.network.packet.C2SExtractInteractPacket;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** 31期 P2：ExtractHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class ExtractHandlers {

    private ExtractHandlers() {
    }

    public static void handleExtractInteract(C2SExtractInteractPacket msg, ServerPlayer player) {
        if (!PermissionManager.canUseFeatures(player)) {
            return;
        }
        ExtractService.interact(player, msg.pointId);
    }
}
