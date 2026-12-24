package com.deltanexus.system.test;

import com.deltanexus.system.extract.ExtractLeverService;
import com.deltanexus.system.extract.ExtractPoint;
import com.deltanexus.system.extract.ExtractRequirement;
import com.deltanexus.system.extract.ExtractService;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.util.List;

/**
 * 撤离点自带拉闸坐标（0.6.0Beta B5）回归测试。
 *
 * <p>覆盖三件事：</p>
 * <ol>
 *   <li>{@link ExtractRequirement.LeverPoint} / {@link ExtractRequirement.Levers} 的 JSON 往返与容错；</li>
 *   <li>{@link ExtractLeverService#ownTargets} 与 {@link ExtractLeverService#matchTarget} 的匹配语义
 *       （半径、垂直容差、最近者优先、停用点不参与）；</li>
 *   <li>需求摘要：配了自带坐标时走新键 {@code msg.dn.extract.need.levers.points}，没配仍走老键。</li>
 * </ol>
 *
 * <p>为什么不用世界：B5 的这两层都是纯逻辑（只有 {@code groupTargets} 需要世界存档，
 * 这里不测它），所以用例可在 empty 模板里直接跑，不需要搭方块。</p>
 */
public class ExtractLeverTests {

    public static void register() {
        GameTestRegistry.register(ExtractLeverTests.class);
    }

    // ------------------------------------------------------------------
    // JSON 往返
    // ------------------------------------------------------------------

    private void run_leversOwnPointsRoundTrip(GameTestHelper helper) {
        JsonObject leversJson = new JsonObject();
        leversJson.addProperty("point_group", " old_group ");
        leversJson.addProperty("need_all", true);
        leversJson.addProperty("need_count", -5);
        JsonArray points = new JsonArray();
        points.add(point("north", 10.0D, 64.0D, -3.5D, 2.0D, true));
        points.add(point("south", -4.0D, 70.0D, 8.0D, 0.0D, false));
        points.add(point("   ", 1.0D, 2.0D, 3.0D, 0.0D, true));
        leversJson.add("points", points);

        JsonObject requirementJson = new JsonObject();
        requirementJson.addProperty("mode", "lever");
        requirementJson.add("levers", leversJson);
        ExtractPoint point = ExtractPoint.fromJson("gate_own", wrap(requirementJson));
        if (point == null) {
            helper.fail("带自带坐标的撤离点不应解析失败");
            return;
        }
        ExtractRequirement.Levers levers = point.requirement().levers();
        if (!levers.hasOwnPoints()) {
            helper.fail("解析后应认为配了自带坐标");
            return;
        }
        if (levers.points().size() != 2) {
            helper.fail("空名字的点应被丢弃，期望 2 个，实际 " + levers.points().size());
            return;
        }
        if (!"old_group".equals(levers.pointGroup())) {
            helper.fail("point_group 应被 trim，实际 '" + levers.pointGroup() + "'");
            return;
        }
        if (levers.needCount() != 0) {
            helper.fail("need_count 负数应夹到 0，实际 " + levers.needCount());
            return;
        }
        if (levers.enabledPointCount() != 1) {
            helper.fail("启用点数应为 1，实际 " + levers.enabledPointCount());
            return;
        }
        ExtractRequirement.LeverPoint north = levers.points().get(0);
        if (!"north".equals(north.name()) || north.radius() != 2.0D || !north.enabled()) {
            helper.fail("north 字段解析错误：" + north);
            return;
        }

        // 写回再解析，坐标与开关必须一致
        ExtractRequirement.Levers reparsed = ExtractRequirement.Levers.fromJson(
                leversJson);
        if (reparsed.points().size() != levers.points().size()) {
            helper.fail("Levers.fromJson 与走 ExtractPoint 的结果应一致");
            return;
        }
        JsonObject back = point.requirement().toJson().getAsJsonObject("levers");
        if (back == null || !back.has("points") || back.getAsJsonArray("points").size() != 2) {
            helper.fail("toJson 必须写出 points 数组（两个有效点）");
            return;
        }
        if (!back.getAsJsonArray("points").get(0).getAsJsonObject().has("radius")) {
            helper.fail("点位 JSON 应含 radius");
            return;
        }

        // 没配 points 时必须完全等同于老行为
        JsonObject legacy = new JsonObject();
        legacy.addProperty("point_group", "legacy_group");
        ExtractRequirement.Levers old = ExtractRequirement.Levers.fromJson(legacy);
        if (old.hasOwnPoints() || old.enabledPointCount() != 0) {
            helper.fail("老配置没有 points 时不应认为自己有自带坐标");
            return;
        }
        if (!"legacy_group".equals(old.pointGroup())) {
            helper.fail("老配置的 point_group 必须保留，实际 " + old.pointGroup());
            return;
        }
    }

