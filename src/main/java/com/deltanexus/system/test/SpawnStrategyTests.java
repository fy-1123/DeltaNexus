package com.deltanexus.system.test;

import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.match.raid.SpawnAllocator;
import com.deltanexus.system.match.raid.SpawnStrategy;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.util.List;

/**
 * 出生点三策略回归测试（0.6.0Beta B4，{@code docs/0.6.0REBUILD-PLAN.md} §5 第 13/24 条）。
 *
 * <p>三条策略：</p>
 * <ol>
 *   <li>{@code sequential} —— 按 {@code spawns} 列表顺序依次投放，第 n 个玩家拿第 n 个点（越界回绕）；</li>
 *   <li>{@code random} —— 与顺序无关的加权随机（旧行为，缺省值）；</li>
 *   <li>{@code team} —— 同队共用同一出生点，整队从一处出。</li>
 * </ol>
 *
 * <p><b>为什么逐条断言而不是抽样</b>：三条策略都必须是确定性的（同输入同结果），否则重连/回放
 * 时玩家会落到别的点；随机策略的确定性靠 {@code seed + playerIndex} 固定种子，顺序与队伍策略
 * 完全不掷骰。任何一条变成"看起来对"的抽样断言，都会让回归漏网。</p>
 *
 * <p><b>本类不写真实 {@code run/config/}</b>：只做纯逻辑与 JSON 往返，不碰磁盘。</p>
 */
public final class SpawnStrategyTests {

    /** GameTest 需要实例化测试类，因此构造器必须公有。 */
    public SpawnStrategyTests() {
    }

    /** 注册到 GameTest 注册表（由 {@code DeltaNexus} 构造器接线）。 */
    public static void register() {
        GameTestRegistry.register(SpawnStrategyTests.class);
    }

    // ------------------------------------------------------------------
    // 一、顺序策略
    // ------------------------------------------------------------------

    /**
     * 顺序策略：第 n 个进局的玩家拿 {@code spawns[n % size]}，与种子无关。
     *
     * <p>换不同种子必须给出同一结果——顺序策略掷骰子就说明实现走错了分支。</p>
     */
    private void run_sequentialFollowsListOrder(GameTestHelper helper) {
        List<RaidDefinition.SpawnPoint> points = List.of(
                point(1.0D, 2.0D, 3.0D),
                point(4.0D, 5.0D, 6.0D),
                point(7.0D, 8.0D, 9.0D));

        for (int index = 0; index < 7; index++) {
            RaidDefinition.SpawnPoint picked =
                    SpawnAllocator.pick(points, index, 12345L, SpawnStrategy.SEQUENTIAL, null);
            RaidDefinition.SpawnPoint expected = points.get(index % points.size());
            if (picked != expected) {
                helper.fail("顺序策略：第 " + index + " 个玩家应拿第 " + (index % points.size())
                        + " 个点，实际 " + describe(picked));
                return;
            }
            // 换种子必须同结果（顺序策略不依赖种子）。
            RaidDefinition.SpawnPoint other =
                    SpawnAllocator.pick(points, index, -777L, SpawnStrategy.SEQUENTIAL, null);
            if (other != expected) {
                helper.fail("顺序策略不该依赖种子：第 " + index + " 个玩家换个种子拿到了 " + describe(other));
                return;
            }
        }

        // 边界：null / 空列表返回 null；策略为 null 时按缺省（random）处理，不得抛异常。
        check(helper, SpawnAllocator.pick(null, 0, 1L, SpawnStrategy.SEQUENTIAL, null) == null,
                "顺序策略：null 列表应返回 null");
        check(helper, SpawnAllocator.pick(List.of(), 0, 1L, SpawnStrategy.SEQUENTIAL, null) == null,
                "顺序策略：空列表应返回 null");
        check(helper, SpawnAllocator.pick(points, 0, 1L, null, null) != null,
                "策略为 null 时应回落缺省策略而不是返回 null");
        // 负数序号也必须落在合法区间（floorMod 语义）。
        RaidDefinition.SpawnPoint negative =
                SpawnAllocator.pick(points, -1, 1L, SpawnStrategy.SEQUENTIAL, null);
        check(helper, points.contains(negative), "顺序策略：负数序号应回绕到合法点，实际 " + describe(negative));

        // GameTest 必须显式上报结果：只 fail 不 succeed 会一直挂到 timeoutTicks 才判超时。
    }

