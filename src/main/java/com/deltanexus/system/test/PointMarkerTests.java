package com.deltanexus.system.test;

import java.util.ArrayList;
import java.util.List;

import com.deltanexus.system.network.packet.PointMarkersPacket;
import com.deltanexus.system.network.packet.PointMarkersTypes;
import com.deltanexus.system.network.packet.PointMarkersTypes.MarkerPoint;
import com.deltanexus.system.tool.PointMarkerService;
import com.deltanexus.system.tool.PointProjection;

import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.network.FriendlyByteBuf;

/**
 * 点位显示系统的纯逻辑测试（0.6.0Beta W12）。
 *
 * <p>覆盖四块：</p>
 * <ol>
 *   <li><b>投影</b>：{@link PointProjection} 的四元数旋转、透视压屏、深度裁剪、FOV 缩放、距离文本；</li>
 *   <li><b>过滤</b>：{@link PointMarkersTypes#within}、{@link PointMarkersTypes#ofType}、
 *       {@link PointMarkersTypes#matchesDimension}、类型合法性/配色/优先级；</li>
 *   <li><b>网络包</b>：{@link PointMarkersPacket} 的编解码往返、上限截断、非法类型兜底；</li>
 *   <li><b>选项值</b>：{@link PointMarkerService#encodeOption}/{@link PointMarkerService#decodeOption}
 *       往返、维度归一化。</li>
 * </ol>
 *
 * <p><b>纪律</b>：本类不 {@code new Item(...)} / {@code new Block(...)}，不写盘，也不引用任何
 * 客户端专用类型（投影与过滤都是纯 double 运算，专用服务端能直接跑）。</p>
 */
public final class PointMarkerTests {