    // ------------------------------------------------------------------
    // 匹配语义
    // ------------------------------------------------------------------

    private void run_ownTargetsSkipsDisabled(GameTestHelper helper) {
        ExtractRequirement.Levers levers = new ExtractRequirement.Levers("", false, 0, List.of(
                new ExtractRequirement.LeverPoint("on", 0.0D, 64.0D, 0.0D, 0.0D, true),
                new ExtractRequirement.LeverPoint("off", 1.0D, 64.0D, 0.0D, 0.0D, false),
                new ExtractRequirement.LeverPoint("", 2.0D, 64.0D, 0.0D, 0.0D, true)));
        List<ExtractLeverService.LeverTarget> targets = ExtractLeverService.ownTargets(levers);
        if (targets.size() != 1) {
            helper.fail("停用点与空名字都不该进目标表，期望 1 个，实际 " + targets.size());
            return;
        }
        if (!"on".equals(targets.get(0).key())) {
            helper.fail("留下的应是 on，实际 " + targets.get(0).key());
            return;
        }
        if (!ExtractLeverService.ownTargets(null).isEmpty()) {
            helper.fail("null 输入应返回空表而不是抛异常");
            return;
        }
    }

    private void run_matchTargetUsesRadiusAndNearest(GameTestHelper helper) {
        List<ExtractLeverService.LeverTarget> targets = List.of(
                new ExtractLeverService.LeverTarget("a", 0.0D, 64.0D, 0.0D, 0.0D),
                new ExtractLeverService.LeverTarget("b", 5.0D, 64.0D, 0.0D, 3.0D),
                new ExtractLeverService.LeverTarget("c", 0.0D, 100.0D, 0.0D, 0.0D));

        // 默认容差 1.5 格：坐标 (0,64,0) 的方块中心与 a 完全重合
        if (!"a".equals(ExtractLeverService.matchTarget(targets, new BlockPos(0, 64, 0)))) {
            helper.fail("正对点位时应命中 a");
            return;
        }
        // 半径 3 的 b：方块 (5,64,0) 命中 b；a 因超出默认 1.5 格不参与
        if (!"b".equals(ExtractLeverService.matchTarget(targets, new BlockPos(5, 64, 0)))) {
            helper.fail("带半径的点位应命中 b，实际 " + ExtractLeverService.matchTarget(targets, new BlockPos(5, 64, 0)));
            return;
        }
        // 垂直容差 MATCH_Y = 3 格（按方块中心算）：差 2.5 命中，差 3.5 落空
        if (!"a".equals(ExtractLeverService.matchTarget(targets, new BlockPos(0, 66, 0)))) {
            helper.fail("垂直差 2.5 格应仍命中 a");
            return;
        }
        if (ExtractLeverService.matchTarget(targets, new BlockPos(0, 67, 0)) != null) {
            helper.fail("垂直差 3.5 格超出容差，不该命中任何点");
            return;
        }
        // c 在 y=100，正对它时能命中（证明垂直判定是按各自 Y 算的，不是全局固定高度）
        if (!"c".equals(ExtractLeverService.matchTarget(targets, new BlockPos(0, 100, 0)))) {
            helper.fail("正对 c 时应命中 c，实际 " + ExtractLeverService.matchTarget(targets, new BlockPos(0, 100, 0)));
            return;
        }
        // 远处方块不命中
        if (ExtractLeverService.matchTarget(targets, new BlockPos(40, 64, 40)) != null) {
            helper.fail("远处方块不该命中任何点");
            return;
        }
        if (ExtractLeverService.matchTarget(List.of(), new BlockPos(0, 64, 0)) != null
                || ExtractLeverService.matchTarget(targets, null) != null) {
            helper.fail("空目标表或 null 坐标应返回 null");
            return;
        }
        // 两点都在容差内时取更近的：a 在原点、d 在 1 格处
        List<ExtractLeverService.LeverTarget> near = List.of(
                new ExtractLeverService.LeverTarget("a", 0.0D, 64.0D, 0.0D, 2.0D),
                new ExtractLeverService.LeverTarget("d", 1.0D, 64.0D, 0.0D, 2.0D));
        if (!"d".equals(ExtractLeverService.matchTarget(near, new BlockPos(1, 64, 0)))) {
            helper.fail("两点都可命中时应取更近的 d，实际 " + ExtractLeverService.matchTarget(near, new BlockPos(1, 64, 0)));
            return;
        }
    }

    // ------------------------------------------------------------------
    // 需求摘要
    // ------------------------------------------------------------------

