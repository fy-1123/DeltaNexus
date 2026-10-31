package com.deltanexus.system.match.raid;

/**
 * 单个战局的刷兵排期器（0.6.0Beta W12，纯逻辑、无任何 Minecraft 依赖）。
 *
 * <p>把 {@link RaidDefinition.SpawnerSettings} 翻译成「这一 tick 该触发几轮刷兵」：</p>
 * <ul>
 *   <li>战局进入 {@code RUNNING} 后第 {@code start_seconds} 秒首次触发（{@code start_seconds=0} 即立刻）；</li>
 *   <li>{@code interval_seconds > 0} 时按该间隔循环，{@code interval_seconds = 0} 时只刷一次；</li>
 *   <li>战局离开 {@code RUNNING}（结算/结束/被强制停止）后进入终态 {@link #stopped()}，不再触发；</li>
 *   <li>单次 {@link #advance} 最多返回 {@link #MAX_ROUNDS_PER_ADVANCE} 轮，超出部分记为
 *       {@link #roundsSkipped()} 直接跳过——服务器卡顿后不补刷，避免一次性刷爆。</li>
 * </ul>
 *
 * <p>本类<b>不</b>关心维度、点位、刷怪算法：真正的生成由 {@link RaidSpawnerDriver} 交给
 * {@code SpawnerService} 完成，因此可以脱离服务端做单元级验证（GameTest 里只校验排期）。</p>
 *
 * <p>线程模型：非线程安全，只在服务端主线程（{@code ServerTickEvent}）驱动。</p>
 */
public final class RaidSpawnerSession {

    /** 单次 {@link #advance} 最多触发的轮数（卡顿后不补刷的上限）。 */
    public static final int MAX_ROUNDS_PER_ADVANCE = 4;

    private final RaidDefinition.SpawnerSettings settings;

    /** 是否已排好首次触发时间（首次 {@code advance} 时按 {@code start_seconds} 初始化）。 */
    private boolean scheduled;

    /** 终态：战局不再处于 RUNNING，或配置本身未启用。 */
    private boolean stopped;

    private int roundsFired;
    private int roundsSkipped;

    /** 下一次触发对应的「战局已运行秒数」；{@link Long#MAX_VALUE} 表示不再触发。 */
    private long nextDueSeconds = Long.MAX_VALUE;

    /**
     * @param settings 战局刷兵配置（不可变；null 时按 {@link RaidDefinition#NO_SPAWNER} 处理）
     */
    public RaidSpawnerSession(RaidDefinition.SpawnerSettings settings) {
        this.settings = settings == null ? RaidDefinition.NO_SPAWNER : settings;
        if (!this.settings.active()) {
            // 未启用 = 从出生就是终态；驱动本就不会创建会话，这里只是防御
            this.stopped = true;
        }
    }

    /** @return 本会话使用的配置。 */
    public RaidDefinition.SpawnerSettings settings() {
        return settings;
    }

    /** @return 已触发的轮数。 */
    public int roundsFired() {
        return roundsFired;
    }

    /** @return 因超过单次轮数上限而被跳过的轮数（卡顿保护）。 */
    public int roundsSkipped() {
        return roundsSkipped;
    }

    /** @return 是否已停止（战局不再 RUNNING / 未启用 / 被显式 {@link #stop()}）。 */
    public boolean stopped() {
        return stopped;
    }

    /** @return 是否还会继续刷兵（未停止且配置启用）。 */
    public boolean active() {
        return !stopped && settings.active();
    }

    /**
     * @return 下一次触发对应的「战局已运行秒数」；{@link Long#MAX_VALUE} 表示不会再触发，
     *         {@code -1} 表示尚未排期（还没开始 RUNNING）
     */
    public long nextDueSeconds() {
        if (!scheduled) {
            return -1L;
        }
        return nextDueSeconds;
    }

    /**
     * 推进一次（每个服务端 tick 调用一次）。
     *
     * @param elapsedSeconds 战局已运行秒数（{@code runningElapsedMs / 1000}，负数按 0 处理）
     * @param matchRunning   战局当前是否处于 RUNNING 阶段
     * @return 本 tick 应触发的刷兵轮数（0..{@link #MAX_ROUNDS_PER_ADVANCE}）
     */
    public int advance(long elapsedSeconds, boolean matchRunning) {
        if (stopped) {
            return 0;
        }
        if (!matchRunning) {
            // 结算/结束/强制停止：战局停止后刷兵必须立刻停，不再排期
            stop();
            return 0;
        }
        if (!settings.active()) {
            stop();
            return 0;
        }
        long now = Math.max(0L, elapsedSeconds);
        if (!scheduled) {
            scheduled = true;
            nextDueSeconds = settings.startSeconds();
        }

        int rounds = 0;
        while (nextDueSeconds <= now && rounds < MAX_ROUNDS_PER_ADVANCE) {
            rounds++;
            roundsFired++;
            if (settings.intervalSeconds() <= 0) {
                // 只刷一次
                nextDueSeconds = Long.MAX_VALUE;
                break;
            }
            nextDueSeconds += settings.intervalSeconds();
        }
        // 仍有已到期的轮次 = 服务器卡顿积压：直接跳过，不补刷
        if (settings.intervalSeconds() > 0) {
            while (nextDueSeconds <= now) {
                roundsSkipped++;
                nextDueSeconds += settings.intervalSeconds();
            }
        }
        return rounds;
    }

    /** 显式停止（战局被强制结束时由驱动调用）；终态不可恢复。 */
    public void stop() {
        stopped = true;
        scheduled = true;
        nextDueSeconds = Long.MAX_VALUE;
    }
}
