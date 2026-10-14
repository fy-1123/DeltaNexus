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

    /** 人类可读的协议代号（2.0.8Alpha：dn1 → 0.2.0Beta：dn2 → 0.3.0Beta：dn3 → 0.5.0Beta 嵌套补丁：dn4）。 */
    public static final String PROTOCOL = "dn3";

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

    public static void sendToPlayer(ServerPlayer player, Object message) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }
}
