package com.deltanexus.system.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * S2C：把一次「战局结算结果」推给客户端（0.6.0Beta W3，方案 §10.1）。
 *
 * <p>结算原因用字符串常量而非枚举，避免两侧枚举顺序不一致导致误读；当前有四类：</p>
 * <ul>
 *   <li>{@link #REASON_EXTRACT} —— 撤离成功（{@code lootValue} = 本次带出的战利品价值）；</li>
 *   <li>{@link #REASON_DEATH} —— 死亡结算（W3-C 价值系统使用）；</li>
 *   <li>{@link #REASON_TIMEOUT} —— 战局超时；</li>
 *   <li>{@link #REASON_END} —— 战局正常终局。</li>
 * </ul>
 *
 * <p>{@code detailKey} 是语言键或「语言键|参数」内联格式，由客户端 HUD 渲染；
 * 空串表示无附加细节。</p>
 *
 * <p>接线由 Lead 完成（{@code PacketHandler} 内注册，协议版本 {@code dn4}）。</p>
 */
public final class S2CMatchResultPacket {

    /** 撤离成功。 */
    public static final String REASON_EXTRACT = "extract";
    /** 死亡结算。 */
    public static final String REASON_DEATH = "death";
    /** 战局超时。 */
    public static final String REASON_TIMEOUT = "timeout";
    /** 战局正常终局。 */
    public static final String REASON_END = "end";

    /** 协议上限（防御恶意/异常长度）。 */
    private static final int MAX_REASON_LEN = 32;
    private static final int MAX_DETAIL_KEY_LEN = 128;

    /** 结算原因，见 {@link #REASON_EXTRACT} 等常量。 */
    public final String reason;
    /** 本次结算涉及的战利品价值（≥0）。 */
    public final long lootValue;
    /** 附加说明（语言键或「语言键|参数」），空串表示无。 */
    public final String detailKey;

    public S2CMatchResultPacket(String reason, long lootValue, String detailKey) {
        this.reason = clamp(reason, MAX_REASON_LEN);
        this.lootValue = Math.max(0L, lootValue);
        this.detailKey = clamp(detailKey, MAX_DETAIL_KEY_LEN);
    }

    private static String clamp(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    /** 便捷构造。 */
    public static S2CMatchResultPacket of(String reason, long lootValue, String detailKey) {
        return new S2CMatchResultPacket(reason, lootValue, detailKey);
    }

    public static void encode(S2CMatchResultPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.reason, MAX_REASON_LEN);
        buf.writeLong(msg.lootValue);
        buf.writeUtf(msg.detailKey, MAX_DETAIL_KEY_LEN);
    }

    public static S2CMatchResultPacket decode(FriendlyByteBuf buf) {
        return new S2CMatchResultPacket(
                buf.readUtf(MAX_REASON_LEN),
                buf.readLong(),
                buf.readUtf(MAX_DETAIL_KEY_LEN));
    }

    public static void handle(S2CMatchResultPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 仅客户端；服务端不会加载（{@link DnPacket#runOnClient} 包了 DistExecutor）。 */
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CMatchResultPacket msg) {
            com.deltanexus.system.client.extract.ClientExtractState.setResult(
                    msg.reason, msg.lootValue, msg.detailKey);
        }
    }
}
