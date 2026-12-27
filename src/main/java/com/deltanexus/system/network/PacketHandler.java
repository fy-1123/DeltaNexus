package com.deltanexus.system.network;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.grid.network.RotationPacket;
import com.deltanexus.system.network.packet.C2SCancelTaskPacket;
import com.deltanexus.system.network.packet.C2SClaimTaskPacket;
import com.deltanexus.system.network.packet.C2SCompleteMissingItemsPacket;
import com.deltanexus.system.network.packet.C2SOpenGearPacket;
import com.deltanexus.system.network.packet.C2SOpenGearWindowPacket;
import com.deltanexus.system.network.packet.C2SOpenSpecialOpsPacket;
import com.deltanexus.system.network.packet.C2SOpenWarehousePacket;
import com.deltanexus.system.network.packet.C2SOverlayClickPacket;
import com.deltanexus.system.network.packet.C2SPickupGridStackPacket;
import com.deltanexus.system.network.packet.C2SRefreshTasksPacket;
import com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket;
import com.deltanexus.system.network.packet.C2SLootConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SCfgArrayPacket;
import com.deltanexus.system.network.packet.C2SCfgEditPacket;
import com.deltanexus.system.network.packet.C2SCfgRequestPacket;
import com.deltanexus.system.network.packet.C2SHubPermissionQueryPacket;
import com.deltanexus.system.network.packet.S2CHubPermissionPacket;
import com.deltanexus.system.network.packet.C2SAdminItemQueryPacket;
import com.deltanexus.system.network.packet.C2SAdminItemActionPacket;
import com.deltanexus.system.network.packet.S2CAdminItemStatePacket;
import com.deltanexus.system.network.packet.C2SBasicSettingsRequestPacket;
import com.deltanexus.system.network.packet.S2CBasicSettingsPacket;
import com.deltanexus.system.network.packet.C2SBasicSettingsSavePacket;
import com.deltanexus.system.network.packet.C2STradeAdminRequestPacket;
import com.deltanexus.system.network.packet.S2CTradeAdminStatePacket;
import com.deltanexus.system.network.packet.C2STradeAdminSettingsPacket;
import com.deltanexus.system.network.packet.C2STradeAdminActionPacket;
import com.deltanexus.system.network.packet.C2SSpawnerAdminRequestPacket;
import com.deltanexus.system.network.packet.C2SSpawnerAdminActionPacket;
import com.deltanexus.system.network.packet.S2CSpawnerAdminPacket;
import com.deltanexus.system.network.packet.S2COpenSpawnerAdminPacket;
import com.deltanexus.system.network.packet.C2SMapConfigActionPacket;
import com.deltanexus.system.network.packet.C2SConfigScenePacket;
import com.deltanexus.system.network.packet.C2SDoorConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SDoorEditPacket;
import com.deltanexus.system.network.packet.S2CCfgSchemaPacket;
import com.deltanexus.system.network.packet.S2CConfigScenePacket;
import com.deltanexus.system.network.packet.S2CDoorConfigPacket;
import com.deltanexus.system.network.packet.C2SDfsWorkbenchConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SSetDfsWorkbenchConfigPacket;
import com.deltanexus.system.network.packet.S2CDfsWorkbenchConfigPacket;
import com.deltanexus.system.network.packet.C2SSetWorldRulePacket;
import com.deltanexus.system.network.packet.C2SGearWindowClickPacket;
import com.deltanexus.system.network.packet.C2SRequestWorkbenchDataPacket;
import com.deltanexus.system.network.packet.C2SRequestSafeBoxPacket;
import com.deltanexus.system.network.packet.C2SSafeBoxClickPacket;
import com.deltanexus.system.network.packet.C2SStartTaskPacket;
import com.deltanexus.system.network.packet.C2SSellModePacket;
import com.deltanexus.system.network.packet.C2STradeBuyPacket;
import com.deltanexus.system.network.packet.C2STradeOpenPacket;
import com.deltanexus.system.network.packet.C2STradeSellPacket;
import com.deltanexus.system.network.packet.C2SUpgradeSafeBoxPacket;
import com.deltanexus.system.network.packet.C2SUpgradeWarehousePacket;
import com.deltanexus.system.network.packet.C2SWarehouseScrollPacket;
import com.deltanexus.system.network.packet.GiveItemPacket;
import com.deltanexus.system.network.packet.OpenScreenPacket;
import com.deltanexus.system.network.packet.SyncGearPacket;
import com.deltanexus.system.network.packet.SyncGearWindowPacket;
import com.deltanexus.system.network.packet.SyncGridSizesPacket;
import com.deltanexus.system.network.packet.SyncManufacturePacket;
import com.deltanexus.system.network.packet.SyncSafeBoxPacket;
import com.deltanexus.system.network.packet.SyncServerUiPacket;
import com.deltanexus.system.network.packet.SyncGridLayoutPacket;
import com.deltanexus.system.network.packet.SyncLoreRulesPacket;
import com.deltanexus.system.network.packet.SyncTradeCatalogPacket;
import com.deltanexus.system.network.packet.SyncWarehousePacket;
import com.deltanexus.system.network.packet.SyncWorkbenchDataPacket;
import com.deltanexus.system.network.packet.S2CWorldRulesPacket;
import com.deltanexus.system.network.packet.C2SMatchJoinPacket;
import com.deltanexus.system.network.packet.C2SMatchLeavePacket;
import com.deltanexus.system.network.packet.C2SLoadoutOpenPacket;
import com.deltanexus.system.network.packet.C2SLoadoutSavePacket;
import com.deltanexus.system.network.packet.C2SLoadoutApplyPacket;
import com.deltanexus.system.network.packet.C2SLoadoutBuyPacket;
import com.deltanexus.system.network.packet.S2CLoadoutStatePacket;
import com.deltanexus.system.network.packet.C2SPartyActionPacket;
import com.deltanexus.system.network.packet.C2SPartyListQueryPacket;
import com.deltanexus.system.network.packet.S2CPartyListPacket;
import com.deltanexus.system.network.packet.S2CPartyStatePacket;
import com.deltanexus.system.network.packet.C2SMatchListQueryPacket;
import com.deltanexus.system.network.packet.C2SMatchReadyPacket;
import com.deltanexus.system.network.packet.S2CMatchListPacket;
import com.deltanexus.system.network.packet.S2CMatchStatePacket;
import com.deltanexus.system.network.packet.S2CMatchJoinResultPacket;
import com.deltanexus.system.network.packet.C2SExtractInteractPacket;
import com.deltanexus.system.network.packet.C2SMatchValueQueryPacket;
import com.deltanexus.system.network.packet.S2CExtractionStatesPacket;
import com.deltanexus.system.network.packet.S2CMapConfigPacket;
import com.deltanexus.system.network.packet.S2CMatchResultPacket;
import com.deltanexus.system.network.packet.S2CMatchValuePacket;
import com.deltanexus.system.network.packet.C2SPuzzleSolvedPacket;
import com.deltanexus.system.network.packet.C2SToolSelectPacket;
import com.deltanexus.system.network.packet.S2CLootTablesPacket;
import com.deltanexus.system.network.packet.S2COpenLootConfigPacket;
import com.deltanexus.system.network.packet.C2SLootTableDetailRequestPacket;
import com.deltanexus.system.network.packet.S2CLootTableDetailPacket;
import com.deltanexus.system.network.packet.C2SSetLootTableLootListPacket;
import com.deltanexus.system.network.packet.C2SLootTableEditPacket;
import com.deltanexus.system.network.packet.S2CPuzzleChallengePacket;
import com.deltanexus.system.network.packet.S2CPuzzleFailPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 网络通道（通道协议版本 "dn1"）。
 *
 * <p>协议规定：所有同步包仅发送 int taskId / int remainingSeconds 等轻量字段，
 * 禁止发送完整 ItemStack 序列化数据（除领取瞬间的 {@link GiveItemPacket} 与配方图标外）。</p>
 */
