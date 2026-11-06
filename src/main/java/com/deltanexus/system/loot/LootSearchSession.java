package com.deltanexus.system.loot;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import net.minecraft.world.item.ItemStack;

/**
 * 一次「开箱搜刮」会话（纯逻辑，可单测）。
 *
 * <p><b>W21 起改成 PhatLoots 式手感</b>（用户 m05417「搜刮我不是要这种，要和插件的效果一样」）：</p>
 * <ol>
 *   <li><b>开箱整表掷一次</b>：结果一次性算好，切成若干 {@link ItemStack} 分配到各格
 *       （{@link #contents()}），不再「每格现掷一次」；</li>
 *   <li><b>全铺占位、逐格揭开</b>：未揭示的格子由服务端填占位物品，服务端 tick 到点后
 *       把真物品写回该格（{@link #nextDueSlot(long)} + {@link #revealSlot(int)}）；</li>
 *   <li><b>每格时长按物品所属「类」算</b>（{@link com.deltanexus.system.grid.GridClassConfig#searchSecondsOf}）：
 *       普通东西快、好东西慢，对应插件的 {@code quality_speeds}；</li>
 *   <li><b>关箱子暂停、重开续上</b>（{@link #pause(long)} / {@link #resume(long)}）：对应插件的
 *       {@code pauseAnimation} / {@code resumeAnimation}，取消 task 但保进度。</li>
 * </ol>
 *
 * <p>本类<b>不做任何 IO、不引用玩家/世界/网络/菜单类型</b>，时间全部由调用方注入，
 * 便于 {@code LootServiceTests} 用固定 {@code nowMs} 断言揭示时序。</p>
 *
 * <p>线程模型：由 {@link LootSearchService} 在服务端主线程创建与访问；会话本身不跨线程共享。</p>
 */
public final class LootSearchSession {

    /** 没有目标槽位（全员已揭示 / 无内容）时的槽位取值。 */
    public static final int NO_SLOT = -1;

    /** 单格时长下限（秒）：低于该值按该值算，避免瞬间刷完看不出过程。 */
    public static final double MIN_SLOT_SECONDS = 0.05D;

    /** 单格时长上限（秒）：防呆。 */
    public static final double MAX_SLOT_SECONDS = 30.0D;

    private final UUID playerId;
    private final UUID containerId;
    private final int slotCount;
    /** 每格最终物品（索引 = 槽位；空堆 = 该格没有战利品，不铺占位）。 */
    private final List<ItemStack> contents;
    /** 每格揭示时长（秒），索引 = 槽位。 */
    private final double[] slotSeconds;
    /** 每格计划揭示时刻（绝对毫秒；{@code 0} = 该格无内容或已揭示）。 */
    private final long[] revealAtMs;
    /** 已揭示的格。 */
    private final BitSet revealed;
    /** 绑定的战利品表 id（诊断用；null 表示未绑定）。 */
    private final String tableId;

    private final long createdAtMs;
    private long finishedAtMs;
    private boolean paused;
    private boolean cancelled;

    /**
     * 创建会话并按「逐格顺序」排定揭示时刻。
     *
     * @param playerId    玩家 UUID
     * @param containerId 容器 UUID
     * @param slotCount   容器槽位数（负数按 0）
     * @param contents    每格最终物品（null → 全空；超出 slotCount 的尾部丢弃）
     * @param slotSeconds 每格揭示时长（秒；长度不足按默认 0.5 补）
     * @param tableId     绑定的表 id（可 null）
     * @param nowMs       创建时刻（毫秒）
     */
    public LootSearchSession(UUID playerId, UUID containerId, int slotCount,
                             List<ItemStack> contents, double[] slotSeconds,
                             String tableId, long nowMs) {
        this.playerId = Objects.requireNonNull(playerId, "playerId");
        this.containerId = Objects.requireNonNull(containerId, "containerId");
        this.slotCount = Math.max(0, slotCount);
        this.tableId = tableId == null || tableId.isBlank() ? null : tableId.trim();
        this.contents = new ArrayList<>(this.slotCount);
        for (int i = 0; i < this.slotCount; i++) {
            ItemStack stack = contents != null && i < contents.size() ? contents.get(i) : null;
            this.contents.add(stack == null ? ItemStack.EMPTY : stack.copy());
        }
        this.slotSeconds = new double[this.slotCount];
        for (int i = 0; i < this.slotCount; i++) {
            double seconds = slotSeconds != null && i < slotSeconds.length
                    ? slotSeconds[i] : 0.5D;
            this.slotSeconds[i] = clampSeconds(seconds);
        }
        this.revealAtMs = new long[this.slotCount];
        this.revealed = new BitSet(this.slotCount);
        this.createdAtMs = nowMs;
        scheduleFrom(nowMs);
    }