    // ------------------------------------------------------------------
    // 二、随机策略（旧行为必须原样保留）
    // ------------------------------------------------------------------

    /**
     * 随机策略：同 seed + 同 index 恒定，不同 index 至少能落到两个不同的点。
     *
     * <p>这里不断言"落在哪个点"——权重随机的具体取值是实现的自由；只锁两件事：
     * 确定性（重连可复现）与分散性（不会所有玩家挤一个点）。</p>
     */
    private void run_randomStaysDeterministicAndSpread(GameTestHelper helper) {
        List<RaidDefinition.SpawnPoint> points = List.of(
                point(1.0D, 0.0D, 0.0D),
                point(2.0D, 0.0D, 0.0D),
                point(3.0D, 0.0D, 0.0D),
                point(4.0D, 0.0D, 0.0D));

        int distinct = 0;
        java.util.Set<RaidDefinition.SpawnPoint> seen = new java.util.HashSet<>();
        for (int index = 0; index < 8; index++) {
            RaidDefinition.SpawnPoint first =
                    SpawnAllocator.pick(points, index, 99L, SpawnStrategy.RANDOM, null);
            RaidDefinition.SpawnPoint again =
                    SpawnAllocator.pick(points, index, 99L, SpawnStrategy.RANDOM, null);
            if (first != again) {
                helper.fail("随机策略必须确定性：第 " + index + " 个玩家两次结果不同（"
                        + describe(first) + " / " + describe(again) + "）");
                return;
            }
            if (first == null || !points.contains(first)) {
                helper.fail("随机策略：第 " + index + " 个玩家拿到了列表外的点 " + describe(first));
                return;
            }
            seen.add(first);
        }
        distinct = seen.size();
        check(helper, distinct >= 2, "随机策略：8 个玩家应至少落到 2 个不同的点，实际 " + distinct);

        // 三参数旧签名必须等价于「随机策略 + 无队伍」，保证既有调用点行为不变。
        RaidDefinition.SpawnPoint legacy = SpawnAllocator.pick(points, 3, 99L);
        RaidDefinition.SpawnPoint explicit =
                SpawnAllocator.pick(points, 3, 99L, SpawnStrategy.RANDOM, null);
        check(helper, legacy == explicit, "三参数 pick 必须等价于 random 策略（旧行为不能变）");
    }

    // ------------------------------------------------------------------
    // 三、队伍共用策略
    // ------------------------------------------------------------------

