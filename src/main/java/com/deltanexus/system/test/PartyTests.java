package com.deltanexus.system.test;

import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.party.Party;
import com.deltanexus.system.match.party.PartyGate;
import com.deltanexus.system.match.party.PartyManager;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 小队系统用例（0.6.0Beta B11a，用户 m08885 第 2 条）。
 *
 * <p>全部是纯逻辑断言：{@link Party} 与 {@link PartyManager} 不依赖世界、不依赖玩家实体，
 * 所以这些用例跑得极快，也不会因为假玩家的连接对象缺失而 NPE。</p>
 *
 * <p><b>每个用例开头都 {@code clearForTests()}</b>：{@code PartyManager} 是静态单例，
 * 用例之间共享状态；不清会让「上一条用例留下的队」影响下一条。</p>
 */
public class PartyTests {

    public static void register() {
        GameTestRegistry.register(PartyTests.class);
    }

    // ------------------------------------------------------------------
    // 建队 / 上限
    // ------------------------------------------------------------------

    /** 建队后：自己是队长、成员只有自己、默认开关来自全局配置。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void createPartyMakesOwner(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();

        Party party = PartyManager.create(owner);
        check(helper, party != null, "建队应返回队伍对象");
        check(helper, owner.equals(party.owner()), "建队者应成为队长");
        check(helper, party.size() == 1, "建队后应只有 1 名成员");
        check(helper, party.isOwner(owner), "isOwner 应识别队长");
        check(helper, party.autoAssign() == MatchGlobalConfig.get().party().autoAssignOnJoin(),
                "autoAssign 应取全局配置的默认值");
        check(helper, PartyManager.inParty(owner), "inParty 应为 true");
        check(helper, PartyManager.sizeOf(owner) == 1, "sizeOf 应为 1");

        // 重复建队应返回同一个队，不新建
        Party again = PartyManager.create(owner);
        check(helper, again != null && again.id().equals(party.id()), "重复建队应返回现有队");
        check(helper, PartyManager.size() == 1, "重复建队不应增加队伍数");

        PartyManager.clearForTests();
        helper.succeed();
    }

    /** 队伍人数上限来自全局配置，满员后 isFull 为 true 且不能再批准。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void partyRespectsGlobalMaxSize(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        Party party = PartyManager.create(owner);
        check(helper, party != null, "建队应成功");

        int max = PartyManager.maxSize();
        check(helper, max == MatchGlobalConfig.get().party().maxSize(), "maxSize 应等于全局配置");

        // 一直批到满员
        int added = 1;
        while (added < max) {
            UUID applicant = UUID.randomUUID();
            check(helper, PartyManager.apply(applicant, party.id()), "未满时应能申请");
            check(helper, PartyManager.approve(owner, applicant), "未满时应能批准");
            added++;
        }
        check(helper, party.size() == max, "批到上限后人数应等于 maxSize，实际 " + party.size());
        check(helper, party.isFull(max), "满员后 isFull 应为 true");

        // 满员后：申请被拒（apply 返回 false）
        UUID overflow = UUID.randomUUID();
        check(helper, !PartyManager.apply(overflow, party.id()), "满员后申请应被拒");

        PartyManager.clearForTests();
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 申请 / 审批 / 拒绝
    // ------------------------------------------------------------------

    /** 申请 → 待审批可见 → 批准 → 成为成员。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void applyThenApproveAddsMember(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        UUID applicant = UUID.randomUUID();
        Party party = PartyManager.create(owner);
        check(helper, party != null, "建队应成功");

        check(helper, PartyManager.apply(applicant, party.id()), "申请应成功");
        check(helper, party.hasPending(applicant), "待审批列表应包含申请人");
        check(helper, !party.contains(applicant), "批准前不应是成员");
        check(helper, !PartyManager.inParty(applicant), "批准前 inParty 应为 false");

        // 非队长不能批
        UUID stranger = UUID.randomUUID();
        check(helper, !PartyManager.approve(stranger, applicant), "非队长不能批准");

        check(helper, PartyManager.approve(owner, applicant), "队长批准应成功");
        check(helper, party.contains(applicant), "批准后应成为成员");
        check(helper, PartyManager.inParty(applicant), "批准后 inParty 应为 true");
        check(helper, !party.hasPending(applicant), "批准后待审批应清掉");
        check(helper, party.size() == 2, "批准后人数应为 2");

        PartyManager.clearForTests();
        helper.succeed();
    }

    /** 拒绝：申请人不会进队，待审批条目消失。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void denyRemovesPendingWithoutJoining(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        UUID applicant = UUID.randomUUID();
        Party party = PartyManager.create(owner);
        check(helper, party != null, "建队应成功");

        check(helper, PartyManager.apply(applicant, party.id()), "申请应成功");
        check(helper, PartyManager.deny(owner, applicant), "队长拒绝应成功");
        check(helper, !party.hasPending(applicant), "拒绝后待审批应清掉");
        check(helper, !party.contains(applicant), "拒绝后不应是成员");
        check(helper, party.size() == 1, "拒绝后人数仍应为 1");

        PartyManager.clearForTests();
        helper.succeed();
    }

    /** 已在队里的人不能申请别的队。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void memberCannotApplyToAnotherParty(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID ownerA = UUID.randomUUID();
        UUID ownerB = UUID.randomUUID();
        Party a = PartyManager.create(ownerA);
        Party b = PartyManager.create(ownerB);
        check(helper, a != null && b != null, "两个队都应建成");
        check(helper, !a.id().equals(b.id()), "两个队 id 应不同");

        check(helper, !PartyManager.apply(ownerA, b.id()), "已在队里的人不能申请别的队");
        check(helper, !PartyManager.apply(ownerB, b.id()), "不能申请自己的队");

        PartyManager.clearForTests();
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 离队 / 转让 / 解散
    // ------------------------------------------------------------------

    /** 队员离队：自己出队，队还在。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void memberLeavesPartyStays(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        Party party = PartyManager.create(owner);
        check(helper, party != null, "建队应成功");
        check(helper, PartyManager.apply(member, party.id()), "申请应成功");
        check(helper, PartyManager.approve(owner, member), "批准应成功");

        check(helper, PartyManager.leave(member), "队员离队应成功");
        check(helper, !PartyManager.inParty(member), "离队后 inParty 应为 false");
        check(helper, !party.contains(member), "离队后不应在成员表里");
        check(helper, party.size() == 1, "离队后人数应为 1");
        check(helper, PartyManager.inParty(owner), "队长仍在队里");
        check(helper, PartyManager.size() == 1, "队伍本身应还在");

        PartyManager.clearForTests();
        helper.succeed();
    }

    /** 队长离队且还有别人：转让给下一个成员，队 id 不变。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void ownerLeaveTransfersToNextMember(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        Party party = PartyManager.create(owner);
        check(helper, party != null, "建队应成功");
        String partyId = party.id();
        check(helper, PartyManager.apply(member, party.id()), "申请应成功");
        check(helper, PartyManager.approve(owner, member), "批准应成功");

        check(helper, PartyManager.leave(owner), "队长离队应成功");
        check(helper, !PartyManager.inParty(owner), "原队长应已离队");
        check(helper, PartyManager.inParty(member), "成员应还在队里");
        check(helper, PartyManager.isOwner(member), "成员应成为新队长");

        Optional<Party> after = PartyManager.byId(partyId);
        check(helper, after.isPresent(), "队 id 应保持不变");
        check(helper, after.isPresent() && member.equals(after.get().owner()), "新队长应为原成员");
        check(helper, after.isPresent() && after.get().size() == 1, "转让后人数应为 1");

        PartyManager.clearForTests();
        helper.succeed();
    }

    /** 队长离队且没有别人：整个队解散。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void ownerLeaveAloneDisbands(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        Party party = PartyManager.create(owner);
        check(helper, party != null, "建队应成功");
        String partyId = party.id();

        check(helper, PartyManager.leave(owner), "队长离队应成功");
        check(helper, !PartyManager.inParty(owner), "离队后 inParty 应为 false");
        check(helper, PartyManager.byId(partyId).isEmpty(), "没有别人时队应解散");
        check(helper, PartyManager.size() == 0, "队伍数应归零");

        PartyManager.clearForTests();
        helper.succeed();
    }

    /** 解散（仅队长）：全员出队，队消失。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void disbandRemovesEveryone(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        Party party = PartyManager.create(owner);
        check(helper, party != null, "建队应成功");
        String partyId = party.id();
        check(helper, PartyManager.apply(member, party.id()), "申请应成功");
        check(helper, PartyManager.approve(owner, member), "批准应成功");

        check(helper, !PartyManager.disband(member), "非队长不能解散");
        check(helper, PartyManager.disband(owner), "队长解散应成功");
        check(helper, !PartyManager.inParty(owner), "解散后队长不在队里");
        check(helper, !PartyManager.inParty(member), "解散后成员不在队里");
        check(helper, PartyManager.byId(partyId).isEmpty(), "解散后队应消失");

        PartyManager.clearForTests();
        helper.succeed();
    }

    /** 踢人：仅队长，不能踢自己，被踢者出队。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void kickOnlyByOwner(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        Party party = PartyManager.create(owner);
        check(helper, party != null, "建队应成功");
        check(helper, PartyManager.apply(member, party.id()), "申请应成功");
        check(helper, PartyManager.approve(owner, member), "批准应成功");

        check(helper, !PartyManager.kick(owner, owner), "不能踢自己");
        check(helper, !PartyManager.kick(member, owner), "非队长不能踢人");
        check(helper, PartyManager.kick(owner, member), "队长踢人应成功");
        check(helper, !PartyManager.inParty(member), "被踢者应不在队里");
        check(helper, party.size() == 1, "踢人后人数应为 1");

        PartyManager.clearForTests();
        helper.succeed();
    }

    /** 转让队长：只有现任队长能转，目标必须是本队成员。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void transferRequiresMembership(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        UUID outsider = UUID.randomUUID();
        Party party = PartyManager.create(owner);
        check(helper, party != null, "建队应成功");
        check(helper, PartyManager.apply(member, party.id()), "申请应成功");
        check(helper, PartyManager.approve(owner, member), "批准应成功");

        check(helper, !PartyManager.transfer(owner, outsider), "不能转给队外的人");
        check(helper, !PartyManager.transfer(member, owner), "非队长不能转让");
        check(helper, PartyManager.transfer(owner, member), "队长转让应成功");
        check(helper, PartyManager.isOwner(member), "受让者应成为队长");
        check(helper, !PartyManager.isOwner(owner), "原队长应不再是队长");
        check(helper, party.size() == 2, "转让不应改变人数");

        PartyManager.clearForTests();
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 准备状态 / 自动分队开关
    // ------------------------------------------------------------------

    /** 准备：只有非队长能设，进队/离队会清空。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void readyOnlyForMembersAndClearedOnChange(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        Party party = PartyManager.create(owner);
        check(helper, party != null, "建队应成功");
        check(helper, PartyManager.apply(member, party.id()), "申请应成功");
        check(helper, PartyManager.approve(owner, member), "批准应成功");

        check(helper, !PartyManager.setReady(owner, true), "队长不能给自己设 ready");
        check(helper, PartyManager.setReady(member, true), "队员应能设 ready");
        check(helper, party.isReady(member), "ready 应记录成功");
        check(helper, party.readyCount() == 1, "readyCount 应为 1");
        check(helper, party.allOthersReady(), "只有一个人时 allOthersReady 应为 true");

        // 再来一个没准备的：allOthersReady 应变 false
        UUID second = UUID.randomUUID();
        check(helper, PartyManager.apply(second, party.id()), "第二个申请应成功");
        check(helper, PartyManager.approve(owner, second), "第二个批准应成功");
        check(helper, !party.isReady(member), "有人进队后之前的 ready 应被清空");
        check(helper, !party.allOthersReady(), "有未准备成员时 allOthersReady 应为 false");

        PartyManager.clearForTests();
        helper.succeed();
    }

    /** 自动分队开关：只有队长能改。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void autoAssignOnlyByOwner(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        Party party = PartyManager.create(owner);
        check(helper, party != null, "建队应成功");
        check(helper, PartyManager.apply(member, party.id()), "申请应成功");
        check(helper, PartyManager.approve(owner, member), "批准应成功");

        boolean before = party.autoAssign();
        check(helper, !PartyManager.setAutoAssign(member, !before), "非队长不能改开关");
        check(helper, party.autoAssign() == before, "非队长改开关不应生效");
        check(helper, PartyManager.setAutoAssign(owner, !before), "队长应能改开关");
        check(helper, party.autoAssign() == !before, "开关应已切换");

        PartyManager.clearForTests();
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 断线
    // ------------------------------------------------------------------

    /** 断线等同离队：队长断线时转让给下一个成员。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void quitEqualsLeave(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        Party party = PartyManager.create(owner);
        check(helper, party != null, "建队应成功");
        check(helper, PartyManager.apply(member, party.id()), "申请应成功");
        check(helper, PartyManager.approve(owner, member), "批准应成功");

        PartyManager.onPlayerQuit(owner);
        check(helper, !PartyManager.inParty(owner), "断线后原队长应离队");
        check(helper, PartyManager.isOwner(member), "队长断线后应转让给成员");
        check(helper, PartyManager.size() == 1, "队伍本身应还在");

        PartyManager.clearForTests();
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 全局配置
    // ------------------------------------------------------------------

    /** 全局配置的 party 组：默认值 + 夹取 + 往返。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void globalPartyConfigRoundTrips(GameTestHelper helper) {
        MatchGlobalConfig.Party defaults = MatchGlobalConfig.get().party();
        check(helper, defaults.maxSize() >= 1, "默认 maxSize 应至少为 1");
        check(helper, defaults.maxSize() <= 64, "默认 maxSize 应不超过 64");

        // 缺省：老配置没有 party 段时走默认值
        com.google.gson.JsonObject empty = new com.google.gson.JsonObject();
        MatchGlobalConfig parsedEmpty = MatchGlobalConfig.fromJson(empty, null);
        check(helper, parsedEmpty != null, "空 JSON 也应解析出配置");
        check(helper, parsedEmpty.party().maxSize() == 8, "缺省 maxSize 应为 8，实际 "
                + parsedEmpty.party().maxSize());
        check(helper, parsedEmpty.party().autoAssignOnJoin(), "缺省 autoAssignOnJoin 应为 true");

        // 显式值
        com.google.gson.JsonObject json = new com.google.gson.JsonObject();
        com.google.gson.JsonObject party = new com.google.gson.JsonObject();
        party.addProperty("max_size", 4);
        party.addProperty("auto_assign_on_join", false);
        json.add("party", party);
        MatchGlobalConfig parsed = MatchGlobalConfig.fromJson(json, null);
        check(helper, parsed != null, "显式 party 应解析成功");
        check(helper, parsed.party().maxSize() == 4, "max_size=4 应生效");
        check(helper, !parsed.party().autoAssignOnJoin(), "auto_assign_on_join=false 应生效");

        // 越界夹取：0 → 1，999 → 64
        com.google.gson.JsonObject low = new com.google.gson.JsonObject();
        com.google.gson.JsonObject lowParty = new com.google.gson.JsonObject();
        lowParty.addProperty("max_size", 0);
        low.add("party", lowParty);
        check(helper, MatchGlobalConfig.fromJson(low, null).party().maxSize() == 1,
                "max_size=0 应夹到 1");

        com.google.gson.JsonObject high = new com.google.gson.JsonObject();
        com.google.gson.JsonObject highParty = new com.google.gson.JsonObject();
        highParty.addProperty("max_size", 999);
        high.add("party", highParty);
        check(helper, MatchGlobalConfig.fromJson(high, null).party().maxSize() == 64,
                "max_size=999 应夹到 64");

        // 往返：toJson 必须写出 party 段
        com.google.gson.JsonObject written = parsed.toJson();
        check(helper, written.has("party"), "toJson 应写出 party 段");
        com.google.gson.JsonObject writtenParty = written.getAsJsonObject("party");
        check(helper, writtenParty.get("max_size").getAsInt() == 4, "往返后 max_size 应为 4");
        check(helper, !writtenParty.get("auto_assign_on_join").getAsBoolean(),
                "往返后 auto_assign_on_join 应为 false");

        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    // ==================================================================
    // B11b：入局门槛（整队加入 / 队长开始 / 准备门槛 / 人数闸）
    // ==================================================================

    /**
     * 人数闸：队伍人数对着本图的 {@code team.min_size} / {@code team.max_size} 判。
     *
     * <p>这一条就是用户 m08885 第 2 条「如果队伍人数不符合战局要求就无法选择地图」的
     * 全部规则——8 人队遇到「每队最多 4 人」的图必须被拒，1 人单干遇到「每队至少 3 人」的图
     * 也必须被拒。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void partySizeAgainstRaidTeamSettings(GameTestHelper helper) {
        // 5 人队 vs 每队 2~4 人 → 太大
        check(helper, PartyGate.REASON_TOO_LARGE.equals(PartyGate.checkSize(5, 2, 4)),
                "5 人队对 2~4 人的图应报 too_large");
        // 2 人队 vs 每队 3~8 人 → 太小
        check(helper, PartyGate.REASON_TOO_SMALL.equals(PartyGate.checkSize(2, 3, 8)),
                "2 人队对 3~8 人的图应报 too_small");
        // 4 人队 vs 每队 2~4 人 → 正好
        check(helper, PartyGate.REASON_OK.equals(PartyGate.checkSize(4, 2, 4)),
                "4 人队对 2~4 人的图应通过");
        // 单人不受人数闸约束（「你一个人不够」是废话，组队提示属于文案层）
        check(helper, PartyGate.REASON_OK.equals(PartyGate.checkSize(1, 3, 8)),
                "单人不应被 min_size 拦住");
        // 0 = 不限
        check(helper, PartyGate.REASON_OK.equals(PartyGate.checkSize(9, 0, 0)),
                "上下限都为 0 时应一律放行");
        helper.succeed();
    }

    /** 队长闸：只有队长能代表全队发起，队员点了必须被拒。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void partyGateRejectsNonLeader(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();

        Party party = PartyManager.create(owner);
        check(helper, PartyManager.apply(member, party.id()), "申请应成功");
        check(helper, PartyManager.approve(owner, member), "批准应成功");

        check(helper, PartyGate.REASON_NOT_LEADER.equals(PartyGate.check(party, member, 1, 8)),
                "队员发起整队入局应报 not_leader");
        // 队长但队员没准备 → not_ready
        check(helper, PartyGate.REASON_NOT_READY.equals(PartyGate.check(party, owner, 1, 8)),
                "队员未准备时应报 not_ready");
        check(helper, PartyManager.setReady(member, true), "队员准备应成功");
        check(helper, PartyGate.REASON_OK.equals(PartyGate.check(party, owner, 1, 8)),
                "全员准备后队长应能发起");

        PartyManager.clearForTests();
        helper.succeed();
    }

    /** 只剩队长时 {@code allOthersReady} 必须为 true——一个人也能开，不能永远开不了。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void soloLeaderIsReadyToStart(GameTestHelper helper) {
        PartyManager.clearForTests();
        UUID owner = UUID.randomUUID();
        Party party = PartyManager.create(owner);

        check(helper, party.allOthersReady(), "只有队长时 allOthersReady 应为 true");
        check(helper, PartyGate.REASON_OK.equals(PartyGate.check(party, owner, 1, 8)),
                "单人队长应能直接开始");

        PartyManager.clearForTests();
        helper.succeed();
    }

    /** 坑位闸：整队要一次占够位置，塞不下就整队拒绝（不许进一半）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void partyFitsWholeGroup(GameTestHelper helper) {
        check(helper, PartyGate.fits(0, 8, 4), "空局 8 坑塞 4 人应成功");
        check(helper, PartyGate.fits(5, 8, 3), "5/8 塞 3 人正好");
        check(helper, !PartyGate.fits(5, 8, 4), "5/8 塞 4 人应失败");
        check(helper, PartyGate.fits(7, 8, 1), "7/8 塞 1 人应成功");
        // 上限非法（0/负数）时按 1 处理，不能变成「谁都进不来」或「无限进」
        check(helper, PartyGate.fits(0, 0, 1), "maxPlayers=0 应按 1 处理");
        check(helper, !PartyGate.fits(1, 0, 1), "maxPlayers=0 时第二个人应进不来");
        helper.succeed();
    }

    /** 原因 → 语言键的两套映射都必须完整（漏一条界面就会渲染空串）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void partyGateMapsEveryReason(GameTestHelper helper) {
        String[] all = {
                PartyGate.REASON_NOT_LEADER, PartyGate.REASON_NOT_READY,
                PartyGate.REASON_TOO_SMALL, PartyGate.REASON_TOO_LARGE,
                PartyGate.REASON_OFFLINE, PartyGate.REASON_FULL,
                PartyGate.REASON_PHASE, PartyGate.REASON_VALUE, PartyGate.REASON_WORLD,
        };
        for (String reason : all) {
            check(helper, !PartyGate.langKey(reason).isEmpty(), "langKey 缺映射：" + reason);
        }
        // 短文案只覆盖「大厅一行说得清」的六种；not_leader / not_ready / offline 是每人不同的，
        // 不进广播列表，所以 shortKey 返回空串是正确行为。
        String[] shorted = {
                PartyGate.REASON_FULL, PartyGate.REASON_PHASE, PartyGate.REASON_VALUE,
                PartyGate.REASON_WORLD, PartyGate.REASON_TOO_SMALL, PartyGate.REASON_TOO_LARGE,
        };
        for (String reason : shorted) {
            check(helper, !PartyGate.shortKey(reason).isEmpty(), "shortKey 缺映射：" + reason);
        }
        check(helper, PartyGate.langKey(PartyGate.REASON_OK).isEmpty(), "OK 不应有语言键");
        check(helper, PartyGate.shortKey(PartyGate.REASON_NOT_LEADER).isEmpty(),
                "not_leader 不该进广播短文案");
        helper.succeed();
    }

    // ==================================================================
    // B11b：进局后整队同阵营（preferredTeamId → MatchTeam）
    // ==================================================================

    /**
     * 同偏好的玩家必须落进同一个 {@code MatchTeam}（auto_assign 打开的语义）。
     *
     * <p>这是用户 m08885 第 2 条「进局后自动分队」的开关打开时的效果：小队整组进同一个阵营。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void preferredGroupStaysTogether(GameTestHelper helper) {
        RaidMatchInstance match = newMatch("b11bgroup", 4, 4);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        long t = 1_700_000_000_000L;

        check(helper, match.join(a, t), "a 加入应成功");
        check(helper, match.join(b, t), "b 加入应成功");
        match.player(a).setPreferredTeamId("party-x");
        match.player(b).setPreferredTeamId("party-x");
        match.assignTeams();

        String ta = match.teamIdOf(a);
        String tb = match.teamIdOf(b);
        check(helper, ta != null, "a 应被分队");
        check(helper, ta.equals(tb), "同偏好的两人必须在同一队，实际 " + ta + " / " + tb);
        check(helper, match.teams().get(ta).size() == 2, "该队应有 2 人");
        helper.succeed();
    }

    /**
     * 组人数超过本图单队上限 → 整组放弃偏好，回落到自动分配（宁可拆散也不许半组进队）。
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void preferredGroupTooLargeFallsBack(GameTestHelper helper) {
        RaidMatchInstance match = newMatch("b11btoobig", 4, 2);
        long t = 1_700_000_000_000L;
        UUID[] players = new UUID[3];
        for (int i = 0; i < players.length; i++) {
            players[i] = UUID.randomUUID();
            check(helper, match.join(players[i], t), "第 " + i + " 人加入应成功");
            match.player(players[i]).setPreferredTeamId("party-big");
        }
        match.assignTeams();

        for (UUID p : players) {
            check(helper, match.player(p).preferredTeamId() == null,
                    "组超限后偏好必须被清掉（否则每 tick 重试刷屏）");
            check(helper, match.teamIdOf(p) != null, "仍应被自动分配到某个队");
        }
        // 单队上限 2，3 个人至少占两队
        long distinct = java.util.Arrays.stream(players)
                .map(match::teamIdOf).distinct().count();
        check(helper, distinct >= 2, "3 人单队上限 2 时应至少分到 2 个队，实际 " + distinct);
        helper.succeed();
    }

    /** 没有偏好时走原自动分配路径，行为与 B11b 之前一致。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void noPreferenceUsesNormalAllocation(GameTestHelper helper) {
        RaidMatchInstance match = newMatch("b11bauto", 4, 1);
        long t = 1_700_000_000_000L;
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        check(helper, match.join(a, t), "a 加入应成功");
        check(helper, match.join(b, t), "b 加入应成功");
        match.assignTeams();

        check(helper, match.teamIdOf(a) != null, "a 应被自动分队");
        check(helper, match.teamIdOf(b) != null, "b 应被自动分队");
        check(helper, !match.teamIdOf(a).equals(match.teamIdOf(b)),
                "单队上限 1 时两人必须分到不同的队");
        helper.succeed();
    }

    /**
     * 偏好只在「同一局」内有效：玩家离局再回来，旧的 teamId 会被清理，
     * 但偏好本身是进局那一刻由 {@code C2SMatchJoinPacket} 重新设的，所以这里只断言
     * 「清理失效成员」这条不会把队里还有效的人误删。
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void preferredGroupSurvivesRepeatedAssign(GameTestHelper helper) {
        RaidMatchInstance match = newMatch("b11bidem", 4, 4);
        long t = 1_700_000_000_000L;
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        match.join(a, t);
        match.join(b, t);
        match.player(a).setPreferredTeamId("party-y");
        match.player(b).setPreferredTeamId("party-y");
        match.assignTeams();
        String first = match.teamIdOf(a);
        check(helper, first != null && first.equals(match.teamIdOf(b)), "首次分配应同队");

        // 再调两次（模拟每 tick 都调）——已入队的人不许被踢出来重排。
        match.assignTeams();
        match.assignTeams();
        check(helper, first.equals(match.teamIdOf(a)), "重复 assignTeams 不应改变已分配的队");
        check(helper, first.equals(match.teamIdOf(b)), "重复 assignTeams 不应改变 b 的队");
        check(helper, match.teams().get(first).size() == 2, "重复分配后该队仍应 2 人");
        helper.succeed();
    }

    /**
     * 造一个指定队伍上限的战局实例。
     *
     * @param id         战局 id
     * @param maxTeams   队伍数上限
     * @param maxSize    单队人数上限
     * @return 实例（未开局）
     */
    private static RaidMatchInstance newMatch(String id, int maxTeams, int maxSize) {
        com.google.gson.JsonObject json = RaidDefinition.defaultJson(id, true);
        com.google.gson.JsonObject team = new com.google.gson.JsonObject();
        team.addProperty("min_teams", 1);
        team.addProperty("max_teams", maxTeams);
        team.addProperty("min_size", 1);
        team.addProperty("max_size", maxSize);
        team.addProperty("queue_min_wait_seconds", 0);
        json.add("team", team);
        RaidDefinition def = RaidDefinition.fromJson(json, id);
        return new RaidMatchInstance(def, 1_700_000_000_000L);
    }

