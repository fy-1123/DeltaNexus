package com.deltanexus.system.network.packet;

import java.util.ArrayList;
import java.util.List;

/**
 * 点位标记的公共类型与纯逻辑（0.6.0Beta W12 点位显示系统）。
 *
 * <p>{@link PointMarkersPacket}（S2C）与客户端叠加层
 * （{@code com.deltanexus.system.client.points}）共用本类的<b>类型常量</b>、
 * <b>{@link MarkerPoint} 记录</b>与<b>过滤/配色</b>逻辑。放在网络包里而不是客户端包里，
 * 是因为服务端要构造标记列表、客户端要渲染，双方都得能引到同一份定义；本类<b>不 import
 * 任何 Minecraft 类</b>，因此专用服务端与 GameTest 都能直接加载。</p>
 *
 * <p><b>颜色</b>由类型决定（{@link #colorOf}），服务端也把颜色写进包里，客户端拿到就用，
 * 这样以后想按配置改配色只需要改服务端一处。</p>
 */
public final class PointMarkersTypes {

    /** 出生点（战局出生点 / 爆破攻防出生点）。 */
    public static final int TYPE_SPAWN = 0;

    /** 撤离点。 */
    public static final int TYPE_EXTRACT = 1;

    /** C4 安放点（下包点）。 */
    public static final int TYPE_BOMB_PLANT = 2;

    /** C4 拆包点。 */
    public static final int TYPE_BOMB_DEFUSE = 3;

    /** 购买区中心。 */
    public static final int TYPE_BUY_ZONE = 4;

    /** 刷兵点（{@code spawners.json} 里登记的散点）。 */
    public static final int TYPE_SPAWNER = 5;

    /** 类型数量（含 0）。 */
    public static final int TYPE_COUNT = 6;

    /** 单条标签最长字符数（与服务端的写法保持一致，避免截断出歧义）。 */
    public static final int MAX_LABEL = 96;

    private PointMarkersTypes() {
    }

    /**
     * 一个点位标记（不可变）。
     *
     * @param type  类型（{@code TYPE_*}）
     * @param x     世界 x
     * @param y     世界 y
     * @param z     世界 z
     * @param label 显示标签（配置 id / 组名；客户端原样显示）
     * @param color ARGB 颜色（{@link #colorOf}）
     */
    public record MarkerPoint(int type, double x, double y, double z, String label, int color) {

        /** 紧凑构造器：标签与颜色兜底，避免下发 null。 */
        public MarkerPoint {
            label = label == null ? "" : label;
            if (label.length() > MAX_LABEL) {
                label = label.substring(0, MAX_LABEL);
            }
            if (color == 0) {
                color = colorOf(type);
            }
        }
    }

    /**
     * 按类型造一个标记（颜色自动取）。
     *
     * @param type  类型
     * @param x     x
     * @param y     y
     * @param z     z
     * @param label 标签
     * @return 标记
     */
    public static MarkerPoint of(int type, double x, double y, double z, String label) {
        return new MarkerPoint(type, x, y, z, label, colorOf(type));
    }

    /**
     * 类型是否合法。
     *
     * @param type 类型
     * @return 合法返回 true
     */
    public static boolean validType(int type) {
        return type >= 0 && type < TYPE_COUNT;
    }

    /**
     * 类型 → ARGB 颜色（不透明，保证在天空/地形上都看得清）。
     *
     * @param type 类型（非法按 {@link #TYPE_SPAWN}）
     * @return ARGB
     */
    public static int colorOf(int type) {
        return switch (type) {
            case TYPE_EXTRACT -> 0xFF4CAF50;      // 绿：撤离
            case TYPE_BOMB_PLANT -> 0xFFE53935;   // 红：下包
            case TYPE_BOMB_DEFUSE -> 0xFF42A5F5;  // 蓝：拆包
            case TYPE_BUY_ZONE -> 0xFFFFB300;     // 琥珀：购买区
            case TYPE_SPAWNER -> 0xFF9E9E9E;      // 灰：刷兵点
            default -> 0xFFE3B653;                // 金（DnUiTheme.HOVER_BORDER）：出生点
        };
    }

