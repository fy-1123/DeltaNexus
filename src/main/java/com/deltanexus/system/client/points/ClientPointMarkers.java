package com.deltanexus.system.client.points;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.deltanexus.system.network.packet.PointMarkersTypes;
import com.deltanexus.system.network.packet.PointMarkersTypes.MarkerPoint;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * 客户端点位缓存（0.6.0Beta W12 点位显示系统）。
 *
 * <p>服务端通过 {@code PointMarkersPacket} 把「当前维度已配置的点位」推过来，
 * 这里只做三件事：</p>
 * <ol>
 *   <li><b>存</b>：{@link #accept(String, List)} 覆盖式写入（服务端每次发全量）；</li>
 *   <li><b>过滤</b>：{@link #visible(String)} 按「本地维度 == 包里的维度」筛一遍
 *       （切维度与包到达之间有竞态，必须比对，否则会把 A 维度标记画到 B 维度里）；
 *       再按本地开关 {@link #hidden()} 决定是否整体隐藏；</li>
 *   <li><b>排序</b>：按距离从远到近（远的先画，近的压在上面，重叠时近处信息优先）。</li>
 * </ol>
 *
 * <p><b>为什么缓存而不是每帧读包</b>：包只在登录 / 换维度 / 开关 / 配置改动时到达，
 * 渲染每帧都跑，缓存一份最省。{@link #accept} 由网络包在客户端主线程调用。</p>
 */
public final class ClientPointMarkers {

    /** 屏幕上最多绘制多少个标记（防止配置炸了导致每帧画几千个）。 */
    public static final int MAX_DRAWN = 64;

    /** 超过这个距离（格）的标记不画（太远的点位没有战术意义，还挡视线）。 */
    public static final double MAX_RANGE = 256.0D;

    private static volatile String dimension = "";
    private static volatile List<MarkerPoint> markers = List.of();
    private static volatile boolean hidden = false;

    private ClientPointMarkers() {
    }

    /**
     * 写入服务端下发的一批点位（覆盖式）。
     *
     * @param dimensionId 包里的维度 id（null 按空串）
     * @param points      点位列表（null 按空表）
     */
    public static void accept(String dimensionId, List<MarkerPoint> points) {
        dimension = dimensionId == null ? "" : dimensionId;
        markers = points == null ? List.of() : List.copyOf(points);
    }

    /** 清空（断线时调用，避免把上一个服务器的点位带到下一个）。 */
    public static void clear() {
        dimension = "";
        markers = List.of();
    }

    /** @return 缓存的所有点位（不可变） */
    public static List<MarkerPoint> markers() {
        return markers;
    }

    /** @return 缓存对应的维度 id（空串 = 未知） */
    public static String dimension() {
        return dimension;
    }

    /** @return 本地是否整体隐藏了点位 */
    public static boolean hidden() {
        return hidden;
    }

    /**
     * 切换本地隐藏（只影响本客户端，不打扰服务端）。
     *
     * @return 切换后的「是否隐藏」
     */
    public static boolean toggleHidden() {
        hidden = !hidden;
        return hidden;
    }

    /**
     * 本地维度 id。
     *
     * @return 例 {@code "minecraft:overworld"}；没有世界时为空串
     */
    public static String clientDimension() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.level == null) {
            return "";
        }
        return minecraft.level.dimension().location().toString();
    }

    /**
     * 当前应该绘制哪些点位：维度一致 + 没被本地隐藏 + 按距离从远到近（最多
     * {@link #MAX_DRAWN} 条）。
     *
     * @param cameraX 摄像机 x
     * @param cameraY 摄像机 y
     * @param cameraZ 摄像机 z
     * @return 已排序的点位列表（不可变）
     */
    public static List<MarkerPoint> drawn(double cameraX, double cameraY, double cameraZ) {
        if (hidden) {
            return List.of();
        }
        List<MarkerPoint> source = visible(clientDimension());
        if (source.isEmpty()) {
            return List.of();
        }
        List<MarkerPoint> sorted = new ArrayList<>(source.size());
        for (MarkerPoint point : source) {
            double dx = point.x() - cameraX;
            double dy = point.y() - cameraY;
            double dz = point.z() - cameraZ;
            if (dx * dx + dy * dy + dz * dz <= MAX_RANGE * MAX_RANGE) {
                sorted.add(point);
            }
        }
        sorted.sort(Comparator.comparingDouble(point -> -distanceSqr(point, cameraX, cameraY, cameraZ)));
        if (sorted.size() > MAX_DRAWN) {
            return List.copyOf(sorted.subList(0, MAX_DRAWN));
        }
        return List.copyOf(sorted);
    }

    /**
     * 按维度过滤（纯逻辑，测试直接覆盖）。
     *
     * <p>空维度（服务端还没发过 / 断线）一律返回空表；包维度与当前维度都不为空且不等时也返回空表。</p>
     *
     * @param currentDimension 本地维度 id
     * @return 与当前维度匹配的点位（不可变）
     */
    public static List<MarkerPoint> visible(String currentDimension) {
        if (!PointMarkersTypes.matchesDimension(dimension, currentDimension)) {
            return List.of();
        }
        return markers;
    }

    /**
     * 类型显示文本：优先语言键，缺键退回 ASCII 缩写。
     *
     * @param type 类型
     * @return 显示文本（永不为裸键名）
     */
    public static String typeText(int type) {
        String key = PointMarkersTypes.labelKeyOf(type);
        String translated = Component.translatable(key).getString();
        return translated == null || translated.isEmpty() || translated.equals(key)
                ? PointMarkersTypes.shortLabelOf(type)
                : translated;
    }

    /**
     * 距离平方（排序用，避免开方）。
     *
     * @param point   点位
     * @param cameraX 摄像机 x
     * @param cameraY 摄像机 y
     * @param cameraZ 摄像机 z
     * @return 距离平方
     */
    public static double distanceSqr(MarkerPoint point, double cameraX, double cameraY, double cameraZ) {
        if (point == null) {
            return Double.MAX_VALUE;
        }
        double dx = point.x() - cameraX;
        double dy = point.y() - cameraY;
        double dz = point.z() - cameraZ;
        return dx * dx + dy * dy + dz * dz;
    }
}
