package com.deltanexus.system.test;

import com.deltanexus.system.compat.infiniverse.InfiniverseBridge;
import com.deltanexus.system.match.core.FixedMatchWorldProvider;
import com.deltanexus.system.match.core.MatchDefinition;
import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.core.MatchWorldProvider;
import com.deltanexus.system.match.world.DynamicMatchWorldProvider;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.resources.ResourceLocation;

import java.util.Locale;

/**
 * Infiniverse 软依赖反射桥 + 动态维度 provider 的降级语义测试（0.6.0Beta W12）。
 *
 * <p><b>环境前提</b>：GameTest 运行环境<b>没有安装</b> Infiniverse（可选依赖，开发环境不含），
 * 因此本组用例全部验证「未安装时降级」：</p>
 * <ul>
 *   <li>{@link InfiniverseBridge#isModLoaded()} / {@link InfiniverseBridge#available()} 均为 false；</li>
 *   <li>{@code allocateDimension} / {@code releaseDimension} / {@code isLoaded} /
 *       {@code teleport} 全部返回 false，<b>绝不抛异常</b>；</li>
 *   <li>{@link MatchWorldProvider#select(boolean)} 回落 {@link FixedMatchWorldProvider}；</li>
 *   <li>{@link DynamicMatchWorldProvider} 的方法在无 API 时安全返回 false/空集合；</li>
 *   <li>{@code global.json → world} 新配置块的默认值与 JSON 往返。</li>
 * </ul>
 *
 * <p>全部用例为纯逻辑（不 new Item/Block、不落方块、不建维度），可在任意环境重复运行。</p>
 */
public final class InfiniverseCompatTests {

    /** GameTest 需要实例化测试类，因此构造器必须公有（不能是 private）。 */
    public InfiniverseCompatTests() {
    }

    /** 注册到 GameTest 注册表（需由 {@code DeltaNexus} 构造器接线）。 */
    public static void register() {
        GameTestRegistry.register(InfiniverseCompatTests.class);
    }

    // ------------------------------------------------------------------
    // 用例
    // ------------------------------------------------------------------

