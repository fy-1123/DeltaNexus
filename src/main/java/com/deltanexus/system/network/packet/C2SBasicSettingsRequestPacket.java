package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.BasicSettingsService;
import com.deltanexus.system.server.PermissionManager;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求「基本设置」快照（0.6.25，设置 → 基本设置）。
 *
 * <p>请求者无 OP2 时仍回包（界面只读），由客户端决定能否编辑；与 DFS 配置页同一套口径。</p>
 */
public class C2SBasicSettingsRequestPacket {

    public C2SBasicSettingsRequestPacket() {
    }

    public static void encode(C2SBasicSettingsRequestPacket msg, FriendlyByteBuf buf) {
    }

    public static C2SBasicSettingsRequestPacket decode(FriendlyByteBuf buf) {
        return new C2SBasicSettingsRequestPacket();
    }

    public static void handle(C2SBasicSettingsRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            boolean editable = PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
            PacketHandler.sendToPlayer(player, BasicSettingsService.snapshot(editable));
        });
    }
}
