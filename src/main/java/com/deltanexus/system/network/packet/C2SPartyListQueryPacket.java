package com.deltanexus.system.network.packet;

import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求队伍列表（0.6.0Beta B11a，用户 m08885 第 2 条）。
 *
 * <p>无载荷。打开队伍界面时发一次；界面里点「刷新」再发一次。
 * 服务端回 {@link S2CPartyListPacket} + 自己的 {@link S2CPartyStatePacket}（如果有队）。</p>
 */
public class C2SPartyListQueryPacket {

    public C2SPartyListQueryPacket() {
    }

    public static void encode(C2SPartyListQueryPacket msg, FriendlyByteBuf buf) {
        // 无载荷
    }

    public static C2SPartyListQueryPacket decode(FriendlyByteBuf buf) {
        return new C2SPartyListQueryPacket();
    }

    public static void handle(C2SPartyListQueryPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                // 权限不足也必须回包（回空列表），否则客户端界面永远停在「加载中」——
                // 这是 W19 配置页踩过的坑，这里提前避开。
                com.deltanexus.system.network.PacketHandler.sendToPlayer(
                        player, new S2CPartyListPacket(java.util.List.of()));
                com.deltanexus.system.network.PacketHandler.sendToPlayer(
                        player, S2CPartyStatePacket.none());
                return;
            }
            com.deltanexus.system.network.PacketHandler.sendToPlayer(
                    player, S2CPartyListPacket.of(player.getServer()));
            C2SPartyActionPacket.syncEmpty(player);
        });
    }
}
