package com.deltanexus.system.tool;

/**
 * 世界坐标 → 屏幕坐标的投影（0.6.0Beta W12 点位显示系统）。
 *
 * <p>客户端叠加层（{@code com.deltanexus.system.client.points.PointMarkersOverlay}）要把
 * 服务端下发的点位画到屏幕上，核心就三步：</p>
 * <ol>
 *   <li>点位坐标减去摄像机坐标，得到<b>世界相对向量</b>；</li>
 *   <li>用摄像机朝向四元数的<b>共轭</b>把它旋到<b>摄像机局部空间</b>（本类的
 *       {@link #rotateByQuaternion}）；</li>
 *   <li>按透视投影公式压到屏幕：{@code f = (h/2) / tan(fov/2)}，
 *       {@code sx = w/2 + x * f / depth}，{@code sy = h/2 - y * f / depth}。</li>
 * </ol>
 *
 * <p>摄像机局部空间里<b>前方是 -Z</b>（与 OpenGL / Minecraft 的摄像机约定一致），
 * 所以深度取 {@code -z}；深度 &le; {@link #MIN_DEPTH} 的点在摄像机后面或紧贴镜头，
 * 一律判为不可见（避免除零与「背后的点位画到屏幕中央」）。</p>
 *
 * <p><b>为什么不用 JOML / Camera 类</b>：本类刻意只用 {@code double} 运算、不 import 任何
 * Minecraft 或客户端类型，这样既能被专用服务端加载，又能被 GameTest 直接覆盖
 * （见 {@code com.deltanexus.system.test.PointMarkerTests}）。四元数旋转按
 * {@code t = 2 * (q.xyz × v)}、{@code v' = v + q.w * t + q.xyz × t} 手写展开。</p>
 */
public final class PointProjection {

    /** 可见的最小深度（格）。小于等于它的点位视为在镜头后方。 */
    public static final double MIN_DEPTH = 0.1D;

    /** 屏幕边缘容差：投影点允许超出可视区多少像素仍算「可见」（用于边缘标签）。 */
    public static final double EDGE_MARGIN = 0.0D;

    private PointProjection() {
    }

    /**
     * 投影结果。
     *
     * @param x       屏幕 x（像素，原点左上）
     * @param y       屏幕 y（像素，原点左上）
     * @param depth   摄像机前方深度（格，恒 &gt; 0 才可能有意义）
     * @param visible 是否落在屏幕内且位于镜头前方
     */
    public record Screen(double x, double y, double depth, boolean visible) {

        /** @return 不可见的投影结果（坐标置 0） */
        public static Screen hidden(double depth) {
            return new Screen(0.0D, 0.0D, depth, false);
        }
    }

    /**
     * 把世界相对向量投影到屏幕。
     *
     * @param relX        点位相对摄像机的 x（{@code point.x - camera.x}）
     * @param relY        点位相对摄像机的 y
     * @param relZ        点位相对摄像机的 z
     * @param qx          摄像机朝向四元数 x 分量
     * @param qy          摄像机朝向四元数 y 分量
     * @param qz          摄像机朝向四元数 z 分量
     * @param qw          摄像机朝向四元数 w 分量
     * @param fovDegrees  竖直视野角（度，通常取 {@code options.fov}）
     * @param screenWidth 屏幕宽（像素）
     * @param screenHeight 屏幕高（像素）
     * @return 投影结果（永不为 {@code null}）
     */
    public static Screen project(double relX, double relY, double relZ,
                                 double qx, double qy, double qz, double qw,
                                 double fovDegrees, int screenWidth, int screenHeight) {
        // 摄像机局部空间 = 相对向量按朝向四元数的共轭旋转（共轭即分量取反）
        double[] cam = rotateByQuaternion(relX, relY, relZ, -qx, -qy, -qz, qw);
        double depth = -cam[2];
        if (depth <= MIN_DEPTH) {
            return Screen.hidden(depth);
        }
        double f = fovScale(fovDegrees, screenHeight);
        double sx = screenWidth / 2.0D + cam[0] * f / depth;
        double sy = screenHeight / 2.0D - cam[1] * f / depth;
        boolean visible = sx >= -EDGE_MARGIN && sx <= screenWidth + EDGE_MARGIN
                && sy >= -EDGE_MARGIN && sy <= screenHeight + EDGE_MARGIN;
        return new Screen(sx, sy, depth, visible);
    }

    /**
     * 用单位四元数旋转向量。
     *
     * @param x  向量 x
     * @param y  向量 y
     * @param z  向量 z
     * @param qx 四元数 x
     * @param qy 四元数 y
     * @param qz 四元数 z
     * @param qw 四元数 w
     * @return 旋转后的 {@code {x, y, z}}（新数组）
     */
    public static double[] rotateByQuaternion(double x, double y, double z,
                                              double qx, double qy, double qz, double qw) {
        // t = 2 * (q.xyz × v)
        double tx = 2.0D * (qy * z - qz * y);
        double ty = 2.0D * (qz * x - qx * z);
        double tz = 2.0D * (qx * y - qy * x);
        // v' = v + q.w * t + q.xyz × t
        double rx = x + qw * tx + (qy * tz - qz * ty);
        double ry = y + qw * ty + (qz * tx - qx * tz);
        double rz = z + qw * tz + (qx * ty - qy * tx);
        return new double[] {rx, ry, rz};
    }

    /**
     * 透视缩放系数：屏幕半高 / tan(半视角)。
     *
     * @param fovDegrees   竖直视野角（度；非法值按 {@code 70} 处理）
     * @param screenHeight 屏幕高
     * @return 缩放系数（恒 &gt; 0）
     */
    public static double fovScale(double fovDegrees, int screenHeight) {
        double fov = Double.isFinite(fovDegrees) && fovDegrees > 1.0D && fovDegrees < 179.0D
                ? fovDegrees : 70.0D;
        double tanHalf = Math.tan(Math.toRadians(fov) / 2.0D);
        if (tanHalf <= 1.0E-6D) {
            tanHalf = 1.0E-6D;
        }
        return (Math.max(screenHeight, 1) / 2.0D) / tanHalf;
    }

    /**
     * 两点直线距离。
     *
     * @param dx 差值 x
     * @param dy 差值 y
     * @param dz 差值 z
     * @return 距离（格）
     */
    public static double distance(double dx, double dy, double dz) {
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * 距离文本（一位小数，超出 1000 格取整）。
     *
     * @param distance 距离（格；负数按 0 处理）
     * @return 例：{@code "12.3m"} / {@code "1204m"}
     */
    public static String formatDistance(double distance) {
        double d = Math.max(0.0D, distance);
        if (!Double.isFinite(d)) {
            return "-";
        }
        if (d >= 1000.0D) {
            return Math.round(d) + "m";
        }
        return String.format(java.util.Locale.ROOT, "%.1fm", d);
    }
}
