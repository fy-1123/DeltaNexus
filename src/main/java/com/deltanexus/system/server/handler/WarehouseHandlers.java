package com.deltanexus.system.server.handler;

import com.deltanexus.system.network.packet.C2SOpenSpecialOpsPacket;
import com.deltanexus.system.network.packet.C2SOpenWarehousePacket;
import com.deltanexus.system.network.packet.C2SRequestSafeBoxPacket;
import com.deltanexus.system.network.packet.C2SSafeBoxClickPacket;
import com.deltanexus.system.network.packet.C2SUpgradeSafeBoxPacket;
import com.deltanexus.system.network.packet.C2SUpgradeWarehousePacket;
import com.deltanexus.system.network.packet.C2SWarehouseScrollPacket;
import com.deltanexus.system.server.ManufacturingService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** 31期 P2：WarehouseHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class WarehouseHandlers {

    private WarehouseHandlers() {
    }

    public static void handleOpenSpecialOps(C2SOpenSpecialOpsPacket msg, ServerPlayer player) {
        ManufacturingService.openSpecialOps(player);
    }

    public static void handleOpenWarehouse(C2SOpenWarehousePacket msg, ServerPlayer player) {
        ManufacturingService.openWarehouse(player);
    }

    public static void handleRequestSafeBox(C2SRequestSafeBoxPacket msg, ServerPlayer player) {
        ManufacturingService.syncSafeBox(player);
    }

    public static void handleSafeBoxClick(C2SSafeBoxClickPacket msg, ServerPlayer player) {
        ManufacturingService.safeBoxClick(player, msg.slot, msg.action);
    }

    public static void handleUpgradeSafeBox(C2SUpgradeSafeBoxPacket msg, ServerPlayer player) {
        ManufacturingService.upgradeSafeBox(player);
    }

    public static void handleUpgradeWarehouse(C2SUpgradeWarehousePacket msg, ServerPlayer player) {
        ManufacturingService.upgradeWarehouse(player);
    }

    public static void handleWarehouseScroll(C2SWarehouseScrollPacket msg, ServerPlayer player) {
        ManufacturingService.scrollWarehouse(player, msg.scrollRow);
    }
}
