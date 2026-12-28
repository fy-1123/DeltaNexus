package com.deltanexus.system.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：加入战局的结果（协议 dn4 新增，W2-D）。
 *
 * <p>W1 的 {@code C2SMatchJoinPacket.handle} 失败时只打服务端日志、不给客户端任何反馈，
 * 客户端只能靠「等不到 {@link S2CMatchStatePacket}」猜失败。本包补齐这条反馈链路：</p>
 *
 * <ul>
 *   <li>{@code success=true}：加入成功，其后紧跟原来的 {@link S2CMatchStatePacket}；</li>
 *   <li>{@code success=false}：{@code reasonKey} 是失败原因的语言键（{@code msg.dn.match.fail.*}），
 *       {@code carriedValue / minValue / maxValue} 供大厅显示「准入价值 12,400 / 0 ~ 20,000」明细。</li>
 * </ul>
 *
 * <p>字段与 {@link S2CMatchStatePacket} 一样刻意保持最小；{@code minValue / maxValue} 取的是
 * {@code MatchInstance.currentSummary(now)} 里的准入区间（W2 由 {@code RaidDefinition} 的
 * {@code access_value} 覆写 {@code MatchInstance#minValue()/maxValue()} 提供）。</p>
 */
public class S2CMatchJoinResultPacket {

    /** 战局 id 最大长度（与 {@link S2CMatchStatePacket#MAX_ID_LEN} 一致）。 */
    public static final int MAX_ID_LEN = 64;
    /** 失败原因键最大长度（{@code msg.dn.match.fail.*} 远短于此）。 */
    public static final int MAX_REASON_LEN = 64;

    /** 权限不足 / 被禁止使用战局功能。 */
    public static final String REASON_BANNED = "msg.dn.match.fail.banned";
    /** 战局 id 不存在。 */
    public static final String REASON_NOT_FOUND = "msg.dn.match.fail.not_found";
    /** 阶段不允许加入（非 IDLE / QUEUED，或重复加入）。 */
    public static final String REASON_PHASE = "msg.dn.match.fail.phase";
    /** 满员。 */
    public static final String REASON_FULL = "msg.dn.match.fail.full";
    /** 准入价值不在 [min, max] 区间。 */
    public static final String REASON_VALUE = "msg.dn.match.fail.value";
    /** 该维度的世界规则把「搜打撤」关了（B6，§5 第 21 条）。 */
    public static final String REASON_WORLD = "msg.dn.match.fail.world";
    /** 30 期：玩家已在某个战局里，不能同时加入第二个。 */
    public static final String REASON_ALREADY_IN_MATCH = "msg.dn.match.fail.already_in_match";
    /** 不是队长却想代表全队入局（B11b）。 */
    public static final String REASON_PARTY_NOT_LEADER = "msg.dn.match.fail.party_not_leader";
    /** 队里还有人没点准备（B11b）。 */
    public static final String REASON_PARTY_NOT_READY = "msg.dn.match.fail.party_not_ready";
    /** 队伍人数少于本图 {@code team.min_size}（B11b）。 */
    public static final String REASON_PARTY_TOO_SMALL = "msg.dn.match.fail.party_too_small";
    /** 队伍人数多于本图 {@code team.max_size}（B11b）。 */
    public static final String REASON_PARTY_TOO_LARGE = "msg.dn.match.fail.party_too_large";
    /** 有队员不在线（B11b）。 */
    public static final String REASON_PARTY_OFFLINE = "msg.dn.match.fail.party_offline";
    /** 成功时的空原因键。 */
    public static final String REASON_NONE = "";

    /** 目标战局 id；空串表示请求本身没有带 id。 */
    public final String matchId;
    /** 是否加入成功。 */
    public final boolean success;
    /** 失败原因语言键；成功时为空串。 */
    public final String reasonKey;
    /** 玩家当前携带价值（{@code ItemValueService.carriedValue}）。 */
    public final long carriedValue;
    /** 目标战局准入下限。 */
    public final long minValue;
    /** 目标战局准入上限（{@code Long.MAX_VALUE} = 不限）。 */
    public final long maxValue;

    public S2CMatchJoinResultPacket(String matchId, boolean success, String reasonKey,
                                    long carriedValue, long minValue, long maxValue) {
        this.matchId = matchId == null ? "" : matchId;
        this.success = success;
        this.reasonKey = reasonKey == null ? REASON_NONE : reasonKey;
        this.carriedValue = Math.max(0L, carriedValue);
        this.minValue = Math.max(0L, minValue);
        this.maxValue = Math.max(0L, maxValue);
    }

    /** 构造一个成功结果（随后服务端会再发 {@link S2CMatchStatePacket}）。 */
    public static S2CMatchJoinResultPacket success(String matchId, long carriedValue,
                                                   long minValue, long maxValue) {
        return new S2CMatchJoinResultPacket(matchId, true, REASON_NONE, carriedValue, minValue, maxValue);
    }

    /** 构造一个失败结果（{@code reasonKey} 用本类的 {@code REASON_*} 常量）。 */
    public static S2CMatchJoinResultPacket failure(String matchId, String reasonKey,
                                                   long carriedValue, long minValue, long maxValue) {
        return new S2CMatchJoinResultPacket(matchId, false, reasonKey, carriedValue, minValue, maxValue);
    }

    public static void encode(S2CMatchJoinResultPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.matchId, MAX_ID_LEN);
        buf.writeBoolean(msg.success);
        buf.writeUtf(msg.reasonKey, MAX_REASON_LEN);
        buf.writeLong(msg.carriedValue);
        buf.writeLong(msg.minValue);
        buf.writeLong(msg.maxValue);
    }

    public static S2CMatchJoinResultPacket decode(FriendlyByteBuf buf) {
        String matchId = buf.readUtf(MAX_ID_LEN);
        boolean success = buf.readBoolean();
        String reasonKey = buf.readUtf(MAX_REASON_LEN);
        long carriedValue = buf.readLong();
        long minValue = buf.readLong();
        long maxValue = buf.readLong();
        return new S2CMatchJoinResultPacket(matchId, success, reasonKey, carriedValue, minValue, maxValue);
    }

    public static void handle(S2CMatchJoinResultPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理（专用服务器不加载）。 */
    @OnlyIn(Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CMatchJoinResultPacket msg) {
            com.deltanexus.system.client.match.ClientMatchState.setJoinResult(
                    msg.matchId, msg.success, msg.reasonKey,
                    msg.carriedValue, msg.minValue, msg.maxValue);

            // 聊天栏回执：从 /dnmatch join 发起时大厅界面可能没开，失败原因不能只留在缓存里。
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.player == null) {
                return;
            }
            if (msg.success) {
                mc.player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        "msg.dn.match.join.ok", msg.matchId), false);
            } else {
                mc.player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        "msg.dn.match.error",
                        com.deltanexus.system.client.match.ClientMatchState.lastError()), false);
            }
        }
    }
}
