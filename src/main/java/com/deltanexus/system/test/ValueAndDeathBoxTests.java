package com.deltanexus.system.test;

import com.deltanexus.system.match.raid.DeathBoxPlacement;
import com.deltanexus.system.match.raid.DeathBoxProbe;
import com.deltanexus.system.value.ItemValueConfig;
import com.deltanexus.system.value.ItemValueService;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 准入价值 + 死亡盒回归测试（0.6.0Beta / W2-C）。
 *
 * <p>只测纯逻辑，不依赖真实世界：</p>
 * <ul>
 *   <li>{@link ItemValueConfig}：by_id / by_tag / by_size / default / 优先级 / 损坏回退 / 默认 JSON；</li>
 *   <li>{@link ItemValueService}：{@link ItemValueService#sumValues(Iterable)} 与
 *       {@link ItemValueService#meetsAccess(long, long, long)} 边界；</li>
 *   <li>{@link DeathBoxPlacement}：用地毯/雪层/水/空气/空中/虚空/被占位等假探针场景验证落点、
 *       回滚、螺旋确定性、队列幂等。</li>
 * </ul>
 *
 * <p>所有临时文件都在 {@code build/tmp-w2c-*}，绝不触碰真实 config。</p>
 */
public class ValueAndDeathBoxTests {

    /** 由 {@code DeltaNexus} 构造器调用（普通服务器注册无害，仅 GameTestServer 执行）。 */
    public static void register() {
        GameTestRegistry.register(ValueAndDeathBoxTests.class);
    }

    // ==================================================================
    // 任务 A：准入价值
    // ==================================================================

    /** A1) by_id 命中优先返回配置值；未命中回退 default。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void valueById(GameTestHelper helper) {
        ItemValueConfig cfg = ItemValueConfig.fromJson(parse("""
                {"default": 100, "by_id": {"minecraft:diamond": 5000}}
                """));
        check(helper, cfg.valueOf("minecraft:diamond", 1, 1, Set.of()) == 5000L,
                "by_id 命中应为 5000，实际 " + cfg.valueOf("minecraft:diamond", 1, 1, Set.of()));
        check(helper, cfg.valueOf("minecraft:stone", 1, 1, Set.of()) == 100L,
                "by_id 未命中应回退 default=100");
        helper.succeed();
    }

    /** A2) by_tag 命中（配置/查询两侧带不带前缀 '#' 均可）；未知 tag 回退 default。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void valueByTag(GameTestHelper helper) {
        ItemValueConfig cfg = ItemValueConfig.fromJson(parse("""
                {"default": 100, "by_tag": {"#minecraft:logs": 20, "minecraft:planks": 15}}
                """));
        check(helper, cfg.valueOf("minecraft:oak_log", 1, 1, Set.of("#minecraft:logs")) == 20L,
                "by_tag '#minecraft:logs' 应为 20");
        check(helper, cfg.valueOf("minecraft:oak_planks", 1, 1, Set.of("#minecraft:planks")) == 15L,
                "配置键无 '#'、查询带 '#' 也应命中 15");
        check(helper, cfg.valueOf("minecraft:stone", 1, 1, Set.of("#forge:ores")) == 100L,
                "未知 tag 应回退 default");
        helper.succeed();
    }

    /** A3) by_size 按 w*h 面积精确匹配；未命中回退 default。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void valueBySize(GameTestHelper helper) {
        ItemValueConfig cfg = ItemValueConfig.fromJson(parse("""
                {"default": 7, "by_size": [{"w": 3, "h": 3, "value": 800}, {"w": 2, "h": 2, "value": 300}]}
                """));
        check(helper, cfg.valueOf("x:any", 3, 3, Set.of()) == 800L, "3x3 面积应命中 800");
        check(helper, cfg.valueOf("x:any", 2, 2, Set.of()) == 300L, "2x2 面积应命中 300");
        check(helper, cfg.valueOf("x:any", 1, 1, Set.of()) == 7L, "1x1 未命中应回退 default=7");
        helper.succeed();
    }

    /** A4) default 缺失/字段全无 → 内置默认；内置默认 JSON 自身可被解析。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void valueDefault(GameTestHelper helper) {
        ItemValueConfig emptyCfg = ItemValueConfig.fromJson(new JsonObject());
        check(helper, emptyCfg.defaultValue() == ItemValueConfig.DEFAULT_VALUE,
                "空配置默认值应为 " + ItemValueConfig.DEFAULT_VALUE);
        check(helper, emptyCfg.valueOf("a:b", 1, 1, Set.of()) == ItemValueConfig.DEFAULT_VALUE,
                "空配置查询应回退内置默认");

        ItemValueConfig custom = ItemValueConfig.fromJson(parse("{\"default\": 42}"));
        check(helper, custom.valueOf("a:b", 1, 1, Set.of()) == 42L, "自定义 default 应为 42");

        ItemValueConfig builtIn = ItemValueConfig.fromJson(ItemValueConfig.defaultJson());
        check(helper, builtIn.valueOf("minecraft:diamond", 1, 1, Set.of()) == 5000L,
                "内置默认 JSON 中钻石应为 5000");
        check(helper, builtIn.valueOf("a:b", 1, 1, Set.of()) == ItemValueConfig.DEFAULT_VALUE,
                "内置默认 JSON 的 default 应为 " + ItemValueConfig.DEFAULT_VALUE);
        helper.succeed();
    }

    /** A5) 优先级：by_id > by_tag > by_size > default；多 tag 命中取字典序最小（确定性）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void valuePriority(GameTestHelper helper) {
        ItemValueConfig cfg = ItemValueConfig.fromJson(parse("""
                {
                  "default": 1,
                  "by_id": {"minecraft:diamond": 5000},
                  "by_tag": {"#minecraft:logs": 20, "#minecraft:planks": 15},
                  "by_size": [{"w": 1, "h": 1, "value": 800}]
                }
                """));
        check(helper, cfg.valueOf("minecraft:diamond", 1, 1, Set.of("#minecraft:logs")) == 5000L,
                "by_id 应压过 by_tag/by_size");
        check(helper, cfg.valueOf("minecraft:oak_log", 1, 1, Set.of("#minecraft:logs")) == 20L,
                "by_tag 应压过 by_size/default");
        check(helper, cfg.valueOf("minecraft:stone", 1, 1, Set.of()) == 800L,
                "by_size 应压过 default");
        // Set 迭代顺序不定，但结果必须确定：字典序最小 tag = #minecraft:logs → 20。
        check(helper, cfg.valueOf("a:b", 1, 1, Set.of("#minecraft:planks", "#minecraft:logs")) == 20L,
                "多 tag 命中应取字典序最小 tag 的值");
        helper.succeed();
    }

    /** A6) meetsAccess 边界：min/max 均含端点；max=Long.MAX_VALUE 视为不限。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void meetsAccessBounds(GameTestHelper helper) {
        check(helper, ItemValueService.meetsAccess(500L, 100L, 1000L), "500 在 [100,1000] 内应通过");
        check(helper, ItemValueService.meetsAccess(100L, 100L, 1000L), "下界端点应通过");
        check(helper, ItemValueService.meetsAccess(1000L, 100L, 1000L), "上界端点应通过");
        check(helper, !ItemValueService.meetsAccess(99L, 100L, 1000L), "低于下界应拒绝");
        check(helper, !ItemValueService.meetsAccess(1001L, 100L, 1000L), "高于上界应拒绝");
        check(helper, ItemValueService.meetsAccess(0L, 0L, Long.MAX_VALUE),
                "max=Long.MAX_VALUE 应视为不限");
        check(helper, ItemValueService.meetsAccess(Long.MAX_VALUE, 0L, Long.MAX_VALUE),
                "不限上限时极大值也应通过");
        check(helper, !ItemValueService.meetsAccess(0L, 1L, Long.MAX_VALUE),
                "不限上限仍需满足下界");
        helper.succeed();
    }

    /** A7) 配置损坏/类型非法 → 静默回退默认，不抛异常；null 也与默认等价。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configCorruptFallback(GameTestHelper helper) {
        Path dir = null;
        try {
            dir = tempDir("corrupt");
            // 1) 非法 JSON 文本
            Path broken = dir.resolve("broken.json");
            write(broken, "{ this is not json ");
            ItemValueConfig fromBroken = ItemValueConfig.load(broken);
            check(helper, fromBroken.defaultValue() == ItemValueConfig.DEFAULT_VALUE,
                    "损坏 JSON 应回退内置默认值");
            check(helper, fromBroken.byIdSize() == 0 && fromBroken.byTagSize() == 0
                            && fromBroken.bySizeSize() == 0,
                    "损坏 JSON 不应解析出任何规则");

            // 2) JSON 是 null 字面量 → getAsJsonObject 失败 → 回退默认
            Path jsonNull = dir.resolve("null.json");
            write(jsonNull, "null");
            check(helper, ItemValueConfig.load(jsonNull).defaultValue() == ItemValueConfig.DEFAULT_VALUE,
                    "JSON null 应回退内置默认值");

            // 3) 类型非法：default 非数字、by_id 非对象、by_tag 值非数字、by_size 非数组
            ItemValueConfig badTypes = ItemValueConfig.fromJson(parse("""
                    {"default": "abc", "by_id": [], "by_tag": {"#x": "y"}, "by_size": {"a": 1}}
                    """));
            check(helper, badTypes.defaultValue() == ItemValueConfig.DEFAULT_VALUE,
                    "非法 default 应回退内置默认值");
            check(helper, badTypes.byIdSize() == 0 && badTypes.byTagSize() == 0
                            && badTypes.bySizeSize() == 0,
                    "非法规则字段应被忽略");

            // 4) null 对象与文件不存在
            check(helper, ItemValueConfig.fromJson(null).defaultValue() == ItemValueConfig.DEFAULT_VALUE,
                    "fromJson(null) 应回退默认");
            check(helper, ItemValueConfig.load(dir.resolve("missing.json")).defaultValue()
                            == ItemValueConfig.DEFAULT_VALUE,
                    "文件不存在应回退默认");
            helper.succeed();
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(dir);
        }
    }

    /** A8) sumValues：空集合/null = 0；跳过 null/负值；正常求和；溢出饱和。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void sumValues(GameTestHelper helper) {
        check(helper, ItemValueService.sumValues(null) == 0L, "null 集合应为 0");
        check(helper, ItemValueService.sumValues(List.of()) == 0L, "空集合应为 0");
        check(helper, ItemValueService.sumValues(java.util.Arrays.asList(null, 5L, 0L, -3L, 7L)) == 12L,
                "应跳过 null/负值，5+7=12");
        check(helper, ItemValueService.sumValues(java.util.Arrays.asList(Long.MAX_VALUE, 10L))
                        == Long.MAX_VALUE,
                "溢出应饱和到 Long.MAX_VALUE");
        helper.succeed();
    }

    // ==================================================================
    // 任务 B：死亡盒落点 / 落位 / 队列
    // ==================================================================

    /** B1) 正常地面：死亡点可替换 + 有支撑 → DIRECT。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void directOnGround(GameTestHelper helper) {
        FakeProbe probe = new FakeProbe().solid(0, 4, 0);
        DeathBoxPlacement.Placement p = DeathBoxPlacement.plan(0, 5, 0, probe);
        check(helper, p.kind() == DeathBoxPlacement.Kind.DIRECT,
                "地面死亡应为 DIRECT，实际 " + p.kind());
        check(helper, p.x() == 0 && p.y() == 5 && p.z() == 0, "落点应为死亡点，实际 " + p);
        check(helper, DeathBoxPlacement.place(p, probe), "DIRECT 落位应成功");
        check(helper, probe.placedCount() == 1, "应只放置一次");
        helper.succeed();
    }

    /** B2) 地毯 / 雪层 / 空气：都视为可替换且有支撑 → DIRECT（六场景之三）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void carpetSnowAirDirect(GameTestHelper helper) {
        // 真实探针对地毯/雪层单独放行；纯逻辑等价输入都是「可替换 + 有支撑」。
        FakeProbe probe = new FakeProbe()
                .solid(0, 4, 0)    // 空气柱：脚下实心
                .solid(10, 4, 0)   // 地毯位：地毯本身可替换、下方实心
                .solid(20, 4, 0);  // 雪层位：同上
        for (int x : new int[]{0, 10, 20}) {
            DeathBoxPlacement.Placement p = DeathBoxPlacement.plan(x, 5, 0, probe);
            check(helper, p.kind() == DeathBoxPlacement.Kind.DIRECT,
                    "x=" + x + " 应为 DIRECT，实际 " + p.kind());
            check(helper, p.x() == x && p.y() == 5, "x=" + x + " 应落在死亡点，实际 " + p);
        }
        helper.succeed();
    }

    /** B3) 水：死亡点可替换但无支撑 → 向下扫描到水面下最近支撑点 → DOWN_SCAN。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void waterNoSupportDownScan(GameTestHelper helper) {
        FakeProbe probe = new FakeProbe().solid(0, 2, 0); // y=2 实心地面，3..5 是水
        DeathBoxPlacement.Placement p = DeathBoxPlacement.plan(0, 5, 0, probe);
        check(helper, p.kind() == DeathBoxPlacement.Kind.DOWN_SCAN,
                "水中死亡应为 DOWN_SCAN，实际 " + p.kind());
        check(helper, p.x() == 0 && p.y() == 3 && p.z() == 0,
                "应落在 y=3（y=2 之上），实际 " + p);
        helper.succeed();
    }

    /** B4) 空中死亡：地面在向下第 8 格 → DOWN_SCAN 边界恰好命中。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void skyDeathDownScanEight(GameTestHelper helper) {
        FakeProbe probe = new FakeProbe().solid(0, 11, 0); // 死亡 y=20，最近落点 y=12（距离 8）
        DeathBoxPlacement.Placement p = DeathBoxPlacement.plan(0, 20, 0, probe);
        check(helper, p.kind() == DeathBoxPlacement.Kind.DOWN_SCAN,
                "空中死亡应向下扫描，实际 " + p.kind());
        check(helper, p.y() == 12, "8 格内应命中 y=12，实际 y=" + p.y());

        // 地面再低一格（距离 9 > 8）→ 向下扫描失败，且同层无支撑 → FALLBACK
        FakeProbe tooFar = new FakeProbe().solid(0, 10, 0);
        DeathBoxPlacement.Placement fallback = DeathBoxPlacement.plan(0, 20, 0, tooFar);
        check(helper, fallback.kind() == DeathBoxPlacement.Kind.FALLBACK,
                "超过 8 格且同层无支撑应 FALLBACK，实际 " + fallback.kind());
        helper.succeed();
    }

    /** B5) 向下扫不到但旁边有支撑 → 螺旋扫描 SPIRAL（距死亡点最近的候选优先）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void noSupportSpiral(GameTestHelper helper) {
        // 死亡柱 (0,20) 下方 8 格全空；仅 (1,19) 是实心 → (1,20) 可落位。
        FakeProbe probe = new FakeProbe().solid(1, 19, 0);
        DeathBoxPlacement.Placement p = DeathBoxPlacement.plan(0, 20, 0, probe);
        check(helper, p.kind() == DeathBoxPlacement.Kind.SPIRAL,
                "应走螺旋扫描，实际 " + p.kind());
        check(helper, p.x() == 1 && p.y() == 20 && p.z() == 0,
                "应落在最近的 (1,20,0)，实际 " + p);
        helper.succeed();
    }

    /** B6) 虚空 / y 越界 → 直接 FALLBACK（不做向下扫描与螺旋）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void voidOutOfBoundsFallback(GameTestHelper helper) {
        FakeProbe probe = new FakeProbe();
        DeathBoxPlacement.Placement below = DeathBoxPlacement.plan(0, -80, 0, probe);
        check(helper, below.kind() == DeathBoxPlacement.Kind.FALLBACK,
                "低于 minBuildY 应 FALLBACK，实际 " + below.kind());
        check(helper, below.x() == 0 && below.y() == -80 && below.z() == 0,
                "FALLBACK 坐标应为死亡点，实际 " + below);

        DeathBoxPlacement.Placement above = DeathBoxPlacement.plan(0, 400, 0, probe);
        check(helper, above.kind() == DeathBoxPlacement.Kind.FALLBACK,
                "高于 maxBuildY 应 FALLBACK，实际 " + above.kind());
        helper.succeed();
    }

    /** B7) 落位校验失败 → 回滚 + false；成功 → 不回滚。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void verifyFailRollback(GameTestHelper helper) {
        // 成功路径
        FakeProbe ok = new FakeProbe().solid(0, 4, 0);
        DeathBoxPlacement.Placement p = DeathBoxPlacement.plan(0, 5, 0, ok);
        check(helper, DeathBoxPlacement.place(p, ok), "校验通过时应落位成功");
        check(helper, ok.restoreCount() == 0, "成功时不应回滚");

        // 回查失败 → 必须 restore 回滚并返回 false
        FakeProbe bad = new FakeProbe().solid(0, 4, 0);
        bad.verifyContainer = false;
        DeathBoxPlacement.Placement bp = DeathBoxPlacement.plan(0, 5, 0, bad);
        check(helper, !DeathBoxPlacement.place(bp, bad), "verifyContainer=false 应返回 false");
        check(helper, bad.restoreCount() == 1, "失败应回滚一次，实际 " + bad.restoreCount());
        check(helper, bad.placedCount() == 0, "回滚后不应残留已放置方块");
        check(helper, !bad.solids.contains(FakeProbe.key(0, 5, 0)), "回滚应恢复原方块状态");

        // setBlock 被拒绝（保护地/权限）→ 同样走回滚路径并返回 false
        FakeProbe denied = new FakeProbe().solid(0, 4, 0);
        denied.allowSet = false;
        DeathBoxPlacement.Placement dp = DeathBoxPlacement.plan(0, 5, 0, denied);
        check(helper, !DeathBoxPlacement.place(dp, denied), "setBlock=false 应返回 false");
        check(helper, denied.restoreCount() == 1, "setBlock 失败也应回滚（幂等）");

        // FALLBACK 落点不应触碰世界
        FakeProbe untouched = new FakeProbe();
        check(helper, !DeathBoxPlacement.place(
                        new DeathBoxPlacement.Placement(0, 5, 0, DeathBoxPlacement.Kind.FALLBACK), untouched),
                "FALLBACK 落点 place 应返回 false");
        check(helper, untouched.placedCount() == 0 && untouched.restoreCount() == 0,
                "FALLBACK 落点不应 setBlock/restore");
        helper.succeed();
    }

    /** B8) 螺旋确定性：同输入两次 plan 结果完全相同（不受遍历/哈希顺序影响）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void spiralDeterministic(GameTestHelper helper) {
        FakeProbe probe = new FakeProbe()
                .solid(1, 19, 0)
                .solid(-1, 19, 0)
                .solid(0, 19, 1);
        DeathBoxPlacement.Placement first = DeathBoxPlacement.plan(0, 20, 0, probe);
        DeathBoxPlacement.Placement second = DeathBoxPlacement.plan(0, 20, 0, probe);
        check(helper, first.equals(second), "同输入两次 plan 应一致：" + first + " vs " + second);
        check(helper, first.kind() == DeathBoxPlacement.Kind.SPIRAL, "应为 SPIRAL，实际 " + first.kind());
        // 距离平方最小的候选里按 (dx,dz) 字典序：(-1,0) 先于 (0,1) 先于 (1,0)。
        check(helper, first.x() == -1 && first.z() == 0, "应按字典序选 (-1,0)，实际 " + first);
        helper.succeed();
    }

    /** B9) 被占位：死亡点可落位但已被占用 → 跳过，螺旋到相邻空位（六场景之被占位）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void occupiedSkipsToSpiral(GameTestHelper helper) {
        FakeProbe probe = new FakeProbe()
                .solid(0, 4, 0)
                .solid(1, 4, 0)
                .occupy(0, 5, 0);
        DeathBoxPlacement.Placement p = DeathBoxPlacement.plan(0, 5, 0, probe);
        check(helper, p.kind() == DeathBoxPlacement.Kind.SPIRAL,
                "死亡点被占位应走螺旋，实际 " + p.kind());
        check(helper, p.x() == 1 && p.y() == 5 && p.z() == 0, "应落在相邻空位 (1,5,0)，实际 " + p);
        helper.succeed();
    }

    /** B10) 队列：同坐标幂等去重、FALLBACK 不入队、drain 取出并清空、保持入队顺序。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void queueIdempotent(GameTestHelper helper) {
        DeathBoxPlacement.Queue queue = new DeathBoxPlacement.Queue();
        DeathBoxPlacement.Placement a = new DeathBoxPlacement.Placement(1, 2, 3,
                DeathBoxPlacement.Kind.DIRECT);
        check(helper, queue.enqueue(a), "首次入队应成功");
        check(helper, !queue.enqueue(a), "同坐标重复入队应被去重");
        check(helper, !queue.enqueue(new DeathBoxPlacement.Placement(1, 2, 3,
                DeathBoxPlacement.Kind.SPIRAL)), "同坐标不同 kind 也应去重");
        check(helper, queue.size() == 1, "去重后 size 应为 1，实际 " + queue.size());
        check(helper, queue.contains(1, 2, 3), "contains 应识别已入队坐标");
        check(helper, !queue.enqueue(new DeathBoxPlacement.Placement(9, 9, 9,
                DeathBoxPlacement.Kind.FALLBACK)), "FALLBACK 不应入队");
        check(helper, !queue.enqueue(null), "null 不应入队");

        DeathBoxPlacement.Placement b = new DeathBoxPlacement.Placement(4, 5, 6,
                DeathBoxPlacement.Kind.SPIRAL);
        check(helper, queue.enqueue(b), "不同坐标应可入队");
        check(helper, queue.size() == 2, "size 应为 2");

        List<DeathBoxPlacement.Placement> drained = queue.drainReady();
        check(helper, drained.size() == 2, "drainReady 应取出 2 个，实际 " + drained.size());
        check(helper, drained.get(0).equals(a) && drained.get(1).equals(b), "应保持入队顺序");
        check(helper, queue.isEmpty() && queue.size() == 0, "drain 后队列应清空");
        check(helper, queue.drainReady().isEmpty(), "再次 drain 应为空");

        check(helper, queue.enqueue(a), "清空后同坐标应可再次入队");
        helper.succeed();
    }

    // ==================================================================
    // 假探针
    // ==================================================================

    /**
     * 纯逻辑假探针：世界被建模为「实心方块坐标集合」。
     *
     * <ul>
     *   <li>不在 {@code solids} 里的位置 = 空气（可替换）；</li>
     *   <li>某位置下方在 {@code solids} 里 = 有支撑；</li>
     *   <li>{@code setBlock} 成功会把该位置加入 {@code solids}（模拟放下容器方块），
     *       {@code restore} 会移除并记录回滚；</li>
     *   <li>{@code occupied} 独立建模「被占位」。</li>
     * </ul>
     */
    private static final class FakeProbe implements DeathBoxProbe {

        final Set<Long> solids = new HashSet<>();
        final Set<Long> occupied = new HashSet<>();
        final List<String> placed = new ArrayList<>();
        final List<String> restores = new ArrayList<>();
        boolean verifyContainer = true;
        boolean allowSet = true;
        int minY = -64;
        int maxY = 319;

        FakeProbe solid(int x, int y, int z) {
            solids.add(key(x, y, z));
            return this;
        }

        FakeProbe occupy(int x, int y, int z) {
            occupied.add(key(x, y, z));
            return this;
        }

        int placedCount() {
            return placed.size();
        }

        int restoreCount() {
            return restores.size();
        }

        @Override
        public boolean canReplace(int x, int y, int z) {
            if (y < minY || y > maxY) {
                return false;
            }
            return !solids.contains(key(x, y, z));
        }

        @Override
        public boolean hasSolidSupport(int x, int y, int z) {
            return solids.contains(key(x, y - 1, z));
        }

        @Override
        public boolean canPlace(int x, int y, int z) {
            return canReplace(x, y, z) && hasSolidSupport(x, y, z);
        }

        @Override
        public int minBuildY() {
            return minY;
        }

        @Override
        public int maxBuildY() {
            return maxY;
        }

        @Override
        public boolean occupied(int x, int y, int z) {
            return occupied.contains(key(x, y, z));
        }

        @Override
        public boolean setBlock(int x, int y, int z) {
            if (!allowSet) {
                return false;
            }
            placed.add(coords(x, y, z));
            solids.add(key(x, y, z));
            return true;
        }

        @Override
        public boolean verifyContainer(int x, int y, int z) {
            return verifyContainer;
        }

        @Override
        public void restore(int x, int y, int z, int backup) {
            restores.add(coords(x, y, z) + ":" + backup);
            solids.remove(key(x, y, z));
            placed.remove(coords(x, y, z));
        }

        static long key(int x, int y, int z) {
            return ((long) (x & 0x3FFFFFF) << 38)
                    | ((long) (z & 0x3FFFFFF) << 12)
                    | (y & 0xFFF);
        }

        private static String coords(int x, int y, int z) {
            return x + "," + y + "," + z;
        }
    }

    // ==================================================================
    // 工具
    // ==================================================================

    /** GameTest 工作目录下的 build/（不存在则创建）。 */
    private static Path buildDir() throws IOException {
        Path build = Path.of("build");
        Files.createDirectories(build);
        return build;
    }

    /** 唯一临时目录：build/tmp-w2c-<name>-XXXX。 */
    private static Path tempDir(String name) throws IOException {
        return Files.createTempDirectory(buildDir(), "tmp-w2c-" + name + "-");
    }

    private static void write(Path file, String text) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    /** 递归删除临时目录（best-effort，失败忽略）。 */
    private static void deleteTree(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        List<Path> paths = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(paths::add);
        } catch (IOException ignored) {
            return;
        }
        for (Path p : paths) {
            try {
                Files.deleteIfExists(p);
            } catch (IOException ignored) {
                // best-effort
            }
        }
    }

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    /** 断言；失败时 helper.fail 会抛 GameTest 异常（不会被 catch (IOException) 吞掉）。 */
    private static void check(GameTestHelper helper, boolean ok, String message) {
        if (!ok) {
            helper.fail(message);
        }
    }
}
