package com.deltanexus.system.network.packet;

import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchPlayerView;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：自己所在战局的状态快照（协议 dn4 新增）。
 *
 * <p>字段刻意保持最小：{@code matchId}（空串 = 不在任何战局）、{@code phaseOrdinal}
 * （{@code MatchPhase.ordinal()}，-1 = 未知）、{@code teamId}（可空）、人数、剩余秒数。
 * <b>不含 ready 字段</b>——W1 客户端（{@code ClientMatchState}）约定准备状态由界面本地乐观记录，
 * 见该类注释；W2 若要服务端权威 ready，应在此包追加字段而非另起包。</p>
 *
 * <p>客户端处理：{@code ClientMatchState.setSelf(matchId, phaseOrdinal, teamId, secondsLeft)}；
 * matchId 为空串时客户端等价于 {@code clearSelf()}。</p>
 */
public class S2CMatchStatePacket {

    /** 战局 id 最大长度。 */
    public static final int MAX_ID_LEN = 64;
    /** 队伍 id 最大长度。 */
    public static final int MAX_TEAM_LEN = 32;
    /** 未知阶段序号（客户端 {@code MatchLobbyScreen.phaseLabel} 会显示"未知"）。 */
    public static final int UNKNOWN_PHASE = -1;

    /** 自己所在战局 id；空串表示不在任何战局。 */
    public final String matchId;
    /** 阶段序号（{@code MatchPhase.ordinal()}，{@link #UNKNOWN_PHASE} = 未知）。 */
    public final int phaseOrdinal;
    /** 队伍 id；null 表示未分队。 */
    public final String teamId;
    /** 当前战局人数。 */
    public final int players;
    /** 剩余秒数。 */
    public final int secondsLeft;

    public S2CMatchStatePacket(String matchId, int phaseOrdinal, String teamId, int players, int secondsLeft) {
        this.matchId = matchId == null ? "" : matchId;
        this.phaseOrdinal = phaseOrdinal;
        this.teamId = teamId;
        this.players = players;
        this.secondsLeft = secondsLeft;
    }

    /** @return "不在任何战局"的空状态（客户端收到后清除自身战局缓存）。 */
    public static S2CMatchStatePacket none() {
        return new S2CMatchStatePacket("", UNKNOWN_PHASE, null, 0, 0);
    }

    /**
     * 由战局实例与玩家构造状态快照（服务端调用）。
     *
     * @param instance   战局实例；null 时返回 {@link #none()}
     * @param playerUuid 接收者 UUID（决定 teamId）
     * @param nowMs      统一时间戳（用于计算剩余秒数）
     * @return 状态快照
     */
    public static S2CMatchStatePacket of(MatchInstance instance, UUID playerUuid, long nowMs) {
        if (instance == null) {
            return none();
        }
        MatchPlayerView view = instance.player(playerUuid);
        String teamId = view == null ? null : view.teamId();
        MatchPhase phase = instance.phase();
        return new S2CMatchStatePacket(
                instance.id(),
                phase == null ? UNKNOWN_PHASE : phase.ordinal(),
                teamId,
                instance.playerCount(),
                instance.secondsLeft(nowMs));
    }

    public static void encode(S2CMatchStatePacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.matchId, MAX_ID_LEN);
        buf.writeVarInt(msg.phaseOrdinal);
        buf.writeBoolean(msg.teamId != null);
        if (msg.teamId != null) {
            buf.writeUtf(msg.teamId, MAX_TEAM_LEN);
        }
        buf.writeVarInt(Math.max(0, msg.players));
        buf.writeVarInt(Math.max(0, msg.secondsLeft));
    }

    public static S2CMatchStatePacket decode(FriendlyByteBuf buf) {
        String matchId = buf.readUtf(MAX_ID_LEN);
        int phaseOrdinal = buf.readVarInt();
        if (phaseOrdinal < 0 || phaseOrdinal >= MatchPhase.values().length) {
            phaseOrdinal = UNKNOWN_PHASE;
        }
        String teamId = buf.readBoolean() ? buf.readUtf(MAX_TEAM_LEN) : null;
        int players = buf.readVarInt();
        int secondsLeft = buf.readVarInt();
        return new S2CMatchStatePacket(matchId, phaseOrdinal, teamId, players, secondsLeft);
    }

    public static void handle(S2CMatchStatePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理（专用服务器不加载）。 */
    @OnlyIn(Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CMatchStatePacket msg) {
            com.deltanexus.system.client.match.ClientMatchState.setSelf(
                    msg.matchId, msg.phaseOrdinal, msg.teamId, msg.secondsLeft);
        }
    }
}