    /**
     * 兼容旧签名的构造（无内容、只有时长）：所有格都空，等价于「什么都没抽到」。
     *
     * @param playerId    玩家 UUID
     * @param containerId 容器 UUID
     * @param slotCount   容器槽位数
     * @param nowMs       创建时刻
     * @param holdSeconds 旧「单格长按秒数」（此处当作每格揭示时长）
     */
    public LootSearchSession(UUID playerId, UUID containerId, int slotCount, long nowMs,
                             double holdSeconds) {
        this(playerId, containerId, slotCount, null, fill(slotCount, holdSeconds), null, nowMs);
    }

    /**
     * 兼容旧签名的构造（无内容、只有时长 + 表 id）。
     *
     * @param playerId    玩家 UUID
     * @param containerId 容器 UUID
     * @param slotCount   容器槽位数
     * @param nowMs       创建时刻
     * @param holdSeconds 旧「单格长按秒数」（此处当作每格揭示时长）
     * @param tableId     绑定的表 id
     */
    public LootSearchSession(UUID playerId, UUID containerId, int slotCount, long nowMs,
                             double holdSeconds, String tableId) {
        this(playerId, containerId, slotCount, null, fill(slotCount, holdSeconds), tableId, nowMs);
    }

    private static double[] fill(int count, double seconds) {
        double[] out = new double[Math.max(0, count)];
        java.util.Arrays.fill(out, seconds);
        return out;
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

    /** @return 绑定的表 id（可 null） */
    public String tableId() {
        return tableId;
    }

    /** @return 该格的最终物品（空堆 = 该格没有战利品）；越界返回 {@link ItemStack#EMPTY} */
    public ItemStack contentsAt(int slot) {
        if (slot < 0 || slot >= slotCount) {
            return ItemStack.EMPTY;
        }
        return contents.get(slot);
    }

    /** @return 该格的揭示时长（秒） */
    public double slotSecondsAt(int slot) {
        return slot < 0 || slot >= slotCount ? 0.0D : slotSeconds[slot];
    }

    /** @return 是否有任何战利品（全部格子都空时为 false） */
    public boolean hasLoot() {
        for (ItemStack stack : contents) {
            if (!stack.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** @return 抽到的总格数（非空内容的格子数） */
    public int lootSlotCount() {
        int count = 0;
        for (ItemStack stack : contents) {
            if (!stack.isEmpty()) {
                count++;
            }
        }
        return count;
    }

    // ------------------------------------------------------------------ 揭示时序

    /**
     * 按「索引升序、逐格累加时长」排定每格的揭示时刻（从 {@code fromMs} 起算）。
     *
     * <p>只排「有内容且未揭示」的格子——空格子不占时间，否则一个 54 格容器里只掉 3 件
     * 也要等 54 格走完。</p>
     */
    private void scheduleFrom(long fromMs) {
        long cursor = fromMs;
        for (int i = 0; i < slotCount; i++) {
            if (contents.get(i).isEmpty() || revealed.get(i)) {
                revealAtMs[i] = 0L;
                continue;
            }
            cursor += (long) Math.ceil(slotSeconds[i] * 1000.0D);
            revealAtMs[i] = cursor;
        }
        finishedAtMs = cursor;
    }

    /**
     * 下一个到点待揭示的槽位。
     *
     * @param nowMs 当前时刻
     * @return 槽位下标；没有到点的返回 {@link #NO_SLOT}
     */
    public int nextDueSlot(long nowMs) {
        if (paused || cancelled) {
            return NO_SLOT;
        }
        for (int i = 0; i < slotCount; i++) {
            if (revealAtMs[i] > 0L && !revealed.get(i) && nowMs >= revealAtMs[i]) {
                return i;
            }
        }
        return NO_SLOT;
    }

    /**
     * 标记某格已揭示（幂等）。
     *
     * @param slot 槽位
     * @return 本次是否真的从「未揭示」变成「已揭示」
     */
    public boolean revealSlot(int slot) {
        if (slot < 0 || slot >= slotCount || revealed.get(slot)) {
            return false;
        }
        if (contents.get(slot).isEmpty()) {
            return false;
        }
        revealed.set(slot);
        revealAtMs[slot] = 0L;
        return true;
    }

    /** @return 该格是否已揭示 */
    public boolean isRevealed(int slot) {
        return slot >= 0 && slot < slotCount && revealed.get(slot);
    }

    /** @return 已揭示格数 */
    public int revealedCount() {
        return revealed.cardinality();
    }

    /** @return 是否全部揭示完成 */
    public boolean allRevealed() {
        return revealedCount() >= lootSlotCount();
    }

    /** @return 仍未揭示、且该格有内容的槽位（升序不可变快照） */
    public List<Integer> pendingSlots() {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < slotCount; i++) {
            if (!contents.get(i).isEmpty() && !revealed.get(i)) {
                out.add(i);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** @return 已揭示且有内容的槽位（升序不可变快照） */
    public List<Integer> revealedSlots() {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < slotCount; i++) {
            if (!contents.get(i).isEmpty() && revealed.get(i)) {
                out.add(i);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** @return 全部揭示完成的时刻（毫秒；创建时即算好，重排会更新） */
    public long finishedAtMs() {
        return finishedAtMs;
    }

    /** @return 创建时刻（毫秒） */
    public long createdAtMs() {
        return createdAtMs;
    }

    // ------------------------------------------------------------------ 暂停 / 续上 / 取消

    /**
     * 关箱子：暂停揭示（不取消、不丢进度），对应插件的 {@code pauseAnimation}。
     *
     * @param nowMs 当前时刻（暂未参与计算，保留签名便于将来做「暂停超时」）
     */
    public void pause(long nowMs) {
        paused = true;
    }

    /**
     * 重开箱子：从当前时刻重新排定剩余格子的揭示时序，对应插件的 {@code resumeAnimation}。
     *
     * @param nowMs 当前时刻
     */
    public void resume(long nowMs) {
        if (!paused || cancelled) {
            return;
        }
        paused = false;
        scheduleFrom(nowMs);
    }

    /** @return 是否处于暂停（关箱子）状态 */
    public boolean paused() {
        return paused;
    }

    /**
     * 取消会话（战局结束 / 管理员重置 / 玩家离开）。
     *
     * <p>注意：本方法<b>不</b>自动把剩余格子一次性揭示——是否保留物品由
     * {@link LootSearchService} 决定（默认保留，玩家重开还能拿）。</p>
     */
    public void cancel() {
        cancelled = true;
    }

    /** @return 是否已取消 */
    public boolean cancelled() {
        return cancelled;
    }

    /**
     * 一次性把剩余格子全部标记为已揭示（对应插件 {@code cancelAnimation} 的「不丢东西」）。
     *
     * @return 本次补揭的格数
     */
    public int revealAllRemaining() {
        int count = 0;
        for (int i = 0; i < slotCount; i++) {
            if (revealSlot(i)) {
                count++;
            }
        }
        return count;
    }

    private static double clampSeconds(double seconds) {
        if (Double.isNaN(seconds)) {
            return 0.5D;
        }
        return Math.max(MIN_SLOT_SECONDS, Math.min(MAX_SLOT_SECONDS, seconds));
    }

    @Override
    public String toString() {
        return "LootSearchSession{player=" + playerId + ", container=" + containerId
                + ", loot=" + lootSlotCount() + ", revealed=" + revealedCount()
                + ", paused=" + paused + ", cancelled=" + cancelled + '}';
    }
}
