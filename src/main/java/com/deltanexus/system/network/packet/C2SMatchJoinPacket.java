package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求加入指定战局（协议 dn4）。
 *
 * <p>服务端权威逐项判定，每次失败都会回一个 {@link S2CMatchJoinResultPacket} 说明原因
 * （W1 只在服务端打日志，客户端不知道失败为什么；W2-D 补上反馈链路）。判定顺序：</p>
 *
 * <ol>
 *   <li>{@code PermissionManager.canUseFeatures(player)} 不通过 → {@code msg.dn.match.fail.banned}；</li>
 *   <li>{@code MatchManager.byId(matchId)} 不存在 → <b>先按定义自动开一局</b>（B10c），
 *       开不起来才回 {@code msg.dn.match.fail.not_found}；</li>
 *   <li>阶段不是 IDLE / QUEUED，且不是「RUNNING 中途加入窗口开放」→ {@code msg.dn.match.fail.phase}
 *       （PREPARING 也算「正在开」，此时拒绝；B10c 起 IDLE/QUEUED 一定可进）；</li>
 *   <li>{@code MatchInstance#isFull()} → {@code msg.dn.match.fail.full}；</li>
 *   <li>准入价值不在 {@code [minValue, maxValue]}（区间二者皆为 0 时视为不设门槛）→
 *       {@code msg.dn.match.fail.value}；</li>
 *   <li>{@code MatchInstance#join} 返回 false（重复加入等）→ {@code msg.dn.match.fail.phase}。</li>
 * </ol>
 *
 * <p>准入区间取 {@code MatchInstance#currentSummary(nowMs).minValue()/maxValue()}：W1 恒为 0，
 * W2 由 {@code RaidDefinition} 的 {@code access_value} 覆写 {@code MatchInstance#minValue()/maxValue()}
 * 后自动生效，因此本包不直接依赖 {@code RaidMatchInstance}。成功时先回
 * {@link S2CMatchJoinResultPacket}（带价值明细，供 HUD 显示），再回原来的 {@link S2CMatchStatePacket}。</p>
 *
 * <p>注意：真正把玩家传送进战场 / 扣装备属于开局流程，本包只维护战局内玩家登记与准入判定。</p>
 */
public class C2SMatchJoinPacket {

    /** 战局 id 最大长度（与 {@link S2CMatchStatePacket#MAX_ID_LEN} 一致，避免读端溢出）。 */
    public static final int MAX_ID_LEN = 64;

    /** 战局 id（空串表示无效请求）。 */
    public final String matchId;

    public C2SMatchJoinPacket(String matchId) {
        this.matchId = matchId == null ? "" : matchId;
    }

    public static void encode(C2SMatchJoinPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.matchId, MAX_ID_LEN);
    }

    public static C2SMatchJoinPacket decode(FriendlyByteBuf buf) {
        return new C2SMatchJoinPacket(buf.readUtf(MAX_ID_LEN));
    }

    /**
     * 按定义自动开一局（B10c）。
     *
     * <p>B13-A 删爆破后只剩搜打撤（{@link MatchRegistry#start}）。命中不了说明该 id 根本
     * 没有 enabled 定义，返回 false 让调用方回 {@code not_found}。</p>
     *
     * <p>这里不校验权限：调用点已经过 {@code canUseFeatures} 与 {@code worldAllows(RAID)}。
     * 自动开局失败（并发上限、世界准备失败等）只记一行日志，玩家看到的仍是 not_found——
     * 那是「管理员侧没配好」，不是玩家能解决的，不宜暴露内部原因。</p>
     *
     * @param matchId 战局 id
     * @param player  请求加入的玩家（仅用于日志）
     * @param nowMs   当前时间戳
     * @return 是否成功开出实例
     */

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.MatchHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SMatchJoinPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
