package com.deltanexus.system.test;

import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldRuleConfig;
import com.deltanexus.system.match.worldrule.WorldRuleService;
import com.deltanexus.system.match.worldrule.WorldSystem;
import com.deltanexus.system.network.packet.S2CMatchJoinResultPacket;
import com.deltanexus.system.server.DnGate;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.util.HashSet;
import java.util.Set;

/**
 * B6 世界规则接线回归（用户 m11649「开B6」；{@code docs/0.6.0REBUILD-PLAN.md} §5 第 21 条）。
 *
 * <p>守的是三件事：</p>
 * <ol>
 *   <li><b>最后一位不越界</b>：{@link WorldFeature#MANUFACTURE} 必须是 {@code ordinal() == 14}
 *       （B12-A 删掉 BALLISTIC / BULLET 两位后总数 17 → 15），位图 {@code 1L << 14} 不溢出，
 *       且与其余 14 位的相对顺序完全没动（位图契约）；</li>
 *   <li><b>七项功能都挂了世界规则位</b>：{@link DnGate.Feature} 每一项的 {@code worldFeature()}
 *       必须非 null、且 {@link DnGate#worldAllows} 真的会跟着 {@link WorldRuleConfig} 变——
 *       B6 之前这些开关只看 {@code PermissionManager}，管理员在 {@code /dn config world}
 *       关掉 {@code warehouse} 之后仓库照样能开（风险 R5）；</li>
 *   <li><b>null 一律放行</b>：{@code worldAllows} 的三个重载对 null 玩家/维度都返回 true，
 *       与 {@link DnGate} 其它门禁一致，避免调用方因拿不到玩家而 NPE。</li>
 * </ol>
 *
 * <p>为什么用 {@code WorldRuleConfig#get()} 而不是新建实例：{@link WorldRuleService} 的缓存读的是
 * 全局单例（{@code WorldRuleConfig.get()}），要验证「服务层真的跟着配置走」只能用同一个实例。
 * 每个用例都在 {@code finally} 里清掉自己造的维度覆盖并 {@code invalidate()}，不影响其它用例。</p>
 */
public class B6WorldWiringTests {

    public static void register() {
        GameTestRegistry.register(B6WorldWiringTests.class);
    }

    /** 造一个不会被真实世界用到的维度 id，避免撞上玩家真实维度。 */
    private static final String TEST_DIMENSION = "deltanexus:test_b6_wiring";

    // ---------------------------------------------------------------- 1. 最后一位（MANUFACTURE）

