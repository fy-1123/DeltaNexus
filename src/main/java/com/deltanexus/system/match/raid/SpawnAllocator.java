package com.deltanexus.system.match.raid;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * 出生点分配器（0.6.0Beta W2-B 加权随机；B4 起加策略分支。纯逻辑，无 Minecraft 依赖）。
 *
 * <p>职责：为"第 index 个进局的玩家"选一个出生点，策略由 {@link SpawnStrategy} 决定：</p>
 * <ul>
 *   <li>{@link SpawnStrategy#SEQUENTIAL} —— 按列表顺序取 {@code spawns[floorMod(index, size)]}，
 *       完全不掷骰，种子换了也同结果；</li>
 *   <li>{@link SpawnStrategy#RANDOM} —— 按 {@link RaidDefinition.SpawnPoint#weight()} 做加权随机，
 *       展开式权重累加 + {@link Random} 固定种子（{@code seed + playerIndex * 黄金比例常数}）
 *       保证同输入同结果，因此 GameTest 可以精确断言，服务端也可以在玩家重连/回放时复现同一出生点；</li>
 *   <li>{@link SpawnStrategy#TEAM} —— 同队共用一处：按本局种子把出生点下标洗牌，队号取槽位；
 *       同一局里同队恒定、异队错开，换一局（换种子）重新分布。</li>
 * </ul>
 *
 * <p>边界约定：
 * <ul>
 *   <li>{@code spawns} 为 null / 空列表 → 返回 null（由调用方决定回退出生点）。</li>
 *   <li>{@code strategy} 为 null → 按 {@link SpawnStrategy#DEFAULT}（随机）处理，绝不抛异常。</li>
 *   <li>{@code teamId} 为 null / 空白 → 队伍策略退化为随机策略（单人局/未分队时仍有合法点）。</li>
 *   <li>{@code weight <= 0} 按 1 处理，避免"权重配 0 导致该点永远选不到"的死配置；
 *       权重全为 0 时等价于均匀随机。</li>
 *   <li>列表里的 null 元素会被跳过（以最近的非 null 元素兜底），保证返回值的可用性。</li>
 * </ul>
 *
 * <p>线程模型：无状态静态工具，任何线程可安全调用。</p>
 */
public final class SpawnAllocator {

    /** {@code team-<n>} 队号前缀，与 {@link TeamAllocator#TEAM_ID_PREFIX} 一致。 */
    private static final String TEAM_ID_PREFIX = TeamAllocator.TEAM_ID_PREFIX;

    /** 黄金比例常数（64 位），用于把 playerIndex 打散成大跨度偏移。 */
    private static final long GOLDEN = 0x9E3779B97F4A7C15L;

    private SpawnAllocator() {
    }

    /**
     * 把「毫秒时间戳」这类相邻种子打散成统计独立的 64 位种子（B11，用户 m08885 第 1 条）。
     *
     * <p><b>为什么必须打散</b>：{@link java.util.Random} 的种子只经过一次 {@code seed ^ 0x5DEECE66D}
     * 就进入 48 位 LCG，<b>相邻种子高度相关</b>。实测（4 个等权出生点、扫 20000 个基准时刻）：
     * 种子只差 1ms 时两局落到同一点的比例是 <b>100%</b>，差 1 秒是 35.7%，差 60 秒仍有 17.2%
     * （理想值 25%，越小说明越"扎堆"）——玩家连续两局出生点一样就是这么来的。</p>
     *
     * <p>这里用 SplitMix64 终混函数（Stafford variant 13）：它对输入是双射，相邻输入被推到
     * 雪崩距离之外，输出在 64 位上均匀分布。实测打散后同点率稳定在 25.0%–25.6%（理想 25%）。</p>
     *
     * @param seed 原始种子（通常是毫秒时间戳）
     * @return 打散后的种子；任意输入都返回确定值（同输入同输出）
     */
    public static long mixSeed(long seed) {
        long z = seed + GOLDEN;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /**
     * 按策略为玩家挑一个出生点（B4 主入口）。
     *
     * @param spawns      出生点列表（可为 null）
     * @param playerIndex 玩家进局序号（从 0 开始；顺序/随机策略用它错开）
     * @param seed        战局级种子（建议传实例创建时间，保证一局内稳定）
     * @param strategy    分配策略（null 按缺省随机）
     * @param teamId      玩家所属队伍 id（仅 {@link SpawnStrategy#TEAM} 用；null/空白退化为随机）
     * @return 选中的出生点；列表为空时返回 null
     */
    public static RaidDefinition.SpawnPoint pick(List<RaidDefinition.SpawnPoint> spawns,
                                                 int playerIndex,
                                                 long seed,
                                                 SpawnStrategy strategy,
                                                 String teamId) {
        if (spawns == null || spawns.isEmpty()) {
            return null;
        }
        SpawnStrategy effective = strategy == null ? SpawnStrategy.DEFAULT : strategy;
        return switch (effective) {
            case SEQUENTIAL -> sequential(spawns, playerIndex);
            case TEAM -> {
                String team = teamId == null ? "" : teamId.trim();
                yield team.isEmpty()
                        ? weightedRandom(spawns, playerIndex, seed)
                        : teamShared(spawns, team, playerIndex, seed);
            }
            default -> weightedRandom(spawns, playerIndex, seed);
        };
    }

    /**
     * 为玩家挑一个出生点：权重随机，种子由 {@code seed + playerIndex} 决定。
     *
     * <p>保留三参数旧签名 = {@link SpawnStrategy#RANDOM} + 无队伍，保证既有调用点行为不变。</p>
     *
     * @param spawns      出生点列表（可为 null）
     * @param playerIndex 玩家进局序号（从 0 开始；不同序号尽量分散到不同出生点）
     * @param seed        战局级种子（建议传实例创建时间/战局 id 哈希，保证一局内稳定）
     * @return 选中的出生点；列表为空时返回 null
     */
    public static RaidDefinition.SpawnPoint pick(List<RaidDefinition.SpawnPoint> spawns, int playerIndex, long seed) {
        return pick(spawns, playerIndex, seed, SpawnStrategy.RANDOM, null);
    }

    // ------------------------------------------------------------------ 策略分支

    /**
     * 顺序策略：{@code spawns[floorMod(playerIndex, size)]}，遇 null 向后找第一个非 null。
     *
     * <p>用 {@link Math#floorMod} 而不是 {@code %}：玩家序号理论上不会是负数，但 floorMod 让
     * "-1 → 最后一个点"这种回绕语义成立，成本为零，省得以后有人传负下标时拿到 null。</p>
     */
    private static RaidDefinition.SpawnPoint sequential(List<RaidDefinition.SpawnPoint> spawns, int playerIndex) {
        int size = spawns.size();
        int index = Math.floorMod(playerIndex, size);
        RaidDefinition.SpawnPoint spawn = spawns.get(index);
        return spawn != null ? spawn : nearestNonNull(spawns, index);
    }

    /**
     * 队伍共用策略：按本局种子把出生点下标洗牌，队号取对应槽位。
     *
     * <p>26 期改成「每局随机、同队共用」（用户反馈：默认同队共用，但每局要换出生点）：</p>
     * <ol>
     *   <li>先按 {@code seed} 对下标做 Fisher–Yates 洗牌——同一个种子下所有人算出的顺序完全一致；</li>
     *   <li>{@code team-<n>}（{@link TeamAllocator} 形态）取槽位 {@code (n - 1) mod size}；</li>
     *   <li>其它自定义队名用 {@code hashCode} 落槽位，同队恒定（不同队有概率撞点）。</li>
     * </ol>
     *
     * <p>队伍 id 存在但解析不出序号时<b>不</b>退化成随机：退化成随机会让同一支队伍的不同成员
     * 落到不同点，直接违背"同队共用一处"的语义。</p>
     */
    private static RaidDefinition.SpawnPoint teamShared(List<RaidDefinition.SpawnPoint> spawns,
                                                        String teamId,
                                                        int playerIndex,
                                                        long seed) {
        int size = spawns.size();
        if (size <= 0) {
            return null;
        }
        String key = teamId == null ? "" : teamId.trim();
        if (key.isEmpty()) {
            return weightedRandom(spawns, playerIndex, seed);
        }
        List<Integer> order = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            order.add(i);
        }
        Random random = new Random(mixSeed(seed) * 31L + 0x5F3759DFL);
        for (int i = size - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            Collections.swap(order, i, j);
        }
        int ordinal = teamOrdinal(key);
        int slot = ordinal >= 0 ? Math.floorMod(ordinal, size) : Math.floorMod(key.hashCode(), size);
        int index = order.get(slot);
        RaidDefinition.SpawnPoint spawn = spawns.get(index);
        return spawn != null ? spawn : nearestNonNull(spawns, index);
    }

    /**
     * @return {@code team-<n>} 的零基序号（{@code team-1} → 0）；非该形态返回 -1
     */
    private static int teamOrdinal(String teamId) {
        if (teamId == null || !teamId.startsWith(TEAM_ID_PREFIX)) {
            return -1;
        }
        try {
            return Integer.parseInt(teamId.substring(TEAM_ID_PREFIX.length())) - 1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    /**
     * 加权随机：展开式权重累加 + 固定种子。
     *
     * @return 选中的点；列表全 null 时返回 null
     */
    private static RaidDefinition.SpawnPoint weightedRandom(List<RaidDefinition.SpawnPoint> spawns,
                                                            int playerIndex,
                                                            long seed) {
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
        // 递增 playerIndex，同一局所有玩家会几乎落到同一个出生点。
        //
        // B11（用户 m08885 第 1 条「连续 2 次进入对局都是同一个出生点」）：光把 playerIndex 打散
        // 不够——种子本身来自毫秒时间戳，而 Random 对相邻种子的首次 nextDouble 同样高度相关。
        // 实测只差 1ms 时两局同点率 100%、差 60 秒仍有 17.2%（理想 25%）。所以先用 mixSeed
        // 把种子推到雪崩距离之外，再叠 playerIndex 的黄金比例偏移。
        Random random = new Random(mixSeed(seed) + playerIndex * GOLDEN);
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
