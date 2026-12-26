package com.deltanexus.system.test;

import com.deltanexus.system.client.extract.ClientExtractState;
import com.deltanexus.system.client.hud.DnHudConfig;
import com.deltanexus.system.extract.ExtractLeverProgress;
import com.deltanexus.system.extract.ExtractNames;
import com.deltanexus.system.extract.ExtractPoint;
import com.deltanexus.system.extract.ExtractService;
import com.deltanexus.system.extract.ExtractSettlement;
import com.deltanexus.system.extract.ExtractTimer;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidInventoryService;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.network.packet.S2CExtractionStatesPacket;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.UUID;

/**
 * 撤离点运行时（W3-B）回归测试。
 *
 * <p>覆盖：{@link ExtractTimer} 全状态机（纯逻辑，无需世界）、{@link RaidInventoryService} 战利品差分
 * 与背包快照（{@link #makeTestPlayer} 直接构造、不走登录流程）、{@link ExtractSettlement} 失败路径、
 * {@link ExtractService} 需求摘要格式与静态状态清理。</p>
 *
 * <p>为什么不用 {@code GameTestHelper#makeMockServerPlayerInLevel()}：该 API 会触发一次真实登录，
 * 而登录事件里的同步包（世界规则 / 网格几何 / UI 白名单等）会往 mock 连接的 {@code channel()}
 * 发包，mock 连接没有真实 channel → {@code Connection.channel()==null} 的 NPE，导致
 * 测试在「创建玩家」这一步就失败。</p>
 */
public class ExtractServiceTests {

    /** 统一基准时间，避免测试依赖真实时钟。 */
    private static final long T0 = 1_000_000L;

    public static void register() {
        GameTestRegistry.register(ExtractServiceTests.class);
    }