    /**
     * 队伍策略：同队无论第几个进局都拿同一个点；不同队应尽量分散。
     *
     * <p>用默认 {@code TeamAllocator} 的队伍 id 形态 {@code team-1/2/3} 断言"按队号错开"，
     * 这是玩家最直观的期望：一队一处，三队三处。</p>
     */
    private void run_teamStrategySharesOnePointPerTeam(GameTestHelper helper) {
        List<RaidDefinition.SpawnPoint> points = List.of(
                point(10.0D, 0.0D, 0.0D),
                point(20.0D, 0.0D, 0.0D),
                point(30.0D, 0.0D, 0.0D));

        // 同队不同进局序号 → 必须同一点。
        RaidDefinition.SpawnPoint team1First = SpawnAllocator.pick(points, 0, 5L, SpawnStrategy.TEAM, "team-1");
        RaidDefinition.SpawnPoint team1Second = SpawnAllocator.pick(points, 1, 5L, SpawnStrategy.TEAM, "team-1");
        RaidDefinition.SpawnPoint team1Third = SpawnAllocator.pick(points, 7, 5L, SpawnStrategy.TEAM, "team-1");
        check(helper, team1First == team1Second && team1First == team1Third,
                "同队必须共用一处：team-1 三次结果 " + describe(team1First) + " / "
                        + describe(team1Second) + " / " + describe(team1Third));
        check(helper, points.contains(team1First), "team-1 应拿到列表内的点，实际 " + describe(team1First));

        // 不同队 → 各自占一个槽位（26 期起槽位按本局种子洗牌，不再固定 team-1→第 1 个点）。
        RaidDefinition.SpawnPoint team2 = SpawnAllocator.pick(points, 0, 5L, SpawnStrategy.TEAM, "team-2");
        RaidDefinition.SpawnPoint team3 = SpawnAllocator.pick(points, 0, 5L, SpawnStrategy.TEAM, "team-3");
        check(helper, team2 != null && points.contains(team2), "team-2 应拿到列表内的点，实际 " + describe(team2));
        check(helper, team3 != null && points.contains(team3), "team-3 应拿到列表内的点，实际 " + describe(team3));
        check(helper, team1First != team2 && team2 != team3 && team1First != team3,
                "三个队应落到三个不同的点，实际 " + describe(team1First) + " / " + describe(team2) + " / " + describe(team3));

        // 队数多于出生点数时回绕到同一槽位，不得返回 null。
        RaidDefinition.SpawnPoint team4 = SpawnAllocator.pick(points, 0, 5L, SpawnStrategy.TEAM, "team-4");
        check(helper, team4 == team1First, "team-4 应回绕到 team-1 的槽位，实际 " + describe(team4) + " vs " + describe(team1First));

        // 没有队伍（单人/未分队）→ 回落随机策略，且不得抛异常。
        RaidDefinition.SpawnPoint noTeam = SpawnAllocator.pick(points, 2, 5L, SpawnStrategy.TEAM, null);
        check(helper, noTeam != null && points.contains(noTeam),
                "无队伍时应回落随机策略并给出合法点，实际 " + describe(noTeam));
        RaidDefinition.SpawnPoint blankTeam = SpawnAllocator.pick(points, 2, 5L, SpawnStrategy.TEAM, "   ");
        check(helper, blankTeam != null && points.contains(blankTeam),
                "空白队伍 id 应回落随机策略并给出合法点，实际 " + describe(blankTeam));
        RaidDefinition.SpawnPoint random = SpawnAllocator.pick(points, 2, 5L, SpawnStrategy.RANDOM, null);
        check(helper, noTeam == random && blankTeam == random,
                "无队伍/空白队伍应等价于随机策略，实际 " + describe(noTeam) + " / " + describe(blankTeam) + " vs " + describe(random));
        // 非 team-<n> 形态的自定义队名也要能稳定落到某一点。
        RaidDefinition.SpawnPoint custom = SpawnAllocator.pick(points, 0, 5L, SpawnStrategy.TEAM, "alpha");
        RaidDefinition.SpawnPoint customAgain = SpawnAllocator.pick(points, 3, 5L, SpawnStrategy.TEAM, "alpha");
        check(helper, custom != null && custom == customAgain,
                "自定义队名也必须同队一处，实际 " + describe(custom) + " / " + describe(customAgain));
    }

    // ------------------------------------------------------------------
    // 四、定义解析与写盘
    // ------------------------------------------------------------------

