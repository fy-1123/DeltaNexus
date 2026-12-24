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

    /** 单个拉闸点（B12-F：Xaero 地图 / HUD 用）。 */
    public record Lever(String key, double x, double y, double z) {
        public Lever {
            key = key == null ? "" : key;
        }
    }

    /** 单个撤离点在客户端的显示状态。 */
    public record Entry(String pointId,
                        String displayNameKey,
                        int phaseOrdinal,
                        String requirementSummary,
                        int secondsRemaining,
                        double centerX,
                        double centerY,
                        double centerZ,
                        String dimension,
                        String shape,
                        boolean usable,
                        double g0,
                        double g1,
                        double g2,
                        double g3,
                        double g4,
                        double g5,
                        List<Lever> levers) {

        public Entry {
            levers = levers == null ? List.of() : List.copyOf(levers);
        }

        /**
         * B12-F 之前的十七参构造（几何齐全、无拉闸点）。
         */
        public Entry(String pointId, String displayNameKey, int phaseOrdinal,
                     String requirementSummary, int secondsRemaining,
                     double centerX, double centerY, double centerZ, String dimension,
                     String shape, boolean usable,
                     double g0, double g1, double g2, double g3, double g4, double g5) {
            this(pointId, displayNameKey, phaseOrdinal, requirementSummary, secondsRemaining,
                    centerX, centerY, centerZ, dimension, shape, usable,
                    g0, g1, g2, g3, g4, g5, List.of());
        }

        /**
         * 旧九参构造（B11 之前的调用点用）。
         *
         * <p>几何缺失时 {@code shape} 为空串、{@code usable} 为 false、六个几何分量全 0——
         * 客户端据此<b>不画范围框</b>（画一个 0 体积的框没有意义，还会在原点闪一个白点）。</p>
         */
        public Entry(String pointId, String displayNameKey, int phaseOrdinal,
                     String requirementSummary, int secondsRemaining,
                     double centerX, double centerY, double centerZ, String dimension) {
            this(pointId, displayNameKey, phaseOrdinal, requirementSummary, secondsRemaining,
                    centerX, centerY, centerZ, dimension, "", false,
                    0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, List.of());
        }

        /** 按 key 找拉闸点，找不到返回 null。 */
        public Lever lever(String key) {
            if (key == null) {
                return null;
            }
            for (Lever lever : levers) {
                if (key.equals(lever.key())) {
                    return lever;
                }
            }
            return null;
        }

        /** @return 是否是盒形范围（{@code g0..g5} = minX/minY/minZ/maxX/maxY/maxZ）。 */
        public boolean boxShape() {
            return "box".equalsIgnoreCase(shape);
        }

        /** @return 是否是圆柱范围（{@code g0..g4} = x/y/z/radius/height）。 */
        public boolean cylinderShape() {
            return "cylinder".equalsIgnoreCase(shape);
        }

        /** @return 是否带可渲染的几何（形状已知且体积为正）。 */
        public boolean hasGeometry() {
            if (boxShape()) {
                return g3 > g0 && g4 > g1 && g5 > g2;
            }
            if (cylinderShape()) {
                return g3 > 0.0D;
            }
            return false;
        }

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
    /** 玩家标记的撤离点 id（B11：屏幕上只画这一个图标；空串 = 没标记）。 */
    private static volatile String markedPointId = "";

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

    /**
     * 标记一个撤离点（B11，用户 m08885 第 6 条）。
     *
     * <p>标记只影响客户端渲染：屏幕上只画被标记的那一个图标，列表界面里高亮它。
     * 传 {@code null} 或空串 = 取消标记。</p>
     */
    public static void mark(String pointId) {
        markedPointId = pointId == null ? "" : pointId;
    }

    /** @return 已标记的撤离点 id；没标记返回空串。 */
    public static String markedPointId() {
        return markedPointId;
    }

    /** @return 已标记撤离点的状态；没标记或该点位已不存在时返回 null。 */
    public static Entry marked() {
        return markedPointId.isEmpty() ? null : entry(markedPointId);
    }

    /** @return 是否已标记某个撤离点。 */
    public static boolean hasMark() {
        return !markedPointId.isEmpty();
    }

    /** 已标记的拉闸点：撤离点 id + '\u0000' + 点位 key；空串 = 没标记。 */
    private static volatile String markedLeverId = "";

    /** 一个被标记的拉闸点（所属撤离点 + 点位坐标）。 */
    public record LeverMark(Entry point, Lever lever) {
    }

    private static String leverId(String pointId, String key) {
        if (pointId == null || pointId.isEmpty() || key == null || key.isEmpty()) {
            return "";
        }
        return pointId + '\u0000' + key;
    }

    /**
     * 标记/取消一个拉闸点（B12-F）。
     *
     * <p>与撤离点标记互相独立：可以同时标记一个撤离点和一个拉闸点。传 null/空 = 取消。</p>
     */
    public static void markLever(String pointId, String key) {
        markedLeverId = leverId(pointId, key);
    }

    /** 取消拉闸点标记。 */
    public static void clearLeverMark() {
        markedLeverId = "";
    }

    /** @return 已标记拉闸点的复合 id；没标记返回空串。 */
    public static String markedLeverId() {
        return markedLeverId;
    }

    /** @return 是否有拉闸点标记。 */
    public static boolean hasLeverMark() {
        return !markedLeverId.isEmpty();
    }

    /** @return 某拉闸点是否就是当前标记；pointId/key 任一为空返回 false。 */
    public static boolean isLeverMarked(String pointId, String key) {
        String id = leverId(pointId, key);
        return !id.isEmpty() && id.equals(markedLeverId);
    }

    /** @return 已标记的拉闸点（带所属撤离点）；点位已不存在时返回 null。 */
    public static LeverMark markedLever() {
        if (markedLeverId.isEmpty()) {
            return null;
        }
        int split = markedLeverId.indexOf('\u0000');
        if (split <= 0) {
            return null;
        }
        Entry point = entry(markedLeverId.substring(0, split));
        if (point == null) {
            return null;
        }
        Lever lever = point.lever(markedLeverId.substring(split + 1));
        return lever == null ? null : new LeverMark(point, lever);
    }

    /**
     * 某点位是否就是当前标记的那一个。
     *
     * <p>用 {@code equals} 而不是 {@code ==}：{@code pointId} 是来自网络包的字符串，
     * 只有 {@code equals} 才能可靠比较。</p>
     *
     * @param pointId 待查的点位 id（可为 null）
     * @return true = 这个点被标记了
     */
    public static boolean isMarked(String pointId) {
        return pointId != null && !pointId.isEmpty() && pointId.equals(markedPointId);
    }

    /** 离开战局/断线时整体清空。 */
    public static void clear() {
        states = List.of();
        result = null;
        markedPointId = "";
        markedLeverId = "";
    }
}
