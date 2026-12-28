package com.deltanexus.system.network.registration;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SCancelTaskPacket;
import com.deltanexus.system.network.packet.C2SClaimTaskPacket;
import com.deltanexus.system.network.packet.C2SCompleteMissingItemsPacket;
import com.deltanexus.system.network.packet.C2SGearWindowClickPacket;
import com.deltanexus.system.network.packet.C2SOpenGearPacket;
import com.deltanexus.system.network.packet.C2SOpenGearWindowPacket;
import com.deltanexus.system.network.packet.C2SOpenSpecialOpsPacket;
import com.deltanexus.system.network.packet.C2SOpenWarehousePacket;
import com.deltanexus.system.network.packet.C2SOverlayClickPacket;
import com.deltanexus.system.network.packet.C2SPickupGridStackPacket;
import com.deltanexus.system.network.packet.C2SRefreshTasksPacket;
import com.deltanexus.system.network.packet.C2SRequestSafeBoxPacket;
import com.deltanexus.system.network.packet.C2SRequestWorkbenchDataPacket;
import com.deltanexus.system.network.packet.C2SSafeBoxClickPacket;
import com.deltanexus.system.network.packet.C2SSellModePacket;
import com.deltanexus.system.network.packet.C2SStartTaskPacket;
import com.deltanexus.system.network.packet.C2SUpgradeSafeBoxPacket;
import com.deltanexus.system.network.packet.C2SUpgradeWarehousePacket;
import com.deltanexus.system.network.packet.C2SWarehouseScrollPacket;
import com.deltanexus.system.grid.network.RotationPacket;
import com.deltanexus.system.network.packet.SyncGearPacket;
import com.deltanexus.system.network.packet.SyncGearWindowPacket;
import com.deltanexus.system.network.packet.SyncGridLayoutPacket;
import com.deltanexus.system.network.packet.SyncGridSizesPacket;
import com.deltanexus.system.network.packet.SyncLoreRulesPacket;
import com.deltanexus.system.network.packet.SyncManufacturePacket;
import com.deltanexus.system.network.packet.SyncSafeBoxPacket;
import com.deltanexus.system.network.packet.SyncServerUiPacket;
import com.deltanexus.system.network.packet.SyncWarehousePacket;
import com.deltanexus.system.network.packet.SyncWorkbenchDataPacket;

/** 31期 P2：Warehouse 域的包表注册（由 {@link PacketHandler#register()} 调用）。 */
public final class WarehousePackets {

    private WarehousePackets() {
    }