    /** 注册到 GameTest 框架（由 {@code DeltaNexus} 构造器统一调用）。 */
    public static void register() {
        GameTestRegistry.register(PointMarkerTests.class);
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    private static void checkNear(GameTestHelper helper, double actual, double expected, double tolerance,
                                  String message) {
        if (Math.abs(actual - expected) > tolerance) {
            throw new IllegalStateException(message + "（实际 " + actual + "，期望 " + expected + "）");
        }
    }

    // ------------------------------------------------------------------
    // 投影
    // ------------------------------------------------------------------

    private void run_projectionCenterAndBehind(GameTestHelper helper) {
        try {
            // 摄像机朝 -Z、无旋转：正前方 10 格的点应落在屏幕正中央，深度 = 10
            PointProjection.Screen front = PointProjection.project(0.0D, 0.0D, -10.0D,
                    0.0D, 0.0D, 0.0D, 1.0D, 70.0D, 1920, 1080);
            check(helper, front.visible(), "正前方点位应可见");
            checkNear(helper, front.depth(), 10.0D, 1.0E-6D, "深度应为 10");
            checkNear(helper, front.x(), 960.0D, 1.0E-6D, "屏幕 x 应为屏幕中心");
            checkNear(helper, front.y(), 540.0D, 1.0E-6D, "屏幕 y 应为屏幕中心");

            // 摄像机背后的点（+Z 方向）不可见
            PointProjection.Screen behind = PointProjection.project(0.0D, 0.0D, 10.0D,
                    0.0D, 0.0D, 0.0D, 1.0D, 70.0D, 1920, 1080);
            check(helper, !behind.visible(), "背后的点位必须不可见");
            check(helper, behind.depth() <= PointProjection.MIN_DEPTH, "背后点位的深度应 <= MIN_DEPTH");

            // 紧贴镜头（深度 0）也不能画，避免除零
            check(helper, !PointProjection.project(0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 1.0D,
                    70.0D, 1920, 1080).visible(), "零深度点位必须不可见");
        } catch (Exception e) {
            helper.fail("projectionCenterAndBehind: " + e);
        }
    }

    private void run_projectionOffsetAndFov(GameTestHelper helper) {
        try {
            // 右前方 10 格（x=+10，深度 10）：sx = 960 + 10 * f / 10 = 960 + f
            double f = PointProjection.fovScale(70.0D, 1080);
            checkNear(helper, f, 540.0D / Math.tan(Math.toRadians(35.0D)), 1.0E-6D,
                    "fovScale 应为 半高 / tan(半视角)");
            PointProjection.Screen right = PointProjection.project(10.0D, 0.0D, -10.0D,
                    0.0D, 0.0D, 0.0D, 1.0D, 70.0D, 1920, 1080);
            checkNear(helper, right.x(), 960.0D + f, 1.0E-6D, "右侧点位屏幕 x 偏移应等于 f");
            check(helper, right.visible(), "屏幕内的点位应可见");

            // 视野角越小，同样的偏移在屏幕上越大（放大）
            double narrow = PointProjection.fovScale(30.0D, 1080);
            check(helper, narrow > f, "视野角变小应放大投影（f 应变大）");

            // 非法 FOV 按 70 处理，不能抛异常或返回 0
            checkNear(helper, PointProjection.fovScale(Double.NaN, 1080), f, 1.0E-6D,
                    "NaN 视野角应回退到 70");
            check(helper, PointProjection.fovScale(70.0D, 1080) > 0.0D, "fovScale 必须为正");
        } catch (Exception e) {
            helper.fail("projectionOffsetAndFov: " + e);
        }
    }

    private void run_projectionYawRotation(GameTestHelper helper) {
        try {
            // 绕 Y 轴 +90° 的四元数：把「正前方 (0,0,-1)」旋到「(-1,0,0)」
            double half = Math.toRadians(90.0D) / 2.0D;
            double s = Math.sin(half);
            double c = Math.cos(half);
            double[] rotated = PointProjection.rotateByQuaternion(0.0D, 0.0D, -1.0D, 0.0D, s, 0.0D, c);
            checkNear(helper, rotated[0], -1.0D, 1.0E-9D, "旋转后 x 应为 -1");
            checkNear(helper, rotated[1], 0.0D, 1.0E-9D, "旋转后 y 应为 0");
            checkNear(helper, rotated[2], 0.0D, 1.0E-9D, "旋转后 z 应为 0");

            // 单位四元数不改变向量
            double[] same = PointProjection.rotateByQuaternion(3.0D, -2.0D, 5.0D, 0.0D, 0.0D, 0.0D, 1.0D);
            checkNear(helper, same[0], 3.0D, 1.0E-9D, "单位四元数应保持 x");
            checkNear(helper, same[1], -2.0D, 1.0E-9D, "单位四元数应保持 y");
            checkNear(helper, same[2], 5.0D, 1.0E-9D, "单位四元数应保持 z");

            // 相机转了 90° 后，原本正前方的点位跑到屏幕边上（不再居中）
            PointProjection.Screen turned = PointProjection.project(0.0D, 0.0D, -10.0D,
                    0.0D, s, 0.0D, c, 70.0D, 1920, 1080);
            check(helper, Math.abs(turned.x() - 960.0D) > 100.0D, "相机转向后点位不应仍在屏幕中心");
        } catch (Exception e) {
            helper.fail("projectionYawRotation: " + e);
        }
    }

    private void run_distanceText(GameTestHelper helper) {
        try {
            checkNear(helper, PointProjection.distance(3.0D, 4.0D, 0.0D), 5.0D, 1.0E-9D, "3-4-5 距离应为 5");
            check(helper, "12.3m".equals(PointProjection.formatDistance(12.34D)),
                    "距离文本应保留一位小数，实际 " + PointProjection.formatDistance(12.34D));
            check(helper, "1204m".equals(PointProjection.formatDistance(1204.4D)),
                    "超过 1000 格应取整，实际 " + PointProjection.formatDistance(1204.4D));
            check(helper, "0.0m".equals(PointProjection.formatDistance(-5.0D)),
                    "负数应夹到 0，实际 " + PointProjection.formatDistance(-5.0D));
        } catch (Exception e) {
            helper.fail("distanceText: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 过滤 / 类型
    // ------------------------------------------------------------------

    private void run_filterByRadiusAndType(GameTestHelper helper) {
        try {
            List<MarkerPoint> points = List.of(
                    PointMarkersTypes.of(PointMarkersTypes.TYPE_EXTRACT, 0.0D, 64.0D, 0.0D, "near"),
                    PointMarkersTypes.of(PointMarkersTypes.TYPE_SPAWN, 3.0D, 64.0D, 4.0D, "edge"),
                    PointMarkersTypes.of(PointMarkersTypes.TYPE_SPAWNER, 20.0D, 64.0D, 0.0D, "far"));

            List<MarkerPoint> near = PointMarkersTypes.within(points, 0.0D, 64.0D, 0.0D, 5.0D);
            check(helper, near.size() == 2, "半径 5 应留下 2 个点位，实际 " + near.size());
            check(helper, "near".equals(near.get(0).label()) && "edge".equals(near.get(1).label()),
                    "过滤应保持原顺序");

            check(helper, PointMarkersTypes.within(points, 0.0D, 64.0D, 0.0D, 0.0D).size() == 3,
                    "半径 <= 0 应不过滤（返回全部）");
            check(helper, PointMarkersTypes.within(points, 0.0D, 64.0D, 0.0D, 4.9D).size() == 1,
                    "半径 4.9 应只剩 1 个点位（3-4-5 恰好 5 格）");
            check(helper, PointMarkersTypes.within(null, 0.0D, 0.0D, 0.0D, 5.0D).isEmpty(),
                    "null 输入应返回空表");

            List<MarkerPoint> extractOnly = PointMarkersTypes.ofType(points, PointMarkersTypes.TYPE_EXTRACT);
            check(helper, extractOnly.size() == 1, "按类型过滤应只剩 1 个撤离点");
            check(helper, extractOnly.get(0).type() == PointMarkersTypes.TYPE_EXTRACT, "类型应正确");
            check(helper, PointMarkersTypes.ofType(points, PointMarkersTypes.TYPE_SPAWNER).size() == 1,
                    "按类型过滤应只剩 1 个刷兵点");
            check(helper, PointMarkersTypes.ofType(points, PointMarkersTypes.TYPE_COUNT).isEmpty(),
                    "越界类型（TYPE_COUNT）应返回空表");
        } catch (Exception e) {
            helper.fail("filterByRadiusAndType: " + e);
        }
    }

    private void run_typesAndColors(GameTestHelper helper) {
        try {
            check(helper, PointMarkersTypes.validType(PointMarkersTypes.TYPE_SPAWN), "TYPE_SPAWN 应合法");
            check(helper, PointMarkersTypes.validType(PointMarkersTypes.TYPE_COUNT - 1), "最后一个类型应合法");
            check(helper, !PointMarkersTypes.validType(-1), "负类型应非法");
            check(helper, !PointMarkersTypes.validType(PointMarkersTypes.TYPE_COUNT), "越界类型应非法");

            java.util.Set<Integer> colors = new java.util.HashSet<>();
            for (int type = 0; type < PointMarkersTypes.TYPE_COUNT; type++) {
                int color = PointMarkersTypes.colorOf(type);
                check(helper, (color >>> 24) == 0xFF, "类型 " + type + " 的颜色应完全不透明");
                check(helper, colors.add(color), "类型 " + type + " 的颜色与其他类型重复");
                check(helper, PointMarkersTypes.labelKeyOf(type).startsWith("point.dn.type."),
                        "类型 " + type + " 的语言键前缀应为 point.dn.type.");
                check(helper, !PointMarkersTypes.shortLabelOf(type).isBlank(),
                        "类型 " + type + " 的缩写不应为空");
            }
            check(helper, PointMarkersTypes.priorityOf(PointMarkersTypes.TYPE_EXTRACT)
                            < PointMarkersTypes.priorityOf(PointMarkersTypes.TYPE_SPAWNER),
                    "撤离点应比刷兵点优先绘制");

            // 空 label 与超长 label 的兜底
            MarkerPoint empty = new MarkerPoint(PointMarkersTypes.TYPE_SPAWN, 0.0D, 0.0D, 0.0D, null, 0);
            check(helper, empty.label().isEmpty(), "null label 应归一成空串");
            check(helper, empty.color() == PointMarkersTypes.colorOf(PointMarkersTypes.TYPE_SPAWN),
                    "颜色 0 应按类型兜底");
            StringBuilder longLabel = new StringBuilder();
            for (int i = 0; i < PointMarkersTypes.MAX_LABEL + 40; i++) {
                longLabel.append('x');
            }
            MarkerPoint truncated = new MarkerPoint(PointMarkersTypes.TYPE_SPAWN, 0.0D, 0.0D, 0.0D,
                    longLabel.toString(), 0);
            check(helper, truncated.label().length() == PointMarkersTypes.MAX_LABEL,
                    "超长 label 应截断到 " + PointMarkersTypes.MAX_LABEL);
        } catch (Exception e) {
            helper.fail("typesAndColors: " + e);
        }
    }

    private void run_dimensionMatching(GameTestHelper helper) {
        try {
            check(helper, PointMarkersTypes.matchesDimension("minecraft:overworld", "minecraft:overworld"),
                    "同维度应匹配");
            check(helper, !PointMarkersTypes.matchesDimension("minecraft:overworld", "minecraft:the_nether"),
                    "跨维度不应匹配");
            check(helper, !PointMarkersTypes.matchesDimension("", "minecraft:overworld"),
                    "缓存维度为空（还没收到包）不应匹配");
            check(helper, !PointMarkersTypes.matchesDimension("minecraft:overworld", null),
                    "本地维度为空不应匹配");
            check(helper, PointMarkersTypes.matchesDimension(" minecraft:overworld ", "minecraft:overworld"),
                    "维度 id 首尾空白应被忽略");
        } catch (Exception e) {
            helper.fail("dimensionMatching: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 网络包往返
    // ------------------------------------------------------------------

    private void run_packetRoundTrip(GameTestHelper helper) {
        try {
            List<MarkerPoint> points = List.of(
                    PointMarkersTypes.of(PointMarkersTypes.TYPE_EXTRACT, 12.5D, 64.0D - 1.5D, -30.25D, "extract_a"),
                    PointMarkersTypes.of(PointMarkersTypes.TYPE_SPAWNER, 0.0D, 0.0D, 0.0D, "spawner_site"));
            PointMarkersPacket packet = new PointMarkersPacket("minecraft:overworld", points);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            PointMarkersPacket.encode(packet, buf);
            PointMarkersPacket decoded = PointMarkersPacket.decode(buf);

            check(helper, "minecraft:overworld".equals(decoded.dimension()), "维度 id 往返失败");
            check(helper, decoded.count() == 2, "点位数量往返失败，实际 " + decoded.count());
            MarkerPoint first = decoded.points().get(0);
            check(helper, first.type() == PointMarkersTypes.TYPE_EXTRACT, "类型往返失败");
            checkNear(helper, first.x(), 12.5D, 1.0E-9D, "x 往返失败");
            checkNear(helper, first.y(), 62.5D, 1.0E-9D, "y 往返失败");
            checkNear(helper, first.z(), -30.25D, 1.0E-9D, "z 往返失败");
            check(helper, "extract_a".equals(first.label()), "label 往返失败");
            check(helper, first.color() == PointMarkersTypes.colorOf(PointMarkersTypes.TYPE_EXTRACT),
                    "颜色往返失败");
            check(helper, decoded.points().get(1).type() == PointMarkersTypes.TYPE_SPAWNER,
                    "第二个点类型往返失败");
            buf.release();
        } catch (Exception e) {
            helper.fail("packetRoundTrip: " + e);
        }
    }

    private void run_packetCaps(GameTestHelper helper) {
        try {
            List<MarkerPoint> many = new ArrayList<>();
            for (int i = 0; i < PointMarkersPacket.MAX_MARKERS + 50; i++) {
                many.add(PointMarkersTypes.of(PointMarkersTypes.TYPE_SPAWNER, i, 64.0D, 0.0D, "p" + i));
            }
            PointMarkersPacket packet = new PointMarkersPacket(null, many);
            check(helper, packet.count() == PointMarkersPacket.MAX_MARKERS,
                    "超量点位应截断到 " + PointMarkersPacket.MAX_MARKERS + "，实际 " + packet.count());
            check(helper, "".equals(packet.dimension()), "null 维度应归一成空串");

            PointMarkersPacket empty = new PointMarkersPacket("minecraft:overworld", null);
            check(helper, empty.count() == 0, "null 点位列表应视为空表");

            // 编码空表 → 解码仍是空表（不会因为 0 条而越界）
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            PointMarkersPacket.encode(empty, buf);
            PointMarkersPacket decoded = PointMarkersPacket.decode(buf);
            check(helper, decoded.count() == 0, "空表往返应仍为 0 条");
            check(helper, "minecraft:overworld".equals(decoded.dimension()), "空表的维度仍应保留");
            buf.release();
        } catch (Exception e) {
            helper.fail("packetCaps: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 选项值（传送棒 / 维度归一化）
    // ------------------------------------------------------------------

    private void run_teleportOptionRoundTrip(GameTestHelper helper) {
        try {
            MarkerPoint point = PointMarkersTypes.of(PointMarkersTypes.TYPE_EXTRACT,
                    12.5D, 64.0D, -30.25D, "extract_a");
            String encoded = PointMarkerService.encodeOption("minecraft:overworld", point);
            PointMarkerService.TeleportTarget target = PointMarkerService.decodeOption(encoded);
            check(helper, target != null, "编码后的选项值应能解析");
            if (target == null) {
                return;
            }
            check(helper, "minecraft:overworld".equals(target.dimension()), "维度解析失败");
            checkNear(helper, target.x(), 12.5D, 1.0E-9D, "x 解析失败");
            checkNear(helper, target.y(), 64.0D, 1.0E-9D, "y 解析失败");
            checkNear(helper, target.z(), -30.25D, 1.0E-9D, "z 解析失败");
            check(helper, "extract_a".equals(target.label()), "label 解析失败");

            check(helper, PointMarkerService.decodeOption(null) == null, "null 应解析失败");
            check(helper, PointMarkerService.decodeOption("onlyone") == null, "字段不足应解析失败");
            check(helper, PointMarkerService.decodeOption("dim|notanumber|1|2") == null,
                    "非数字坐标应解析失败");
            check(helper, PointMarkerService.decodeOption("dim|NaN|1|2") == null,
                    "NaN 坐标应解析失败");
        } catch (Exception e) {
            helper.fail("teleportOptionRoundTrip: " + e);
        }
    }

    private void run_dimensionNormalization(GameTestHelper helper) {
        try {
            check(helper, "minecraft:overworld".equals(PointMarkerService.normalizeDimension(null)),
                    "null 应归一成 minecraft:overworld");
            check(helper, "minecraft:overworld".equals(PointMarkerService.normalizeDimension("  ")),
                    "空白应归一成 minecraft:overworld");
            check(helper, "minecraft:overworld".equals(PointMarkerService.normalizeDimension("overworld")),
                    "缺命名空间应补 minecraft:");
            check(helper, "deltanexus:arena".equals(PointMarkerService.normalizeDimension(" DeltaNexus:Arena ")),
                    "应小写并去空白");
            check(helper, "minecraft:the_nether".equals(PointMarkerService.normalizeDimension("minecraft:the_nether")),
                    "已带命名空间应保持不变");
        } catch (Exception e) {
            helper.fail("dimensionNormalization: " + e);
        }
    }

    // ---------------- 合并后的用例（精简 @GameTest 数量） ----------------

    /** 合并用例：projectionCenterAndBehind / projectionOffsetAndFov / projectionYawRotation（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void projection(GameTestHelper helper) {
        run_projectionCenterAndBehind(helper);
        run_projectionOffsetAndFov(helper);
        run_projectionYawRotation(helper);
        helper.succeed();
    }

    /** 合并用例：distanceText / filterByRadiusAndType / typesAndColors / dimensionMatching / dimensionNormalization（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void markerBasics(GameTestHelper helper) {
        run_distanceText(helper);
        run_filterByRadiusAndType(helper);
        run_typesAndColors(helper);
        run_dimensionMatching(helper);
        run_dimensionNormalization(helper);
        helper.succeed();
    }

    /** 合并用例：packetRoundTrip / packetCaps / teleportOptionRoundTrip（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void markerPackets(GameTestHelper helper) {
        run_packetRoundTrip(helper);
        run_packetCaps(helper);
        run_teleportOptionRoundTrip(helper);
        helper.succeed();
    }
}
