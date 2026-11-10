package com.deltanexus.system.door;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 门禁的运行时状态（0.6.0Beta B2，{@code docs/0.6.0REBUILD-PLAN.md} §5 第 1 条）。
 *
 * <p><b>战局级共享</b>：A 刷卡开门，同战局的 B 也能直接走过去 —— 状态表按战局 id 分桶，
 * 不是按玩家。战局结束时由 {@code MatchEvents} 调 {@link #clearForRaid(String)} 整桶清掉
 * （§6-2「门状态重置 = 战局结束即清，战局内重连/死亡重入不清」）。</p>
 *
 * <p><b>只存「已经开过的门」，不存「关着的门」</b>：开门是原版方块状态
 * （{@code DoorBlock.OPEN}），关着就是默认态。这样崩服重进不会有「门开着但记录说没开」
 * 的错位（{@code REF-KEYACCESS.md} §9.1 第 1 条「门禁数据与门状态分离」）。</p>
 *
 * <p><b>不做重锁调度 / 临时解锁 / 自动关门</b>（§7 非目标）：开了就是开了，直到战局结束。
 * 因此这里<b>没有</b>任何计时器、没有 tick、没有 {@code deadline}。</p>
 */
public final class DoorStateService {

    /** 战局 id → 已开的门（维度 + 下半块坐标）。 */
    private static final Map<String, Set<String>> OPENED = new ConcurrentHashMap<>();

    private DoorStateService() {
    }

    /**
     * 记一扇门为「已开」。
     *
     * @param raidId 战局 id
     * @param key    门键（{@link DoorEntry#keyOf}）
     */
    public static void markOpened(String raidId, String key) {
        if (raidId == null || key == null) {
            return;
        }
        OPENED.computeIfAbsent(raidId, k -> ConcurrentHashMap.newKeySet()).add(key);
    }

    /**
     * 这扇门在本战局里是否已经开过。
     *
     * @param raidId 战局 id
     * @param key    门键
     * @return 开过返回 true
     */
    public static boolean isOpened(String raidId, String key) {
        if (raidId == null || key == null) {
            return false;
        }
        Set<String> set = OPENED.get(raidId);
        return set != null && set.contains(key);
    }

    /**
     * 战局结束：整桶清掉（§6-2）。
     *
     * @param raidId 战局 id
     * @return 清掉的条目数
     */
    public static int clearForRaid(String raidId) {
        if (raidId == null) {
            return 0;
        }
        Set<String> removed = OPENED.remove(raidId);
        return removed == null ? 0 : removed.size();
    }

    /** @return 当前有状态记录的战局数（诊断用） */
    public static int raidCount() {
        return OPENED.size();
    }

    /** @return 某战局已开的门数（诊断/测试用） */
    public static int openedCount(String raidId) {
        Set<String> set = raidId == null ? null : OPENED.get(raidId);
        return set == null ? 0 : set.size();
    }

    /** 测试用：清空全部。 */
    public static void clearAll() {
        OPENED.clear();
    }

    // ------------------------------------------------------------------
    // 原版门的开关（幂等 + 自带音效）
    // ------------------------------------------------------------------

    /**
     * 把门开到指定状态。
     *
     * <p>用 {@code DoorBlock#setOpen} 而不是手写 {@code setBlock}：javap 核实它自带
     * 「状态已等于目标就直接 return」的幂等判断，并且自己播开门/关门音效、发 gameEvent。</p>
     *
     * @param level 世界
     * @param pos   门坐标（上半或下半都行，内部会归一到下半块）
     * @param open  true 开 / false 关
     * @return 真的改了返回 true
     */
    public static boolean setDoorOpen(Level level, BlockPos pos, boolean open) {
        if (level == null || pos == null) {
            return false;
        }
        BlockPos lower = lowerHalf(level, pos);
        if (lower == null) {
            return false;
        }
        BlockState state = level.getBlockState(lower);
        if (!(state.getBlock() instanceof DoorBlock door)) {
            return false;
        }
        if (door.isOpen(state) == open) {
            return false;
        }
        door.setOpen(null, level, state, lower, open);
        return true;
    }

    /**
     * 把坐标归一到门的下半块。
     *
     * <p>{@code doors.json} 只存下半块坐标（{@link DoorEntry} javadoc），但玩家点到的可能是
     * 上半块 —— 门的两半是同一个 {@code BlockPos} 逻辑单元，必须归一才能查到同一条登记。</p>
     *
     * @param level 世界
     * @param pos   任意一半
     * @return 下半块坐标；不是门返回 {@code null}
     */
    @Nullable
    public static BlockPos lowerHalf(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return null;
        }
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof DoorBlock)) {
            return null;
        }
        if (state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
            return pos;
        }
        return pos.below();
    }

    /** @return 是不是门方块 */
    public static boolean isDoor(BlockState state) {
        return state != null && state.getBlock() instanceof DoorBlock;
    }

    /** @return 方块状态里的门（不是门返回 null） */
    @Nullable
    public static DoorBlock doorOf(BlockState state) {
        return state != null && state.getBlock() instanceof DoorBlock door ? door : null;
    }

    /** @return 是不是木头门（木头门徒手能开，铁门不能） */
    public static boolean isWooden(Level level, BlockPos pos) {
        Block block = level == null || pos == null ? null : level.getBlockState(pos).getBlock();
        return block instanceof DoorBlock;
    }
}
