package com.deltanexus.system.server.handler;

import com.deltanexus.system.network.packet.C2SCancelTaskPacket;
import com.deltanexus.system.network.packet.C2SClaimTaskPacket;
import com.deltanexus.system.network.packet.C2SCompleteMissingItemsPacket;
import com.deltanexus.system.network.packet.C2SRefreshTasksPacket;
import com.deltanexus.system.network.packet.C2SRequestWorkbenchDataPacket;
import com.deltanexus.system.network.packet.C2SStartTaskPacket;
import com.deltanexus.system.server.ManufacturingService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** 31期 P2：TaskHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class TaskHandlers {

    private TaskHandlers() {
    }

    public static void handleCancelTask(C2SCancelTaskPacket msg, ServerPlayer player) {
        ManufacturingService.cancelTask(player, msg.workbenchId, msg.taskId);
    }

    public static void handleClaimTask(C2SClaimTaskPacket msg, ServerPlayer player) {
        ManufacturingService.claimTask(player, msg.workbenchId, msg.taskId);
    }

    public static void handleCompleteMissingItems(C2SCompleteMissingItemsPacket msg, ServerPlayer player) {
        ManufacturingService.completeMissingItems(player, msg.safeBox);
    }

    public static void handleRefreshTasks(C2SRefreshTasksPacket msg, ServerPlayer player) {
        ManufacturingService.refreshTasks(player, msg.workbenchId);
    }

    public static void handleRequestWorkbenchData(C2SRequestWorkbenchDataPacket msg, ServerPlayer player) {
        ManufacturingService.sendWorkbenchData(player);
    }

    public static void handleStartTask(C2SStartTaskPacket msg, ServerPlayer player) {
        ManufacturingService.startTask(player, msg.workbenchId, msg.recipeId);
    }
}
