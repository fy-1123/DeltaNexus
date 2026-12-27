package com.deltanexus.system.test;

import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.extract.ExtractConfig;
import com.deltanexus.system.extract.ExtractPoint;
import com.deltanexus.system.extract.ExtractRequirement;
import com.deltanexus.system.extract.ExtractRequirementChecker;
import com.deltanexus.system.extract.ExtractSettlementMode;
import com.deltanexus.system.extract.ExtractShape;
import com.deltanexus.system.extract.ExtractTime;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 撤离点核心模型与配置的 GameTest（0.6.0Beta W3-A，对应方案 §5.1–§5.4 验收项）。
 *
 * <p>覆盖：AABB / 圆柱判定边界（含 y 轴与维度）、四类 requirement 的通过/拒绝、
 * {@code need_all}/{@code need_count}、{@code round_end} 仅 lever 可用、
 * warmup/open/stay 时间解析、损坏点位跳过、缺文件按空表、默认文件写出。</p>
 *
 * <p>所有临时文件都落在 {@code build/tmp-w3a-*} 下，不触碰真实 config 目录。</p>
 */
public final class ExtractConfigTests {

    /** 注册到 GameTest 框架（由 {@code DeltaNexus} 构造器统一调用）。 */
    public static void register() {
        GameTestRegistry.register(ExtractConfigTests.class);
    }

    // ------------------------------------------------------------------
    // 枚举与目录映射
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void shapeAndSettlementMapping(GameTestHelper helper) {
        try {
            check(helper, ExtractShape.byId("box") == ExtractShape.BOX, "shape=box 应映射 BOX");
            check(helper, ExtractShape.byId("BOX") == ExtractShape.BOX, "shape 应大小写不敏感");
            check(helper, ExtractShape.byId("cylinder") == ExtractShape.CYLINDER,
                    "shape=cylinder 应映射 CYLINDER");
            check(helper, ExtractShape.byId("sphere") == null, "未知 shape 应返回 null");
            check(helper, ExtractShape.BOX.id().equals("box"), "BOX.id() 应为 box");
            check(helper, ExtractShape.CYLINDER.id().equals("cylinder"), "CYLINDER.id() 应为 cylinder");

            check(helper, ExtractSettlementMode.byId("stay") == ExtractSettlementMode.STAY,
                    "settlement=stay 应映射 STAY");
            check(helper, ExtractSettlementMode.byId("round_end") == ExtractSettlementMode.ROUND_END,
                    "settlement=round_end 应映射 ROUND_END");
            check(helper, ExtractSettlementMode.byId("later") == null, "未知 settlement 应返回 null");

            String path = ConfigPaths.standard().of(ConfigPaths.Module.EXTRACT, "points.json")
                    .toString().replace('\\', '/');
            check(helper, path.endsWith("deltanexus/extract/points.json"),
                    "标准路径应为 config/deltanexus/extract/points.json，实际 " + path);
            helper.succeed();
        } catch (Exception e) {
            helper.fail("shapeAndSettlementMapping: " + e);
        }
    }

