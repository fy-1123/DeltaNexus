package com.deltanexus.system.client.extract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 撤离点客户端状态缓存（0.6.0Beta / W3）。
 *
 * <p>由 {@code S2CExtractionStatesPacket} 的客户端处理器填充，由撤离 HUD 读取。
 * 本类只保存数据，不涉及任何渲染逻辑。</p>
 *
 * <p><b>契约</b>：W3-B 的协议包客户端处理器会调用
 * {@link #setStates(List)} / {@link #setResult(String, long, String)}；
 * W3-D 的 HUD 会读取 {@link #states()} / {@link #result()}。
 * 修改这些签名前必须同步两侧实现。</p>
 */
public final class ClientExtractState {

    /** 单个撤离点在客户端的显示状态。 */
    public record Entry(String pointId,
                        String displayNameKey,
                        int phaseOrdinal,
                        String requirementSummary,
                        int secondsRemaining,
                        double centerX,
                        double centerY,
                        double centerZ,
                        String dimension) {

        /**
         * 与给定坐标的水平距离（方块数）。
         *
         * <p>只算水平距离：撤离点判定本身就是「水平范围 + y 区间」，而且玩家关心的是
         * 「走过去还要多远」，不是直线三维距离（垂直差 100 格但水平重合的情况不该显示 100）。</p>
         *
         * @return 水平距离；坐标或维度无效时返回 {@code -1}
         */
        public double horizontalDistanceTo(String dimensionId, double x, double z) {
            if (dimension == null || dimensionId == null || !dimension.equals(dimensionId)) {
                return -1.0D;
            }
            double dx = centerX - x;
            double dz = centerZ - z;
            return Math.sqrt(dx * dx + dz * dz);
        }

        /**
         * 从给定坐标指向本撤离点的水平方位角（度，0 = 正南 +Z，顺时针）。
         *
         * <p>客户端用它转箭头方向；约定与 Minecraft 的 yaw 一致（0 = +Z，90 = -X），
         * 这样 HUD 里可以直接 {@code Math.round(yaw / 45) * 45} 取八个方向。</p>
         *
         * @return 方位角（度）；维度不符或坐标无效时返回 {@code 0}
         */
        public double bearingFrom(String dimensionId, double x, double z) {
            if (dimension == null || dimensionId == null || !dimension.equals(dimensionId)) {
                return 0.0D;
            }
            double dx = centerX - x;
            double dz = centerZ - z;
            return Math.toDegrees(Math.atan2(-dx, dz));
        }
    }

    /** 撤离/结算结果（撤离成功、死亡、超时、终局）。 */
    public record Result(String reason, long lootValue, String detailKey) {
    }

    /** 阶段序数（与 {@code ExtractTimer.Phase} 的 ordinal 对齐，客户端不 import 服务端类）。 */
    public static final int PHASE_WAITING_WARMUP = 0;
    public static final int PHASE_WAITING_REQUIREMENT = 1;
    public static final int PHASE_COUNTING = 2;
    public static final int PHASE_DONE = 3;

    private static volatile List<Entry> states = List.of();
    private static volatile Result result = null;

    private ClientExtractState() {
    }

    /** 收到状态推送时整体替换。 */
    public static void setStates(List<Entry> entries) {
        states = entries == null || entries.isEmpty()
                ? List.of()
                : Collections.unmodifiableList(new ArrayList<>(entries));
    }

    /** 当前撤离点状态列表（只读）。 */
    public static List<Entry> states() {
        return states;
    }

    /** 是否已收到至少一个撤离点状态。 */
    public static boolean hasStates() {
        return !states.isEmpty();
    }

    /** 是否收到过任何状态推送。 */
    public static boolean received() {
        return !states.isEmpty() || result != null;
    }

    /** 按点位 id 查找状态，找不到返回 null。 */
    public static Entry entry(String pointId) {
        if (pointId == null) {
            return null;
        }
        for (Entry entry : states) {
            if (pointId.equals(entry.pointId())) {
                return entry;
            }
        }
        return null;
    }

    /**
     * 某撤离点的剩余秒数。
     *
     * <p>未收到该点位时返回 {@code -1}（而不是 0），便于界面区分「没有这个点位」与
     * 「倒计时已归零」两种语义。</p>
     */
    public static int secondsLeft(String pointId) {
        Entry entry = entry(pointId);
        return entry == null ? -1 : entry.secondsRemaining();
    }

    /** 是否有待展示的结算结果（HUD / 命令可用它决定要不要画结果行）。 */
    public static boolean hasResult() {
        return result != null;
    }

    /** 收到撤离/结算结果。 */
    public static void setResult(String reason, long lootValue, String detailKey) {
        result = new Result(reason, lootValue, detailKey);
    }

    /** 最近一次结果，没有则 null。 */
    public static Result result() {
        return result;
    }

    /** 清除结果（例如 HUD 展示完毕后）。 */
    public static void clearResult() {
        result = null;
    }

    /** 离开战局/断线时整体清空。 */
    public static void clear() {
        states = List.of();
        result = null;
    }
}
