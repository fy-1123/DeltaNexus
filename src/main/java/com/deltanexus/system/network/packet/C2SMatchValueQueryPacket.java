package com.deltanexus.system.network.packet;

import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import com.deltanexus.system.value.ValueCalculator;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：查询准入价值（协议 dn-w3 新增）。
 *
 * <p>打开大厅 / 按 R 刷新 / 选中列表行时由 {@code MatchLobbyScreen} 发起。可选携带战局 id：</p>
 * <ul>
 *   <li>非空：回该战局的准入上下限（来自 {@link RaidMatchInstance#minValue()} /
 *       {@link RaidMatchInstance#maxValue()}），用于“还没加入也能看到目标局区间”；</li>
 *   <li>为空：回玩家<b>当前所在战局</b>的上下限；不在战局中则回 {@link S2CMatchValuePacket#none()}。</li>
 * </ul>
 *
 * <p>服务端用 {@link ValueCalculator#total} 统一口径算总价值，并顺手算好
 * {@code allowed}（{@link ValueCalculator#meetsAccess}）——客户端只展示，判定仍在
 * {@code C2SMatchJoinPacket} 里独立做。该包与列表查询一样受
 * {@link PermissionManager#canUseFeatures} 权限门约束。</p>
 */
public class C2SMatchValueQueryPacket {

    /** 无载荷单例（查“当前战局”）。 */
    public static final C2SMatchValueQueryPacket INSTANCE = new C2SMatchValueQueryPacket();

    /** 战局 id 最大长度（与其它战局协议一致）。 */
    public static final int MAX_ID_LEN = 64;

    /** 目标战局 id；空串 = 玩家当前所在战局 / 无目标。 */
    public final String matchId;

    public C2SMatchValueQueryPacket() {
        this("");
    }

    public C2SMatchValueQueryPacket(String matchId) {
        this.matchId = matchId == null ? "" : matchId;
    }

    /** @return 查“当前战局”的单例（等价于空构造） */
    public static C2SMatchValueQueryPacket instance() {
        return INSTANCE;
    }

    public static void encode(C2SMatchValueQueryPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.matchId, MAX_ID_LEN);
    }

    public static C2SMatchValueQueryPacket decode(FriendlyByteBuf buf) {
        return new C2SMatchValueQueryPacket(buf.readUtf(MAX_ID_LEN));
    }

    public static void handle(C2SMatchValueQueryPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                return;
            }

            MatchInstance instance = null;
            if (msg.matchId != null && !msg.matchId.isEmpty()) {
                instance = MatchManager.byId(msg.matchId).orElse(null);
            }
            if (instance == null) {
                instance = MatchManager.byPlayer(player.getUUID()).orElse(null);
            }
            if (instance == null) {
                PacketHandler.sendToPlayer(player, S2CMatchValuePacket.none());
                return;
            }

            long total = ValueCalculator.total(player);
            long min = 0L;
            long max = Long.MAX_VALUE;
            if (instance instanceof RaidMatchInstance raid) {
                min = Math.max(0L, raid.minValue());
                max = raid.maxValue() <= 0L ? Long.MAX_VALUE : raid.maxValue();
            }
            boolean allowed = ValueCalculator.meetsAccess(total, min, max);
            PacketHandler.sendToPlayer(player,
                    S2CMatchValuePacket.of(instance.id(), total, min, max, allowed));
        });
    }
}
