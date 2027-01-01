package com.deltanexus.system.server.handler;

import com.deltanexus.system.network.ServerPacketRegistry;

import com.deltanexus.system.network.packet.C2SAdminItemActionPacket;
import com.deltanexus.system.network.packet.C2SAdminItemQueryPacket;
import com.deltanexus.system.network.packet.C2SBasicSettingsRequestPacket;
import com.deltanexus.system.network.packet.C2SBasicSettingsSavePacket;
import com.deltanexus.system.network.packet.C2SCancelTaskPacket;
import com.deltanexus.system.network.packet.C2SCfgArrayPacket;
import com.deltanexus.system.network.packet.C2SCfgEditPacket;
import com.deltanexus.system.network.packet.C2SCfgRequestPacket;
import com.deltanexus.system.network.packet.C2SClaimTaskPacket;
import com.deltanexus.system.network.packet.C2SCompleteMissingItemsPacket;
import com.deltanexus.system.network.packet.C2SConfigScenePacket;
import com.deltanexus.system.network.packet.C2SDfsWorkbenchConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SDoorConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SDoorEditPacket;
import com.deltanexus.system.network.packet.C2SExtractInteractPacket;
import com.deltanexus.system.network.packet.C2SGearWindowClickPacket;
import com.deltanexus.system.network.packet.C2SHubPermissionQueryPacket;
import com.deltanexus.system.network.packet.C2SLoadoutApplyPacket;
import com.deltanexus.system.network.packet.C2SLoadoutBuyPacket;
import com.deltanexus.system.network.packet.C2SLoadoutOpenPacket;
import com.deltanexus.system.network.packet.C2SLoadoutSavePacket;
import com.deltanexus.system.network.packet.C2SLootConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SLootTableDetailRequestPacket;
import com.deltanexus.system.network.packet.C2SLootTableEditPacket;
import com.deltanexus.system.network.packet.C2SMapConfigActionPacket;
import com.deltanexus.system.network.packet.C2SMatchJoinPacket;
import com.deltanexus.system.network.packet.C2SMatchLeavePacket;
import com.deltanexus.system.network.packet.C2SMatchListQueryPacket;
import com.deltanexus.system.network.packet.C2SMatchReadyPacket;
import com.deltanexus.system.network.packet.C2SMatchValueQueryPacket;
import com.deltanexus.system.network.packet.C2SOpenGearPacket;
import com.deltanexus.system.network.packet.C2SOpenGearWindowPacket;
import com.deltanexus.system.network.packet.C2SOpenSpecialOpsPacket;
import com.deltanexus.system.network.packet.C2SOpenWarehousePacket;
import com.deltanexus.system.network.packet.C2SOverlayClickPacket;
import com.deltanexus.system.network.packet.C2SPartyActionPacket;
import com.deltanexus.system.network.packet.C2SPartyListQueryPacket;
import com.deltanexus.system.network.packet.C2SPickupGridStackPacket;
import com.deltanexus.system.network.packet.C2SPuzzleSolvedPacket;
import com.deltanexus.system.network.packet.C2SRefreshTasksPacket;
import com.deltanexus.system.network.packet.C2SRequestSafeBoxPacket;
import com.deltanexus.system.network.packet.C2SRequestWorkbenchDataPacket;
import com.deltanexus.system.network.packet.C2SSafeBoxClickPacket;
import com.deltanexus.system.network.packet.C2SSellModePacket;
import com.deltanexus.system.network.packet.C2SSetDfsWorkbenchConfigPacket;
import com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket;
import com.deltanexus.system.network.packet.C2SSetLootTableLootListPacket;
import com.deltanexus.system.network.packet.C2SSetWorldRulePacket;
import com.deltanexus.system.network.packet.C2SSpawnerAdminActionPacket;
import com.deltanexus.system.network.packet.C2SSpawnerAdminRequestPacket;
import com.deltanexus.system.network.packet.C2SStartTaskPacket;
import com.deltanexus.system.network.packet.C2SToolFormActionPacket;
import com.deltanexus.system.network.packet.C2SToolSelectPacket;
import com.deltanexus.system.network.packet.C2STradeAdminActionPacket;
import com.deltanexus.system.network.packet.C2STradeAdminRequestPacket;
import com.deltanexus.system.network.packet.C2STradeAdminSettingsPacket;
import com.deltanexus.system.network.packet.C2STradeBuyPacket;
import com.deltanexus.system.network.packet.C2STradeOpenPacket;
import com.deltanexus.system.network.packet.C2STradeSellPacket;
import com.deltanexus.system.network.packet.C2SUpgradeSafeBoxPacket;
import com.deltanexus.system.network.packet.C2SUpgradeWarehousePacket;
import com.deltanexus.system.network.packet.C2SWarehouseScrollPacket;

