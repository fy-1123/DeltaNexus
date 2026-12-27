package com.deltanexus.system.test;

import com.deltanexus.system.match.core.FixedMatchWorldProvider;
import com.deltanexus.system.match.core.MatchDefinition;
import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.core.MatchWorldProvider;
import com.deltanexus.system.match.world.VoidMatchWorldProvider;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

/**
 * 空维度多实例（B13-C，用户 m18615）的回归测试。
 *
 * <p><b>为什么这些断言值得写</b>：多实例把「战局 = 一块配置好的地」变成「战局 = 那块地被复制到空维度的
 * 某个格子」。这里有三个互相独立、错一个就会毁存档量的地方：</p>
 *
 * <ol>
 *   <li><b>对角坐标的规范化</b>——管理员把 pos1 / pos2 填反是常事。不规范化就会得到负体积，
 *       复制循环一格都不跑、玩家掉进虚空，而且没有任何报错。</li>
 *   <li><b>格子间距</b>——两个格子重叠 = 两局玩家看到对方的地、方块互相覆盖。用户 m18653 拍板
 *       「边界之间至少留 1024 格空地」，这条必须钉住。</li>
 *   <li><b>坐标映射</b>——出生点从源世界平移进格子，平移量算错玩家就会出生在格子外面。</li>
 * </ol>
 *
 * <p><b>为什么不测真正的方块复制</b>：复制要往一个真实维度里写几万格，GameTest 的临时结构维度
 * 不是空维度、也不该被灌数据。复制的分帧逻辑（{@code CopyJob}）用纯算术断言覆盖，
 * 真正的落地效果只能在真机里看。</p>
 */
public final class VoidMatchWorldProviderTests {

    /** GameTest 需要实例化测试类，因此构造器必须公有。 */
    public VoidMatchWorldProviderTests() {
    }

    /** 注册到 GameTest 注册表（由 {@code DeltaNexus} 构造器接线）。 */
    public static void register() {
        GameTestRegistry.register(VoidMatchWorldProviderTests.class);
    }

    // ---------------------------------------------------------------- 1. Bounds

