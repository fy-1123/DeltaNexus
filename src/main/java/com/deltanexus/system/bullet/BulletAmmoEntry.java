package com.deltanexus.system.bullet;

import java.util.List;
import java.util.Locale;

/**
 * 一条可选的「弹种 × 等级」（服务端侧，W13 #7）。
 *
 * <p>为什么需要它：TACZ 的所有弹药共用一个物品 {@code tacz:ammo}，真正区分弹种的是 TACZ 的
 * AmmoId（如 {@code tacz:308}）。因此「子弹身份」不能只用等级表示，必须由
 * {@code (ammoId, level)} 二元组建模；R 键轮盘、选择包、换弹推演都以本记录为最小单位。</p>
 *
 * <p>纯数据记录，不含 TACZ / MC 类型，可在 GameTest 与无 TACZ 环境安全使用。</p>
 *
 * @param ammoId 弹种 id（小写；空串 = 未知弹种，调用方按等级回落）
 * @param level  等级（≥1）
 */
public record BulletAmmoEntry(String ammoId, int level) {

    public BulletAmmoEntry {
        ammoId = ammoId == null ? "" : ammoId.trim().toLowerCase(Locale.ROOT);
        level = BulletTier.clampLevel(level);
    }

    /**
     * 是否匹配给定弹种与等级。
     *
     * @param otherAmmoId 弹种 id（null/空白 → 空串）
     * @param otherLevel  等级
     * @return 完全匹配返回 {@code true}
     */
    public boolean matches(String otherAmmoId, int otherLevel) {
        String key = otherAmmoId == null ? "" : otherAmmoId.trim().toLowerCase(Locale.ROOT);
        return this.level == otherLevel && this.ammoId.equals(key);
    }

    /**
     * 在条目里找最高等级的条目（短按 R 优先装填它）。
     *
     * @param entries 候选（可为 {@code null}）
     * @return 最高等级条目；空列表 → {@code null}
     */
    public static BulletAmmoEntry highest(List<BulletAmmoEntry> entries) {
        BulletAmmoEntry best = null;
        if (entries != null) {
            for (BulletAmmoEntry entry : entries) {
                if (entry == null) {
                    continue;
                }
                if (best == null || entry.level() > best.level()) {
                    best = entry;
                }
            }
        }
        return best;
    }

    /**
     * 把条目转换成并行数组（供网络包编码）。
     *
     * @param entries 条目列表（可为 {@code null}）
     * @return 长度为 2 的数组：{@code [String[] ammoIds, int[] levels]}
     */
    public static Object[] toParallelArrays(List<BulletAmmoEntry> entries) {
        int size = entries == null ? 0 : entries.size();
        String[] ids = new String[size];
        int[] levels = new int[size];
        for (int i = 0; i < size; i++) {
            BulletAmmoEntry entry = entries.get(i);
            ids[i] = entry == null ? "" : entry.ammoId();
            levels[i] = entry == null ? 0 : entry.level();
        }
        return new Object[]{ids, levels};
    }
}
