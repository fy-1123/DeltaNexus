package com.deltanexus.system.test;

import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchSummary;
import com.deltanexus.system.match.core.MatchTeam;
import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.match.raid.MatchHookRunner;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.match.raid.SpawnAllocator;
import com.deltanexus.system.match.raid.TeamAllocator;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 摸金战局（W2-B）回归测试。
 *
 * <p>只在 GameTestServer（{@code gradlew runGameTestServer}）执行，全部针对<b>纯逻辑</b>：
 * 权重出生点、队伍分配、钩子占位符渲染、战局阶段时间线、准备时长下限、无敌期、中途加入窗口、
 * 死亡重入上限、超时结算、forceStop 终态、钩子指令内容、进出队伍同步与 reset 复用。</p>
 *
 * <p>结构模板：{@code template = "empty", templateNamespace = "deltanexus"}，与
 * {@code MatchCoreTests} 共用同一个空结构。</p>
 *
 * <p>断言策略：人数/时长/窗口等期望值一律从 {@link RaidDefinition} 的 getter 推导，
 * 不硬编码"W2-A 应该解析出什么"，这样 W2-A 只要行为自洽测试就稳定；仅第一个用例
 * {@code raid_definition_contract} 对 JSON 字段名做契约校验，字段名错误时能直接定位到 W2-A。</p>
 */
public class RaidMatchTests {

    /** 由 {@code DeltaNexus} 构造器调用（接线由 Lead 负责）。 */
    public static void register() {
        GameTestRegistry.register(RaidMatchTests.class);
        // W12：战局刷兵回归测试（DeltaNexus 主类不可改，故由这里转发注册）
        RaidSpawnerTests.register();
    }

    /** 固定玩家 UUID。 */
    private static final UUID P1 = new UUID(0L, 1L);
    private static final UUID P2 = new UUID(0L, 2L);
    private static final UUID P3 = new UUID(0L, 3L);
    private static final UUID P4 = new UUID(0L, 4L);
    /** 测试基准时间（非 0，避免与"尚未开始"的 0 哨兵语义混淆）。 */
    private static final long T0 = 1_000L;
    /** W1 默认结算时长（{@code MatchInstance.DEFAULT_SETTLE_MS}）。 */
    private static final long SETTLE_MS = 5_000L;

    // ------------------------------------------------------------------
    // 1) RaidDefinition 契约（跨任务校验 W2-A 的 JSON 字段名/默认值）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_definition_contract(GameTestHelper helper) {
        JsonObject json = baseJson("factory");
        json.add("spawns", spawns(
                spawn(100.0D, 64.0D, -20.0D, 90.0F, 0.0F, 3),
                spawn(140.0D, 64.0D, 90.0D, 0.0F, 0.0F, 0)));
        json.add("hooks", hooksObj(
                array("say join %player%"),
                array("weather clear"),
                array("say extract %player% %value%", "say where %x% %y% %z%"),
                array("say death %player%"),
                array("say end %match%")));
        RaidDefinition def = parse(json);

