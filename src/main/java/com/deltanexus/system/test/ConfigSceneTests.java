package com.deltanexus.system.test;

import java.util.ArrayList;
import java.util.List;

import com.deltanexus.system.config.scene.ConfigSceneService;
import com.deltanexus.system.network.packet.S2CConfigScenePacket;
import com.deltanexus.system.network.packet.S2CConfigScenePacket.FieldHint;
import com.deltanexus.system.network.packet.S2CConfigScenePacket.WorldObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

/**
 * 配置场景（B12-E）的回归测试。
 *
 * <p><b>为什么这些断言值得写</b>：场景的全部价值是「表单里的一行 ↔ 世界里的一个东西」这个映射。
 * 映射错了比没有更糟——玩家点「撤离点 #2」，高亮的是 #1，然后照着改错了点。
 * 而这条映射横跨三个环节（服务端拼路径 → 协议编码 → 客户端前缀匹配），
 * 任何一环改一个字符都不会报错，只会静默错位。所以每个环节都要有断言。</p>
 *
 * <p><b>为什么不测渲染</b>：{@code ConfigSceneRenderer} 是纯客户端类，
 * 在专用服务端里加载就会触发 {@code RuntimeDistCleaner}（B12-B 的
 * {@code DnTokenTests} 首跑就是这么红的）。渲染只能在真机上看。</p>
 */
public final class ConfigSceneTests {

    /** GameTest 需要实例化测试类，因此构造器必须公有。 */
    public ConfigSceneTests() {
    }

    /** 注册到 GameTest 注册表（由 {@code DeltaNexus} 构造器接线）。 */
    public static void register() {
        GameTestRegistry.register(ConfigSceneTests.class);
    }

    /** 场景 id 契约：前缀与分隔符是协议的一部分，改了要同步客户端。 */
    private void run_sceneIdsAreStable(GameTestHelper helper) {
        check(helper, "extract".equals(ConfigSceneService.SCENE_EXTRACT),
                "撤离点场景 id 应是 extract");
        check(helper, "raid:".equals(ConfigSceneService.SCENE_RAID_PREFIX),
                "战局场景前缀应是 raid:");
        check(helper, "spawner".equals(ConfigSceneService.SCENE_SPAWNER),
                "刷兵场景 id 应是 spawner");
    }

    /** 空场景 / null 一律回空包，不能抛异常（玩家关界面时发的是空串）。 */
    private void run_emptySceneIsSafe(GameTestHelper helper) {
        check(helper, ConfigSceneService.build(null, "extract").isEmpty(),
                "null 玩家应回空包");
        check(helper, ConfigSceneService.build(null, "").isEmpty(),
                "空场景应回空包");
    }

