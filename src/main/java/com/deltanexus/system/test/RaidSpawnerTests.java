package com.deltanexus.system.test;

import com.deltanexus.system.match.bomb.BombDefinition;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidSpawnerDriver;
import com.deltanexus.system.match.raid.RaidSpawnerSession;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/**
 * 战局刷兵（0.6.0Beta W12）回归测试。
 *
 * <p>目标：证明「刷兵是战局子系统」而非独立系统——开关、延时、循环、停止全部由
 * {@link RaidDefinition.SpawnerSettings} + {@link RaidSpawnerSession} 的纯逻辑决定，
 * 因此这些用例<b>不依赖任何真实刷怪/世界生成</b>（不调用 SpawnerService.execute）。</p>
 *
 * <p>结构模板与 {@code RaidMatchTests} 相同（{@code empty}/{@code deltanexus}）。
 * 注册由 {@code RaidMatchTests.register()} 代为转发（{@code DeltaNexus} 构造器不允许改动）。</p>
 */
public class RaidSpawnerTests {

    /** 由 {@code RaidMatchTests.register()} 调用（{@code DeltaNexus} 主类不改动）。 */
    public static void register() {
        net.minecraft.gametest.framework.GameTestRegistry.register(RaidSpawnerTests.class);
    }

    // ------------------------------------------------------------------
    // 1) 定义层：旧 JSON 兼容 / 默认值 / 解析 / 钳制 / 维度回退
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void spawner_defaults_disabled(GameTestHelper helper) {
        // 旧战局 JSON（没有任何 spawner_* 字段）必须解析为「不刷兵」
        JsonObject json = raidJson("raid_old");
        RaidDefinition definition = RaidDefinition.fromJson(json, "raid_old");
        helper.assertTrue(definition != null, "旧 JSON 应能解析");
        RaidDefinition.SpawnerSettings spawner = definition.spawner();
        helper.assertTrue(!spawner.enabled(), "缺省 spawner_enabled 必须为 false");
        helper.assertTrue(spawner.world().isEmpty(), "缺省 spawner_world 应为空（跟随战局维度）");
        helper.assertTrue(spawner.startSeconds() == 0, "缺省 spawner_start_seconds 应为 0");
        helper.assertTrue(spawner.intervalSeconds() == 0, "缺省 spawner_interval_seconds 应为 0（只刷一次）");
        helper.assertTrue(spawner.groups().isEmpty(), "缺省 spawner_groups 应为空列表");
        helper.assertTrue(spawner.maxAlive() == 0, "缺省 spawner_max_alive 应为 0（不限）");
        helper.assertTrue(!spawner.active(), "未启用 → 不活跃");
        helper.assertTrue(!definition.spawnerActive(), "未启用 → 战局不刷兵");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void spawner_json_fields_parse(GameTestHelper helper) {
        JsonObject json = raidJson("raid_spawn");
        json.addProperty("spawner_enabled", true);
        json.addProperty("spawner_world", "minecraft:the_nether");
        json.addProperty("spawner_start_seconds", 30);
        json.addProperty("spawner_interval_seconds", 120);
        json.add("spawner_groups", array("north_camp", "south_camp"));
        json.addProperty("spawner_max_alive", 8);

        RaidDefinition definition = RaidDefinition.fromJson(json, "raid_spawn");
        helper.assertTrue(definition != null, "带刷兵字段的 JSON 应能解析");
        RaidDefinition.SpawnerSettings spawner = definition.spawner();
        helper.assertTrue(spawner.enabled(), "spawner_enabled 应解析为 true");
        helper.assertTrue("minecraft:the_nether".equals(spawner.world()), "spawner_world 应解析");
        helper.assertTrue(spawner.startSeconds() == 30, "spawner_start_seconds 应解析为 30");
        helper.assertTrue(spawner.intervalSeconds() == 120, "spawner_interval_seconds 应解析为 120");
        helper.assertTrue(spawner.groups().size() == 2
                && "north_camp".equals(spawner.groups().get(0))
                && "south_camp".equals(spawner.groups().get(1)), "spawner_groups 应保持顺序");
        helper.assertTrue(spawner.maxAlive() == 8, "spawner_max_alive 应解析为 8");
        helper.assertTrue(definition.spawnerActive(), "启用且有点位组 → 活跃");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void spawner_values_clamped(GameTestHelper helper) {
        JsonObject json = raidJson("raid_clamp");
        json.addProperty("spawner_enabled", true);
        json.addProperty("spawner_start_seconds", -15);
        json.addProperty("spawner_interval_seconds", Integer.MAX_VALUE);
        json.addProperty("spawner_max_alive", -3);
        json.add("spawner_groups", array("g1"));
        RaidDefinition definition = RaidDefinition.fromJson(json, "raid_clamp");
        helper.assertTrue(definition != null, "应能解析");
        RaidDefinition.SpawnerSettings spawner = definition.spawner();
        helper.assertTrue(spawner.startSeconds() == 0, "负 start_seconds 钳到 0");
        helper.assertTrue(spawner.intervalSeconds() == RaidDefinition.SPAWNER_MAX_SECONDS,
                "过大的 interval_seconds 钳到 SPAWNER_MAX_SECONDS（7 天）");
        helper.assertTrue(spawner.maxAlive() == 0, "负 max_alive 钳到 0（不限）");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void spawner_enabled_without_groups_is_inactive(GameTestHelper helper) {
        JsonObject json = raidJson("raid_nogroup");
        json.addProperty("spawner_enabled", true);
        RaidDefinition definition = RaidDefinition.fromJson(json, "raid_nogroup");
        helper.assertTrue(definition != null, "应能解析");
        helper.assertTrue(!definition.spawnerActive(),
                "启用了但没配 spawner_groups → 视为不刷（避免刷到全部点位）");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void spawner_world_falls_back_to_match_dimension(GameTestHelper helper) {
        RaidDefinition.SpawnerSettings blank = new RaidDefinition.SpawnerSettings(
                true, "", 0, 0, java.util.List.of("g1"), 0);
        helper.assertTrue("minecraft:overworld".equals(blank.dimensionOr("minecraft:overworld")),
                "spawner_world 为空 → 跟随战局维度");
        helper.assertTrue("".equals(blank.dimensionOr(null)), "战局维度也为空时应返回空串而非 NPE");

        RaidDefinition.SpawnerSettings explicit = new RaidDefinition.SpawnerSettings(
                true, "minecraft:the_end", 0, 0, java.util.List.of("g1"), 0);
        helper.assertTrue("minecraft:the_end".equals(explicit.dimensionOr("minecraft:overworld")),
                "spawner_world 显式配置时优先于战局维度");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void spawner_default_json_round_trip(GameTestHelper helper) {
        JsonObject json = RaidDefinition.defaultJson("raid_default", true);
        helper.assertTrue(json.has("spawner_enabled") && json.has("spawner_world")
                        && json.has("spawner_start_seconds") && json.has("spawner_interval_seconds")
                        && json.has("spawner_groups") && json.has("spawner_max_alive"),
                "默认 JSON 应写出全部 spawner_* 字段（旧文件回填时可见）");
        helper.assertTrue(!json.get("spawner_enabled").getAsBoolean(), "默认 spawner_enabled=false");
        helper.assertTrue(json.getAsJsonArray("spawner_groups").isEmpty(), "默认 spawner_groups=[]");

        RaidDefinition definition = RaidDefinition.fromJson(json, "raid_default");
        helper.assertTrue(definition != null, "默认 JSON 应能解析");
        helper.assertTrue(!definition.spawnerActive(), "默认 JSON 解析后不刷兵");
        JsonObject again = definition.toJson();
        helper.assertTrue(again.get("spawner_enabled").getAsBoolean() == false, "toJson 应回写 spawner_enabled");
        helper.assertTrue(again.getAsJsonArray("spawner_groups").isEmpty(), "toJson 应回写空组列表");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void spawner_round_trip_keeps_values(GameTestHelper helper) {
        JsonObject json = raidJson("raid_rt");
        json.addProperty("spawner_enabled", true);
        json.addProperty("spawner_world", "minecraft:overworld");
        json.addProperty("spawner_start_seconds", 7);
        json.addProperty("spawner_interval_seconds", 11);
        json.add("spawner_groups", array("a", "b"));
        json.addProperty("spawner_max_alive", 5);
        RaidDefinition definition = RaidDefinition.fromJson(json, "raid_rt");
        helper.assertTrue(definition != null, "应能解析");
        JsonObject out = definition.toJson();
        RaidDefinition again = RaidDefinition.fromJson(out, "raid_rt");
        helper.assertTrue(again != null, "toJson 结果应能再解析");
        helper.assertTrue(again.spawner().enabled()
                && again.spawner().startSeconds() == 7
                && again.spawner().intervalSeconds() == 11
                && again.spawner().maxAlive() == 5
                && again.spawner().groups().equals(java.util.List.of("a", "b")),
                "spawner 配置 round-trip 应无损");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 2) 排期层：未启用不刷 / 延时 / 循环 / 只刷一次 / stop 停止 / 卡顿上限
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void session_disabled_never_fires(GameTestHelper helper) {
        RaidSpawnerSession session = new RaidSpawnerSession(RaidDefinition.NO_SPAWNER);
        helper.assertTrue(!session.active(), "未启用会话不应活跃");
        helper.assertTrue(session.stopped(), "未启用会话直接处于终态");
        helper.assertTrue(session.advance(0L, true) == 0, "未启用时 elapsed=0 不触发");
        helper.assertTrue(session.advance(10_000L, true) == 0, "未启用时很久之后也不触发");
        helper.assertTrue(session.roundsFired() == 0, "未启用时轮数恒为 0");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void session_waits_start_seconds(GameTestHelper helper) {
        RaidSpawnerSession session = enabledSession(10, 0);
        helper.assertTrue(session.advance(0L, true) == 0, "start_seconds=10，第 0 秒不刷");
        helper.assertTrue(session.nextDueSeconds() == 10L, "下次触发应在第 10 秒");
        helper.assertTrue(session.advance(9L, true) == 0, "第 9 秒仍不刷");
        helper.assertTrue(session.advance(10L, true) == 1, "第 10 秒触发一次");
        helper.assertTrue(session.roundsFired() == 1, "只触发一次（interval=0）");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void session_fires_at_zero_start(GameTestHelper helper) {
        RaidSpawnerSession session = enabledSession(0, 0);
        helper.assertTrue(session.advance(0L, true) == 1, "start_seconds=0 时开局即刷一次");
        helper.assertTrue(session.advance(1L, true) == 0, "只刷一次");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void session_interval_loops(GameTestHelper helper) {
        RaidSpawnerSession session = enabledSession(0, 10);
        helper.assertTrue(session.advance(0L, true) == 1, "第 0 秒首刷");
        helper.assertTrue(session.advance(9L, true) == 0, "第 9 秒未到间隔");
        helper.assertTrue(session.advance(10L, true) == 1, "第 10 秒循环触发");
        helper.assertTrue(session.advance(19L, true) == 0, "第 19 秒仍未到间隔");
        helper.assertTrue(session.advance(20L, true) == 1, "第 20 秒再次触发");
        helper.assertTrue(session.roundsFired() == 3, "共 3 轮");
        helper.assertTrue(session.nextDueSeconds() == 30L, "下次触发应在第 30 秒");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void session_interval_zero_single_shot(GameTestHelper helper) {
        RaidSpawnerSession session = enabledSession(5, 0);
        helper.assertTrue(session.advance(5L, true) == 1, "第 5 秒触发");
        helper.assertTrue(session.advance(5_000L, true) == 0, "interval=0 时永不重复");
        helper.assertTrue(session.nextDueSeconds() == Long.MAX_VALUE, "只刷一次的会话不再有下次");
        helper.assertTrue(session.active(), "会话仍在运行（战局未停），只是不再排期");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void session_stops_when_match_stops(GameTestHelper helper) {
        RaidSpawnerSession session = enabledSession(0, 5);
        helper.assertTrue(session.advance(0L, true) == 1, "RUNNING 时先刷一轮");
        helper.assertTrue(session.advance(5L, false) == 0, "战局停止 → 本 tick 不刷");
        helper.assertTrue(session.stopped(), "战局停止 → 会话终态");
        helper.assertTrue(!session.active(), "停止后不再活跃");
        helper.assertTrue(session.advance(100L, true) == 0, "即使再次传入 running=true 也不再刷（终态）");
        helper.assertTrue(session.roundsFired() == 1, "停止后轮数不再增加");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void session_explicit_stop(GameTestHelper helper) {
        RaidSpawnerSession session = enabledSession(0, 5);
        session.stop();
        helper.assertTrue(session.advance(0L, true) == 0, "显式 stop 后不刷");
        helper.assertTrue(session.nextDueSeconds() == Long.MAX_VALUE, "显式 stop 后无下次触发");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void session_catch_up_is_capped(GameTestHelper helper) {
        RaidSpawnerSession session = enabledSession(0, 10);
        int rounds = session.advance(100L, true);
        helper.assertTrue(rounds == RaidSpawnerSession.MAX_ROUNDS_PER_ADVANCE,
                "卡顿（跳过 100 秒）单次最多 4 轮，实际=" + rounds);
        helper.assertTrue(session.roundsFired() == RaidSpawnerSession.MAX_ROUNDS_PER_ADVANCE, "只补 4 轮");
        helper.assertTrue(session.roundsSkipped() > 0, "超出上限的轮次记为跳过，不补刷");
        helper.assertTrue(session.nextDueSeconds() > 100L, "下次触发点被推进到未来");
        helper.assertTrue(RaidSpawnerDriver.MAX_ROUNDS_PER_TICK == RaidSpawnerSession.MAX_ROUNDS_PER_ADVANCE,
                "驱动上限应与会话上限一致");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void session_settings_null_is_safe(GameTestHelper helper) {
        RaidSpawnerSession session = new RaidSpawnerSession(null);
        helper.assertTrue(session.settings() != null, "null 配置回退为 NO_SPAWNER");
        helper.assertTrue(!session.active() && session.advance(5L, true) == 0, "null 配置永不刷");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 3) 边界：爆破不接刷兵（任务明确要求）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void bomb_definition_has_no_spawner_fields(GameTestHelper helper) {
        JsonObject json = BombDefinition.defaultJson("bomb_default", true);
        helper.assertTrue(!json.has("spawner_enabled") && !json.has("spawner_groups")
                        && !json.has("spawner_start_seconds") && !json.has("spawner_interval_seconds")
                        && !json.has("spawner_max_alive") && !json.has("spawner_world"),
                "爆破定义不应写出任何 spawner_* 字段（爆破不接刷兵）");
        BombDefinition definition = BombDefinition.fromJson(json, "bomb_default");
        helper.assertTrue(definition != null, "爆破默认 JSON 应能解析");
        JsonObject out = definition.toJson();
        helper.assertTrue(!out.has("spawner_enabled") && !out.has("spawner_groups"),
                "爆破 toJson 不应出现 spawner_* 字段");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void driver_registry_cleared(GameTestHelper helper) {
        RaidSpawnerDriver.clear();
        helper.assertTrue(RaidSpawnerDriver.activeSessions() == 0, "驱动会话表清空后应为 0");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    /** 构造一个已启用的会话（start/interval 秒）。 */
    private static RaidSpawnerSession enabledSession(int startSeconds, int intervalSeconds) {
        return new RaidSpawnerSession(new RaidDefinition.SpawnerSettings(
                true, "", startSeconds, intervalSeconds, java.util.List.of("test_group"), 0));
    }

    /** 最小摸金定义 JSON（不含任何 spawner_* 字段，模拟 W11 及更早的旧文件）。 */
    private static JsonObject raidJson(String id) {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("display_name", "match.raid." + id);
        json.addProperty("enabled", true);
        json.addProperty("dimension", "minecraft:overworld");
        json.addProperty("duration_seconds", 600);
        return json;
    }

    private static JsonArray array(String... values) {
        JsonArray array = new JsonArray();
        for (String value : values) {
            array.add(value);
        }
        return array;
    }
}