    // ------------------------------------------------------------------
    // ExtractTimer：纯逻辑状态机
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_timer_warmup_flow(GameTestHelper helper) {
        ExtractTimer.State state = ExtractTimer.advance(null, T0, 3000L, 5000L, true, true);
        if (state.phase() != ExtractTimer.Phase.WAITING_WARMUP) {
            helper.fail("首次进入应为 WAITING_WARMUP，实际 " + state.phase());
            return;
        }
        state = ExtractTimer.advance(state, T0 + 2999L, 3000L, 5000L, true, true);
        if (state.phase() != ExtractTimer.Phase.WAITING_WARMUP) {
            helper.fail("warmup 未满不应进入下一阶段，实际 " + state.phase());
            return;
        }
        state = ExtractTimer.advance(state, T0 + 3000L, 3000L, 5000L, true, true);
        if (state.phase() != ExtractTimer.Phase.COUNTING) {
            helper.fail("warmup 满且需求满足应进入 COUNTING，实际 " + state.phase());
            return;
        }
        state = ExtractTimer.advance(state, T0 + 7999L, 3000L, 5000L, true, true);
        if (state.phase() != ExtractTimer.Phase.COUNTING) {
            helper.fail("stay 未满不应完成，实际 " + state.phase());
            return;
        }
        state = ExtractTimer.advance(state, T0 + 8000L, 3000L, 5000L, true, true);
        if (state.phase() != ExtractTimer.Phase.DONE) {
            helper.fail("warmup+stay 满应完成，实际 " + state.phase());
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_timer_waits_for_requirement(GameTestHelper helper) {
        ExtractTimer.State state = ExtractTimer.advance(null, T0, 0L, 5000L, true, false);
        if (state.phase() != ExtractTimer.Phase.WAITING_REQUIREMENT) {
            helper.fail("warmup=0 且需求不满足应停 WAITING_REQUIREMENT，实际 " + state.phase());
            return;
        }
        state = ExtractTimer.advance(state, T0 + 1000L, 0L, 5000L, true, true);
        if (state.phase() != ExtractTimer.Phase.COUNTING) {
            helper.fail("需求满足后应开始 COUNTING，实际 " + state.phase());
            return;
        }
        state = ExtractTimer.advance(state, T0 + 5999L, 0L, 5000L, true, true);
        if (state.phase() != ExtractTimer.Phase.COUNTING) {
            helper.fail("stay 未满不应完成，实际 " + state.phase());
            return;
        }
        state = ExtractTimer.advance(state, T0 + 6000L, 0L, 5000L, true, true);
        if (state.phase() != ExtractTimer.Phase.DONE) {
            helper.fail("连续停留满应完成，实际 " + state.phase());
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_timer_leave_resets(GameTestHelper helper) {
        ExtractTimer.State state = ExtractTimer.advance(null, T0, 0L, 5000L, true, true);
        state = ExtractTimer.advance(state, T0 + 2000L, 0L, 5000L, true, true);
        if (state.phase() != ExtractTimer.Phase.COUNTING) {
            helper.fail("应处于 COUNTING，实际 " + state.phase());
            return;
        }
        // 离开区域：连续停留清零，回到 warmup（warmup=0 且需求满足会立刻重新 COUNTING）
        ExtractTimer.State left = ExtractTimer.advance(state, T0 + 2500L, 0L, 5000L, false, true);
        if (left.phase() != ExtractTimer.Phase.WAITING_WARMUP) {
            helper.fail("离开区域应回到 WAITING_WARMUP，实际 " + left.phase());
            return;
        }
        // 重新进入后必须重新计满 stay，不能沿用离开前的时间
        left = ExtractTimer.advance(left, T0 + 3000L, 0L, 5000L, true, true);
        if (left.phase() != ExtractTimer.Phase.COUNTING) {
            helper.fail("重新进入应重新 COUNTING，实际 " + left.phase());
            return;
        }
        left = ExtractTimer.advance(left, T0 + 7999L, 0L, 5000L, true, true);
        if (left.phase() != ExtractTimer.Phase.COUNTING) {
            helper.fail("离开再进入后不能复用旧计时，实际 " + left.phase());
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_timer_requirement_loss_resets(GameTestHelper helper) {
        ExtractTimer.State state = ExtractTimer.advance(null, T0, 0L, 5000L, true, true);
        state = ExtractTimer.advance(state, T0 + 4000L, 0L, 5000L, true, true);
        if (state.phase() != ExtractTimer.Phase.COUNTING) {
            helper.fail("应处于 COUNTING，实际 " + state.phase());
            return;
        }
        ExtractTimer.State lost = ExtractTimer.advance(state, T0 + 4500L, 0L, 5000L, true, false);
        if (lost.phase() != ExtractTimer.Phase.WAITING_REQUIREMENT) {
            helper.fail("需求丢失应回到 WAITING_REQUIREMENT，实际 " + lost.phase());
            return;
        }
        ExtractTimer.State again = ExtractTimer.advance(lost, T0 + 4600L, 0L, 5000L, true, true);
        if (again.phase() != ExtractTimer.Phase.COUNTING) {
            helper.fail("需求恢复应重新 COUNTING，实际 " + again.phase());
            return;
        }
        again = ExtractTimer.advance(again, T0 + 9599L, 0L, 5000L, true, true);
        if (again.phase() != ExtractTimer.Phase.COUNTING) {
            helper.fail("需求丢失后不能复用旧停留计时，实际 " + again.phase());
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_timer_done_is_terminal(GameTestHelper helper) {
        ExtractTimer.State state = ExtractTimer.advance(null, T0, 0L, 1000L, true, true);
        state = ExtractTimer.advance(state, T0 + 1000L, 0L, 1000L, true, true);
        if (!state.done()) {
            helper.fail("应已完成，实际 " + state.phase());
            return;
        }
        ExtractTimer.State after = ExtractTimer.advance(state, T0 + 9999L, 0L, 1000L, false, false);
        if (after.phase() != ExtractTimer.Phase.DONE) {
            helper.fail("DONE 应不可逆，实际 " + after.phase());
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_timer_seconds_left(GameTestHelper helper) {
        ExtractTimer.State warmup = ExtractTimer.advance(null, T0, 5000L, 5000L, true, false);
        int warmupLeft = ExtractTimer.secondsLeft(warmup, T0 + 2000L, 5000L, 5000L);
        if (warmupLeft != 3) {
            helper.fail("warmup 剩余应为 3 秒，实际 " + warmupLeft);
            return;
        }
        ExtractTimer.State counting = ExtractTimer.advance(warmup, T0 + 5000L, 5000L, 5000L, true, true);
        int stayLeft = ExtractTimer.secondsLeft(counting, T0 + 8000L, 5000L, 5000L);
        if (stayLeft != 2) {
            helper.fail("stay 剩余应为 2 秒，实际 " + stayLeft);
            return;
        }
        int lastSecond = ExtractTimer.secondsLeft(counting, T0 + 9999L, 5000L, 5000L);
        if (lastSecond != 1) {
            helper.fail("剩 1ms 也应显示 1 秒（向上取整），实际 " + lastSecond);
            return;
        }
        if (ExtractTimer.secondsLeft(null, T0, 5000L) != 0) {
            helper.fail("null 状态剩余秒数应为 0");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // RaidInventoryService：战利品差分与背包快照
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_inventory_diff_rules(GameTestHelper helper) {
        ItemStack diamond3 = new ItemStack(Items.DIAMOND, 3);
        ItemStack diamond5 = new ItemStack(Items.DIAMOND, 5);
        ItemStack iron = new ItemStack(Items.IRON_INGOT, 2);
        // 快照为空 = 全部算战利品
        List<ItemStack> all = RaidInventoryService.diff(List.of(diamond3, iron), List.of());
        if (all.size() != 2) {
            helper.fail("空快照应全部算战利品，实际 " + all.size() + " 项");
            return;
        }
        // 同物品计数差：快照 3 个、当前 5 个 -> 增量 2 个
        List<ItemStack> delta = RaidInventoryService.diff(List.of(diamond5), List.of(diamond3));
        if (delta.size() != 1 || delta.get(0).getCount() != 2) {
            helper.fail("计数差应为 2 个钻石，实际 " + describe(delta));
            return;
        }
        // 当前少于快照：没有增量
        if (!RaidInventoryService.diff(List.of(diamond3), List.of(diamond5)).isEmpty()) {
            helper.fail("当前少于快照不应产生战利品");
            return;
        }
        // 同物品不同 NBT 视为不同物品
        ItemStack tagged = new ItemStack(Items.DIAMOND, 1);
        tagged.getOrCreateTag().putString("dn_test", "1");
        List<ItemStack> taggedDelta = RaidInventoryService.diff(List.of(tagged), List.of(new ItemStack(Items.DIAMOND, 1)));
        if (taggedDelta.size() != 1) {
            helper.fail("不同 NBT 的同类物品应分别计数，实际 " + describe(taggedDelta));
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raid_inventory_snapshot_with_mock_player(GameTestHelper helper) {
        RaidInventoryService.clearForTests();
        try {
            ServerPlayer player = makeTestPlayer(helper);
            player.getInventory().clearContent();
            RaidInventoryService.snapshotOnJoin(player);
            if (!RaidInventoryService.hasSnapshot(player.getUUID())) {
                helper.fail("进局后应有背包快照");
                return;
            }
            // 快照是副本：之后往背包加物品应只出现在 lootDelta 里
            player.getInventory().add(new ItemStack(Items.DIAMOND, 3));
            List<ItemStack> delta = RaidInventoryService.lootDelta(player);
            if (delta.size() != 1 || delta.get(0).getCount() != 3) {
                helper.fail("战利品增量应为 3 个钻石，实际 " + describe(delta));
                return;
            }
            // 再次快照不覆盖：已存在的进局基线优先，刚捡到的 3 个钻石仍算战利品
            RaidInventoryService.snapshotOnJoin(player);
            List<ItemStack> afterResnapshot = RaidInventoryService.lootDelta(player);
            if (afterResnapshot.size() != 1 || afterResnapshot.get(0).getCount() != 3) {
                helper.fail("重复快照不应覆盖进局基线，战利品增量应仍为 3 个钻石，实际 "
                        + describe(afterResnapshot));
                return;
            }
            RaidInventoryService.clear(player.getUUID());
            if (RaidInventoryService.hasSnapshot(player.getUUID())) {
                helper.fail("clear 后不应再有快照");
                return;
            }
            if (RaidInventoryService.lootDelta(player).size() != 1) {
                helper.fail("快照清空后当前物品应全部算战利品");
                return;
            }
            helper.succeed();
        } finally {
            RaidInventoryService.clearForTests();
        }
    }

    // ------------------------------------------------------------------
    // ExtractSettlement：防御性失败路径
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_settlement_rejects_null(GameTestHelper helper) {
        ExtractSettlement.Result result = ExtractSettlement.settle(null, null, null, null);
        if (result.success() || !ExtractSettlement.LANG_FAIL_NOT_IN_MATCH.equals(result.reasonKey())) {
            helper.fail("空参数结算应返回 not_in_match，实际 success=" + result.success()
                    + " reason=" + result.reasonKey());
            return;
        }
        ExtractPoint point = buildingPoint();
        ServerPlayer player = makeTestPlayer(helper);
        ExtractSettlement.Result nullInstance = ExtractSettlement.settle(
                helper.getLevel().getServer(), player, null, point);
        if (nullInstance.success() || nullInstance.lootValue() != 0L) {
            helper.fail("空战局结算应失败且战利品价值为 0");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_settlement_rejects_non_participant(GameTestHelper helper) {
        ExtractPoint point = buildingPoint();
        RaidDefinition definition = RaidDefinition.factoryDefault("test_raid", true);
        RaidMatchInstance instance = new RaidMatchInstance(definition, T0);
        ServerPlayer player = makeTestPlayer(helper);
        ExtractSettlement.Result result = ExtractSettlement.settle(
                helper.getLevel().getServer(), player, instance, point);
        if (result.success()) {
            helper.fail("不在战局的玩家不应能撤离");
            return;
        }
        if (!ExtractSettlement.LANG_FAIL_NOT_IN_MATCH.equals(result.reasonKey())) {
            helper.fail("不在战局应返回 not_in_match，实际 " + result.reasonKey());
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // ExtractService：需求摘要 / 静态状态
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_requirement_summary_format(GameTestHelper helper) {
        ExtractPoint none = buildingPoint();
        if (none == null) {
            helper.fail("默认撤离点 JSON 解析失败（ExtractPoint.fromJson 返回 null）");
            return;
        }
        ExtractService.clearForTests();
        try {
            String noneSummary = ExtractService.requirementSummary(null, none);
            if (!ExtractService.LANG_NEED_NONE.equals(noneSummary)) {
                helper.fail("无需求应返回 " + ExtractService.LANG_NEED_NONE + "，实际 " + noneSummary);
                return;
            }
            if (!ExtractService.LANG_NEED_NONE.equals(ExtractService.requirementSummary(null, null))) {
                helper.fail("null 点位应返回无需求摘要");
                return;
            }
            ExtractPoint itemPoint = itemPoint();
            if (itemPoint == null) {
                helper.fail("物品需求撤离点 JSON 解析失败");
                return;
            }
            String itemSummary = ExtractService.requirementSummary(null, itemPoint);
            if (!itemSummary.startsWith(ExtractService.LANG_NEED_ITEMS)) {
                helper.fail("物品需求摘要应以 " + ExtractService.LANG_NEED_ITEMS + " 开头，实际 " + itemSummary);
                return;
            }
            if (!itemSummary.contains("minecraft:diamond=3")) {
                helper.fail("物品需求摘要应包含 minecraft:diamond=3，实际 " + itemSummary);
                return;
            }
            // 拉闸标记
            if (ExtractService.isLeverOpen("m1", "gate")) {
                helper.fail("未 openLevers 前不应视为已开启");
                return;
            }
            ExtractService.openLevers("m1", "gate");
            if (!ExtractService.isLeverOpen("m1", "gate")) {
                helper.fail("openLevers 后应视为已开启");
                return;
            }
            if (ExtractService.isLeverOpen(null, "gate") || ExtractService.isLeverOpen("m1", null)) {
                helper.fail("null 参数不应视为已开启");
                return;
            }
            helper.succeed();
        } finally {
            ExtractService.clearForTests();
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_service_tick_without_matches(GameTestHelper helper) {
        ExtractService.clearForTests();
        try {
            ExtractService.tick(helper.getLevel().getServer(), T0);
            if (ExtractService.trackedCount() != 0) {
                helper.fail("没有 RUNNING 战局时不应有追踪项，实际 " + ExtractService.trackedCount());
                return;
            }
            if (!ExtractService.statesFor(null).isEmpty()) {
                helper.fail("null 玩家的撤离点状态应为空");
                return;
            }
            ServerPlayer player = makeTestPlayer(helper);
            if (!ExtractService.statesFor(player).isEmpty()) {
                helper.fail("不在战局的玩家撤离点状态应为空");
                return;
            }
            ExtractService.invalidateAll();
            if (ExtractService.trackedCount() != 0) {
                helper.fail("invalidateAll 后追踪表应为空");
                return;
            }
            helper.succeed();
        } finally {
            ExtractService.clearForTests();
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_lever_progress_dedup_and_permanent(GameTestHelper helper) {
        ExtractLeverProgress.clearAll();
        ExtractService.clearForTests();
        try {
            if (ExtractLeverProgress.satisfied(0, 3, true, 0)) {
                helper.fail("0/3 且 needAll 不应满足");
                return;
            }
            int afterFirst = ExtractLeverProgress.trigger("raid_x", "gate", "lever_a");
            int afterRepeat = ExtractLeverProgress.trigger("raid_x", "gate", "lever_a");
            if (afterFirst != 1 || afterRepeat != 1) {
                helper.fail("同一点位重复触发应只计一次，实际 " + afterFirst + "/" + afterRepeat);
                return;
            }
            if (!ExtractLeverProgress.satisfied(afterRepeat, 1, true, 0)) {
                helper.fail("1/1 且 needAll 应满足");
                return;
            }
            // 需求满足后「关回去」不回退：清进度不影响已 openLevers 的开启状态
            ExtractService.openLevers("raid_x", "gate");
            ExtractLeverProgress.clearRaid("raid_x");
            if (!ExtractService.isLeverOpen("raid_x", "gate")) {
                helper.fail("清进度不应回退 openLevers 的永久开启状态");
                return;
            }
            ExtractService.clearLeversForRaid("raid_x");
            if (ExtractService.isLeverOpen("raid_x", "gate")) {
                helper.fail("clearLeversForRaid 后应清掉开启状态");
                return;
            }
            if (ExtractLeverProgress.count("raid_x", "gate") != 0) {
                helper.fail("clearRaid 后进度应为 0");
                return;
            }
            helper.succeed();
        } finally {
            ExtractService.clearForTests();
            ExtractLeverProgress.clearAll();
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_point_display_name_is_literal(GameTestHelper helper) {
        ExtractPoint point = ExtractPoint.factoryDefault("gate_a");
        if (point == null) {
            helper.fail("默认撤离点 JSON 解析失败");
            return;
        }
        if (!"gate_a".equals(point.displayNameKey()) || !"gate_a".equals(point.displayName())) {
            helper.fail("display_name 缺省应为字面量 id，实际 " + point.displayNameKey());
            return;
        }
        if (!"gate_a".equals(ExtractNames.resolve("match.extract.gate_a", "gate_a"))) {
            helper.fail("旧翻译键应回退为 id，实际 " + ExtractNames.resolve("match.extract.gate_a", "gate_a"));
            return;
        }
        if (!"军械库".equals(ExtractNames.resolve("军械库", "gate_a"))) {
            helper.fail("字面量应原样返回");
            return;
        }
        String written = ExtractPoint.factoryDefault("gate_a").toJson().get("display_name").getAsString();
        if (!"gate_a".equals(written)) {
            helper.fail("toJson 应写回字面量，实际 " + written);
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // W15 D4：队伍专属撤离点（RaidDefinition.allowedExtractPoints 纯逻辑）
    // ------------------------------------------------------------------

    /**
     * {@code allowedExtractPoints} 语义：全局点对所有队伍开放、队伍专属点只追加给该队、未配置队伍只有全局点；
     * 非法结构/空白/重复一律兜底不抛异常。
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_team_allowed_points(GameTestHelper helper) {
        JsonObject json = new JsonObject();
        json.addProperty("id", "team-exits");
        JsonArray global = new JsonArray();
        global.add("global_gate");
        global.add("shared_gate");
        json.add("extract_points", global);
        JsonObject teams = new JsonObject();
        JsonArray teamOne = new JsonArray();
        teamOne.add("shared_gate");
        teamOne.add(" vip_gate ");
        teamOne.add("vip_gate");
        teams.add("Team-1", teamOne);
        JsonArray teamTwo = new JsonArray();
        teamTwo.add("");
        teamTwo.add("south_gate");
        teams.add("team-2", teamTwo);
        json.add("team_extract_points", teams);

        RaidDefinition def = RaidDefinition.fromJson(json);
        if (def == null) {
            helper.fail("战局定义应能解析成功");
            return;
        }
        if (!def.teamExtractPoints().containsKey("team-1")) {
            helper.fail("队伍 id 应归一化为小写键，实际 " + def.teamExtractPoints().keySet());
            return;
        }
        if (!def.teamExtractPoints().get("team-1").equals(List.of("shared_gate", "vip_gate"))) {
            helper.fail("点 id 应去空白/去空串/去重且保序，实际 " + def.teamExtractPoints().get("team-1"));
            return;
        }
        if (!def.allowedExtractPoints("team-1").equals(List.of("global_gate", "shared_gate", "vip_gate"))) {
            helper.fail("team-1 可用点应为全局 + 专属（去重保序），实际 " + def.allowedExtractPoints("team-1"));
            return;
        }
        if (!def.allowedExtractPoints("TEAM-2").equals(List.of("global_gate", "shared_gate", "south_gate"))) {
            helper.fail("teamId 应大小写不敏感，实际 " + def.allowedExtractPoints("TEAM-2"));
            return;
        }
        if (!def.allowedExtractPoints("team-9").equals(def.extractPoints())) {
            helper.fail("未配置队伍应只有全局点，实际 " + def.allowedExtractPoints("team-9"));
            return;
        }
        if (!def.allowedExtractPoints(null).equals(def.extractPoints())
                || !def.allowedExtractPoints("   ").equals(def.extractPoints())) {
            helper.fail("未分队（null/空白 teamId）应只有全局点");
            return;
        }

        // 结构非法：字段不是对象 / 成员值不是数组 → 兜底空表，不抛异常
        JsonObject malformed = new JsonObject();
        malformed.addProperty("id", "bad-teams");
        malformed.add("team_extract_points", new JsonArray());
        RaidDefinition bad = RaidDefinition.fromJson(malformed);
        if (bad == null) {
            helper.fail("非对象的 team_extract_points 不应导致解析失败");
            return;
        }
        if (!bad.teamExtractPoints().isEmpty()) {
            helper.fail("非对象的 team_extract_points 应被忽略，实际 " + bad.teamExtractPoints());
            return;
        }
        JsonObject notArray = new JsonObject();
        notArray.addProperty("id", "bad-member");
        JsonObject memberTeams = new JsonObject();
        memberTeams.addProperty("team-1", "not_an_array");
        notArray.add("team_extract_points", memberTeams);
        RaidDefinition noArr = RaidDefinition.fromJson(notArray);
        if (noArr == null || !noArr.teamExtractPoints().isEmpty()) {
            helper.fail("成员值不是数组时应被忽略，实际 " + (noArr == null ? "null" : noArr.teamExtractPoints()));
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // W23-perf：allowedExtractPoints 按队伍预计算缓存
    // ------------------------------------------------------------------

    /**
     * {@code allowedExtractPoints(teamId)} 必须返回<b>按队伍预计算并缓存</b>的不可变列表。
     *
     * <p>契约：同一 teamId（大小写不敏感）多次调用返回同一实例；未配置队伍 / null / 空白一律
     * 直接返回 {@code extractPoints()} 那个实例本身。语义（全局在前、专属追加、去重保序）不变。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_team_allowed_points_cached(GameTestHelper helper) {
        JsonObject json = new JsonObject();
        json.addProperty("id", "cached_gates");
        JsonArray global = new JsonArray();
        global.add("global_gate");
        global.add("shared_gate");
        json.add("extract_points", global);
        JsonObject teams = new JsonObject();
        JsonArray teamOne = new JsonArray();
        teamOne.add("shared_gate");
        teamOne.add(" vip_gate ");
        teamOne.add("vip_gate");
        teams.add("Team-1", teamOne);
        json.add("team_extract_points", teams);
        RaidDefinition def = RaidDefinition.fromJson(json);
        if (def == null) {
            helper.fail("战局定义不应解析失败");
            return;
        }
        List<String> first = def.allowedExtractPoints("team-1");
        List<String> second = def.allowedExtractPoints("TEAM-1");
        if (!first.equals(List.of("global_gate", "shared_gate", "vip_gate"))) {
            helper.fail("team-1 可用点应为全局 + 专属（去重保序），实际 " + first);
            return;
        }
        if (first != second) {
            helper.fail("同一队伍多次调用应复用缓存实例（避免每 tick 每玩家重建）");
            return;
        }
        if (def.allowedExtractPoints("team-9") != def.extractPoints()
                || def.allowedExtractPoints(null) != def.extractPoints()
                || def.allowedExtractPoints("   ") != def.extractPoints()) {
            helper.fail("未配置队伍 / null / 空白必须直接返回全局 extractPoints 实例");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // B8-4：撤离点坐标下发与 HUD 距离/方向
    // ------------------------------------------------------------------

    /**
     * 服务端 {@link ExtractService#centerOf} 必须给出「范围中心」。
     *
     * <p>HUD 的距离与箭头全靠这个点。box 取 AABB 六轴中点、cylinder 取圆心 + 高度一半；
     * 形状缺失时回落原点而不是抛异常（坏配置不该让整个 HUD 消失）。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_center_of_shapes(GameTestHelper helper) {
        double[] box = ExtractService.centerOf(buildingPoint());
        if (Math.abs(box[0] - 5.0D) > 1e-6 || Math.abs(box[1] - 5.0D) > 1e-6
                || Math.abs(box[2] - 5.0D) > 1e-6) {
            helper.fail("box 中心应为 (5,5,5)，实际 (" + box[0] + "," + box[1] + "," + box[2] + ")");
            return;
        }
        JsonObject json = new JsonObject();
        json.addProperty("display_name", "柱形点");
        json.addProperty("dimension", "minecraft:overworld");
        json.addProperty("shape", "cylinder");
        JsonObject cylinder = new JsonObject();
        cylinder.addProperty("x", 100.0D);
        cylinder.addProperty("y", 64.0D);
        cylinder.addProperty("z", -20.0D);
        cylinder.addProperty("radius", 8.0D);
        cylinder.addProperty("height", 10.0D);
        json.add("cylinder", cylinder);
        json.addProperty("enabled", true);
        ExtractPoint round = ExtractPoint.fromJson("round_gate", json);
        if (round == null) {
            helper.fail("圆柱撤离点不应解析失败");
            return;
        }
        double[] cyl = ExtractService.centerOf(round);
        if (Math.abs(cyl[0] - 100.0D) > 1e-6 || Math.abs(cyl[1] - 69.0D) > 1e-6
                || Math.abs(cyl[2] + 20.0D) > 1e-6) {
            helper.fail("cylinder 中心应为 (100,69,-20)，实际 (" + cyl[0] + "," + cyl[1] + "," + cyl[2] + ")");
            return;
        }
        double[] none = ExtractService.centerOf(null);
        if (none[0] != 0.0D || none[1] != 0.0D || none[2] != 0.0D) {
            helper.fail("null 应回落原点，实际 (" + none[0] + "," + none[1] + "," + none[2] + ")");
            return;
        }
        helper.succeed();
    }

    /**
     * 状态包必须完整往返 9 个字段，且 NaN 坐标被归一成 0。
     *
     * <p>NaN 若原样下发，客户端算 {@code sqrt(NaN)} 得到 NaN，再取模画箭头会越界崩客户端——
     * 这是「配置里手写了个坏坐标」时的第一道防线。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_states_packet_round_trips_coordinates(GameTestHelper helper) {
        List<S2CExtractionStatesPacket.Entry> entries = List.of(
                new S2CExtractionStatesPacket.Entry("gate_a", "军械库", 2, "msg.dn.extract.need.none",
                        42, 12.5D, 70.0D, -8.25D, "minecraft:overworld"),
                new S2CExtractionStatesPacket.Entry("gate_b", "gate_b", 0, "",
                        0, Double.NaN, Double.POSITIVE_INFINITY, 0.0D, ""));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            S2CExtractionStatesPacket.encode(new S2CExtractionStatesPacket(entries), buf);
            S2CExtractionStatesPacket decoded = S2CExtractionStatesPacket.decode(buf);
            if (decoded.entries.size() != 2) {
                helper.fail("往返后条目数应为 2，实际 " + decoded.entries.size());
                return;
            }
            S2CExtractionStatesPacket.Entry first = decoded.entries.get(0);
            if (!"gate_a".equals(first.pointId()) || !"军械库".equals(first.displayNameKey())
                    || first.phaseOrdinal() != 2 || first.secondsRemaining() != 42) {
                helper.fail("首个条目的文本/阶段字段往返不一致：" + first);
                return;
            }
            if (Math.abs(first.centerX() - 12.5D) > 1e-9 || Math.abs(first.centerY() - 70.0D) > 1e-9
                    || Math.abs(first.centerZ() + 8.25D) > 1e-9
                    || !"minecraft:overworld".equals(first.dimension())) {
                helper.fail("坐标/维度往返不一致：" + first);
                return;
            }
            S2CExtractionStatesPacket.Entry second = decoded.entries.get(1);
            if (second.centerX() != 0.0D || second.centerY() != 0.0D) {
                helper.fail("NaN / 无穷大坐标应归一成 0，实际 (" + second.centerX() + "," + second.centerY() + ")");
                return;
            }
            if (buf.readableBytes() != 0) {
                helper.fail("解码后不应有剩余字节，剩余 " + buf.readableBytes());
                return;
            }
        } finally {
            buf.release();
        }
        helper.succeed();
    }

    /**
     * B11（用户 m08885 第 6 条）：几何分量与可用标志必须完整往返，NaN 同样归一成 0。
     *
     * <p>为什么要单独一例：{@code shape} / {@code usable} / {@code g0..g5} 是后加的八个字段，
     * 编解码任一侧漏一个都会让客户端画不出范围框（几何全 0 时 {@code hasGeometry()} 为 false，
     * 界面表现是「什么都没发生」，最难查）。这里把三种形态都过一遍：</p>
     * <ul>
     *   <li>box：六个分量全部保留，{@code hasGeometry()} 为 true；</li>
     *   <li>cylinder：半径/高度保留，{@code g5} 恒 0；</li>
     *   <li>坏几何（NaN 半径）：归一成 0 后 {@code hasGeometry()} 必须为 false，不许画出退化圆。</li>
     * </ul>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_states_packet_round_trips_geometry(GameTestHelper helper) {
        List<S2CExtractionStatesPacket.Entry> entries = List.of(
                new S2CExtractionStatesPacket.Entry("box_pt", "box_pt", 2, "", 10,
                        5.0D, 64.0D, 5.0D, "minecraft:overworld",
                        "box", true, 0.0D, 60.0D, 0.0D, 10.0D, 70.0D, 10.0D),
                new S2CExtractionStatesPacket.Entry("cyl_pt", "cyl_pt", 1, "need lever", -1,
                        100.0D, 70.0D, 100.0D, "minecraft:overworld",
                        "cylinder", false, 100.0D, 70.0D, 100.0D, 6.5D, 4.0D, 0.0D),
                new S2CExtractionStatesPacket.Entry("bad_pt", "bad_pt", 0, "", 0,
                        0.0D, 0.0D, 0.0D, "", "cylinder", true,
                        Double.NaN, 0.0D, 0.0D, Double.NaN, 0.0D, 0.0D));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            S2CExtractionStatesPacket.encode(new S2CExtractionStatesPacket(entries), buf);
            S2CExtractionStatesPacket decoded = S2CExtractionStatesPacket.decode(buf);
            if (decoded.entries.size() != 3) {
                helper.fail("往返后条目数应为 3，实际 " + decoded.entries.size());
                return;
            }
            S2CExtractionStatesPacket.Entry box = decoded.entries.get(0);
            if (!box.boxShape() || !box.usable() || !box.hasGeometry()) {
                helper.fail("box 条目的形状/可用/几何标志不对：" + box);
                return;
            }
            if (Math.abs(box.g0()) > 1e-9 || Math.abs(box.g1() - 60.0D) > 1e-9
                    || Math.abs(box.g3() - 10.0D) > 1e-9 || Math.abs(box.g4() - 70.0D) > 1e-9
                    || Math.abs(box.g5() - 10.0D) > 1e-9) {
                helper.fail("box 六个几何分量往返不一致：" + box);
                return;
            }
            S2CExtractionStatesPacket.Entry cyl = decoded.entries.get(1);
            if (!cyl.cylinderShape() || cyl.usable() || !cyl.hasGeometry()) {
                helper.fail("cylinder 条目的形状/可用/几何标志不对：" + cyl);
                return;
            }
            if (Math.abs(cyl.g0() - 100.0D) > 1e-9 || Math.abs(cyl.g1() - 70.0D) > 1e-9
                    || Math.abs(cyl.g2() - 100.0D) > 1e-9 || Math.abs(cyl.g3() - 6.5D) > 1e-9
                    || Math.abs(cyl.g4() - 4.0D) > 1e-9 || Math.abs(cyl.g5()) > 1e-9) {
                helper.fail("cylinder 几何分量往返不一致（g5 必须恒 0）：" + cyl);
                return;
            }
            S2CExtractionStatesPacket.Entry bad = decoded.entries.get(2);
            if (bad.g0() != 0.0D || bad.g3() != 0.0D) {
                helper.fail("NaN 几何分量应归一成 0，实际 (" + bad.g0() + "," + bad.g3() + ")");
                return;
            }
            if (bad.hasGeometry()) {
                helper.fail("半径为 0 的圆柱不应被判成有几何（否则会画出一个退化圆）");
                return;
            }
            if (buf.readableBytes() != 0) {
                helper.fail("解码后不应有剩余字节，剩余 " + buf.readableBytes());
                return;
            }
        } finally {
            buf.release();
        }
        helper.succeed();
    }

    /**
     * 客户端距离 / 方位角：只算水平距离、维度不符返回哨兵值。
     *
     * <p>方位角约定必须与 Minecraft yaw 一致（0 = 朝 +Z，90 = 朝 -X），否则 HUD 里
     * 「把方位角减玩家 yaw」得到的箭头会整体转错 90 度。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_client_distance_and_bearing(GameTestHelper helper) {
        ClientExtractState.Entry entry = new ClientExtractState.Entry(
                "gate_a", "军械库", ClientExtractState.PHASE_WAITING_REQUIREMENT, "",
                0, 100.0D, 64.0D, 0.0D, "minecraft:overworld");
        // 玩家站在 (0,?,0)：水平距离 100（y 差 64 不计入）
        double distance = entry.horizontalDistanceTo("minecraft:overworld", 0.0D, 0.0D);
        if (Math.abs(distance - 100.0D) > 1e-6) {
            helper.fail("水平距离应为 100，实际 " + distance);
            return;
        }
        // 点在正 +X 方向：atan2(-dx, dz) = atan2(-100, 0) = -90°
        double bearing = entry.bearingFrom("minecraft:overworld", 0.0D, 0.0D);
        if (Math.abs(bearing + 90.0D) > 1e-6) {
            helper.fail("正 +X 方向的方位角应为 -90，实际 " + bearing);
            return;
        }
        // 点在正 +Z 方向：atan2(0, 100) = 0°（与 yaw 的 0 一致）
        ClientExtractState.Entry south = new ClientExtractState.Entry(
                "gate_b", "gate_b", 0, "", 0, 0.0D, 64.0D, 50.0D, "minecraft:overworld");
        if (Math.abs(south.bearingFrom("minecraft:overworld", 0.0D, 0.0D)) > 1e-6) {
            helper.fail("正 +Z 方向的方位角应为 0，实际 " + south.bearingFrom("minecraft:overworld", 0.0D, 0.0D));
            return;
        }
        // 维度不符：距离 -1（哨兵），方位角 0（不指引走不到的方向）
        if (entry.horizontalDistanceTo("minecraft:the_nether", 0.0D, 0.0D) != -1.0D) {
            helper.fail("跨维度距离应返回 -1");
            return;
        }
        if (entry.bearingFrom("minecraft:the_nether", 0.0D, 0.0D) != 0.0D) {
            helper.fail("跨维度方位角应返回 0");
            return;
        }
        if (entry.horizontalDistanceTo(null, 0.0D, 0.0D) != -1.0D) {
            helper.fail("维度 id 为 null 时应返回 -1");
            return;
        }
        helper.succeed();
    }

    /**
     * 0.6.23：撤离点内提示框的位置偏移与缩放必须写进 {@code hud.json} 并能读回。
     *
     * <p>只测 JSON 往返（不碰磁盘）：{@code DnHudConfig} 的字段是私有的，改配置会写盘，
     * GameTest 不该污染玩家配置，所以这里验证 {@link DnHudConfig#toJson()} 的键存在且
     * 写的是当前值，以及越界时被夹回合法区间。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_prompt_config_is_adjustable(GameTestHelper helper) {
        DnHudConfig config = DnHudConfig.get();
        JsonObject json = config.toJson();
        if (!json.has("extract_prompt_offset_x") || !json.has("extract_prompt_offset_y")
                || !json.has("extract_prompt_scale")) {
            helper.fail("hud.json 必须写出 extract_prompt_offset_x / extract_prompt_offset_y / extract_prompt_scale");
            return;
        }
        // 改内存值再序列化，确认写的是当前值而不是常量
        int ox = config.extractPromptOffsetX();
        int oy = config.extractPromptOffsetY();
        int scale = config.extractPromptScalePercent();
        try {
            config.setExtractPromptOffset(48, -16);
            config.setExtractPromptScalePercent(150);
            JsonObject moved = config.toJson();
            if (moved.get("extract_prompt_offset_x").getAsInt() != 48
                    || moved.get("extract_prompt_offset_y").getAsInt() != -16
                    || moved.get("extract_prompt_scale").getAsInt() != 150) {
                helper.fail("提示框偏移/缩放序列化与设置值不一致");
                return;
            }
            config.setExtractPromptScalePercent(9999);
            if (config.extractPromptScalePercent() != DnHudConfig.MAX_PROMPT_SCALE) {
                helper.fail("缩放应被夹到 MAX_PROMPT_SCALE");
                return;
            }
            config.setExtractPromptOffset(99999, -99999);
            if (config.extractPromptOffsetX() != DnHudConfig.MAX_PROMPT_OFFSET
                    || config.extractPromptOffsetY() != DnHudConfig.MIN_PROMPT_OFFSET) {
                helper.fail("提示框偏移应被夹到 ±MAX_PROMPT_OFFSET");
                return;
            }
        } finally {
            config.setExtractPromptOffset(ox, oy);
            config.setExtractPromptScalePercent(scale);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /**
     * 构造一个不经过登录流程的 {@link ServerPlayer}。
     *
     * <p>直接 new 出来（不触发 {@code PlayerLoggedInEvent}、不加入玩家列表），
     * 因此登录同步包不会发往这个没有真实 channel 的 mock 连接，测试只关心背包/快照逻辑。</p>
     */
    private static ServerPlayer makeTestPlayer(GameTestHelper helper) {
        ServerLevel level = (ServerLevel) helper.getLevel();
        return new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), "test-mock-player"));
    }

    /** 构造一个默认（无需求）的 box 撤离点。 */
    private static ExtractPoint buildingPoint() {
        JsonObject json = new JsonObject();
        json.addProperty("display_name", "match.extract.test_gate");
        json.addProperty("dimension", "minecraft:overworld");
        json.addProperty("shape", "box");
        JsonObject box = new JsonObject();
        box.addProperty("min_x", 0.0D);
        box.addProperty("min_y", 0.0D);
        box.addProperty("min_z", 0.0D);
        box.addProperty("max_x", 10.0D);
        box.addProperty("max_y", 10.0D);
        box.addProperty("max_z", 10.0D);
        json.add("box", box);
        json.addProperty("enabled", true);
        return ExtractPoint.fromJson("test_gate", json);
    }

    /** 构造一个物品需求（3 个钻石、消耗）的 box 撤离点。 */
    private static ExtractPoint itemPoint() {
        JsonObject json = new JsonObject();
        json.addProperty("display_name", "match.extract.test_item_gate");
        json.addProperty("shape", "box");
        JsonObject box = new JsonObject();
        box.addProperty("min_x", 0.0D);
        box.addProperty("min_y", 0.0D);
        box.addProperty("min_z", 0.0D);
        box.addProperty("max_x", 10.0D);
        box.addProperty("max_y", 10.0D);
        box.addProperty("max_z", 10.0D);
        json.add("box", box);
        JsonObject requirement = new JsonObject();
        requirement.addProperty("mode", "item");
        JsonObject items = new JsonObject();
        JsonArray entries = new JsonArray();
        JsonObject entry = new JsonObject();
        entry.addProperty("item", "minecraft:diamond");
        entry.addProperty("count", 3);
        entries.add(entry);
        items.add("entries", entries);
        items.addProperty("consume", true);
        requirement.add("items", items);
        json.add("requirement", requirement);
        return ExtractPoint.fromJson("test_item_gate", json);
    }

    /**
     * B11（用户 m08885 第 6 条）：{@code geometryOf} 必须按形状给出对应分量，形状缺失给全 0。
     *
     * <p>这个函数是客户端画范围框的唯一数据来源。分量顺序错了不会有任何编译错误，
     * 表现是「框画到了别的地方」或「圆柱画成一根针」，肉眼很难判断——所以这里逐分量钉死。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_geometry_matches_shape(GameTestHelper helper) {
        // box：min/max 六个分量原样给出
        ExtractPoint box = boxPoint();
        double[] boxGeometry = ExtractService.geometryOf(box);
        if (boxGeometry.length != 6) {
            helper.fail("geometryOf 必须返回 6 个分量，实际 " + boxGeometry.length);
            return;
        }
        if (Math.abs(boxGeometry[0]) > 1e-9 || Math.abs(boxGeometry[1]) > 1e-9
                || Math.abs(boxGeometry[2]) > 1e-9) {
            helper.fail("box 的 min 分量应为 0，实际 ("
                    + boxGeometry[0] + "," + boxGeometry[1] + "," + boxGeometry[2] + ")");
            return;
        }
        if (Math.abs(boxGeometry[3] - 10.0D) > 1e-9 || Math.abs(boxGeometry[4] - 10.0D) > 1e-9
                || Math.abs(boxGeometry[5] - 10.0D) > 1e-9) {
            helper.fail("box 的 max 分量应为 10，实际 ("
                    + boxGeometry[3] + "," + boxGeometry[4] + "," + boxGeometry[5] + ")");
            return;
        }

        // cylinder：x/y/z/radius/height + 末位恒 0
        ExtractPoint cylinder = cylinderPoint();
        double[] cylinderGeometry = ExtractService.geometryOf(cylinder);
        if (Math.abs(cylinderGeometry[0] - 5.0D) > 1e-9
                || Math.abs(cylinderGeometry[1] - 64.0D) > 1e-9
                || Math.abs(cylinderGeometry[2] - 5.0D) > 1e-9
                || Math.abs(cylinderGeometry[3] - 4.0D) > 1e-9
                || Math.abs(cylinderGeometry[4] - 6.0D) > 1e-9
                || Math.abs(cylinderGeometry[5]) > 1e-9) {
            helper.fail("cylinder 分量应为 (5,64,5,4,6,0)，实际 ("
                    + cylinderGeometry[0] + "," + cylinderGeometry[1] + "," + cylinderGeometry[2] + ","
                    + cylinderGeometry[3] + "," + cylinderGeometry[4] + "," + cylinderGeometry[5] + ")");
            return;
        }

        // null：全 0（客户端 hasGeometry() 会判 false，不画）
        double[] none = ExtractService.geometryOf(null);
        for (int i = 0; i < 6; i++) {
            if (none[i] != 0.0D) {
                helper.fail("geometryOf(null) 第 " + i + " 位应为 0，实际 " + none[i]);
                return;
            }
        }
        helper.succeed();
    }

    /**
     * B11：客户端标记状态必须能设、能查、能取消，且换点位时旧标记不留残影。
     *
     * <p>标记是纯客户端静态状态，一旦漏清就会在下一局里继续画上一个战局的图标——
     * 而那时 {@code marked()} 会因为点位已不存在返回 null，界面表现是「什么都没发生」，
     * 但 {@code hasMark()} 仍为 true，很容易在别处误判。所以这里同时断言两者。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extract_mark_state_round_trips(GameTestHelper helper) {
        ClientExtractState.clear();
        if (ClientExtractState.hasMark()) {
            helper.fail("clear() 之后不应有标记");
            return;
        }
        ClientExtractState.mark("gate_a");
        if (!ClientExtractState.hasMark() || !"gate_a".equals(ClientExtractState.markedPointId())) {
            helper.fail("mark(gate_a) 之后 markedPointId 应为 gate_a，实际 "
                    + ClientExtractState.markedPointId());
            return;
        }
        if (!ClientExtractState.isMarked("gate_a") || ClientExtractState.isMarked("gate_b")) {
            helper.fail("isMarked 判断错：gate_a 应为 true、gate_b 应为 false");
            return;
        }
        if (ClientExtractState.isMarked(null) || ClientExtractState.isMarked("")) {
            helper.fail("isMarked(null) / isMarked(\"\") 必须返回 false（否则空点位会被误判成已标记）");
            return;
        }
        // 没有对应状态条目时 marked() 必须返回 null，但 hasMark() 仍为 true
        if (ClientExtractState.marked() != null) {
            helper.fail("状态列表里没有 gate_a 时 marked() 应返回 null");
            return;
        }
        // 换成另一个点
        ClientExtractState.mark("gate_b");
        if (!ClientExtractState.isMarked("gate_b") || ClientExtractState.isMarked("gate_a")) {
            helper.fail("换标记后应只剩 gate_b");
            return;
        }
        // 取消标记
        ClientExtractState.mark("");
        if (ClientExtractState.hasMark() || ClientExtractState.marked() != null) {
            helper.fail("mark(\"\") 应取消标记");
            return;
        }
        // clear() 也必须清掉标记
        ClientExtractState.mark("gate_c");
        ClientExtractState.clear();
        if (ClientExtractState.hasMark()) {
            helper.fail("clear() 必须清掉标记（否则下一局会继续画上一个战局的图标）");
            return;
        }
        helper.succeed();
    }

    /** 构造一个 box 形状的撤离点（坐标与 {@link #boxPoint()} 一致：0..10 的立方体）。 */
    private static ExtractPoint boxPoint() {
        JsonObject json = new JsonObject();
        json.addProperty("shape", "box");
        JsonObject box = new JsonObject();
        box.addProperty("min_x", 0.0D);
        box.addProperty("min_y", 0.0D);
        box.addProperty("min_z", 0.0D);
        box.addProperty("max_x", 10.0D);
        box.addProperty("max_y", 10.0D);
        box.addProperty("max_z", 10.0D);
        json.add("box", box);
        json.addProperty("enabled", true);
        return ExtractPoint.fromJson("geom_box", json);
    }

    /** 构造一个 cylinder 形状的撤离点：圆心 (5,64,5)、半径 4、高 6。 */
    private static ExtractPoint cylinderPoint() {
        JsonObject json = new JsonObject();
        json.addProperty("shape", "cylinder");
        JsonObject cylinder = new JsonObject();
        cylinder.addProperty("x", 5.0D);
        cylinder.addProperty("y", 64.0D);
        cylinder.addProperty("z", 5.0D);
        cylinder.addProperty("radius", 4.0D);
        cylinder.addProperty("height", 6.0D);
        json.add("cylinder", cylinder);
        json.addProperty("enabled", true);
        return ExtractPoint.fromJson("geom_cylinder", json);
    }

    private static String describe(List<ItemStack> stacks) {
        StringBuilder builder = new StringBuilder();
        for (ItemStack stack : stacks) {
            if (builder.length() > 0) {
                builder.append(',');
            }
            builder.append(stack.getItem()).append('x').append(stack.getCount());
        }
        return builder.toString();
    }
}
