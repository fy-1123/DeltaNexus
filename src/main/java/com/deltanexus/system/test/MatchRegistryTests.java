package com.deltanexus.system.test;

import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.core.MatchLobbyEntry;
import com.deltanexus.system.match.core.MatchLobbyService;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.core.MatchStatus;
import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 摸金注册表 / 全局规则 / 战局定义 的 GameTest（0.6.0Beta W2-A）。
 *
 * <p>全部数据落在 {@code build/tmp-w2a-*} 临时目录，测试结束递归删除；<b>绝不触碰真实
 * {@code config/deltanexus/}</b>。每个用例结束都清空 {@link MatchRegistry} 与
 * {@link MatchManager}，避免跨用例污染。</p>
 */
public final class MatchRegistryTests {

    /** 由 {@code DeltaNexus} 构造器调用，注册本类全部用例。 */
    public static void register() {
        GameTestRegistry.register(MatchRegistryTests.class);
    }

    // ------------------------------------------------------------------
    // 装载 / 示例生成 / 容错
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void exampleGeneratedWhenRaidsDirMissing(GameTestHelper helper) {
        Path base = tempBase("example");
        try {
            MatchRegistry.loadFrom(base);
            Path example = base.resolve(MatchRegistry.RAIDS_DIR).resolve(MatchRegistry.EXAMPLE_ID + ".json");
            if (!Files.exists(example)) {
                helper.fail("缺失 raids 目录时应生成 example.json，实际未生成");
                return;
            }
            if (MatchRegistry.byId(MatchRegistry.EXAMPLE_ID).isEmpty()) {
                helper.fail("example 定义应被装载");
                return;
            }
            RaidDefinition exampleDef = MatchRegistry.byId(MatchRegistry.EXAMPLE_ID).orElseThrow();
            if (exampleDef.enabled()) {
                helper.fail("示例定义应为 enabled=false");
                return;
            }
            if (exampleDef.type() != MatchType.RAID) {
                helper.fail("示例定义 type 应为 RAID");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("exampleGeneratedWhenRaidsDirMissing: " + e);
        } finally {
            cleanup(base);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void loadAllReadsEveryValidDefinition(GameTestHelper helper) {
        Path base = tempBase("loadall");
        try {
            Path raids = base.resolve(MatchRegistry.RAIDS_DIR);
            writeJson(raids.resolve("alpha.json"), RaidDefinition.defaultJson("alpha", true));
            JsonObject betaJson = RaidDefinition.defaultJson("beta", true);
            betaJson.addProperty("duration_seconds", 120L);
            writeJson(raids.resolve("beta.json"), betaJson);

            MatchRegistry.loadFrom(base);
            if (MatchRegistry.all().size() != 2) {
                helper.fail("应装载 2 个定义，实际 " + MatchRegistry.all().size());
                return;
            }
            RaidDefinition alpha = MatchRegistry.definition("alpha");
            RaidDefinition beta = MatchRegistry.definition("beta");
            if (alpha == null || beta == null) {
                helper.fail("alpha / beta 应都能按 id 查到");
                return;
            }
            if (beta.durationSeconds() != 120L) {
                helper.fail("beta.durationSeconds 应为 120，实际 " + beta.durationSeconds());
                return;
            }
            if (!alpha.displayNameKey().contains("alpha")) {
                helper.fail("display_name 缺省应回退为 match.<id>");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("loadAllReadsEveryValidDefinition: " + e);
        } finally {
            cleanup(base);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void brokenAndForeignDefinitionsAreSkipped(GameTestHelper helper) {
        Path base = tempBase("broken");
        try {
            Path raids = base.resolve(MatchRegistry.RAIDS_DIR);
            writeJson(raids.resolve("good.json"), RaidDefinition.defaultJson("good", true));
            // 非法 JSON：应跳过
            Files.createDirectories(raids);
            Files.writeString(raids.resolve("broken.json"), "{not json", StandardCharsets.UTF_8);
            // type 不是 raid：应跳过
            JsonObject bomb = RaidDefinition.defaultJson("notraid", true);
            bomb.addProperty("type", "bomb");
            writeJson(raids.resolve("notraid.json"), bomb);

            MatchRegistry.loadFrom(base);
            if (MatchRegistry.byId("good").isEmpty()) {
                helper.fail("good 定义应被装载");
                return;
            }
            if (MatchRegistry.byId("broken").isPresent() || MatchRegistry.byId("notraid").isPresent()) {
                helper.fail("损坏 / 非 raid 定义应被跳过");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("brokenAndForeignDefinitionsAreSkipped: " + e);
        } finally {
            cleanup(base);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void byIdHandlesMissingAndNull(GameTestHelper helper) {
        Path base = tempBase("byid");
        try {
            writeJson(base.resolve(MatchRegistry.RAIDS_DIR).resolve("alpha.json"),
                    RaidDefinition.defaultJson("alpha", true));
            MatchRegistry.loadFrom(base);
            if (MatchRegistry.byId("nope").isPresent()) {
                helper.fail("不存在的 id 应返回 empty");
                return;
            }
            if (MatchRegistry.byId(null).isPresent() || MatchRegistry.definition(null) != null) {
                helper.fail("null id 应安全返回 empty/null");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("byIdHandlesMissingAndNull: " + e);
        } finally {
            cleanup(base);
        }
    }

    // ------------------------------------------------------------------
    // 管理写操作
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void createRejectsBadAndDuplicateIds(GameTestHelper helper) {
        Path base = tempBase("create");
        try {
            MatchRegistry.loadFrom(base);
            if (MatchRegistry.create("beta", MatchType.RAID)) {
                // beta 合法，应成功
            } else {
                helper.fail("合法 id 应创建成功");
                return;
            }
            if (MatchRegistry.create("beta", MatchType.RAID)) {
                helper.fail("重复 id 应拒绝");
                return;
            }
            if (MatchRegistry.create("Bad Id!", MatchType.RAID)) {
                helper.fail("非法 id 应拒绝");
                return;
            }
            if (MatchRegistry.create("bomb1", MatchType.BOMB)) {
                helper.fail("当前不支持创建 BOMB 定义");
                return;
            }
            if (!Files.exists(base.resolve(MatchRegistry.RAIDS_DIR).resolve("beta.json"))) {
                helper.fail("create 应落盘 beta.json");
                return;
            }
            if (MatchRegistry.byId("beta").isEmpty()) {
                helper.fail("create 后应立即可查");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("createRejectsBadAndDuplicateIds: " + e);
        } finally {
            cleanup(base);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void deleteUnloadsDefinitionAndStopsInstance(GameTestHelper helper) {
        Path base = tempBase("delete");
        try {
            // start 会读全局规则；先注入临时 global.json 避免触碰真实 config/
            Path global = base.resolve("global.json");
            MatchGlobalConfig.writeDefaultIfMissing(global);
            MatchGlobalConfig.reload(global);

            writeJson(base.resolve(MatchRegistry.RAIDS_DIR).resolve("alpha.json"),
                    RaidDefinition.defaultJson("alpha", true));
            MatchRegistry.loadFrom(base);
            if (!MatchRegistry.start("alpha", 1000L)) {
                helper.fail("start 应成功");
                return;
            }
            if (MatchManager.byId("alpha").isEmpty()) {
                helper.fail("start 后 MatchManager 应有实例");
                return;
            }
            if (MatchRegistry.start("alpha", 2000L)) {
                helper.fail("同名实例运行中应拒绝重复 start");
                return;
            }
            if (!MatchRegistry.delete("alpha")) {
                helper.fail("delete 应成功");
                return;
            }
            if (MatchRegistry.byId("alpha").isPresent()) {
                helper.fail("delete 后定义应卸载");
                return;
            }
            if (MatchManager.byId("alpha").isPresent()) {
                helper.fail("delete 后实例应注销");
                return;
            }
            if (Files.exists(base.resolve(MatchRegistry.RAIDS_DIR).resolve("alpha.json"))) {
                helper.fail("delete 应删除定义文件");
                return;
            }
            if (MatchRegistry.delete("alpha")) {
                helper.fail("重复 delete 应返回 false");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("deleteUnloadsDefinitionAndStopsInstance: " + e);
        } finally {
            cleanup(base);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void saveRoundTripKeepsRaidFields(GameTestHelper helper) {
        Path base = tempBase("save");
        try {
            MatchRegistry.loadFrom(base);
            JsonObject json = RaidDefinition.defaultJson("gamma", true);
            json.addProperty("duration_seconds", 240L);
            JsonObject access = json.getAsJsonObject("access_value");
            access.addProperty("min", 100L);
            access.addProperty("max", 5000L);
            RaidDefinition updated = RaidDefinition.fromJson(json, "gamma");
            if (updated == null) {
                helper.fail("构造 gamma 定义失败");
                return;
            }
            if (!MatchRegistry.save(updated)) {
                helper.fail("save 应成功");
                return;
            }
            MatchRegistry.loadFrom(base);
            RaidDefinition reloaded = MatchRegistry.definition("gamma");
            if (reloaded == null) {
                helper.fail("save 后重新装载应能读到 gamma");
                return;
            }
            if (reloaded.durationSeconds() != 240L || reloaded.minValue() != 100L
                    || reloaded.maxValue() != 5000L) {
                helper.fail("save 往返字段丢失：duration=" + reloaded.durationSeconds()
                        + " min=" + reloaded.minValue() + " max=" + reloaded.maxValue());
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("saveRoundTripKeepsRaidFields: " + e);
        } finally {
            cleanup(base);
        }
    }

    // ------------------------------------------------------------------
    // RaidDefinition 容错 / access_value
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raidDefinitionFillsDefaults(GameTestHelper helper) {
        RaidDefinition def = RaidDefinition.fromJson(new JsonObject(), "fallback");
        if (def == null) {
            helper.fail("空 JSON + 文件名兜底应能构造定义");
            return;
        }
        if (!"fallback".equals(def.id())) {
            helper.fail("id 应回退为文件名，实际 " + def.id());
            return;
        }
        if (def.type() != MatchType.RAID) {
            helper.fail("默认 type 应为 RAID");
            return;
        }
        if (def.spawns().size() != 1) {
            helper.fail("缺省 spawns 应为 1 个默认点");
            return;
        }
        if (def.durationSeconds() != RaidDefinition.DEFAULT_DURATION_SECONDS) {
            helper.fail("缺省 duration_seconds 应为 " + RaidDefinition.DEFAULT_DURATION_SECONDS);
            return;
        }
        if (!def.enabled()) {
            helper.fail("缺省 enabled 应为 true");
            return;
        }
        if (def.minValue() != 0L || def.maxValue() != Long.MAX_VALUE) {
            helper.fail("缺省 access_value 应为 0..Long.MAX_VALUE");
            return;
        }
        if (RaidDefinition.fromJson(null, "x") != null) {
            helper.fail("null JSON 应返回 null");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raidDefinitionClampsAndDerivesPlayers(GameTestHelper helper) {
        JsonObject json = RaidDefinition.defaultJson("clamp", true);
        JsonObject team = json.getAsJsonObject("team");
        team.addProperty("min_size", 3);
        team.addProperty("max_size", 2);   // 应被夹到 3
        team.addProperty("min_teams", 2);
        team.addProperty("max_teams", 1);  // 应被夹到 2
        json.addProperty("duration_seconds", 0L); // 应被夹到 1
        RaidDefinition def = RaidDefinition.fromJson(json, "clamp");
        if (def == null) {
            helper.fail("clamp 定义构造失败");
            return;
        }
        if (def.team().maxSize() != 3 || def.team().maxTeams() != 2) {
            helper.fail("team 上下界应被夹紧：maxSize=" + def.team().maxSize()
                    + " maxTeams=" + def.team().maxTeams());
            return;
        }
        if (def.minPlayers() != 6 || def.maxPlayers() != 6) {
            helper.fail("人数应由 team 派生：minPlayers=" + def.minPlayers()
                    + " maxPlayers=" + def.maxPlayers());
            return;
        }
        if (def.durationSeconds() != 1L) {
            helper.fail("duration_seconds 应被夹到 1，实际 " + def.durationSeconds());
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void accessValueOverridesDefaults(GameTestHelper helper) {
        JsonObject json = RaidDefinition.defaultJson("value", true);
        JsonObject access = json.getAsJsonObject("access_value");
        access.addProperty("min", 100L);
        access.addProperty("max", 5000L);
        RaidDefinition def = RaidDefinition.fromJson(json, "value");
        if (def == null || def.minValue() != 100L || def.maxValue() != 5000L) {
            helper.fail("access_value 覆盖失败");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 全局规则
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void globalConfigDefaultsAndOverride(GameTestHelper helper) {
        Path base = tempBase("global");
        try {
            Path global = base.resolve("global.json");
            MatchGlobalConfig.writeDefaultIfMissing(global);
            if (!Files.exists(global)) {
                helper.fail("writeDefaultIfMissing 应写出 global.json");
                return;
            }
            MatchGlobalConfig config = MatchGlobalConfig.reload(global);
            if (config.raid().allowManualLeave() || !config.raid().resetSkillsOnStart()
                    || config.raid().maxConcurrentInstances() != 1) {
                helper.fail("raid 全局默认值不符：" + config.raid());
                return;
            }
            if (config.bomb().allowMidLeave() || !config.bomb().resetSkillCdPerRound()) {
                helper.fail("bomb 全局默认值不符：" + config.bomb());
                return;
            }
            if (!config.deathBox().enabled() || !"minecraft:chest".equals(config.deathBox().block())
                    || !"all".equals(config.deathBox().contents()) || config.deathBox().ownerOnly()
                    || config.deathBox().ownerOnlySeconds() != 0 || config.deathBox().despawnSeconds() != 0
                    || !config.deathBox().markerGlow() || !"drop".equals(config.deathBox().fallback())) {
                helper.fail("death_box 全局默认值不符：" + config.deathBox());
                return;
            }

            JsonObject custom = new JsonObject();
            JsonObject raid = new JsonObject();
            raid.addProperty("allow_manual_leave", true);
            raid.addProperty("reset_skills_on_start", false);
            raid.addProperty("max_concurrent_instances", 3);
            custom.add("raid", raid);
            JsonObject deathBox = new JsonObject();
            deathBox.addProperty("fallback", "keep");
            deathBox.addProperty("enabled", false);
            custom.add("death_box", deathBox);
            writeJson(global, custom);
            MatchGlobalConfig reloaded = MatchGlobalConfig.reload(global);
            if (!reloaded.raid().allowManualLeave() || reloaded.raid().resetSkillsOnStart()
                    || reloaded.raid().maxConcurrentInstances() != 3) {
                helper.fail("raid 全局覆盖失败：" + reloaded.raid());
                return;
            }
            if (reloaded.deathBox().enabled() || !"keep".equals(reloaded.deathBox().fallback())) {
                helper.fail("death_box 全局覆盖失败：" + reloaded.deathBox());
                return;
            }
            if (!reloaded.toJson().deepCopy().equals(reloaded.toJson())) {
                helper.fail("toJson 应稳定");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("globalConfigDefaultsAndOverride: " + e);
        } finally {
            // 全局快照是单例：测试用自定义值后会污染其它测试类（如 W2-C 死亡盒），
            // 因此删掉临时文件再 reload，让快照回到默认值（source 指向即将删除的临时路径无害）。
            restoreGlobalDefaults(base.resolve("global.json"));
            cleanup(base);
        }
    }

    // ------------------------------------------------------------------
    // W12：拆系统（大厅列表 / 指令树）
    // ------------------------------------------------------------------

    /**
     * 需求②③：大厅列出<b>全部 enabled 定义</b>（不只是运行中），禁用定义不出现；
     * 名称按配置字面量显示，旧翻译键回退 id；未开始的定义不可加入；两个系统不串台。
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void w12LobbyListsAllEnabledDefinitions(GameTestHelper helper) {
        Path base = tempBase("w12lobby");
        try {
            Path raids = base.resolve(MatchRegistry.RAIDS_DIR);
            JsonObject alpha = RaidDefinition.defaultJson("alpha", true);
            alpha.addProperty("display_name", "废弃工厂");
            writeJson(raids.resolve("alpha.json"), alpha);
            JsonObject beta = RaidDefinition.defaultJson("beta", true);
            // 旧 W2 示例形态：翻译键不再翻译，必须回退成 id（不能渲染成空白）
            beta.addProperty("display_name", "match.raid.beta.name");
            writeJson(raids.resolve("beta.json"), beta);
            writeJson(raids.resolve("gamma.json"), RaidDefinition.defaultJson("gamma", false));

            MatchRegistry.loadFrom(base);
            List<MatchLobbyEntry> entries = MatchLobbyService.entries(MatchType.RAID);
            if (entries.size() != 2) {
                helper.fail("大厅应列出 2 个 enabled 定义（禁用定义排除），实际 "
                        + entries.size() + "：" + entries.stream().map(MatchLobbyEntry::id).toList());
                return;
            }
            if (!entries.get(0).id().equals("alpha") || !entries.get(1).id().equals("beta")) {
                helper.fail("同状态条目应按 id 排序：" + entries.stream().map(MatchLobbyEntry::id).toList());
                return;
            }
            if (entries.stream().anyMatch(entry -> entry.id().equals("gamma"))) {
                helper.fail("enabled=false 的定义不应出现在大厅");
                return;
            }
            MatchLobbyEntry alphaEntry = entries.get(0);
            if (!"废弃工厂".equals(alphaEntry.displayName())) {
                helper.fail("字面量 display_name 应原样显示，实际 " + alphaEntry.displayName());
                return;
            }
            MatchLobbyEntry betaEntry = entries.get(1);
            if (!"beta".equals(betaEntry.displayName())) {
                helper.fail("旧翻译键 display_name 应回退 id，实际 " + betaEntry.displayName());
                return;
            }
            for (MatchLobbyEntry entry : entries) {
                if (entry.type() != MatchType.RAID) {
                    helper.fail("RAID 大厅条目类型应为 RAID：" + entry);
                    return;
                }
                // B10c：没有活实例的定义仍是「未开始」，但**可加入**（点下去服务端自动开局）。
                // 旧断言是「未开始不可加入」，那正是用户 m06735「无法进入」的根因。
                if (entry.status() != MatchStatus.NOT_STARTED || !entry.joinable()) {
                    helper.fail("没有活实例的定义应为「未开始」且可加入（自动开局）：" + entry);
                    return;
                }
                if (entry.players() != 0 || entry.secondsLeft() != 0) {
                    helper.fail("未开始条目人数/倒计时应为 0：" + entry);
                    return;
                }
            }
            // 两个系统分表：RAID 的定义不会跑到 BOMB 大厅里
            for (MatchLobbyEntry entry : MatchLobbyService.entries(MatchType.BOMB)) {
                if (entry.type() != MatchType.BOMB
                        || entry.id().equals("alpha") || entry.id().equals("beta")) {
                    helper.fail("BOMB 大厅不应出现 RAID 定义：" + entry);
                    return;
                }
            }
            if (MatchLobbyService.find(MatchType.RAID, "alpha").isEmpty()
                    || MatchLobbyService.find(MatchType.RAID, "gamma").isPresent()) {
                helper.fail("find 应只命中 enabled 定义");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("w12LobbyListsAllEnabledDefinitions: " + e);
        } finally {
            cleanup(base);
        }
    }

    /**
     * B10c（用户 m06735「无法进入」+ m06802「点加入就自动开一局」）：
     * 大厅里「还没 start 过」的定义必须可加入，且服务端能按定义自动开出实例。
     *
     * <p>守三条语义：</p>
     * <ol>
     *   <li>没有活实例的定义 → {@code status = NOT_STARTED} 但 {@code joinable = true}
     *       （旧实现这里是 false，玩家点下去只能收到「战局不存在」）；</li>
     *   <li>{@link MatchRegistry#start} 能把该定义开成实例，开完 {@code joinable} 仍为 true
     *       （此时进 QUEUED，仍属「未开始」）；</li>
     *   <li>{@code enabled = false} 的定义既不出现在大厅，也开不起来。</li>
     * </ol>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void b10cNotStartedDefinitionIsJoinable(GameTestHelper helper) {
        Path base = tempBase("b10c-join");
        try {
            Path raids = base.resolve(MatchRegistry.RAIDS_DIR);
            writeJson(raids.resolve("factory.json"), RaidDefinition.defaultJson("factory", true));
            writeJson(raids.resolve("ghost.json"), RaidDefinition.defaultJson("ghost", false));
            MatchRegistry.loadFrom(base);
            MatchManager.clear();

            // ① 无实例：未开始 + 可加入
            MatchLobbyEntry before = MatchLobbyService.find(MatchType.RAID, "factory").orElse(null);
            if (before == null) {
                helper.fail("enabled 定义应出现在大厅");
                return;
            }
            if (before.status() != MatchStatus.NOT_STARTED || !before.joinable()) {
                helper.fail("未 start 过的定义应是「未开始」且可加入（B10c），实际 " + before);
                return;
            }
            if (before.players() != 0 || before.secondsLeft() != 0) {
                helper.fail("无实例时人数/倒计时应为 0，实际 " + before);
                return;
            }

            // ② 自动开局能成功，开完仍在「未开始」（IDLE，可继续加入）
            long now = System.currentTimeMillis();
            if (!MatchRegistry.start("factory", now)) {
                helper.fail("start 应能按定义开出实例");
                return;
            }
            MatchLobbyEntry after = MatchLobbyService.find(MatchType.RAID, "factory").orElse(null);
            if (after == null) {
                helper.fail("开局后仍应在大厅里");
                return;
            }
            if (after.status() != MatchStatus.NOT_STARTED || !after.joinable()) {
                helper.fail("刚开局（IDLE）应仍是「未开始」且可加入，实际 " + after);
                return;
            }

            // ③ 禁用定义：不进大厅，也不在「可自动开局」的范围里。
            // 注意：MatchRegistry.start 本身**不**拦 enabled —— 管理指令 /dn raid start 保留
            // 「手动强开」的能力。拦 enabled 的是自动开局路径（C2SMatchJoinPacket.autoStart），
            // 这里断言的是「定义可见性」这一层契约。
            if (MatchLobbyService.find(MatchType.RAID, "ghost").isPresent()) {
                helper.fail("enabled=false 的定义不应出现在大厅");
                return;
            }
            RaidDefinition ghost = MatchRegistry.definition("ghost");
            if (ghost == null) {
                helper.fail("enabled=false 的定义仍应能被 definition() 取到（管理指令要用）");
                return;
            }
            if (ghost.enabled()) {
                helper.fail("ghost 定义应为 enabled=false");
                return;
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("b10cNotStartedDefinitionIsJoinable: " + e);
        } finally {
            cleanup(base);
        }
    }

    /**
     * 需求①：{@code /dn raid} 与 {@code /dn bomb} 是独立根节点；{@code /dn match}、
     * {@code /dn extract}、{@code /dn ballistic} 全部删除；撤离点管理挪到 {@code /dn raid extract ...}。
     * B12-A（用户 m14724）起 {@code /dn bullet} 也随子弹分级系统一起删除。
     *
     * <p>B8 变更（用户 m03783）：{@code /dn admin} 重新作为**管理指令统一入口**出现，是 4 个顶层
     * （{@code /dn} 终端 / {@code admin} / {@code config} / {@code help}）之一，用 {@code redirect}
     * 镜像旧节点而非复制节点树。所以本用例从「admin 必须不存在」改成「admin 必须存在且能重定向」。
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void w12CommandTreeRaidBombWithoutAdmin(GameTestHelper helper) {
        var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
        var dn = dispatcher.getRoot().getChild("dn");
        if (dn == null) {
            helper.fail("/dn 根指令应存在");
            return;
        }
        String[] removed = {"match", "extract", "ballistic", "bullet"};
        for (String name : removed) {
            if (dn.getChild(name) != null) {
                helper.fail("/dn " + name + " 应已删除（W12 拆系统 / 清理旧弹甲分级）");
                return;
            }
        }
        // B8：/dn admin 是管理指令统一入口，必须存在且每个子节点都指向真实节点（redirect）。
        var admin = dn.getChild("admin");
        if (admin == null) {
            helper.fail("/dn admin 应作为管理指令统一入口存在（B8）");
            return;
        }
        var raid = dn.getChild("raid");
        var bomb = dn.getChild("bomb");
        if (raid == null || bomb == null) {
            helper.fail("/dn raid 与 /dn bomb 都应是独立根节点");
            return;
        }
        var adminRaid = admin.getChild("raid");
        if (adminRaid == null || adminRaid.getRedirect() == null) {
            helper.fail("/dn admin raid 应 redirect 到 /dn raid（不复制节点树）");
            return;
        }
        if (adminRaid.getRedirect() != raid) {
            helper.fail("/dn admin raid 的 redirect 目标应是 /dn raid 本身");
            return;
        }
        if (raid.getChild("extract") == null) {
            helper.fail("撤离点管理应挂在 /dn raid extract");
            return;
        }
        for (String child : new String[]{"list", "info", "create", "delete", "start", "stop", "reset", "edit"}) {
            if (raid.getChild(child) == null) {
                helper.fail("/dn raid " + child + " 缺失");
                return;
            }
        }
        for (String child : new String[]{"list", "start", "stop", "reset", "edit"}) {
            if (bomb.getChild(child) == null) {
                helper.fail("/dn bomb " + child + " 缺失");
                return;
            }
        }
        helper.succeed();
    }

    /**
     * W15 D9：战局「未创建」时，大厅条目的准入价值区间应取定义里的 {@code access_value}，
     * 不能恒为 0（用户反馈：大厅价值区间一直显示 0）。
     */
    @GameTest(template = "empty")
    public void w15LobbyValueRangeFromDefinition(GameTestHelper helper) {
        Path base = tempBase("w15value");
        try {
            Path raids = base.resolve(MatchRegistry.RAIDS_DIR);
            JsonObject def = RaidDefinition.defaultJson("value_raid", true);
            JsonObject access = new JsonObject();
            access.addProperty("min", 1200L);
            access.addProperty("max", 5000L);
            def.add("access_value", access);
            writeJson(raids.resolve("value_raid.json"), def);

            MatchRegistry.loadFrom(base);
            List<MatchLobbyEntry> entries = MatchLobbyService.entries(MatchType.RAID);
            if (entries.size() != 1) {
                helper.fail("大厅应列出 1 个 enabled 定义，实际 " + entries.size());
                return;
            }
            MatchLobbyEntry entry = entries.get(0);
            if (entry.status() != MatchStatus.NOT_STARTED) {
                helper.fail("没有活实例时应为 NOT_STARTED，实际 " + entry.status());
                return;
            }
            if (entry.minValue() != 1200L || entry.maxValue() != 5000L) {
                helper.fail("未创建战局时应显示定义里的价值区间 1200..5000，实际 "
                        + entry.minValue() + ".." + entry.maxValue());
                return;
            }
        } catch (Exception e) {
            helper.fail("w15LobbyValueRangeFromDefinition: " + e);
            return;
        } finally {
            cleanup(base);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /** 删除临时 {@code global.json} 并把全局快照重置为默认值。 */
    private static void restoreGlobalDefaults(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // 清理失败不影响断言
        }
        MatchGlobalConfig.reload(file);
    }

    private static Path tempBase(String name) {
        try {
            Path build = Path.of("build");
            Files.createDirectories(build);
            return Files.createTempDirectory(build, "tmp-w2a-" + name + "-");
        } catch (IOException e) {
            throw new IllegalStateException("无法创建临时测试目录", e);
        }
    }

    private static void writeJson(Path file, JsonObject json) {
        try {
            Files.createDirectories(file.getParent());
        } catch (IOException e) {
            throw new IllegalStateException("无法创建目录 " + file.getParent(), e);
        }
        JsonConfigWriter.writeJsonNow(file, json);
    }

    /**
     * B10d（用户 m06261「加入之后不要传送到出生点，而是等对局开始后统一传送」）：
     * 传送时机必须由阶段决定，不能一加入就送。
     *
     * <p>守两条语义：</p>
     * <ol>
     *   <li>{@link MatchEvents#shouldTeleportOnJoin} 只对 RUNNING 返回 true；
     *       IDLE / QUEUED / PREPARING / SETTLING / ENDED 一律 false；</li>
     *   <li>开局（IDLE → QUEUED → PREPARING → RUNNING）后 {@code MatchEvents.onServerTick}
     *       会把在线玩家统一传送——本用例只断言「阶段契约」，传送本身依赖真实世界，
     *       留给实机验收。</li>
     * </ol>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void b10dTeleportOnlyOnRunning(GameTestHelper helper) {
        // ① 阶段契约：只有 RUNNING 才「加入即传送」
        for (com.deltanexus.system.match.core.MatchPhase phase
                : com.deltanexus.system.match.core.MatchPhase.values()) {
            boolean expected = phase == com.deltanexus.system.match.core.MatchPhase.RUNNING;
            boolean actual = com.deltanexus.system.match.core.MatchEvents.shouldTeleportOnJoin(phase);
            if (actual != expected) {
                helper.fail("阶段 " + phase + " 的加入即传送判定应为 " + expected + "，实际 " + actual);
                return;
            }
        }
        // ② null 视为未开局
        if (com.deltanexus.system.match.core.MatchEvents.shouldTeleportOnJoin(null)) {
            helper.fail("阶段为 null（未开局）时不应立刻传送");
            return;
        }
        helper.succeed();
    }

    private static void cleanup(Path base) {
        MatchRegistry.clearForTests();
        MatchManager.clear();
        deleteTree(base);
    }

    private static void deleteTree(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(root)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 清理失败不影响断言
                }
            });
        } catch (IOException ignored) {
            // 清理失败不影响断言
        }
    }
}
