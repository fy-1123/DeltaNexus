package com.deltanexus.system.extract;

import java.util.List;
import java.util.Map;

/**
 * 撤离点需求判定与配置校验（0.6.0Beta W3-A）。
 *
 * <p><b>纯函数</b>：不依赖 Minecraft 世界 / 实体，只接受 primitive、{@link Map} 与已解析的
 * {@link ExtractPoint}，便于 W3-B 运行时判定与 GameTest 直接单测。</p>
 */
public final class ExtractRequirementChecker {

    private ExtractRequirementChecker() {
    }

    /**
     * 拉闸判定。
     *
     * @param pulled    已拉下的闸数量
     * @param total     闸点总数
     * @param needAll   {@code requirement.levers.need_all}
     * @param needCount {@code requirement.levers.need_count}
     * @return {@code need_all} 时要求 {@code total > 0} 且 {@code pulled >= total}；
     *         否则要求 {@code pulled >= need_count}
     */
    public static boolean levers(int pulled, int total, boolean needAll, int needCount) {
        if (needAll) {
            return total > 0 && pulled >= total;
        }
        return pulled >= needCount;
    }

    /**
     * 物品判定：每种物品数量都要足够。
     *
     * @param inventoryCounts 玩家持有数量表（物品 id → 数量，可为 null/空 = 全 0）
     * @param need            需求条目列表（可为 null/空 = 无需物品）
     * @return 全部满足返回 true
     */
    public static boolean items(Map<String, Integer> inventoryCounts,
                                List<ExtractRequirement.Entry> need) {
        if (need == null || need.isEmpty()) {
            return true;
        }
        for (ExtractRequirement.Entry entry : need) {
            if (entry == null || entry.item().isEmpty() || entry.count() <= 0) {
                continue; // 坏条目 / 0 数量视为无需该物品
            }
            int available = 0;
            if (inventoryCounts != null) {
                Integer value = inventoryCounts.get(entry.item());
                available = value == null ? 0 : Math.max(0, value);
            }
            if (available < entry.count()) {
                return false;
            }
        }
        return true;
    }

    /**
     * 货币判定。
     *
     * @param balance 当前余额
     * @param amount  需要的金额（≤0 视为免费）
     * @return 余额是否足够
     */
    public static boolean currency(long balance, long amount) {
        return amount <= 0L || balance >= amount;
    }

    /**
     * 配置合法性校验（方案 §5.4：{@code round_end} 仅 {@code lever} 模式可用）。
     *
     * @param point 撤离点（可为 null）
     * @return 合法返回 true
     */
    public static boolean validate(ExtractPoint point) {
        if (point == null) {
            return false;
        }
        if (point.id().isEmpty()) {
            return false;
        }
        if (point.dimension().trim().isEmpty()) {
            return false;
        }
        ExtractTime time = point.time();
        if (time == null || time.warmupSeconds() < 0 || time.openSeconds() < 0
                || time.staySeconds() < 0 || time.roundSeconds() < 0) {
            return false;
        }
        if (point.maxOpens() < 0) {
            return false;
        }
        ExtractRequirement requirement = point.requirement();
        if (requirement == null) {
            return false;
        }
        if (point.settlement() == null) {
            return false;
        }
        // round_end 仅在拉闸开放后统一撤离，语义上必须依赖 lever 需求
        if (point.settlement() == ExtractSettlementMode.ROUND_END
                && requirement.mode() != ExtractRequirement.Mode.LEVER) {
            return false;
        }
        if (point.shape() == ExtractShape.BOX) {
            ExtractPoint.Box box = point.box();
            if (box == null) {
                return false;
            }
            return Double.isFinite(box.minX()) && Double.isFinite(box.minY())
                    && Double.isFinite(box.minZ()) && Double.isFinite(box.maxX())
                    && Double.isFinite(box.maxY()) && Double.isFinite(box.maxZ())
                    && box.minX() <= box.maxX() && box.minY() <= box.maxY()
                    && box.minZ() <= box.maxZ();
        }
        if (point.shape() == ExtractShape.CYLINDER) {
            ExtractPoint.Cylinder cylinder = point.cylinder();
            if (cylinder == null) {
                return false;
            }
            return Double.isFinite(cylinder.x()) && Double.isFinite(cylinder.y())
                    && Double.isFinite(cylinder.z()) && Double.isFinite(cylinder.radius())
                    && Double.isFinite(cylinder.height())
                    && cylinder.radius() >= 0.0D && cylinder.height() >= 0.0D;
        }
        return false;
    }
}
