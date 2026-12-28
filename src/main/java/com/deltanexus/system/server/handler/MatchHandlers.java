package com.deltanexus.system.server.handler;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import com.deltanexus.system.match.core.MatchEvents;
import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchPlayerView;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.core.MatchSummary;
import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.match.party.Party;
import com.deltanexus.system.match.party.PartyGate;
import com.deltanexus.system.match.party.PartyManager;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SMatchJoinPacket;
import com.deltanexus.system.network.packet.C2SMatchLeavePacket;
import com.deltanexus.system.network.packet.C2SMatchListQueryPacket;
import com.deltanexus.system.network.packet.C2SMatchReadyPacket;
import com.deltanexus.system.network.packet.C2SMatchValueQueryPacket;
import com.deltanexus.system.network.packet.S2CMatchJoinResultPacket;
import com.deltanexus.system.network.packet.S2CMatchListPacket;
import com.deltanexus.system.network.packet.S2CMatchStatePacket;
import com.deltanexus.system.network.packet.S2CMatchValuePacket;
import com.deltanexus.system.server.DnGate;
import com.deltanexus.system.server.PermissionManager;
import com.deltanexus.system.value.ItemValueService;
import com.deltanexus.system.value.ValueCalculator;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** 31期 P2：MatchHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class MatchHandlers {

    private MatchHandlers() {
    }

    public static void handleMatchJoin(C2SMatchJoinPacket msg, ServerPlayer player) {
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
        // 30 期：一个玩家同时只能在一个战局里——否则旧局的登记不会清，撤离/结算/HUD 会串局。
        if (MatchManager.byPlayer(player.getUUID()).isPresent()) {
            reject(player, msg.matchId, S2CMatchJoinResultPacket.REASON_ALREADY_IN_MATCH, carried, 0L, 0L);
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

    public static void joinParty(ServerPlayer leader, String matchId, MatchInstance instance, MatchPhase phase, Party party, long now, long carried, long minValue, long maxValue) {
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
        PartyHandlers.syncParty(server, party);
    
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

    public static void afterJoinSuccess(ServerPlayer player, MatchInstance instance, long now, long carried, long minValue, long maxValue) {
        // 0.6.9：入局即视为「自己已准备」。否则单人/队长加入后按钮变成「取消匹配」，
        // 再也没有把自己设为 ready 的入口，QUEUED 永远等不到 allReady()，匹配会一直不开始。
        instance.setReady(player.getUUID(), true);
        PacketHandler.sendToPlayer(player,
                S2CMatchJoinResultPacket.success(instance.id(), carried, minValue, maxValue));
        PacketHandler.sendToPlayer(player, S2CMatchStatePacket.of(instance, player.getUUID(), now));
        // 0.6.0Beta（W2-E）：入局成功后的世界侧动作——按阶段决定是否传送 + 执行 hooks.on_join
        MatchEvents.afterJoin(player, instance);
        // B10d（用户 m06261「人数还是 0/16」）：人数变了要主动推给所有看大厅的人，
        // 否则界面上的 0/16 会一直停在打开那一刻的快照。
        broadcast(player.getServer(), instance.type());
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

    public static void rejectParty(ServerPlayer player, String matchId, String reason, long carried, long minValue, long maxValue) {
        String key = PartyGate.langKey(reason);
        reject(player, matchId, key.isEmpty() ? S2CMatchJoinResultPacket.REASON_PHASE : key,
                carried, minValue, maxValue);
    
    }

/**
     * 这个 id 是不是一个<b>搜打撤</b>战局（B11 第 5 条）。
     *
     * <p>用来判断 DFS 联动页签的「搜打撤战局」总开关要不要管这一条。</p>
     *
     * <p>判定用「搜打撤定义表里有没有它」。定义查不到时按「不是搜打撤」处理，
     * 交给后面的 {@code REASON_NOT_FOUND} 报错——那种情况本来也进不去。</p>
     */

    public static boolean isRaidMatch(String matchId) {
        return MatchRegistry.definition(matchId) != null;
    
    }

    public static boolean autoStart(String matchId, ServerPlayer player, long nowMs) {
        // 只自动开「enabled 的定义」：enabled=false 是管理员明确关掉的，玩家不该能靠点加入绕过去。
        // （MatchRegistry.start 本身不拦 enabled —— 管理指令 /dn raid start 保留「手动强开」的能力。）
        com.deltanexus.system.match.raid.RaidDefinition raid =
                com.deltanexus.system.match.core.MatchRegistry.definition(matchId);
        boolean raidEnabled = raid != null && raid.enabled();
        if (!raidEnabled) {
            DeltaNexus.LOGGER.info("[DN] 玩家 {} 请求加入 {}：没有 enabled 定义，不自动开局",
                    player.getGameProfile().getName(), matchId);
            return false;
        }
        boolean started = com.deltanexus.system.match.core.MatchRegistry.start(matchId, nowMs);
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

    public static void reject(ServerPlayer player, String matchId, String reasonKey, long carried, long minValue, long maxValue) {
        PacketHandler.sendToPlayer(player,
                S2CMatchJoinResultPacket.failure(matchId, reasonKey, carried, minValue, maxValue));
        DeltaNexus.LOGGER.info("[DN] 战局加入失败：{} {}（{}，携带价值 {}，准入 {}~{}）",
                matchId, reasonKey, player.getGameProfile().getName(), carried, minValue, maxValue);
    
    }

    public static void handleMatchLeave(C2SMatchLeavePacket msg, ServerPlayer player) {
        if (!PermissionManager.canUseFeatures(player)) {
            return;
        }
        Optional<MatchInstance> own = MatchManager.byPlayer(player.getUUID());
        if (own.isEmpty()) {
            return;
        }
        MatchInstance instance = own.get();
        if (!mayLeave(instance)) {
            reject(player, instance);
            return;
        }
        if (!instance.leave(player.getUUID())) {
            return;
        }
        // 0.6.0Beta（W2-E）：离场后的世界侧动作——送回大厅 + 清空客户端战局状态
        MatchEvents.afterLeave(player);
        // B10d（用户 m06261「人数还是 0/16」）：离场同样改变人数，主动刷新所有大厅。
        broadcast(player.getServer(), instance.type());
    }

/** 战斗阶段是否允许手动离开：由 {@code global.json.raid.allow_manual_leave} 决定。 */

    public static boolean mayLeave(MatchInstance instance) {
        if (instance.phase() != MatchPhase.RUNNING) {
            return true;
        }
        MatchGlobalConfig.Raid raid = MatchGlobalConfig.get() == null ? null : MatchGlobalConfig.get().raid();
        // 配置缺失时保守放行（宁可让玩家退出，也不要把人锁死在已结束的战局里）。
        return raid == null || raid.allowManualLeave();
    
    }

/** 拒绝离开：复用加入结果回执，客户端会把它显示在大厅/聊天栏的失败原因行。 */

    public static void reject(ServerPlayer player, MatchInstance instance) {
        PacketHandler.sendToPlayer(player, S2CMatchJoinResultPacket.failure(
                instance.id(), S2CMatchJoinResultPacket.REASON_PHASE,
                ItemValueService.carriedValue(player), 0L, 0L));
    
    }

    public static void handleMatchListQuery(C2SMatchListQueryPacket msg, ServerPlayer player) {
        if (!PermissionManager.canUseFeatures(player)) {
            return;
        }
        PacketHandler.sendToPlayer(player, new S2CMatchListPacket(msg.type));
    }

    public static void handleMatchReady(C2SMatchReadyPacket msg, ServerPlayer player) {
        if (!PermissionManager.canUseFeatures(player)) {
            return;
        }
        Optional<MatchInstance> own = MatchManager.byPlayer(player.getUUID());
        if (own.isEmpty()) {
            return;
        }
        MatchInstance instance = own.get();
        if (!instance.setReady(player.getUUID(), msg.ready)) {
            return;
        }
        long now = System.currentTimeMillis();
        PacketHandler.sendToPlayer(player, S2CMatchStatePacket.of(instance, player.getUUID(), now));
        // B10d（用户 m06261「准备之后也是 0/16」）：准备状态也算大厅可见状态，同样主动刷新列表。
        broadcast(player.getServer(), instance.type());
    }

    public static void handleMatchValueQuery(C2SMatchValueQueryPacket msg, ServerPlayer player) {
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
    }

    /** 31期 P2：从 {@code S2CMatchListPacket} 迁入的大厅列表广播（只推给有权限的玩家）。 */
    public static void broadcast(MinecraftServer server, MatchType type) {
        if (server == null) {
            return;
        }
        S2CMatchListPacket packet = new S2CMatchListPacket(type);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!PermissionManager.canUseFeatures(player)) {
                continue;
            }
            PacketHandler.sendToPlayer(player, packet);
        }
    }
}
