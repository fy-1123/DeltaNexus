package com.deltanexus.system.test;

import com.deltanexus.system.match.bomb.BombDefinition;
import com.deltanexus.system.match.bomb.BombEconomy;
import com.deltanexus.system.match.bomb.BombEvent;
import com.deltanexus.system.match.bomb.BombMatchInstance;
import com.deltanexus.system.match.bomb.BombRoundPhase;
import com.deltanexus.system.match.bomb.BombRoundState;
import com.deltanexus.system.match.bomb.BombTeam;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchType;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.util.List;
import java.util.UUID;

/**
 * 爆破模式（W4-B）纯逻辑回归测试。
 *
 * <p>覆盖三层：
 * <ul>
 *   <li>{@link BombRoundState} / {@link BombEconomy} / {@link BombTeam} / {@link BombRoundPhase}
 *       等纯逻辑类——用固定时间戳精确断言阶段、计时、下包/拆包、经济。</li>
 *   <li>{@link BombMatchInstance} 与基类 {@code MatchInstance} 的集成——开局、队伍平衡、
 *       击杀/全灭、回合切换、比分达标结束。</li>
 *   <li>事件与钩子缓冲——{@code drainEvents()} / {@code drainHookCommands()}。</li>
 * </ul>
 *
 * <p>本测试类<b>不依赖真实玩家、真实的服务器 tick 或 GameTest 结构</b>：
 * 通过 {@code join}/{@code setReady}/{@code tick(nowMs)} 在内存里推进状态机，
 * 因此可以稳定在单次 GameTest tick 内跑完。</p>
 */
public class BombMatchTests {

    /** 测试用基准时间戳（毫秒）。 */
    private static final long T0 = 1_000L;
    /** 双精度比较容差。 */
    private static final double EPS = 1e-9;

    /** Forge GameTest 注册入口（在 DeltaNexus 初始化链里调用）。 */
    public static void register() {
        GameTestRegistry.register(BombMatchTests.class);
    }

    // ------------------------------------------------------------------ 构造工具

    /** @return 测试用默认爆破定义（W4-A 契约：factoryDefault 提供全部默认值）。 */
    private static BombDefinition def() {
        return BombDefinition.factoryDefault("test_bomb", true);
    }

    /** @return 基类 PREPARING 阶段时长（毫秒）。 */
    private static long basePrepMs(BombDefinition d) {
        return Math.max(3_000L, (long) d.queueMinWaitSeconds() * 1_000L);
    }

    /** @return 回合内准备期（准备 + 额外购买）毫秒数。 */
    private static long roundPrepMs(BombDefinition d) {
        return ((long) d.prepSeconds() + d.extraBuySeconds()) * 1_000L;
    }

    /** @return 战斗期毫秒数。 */
    private static long roundMs(BombDefinition d) {
        return (long) d.roundSeconds() * 1_000L;
    }

    /** @return C4 引爆倒计时毫秒数。 */
    private static long fuseMs(BombDefinition d) {
        return (long) d.c4FuseSeconds() * 1_000L;
    }

    /**
     * 建局并推进到基类 RUNNING（此时第一回合处于 PREP）。
     *
     * @param helper           GameTest 助手
     * @param d                战局定义
     * @param requestedPlayers 期望玩家数（会被 min/max 约束修正）
     * @return 已开局的实例；失败返回 null（已调用 helper.fail）
     */
    private static BombMatchInstance startMatch(GameTestHelper helper, BombDefinition d,
                                                int requestedPlayers) {
        int minimum = Math.max(2, d.minPlayers());
        if (d.maxPlayers() < minimum) {
            helper.fail("测试定义人数范围不合法：min=" + d.minPlayers() + " max=" + d.maxPlayers());
            return null;
        }
        int count = Math.max(minimum, Math.min(requestedPlayers, d.maxPlayers()));
        BombMatchInstance match = new BombMatchInstance(d, T0);
        for (int i = 0; i < count; i++) {
            UUID id = new UUID(0L, i + 1L);
            if (!match.join(id, T0)) {
                helper.fail("join 失败：第 " + i + " 名玩家");
                return null;
            }
            match.setReady(id, true);
        }
        match.tick(T0);
        match.tick(T0 + basePrepMs(d) + 1L);
        if (match.phase() != MatchPhase.RUNNING) {
            helper.fail("未能进入 RUNNING，实际阶段=" + match.phase());
            return null;
        }
        return match;
    }

