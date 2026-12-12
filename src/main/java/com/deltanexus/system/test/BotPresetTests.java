package com.deltanexus.system.test;

import com.deltanexus.system.match.bot.BotFillService;
import com.deltanexus.system.match.bot.BotPreset;
import com.deltanexus.system.match.bot.BotPresetConfig;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 人机预设用例（B14-B，用户 m21880）。
 *
 * <p>全部是纯逻辑断言，<b>不依赖 DFS 是否安装</b>：{@link BotPreset} 是零 MC 依赖的纯数据，
 * {@link BotPresetConfig} 是「内存快照 + JSON 往返」的纯配置类，
 * {@link BotFillService#factionOf} 是纯函数（同队同 UUID、异队异 UUID）。
 * 真正「人机造出来了、会互打」必须真实客户端 + DFS + 真机手测，这里测不了。</p>
 *
 * <p><b>每条用例结尾都要 {@link BotPresetConfig#resetForTests()}</b>：
 * 配置类是静态单例，不还原会让「删除」那条用例污染后面的所有用例。</p>
 */
public class BotPresetTests {

    public static void register() {
        GameTestRegistry.register(BotPresetTests.class);
    }

    // ------------------------------------------------------------------
    // BotPreset：夹取与归一化
    // ------------------------------------------------------------------

    /** id 归一化：trim + 小写 + 空白换下划线；空 id 必须抛。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void presetNormalizesId(GameTestHelper helper) {
        check(helper, "heavy_sniper".equals(BotPreset.normalizeId("  Heavy Sniper  ")),
                "id 必须 trim + 小写 + 空白换下划线");
        check(helper, "重甲兵".equals(BotPreset.normalizeId("重甲兵")),
                "允许中文 id（只换空白，不动其它字符）");
        check(helper, "".equals(BotPreset.normalizeId(null)), "null 必须归一化成空串");
        check(helper, "".equals(BotPreset.normalizeId("   ")), "纯空白必须归一化成空串");
        check(helper, BotPreset.normalizeId("x".repeat(200)).length() == BotPreset.MAX_ID_LENGTH,
                "超长 id 必须截到 MAX_ID_LENGTH");

        boolean threw = false;
        try {
            new BotPreset("   ", "", "", 1, 1, 1.0D, null);
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        check(helper, threw, "空 id 必须抛 IllegalArgumentException");

        helper.succeed();
    }

    /** 构造器把每个字段都夹到合法区间，绝不抛（除了空 id）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void presetClampsFields(GameTestHelper helper) {
        BotPreset low = new BotPreset("a", null, null, -99, -99, -5.0D, null);
        check(helper, low.count() == 1, "人数下限必须夹到 1");
        check(helper, low.weight() == 1, "权重下限必须夹到 1");
        check(helper, low.difficultyScale() == BotPreset.MIN_SCALE, "难度下限必须夹到 MIN_SCALE");
        check(helper, low.displayName().isEmpty(), "null 显示名必须变空串");
        check(helper, low.characterId().isEmpty(), "null 干员必须变空串（= 让 DFS 自选）");
        check(helper, low.attributes().isEmpty(), "null 属性表必须变空表");

        BotPreset high = new BotPreset("b", "B", "dealt_force_skills:assault/d_wolf",
                9999, 9999, 99.0D, null);
        check(helper, high.count() == BotPreset.MAX_COUNT, "人数上限必须夹到 MAX_COUNT");
        check(helper, high.weight() == BotPreset.MAX_WEIGHT, "权重上限必须夹到 MAX_WEIGHT");
        check(helper, high.difficultyScale() == BotPreset.MAX_SCALE, "难度上限必须夹到 MAX_SCALE");

        check(helper, BotPreset.clampScale(Double.NaN) == 1.0D, "NaN 必须回落 1.0");
        check(helper, BotPreset.clampScale(Double.POSITIVE_INFINITY) == 1.0D,
                "无穷必须回落 1.0（不能夹到 MAX，那会让手滑的 inf 变成 5 倍难度）");

        helper.succeed();
    }

    /** 属性级覆盖优先于整体倍率；非法属性名/值必须被丢弃。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void presetScaleOfPrefersOverride(GameTestHelper helper) {
        BotPreset preset = new BotPreset("tank", "坦克", "", 4, 10, 2.0D,
                Map.of("max_health", 3.0D, "  ARMOR  ", 0.5D, "bad", Double.NaN));

        check(helper, preset.scaleOf("max_health") == 3.0D, "有覆盖时用覆盖值");
        check(helper, preset.scaleOf("armor") == 0.5D,
                "属性名必须归一化（trim + 小写）后才匹配");
        check(helper, preset.scaleOf("attack_damage") == 2.0D,
                "没有覆盖时回落 difficulty_scale");
        check(helper, preset.scaleOf(null) == 2.0D, "null 属性名必须回落整体倍率");
        check(helper, !preset.attributes().containsKey("bad"),
                "非有限值的覆盖必须被丢弃");

        helper.succeed();
    }

    /** 派生副本只改一位，其余字段原样。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void presetWithersKeepOtherFields(GameTestHelper helper) {
        BotPreset base = new BotPreset("p", "原名", "dealt_force_skills:recon/luna", 6, 7, 1.5D,
                Map.of("max_health", 2.0D));

        BotPreset renamed = base.withDisplayName("新名");
        check(helper, "新名".equals(renamed.displayName()), "显示名必须改掉");
        check(helper, base.id().equals(renamed.id()), "id 不变");
        check(helper, base.count() == renamed.count(), "人数不变");
        check(helper, base.weight() == renamed.weight(), "权重不变");
        check(helper, base.difficultyScale() == renamed.difficultyScale(), "难度不变");
        check(helper, base.characterId().equals(renamed.characterId()), "干员不变");
        check(helper, base.attributes().equals(renamed.attributes()), "属性表不变");

        check(helper, base.withCount(12).count() == 12, "withCount 必须生效");
        check(helper, base.withWeight(3).weight() == 3, "withWeight 必须生效");
        check(helper, base.withDifficultyScale(0.25D).difficultyScale() == 0.25D,
                "withDifficultyScale 必须生效");
        check(helper, base.withCharacter("").characterId().isEmpty(),
                "withCharacter(\"\") 必须清成「让 DFS 自选」");
        check(helper, base.withCount(9999).count() == BotPreset.MAX_COUNT,
                "withCount 也必须夹取");

        helper.succeed();
    }

    /** 池内权重和。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void presetTotalWeightSumsPool(GameTestHelper helper) {
        check(helper, BotPreset.totalWeight(null) == 0, "null 池权重和为 0");
        check(helper, BotPreset.totalWeight(List.of()) == 0, "空池权重和为 0");

        List<BotPreset> pool = List.of(
                new BotPreset("a", "", "", 1, 5, 1.0D, null),
                new BotPreset("b", "", "", 1, 7, 1.0D, null),
                new BotPreset("c", "", "", 1, 3, 1.0D, null));
        check(helper, BotPreset.totalWeight(pool) == 15, "5 + 7 + 3 应为 15");

        helper.succeed();
    }

    // ------------------------------------------------------------------
    // BotPresetConfig：内存读写与 JSON 往返
    // ------------------------------------------------------------------

    /** 默认是空库——「开了填充人机但没配预设」必须合法且不刷任何东西。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configDefaultsEmpty(GameTestHelper helper) {
        BotPresetConfig.resetForTests();

        check(helper, BotPresetConfig.isEmpty(), "出厂必须一个预设都没有");
        check(helper, BotPresetConfig.size() == 0, "size() 必须为 0");
        check(helper, BotPresetConfig.get("nope") == null, "取不存在的 id 必须返回 null");
        check(helper, BotPresetConfig.resolvePool(List.of("nope")).isEmpty(),
                "解析全是失效 id 的池必须返回空表而不是崩");
        check(helper, BotPresetConfig.path().getFileName().toString()
                .equals(BotPresetConfig.FILE_NAME), "文件名应为 " + BotPresetConfig.FILE_NAME);

        BotPresetConfig.resetForTests();
        helper.succeed();
    }

    /** 增删改都只动内存，且 id 归一化后能取回。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configPutAndRemove(GameTestHelper helper) {
        BotPresetConfig.resetForTests();

        check(helper, BotPresetConfig.put(BotPreset.of("Heavy Sniper", "", 4)),
                "put 必须成功");
        check(helper, BotPresetConfig.size() == 1, "写入一个后 size() 应为 1");
        check(helper, BotPresetConfig.get("heavy_sniper") != null,
                "写入时必须归一化 id，否则取不回来");
        check(helper, BotPresetConfig.get("  HEAVY_SNIPER  ") != null,
                "读取时也必须容错大小写与空白");

        check(helper, BotPresetConfig.put(new BotPreset("heavy_sniper", "重甲", "", 8, 3, 1.0D, null)),
                "同 id 覆盖必须成功");
        check(helper, BotPresetConfig.size() == 1, "覆盖不增加数量");
        check(helper, BotPresetConfig.get("heavy_sniper").count() == 8, "覆盖后字段必须更新");

        check(helper, !BotPresetConfig.put(null), "put(null) 必须返回 false");
        check(helper, !BotPresetConfig.remove(null), "remove(null) 必须返回 false");
        check(helper, !BotPresetConfig.remove("nope"), "删不存在必须返回 false");
        check(helper, BotPresetConfig.remove("heavy_sniper"), "删存在必须返回 true");
        check(helper, BotPresetConfig.isEmpty(), "删完必须为空");

        BotPresetConfig.resetForTests();
        helper.succeed();
    }

    /** JSON 往返：写出去的每个字段都能读回来，含属性覆盖表。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configRoundTripsThroughJson(GameTestHelper helper) {
        BotPreset original = new BotPreset("heavy_sniper", "重甲狙击手",
                "dealt_force_skills:recon/raptor", 6, 25, 1.8D, Map.of("max_health", 2.5D));

        JsonObject json = BotPresetConfig.toJson(Map.of("heavy_sniper", original));
        check(helper, json.has("version"), "必须写 version");
        check(helper, json.get("version").getAsInt() == BotPresetConfig.VERSION,
                "version 必须等于 VERSION");
        check(helper, json.has("presets"), "必须写 presets");
        check(helper, json.getAsJsonObject("presets").has("heavy_sniper"),
                "预设必须用 id 当键");

        Map<String, BotPreset> back = BotPresetConfig.fromJson(json);
        check(helper, back.size() == 1, "读回必须还是一个");
        BotPreset restored = back.get("heavy_sniper");
        check(helper, restored != null, "读回必须能按 id 取到");
        check(helper, "重甲狙击手".equals(restored.displayName()), "显示名必须往返");
        check(helper, "dealt_force_skills:recon/raptor".equals(restored.characterId()),
                "干员 id 必须往返");
        check(helper, restored.count() == 6, "人数必须往返");
        check(helper, restored.weight() == 25, "权重必须往返");
        check(helper, Math.abs(restored.difficultyScale() - 1.8D) < 1.0E-6D,
                "难度倍率必须往返");
        check(helper, restored.attributes().containsKey("max_health"),
                "属性覆盖必须往返");
        check(helper, Math.abs(restored.scaleOf("max_health") - 2.5D) < 1.0E-6D,
                "属性覆盖的值必须往返");

        helper.succeed();
    }

    /** 坏 JSON 不能把模组带崩：缺字段回落默认，类型不对就跳过。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configToleratesBrokenJson(GameTestHelper helper) {
        check(helper, BotPresetConfig.fromJson(null).isEmpty(), "null JSON 必须读成空库");

        JsonObject empty = new JsonObject();
        check(helper, BotPresetConfig.fromJson(empty).isEmpty(),
                "没有 presets 的 JSON 必须读成空库");

        JsonObject wrongType = new JsonObject();
        wrongType.addProperty("presets", "不是对象");
        check(helper, BotPresetConfig.fromJson(wrongType).isEmpty(),
                "presets 不是对象时必须读成空库而不是崩");

        JsonObject partial = new JsonObject();
        JsonObject presets = new JsonObject();
        JsonObject entry = new JsonObject();
        entry.addProperty("count", 3);
        presets.add("only_count", entry);
        partial.add("presets", presets);
        Map<String, BotPreset> parsed = BotPresetConfig.fromJson(partial);
        check(helper, parsed.size() == 1, "只写 count 的条目必须仍能读出");
        BotPreset fallback = parsed.get("only_count");
        check(helper, fallback.count() == 3, "写了的字段必须生效");
        check(helper, fallback.weight() == 1, "没写的权重必须回落 1");
        check(helper, fallback.difficultyScale() == 1.0D, "没写的难度必须回落 1.0");
        check(helper, fallback.characterId().isEmpty(), "没写的干员必须回落空串");

        helper.succeed();
    }

    /** 预设数上限：新增超过 MAX_PRESETS 时拒绝，覆盖已有 id 不受限。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configRespectsPresetCap(GameTestHelper helper) {
        BotPresetConfig.resetForTests();

        for (int i = 0; i < BotPresetConfig.MAX_PRESETS; i++) {
            check(helper, BotPresetConfig.put(BotPreset.of("p" + i, "", 1)),
                    "第 " + i + " 个预设写入必须成功");
        }
        check(helper, BotPresetConfig.size() == BotPresetConfig.MAX_PRESETS,
                "写满后 size() 应等于上限");
        check(helper, !BotPresetConfig.put(BotPreset.of("overflow", "", 1)),
                "超过上限时新增必须被拒");
        check(helper, BotPresetConfig.put(BotPreset.of("p0", "", 9)),
                "覆盖已有 id 不受上限限制");

        BotPresetConfig.resetForTests();
        helper.succeed();
    }

    /** 池解析：失效 id 跳过，有效 id 保序。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void configResolvesPoolSkippingMissing(GameTestHelper helper) {
        BotPresetConfig.resetForTests();
        BotPresetConfig.put(BotPreset.of("a", "", 1));
        BotPresetConfig.put(BotPreset.of("c", "", 1));

        List<BotPreset> resolved = BotPresetConfig.resolvePool(List.of("a", "b", "c"));
        check(helper, resolved.size() == 2, "失效 id 必须被跳过（2 个有效）");
        check(helper, resolved.get(0).id().equals("a"), "必须保序：第一个是 a");
        check(helper, resolved.get(1).id().equals("c"), "必须保序：第二个是 c");
        check(helper, BotPresetConfig.resolvePool(null).isEmpty(), "null 池必须返回空表");
        check(helper, BotPresetConfig.resolvePool(List.of("", "  ")).isEmpty(),
                "空白 id 必须被跳过");

        BotPresetConfig.resetForTests();
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // BotFillService：阵营标记（纯函数部分）
    // ------------------------------------------------------------------

    /** 同队同 UUID、异队异 UUID、异局异 UUID——人机敌我全靠这一条。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void factionIdsAreStableAndDistinct(GameTestHelper helper) {
        UUID a1 = BotFillService.factionOf("raid-a", "team-1");
        UUID a1Again = BotFillService.factionOf("raid-a", "team-1");
        UUID a2 = BotFillService.factionOf("raid-a", "team-2");
        UUID b1 = BotFillService.factionOf("raid-b", "team-1");

        check(helper, a1.equals(a1Again), "同局同队两次取值必须相等（人机靠相等判盟友）");
        check(helper, !a1.equals(a2), "同局不同队必须不同（否则两队人机互相不打）");
        check(helper, !a1.equals(b1), "不同局同队必须不同（否则两局人机互相不打）");
        check(helper, !a1.equals(UUID.fromString("00000000-0000-0000-0000-000000000000")),
                "阵营标记不能是全零 UUID");

        check(helper, BotFillService.factionOf(null, null).equals(
                        BotFillService.factionOf(null, null)),
                "null 入参也必须稳定（回落 _）");
        check(helper, !BotFillService.factionOf(null, null).equals(
                        BotFillService.factionOf(null, "team-1")),
                "null 队与具体队必须不同");

        helper.succeed();
    }

    /** 没有活动人机时查询接口必须安全返回。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void botCountIsSafeWhenIdle(GameTestHelper helper) {
        BotFillService.clearForTests();

        check(helper, BotFillService.botCount("nope") == 0, "没有活动人机时 botCount 必须为 0");
        check(helper, BotFillService.botCount(null) == 0, "null 局 id 也必须返回 0");
        check(helper, BotFillService.activeBots("nope").isEmpty(),
                "没有活动人机时 activeBots 必须为空表");
        check(helper, BotFillService.activeBots(null).isEmpty(),
                "null 局 id 的 activeBots 也必须为空表");

        BotFillService.clearForTests();
        helper.succeed();
    }

    // ------------------------------------------------------------------

    /** 与 {@code DfsLinkTests} 同款断言：失败即抛，框架会记成用例红。 */
    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
