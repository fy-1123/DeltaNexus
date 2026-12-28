package com.deltanexus.system.server.handler;

import com.deltanexus.system.grid.InventoryGridHandler;
import com.deltanexus.system.network.packet.C2SPickupGridStackPacket;
import com.deltanexus.system.network.packet.C2SSellModePacket;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** 31期 P2：GridHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class GridHandlers {

    private GridHandlers() {
    }

    public static void handlePickupGridStack(C2SPickupGridStackPacket msg, ServerPlayer player) {
        // 权限门（只有本包与 C2SSellModePacket 有）留在 lambda 体内，不进公共骨架
        if (!com.deltanexus.system.server.PermissionManager.canUseFeatures(player)) {
            return;
        }
        AbstractContainerMenu menu = player.containerMenu;
        if (menu == null || msg.slotIndex < 0 || msg.slotIndex >= menu.slots.size()) {
            return;
        }
        if (com.deltanexus.system.grid.adapter.InputGate.serverSellMode(player)) {
            return;
        }
        Slot slot = menu.slots.get(msg.slotIndex);
        if (!com.deltanexus.system.grid.GridRegistry.isGridContainer(
                player, InventoryGridHandler.gridContainerOf(slot))) {
            return;
        }
        if (!menu.getCarried().isEmpty()) {
            // 光标非空：直接覆盖会吞掉玩家手上的物品，拒绝处理
            return;
        }
        Slot masterSlot = InventoryGridHandler.resolveMasterSlot(menu, slot);
        if (masterSlot == null || masterSlot == slot) {
            return;
        }
        ItemStack master = masterSlot.getItem();
        if (master.isEmpty() || InventoryGridHandler.isSlave(master)) {
            return;
        }
        // 整体捡起主物品到光标，主格清空（占位物由网格求解自愈）
        menu.setCarried(master.copy());
        masterSlot.set(ItemStack.EMPTY);
        com.deltanexus.system.grid.core.GridService.markDirty(player);
    }
}
