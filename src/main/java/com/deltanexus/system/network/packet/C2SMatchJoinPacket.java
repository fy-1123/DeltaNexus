package com.deltanexus.system.network.packet;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchEvents;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchPlayerView;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.core.MatchSummary;
import com.deltanexus.system.match.party.Party;
import com.deltanexus.system.match.party.PartyGate;
import com.deltanexus.system.match.party.PartyManager;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.DnGate;
import com.deltanexus.system.server.PermissionManager;
import com.deltanexus.system.value.ItemValueService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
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
            // B11 第 5 条（用户 m11267/m11269）：DFS 联动页签里的「搜打撤战局」总开关。
            // 大厅那一行已经变灰，但服务端必须再拦一次——客户端置灰只是提示，
            // 伪造包 / 陈旧界面都可能把请求发上来。判定放在「世界规则」之后、「找实例」之前：
            // 开关关着的时候连自动开局都不该发生。
            if (!DfsLinkConfig.raidEnabled() && isRaidMatch(msg.matchId)) {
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
            // B11b（用户 m08885 第 2/3 条）：整队加入。队伍成员由队长一人代表，
            // 全成功或全回滚——不允许「队长进去了、队员被挡在外面」。
            Optional<Party> partyOpt = PartyManager.byPlayer(player.getUUID());
            if (partyOpt.isPresent()) {
                joinParty(player, msg.matchId, instance, phase, partyOpt.get(), now,
                        carried, minValue, maxValue);
                return;
            }
            boolean joined = (phase == MatchPhase.IDLE || phase == MatchPhase.QUEUED)
                    ? instance.join(player.getUUID(), now)
                    : ((RaidMatchInstance) instance).midJoin(player.getUUID(), now);
            if (!joined) {
                reject(player, msg.matchId, S2CMatchJoinResultPacket.REASON_PHASE, carried, minValue, maxValue);
                return;
            }

            afterJoinSuccess(player, instance, now, carried, minValue, maxValue);
        });
    }

    /**
     * 整队加入（B11b，用户 m08885 第 2/3 条）。
     *
     * <p>流程：</p>
     * <ol>
     *   <li>{@link PartyGate#check} 过门槛（队长身份 / 队员准备 / 本图人数区间）；</li>
     *   <li>算坑位：整队人数一次占满，塞不下就是 {@code full}；</li>
     *   <li>逐成员 {@code join}/{@code midJoin}，<b>任何一个失败就把已进的全部踢出</b>
     *       ——不允许「队长进去了、队员被挡在外面」；</li>
     *   <li>成功时按 {@code party.autoAssign()} 决定是否写
     *       {@link com.deltanexus.system.match.core.MatchPlayerView#setPreferredTeamId 同阵营偏好}，
     *       再逐成员走与单人完全一样的成功回执（状态包 / 传送 / 列表广播）。</li>
     * </ol>
     *
     * @param leader    队长（发起请求的玩家）
     * @param matchId   战局 id
     * @param instance  目标实例
     * @param phase     目标实例当前阶段（调用方已算好）
     * @param party     队长的队伍
     * @param now       当前时间戳
     * @param carried   队长携带价值（失败回执用）
     * @param minValue  准入下限
     * @param maxValue  准入上限
     */
    private static void joinParty(ServerPlayer leader, String matchId, MatchInstance instance,
                                  MatchPhase phase, Party party, long now,
                                  long carried, long minValue, long maxValue) {
        RaidDefinition.TeamSettings settings = instance instanceof RaidMatchInstance raid
                ? raid.raid().team()
                : null;
        int teamMinSize = settings == null ? 0 : settings.minSize();
        int teamMaxSize = settings == null ? 0 : settings.maxSize();

        String reason = PartyGate.check(party, leader.getUUID(), teamMinSize, teamMaxSize);
        if (!PartyGate.REASON_OK.equals(reason)) {
            rejectParty(leader, matchId, reason, carried, minValue, maxValue);
            return;
        }
        // 全员在线才叫「整队一起进」：离线成员没法被传送，硬塞进去等于给他留个空位。
        MinecraftServer server = leader.getServer();
        List<ServerPlayer> online = new ArrayList<>();
        for (UUID member : party.orderedMembers()) {
            ServerPlayer onlineMember = server == null ? null : server.getPlayerList().getPlayer(member);
            if (onlineMember == null) {
                rejectParty(leader, matchId, PartyGate.REASON_OFFLINE, carried, minValue, maxValue);
                return;
            }
            online.add(onlineMember);
        }
        if (!PartyGate.fits(instance.playerCount(), instance.maxPlayers(), online.size())) {
            reject(leader, matchId, S2CMatchJoinResultPacket.REASON_FULL, carried, minValue, maxValue);
            return;
        }
        // 全部先试一遍再落地？不行——join 会改状态。这里逐人进、失败则逐个回滚。
        List<UUID> joined = new ArrayList<>();
        boolean midJoin = phase != MatchPhase.IDLE && phase != MatchPhase.QUEUED;
        for (ServerPlayer member : online) {
            boolean ok = midJoin
                    ? ((RaidMatchInstance) instance).midJoin(member.getUUID(), now)
                    : instance.join(member.getUUID(), now);
            if (!ok) {
                for (UUID back : joined) {
                    instance.leave(back);
                }
                rejectParty(leader, matchId, PartyGate.REASON_NOT_READY, carried, minValue, maxValue);
                return;
            }
            joined.add(member.getUUID());
        }
        // 同阵营偏好：autoAssign 关掉时留 null，让 TeamAllocator 随机分（玩家显式要求「进局后拆开」）。
        if (party.autoAssign()) {
            for (UUID member : joined) {
                MatchPlayerView view = instance.player(member);
                if (view != null) {
                    view.setPreferredTeamId(party.id());
                }
            }
        }
        party.clearReady();
        DeltaNexus.LOGGER.info("[DN] 小队 {}（{} 人）整队加入战局 {}（autoAssign={}）",
                party.id(), joined.size(), instance.id(), party.autoAssign());
        for (ServerPlayer member : online) {
            afterJoinSuccess(member, instance, now,
                    member == leader ? carried : ItemValueService.carriedValue(member),
                    minValue, maxValue);
        }
        // 队伍的准备状态被清空了，推一次让界面上的「已准备」归零。
        C2SPartyActionPacket.syncParty(server, party);
    }

    /**
     * 入局成功后的统一回执（单人 / 整队共用）。
     *
     * @param player   该玩家
     * @param instance 战局实例
     * @param now      当前时间戳
     * @param carried  该玩家携带价值
     * @param minValue 准入下限
     * @param maxValue 准入上限
     */
    private static void afterJoinSuccess(ServerPlayer player, MatchInstance instance, long now,
                                         long carried, long minValue, long maxValue) {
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
    }

    /**
     * 队伍门槛失败的回执：把 {@link PartyGate} 的原因转成语言键后走统一 {@link #reject}。
     *
     * @param player   队长
     * @param matchId  战局 id
     * @param reason   {@link PartyGate} 的原因
     * @param carried  携带价值
     * @param minValue 准入下限
     * @param maxValue 准入上限
     */
    private static void rejectParty(ServerPlayer player, String matchId, String reason,
                                    long carried, long minValue, long maxValue) {
        String key = PartyGate.langKey(reason);
        reject(player, matchId, key.isEmpty() ? S2CMatchJoinResultPacket.REASON_PHASE : key,
                carried, minValue, maxValue);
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
    /**
     * 这个 id 是不是一个<b>搜打撤</b>战局（B11 第 5 条）。
     *
     * <p>用来判断 DFS 联动页签的「搜打撤战局」总开关要不要管这一条：
     * 爆破（bomb）不属于搜打撤，开关关掉时爆破照常可玩。</p>
     *
     * <p>判定用「搜打撤定义表里有没有它」：两个系统的定义各在自己那张表里，
     * id 命名空间共用但定义表分开。定义查不到时按「不是搜打撤」处理，
     * 交给后面的 {@code REASON_NOT_FOUND} 报错——那种情况本来也进不去。</p>
     */
    private static boolean isRaidMatch(String matchId) {
        return MatchRegistry.definition(matchId) != null;
    }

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
