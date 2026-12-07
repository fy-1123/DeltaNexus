package com.deltanexus.system.test;

import com.deltanexus.system.match.core.FixedMatchWorldProvider;
import com.deltanexus.system.match.core.MatchDefinition;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchLobbyEntry;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchNames;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchPlayerView;
import com.deltanexus.system.match.core.MatchQueue;
import com.deltanexus.system.match.core.MatchStatus;
import com.deltanexus.system.match.core.MatchSummary;
import com.deltanexus.system.match.core.MatchTeam;
import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.match.core.MatchWorldProvider;
import com.deltanexus.system.network.packet.C2SMatchListQueryPacket;
import com.deltanexus.system.network.packet.S2CMatchListPacket;
import com.google.gson.JsonObject;
import java.util.Arrays;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.network.FriendlyByteBuf;

import java.util.List;
import java.util.UUID;

/**
 * 战局内核回归测试（0.6.0Beta W1-C）。
 *
 * <p>只在 GameTestServer（{@code gradlew runGameTestServer}）执行，全部针对<b>纯逻辑</b>：
 * 定义解析与校验、类型/阶段映射、玩家进出与准备、状态机计时推进、快照字段、注册表
 * （{@code MatchManager}）、匹配判定（{@code MatchQueue}）与固定世界提供者。
 * 不创建真实玩家、不加载世界，因此可用固定时间戳精确断言阶段边界。</p>
 *
 * <p>结构模板：{@code template ="empty", templateNamespace = "deltanexus"}，Forge 默认按
 * 测试类名小写去找 {@code data/deltanexus/structures/matchcoretests.empty.snbt}。</p>
 *
 * <p><b>刻意不引用任何客户端类</b>：{@code match.core} 除世界提供者外零 Minecraft 依赖，
 * 一旦有人往内核里塞进渲染或 {@code Minecraft} 引用，这里会第一时间炸出来。</p>
 */
public class MatchCoreTests {

    /** 由 {@code DeltaNexus} 构造器调用。 */
    public static void register() {
        GameTestRegistry.register(MatchCoreTests.class);
    }

    /** 固定玩家 UUID。 */
    private static final UUID P1 = new UUID(0L, 1L);
    private static final UUID P2 = new UUID(0L, 2L);
    private static final UUID P3 = new UUID(0L, 3L);
    private static final UUID P4 = new UUID(0L, 4L);
    /** 测试基准时间（非 0，避免与"尚未开始"的 0 哨兵语义混淆）。 */
    private static final long T0 = 1_000L;

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /** 构造定义：队伍人数 1、时长 60 秒、启用。 */
    private static MatchDefinition def(String id, MatchType type, int minPlayers, int maxPlayers) {
        return def(id, type, minPlayers, maxPlayers, 1, 60L, true);
    }

    /** 全旋钮构造定义（走真实 JSON 解析路径，顺带覆盖 {@code fromJson}）。 */
    private static MatchDefinition def(String id, MatchType type, int minPlayers, int maxPlayers,
                                       int teamSize, long durationSeconds, boolean enabled) {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("displayNameKey", "match." + id);
        json.addProperty("type", type.id());
        json.addProperty("enabled", enabled);
        json.addProperty("dimension", "minecraft:overworld");
        json.addProperty("minPlayers", minPlayers);
        json.addProperty("maxPlayers", maxPlayers);
        json.addProperty("teamSize", teamSize);
        json.addProperty("durationSeconds", durationSeconds);
        return MatchDefinition.fromJson(json);
    }

    /** 具体战局实例（仅实现 {@link MatchInstance#type()} 与两个钩子，模拟 W2 子类）。 */
    private static final class TestMatch extends MatchInstance {

        private int ticks;
        private int phaseChanges;

        TestMatch(MatchDefinition definition, long nowMs) {
            super(definition, nowMs);
        }

        @Override
        public MatchType type() {
            return definition.type();
        }

        @Override
        protected void onTick(long nowMs) {
            ticks++;
        }

        @Override
        protected void onPhaseChanged(MatchPhase from, MatchPhase to, long nowMs) {
            phaseChanges++;
        }

        @Override
        protected long minValue() {
            return 100L;
        }

        @Override
        protected long maxValue() {
            return 900L;
        }
    }

    // ------------------------------------------------------------------
    // 定义解析
    // ------------------------------------------------------------------

