package com.deltanexus.system.match.core;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 一场战局实例的状态机基类（纯逻辑，不直接依赖服务端世界实现）。
 *
 * <p>职责：玩家进出、准备状态、阶段流转、计时与快照生成。子类必须实现 {@link #type()}，
 * 可覆写 {@link #onTick(long)} / {@link #onPhaseChanged(MatchPhase, MatchPhase, long)}
 * 注入玩法（W2 的 Raid 规则），以及 {@link #minValue()} / {@link #maxValue()} /
 * {@link #prepareDurationMs()} / {@link #settleDurationMs()} 调整节奏与计分值。</p>
 *
 * <p>时间模型：所有时间都由外部 {@link #tick(long)} 驱动，本类<b>不</b>读系统时钟做业务判断
 * （构造器与无参 {@link #forceStop()} / {@link #reset()} 例外，仅用于日志时间戳与便捷调用）。
 * 这样 GameTest 可以用固定时间戳精确断言阶段推进，服务端只需在 ServerTickEvent 里调用
 * {@code MatchManager.tickAll(System.currentTimeMillis())}。</p>
 *
 * <p>阶段流转（tick 内自动推进）：IDLE → QUEUED（有人加入）→ PREPARING（人数达标且全员准备）
 * → RUNNING（准备倒计时结束）→ SETTLING（对局时长耗尽）→ ENDED（结算倒计时结束）。
 * 异常结束用 {@link #forceStop(long)} 直接进 ENDED；{@link #reset(long)} 清空玩家回 IDLE。</p>
 *
 * <p>线程模型：约定由服务端主线程驱动；{@code join/leave/setReady/tick/forceStop/reset}
 * 加 synchronized，以保证"人数检查 + 写入"原子。计时/阶段字段非 volatile，跨线程读取仅
 * 用于展示（快照生成），允许弱一致。{@code startedAtMs}/{@code endedAtMs} 以 0 表示"尚未开始/
 * 尚未结束"（真实毫秒时间戳不会为 0）。</p>
 */
public abstract class MatchInstance {

    /** 默认准备时长（毫秒）：全员准备后到正式开局的过渡窗口。 */
    public static final long DEFAULT_PREPARE_MS = 3_000L;
    /** 默认结算时长（毫秒）：对局结束到 ENDED 的过渡窗口。 */
    public static final long DEFAULT_SETTLE_MS = 5_000L;

    /** 本实例对应的定义（不可变，非 null）。 */
    protected final MatchDefinition definition;
    /** 实例创建时间戳（毫秒）。 */
    protected final long createdAtMs;
    /** 当前阶段（服务端主线程写；查询方法不加锁，读到的可能是"刚过期"的值）。 */
    protected MatchPhase phase = MatchPhase.IDLE;
    /** 最近一次阶段切换的时间戳（毫秒），准备/结算倒计时以此为基准。 */
    protected long phaseChangedAtMs;
    /** 进入 RUNNING 的时间戳；0 表示尚未开始。 */
    protected long startedAtMs;
    /** 进入 ENDED 的时间戳；0 表示尚未结束。 */
    protected long endedAtMs;
    /** 最近一次 tick/forceStop/reset 的时间戳，用于无参便捷方法与防御时间回拨。 */
    private long lastKnownMs;

    /** 玩家视图表；键为 UUID，值永不为 null。 */
    protected final Map<UUID, MatchPlayerView> players = new ConcurrentHashMap<>();

    /**
     * 便捷构造器：时间戳取 {@link System#currentTimeMillis()}。仅供生产代码使用，
     * 测试请用 {@link #MatchInstance(MatchDefinition, long)} 以固定时间点断言。
     *
     * @param definition 战局定义
     */
    protected MatchInstance(MatchDefinition definition) {
        this(definition, System.currentTimeMillis());
    }

    /**
     * @param definition 战局定义（不能为 null）
     * @param nowMs      实例创建时间戳（毫秒），同时作为初始阶段时间
     * @throws IllegalArgumentException definition 为 null 时
     */
    protected MatchInstance(MatchDefinition definition, long nowMs) {
        if (definition == null) {
            throw new IllegalArgumentException("战局定义不能为空");
        }
        this.definition = definition;
        this.createdAtMs = nowMs;
        this.phaseChangedAtMs = nowMs;
        this.lastKnownMs = nowMs;
    }

    // ------------------------------------------------------------------
    // 元数据
    // ------------------------------------------------------------------

    /** @return 玩法类型（子类实现；通常 {@code return definition.type();}）。 */
    public abstract MatchType type();

    /** @return 战局定义（不可变）。 */
    public final MatchDefinition definition() {
        return definition;
    }

    /** @return 实例 id（等同 {@code definition().id()}）。 */
    public final String id() {
        return definition.id();
    }

    /** @return 当前阶段。 */
    public final MatchPhase phase() {
        return phase;
    }

    /** @return 创建时间戳（毫秒）。 */
    public final long createdAtMs() {
        return createdAtMs;
    }

    /** @return 最近一次阶段切换时间戳（毫秒）。 */
    public final long phaseChangedAtMs() {
        return phaseChangedAtMs;
    }

    /** @return 最近一次被驱动的时间戳（毫秒）。 */
    public final long lastKnownMs() {
        return lastKnownMs;
    }

    // ------------------------------------------------------------------
    // 玩家
    // ------------------------------------------------------------------

    /** @return 当前人数。 */
    public final int playerCount() {
        return players.size();
    }

    /** @return 是否已满员。 */
    public final boolean isFull() {
        return players.size() >= Math.max(1, maxPlayers());
    }

    /** @return 人数上限（等同 {@code definition().maxPlayers()}）。 */
    public final int maxPlayers() {
        return definition.maxPlayers();
    }

    /** @return 开局最少人数（等同 {@code definition().minPlayers()}）。 */
    public final int minPlayers() {
        return definition.minPlayers();
    }

    /** @return 玩家视图的只读快照（按 UUID 无序）。 */
    public final Map<UUID, MatchPlayerView> playersView() {
        return Map.copyOf(players);
    }

    /**
     * @param uuid 玩家 UUID
     * @return 该玩家的视图；不在本局或 uuid 为 null 时返回 null
     */
    public final MatchPlayerView player(UUID uuid) {
        return uuid == null ? null : players.get(uuid);
    }

    /**
     * 玩家加入。仅 IDLE/QUEUED 阶段、未满员、未重复加入时成功；首次加入会把阶段从 IDLE 推到 QUEUED。
     *
     * @param uuid  玩家 UUID
     * @param nowMs 加入时间戳（写入 {@link MatchPlayerView#joinedAtMs()}）
     * @return 是否加入成功
     */
    public synchronized boolean join(UUID uuid, long nowMs) {
        if (uuid == null) {
            return false;
        }
        if (phase != MatchPhase.IDLE && phase != MatchPhase.QUEUED) {
            return false;
        }
        if (players.containsKey(uuid)) {
            return false;
        }
        if (players.size() >= Math.max(1, maxPlayers())) {
            return false;
        }
        players.put(uuid, new MatchPlayerView(uuid, id(), nowMs));
        MatchManager.indexPlayer(uuid, this);
        if (phase == MatchPhase.IDLE) {
            transition(MatchPhase.QUEUED, nowMs);
        }
        return true;
    }

    /**
     * 玩家离开。最后一名玩家离开且未 ENDED 时回到 IDLE；已 ENDED 的战局保持 ENDED，
     * 等待 {@link #reset(long)} 回收，避免结算信息被"最后一个人退出"抹掉。
     *
     * @param uuid 玩家 UUID
     * @return 是否确实移除了该玩家
     */
    public synchronized boolean leave(UUID uuid) {
        if (uuid == null) {
            return false;
        }
        if (players.remove(uuid) == null) {
            return false;
        }
        MatchManager.unindexPlayer(uuid);
        if (players.isEmpty() && phase != MatchPhase.ENDED) {
            startedAtMs = 0L;
            endedAtMs = 0L;
            transition(MatchPhase.IDLE, lastKnownMs);
        }
        return true;
    }

    /**
     * 设置准备状态。仅 IDLE/QUEUED/PREPARING 阶段允许（开局后准备状态无意义）。
     *
     * @param uuid  玩家 UUID
     * @param ready 是否已准备
     * @return 玩家在本局且阶段允许时返回 true；否则 false
     */
    public synchronized boolean setReady(UUID uuid, boolean ready) {
        if (uuid == null) {
            return false;
        }
        if (phase != MatchPhase.IDLE && phase != MatchPhase.QUEUED && phase != MatchPhase.PREPARING) {
            return false;
        }
        MatchPlayerView view = players.get(uuid);
        if (view == null) {
            return false;
        }
        view.setReady(ready);
        return true;
    }

    /** @return 是否全员已准备；空局返回 false（空局不算"全员就绪"）。 */
    public final boolean allReady() {
        if (players.isEmpty()) {
            return false;
        }
        for (MatchPlayerView view : players.values()) {
            if (!view.ready()) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------
    // 时间驱动
    // ------------------------------------------------------------------

    /**
     * 推进状态机。每服务端 tick 调用一次；时间回拨时按上次已知时间处理（不会让计时倒退）。
     *
     * @param nowMs 当前时间戳（毫秒）
     */
    public final synchronized void tick(long nowMs) {
        long t = nowMs < lastKnownMs ? lastKnownMs : nowMs;
        lastKnownMs = t;
        switch (phase) {
            case IDLE -> {
                if (!players.isEmpty()) {
                    transition(MatchPhase.QUEUED, t);
                }
            }
            case QUEUED -> {
                if (players.size() >= Math.max(1, minPlayers()) && allReady()) {
                    transition(MatchPhase.PREPARING, t);
                }
            }
            case PREPARING -> {
                // B13-C：多实例时地图是分帧复制过去的，光等够 prepareDurationMs 不够——
                // 地还没铺完就开 RUNNING，玩家会掉进虚空。worldReady() 默认恒 true，
                // 只有 VoidMatchWorldProvider 那条路径会真的拦住。
                if (t - phaseChangedAtMs >= prepareDurationMs() && worldReady()) {
                    transition(MatchPhase.RUNNING, t);
                }
            }
            case RUNNING -> {
                if (t - startedAtMs >= durationMs()) {
                    transition(MatchPhase.SETTLING, t);
                }
            }
            case SETTLING -> {
                if (t - phaseChangedAtMs >= settleDurationMs()) {
                    transition(MatchPhase.ENDED, t);
                }
            }
            case ENDED -> {
                // 终态，等待 reset/回收。
            }
        }
        onTick(t);
    }

    /**
     * 子类 tick 钩子（W2 在这里推进玩法逻辑，如缩圈、物资刷新）。
     * 默认空实现；此时阶段已推进完毕。
     *
     * @param nowMs 本 tick 的有效时间戳
     */
    protected void onTick(long nowMs) {
        // 默认无玩法逻辑。
    }

    /**
     * 世界是否已经准备好进入 RUNNING（B13-C）。
     *
     * <p>多实例开启时，{@code VoidMatchWorldProvider} 会把战局地图分帧复制到空维度里，
     * 一块 128×128×64 的地要好几秒。如果只按 {@link #prepareDurationMs()} 计时就切 RUNNING，
     * 玩家会被传送进还没铺好的虚空里。</p>
     *
     * <p>默认恒 true（固定世界路径不需要等），只有
     * {@link com.deltanexus.system.match.world.VoidMatchWorldProvider} 那条路径返回真实状态。</p>
     *
     * @return true = 可以进 RUNNING
     */
    protected boolean worldReady() {
        return true;
    }

    /**
     * 阶段切换钩子。默认空实现，W2 可据此下发提示、发奖、传送到大厅。
     * 注意：在 {@link #tick(long)} 的 synchronized 块内被调用，不要在这里做长时间阻塞操作。
     *
     * @param from  原阶段
     * @param to    新阶段
     * @param nowMs 切换时间戳
     */
    protected void onPhaseChanged(MatchPhase from, MatchPhase to, long nowMs) {
        // 默认无副作用。
    }

    // ------------------------------------------------------------------
    // 停止 / 重置
    // ------------------------------------------------------------------

    /** 便捷强制结束：使用最近一次已知时间。 */
    public final void forceStop() {
        forceStop(lastKnownMs);
    }

    /**
     * 强制结束（异常/管理员关停）：直接进入 ENDED；已 ENDED 时无操作。
     *
     * @param nowMs 结束时间戳
     */
    public final synchronized void forceStop(long nowMs) {
        if (phase == MatchPhase.ENDED) {
            return;
        }
        lastKnownMs = Math.max(lastKnownMs, nowMs);
        transition(MatchPhase.ENDED, nowMs);
    }

    /** 便捷重置：使用最近一次已知时间。 */
    public final void reset() {
        reset(lastKnownMs);
    }

    /**
     * 重置为 IDLE 并清空玩家（战局实例可复用）。不触发 {@link #onPhaseChanged}——
     * 这是"回收"而不是"阶段流转"，子类若需清理请覆写本方法并调用 super。
     *
     * @param nowMs 重置时间戳
     */
    public synchronized void reset(long nowMs) {
        MatchManager.unindexInstance(this);
        players.clear();
        startedAtMs = 0L;
        endedAtMs = 0L;
        phase = MatchPhase.IDLE;
        phaseChangedAtMs = nowMs;
        lastKnownMs = nowMs;
    }

    // ------------------------------------------------------------------
    // 计时查询
    // ------------------------------------------------------------------

    /**
     * @param nowMs 当前时间戳
     * @return 已进行的毫秒数（未开始为 0；ENDED 后固定为"开始→结束"的总时长）
     */
    public final long runningElapsedMs(long nowMs) {
        if (startedAtMs <= 0L) {
            return 0L;
        }
        long end;
        if (phase == MatchPhase.RUNNING) {
            end = Math.max(startedAtMs, nowMs);
        } else if (endedAtMs > 0L) {
            end = endedAtMs;
        } else {
            end = Math.max(startedAtMs, nowMs);
        }
        return Math.max(0L, end - startedAtMs);
    }

    /**
     * 剩余秒数（向上取整：剩 0.2 秒仍显示 1，只有到点才显示 0）。
     *
     * @param nowMs 当前时间戳
     * @return 剩余秒数；未开始显示整局时长，SETTLING/ENDED 为 0
     */
    public final int secondsLeft(long nowMs) {
        long remainingMs;
        switch (phase) {
            case RUNNING -> remainingMs = durationMs() - Math.max(0L, nowMs - startedAtMs);
            case SETTLING, ENDED -> remainingMs = 0L;
            default -> remainingMs = durationMs();
        }
        if (remainingMs <= 0L) {
            return 0;
        }
        long seconds = (remainingMs + 999L) / 1_000L;
        return (int) Math.min(Integer.MAX_VALUE, seconds);
    }

    /**
     * 距离「开局」还有几秒（B10e，用户 m06619「开局倒计时要有提示」）。
     *
     * <p><b>纯函数</b>，不碰任何 Minecraft 类型，GameTest 能直接对全枚举断言。</p>
     *
     * <ul>
     *   <li>{@code PREPARING} —— 准备阶段倒计时（{@code phaseChangedAtMs} 到
     *       {@code phaseChangedAtMs + prepareDurationMs()}）；</li>
     *   <li>{@code IDLE} / {@code QUEUED} —— 还没开始准备，返回 {@code -1}（语义是「没有确定的开局时间」，
     *       调用方显示「等待玩家准备」而不是一个假的倒计时）；</li>
     *   <li>{@code RUNNING} 及之后 —— {@code 0}（已经开局 / 已结束，没有「距离开局」这回事）。</li>
     * </ul>
     *
     * @param phase            当前阶段（null 视为 IDLE）
     * @param nowMs            当前时间戳
     * @param phaseChangedAtMs 进入当前阶段的时间戳
     * @param prepareMs        准备阶段总时长（毫秒）
     * @return 剩余秒数（≥0）；{@code -1} = 尚未进入可倒计时阶段
     */
    public static int secondsToStart(MatchPhase phase, long nowMs, long phaseChangedAtMs, long prepareMs) {
        if (phase != MatchPhase.PREPARING) {
            return phase == null || phase == MatchPhase.IDLE || phase == MatchPhase.QUEUED ? -1 : 0;
        }
        long total = Math.max(0L, prepareMs);
        long elapsed = Math.max(0L, nowMs - Math.max(0L, phaseChangedAtMs));
        long remain = total - elapsed;
        if (remain <= 0L) {
            return 0;
        }
        long seconds = (remain + 999L) / 1_000L;
        return (int) Math.min(Integer.MAX_VALUE, seconds);
    }

    /**
     * 本实例当前距离开局的秒数（{@link #secondsToStart} 的实例版本）。
     *
     * @param nowMs 当前时间戳
     * @return 剩余秒数（≥0）；{@code -1} = 尚未进入准备阶段
     */
    public final int secondsToStart(long nowMs) {
        return secondsToStart(phase, nowMs, phaseChangedAtMs, prepareDurationMs());
    }

    // ------------------------------------------------------------------
    // 快照
    // ------------------------------------------------------------------

    /**
     * 生成列表条目快照。
     *
     * @param maxPlayers  展示用人数上限（调用方决定，便于大厅显示定义值而非实例值）
     * @param secondsLeft 剩余秒数
     * @return 快照
     */
    public final MatchSummary summary(int maxPlayers, int secondsLeft) {
        return new MatchSummary(
                id(),
                type(),
                phase(),
                playerCount(),
                Math.max(0, maxPlayers),
                Math.max(0, secondsLeft),
                minValue(),
                maxValue());
    }

    /**
     * 生成当前时刻的完整快照：人数上限取定义值，剩余秒数按当前阶段计算。
     *
     * @param nowMs 当前时间戳
     * @return 快照
     */
    public final MatchSummary currentSummary(long nowMs) {
        return summary(maxPlayers(), secondsLeft(nowMs));
    }

    // ------------------------------------------------------------------
    // 子类可覆写的节奏/计分配置
    // ------------------------------------------------------------------

    /** @return 一局时长（毫秒），默认取定义值。 */
    protected long durationMs() {
        long seconds = Math.max(1L, definition.durationSeconds());
        return seconds > Long.MAX_VALUE / 1_000L ? Long.MAX_VALUE : seconds * 1_000L;
    }

    /** @return 准备时长（毫秒），默认 {@link #DEFAULT_PREPARE_MS}。 */
    protected long prepareDurationMs() {
        return DEFAULT_PREPARE_MS;
    }

    /** @return 结算时长（毫秒），默认 {@link #DEFAULT_SETTLE_MS}。 */
    protected long settleDurationMs() {
        return DEFAULT_SETTLE_MS;
    }

    /** @return 快照里的最小经济/分值（W2 覆写；W1 恒为 0）。 */
    protected long minValue() {
        return 0L;
    }

    /** @return 快照里的最大经济/分值（W2 覆写；W1 恒为 0）。 */
    protected long maxValue() {
        return 0L;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /**
     * 切换阶段并记录时间戳、触发 {@link #onPhaseChanged}。相同阶段/ null 时无操作。
     *
     * @param next  目标阶段
     * @param nowMs 切换时间戳
     */
    protected void transition(MatchPhase next, long nowMs) {
        if (next == null || next == phase) {
            return;
        }
        MatchPhase previous = phase;
        phase = next;
        phaseChangedAtMs = nowMs;
        if (next == MatchPhase.RUNNING) {
            startedAtMs = nowMs;
        } else if (next == MatchPhase.ENDED) {
            endedAtMs = nowMs;
        }
        onPhaseChanged(previous, next, nowMs);
    }
}