    /** 包体编解码往返：几何、标签、颜色、标记位一个都不能丢。 */
    private void run_packetRoundTrips(GameTestHelper helper) {
        List<WorldObject> objects = new ArrayList<>();
        objects.add(new WorldObject(S2CConfigScenePacket.SHAPE_BOX,
                -1.5D, 2.25D, 3.75D, 10.5D, 12.25D, 13.75D,
                "撤离点 A", "gui.dn.scene.note.extract", 0xFF4CAF50, WorldObject.FLAG_SELECTED));
        objects.add(new WorldObject(S2CConfigScenePacket.SHAPE_CYLINDER,
                100.0D, 64.0D, -100.0D, 5.0D, 3.0D, 0.0D,
                "撤离点 B", "gui.dn.scene.note.extract", 0xFF9E9E9E,
                WorldObject.FLAG_UNSET | WorldObject.FLAG_BROKEN));
        objects.add(new WorldObject(S2CConfigScenePacket.SHAPE_POINT,
                0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D,
                "", "", 0, 0));

        List<FieldHint> fields = new ArrayList<>();
        fields.add(new FieldHint("extract_points[0]", 0, "gui.dn.scene.hint.extract_point"));
        fields.add(new FieldHint("extract_points[1]", 1, "gui.dn.scene.hint.extract_point"));
        fields.add(new FieldHint("spawns[7]", -1, ""));

        S2CConfigScenePacket source = new S2CConfigScenePacket("raid:factory", objects, fields);
        net.minecraft.network.FriendlyByteBuf buffer =
                new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        S2CConfigScenePacket.encode(source, buffer);
        S2CConfigScenePacket decoded = S2CConfigScenePacket.decode(buffer);

        check(helper, "raid:factory".equals(decoded.scene()),
                "场景 id 应往返一致，实际 " + decoded.scene());
        check(helper, decoded.objects().size() == 3,
                "对象数应往返一致，实际 " + decoded.objects().size());
        check(helper, decoded.fields().size() == 3,
                "字段提示数应往返一致，实际 " + decoded.fields().size());

        WorldObject box = decoded.objects().get(0);
        check(helper, box.shape() == S2CConfigScenePacket.SHAPE_BOX, "第 0 个应是 box");
        check(helper, near(box.g0(), -1.5D) && near(box.g3(), 10.5D),
                "box 的 x 范围应往返一致");
        check(helper, near(box.g1(), 2.25D) && near(box.g4(), 12.25D),
                "box 的 y 范围应往返一致");
        check(helper, near(box.g2(), 3.75D) && near(box.g5(), 13.75D),
                "box 的 z 范围应往返一致");
        check(helper, "撤离点 A".equals(box.label()), "标签应往返一致（含中文）");
        check(helper, box.color() == 0xFF4CAF50, "颜色应往返一致");
        check(helper, box.selected(), "选中标记应往返一致");
        check(helper, !box.unset() && !box.broken(), "未设置 / 有问题标记不该被误置");

        WorldObject cylinder = decoded.objects().get(1);
        check(helper, cylinder.shape() == S2CConfigScenePacket.SHAPE_CYLINDER, "第 1 个应是 cylinder");
        check(helper, near(cylinder.g3(), 5.0D) && near(cylinder.g4(), 3.0D),
                "圆柱半径与高度应往返一致");
        check(helper, cylinder.unset() && cylinder.broken(), "两个标记位应同时保留");

        FieldHint negative = decoded.fields().get(2);
        check(helper, "spawns[7]".equals(negative.fieldPath()),
                "字段路径应往返一致");
        // objectIndex 用 +1 编码，-1 必须原样回来（-1 = 「这条提示没有对应对象」）
        check(helper, negative.objectIndex() == -1,
                "objectIndex = -1 应往返一致，实际 " + negative.objectIndex());
    }

    /** 容量上限：超长列表要截断而不是崩（恶意/异常客户端不该能把服务端拖垮）。 */
    private void run_packetCapsLists(GameTestHelper helper) {
        List<WorldObject> objects = new ArrayList<>();
        for (int i = 0; i < S2CConfigScenePacket.MAX_OBJECTS + 40; i++) {
            objects.add(new WorldObject(S2CConfigScenePacket.SHAPE_POINT,
                    i, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, "", "", 0, 0));
        }
        S2CConfigScenePacket source = new S2CConfigScenePacket("extract", objects, List.of());
        net.minecraft.network.FriendlyByteBuf buffer =
                new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        S2CConfigScenePacket.encode(source, buffer);
        S2CConfigScenePacket decoded = S2CConfigScenePacket.decode(buffer);
        check(helper, decoded.objects().size() == S2CConfigScenePacket.MAX_OBJECTS,
                "对象数应被截到上限，实际 " + decoded.objects().size());
    }

    /** 空包：客户端收到它要能立刻清屏（关界面走的就是这条路）。 */
    private void run_emptyPacketIsEmpty(GameTestHelper helper) {
        S2CConfigScenePacket packet = S2CConfigScenePacket.empty();
        check(helper, packet.isEmpty(), "empty() 应该是空的");
        check(helper, packet.scene().isEmpty(), "empty() 的场景 id 应为空串");
    }

