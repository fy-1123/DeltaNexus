package com.deltanexus.system.test;

import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.party.Party;
import com.deltanexus.system.match.party.PartyManager;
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

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