    /**
     * {@code spawn_strategy} 进 {@link RaidDefinition}：缺省 random、别名可解析、往返不丢。
     *
     * <p>缺省必须是 random 而不是 sequential——老配置文件没有这个键，语义必须与升级前一致。</p>
     */
    private void run_definitionCarriesStrategy(GameTestHelper helper) {
        // 缺省：老配置没有 spawn_strategy → random（旧行为）。
        RaidDefinition plain = RaidDefinition.fromJson(RaidDefinition.defaultJson("b4plain", true), "b4plain");
        check(helper, plain != null, "defaultJson 应能解析");
        if (plain == null) {
            return;
        }
        check(helper, plain.spawnStrategy() == SpawnStrategy.TEAM,
                "26 期起缺省策略应为 team（同队共用一处），实际 " + plain.spawnStrategy());
        check(helper, plain.toJson().has("spawn_strategy"),
                "toJson 必须写出 spawn_strategy，便于管理员看见当前策略");
        check(helper, plain.toJson().get("spawn_strategy").getAsString().equals("team"),
                "toJson 写出的策略 id 应为 team，实际 " + plain.toJson().get("spawn_strategy"));

        // 老配置没有 spawn_strategy 键 → 仍按 random 解析（旧行为兼容）。
        JsonObject legacy = RaidDefinition.defaultJson("b4legacy", true);
        legacy.remove("spawn_strategy");
        RaidDefinition legacyDef = RaidDefinition.fromJson(legacy, "b4legacy");
        check(helper, legacyDef != null && legacyDef.spawnStrategy() == SpawnStrategy.RANDOM,
                "缺省键缺失时应回落 random（旧行为），实际 "
                        + (legacyDef == null ? "null" : legacyDef.spawnStrategy()));

        // 显式配置：三种 id 都要能读回来。
        for (SpawnStrategy strategy : SpawnStrategy.values()) {
            JsonObject json = RaidDefinition.defaultJson("b4" + strategy.id(), true);
            json.addProperty("spawn_strategy", strategy.id());
            RaidDefinition parsed = RaidDefinition.fromJson(json, "b4" + strategy.id());
            check(helper, parsed != null && parsed.spawnStrategy() == strategy,
                    "spawn_strategy=" + strategy.id() + " 应解析成 " + strategy
                            + "，实际 " + (parsed == null ? "null" : parsed.spawnStrategy()));
            if (parsed != null) {
                check(helper, parsed.toJson().get("spawn_strategy").getAsString().equals(strategy.id()),
                        "往返后策略 id 应保持 " + strategy.id());
            }
        }

        // 别名与大小写：管理员手写配置常见。
        check(helper, SpawnStrategy.byId(" SEQUENTIAL ") == SpawnStrategy.SEQUENTIAL, "别名：大小写/空白应容忍");
        check(helper, SpawnStrategy.byId("order") == SpawnStrategy.SEQUENTIAL, "别名：order 应等于 sequential");
        check(helper, SpawnStrategy.byId("group") == SpawnStrategy.TEAM, "别名：group 应等于 team");
        check(helper, SpawnStrategy.byId("nonsense") == null, "未知策略 id 应返回 null");
        check(helper, SpawnStrategy.byId(null) == null, "null 策略 id 应返回 null");

        // 未知值写进配置时回落 random，不能让整份定义解析失败。
        JsonObject bad = RaidDefinition.defaultJson("b4bad", true);
        bad.addProperty("spawn_strategy", "nonsense");
        RaidDefinition fallback = RaidDefinition.fromJson(bad, "b4bad");
        check(helper, fallback != null && fallback.spawnStrategy() == SpawnStrategy.RANDOM,
                "未知策略值应回落 random 且定义仍可用，实际 "
                        + (fallback == null ? "null" : fallback.spawnStrategy()));
    }

    // ------------------------------------------------------------------
    // 五、跨局换种子（B11，用户 m08885 第 1 条）
    // ------------------------------------------------------------------