    /** @return 双人开局实例。 */
    private static BombMatchInstance startMatch(GameTestHelper helper) {
        return startMatch(helper, def(), 2);
    }

    /**
     * 造多人生成点的定义：复制默认定义并补足双方出生点数量。
     *
     * <p>W4-A 契约里 {@code max_players} 由双方出生点总数决定（默认各 1 个 = 1v1），
     * 所以多队伍用例需要通过 {@link BombDefinition#defaultJson(String, boolean)} 补点。</p>
     *
     * @param attackerSpawns 攻方出生点数
     * @param defenderSpawns 守方出生点数
     * @return 解析后的定义（解析失败返回 null）
     */
    private static BombDefinition defWithPlayers(int attackerSpawns, int defenderSpawns) {
        JsonObject json = BombDefinition.defaultJson("test_bomb", true);
        JsonObject teams = json.getAsJsonObject("teams");
        if (teams == null) {
            return null;
        }
        fillSpawns(teams.getAsJsonObject("attacker"), attackerSpawns);
        fillSpawns(teams.getAsJsonObject("defender"), defenderSpawns);
        return BombDefinition.fromJson(json, "test_bomb");
    }

    /** 把某个队伍的出生点数组补到指定数量（复制第一个出生点）。 */
    private static void fillSpawns(JsonObject team, int count) {
        if (team == null || count <= 0) {
            return;
        }
        JsonArray spawns = team.getAsJsonArray("spawns");
        if (spawns == null || spawns.isEmpty()) {
            return;
        }
        JsonElement base = spawns.get(0);
        while (spawns.size() < count) {
            spawns.add(base.deepCopy());
        }
    }

    /**
     * 把当前回合并准备期推进到战斗期。
     *
     * @return 是否成功（失败已调用 helper.fail）
     */
    private static boolean toRound(GameTestHelper helper, BombMatchInstance match) {
        if (match.roundPhase() != BombRoundPhase.PREP) {
            helper.fail("回合未处于 PREP，实际=" + match.roundPhase());
            return false;
        }
        match.tick(match.lastKnownMs() + roundPrepMs(match.bomb()) + 1L);
        if (match.roundPhase() != BombRoundPhase.ROUND) {
            helper.fail("未能进入 ROUND，实际=" + match.roundPhase());
            return false;
        }
        return true;
    }

    /** @return 队伍中的第一个成员；空队返回 null。 */
    private static UUID firstMember(BombMatchInstance match, BombTeam team) {
        List<UUID> members = match.teamMembers(team);
        return members.isEmpty() ? null : members.get(0);
    }

