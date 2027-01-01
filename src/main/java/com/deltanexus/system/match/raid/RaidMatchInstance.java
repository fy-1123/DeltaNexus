package com.deltanexus.system.match.raid;

import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchPlayerView;
import com.deltanexus.system.match.core.MatchTeam;
import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.match.core.MatchWorldProvider;
import com.deltanexus.system.match.world.VoidMatchWorldProvider;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 摸金战局实例（0.6.0Beta W2-B）：在 W1 通用状态机 {@link MatchInstance} 之上补齐 raid 专属状态。
 *
 * <p>职责：
 * <ul>
 *   <li>覆写时长/准入价值：{@link #durationMs()}、{@link #prepareDurationMs()}、
 *       {@link #minValue()}、{@link #maxValue()} 全部来自 {@link RaidDefinition}。</li>
 *   <li>队伍分配：IDLE→QUEUED 与每次 tick 时调用 {@link #assignTeams()}，按
 *       {@link TeamAllocator} 规则把在局玩家放进 {@link MatchTeam}；SETTLING→ENDED 清空队伍。</li>
 *   <li>出生点分配：{@link #spawnFor(UUID)} 用 {@link SpawnAllocator} 懒分配并缓存，一局内稳定。</li>
 *   <li>无敌期：进入 RUNNING 时按 {@code invulnerable_seconds} 开窗，{@link #invulnerable(long)} 查询。</li>
 *   <li>中途加入：{@link #midJoinOpen(long)} 判窗，{@link #midJoin(UUID, long)} 绕过 W1 的
 *       "只能 IDLE/QUEUED 加入"限制把玩家塞进 RUNNING 对局。</li>
 *   <li>死亡重入：{@link #recordDeath(UUID, long)} 记死亡并按 {@code death_rejoin} 判定重入次数。</li>
 *   <li>钩子渲染：{@link #hookCommands(String)} 系列把 {@code hooks} 模板渲染成指令文本，
 *       <b>不执行</b>；执行由服务端接线方负责。</li>
 * </ul>
 *
 * <p>W1 基类没有 "加入前钩子 / 队伍生命周期钩子"，且 join/leave/setReady/tick 系列是 final，
 * 本类用组合方式补齐：加入后的处理统一收敛到 {@link #tickExtras(long)} 与 {@link #assignTeams()}，
 * 中途加入走新增的 {@code midJoin}，不覆写任何 final 方法。</p>
 *
 * <p>时间约定：所有时间参数均为外部传入的 {@code nowMs}（毫秒时间戳），本类不读系统时钟。</p>
 */
public class RaidMatchInstance extends MatchInstance {

    /** PREPARING 最短准备时长（毫秒）：{@code queue_min_wait_seconds} 不足 3 秒时按 3 秒处理。 */
    public static final long MIN_PREPARE_MS = 3_000L;

    /** {@code team} 缺省配置（W2-A 正常解析时不会用到，仅防御 null）。 */
    private static final RaidDefinition.TeamSettings DEFAULT_TEAM = new RaidDefinition.TeamSettings(1, 4, 1, 4, 30);
    /** {@code mid_join} 缺省配置：关闭。 */
    private static final RaidDefinition.MidJoin CLOSED_MID_JOIN = new RaidDefinition.MidJoin(false, 0);
    /** {@code death_rejoin} 缺省配置：关闭。 */
    private static final RaidDefinition.DeathRejoin NO_DEATH_REJOIN = new RaidDefinition.DeathRejoin(false, 0);

    private final RaidDefinition raid;
    private final Map<String, MatchTeam> teams = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> rejoinCounts = new ConcurrentHashMap<>();
    private final Map<UUID, RaidDefinition.SpawnPoint> spawnPoints = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastDeathAtMs = new ConcurrentHashMap<>();
    private boolean invulnerable;
    private long invulnerableUntilMs;

    /**
     * 本局出生点随机种子（B11，用户 m08885 第 1 条）。
     *
     * <p><b>为什么不能直接用 {@link #createdAtMs()}</b>：战局实例是<b>可复用</b>的——玩家撤离/离开后
     * 最后一人走掉只会把阶段退回 {@code IDLE}（{@code MatchInstance#leave}），实例仍挂在
     * {@code MatchManager} 上；只有走到 {@code ENDED} 才 {@code unregister}。而 {@code createdAtMs}
     * 是 final 字段，于是「同一个实例 → 同一个种子 → 玩家序号又从 0 开始 → 每局同一个出生点」，
     * 100% 确定，不是概率问题。</p>
     *
     * <p>所以种子必须是<b>每局</b>重新生成的实例状态：进入 {@code QUEUED}（有人加入、开新一局）与
     * {@code reset} 时刷新。仍然保留 {@code createdAtMs} 作为基准，便于日志里对上是哪一局。</p>
     */
    private volatile long roundSeedMs;

    /** 本局掷骰后仍可用的撤离点 id（26 期「按概率出现」）；每局开局/重置置 null 重掷。 */
    private volatile Set<String> availableExtracts;

    /**
     * @param definition raid 定义（不可为 null，由 W1 基类校验）
     * @param nowMs      创建时间（毫秒时间戳）
     */
    public RaidMatchInstance(RaidDefinition definition, long nowMs) {
        super(definition, nowMs);
        this.raid = definition;
        this.roundSeedMs = nowMs;
    }

    // ------------------------------------------------------------------ 定义 / 时长的覆写

    /** @return raid 定义（{@link #definition()} 的强类型版本）。 */
    public RaidDefinition raid() {
        return raid;
    }

    @Override
    public MatchType type() {
        return MatchType.RAID;
    }

    @Override
    protected long durationMs() {
        long seconds = Math.max(1L, (long) raid.durationSeconds());
        return seconds > Long.MAX_VALUE / 1_000L ? Long.MAX_VALUE : seconds * 1_000L;
    }

    @Override
    protected long prepareDurationMs() {
        long seconds = Math.max(0L, (long) teamSettings().queueMinWaitSeconds());
        long fromConfig = seconds > Long.MAX_VALUE / 1_000L ? Long.MAX_VALUE : seconds * 1_000L;
        return Math.max(MIN_PREPARE_MS, fromConfig);
    }

    /**
     * {@inheritDoc}
     *
     * <p>W2-A 的 {@code RaidDefinition.minValue()} 是 public（准入价值不是基类语义），这里同步放宽为
     * public，服务端/准入检查可直接从实例读价值区间。</p>
     */
    @Override
    public long minValue() {
        return raid.minValue();
    }

    /** {@inheritDoc} 同 {@link #minValue()}，放宽为 public。 */
    @Override
    public long maxValue() {
        return raid.maxValue();
    }

    // ------------------------------------------------------------------ 状态机回调

    @Override
    protected void onTick(long nowMs) {
        tickExtras(nowMs);
    }

    /**
     * 多实例时等地铺完（B13-C）。
     *
     * <p>只有「这一局真的走空维度多实例」（{@code world.multi_instance} 开着且配了 {@code bounds}）
     * 时才可能返回 false。判定必须用 {@link MatchWorldProvider#forDefinition} 而不是全局的
     * {@code select()}——否则没配范围的老战局会被永久卡在「地没铺完」。</p>
     *
     * @return true = 可以进 RUNNING
     */
    @Override
    protected boolean worldReady() {
        if (MatchWorldProvider.forDefinition(raid) instanceof VoidMatchWorldProvider) {
            return VoidMatchWorldProvider.instance().isReady(raid);
        }
        return true;
    }

    @Override
    protected void onPhaseChanged(MatchPhase from, MatchPhase to, long nowMs) {
        if (from == MatchPhase.IDLE && to == MatchPhase.QUEUED) {
            // 第一次有人加入：立刻按队伍配置分队。
            // B11（用户 m08885 第 1 条）：这也是「新一局开始」的唯一可靠信号——实例被复用时
            // 阶段从 IDLE 重新走一遍，此时必须换种子，否则每局出生点完全相同。
            roundSeedMs = nowMs;
            availableExtracts = null;
            assignTeams();
        }
        if (to == MatchPhase.RUNNING) {
            long window = Math.max(0L, (long) raid.invulnerableSeconds()) * 1_000L;
            invulnerable = window > 0L;
            invulnerableUntilMs = window > 0L ? safeAdd(nowMs, window) : 0L;
            assignTeams();
        }
        if (to == MatchPhase.SETTLING) {
            invulnerable = false;
            invulnerableUntilMs = 0L;
        }
        if (to == MatchPhase.ENDED) {
            // 结算：清空队伍与出生点缓存，玩家视图保留给 summary/结算查询。
            clearTeams();
            invulnerable = false;
            invulnerableUntilMs = 0L;
        }
        if (to == MatchPhase.IDLE) {
            clearTeams();
            rejoinCounts.clear();
            spawnPoints.clear();
            lastDeathAtMs.clear();
            invulnerable = false;
            invulnerableUntilMs = 0L;
        }
    }

    /**
     * 每 tick 的 raid 专属收尾：同步队伍、无敌期倒计时收尾。
     *
     * <p>公开是为了让接线方在 {@code join/leave} 之后不依赖下一次 tick 也能立即收敛
     * （W1 基类的 join/leave 是 final，无法插入回调）。方法幂等，重复调用无副作用。</p>
     *
     * @param nowMs 当前时间（毫秒时间戳）
     */
    public synchronized void tickExtras(long nowMs) {
        assignTeams();
        if (invulnerable && invulnerableUntilMs > 0L && nowMs >= invulnerableUntilMs) {
            invulnerable = false;
        }
    }

    // ------------------------------------------------------------------ 队伍

    /**
     * 同步队伍：先把"已离局/已换队"的成员从 {@link MatchTeam} 里清掉，再给还没队伍的在局玩家
     * 分配队伍。IDLE→QUEUED 与每次 tick 自动调用，也可由接线方在 join/leave 后主动调用。
     *
     * <p>ENDED 之后不再分队（结算已清空队伍）。</p>
     *
     * <p><b>B11b 起分两段</b>（用户 m08885 第 2 条「队伍进局后自动分队」）：</p>
     * <ol>
     *   <li><b>偏好段</b>：同一 {@link MatchPlayerView#preferredTeamId()} 的玩家整组塞进
     *       <b>同一个</b> {@code team-&lt;n&gt;}。整组放不下（组人数超 {@code team.max_size}、
     *       或已到 {@code team.max_teams} 上限、或组里有人在别的队里）就<b>放弃整组偏好</b>
     *       并打一行日志，让这些人回落到自动分配——<b>宁可拆散也不许半组进队</b>，
     *       否则会出现「说好一起走结果一半人分了另一队」。</li>
     *   <li><b>自动段</b>：剩余没有有效队伍的玩家走原来的 {@link TeamAllocator#assign}，
     *       行为与 B11b 之前完全一致。</li>
     * </ol>
     */
    public synchronized void assignTeams() {
        if (phase() == MatchPhase.ENDED) {
            return;
        }
        RaidDefinition.TeamSettings settings = teamSettings();
        int maxTeamSize = Math.max(1, settings.maxSize());
        int maxTeams = Math.max(0, settings.maxTeams());

        // 1) 清理失效成员：玩家已离局，或该玩家当前 teamId 已不是这个队伍。
        for (MatchTeam team : teams.values()) {
            for (UUID member : team.members()) { // members() 返回不可变快照，可边遍历边 remove
                MatchPlayerView view = player(member);
                if (view == null || !team.id().equals(view.teamId())) {
                    team.remove(member);
                }
            }
        }

        // 2) 偏好段（B11b）：把同偏好的玩家整组塞进同一个 team-<n>。
        assignPreferredGroups(maxTeamSize, maxTeams);

        // 3) 自动段：剩余玩家按「未满且人数最少」规则分配（与 B11b 之前一致）。
        for (MatchPlayerView view : playersView().values()) {
            String current = view.teamId();
            if (current != null) {
                MatchTeam existing = teams.get(current);
                if (existing != null && existing.contains(view.uuid())) {
                    continue;
                }
            }
            String assigned = TeamAllocator.assign(teams, maxTeamSize, maxTeams);
            if (assigned == null) {
                view.setTeamId(null);
                continue;
            }
            MatchTeam team = teams.computeIfAbsent(assigned, id -> new MatchTeam(id, id));
            team.add(view.uuid());
            view.setTeamId(team.id());
        }
    }

    /**
     * 按 {@link MatchPlayerView#preferredTeamId()} 把玩家整组塞进同一个队伍（B11b）。
     *
     * <p>整组一起进、一起退：任何一条不满足（组人数超限 / 队伍数已满 / 目标队装不下）
     * 就<b>整组</b>放弃偏好，交给调用方后续的自动分配。这样「小队」语义是硬的——
     * 不会出现半组进队、半组被分到别处的中间态。</p>
     *
     * <p><b>必须能把人从旧队里搬出来</b>（B11b 修，2026-11-19）：{@code join()} 在
     * {@code IDLE → QUEUED} 时会先触发一次 {@code assignTeams()}，那次调用发生在
     * 「整队加入」写偏好之前，所以成员往往已经被自动段分进了各自的 {@code team-<n>}。
     * 早先的实现只看「还没进队的人」（{@code fresh}），于是这些人在后续调用里
     * 全部被当成「已就位」跳过，偏好永远生效不了——单测
     * {@code preferredGroupStaysTogether} 就是因此红的（两人分别留在 team-1 / team-2）。</p>
     *
     * <p>现在的做法：先定目标队（组里已占用的队里 id 最小的那个；一个都没占用就新开一个），
     * 再把全组从所有旧队里摘出来统一塞进目标队。目标队里<b>不属于本组</b>的既有成员
     * 也计入容量，装不下就整组放弃——绝不为了塞进小队而挤走别人。</p>
     *
     * @param maxTeamSize 单队人数上限（{@code team.max_size}）
     * @param maxTeams    队伍数量上限（{@code team.max_teams}）
     */
    private void assignPreferredGroups(int maxTeamSize, int maxTeams) {
        // 按偏好 id 分组；无偏好的人不参与（它们走自动段）。
        java.util.Map<String, java.util.List<MatchPlayerView>> groups = new java.util.LinkedHashMap<>();
        for (MatchPlayerView view : playersView().values()) {
            String preferred = view.preferredTeamId();
            if (preferred == null) {
                continue;
            }
            groups.computeIfAbsent(preferred, key -> new java.util.ArrayList<>()).add(view);
        }
        for (java.util.Map.Entry<String, java.util.List<MatchPlayerView>> entry : groups.entrySet()) {
            java.util.List<MatchPlayerView> group = entry.getValue();
            if (group.size() > maxTeamSize) {
                giveUpPreference(entry.getKey(), group,
                        "组人数 " + group.size() + " 超过单队上限 " + maxTeamSize);
                continue;
            }
            // 组里已经在有效队里的那些队（TreeSet 保证「选哪个队」是确定性的）。
            java.util.TreeSet<String> occupied = new java.util.TreeSet<>();
            for (MatchPlayerView view : group) {
                String current = view.teamId();
                MatchTeam existing = current == null ? null : teams.get(current);
                if (existing != null && existing.contains(view.uuid())) {
                    occupied.add(current);
                }
            }
            String target;
            if (!occupied.isEmpty()) {
                target = occupied.first();
            } else {
                if (teams.size() >= maxTeams) {
                    giveUpPreference(entry.getKey(), group, "队伍数已达上限 " + maxTeams);
                    continue;
                }
                target = freeTeamId(maxTeams);
                if (target == null) {
                    giveUpPreference(entry.getKey(), group, "没有可用的队伍编号");
                    continue;
                }
            }
            // 目标队里不属于本组的既有成员也占名额。
            int outsiders = 0;
            MatchTeam targetTeam = teams.get(target);
            if (targetTeam != null) {
                for (UUID member : targetTeam.members()) {
                    if (!containsPlayer(group, member)) {
                        outsiders++;
                    }
                }
            }
            if (outsiders + group.size() > maxTeamSize) {
                giveUpPreference(entry.getKey(), group,
                        "目标队 " + target + " 已有 " + outsiders + " 人，装不下整组 " + group.size() + " 人");
                continue;
            }
            // 全组先从所有旧队里摘出来（含目标队自身），避免同一人同时出现在两个队。
            for (MatchPlayerView view : group) {
                String current = view.teamId();
                if (current != null) {
                    MatchTeam old = teams.get(current);
                    if (old != null) {
                        old.remove(view.uuid());
                    }
                }
                view.setTeamId(null);
            }
            purgeEmptyTeams();
            MatchTeam team = teams.computeIfAbsent(target, id -> new MatchTeam(id, id));
            for (MatchPlayerView view : group) {
                team.add(view.uuid());
                view.setTeamId(team.id());
            }
        }
    }

    /** @return {@code group} 里是否有这个玩家。 */
    private static boolean containsPlayer(java.util.List<MatchPlayerView> group, UUID player) {
        for (MatchPlayerView view : group) {
            if (view.uuid().equals(player)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 移除空队伍。
     *
     * <p>偏好段会把人从旧队搬走，旧队可能因此变空；空队伍留在表里会白占
     * {@code team.max_teams} 的名额，也会让 {@code teamCount()} 报虚数。</p>
     */
    private void purgeEmptyTeams() {
        teams.entrySet().removeIf(e -> e.getValue() == null || e.getValue().isEmpty());
    }

    /**
     * 整组放弃偏好：清掉这些人的 {@code preferredTeamId} 并打一行日志。
     *
     * <p>清掉是必须的——否则每次 tick 都会重新尝试、每次都失败、日志刷屏。</p>
     */
    private void giveUpPreference(String preferred, java.util.List<MatchPlayerView> members, String why) {
        for (MatchPlayerView view : members) {
            view.setPreferredTeamId(null);
        }
        com.deltanexus.system.DeltaNexus.LOGGER.warn(
                "[DN] 战局 {}：小队 {} 的 {} 人无法整队分配（{}），已回落到自动分队",
                id(), preferred, members.size(), why);
    }

    /**
     * 找一个还没被占用的 {@code team-<n>} 编号。
     *
     * @param maxTeams 队伍数量上限（{@code team.max_teams}，已保证 ≥ 1）
     * @return 可用队伍 id；已无空位返回 null
     */
    private String freeTeamId(int maxTeams) {
        for (int n = 1; n <= maxTeams; n++) {
            String candidate = TeamAllocator.TEAM_ID_PREFIX + n;
            if (!teams.containsKey(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /** @return 当前队伍快照（不可变；键为归一化队伍 id）。 */
    public Map<String, MatchTeam> teams() {
        return Map.copyOf(teams);
    }

    /** @return 队伍数量。 */
    public int teamCount() {
        return teams.size();
    }

    /** @return 玩家当前队伍 id；未分队或不在局返回 null。 */
    public String teamIdOf(UUID player) {
        MatchPlayerView view = player(player);
        return view == null ? null : view.teamId();
    }

    /** 清空队伍并把所有玩家视图的 teamId 复位（ENDED / IDLE / reset 时调用）。 */
    private void clearTeams() {
        for (MatchTeam team : teams.values()) {
            team.clear();
        }
        teams.clear();
        for (MatchPlayerView view : playersView().values()) {
            view.setTeamId(null);
        }
    }

    // ------------------------------------------------------------------ 出生点

    /**
     * 取玩家出生点：首次调用时按战局配置的 {@link SpawnStrategy} 分配并缓存，
     * 之后同一玩家返回同一个点（重连/回放可复现）。
     *
     * <p>策略分支（B4，§5 第 13/24 条）：</p>
     * <ul>
     *   <li>顺序 / 随机 —— 用"第几个进局"当序号，与队伍无关；</li>
     *   <li>同队共用一处 —— 额外传 {@link #teamIdOf(UUID)}，让整队落在同一个点。
     *       队伍分配（{@code assignTeams}）与本方法谁先谁后不确定，所以队伍 id 每次现查；
     *       还没分到队时退化为随机（不能返回 null，否则玩家会留在原地）。</li>
     * </ul>
     *
     * @param player 玩家 UUID（不在局时返回 null）
     * @return 出生点；玩家不在局时返回 null
     */
    public synchronized RaidDefinition.SpawnPoint spawnFor(UUID player) {
        if (player == null || player(player) == null) {
            return null;
        }
        RaidDefinition.SpawnPoint cached = spawnPoints.get(player);
        if (cached != null) {
            return cached;
        }
        RaidDefinition.SpawnPoint picked = SpawnAllocator.pick(raid.spawns(), spawnPoints.size(), spawnSeed(),
                raid.spawnStrategy(), teamIdOf(player));
        if (picked == null) {
            // 容错兜底：定义里没有出生点列表时回退到定义自带出生坐标（W2-A 的默认点）。
            picked = new RaidDefinition.SpawnPoint(raid.spawnX(), raid.spawnY(), raid.spawnZ(),
                    raid.spawnYaw(), raid.spawnPitch(), 1);
        }
        spawnPoints.put(player, picked);
        return picked;
    }

    /** @return 出生点分配快照（不可变）。 */
    public Map<UUID, RaidDefinition.SpawnPoint> spawnAssignments() {
        return Map.copyOf(spawnPoints);
    }

    /**
     * @return 本局出生点随机种子（B11 起<b>每局</b>重新生成，见 {@link #roundSeedMs}）。
     */
    public long spawnSeed() {
        return roundSeedMs;
    }

    // ------------------------------------------------------------------ 无敌期

    /**
     * 查询玩家是否处于开局无敌期（保护全队/本人）。
     *
     * @param nowMs 当前时间（毫秒时间戳）
     * @return true = 仍在无敌期内
     */
    public boolean invulnerable(long nowMs) {
        return invulnerable && invulnerableUntilMs > 0L && nowMs < invulnerableUntilMs;
    }

    /** @return 无敌期结束时间戳（毫秒）；0 = 当前无无敌期。 */
    public long invulnerableUntilMs() {
        return invulnerableUntilMs;
    }

    // ------------------------------------------------------------------ 中途加入

    /**
     * 查询中途加入窗口是否开放：必须是 RUNNING、{@code mid_join.enabled} 且
     * 已运行时长不超过 {@code deadline_second}（到点仍开放，超过 1ms 关闭）。
     *
     * @param nowMs 当前时间（毫秒时间戳）
     * @return true = 允许中途加入
     */
    public boolean midJoinOpen(long nowMs) {
        if (phase() != MatchPhase.RUNNING) {
            return false;
        }
        RaidDefinition.MidJoin rules = midJoinRules();
        if (!rules.enabled()) {
            return false;
        }
        long deadlineMs = Math.max(0L, (long) rules.deadlineSecond()) * 1_000L;
        return runningElapsedMs(nowMs) <= deadlineMs;
    }

    /**
     * 中途加入：绕过 W1 基类"只能 IDLE/QUEUED 加入"的限制，把玩家直接放进 RUNNING 对局。
     * 成功后立即参与分队。
     *
     * @param player 玩家 UUID
     * @param nowMs  当前时间（毫秒时间戳）
     * @return true = 加入成功
     */
    public synchronized boolean midJoin(UUID player, long nowMs) {
        if (player == null || !midJoinOpen(nowMs)) {
            return false;
        }
        if (players.containsKey(player)) {
            return false;
        }
        if (playerCount() >= Math.max(1, maxPlayers())) {
            return false;
        }
        players.put(player, new MatchPlayerView(player, id(), nowMs));
        assignTeams();
        return true;
    }

    /**
     * 加入前校验（给 PacketHandler 的准入判断用）：未满员，且处于可加入阶段
     * （IDLE/QUEUED 走正常加入；RUNNING 走中途加入窗口）。
     *
     * @param player 玩家 UUID
     * @param nowMs  当前时间（毫秒时间戳）
     * @return true = 现在可以加入该对局
     */
    public boolean canJoin(UUID player, long nowMs) {
        if (player == null) {
            return false;
        }
        if (playerCount() >= Math.max(1, maxPlayers())) {
            return false;
        }
        MatchPlayerView existing = player(player);
        if (existing != null) {
            return false;
        }
        MatchPhase phase = phase();
        if (phase == MatchPhase.IDLE || phase == MatchPhase.QUEUED) {
            return true;
        }
        return phase == MatchPhase.RUNNING && midJoinOpen(nowMs);
    }

    // ------------------------------------------------------------------ 死亡重入

    /**
     * 记录一次玩家死亡，并按 {@code death_rejoin} 判定是否允许重入。
     *
     * <p>无论是否允许重入，只要玩家在局就会累加 deathCount；只有允许重入时才递增 rejoinCount
     * （rejoinCount 表示"已使用的重入次数"，上限 {@code max_times}）。</p>
     *
     * @param player 玩家 UUID
     * @param nowMs  当前时间（毫秒时间戳，记录到 lastDeathAtMs）
     * @return true = 本次死亡允许重入（已占用一次重入额度）
     */
    public synchronized boolean recordDeath(UUID player, long nowMs) {
        MatchPlayerView view = player(player);
        if (view == null) {
            return false;
        }
        view.incrementDeathCount();
        lastDeathAtMs.put(player, nowMs);
        RaidDefinition.DeathRejoin rules = deathRejoinRules();
        if (!rules.enabled()) {
            return false;
        }
        int used = rejoinCount(player);
        if (used >= Math.max(0, rules.maxTimes())) {
            return false;
        }
        rejoinCounts.put(player, used + 1);
        return true;
    }

    /**
     * 是否还能再重入（{@code death_rejoin.enabled} 且 rejoinCount &lt; max_times）。
     *
     * @param player 玩家 UUID
     * @return true = 还有重入额度
     */
    public boolean canRejoin(UUID player) {
        if (player == null) {
            return false;
        }
        RaidDefinition.DeathRejoin rules = deathRejoinRules();
        if (!rules.enabled()) {
            return false;
        }
        return rejoinCount(player) < Math.max(0, rules.maxTimes());
    }

    /** @return 死亡次数；不在局返回 0。 */
    public int deathCount(UUID player) {
        MatchPlayerView view = player(player);
        return view == null ? 0 : view.deathCount();
    }

    /** @return 已使用的重入次数；未重入返回 0。 */
    public int rejoinCount(UUID player) {
        Integer count = player == null ? null : rejoinCounts.get(player);
        return count == null ? 0 : count;
    }

    /** @return 最近一次死亡时间戳（毫秒）；没死过返回 0。 */
    public long lastDeathAtMs(UUID player) {
        Long at = player == null ? null : lastDeathAtMs.get(player);
        return at == null ? 0L : at;
    }

    // ------------------------------------------------------------------ 钩子渲染（不执行）

    /**
     * 渲染指定钩子的指令列表（无玩家上下文：{@code %player%}/{@code %team%} 为空串，
     * 坐标取定义默认出生点，{@code %value%} = 0）。
     *
     * @param hook 钩子名：{@code on_join/on_start/on_extract/on_death/on_end}（也接受去掉下划线的写法）
     * @return 渲染后的指令列表（不可变；未知钩子返回空列表）
     */
    public List<String> hookCommands(String hook) {
        return hookCommands(hook, null, null, 0L);
    }

    /**
     * 渲染指定钩子的指令列表（带玩家上下文）。
     *
     * @param hook       钩子名
     * @param player     玩家 UUID（null 表示无玩家上下文）
     * @param playerName 玩家名（null 时用 UUID 字符串兜底，保证指令里不出现 "null"）
     * @param value      {@code %value%} 的数值（准入/带出价值）
     * @return 渲染后的指令列表（不可变）
     */
    public List<String> hookCommands(String hook, UUID player, String playerName, long value) {
        List<String> templates = templatesFor(hook);
        if (templates.isEmpty()) {
            return List.of();
        }
        String teamId = "";
        double x = raid.spawnX();
        double y = raid.spawnY();
        double z = raid.spawnZ();
        if (player != null) {
            String currentTeam = teamIdOf(player);
            if (currentTeam != null) {
                teamId = currentTeam;
            }
            RaidDefinition.SpawnPoint spawn = spawnFor(player);
            if (spawn != null) {
                x = spawn.x();
                y = spawn.y();
                z = spawn.z();
            }
        }
        String name = playerName != null ? playerName : (player == null ? "" : player.toString());
        return MatchHookRunner.renderAll(templates, name, id(), teamId, raid.dimension(), x, y, z, value);
    }

    /** @return 渲染后的 on_join 钩子。 */
    public List<String> hookCommandsOnJoin(UUID player) {
        return hookCommands("on_join", player, null, 0L);
    }

    /** @return 渲染后的 on_join 钩子（带真名与准入价值）。 */
    public List<String> hookCommandsOnJoin(UUID player, String playerName, long carriedValue) {
        return hookCommands("on_join", player, playerName, carriedValue);
    }

    /** @return 渲染后的 on_start 钩子。 */
    public List<String> hookCommandsOnStart() {
        return hookCommands("on_start");
    }

    /** @return 渲染后的 on_extract 钩子。 */
    public List<String> hookCommandsOnExtract(UUID player) {
        return hookCommands("on_extract", player, null, 0L);
    }

    /** @return 渲染后的 on_extract 钩子（带真名与带出价值）。 */
    public List<String> hookCommandsOnExtract(UUID player, String playerName, long value) {
        return hookCommands("on_extract", player, playerName, value);
    }

    /** @return 渲染后的 on_death 钩子。 */
    public List<String> hookCommandsOnDeath(UUID player) {
        return hookCommands("on_death", player, null, 0L);
    }

    /** @return 渲染后的 on_death 钩子（带真名）。 */
    public List<String> hookCommandsOnDeath(UUID player, String playerName) {
        return hookCommands("on_death", player, playerName, 0L);
    }

    /** @return 渲染后的 on_end 钩子。 */
    public List<String> hookCommandsOnEnd() {
        return hookCommands("on_end");
    }

    /** @return 钩子名对应的模板列表；未知钩子/配置缺失返回空列表。 */
    private List<String> templatesFor(String hook) {
        if (hook == null) {
            return List.of();
        }
        RaidDefinition.Hooks hooks = raid.hooks();
        if (hooks == null) {
            return List.of();
        }
        List<String> templates = switch (hook.trim().toLowerCase(Locale.ROOT)) {
            case "on_join", "onjoin", "join" -> hooks.onJoin();
            case "on_start", "onstart", "start" -> hooks.onStart();
            case "on_extract", "onextract", "extract" -> hooks.onExtract();
            case "on_death", "ondeath", "death" -> hooks.onDeath();
            case "on_end", "onend", "end" -> hooks.onEnd();
            default -> null;
        };
        return templates == null ? List.of() : templates;
    }

    // ------------------------------------------------------------------ 撤离点出现概率（26 期）

    /**
     * 本局实际可用的撤离点 id 集合：按 {@code extract_probabilities}（缺省 1.0 必出）用本局种子
     * {@link #roundSeedMs} 掷一次并缓存，同一局内结果稳定；新一局（IDLE→QUEUED / reset）重掷。
     */
    public Set<String> availableExtracts() {
        Set<String> cached = availableExtracts;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            if (availableExtracts == null) {
                availableExtracts = rollAvailableExtracts();
            }
            return availableExtracts;
        }
    }

    /** @return 指定撤离点本局是否出现（按概率掷骰结果）。 */
    public boolean extractAvailable(String pointId) {
        return pointId != null && availableExtracts().contains(pointId);
    }

    /**
     * 本局该玩家实际可用且确实出现的撤离点：
     * （战局 {@code extract_points} × 本局概率掷骰结果）∩ 该玩家出生点的撤离点白名单。
     *
     * <p>35 期：出生点白名单为空 = 不限制，直接返回战局结果；玩家尚未分配出生点时也不限制。</p>
     */
    public List<String> allowedExtractsFor(UUID playerId) {
        List<String> base = raid.extractPoints();
        Set<String> rolled = availableExtracts();
        List<String> allowed;
        if (rolled.size() == base.size()) {
            allowed = base;
        } else {
            allowed = new ArrayList<>(base.size());
            for (String id : base) {
                if (rolled.contains(id)) {
                    allowed.add(id);
                }
            }
        }
        RaidDefinition.SpawnPoint spawn = playerId == null ? null : spawnPoints.get(playerId);
        if (spawn == null || !spawn.hasExtractWhitelist() || allowed.isEmpty()) {
            return allowed;
        }
        List<String> out = new ArrayList<>(Math.min(allowed.size(), spawn.extractPoints().size()));
        for (String id : allowed) {
            if (spawn.extractPoints().contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    /** 对全部被引用的撤离点按概率掷骰；1.0 必出、0 必不出，其它值输出 [0,1)。 */
    private Set<String> rollAvailableExtracts() {
        Set<String> candidates = new LinkedHashSet<>(raid.extractPoints());
        Set<String> out = new LinkedHashSet<>();
        int index = 0;
        for (String id : candidates) {
            double probability = raid.extractProbability(id);
            if (probability >= 1.0D) {
                out.add(id);
            } else if (probability > 0.0D) {
                Random random = new Random(SpawnAllocator.mixSeed(roundSeedMs)
                        + id.hashCode() * 0x9E3779B97F4A7C15L + index * 31L);
                if (random.nextDouble() < probability) {
                    out.add(id);
                }
            }
            index++;
        }
        return Collections.unmodifiableSet(out);
    }

    // ------------------------------------------------------------------ 事件 / 重置

    /**
     * 对局结束（超时结算、被打断、清场）时由服务端调用：清空队伍与出生点缓存，
     * 复用 W1 的 ENDED 终态（tick 不再推进阶段）。
     *
     * @param nowMs 当前时间（毫秒时间戳）
     */
    public void finish(long nowMs) {
        forceStop(nowMs); // 首次调用进入 ENDED，后续调用在 ENDED 为无操作
    }

    /**
     * 重置为可复用状态：在 W1 复位的基础上清掉 raid 专属缓存（队伍/重入次数/出生点/无敌期）。
     *
     * @param nowMs 当前时间（毫秒时间戳）
     */
    @Override
    public synchronized void reset(long nowMs) {
        super.reset(nowMs);
        clearTeams();
        rejoinCounts.clear();
        spawnPoints.clear();
        lastDeathAtMs.clear();
        invulnerable = false;
        invulnerableUntilMs = 0L;
        // B11：重置也是一局的结束，下一局必须换种子。
        roundSeedMs = nowMs;
        availableExtracts = null;
    }

    // ------------------------------------------------------------------ 内部工具

    /** @return {@code team} 配置；W2-A 未给时用缺省值。 */
    private RaidDefinition.TeamSettings teamSettings() {
        RaidDefinition.TeamSettings settings = raid.team();
        return settings != null ? settings : DEFAULT_TEAM;
    }

    /** @return {@code mid_join} 配置；W2-A 未给时关闭。 */
    private RaidDefinition.MidJoin midJoinRules() {
        RaidDefinition.MidJoin rules = raid.midJoin();
        return rules != null ? rules : CLOSED_MID_JOIN;
    }

    /** @return {@code death_rejoin} 配置；W2-A 未给时关闭。 */
    private RaidDefinition.DeathRejoin deathRejoinRules() {
        RaidDefinition.DeathRejoin rules = raid.deathRejoin();
        return rules != null ? rules : NO_DEATH_REJOIN;
    }

    /** @return {@code base + delta}，溢出时饱和到 {@link Long#MAX_VALUE}。 */
    private static long safeAdd(long base, long delta) {
        long sum = base + delta;
        return sum < base ? Long.MAX_VALUE : sum;
    }
}
