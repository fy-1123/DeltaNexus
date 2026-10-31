package com.deltanexus.system.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：准入价值快照（协议 dn-w3 新增）。
 *
 * <p>服务端用 {@link com.deltanexus.system.value.ValueCalculator#total} 统一口径算一次，
 * 把结果与目标战局的准入上下限一起下发；客户端只做展示（大厅价值行 / 指令回显），
 * <b>不参与任何准入判定</b>——判定永远在服务端 {@code C2SMatchJoinPacket} 里做，避免客户端篡改。</p>
 *
 * <p>字段语义：{@code matchId} 目标战局 id（空串 = 没有可用数据，客户端显示“未计算”）；
 * {@code totalValue} 已携带总值；{@code minValue}/{@code maxValue} 该战局准入区间
 * （{@code maxValue == Long.MAX_VALUE} 表示不限上限）；{@code allowed} 是服务端算好的
 * “预计可入场”提示值。解码侧对异常值做夹取，绝不抛异常。</p>
 */
public class S2CMatchValuePacket {

    /** 战局 id 最大长度（与其它战局协议一致）。 */
    public static final int MAX_ID_LEN = 64;

    /** 目标战局 id；空串 = 无数据（客户端显示“未计算”）。 */
    public final String matchId;
    /** 已携带准入价值（≥0）。 */
    public final long totalValue;
    /** 准入下限（含，≥0）。 */
    public final long minValue;
    /** 准入上限（含）；{@code Long.MAX_VALUE} = 不限。 */
    public final long maxValue;
    /** 服务端预判：是否满足该战局准入（仅展示用，不参与判定）。 */
    public final boolean allowed;

    public S2CMatchValuePacket(String matchId, long totalValue, long minValue, long maxValue, boolean allowed) {
        this.matchId = matchId == null ? "" : matchId;
        this.totalValue = Math.max(0L, totalValue);
        this.minValue = Math.max(0L, minValue);
        this.maxValue = Math.max(0L, maxValue);
        this.allowed = allowed;
    }

    /**
     * 构造一条有效快照。
     *
     * @param matchId    目标战局 id
     * @param total      已携带准入价值
     * @param min        准入下限
     * @param max        准入上限（{@code Long.MAX_VALUE} = 不限）
     * @param allowed    服务端预判是否可入场
     */
    public static S2CMatchValuePacket of(String matchId, long total, long min, long max, boolean allowed) {
        return new S2CMatchValuePacket(matchId, total, min, max, allowed);
    }

    /** 无数据快照：玩家不在任何战局 / 战局查不到时下发，客户端显示“未计算”。 */
    public static S2CMatchValuePacket none() {
        return new S2CMatchValuePacket("", 0L, 0L, 0L, false);
    }

    public static void encode(S2CMatchValuePacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.matchId, MAX_ID_LEN);
        buf.writeVarLong(msg.totalValue);
        buf.writeVarLong(msg.minValue);
        buf.writeVarLong(msg.maxValue);
        buf.writeBoolean(msg.allowed);
    }

    public static S2CMatchValuePacket decode(FriendlyByteBuf buf) {
        String matchId = buf.readUtf(MAX_ID_LEN);
        long total = buf.readVarLong();
        long min = buf.readVarLong();
        long max = buf.readVarLong();
        boolean allowed = buf.readBoolean();
        return new S2CMatchValuePacket(matchId, total, min, max, allowed);
    }

    public static void handle(S2CMatchValuePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理（专用服务器不加载）。 */
    @OnlyIn(Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CMatchValuePacket msg) {
            com.deltanexus.system.client.match.ClientValueState.set(
                    msg.matchId, msg.totalValue, msg.minValue, msg.maxValue, msg.allowed);
        }
    }
}