    /**
     * 跨局必须换出生点：同一实例复用（撤离→IDLE→再加入）时种子要重新生成。
     *
     * <p><b>用户原话（m08885 第 1 条）</b>：「出生点随机存在问题：不是真随机，连续 2 次进入对局
     * 都是同一个出生点。」</p>
     *
     * <p><b>根因</b>：{@code spawnSeed()} 原来返回 {@code createdAtMs()}——那是 {@code final}
     * 字段。战局实例在玩家全部离开后只退回 {@code IDLE}、仍挂在 {@code MatchManager} 上（只有
     * 走到 {@code ENDED} 才 unregister），于是「同一实例 → 同一种子 → 玩家序号又从 0 开始 →
     * 每局同一个点」，100% 确定。</p>
     *
     * <p>本用例锁三件事：① 复用实例再开一局，种子必须变；② 同一局内同玩家恒定（重连可复现）；
     * ③ {@link SpawnAllocator#mixSeed} 把相邻毫秒种子打散成统计独立的种子。</p>
     */
    private void run_roundSeedChangesEveryMatch(GameTestHelper helper) {
        RaidDefinition def = RaidDefinition.fromJson(RaidDefinition.defaultJson("b11seed", true), "b11seed");
        check(helper, def != null, "defaultJson 应能解析");
        if (def == null) {
            return;
        }

        long t0 = 1_700_000_000_000L;
        RaidMatchInstance match = new RaidMatchInstance(def, t0);
        java.util.UUID p1 = java.util.UUID.randomUUID();

        // 第一局：加入 → 分队/取种子。
        check(helper, match.join(p1, t0), "第 1 局加入应成功");
        long seedFirst = match.spawnSeed();
        RaidDefinition.SpawnPoint first = match.spawnFor(p1);
        check(helper, first != null, "第 1 局应分配到出生点");

        // 同局内同玩家必须恒定（重连/回放可复现）。
        check(helper, match.spawnFor(p1) == first, "同一局内同一玩家两次取点必须相同");
        check(helper, match.spawnSeed() == seedFirst, "同一局内种子必须稳定");

        // 玩家离开 → 实例退回 IDLE（实例本身仍被复用，模拟撤离后重开）。
        check(helper, match.leave(p1), "离开应成功");
        check(helper, match.phase() == MatchPhase.IDLE, "最后一人离开应退回 IDLE，实际 " + match.phase());

        // 第二局：隔 5 秒再开。种子必须变（这是本次修复的核心）。
        long t1 = t0 + 5_000L;
        check(helper, match.join(p1, t1), "第 2 局加入应成功");
        long seedSecond = match.spawnSeed();
        check(helper, seedSecond != seedFirst,
                "复用实例再开一局，出生点种子必须重新生成（旧：" + seedFirst + " 新：" + seedSecond + "）");

        // 第三局：再隔 5 秒。三局的点不能全都一样。
        RaidDefinition.SpawnPoint second = match.spawnFor(p1);
        check(helper, second != null, "第 2 局应分配到出生点");
        check(helper, match.leave(p1), "第 2 次离开应成功");
        long t2 = t1 + 5_000L;
        check(helper, match.join(p1, t2), "第 3 局加入应成功");
        RaidDefinition.SpawnPoint third = match.spawnFor(p1);
        check(helper, third != null, "第 3 局应分配到出生点");
        // factory 默认只有一个出生点，所以这里不断言"三点必须互不相同"（点数不足时必然相同），
        // 只断言种子三次都不同——种子不同就保证了「有多个点时不会永远选同一个」。
        check(helper, match.spawnSeed() != seedSecond, "第 3 局的种子也必须与第 2 局不同");

        // ---- mixSeed：相邻毫秒种子必须被打散 ----
        long base = 1_700_000_000_000L;
        check(helper, SpawnAllocator.mixSeed(base) == SpawnAllocator.mixSeed(base),
                "mixSeed 必须是纯函数：同输入同输出");
        check(helper, SpawnAllocator.mixSeed(base) != SpawnAllocator.mixSeed(base + 1L),
                "相差 1ms 的种子打散后必须不同");
        // 统计断言：4 个等权点、1000 个相邻毫秒种子，必须用到全部 4 个点。
        // （修复前用相邻种子会 100% 落到同一个桶，这条会直接红。）
        java.util.Set<Integer> buckets = new java.util.HashSet<>();
        java.util.List<RaidDefinition.SpawnPoint> four = java.util.List.of(
                point(1.0D, 0.0D, 0.0D), point(2.0D, 0.0D, 0.0D),
                point(3.0D, 0.0D, 0.0D), point(4.0D, 0.0D, 0.0D));
        for (int i = 0; i < 1000; i++) {
            RaidDefinition.SpawnPoint picked =
                    SpawnAllocator.pick(four, 0, base + i, SpawnStrategy.RANDOM, null);
            buckets.add(four.indexOf(picked));
        }
        check(helper, buckets.size() == 4,
                "1000 个相邻毫秒种子应覆盖全部 4 个出生点，实际只用到 " + buckets.size() + " 个");
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static RaidDefinition.SpawnPoint point(double x, double y, double z) {
        return new RaidDefinition.SpawnPoint(x, y, z, 0.0F, 0.0F, 1);
    }

    private static String describe(RaidDefinition.SpawnPoint point) {
        return point == null ? "null" : "(" + point.x() + "," + point.y() + "," + point.z() + ")";
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    // ---------------- 合并后的用例（精简 @GameTest 数量） ----------------

    /** 合并用例：sequentialFollowsListOrder / randomStaysDeterministicAndSpread / teamStrategySharesOnePointPerTeam（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void spawnStrategies(GameTestHelper helper) {
        run_sequentialFollowsListOrder(helper);
        run_randomStaysDeterministicAndSpread(helper);
        run_teamStrategySharesOnePointPerTeam(helper);
        helper.succeed();
    }

    /** 合并用例：definitionCarriesStrategy / roundSeedChangesEveryMatch（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void spawnStrategyConfig(GameTestHelper helper) {
        run_definitionCarriesStrategy(helper);
        run_roundSeedChangesEveryMatch(helper);
        helper.succeed();
    }
}