/**
 * 31期 P2：把全部 C2S 包登记到 {@link ServerPacketRegistry}。
 *
 * <p>由 {@code DeltaNexus} 在 {@code PacketHandler.register()} 之后调用一次。</p>
 */
public final class ServerHandlers {

    private ServerHandlers() {
    }

    public static void register() {
        ServerPacketRegistry.register(C2SAdminItemQueryPacket.class, AdminItemHandlers::handleAdminItemQuery);
        ServerPacketRegistry.register(C2SAdminItemActionPacket.class, AdminItemHandlers::handleAdminItemAction);
        ServerPacketRegistry.register(C2SBasicSettingsRequestPacket.class, BasicSettingsHandlers::handleBasicSettingsRequest);
        ServerPacketRegistry.register(C2SBasicSettingsSavePacket.class, BasicSettingsHandlers::handleBasicSettingsSave);
        ServerPacketRegistry.register(C2SCfgRequestPacket.class, CfgHandlers::handleCfgRequest);
        ServerPacketRegistry.register(C2SCfgEditPacket.class, CfgHandlers::handleCfgEdit);
        ServerPacketRegistry.register(C2SCfgArrayPacket.class, CfgHandlers::handleCfgArray);
        ServerPacketRegistry.register(C2SConfigScenePacket.class, CfgHandlers::handleConfigScene);
        ServerPacketRegistry.register(C2SDfsWorkbenchConfigRequestPacket.class, DfsWorkbenchHandlers::handleDfsWorkbenchConfigRequest);
        ServerPacketRegistry.register(C2SSetDfsWorkbenchConfigPacket.class, DfsWorkbenchHandlers::handleSetDfsWorkbenchConfig);
        ServerPacketRegistry.register(C2SDoorConfigRequestPacket.class, DoorHandlers::handleDoorConfigRequest);
        ServerPacketRegistry.register(C2SDoorEditPacket.class, DoorHandlers::handleDoorEdit);
        ServerPacketRegistry.register(C2SExtractInteractPacket.class, ExtractHandlers::handleExtractInteract);
        ServerPacketRegistry.register(C2SOpenGearPacket.class, GearHandlers::handleOpenGear);
        ServerPacketRegistry.register(C2SOpenGearWindowPacket.class, GearHandlers::handleOpenGearWindow);
        ServerPacketRegistry.register(C2SGearWindowClickPacket.class, GearHandlers::handleGearWindowClick);
        ServerPacketRegistry.register(C2SOverlayClickPacket.class, GearHandlers::handleOverlayClick);
        ServerPacketRegistry.register(C2SPickupGridStackPacket.class, GridHandlers::handlePickupGridStack);
        ServerPacketRegistry.register(C2SHubPermissionQueryPacket.class, HubHandlers::handleHubPermissionQuery);
        ServerPacketRegistry.register(C2SLoadoutOpenPacket.class, LoadoutHandlers::handleLoadoutOpen);
        ServerPacketRegistry.register(C2SLoadoutSavePacket.class, LoadoutHandlers::handleLoadoutSave);
        ServerPacketRegistry.register(C2SLoadoutApplyPacket.class, LoadoutHandlers::handleLoadoutApply);
        ServerPacketRegistry.register(C2SLoadoutBuyPacket.class, LoadoutHandlers::handleLoadoutBuy);
        ServerPacketRegistry.register(C2SLootConfigRequestPacket.class, LootHandlers::handleLootConfigRequest);
        ServerPacketRegistry.register(C2SLootTableDetailRequestPacket.class, LootHandlers::handleLootTableDetailRequest);
        ServerPacketRegistry.register(C2SLootTableEditPacket.class, LootHandlers::handleLootTableEdit);
        ServerPacketRegistry.register(C2SSetLootTableFieldsPacket.class, LootHandlers::handleSetLootTableFields);
        ServerPacketRegistry.register(C2SSetLootTableLootListPacket.class, LootHandlers::handleSetLootTableLootList);
        ServerPacketRegistry.register(C2SMapConfigActionPacket.class, MapConfigHandlers::handleMapConfigAction);
        ServerPacketRegistry.register(C2SMatchListQueryPacket.class, MatchHandlers::handleMatchListQuery);
        ServerPacketRegistry.register(C2SMatchJoinPacket.class, MatchHandlers::handleMatchJoin);
        ServerPacketRegistry.register(C2SMatchReadyPacket.class, MatchHandlers::handleMatchReady);
        ServerPacketRegistry.register(C2SMatchLeavePacket.class, MatchHandlers::handleMatchLeave);
        ServerPacketRegistry.register(C2SMatchValueQueryPacket.class, MatchHandlers::handleMatchValueQuery);
        ServerPacketRegistry.register(C2SPartyActionPacket.class, PartyHandlers::handlePartyAction);
        ServerPacketRegistry.register(C2SPartyListQueryPacket.class, PartyHandlers::handlePartyListQuery);
        ServerPacketRegistry.register(C2SPuzzleSolvedPacket.class, PuzzleHandlers::handlePuzzleSolved);
        ServerPacketRegistry.register(C2SSpawnerAdminRequestPacket.class, SpawnerHandlers::handleSpawnerAdminRequest);
        ServerPacketRegistry.register(C2SSpawnerAdminActionPacket.class, SpawnerHandlers::handleSpawnerAdminAction);
        ServerPacketRegistry.register(C2SCancelTaskPacket.class, TaskHandlers::handleCancelTask);
        ServerPacketRegistry.register(C2SClaimTaskPacket.class, TaskHandlers::handleClaimTask);
        ServerPacketRegistry.register(C2SCompleteMissingItemsPacket.class, TaskHandlers::handleCompleteMissingItems);
        ServerPacketRegistry.register(C2SRefreshTasksPacket.class, TaskHandlers::handleRefreshTasks);
        ServerPacketRegistry.register(C2SRequestWorkbenchDataPacket.class, TaskHandlers::handleRequestWorkbenchData);
        ServerPacketRegistry.register(C2SStartTaskPacket.class, TaskHandlers::handleStartTask);
        ServerPacketRegistry.register(C2SToolSelectPacket.class, ToolHandlers::handleToolSelect);
        ServerPacketRegistry.register(C2SToolFormActionPacket.class, ToolHandlers::handleToolFormAction);
        ServerPacketRegistry.register(C2STradeOpenPacket.class, TradeHandlers::handleTradeOpen);
        ServerPacketRegistry.register(C2STradeBuyPacket.class, TradeHandlers::handleTradeBuy);
        ServerPacketRegistry.register(C2STradeSellPacket.class, TradeHandlers::handleTradeSell);
        ServerPacketRegistry.register(C2SSellModePacket.class, TradeHandlers::handleSellMode);
        ServerPacketRegistry.register(C2STradeAdminRequestPacket.class, TradeHandlers::handleTradeAdminRequest);
        ServerPacketRegistry.register(C2STradeAdminSettingsPacket.class, TradeHandlers::handleTradeAdminSettings);
        ServerPacketRegistry.register(C2STradeAdminActionPacket.class, TradeHandlers::handleTradeAdminAction);
        ServerPacketRegistry.register(C2SOpenWarehousePacket.class, WarehouseHandlers::handleOpenWarehouse);
        ServerPacketRegistry.register(C2SOpenSpecialOpsPacket.class, WarehouseHandlers::handleOpenSpecialOps);
        ServerPacketRegistry.register(C2SUpgradeWarehousePacket.class, WarehouseHandlers::handleUpgradeWarehouse);
        ServerPacketRegistry.register(C2SWarehouseScrollPacket.class, WarehouseHandlers::handleWarehouseScroll);
        ServerPacketRegistry.register(C2SRequestSafeBoxPacket.class, WarehouseHandlers::handleRequestSafeBox);
        ServerPacketRegistry.register(C2SSafeBoxClickPacket.class, WarehouseHandlers::handleSafeBoxClick);
        ServerPacketRegistry.register(C2SUpgradeSafeBoxPacket.class, WarehouseHandlers::handleUpgradeSafeBox);
        ServerPacketRegistry.register(C2SSetWorldRulePacket.class, WorldRuleHandlers::handleSetWorldRule);
    }
}
