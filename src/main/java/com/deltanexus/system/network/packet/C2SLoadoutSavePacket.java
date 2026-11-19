package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.LoadoutService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 行前战备：保存当前起装（B11c）。
 *
 * <p>无载荷。存的是<b>服务端此刻看到的</b>那一套（装备本体 + 口袋 + 快捷栏），
 * 不接受客户端上传的物品清单——那等于让客户端决定「我的上次起装里有什么」。</p>
 */
public class C2SLoadoutSavePacket {

    public C2SLoadoutSavePacket() {
    }

    public static void encode(C2SLoadoutSavePacket msg, FriendlyByteBuf buf) {
        // 无载荷
    }

    public static C2SLoadoutSavePacket decode(FriendlyByteBuf buf) {
        return new C2SLoadoutSavePacket();
    }

    public static void handle(C2SLoadoutSavePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!com.deltanexus.system.server.PermissionManager.canUseFeatures(player)) {
                return;
            }
            if (!com.deltanexus.system.server.DnGate.check(player, com.deltanexus.system.server.DnGate.Feature.GEAR,
                    "msg.dn.perm.denied.gear")) {
                return;
            }
            int saved = LoadoutService.saveCurrent(player);
            if (saved <= 0) {
                com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.save.empty");
            } else {
                com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.save.ok", saved);
            }
            PacketHandler.sendToPlayer(player, new S2CLoadoutStatePacket(
                    LoadoutService.hasSnapshot(player), saved));
        });
    }
}