        if (!"factory".equals(def.id())) {
            helper.fail("id 解析错误：" + def.id());
            return;
        }
        if (def.type() != MatchType.RAID) {
            helper.fail("type 应为 RAID，实际 " + def.type());
            return;
        }
        if (!"minecraft:overworld".equals(def.dimension())) {
            helper.fail("dimension 解析错误：" + def.dimension());
            return;
        }
        if (def.durationSeconds() != 60L) {
            helper.fail("duration 应为 60（duration_seconds/durationSeconds），实际 " + def.durationSeconds());
            return;
        }
        if (def.invulnerableSeconds() != 10) {
            helper.fail("invulnerable_seconds 应为 10，实际 " + def.invulnerableSeconds());
            return;
        }
        if (def.spawns() == null || def.spawns().size() != 2) {
            helper.fail("spawns 应解析出 2 个点，实际 " + (def.spawns() == null ? "null" : def.spawns().size()));
            return;
        }
        RaidDefinition.SpawnPoint first = def.spawns().get(0);
        if (first.weight() != 3 || Math.abs(first.x() - 100.0D) > 1.0E-6D) {
            helper.fail("spawns[0] 解析错误：weight=" + first.weight() + ", x=" + first.x());
            return;
        }
        if (def.spawns().get(1).weight() != 0) {
            helper.fail("spawns[1].weight 应为 0（原样保留配置），实际 " + def.spawns().get(1).weight());
            return;
        }
        if (def.extractPoints() == null || !def.extractPoints().contains("east_gate")) {
            helper.fail("extract_points 解析错误：" + def.extractPoints());
            return;
        }
        if (def.midJoin() == null || !def.midJoin().enabled() || def.midJoin().deadlineSecond() != 30) {
            helper.fail("mid_join 解析错误：" + def.midJoin());
            return;
        }
        if (def.deathRejoin() == null || !def.deathRejoin().enabled() || def.deathRejoin().maxTimes() != 2) {
            helper.fail("death_rejoin 解析错误：" + def.deathRejoin());
            return;
        }
        if (def.team() == null
                || def.team().maxTeams() != 2 || def.team().maxSize() != 4
                || def.team().queueMinWaitSeconds() != 5) {
            helper.fail("team 解析错误：" + def.team());
            return;
        }
        if (def.multiOpen() == null || def.multiOpen().enabled() || def.multiOpen().maxConcurrent() != 1) {
            helper.fail("multi_open 解析错误：" + def.multiOpen());
            return;
        }
        if (def.inventory() == null || !def.inventory().snapshotOnJoin()
                || def.inventory().keepOnDeath() || !def.inventory().lootToWarehouse()) {
            helper.fail("inventory 解析错误：" + def.inventory());
            return;
        }
        if (def.hooks() == null
                || def.hooks().onJoin().size() != 1 || def.hooks().onStart().size() != 1
                || def.hooks().onExtract().size() != 2 || def.hooks().onDeath().size() != 1
                || def.hooks().onEnd().size() != 1) {
            helper.fail("hooks 解析错误（数量不符）：" + def.hooks());
            return;
        }
        // 准入价值：W2-A 的 RaidDefinition.minValue()/maxValue() 为 public，可直接断言，
        // 再经实例 summary 间接校验一次（确认实例覆写把定义值透出）。
        if (def.minValue() != 0L) {
            helper.fail("access_value.min 应为 0，实际 " + def.minValue());
            return;
        }
        if (def.maxValue() != 200_000L) {
            helper.fail("access_value.max 应为 200000，实际 " + def.maxValue());
            return;
        }
        RaidMatchInstance match = new RaidMatchInstance(def, T0);
        MatchSummary summary = match.currentSummary(T0);
        if (summary.minValue() != 0L) {
            helper.fail("access_value.min 应进 summary.minValue，实际 " + summary.minValue());
            return;
        }
        if (summary.maxValue() < 200_000L) {
            helper.fail("access_value.max 应进 summary.maxValue（>= 200000），实际 " + summary.maxValue());
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 2) 权重出生点
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_spawn_allocator_weighted(GameTestHelper helper) {
        if (SpawnAllocator.pick(null, 0, 1L) != null) {
            helper.fail("出生点列表为 null 时应返回 null");
            return;
        }
        if (SpawnAllocator.pick(List.of(), 0, 1L) != null) {
            helper.fail("出生点列表为空时应返回 null");
            return;
        }

        List<RaidDefinition.SpawnPoint> points = List.of(
                new RaidDefinition.SpawnPoint(1.0D, 64.0D, 1.0D, 0.0F, 0.0F, 3),
                new RaidDefinition.SpawnPoint(2.0D, 64.0D, 2.0D, 0.0F, 0.0F, 1),
                new RaidDefinition.SpawnPoint(3.0D, 64.0D, 3.0D, 0.0F, 0.0F, 0)); // weight<=0 视为 1

        RaidDefinition.SpawnPoint first = SpawnAllocator.pick(points, 0, 42L);
        RaidDefinition.SpawnPoint again = SpawnAllocator.pick(points, 0, 42L);
        if (first == null || first != again) {
            helper.fail("同 seed+playerIndex 应确定性返回同一个出生点");
            return;
        }
        if (!points.contains(first)) {
            helper.fail("返回值必须是列表中的元素");
            return;
        }

        int[] counts = new int[3];
        for (int i = 0; i < 300; i++) {
            RaidDefinition.SpawnPoint picked = SpawnAllocator.pick(points, i, 7L);
            if (picked == null) {
                helper.fail("第 " + i + " 个玩家没有分配到出生点");
                return;
            }
            counts[points.indexOf(picked)]++;
        }
        if (counts[0] <= counts[1]) {
            helper.fail("权重 3 的点应明显多于权重 1 的点，实际 " + counts[0] + " vs " + counts[1]);
            return;
        }
        if (counts[1] <= 0 || counts[2] <= 0) {
            helper.fail("非零权重点都应被抽到（weight=0 视为 1），实际 " + counts[1] + "/" + counts[2]);
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 3) 队伍分配规则
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_team_allocator_rules(GameTestHelper helper) {
        Map<String, MatchTeam> teams = new LinkedHashMap<>();
        if (!"team-1".equals(TeamAllocator.assign(teams, 2, 2))) {
            helper.fail("空队伍表应创建 team-1，实际 " + TeamAllocator.assign(teams, 2, 2));
            return;
        }
        if (!"team-1".equals(TeamAllocator.assign(null, 2, 2))) {
            helper.fail("teams 为 null 应视为空表并创建 team-1");
            return;
        }
        if (TeamAllocator.assign(teams, 2, 0) != null) {
            helper.fail("maxTeams=0 时应返回 null");
            return;
        }

        MatchTeam team1 = new MatchTeam("team-1", "team-1");
        team1.add(P1);
        teams.put(team1.id(), team1);
        MatchTeam team2 = new MatchTeam("team-2", "team-2");
        teams.put(team2.id(), team2);
        if (!"team-2".equals(TeamAllocator.assign(teams, 2, 2))) {
            helper.fail("应优先选人数最少的 team-2(0 人)，实际 " + TeamAllocator.assign(teams, 2, 2));
            return;
        }

        // 并列最少 → 取 id 字典序最小。
        Map<String, MatchTeam> tie = new LinkedHashMap<>();
        MatchTeam teamB = new MatchTeam("team-b", "team-b");
        teamB.add(P1);
        MatchTeam teamA = new MatchTeam("team-a", "team-a");
        teamA.add(P2);
        tie.put(teamB.id(), teamB);
        tie.put(teamA.id(), teamA);
        if (!"team-a".equals(TeamAllocator.assign(tie, 4, 4))) {
            helper.fail("人数并列应取字典序最小 id（team-a），实际 " + TeamAllocator.assign(tie, 4, 4));
            return;
        }

        // 全满且还有队伍额度 → 新建 team-3。
        Map<String, MatchTeam> full = new LinkedHashMap<>();
        MatchTeam full1 = new MatchTeam("team-1", "team-1");
        full1.add(P1);
        full1.add(P2);
        MatchTeam full2 = new MatchTeam("team-2", "team-2");
        full2.add(P3);
        full2.add(P4);
        full.put(full1.id(), full1);
        full.put(full2.id(), full2);
        if (!"team-3".equals(TeamAllocator.assign(full, 2, 3))) {
            helper.fail("全满且有额度应新建 team-3，实际 " + TeamAllocator.assign(full, 2, 3));
            return;
        }
        // 全满且已达队伍上限 → null。
        if (TeamAllocator.assign(full, 2, 2) != null) {
            helper.fail("全满且达 maxTeams 应返回 null");
            return;
        }

        // 单队上限 1：依次填满 team-1/team-2/team-3，之后拒绝。
        Map<String, MatchTeam> singles = new LinkedHashMap<>();
        if (!"team-1".equals(TeamAllocator.assign(singles, 1, 3))) {
            helper.fail("单人队首名应分到 team-1");
            return;
        }
        MatchTeam single1 = new MatchTeam("team-1", "team-1");
        single1.add(P1);
        singles.put(single1.id(), single1);
        if (!"team-2".equals(TeamAllocator.assign(singles, 1, 3))) {
            helper.fail("单人队第二名应分到 team-2");
            return;
        }
        MatchTeam single2 = new MatchTeam("team-2", "team-2");
        single2.add(P2);
        singles.put(single2.id(), single2);
        if (!"team-3".equals(TeamAllocator.assign(singles, 1, 3))) {
            helper.fail("单人队第三名应分到 team-3");
            return;
        }
        MatchTeam single3 = new MatchTeam("team-3", "team-3");
        single3.add(P3);
        singles.put(single3.id(), single3);
        if (TeamAllocator.assign(singles, 1, 3) != null) {
            helper.fail("单人队满 3 队后应返回 null");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 4) 钩子占位符渲染
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_hook_placeholder_render(GameTestHelper helper) {
        String rendered = MatchHookRunner.render(
                "say %player% joins %match%/%team% at %dimension% pos %x% %y% %z% value %value%",
                "Steve", "factory", "team-1", "minecraft:overworld", 100.5D, 64.0D, -3.25D, 1234L);
        String expected = "say Steve joins factory/team-1 at minecraft:overworld pos 100.5 64 -3.25 value 1234";
        if (!expected.equals(rendered)) {
            helper.fail("占位符渲染不符：期望 [" + expected + "]，实际 [" + rendered + "]");
            return;
        }
        if (!"SteveSteve".equals(MatchHookRunner.render("%player%%player%", "Steve", "m", "t", "d", 0, 0, 0, 0))) {
            helper.fail("重复占位符应全部替换");
            return;
        }
        if (!"%unknown% factory".equals(MatchHookRunner.render("%unknown% %match%", "Steve", "factory", "t", "d", 0, 0, 0, 0))) {
            helper.fail("未知占位符应原样保留");
            return;
        }
        if (!"abSc".equals(MatchHookRunner.render("a%team%b%player%c", "S", "f", null, null, 0, 0, 0, 0))) {
            helper.fail("null 占位符值应渲染为空串");
            return;
        }
        if (!"".equals(MatchHookRunner.render(null, "S", "f", "t", "d", 0, 0, 0, 0))) {
            helper.fail("null 模板应渲染为空串");
            return;
        }

        List<String> all = MatchHookRunner.renderAll(
                Arrays.asList("one %match%", null, "two %player%"),
                "Steve", "factory", "team-1", "minecraft:overworld", 0, 0, 0, 0);
        if (all.size() != 2 || !"one factory".equals(all.get(0)) || !"two Steve".equals(all.get(1))) {
            helper.fail("renderAll 应保持顺序并跳过 null 模板，实际 " + all);
            return;
        }
        if (!MatchHookRunner.renderAll(null, "S", "m", "t", "d", 0, 0, 0, 0).isEmpty()) {
            helper.fail("renderAll(null) 应返回空列表");
            return;
        }
        if (!MatchHookRunner.renderAll(List.of(), "S", "m", "t", "d", 0, 0, 0, 0).isEmpty()) {
            helper.fail("renderAll(空列表) 应返回空列表");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 5) 阶段时间线 + 自动分队 + ENDED 清队
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_phase_timeline_and_teams(GameTestHelper helper) {
        RaidDefinition def = parse(baseJson("timeline"));
        RaidMatchInstance match = new RaidMatchInstance(def, T0);
        if (match.type() != MatchType.RAID || !"timeline".equals(match.id())) {
            helper.fail("实例 type/id 错误：" + match.type() + "/" + match.id());
            return;
        }
        int need = requiredPlayers(def);
        if (need > def.maxPlayers()) {
            helper.fail("定义人数不合理：min=" + def.minPlayers() + ", max=" + def.maxPlayers());
            return;
        }
        for (int i = 1; i <= need; i++) {
            if (!match.join(uuid(i), T0)) {
                helper.fail("第 " + i + " 名玩家加入失败（maxPlayers=" + def.maxPlayers() + "）");
                return;
            }
        }
        for (int i = 1; i <= need; i++) {
            if (!match.setReady(uuid(i), true)) {
                helper.fail("第 " + i + " 名玩家准备失败");
                return;
            }
        }
        match.tick(T0);
        if (match.phase() != MatchPhase.PREPARING) {
            helper.fail("人数达标且全部准备后应进入 PREPARING，实际 " + match.phase());
            return;
        }
        for (int i = 1; i <= need; i++) {
            String teamId = match.teamIdOf(uuid(i));
            if (teamId == null || !match.teams().containsKey(teamId)) {
                helper.fail("第 " + i + " 名玩家进入 PREPARING 时应已分队，实际 " + teamId);
                return;
            }
        }
        if (match.teamCount() != 1) {
            helper.fail("max_size>=人数时应只有 1 支队伍（team 配置 max_size/queue_min_wait 解析疑似异常），实际 " + match.teamCount());
            return;
        }

        long prepare = prepareMs(def);
        match.tick(T0 + prepare - 1L);
        if (match.phase() != MatchPhase.PREPARING) {
            helper.fail("准备时长未到（" + prepare + "ms）不应进入 RUNNING，实际 " + match.phase());
            return;
        }
        long runAt = T0 + prepare;
        match.tick(runAt);
        if (match.phase() != MatchPhase.RUNNING) {
            helper.fail("准备时长到点应进入 RUNNING，实际 " + match.phase());
            return;
        }
        if (match.runningElapsedMs(runAt) != 0L || match.phaseChangedAtMs() != runAt) {
            helper.fail("进入 RUNNING 应记录 startedAtMs=" + runAt + "，实际 phaseChangedAt=" + match.phaseChangedAtMs());
            return;
        }

        long durationMs = def.durationSeconds() * 1_000L;
        match.tick(runAt + durationMs - 1L);
        if (match.phase() != MatchPhase.RUNNING) {
            helper.fail("时长未到不应结算，实际 " + match.phase());
            return;
        }
        long settleAt = runAt + durationMs;
        match.tick(settleAt);
        if (match.phase() != MatchPhase.SETTLING) {
            helper.fail("时长到点应进入 SETTLING，实际 " + match.phase());
            return;
        }
        if (match.teams().isEmpty()) {
            helper.fail("SETTLING 阶段应保留队伍供结算展示");
            return;
        }
        match.tick(settleAt + SETTLE_MS);
        if (match.phase() != MatchPhase.ENDED) {
            helper.fail("结算时长到点应进入 ENDED，实际 " + match.phase());
            return;
        }
        if (!match.teams().isEmpty()) {
            helper.fail("ENDED 应清空队伍，实际剩余 " + match.teams().size());
            return;
        }
        if (match.teamIdOf(uuid(1)) != null) {
            helper.fail("ENDED 后玩家 teamId 应复位为 null");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 6) 准备时长下限（queue_min_wait_seconds 最短 3 秒）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_prepare_min_wait_floor(GameTestHelper helper) {
        JsonObject json = baseJson("fast");
        json.add("team", teamObj(1, 2, 1, 4, 1)); // 配置 1 秒 < 3 秒下限
        RaidDefinition def = parse(json);
        if (def.team().queueMinWaitSeconds() != 1) {
            helper.fail("queue_min_wait_seconds 应为 1，实际 " + def.team().queueMinWaitSeconds());
            return;
        }
        if (prepareMs(def) != RaidMatchInstance.MIN_PREPARE_MS) {
            helper.fail("准备时长应被抬到下限 " + RaidMatchInstance.MIN_PREPARE_MS + "ms，实际 " + prepareMs(def));
            return;
        }
        RaidMatchInstance match = new RaidMatchInstance(def, T0);
        int need = requiredPlayers(def);
        for (int i = 1; i <= need; i++) {
            if (!match.join(uuid(i), T0) || !match.setReady(uuid(i), true)) {
                helper.fail("第 " + i + " 名玩家加入/准备失败");
                return;
            }
        }
        match.tick(T0);
        if (match.phase() != MatchPhase.PREPARING) {
            helper.fail("应进入 PREPARING，实际 " + match.phase());
            return;
        }
        match.tick(T0 + 2_999L);
        if (match.phase() != MatchPhase.PREPARING) {
            helper.fail("2999ms 时不应提前进入 RUNNING");
            return;
        }
        match.tick(T0 + 3_000L);
        if (match.phase() != MatchPhase.RUNNING) {
            helper.fail("3000ms 时应进入 RUNNING，实际 " + match.phase());
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 7) 开局无敌期
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_invulnerable_window(GameTestHelper helper) {
        RaidDefinition def = parse(baseJson("invuln"));
        if (def.invulnerableSeconds() != 10) {
            helper.fail("invulnerable_seconds 应为 10，实际 " + def.invulnerableSeconds());
            return;
        }
        RaidMatchInstance match = new RaidMatchInstance(def, T0);
        long runAt = advanceToRunning(match, def);
        if (runAt < 0L) {
            helper.fail("未能把战局推进到 RUNNING");
            return;
        }
        long until = runAt + def.invulnerableSeconds() * 1_000L;
        if (!match.invulnerable(runAt)) {
            helper.fail("刚进入 RUNNING 应处于无敌期");
            return;
        }
        if (match.invulnerableUntilMs() != until) {
            helper.fail("无敌结束时间应为 " + until + "，实际 " + match.invulnerableUntilMs());
            return;
        }
        if (!match.invulnerable(until - 1L)) {
            helper.fail("无敌期结束前 1ms 应仍无敌");
            return;
        }
        match.tick(until - 1L);
        if (!match.invulnerable(until - 1L)) {
            helper.fail("tick 到无敌期结束前 1ms 应仍无敌");
            return;
        }
        match.tick(until);
        if (match.invulnerable(until)) {
            helper.fail("无敌期到点后应结束");
            return;
        }

        // 未开局不无敌。
        RaidMatchInstance fresh = new RaidMatchInstance(parse(baseJson("invuln-fresh")), T0);
        if (fresh.invulnerable(T0)) {
            helper.fail("未开局不应处于无敌期");
            return;
        }

        // 配置 0 秒 → 进入 RUNNING 也无敌期关闭。
        JsonObject zeroJson = baseJson("no-invuln");
        zeroJson.addProperty("invulnerable_seconds", 0);
        zeroJson.addProperty("invulnerableSeconds", 0);
        RaidDefinition zeroDef = parse(zeroJson);
        if (zeroDef.invulnerableSeconds() != 0) {
            helper.fail("invulnerable_seconds 应为 0，实际 " + zeroDef.invulnerableSeconds());
            return;
        }
        RaidMatchInstance zeroMatch = new RaidMatchInstance(zeroDef, T0);
        long zeroRunAt = advanceToRunning(zeroMatch, zeroDef);
        if (zeroRunAt < 0L || zeroMatch.invulnerable(zeroRunAt)) {
            helper.fail("无敌期 0 秒时进入 RUNNING 不应无敌");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 8) 中途加入窗口 + midJoin + canJoin
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_mid_join_window(GameTestHelper helper) {
        RaidDefinition def = parse(baseJson("mid-join"));
        if (def.midJoin() == null || !def.midJoin().enabled() || def.midJoin().deadlineSecond() != 30) {
            helper.fail("mid_join 解析错误：" + def.midJoin());
            return;
        }
        RaidMatchInstance match = new RaidMatchInstance(def, T0);
        UUID early = freeUuid(match);
        if (early == null) {
            helper.fail("找不到空闲 UUID");
            return;
        }
        if (match.midJoinOpen(T0)) {
            helper.fail("未开局时中途加入窗口应关闭");
            return;
        }
        if (match.midJoin(early, T0)) {
            helper.fail("未开局时不应允许中途加入");
            return;
        }

        long runAt = advanceToRunning(match, def);
        if (runAt < 0L) {
            helper.fail("未能把战局推进到 RUNNING");
            return;
        }
        if (!match.midJoinOpen(runAt)) {
            helper.fail("开局瞬间中途加入窗口应开放");
            return;
        }
        if (!match.midJoinOpen(runAt + 30_000L)) {
            helper.fail("deadline 到点（<=）应仍开放中途加入");
            return;
        }
        if (match.midJoinOpen(runAt + 30_001L)) {
            helper.fail("超过 deadline 1ms 应关闭中途加入");
            return;
        }

        UUID mid = freeUuid(match);
        if (mid == null) {
            helper.fail("找不到中途加入用的空闲 UUID");
            return;
        }
        int before = match.playerCount();
        if (!match.midJoin(mid, runAt + 1L)) {
            helper.fail("窗口内中途加入应成功（maxPlayers=" + def.maxPlayers() + "）");
            return;
        }
        if (match.playerCount() != before + 1) {
            helper.fail("中途加入后人数应 +1，实际 " + match.playerCount());
            return;
        }
        if (match.midJoin(mid, runAt + 2L)) {
            helper.fail("同一玩家重复中途加入应失败");
            return;
        }
        UUID late = freeUuid(match);
        if (late == null) {
            helper.fail("找不到 canJoin 用的空闲 UUID");
            return;
        }
        if (!match.canJoin(late, runAt + 1L)) {
            helper.fail("窗口内 canJoin 应为 true");
            return;
        }
        if (match.canJoin(late, runAt + 30_001L)) {
            helper.fail("窗口关闭后 canJoin 应为 false");
            return;
        }
        match.tick(runAt + 2L);
        if (match.teamIdOf(mid) == null) {
            helper.fail("中途加入的玩家应被自动分队");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 9) 死亡重入上限
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_death_rejoin_limit(GameTestHelper helper) {
        RaidDefinition def = parse(baseJson("death"));
        if (def.deathRejoin() == null || !def.deathRejoin().enabled() || def.deathRejoin().maxTimes() != 2) {
            helper.fail("death_rejoin 解析错误：" + def.deathRejoin());
            return;
        }
        RaidMatchInstance match = new RaidMatchInstance(def, T0);
        if (!match.join(P1, T0)) {
            helper.fail("玩家加入失败");
            return;
        }
        if (!match.canRejoin(P1)) {
            helper.fail("初始应还有重入额度");
            return;
        }
        if (!match.recordDeath(P1, T0 + 10L)) {
            helper.fail("第 1 次死亡应允许重入");
            return;
        }
        if (match.deathCount(P1) != 1 || match.rejoinCount(P1) != 1) {
            helper.fail("第 1 次死亡后计数错误：death=" + match.deathCount(P1) + ", rejoin=" + match.rejoinCount(P1));
            return;
        }
        if (!match.recordDeath(P1, T0 + 20L)) {
            helper.fail("第 2 次死亡应允许重入");
            return;
        }
        if (match.rejoinCount(P1) != 2) {
            helper.fail("第 2 次重入后 rejoinCount 应为 2，实际 " + match.rejoinCount(P1));
            return;
        }
        if (match.canRejoin(P1)) {
            helper.fail("额度用尽后 canRejoin 应为 false");
            return;
        }
        if (match.recordDeath(P1, T0 + 30L)) {
            helper.fail("超出 max_times 应拒绝重入");
            return;
        }
        if (match.deathCount(P1) != 3) {
            helper.fail("被拒绝的重入仍应累计死亡次数，实际 " + match.deathCount(P1));
            return;
        }
        if (match.rejoinCount(P1) != 2) {
            helper.fail("被拒绝的重入不应消耗额度，实际 " + match.rejoinCount(P1));
            return;
        }
        if (match.lastDeathAtMs(P1) != T0 + 30L) {
            helper.fail("lastDeathAtMs 应为 " + (T0 + 30L) + "，实际 " + match.lastDeathAtMs(P1));
            return;
        }
        if (match.recordDeath(P4, T0 + 40L) || match.deathCount(P4) != 0) {
            helper.fail("不在局玩家不应记录死亡");
            return;
        }

        // death_rejoin 关闭：死亡照记，但不允许重入。
        JsonObject offJson = baseJson("death-off");
        offJson.add("death_rejoin", deathRejoinObj(false, 2));
        RaidDefinition offDef = parse(offJson);
        if (offDef.deathRejoin().enabled()) {
            helper.fail("death_rejoin.enabled=false 应解析为关闭");
            return;
        }
        RaidMatchInstance offMatch = new RaidMatchInstance(offDef, T0);
        offMatch.join(P1, T0);
        if (offMatch.recordDeath(P1, T0)) {
            helper.fail("关闭重入时 recordDeath 应返回 false");
            return;
        }
        if (offMatch.deathCount(P1) != 1 || offMatch.rejoinCount(P1) != 0) {
            helper.fail("关闭重入时仍应记死亡、不计重入");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 10) 超时结算 + forceStop 终态
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_timeout_and_force_stop(GameTestHelper helper) {
        RaidDefinition def = parse(baseJson("timeout"));
        if (def.durationSeconds() != 60L) {
            helper.fail("duration_seconds 应为 60，实际 " + def.durationSeconds());
            return;
        }
        RaidMatchInstance match = new RaidMatchInstance(def, T0);
        long runAt = advanceToRunning(match, def);
        if (runAt < 0L) {
            helper.fail("未能把战局推进到 RUNNING");
            return;
        }
        long durationMs = def.durationSeconds() * 1_000L;
        match.tick(runAt + durationMs - 1L);
        if (match.phase() != MatchPhase.RUNNING) {
            helper.fail("时长未到不应结算，实际 " + match.phase());
            return;
        }
        match.tick(runAt + durationMs);
        if (match.phase() != MatchPhase.SETTLING) {
            helper.fail("超时应进入 SETTLING，实际 " + match.phase());
            return;
        }
        match.tick(runAt + durationMs + SETTLE_MS);
        if (match.phase() != MatchPhase.ENDED) {
            helper.fail("结算完应进入 ENDED，实际 " + match.phase());
            return;
        }
        if (!match.teams().isEmpty()) {
            helper.fail("ENDED 应清空队伍");
            return;
        }

        // RUNNING 中 forceStop → 直接 ENDED，之后 tick 不再推进。
        RaidDefinition forceDef = parse(baseJson("force"));
        RaidMatchInstance forced = new RaidMatchInstance(forceDef, T0);
        long forcedRunAt = advanceToRunning(forced, forceDef);
        if (forcedRunAt < 0L) {
            helper.fail("未能把 forceStop 用例推进到 RUNNING");
            return;
        }
        forced.forceStop(forcedRunAt + 100L);
        if (forced.phase() != MatchPhase.ENDED) {
            helper.fail("forceStop 应立即进入 ENDED，实际 " + forced.phase());
            return;
        }
        if (!forced.teams().isEmpty()) {
            helper.fail("forceStop 应清空队伍");
            return;
        }
        if (forced.invulnerable(forcedRunAt + 101L)) {
            helper.fail("forceStop 后不应仍处于无敌期");
            return;
        }
        if (forced.playerCount() <= 0) {
            helper.fail("forceStop 应保留玩家视图供结算");
            return;
        }
        forced.tick(forcedRunAt + 9_999_999L);
        if (forced.phase() != MatchPhase.ENDED) {
            helper.fail("forceStop 之后 tick 不应再推进阶段，实际 " + forced.phase());
            return;
        }

        // QUEUED 中 forceStop 同样直接终态。
        RaidMatchInstance queued = new RaidMatchInstance(parse(baseJson("force-queued")), T0);
        if (!queued.join(P1, T0)) {
            helper.fail("forceStop 前置加入失败");
            return;
        }
        queued.forceStop(T0 + 10L);
        if (queued.phase() != MatchPhase.ENDED) {
            helper.fail("QUEUED 中 forceStop 应进入 ENDED，实际 " + queued.phase());
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 11) 钩子指令内容（渲染，不执行）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_hook_commands_content(GameTestHelper helper) {
        JsonObject json = baseJson("hooks-case");
        json.add("spawns", spawns(spawn(10.5D, 64.0D, -3.25D, 0.0F, 0.0F, 1)));
        json.add("hooks", hooksObj(
                array("say JOIN %player% %team% %match%"),
                array("weather clear"),
                array("give %player% diamond %value%", "say WHERE %x% %y% %z%"),
                array("say DEATH %player%"),
                array("say END %match%")));
        RaidDefinition def = parse(json);
        RaidMatchInstance match = new RaidMatchInstance(def, T0);
        if (!match.join(P1, T0)) {
            helper.fail("玩家加入失败");
            return;
        }
        match.assignTeams();

        List<String> start = match.hookCommandsOnStart();
        if (start.size() != 1 || !"weather clear".equals(start.get(0))) {
            helper.fail("on_start 渲染错误：" + start);
            return;
        }

        List<String> join = match.hookCommandsOnJoin(P1);
        if (join.size() != 1) {
            helper.fail("on_join 条数错误：" + join);
            return;
        }
        String joinLine = join.get(0);
        if (!joinLine.contains(P1.toString()) || !joinLine.contains("team-1") || !joinLine.contains("hooks-case")) {
            helper.fail("on_join 占位符渲染不完整：" + joinLine);
            return;
        }
        List<String> joinNamed = match.hookCommandsOnJoin(P1, "Steve", 1500L);
        if (joinNamed.size() != 1 || !joinNamed.get(0).contains("Steve")) {
            helper.fail("on_join 带真名渲染错误：" + joinNamed);
            return;
        }

        List<String> extract = match.hookCommandsOnExtract(P1, "Steve", 777L);
        if (extract.size() != 2) {
            helper.fail("on_extract 条数错误：" + extract);
            return;
        }
        if (!extract.get(0).contains("diamond") || !extract.get(0).contains("777")
                || !extract.get(0).contains("Steve")) {
            helper.fail("on_extract 的 %player%/%value% 渲染错误：" + extract.get(0));
            return;
        }
        if (!extract.get(1).contains("10.5") || !extract.get(1).contains("64") || !extract.get(1).contains("-3.25")) {
            helper.fail("on_extract 的出生点坐标渲染错误：" + extract.get(1));
            return;
        }

        List<String> death = match.hookCommandsOnDeath(P1, "Steve");
        if (death.size() != 1 || !"say DEATH Steve".equals(death.get(0))) {
            helper.fail("on_death 渲染错误：" + death);
            return;
        }
        List<String> end = match.hookCommandsOnEnd();
        if (end.size() != 1 || !"say END hooks-case".equals(end.get(0))) {
            helper.fail("on_end 渲染错误：" + end);
            return;
        }
        if (!match.hookCommands("no_such_hook").isEmpty() || !match.hookCommands(null).isEmpty()) {
            helper.fail("未知钩子应返回空列表");
            return;
        }
        if (match.hookCommands("on_join").size() != 1) {
            helper.fail("无玩家上下文的 hookCommands(\"on_join\") 也应渲染出模板");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 12) join/leave 同步 + 出生点稳定
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_join_leave_and_spawns(GameTestHelper helper) {
        JsonObject json = baseJson("roster");
        json.add("spawns", spawns(
                spawn(1.5D, 64.0D, 1.5D, 0.0F, 0.0F, 1),
                spawn(9.5D, 64.0D, 9.5D, 0.0F, 0.0F, 1)));
        RaidDefinition def = parse(json);
        RaidMatchInstance match = new RaidMatchInstance(def, T0);
        if (!match.join(P1, T0)) {
            helper.fail("P1 加入失败");
            return;
        }
        match.assignTeams();
        String team1 = match.teamIdOf(P1);
        if (team1 == null || !match.teams().containsKey(team1)) {
            helper.fail("首名玩家应被分队，实际 " + team1);
            return;
        }
        if (!match.join(P2, T0)) {
            helper.fail("P2 加入失败（maxPlayers=" + def.maxPlayers() + "）");
            return;
        }
        match.assignTeams();
        String team2 = match.teamIdOf(P2);
        if (team2 == null) {
            helper.fail("第二名玩家应被分队");
            return;
        }
        String expectedTeam = def.team().maxSize() >= 2 ? team1 : "team-2";
        if (!expectedTeam.equals(team2)) {
            helper.fail("队伍分配不符合规则：期望 " + expectedTeam + "，实际 " + team2);
            return;
        }
        if (!match.teams().get(expectedTeam).contains(P2)) {
            helper.fail("MatchTeam 成员里应包含 P2");
            return;
        }

        RaidDefinition.SpawnPoint spawn = match.spawnFor(P1);
        if (spawn == null) {
            helper.fail("P1 应分配到出生点");
            return;
        }
        if (match.spawnFor(P1) != spawn) {
            helper.fail("同一玩家出生点应稳定");
            return;
        }
        if (match.spawnAssignments().size() != 1) {
            helper.fail("出生点分配快照应有 1 条，实际 " + match.spawnAssignments().size());
            return;
        }

        if (!match.leave(P2)) {
            helper.fail("P2 离开失败");
            return;
        }
        match.tick(T0);
        MatchTeam leftTeam = match.teams().get(expectedTeam);
        if (leftTeam != null && leftTeam.contains(P2)) {
            helper.fail("离局玩家应从 MatchTeam 移除");
            return;
        }

        if (!match.leave(P1)) {
            helper.fail("P1 离开失败");
            return;
        }
        if (match.phase() != MatchPhase.IDLE || match.playerCount() != 0) {
            helper.fail("最后一人离开应回 IDLE，实际 " + match.phase() + "/" + match.playerCount());
            return;
        }
        if (!match.teams().isEmpty()) {
            helper.fail("回 IDLE 应清空队伍");
            return;
        }

        // 复用：IDLE 下可再次加入并分队。
        if (!match.join(P3, T0)) {
            helper.fail("IDLE 状态应可再次加入");
            return;
        }
        match.assignTeams();
        if (match.teamIdOf(P3) == null) {
            helper.fail("复用加入后应重新分队");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 13) reset 清态 + 复用
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_reset_clears_state(GameTestHelper helper) {
        RaidDefinition def = parse(baseJson("reuse"));
        RaidMatchInstance match = new RaidMatchInstance(def, T0);
        long runAt = advanceToRunning(match, def);
        if (runAt < 0L) {
            helper.fail("未能把战局推进到 RUNNING");
            return;
        }
        UUID victim = uuid(1);
        if (!match.recordDeath(victim, runAt + 100L)) {
            helper.fail("首次死亡应允许重入");
            return;
        }
        if (match.rejoinCount(victim) != 1 || match.deathCount(victim) != 1) {
            helper.fail("死亡/重入计数错误：" + match.deathCount(victim) + "/" + match.rejoinCount(victim));
            return;
        }
        if (match.spawnFor(victim) == null || match.teams().isEmpty() || !match.invulnerable(runAt)) {
            helper.fail("reset 前状态不完整（出生点/队伍/无敌期）");
            return;
        }

        long resetAt = T0 + 100_000L;
        match.reset(resetAt);
        if (match.phase() != MatchPhase.IDLE || match.playerCount() != 0) {
            helper.fail("reset 后应回 IDLE 且清空玩家，实际 " + match.phase() + "/" + match.playerCount());
            return;
        }
        if (!match.teams().isEmpty() || !match.spawnAssignments().isEmpty()) {
            helper.fail("reset 后应清空队伍与出生点缓存");
            return;
        }
        if (match.deathCount(victim) != 0 || match.rejoinCount(victim) != 0) {
            helper.fail("reset 后死亡/重入计数应清零");
            return;
        }
        if (match.invulnerable(resetAt) || match.midJoinOpen(resetAt)) {
            helper.fail("reset 后无敌期/中途加入窗口应关闭");
            return;
        }

        // reset 后可复用。
        if (!match.join(P4, resetAt + 100L)) {
            helper.fail("reset 后应可再次加入");
            return;
        }
        match.assignTeams();
        if (match.teamIdOf(P4) == null) {
            helper.fail("reset 复用后应重新分队");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // D4（W15）：队伍专属撤离点 team_extract_points
    // ------------------------------------------------------------------

    /**
     * {@code team_extract_points} 契约：解析、全局 ∪ 队伍去重保序、缺省写盘、往返、
     * 以及运行时 {@code team-<n>} 能直接命中配置。
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_definition_team_extract_points(GameTestHelper helper) {
        JsonObject json = baseJson("team-exits");
        json.add("extract_points", array("global_gate"));
        JsonObject teams = new JsonObject();
        teams.add("team-1", array("vip_gate", "global_gate"));
        teams.add("team-2", array("south_gate"));
        json.add("team_extract_points", teams);
        RaidDefinition def = parse(json);

        if (def.teamExtractPoints().size() != 2) {
            helper.fail("team_extract_points 应解析出 2 支队伍，实际 " + def.teamExtractPoints());
            return;
        }
        if (!def.teamExtractPoints().containsKey("team-1") || !def.teamExtractPoints().containsKey("team-2")) {
            helper.fail("队伍 id 应归一化为小写键，实际 " + def.teamExtractPoints().keySet());
            return;
        }
        List<String> teamOne = def.allowedExtractPoints("team-1");
        if (!teamOne.equals(List.of("global_gate", "vip_gate"))) {
            helper.fail("team-1 可用点应为「先全局后专属、去重保序」，实际 " + teamOne);
            return;
        }
        List<String> teamTwo = def.allowedExtractPoints("team-2");
        if (!teamTwo.equals(List.of("global_gate", "south_gate"))) {
            helper.fail("team-2 可用点解析错误，实际 " + teamTwo);
            return;
        }
        if (!def.allowedExtractPoints("team-9").equals(List.of("global_gate"))) {
            helper.fail("未配置队伍应只有全局点，实际 " + def.allowedExtractPoints("team-9"));
            return;
        }
        if (!def.allowedExtractPoints(null).equals(List.of("global_gate"))
                || !def.allowedExtractPoints("  ").equals(List.of("global_gate"))) {
            helper.fail("未分队（null/空白 teamId）应只有全局点");
            return;
        }

        // 缺省写盘：defaultJson 必须带空对象；读回后队伍点表为空且行为等同旧的全局语义
        JsonObject defaults = RaidDefinition.defaultJson("default-exits", true);
        var written = defaults.get("team_extract_points");
        if (written == null || !written.isJsonObject() || written.getAsJsonObject().size() != 0) {
            helper.fail("defaultJson 应写出空的 team_extract_points 对象，实际 " + written);
            return;
        }
        RaidDefinition factory = parse(defaults);
        if (!factory.teamExtractPoints().isEmpty()) {
            helper.fail("默认定义读回后队伍点表应为空，实际 " + factory.teamExtractPoints());
            return;
        }
        if (!factory.allowedExtractPoints("team-1").equals(factory.extractPoints())) {
            helper.fail("队伍点表为空时 allowedExtractPoints 必须等于全局 extractPoints");
            return;
        }

        // 往返：toJson -> fromJson 不丢队伍点表
        RaidDefinition roundTrip = parse(def.toJson());
        if (!roundTrip.teamExtractPoints().equals(def.teamExtractPoints())) {
            helper.fail("往返后队伍点表变化：" + roundTrip.teamExtractPoints());
            return;
        }
        if (!roundTrip.allowedExtractPoints("team-1").equals(teamOne)) {
            helper.fail("往返后 team-1 可用点变化：" + roundTrip.allowedExtractPoints("team-1"));
            return;
        }

        // 运行时队伍 id（TeamAllocator 生成的 team-<n>）能直接命中配置键
        RaidMatchInstance match = new RaidMatchInstance(def, T0);
        long runAt = advanceToRunning(match, def);
        if (runAt < 0L) {
            helper.fail("未能把战局推进到 RUNNING");
            return;
        }
        match.assignTeams();
        String runtimeTeam = match.teamIdOf(uuid(1));
        if (runtimeTeam == null) {
            helper.fail("开局后玩家应已分队");
            return;
        }
        List<String> runtimeAllowed = def.allowedExtractPoints(runtimeTeam);
        List<String> configured = def.teamExtractPoints().get(runtimeTeam);
        if (!runtimeAllowed.contains("global_gate")) {
            helper.fail("任何队伍的可用点都必须包含全局点，实际 " + runtimeTeam + " -> " + runtimeAllowed);
            return;
        }
        if (configured != null && !runtimeAllowed.containsAll(configured)) {
            helper.fail("运行时队伍 " + runtimeTeam + " 的可用点应包含其配置的专属点，实际 " + runtimeAllowed);
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /** 基础 JSON：同时写 snake_case 与 camelCase 字段，兼容 W2-A 是否委托基类解析。 */
    private static JsonObject baseJson(String id) {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("type", "raid");
        json.addProperty("display_name", "match.raid." + id + ".name");
        json.addProperty("displayNameKey", "match.raid." + id + ".name");
        json.addProperty("enabled", true);
        json.addProperty("dimension", "minecraft:overworld");
        json.addProperty("duration_seconds", 60);
        json.addProperty("durationSeconds", 60);
        json.addProperty("invulnerable_seconds", 10);
        json.addProperty("invulnerableSeconds", 10);
        json.add("spawns", spawns(spawn(0.5D, 64.0D, 0.5D, 0.0F, 0.0F, 1)));
        json.add("extract_points", array("east_gate"));
        json.add("mid_join", midJoinObj(true, 30));
        json.add("death_rejoin", deathRejoinObj(true, 2));
        json.add("access_value", accessObj(0L, 200_000L));
        json.add("team", teamObj(1, 2, 1, 4, 5));
        json.add("multi_open", multiOpenObj(false, 1));
        json.add("inventory", inventoryObj(true, false, true));
        json.add("hooks", hooksObj(
                array("say join %player%"),
                array("weather clear"),
                array("say extract %player% %value%"),
                array("say death %player%"),
                array("say end %match%")));
        return json;
    }

    /** 解析定义；W2-A 解析失败（返回 null / 抛异常）时直接让用例失败并带上定位信息。 */
    private static RaidDefinition parse(JsonObject json) {
        RaidDefinition def;
        try {
            def = RaidDefinition.fromJson(json);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("RaidDefinition.fromJson 抛异常（W2-A 应吞掉并返回 null）：" + json, exception);
        }
        if (def == null) {
            throw new IllegalStateException("RaidDefinition.fromJson 返回 null（W2-A 解析失败）：" + json);
        }
        return def;
    }

    /** 触发开局所需人数：至少 2 人，且不超过 maxPlayers。 */
    private static int requiredPlayers(RaidDefinition def) {
        return Math.max(2, Math.min(def.maxPlayers(), def.minPlayers()));
    }

    /** 准备时长（与 RaidMatchInstance 覆写保持一致：queue_min_wait_seconds，下限 3 秒）。 */
    private static long prepareMs(RaidDefinition def) {
        return Math.max(RaidMatchInstance.MIN_PREPARE_MS, def.team().queueMinWaitSeconds() * 1_000L);
    }

    /** 把战局从 IDLE 推进到 RUNNING。@return RUNNING 起始时间；失败返回 -1。 */
    private static long advanceToRunning(RaidMatchInstance match, RaidDefinition def) {
        int need = requiredPlayers(def);
        if (need > def.maxPlayers()) {
            return -1L;
        }
        for (int i = 1; i <= need; i++) {
            if (!match.join(uuid(i), T0)) {
                return -1L;
            }
        }
        for (int i = 1; i <= need; i++) {
            if (!match.setReady(uuid(i), true)) {
                return -1L;
            }
        }
        match.tick(T0);
        if (match.phase() != MatchPhase.PREPARING) {
            return -1L;
        }
        long runAt = T0 + prepareMs(def);
        match.tick(runAt);
        return match.phase() == MatchPhase.RUNNING ? runAt : -1L;
    }

    /** @return 第一个还没在本局的固定 UUID；找不到返回 null。 */
    private static UUID freeUuid(RaidMatchInstance match) {
        for (int i = 1; i <= 64; i++) {
            UUID candidate = uuid(i);
            if (match.player(candidate) == null) {
                return candidate;
            }
        }
        return null;
    }

    private static UUID uuid(int index) {
        return new UUID(0L, index);
    }

    private static JsonArray array(String... values) {
        JsonArray array = new JsonArray();
        for (String value : values) {
            array.add(value);
        }
        return array;
    }

    private static JsonObject spawn(double x, double y, double z, float yaw, float pitch, int weight) {
        JsonObject json = new JsonObject();
        json.addProperty("x", x);
        json.addProperty("y", y);
        json.addProperty("z", z);
        json.addProperty("yaw", yaw);
        json.addProperty("pitch", pitch);
        json.addProperty("weight", weight);
        return json;
    }

    private static JsonArray spawns(JsonObject... points) {
        JsonArray array = new JsonArray();
        for (JsonObject point : points) {
            array.add(point);
        }
        return array;
    }

    private static JsonObject teamObj(int minTeams, int maxTeams, int minSize, int maxSize, int queueMinWaitSeconds) {
        JsonObject json = new JsonObject();
        json.addProperty("min_teams", minTeams);
        json.addProperty("max_teams", maxTeams);
        json.addProperty("min_size", minSize);
        json.addProperty("max_size", maxSize);
        json.addProperty("queue_min_wait_seconds", queueMinWaitSeconds);
        return json;
    }

    private static JsonObject midJoinObj(boolean enabled, int deadlineSecond) {
        JsonObject json = new JsonObject();
        json.addProperty("enabled", enabled);
        json.addProperty("deadline_second", deadlineSecond);
        return json;
    }

    private static JsonObject deathRejoinObj(boolean enabled, int maxTimes) {
        JsonObject json = new JsonObject();
        json.addProperty("enabled", enabled);
        json.addProperty("max_times", maxTimes);
        return json;
    }

    private static JsonObject accessObj(long min, long max) {
        JsonObject json = new JsonObject();
        json.addProperty("min", min);
        json.addProperty("max", max);
        return json;
    }

    private static JsonObject multiOpenObj(boolean enabled, int maxConcurrent) {
        JsonObject json = new JsonObject();
        json.addProperty("enabled", enabled);
        json.addProperty("max_concurrent", maxConcurrent);
        return json;
    }

    private static JsonObject inventoryObj(boolean snapshotOnJoin, boolean keepOnDeath, boolean lootToWarehouse) {
        JsonObject json = new JsonObject();
        json.addProperty("snapshot_on_join", snapshotOnJoin);
        json.addProperty("keep_on_death", keepOnDeath);
        json.addProperty("loot_to_warehouse", lootToWarehouse);
        return json;
    }

    private static JsonObject hooksObj(JsonArray onJoin, JsonArray onStart, JsonArray onExtract,
                                       JsonArray onDeath, JsonArray onEnd) {
        JsonObject json = new JsonObject();
        json.add("on_join", onJoin);
        json.add("on_start", onStart);
        json.add("on_extract", onExtract);
        json.add("on_death", onDeath);
        json.add("on_end", onEnd);
        return json;
    }
}