    /** JSON 全字段解析 + 缺省值回退（id/type 必填，其余有默认）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_definition_json_parse(GameTestHelper helper) {
        JsonObject json = new JsonObject();
        json.addProperty("id", "raid_1");
        json.addProperty("displayNameKey", "match.raid_1");
        json.addProperty("type", "raid");
        json.addProperty("enabled", false);
        json.addProperty("dimension", "deltanexus:raid_arena");
        json.addProperty("minPlayers", 4);
        json.addProperty("maxPlayers", 12);
        json.addProperty("teamSize", 4);
        json.addProperty("durationSeconds", 900);
        json.addProperty("spawnX", 10.5D);
        json.addProperty("spawnY", 70.0D);
        json.addProperty("spawnZ", -3.5D);
        json.addProperty("spawnYaw", 90.0D);
        json.addProperty("spawnPitch", 15.0D);
        MatchDefinition parsed = MatchDefinition.fromJson(json);
        if (!"raid_1".equals(parsed.id())) {
            helper.fail("id 解析错误：" + parsed.id());
            return;
        }
        if (!"match.raid_1".equals(parsed.displayNameKey())) {
            helper.fail("displayNameKey 解析错误：" + parsed.displayNameKey());
            return;
        }
        if (parsed.type() != MatchType.RAID) {
            helper.fail("type 解析错误：" + parsed.type());
            return;
        }
        if (parsed.enabled() || !parsed.dimension().equals("deltanexus:raid_arena")) {
            helper.fail("enabled/dimension 解析错误");
            return;
        }
        if (parsed.minPlayers() != 4 || parsed.maxPlayers() != 12 || parsed.teamSize() != 4) {
            helper.fail("人数配置解析错误");
            return;
        }
        if (parsed.durationSeconds() != 900L) {
            helper.fail("durationSeconds 解析错误：" + parsed.durationSeconds());
            return;
        }
        if (Math.abs(parsed.spawnX() - 10.5D) > 1e-9 || Math.abs(parsed.spawnY() - 70.0D) > 1e-9
                || Math.abs(parsed.spawnZ() + 3.5D) > 1e-9) {
            helper.fail("出生点坐标解析错误");
            return;
        }
        if (Math.abs(parsed.spawnYaw() - 90.0F) > 1e-6 || Math.abs(parsed.spawnPitch() - 15.0F) > 1e-6) {
            helper.fail("出生点朝向解析错误");
            return;
        }

        // 最小 JSON：只有 id + type，其余走默认值。
        JsonObject minimal = new JsonObject();
        minimal.addProperty("id", "min_1");
        minimal.addProperty("type", "raid");
        MatchDefinition defaults = MatchDefinition.fromJson(minimal);
        if (defaults.type() != MatchType.RAID || !defaults.enabled()) {
            helper.fail("默认 enabled/type 错误");
            return;
        }
        if (defaults.minPlayers() != 2 || defaults.maxPlayers() != 8 || defaults.teamSize() != 1) {
            helper.fail("默认人数配置错误");
            return;
        }
        if (defaults.durationSeconds() != 600L || !"minecraft:overworld".equals(defaults.dimension())) {
            helper.fail("默认时长/维度错误");
            return;
        }
        if (!"min_1".equals(defaults.displayNameKey())) {
            helper.fail("未填 display_name 时应回退为 id 字面量（W13 反馈 #13），实际 "
                    + defaults.displayNameKey());
            return;
        }
        helper.succeed();
    }

    /** 非法定义必须抛 {@link IllegalArgumentException}（缺 id / type 未知 / 人数矛盾 / null）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_definition_json_invalid(GameTestHelper helper) {
        boolean threw;
        threw = throwsOn(() -> MatchDefinition.fromJson(new JsonObject()));
        if (!threw) {
            helper.fail("空 JSON（缺 id）应抛异常");
            return;
        }
        JsonObject noType = new JsonObject();
        noType.addProperty("id", "x");
        threw = throwsOn(() -> MatchDefinition.fromJson(noType));
        if (!threw) {
            helper.fail("缺 type 应抛异常");
            return;
        }
        JsonObject badType = new JsonObject();
        badType.addProperty("id", "x");
        badType.addProperty("type", "unknown_mode");
        threw = throwsOn(() -> MatchDefinition.fromJson(badType));
        if (!threw) {
            helper.fail("未知 type 应抛异常");
            return;
        }
        JsonObject conflict = new JsonObject();
        conflict.addProperty("id", "x");
        conflict.addProperty("type", "raid");
        conflict.addProperty("minPlayers", 4);
        conflict.addProperty("maxPlayers", 2);
        threw = throwsOn(() -> MatchDefinition.fromJson(conflict));
        if (!threw) {
            helper.fail("minPlayers > maxPlayers 应抛异常");
            return;
        }
        threw = throwsOn(() -> MatchDefinition.fromJson(null));
        if (!threw) {
            helper.fail("null JSON 应抛异常");
            return;
        }
        helper.succeed();
    }

    /** {@link MatchDefinition.Builder} 的构造期校验。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_definition_builder_validation(GameTestHelper helper) {
        MatchDefinition built = MatchDefinition.builder("built")
                .type(MatchType.RAID)
                .minPlayers(2)
                .maxPlayers(4)
                .durationSeconds(120L)
                .spawn(10.0D, 70.0D, 10.0D, 90.0F, 0.0F)
                .build();
        if (built.type() != MatchType.RAID || built.durationSeconds() != 120L) {
            helper.fail("builder 基础字段错误");
            return;
        }
        if (Math.abs(built.spawnX() - 10.0D) > 1e-9 || Math.abs(built.spawnYaw() - 90.0F) > 1e-6) {
            helper.fail("builder 出生点错误");
            return;
        }
        boolean threw;
        threw = throwsOn(() -> MatchDefinition.builder("bad_min").minPlayers(0).build());
        if (!threw) {
            helper.fail("minPlayers=0 应抛异常");
            return;
        }
        threw = throwsOn(() -> MatchDefinition.builder("bad_duration").durationSeconds(0L).build());
        if (!threw) {
            helper.fail("durationSeconds=0 应抛异常");
            return;
        }
        threw = throwsOn(() -> new TestMatch(null, T0));
        if (!threw) {
            helper.fail("null 定义构造战局应抛异常");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 枚举映射
    // ------------------------------------------------------------------

    /** {@link MatchType} / {@link MatchPhase} 的稳定映射与安全回退。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_type_and_phase_mapping(GameTestHelper helper) {
        // B13-A 删爆破后只剩一个系统；反面判据：BOMB 必须已经解析不出来。
        if (!"raid".equals(MatchType.RAID.id()) || MatchType.values().length != 1) {
            helper.fail("MatchType 应只剩 raid，实际 " + Arrays.toString(MatchType.values()));
            return;
        }
        if (MatchType.byId(" RAID ") != MatchType.RAID) {
            helper.fail("MatchType.byId 应大小写不敏感并 trim");
            return;
        }
        if (MatchType.byId("bomb") != null) {
            helper.fail("B13-A 后 MatchType.byId(\"bomb\") 必须返回 null");
            return;
        }
        if (MatchType.byId(null) != null || MatchType.byId("nope") != null || MatchType.byId("  ") != null) {
            helper.fail("MatchType.byId 未知值应返回 null");
            return;
        }
        if (!MatchPhase.QUEUED.isActive() || !MatchPhase.PREPARING.isActive()
                || !MatchPhase.RUNNING.isActive() || !MatchPhase.SETTLING.isActive()) {
            helper.fail("QUEUED/PREPARING/RUNNING/SETTLING 应为 active");
            return;
        }
        if (MatchPhase.IDLE.isActive() || MatchPhase.ENDED.isActive()) {
            helper.fail("IDLE/ENDED 不应为 active");
            return;
        }
        if (MatchPhase.byOrdinal(MatchPhase.SETTLING.ordinal()) != MatchPhase.SETTLING) {
            helper.fail("byOrdinal 合法序号应原样返回");
            return;
        }
        if (MatchPhase.byOrdinal(-1) != MatchPhase.IDLE || MatchPhase.byOrdinal(99) != MatchPhase.IDLE) {
            helper.fail("byOrdinal 越界应回退 IDLE");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 队伍与玩家视图
    // ------------------------------------------------------------------

    /** {@link MatchTeam} 成员容器（id 归一化/加人幂等/不可变快照/按 id 相等）+ {@link MatchPlayerView} 字段。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_team_and_player_view(GameTestHelper helper) {
        MatchTeam team = new MatchTeam(" A ", " 红队 ");
        if (!"a".equals(team.id()) || !"红队".equals(team.name())) {
            helper.fail("MatchTeam 应 trim id 并转小写、trim name：" + team.id() + "/" + team.name());
            return;
        }
        if (!team.isEmpty() || team.size() != 0 || team.add(null) || team.remove(null)) {
            helper.fail("空队伍/null 入参处理错误");
            return;
        }
        if (!team.add(P1) || team.add(P1) || team.size() != 1 || !team.contains(P1)) {
            helper.fail("add 应幂等且 size 正确");
            return;
        }
        if (!team.add(P2) || team.size() != 2) {
            helper.fail("第二名成员加入失败");
            return;
        }
        try {
            team.members().add(P3);
            helper.fail("members() 应返回不可变快照");
            return;
        } catch (UnsupportedOperationException expected) {
            // 正常：快照不可写
        }
        if (!team.remove(P1) || team.remove(P1) || team.size() != 1 || team.contains(P1)) {
            helper.fail("remove 应幂等且正确更新 size");
            return;
        }
        if (!new MatchTeam("a", "别的名字").equals(team) || new MatchTeam("b", "红队").equals(team)) {
            helper.fail("MatchTeam 相等性应只看归一化 id");
            return;
        }
        team.clear();
        if (!team.isEmpty()) {
            helper.fail("clear 后应为空");
            return;
        }

        MatchPlayerView view = new MatchPlayerView(P1, "m1", 1234L);
        if (view.matchId() == null || !"m1".equals(view.matchId()) || view.joinedAtMs() != 1234L) {
            helper.fail("MatchPlayerView 基本字段错误");
            return;
        }
        view.setTeamId(team.id());
        view.setReady(true);
        view.setDeathCount(-5);
        if (!"a".equals(view.teamId()) || !view.ready() || view.deathCount() != 0) {
            helper.fail("MatchPlayerView 阵营/准备/死亡计数错误");
            return;
        }
        if (view.incrementDeathCount() != 1 || view.deathCount() != 1) {
            helper.fail("incrementDeathCount 应 +1");
            return;
        }
        if (!view.statusLine().contains("a")) {
            helper.fail("statusLine 应包含阵营 id：" + view.statusLine());
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 玩家进出与准备
    // ------------------------------------------------------------------

    /** 加入/重复加入/满员/离开/非招募阶段拒绝加入。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_join_leave_rules(GameTestHelper helper) {
        TestMatch match = new TestMatch(def("join", MatchType.RAID, 1, 2), T0);
        if (!match.join(P1, T0)) {
            helper.fail("首次加入应成功");
            return;
        }
        if (match.phase() != MatchPhase.QUEUED) {
            helper.fail("首次加入应把阶段推到 QUEUED，实际 " + match.phase());
            return;
        }
        if (match.join(P1, T0)) {
            helper.fail("重复加入应失败");
            return;
        }
        if (match.playerCount() != 1 || match.isFull()) {
            helper.fail("人数/满员判定错误");
            return;
        }
        MatchPlayerView view = match.player(P1);
        if (view == null || !P1.equals(view.uuid()) || !"join".equals(view.matchId())) {
            helper.fail("玩家视图字段错误");
            return;
        }
        if (match.player(null) != null) {
            helper.fail("player(null) 应返回 null");
            return;
        }
        if (!match.join(P2, T0) || !match.isFull()) {
            helper.fail("第 2 人加入后应满员");
            return;
        }
        if (match.join(P3, T0)) {
            helper.fail("满员后不应允许加入");
            return;
        }
        if (!match.leave(P1)) {
            helper.fail("在局玩家离开应成功");
            return;
        }
        if (match.leave(P1)) {
            helper.fail("重复离开应失败");
            return;
        }
        // 只剩 P2 且未准备 → 仍是 QUEUED；P2 准备后 tick 进入 PREPARING，此后拒绝新人。
        if (match.playerCount() != 1) {
            helper.fail("离开后人数错误：" + match.playerCount());
            return;
        }
        if (!match.setReady(P2, true)) {
            helper.fail("在局玩家设置准备应成功");
            return;
        }
        match.tick(T0);
        if (match.phase() != MatchPhase.PREPARING) {
            helper.fail("人数达标且全员准备后应进入 PREPARING，实际 " + match.phase());
            return;
        }
        if (match.join(P3, T0)) {
            helper.fail("PREPARING 阶段不应允许加入");
            return;
        }
        match.forceStop(T0);
        if (match.join(P3, T0)) {
            helper.fail("ENDED 阶段不应允许加入");
            return;
        }
        if (!match.leave(P2)) {
            helper.fail("ENDED 阶段也应允许离开");
            return;
        }
        if (match.phase() != MatchPhase.ENDED) {
            helper.fail("ENDED 阶段最后一人离开后应保持 ENDED（等待 reset 回收）");
            return;
        }
        helper.succeed();
    }

    /** 准备状态：仅限在局玩家与招募阶段；空局不算全员准备。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_ready_rules(GameTestHelper helper) {
        TestMatch match = new TestMatch(def("ready", MatchType.RAID, 2, 8), T0);
        if (match.allReady()) {
            helper.fail("空局不应视为全员准备");
            return;
        }
        match.join(P1, T0);
        match.join(P2, T0);
        if (match.setReady(P3, true)) {
            helper.fail("不在局玩家设置准备应失败");
            return;
        }
        if (!match.setReady(P1, true)) {
            helper.fail("在局玩家设置准备应成功");
            return;
        }
        if (match.allReady()) {
            helper.fail("只准备一人时不应全员准备");
            return;
        }
        match.setReady(P2, true);
        if (!match.allReady()) {
            helper.fail("全员准备后 allReady 应为 true");
            return;
        }
        if (match.player(P1).ready() != true || match.player(P2).ready() != true) {
            helper.fail("准备状态未写入玩家视图");
            return;
        }
        match.setReady(P1, false);
        if (match.allReady()) {
            helper.fail("取消准备后不应全员准备");
            return;
        }
        match.forceStop(T0);
        if (match.setReady(P1, true)) {
            helper.fail("ENDED 阶段不应再接受准备操作");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 状态机计时
    // ------------------------------------------------------------------

    /** 完整阶段推进：QUEUED → PREPARING → RUNNING → SETTLING → ENDED，精确到毫秒边界。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_phase_timeline(GameTestHelper helper) {
        TestMatch match = new TestMatch(def("timeline", MatchType.RAID, 2, 8), T0);
        match.join(P1, T0);
        match.join(P2, T0);
        match.setReady(P1, true);
        match.setReady(P2, true);
        if (match.phase() != MatchPhase.QUEUED) {
            helper.fail("准备后但未 tick 时应停留在 QUEUED");
            return;
        }
        match.tick(T0);
        if (match.phase() != MatchPhase.PREPARING) {
            helper.fail("人数达标且全员准备后 tick 应进入 PREPARING，实际 " + match.phase());
            return;
        }
        match.tick(T0 + 2_999L);
        if (match.phase() != MatchPhase.PREPARING) {
            helper.fail("准备期未满 3 秒不应开局，实际 " + match.phase());
            return;
        }
        long runningAt = T0 + 3_000L;
        match.tick(runningAt);
        if (match.phase() != MatchPhase.RUNNING) {
            helper.fail("准备期结束后应进入 RUNNING，实际 " + match.phase());
            return;
        }
        if (match.runningElapsedMs(runningAt) != 0L) {
            helper.fail("刚开局时已进行时长应为 0");
            return;
        }
        // 60 秒对局：差 1 毫秒不结算，到点结算。
        match.tick(runningAt + 59_999L);
        if (match.phase() != MatchPhase.RUNNING) {
            helper.fail("对局未满 60 秒不应结算，实际 " + match.phase());
            return;
        }
        long settlingAt = runningAt + 60_000L;
        match.tick(settlingAt);
        if (match.phase() != MatchPhase.SETTLING) {
            helper.fail("对局满 60 秒应进入 SETTLING，实际 " + match.phase());
            return;
        }
        match.tick(settlingAt + 4_999L);
        if (match.phase() != MatchPhase.SETTLING) {
            helper.fail("结算期未满 5 秒不应结束，实际 " + match.phase());
            return;
        }
        match.tick(settlingAt + 5_000L);
        if (match.phase() != MatchPhase.ENDED) {
            helper.fail("结算期结束后应进入 ENDED，实际 " + match.phase());
            return;
        }
        // 时间回拨：已记录的最大时间不应让计时倒退，也不应再切换阶段。
        match.tick(T0);
        if (match.phase() != MatchPhase.ENDED) {
            helper.fail("时间回拨不应把 ENDED 倒回去");
            return;
        }
        if (match.phaseChanges != 5) {
            helper.fail("阶段切换钩子应触发 5 次（QUEUED/PREPARING/RUNNING/SETTLING/ENDED），实际 "
                    + match.phaseChanges);
            return;
        }
        if (match.ticks != 8) {
            helper.fail("onTick 应每次 tick 都触发（含回拨那次），实际 " + match.ticks);
            return;
        }
        helper.succeed();
    }

    /** 剩余秒数：准备期显示整局时长、进行中向上取整、结算/结束为 0。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_seconds_left(GameTestHelper helper) {
        TestMatch match = new TestMatch(def("clock", MatchType.RAID, 1, 8), T0);
        match.join(P1, T0);
        match.setReady(P1, true);
        match.tick(T0);
        if (match.secondsLeft(T0) != 60) {
            helper.fail("准备期应显示整局时长 60，实际 " + match.secondsLeft(T0));
            return;
        }
        long runningAt = T0 + 3_000L;
        match.tick(runningAt);
        if (match.secondsLeft(runningAt) != 60) {
            helper.fail("开局瞬间剩余应为 60，实际 " + match.secondsLeft(runningAt));
            return;
        }
        long mid = runningAt + 30_000L;
        if (match.secondsLeft(mid) != 30) {
            helper.fail("进行 30 秒后剩余应为 30，实际 " + match.secondsLeft(mid));
            return;
        }
        if (match.runningElapsedMs(mid) != 30_000L) {
            helper.fail("runningElapsedMs 应为 30000，实际 " + match.runningElapsedMs(mid));
            return;
        }
        long nearEnd = runningAt + 59_500L;
        if (match.secondsLeft(nearEnd) != 1) {
            helper.fail("剩 0.5 秒应向上取整为 1，实际 " + match.secondsLeft(nearEnd));
            return;
        }
        long atEnd = runningAt + 60_000L;
        if (match.secondsLeft(atEnd) != 0) {
            helper.fail("到点应剩余 0，实际 " + match.secondsLeft(atEnd));
            return;
        }
        helper.succeed();
    }

    /** 强制结束幂等 + 重置回 IDLE 且清空玩家/计时。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_force_stop_and_reset(GameTestHelper helper) {
        TestMatch match = new TestMatch(def("stop", MatchType.RAID, 1, 4), T0);
        match.join(P1, T0);
        match.forceStop(T0 + 500L);
        if (match.phase() != MatchPhase.ENDED) {
            helper.fail("forceStop 后应为 ENDED，实际 " + match.phase());
            return;
        }
        int changes = match.phaseChanges;
        match.forceStop(T0 + 600L);
        if (match.phaseChanges != changes) {
            helper.fail("重复 forceStop 不应再次切换阶段");
            return;
        }
        match.reset(T0 + 700L);
        if (match.phase() != MatchPhase.IDLE || match.playerCount() != 0) {
            helper.fail("reset 后应为 IDLE 且无玩家");
            return;
        }
        if (match.runningElapsedMs(T0 + 800L) != 0L || match.secondsLeft(T0 + 800L) != 60) {
            helper.fail("reset 后计时状态应清空");
            return;
        }
        if (!match.join(P1, T0 + 900L)) {
            helper.fail("reset 后应可重新加入");
            return;
        }
        if (match.phase() != MatchPhase.QUEUED) {
            helper.fail("reset 后重新加入应回到 QUEUED，实际 " + match.phase());
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 快照
    // ------------------------------------------------------------------

    /** 列表条目快照字段（含 W2 预留的 min/max 值）与防御性裁剪。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_summary_snapshot(GameTestHelper helper) {
        TestMatch match = new TestMatch(def("sum", MatchType.RAID, 1, 8), T0);
        match.join(P1, T0);
        MatchSummary summary = match.currentSummary(T0);
        if (!"sum".equals(summary.id()) || summary.type() != MatchType.RAID) {
            helper.fail("快照 id/type 错误：" + summary.id() + "/" + summary.type());
            return;
        }
        if (summary.phase() != MatchPhase.QUEUED || summary.players() != 1 || summary.maxPlayers() != 8) {
            helper.fail("快照阶段/人数错误");
            return;
        }
        if (summary.secondsLeft() != 60) {
            helper.fail("快照剩余秒数错误：" + summary.secondsLeft());
            return;
        }
        if (summary.minValue() != 100L || summary.maxValue() != 900L) {
            helper.fail("快照 min/max 值应来自子类覆写");
            return;
        }
        MatchSummary clamped = match.summary(-3, -5);
        if (clamped.maxPlayers() != 0 || clamped.secondsLeft() != 0) {
            helper.fail("summary 负数入参应裁剪为 0");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 注册表
    // ------------------------------------------------------------------

    /** {@link MatchManager}：登记/排序/反查/列表快照/tickAll/注销。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_manager_registry(GameTestHelper helper) {
        MatchManager.clear();
        try {
            if (MatchManager.byId(null).isPresent() || MatchManager.byPlayer(null).isPresent()) {
                helper.fail("null 入参查询应返回 empty");
                return;
            }
            TestMatch second = new TestMatch(def("b_match", MatchType.RAID, 1, 8), T0);
            TestMatch first = new TestMatch(def("a_match", MatchType.RAID, 1, 8), T0);
            MatchManager.register(second);
            MatchManager.register(first);
            MatchManager.register(null);
            if (MatchManager.size() != 2) {
                helper.fail("登记后 size 应为 2，实际 " + MatchManager.size());
                return;
            }
            List<MatchInstance> sorted = MatchManager.instances();
            if (!"a_match".equals(sorted.get(0).id()) || !"b_match".equals(sorted.get(1).id())) {
                helper.fail("instances() 应按 id 字典序");
                return;
            }
            if (MatchManager.byId("a_match").isEmpty() || MatchManager.byId("nope").isPresent()) {
                helper.fail("byId 查询错误");
                return;
            }
            first.join(P1, T0);
            if (MatchManager.byPlayer(P1).isEmpty() || MatchManager.byPlayer(P2).isPresent()) {
                helper.fail("byPlayer 反查错误");
                return;
            }
            List<MatchSummary> summaries = MatchManager.summaries(T0);
            if (summaries.size() != 2 || !"a_match".equals(summaries.get(0).id())) {
                helper.fail("summaries 数量/排序错误");
                return;
            }
            // tickAll 应推进已就绪战局：a_match 只有 1 人且已准备 → PREPARING。
            first.setReady(P1, true);
            MatchManager.tickAll(T0);
            if (first.phase() != MatchPhase.PREPARING) {
                helper.fail("tickAll 未推进状态机，实际 " + first.phase());
                return;
            }
            MatchManager.unregister("a_match");
            MatchManager.unregister(null);
            if (MatchManager.size() != 1) {
                helper.fail("注销后 size 应为 1，实际 " + MatchManager.size());
                return;
            }
        } finally {
            MatchManager.clear();
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 匹配队列
    // ------------------------------------------------------------------

    /** {@link MatchQueue}：定义池/等待集合/canStart 的开局条件。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_queue_rules(GameTestHelper helper) {
        MatchQueue queue = new MatchQueue();
        MatchDefinition definition = def("queue_1", MatchType.RAID, 2, 8);
        queue.register(definition);
        queue.register(null);
        if (queue.definitions().size() != 1 || queue.byId("queue_1").isEmpty()) {
            helper.fail("定义池登记错误");
            return;
        }
        if (!queue.enqueue(P1) || queue.enqueue(P1) || queue.enqueue(null)) {
            helper.fail("enqueue 幂等/空值处理错误");
            return;
        }
        if (queue.waitingCount() != 1 || !queue.isWaiting(P1) || queue.isWaiting(P2)) {
            helper.fail("等待集合状态错误");
            return;
        }
        if (!queue.dequeue(P1) || queue.dequeue(P1) || queue.isWaiting(P1)) {
            helper.fail("dequeue 应幂等移除");
            return;
        }
        if (queue.canStart(null)) {
            helper.fail("null 实例不应可开局");
            return;
        }

        TestMatch match = new TestMatch(definition, T0);
        match.join(P1, T0);
        match.join(P2, T0);
        if (queue.canStart(match)) {
            helper.fail("未全员准备时不应可开局");
            return;
        }
        match.setReady(P1, true);
        match.setReady(P2, true);
        if (!queue.canStart(match)) {
            helper.fail("人数达标且全员准备应可开局");
            return;
        }
        match.leave(P2);
        if (queue.canStart(match)) {
            helper.fail("人数低于下限时不应可开局");
            return;
        }

        // teamSize=2：奇数人数不可开（无法均分队伍）。
        MatchDefinition teamDef = def("queue_team", MatchType.RAID, 2, 8, 2, 60L, true);
        TestMatch team = new TestMatch(teamDef, T0);
        team.join(P1, T0);
        team.join(P2, T0);
        team.join(P3, T0);
        team.setReady(P1, true);
        team.setReady(P2, true);
        team.setReady(P3, true);
        if (queue.canStart(team)) {
            helper.fail("3 人 / 每队 2 人不应可开局");
            return;
        }
        team.join(P4, T0);
        team.setReady(P4, true);
        if (!queue.canStart(team)) {
            helper.fail("4 人 / 每队 2 人应可开局");
            return;
        }

        // 未启用的定义永远不可开局。
        MatchDefinition disabledDef = def("queue_off", MatchType.RAID, 2, 8, 1, 60L, false);
        TestMatch disabled = new TestMatch(disabledDef, T0);
        disabled.join(P1, T0);
        disabled.join(P2, T0);
        disabled.setReady(P1, true);
        disabled.setReady(P2, true);
        if (queue.canStart(disabled)) {
            helper.fail("enabled=false 的战局不应可开局");
            return;
        }

        queue.unregister("queue_1");
        queue.unregister(null);
        if (queue.byId("queue_1").isPresent()) {
            helper.fail("unregister 后不应还能查回定义");
            return;
        }
        queue.clear();
        if (queue.definitions().size() != 0 || queue.waitingCount() != 0) {
            helper.fail("clear 后应清空定义池与等待集合");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 世界提供者
    // ------------------------------------------------------------------

    /** {@link FixedMatchWorldProvider}：无服务端/无玩家时的安全失败与生命周期钩子。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void match_world_provider_fixed(GameTestHelper helper) {
        MatchWorldProvider provider = FixedMatchWorldProvider.instance();
        if (!"fixed".equals(provider.id()) || !provider.available()) {
            helper.fail("固定世界提供者 id/available 错误");
            return;
        }
        MatchDefinition definition = def("world_1", MatchType.RAID, 1, 4);
        if (!provider.prepare(definition) || !provider.reset(definition)) {
            helper.fail("prepare/reset 合法定义应成功");
            return;
        }
        provider.release(definition);
        if (provider.prepare(null) || provider.reset(null)) {
            helper.fail("null 定义的 prepare/reset 应失败");
            return;
        }
        if (provider.teleport(null, definition) || provider.teleport(null, null)) {
            helper.fail("null 玩家/定义传送应失败，绝不能让服务端 NPE 或静默传到主世界");
            return;
        }
        // 无玩家时 teleport 只做前置校验，不可能真的传送；返回 false 即符合预期。
        if (provider.prepare(definition) != new FixedMatchWorldProvider().prepare(definition)) {
            helper.fail("固定世界实现应无状态（实例间行为一致）");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // W12：拆系统（大厅状态 / 字面量名称 / 列表包）
    // ------------------------------------------------------------------

    /** W12③：三态状态映射（未开始 / 进行中 / 已结束）与「窗口只在 RUNNING 开」。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void w12_match_status_mapping(GameTestHelper helper) {
        if (MatchStatus.of(MatchPhase.IDLE) != MatchStatus.NOT_STARTED
                || MatchStatus.of(MatchPhase.QUEUED) != MatchStatus.NOT_STARTED
                || MatchStatus.of(MatchPhase.PREPARING) != MatchStatus.NOT_STARTED) {
            helper.fail("IDLE/QUEUED/PREPARING 都应映射为「未开始」");
            return;
        }
        if (MatchStatus.of(MatchPhase.RUNNING) != MatchStatus.RUNNING) {
            helper.fail("RUNNING 应映射为「进行中」");
            return;
        }
        if (MatchStatus.of(MatchPhase.SETTLING) != MatchStatus.ENDED
                || MatchStatus.of(MatchPhase.ENDED) != MatchStatus.ENDED) {
            helper.fail("SETTLING/ENDED 都应映射为「已结束」");
            return;
        }
        // B10c：未开始 / 进行中都可加入，只有已结束不行
        // （旧断言是「只有 RUNNING 才允许加入」，那会让单人永远进不去——用户 m06735）
        for (MatchStatus status : MatchStatus.values()) {
            boolean expected = status != MatchStatus.ENDED;
            if (status.joinWindowOpen() != expected) {
                helper.fail("未开始与进行中都应允许加入、已结束不可，实际 " + status.id());
                return;
            }
        }
        // 序号是协议的一部分，必须稳定
        for (MatchStatus status : MatchStatus.values()) {
            if (MatchStatus.byOrdinal(status.ordinal()) != status
                    || MatchStatus.byId(status.id()) != status) {
                helper.fail("状态往返失败：" + status.id());
                return;
            }
        }
        if (MatchStatus.byOrdinal(-1) != MatchStatus.NOT_STARTED
                || MatchStatus.byOrdinal(99) != MatchStatus.NOT_STARTED
                || MatchStatus.byId("no_such_status") != null) {
            helper.fail("非法序号应回退未开始、未知 id 应返回 null");
            return;
        }
        helper.succeed();
    }

    /** W12④：display_name 是字面量；旧翻译键（match.* / *.name）回退 id。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void w12_literal_display_name_fallback(GameTestHelper helper) {
        // 字面量原样返回（中文/英文/空格都合法）
        if (!"废弃工厂".equals(MatchNames.displayName("废弃工厂", "factory"))) {
            helper.fail("中文字面量应原样返回");
            return;
        }
        if (!"Abandoned Site".equals(MatchNames.displayName(" Abandoned Site ", "site"))) {
            helper.fail("英文字面量应去掉首尾空白后原样返回");
            return;
        }
        // 旧翻译键一律回退 id
        String[] legacy = {
                "match.factory", "match.raid.factory.name", "match.site.name",
                "match.", "something.name"
        };
        for (String key : legacy) {
            if (!"factory".equals(MatchNames.displayName(key, "factory"))) {
                helper.fail("旧翻译键应回退 id：" + key);
                return;
            }
            if (!MatchNames.looksLikeTranslationKey(key)) {
                helper.fail("looksLikeTranslationKey 判定失败：" + key);
                return;
            }
        }
        // 空 / 空白 / null 也回退
        if (!"factory".equals(MatchNames.displayName("", "factory"))
                || !"factory".equals(MatchNames.displayName("   ", "factory"))
                || !"factory".equals(MatchNames.displayName(null, "factory"))) {
            helper.fail("空名称应回退 id（避免列表空白行）");
            return;
        }
        if (!MatchNames.looksLikeTranslationKey(null)) {
            helper.fail("null 名称应视为非法翻译键");
            return;
        }
        if (MatchNames.looksLikeTranslationKey("废弃工厂")) {
            helper.fail("普通字面量不应被误判为翻译键");
            return;
        }
        helper.succeed();
    }

    /** W12④：条目名称回退 + 大厅「可加入」只看服务端算好的 joinable。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void w12_lobby_entry_rules(GameTestHelper helper) {
        MatchLobbyEntry notStarted = MatchLobbyEntry.notStarted("factory", MatchType.RAID);
        // B10c：notStarted() 是「零值构造器」，joinable 直接给 false（它不知道上限，无法判满）。
        // 真实大厅走 MatchLobbyService.entry()，未开始 + 未满时 joinable 为 true —— 见
        // b10c_notStartedDefinitionIsJoinable。这里只断言这个构造器的原样语义。
        if (notStarted.status() != MatchStatus.NOT_STARTED
                || notStarted.running() || notStarted.ended()) {
            helper.fail("未开始条目应为 NOT_STARTED");
            return;
        }
        if (!"0/0".equals(notStarted.playersText())) {
            helper.fail("未开始条目人数文本应为 0/0，实际 " + notStarted.playersText());
            return;
        }
        MatchLobbyEntry running = new MatchLobbyEntry("factory", MatchType.RAID, "废弃工厂",
                MatchStatus.RUNNING, MatchPhase.RUNNING, 3, 8, 120, true, 0L, 20_000L);
        if (!running.running() || !running.joinable() || !"3/8".equals(running.playersText())) {
            helper.fail("进行中 + 窗口开 + 未满 才可加入");
            return;
        }
        MatchLobbyEntry ended = new MatchLobbyEntry("factory", MatchType.RAID, "废弃工厂",
                MatchStatus.ENDED, MatchPhase.ENDED, 0, 8, 0, false, 0L, 20_000L);
        if (!ended.ended() || ended.joinable()) {
            helper.fail("已结束条目不可加入");
            return;
        }
        // 名称缺省时记录本身也兜底成 id（两层保险：服务层 + 记录层）
        MatchLobbyEntry unnamed = new MatchLobbyEntry("factory", null, "  ",
                null, null, -1, -1, -1, false, -1L, -1L);
        if (!"factory".equals(unnamed.displayName()) || unnamed.type() != MatchType.RAID
                || unnamed.status() != MatchStatus.NOT_STARTED || unnamed.phase() != MatchPhase.IDLE
                || unnamed.players() != 0 || unnamed.maxPlayers() != 0 || unnamed.secondsLeft() != 0) {
            helper.fail("条目构造应兜底 null/负数");
            return;
        }
        if (!"factory".equals(MatchNames.displayName(unnamed))) {
            helper.fail("displayName(entry) 应返回条目的展示名");
            return;
        }
        helper.succeed();
    }

    /** W12③：列表包按系统分表往返（B13-A 后只剩 RAID，含空列表与不限上限）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void w12_match_list_packet_roundtrip(GameTestHelper helper) {
        List<MatchLobbyEntry> entries = List.of(
                new MatchLobbyEntry("factory", MatchType.RAID, "废弃工厂", MatchStatus.RUNNING,
                        MatchPhase.RUNNING, 3, 8, 120, true, 0L, 20_000L),
                new MatchLobbyEntry("alpha", MatchType.RAID, "alpha", MatchStatus.NOT_STARTED,
                        MatchPhase.IDLE, 0, 4, 0, false, 1_000L, Long.MAX_VALUE));
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            S2CMatchListPacket.encode(new S2CMatchListPacket(MatchType.RAID, entries), buffer);
            S2CMatchListPacket decoded = S2CMatchListPacket.decode(buffer);
            if (decoded.type != MatchType.RAID || decoded.entries.size() != 2) {
                helper.fail("RAID 列表包往返失败");
                return;
            }
            MatchLobbyEntry first = decoded.entries.get(0);
            if (!"factory".equals(first.id()) || !"废弃工厂".equals(first.displayName())
                    || first.status() != MatchStatus.RUNNING || first.phase() != MatchPhase.RUNNING
                    || first.players() != 3 || first.maxPlayers() != 8 || first.secondsLeft() != 120
                    || !first.joinable() || first.maxValue() != 20_000L) {
                helper.fail("条目字段往返不一致：" + first);
                return;
            }
            MatchLobbyEntry second = decoded.entries.get(1);
            if (second.joinable() || second.maxValue() != Long.MAX_VALUE) {
                helper.fail("不可加入条目 / 不限上限往返失败");
                return;
            }
            if (buffer.readableBytes() != 0) {
                helper.fail("列表包应恰好读完，剩余 " + buffer.readableBytes());
                return;
            }
        } finally {
            buffer.release();
        }
        // 空列表
        FriendlyByteBuf empty = new FriendlyByteBuf(Unpooled.buffer());
        try {
            S2CMatchListPacket.encode(new S2CMatchListPacket(MatchType.RAID, List.of()), empty);
            S2CMatchListPacket decoded = S2CMatchListPacket.decode(empty);
            if (decoded.type != MatchType.RAID || !decoded.entries.isEmpty()) {
                helper.fail("空列表包应能往返");
                return;
            }
        } finally {
            empty.release();
        }
        // 查询包只带系统序号
        FriendlyByteBuf query = new FriendlyByteBuf(Unpooled.buffer());
        try {
            C2SMatchListQueryPacket.encode(new C2SMatchListQueryPacket(MatchType.RAID), query);
            if (C2SMatchListQueryPacket.decode(query).type != MatchType.RAID) {
                helper.fail("查询包系统往返失败");
                return;
            }
            if (query.readableBytes() != 0) {
                helper.fail("查询包应恰好读完，剩余 " + query.readableBytes());
                return;
            }
        } finally {
            query.release();
        }
        if (new C2SMatchListQueryPacket().type != MatchType.RAID) {
            helper.fail("查询包默认系统应为 RAID（兼容旧调用点）");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // W23-perf：注册表排序快照缓存
    // ------------------------------------------------------------------

    /**
     * {@link MatchManager#instances()} 必须复用排序快照，而不是每 tick 每调用点重新排序分配。
     *
     * <p>契约：稳态下（登记表未变）连续调用返回<b>同一个</b>不可变快照实例、重建计数只加 1；
     * 登记 / 注销任何实例都必须让快照失效并重建一次。排序语义（按 id 字典序）逐字不变。</p>
     *
     * <p>红测试说明：{@link MatchManager#snapshotRebuilds()} 由后续生产代码卡提供，
     * 当前编译会报「找不到符号」——这是本卡（先写测试）的预期状态。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void match_instances_snapshot_cache(GameTestHelper helper) {
        MatchManager.clear();
        try {
            TestMatch a = new TestMatch(def("a_match", MatchType.RAID, 1, 8), T0);
            TestMatch b = new TestMatch(def("b_match", MatchType.RAID, 1, 8), T0);
            MatchManager.register(b);
            MatchManager.register(a);
            long base = MatchManager.snapshotRebuilds();
            List<MatchInstance> first = MatchManager.instances();
            List<MatchInstance> second = MatchManager.instances();
            List<MatchInstance> third = MatchManager.instances();
            if (MatchManager.snapshotRebuilds() - base != 1L) {
                helper.fail("instances() 应复用排序快照，重建次数应只加 1，实际 "
                        + (MatchManager.snapshotRebuilds() - base));
                return;
            }
            if (first != second || second != third) {
                helper.fail("instances() 稳态下应返回同一个快照实例");
                return;
            }
            if (!"a_match".equals(first.get(0).id()) || !"b_match".equals(first.get(1).id())) {
                helper.fail("快照仍须按 id 字典序，实际 " + first.get(0).id() + "/" + first.get(1).id());
                return;
            }
            // 登记表变更必须让快照失效
            long afterRegister = MatchManager.snapshotRebuilds();
            MatchManager.register(new TestMatch(def("c_match", MatchType.RAID, 1, 8), T0));
            List<MatchInstance> changed = MatchManager.instances();
            if (MatchManager.snapshotRebuilds() - afterRegister != 1L) {
                helper.fail("登记新实例后快照必须失效重建");
                return;
            }
            if (changed.size() != 3 || !"c_match".equals(changed.get(2).id())) {
                helper.fail("新实例应出现在快照末尾，实际 size=" + changed.size());
                return;
            }
            // 注销也必须失效
            MatchManager.unregister("a_match");
            if (MatchManager.instances().size() != 2) {
                helper.fail("注销后快照应只剩 2 条");
                return;
            }
        } finally {
            MatchManager.clear();
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 异常断言工具
    // ------------------------------------------------------------------

    /** @return 执行 {@code action} 是否抛出 {@link IllegalArgumentException}。 */
    private static boolean throwsOn(Runnable action) {
        try {
            action.run();
            return false;
        } catch (IllegalArgumentException expected) {
            return true;
        }
    }
}
