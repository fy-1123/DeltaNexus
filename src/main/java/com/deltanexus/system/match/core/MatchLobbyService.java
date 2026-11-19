package com.deltanexus.system.match.core;

import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import com.deltanexus.system.match.bomb.BombCatalog;
import com.deltanexus.system.match.bomb.BombDefinition;
import com.deltanexus.system.match.party.PartyGate;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidMatchInstance;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 大厅数据装配（0.6.0Beta W12 拆系统）。
 *
 * <p>需求③：S2C 列表<b>不再只遍历运行中实例</b>，而是「<b>该系统的全部 enabled 定义</b>」
 * 各出一行，再叠上 {@link MatchManager} 里同 id 活实例的运行状态。这样大厅里能同时看到
 * 没开过的、正在跑的、刚打完的战局。</p>
 *
 * <p>两个系统彻底分表：raid 只读 {@link MatchRegistry}（{@code match/raids/*.json}），
 * bomb 只读 {@link BombCatalog}（{@code match/bomb/*.json}），互不串台。</p>
 *
 * <p>「能不能加入」（B10c 用户 m06735「无法进入」后重定义）：</p>
 * <ul>
 *   <li><b>未开始</b>（无实例，或实例在 IDLE/QUEUED/PREPARING）→ 未满即可加入，
 *       点下去由 {@code C2SMatchJoinPacket} 自动开局；</li>
 *   <li><b>进行中</b> → 还要在中途加入窗口内且未满；</li>
 *   <li><b>已结束</b> → 不可加入。</li>
 * </ul>
 *
 * <p>旧实现要求「必须有活实例 + 只认 RUNNING」，把大厅里绝大多数行（管理员没 start 过的定义）
 * 全置灰，玩家点下去收到「战局不存在」——这是 B10c 修的根因。</p>
 *
 * <p>线程模型：全静态、无状态；读的都是 {@code volatile} 快照与 {@link MatchManager}
 * 的并发表，可在服务端主线程直接调用。</p>
 */
public final class MatchLobbyService {

    private static final Comparator<MatchLobbyEntry> BY_STATUS_THEN_ID =
            Comparator.comparingInt((MatchLobbyEntry entry) -> statusOrder(entry.status()))
                    .thenComparing(MatchLobbyEntry::id);

    private MatchLobbyService() {
    }

    /**
     * 取某系统的全部大厅条目（用当前时钟）。
     *
     * @param type 系统（null 视为 {@link MatchType#RAID}）
     * @return 不可变列表，按「进行中 → 未开始 → 已结束」再按 id 排序
     */
    public static List<MatchLobbyEntry> entries(MatchType type) {
        return entries(type, System.currentTimeMillis());
    }

    /**
     * 取某系统的全部大厅条目。
     *
     * @param type  系统（null 视为 {@link MatchType#RAID}）
     * @param nowMs 当前时间戳（毫秒），便于测试注入
     * @return 不可变列表（元素非 null）
     */
    public static List<MatchLobbyEntry> entries(MatchType type, long nowMs) {
        MatchType actual = type == null ? MatchType.RAID : type;
        List<MatchLobbyEntry> out = new ArrayList<>();
        if (actual == MatchType.BOMB) {
            for (BombDefinition definition : BombCatalog.all().values()) {
                if (definition == null || !definition.enabled()) {
                    continue;
                }
                out.add(entry(definition, actual, nowMs));
            }
        } else {
            for (RaidDefinition definition : MatchRegistry.all().values()) {
                if (definition == null || !definition.enabled()) {
                    continue;
                }
                out.add(entry(definition, actual, nowMs));
            }
        }
        out.sort(BY_STATUS_THEN_ID);
        return List.copyOf(out);
    }

    /**
     * 查单个条目的当前快照。
     *
     * @param type  系统（null 视为 RAID）
     * @param id    战局 id（大小写不敏感、允许首尾空格）
     * @param nowMs 当前时间戳
     * @return 条目；定义不存在或未启用返回 empty
     */
    public static Optional<MatchLobbyEntry> find(MatchType type, String id, long nowMs) {
        if (id == null) {
            return Optional.empty();
        }
        String key = id.trim();
        for (MatchLobbyEntry entry : entries(type, nowMs)) {
            if (entry.id().equalsIgnoreCase(key)) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    /**
     * 查单个条目的当前快照（用当前时钟）。
     *
     * @param type 系统
     * @param id   战局 id
     * @return 条目；不存在返回 empty
     */
    public static Optional<MatchLobbyEntry> find(MatchType type, String id) {
        return find(type, id, System.currentTimeMillis());
    }

    /**
     * 中途加入窗口是否打开（raid 专属；bomb 没有该机制 → 恒 false）。
     *
     * @param instance 战局实例（可空）
     * @param nowMs    当前时间戳
     * @return 仅「RUNNING + raid mid_join 窗口内」为 true
     */
    public static boolean inMidJoinWindow(MatchInstance instance, long nowMs) {
        if (instance == null || instance.phase() != MatchPhase.RUNNING) {
            return false;
        }
        if (instance instanceof RaidMatchInstance raid) {
            return raid.midJoinOpen(nowMs);
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private static MatchLobbyEntry entry(MatchDefinition definition, MatchType type, long nowMs) {
        String id = definition.id();
        MatchInstance instance = MatchManager.byId(id).orElse(null);
        if (instance != null && instance.type() != type) {
            // 两个系统共用 MatchManager 的 id 命名空间；类型不符就不算本系统的运行态。
            instance = null;
        }
        MatchPhase phase = instance == null ? MatchPhase.IDLE : instance.phase();
        MatchStatus status = instance == null ? MatchStatus.NOT_STARTED : MatchStatus.of(phase);
        int players = instance == null ? 0 : instance.playerCount();
        int maxPlayers = instance == null ? definition.maxPlayers() : instance.maxPlayers();
        int secondsLeft = instance == null ? 0 : instance.secondsLeft(nowMs);
        // B10c（用户 m06735「无法进入」）：大厅列的是「全部 enabled 定义」，其中绝大多数还没
        // 实例（管理员没 /dn raid start 过）。旧实现要求 instance != null 才算可加入，于是这些
        // 行永远置灰，玩家点下去服务端 MatchManager.byId 返回 empty → 「战局不存在」。
        // 现在：未开始的定义也算可加入（点下去由 C2SMatchJoinPacket 自动开局）；
        // 进行中的仍要过中途加入窗口；已结束不可加入。
        boolean joinable = !instanceIsFull(instance)
                && status.joinWindowOpen()
                && (status != MatchStatus.RUNNING || inMidJoinWindow(instance, nowMs));
        // B11 第 5 条（用户 m11267/m11269）：DFS 联动页签里的「搜打撤战局」总开关关掉时，
        // 搜打撤条目一律不可加入。服务端 C2SMatchJoinPacket 有同样的早退，
        // 这里只是让大厅行当场变灰，不用等玩家点下去才收到回执。
        boolean raidSwitchedOff = type == MatchType.RAID && !DfsLinkConfig.raidEnabled();
        if (raidSwitchedOff) {
            joinable = false;
        }
        long minValue = definitionMinValue(definition);
        long maxValue = definitionMaxValue(definition);
        if (instance != null) {
            minValue = instance.minValue();
            maxValue = instance.maxValue();
        }
        // B11a（用户 m08885 第 2 条）：把「本图每队人数门槛」带出去，大厅行才能提示
        // 「你这支队太大了 / 太小了」。真正的拦截在 C2SMatchJoinPacket（B11b）。
        int teamSize = 0;
        int teamMaxSize = 0;
        if (definition instanceof RaidDefinition raid) {
            teamSize = raid.team().minSize();
            teamMaxSize = raid.team().maxSize();
        }
        // B11b：不能加入时给出一个原因，让大厅行能直接说清「为什么灰」。
        String blockReason = blockReason(definition, instance, status, joinable, raidSwitchedOff, nowMs);
        return new MatchLobbyEntry(id, type, MatchNames.displayName(definition.displayNameKey(), id),
                status, phase, players, maxPlayers, secondsLeft, joinable, minValue, maxValue,
                blockReason, teamSize, teamMaxSize);
    }

    /**
     * 算一行大厅「为什么不能加入」（B11b）。
     *
     * <p>只在 {@code joinable == false} 时才有意义，否则返回空串。判定顺序与
     * {@code C2SMatchJoinPacket} 的服务端拦截顺序一致（阶段 → 满员 → 中途窗口），
     * 玩家看到的提示才和点下去收到的回执是同一条。</p>
     *
     * <p><b>这里只放「对所有人都一样」的原因。</b>大厅一行是<b>广播</b>给所有人的：
     * 同一个战局对不同玩家有不同答案（「你是队长吗」「你的队够不够人」「你携带价值够不够」），
     * 塞不进一个字符串。队伍人数门槛与队长/准备状态因此<b>不在这里</b>——
     * 客户端拿到 {@code teamSize}/{@code teamMaxSize} 后用自己的 {@code ClientPartyState}
     * 本地置灰并给文案，服务端在 {@code C2SMatchJoinPacket} 里做最终拦截。</p>
     *
     * @param definition 战局定义
     * @param instance   活实例（可空）
     * @param status     展示状态
     * @param joinable   已经算好的「能不能加入」
     * @param raidSwitchedOff 是否被 DFS 联动页签的「搜打撤战局」总开关关掉（B11 第 5 条）
     * @param nowMs      当前时间戳
     * @return 原因 id（{@code world} / {@code phase} / {@code full} / 空串）
     */
    private static String blockReason(MatchDefinition definition, MatchInstance instance,
                                      MatchStatus status, boolean joinable, boolean raidSwitchedOff,
                                      long nowMs) {
        if (joinable) {
            return "";
        }
        // B11 第 5 条：总开关关掉是最高优先级的原因——它盖过「满了 / 阶段不对」，
        // 因为那些原因在开关打开后可能不再成立，而开关关着怎么点都进不去。
        if (raidSwitchedOff) {
            return PartyGate.REASON_WORLD;
        }
        if (instanceIsFull(instance)) {
            return PartyGate.REASON_FULL;
        }
        // 已结束、或进行中但中途加入窗口已关 —— 都是「阶段不允许」。
        if (status == MatchStatus.ENDED
                || (status == MatchStatus.RUNNING && !inMidJoinWindow(instance, nowMs))) {
            return PartyGate.REASON_PHASE;
        }
        return "";
    }

    /**
     * 实例是否已满员（没有实例时按「未满」处理——定义本身还没有人）。
     *
     * @param instance 战局实例（可空）
     * @return 有实例且已满返回 true；无实例返回 false
     */
    private static boolean instanceIsFull(MatchInstance instance) {
        return instance != null && instance.isFull();
    }

    /**
     * 战局未创建时的准入价值下限：直接用定义里的配置值（W15 修复「大厅价值区间恒 0」）。
     *
     * @param definition 战局定义（raid/bomb）
     * @return 下限；未知定义类型按 0（不限）
     */
    private static long definitionMinValue(MatchDefinition definition) {
        if (definition instanceof RaidDefinition raid) {
            return raid.minValue();
        }
        if (definition instanceof BombDefinition bomb) {
            return bomb.minValue();
        }
        return 0L;
    }

    /**
     * 战局未创建时的准入价值上限：直接用定义里的配置值。
     *
     * @param definition 战局定义（raid/bomb）
     * @return 上限；未知定义类型按 {@link Long#MAX_VALUE}（不限）
     */
    private static long definitionMaxValue(MatchDefinition definition) {
        if (definition instanceof RaidDefinition raid) {
            return raid.maxValue();
        }
        if (definition instanceof BombDefinition bomb) {
            return bomb.maxValue();
        }
        return Long.MAX_VALUE;
    }

    private static int statusOrder(MatchStatus status) {
        if (status == MatchStatus.RUNNING) {
            return 0;
        }
        return status == MatchStatus.NOT_STARTED ? 1 : 2;
    }
}
