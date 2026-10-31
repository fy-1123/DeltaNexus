package com.deltanexus.system.loot;

import java.util.BitSet;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 一次「搜索动画」会话（纯逻辑，可单测）。
 *
 * <p>协议流程（方案 §四 4.2）：{@code C2SSearchStart(slotIndex)} → 服务端创建会话并逐 tick 下发
 * {@code S2CSearchProgress(0..1)} → 进度满后揭示该格并下发 {@code S2CLootReveal(slotIndex, stacks)}；
 * 客户端中途松开走 {@code C2SSearchCancel}，进度作废。</p>
 *
 * <p>本类<b>不做任何 IO、不引用玩家/世界/网络类型</b>，时间全部由调用方注入，
 * 便于 {@code LootServiceTests} 用固定 {@code nowMs} 断言线性进度。</p>
 *
 * <p>线程模型：由 {@link LootSearchService} 在服务端主线程创建与访问；{@link #cancelled()} 等
 * 简单查询不额外加锁（会话本身不跨线程共享）。</p>
 */
public final class LootSearchSession {

    /** 没有目标槽位（全员已揭示）时的槽位取值。 */
    public static final int NO_SLOT = -1;

    /** 手感下限：hold_seconds 小于该值时按该值计算，避免除零与瞬发。 */
    public static final double MIN_HOLD_SECONDS = 0.05D;

    /**
     * 一次进度快照。
     *
     * @param value     进度（0..1，已夹取）
     * @param slotIndex 正在搜索的槽位；{@link #NO_SLOT} 表示没有进行中的搜索
     */
    public record Progress(float value, int slotIndex) {

        /** @return 是否已满（可直接揭示）。 */
        public boolean done() {
            return value >= 1.0F;
        }

        /** @return 是否没有进行中的搜索。 */
        public boolean idle() {
            return slotIndex == NO_SLOT;
        }
    }

    private final UUID playerId;
    private final UUID containerId;
    private final int slotCount;
    private final double holdSeconds;
    /** 绑定的战利品表 id（W7）；null 表示沿用四触发映射（旧行为）。 */
    private final String tableId;
    private final BitSet revealed;
    private long startedAtMs;
    private int slotIndex;
    private boolean cancelled;
    private long cancelledAtMs;

    /**
     * 创建会话（默认从第 0 格开始计时；不绑定表，沿用旧四触发路径）。
     *
     * @param playerId    玩家 UUID
     * @param containerId 容器 UUID（同一容器同一玩家共享已揭示记录）
     * @param slotCount   容器槽位总数（负数按 0）
     * @param nowMs       创建时间戳（毫秒）
     * @param holdSeconds 单格搜索所需秒数（小于 {@link #MIN_HOLD_SECONDS} 按该值）
     */
    public LootSearchSession(UUID playerId, UUID containerId, int slotCount, long nowMs,
                             double holdSeconds) {
        this(playerId, containerId, slotCount, nowMs, holdSeconds, null);
    }

    /**
     * 创建会话（W7：绑定指定战利品表）。
     *
     * @param playerId    玩家 UUID
     * @param containerId 容器 UUID（同一容器同一玩家共享已揭示记录）
     * @param slotCount   容器槽位总数（负数按 0）
     * @param nowMs       创建时间戳（毫秒）
     * @param holdSeconds 单格搜索所需秒数（小于 {@link #MIN_HOLD_SECONDS} 按该值）
     * @param tableId     绑定的战利品表 id（null / 空白 = 沿用四触发映射）
     */
    public LootSearchSession(UUID playerId, UUID containerId, int slotCount, long nowMs,
                             double holdSeconds, String tableId) {
        this.playerId = Objects.requireNonNull(playerId, "playerId");
        this.containerId = Objects.requireNonNull(containerId, "containerId");
        this.slotCount = Math.max(0, slotCount);
        this.holdSeconds = Math.max(MIN_HOLD_SECONDS, holdSeconds);
        this.tableId = tableId == null || tableId.isBlank() ? null : tableId.trim();
        this.startedAtMs = nowMs;
        this.revealed = new BitSet(this.slotCount);
        this.slotIndex = this.slotCount > 0 ? 0 : NO_SLOT;
    }

    // ------------------------------------------------------------------ 基本属性

    public UUID playerId() {
        return playerId;
    }

    public UUID containerId() {
        return containerId;
    }

    public int slotCount() {
        return slotCount;
    }

    public double holdSeconds() {
        return holdSeconds;
    }

    /**
     * @return 绑定的战利品表 id；未绑定（沿用四触发映射）返回 {@code null}
     */
    public String tableId() {
        return tableId;
    }

    /** @return 单格搜索所需毫秒（向上取整）。 */
    public long holdMs() {
        return (long) Math.ceil(holdSeconds * 1000.0D);
    }

    /** @return 会话开始时间戳。 */
    public long startedAtMs() {
        return startedAtMs;
    }

    /** @return 当前正在搜索的槽位；{@link #NO_SLOT} 表示全部已揭示或已取消。 */
    public int slotIndex() {
        return cancelled ? NO_SLOT : slotIndex;
    }

    /** @return 是否处于「已开始且未取消」状态。 */
    public boolean started() {
        return !cancelled;
    }

    /** @return 是否已取消。 */
    public boolean cancelled() {
        return cancelled;
    }

    /** @return 取消时间戳（未取消返回 0）。 */
    public long cancelledAtMs() {
        return cancelledAtMs;
    }

    // ------------------------------------------------------------------ 进度

    /**
     * 指定时间戳的进度。
     *
     * @param nowMs 时间戳
     * @return 进度快照（取消 / 无目标槽位时返回 0 + {@link #NO_SLOT}）
     */
    public Progress progress(long nowMs) {
        if (cancelled || slotIndex < 0 || slotIndex >= slotCount) {
            return new Progress(0.0F, NO_SLOT);
        }
        return new Progress(progressValue(nowMs), slotIndex);
    }

    /**
     * 指定时间戳的进度数值（0..1）。
     *
     * @param nowMs 时间戳
     * @return 线性进度，已夹取到 0..1
     */
    public float progressValue(long nowMs) {
        if (cancelled) {
            return 0.0F;
        }
        long elapsed = Math.max(0L, nowMs - startedAtMs);
        double ratio = elapsed / (holdSeconds * 1000.0D);
        return clamp01(ratio);
    }

    /** @return 已搜索时长（毫秒，负数按 0）。 */
    public long elapsedMs(long nowMs) {
        return Math.max(0L, nowMs - startedAtMs);
    }

    /** @return 距离进度满还需要的毫秒数（已满返回 0）。 */
    public long remainingMs(long nowMs) {
        return Math.max(0L, holdMs() - elapsedMs(nowMs));
    }

    // ------------------------------------------------------------------ 取消

    /** 取消会话（幂等）。 */
    public void cancel() {
        cancel(0L);
    }

    /**
     * 取消会话（幂等）。
     *
     * @param nowMs 取消时间戳（0 表示未记录；仅测试/统计用）
     */
    public void cancel(long nowMs) {
        if (cancelled) {
            return;
        }
        cancelled = true;
        cancelledAtMs = nowMs;
        slotIndex = NO_SLOT;
    }

    // ------------------------------------------------------------------ 揭示

    /**
     * 切换当前目标槽位并重置计时（同一容器连续搜索下一格用；客户端每次 Start 都带 slotIndex）。
     *
     * @param slot     目标槽位
     * @param nowMs    计时起点
     * @return 是否成功切换（越界 / 已揭示 / 已取消返回 false）
     */
    public boolean beginSlot(int slot, long nowMs) {
        if (cancelled || slot < 0 || slot >= slotCount || revealed.get(slot)) {
            return false;
        }
        slotIndex = slot;
        startedAtMs = nowMs;
        return true;
    }

    /**
     * 揭示某槽位（幂等：重复揭示返回 false）。
     *
     * @param slot 槽位
     * @return 本次是否真正由未揭示变为已揭示
     */
    public boolean reveal(int slot) {
        if (cancelled || slot < 0 || slot >= slotCount || revealed.get(slot)) {
            return false;
        }
        revealed.set(slot);
        if (slot == slotIndex) {
            advanceSlot();
        }
        return true;
    }

    private void advanceSlot() {
        int next = revealed.nextClearBit(0);
        slotIndex = next < slotCount ? next : NO_SLOT;
    }

    /** @return 指定槽位是否已揭示。 */
    public boolean isRevealed(int slot) {
        return slot >= 0 && slot < slotCount && revealed.get(slot);
    }

    /** @return 已揭示槽位数。 */
    public int revealedCount() {
        return revealed.cardinality();
    }

    /** @return 是否全部槽位都已揭示（空容器视为未全部揭示）。 */
    public boolean allRevealed() {
        return slotCount > 0 && revealed.cardinality() == slotCount;
    }

    /** @return 已揭示槽位快照（不可变）。 */
    public Set<Integer> revealedSlots() {
        if (revealed.isEmpty()) {
            return Collections.emptySet();
        }
        BitSet copy = (BitSet) revealed.clone();
        java.util.Set<Integer> slots = new java.util.LinkedHashSet<>();
        for (int slot = copy.nextSetBit(0); slot >= 0; slot = copy.nextSetBit(slot + 1)) {
            slots.add(slot);
        }
        return Collections.unmodifiableSet(slots);
    }

    // ------------------------------------------------------------------ 过期

    /**
     * 是否超时（会话总时长超过 maxSeconds；maxSeconds<=0 表示不限制）。
     *
     * @param nowMs      当前时间戳
     * @param maxSeconds 允许的最长会话秒数
     * @return 已超时返回 true
     */
    public boolean expired(long nowMs, double maxSeconds) {
        if (cancelled) {
            return true;
        }
        if (maxSeconds <= 0.0D) {
            return false;
        }
        return elapsedMs(nowMs) >= (long) Math.ceil(maxSeconds * 1000.0D);
    }

    /** @return 是否没有可搜索的槽位。 */
    public boolean exhausted() {
        return slotCount <= 0 || slotIndex == NO_SLOT;
    }

    private static float clamp01(double value) {
        if (Double.isNaN(value)) {
            return 0.0F;
        }
        return (float) Math.max(0.0D, Math.min(1.0D, value));
    }

    @Override
    public String toString() {
        return "LootSearchSession{player=" + playerId + ", container=" + containerId
                + ", slot=" + slotIndex + '/' + slotCount + ", hold=" + holdSeconds
                + "s, revealed=" + revealedCount() + ", cancelled=" + cancelled + '}';
    }
}