    // ------------------------------------------------------------------ 1. 定义默认值

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_definition_defaults(GameTestHelper helper) {
        BombDefinition d = def();
        if (d == null) {
            helper.fail("factoryDefault 返回 null");
            return;
        }
        if (d.type() != MatchType.BOMB) {
            helper.fail("战局类型应为 BOMB，实际=" + d.type());
            return;
        }
        if (d.rounds() == null || d.rounds().maxRounds() <= 0 || d.rounds().winScore() <= 0) {
            helper.fail("回合配置不合法");
            return;
        }
        if (d.economy() == null || d.economy().startMoney() <= 0) {
            helper.fail("经济配置不合法");
            return;
        }
        if (d.prepSeconds() <= 0 || d.roundSeconds() <= 0
                || d.plantSeconds() <= 0 || d.c4FuseSeconds() <= 0) {
            helper.fail("时间配置不合法");
            return;
        }
        if (d.defuseSeconds() <= 0 || d.defusePliersSeconds() <= 0
                || d.defusePliersSeconds() > d.defuseSeconds()) {
            helper.fail("拆包时间配置不合法");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 2. 枚举协议序

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_round_phase_ordinals(GameTestHelper helper) {
        BombRoundPhase[] expected = {
                BombRoundPhase.WAITING, BombRoundPhase.PREP, BombRoundPhase.ROUND,
                BombRoundPhase.BOMB_PLANTED, BombRoundPhase.ROUND_END, BombRoundPhase.MATCH_END
        };
        BombRoundPhase[] actual = BombRoundPhase.values();
        if (actual.length != expected.length) {
            helper.fail("阶段数量不符：" + actual.length);
            return;
        }
        for (int i = 0; i < expected.length; i++) {
            if (actual[i] != expected[i] || actual[i].ordinal() != i) {
                helper.fail("阶段序数不可变（协议依赖）：位置 " + i + " 实际=" + actual[i]);
                return;
            }
        }
        if (!BombRoundPhase.PREP.isActive() || !BombRoundPhase.ROUND.isActive()
                || !BombRoundPhase.BOMB_PLANTED.isActive()) {
            helper.fail("PREP/ROUND/BOMB_PLANTED 应为活跃阶段");
            return;
        }
        if (BombRoundPhase.WAITING.isActive() || BombRoundPhase.ROUND_END.isActive()
                || BombRoundPhase.MATCH_END.isActive()) {
            helper.fail("WAITING/ROUND_END/MATCH_END 不应为活跃阶段");
            return;
        }
        if (!BombRoundPhase.ROUND.isCombating() || !BombRoundPhase.BOMB_PLANTED.isCombating()
                || BombRoundPhase.PREP.isCombating()) {
            helper.fail("isCombating 语义错误");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 3. 队伍

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_team_mapping(GameTestHelper helper) {
        if (BombTeam.ATTACKER.opponent() != BombTeam.DEFENDER
                || BombTeam.DEFENDER.opponent() != BombTeam.ATTACKER) {
            helper.fail("opponent 映射错误");
            return;
        }
        if (!"attacker".equals(BombTeam.ATTACKER.id()) || !"defender".equals(BombTeam.DEFENDER.id())) {
            helper.fail("队伍 id 错误");
            return;
        }
        if (BombTeam.byId("ATTACKER") != BombTeam.ATTACKER
                || BombTeam.byId(" defender ") != BombTeam.DEFENDER) {
            helper.fail("byId 未做 trim/大小写归一");
            return;
        }
        if (BombTeam.byId("spectator") != null || BombTeam.byId(null) != null) {
            helper.fail("未知队伍 id 应返回 null");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 4. 回合状态机时间线

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_round_timeline(GameTestHelper helper) {
        BombRoundState state = new BombRoundState(1, T0);
        if (state.phase() != BombRoundPhase.WAITING) {
            helper.fail("初始阶段应为 WAITING");
            return;
        }
        state.enterPrep(T0, 20, 10);
        if (state.phase() != BombRoundPhase.PREP || state.phaseEndMs() != T0 + 30_000L) {
            helper.fail("enterPrep 时长错误：end=" + state.phaseEndMs());
            return;
        }
        if (state.secondsLeft(T0 + 1_000L) != 29) {
            helper.fail("准备期剩余秒数应为 29，实际=" + state.secondsLeft(T0 + 1_000L));
            return;
        }
        boolean changed = state.tick(T0 + 30_000L, 115, 40);
        if (!changed || state.phase() != BombRoundPhase.ROUND || state.hasTimer() == false) {
            helper.fail("PREP 到点应进入 ROUND");
            return;
        }
        if (state.plantWindowOpen() == false) {
            helper.fail("ROUND 阶段应允许下包");
            return;
        }
        changed = state.tick(T0 + 30_000L + 115_000L, 115, 40);
        if (!changed || state.phase() != BombRoundPhase.ROUND_END) {
            helper.fail("ROUND 超时应进入 ROUND_END");
            return;
        }
        if (state.winner() != BombTeam.DEFENDER
                || !BombRoundState.REASON_TIMEOUT.equals(state.endReasonKey())) {
            helper.fail("超时应判守方胜（原因 timeout）");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 5. 下包窗口

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_round_plant_window(GameTestHelper helper) {
        BombRoundState state = new BombRoundState(1, T0);
        UUID planter = new UUID(0L, 7L);
        state.enterRound(T0, 115);
        state.plant(T0 + 1_000L, 12.5, 64.0, -8.5, planter, 40);
        if (!state.planted() || state.phase() != BombRoundPhase.BOMB_PLANTED) {
            helper.fail("下包后应进入 BOMB_PLANTED");
            return;
        }
        if (state.plantX() != 12.5 || state.plantZ() != -8.5
                || !planter.equals(state.planter())) {
            helper.fail("下包坐标/下包者记录错误");
            return;
        }
        if (state.plantWindowOpen()) {
            helper.fail("已下包后不应再允许下包");
            return;
        }
        state.plant(T0 + 2_000L, 1.0, 2.0, 3.0, new UUID(0L, 8L), 40);
        if (state.plantX() != 12.5) {
            helper.fail("重复下包不应覆盖坐标");
            return;
        }
        boolean changed = state.tick(T0 + 1_000L + 40_000L, 115, 40);
        if (!changed || !state.exploded()) {
            helper.fail("C4 到点应爆炸");
            return;
        }
        if (state.winner() != BombTeam.ATTACKER
                || !BombRoundState.REASON_EXPLODED.equals(state.endReasonKey())) {
            helper.fail("爆炸应判攻方胜（原因 exploded）");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 6. 拆包进度

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_round_defuse_progress(GameTestHelper helper) {
        BombRoundState state = new BombRoundState(1, T0);
        UUID first = new UUID(0L, 11L);
        UUID second = new UUID(0L, 12L);
        state.enterRound(T0, 115);
        state.plant(T0 + 1_000L, 0, 64, 0, new UUID(0L, 7L), 40);
        if (state.defuseTick(T0 + 2_000L, first, false, 10.0, 1.0)) {
            helper.fail("1 秒拆包不应完成");
            return;
        }
        if (Math.abs(state.defuseProgress() - 0.1) > EPS) {
            helper.fail("拆包进度应为 0.1，实际=" + state.defuseProgress());
            return;
        }
        state.defuseTick(T0 + 3_000L, second, false, 10.0, 1.0);
        if (Math.abs(state.defuseProgress() - 0.1) > EPS
                || !second.equals(state.defuser())) {
            helper.fail("换人拆包应从 0 重新累计");
            return;
        }
        state.resetDefuse();
        if (state.defuseProgress() != 0.0 || state.defuser() != null) {
            helper.fail("中断拆包应清零进度与拆包者");
            return;
        }
        boolean done = state.defuseTick(T0 + 4_000L, first, true, 5.0, 5.0);
        if (!done) {
            helper.fail("满进度拆包应完成");
            return;
        }
        if (state.winner() != BombTeam.DEFENDER
                || !BombRoundState.REASON_DEFUSED.equals(state.endReasonKey())) {
            helper.fail("拆包完成应判守方胜（原因 defused）");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 7. 经济

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_economy_basics(GameTestHelper helper) {
        BombEconomy economy = new BombEconomy(null);
        UUID p1 = new UUID(0L, 1L);
        UUID p2 = new UUID(0L, 2L);
        economy.registerPlayer(p1);
        economy.registerPlayers(List.of(p1, p2));
        if (economy.money(p1) != economy.startMoney() || economy.money(p2) != economy.startMoney()) {
            helper.fail("初始金钱应等于 startMoney");
            return;
        }
        economy.add(p1, 200);
        if (economy.money(p1) != economy.startMoney() + 200) {
            helper.fail("加钱失败");
            return;
        }
        if (!economy.spend(p1, 400)) {
            helper.fail("余额充足时应能扣款");
            return;
        }
        if (economy.spend(p1, Integer.MAX_VALUE)) {
            helper.fail("余额不足时不应扣款成功");
            return;
        }
        int beforeReset = economy.money(p2);
        economy.resetRound();
        if (economy.money(p2) != beforeReset + economy.roundBase()) {
            helper.fail("回合重置应发放底薪");
            return;
        }
        int beforeBuy = economy.money(p1);
        if (!economy.purchase(p1, "shop_a", 100, 1)) {
            helper.fail("首次购买应成功");
            return;
        }
        if (economy.purchase(p1, "shop_a", 100, 1)) {
            helper.fail("达到每回合限购后不应再成功");
            return;
        }
        if (economy.money(p1) != beforeBuy - 100 || economy.purchaseCount(p1, "shop_a") != 1) {
            helper.fail("购买扣款/计数错误");
            return;
        }
        economy.addKill(p1);
        if (economy.killsThisRound(p1) != 1) {
            helper.fail("击杀计数错误");
            return;
        }
        if (economy.snapshot().size() != 2) {
            helper.fail("余额快照应含 2 名玩家");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 8. 开局

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_instance_start_match(GameTestHelper helper) {
        BombMatchInstance match = startMatch(helper);
        if (match == null) {
            return;
        }
        if (match.phase() != MatchPhase.RUNNING) {
            helper.fail("基类阶段应为 RUNNING");
            return;
        }
        if (match.roundNumber() != 1 || match.roundPhase() != BombRoundPhase.PREP) {
            helper.fail("第一回合应处于 PREP，实际回合=" + match.roundNumber()
                    + " 阶段=" + match.roundPhase());
            return;
        }
        if (match.teamMembers(BombTeam.ATTACKER).size() != 1
                || match.teamMembers(BombTeam.DEFENDER).size() != 1) {
            helper.fail("双人局队伍应平衡为 1v1");
            return;
        }
        List<BombEvent> events = match.drainEvents();
        boolean hasRoundStart = events.stream()
                .anyMatch(event -> event.kind() == BombEvent.Kind.ROUND_START);
        if (!hasRoundStart) {
            helper.fail("开局应产生 ROUND_START 事件");
            return;
        }
        int expectedMoney = match.bomb().economy().startMoney();
        if (match.money(new UUID(0L, 1L)) != expectedMoney) {
            helper.fail("首回合金钱应只有初始金钱，实际=" + match.money(new UUID(0L, 1L)));
            return;
        }
        if (match.hooksForRoundStart() == null) {
            helper.fail("钩子列表不应为 null");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 9. 下包与爆炸

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_instance_plant_and_explode(GameTestHelper helper) {
        BombMatchInstance match = startMatch(helper);
        if (match == null || !toRound(helper, match)) {
            return;
        }
        UUID attacker = firstMember(match, BombTeam.ATTACKER);
        if (attacker == null) {
            helper.fail("攻方没有成员");
            return;
        }
        if (!match.plant(attacker, 10.0, 64.0, 10.0)) {
            helper.fail("战斗期攻方下包应成功");
            return;
        }
        if (match.roundPhase() != BombRoundPhase.BOMB_PLANTED) {
            helper.fail("下包后回合阶段应为 BOMB_PLANTED");
            return;
        }
        int expectedMoney = match.bomb().economy().startMoney()
                + match.bomb().economy().plantReward();
        if (match.money(attacker) != expectedMoney) {
            helper.fail("下包奖励未发放，实际金钱=" + match.money(attacker));
            return;
        }
        match.tick(match.lastKnownMs() + fuseMs(match.bomb()) + 1L);
        if (match.attackerScore() != 1) {
            helper.fail("C4 爆炸后攻方应得 1 分，实际=" + match.attackerScore());
            return;
        }
        if (!match.roundState().exploded()
                || match.roundState().winner() != BombTeam.ATTACKER) {
            helper.fail("爆炸后回合胜方应为攻方");
            return;
        }
        List<BombEvent> events = match.drainEvents();
        boolean hasExploded = events.stream()
                .anyMatch(event -> event.kind() == BombEvent.Kind.EXPLODED);
        if (!hasExploded) {
            helper.fail("应产生 EXPLODED 事件");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 10. 拆包（普通）

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_instance_defuse(GameTestHelper helper) {
        BombMatchInstance match = startMatch(helper);
        if (match == null || !toRound(helper, match)) {
            return;
        }
        UUID attacker = firstMember(match, BombTeam.ATTACKER);
        UUID defender = firstMember(match, BombTeam.DEFENDER);
        if (attacker == null || defender == null) {
            helper.fail("队伍成员缺失");
            return;
        }
        if (!match.plant(attacker, 0.0, 64.0, 0.0)) {
            helper.fail("下包失败");
            return;
        }
        long now = match.lastKnownMs();
        if (!match.defuseStep(defender, false, now + 1L, match.bomb().defuseSeconds())) {
            helper.fail("普通拆包满时长应完成");
            return;
        }
        if (match.defenderScore() != 1) {
            helper.fail("拆包成功守方应得 1 分");
            return;
        }
        if (match.roundPhase() != BombRoundPhase.ROUND_END) {
            helper.fail("拆包后回合应进入 ROUND_END");
            return;
        }
        int expectedMoney = match.bomb().economy().startMoney()
                + match.bomb().economy().defuseReward();
        if (match.money(defender) != expectedMoney) {
            helper.fail("拆包奖励未发放，实际金钱=" + match.money(defender));
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 11. 拆包（钳子更快）

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_instance_defuse_with_pliers(GameTestHelper helper) {
        BombMatchInstance match = startMatch(helper);
        if (match == null || !toRound(helper, match)) {
            return;
        }
        UUID attacker = firstMember(match, BombTeam.ATTACKER);
        UUID defender = firstMember(match, BombTeam.DEFENDER);
        if (attacker == null || defender == null) {
            helper.fail("队伍成员缺失");
            return;
        }
        if (!match.plant(attacker, 0.0, 64.0, 0.0)) {
            helper.fail("下包失败");
            return;
        }
        long now = match.lastKnownMs();
        if (!match.defuseStep(defender, true, now + 1L, match.bomb().defusePliersSeconds())) {
            helper.fail("持钳子满时长应完成拆包");
            return;
        }
        if (match.defenderScore() != 1) {
            helper.fail("拆包成功守方应得 1 分");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 12. 时间耗尽

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_instance_timeout(GameTestHelper helper) {
        BombMatchInstance match = startMatch(helper);
        if (match == null || !toRound(helper, match)) {
            return;
        }
        match.tick(match.lastKnownMs() + roundMs(match.bomb()) + 1L);
        if (match.defenderScore() != 1) {
            helper.fail("未下包超时应由守方得分，实际守方分=" + match.defenderScore());
            return;
        }
        if (!BombRoundState.REASON_TIMEOUT.equals(match.roundState().endReasonKey())) {
            helper.fail("超时原因应为 timeout");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 13. 全灭

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_instance_elimination(GameTestHelper helper) {
        BombMatchInstance match = startMatch(helper);
        if (match == null || !toRound(helper, match)) {
            return;
        }
        UUID attacker = firstMember(match, BombTeam.ATTACKER);
        UUID defender = firstMember(match, BombTeam.DEFENDER);
        if (attacker == null || defender == null) {
            helper.fail("队伍成员缺失");
            return;
        }
        match.markDead(attacker);
        if (match.defenderScore() != 1) {
            helper.fail("攻方全灭应由守方得分，实际守方分=" + match.defenderScore());
            return;
        }
        if (!BombRoundState.REASON_ELIMINATED.equals(match.roundState().endReasonKey())) {
            helper.fail("全灭原因应为 eliminated");
            return;
        }
        int expectedMoney = match.bomb().economy().startMoney()
                + match.bomb().economy().teamWipeReward();
        if (match.money(defender) != expectedMoney) {
            helper.fail("全灭奖励未发放，实际金钱=" + match.money(defender));
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 14. 击杀奖励

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_instance_kill_reward(GameTestHelper helper) {
        BombMatchInstance match = startMatch(helper, defWithPlayers(2, 2), 4);
        if (match == null || !toRound(helper, match)) {
            return;
        }
        List<UUID> attackers = match.teamMembers(BombTeam.ATTACKER);
        List<UUID> defenders = match.teamMembers(BombTeam.DEFENDER);
        if (attackers.size() < 2 || defenders.size() < 2) {
            helper.fail("4 人局队伍应各 2 人，实际攻=" + attackers.size()
                    + " 守=" + defenders.size());
            return;
        }
        UUID killer = attackers.get(0);
        UUID victim = defenders.get(0);
        int reward = match.recordKill(killer, victim);
        if (reward != match.bomb().economy().killReward()) {
            helper.fail("跨队击杀奖励应为 kill_reward，实际=" + reward);
            return;
        }
        if (!match.isDead(victim)) {
            helper.fail("击杀后受害者应标记死亡");
            return;
        }
        if (match.recordKill(killer, killer) != 0) {
            helper.fail("击杀自己不应发奖励");
            return;
        }
        if (match.recordKill(killer, attackers.get(1)) != 0) {
            helper.fail("击杀队友不应发奖励");
            return;
        }
        if (!match.teamMembers(BombTeam.DEFENDER).contains(victim)) {
            helper.fail("已死亡成员仍应留在队伍列表（本回合内）");
            return;
        }
        int afterKill = match.bomb().economy().startMoney() + match.bomb().economy().killReward();
        if (match.money(killer) != afterKill) {
            helper.fail("击杀后金钱应为 " + afterKill + "，实际=" + match.money(killer));
            return;
        }
        match.markDead(defenders.get(1));
        if (match.attackerScore() != 1) {
            helper.fail("守方全灭后攻方应得 1 分，实际=" + match.attackerScore());
            return;
        }
        int afterWipe = afterKill + match.bomb().economy().teamWipeReward();
        if (match.money(killer) != afterWipe) {
            helper.fail("全灭奖励后金钱应为 " + afterWipe + "，实际=" + match.money(killer));
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 15. 下一回合与底薪

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_instance_next_round(GameTestHelper helper) {
        BombMatchInstance match = startMatch(helper);
        if (match == null || !toRound(helper, match)) {
            return;
        }
        UUID member = new UUID(0L, 1L);
        int firstRoundMoney = match.money(member);
        match.tick(match.lastKnownMs() + roundMs(match.bomb()) + 1L);
        if (match.roundPhase() != BombRoundPhase.ROUND_END) {
            helper.fail("超时后应进入 ROUND_END");
            return;
        }
        match.tick(match.lastKnownMs() + BombMatchInstance.ROUND_END_HOLD_MS + 1L);
        if (match.roundNumber() != 2) {
            helper.fail("过渡后应进入第 2 回合，实际=" + match.roundNumber());
            return;
        }
        if (match.roundPhase() != BombRoundPhase.PREP) {
            helper.fail("新回合应从 PREP 开始，实际=" + match.roundPhase());
            return;
        }
        int expectedMoney = firstRoundMoney + match.bomb().economy().roundBase();
        if (match.money(member) != expectedMoney) {
            helper.fail("回合底薪未发放，实际金钱=" + match.money(member));
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 16. 比分达标结束

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_instance_match_end(GameTestHelper helper) {
        BombMatchInstance match = startMatch(helper);
        if (match == null) {
            return;
        }
        int winScore = match.bomb().rounds().winScore();
        int guard = 0;
        while (!match.matchOver() && guard++ < winScore * 3 + 6) {
            if (!toRound(helper, match)) {
                return;
            }
            match.tick(match.lastKnownMs() + roundMs(match.bomb()) + 1L);
            if (match.matchOver()) {
                break;
            }
            match.tick(match.lastKnownMs() + BombMatchInstance.ROUND_END_HOLD_MS + 1L);
        }
        if (!match.matchOver()) {
            helper.fail("达到 win_score 后整场仍未结束");
            return;
        }
        if (match.defenderScore() != winScore) {
            helper.fail("守方比分应达到 win_score=" + winScore + "，实际=" + match.defenderScore());
            return;
        }
        if (match.phase() != MatchPhase.ENDED) {
            helper.fail("整场结束后基类阶段应为 ENDED，实际=" + match.phase());
            return;
        }
        List<BombEvent> events = match.drainEvents();
        boolean hasMatchEnd = events.stream()
                .anyMatch(event -> event.kind() == BombEvent.Kind.MATCH_END);
        if (!hasMatchEnd) {
            helper.fail("整场结束应产生 MATCH_END 事件");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ 17. 重置

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bomb_instance_reset(GameTestHelper helper) {
        BombMatchInstance match = startMatch(helper);
        if (match == null || !toRound(helper, match)) {
            return;
        }
        UUID attacker = firstMember(match, BombTeam.ATTACKER);
        if (attacker == null) {
            helper.fail("攻方没有成员");
            return;
        }
        match.plant(attacker, 0.0, 64.0, 0.0);
        match.reset(match.lastKnownMs() + 1L);
        if (match.phase() != MatchPhase.IDLE) {
            helper.fail("reset 后基类阶段应为 IDLE，实际=" + match.phase());
            return;
        }
        if (match.roundState() != null || match.roundNumber() != 0
                || match.roundPhase() != BombRoundPhase.WAITING) {
            helper.fail("reset 后回合状态应清空");
            return;
        }
        if (match.attackerScore() != 0 || match.defenderScore() != 0) {
            helper.fail("reset 后比分应清零");
            return;
        }
        if (!match.teamsView().isEmpty() || !match.playersView().isEmpty()) {
            helper.fail("reset 后队伍/玩家应清空");
            return;
        }
        if (match.money(attacker) != match.bomb().economy().startMoney()) {
            helper.fail("reset 后经济应回到初始金钱");
            return;
        }
        helper.succeed();
    }
}
