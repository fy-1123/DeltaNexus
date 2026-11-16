package com.deltanexus.system.network.packet;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchEvents;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchSummary;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.DnGate;
import com.deltanexus.system.server.PermissionManager;
import com.deltanexus.system.value.ItemValueService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.Optional;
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
    private static final int MAX_ID_LEN = 64;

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

    public static void handle(C2SMatchJoinPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            long now = System.currentTimeMillis();
            // 先算携带价值：所有失败回执都带上它，界面/HUD 才能在失败时也说清「你现在多少」。
            long carried = ItemValueService.carriedValue(player);

            if (!PermissionManager.canUseFeatures(player)) {
                reject(player, msg.matchId, S2CMatchJoinResultPacket.REASON_BANNED, carried, 0L, 0L);
                return;
            }
            // B6（§5 第 21 条）：世界规则 RAID 关掉的维度不许入局。
            // 放在权限之后：没权限的人看到的仍应是「被禁」，而不是「这个维度关了」。
            if (!DnGate.worldAllows(WorldFeature.RAID, player)) {
                reject(player, msg.matchId, S2CMatchJoinResultPacket.REASON_WORLD, carried, 0L, 0L);
                return;
            }
            Optional<MatchInstance> target = MatchManager.byId(msg.matchId);
            if (target.isEmpty()) {
                // B10c（用户 m06735「无法进入」+ m06802 拍板「点加入就自动开一局」）：
                // 大厅列的是「全部 enabled 定义」，绝大多数还没有实例（管理员没 /dn raid start 过）。
                // 旧行为直接回「战局不存在」，玩家在大厅里看得到却永远进不去。
                // 现在：没有实例就按定义自动开一局，再重查一次；开不起来才回 not_found。
                if (autoStart(msg.matchId, player, now)) {
                    target = MatchManager.byId(msg.matchId);
                }
            }
            if (target.isEmpty()) {
                reject(player, msg.matchId, S2CMatchJoinResultPacket.REASON_NOT_FOUND, carried, 0L, 0L);
                return;
            }
            MatchInstance instance = target.get();
            MatchSummary snapshot = instance.currentSummary(now);
            long minValue = snapshot.minValue();
            long maxValue = snapshot.maxValue();

            MatchPhase phase = instance.phase();
            // W7 修复：摸金战局 RUNNING 阶段若 mid_join 窗口仍开放，允许中途加入
            // （RaidMatchInstance#midJoinOpen / #midJoin 早已提供，但此前准入链从未接线，
            //   导致「大厅列着 RUNNING 战局却怎么点都加不进去」）。
            boolean midJoinOpen = instance instanceof RaidMatchInstance raid && raid.midJoinOpen(now);
            if (phase != MatchPhase.IDLE && phase != MatchPhase.QUEUED && !midJoinOpen) {
                reject(player, msg.matchId, S2CMatchJoinResultPacket.REASON_PHASE, carried, minValue, maxValue);
                return;
            }
            if (instance.isFull()) {
                reject(player, msg.matchId, S2CMatchJoinResultPacket.REASON_FULL, carried, minValue, maxValue);
                return;
            }
            // W1 实例 min=max=0（不设门槛）；W2 摸金由 access_value 给出真实区间。
            boolean gated = minValue > 0L || maxValue > 0L;
            if (gated && !ItemValueService.meetsAccess(carried, minValue, maxValue)) {
                reject(player, msg.matchId, S2CMatchJoinResultPacket.REASON_VALUE, carried, minValue, maxValue);
                return;
            }
            boolean joined = (phase == MatchPhase.IDLE || phase == MatchPhase.QUEUED)
                    ? instance.join(player.getUUID(), now)
                    : ((RaidMatchInstance) instance).midJoin(player.getUUID(), now);
            if (!joined) {
                reject(player, msg.matchId, S2CMatchJoinResultPacket.REASON_PHASE, carried, minValue, maxValue);
                return;
            }

            PacketHandler.sendToPlayer(player,
                    S2CMatchJoinResultPacket.success(instance.id(), carried, minValue, maxValue));
            PacketHandler.sendToPlayer(player, S2CMatchStatePacket.of(instance, player.getUUID(), now));
            // 0.6.0Beta（W2-E）：入局成功后的世界侧动作——按阶段决定是否传送 + 执行 hooks.on_join
            MatchEvents.afterJoin(player, instance);
            // B10d（用户 m06261「人数还是 0/16」）：人数变了要主动推给所有看大厅的人，
            // 否则界面上的 0/16 会一直停在打开那一刻的快照。
            S2CMatchListPacket.broadcast(player.getServer(), instance.type());
            DeltaNexus.LOGGER.info("[DN] 玩家 {} 加入战局 {}（当前 {} 人，携带价值 {}，准入 {}~{}）",
                    player.getGameProfile().getName(), instance.id(), instance.playerCount(),
                    carried, minValue, maxValue);
        });
    }

    /**
     * 按定义自动开一局（B10c）。
     *
     * <p>顺序：先试搜打撤（{@link MatchRegistry#start}），再试爆破（{@link BombCatalog#start}）。
     * 两个系统的 id 命名空间共用，正常情况下只有一个能命中；都命中不了说明该 id 根本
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
    private static boolean autoStart(String matchId, ServerPlayer player, long nowMs) {
        // 只自动开「enabled 的定义」：enabled=false 是管理员明确关掉的，玩家不该能靠点加入绕过去。
        // （MatchRegistry.start 本身不拦 enabled —— 管理指令 /dn raid start 保留「手动强开」的能力。）
        com.deltanexus.system.match.raid.RaidDefinition raid =
                com.deltanexus.system.match.core.MatchRegistry.definition(matchId);
        com.deltanexus.system.match.bomb.BombDefinition bomb =
                com.deltanexus.system.match.bomb.BombCatalog.definition(matchId);
        boolean raidEnabled = raid != null && raid.enabled();
        boolean bombEnabled = bomb != null && bomb.enabled();
        if (!raidEnabled && !bombEnabled) {
            DeltaNexus.LOGGER.info("[DN] 玩家 {} 请求加入 {}：没有 enabled 定义，不自动开局",
                    player.getGameProfile().getName(), matchId);
            return false;
        }
        boolean started = raidEnabled
                ? com.deltanexus.system.match.core.MatchRegistry.start(matchId, nowMs)
                : com.deltanexus.system.match.bomb.BombCatalog.start(matchId, nowMs);
        if (started) {
            DeltaNexus.LOGGER.info("[DN] 玩家 {} 加入时自动开局 {}",
                    player.getGameProfile().getName(), matchId);
        } else {
            DeltaNexus.LOGGER.info("[DN] 玩家 {} 请求加入 {}：自动开局失败（并发上限或世界准备失败）",
                    player.getGameProfile().getName(), matchId);
        }
        return started;
    }

    /** 统一回失败包并记一行日志（失败原因以语言键形式下发，客户端自己翻译）。 */
    private static void reject(ServerPlayer player, String matchId, String reasonKey,
                               long carried, long minValue, long maxValue) {
        PacketHandler.sendToPlayer(player,
                S2CMatchJoinResultPacket.failure(matchId, reasonKey, carried, minValue, maxValue));
        DeltaNexus.LOGGER.info("[DN] 战局加入失败：{} {}（{}，携带价值 {}，准入 {}~{}）",
                matchId, reasonKey, player.getGameProfile().getName(), carried, minValue, maxValue);
    }
}