    /**
     * 大厅列表包必须把 {@code blockReason} 与每队人数门槛原样带过去（B11b）。
     *
     * <p>这三条是 B11a 加进 {@code MatchLobbyEntry} 的尾巴字段，协议里靠
     * {@code writeUtf(blockReason, 32)} + 两个 {@code writeVarInt} 传。漏一条，
     * 客户端就会把「为什么不能进」渲染成空白，玩家只能看到一个灰按钮。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void lobbyEntryEncodesBlockReason(GameTestHelper helper) {
        java.util.List<com.deltanexus.system.match.core.MatchLobbyEntry> entries = List.of(
                new com.deltanexus.system.match.core.MatchLobbyEntry(
                        "big", com.deltanexus.system.match.core.MatchType.RAID, "大队图",
                        com.deltanexus.system.match.core.MatchStatus.NOT_STARTED,
                        com.deltanexus.system.match.core.MatchPhase.IDLE,
                        0, 16, 0, false, 0L, 0L,
                        PartyGate.REASON_TOO_LARGE, 1, 4),
                new com.deltanexus.system.match.core.MatchLobbyEntry(
                        "ok", com.deltanexus.system.match.core.MatchType.RAID, "普通图",
                        com.deltanexus.system.match.core.MatchStatus.NOT_STARTED,
                        com.deltanexus.system.match.core.MatchPhase.IDLE,
                        0, 8, 0, true, 0L, 0L,
                        "", 1, 8));

        net.minecraft.network.FriendlyByteBuf buf =
                new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            com.deltanexus.system.network.packet.S2CMatchListPacket.encode(
                    new com.deltanexus.system.network.packet.S2CMatchListPacket(
                            com.deltanexus.system.match.core.MatchType.RAID, entries), buf);
            com.deltanexus.system.network.packet.S2CMatchListPacket decoded =
                    com.deltanexus.system.network.packet.S2CMatchListPacket.decode(buf);

            check(helper, decoded.entries.size() == 2, "应有 2 条");
            com.deltanexus.system.match.core.MatchLobbyEntry first = decoded.entries.get(0);
            check(helper, PartyGate.REASON_TOO_LARGE.equals(first.blockReason()),
                    "blockReason 往返丢失：" + first.blockReason());
            check(helper, first.teamSize() == 1 && first.teamMaxSize() == 4,
                    "每队人数门槛往返错误：" + first.teamSize() + "~" + first.teamMaxSize());
            check(helper, first.blockedByParty(), "too_large 应被判为队伍原因");

            com.deltanexus.system.match.core.MatchLobbyEntry second = decoded.entries.get(1);
            check(helper, second.blockReason().isEmpty(), "无阻塞时 blockReason 应为空串");
            check(helper, !second.blockedByParty(), "空原因不应被判为队伍原因");
            check(helper, second.hasTeamLimits(), "teamMaxSize=8 应算作有门槛");
            check(helper, buf.readableBytes() == 0,
                    "列表包应恰好读完，剩余 " + buf.readableBytes());
        } finally {
            buf.release();
        }
        helper.succeed();
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