    public static void register() {
        // 客户端 -> 服务端
        PacketHandler.c2s(C2SOpenWarehousePacket.class,
        C2SOpenWarehousePacket::encode, C2SOpenWarehousePacket::decode, C2SOpenWarehousePacket::handle);

        // 特勤处（2.0.2Alpha）：打开仓库/安全箱升级独立界面
        PacketHandler.c2s(C2SOpenSpecialOpsPacket.class,
        C2SOpenSpecialOpsPacket::encode, C2SOpenSpecialOpsPacket::decode, C2SOpenSpecialOpsPacket::handle);

        // 特勤处（0.5.1Beta / P12）：从交易行补全下一级升级的缺失材料
        PacketHandler.c2s(C2SCompleteMissingItemsPacket.class,
        C2SCompleteMissingItemsPacket::encode, C2SCompleteMissingItemsPacket::decode,
        C2SCompleteMissingItemsPacket::handle);
        PacketHandler.c2s(C2SStartTaskPacket.class,
        C2SStartTaskPacket::encode, C2SStartTaskPacket::decode, C2SStartTaskPacket::handle);
        PacketHandler.c2s(C2SClaimTaskPacket.class,
        C2SClaimTaskPacket::encode, C2SClaimTaskPacket::decode, C2SClaimTaskPacket::handle);
        PacketHandler.c2s(C2SCancelTaskPacket.class,
        C2SCancelTaskPacket::encode, C2SCancelTaskPacket::decode, C2SCancelTaskPacket::handle);
        PacketHandler.c2s(C2SRefreshTasksPacket.class,
        C2SRefreshTasksPacket::encode, C2SRefreshTasksPacket::decode, C2SRefreshTasksPacket::handle);
        PacketHandler.c2s(C2SUpgradeWarehousePacket.class,
        C2SUpgradeWarehousePacket::encode, C2SUpgradeWarehousePacket::decode, C2SUpgradeWarehousePacket::handle);
        PacketHandler.c2s(C2SWarehouseScrollPacket.class,
        C2SWarehouseScrollPacket::encode, C2SWarehouseScrollPacket::decode, C2SWarehouseScrollPacket::handle);
        PacketHandler.c2s(C2SRequestWorkbenchDataPacket.class,
        C2SRequestWorkbenchDataPacket::encode, C2SRequestWorkbenchDataPacket::decode,
        C2SRequestWorkbenchDataPacket::handle);
        PacketHandler.c2s(C2SUpgradeSafeBoxPacket.class,
        C2SUpgradeSafeBoxPacket::encode, C2SUpgradeSafeBoxPacket::decode, C2SUpgradeSafeBoxPacket::handle);
        PacketHandler.c2s(C2SRequestSafeBoxPacket.class,
        C2SRequestSafeBoxPacket::encode, C2SRequestSafeBoxPacket::decode, C2SRequestSafeBoxPacket::handle);
        PacketHandler.c2s(C2SSafeBoxClickPacket.class,
        C2SSafeBoxClickPacket::encode, C2SSafeBoxClickPacket::decode, C2SSafeBoxClickPacket::handle);

        // 格式背包（2.0.0Alpha）：旋转光标物品（R 键）
        PacketHandler.c2s(RotationPacket.class, RotationPacket::encode, RotationPacket::decode, RotationPacket::handle);

        // 格式背包（2.0.3Alpha）：点击跨格物品非左上角格 -> 捡起整件到光标
        PacketHandler.c2s(C2SPickupGridStackPacket.class,
        C2SPickupGridStackPacket::encode, C2SPickupGridStackPacket::decode, C2SPickupGridStackPacket::handle);

        // 仓库出售模式开关（0.3.0Beta：服务端权威化，协议 dn3 新增）
        PacketHandler.c2s(C2SSellModePacket.class,
        C2SSellModePacket::encode, C2SSellModePacket::decode, C2SSellModePacket::handle);

        // 装备容器（0.5.0Beta）：请求打开背包/胸挂格子容器
        PacketHandler.c2s(C2SOpenGearPacket.class,
        C2SOpenGearPacket::encode, C2SOpenGearPacket::decode, C2SOpenGearPacket::handle);

        // 非菜单槽点击（0.5.0Beta 类塔克夫界面）：内嵌的胸挂/背包网格 + 容器界面下的盔甲/副手
        PacketHandler.c2s(C2SOverlayClickPacket.class,
        C2SOverlayClickPacket::encode, C2SOverlayClickPacket::decode, C2SOverlayClickPacket::handle);

        // 装备窗口（0.5.0Beta 嵌套补丁）：打开任意一层装备 / 窗口内网格点击
        PacketHandler.c2s(C2SOpenGearWindowPacket.class,
        C2SOpenGearWindowPacket::encode, C2SOpenGearWindowPacket::decode, C2SOpenGearWindowPacket::handle);
        PacketHandler.c2s(C2SGearWindowClickPacket.class,
        C2SGearWindowClickPacket::encode, C2SGearWindowClickPacket::decode, C2SGearWindowClickPacket::handle);
        PacketHandler.s2c(SyncWarehousePacket.class,
        SyncWarehousePacket::encode, SyncWarehousePacket::decode, SyncWarehousePacket::handle);
        PacketHandler.s2c(SyncManufacturePacket.class,
        SyncManufacturePacket::encode, SyncManufacturePacket::decode, SyncManufacturePacket::handle);
        PacketHandler.s2c(SyncWorkbenchDataPacket.class,
        SyncWorkbenchDataPacket::encode, SyncWorkbenchDataPacket::decode, SyncWorkbenchDataPacket::handle);
        PacketHandler.s2c(SyncSafeBoxPacket.class,
        SyncSafeBoxPacket::encode, SyncSafeBoxPacket::decode, SyncSafeBoxPacket::handle);

        // 格式背包配置同步（2.0.2Alpha：物品尺寸 + 快捷栏规则，登录与修改后推送）
        PacketHandler.s2c(SyncGridSizesPacket.class,
        SyncGridSizesPacket::encode, SyncGridSizesPacket::decode, SyncGridSizesPacket::handle);

        // 服务端 GUI 白名单同步（2.0.9Alpha：登录与热重载时推送，与客户端白名单取并集）
        PacketHandler.s2c(SyncServerUiPacket.class,
        SyncServerUiPacket::encode, SyncServerUiPacket::decode, SyncServerUiPacket::handle);

        // 网格布局（0.3.0Beta：服务端唯一的几何真相下发；与 C2SSellModePacket 同属 dn3 变更）
        PacketHandler.s2c(SyncGridLayoutPacket.class,
        SyncGridLayoutPacket::encode, SyncGridLayoutPacket::decode, SyncGridLayoutPacket::handle);

        // 装备几何（0.5.0Beta：多格占用的锚点/姿态只有服务端算得出来，开菜单前与几何变化后下发）
        PacketHandler.s2c(SyncGearPacket.class,
        SyncGearPacket::encode, SyncGearPacket::decode, SyncGearPacket::handle);

        // 装备窗口内容（0.5.0Beta 嵌套补丁：任意一层装备的几何整份下发）
        PacketHandler.s2c(SyncGearWindowPacket.class,
        SyncGearWindowPacket::encode, SyncGearWindowPacket::decode, SyncGearWindowPacket::handle);

        // lore 渲染规则（0.5.1Beta 虚 lore：价格开关 + 全局 lore 规则，登录/变更后下发）
        PacketHandler.s2c(SyncLoreRulesPacket.class,
        SyncLoreRulesPacket::encode, SyncLoreRulesPacket::decode, SyncLoreRulesPacket::handle);

    }
}
