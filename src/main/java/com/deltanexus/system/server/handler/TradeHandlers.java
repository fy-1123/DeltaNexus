package com.deltanexus.system.server.handler;

import com.deltanexus.system.menu.WarehouseMenu;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SSellModePacket;
import com.deltanexus.system.network.packet.C2STradeAdminActionPacket;
import com.deltanexus.system.network.packet.C2STradeAdminRequestPacket;
import com.deltanexus.system.network.packet.C2STradeAdminSettingsPacket;
import com.deltanexus.system.network.packet.C2STradeBuyPacket;
import com.deltanexus.system.network.packet.C2STradeOpenPacket;
import com.deltanexus.system.network.packet.C2STradeSellPacket;
import com.deltanexus.system.server.PermissionManager;
import com.deltanexus.system.server.ServerFeedback;
import com.deltanexus.system.server.TradeAdminService;
import com.deltanexus.system.server.TradeService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraftforge.network.NetworkEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** 31期 P2：TradeHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class TradeHandlers {

    private TradeHandlers() {
    }

    public static void handleSellMode(C2SSellModePacket msg, ServerPlayer player) {
        // 权限门（canUseFeatures / canOpenTrade）留在 lambda 体内，不进公共骨架
        if (!PermissionManager.canUseFeatures(player)) {
            return;
        }
        if (!PermissionManager.canOpenTrade(player)) {
            TradeService.msg(player, "msg.dn.perm.denied.trade");
            return;
        }
        AbstractContainerMenu menu = player.containerMenu;
        if (!(menu instanceof WarehouseMenu warehouse)) {
            return;
        }
        warehouse.setSellMode(msg.active);
        com.deltanexus.system.DeltaNexus.LOGGER.info("[DN] 服务端出售模式：{}（{}）",
                msg.active ? "开启" : "关闭", player.getGameProfile().getName());
        if (msg.active) {
            // 进入出售模式：光标上残留的占位物先修复（否则会被冻结在手上）
            com.deltanexus.system.grid.core.GridService.repairCarriedSlave(player);
        }
        // 状态变化后同 Tick 收敛并同步（布局/选中状态与客户端一致）
        com.deltanexus.system.grid.core.GridService.markDirty(player);
        menu.broadcastChanges();
    }

    public static void handleTradeAdminAction(C2STradeAdminActionPacket msg, ServerPlayer player) {
        boolean editable = TradeAdminService.canEdit(player);
        if (!editable) {
            ServerFeedback.hotbar(player, "msg.dn.trade_admin.no_permission");
        } else if (!TradeAdminService.applyAction(player, msg)) {
            ServerFeedback.hotbar(player, "msg.dn.trade_admin.fail");
        }
        PacketHandler.sendToPlayer(player, TradeAdminService.snapshot(editable));
    }

    public static void handleTradeAdminRequest(C2STradeAdminRequestPacket msg, ServerPlayer player) {
        boolean editable = TradeAdminService.canEdit(player);
        PacketHandler.sendToPlayer(player, TradeAdminService.snapshot(editable));
    }

    public static void handleTradeAdminSettings(C2STradeAdminSettingsPacket msg, ServerPlayer player) {
        boolean editable = TradeAdminService.canEdit(player);
        if (editable) {
            TradeAdminService.applySettings(player, msg);
        } else {
            ServerFeedback.hotbar(player, "msg.dn.trade_admin.no_permission");
        }
        PacketHandler.sendToPlayer(player, TradeAdminService.snapshot(editable));
    }

    public static void handleTradeBuy(C2STradeBuyPacket msg, ServerPlayer player) {
        TradeService.buy(player, msg.goodId, msg.qty);
    }

    public static void handleTradeOpen(C2STradeOpenPacket msg, ServerPlayer player) {
        TradeService.open(player);
    }

    public static void handleTradeSell(C2STradeSellPacket msg, ServerPlayer player) {
        TradeService.sell(player, msg.entries);
    }
}