public final class PacketHandler {

    /** 人类可读的协议代号（2.0.8Alpha：dn1 → 0.2.0Beta：dn2 → 0.3.0Beta：dn3 → 0.6.0Beta：dn4，战局大厅首批包
     *  → W16：dn6，游戏内世界规则开关页）。 */
    public static final String PROTOCOL = "dn6";

    /** 已注册包数量（仅用于启动日志；不参与握手、不做任何指纹）。 */
    private static int registeredCount = 0;

    /**
     * 通道：版本串<b>必须与两侧完全一致，且固定不变</b>。
     *
     * <p>曾经把「包表指纹」放进握手串，实测在单人游戏里服务端广播的版本与客户端比对值不一致，
     * 连接被直接拒绝（{@code Version test ... REJECTED} / {@code mismatched mod list}），
     * 表现为「无法加入世界」。该指纹机制<b>已整体删除</b>：握手只比 {@link #PROTOCOL}。</p>
     */
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(DeltaNexus.MODID, "main"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals);

    private static int nextId = 0;

    private PacketHandler() {
    }

    public static void register() {
        registeredCount = 0;
        // 客户端 -> 服务端
        c2s(C2SOpenWarehousePacket.class,
                C2SOpenWarehousePacket::encode, C2SOpenWarehousePacket::decode, C2SOpenWarehousePacket::handle);
        // 特勤处（2.0.2Alpha）：打开仓库/安全箱升级独立界面
        c2s(C2SOpenSpecialOpsPacket.class,
                C2SOpenSpecialOpsPacket::encode, C2SOpenSpecialOpsPacket::decode, C2SOpenSpecialOpsPacket::handle);
        // 特勤处（0.5.1Beta / P12）：从交易行补全下一级升级的缺失材料
        c2s(C2SCompleteMissingItemsPacket.class,
                C2SCompleteMissingItemsPacket::encode, C2SCompleteMissingItemsPacket::decode,
                C2SCompleteMissingItemsPacket::handle);
        c2s(C2SStartTaskPacket.class,
                C2SStartTaskPacket::encode, C2SStartTaskPacket::decode, C2SStartTaskPacket::handle);
        c2s(C2SClaimTaskPacket.class,
                C2SClaimTaskPacket::encode, C2SClaimTaskPacket::decode, C2SClaimTaskPacket::handle);
        c2s(C2SCancelTaskPacket.class,
                C2SCancelTaskPacket::encode, C2SCancelTaskPacket::decode, C2SCancelTaskPacket::handle);
        c2s(C2SRefreshTasksPacket.class,
                C2SRefreshTasksPacket::encode, C2SRefreshTasksPacket::decode, C2SRefreshTasksPacket::handle);
        c2s(C2SUpgradeWarehousePacket.class,
                C2SUpgradeWarehousePacket::encode, C2SUpgradeWarehousePacket::decode, C2SUpgradeWarehousePacket::handle);
        c2s(C2SWarehouseScrollPacket.class,
                C2SWarehouseScrollPacket::encode, C2SWarehouseScrollPacket::decode, C2SWarehouseScrollPacket::handle);
        c2s(C2SRequestWorkbenchDataPacket.class,
                C2SRequestWorkbenchDataPacket::encode, C2SRequestWorkbenchDataPacket::decode,
                C2SRequestWorkbenchDataPacket::handle);
        c2s(C2SUpgradeSafeBoxPacket.class,
                C2SUpgradeSafeBoxPacket::encode, C2SUpgradeSafeBoxPacket::decode, C2SUpgradeSafeBoxPacket::handle);
        c2s(C2SRequestSafeBoxPacket.class,
                C2SRequestSafeBoxPacket::encode, C2SRequestSafeBoxPacket::decode, C2SRequestSafeBoxPacket::handle);
        c2s(C2SSafeBoxClickPacket.class,
                C2SSafeBoxClickPacket::encode, C2SSafeBoxClickPacket::decode, C2SSafeBoxClickPacket::handle);
        // 格式背包（2.0.0Alpha）：旋转光标物品（R 键）
        c2s(RotationPacket.class, RotationPacket::encode, RotationPacket::decode, RotationPacket::handle);
        // 格式背包（2.0.3Alpha）：点击跨格物品非左上角格 -> 捡起整件到光标
        c2s(C2SPickupGridStackPacket.class,
                C2SPickupGridStackPacket::encode, C2SPickupGridStackPacket::decode, C2SPickupGridStackPacket::handle);
        // 交易行（0.2.0Beta）：打开 / 买入
        c2s(C2STradeOpenPacket.class,
                C2STradeOpenPacket::encode, C2STradeOpenPacket::decode, C2STradeOpenPacket::handle);
        c2s(C2STradeBuyPacket.class,
                C2STradeBuyPacket::encode, C2STradeBuyPacket::decode, C2STradeBuyPacket::handle);
        // 交易行（0.2.0Beta）：仓库界面卖出（多槽位）
        c2s(C2STradeSellPacket.class,
                C2STradeSellPacket::encode, C2STradeSellPacket::decode, C2STradeSellPacket::handle);
        // 仓库出售模式开关（0.3.0Beta：服务端权威化，协议 dn3 新增）
        c2s(C2SSellModePacket.class,
                C2SSellModePacket::encode, C2SSellModePacket::decode, C2SSellModePacket::handle);
        // 装备容器（0.5.0Beta）：请求打开背包/胸挂格子容器
        c2s(C2SOpenGearPacket.class,
                C2SOpenGearPacket::encode, C2SOpenGearPacket::decode, C2SOpenGearPacket::handle);
        // 非菜单槽点击（0.5.0Beta 类塔克夫界面）：内嵌的胸挂/背包网格 + 容器界面下的盔甲/副手
        c2s(C2SOverlayClickPacket.class,
                C2SOverlayClickPacket::encode, C2SOverlayClickPacket::decode, C2SOverlayClickPacket::handle);
        // 装备窗口（0.5.0Beta 嵌套补丁）：打开任意一层装备 / 窗口内网格点击
        c2s(C2SOpenGearWindowPacket.class,
                C2SOpenGearWindowPacket::encode, C2SOpenGearWindowPacket::decode, C2SOpenGearWindowPacket::handle);
        c2s(C2SGearWindowClickPacket.class,
                C2SGearWindowClickPacket::encode, C2SGearWindowClickPacket::decode, C2SGearWindowClickPacket::handle);
        // 战局大厅（0.6.0Beta / 模块一·二：列表查询 / 加入 / 准备 / 离开；协议 dn4 首批包）
        c2s(C2SMatchListQueryPacket.class,
                C2SMatchListQueryPacket::encode, C2SMatchListQueryPacket::decode, C2SMatchListQueryPacket::handle);
        c2s(C2SMatchJoinPacket.class,
                C2SMatchJoinPacket::encode, C2SMatchJoinPacket::decode, C2SMatchJoinPacket::handle);
        c2s(C2SMatchReadyPacket.class,
                C2SMatchReadyPacket::encode, C2SMatchReadyPacket::decode, C2SMatchReadyPacket::handle);
        c2s(C2SMatchLeavePacket.class,
                C2SMatchLeavePacket::encode, C2SMatchLeavePacket::decode, C2SMatchLeavePacket::handle);
        // 0.6.0Beta（B11a，用户 m08885 第 2 条）：小队系统——建队/申请/审批/踢人/转让/解散/开关/准备
        c2s(C2SPartyActionPacket.class,
                C2SPartyActionPacket::encode, C2SPartyActionPacket::decode, C2SPartyActionPacket::handle);
        c2s(C2SPartyListQueryPacket.class,
                C2SPartyListQueryPacket::encode, C2SPartyListQueryPacket::decode,
                C2SPartyListQueryPacket::handle);
        // 0.6.0Beta（B11b，用户 m08885 第 4 条）：行前战备入口——先只接按钮，界面本体在 B11c
        c2s(C2SLoadoutOpenPacket.class,
                C2SLoadoutOpenPacket::encode, C2SLoadoutOpenPacket::decode,
                C2SLoadoutOpenPacket::handle);
        c2s(C2SLoadoutSavePacket.class,
                C2SLoadoutSavePacket::encode, C2SLoadoutSavePacket::decode,
                C2SLoadoutSavePacket::handle);
        c2s(C2SLoadoutApplyPacket.class,
                C2SLoadoutApplyPacket::encode, C2SLoadoutApplyPacket::decode,
                C2SLoadoutApplyPacket::handle);
        c2s(C2SLoadoutBuyPacket.class,
                C2SLoadoutBuyPacket::encode, C2SLoadoutBuyPacket::decode,
                C2SLoadoutBuyPacket::handle);
        // 0.6.0Beta（W21）：容器搜刮改为服务端权威的「开箱逐格揭开」，
        // 旧的 C2SSearchStartPacket / C2SSearchCancelPacket 已删除（客户端不再发包）。
        // 0.6.0Beta（W5-C）：解谜容器（提交答案）
        c2s(C2SPuzzleSolvedPacket.class,
                C2SPuzzleSolvedPacket::encode, C2SPuzzleSolvedPacket::decode, C2SPuzzleSolvedPacket::handle);
        // 0.6.0Beta（W3-C）：准入价值查询
        c2s(C2SMatchValueQueryPacket.class,
                C2SMatchValueQueryPacket::encode, C2SMatchValueQueryPacket::decode,
                C2SMatchValueQueryPacket::handle);
        // 0.6.0Beta（W3-B）：撤离点交互（手动确认撤离）
        c2s(C2SExtractInteractPacket.class,
                C2SExtractInteractPacket::encode, C2SExtractInteractPacket::decode,
                C2SExtractInteractPacket::handle);
        // 服务端 -> 客户端
        s2c(OpenScreenPacket.class, OpenScreenPacket::encode, OpenScreenPacket::decode, OpenScreenPacket::handle);
        s2c(SyncWarehousePacket.class,
                SyncWarehousePacket::encode, SyncWarehousePacket::decode, SyncWarehousePacket::handle);
        s2c(SyncManufacturePacket.class,
                SyncManufacturePacket::encode, SyncManufacturePacket::decode, SyncManufacturePacket::handle);
        s2c(SyncWorkbenchDataPacket.class,
                SyncWorkbenchDataPacket::encode, SyncWorkbenchDataPacket::decode, SyncWorkbenchDataPacket::handle);
        s2c(GiveItemPacket.class, GiveItemPacket::encode, GiveItemPacket::decode, GiveItemPacket::handle);
        s2c(SyncSafeBoxPacket.class,
                SyncSafeBoxPacket::encode, SyncSafeBoxPacket::decode, SyncSafeBoxPacket::handle);
        // 格式背包配置同步（2.0.2Alpha：物品尺寸 + 快捷栏规则，登录与修改后推送）
        s2c(SyncGridSizesPacket.class,
                SyncGridSizesPacket::encode, SyncGridSizesPacket::decode, SyncGridSizesPacket::handle);
        // 服务端 GUI 白名单同步（2.0.9Alpha：登录与热重载时推送，与客户端白名单取并集）
        s2c(SyncServerUiPacket.class,
                SyncServerUiPacket::encode, SyncServerUiPacket::decode, SyncServerUiPacket::handle);
        // 交易行目录（0.2.0Beta：打开前/成交后/补货后下发）
        s2c(SyncTradeCatalogPacket.class,
                SyncTradeCatalogPacket::encode, SyncTradeCatalogPacket::decode, SyncTradeCatalogPacket::handle);
        // 网格布局（0.3.0Beta：服务端唯一的几何真相下发；与 C2SSellModePacket 同属 dn3 变更）
        s2c(SyncGridLayoutPacket.class,
                SyncGridLayoutPacket::encode, SyncGridLayoutPacket::decode, SyncGridLayoutPacket::handle);
        // 装备几何（0.5.0Beta：多格占用的锚点/姿态只有服务端算得出来，开菜单前与几何变化后下发）
        s2c(SyncGearPacket.class,
                SyncGearPacket::encode, SyncGearPacket::decode, SyncGearPacket::handle);
        // 装备窗口内容（0.5.0Beta 嵌套补丁：任意一层装备的几何整份下发）
        s2c(SyncGearWindowPacket.class,
                SyncGearWindowPacket::encode, SyncGearWindowPacket::decode, SyncGearWindowPacket::handle);
        // lore 渲染规则（0.5.1Beta 虚 lore：价格开关 + 全局 lore 规则，登录/变更后下发）
        s2c(SyncLoreRulesPacket.class,
                SyncLoreRulesPacket::encode, SyncLoreRulesPacket::decode, SyncLoreRulesPacket::handle);
        // 世界规则开关（0.6.0Beta / 模块七：12 位布尔位图；登录与 /dn world 变更后下发）
        s2c(S2CWorldRulesPacket.class,
                S2CWorldRulesPacket::encode, S2CWorldRulesPacket::decode, S2CWorldRulesPacket::handle);
        // 战局大厅（0.6.0Beta / 模块一·二）：战局列表快照 / 自身战局状态
        s2c(S2CMatchListPacket.class,
                S2CMatchListPacket::encode, S2CMatchListPacket::decode, S2CMatchListPacket::handle);
        s2c(S2CMatchStatePacket.class,
                S2CMatchStatePacket::encode, S2CMatchStatePacket::decode, S2CMatchStatePacket::handle);
        // 0.6.0Beta（W2-D）：加入结果回执（失败原因 + 携带价值/准入区间明细）
        s2c(S2CMatchJoinResultPacket.class,
                S2CMatchJoinResultPacket::encode, S2CMatchJoinResultPacket::decode, S2CMatchJoinResultPacket::handle);
        // 0.6.0Beta（B11a）：小队状态快照与列表
        s2c(S2CPartyStatePacket.class,
                S2CPartyStatePacket::encode, S2CPartyStatePacket::decode, S2CPartyStatePacket::handle);
        // 0.6.0Beta（B11c）：行前战备状态回执
        s2c(S2CLoadoutStatePacket.class,
                S2CLoadoutStatePacket::encode, S2CLoadoutStatePacket::decode, S2CLoadoutStatePacket::handle);
        s2c(S2CPartyListPacket.class,
                S2CPartyListPacket::encode, S2CPartyListPacket::decode, S2CPartyListPacket::handle);
        // 0.6.0Beta（W3-B）：撤离结果回执 / 撤离点状态列表
        s2c(S2CMatchResultPacket.class,
                S2CMatchResultPacket::encode, S2CMatchResultPacket::decode, S2CMatchResultPacket::handle);        s2c(S2CExtractionStatesPacket.class,
                S2CExtractionStatesPacket::encode, S2CExtractionStatesPacket::decode,
                S2CExtractionStatesPacket::handle);
        // B12-F：地图配置面板（列表 / 新建 / 删除 / 脚下记录 A、B / 启停）
        c2s(C2SMapConfigActionPacket.class,
                C2SMapConfigActionPacket::encode, C2SMapConfigActionPacket::decode,
                C2SMapConfigActionPacket::handle);
        s2c(S2CMapConfigPacket.class,
                S2CMapConfigPacket::encode, S2CMapConfigPacket::decode,
                S2CMapConfigPacket::handle);
        // 0.6.0Beta（W21）：容器搜刮改为服务端权威的「开箱逐格揭开」，
        // 旧的 S2CSearchProgressPacket / S2CLootRevealPacket 已删除（槽位同步走原版 broadcastChanges）。
        // 0.6.0Beta（W5-C）：解谜挑战下发 / 失败回执
        s2c(S2CPuzzleChallengePacket.class,
                S2CPuzzleChallengePacket::encode, S2CPuzzleChallengePacket::decode,
                S2CPuzzleChallengePacket::handle);
        s2c(S2CPuzzleFailPacket.class,
                S2CPuzzleFailPacket::encode, S2CPuzzleFailPacket::decode, S2CPuzzleFailPacket::handle);
        // 0.6.0Beta（W3-C）：准入价值回执
        s2c(S2CMatchValuePacket.class,
                S2CMatchValuePacket::encode, S2CMatchValuePacket::decode, S2CMatchValuePacket::handle);
        // W7 模块四：子弹等级状态（选中等级 + 背包可用等级集合）
        // W10 需求①：压弹进度（总耗时毫秒；0 = 结束）
        // W11：配置辅助物品的右键选择界面（S2C 选项列表 / C2S 回传选择）
        c2s(C2SToolSelectPacket.class,
                C2SToolSelectPacket::encode, C2SToolSelectPacket::decode, C2SToolSelectPacket::handle);
        s2c(S2CToolSelectOptionsPacket.class,
                S2CToolSelectOptionsPacket::encode, S2CToolSelectOptionsPacket::decode,
                S2CToolSelectOptionsPacket::handle);
        // W16：游戏内世界规则开关页（ModularUI 示范界面）改开关回写
        c2s(C2SSetWorldRulePacket.class,
                C2SSetWorldRulePacket::encode, C2SSetWorldRulePacket::decode,
                C2SSetWorldRulePacket::handle);
        // W19：游戏内战利品配置页改表级字段（容器标题 / 冷却秒数 / 全服共享）
        c2s(C2SSetLootTableFieldsPacket.class,
                C2SSetLootTableFieldsPacket::encode, C2SSetLootTableFieldsPacket::decode,
                C2SSetLootTableFieldsPacket::handle);
        // W19：游戏内战利品配置页拉取表清单（客户端没有 tables.json，先请求再开界面）
        c2s(C2SLootConfigRequestPacket.class,
                C2SLootConfigRequestPacket::encode, C2SLootConfigRequestPacket::decode,
                C2SLootConfigRequestPacket::handle);
        s2c(S2CLootTablesPacket.class,
                S2CLootTablesPacket::encode, S2CLootTablesPacket::decode,
                S2CLootTablesPacket::handle);
        // W19：绑定器物品「潜行 + 手持右键」打开战利品配置页（服务端不能直接开客户端界面）
        s2c(S2COpenLootConfigPacket.class,
                S2COpenLootConfigPacket::encode, S2COpenLootConfigPacket::decode,
                S2COpenLootConfigPacket::handle);
        // W19：游戏内条目编辑（拉一张表的完整 loot_list / 整棵写回）
        c2s(C2SLootTableDetailRequestPacket.class,
                C2SLootTableDetailRequestPacket::encode, C2SLootTableDetailRequestPacket::decode,
                C2SLootTableDetailRequestPacket::handle);
        s2c(S2CLootTableDetailPacket.class,
                S2CLootTableDetailPacket::encode, S2CLootTableDetailPacket::decode,
                S2CLootTableDetailPacket::handle);
        c2s(C2SSetLootTableLootListPacket.class,
                C2SSetLootTableLootListPacket::encode, C2SSetLootTableLootListPacket::decode,
                C2SSetLootTableLootListPacket::handle);
        c2s(C2SLootTableEditPacket.class,
                C2SLootTableEditPacket::encode, C2SLootTableEditPacket::decode,
                C2SLootTableEditPacket::handle);
        // B2：游戏内门禁配置页（拉快照 / 编辑门与卡）
        c2s(C2SDoorConfigRequestPacket.class,
                C2SDoorConfigRequestPacket::encode, C2SDoorConfigRequestPacket::decode,
                C2SDoorConfigRequestPacket::handle);
        s2c(S2CDoorConfigPacket.class,
                S2CDoorConfigPacket::encode, S2CDoorConfigPacket::decode,
                S2CDoorConfigPacket::handle);
        c2s(C2SDoorEditPacket.class,
                C2SDoorEditPacket::encode, C2SDoorEditPacket::decode,
                C2SDoorEditPacket::handle);
        // DFS 改枪台兑换规则（0.6.0Beta）：请求快照 / 全量保存 / 回包
        c2s(C2SDfsWorkbenchConfigRequestPacket.class,
                C2SDfsWorkbenchConfigRequestPacket::encode, C2SDfsWorkbenchConfigRequestPacket::decode,
                C2SDfsWorkbenchConfigRequestPacket::handle);
        s2c(S2CDfsWorkbenchConfigPacket.class,
                S2CDfsWorkbenchConfigPacket::encode, S2CDfsWorkbenchConfigPacket::decode,
                S2CDfsWorkbenchConfigPacket::handle);
        c2s(C2SSetDfsWorkbenchConfigPacket.class,
                C2SSetDfsWorkbenchConfigPacket::encode, C2SSetDfsWorkbenchConfigPacket::decode,
                C2SSetDfsWorkbenchConfigPacket::handle);
        // B7：通用配置编辑器（一份 schema 驱动 16 个配置页；请求 / 批量改值 / 数组与字典增删）
        c2s(C2SCfgRequestPacket.class,
                C2SCfgRequestPacket::encode, C2SCfgRequestPacket::decode,
                C2SCfgRequestPacket::handle);
        s2c(S2CCfgSchemaPacket.class,
                S2CCfgSchemaPacket::encode, S2CCfgSchemaPacket::decode,
                S2CCfgSchemaPacket::handle);
        c2s(C2SCfgEditPacket.class,
                C2SCfgEditPacket::encode, C2SCfgEditPacket::decode,
                C2SCfgEditPacket::handle);
        c2s(C2SCfgArrayPacket.class,
                C2SCfgArrayPacket::encode, C2SCfgArrayPacket::decode,
                C2SCfgArrayPacket::handle);
        // B12-E：配置场景（把「配置里的世界空间对象」画到世界上，配的时候就能看见）
        c2s(C2SConfigScenePacket.class,
                C2SConfigScenePacket::encode, C2SConfigScenePacket::decode,
                C2SConfigScenePacket::handle);
        s2c(S2CConfigScenePacket.class,
                S2CConfigScenePacket::encode, S2CConfigScenePacket::decode,
                S2CConfigScenePacket::handle);
        // 0.6.13：统一功能大厅的 OP 权限询问（专用服务器客户端拿不到 OP 等级，只能问服务端）
        c2s(C2SHubPermissionQueryPacket.class,
                C2SHubPermissionQueryPacket::encode, C2SHubPermissionQueryPacket::decode,
                C2SHubPermissionQueryPacket::handle);
        s2c(S2CHubPermissionPacket.class,
                S2CHubPermissionPacket::encode, S2CHubPermissionPacket::decode,
                S2CHubPermissionPacket::handle);
        // 0.6.14：管理员物品属性后台（查询 / 修改动作 / 状态快照）
        c2s(C2SAdminItemQueryPacket.class,
                C2SAdminItemQueryPacket::encode, C2SAdminItemQueryPacket::decode,
                C2SAdminItemQueryPacket::handle);
        c2s(C2SAdminItemActionPacket.class,
                C2SAdminItemActionPacket::encode, C2SAdminItemActionPacket::decode,
                C2SAdminItemActionPacket::handle);
        s2c(S2CAdminItemStatePacket.class,
                S2CAdminItemStatePacket::encode, S2CAdminItemStatePacket::decode,
                S2CAdminItemStatePacket::handle);
        // 0.6.25：设置 → 基本设置（请求快照 / 全量保存 / 回包）
        c2s(C2SBasicSettingsRequestPacket.class,
                C2SBasicSettingsRequestPacket::encode, C2SBasicSettingsRequestPacket::decode,
                C2SBasicSettingsRequestPacket::handle);
        s2c(S2CBasicSettingsPacket.class,
                S2CBasicSettingsPacket::encode, S2CBasicSettingsPacket::decode,
                S2CBasicSettingsPacket::handle);
        c2s(C2SBasicSettingsSavePacket.class,
                C2SBasicSettingsSavePacket::encode, C2SBasicSettingsSavePacket::decode,
                C2SBasicSettingsSavePacket::handle);
        // 0.6.25：设置 → 交易行管理（快照请求 / 全局设置 / 动作 / 状态包）
        c2s(C2STradeAdminRequestPacket.class,
                C2STradeAdminRequestPacket::encode, C2STradeAdminRequestPacket::decode,
                C2STradeAdminRequestPacket::handle);
        s2c(S2CTradeAdminStatePacket.class,
                S2CTradeAdminStatePacket::encode, S2CTradeAdminStatePacket::decode,
                S2CTradeAdminStatePacket::handle);
        c2s(C2STradeAdminSettingsPacket.class,
                C2STradeAdminSettingsPacket::encode, C2STradeAdminSettingsPacket::decode,
                C2STradeAdminSettingsPacket::handle);
        c2s(C2STradeAdminActionPacket.class,
                C2STradeAdminActionPacket::encode, C2STradeAdminActionPacket::decode,
                C2STradeAdminActionPacket::handle);
        c2s(C2SSpawnerAdminRequestPacket.class,
                C2SSpawnerAdminRequestPacket::encode, C2SSpawnerAdminRequestPacket::decode,
                C2SSpawnerAdminRequestPacket::handle);
        c2s(C2SSpawnerAdminActionPacket.class,
                C2SSpawnerAdminActionPacket::encode, C2SSpawnerAdminActionPacket::decode,
                C2SSpawnerAdminActionPacket::handle);
        s2c(S2CSpawnerAdminPacket.class,
                S2CSpawnerAdminPacket::encode, S2CSpawnerAdminPacket::decode,
                S2CSpawnerAdminPacket::handle);
        s2c(S2COpenSpawnerAdminPacket.class,
                S2COpenSpawnerAdminPacket::encode, S2COpenSpawnerAdminPacket::decode,
                S2COpenSpawnerAdminPacket::handle);

        // 包表注册完毕（仅打印数量，便于排障；不做任何指纹/比对）
        DeltaNexus.LOGGER.info("[DN] 网络通道：协议 {}，已注册 {} 个包", PROTOCOL, registeredCount);
    }

