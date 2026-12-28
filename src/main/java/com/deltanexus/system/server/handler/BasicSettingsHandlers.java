package com.deltanexus.system.server.handler;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SBasicSettingsRequestPacket;
import com.deltanexus.system.network.packet.C2SBasicSettingsSavePacket;
import com.deltanexus.system.server.BasicSettingsService;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** 31期 P2：BasicSettingsHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class BasicSettingsHandlers {

    private BasicSettingsHandlers() {
    }

    public static void handleBasicSettingsRequest(C2SBasicSettingsRequestPacket msg, ServerPlayer player) {
        boolean editable = PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
        PacketHandler.sendToPlayer(player, BasicSettingsService.snapshot(editable));
    }

    public static void handleBasicSettingsSave(C2SBasicSettingsSavePacket msg, ServerPlayer player) {
        boolean editable = BasicSettingsService.canEdit(player);
        if (editable) {
            BasicSettingsService.apply(player, msg);
        } else {
            com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.basic.no_permission");
        }
        com.deltanexus.system.network.PacketHandler.sendToPlayer(player, BasicSettingsService.snapshot(editable));
    }
}