    private void run_summaryUsesOwnPointsKey(GameTestHelper helper) {
        ExtractService.clearForTests();
        JsonObject requirementJson = new JsonObject();
        requirementJson.addProperty("mode", "lever");
        JsonObject leversJson = new JsonObject();
        leversJson.addProperty("need_all", false);
        leversJson.addProperty("need_count", 2);
        JsonArray points = new JsonArray();
        points.add(point("p1", 1.0D, 64.0D, 1.0D, 0.0D, true));
        points.add(point("p2", 2.0D, 64.0D, 2.0D, 0.0D, true));
        points.add(point("p3", 3.0D, 64.0D, 3.0D, 0.0D, false));
        leversJson.add("points", points);
        requirementJson.add("levers", leversJson);
        ExtractPoint own = ExtractPoint.fromJson("own_gate", wrap(requirementJson));
        if (own == null) {
            helper.fail("自带坐标撤离点不应解析失败");
            return;
        }
        String summary = ExtractService.requirementSummary(null, own);
        if (!summary.startsWith(ExtractService.LANG_NEED_LEVERS_POINTS)) {
            helper.fail("配了自带坐标时摘要应使用 " + ExtractService.LANG_NEED_LEVERS_POINTS + "，实际 " + summary);
            return;
        }
        // 参数顺序：启用点数 / needAll / needCount
        String[] parts = summary.split("\\" + ExtractService.SUMMARY_SEPARATOR);
        if (parts.length != 4 || !"2".equals(parts[1]) || !"false".equals(parts[2]) || !"2".equals(parts[3])) {
            helper.fail("摘要参数应为 2|false|2，实际 " + summary);
            return;
        }

        // 老配置（只有 point_group）仍走老键
        JsonObject legacyRequirement = new JsonObject();
        legacyRequirement.addProperty("mode", "lever");
        JsonObject legacyLevers = new JsonObject();
        legacyLevers.addProperty("point_group", "legacy_group");
        legacyRequirement.add("levers", legacyLevers);
        ExtractPoint legacy = ExtractPoint.fromJson("legacy_gate", wrap(legacyRequirement));
        if (legacy == null) {
            helper.fail("老配置撤离点不应解析失败");
            return;
        }
        String legacySummary = ExtractService.requirementSummary(null, legacy);
        if (!legacySummary.startsWith(ExtractService.LANG_NEED_LEVERS)) {
            helper.fail("没配自带坐标时应回落 " + ExtractService.LANG_NEED_LEVERS + "，实际 " + legacySummary);
            return;
        }
        if (!legacySummary.contains("legacy_group")) {
            helper.fail("老摘要应包含点位组名，实际 " + legacySummary);
            return;
        }
        ExtractService.clearForTests();
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /** 把一个 {@code requirement} 对象包成可解析的完整撤离点 JSON。 */
    private static JsonObject wrap(JsonObject requirement) {
        JsonObject json = new JsonObject();
        json.addProperty("display_name", "B5 测试撤离点");
        json.addProperty("dimension", "minecraft:overworld");
        json.addProperty("shape", "box");
        json.addProperty("enabled", true);
        JsonObject box = new JsonObject();
        box.addProperty("min_x", 0.0D);
        box.addProperty("min_y", 0.0D);
        box.addProperty("min_z", 0.0D);
        box.addProperty("max_x", 10.0D);
        box.addProperty("max_y", 10.0D);
        box.addProperty("max_z", 10.0D);
        json.add("box", box);
        json.add("requirement", requirement);
        return json;
    }

    /** 一个拉闸点位 JSON。 */
    private static JsonObject point(String name, double x, double y, double z, double radius, boolean enabled) {
        JsonObject json = new JsonObject();
        json.addProperty("name", name);
        json.addProperty("x", x);
        json.addProperty("y", y);
        json.addProperty("z", z);
        json.addProperty("radius", radius);
        json.addProperty("enabled", enabled);
        return json;
    }

    // ---------------- 合并后的用例（精简 @GameTest 数量） ----------------

    /** 合并用例：leversOwnPointsRoundTrip / ownTargetsSkipsDisabled（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void leversOwnPoints(GameTestHelper helper) {
        run_leversOwnPointsRoundTrip(helper);
        run_ownTargetsSkipsDisabled(helper);
        helper.succeed();
    }

    /** 合并用例：matchTargetUsesRadiusAndNearest / summaryUsesOwnPointsKey（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void leversMatchAndSummary(GameTestHelper helper) {
        run_matchTargetUsesRadiusAndNearest(helper);
        run_summaryUsesOwnPointsKey(helper);
        helper.succeed();
    }
}
