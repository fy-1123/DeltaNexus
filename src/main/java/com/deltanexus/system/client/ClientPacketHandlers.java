package com.deltanexus.system.client;

import com.deltanexus.system.client.config.ClientBasicSettingsState;
import com.deltanexus.system.client.config.ClientCfgState;
import com.deltanexus.system.client.config.ClientConfigCommand;
import com.deltanexus.system.client.config.ClientSpawnerAdminState;
import com.deltanexus.system.client.config.ClientTradeAdminState;
import com.deltanexus.system.client.container.ClientPuzzleState;
import com.deltanexus.system.client.dfs.ClientDfsWorkbenchState;
import com.deltanexus.system.client.door.ClientDoorConfigState;
import com.deltanexus.system.client.extract.ClientExtractState;
import com.deltanexus.system.client.gui.DnHubScreen;
import com.deltanexus.system.client.gui.ManufactureScreen;
import com.deltanexus.system.client.gui.MapConfigScreen;
import com.deltanexus.system.client.gui.SafeBoxOverlay;
import com.deltanexus.system.client.gui.SpecialOpsScreen;
import com.deltanexus.system.client.gui.ToolFormScreen;
import com.deltanexus.system.client.gui.ToolSelectScreen;
import com.deltanexus.system.client.gui.TradeScreen;
import com.deltanexus.system.client.gui.WarehouseScreen;
import com.deltanexus.system.client.gui.WorkbenchScreen;
import com.deltanexus.system.client.loadout.ClientLoadoutState;
import com.deltanexus.system.client.loot.ClientLootConfigState;
import com.deltanexus.system.client.map.ClientMapConfigState;
import com.deltanexus.system.client.match.ClientMatchState;
import com.deltanexus.system.client.match.ClientValueState;
import com.deltanexus.system.client.party.ClientPartyState;
import com.deltanexus.system.client.points.ClientPointMarkers;
import com.deltanexus.system.client.scene.ClientConfigScene;
import com.deltanexus.system.client.worldrule.ClientWorldRuleState;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.network.ClientPacketRegistry;
import com.deltanexus.system.network.packet.OpenScreenPacket;
import com.deltanexus.system.network.packet.PointMarkersPacket;
import com.deltanexus.system.network.packet.S2CAdminItemStatePacket;
import com.deltanexus.system.network.packet.S2CBasicSettingsPacket;
import com.deltanexus.system.network.packet.S2CCfgSchemaPacket;
import com.deltanexus.system.network.packet.S2CConfigScenePacket;
import com.deltanexus.system.network.packet.S2CDfsWorkbenchConfigPacket;
import com.deltanexus.system.network.packet.S2CDoorConfigPacket;
import com.deltanexus.system.network.packet.S2CExtractionStatesPacket;
import com.deltanexus.system.network.packet.S2CHubPermissionPacket;
import com.deltanexus.system.network.packet.S2CLoadoutStatePacket;
import com.deltanexus.system.network.packet.S2CLootTableDetailPacket;
import com.deltanexus.system.network.packet.S2CLootTablesPacket;
import com.deltanexus.system.network.packet.S2CMapConfigPacket;
import com.deltanexus.system.network.packet.S2CMatchJoinResultPacket;
import com.deltanexus.system.network.packet.S2CMatchListPacket;
import com.deltanexus.system.network.packet.S2CMatchResultPacket;
import com.deltanexus.system.network.packet.S2CMatchStatePacket;
import com.deltanexus.system.network.packet.S2CMatchValuePacket;
import com.deltanexus.system.network.packet.S2COpenLootConfigPacket;
import com.deltanexus.system.network.packet.S2COpenSpawnerAdminPacket;
import com.deltanexus.system.network.packet.S2CPartyListPacket;
import com.deltanexus.system.network.packet.S2CPartyStatePacket;
import com.deltanexus.system.network.packet.S2CPuzzleChallengePacket;
import com.deltanexus.system.network.packet.S2CPuzzleFailPacket;
import com.deltanexus.system.network.packet.S2CSpawnerAdminPacket;
import com.deltanexus.system.network.packet.S2CToolFormPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket;
import com.deltanexus.system.network.packet.S2CTradeAdminStatePacket;
import com.deltanexus.system.network.packet.S2CWorldRulesPacket;
import com.deltanexus.system.network.packet.SyncGearPacket;
import com.deltanexus.system.network.packet.SyncGearWindowPacket;
import com.deltanexus.system.network.packet.SyncGridLayoutPacket;
import com.deltanexus.system.network.packet.SyncLoreRulesPacket;
import com.deltanexus.system.network.packet.SyncManufacturePacket;
import com.deltanexus.system.network.packet.SyncSafeBoxPacket;
import com.deltanexus.system.network.packet.SyncTradeCatalogPacket;
import com.deltanexus.system.network.packet.SyncWarehousePacket;
import com.deltanexus.system.network.packet.SyncWorkbenchDataPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端 S2C 包处理登记（31 期 P1，依赖分层）。
 *
 * <p>所有 S2C 包只带数据 + 转发（{@code ClientPacketRegistry.dispatch}），不再直接 import
 * {@code client.*} 状态/界面类；具体处理集中在这里，由 {@link ClientSetup#onClientSetup}
 * 在客户端启动时登记进 {@link ClientPacketRegistry}。这些类只在物理客户端被加载
 * （{@code ClientSetup} 本身带 {@code @Mod.EventBusSubscriber(..., value = Dist.CLIENT)}）。</p>
 */
public final class ClientPacketHandlers {

    private ClientPacketHandlers() {
    }

    /** 在客户端启动时登记所有 S2C 处理逻辑。 */
    public static void register() {
        // —— 第一批（原直接 import 客户端状态类的 12 个包）——
        ClientPacketRegistry.register(S2CAdminItemStatePacket.class, AdminItemClientState::accept);
        ClientPacketRegistry.register(S2CBasicSettingsPacket.class, ClientBasicSettingsState::set);
        ClientPacketRegistry.register(S2CMapConfigPacket.class, msg -> {
            ClientMapConfigState.accept(msg);
            if (msg.previewId != null && !msg.previewId.isEmpty()) {
                ClientMapConfigState.previewId(msg.previewId);
            }
        });
        ClientPacketRegistry.register(S2CPuzzleChallengePacket.class,
                msg -> ClientPuzzleState.setChallenge(msg.kind, msg.seed, msg.challengeJson, msg.token));
        ClientPacketRegistry.register(S2CPuzzleFailPacket.class,
                msg -> ClientPuzzleState.setFailure(msg.reasonKey, msg.attemptsLeft));
        ClientPacketRegistry.register(S2CSpawnerAdminPacket.class, ClientSpawnerAdminState::set);
        ClientPacketRegistry.register(S2CTradeAdminStatePacket.class, ClientTradeAdminState::set);
        ClientPacketRegistry.register(S2CWorldRulesPacket.class, msg -> ClientWorldRuleState.set(msg.mask));
        ClientPacketRegistry.register(SyncManufacturePacket.class, ManufactureScreen::receiveSync);
        ClientPacketRegistry.register(SyncSafeBoxPacket.class, SafeBoxOverlay::receive);
        ClientPacketRegistry.register(SyncWarehousePacket.class, msg -> {
            WarehouseScreen.lastSync = msg;
            // 已打开的仓库屏幕实时刷新（升级后等级/解锁/货币立即更新，无需重开）
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen instanceof WarehouseScreen screen) {
                screen.onSync(msg);
            } else if (mc.screen instanceof SpecialOpsScreen screen) {
                // 特勤处：升级界面同样订阅仓库同步包实时刷新
                screen.onSync(msg);
            }
        });
        ClientPacketRegistry.register(SyncWorkbenchDataPacket.class, WorkbenchScreen::receiveData);

        // —— 第二批（原用全限定名直接调客户端类、写在包内 ClientHandler 里的包）——
        ClientPacketRegistry.register(S2CCfgSchemaPacket.class, msg -> ClientCfgState.set(
                msg.pageId, msg.fileId, msg.schema, msg.values, msg.fileIds, msg.errors));
        ClientPacketRegistry.register(S2CConfigScenePacket.class, ClientConfigScene::accept);
        ClientPacketRegistry.register(S2CDfsWorkbenchConfigPacket.class, ClientDfsWorkbenchState::set);
        ClientPacketRegistry.register(S2CDoorConfigPacket.class, msg -> ClientDoorConfigState.set(msg.doors, msg.cards));
        ClientPacketRegistry.register(S2CExtractionStatesPacket.class, msg -> {
            // 服务端 Entry -> 客户端 Entry：两侧 record 组件同名同序，但类型不同，必须显式映射
            List<ClientExtractState.Entry> mapped = new ArrayList<>(msg.entries.size());
            for (S2CExtractionStatesPacket.Entry entry : msg.entries) {
                List<ClientExtractState.Lever> levers = new ArrayList<>(entry.levers().size());
                for (S2CExtractionStatesPacket.Lever lever : entry.levers()) {
                    levers.add(new ClientExtractState.Lever(
                            lever.key(), lever.x(), lever.y(), lever.z()));
                }
                mapped.add(new ClientExtractState.Entry(
                        entry.pointId(),
                        entry.displayNameKey(),
                        entry.phaseOrdinal(),
                        entry.requirementSummary(),
                        entry.secondsRemaining(),
                        entry.centerX(),
                        entry.centerY(),
                        entry.centerZ(),
                        entry.dimension(),
                        entry.shape(),
                        entry.usable(),
                        entry.g0(),
                        entry.g1(),
                        entry.g2(),
                        entry.g3(),
                        entry.g4(),
                        entry.g5(),
                        levers));
            }
            ClientExtractState.setStates(mapped);
        });
        ClientPacketRegistry.register(S2CHubPermissionPacket.class, msg -> DnHubScreen.applyServerAdmin(msg.admin));
        ClientPacketRegistry.register(S2CLoadoutStatePacket.class,
                msg -> ClientLoadoutState.set(msg.hasSnapshot, msg.restored, msg.missing));
        ClientPacketRegistry.register(S2CLootTableDetailPacket.class,
                msg -> ClientLootConfigState.setDetail(msg.tableId, msg.lootJson));
        ClientPacketRegistry.register(S2CLootTablesPacket.class, msg -> ClientLootConfigState.set(msg.rows));
        ClientPacketRegistry.register(S2CMatchJoinResultPacket.class, msg -> {
            ClientMatchState.setJoinResult(
                    msg.matchId, msg.success, msg.reasonKey,
                    msg.carriedValue, msg.minValue, msg.maxValue);

            // 聊天栏回执：从 /dnmatch join 发起时大厅界面可能没开，失败原因不能只留在缓存里。
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) {
                return;
            }
            if (msg.success) {
                mc.player.displayClientMessage(Component.translatable(
                        "msg.dn.match.join.ok", msg.matchId), false);
            } else {
                mc.player.displayClientMessage(Component.translatable(
                        "msg.dn.match.error", ClientMatchState.lastError()), false);
            }
        });
        ClientPacketRegistry.register(S2CMatchListPacket.class,
                msg -> ClientMatchState.setEntries(msg.type, msg.entries));
        ClientPacketRegistry.register(S2CMatchResultPacket.class,
                msg -> ClientExtractState.setResult(msg.reason, msg.lootValue, msg.detailKey));
        ClientPacketRegistry.register(S2CMatchStatePacket.class,
                msg -> ClientMatchState.setSelf(msg.matchId, msg.phaseOrdinal, msg.teamId, msg.secondsLeft));
        ClientPacketRegistry.register(S2CMatchValuePacket.class,
                msg -> ClientValueState.set(msg.matchId, msg.totalValue, msg.minValue, msg.maxValue, msg.allowed));
        ClientPacketRegistry.register(S2COpenLootConfigPacket.class, msg -> ClientConfigCommand.openLootFor(msg.tableId));
        ClientPacketRegistry.register(S2COpenSpawnerAdminPacket.class, msg -> ClientConfigCommand.openSpawnerAdminPage());
        ClientPacketRegistry.register(S2CPartyListPacket.class, msg -> ClientPartyState.setList(msg.entries));
        ClientPacketRegistry.register(S2CPartyStatePacket.class, ClientPartyState::setSelf);
        ClientPacketRegistry.register(S2CToolSelectOptionsPacket.class,
                msg -> Minecraft.getInstance().setScreen(new ToolSelectScreen(msg)));
        ClientPacketRegistry.register(S2CToolFormPacket.class, msg -> {
            Minecraft mc = Minecraft.getInstance();
            if (msg.formId().startsWith("admin_")) {
                Object parent = mc.screen instanceof MapConfigScreen ? mc.screen
                        : (mc.screen instanceof ToolFormScreen cur ? cur.returnScreen() : null);
                mc.setScreen(parent instanceof MapConfigScreen admin
                        ? new ToolFormScreen(msg, admin) : new ToolFormScreen(msg));
            } else {
                mc.setScreen(new ToolFormScreen(msg));
            }
        });
        ClientPacketRegistry.register(SyncGearPacket.class, msg -> {
            GearKind kind = GearKind.values()[msg.kindOrdinal];
            GearClientState.receive(kind, msg.width, msg.height, msg.grid, msg.gear);
            // 已装备几何刷新后校验窗口是否仍然有效（装备卸下 / 下层装备被取走则收起）
            GearWindowState.onGearSync(kind);
        });
        ClientPacketRegistry.register(SyncGearWindowPacket.class, GearWindowState::receive);
        ClientPacketRegistry.register(SyncGridLayoutPacket.class, msg -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.player.containerMenu == null) {
                return;
            }
            if (mc.player.containerMenu.containerId != msg.containerId) {
                return; // 过期/其他菜单的布局
            }
            GridLayoutClient.apply(msg.containerId, msg.revision, msg.entries);
        });
        ClientPacketRegistry.register(SyncLoreRulesPacket.class, LoreClientState::set);
        ClientPacketRegistry.register(SyncTradeCatalogPacket.class, TradeClientState::setCatalog);
        ClientPacketRegistry.register(PointMarkersPacket.class,
                msg -> ClientPointMarkers.accept(msg.dimension(), msg.points()));
        ClientPacketRegistry.register(OpenScreenPacket.class, msg -> {
            if (msg.screenType == OpenScreenPacket.SCREEN_MANUFACTURE) {
                ManufactureScreen.open(msg.workbenchId, msg.workbenchDisplay, msg.isAdmin);
            } else if (msg.screenType == OpenScreenPacket.SCREEN_WORKBENCH) {
                WorkbenchScreen.open();
            } else if (msg.screenType == OpenScreenPacket.SCREEN_SPECIAL) {
                // 2.0.4Alpha：特勤处（/dn open special 指令路径）；仅本地打开（数据同步包已先送达），
                // 不重新请求，避免与 V 键的请求形成循环
                Minecraft.getInstance().setScreen(new SpecialOpsScreen());
            } else if (msg.screenType == OpenScreenPacket.SCREEN_TRADE) {
                // 交易行（0.2.0Beta）：目录已由 SyncTradeCatalogPacket 先行送达
                TradeScreen.open();
            }
        });
        ClientPacketRegistry.register(com.deltanexus.system.network.packet.GiveItemPacket.class, msg -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && msg.message != null && !msg.message.isBlank()) {
                mc.player.displayClientMessage(Component.literal(msg.message), true);
            }
        });
    }
}