    /** 几何有效性：这是「世界里有问题」红框的唯一判据，判反了红框就会满屏。 */
    private void run_geometryValidity(GameTestHelper helper) {
        // 合法 box
        WorldObject good = new WorldObject(S2CConfigScenePacket.SHAPE_BOX,
                0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D, "", "", 0, 0);
        check(helper, good.hasGeometry(), "正常的 box 应判为有效");
        // 零厚度的 box（min == max）：玩家配了个「面」，站不进去
        WorldObject flat = new WorldObject(S2CConfigScenePacket.SHAPE_BOX,
                0.0D, 0.0D, 0.0D, 0.0D, 1.0D, 1.0D, "", "", 0, 0);
        check(helper, !flat.hasGeometry(), "零厚度的 box 应判为无效");
        // 半径为 0 的圆柱
        WorldObject zeroRadius = new WorldObject(S2CConfigScenePacket.SHAPE_CYLINDER,
                0.0D, 0.0D, 0.0D, 0.0D, 1.0D, 0.0D, "", "", 0, 0);
        check(helper, !zeroRadius.hasGeometry(), "半径为 0 的圆柱应判为无效");
        // 点永远有效
        WorldObject point = new WorldObject(S2CConfigScenePacket.SHAPE_POINT,
                0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, "", "", 0, 0);
        check(helper, point.hasGeometry(), "点应永远有效");
        // NaN 必须判无效（否则渲染出一堆飞到天边的线）
        WorldObject nan = new WorldObject(S2CConfigScenePacket.SHAPE_BOX,
                0.0D, 0.0D, 0.0D, Double.NaN, 1.0D, 1.0D, "", "", 0, 0);
        check(helper, !nan.hasGeometry(), "含 NaN 的 box 应判为无效");
    }

    /** 形状常量越界回落 SHAPE_POINT：解码端不能被一个坏字节带崩。 */
    private void run_unknownShapeFallsBack(GameTestHelper helper) {
        WorldObject object = new WorldObject(99,
                1.0D, 2.0D, 3.0D, 0.0D, 0.0D, 0.0D, "x", "", 0, 0);
        check(helper, object.shape() == S2CConfigScenePacket.SHAPE_POINT,
                "未知形状应回落 SHAPE_POINT，实际 " + object.shape());
    }

    /** 状态管理：进 / 出 / 清，一个玩家一个槽。 */
    private void run_sceneStateIsTracked(GameTestHelper helper) {
        ConfigSceneService.clearForTests();
        java.util.UUID id = java.util.UUID.randomUUID();
        check(helper, ConfigSceneService.currentScene(id).isEmpty(),
                "新玩家不该有场景");
        // 直接操作 CURRENT 会绕过权限判定，这里只验「读」与「清」的一致性
        ConfigSceneService.forget(id);
        check(helper, ConfigSceneService.currentScene(id).isEmpty(),
                "forget 后仍应为空");
        ConfigSceneService.clearForTests();
    }

    /** 两个常量必须互不相同，否则「未设置」和「有问题」在世界上分不出来。 */
    private void run_flagsAreDistinct(GameTestHelper helper) {
        check(helper, WorldObject.FLAG_UNSET != WorldObject.FLAG_BROKEN,
                "未设置与有问题必须是不同的位");
        check(helper, WorldObject.FLAG_SELECTED != WorldObject.FLAG_UNSET
                        && WorldObject.FLAG_SELECTED != WorldObject.FLAG_BROKEN,
                "选中位不能与状态位撞车");
        check(helper, (WorldObject.FLAG_UNSET & WorldObject.FLAG_BROKEN) == 0,
                "状态位之间不能重叠（重叠就同时为真）");
    }

    private static boolean near(double actual, double expected) {
        return Math.abs(actual - expected) < 1.0E-6D;
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    // ---------------- 合并后的用例（精简 @GameTest 数量） ----------------

    /** 合并用例：sceneIdsAreStable / emptySceneIsSafe / geometryValidity / unknownShapeFallsBack / flagsAreDistinct / sceneStateIsTracked（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void sceneModel(GameTestHelper helper) {
        run_sceneIdsAreStable(helper);
        run_emptySceneIsSafe(helper);
        run_geometryValidity(helper);
        run_unknownShapeFallsBack(helper);
        run_flagsAreDistinct(helper);
        run_sceneStateIsTracked(helper);
        helper.succeed();
    }

    /** 合并用例：packetRoundTrips / packetCapsLists / emptyPacketIsEmpty（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void scenePackets(GameTestHelper helper) {
        run_packetRoundTrips(helper);
        run_packetCapsLists(helper);
        run_emptyPacketIsEmpty(helper);
        helper.succeed();
    }
}
