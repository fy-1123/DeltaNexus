package com.deltanexus.system.client.lock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * 保险箱密码锁的「玩法状态机」（0.6.0Beta）。
 *
 * <p><b>纯逻辑、零 Minecraft 依赖</b>：时间由调用方通过 {@link #advance(double)} 推进（毫秒），
 * 渲染层只读取 {@link #renderScroll(int, double)} / {@link #candidateAt(int, int)}，
 * 因此整套判定可以在 GameTest 里确定性地重放与断言。</p>
 *
 * <p>玩法：列自左向右依次处理。当前列（{@link #activeColumn()}）的文字带持续自上而下滚动，
 * 玩家在该列的正确文字滚到锁定线 {@link LockPuzzle#targetRow()} 时按下按钮
 * （{@link #press()}）：判对则本列固定、游标右移一列；判错则记一次失误、本列继续滚，
 * 游标<b>不</b>移动（惩罚就是「再等一圈」）。全部列固定即 {@link Phase#OPENED}。</p>
 *
 * <p>同一 {@code seed} 必然产生同一初始相位，因此测试可复现。</p>
 *
 * <p>两个难度/手感旋钮与手动开锁并行：<b>按错冷却</b>（{@link LockPuzzle#missCooldownMs()}，
 * 冷却期间按键被吞）与<b>自动解锁计时</b>（{@link LockPuzzle#autoUnlockMs()}，到点自行开锁）。</p>
 */
public final class LockBoard {

    /** 单次按键的结果。 */
    public enum Hit {
        /** 按早了/按晚了：锁定线上不是正确文字。 */
        WRONG,
        /** 判对，但偏离中心较多（仍在锁定线覆盖的格子里）。 */
        GOOD,
        /** 判对且几乎正中对齐，落在 {@link LockPuzzle#perfectToleranceRows()} 之内。 */
        PERFECT
    }

    /** 整盘状态。 */
    public enum Phase {
        /** 进行中。 */
        RUNNING,
        /** 全部列已固定，锁打开。 */
        OPENED,
        /** 失误次数用尽（仅当 {@link LockPuzzle#maxMisses()} &gt; 0）。 */
        FAILED
    }

    private final LockPuzzle puzzle;
    private final double[] scroll;
    private final boolean[] locked;
    private final boolean[] missed;
    private final List<Hit> history = new ArrayList<>();

    private int active;
    private int misses;
    private int lockedCount;
    private long elapsedMs;
    private long lastHitAtMs = Long.MIN_VALUE;
    private Hit lastHit;
    private Phase phase = Phase.RUNNING;
    /** 按错后的冷却截止时刻（毫秒，与 {@link #elapsedMs} 同一时基）。 */
    private long cooldownUntilMs;
    /** 本盘是否由自动解锁计时器打开（而不是玩家打完全部列）。 */
    private boolean autoUnlocked;

    public LockBoard(LockPuzzle puzzle) {
        this(puzzle, new Random().nextLong());
    }

    /**
     * @param seed 初始相位随机种子；同一 {@code (puzzle, seed)} 组合结果完全可复现
     */
    public LockBoard(LockPuzzle puzzle, long seed) {
        this.puzzle = puzzle;
        int n = puzzle.columnCount();
        this.scroll = new double[n];
        this.locked = new boolean[n];
        this.missed = new boolean[n];

        Random random = new Random(seed);
        for (int i = 0; i < n; i++) {
            double offset = random.nextDouble() * puzzle.rows();
            // 开局别让正确文字恰好压在锁定线上——否则玩家「零操作」就白得一列。
            for (int guard = 0; guard < puzzle.rows()
                    && candidateIndexAt(offset, puzzle.targetRow(), puzzle.rows())
                            == puzzle.columns().get(i).correctIndex();
                    guard++) {
                offset = wrap(offset + 1.0, puzzle.rows());
            }
            scroll[i] = offset;
        }
    }

    // ------------------------------------------------------------------ 时间推进

    /**
     * 推进 {@code deltaMs} 毫秒。未固定的列按各自速度滚动；已固定的列静止。
     *
     * <p>同时推进<b>自动解锁</b>计时：{@link LockPuzzle#autoUnlockMs()} 到点后锁自行打开
     * （{@link Phase#OPENED}，{@link #isAutoUnlocked()} 为 {@code true}），与玩家手动固定各列并行、互不干扰。</p>
     *
     * @param deltaMs 经过的毫秒数；&le; 0 或非有限值时忽略
     */
    public void advance(double deltaMs) {
        if (phase != Phase.RUNNING || !Double.isFinite(deltaMs) || deltaMs <= 0.0) {
            return;
        }
        elapsedMs += Math.round(deltaMs);
        for (int i = 0; i < scroll.length; i++) {
            if (locked[i]) {
                continue;
            }
            scroll[i] = wrap(scroll[i] + puzzle.speedOf(i) * deltaMs / 1000.0, puzzle.rows());
        }
        if (puzzle.autoUnlockMs() > 0 && elapsedMs >= puzzle.autoUnlockMs()) {
            autoUnlocked = true;
            phase = Phase.OPENED;
        }
    }

    // ------------------------------------------------------------------ 输入

    /**
     * 按下固定按钮，按<b>逻辑位置</b>（tick 边界）判定。
     *
     * <p>渲染层请改用 {@link #press(double)} 并传入本帧的 {@code partialTick}：
     * 高速列一个 tick 能走 0.17 行，已超过 {@link LockPuzzle#perfectToleranceRows()}，
     * 用 tick 边界判定会出现「看着正中却判成 GOOD」。</p>
     *
     * @return 判定结果；若本盘已结束（{@link Phase#OPENED}/{@link Phase#FAILED}）返回 {@code null}
     */
    public Hit press() {
        return press(0.0);
    }

    /**
     * 按下固定按钮，按<b>玩家看到的插值位置</b>判定。
     *
     * <p>判定顺序：先看锁定线上「视觉上最靠近」的那条候选是不是本列的正确文字，
     * 再看它距锁定线是否落在 {@link LockPuzzle#hitWindowRows()} 之内；两者有其一不满足即 {@link Hit#WRONG}。
     * 判错会记一次失误并进入 {@link LockPuzzle#missCooldownMs()} 的冷却。</p>
     *
     * @param partialTick 当前渲染帧的插值因子（0..1），与 {@link #renderScroll(int, double)} 用同一个值
     * @return 判定结果；若本盘已结束返回 {@code null}；若正处于按错冷却中也返回 {@code null}
     *         （用 {@link #isCoolingDown()} 区分这两种情况）
     */
    public Hit press(double partialTick) {
        if (phase != Phase.RUNNING || isCoolingDown()) {
            return null;
        }
        int column = active;
        double effective = renderScroll(column, partialTick);
        int index = candidateIndexAt(effective, puzzle.targetRow(), puzzle.rows());
        lastHitAtMs = elapsedMs;

        double distance = distanceAt(column, index, effective);
        if (index != puzzle.columns().get(column).correctIndex() || distance > puzzle.hitWindowRows()) {
            misses++;
            missed[column] = true;
            lastHit = Hit.WRONG;
            history.add(Hit.WRONG);
            cooldownUntilMs = elapsedMs + puzzle.missCooldownMs();
            if (puzzle.maxMisses() > 0 && misses >= puzzle.maxMisses()) {
                phase = Phase.FAILED;
            }
            return Hit.WRONG;
        }

        Hit hit = distance <= puzzle.perfectToleranceRows() ? Hit.PERFECT : Hit.GOOD;
        locked[column] = true;
        lockedCount++;
        active++;
        lastHit = hit;
        history.add(hit);
        if (active >= puzzle.columnCount()) {
            phase = Phase.OPENED;
        }
        return hit;
    }

    /** 以新的初始相位重开一盘（保持同一个 {@link LockPuzzle}）。 */
    public LockBoard replay(long seed) {
        return new LockBoard(puzzle, seed);
    }

    // ------------------------------------------------------------------ 查询

    /** 当前正在处理的列下标；等于 {@link LockPuzzle#columnCount()} 表示全部完成。 */
    public int activeColumn() {
        return active;
    }

    /** 已固定的列数。 */
    public int lockedCount() {
        return lockedCount;
    }

    public int missCount() {
        return misses;
    }

    public Phase phase() {
        return phase;
    }

    public LockPuzzle puzzle() {
        return puzzle;
    }

    public long elapsedMs() {
        return elapsedMs;
    }

    /** 上一次判定的结果；从未按过则为 {@code null}。 */
    public Hit lastHit() {
        return lastHit;
    }

    /** 上一次判定发生的时刻（毫秒）；从未按过则为 {@link Long#MIN_VALUE}。 */
    public long lastHitAtMs() {
        return lastHitAtMs;
    }

    /** 不可变的按键历史，按时间顺序。 */
    public List<Hit> history() {
        return Collections.unmodifiableList(history);
    }

    public boolean isLocked(int column) {
        return locked[column];
    }

    /** 本列是否曾经按错过（渲染红框用）。 */
    public boolean wasMissed(int column) {
        return missed[column];
    }

    /** 当前列（已结束时为最后一列），用于渲染聚焦高亮。 */
    public int focusedColumn() {
        return Math.min(active, puzzle.columnCount() - 1);
    }

    /** 距上次判定经过的毫秒数；从未判定或已结束返回 {@link Long#MAX_VALUE}。 */
    public long msSinceLastHit() {
        if (lastHitAtMs == Long.MIN_VALUE || phase != Phase.RUNNING) {
            return Long.MAX_VALUE;
        }
        return elapsedMs - lastHitAtMs;
    }

    // ------------------------------------------------------------------ 冷却 / 自动解锁

    /**
     * 是否处于「按错冷却」中：冷却期间 {@link #press()} 一律返回 {@code null}，按键被吞掉。
     *
     * <p>冷却长度由 {@link LockPuzzle#missCooldownMs()} 决定，{@code 0} = 不启用冷却。</p>
     */
    public boolean isCoolingDown() {
        return phase == Phase.RUNNING && elapsedMs < cooldownUntilMs;
    }

    /** 冷却剩余毫秒数；不在冷却中返回 {@code 0}。 */
    public long cooldownRemainingMs() {
        return isCoolingDown() ? cooldownUntilMs - elapsedMs : 0L;
    }

    /**
     * 自动解锁进度，恒在 {@code [0, 1]}；{@link LockPuzzle#autoUnlockMs()} 为 {@code 0}（关闭）时恒为 {@code 0}。
     *
     * <p>这条进度与「手动固定列数」并行推进，到 1 时锁自行打开。</p>
     */
    public double autoUnlockProgress() {
        int total = puzzle.autoUnlockMs();
        if (total <= 0) {
            return 0.0;
        }
        return Math.min(1.0, (double) elapsedMs / total);
    }

    /** 自动解锁剩余毫秒数；未启用时为 {@code 0}，已到点时为 {@code 0}。 */
    public long autoUnlockRemainingMs() {
        int total = puzzle.autoUnlockMs();
        if (total <= 0) {
            return 0L;
        }
        return Math.max(0L, total - elapsedMs);
    }

    /** 本盘是否由自动解锁计时器打开（{@code false} = 玩家打完全部列）。 */
    public boolean isAutoUnlocked() {
        return autoUnlocked;
    }

    // ------------------------------------------------------------------ 几何

    /**
     * 第 {@code column} 列<b>渲染用</b>的滚动偏移（单位：行，恒在 {@code [0, rows)}）。
     *
     * @param partialTick 渲染插值因子，用于消除 20 tick/秒 的抖动；已固定的列不做插值
     */
    public double renderScroll(int column, double partialTick) {
        double base = scroll[column];
        if (phase != Phase.RUNNING || locked[column]) {
            return base;
        }
        double dt = Double.isFinite(partialTick) ? partialTick : 0.0;
        return wrap(base + puzzle.speedOf(column) * (dt * 50.0) / 1000.0, puzzle.rows());
    }

    /** 第 {@code column} 列的滚动偏移（tick 边界，无插值）。 */
    public double scroll(int column) {
        return scroll[column];
    }

    /**
     * 第 {@code column} 列中，<b>视觉上最靠近</b>屏幕行 {@code screenRow} 的那条候选文字。
     *
     * @param screenRow 0 基屏幕行（锁定线即 {@link LockPuzzle#targetRow()}）
     */
    public String candidateAt(int column, int screenRow) {
        return puzzle.columns().get(column).candidates().get(candidateIndex(column, screenRow));
    }

    /** 当前锁定线上显示的文字（tick 边界）。 */
    public String textOnBand(int column) {
        return candidateAt(column, puzzle.targetRow());
    }

    /**
     * 环上第 {@code candidateIndex} 条候选文字当前落在哪一行（小数，恒在 {@code [0, rows)}）。
     */
    public double rowOf(int column, int candidateIndex) {
        return wrap(candidateIndex + scroll[column], puzzle.rows());
    }

    /** 同 {@link #rowOf(int, int)}，但使用渲染插值位置。 */
    public double rowOf(int column, int candidateIndex, double partialTick) {
        return wrap(candidateIndex + renderScroll(column, partialTick), puzzle.rows());
    }

    /**
     * 候选文字到锁定线的<b>环形</b>距离（单位：行，恒在 {@code [0, rows/2]}）；越接近 0 压得越正。
     *
     * <p>注意环形取最小：文字带的副本会从窗口另一头接回来，因此判断「压得正不正」必须按环算。
     * 落在锁定线上（即 {@link #candidateAt(int, int)} 在 {@code targetRow} 处取到的那一条）
     * 残差必然 {@code <= 0.5} 行。</p>
     */
    public double distanceToBand(int column, int candidateIndex) {
        return distanceAt(column, candidateIndex, scroll[column]);
    }

    private double distanceAt(int column, int candidateIndex, double effectiveScroll) {
        double row = wrap(candidateIndex + effectiveScroll, puzzle.rows());
        double d = Math.abs(row - puzzle.targetRow());
        return Math.min(d, puzzle.rows() - d);
    }

    /** 把 {@code screenRow} 上显示的那条候选映射回环上下标。 */
    private int candidateIndex(int column, int screenRow) {
        return candidateIndexAt(scroll[column], screenRow, puzzle.rows());
    }

    /**
     * 环上下标 = 屏幕行 − 滚动偏移（取最近整数后对环长取模）。
     *
     * <p>环上第 {@code i} 条候选被画在 {@code wrap(i + scroll)} 行，反解即 {@code i ≈ screenRow − scroll}。</p>
     */
    private static int candidateIndexAt(double effectiveScroll, int screenRow, int rows) {
        return Math.floorMod(Math.round(screenRow - effectiveScroll), rows);
    }

    /** 环形取模：把任意值映射到 {@code [0, rows)}。 */
    public static double wrap(double value, int rows) {
        double r = value - Math.floor(value / rows) * rows;
        return r >= rows ? r - rows : r;
    }
}