    /**
     * MANUFACTURE 是最后一位，位序契约成立。
     *
     * <p><b>B12-A（用户 m14724）</b>：删掉 {@code BALLISTIC} / {@code BULLET} 两位后，
     * 总数 17 → <b>15</b>，{@code MANUFACTURE} 的 {@code ordinal} 16 → <b>14</b>，
     * 位图 {@code 1L << 14} = <b>16384</b>，{@code CONTAINER} 从 {@code values()[15]} 前移到
     * {@code values()[13]}。</p>
     *
     * <p><b>B13-A（用户 m18615）</b>：再删掉 {@code BOMB} 一位后，总数 15 → <b>14</b>，
     * {@code MANUFACTURE} 的 {@code ordinal} 14 → <b>13</b>，位图 {@code 1L << 13} = <b>8192</b>，
     * {@code CONTAINER} 再前移到 {@code values()[12]}。</p>
     *
     * <p>位序契约只在同一版本内有效（0.6.0 未发布），所以删中间位不需要迁移；但断言必须
     * 跟着改，否则这条用例会红在「应有 N 个功能位，实际 M」。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void manufactureIsLastBit(GameTestHelper helper) {
        if (WorldFeature.values().length != 14) {
            helper.fail("B13-A 后应有 14 个功能位，实际 " + WorldFeature.values().length);
            return;
        }
        if (WorldFeature.MANUFACTURE.ordinal() != 13) {
            helper.fail("MANUFACTURE 必须是最后一位（ordinal 13），实际 " + WorldFeature.MANUFACTURE.ordinal());
            return;
        }
        // 位图：1L << 13 不溢出，且与其余 13 位互不重叠
        long manufactureBit = 1L << WorldFeature.MANUFACTURE.ordinal();
        if (manufactureBit != 8192L) {
            helper.fail("1L << 13 应为 8192，实际 " + manufactureBit);
            return;
        }
        Set<Long> bits = new HashSet<>();
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            long bit = 1L << feature.ordinal();
            if (bit <= 0L) {
                helper.fail("位图位必须为正（不溢出 long）：" + feature.id());
                return;
            }
            if (!bits.add(bit)) {
                helper.fail("位图位冲突：" + feature.id());
                return;
            }
        }
        // 位序是位图契约，MANUFACTURE 只能追加在末尾
        if (WorldFeature.values()[0] != WorldFeature.WAREHOUSE) {
            helper.fail("第 1 位必须仍是 WAREHOUSE（位序是位图契约，禁止重排）");
            return;
        }
        if (WorldFeature.values()[12] != WorldFeature.CONTAINER) {
            helper.fail("第 13 位必须仍是 CONTAINER，实际 " + WorldFeature.values()[12].id());
            return;
        }
        if (WorldFeature.byId("manufacture") != WorldFeature.MANUFACTURE) {
            helper.fail("byId(\"manufacture\") 往返失败");
            return;
        }
        if (WorldFeature.MANUFACTURE.system() != WorldSystem.BOTH) {
            helper.fail("MANUFACTURE 应属于两个系统共用组（BOTH）");
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 2. 七项功能都挂了世界规则位

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void everyGateFeatureHasWorldRule(GameTestHelper helper) {
        if (DnGate.Feature.values().length != 7) {
            helper.fail("DnGate.Feature 应有 7 项（6 项 + B6 的 MANUFACTURE），实际 "
                    + DnGate.Feature.values().length);
            return;
        }
        Set<WorldFeature> seen = new HashSet<>();
        for (DnGate.Feature feature : DnGate.Feature.values()) {
            WorldFeature worldFeature = feature.worldFeature();
            if (worldFeature == null) {
                helper.fail("功能缺少世界规则位：" + feature.name());
                return;
            }
            if (!seen.add(worldFeature)) {
                helper.fail("两个功能挂了同一个世界规则位：" + worldFeature.id());
                return;
            }
            if (feature.matchIndex() < 0 || feature.matchIndex() >= com.deltanexus.system.match.core.MatchPermissions.COUNT) {
                helper.fail("战局内下标越界：" + feature.name() + " -> " + feature.matchIndex());
                return;
            }
        }
        // 制造的战局内下标必须与工作台相同（底层是同一个界面），世界规则位必须独立
        if (DnGate.Feature.MANUFACTURE.matchIndex() != DnGate.Feature.WORKBENCH.matchIndex()) {
            helper.fail("MANUFACTURE 的战局内下标应借 WORKBENCH（同一底层界面）");
            return;
        }
        if (DnGate.Feature.MANUFACTURE.worldFeature() == DnGate.Feature.WORKBENCH.worldFeature()) {
            helper.fail("MANUFACTURE 的世界规则位必须独立于 WORKBENCH（否则单独关制造关不掉）");
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 3. 关掉开关后 DnGate 真的会拒

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldAllowsFollowsConfig(GameTestHelper helper) {
        WorldRuleConfig config = WorldRuleConfig.get();
        config.clearDimension(TEST_DIMENSION);
        WorldRuleService.invalidate();
        try {
            // 默认全开：每一项都应放行
            for (DnGate.Feature feature : DnGate.Feature.values()) {
                if (!DnGate.worldAllows(feature.worldFeature(), helper.getLevel())) {
                    helper.fail("默认应全开，但 " + feature.worldFeature().id() + " 为关");
                    return;
                }
            }
            // 关掉 GRID 后：GRID 位必须拒，其它位不受影响
            config.setDimension(TEST_DIMENSION, WorldFeature.GRID, false);
            WorldRuleService.invalidate();
            if (WorldRuleService.enabledByDimension(TEST_DIMENSION, WorldFeature.GRID)) {
                helper.fail("关掉 GRID 后应读到 false");
                return;
            }
            if (!WorldRuleService.enabledByDimension(TEST_DIMENSION, WorldFeature.WAREHOUSE)) {
                helper.fail("关 GRID 不应连累 WAREHOUSE（按位独立）");
                return;
            }
            // 关掉 MANUFACTURE 后：制造位拒，工作台位仍开——这是 B6 的核心诉求
            config.setDimension(TEST_DIMENSION, WorldFeature.MANUFACTURE, false);
            WorldRuleService.invalidate();
            if (WorldRuleService.enabledByDimension(TEST_DIMENSION, WorldFeature.MANUFACTURE)) {
                helper.fail("关掉 MANUFACTURE 后应读到 false");
                return;
            }
            if (!WorldRuleService.enabledByDimension(TEST_DIMENSION, WorldFeature.WORKBENCH)) {
                helper.fail("关制造不应连累工作台（B6 之前两者绑在一起，正是这次要拆开的）");
                return;
            }
        } finally {
            config.clearDimension(TEST_DIMENSION);
            WorldRuleService.invalidate();
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 4. null 一律放行

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldAllowsNullIsPermissive(GameTestHelper helper) {
        for (DnGate.Feature feature : DnGate.Feature.values()) {
            if (!DnGate.worldAllows(feature, (net.minecraft.server.level.ServerPlayer) null)) {
                helper.fail("null 玩家应放行：" + feature.name());
                return;
            }
            if (!DnGate.worldAllows(feature.worldFeature(), (net.minecraft.server.level.ServerPlayer) null)) {
                helper.fail("null 玩家应放行（WorldFeature 重载）：" + feature.worldFeature().id());
                return;
            }
        }
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            if (!DnGate.worldAllows(feature, (net.minecraft.world.level.Level) null)) {
                helper.fail("null 维度应放行：" + feature.id());
                return;
            }
        }
        if (!DnGate.worldAllows((WorldFeature) null, helper.getLevel())) {
            helper.fail("null 功能位应放行");
            return;
        }
        if (!DnGate.worldAllows((DnGate.Feature) null, (net.minecraft.server.level.ServerPlayer) null)) {
            helper.fail("null 功能枚举应放行");
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 5. RAID 位有独立的失败原因

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raidWorldReasonIsDistinct(GameTestHelper helper) {
        String world = S2CMatchJoinResultPacket.REASON_WORLD;
        if (world == null || world.isBlank()) {
            helper.fail("REASON_WORLD 不能为空（空串是成功语义 REASON_NONE）");
            return;
        }
        if (!world.equals("msg.dn.match.fail.world")) {
            helper.fail("REASON_WORLD 语言键应为 msg.dn.match.fail.world，实际 " + world);
            return;
        }
        if (world.length() > S2CMatchJoinResultPacket.MAX_REASON_LEN) {
            helper.fail("原因键超过协议上限 " + S2CMatchJoinResultPacket.MAX_REASON_LEN);
            return;
        }
        // 必须与其它原因键互不相同，否则客户端分不清「被禁」和「这个维度关了」
        Set<String> reasons = new HashSet<>();
        reasons.add(S2CMatchJoinResultPacket.REASON_BANNED);
        reasons.add(S2CMatchJoinResultPacket.REASON_NOT_FOUND);
        reasons.add(S2CMatchJoinResultPacket.REASON_PHASE);
        reasons.add(S2CMatchJoinResultPacket.REASON_FULL);
        reasons.add(S2CMatchJoinResultPacket.REASON_VALUE);
        if (reasons.contains(world)) {
            helper.fail("REASON_WORLD 与既有原因键重复：" + world);
            return;
        }
        if (S2CMatchJoinResultPacket.REASON_NONE.equals(world)) {
            helper.fail("REASON_WORLD 不能等于成功键");
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 6. 制造的世界规则位在配置里写得出、读得回

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void manufacturePersistsInConfigJson(GameTestHelper helper) {
        WorldRuleConfig config = new WorldRuleConfig(
                java.nio.file.Path.of("build", "test-b6-wiring", "world_rules.json"));
        // 默认表必须为全部功能位写出（老文件缺键靠 defaultOf 回落 true，但新写出的文件应是完整的）
        var json = config.toJson();
        if (!json.has("default") || !json.getAsJsonObject("default").has("manufacture")) {
            helper.fail("toJson 的 default 表必须包含 manufacture");
            return;
        }
        int written = json.getAsJsonObject("default").size();
        if (written != WorldFeature.values().length) {
            helper.fail("default 表应写出全部 " + WorldFeature.values().length + " 项，实际 " + written);
            return;
        }
        // 显式关掉后往返：写盘 → 重新解析 → 仍是关
        config.setDefault(WorldFeature.MANUFACTURE, false);
        var reloaded = new WorldRuleConfig(
                java.nio.file.Path.of("build", "test-b6-wiring", "world_rules.json"));
        reloaded.applyJson(config.toJson());
        if (reloaded.defaultOf(WorldFeature.MANUFACTURE)) {
            helper.fail("manufacture 的 default=false 应能 JSON 往返");
            return;
        }
        if (!reloaded.defaultOf(WorldFeature.WORKBENCH)) {
            helper.fail("关 manufacture 不应连累 workbench 的 default");
            return;
        }
        // 老文件（没有 manufacture 键）必须回落 true——R7 风险点
        var legacy = new com.google.gson.JsonObject();
        var legacyDefaults = new com.google.gson.JsonObject();
        legacyDefaults.addProperty("warehouse", true);
        legacy.add("default", legacyDefaults);
        var legacyConfig = new WorldRuleConfig(
                java.nio.file.Path.of("build", "test-b6-wiring", "legacy.json"));
        legacyConfig.applyJson(legacy);
        if (!legacyConfig.defaultOf(WorldFeature.MANUFACTURE)) {
            helper.fail("老配置缺 manufacture 键时必须回落 true（R7：旧 world_rules.json 不迁移）");
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 7. 九根标记棒都分到组，且 id 没动

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void toolSticksKeepIdsAndGetGroups(GameTestHelper helper) {
        var modes = com.deltanexus.system.tool.ToolStickItem.Mode.values();
        if (modes.length != 8) {
            helper.fail("标记棒应为 8 根（原 7 根 + 26期门卡绑定棒，旧 id 不变），实际 " + modes.length);
            return;
        }
        // ① 每根棒都有分组；四组都被用到（否则创造页会出现空组）
        java.util.Set<com.deltanexus.system.tool.ToolGroup> used = new java.util.HashSet<>();
        for (var mode : modes) {
            if (mode.group() == null) {
                helper.fail("标记棒没有分组：" + mode.name());
                return;
            }
            used.add(mode.group());
        }
        if (used.size() != com.deltanexus.system.tool.ToolGroup.values().length) {
            helper.fail("应三组都有棒，实际只用到 " + used.size() + " 组");
            return;
        }
        // ② 枚举顺序与 id 是存档契约：顺序与 id 列表逐位核对
        String[] expected = {
                "extract_stick", "raid_spawn_stick", "spawner_point_stick",
                "loot_roll_stick", "value_stick",
                "world_rule_stick", "teleport_stick", "door_card_stick"
        };
        for (int i = 0; i < expected.length; i++) {
            if (!expected[i].equals(modes[i].id())) {
                helper.fail("第 " + i + " 根棒的 id 被改动（存档契约）：期望 " + expected[i]
                        + "，实际 " + modes[i].id());
                return;
            }
        }
        // ③ 组名语言键互不相同且带统一前缀
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (var group : com.deltanexus.system.tool.ToolGroup.values()) {
            String key = group.langKey();
            if (!key.startsWith("gui.dn.tool.group.")) {
                helper.fail("分组语言键前缀应为 gui.dn.tool.group.，实际 " + key);
                return;
            }
            if (!keys.add(key)) {
                helper.fail("分组语言键重复：" + key);
                return;
            }
        }
        // ④ byId 往返：存档 / 指令里可能出现的写法都要认得
        if (com.deltanexus.system.tool.ToolGroup.byId(" RAID ") != com.deltanexus.system.tool.ToolGroup.RAID) {
            helper.fail("ToolGroup.byId 应容忍空白与大小写");
            return;
        }
        if (com.deltanexus.system.tool.ToolGroup.byId("nonsense") != null) {
            helper.fail("ToolGroup.byId 对未知值应返回 null");
            return;
        }
        helper.succeed();
    }
}