    /**
     * 对角填反必须自动纠正。
     *
     * <p>这是管理员最容易犯的错：先站到东北角按 pos1、再跑到西南角按 pos2。
     * 如果不规范化，{@code sizeX()} 会是负数、{@code volume()} 为负，
     * 复制任务一格都不跑，而日志里只有一句「已排入队列」。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void boundsNormalizesReversedCorners(GameTestHelper helper) {
        MatchDefinition.Bounds reversed = new MatchDefinition.Bounds(100, 70, 200, 10, 60, 50);
        check(helper, "填反的对角必须规范化成 min <= max",
                reversed.minX() == 10 && reversed.maxX() == 100
                        && reversed.minY() == 60 && reversed.maxY() == 70
                        && reversed.minZ() == 50 && reversed.maxZ() == 200);
        check(helper, "规范化后尺寸应为正（91 × 11 × 151）",
                reversed.sizeX() == 91 && reversed.sizeY() == 11 && reversed.sizeZ() == 151);
        check(helper, "规范化后体积应为正", reversed.volume() == 91L * 11L * 151L);
        helper.succeed();
    }

    /** Y 必须夹在世界高度内（-64..319），否则复制会越界。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void boundsClampsYToWorldHeight(GameTestHelper helper) {
        MatchDefinition.Bounds tooTall = new MatchDefinition.Bounds(0, -500, 0, 15, 5000, 15);
        check(helper, "Y 下限必须夹到 -64", tooTall.minY() == MatchDefinition.Bounds.MIN_Y);
        check(helper, "Y 上限必须夹到 319", tooTall.maxY() == MatchDefinition.Bounds.MAX_Y);
        check(helper, "夹完后 Y 跨度应是 384", tooTall.sizeY() == 384);
        helper.succeed();
    }

    /** 单点选区（pos1 == pos2）合法：一格也是范围。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void boundsAllowsSingleBlock(GameTestHelper helper) {
        MatchDefinition.Bounds single = new MatchDefinition.Bounds(5, 64, 5, 5, 64, 5);
        check(helper, "单点选区体积应为 1", single.volume() == 1L);
        check(helper, "单点选区三个跨度都应是 1",
                single.sizeX() == 1 && single.sizeY() == 1 && single.sizeZ() == 1);
        helper.succeed();
    }

    /**
     * 不再有体积上限：大范围必须能正常解析回来（0.6.26 按需求移除 8,000,000 上限）。
     *
     * <p>复制仍按每 tick 预算分帧推进（{@code world.blocks_per_tick}，默认 4096），
     * 范围越大只是铺得越久，不会一次性卡死服务端。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void boundsAcceptsOversizedVolume(GameTestHelper helper) {
        // 2000 × 384 × 2000 = 1.536e9，远超旧上限
        MatchDefinition.Bounds huge = new MatchDefinition.Bounds(0, -64, 0, 1999, 319, 1999);
        check(helper, "超大范围体积应正确算出 1.536e9", huge.volume() == 2000L * 384L * 2000L);
        var json = new com.google.gson.JsonObject();
        json.add("bounds", huge.toJson());
        MatchDefinition.Bounds parsed = MatchDefinition.Bounds.fromJson(json);
        check(helper, "超大范围必须能从 JSON 解析回来", parsed != null && parsed.volume() == huge.volume());
        helper.succeed();
    }

    // ---------------------------------------------------------------- 2. 坐标映射

    /** 出生点必须从源世界坐标平移进格子，而不是原样留在源世界坐标。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void mapToShiftsSpawnIntoCell(GameTestHelper helper) {
        MatchDefinition.Bounds bounds = new MatchDefinition.Bounds(1000, 64, 2000, 1099, 100, 2099);
        // 源世界里的一角 → 格子原点
        int[] corner = bounds.mapTo(1000, 70, 2000, 0, 0);
        check(helper, "源世界 min 角应映射到格子原点",
                corner[0] == 0 && corner[1] == 70 && corner[2] == 0);
        // 格子原点在 X=5000 时，同一个角应落在 5000
        int[] shifted = bounds.mapTo(1000, 70, 2000, 5000, 300);
        check(helper, "格子原点平移量必须完整加到映射结果上",
                shifted[0] == 5000 && shifted[1] == 70 && shifted[2] == 300);
        // Y 不平移（空维度与源世界同高）
        check(helper, "Y 不做平移", shifted[1] == 70);
        helper.succeed();
    }

    /** {@code contains} 只认范围内，边界值算在内。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void containsIsInclusive(GameTestHelper helper) {
        MatchDefinition.Bounds bounds = new MatchDefinition.Bounds(0, 0, 0, 10, 10, 10);
        check(helper, "min 角应在范围内", bounds.contains(0, 0, 0));
        check(helper, "max 角应在范围内", bounds.contains(10, 10, 10));
        check(helper, "范围外一点不应在范围内", !bounds.contains(11, 10, 10));
        helper.succeed();
    }

    // ---------------------------------------------------------------- 3. JSON 往返

    /**
     * 范围必须能从 JSON 读回来，且写出的是<b>扁平六键</b>。
     *
     * <p>形状必须和 {@code CfgSchemas.raid()} 的 {@code bounds} 组一致——编辑器按扁平键声明字段，
     * 写出 {@code min}/{@code max} 数组的话，玩家在界面里改一格就整批保存被拒。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void boundsJsonRoundTrips(GameTestHelper helper) {
        MatchDefinition.Bounds original = new MatchDefinition.Bounds(-100, 60, -200, 100, 80, 200);
        var json = new com.google.gson.JsonObject();
        json.add("bounds", original.toJson());
        MatchDefinition.Bounds parsed = MatchDefinition.Bounds.fromJson(json);
        if (parsed == null) {
            helper.fail("范围 JSON 读回来是 null");
            return;
        }
        check(helper, "JSON 往返后 min 角必须一致",
                parsed.minX() == -100 && parsed.minY() == 60 && parsed.minZ() == -200);
        check(helper, "JSON 往返后 max 角必须一致",
                parsed.maxX() == 100 && parsed.maxY() == 80 && parsed.maxZ() == 200);
        var written = original.toJson();
        check(helper, "写出的必须是扁平六键（与编辑器 schema 一致）",
                written.has("min_x") && written.has("max_z") && !written.has("min"));
        helper.succeed();
    }

    /** 没配范围时必须返回 null，而不是抛异常（绝大多数战局不开多实例）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void boundsFromJsonIsNullWhenAbsent(GameTestHelper helper) {
        check(helper, "空对象应读出 null", MatchDefinition.Bounds.fromJson(new com.google.gson.JsonObject()) == null);
        check(helper, "null 应读出 null", MatchDefinition.Bounds.fromJson(null) == null);
        helper.succeed();
    }

    // ---------------------------------------------------------------- 4. 格子分配与间距

    /**
     * 两个战局的格子<b>边界之间</b>至少留 1024 格（用户 m18653 拍板）。
     *
     * <p>注意是边界距不是中心距：范围大小不同的两局，中心距相等时边界距可以差很多。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void gridsKeepSpacingBetweenEdges(GameTestHelper helper) {
        VoidMatchWorldProvider provider = VoidMatchWorldProvider.instance();
        provider.clearForTests();
        int spacing = MatchGlobalConfig.get().world().minSpacing();
        check(helper, "默认间距应是 1024（用户 m18653 拍板）", spacing == 1024);

        MatchDefinition first = raidWithBounds("spacing_a", new MatchDefinition.Bounds(0, 60, 0, 99, 80, 99));
        MatchDefinition second = raidWithBounds("spacing_b", new MatchDefinition.Bounds(0, 60, 0, 49, 80, 49));
        if (first == null || second == null) {
            helper.fail("测试用的战局定义没能解析出来");
            return;
        }
        provider.prepare(first);
        provider.prepare(second);

        int firstOrigin = provider.originXOf("spacing_a");
        int secondOrigin = provider.originXOf("spacing_b");
        check(helper, "两个战局都应分配到格子",
                firstOrigin != Integer.MIN_VALUE && secondOrigin != Integer.MIN_VALUE);
        // 第一个格子占 100 宽（0..99），边界距 = secondOrigin - (firstOrigin + 100)
        int edgeGap = secondOrigin - (firstOrigin + first.bounds().sizeX());
        check(helper, "格子边界之间至少要有 " + spacing + " 格空地，实际 " + edgeGap, edgeGap >= spacing);
        provider.clearForTests();
        helper.succeed();
    }

    /** 没配范围的战局不能进空维度（prepare 返回 false，调用方回落固定世界）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void prepareRejectsDefinitionWithoutBounds(GameTestHelper helper) {
        VoidMatchWorldProvider provider = VoidMatchWorldProvider.instance();
        provider.clearForTests();
        MatchDefinition noBounds = raidWithBounds("no_bounds", null);
        if (noBounds == null) {
            helper.fail("测试用的战局定义没能解析出来");
            return;
        }
        check(helper, "没配 bounds 时 prepare 必须返回 false", !provider.prepare(noBounds));
        check(helper, "没配 bounds 时不应分配格子",
                provider.originXOf("no_bounds") == Integer.MIN_VALUE);
        provider.clearForTests();
        helper.succeed();
    }

    /** 单点退化范围（面板单角写盘的历史产物）不能进空维度，选择提供者必须回落固定世界。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void singleBlockBoundsFallsBackToFixedWorld(GameTestHelper helper) {
        VoidMatchWorldProvider provider = VoidMatchWorldProvider.instance();
        provider.clearForTests();
        MatchDefinition single = raidWithBounds("single_block", new MatchDefinition.Bounds(5, 64, 5, 5, 64, 5));
        if (single == null) {
            helper.fail("测试用的战局定义没能解析出来");
            return;
        }
        check(helper, "单点范围应被识别", single.bounds().isSingleBlock());
        check(helper, "单点范围必须回落固定世界（否则玩家会被送进一格虚空）",
                MatchWorldProvider.forDefinition(single) instanceof FixedMatchWorldProvider);
        check(helper, "单点范围 prepare 必须返回 false", !provider.prepare(single));
        check(helper, "单点范围不应分配格子", provider.originXOf("single_block") == Integer.MIN_VALUE);
        provider.clearForTests();
        helper.succeed();
    }

    /** 同一战局改了边界尺寸后，格子必须按新尺寸重新分配，不能沿用旧尺寸的起点。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void changedBoundsSizeReallocatesGrid(GameTestHelper helper) {
        VoidMatchWorldProvider provider = VoidMatchWorldProvider.instance();
        provider.clearForTests();
        MatchDefinition first = raidWithBounds("realloc", new MatchDefinition.Bounds(0, 60, 0, 99, 80, 99));
        MatchDefinition other = raidWithBounds("realloc_other", new MatchDefinition.Bounds(0, 60, 0, 49, 80, 49));
        MatchDefinition resized = raidWithBounds("realloc", new MatchDefinition.Bounds(0, 60, 0, 199, 80, 199));
        if (first == null || other == null || resized == null) {
            helper.fail("测试用的战局定义没能解析出来");
            return;
        }
        provider.prepare(first);
        int firstOrigin = provider.originXOf("realloc");
        provider.prepare(other);
        int otherOrigin = provider.originXOf("realloc_other");
        check(helper, "改尺寸前两个战局都应分到格子",
                firstOrigin != Integer.MIN_VALUE && otherOrigin != Integer.MIN_VALUE);
        provider.prepare(resized);
        int newOrigin = provider.originXOf("realloc");
        check(helper, "改尺寸后应重新分配格子（起点要变，且排在其它战局之后）",
                newOrigin != Integer.MIN_VALUE && newOrigin != firstOrigin && newOrigin >= otherOrigin);
        provider.clearForTests();
        helper.succeed();
    }

    /** 默认配置必须是「开多实例 + 空维度 deltanexus:matches + 间距 1024」。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldDefaultsMatchDecisions(GameTestHelper helper) {
        MatchGlobalConfig.World defaults = MatchGlobalConfig.defaults().world();
        check(helper, "默认应开启多实例", defaults.multiInstance());
        check(helper, "默认空维度应是 " + VoidMatchWorldProvider.DEFAULT_DIMENSION,
                VoidMatchWorldProvider.DEFAULT_DIMENSION.equals(defaults.voidDimension()));
        check(helper, "默认间距应是 1024", defaults.minSpacing() == 1024);
        check(helper, "默认每 tick 复制预算应是 4096", defaults.blocksPerTick() == 4096);
        helper.succeed();
    }

    /** 空维度 id 必须与模组自带 datapack 的维度文件名一致（改了这里就要改 json）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void defaultDimensionMatchesDatapack(GameTestHelper helper) {
        check(helper, "空维度 id 应是 deltanexus:matches",
                "deltanexus:matches".equals(VoidMatchWorldProvider.DEFAULT_DIMENSION));
        check(helper, "provider id 应是 void", "void".equals(VoidMatchWorldProvider.ID));
        helper.succeed();
    }

    /**
     * 提供者选择必须<b>按这一局有没有配范围</b>决定，不能只看全局开关。
     *
     * <p>这条是 2026-12-08 修掉的真 bug 的回归守卫：`world.multi_instance` 默认是 true，
     * 如果选择只看全局开关，那么所有没配 {@code bounds} 的老战局都会被送去
     * {@link VoidMatchWorldProvider#prepare}，而它必然返回 false → {@code MatchRegistry.start}
     * 直接拒绝开局。两个既有用例（{@code matchregistrytests.deleteunloadsdefinitionandstopsinstance}
     * 与 {@code matchregistrytests.b10cnotstarteddefinitionisjoinable}）就是这么红的。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void providerIsChosenByBoundsPresence(GameTestHelper helper) {
        VoidMatchWorldProvider.instance().clearForTests();
        MatchDefinition withBounds = raidWithBounds("pick_with", new MatchDefinition.Bounds(0, 60, 0, 31, 70, 31));
        MatchDefinition withoutBounds = raidWithBounds("pick_without", null);
        if (withBounds == null || withoutBounds == null) {
            helper.fail("测试用的战局定义没能解析出来");
            return;
        }
        // 默认配置 multi_instance = true（见 worldDefaultsMatchDecisions）
        check(helper, "默认应开启多实例", MatchGlobalConfig.get().world().multiInstance());
        check(helper, "配了 bounds 的战局应走空维度",
                MatchWorldProvider.forDefinition(withBounds) instanceof VoidMatchWorldProvider);
        check(helper, "没配 bounds 的战局必须回落固定世界（否则开局会被否掉）",
                MatchWorldProvider.forDefinition(withoutBounds) instanceof FixedMatchWorldProvider);
        // 显式关掉多实例时，即使配了范围也走固定世界
        check(helper, "关掉多实例时应一律固定世界",
                MatchWorldProvider.select(false) instanceof FixedMatchWorldProvider);
        VoidMatchWorldProvider.instance().clearForTests();
        helper.succeed();
    }

    /**
     * 造一个只带范围的最小战局定义。
     *
     * <p>走 {@code RaidDefinition.fromJson} 而不是直接 new：{@code MatchDefinition.Builder}
     * 的构造器是 private，而且生产路径本来就只有「从 JSON 解析」这一条——
     * 用同一条路造测试数据，顺带把解析路径也覆盖了。</p>
     *
     * @param id     战局 id
     * @param bounds 范围（null 表示不配）
     * @return 解析出的定义；解析失败返回 null
     */
    private static MatchDefinition raidWithBounds(String id, MatchDefinition.Bounds bounds) {
        var json = new com.google.gson.JsonObject();
        json.addProperty("id", id);
        json.addProperty("display_name", id);
        json.addProperty("dimension", "minecraft:overworld");
        if (bounds != null) {
            json.add("bounds", bounds.toJson());
        }
        return com.deltanexus.system.match.raid.RaidDefinition.fromJson(json, id);
    }

    /** 私有辅助：与其它测试类同款的断言封装。 */
    private static void check(GameTestHelper helper, String message, boolean condition) {
        if (!condition) {
            helper.fail(message);
        }
    }
}