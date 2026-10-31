package com.deltanexus.system.loot;

import com.google.gson.JsonObject;

import net.minecraft.util.RandomSource;

/**
 * 战利品树节点（W7 插件式表结构：表 → 集合 → 条目 / 集合，可递归）。
 *
 * <p>只有两个实现：</p>
 * <ul>
 *   <li>{@link LootEntry}：叶子（物品 / 货币 / 指令）；</li>
 *   <li>{@link LootCollection}：集合（可再套集合，最多 {@link LootCollection#MAX_DEPTH} 层）。</li>
 * </ul>
 *
 * <p>「概率」在整棵树里统一用 0..100 的百分比表示，语义与 PhatLoots 的 {@code Probability}
 * 一致：100 = 必出，0 = 永不出。</p>
 */
public sealed interface LootNode permits LootEntry, LootCollection {

    /** @return 概率百分比（0..100） */
    double probability();

    /** @return 展示用名称（集合名 / 条目 id），用于日志与诊断 */
    String displayName();

    /** @return 该节点的 JSON 形式（v2 schema） */
    JsonObject toJson();

    /**
     * 按概率判定是否命中，<b>不</b>推进随机数的情况：概率 &gt;= 100 直接 true，
     * 概率 &lt;= 0 直接 false。这样 {@code probability: 100} 的表在固定种子下完全可预测。
     *
     * @param random 随机源（可为 null —— null 时视作必中）
     * @return 是否命中
     */
    default boolean passes(RandomSource random) {
        double probability = probability();
        if (probability >= 100.0D) {
            return true;
        }
        if (probability <= 0.0D) {
            return false;
        }
        if (random == null) {
            return true;
        }
        return random.nextDouble() * 100.0D < probability;
    }
}