    /**
     * 类型 → 语言键（客户端做类型标签用；缺键时客户端退回缩写）。
     *
     * @param type 类型
     * @return 语言键，例 {@code "point.dn.type.extract"}
     */
    public static String labelKeyOf(int type) {
        return switch (type) {
            case TYPE_EXTRACT -> "point.dn.type.extract";
            case TYPE_BOMB_PLANT -> "point.dn.type.bomb_plant";
            case TYPE_BOMB_DEFUSE -> "point.dn.type.bomb_defuse";
            case TYPE_BUY_ZONE -> "point.dn.type.buy_zone";
            case TYPE_SPAWNER -> "point.dn.type.spawner";
            default -> "point.dn.type.spawn";
        };
    }

    /**
     * 类型 → 短标签（客户端缺语言键时的兜底，纯 ASCII，避免依赖字体）。
     *
     * @param type 类型
     * @return 例 {@code "SPAWN"} / {@code "EXT"} / {@code "C4"} / {@code "DF"} / {@code "BUY"} / {@code "Mob"}
     */
    public static String shortLabelOf(int type) {
        return switch (type) {
            case TYPE_EXTRACT -> "EXT";
            case TYPE_BOMB_PLANT -> "C4";
            case TYPE_BOMB_DEFUSE -> "DF";
            case TYPE_BUY_ZONE -> "BUY";
            case TYPE_SPAWNER -> "Mob";
            default -> "SPAWN";
        };
    }

    /**
     * 过滤：只保留距给定坐标 {@code radius} 格以内的点位（纯逻辑，GameTest 直接覆盖）。
     *
     * <p>半径按<b>三维直线距离</b>算；{@code radius <= 0} 视为不过滤（返回全部）；
     * 顺序保持不变，方便客户端稳定绘制。</p>
     *
     * @param points 点位列表（null 视为空表）
     * @param x      中心 x
     * @param y      中心 y
     * @param z      中心 z
     * @param radius 半径（格）
     * @return 过滤后的新列表（不可变）
     */
    public static List<MarkerPoint> within(List<MarkerPoint> points, double x, double y, double z,
                                           double radius) {
        if (points == null || points.isEmpty()) {
            return List.of();
        }
        if (!(radius > 0.0D)) {
            return List.copyOf(points);
        }
        double limit = radius * radius;
        List<MarkerPoint> out = new ArrayList<>(points.size());
        for (MarkerPoint point : points) {
            if (point == null) {
                continue;
            }
            double dx = point.x() - x;
            double dy = point.y() - y;
            double dz = point.z() - z;
            if (dx * dx + dy * dy + dz * dz <= limit) {
                out.add(point);
            }
        }
        return List.copyOf(out);
    }

    /**
     * 过滤：只保留给定类型的点位。
     *
     * @param points 点位列表（null 视为空表）
     * @param type   类型
     * @return 过滤后的新列表（不可变）
     */
    public static List<MarkerPoint> ofType(List<MarkerPoint> points, int type) {
        if (points == null || points.isEmpty()) {
            return List.of();
        }
        List<MarkerPoint> out = new ArrayList<>(points.size());
        for (MarkerPoint point : points) {
            if (point != null && point.type() == type) {
                out.add(point);
            }
        }
        return List.copyOf(out);
    }

    /**
     * 缓存维度与当前维度是否匹配（纯逻辑，测试直接覆盖）。
     *
     * <p>任一方为空一律不匹配：服务端还没发过（缓存空）或本地没有世界时，
     * 宁可什么都不画，也不要把上一个服务器的点位画出来。</p>
     *
     * @param cached  包里的维度 id（null/空 = 还没收到过）
     * @param current 本地当前维度 id（null/空 = 没有世界）
     * @return 匹配返回 true
     */
    public static boolean matchesDimension(String cached, String current) {
        if (cached == null || cached.isBlank() || current == null || current.isBlank()) {
            return false;
        }
        return cached.trim().equals(current.trim());
    }

    /**
     * 渲染优先级（越小越先画；同屏点位过多时客户端按它取舍，保证关键类型不被刷兵点挤掉）。
     *
     * @param type 类型
     * @return 优先级，0 最高
     */
    public static int priorityOf(int type) {
        return switch (type) {
            case TYPE_EXTRACT -> 0;
            case TYPE_BOMB_PLANT, TYPE_BOMB_DEFUSE -> 1;
            case TYPE_SPAWN -> 2;
            case TYPE_BUY_ZONE -> 3;
            default -> 4;
        };
    }
}
