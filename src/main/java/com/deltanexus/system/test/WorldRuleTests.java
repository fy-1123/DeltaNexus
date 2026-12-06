package com.deltanexus.system.test;

import com.deltanexus.system.match.worldrule.DnWorldRules;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldRuleConfig;
import com.deltanexus.system.match.worldrule.WorldRuleService;
import com.deltanexus.system.match.worldrule.WorldSystem;
import com.deltanexus.system.network.packet.C2SSetWorldRulePacket;
import com.deltanexus.system.network.packet.S2CWorldRulesPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.network.FriendlyByteBuf;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * W1-B 世界规则 GameTest（8 个用例，全部不依赖区块世界，纯逻辑 + 序列化）。
 *
 * <p>接线由 Lead 在 {@code DeltaNexus#gatherTestClasses} 里加一行
 * {@code WorldRuleTests.register()}（与既有 {@code DecryptRegressionTests.register()} 同模式）。</p>
 */
public class WorldRuleTests {

    public static void register() {
        GameTestRegistry.register(WorldRuleTests.class);
    }

    private static final String TEST_DIMENSION = "minecraft:the_nether";

    private static final Path TEST_DIR = Path.of("build", "test-worldrule");

    // ---------------------------------------------------------------- 1. 默认全开

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldrule_default_all_enabled(GameTestHelper helper) {
        WorldRuleConfig config = new WorldRuleConfig(TEST_DIR.resolve("default.json"));
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            if (!config.enabled("minecraft:overworld", feature) || !config.defaultOf(feature)) {
                helper.fail("默认应全开，但 " + feature.id() + " 为关");
                return;
            }
        }
        if (!config.dimensionIds().isEmpty()) {
            helper.fail("初始不应有维度覆盖：" + config.dimensionIds());
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 2. 按维度覆盖

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldrule_dimension_override(GameTestHelper helper) {
        WorldRuleConfig config = new WorldRuleConfig(TEST_DIR.resolve("override.json"));
        config.setDimension(TEST_DIMENSION, WorldFeature.WAREHOUSE, false);
        if (config.enabled(TEST_DIMENSION, WorldFeature.WAREHOUSE)) {
            helper.fail("下界仓库应被关闭");
            return;
        }
        if (!config.enabled("minecraft:overworld", WorldFeature.WAREHOUSE)) {
            helper.fail("主世界仓库不应受影响（覆盖只对目标维度生效）");
            return;
        }
        if (!config.enabled(TEST_DIMENSION, WorldFeature.TRADE)) {
            helper.fail("同维度未覆盖的功能应回落到默认（开）");
            return;
        }
        if (config.dimensionOverride(TEST_DIMENSION, WorldFeature.TRADE) != null) {
            helper.fail("未显式设置的功能不应有覆盖值");
            return;
        }
        if (!config.dimensionIds().contains(TEST_DIMENSION)) {
            helper.fail("维度覆盖表应包含 " + TEST_DIMENSION);
            return;
        }
        // 清除后回到默认
        if (!config.clearDimension(TEST_DIMENSION) || config.dimensionIds().contains(TEST_DIMENSION)) {
            helper.fail("clearDimension 应移除维度覆盖");
            return;
        }
        if (!config.enabled(TEST_DIMENSION, WorldFeature.WAREHOUSE)) {
            helper.fail("清除覆盖后应回到默认（开）");
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 3. 未知维度回落默认

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldrule_unknown_dimension_falls_back_to_default(GameTestHelper helper) {
        WorldRuleConfig config = new WorldRuleConfig(TEST_DIR.resolve("unknown.json"));
        config.setDefault(WorldFeature.TRADE, false);
        if (config.enabled("deltanexus:not_a_dimension", WorldFeature.TRADE)) {
            helper.fail("未知维度应回落 default（false）");
            return;
        }
        if (!config.enabled("deltanexus:not_a_dimension", WorldFeature.WAREHOUSE)) {
            helper.fail("未改 default 的功能在未知维度应为开");
            return;
        }
        // 同维度一旦有覆盖，就优先用覆盖
        config.setDimension(TEST_DIMENSION, WorldFeature.TRADE, true);
        if (!config.enabled(TEST_DIMENSION, WorldFeature.TRADE)) {
            helper.fail("有维度覆盖时应优先用覆盖值");
            return;
        }
        // 维度 id 大小写/空白不敏感
        config.setDimension("  Minecraft:The_Nether  ", WorldFeature.WAREHOUSE, false);
        if (config.enabled("minecraft:the_nether", WorldFeature.WAREHOUSE)) {
            helper.fail("维度 id 归一化应大小写/空白不敏感");
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 4. 功能 id 稳定/唯一

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldrule_feature_ids_stable(GameTestHelper helper) {
        Set<String> ids = new HashSet<>();
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            String id = feature.id();
            if (!id.equals(id.toLowerCase(Locale.ROOT)) || !id.matches("[a-z0-9_]+")) {
                helper.fail("功能 id 必须是小写 [a-z0-9_]：" + id);
                return;
            }
            if (!ids.add(id)) {
                helper.fail("功能 id 重复：" + id);
                return;
            }
            if (WorldFeature.byId(id) != feature) {
                helper.fail("byId 往返失败：" + id);
                return;
            }
            if (WorldFeature.byId(" " + id + " ") != feature) {
                helper.fail("byId 应忽略首尾空白：" + id);
                return;
            }
        }
        if (ids.size() != WorldFeature.values().length) {
            helper.fail("id 数量与枚举数量不一致");
            return;
        }
        if (WorldFeature.byId(null) != null || WorldFeature.byId("no_such_feature") != null) {
            helper.fail("未知 id 必须返回 null（不静默回退）");
            return;
        }
        if (WorldFeature.byId("SAFE_BOX") != WorldFeature.SAFE_BOX) {
            helper.fail("byId 应大小写不敏感");
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 5. 损坏/缺失配置的兜底

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldrule_reload_invalid_json_falls_back(GameTestHelper helper) {
        Path invalid = TEST_DIR.resolve("invalid.json");
        Path missing = TEST_DIR.resolve("missing").resolve("world_rules.json");
        WorldRuleConfig config;
        WorldRuleConfig missingConfig;
        try {
            Files.createDirectories(TEST_DIR);
            Files.writeString(invalid, "{ this is not valid json ", StandardCharsets.UTF_8);
            config = new WorldRuleConfig(invalid);
            Files.deleteIfExists(missing);
            missingConfig = new WorldRuleConfig(missing);
        } catch (Throwable t) {
            helper.fail("准备世界规则测试文件失败：" + t);
            return;
        }

        config.reload(); // 语法非法 → 不抛异常，回退默认
        if (!config.enabled("minecraft:overworld", WorldFeature.WAREHOUSE)) {
            helper.fail("JSON 语法非法时应整体回退默认（全开）");
            return;
        }
        config.applyJson(null); // 结构非法（null）也不崩
        config.setDimension(TEST_DIMENSION, WorldFeature.GEAR, false);
        config.setDefault(WorldFeature.LOOT, false);
        config.reload(); // 再次从坏文件加载 → 重置内存表
        if (!config.enabled(TEST_DIMENSION, WorldFeature.GEAR) || !config.defaultOf(WorldFeature.LOOT)) {
            helper.fail("从坏文件 reload 应重置内存表");
            return;
        }

        missingConfig.reload(); // 缺失 → 写出默认文件
        if (!Files.exists(missing)) {
            helper.fail("配置文件缺失时应写出默认 JSON");
            return;
        }
        if (!missingConfig.enabled("minecraft:overworld", WorldFeature.EXTRACT)) {
            helper.fail("新写出的默认配置应全开");
            return;
        }

        try {
            Files.deleteIfExists(invalid);
            Files.deleteIfExists(missing);
        } catch (Throwable ignored) {
            // 清理失败不影响结论
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 6. 缓存失效后重建

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldrule_cache_invalidated_rebuilds(GameTestHelper helper) {
        String dimension = "deltanexus:test_cache_dim";
        WorldRuleConfig config = WorldRuleConfig.get();
        config.clearDimension(dimension);
        WorldRuleService.invalidate();
        if (!WorldRuleService.enabledByDimension(dimension, WorldFeature.WAREHOUSE)) {
            helper.fail("默认应为开");
            return;
        }
        config.setDimension(dimension, WorldFeature.WAREHOUSE, false);
        if (!WorldRuleService.enabledByDimension(dimension, WorldFeature.WAREHOUSE)) {
            helper.fail("未清缓存时应命中旧值（开）");
            return;
        }
        WorldRuleService.invalidate();
        if (WorldRuleService.enabledByDimension(dimension, WorldFeature.WAREHOUSE)) {
            helper.fail("invalidate 后应读到新值（关）");
            return;
        }
        config.clearDimension(dimension);
        WorldRuleService.invalidate();
        if (!WorldRuleService.enabledByDimension(dimension, WorldFeature.WAREHOUSE)) {
            helper.fail("清理后应回到默认（开）");
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 7. 同步包位图往返

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldrule_packet_mask_roundtrip(GameTestHelper helper) {
        // 位图位序唯一且非零
        long seen = 0L;
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            long bit = S2CWorldRulesPacket.bit(feature);
            if (bit == 0L || (seen & bit) != 0L) {
                helper.fail("位图位序冲突：" + feature.id());
                return;
            }
            seen |= bit;
        }
        if (Long.bitCount(seen) != WorldFeature.values().length) {
            helper.fail("位图位数与功能数量不一致");
            return;
        }
        long mask = S2CWorldRulesPacket.maskOf(Arrays.asList(WorldFeature.WAREHOUSE, WorldFeature.TRADE));
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            S2CWorldRulesPacket.encode(new S2CWorldRulesPacket(mask), buffer);
            S2CWorldRulesPacket decoded = S2CWorldRulesPacket.decode(buffer);
            if (decoded.mask != mask) {
                helper.fail("位图往返不一致：" + mask + " != " + decoded.mask);
                return;
            }
            if (!decoded.isEnabled(WorldFeature.WAREHOUSE) || decoded.isEnabled(WorldFeature.GEAR)) {
                helper.fail("位图解码后开关判断错误");
                return;
            }
            if (buffer.readableBytes() != 0) {
                helper.fail("协议应恰好 8 字节，剩余 " + buffer.readableBytes());
                return;
            }
        } finally {
            buffer.release();
        }
        FriendlyByteBuf allBuffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            S2CWorldRulesPacket.encode(new S2CWorldRulesPacket(-1L), allBuffer);
            if (S2CWorldRulesPacket.decode(allBuffer).mask != -1L) {
                helper.fail("全开位图往返失败");
                return;
            }
        } finally {
            allBuffer.release();
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 9. W7 新增功能开关

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldrule_w7_features_toggle(GameTestHelper helper) {
        // W7 新增的四个「现有功能」开关必须存在、默认开、可按维度单独关闭。
        // B12-A（用户 m14724）：BALLISTIC / BULLET 两位随子弹分级与弹甲系统一起删除，剩两位。
        WorldFeature[] w7 = {
                WorldFeature.LOOT_SEARCH, WorldFeature.CONTAINER
        };
        WorldRuleConfig config = new WorldRuleConfig(TEST_DIR.resolve("w7.json"));
        for (WorldFeature feature : w7) {
            if (WorldFeature.byId(feature.id()) != feature) {
                helper.fail("W7 功能 id 往返失败：" + feature.id());
                return;
            }
            if (!config.enabled("minecraft:overworld", feature)) {
                helper.fail("W7 功能默认应全开：" + feature.id());
                return;
            }
            config.setDimension(TEST_DIMENSION, feature, false);
            if (config.enabled(TEST_DIMENSION, feature)) {
                helper.fail("W7 功能应能按维度关闭：" + feature.id());
                return;
            }
            if (!config.enabled("minecraft:overworld", feature)) {
                helper.fail("关闭 " + feature.id() + " 不应影响其他维度");
                return;
            }
            config.setDimension(TEST_DIMENSION, feature, true);
            if (!config.enabled(TEST_DIMENSION, feature)) {
                helper.fail("W7 功能应能按维度重新开启：" + feature.id());
                return;
            }
        }
        long mask = S2CWorldRulesPacket.maskOf(Arrays.asList(w7));
        if (Long.bitCount(mask) != w7.length) {
            helper.fail("W7 位图位数错误：" + Long.bitCount(mask));
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 8. gamerule 注册

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldrule_gamerule_registered(GameTestHelper helper) {
        DnWorldRules.init();
        DnWorldRules.init(); // 重复调用幂等
        if (DnWorldRules.WORLD_RULES == null) {
            helper.fail("dnWorldRules gamerule 未注册");
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 10. W12 系统分组

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldrule_system_grouping_covers_all_features(GameTestHelper helper) {
        // 1) 每个功能都必须有归属，且 byId 往返一致
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            WorldSystem system = feature.system();
            if (system == null) {
                helper.fail("功能缺少系统归属：" + feature.id());
                return;
            }
            if (WorldRuleService.systemOf(feature) != system) {
                helper.fail("systemOf 与 feature.system() 不一致：" + feature.id());
                return;
            }
            if (WorldSystem.byId(system.id()) != system) {
                helper.fail("WorldSystem.byId 往返失败：" + system.id());
                return;
            }
        }
        // 2) 两个专属组都含共用功能；专属功能只出现在自己组
        List<WorldFeature> raid = WorldRuleService.featuresFor(WorldSystem.RAID);
        List<WorldFeature> bomb = WorldRuleService.featuresFor(WorldSystem.BOMB);
        List<WorldFeature> all = WorldRuleService.featuresFor(WorldSystem.BOTH);
        if (raid.size() == all.size() || bomb.size() == all.size()) {
            helper.fail("RAID/BOMB 组不应等于全量组（应有对方专属功能被排除）");
            return;
        }
        if (!raid.contains(WorldFeature.RAID) || !raid.contains(WorldFeature.EXTRACT)) {
            helper.fail("RAID 组应包含 RAID 与 EXTRACT");
            return;
        }
        if (raid.contains(WorldFeature.BOMB)) {
            helper.fail("RAID 组不应包含 BOMB 专属功能");
            return;
        }
        if (!bomb.contains(WorldFeature.BOMB) || bomb.contains(WorldFeature.RAID)
                || bomb.contains(WorldFeature.EXTRACT)) {
            helper.fail("BOMB 组应只含 BOMB 与共用功能");
            return;
        }
        if (all.size() != WorldFeature.values().length) {
            helper.fail("BOTH 组应包含全部功能，实际 " + all.size());
            return;
        }
        if (!raid.containsAll(WorldRuleService.featuresFor(WorldSystem.BOTH).stream()
                .filter(feature -> feature.system() == WorldSystem.BOTH).toList())) {
            helper.fail("RAID 组应包含全部共用功能");
            return;
        }
        // 3) 分组位图仍是 64 位布局的子集，且两组并集 = 全量
        long fullMask = WorldRuleService.maskOf(WorldSystem.BOTH);
        long raidMask = WorldRuleService.maskOf(WorldSystem.RAID);
        long bombMask = WorldRuleService.maskOf(WorldSystem.BOMB);
        if ((raidMask & ~fullMask) != 0L || (bombMask & ~fullMask) != 0L) {
            helper.fail("分组位图必须是全量位图的子集（64 位协议兼容）");
            return;
        }
        if ((raidMask | bombMask) != fullMask) {
            helper.fail("RAID ∪ BOMB 应覆盖全部功能位");
            return;
        }
        long sharedMask = 0L;
        for (WorldFeature feature : all) {
            if (feature.system() == WorldSystem.BOTH) {
                sharedMask |= 1L << feature.ordinal();
            }
        }
        if ((raidMask & bombMask) != sharedMask) {
            helper.fail("两组交集应仅为共用功能");
            return;
        }
        if (fullMask != S2CWorldRulesPacket.maskOf(Arrays.asList(WorldFeature.valuesCopy()))) {
            helper.fail("全量分组位图应与同步包位图布局一致");
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 12. W16 游戏内改开关包往返

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldrule_set_packet_roundtrip(GameTestHelper helper) {
        // 游戏内界面改开关走 C2S：维度 + 功能 id + 目标状态，必须无损往返且字段顺序固定
        C2SSetWorldRulePacket msg =
                new C2SSetWorldRulePacket("minecraft:the_nether", "safe_box", false);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            C2SSetWorldRulePacket.encode(msg, buffer);
            C2SSetWorldRulePacket decoded = C2SSetWorldRulePacket.decode(buffer);
            if (!"minecraft:the_nether".equals(decoded.dimensionId)) {
                helper.fail("维度 id 往返失败：" + decoded.dimensionId);
                return;
            }
            if (!"safe_box".equals(decoded.featureId)) {
                helper.fail("功能 id 往返失败：" + decoded.featureId);
                return;
            }
            if (decoded.enabled) {
                helper.fail("关闭状态往返失败");
                return;
            }
            if (buffer.readableBytes() != 0) {
                helper.fail("协议应恰好读完，剩余 " + buffer.readableBytes());
                return;
            }
        } finally {
            buffer.release();
        }
        // 开启状态同样要能往返；功能 id 必须能解析回枚举（服务端据此落盘）
        FriendlyByteBuf onBuffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            C2SSetWorldRulePacket.encode(
                    new C2SSetWorldRulePacket(TEST_DIMENSION, WorldFeature.LOOT.id(), true), onBuffer);
            C2SSetWorldRulePacket decoded = C2SSetWorldRulePacket.decode(onBuffer);
            if (!decoded.enabled || WorldFeature.byId(decoded.featureId) != WorldFeature.LOOT) {
                helper.fail("开启状态或功能 id 解析失败：" + decoded.featureId);
                return;
            }
        } finally {
            onBuffer.release();
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 13. 世界规则界面的分组互斥（B12-B）

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldrule_ui_groups_are_disjoint_and_complete(GameTestHelper helper) {
        // 契约：界面上每个功能开关恰好出现一次。
        //
        // ★ 为什么这条必须测：`WorldSystem.BOTH.includes()` 对**任何**功能都返回 true（BOTH 组的语义
        // 就是「两个系统都要有」），所以拿 `feature.inSystem(group)` 当分组判据会让 15 个开关
        // 在三个组里各出现一遍。原 ModularUI 版界面正是踩了这个坑（B7 首跑红），
        // B12-B 的 DnWorldRuleScreen 改成 `feature.system() == group` 才对。
        //
        // 判据分两半：① 每个功能只能落进一个组；② 三个组的并集必须等于全集（不能漏）。
        java.util.Set<WorldFeature> seen = new java.util.HashSet<>();
        int total = 0;
        for (WorldSystem group : WorldSystem.values()) {
            for (WorldFeature feature : WorldFeature.values()) {
                if (feature.system() != group) {
                    continue;
                }
                total++;
                if (!seen.add(feature)) {
                    helper.fail("功能 " + feature.id() + " 在多个分组里出现");
                    return;
                }
            }
        }
        if (total != WorldFeature.values().length) {
            helper.fail("分组后开关数 " + total + " != 功能总数 " + WorldFeature.values().length);
            return;
        }
        // 反面判据：BOTH.includes() 恒真这件事本身也是契约的一部分，写死在这里防止有人
        // 哪天「顺手把 includes 修好」而让这条用例失去意义。
        for (WorldFeature feature : WorldFeature.values()) {
            if (!feature.inSystem(WorldSystem.BOTH)) {
                helper.fail("BOTH.includes() 应当对任何功能为真：" + feature.id());
                return;
            }
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 11. W12 分组掩码按维度

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldrule_group_mask_matches_full_mask(GameTestHelper helper) {
        // 无维度上下文（null level）时按「全开」处理，等价于全开掩码
        if (WorldRuleService.maskFor((net.minecraft.world.level.Level) null, WorldSystem.RAID)
                != WorldRuleService.maskOf(WorldSystem.RAID)) {
            helper.fail("null level 下 RAID 组掩码应等于全开掩码");
            return;
        }
        if (WorldRuleService.maskFor((net.minecraft.world.level.Level) null, WorldSystem.BOMB)
                != WorldRuleService.maskOf(WorldSystem.BOMB)) {
            helper.fail("null level 下 BOMB 组掩码应等于全开掩码");
            return;
        }
        if (!WorldRuleService.enabledFor((net.minecraft.world.level.Level) null, WorldSystem.BOMB)) {
            helper.fail("null level 下分组应视为开启");
            return;
        }
        if (WorldRuleService.enabledFor((net.minecraft.world.level.Level) null, null) == false) {
            helper.fail("null 分组应按 BOTH 处理且为开");
            return;
        }
        // 与老 API 的关系：全量掩码 = 每组取并集（位序不变）
        long full = WorldRuleService.maskFor((net.minecraft.world.level.Level) null);
        if ((WorldRuleService.maskFor((net.minecraft.world.level.Level) null, WorldSystem.RAID)
                | WorldRuleService.maskFor((net.minecraft.world.level.Level) null, WorldSystem.BOMB)) != full) {
            helper.fail("两组掩码并集应等于全量掩码");
            return;
        }
        helper.succeed();
    }
}
