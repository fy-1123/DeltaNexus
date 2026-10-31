package com.deltanexus.system.match.raid;

import java.util.List;
import java.util.Random;

/**
 * 出生点权重分配器（0.6.0Beta W2-B，纯逻辑，无 Minecraft 依赖）。
 *
 * <p>职责：按 {@link RaidDefinition.SpawnPoint#weight()} 做加权随机，为"第 index 个进局的玩家"
 * 选一个出生点。展开式权重累加 + {@link Random} 固定种子（{@code seed + playerIndex}）保证
 * 同输入同结果，因此 GameTest 可以精确断言，服务端也可以在玩家重连/回放时复现同一出生点。</p>
 *
 * <p>边界约定：
 * <ul>
 *   <li>{@code spawns} 为 null / 空列表 → 返回 null（由调用方决定回退出生点）。</li>
 *   <li>{@code weight <= 0} 按 1 处理，避免"权重配 0 导致该点永远选不到"的死配置；
 *       权重全为 0 时等价于均匀随机。</li>
 *   <li>列表里的 null 元素会被跳过（以最近的非 null 元素兜底），保证返回值的可用性。</li>
 * </ul>
 *
 * <p>线程模型：无状态静态工具，任何线程可安全调用。</p>
 */
public final class SpawnAllocator {

    private SpawnAllocator() {
    }

    /**
     * 为玩家挑一个出生点：权重随机，种子由 {@code seed + playerIndex} 决定。
     *
     * @param spawns      出生点列表（可为 null）
     * @param playerIndex 玩家进局序号（从 0 开始；不同序号尽量分散到不同出生点）
     * @param seed        战局级种子（建议传实例创建时间/战局 id 哈希，保证一局内稳定）
     * @return 选中的出生点；列表为空时返回 null
     */
    public static RaidDefinition.SpawnPoint pick(List<RaidDefinition.SpawnPoint> spawns, int playerIndex, long seed) {
        if (spawns == null || spawns.isEmpty()) {
            return null;
        }
        int size = spawns.size();
        long[] weights = new long[size];
        long totalWeight = 0L;
        for (int i = 0; i < size; i++) {
            RaidDefinition.SpawnPoint spawn = spawns.get(i);
            long weight = spawn == null ? 1L : Math.max(1L, (long) spawn.weight());
            weights[i] = weight;
            totalWeight += weight;
        }
        // 注意：不能用 new Random(seed + playerIndex)。java.util.Random 对小范围相邻种子的首次
        // nextDouble() 高度相关（实测 seed 7..16 的首个 nextDouble 全部约等于 0.730），若直接
        // 递增 playerIndex，同一局所有玩家会几乎落到同一个出生点。这里用黄金比例常数把
        // playerIndex 打散成 64 位大跨度偏移，仍然完全确定（同 seed + 同 index 同结果）。
        Random random = new Random(seed + playerIndex * 0x9E3779B97F4A7C15L);
        double roll = random.nextDouble() * totalWeight;
        long accumulated = 0L;
        RaidDefinition.SpawnPoint last = null;
        for (int i = 0; i < size; i++) {
            accumulated += weights[i];
            RaidDefinition.SpawnPoint spawn = spawns.get(i);
            if (spawn != null) {
                last = spawn;
            }
            if (roll < accumulated) {
                if (spawn != null) {
                    return spawn;
                }
                return nearestNonNull(spawns, i);
            }
        }
        // 浮点边界兜底：roll 恰好落在区间末尾。
        return last != null ? last : nearestNonNull(spawns, size - 1);
    }

    /** @return 以 {@code from} 为中心向两侧找第一个非 null 元素；全 null 返回 null。 */
    private static RaidDefinition.SpawnPoint nearestNonNull(List<RaidDefinition.SpawnPoint> spawns, int from) {
        for (int i = from + 1; i < spawns.size(); i++) {
            if (spawns.get(i) != null) {
                return spawns.get(i);
            }
        }
        for (int i = Math.min(from, spawns.size() - 1); i >= 0; i--) {
            if (spawns.get(i) != null) {
                return spawns.get(i);
            }
        }
        return null;
    }
}