    /** 当前协议版本（日志/排障用）。 */
    public static String handshakeVersion() {
        return PROTOCOL;
    }

    /** 注册客户端 -> 服务端包（等价于 {@code register(..., NetworkDirection.PLAY_TO_SERVER)}）。 */
    private static <MSG> void c2s(Class<MSG> clazz,
                                  BiConsumer<MSG, FriendlyByteBuf> encoder,
                                  Function<FriendlyByteBuf, MSG> decoder,
                                  BiConsumer<MSG, Supplier<NetworkEvent.Context>> handler) {
        register(clazz, encoder, decoder, handler, NetworkDirection.PLAY_TO_SERVER);
    }

    /** 注册服务端 -> 客户端包（等价于 {@code register(..., NetworkDirection.PLAY_TO_CLIENT)}）。 */
    private static <MSG> void s2c(Class<MSG> clazz,
                                  BiConsumer<MSG, FriendlyByteBuf> encoder,
                                  Function<FriendlyByteBuf, MSG> decoder,
                                  BiConsumer<MSG, Supplier<NetworkEvent.Context>> handler) {
        register(clazz, encoder, decoder, handler, NetworkDirection.PLAY_TO_CLIENT);
    }

    private static <MSG> void register(Class<MSG> clazz,
                                       BiConsumer<MSG, FriendlyByteBuf> encoder,
                                       Function<FriendlyByteBuf, MSG> decoder,
                                       BiConsumer<MSG, Supplier<NetworkEvent.Context>> handler,
                                       NetworkDirection direction) {
        registeredCount++;
        CHANNEL.registerMessage(nextId++, clazz, encoder, decoder, handler, Optional.of(direction));
    }

    public static void sendToServer(Object message) {
        CHANNEL.sendToServer(message);
    }

    /**
     * 给单个玩家发包。
     *
     * <p><b>连接为空时静默跳过</b>：GameTest 里的 mock 玩家（{@code new ServerPlayer(...)}）
     * 没有 {@code ServerGamePacketListenerImpl}，直接发会 NPE。业务上「玩家已经掉线」与
     * 「测试假玩家」都应当当作「这一包不用发」，不应该让发包失败影响服务端逻辑。</p>
     *
     * @param player  目标玩家（null / 无连接 → 跳过）
     * @param message 包体
     */
    public static void sendToPlayer(ServerPlayer player, Object message) {
        if (player == null || player.connection == null || message == null) {
            return;
        }
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }
}
