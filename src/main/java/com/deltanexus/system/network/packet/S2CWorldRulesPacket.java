package com.deltanexus.system.network.packet;

import com.deltanexus.system.client.worldrule.ClientWorldRuleState;
import com.deltanexus.system.match.worldrule.WorldFeature;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * S2C：把「当前维度各世界功能开关」的位图同步给客户端（W1-B 世界规则）。
 *
 * <p>位图 = 单个 {@code long}，第 {@code i} 位对应 {@link WorldFeature} 第 {@code i} 个枚举序号的开关（1=开）。
 * 12 个功能只占低 12 位，剩下位保留，故协议固定 8 字节、无需变长。客户端 UI 用它隐藏/置灰被禁用的入口；
 * 真正拦截仍在服务端。</p>
 *
 * <p>接线由 Lead 完成（{@code PacketHandler.registerPackets()} 内，需与 {@code dn3} 协议版本一起）：</p>
 * <pre>{@code
 * // src/main/java/com/deltanexus/system/network/PacketHandler.java:176-178 附近
 * CHANNEL.registerMessage(id++,
 *         S2CWorldRulesPacket.class,
 *         S2CWorldRulesPacket::encode,
 *         S2CWorldRulesPacket::decode,
 *         S2CWorldRulesPacket::handle,
 *         Optional.of(NetworkDirection.PLAY_TO_CLIENT));
 * // 并在 connect / 玩家登录时调用 WorldRuleService.sendTo(player) 推送一次
 * }</pre>
 */
public class S2CWorldRulesPacket {

    /** 位图：第 i 位 = WorldFeature 第 i 个枚举序号。客户端线程安全（volatile 由持有方保证）。 */
    public final long mask;

    public S2CWorldRulesPacket(long mask) {
        this.mask = mask;
    }

    /** 单个功能对应的位。 */
    public static long bit(WorldFeature feature) {
        return feature == null ? 0L : 1L << feature.ordinal();
    }

    /** 由一组开启的功能拼出位图（顺序无关）。 */
    public static long maskOf(Iterable<WorldFeature> enabledFeatures) {
        long mask = 0L;
        if (enabledFeatures != null) {
            for (WorldFeature feature : enabledFeatures) {
                mask |= bit(feature);
            }
        }
        return mask;
    }

    /** 某功能在本包位图里是否开启。 */
    public boolean isEnabled(WorldFeature feature) {
        return feature != null && (this.mask & bit(feature)) != 0L;
    }

    public static void encode(S2CWorldRulesPacket msg, FriendlyByteBuf buf) {
        buf.writeLong(msg.mask);
    }

    public static S2CWorldRulesPacket decode(FriendlyByteBuf buf) {
        return new S2CWorldRulesPacket(buf.readLong());
    }

    public static void handle(S2CWorldRulesPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 仅客户端；服务端不会加载（{@link DnPacket#runOnClient} 包了 DistExecutor）。 */
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CWorldRulesPacket msg) {
            ClientWorldRuleState.set(msg.mask);
        }
    }
}
