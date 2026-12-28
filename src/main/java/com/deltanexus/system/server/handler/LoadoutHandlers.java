package com.deltanexus.system.server.handler;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SLoadoutApplyPacket;
import com.deltanexus.system.network.packet.C2SLoadoutBuyPacket;
import com.deltanexus.system.network.packet.C2SLoadoutOpenPacket;
import com.deltanexus.system.network.packet.C2SLoadoutSavePacket;
import com.deltanexus.system.network.packet.S2CLoadoutStatePacket;
import com.deltanexus.system.server.LoadoutService;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.List;
import java.util.function.Supplier;

/** 31期 P2：LoadoutHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class LoadoutHandlers {

    private LoadoutHandlers() {
    }

    public static void handleLoadoutApply(C2SLoadoutApplyPacket msg, ServerPlayer player) {
        if (!com.deltanexus.system.server.PermissionManager.canUseFeatures(player)) {
            return;
        }
        if (!com.deltanexus.system.server.DnGate.check(player, com.deltanexus.system.server.DnGate.Feature.GEAR,
                "msg.dn.perm.denied.gear")) {
            return;
        }
        LoadoutService.Result result = LoadoutService.applyLast(player);
        if (!result.hadSnapshot()) {
            com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.apply.none");
        } else if (result.failed()) {
            com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.apply.all_missing");
        } else if (result.anyMissing()) {
            com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.apply.partial",
                    result.restored(), result.missing().size());
        } else {
            com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.apply.ok",
                    result.restored());
        }
        PacketHandler.sendToPlayer(player, S2CLoadoutStatePacket.of(
                LoadoutService.hasSnapshot(player), result.restored(), result.missing()));
    }

    public static void handleLoadoutBuy(C2SLoadoutBuyPacket msg, ServerPlayer player) {
        if (!com.deltanexus.system.server.PermissionManager.canUseFeatures(player)) {
            return;
        }
        if (!com.deltanexus.system.server.DnGate.check(player, com.deltanexus.system.server.DnGate.Feature.TRADE,
                "msg.dn.perm.denied.trade")) {
            return;
        }
        int moved = LoadoutService.buyAndEquip(player, msg.goodId, msg.qty, msg.targetSlot);
        if (moved <= 0) {
            com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.buy.fail");
        } else {
            com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.buy.ok", moved);
        }
    }

    public static void handleLoadoutOpen(C2SLoadoutOpenPacket msg, ServerPlayer player) {
        if (!PermissionManager.canUseFeatures(player)) {
            return;
        }
        LoadoutService.open(player);
    }

    public static void handleLoadoutSave(C2SLoadoutSavePacket msg, ServerPlayer player) {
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
    }
}