    /** 未安装 Infiniverse 时探测结果必须是「不存在」，且缓存稳定。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void notInstalledFallback(GameTestHelper helper) {
        InfiniverseBridge.clearCacheForTests();
        check(helper, !InfiniverseBridge.isModLoaded(),
                "测试环境未安装 infiniverse，isModLoaded() 应为 false");
        check(helper, !InfiniverseBridge.available(),
                "API 不可用时 available() 应为 false");
        check(helper, !InfiniverseBridge.available(),
                "available() 结果应被缓存且稳定为 false");
        check(helper, InfiniverseBridge.describe().startsWith("infiniverse=absent"),
                "describe() 应报告 absent，实际：" + InfiniverseBridge.describe());
        check(helper, !InfiniverseBridge.isModLoaded(),
                "isModLoaded() 重复调用应稳定为 false");
        helper.succeed();
    }

    /** 维度分配/释放/加载查询/传送在无 API 时一律 false，且不抛异常。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void allocateDegradesGracefully(GameTestHelper helper) {
        InfiniverseBridge.clearCacheForTests();
        ResourceLocation id = ResourceLocation.tryParse("deltanexus:match_compat_probe");
        check(helper, id != null, "测试用维度 id 应能解析");
        check(helper, !InfiniverseBridge.allocateDimension(id),
                "无 Infiniverse 时 allocateDimension 应返回 false");
        check(helper, !InfiniverseBridge.allocateDimension(null),
                "null 维度 id 的 allocateDimension 应返回 false 而不是抛异常");
        check(helper, !InfiniverseBridge.releaseDimension(id),
                "无 Infiniverse 时 releaseDimension 应返回 false");
        check(helper, !InfiniverseBridge.releaseDimension(null),
                "null 维度 id 的 releaseDimension 应返回 false");
        check(helper, !InfiniverseBridge.isLoaded(id),
                "无 Infiniverse 时 isLoaded 应返回 false");
        check(helper, !InfiniverseBridge.isPendingUnregistration(id),
                "无 Infiniverse 时 isPendingUnregistration 应返回 false");
        check(helper, !InfiniverseBridge.teleport(null, id),
                "null 玩家的 teleport 应返回 false");
        check(helper, !InfiniverseBridge.teleport(null, id, 0.5D, 64.0D, 0.5D, 0.0F, 0.0F),
                "null 玩家的坐标 teleport 应返回 false");
        check(helper, InfiniverseBridge.keyOf(id).location().equals(id),
                "keyOf 应为维度 id 生成同 id 的 ResourceKey");
        helper.succeed();
    }

    /** 动态维度不可用时，默认 provider 必须回落固定世界（一致、稳定）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void providerSelectionFallsBackToFixed(GameTestHelper helper) {
        InfiniverseBridge.clearCacheForTests();
        boolean dynamic = InfiniverseBridge.available();
        MatchWorldProvider preferred = MatchWorldProvider.select(true);
        if (dynamic) {
            // 装了 Infiniverse 的环境：优先动态维度。
            check(helper, DynamicMatchWorldProvider.ID.equals(preferred.id()),
                    "Infiniverse 可用时 select(true) 应选择动态维度，实际：" + preferred.id());
        } else {
            check(helper, preferred == FixedMatchWorldProvider.instance(),
                    "无 Infiniverse 时 select(true) 必须回落 FixedMatchWorldProvider");
            check(helper, FixedMatchWorldProvider.ID.equals(preferred.id()),
                    "回落实现的 id 应为 fixed，实际：" + preferred.id());
            check(helper, !(preferred instanceof DynamicMatchWorldProvider),
                    "回落时不应拿到 DynamicMatchWorldProvider");
        }
        check(helper, preferred == MatchWorldProvider.select(true),
                "select(true) 结果应稳定（单例）");
        check(helper, FixedMatchWorldProvider.instance() == MatchWorldProvider.select(false),
                "select(false) 必须返回固定世界");
        MatchWorldProvider byConfig = MatchWorldProvider.select();
        check(helper, byConfig != null, "select() 永不返回 null");
        check(helper, byConfig == MatchWorldProvider.select(),
                "select() 结果应稳定（单例）");
        helper.succeed();
    }

    /** 动态 provider 在无 API 时：prepare/teleport/reset 返回 false、release 空操作、分配表为空。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void dynamicProviderDegradesGracefully(GameTestHelper helper) {
        InfiniverseBridge.clearCacheForTests();
        DynamicMatchWorldProvider provider = DynamicMatchWorldProvider.instance();
        check(helper, DynamicMatchWorldProvider.ID.equals(provider.id()),
                "provider id 应为 dynamic，实际：" + provider.id());
        check(helper, provider == DynamicMatchWorldProvider.instance(),
                "instance() 应为单例");
        check(helper, provider.available() == InfiniverseBridge.available(),
                "provider.available() 应直接反映桥的能力判定");
        check(helper, !provider.prepare(null), "prepare(null) 应返回 false");
        check(helper, !provider.teleport(null, null), "teleport(null, null) 应返回 false");
        check(helper, !provider.reset(null), "reset(null) 应返回 false");

        MatchDefinition definition = MatchDefinition.builder("w12_probe")
                .dimension("minecraft:overworld")
                .spawn(0.5D, 64.0D, 0.5D, 0.0F, 0.0F)
                .build();
        check(helper, !provider.prepare(definition),
                "无 Infiniverse 时 prepare(def) 应返回 false（不崩溃）");
        check(helper, provider.allocatedDimensions().isEmpty(),
                "prepare 失败后不应登记任何维度");
        check(helper, !provider.teleport(null, definition),
                "null 玩家的 teleport(player, def) 应返回 false");
        check(helper, !provider.reset(definition),
                "无 Infiniverse 时 reset(def) 应返回 false");
        provider.release(definition); // 空操作且不抛异常
        check(helper, provider.allocatedDimensions().isEmpty(),
                "release 后分配表应仍为空");
        helper.succeed();
    }

    /** 维度 id 推导：前缀 + 规整后的战局 id，非法输入返回 null。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void dimensionIdDerivation(GameTestHelper helper) {
        check(helper, DynamicMatchWorldProvider.dimensionId((String) null) == null,
                "null 战局 id 应推导为 null");
        check(helper, DynamicMatchWorldProvider.dimensionId("   ") == null,
                "空白战局 id 应推导为 null");
        check(helper, DynamicMatchWorldProvider.dimensionId((MatchDefinition) null) == null,
                "null 定义应推导为 null");

        ResourceLocation id = DynamicMatchWorldProvider.dimensionId("Raid Demo#1");
        check(helper, id != null, "合法战局 id 应推导出维度 id");
        check(helper, id != null && id.getPath().equals(id.getPath().toLowerCase(Locale.ROOT)),
                "维度 path 必须全小写：" + (id == null ? "null" : id.getPath()));
        check(helper, id != null && id.getPath().contains("raid"),
                "维度 path 应包含规整后的战局 id：" + (id == null ? "null" : id.getPath()));
        check(helper, id != null && !id.getPath().contains("#") && !id.getPath().contains(" "),
                "维度 path 不应保留非法字符：" + (id == null ? "null" : id.getPath()));
        check(helper, id != null && id.equals(DynamicMatchWorldProvider.dimensionId("Raid Demo#1")),
                "同一战局 id 推导结果应稳定");
        check(helper, id != null && DynamicMatchWorldProvider.dimensionId(
                        MatchDefinition.builder("Raid Demo#1").build()).equals(id),
                "定义重载的推导结果应与字符串重载一致");
        helper.succeed();
    }

    /** {@code global.json → world} 配置块：默认值 + JSON 往返 + 覆盖。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldConfigDefaults(GameTestHelper helper) {
        MatchGlobalConfig.World defaults = MatchGlobalConfig.defaults().world();
        check(helper, defaults.dynamicDimensions(),
                "world.dynamic_dimensions 默认应为 true");
        check(helper, DynamicMatchWorldProvider.DEFAULT_PREFIX.equals(defaults.dynamicDimensionPrefix()),
                "world.dynamic_dimension_prefix 默认应为 " + DynamicMatchWorldProvider.DEFAULT_PREFIX
                        + "，实际：" + defaults.dynamicDimensionPrefix());
        check(helper, defaults.releaseOnMatchEnd(),
                "world.release_on_match_end 默认应为 true");

        JsonObject json = MatchGlobalConfig.defaults().toJson();
        check(helper, json.has("world") && json.getAsJsonObject("world").has("dynamic_dimensions"),
                "toJson 应包含 world.dynamic_dimensions");
        check(helper, json.getAsJsonObject("world").has("dynamic_dimension_prefix"),
                "toJson 应包含 world.dynamic_dimension_prefix");
        check(helper, json.getAsJsonObject("world").has("release_on_match_end"),
                "toJson 应包含 world.release_on_match_end");

        JsonObject custom = new JsonObject();
        JsonObject world = new JsonObject();
        world.addProperty("dynamic_dimensions", false);
        world.addProperty("dynamic_dimension_prefix", "probe:arena_");
        world.addProperty("release_on_match_end", false);
        custom.add("world", world);
        MatchGlobalConfig parsed = MatchGlobalConfig.fromJson(custom, null);
        check(helper, !parsed.world().dynamicDimensions(),
                "world.dynamic_dimensions 覆盖失败");
        check(helper, "probe:arena_".equals(parsed.world().dynamicDimensionPrefix()),
                "world.dynamic_dimension_prefix 覆盖失败：" + parsed.world().dynamicDimensionPrefix());
        check(helper, !parsed.world().releaseOnMatchEnd(),
                "world.release_on_match_end 覆盖失败");
        // 缺失 world 块时必须回落默认值（老配置文件兼容）。
        MatchGlobalConfig legacy = MatchGlobalConfig.fromJson(new JsonObject(), null);
        check(helper, legacy.world().dynamicDimensions() && legacy.world().releaseOnMatchEnd(),
                "缺少 world 块时应回落默认值（老配置兼容）");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