    // ------------------------------------------------------------------
    // AABB / 圆柱判定
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void boxBoundaryChecking(GameTestHelper helper) {
        try {
            JsonObject json = new JsonObject();
            json.addProperty("min_x", 120.0D);
            json.addProperty("min_y", 60.0D);
            json.addProperty("min_z", 90.0D);
            json.addProperty("max_x", 130.0D);
            json.addProperty("max_y", 70.0D);
            json.addProperty("max_z", 100.0D);
            ExtractPoint.Box box = ExtractPoint.Box.fromJson(json);
            check(helper, box != null, "合法 box JSON 应能解析");
            if (box == null) {
                return;
            }
            check(helper, box.contains(125.0D, 65.0D, 95.0D), "盒中心应命中");
            check(helper, box.contains(120.0D, 60.0D, 90.0D), "最小角应在闭区间内");
            check(helper, box.contains(130.0D, 70.0D, 100.0D), "最大角应在闭区间内");
            check(helper, !box.contains(119.9D, 65.0D, 95.0D), "X 低于 min 应不命中");
            check(helper, !box.contains(125.0D, 70.1D, 95.0D), "Y 高于 max 应不命中（y 轴）");
            check(helper, !box.contains(125.0D, 59.9D, 95.0D), "Y 低于 min 应不命中（y 轴）");
            check(helper, !box.contains(125.0D, 65.0D, 100.1D), "Z 高于 max 应不命中");

            // min/max 写反时应自动排序
            JsonObject reversed = new JsonObject();
            reversed.addProperty("min_x", 130.0D);
            reversed.addProperty("min_y", 70.0D);
            reversed.addProperty("min_z", 100.0D);
            reversed.addProperty("max_x", 120.0D);
            reversed.addProperty("max_y", 60.0D);
            reversed.addProperty("max_z", 90.0D);
            ExtractPoint.Box sorted = ExtractPoint.Box.fromJson(reversed);
            check(helper, sorted != null && sorted.contains(125.0D, 65.0D, 95.0D),
                    "min/max 写反应被自动排序后仍命中");

            JsonObject missing = new JsonObject();
            missing.addProperty("min_x", 1.0D);
            check(helper, ExtractPoint.Box.fromJson(missing) == null, "缺字段的 box 应解析失败");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("boxBoundaryChecking: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void cylinderBoundaryChecking(GameTestHelper helper) {
        try {
            JsonObject json = new JsonObject();
            json.addProperty("x", 0.0D);
            json.addProperty("y", 64.0D);
            json.addProperty("z", 0.0D);
            json.addProperty("radius", 6.0D);
            json.addProperty("height", 8.0D);
            ExtractPoint.Cylinder cylinder = ExtractPoint.Cylinder.fromJson(json);
            check(helper, cylinder != null, "合法 cylinder JSON 应能解析");
            if (cylinder == null) {
                return;
            }
            check(helper, cylinder.contains(0.0D, 64.0D, 0.0D), "圆柱中心应命中");
            check(helper, cylinder.contains(6.0D, 64.0D, 0.0D), "半径边界应命中（闭区间）");
            check(helper, cylinder.contains(4.0D, 64.0D, 4.0D), "水平半径内应命中");
            check(helper, !cylinder.contains(4.3D, 64.0D, 4.3D), "水平半径外应不命中");
            check(helper, cylinder.contains(0.0D, 72.0D, 0.0D), "y 顶部边界应命中");
            check(helper, !cylinder.contains(0.0D, 72.1D, 0.0D), "y 高于高度应不命中");
            check(helper, !cylinder.contains(0.0D, 63.9D, 0.0D), "y 低于底面应不命中");

            json.addProperty("radius", -3.0D);
            ExtractPoint.Cylinder clamped = ExtractPoint.Cylinder.fromJson(json);
            check(helper, clamped != null && clamped.contains(0.0D, 65.0D, 0.0D),
                    "负半径应被夹到 0（仅轴上命中）");
            check(helper, clamped != null && !clamped.contains(1.0D, 65.0D, 0.0D),
                    "半径夹到 0 后轴外应不命中");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("cylinderBoundaryChecking: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void pointContainsRespectsDimension(GameTestHelper helper) {
        try {
            ExtractPoint point = ExtractPoint.fromJson("east_gate",
                    ExtractPoint.defaultJson("east_gate"));
            check(helper, point != null, "默认点位应能解析");
            if (point == null) {
                return;
            }
            check(helper, point.contains("minecraft:overworld", 5.0D, 65.0D, 5.0D),
                    "主世界区域内应命中");
            check(helper, !point.contains("minecraft:the_nether", 5.0D, 65.0D, 5.0D),
                    "维度不匹配应不命中");
            check(helper, point.contains(Level.OVERWORLD, 5.0D, 65.0D, 5.0D),
                    "ResourceKey 主世界区域内应命中");
            check(helper, !point.contains(Level.OVERWORLD, 5.0D, 71.0D, 5.0D),
                    "y 超出范围应不命中");
            check(helper, !point.contains("minecraft:overworld", Double.NaN, 65.0D, 5.0D),
                    "NaN 坐标应不命中");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("pointContainsRespectsDimension: " + e);
        }
    }

    // ------------------------------------------------------------------
    // requirement 判定
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void leverRequirementAndNeedCount(GameTestHelper helper) {
        try {
            check(helper, !ExtractRequirementChecker.levers(2, 3, true, 0),
                    "need_all 未拉满应不通过");
            check(helper, ExtractRequirementChecker.levers(3, 3, true, 0),
                    "need_all 拉满应通过");
            check(helper, !ExtractRequirementChecker.levers(0, 0, true, 0),
                    "need_all 且无闸点应不通过");
            check(helper, !ExtractRequirementChecker.levers(1, 3, false, 2),
                    "need_count 未达数量应不通过");
            check(helper, ExtractRequirementChecker.levers(2, 3, false, 2),
                    "need_count 达标应通过");
            check(helper, ExtractRequirementChecker.levers(0, 3, false, 0),
                    "need_count=0 应直接通过");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("leverRequirementAndNeedCount: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void itemAndCurrencyRequirement(GameTestHelper helper) {
        try {
            List<ExtractRequirement.Entry> need = List.of(
                    new ExtractRequirement.Entry("minecraft:diamond", 2),
                    new ExtractRequirement.Entry("minecraft:emerald", 1));
            check(helper, ExtractRequirementChecker.items(
                            Map.of("minecraft:diamond", 3, "minecraft:emerald", 1), need),
                    "物品数量足够应通过");
            check(helper, !ExtractRequirementChecker.items(
                            Map.of("minecraft:diamond", 3), need),
                    "缺一种物品应不通过");
            check(helper, !ExtractRequirementChecker.items(
                            Map.of("minecraft:diamond", 1, "minecraft:emerald", 1), need),
                    "数量不足应不通过");
            check(helper, ExtractRequirementChecker.items(Map.of(),
                            List.of(new ExtractRequirement.Entry("minecraft:diamond", 0))),
                    "0 数量条目应视为无需该物品");
            check(helper, ExtractRequirementChecker.items(null, List.of()),
                    "空需求应直接通过");

            check(helper, ExtractRequirementChecker.currency(5000L, 5000L), "余额恰好足够应通过");
            check(helper, !ExtractRequirementChecker.currency(4999L, 5000L), "余额不足应不通过");
            check(helper, ExtractRequirementChecker.currency(0L, 0L), "0 金额应视为免费");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("itemAndCurrencyRequirement: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void roundEndRequiresLeverMode(GameTestHelper helper) {
        try {
            ExtractPoint stay = ExtractPoint.fromJson("stay_gate",
                    ExtractPoint.defaultJson("stay_gate"));
            check(helper, stay != null && ExtractRequirementChecker.validate(stay),
                    "默认 stay 点位应合法");

            JsonObject roundEndNone = ExtractPoint.defaultJson("bad_gate");
            roundEndNone.addProperty("settlement", ExtractSettlementMode.ROUND_END.id());
            ExtractPoint bad = ExtractPoint.fromJson("bad_gate", roundEndNone);
            check(helper, bad != null, "round_end + none 应能解析（校验阶段才拒绝）");
            check(helper, bad != null && !ExtractRequirementChecker.validate(bad),
                    "round_end 非 lever 模式应校验失败");

            JsonObject roundEndLever = ExtractPoint.defaultJson("good_gate");
            roundEndLever.addProperty("settlement", ExtractSettlementMode.ROUND_END.id());
            JsonObject requirement = new JsonObject();
            requirement.addProperty("mode", ExtractRequirement.Mode.LEVER.id());
            JsonObject levers = new JsonObject();
            levers.addProperty("point_group", "good_gate_levers");
            levers.addProperty("need_all", true);
            levers.addProperty("need_count", 0);
            requirement.add("levers", levers);
            roundEndLever.add("requirement", requirement);
            ExtractPoint good = ExtractPoint.fromJson("good_gate", roundEndLever);
            check(helper, good != null && ExtractRequirementChecker.validate(good),
                    "round_end + lever 模式应校验通过");
            check(helper, good != null
                            && good.requirement().mode() == ExtractRequirement.Mode.LEVER
                            && good.requirement().levers().needAll(),
                    "requirement 应正确解析为 lever/need_all");
            check(helper, good != null && good.maxOpens() == 1, "默认 max_opens 应为 1");
            check(helper, good != null && good.time().roundSeconds() == 60,
                    "默认 round_seconds 应为 60");
            // max_opens=0 表示不限次数；round_seconds 自定义值应能往返
            JsonObject custom = ExtractPoint.defaultJson("custom_gate");
            custom.addProperty("max_opens", 0);
            JsonObject customTime = custom.getAsJsonObject("time");
            if (customTime == null) {
                customTime = new JsonObject();
                custom.add("time", customTime);
            }
            customTime.addProperty("round_seconds", 30);
            ExtractPoint parsed = ExtractPoint.fromJson("custom_gate", custom);
            check(helper, parsed != null && parsed.maxOpens() == 0,
                    "max_opens=0 应解析为不限次数");
            check(helper, parsed != null && parsed.time().roundSeconds() == 30,
                    "round_seconds=30 应正确解析");
            check(helper, parsed != null && parsed.toJson().get("max_opens").getAsInt() == 0,
                    "toJson 应保留 max_opens=0");
            check(helper, parsed != null
                            && parsed.toJson().getAsJsonObject("time")
                                    .get("round_seconds").getAsInt() == 30,
                    "toJson 应保留 round_seconds=30");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("roundEndRequiresLeverMode: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 解析容错与默认值
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void pointDefaultsAndTolerance(GameTestHelper helper) {
        try {
            JsonObject json = ExtractPoint.defaultJson("east_gate");
            json.remove("display_name");
            ExtractPoint point = ExtractPoint.fromJson("east_gate", json);
            check(helper, point != null, "省略 display_name 应能解析");
            if (point == null) {
                return;
            }
            // W14（A3）：缺省显示名改为 id 字面量，不再拼 match.extract.<id> 翻译键。
            check(helper, point.displayNameKey().equals("east_gate"),
                    "缺省显示名应为 id 字面量");
            check(helper, point.dimension().equals(ExtractPoint.DEFAULT_DIMENSION),
                    "缺省维度应为主世界");
            check(helper, point.shape() == ExtractShape.BOX, "缺省形状应为 box");
            check(helper, point.enabled(), "缺省 enabled 应为 true");
            check(helper, point.requirement().mode() == ExtractRequirement.Mode.NONE,
                    "缺省需求应为 none");
            check(helper, point.settlement() == ExtractSettlementMode.STAY,
                    "缺省结算应为 stay");
            check(helper, point.time().openSeconds() == 120, "缺省 open_seconds 应为 120");
            check(helper, point.time().staySeconds() == 5, "缺省 stay_seconds 应为 5");

            check(helper, ExtractPoint.fromJson("x", new JsonObject()) == null,
                    "声明 box 却缺 box 应解析失败");
            check(helper, ExtractPoint.fromJson("", ExtractPoint.defaultJson("a")) == null,
                    "空 id 应解析失败");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("pointDefaultsAndTolerance: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void timeParsingAndClamping(GameTestHelper helper) {
        try {
            JsonObject timeJson = new JsonObject();
            timeJson.addProperty("warmup_seconds", 3);
            timeJson.addProperty("open_seconds", 0);
            timeJson.addProperty("stay_seconds", 7);
            ExtractTime time = ExtractTime.fromJson(timeJson);
            check(helper, time.warmupSeconds() == 3 && time.openSeconds() == 0
                    && time.staySeconds() == 7, "time 三字段应正确解析");
            check(helper, time.warmupMs() == 3000L && time.stayMs() == 7000L,
                    "毫秒换算应正确");

            JsonObject negative = new JsonObject();
            negative.addProperty("warmup_seconds", -5);
            negative.addProperty("open_seconds", -1);
            negative.addProperty("stay_seconds", -2);
            ExtractTime clamped = ExtractTime.fromJson(negative);
            check(helper, clamped.warmupSeconds() == 0 && clamped.openSeconds() == 0
                    && clamped.staySeconds() == 0, "负时间应被夹到 0");

            ExtractTime defaults = ExtractTime.fromJson(null);
            check(helper, defaults.warmupSeconds() == 0 && defaults.openSeconds() == 120
                    && defaults.staySeconds() == 5, "null 应回落默认时间");

            // 整份点位 JSON 也应能被 fromJson 下钻
            JsonObject pointJson = ExtractPoint.defaultJson("a");
            JsonObject embedded = new JsonObject();
            embedded.addProperty("warmup_seconds", 9);
            embedded.addProperty("open_seconds", 30);
            embedded.addProperty("stay_seconds", 2);
            pointJson.add("time", embedded);
            ExtractTime drilled = ExtractTime.fromJson(pointJson);
            check(helper, drilled.warmupSeconds() == 9 && drilled.openSeconds() == 30
                    && drilled.staySeconds() == 2, "整份点位 JSON 应自动下钻 time 子对象");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("timeParsingAndClamping: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 配置文件装载
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configLoadsFromFileAndSkipsBadPoints(GameTestHelper helper) {
        Path base = null;
        try {
            base = tempBase("load");
            Path file = base.resolve("extract/points.json");
            JsonObject root = new JsonObject();
            root.addProperty("version", 1);
            JsonObject points = new JsonObject();
            points.add("a_gate", ExtractPoint.defaultJson("a_gate"));
            JsonObject cylinderPoint = ExtractPoint.defaultJson("b_gate");
            cylinderPoint.addProperty("shape", "cylinder");
            cylinderPoint.remove("box");
            JsonObject cylinder = new JsonObject();
            cylinder.addProperty("x", 10.0D);
            cylinder.addProperty("y", 64.0D);
            cylinder.addProperty("z", 10.0D);
            cylinder.addProperty("radius", 4.0D);
            cylinder.addProperty("height", 6.0D);
            cylinderPoint.add("cylinder", cylinder);
            points.add("b_gate", cylinderPoint);
            points.add("bad_shape", badShapeJson());
            points.addProperty("not_object", 42);
            root.add("points", points);
            writeJson(file, root);

            ExtractConfig.load(file);
            Map<String, ExtractPoint> loaded = ExtractConfig.points();
            check(helper, loaded.size() == 2, "应只装载 2 个合法点位，实际 " + loaded.size());
            check(helper, loaded.containsKey("a_gate") && loaded.containsKey("b_gate"),
                    "合法点位应装载");
            check(helper, ExtractConfig.byId("b_gate") != null
                            && ExtractConfig.byId("b_gate").shape() == ExtractShape.CYLINDER,
                    "圆柱点位形状应正确");
            check(helper, ExtractConfig.byId("bad_shape") == null, "非法 shape 点位应被跳过");
            check(helper, ExtractConfig.byId(null) == null, "null id 应返回 null");
            check(helper, ExtractConfig.byId("  ") == null, "空白 id 应返回 null");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("configLoadsFromFileAndSkipsBadPoints: " + e);
        } finally {
            cleanup(base);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void missingFileGivesEmptyAndDefaultFileWritten(GameTestHelper helper) {
        Path base = null;
        try {
            base = tempBase("missing");
            Path missing = base.resolve("extract/points.json");
            ExtractConfig.load(missing);
            check(helper, ExtractConfig.points().isEmpty(), "缺文件时装载应为空表");
            check(helper, ExtractConfig.byId("example") == null, "空表时 byId 应为 null");

            ExtractConfig.writeDefaultIfMissing(missing);
            check(helper, Files.exists(missing), "writeDefaultIfMissing 应写出默认文件");
            JsonObject written = JsonConfigWriter.readJson(missing);
            check(helper, written != null && written.has("points"),
                    "默认文件应含 points 段");

            ExtractConfig.load(missing);
            ExtractPoint example = ExtractConfig.byId("example");
            check(helper, example != null, "默认文件应含 example 点位");
            check(helper, example != null && !example.enabled(), "example 点位应默认禁用");

            // 已存在时不应覆盖
            Files.writeString(missing, "{\"version\":1,\"points\":{}}");
            ExtractConfig.writeDefaultIfMissing(missing);
            JsonObject after = JsonConfigWriter.readJson(missing);
            check(helper, after != null && after.getAsJsonObject("points").size() == 0,
                    "已存在的文件不应被默认内容覆盖");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("missingFileGivesEmptyAndDefaultFileWritten: " + e);
        } finally {
            cleanup(base);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void jsonRoundTripKeepsAllFields(GameTestHelper helper) {
        try {
            ExtractPoint point = ExtractPoint.factoryDefault("west_door");
            check(helper, point != null, "factoryDefault 应能构造点位");
            if (point == null) {
                return;
            }
            JsonObject json = point.toJson();
            ExtractPoint roundTrip = ExtractPoint.fromJson("west_door", json);
            check(helper, roundTrip != null, "toJson → fromJson 应能往返");
            if (roundTrip == null) {
                return;
            }
            check(helper, roundTrip.id().equals(point.id()), "往返后 id 应一致");
            check(helper, roundTrip.displayNameKey().equals(point.displayNameKey()),
                    "往返后语言键应一致");
            check(helper, roundTrip.dimension().equals(point.dimension()), "往返后维度应一致");
            check(helper, roundTrip.shape() == point.shape(), "往返后形状应一致");
            check(helper, roundTrip.enabled() == point.enabled(), "往返后 enabled 应一致");
            check(helper, roundTrip.requirement().mode() == point.requirement().mode(),
                    "往返后需求模式应一致");
            check(helper, roundTrip.settlement() == point.settlement(),
                    "往返后结算方式应一致");
            check(helper, roundTrip.time().openSeconds() == point.time().openSeconds(),
                    "往返后开放时间应一致");
            check(helper, json.has("box") && !json.has("id"), "写回 JSON 应含 box 且不含 id 字段");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("jsonRoundTripKeepsAllFields: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static JsonObject badShapeJson() {
        JsonObject json = new JsonObject();
        json.addProperty("shape", "sphere");
        json.addProperty("settlement", "stay");
        return json;
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static Path tempBase(String name) throws IOException {
        Path build = Path.of("build");
        Files.createDirectories(build);
        return Files.createTempDirectory(build, "tmp-w3a-" + name + "-");
    }

    private static void writeJson(Path file, JsonObject json) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        JsonConfigWriter.writeJsonNow(file, json);
    }

    private static void cleanup(Path base) {
        ExtractConfig.clearForTests();
        if (base == null) {
            return;
        }
        try (Stream<Path> stream = Files.walk(base)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 临时目录清理失败不影响用例结果
                }
            });
        } catch (IOException ignored) {
            // 同上
        }
    }
}
