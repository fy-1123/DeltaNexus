package com.deltanexus.system.match.bomb;

import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchPlayerView;
import com.deltanexus.system.match.core.MatchType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 爆破模式对局实例（0.6.0Beta W4-B）。
 *
 * <p>继承 {@link MatchInstance} 的<b>大厅阶段</b>（IDLE → QUEUED → PREPARING → RUNNING →
 * SETTLING → ENDED），把<b>回合内</b>的玩法交给 {@link BombRoundState}。这样拆成两层：
 * 基类只关心「凑人/准备/开局/收尾」，本类关心「准备期/战斗期/下包/拆包/回合结算/比分」，
 * 纯回合逻辑可在 GameTest 里用固定时间戳精确驱动。</p>
 *
 * <p>关键设计：
 * <ul>
 *   <li><b>整场预算</b>：基类 {@code RUNNING → SETTLING} 由 {@link #durationMs()} 控制，
 *       本类返回「回合上限 × 单回合最长耗时」的宽松预算，实际结束由本类的比分/回合上限
 *       判定（{@link #finishMatch(long)} → {@code forceStop}）驱动，避免基类提前收尾。</li>
 *   <li><b>独立经济</b>：使用 {@link BombEconomy}（对局内 match_money），与模组货币无关，
 *       战局结束销毁。</li>
 *   <li><b>事件/指令缓冲</b>：玩法事件进 {@link #drainEvents()}，钩子指令进
 *       {@link #drainHookCommands()}，由上层（W4-C/W4-D 或指令层）每 tick 取走，
 *       避免在本类里直接发包或执行指令。</li>
 *   <li><b>时间</b>：所有推进都用传入的 {@code nowMs}；无参重载使用
 *       {@link #lastKnownMs()}（最近一次 tick 时间），绝不在本类里读系统时钟。</li>
 * </ul>
 *
 * <p>线程模型：公开方法基本都 synchronized（与基类 tick 同锁）；内部集合用并发容器兜底。</p>
 */
public class BombMatchInstance extends MatchInstance {

    /** 基类 PREPARING 阶段的最短时长（与 match/core 默认一致）。 */
    public static final long MIN_PREPARE_MS = 3_000L;
    /** 回合结束后到下一回合开始的过渡时长。 */
    public static final long ROUND_END_HOLD_MS = 3_000L;
    /** 整场结束后的收尾时长。 */
    public static final long SETTLE_MS = 5_000L;

    /** 强类型对局定义。 */
    private final BombDefinition bomb;
    /** 对局内独立经济。 */
    private final BombEconomy economy;

    /** 玩家 → 队伍。 */
    private final Map<UUID, BombTeam> teams = new ConcurrentHashMap<>();
    /** 本回合已死亡的玩家。 */
    private final Set<UUID> dead = ConcurrentHashMap.newKeySet();
    /** 待上层取走的玩法事件。 */
    private final Deque<BombEvent> events = new ArrayDeque<>();
    /** 待上层取走的钩子指令（原始模板，不做占位符渲染）。 */
    private final Deque<String> hookCommands = new ArrayDeque<>();

    /** 当前回合状态；整场开始前为 null。 */
    private BombRoundState round;
    /** 攻方得分。 */
    private int attackerScore;
    /** 守方得分。 */
    private int defenderScore;
    /** 下一回合开始时间戳；0 表示无需等待。 */
    private long nextRoundAtMs;
    /** 本回合是否已结算（防止重复加分/发奖）。 */
    private boolean roundEndResolved;
    /** 整场是否已结束。 */
    private boolean matchOver;
    /** MATCH_END 事件是否已发出。 */
    private boolean matchEndEmitted;
    /** 最近一次拆包采样玩家（用于自动计算 dt）。 */
    private UUID defuseLastPlayer;
    /** 最近一次拆包采样时间戳（毫秒）。 */
    private long defuseLastAtMs;

    /**
     * @param definition 爆破对局定义（不能为 null，由基类校验）
     * @param nowMs      创建时间戳（毫秒）
     */
    public BombMatchInstance(BombDefinition definition, long nowMs) {
        super(definition, nowMs);
        this.bomb = definition;
        this.economy = new BombEconomy(definition.economy());
    }

    // ------------------------------------------------------------------ 基类钩子

    @Override
    public MatchType type() {
        return MatchType.BOMB;
    }

    /** @return 强类型对局定义。 */
    public BombDefinition bomb() {
        return bomb;
    }

    @Override
    protected long durationMs() {
        // 整场宽松预算：回合上限 ×（准备 + 额外购买 + 回合 + 过渡余量）。
        BombDefinition.Rounds rounds = bomb.rounds();
        int maxRounds = rounds == null ? 24 : Math.max(1, rounds.maxRounds());
        long perRoundSeconds = (long) bomb.prepSeconds() + bomb.extraBuySeconds()
                + bomb.roundSeconds() + 10L;
        return saturatingMillis(saturatingMultiply(perRoundSeconds, maxRounds));
    }

    @Override
    protected long prepareDurationMs() {
        return Math.max(MIN_PREPARE_MS, (long) bomb.queueMinWaitSeconds() * 1_000L);
    }

    @Override
    protected long settleDurationMs() {
        return SETTLE_MS;
    }

    @Override
    public long minValue() {
        return 0L;
    }

    @Override
    public long maxValue() {
        return Long.MAX_VALUE;
    }

    @Override
    protected void onPhaseChanged(MatchPhase from, MatchPhase to, long nowMs) {
        switch (to) {
            case QUEUED -> assignTeams();
            case RUNNING -> ensureStarted(nowMs);
            case SETTLING -> {
                if (!matchOver) {
                    finishMatch(nowMs);
                }
            }
            case ENDED -> finalizeEnded(nowMs);
            default -> {
                // IDLE/PREPARING 无需额外处理。
            }
        }
    }

    @Override
    protected void onTick(long nowMs) {
        MatchPhase phase = phase();
        if (phase == MatchPhase.ENDED) {
            finalizeEnded(nowMs);
            return;
        }
        if (phase == MatchPhase.PREPARING) {
            assignTeams();
            return;
        }
        if (phase == MatchPhase.RUNNING || phase == MatchPhase.SETTLING) {
            ensureStarted(nowMs);
            if (!matchOver) {
                refreshRound(nowMs);
            }
        }
    }

    // ------------------------------------------------------------------ 回合推进

    /** 首次进入 RUNNING 时初始化第一回合。 */
    private void ensureStarted(long nowMs) {
        if (round != null || matchOver || playerCount() <= 0) {
            return;
        }
        assignTeams();
        round = new BombRoundState(0, nowMs);
        startRound(nowMs, 1);
    }

    /** 开始一个新回合（第 1 回合也走这里）。 */
    private void startRound(long nowMs, int roundNumber) {
        round.resetForNextRound(nowMs, roundNumber, bomb.prepSeconds(), bomb.extraBuySeconds());
        dead.clear();
        defuseLastPlayer = null;
        defuseLastAtMs = 0L;
        economy.registerPlayers(playersView().keySet());
        if (roundNumber > 1) {
            // 首回合只发初始金钱，之后每回合发底薪（CS 规则）。
            economy.resetRound();
        }
        roundEndResolved = false;
        nextRoundAtMs = 0L;
        emit(BombEvent.roundStart(roundNumber));
        hookCommands.addAll(hooksForRoundStart());
    }

    /** 推进当前回合计时与回合间过渡。 */
    private void refreshRound(long nowMs) {
        if (round == null) {
            return;
        }
        boolean changed = round.tick(nowMs, bomb.roundSeconds(), bomb.c4FuseSeconds());
        if (changed) {
            switch (round.phase()) {
                case ROUND -> onRoundStarted();
                case ROUND_END -> onRoundEnded(nowMs);
                case MATCH_END -> {
                    // 由本类主动切换，无需额外处理。
                }
                default -> {
                    // PREP 等无需处理。
                }
            }
        }
        if (round.phase() == BombRoundPhase.ROUND_END && roundEndResolved && nowMs >= nextRoundAtMs) {
            startRound(nowMs, roundNumber() + 1);
        }
    }

    /** 从准备期进入战斗期：清空本回合死亡名单。 */
    private void onRoundStarted() {
        dead.clear();
        defuseLastPlayer = null;
        defuseLastAtMs = 0L;
    }

    /** 回合结算（只执行一次）：加分、发奖、判断整场是否结束、安排下一回合。 */
    private void onRoundEnded(long nowMs) {
        if (round == null || round.phase() != BombRoundPhase.ROUND_END || roundEndResolved) {
            return;
        }
        roundEndResolved = true;
        BombTeam winner = round.winner();
        if (winner == BombTeam.ATTACKER) {
            attackerScore++;
        } else if (winner == BombTeam.DEFENDER) {
            defenderScore++;
        }
        // C4 相关的回合结束要先补发「爆炸」事件，W4-C 的 BombService 靠它触发真实爆炸表现
        // （之前只在 defuseStep 里发 DEFUSED，EXPLODED 一直缺失，GameTest 抓到过）。
        if (BombRoundState.REASON_EXPLODED.equals(round.endReasonKey())) {
            emit(BombEvent.exploded(round.plantX(), round.plantY(), round.plantZ()));
        }
        emit(BombEvent.roundEnd(winner, round.endReasonKey()));
        if (BombRoundState.REASON_ELIMINATED.equals(round.endReasonKey()) && winner != null) {
            int reward = economy.teamWipeReward();
            if (reward > 0) {
                for (UUID member : teamMembers(winner)) {
                    if (!dead.contains(member)) {
                        economy.add(member, reward);
                    }
                }
            }
        }
        if (matchShouldEnd()) {
            finishMatch(nowMs);
        } else {
            nextRoundAtMs = nowMs + ROUND_END_HOLD_MS;
        }
    }

    /** @return 是否达到比分/回合上限。 */
    private boolean matchShouldEnd() {
        BombDefinition.Rounds rounds = bomb.rounds();
        int winScore = rounds == null ? 13 : Math.max(1, rounds.winScore());
        int maxRounds = rounds == null ? 24 : Math.max(1, rounds.maxRounds());
        return attackerScore >= winScore || defenderScore >= winScore
                || roundNumber() >= maxRounds;
    }

    /** 整场结束：写 MATCH_END、发事件与钩子、强制把基类推进 ENDED。 */
    private void finishMatch(long nowMs) {
        if (matchOver) {
            return;
        }
        matchOver = true;
        BombTeam winner = matchWinner();
        if (round != null) {
            round.toMatchEnd(nowMs, winner);
        }
        if (!matchEndEmitted) {
            matchEndEmitted = true;
            emit(BombEvent.matchEnd(winner));
            hookCommands.addAll(hooksForMatchEnd());
        }
        forceStop(nowMs);
    }

    /** 基类进入 ENDED 时的兜底收尾（外部 forceStop / 时间预算耗尽）。 */
    private void finalizeEnded(long nowMs) {
        if (!matchOver) {
            matchOver = true;
            BombTeam winner = matchWinner();
            if (round != null && round.phase() != BombRoundPhase.MATCH_END) {
                round.toMatchEnd(nowMs, winner);
            }
            if (!matchEndEmitted) {
                matchEndEmitted = true;
                emit(BombEvent.matchEnd(winner));
                hookCommands.addAll(hooksForMatchEnd());
            }
        }
    }

    /** @return 最终胜方；比分相同返回 null（平局）。 */
    private BombTeam matchWinner() {
        if (attackerScore > defenderScore) {
            return BombTeam.ATTACKER;
        }
        if (defenderScore > attackerScore) {
            return BombTeam.DEFENDER;
        }
        return null;
    }

    // ------------------------------------------------------------------ 队伍

    /**
     * 队伍分配：保留已有分配，清理已离局玩家，新玩家进人少的一队（并列进攻方）。
     * 已 ENDED 不再分配。
     */
    private void assignTeams() {
        if (phase() == MatchPhase.ENDED) {
            return;
        }
        Map<UUID, BombTeam> next = new LinkedHashMap<>();
        for (Map.Entry<UUID, BombTeam> entry : teams.entrySet()) {
            if (playersView().containsKey(entry.getKey()) && entry.getValue() != null) {
                next.put(entry.getKey(), entry.getValue());
            }
        }
        teams.clear();
        teams.putAll(next);
        for (UUID playerId : playersView().keySet()) {
            if (teams.containsKey(playerId)) {
                continue;
            }
            int attackers = countTeam(BombTeam.ATTACKER);
            int defenders = countTeam(BombTeam.DEFENDER);
            BombTeam team = defenders < attackers ? BombTeam.DEFENDER : BombTeam.ATTACKER;
            teams.put(playerId, team);
        }
        for (Map.Entry<UUID, BombTeam> entry : teams.entrySet()) {
            MatchPlayerView view = player(entry.getKey());
            if (view != null) {
                view.setTeamId(entry.getValue().id());
            }
        }
    }

    /** @return 玩家所属队伍；不在局/未分配返回 null。 */
    public BombTeam teamOf(UUID player) {
        return player == null ? null : teams.get(player);
    }

    /** @return 队伍当前成员（按 UUID 字符串排序，只含仍在局玩家）。 */
    public List<UUID> teamMembers(BombTeam team) {
        if (team == null) {
            return List.of();
        }
        List<UUID> members = new ArrayList<>();
        for (Map.Entry<UUID, BombTeam> entry : teams.entrySet()) {
            if (entry.getValue() == team && playersView().containsKey(entry.getKey())) {
                members.add(entry.getKey());
            }
        }
        members.sort(Comparator.comparing(UUID::toString));
        return List.copyOf(members);
    }

    /** @return 队伍存活人数。 */
    public int aliveCount(BombTeam team) {
        if (team == null) {
            return 0;
        }
        int alive = 0;
        for (UUID member : teamMembers(team)) {
            if (!dead.contains(member)) {
                alive++;
            }
        }
        return alive;
    }

    /** @return 队伍分配快照。 */
    public Map<UUID, BombTeam> teamsView() {
        return Map.copyOf(teams);
    }

    /** @return 是否存活（不在局/已死亡均 false）。 */
    public boolean isAlive(UUID player) {
        return player != null && teams.containsKey(player) && !dead.contains(player);
    }

    /** @return 是否已死亡。 */
    public boolean isDead(UUID player) {
        return player != null && dead.contains(player);
    }

    // ------------------------------------------------------------------ 击杀 / 死亡

    /**
     * 标记玩家死亡：累加死亡数，并检查是否有一方全灭。
     *
     * @param player 玩家 UUID（null/不在局/已死亡均无操作）
     */
    public synchronized void markDead(UUID player) {
        markDead(player, lastKnownMs());
    }

    /** {@link #markDead(UUID)} 的显式时间重载。 */
    public synchronized void markDead(UUID player, long nowMs) {
        if (player == null || !playersView().containsKey(player)) {
            return;
        }
        if (!dead.add(player)) {
            return;
        }
        MatchPlayerView view = player(player);
        if (view != null) {
            view.incrementDeathCount();
        }
        checkElimination(nowMs);
    }

    /**
     * 记录一次跨队击杀：发放击杀奖励并标记受害者死亡。
     *
     * @param killer 击杀者 UUID
     * @param victim 受害者 UUID
     * @return 实际发放的击杀奖励；同队/不在局/非法返回 0
     */
    public synchronized int recordKill(UUID killer, UUID victim) {
        if (killer == null || victim == null || killer.equals(victim)) {
            return 0;
        }
        BombTeam killerTeam = teamOf(killer);
        BombTeam victimTeam = teamOf(victim);
        if (killerTeam == null || victimTeam == null || killerTeam == victimTeam) {
            return 0;
        }
        int reward = economy.killReward();
        economy.add(killer, reward);
        economy.addKill(killer);
        emit(BombEvent.kill(killer, victim, reward));
        markDead(victim, lastKnownMs());
        return reward;
    }

    /** 检查是否有一方全灭；两队都有人才判定。 */
    private void checkElimination(long nowMs) {
        if (round == null || !round.phase().isCombating()) {
            return;
        }
        if (teamMembers(BombTeam.ATTACKER).isEmpty() || teamMembers(BombTeam.DEFENDER).isEmpty()) {
            return;
        }
        int attackers = aliveCount(BombTeam.ATTACKER);
        int defenders = aliveCount(BombTeam.DEFENDER);
        if (attackers > 0 && defenders > 0) {
            return;
        }
        BombTeam winner = attackers == 0 && defenders == 0 ? BombTeam.DEFENDER
                : (attackers == 0 ? BombTeam.DEFENDER : BombTeam.ATTACKER);
        round.endRound(nowMs, winner, BombRoundState.REASON_ELIMINATED);
        onRoundEnded(nowMs);
    }

    // ------------------------------------------------------------------ C4 下包 / 拆包

    /**
     * 下包（使用最近一次已知时间）。
     *
     * @return 是否成功安装
     */
    public synchronized boolean plant(UUID player, double x, double y, double z) {
        return plant(player, x, y, z, lastKnownMs());
    }

    /**
     * 下包：仅攻方存活玩家、战斗阶段且未下包时生效。
     *
     * @param player 下包者
     * @param x          安装点 X
     * @param y          安装点 Y
     * @param z          安装点 Z
     * @param nowMs      当前时间戳
     * @return 是否成功安装
     */
    public synchronized boolean plant(UUID player, double x, double y, double z, long nowMs) {
        if (round == null || !round.plantWindowOpen()) {
            return false;
        }
        if (teamOf(player) != BombTeam.ATTACKER || !isAlive(player)) {
            return false;
        }
        round.plant(nowMs, x, y, z, player, bomb.c4FuseSeconds());
        int reward = economy.plantReward();
        if (reward > 0) {
            economy.add(player, reward);
        }
        emit(BombEvent.planted(x, y, z));
        hookCommands.addAll(hooksForPlant());
        return true;
    }

    /**
     * 拆包推进（自动按两次调用间隔计算 dt；首次调用只采样，不推进）。
     *
     * @param player    拆包玩家
     * @param hasPliers 是否持有钳子
     */
    public synchronized void defuseTick(UUID player, boolean hasPliers) {
        if (player == null) {
            return;
        }
        long nowMs = lastKnownMs();
        if (!player.equals(defuseLastPlayer)) {
            defuseLastPlayer = player;
            defuseLastAtMs = nowMs;
            return;
        }
        double dtSeconds = Math.min(2.0, Math.max(0.0, (nowMs - defuseLastAtMs) / 1_000.0));
        defuseLastAtMs = nowMs;
        if (dtSeconds <= 0.0) {
            return;
        }
        defuseStep(player, hasPliers, nowMs, dtSeconds);
    }

    /**
     * 拆包推进（显式时间戳重载；两次调用间隔即 dt，换人自动重置进度）。
     *
     * @param player    拆包玩家
     * @param nowMs     当前时间戳
     * @param hasPliers 是否持有钳子
     * @return 是否拆包完成
     */
    public synchronized boolean defuseTick(UUID player, long nowMs, boolean hasPliers) {
        if (player == null) {
            return false;
        }
        if (!player.equals(defuseLastPlayer)) {
            defuseLastPlayer = player;
            defuseLastAtMs = nowMs;
            return false;
        }
        double dtSeconds = Math.min(2.0, Math.max(0.0, (nowMs - defuseLastAtMs) / 1_000.0));
        defuseLastAtMs = nowMs;
        if (dtSeconds <= 0.0) {
            return false;
        }
        return defuseStep(player, hasPliers, nowMs, dtSeconds);
    }

    /**
     * 拆包推进（显式 dt，测试/外部驱动用）。
     *
     * @param player      拆包玩家
     * @param hasPliers   是否持有钳子（决定所需秒数）
     * @param nowMs       当前时间戳
     * @param dtSeconds   本次推进秒数
     * @return 是否拆包完成
     */
    public synchronized boolean defuseStep(UUID player, boolean hasPliers, long nowMs,
                                            double dtSeconds) {
        if (player == null || round == null || round.phase() != BombRoundPhase.BOMB_PLANTED) {
            return false;
        }
        if (teamOf(player) != BombTeam.DEFENDER || !isAlive(player)) {
            return false;
        }
        double neededSeconds = hasPliers ? bomb.defusePliersSeconds() : bomb.defuseSeconds();
        boolean done = round.defuseTick(nowMs, player, hasPliers, neededSeconds, dtSeconds);
        if (done) {
            int reward = economy.defuseReward();
            if (reward > 0) {
                economy.add(player, reward);
            }
            emit(BombEvent.defused(player));
            hookCommands.addAll(hooksForDefuse());
            onRoundEnded(nowMs);
        }
        return done;
    }

    /**
     * 中断拆包（松手/被击杀/移动）。
     *
     * @param player 玩家 UUID（null 也允许，直接清全局拆包进度）
     */
    public synchronized void interruptDefuse(UUID player) {
        if (round != null) {
            round.resetDefuse();
        }
        defuseLastPlayer = null;
        defuseLastAtMs = 0L;
    }

    // ------------------------------------------------------------------ 查询

    /** @return 当前回合阶段；整场未开始返回 {@link BombRoundPhase#WAITING}。 */
    public BombRoundPhase roundPhase() {
        return round == null ? BombRoundPhase.WAITING : round.phase();
    }

    /** @return 当前回合号（未开始返回 0）。 */
    public int roundNumber() {
        return round == null ? 0 : round.round();
    }

    /** @return 当前回合状态；未开始返回 null。 */
    public BombRoundState roundState() {
        return round;
    }

    /** @return 攻方得分。 */
    public int attackerScore() {
        return attackerScore;
    }

    /** @return 守方得分。 */
    public int defenderScore() {
        return defenderScore;
    }

    /** @return 整场是否已结束。 */
    public boolean matchOver() {
        return matchOver;
    }

    /**
     * 回合内剩余秒数（准备/战斗/C4 倒计时）。
     *
     * <p>注意：基类 {@code secondsLeft(long)} 是 final 且语义为「整场预算剩余」，
     * 爆破的倒计时请改用本方法。</p>
     *
     * @param nowMs 当前时间戳
     * @return 剩余秒数；无回合返回 0
     */
    public int roundSecondsLeft(long nowMs) {
        return round == null ? 0 : round.secondsLeft(nowMs);
    }

    /**
     * 当前是否处于可购买窗口（准备期）。
     *
     * @param nowMs 当前时间戳
     * @return 是否可购买
     */
    public boolean buyable(long nowMs) {
        return round != null && round.phase() == BombRoundPhase.PREP;
    }

    /** @return 对局经济。 */
    public BombEconomy economy() {
        return economy;
    }

    /** @return 玩家余额；不在局也按经济规则返回。 */
    public int money(UUID player) {
        return economy.money(player);
    }

    /** 加钱（转交 {@link BombEconomy#add(UUID, int)}）。 */
    public int addMoney(UUID player, int amount) {
        return economy.add(player, amount);
    }

    // ------------------------------------------------------------------ 事件 / 钩子

    /**
     * @return 取走自上次调用以来累积的玩法事件（按发生顺序）
     */
    public synchronized List<BombEvent> drainEvents() {
        if (events.isEmpty()) {
            return List.of();
        }
        List<BombEvent> drained = new ArrayList<>(events);
        events.clear();
        return List.copyOf(drained);
    }

    /**
     * @return 取走累积的钩子指令（原始模板，占位符未渲染）
     */
    public synchronized List<String> drainHookCommands() {
        if (hookCommands.isEmpty()) {
            return List.of();
        }
        List<String> drained = new ArrayList<>(hookCommands);
        hookCommands.clear();
        return List.copyOf(drained);
    }

    /** @return 回合开始钩子指令模板。 */
    public List<String> hooksForRoundStart() {
        return safeHooks(bomb.hooks() == null ? null : bomb.hooks().onRoundStart());
    }

    /** @return 下包钩子指令模板。 */
    public List<String> hooksForPlant() {
        return safeHooks(bomb.hooks() == null ? null : bomb.hooks().onPlant());
    }

    /** @return 拆包钩子指令模板。 */
    public List<String> hooksForDefuse() {
        return safeHooks(bomb.hooks() == null ? null : bomb.hooks().onDefuse());
    }

    /** @return 整场结束钩子指令模板。 */
    public List<String> hooksForMatchEnd() {
        return safeHooks(bomb.hooks() == null ? null : bomb.hooks().onMatchEnd());
    }

    private static List<String> safeHooks(List<String> hooks) {
        if (hooks == null || hooks.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>(hooks.size());
        for (String hook : hooks) {
            if (hook != null && !hook.isBlank()) {
                result.add(hook);
            }
        }
        return List.copyOf(result);
    }

    /** 入事件队列。 */
    private void emit(BombEvent event) {
        if (event != null) {
            events.addLast(event);
        }
    }

    // ------------------------------------------------------------------ 结束 / 重置

    /** 管理员/外部强制结束整场（走正常结算路径）。 */
    public void finish(long nowMs) {
        finishMatch(nowMs);
    }

    @Override
    public synchronized void reset(long nowMs) {
        super.reset(nowMs);
        teams.clear();
        dead.clear();
        events.clear();
        hookCommands.clear();
        round = null;
        attackerScore = 0;
        defenderScore = 0;
        nextRoundAtMs = 0L;
        roundEndResolved = false;
        matchOver = false;
        matchEndEmitted = false;
        defuseLastPlayer = null;
        defuseLastAtMs = 0L;
        economy.clear();
    }

    // ------------------------------------------------------------------ 内部工具

    /** @return 某队已分配人数（含已死亡）。 */
    private int countTeam(BombTeam team) {
        int count = 0;
        for (BombTeam value : teams.values()) {
            if (value == team) {
                count++;
            }
        }
        return count;
    }

    /** 秒 → 毫秒（饱和）。 */
    private static long saturatingMillis(long seconds) {
        if (seconds <= 0L) {
            return 0L;
        }
        if (seconds > Long.MAX_VALUE / 1_000L) {
            return Long.MAX_VALUE;
        }
        return seconds * 1_000L;
    }

    /** 饱和乘法。 */
    private static long saturatingMultiply(long left, long right) {
        long result = left * right;
        if (left != 0L && (result / left != right || result < 0L)) {
            return Long.MAX_VALUE;
        }
        return Math.max(0L, result);
    }

    @Override
    public String toString() {
        return "BombMatchInstance{id=" + id() + ", phase=" + phase() + ", round=" + roundNumber()
                + ", roundPhase=" + roundPhase() + ", score=" + attackerScore + ':' + defenderScore
                + '}';
    }
}
