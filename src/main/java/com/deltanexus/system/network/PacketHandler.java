package com.deltanexus.system.network;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.network.registration.ConfigPackets;
import com.deltanexus.system.network.registration.LootPackets;
import com.deltanexus.system.network.registration.MatchPackets;
import com.deltanexus.system.network.registration.SpawnerPackets;
import com.deltanexus.system.network.registration.ToolPackets;
import com.deltanexus.system.network.registration.TradePackets;
import com.deltanexus.system.network.registration.WarehousePackets;
import com.deltanexus.system.network.packet.GiveItemPacket;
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
        WarehousePackets.register();
        TradePackets.register();
        MatchPackets.register();
        ToolPackets.register();
        ConfigPackets.register();
        LootPackets.register();
        SpawnerPackets.register();
        DeltaNexus.LOGGER.info("[DN] 网络通道：协议 {}，已注册 {} 个包", PROTOCOL, registeredCount);

    }

    /** 当前协议版本（日志/排障用）。 */
    public static String handshakeVersion() {
        return PROTOCOL;
    }

    /** 注册客户端 -> 服务端包（等价于 {@code register(..., NetworkDirection.PLAY_TO_SERVER)}）。 */
    public static <MSG> void c2s(Class<MSG> clazz,
                                  BiConsumer<MSG, FriendlyByteBuf> encoder,
                                  Function<FriendlyByteBuf, MSG> decoder,
                                  BiConsumer<MSG, Supplier<NetworkEvent.Context>> handler) {
        register(clazz, encoder, decoder, handler, NetworkDirection.PLAY_TO_SERVER);
    }

    /** 注册服务端 -> 客户端包（等价于 {@code register(..., NetworkDirection.PLAY_TO_CLIENT)}）。 */
    public static <MSG> void s2c(Class<MSG> clazz,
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
