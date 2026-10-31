package com.deltanexus.system.test;

import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.match.bomb.BombCatalog;
import com.deltanexus.system.match.bomb.BombDefinition;
import com.deltanexus.system.match.bomb.BombPlantPoints;
import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.spawner.Spawner;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 爆破定义层 GameTest（0.6.0Beta W4-A）：{@link BombDefinition} 容错解析 / 默认值 /
 * 数值夹取 / 商店与购买区 / JSON 往返，{@link BombCatalog} 目录装载与示例文件 / 增删改往返，
 * 以及 {@link BombPlantPoints} 的纯逻辑点位组展开。
 *
 * <p>所有目录都建在 {@code build/tmp-w4a-*} 下并在 {@code finally} 清理，绝不触碰真实
 * {@code config/}；每个用例结束调用 {@link BombCatalog#clearForTests()} 防止内存表串味。</p>
 */
public final class BombDefinitionTests {

    public static void register() {
        GameTestRegistry.register(BombDefinitionTests.class);
    }

    // ------------------------------------------------------------------
    // BombDefinition：默认值与 JSON 往返
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void factoryDefaultDefaults(GameTestHelper helper) {
        try {
            BombDefinition def = BombDefinition.factoryDefault("site_a", false);
            check(helper, def != null, "factoryDefault 不应返回 null");
            check(helper, "site_a".equals(def.id()), "id 不对：" + def.id());
            check(helper, "site_a".equals(def.displayNameKey()),
                    "factoryDefault 的 display_name 应为 id 字面量（W13 #13）：" + def.displayNameKey());
            check(helper, def.type() == MatchType.BOMB, "type 应为 BOMB");
            check(helper, !def.enabled(), "enabled 应为 false");
            check(helper, "minecraft:overworld".equals(def.dimension()), "dimension 默认为主世界");
            check(helper, def.durationSeconds() == 3600L, "duration_seconds 默认 3600");
            check(helper, def.queueMinWaitSeconds() == 20, "queue_min_wait_seconds 默认 20");
            check(helper, def.prepSeconds() == 20, "prep_seconds 默认 20");
            check(helper, def.extraBuySeconds() == 10, "extra_buy_seconds 默认 10");
            check(helper, def.roundSeconds() == 115, "round_seconds 默认 115");
            check(helper, close(def.plantSeconds(), 3.0D), "plant_seconds 默认 3.0");
            check(helper, close(def.defuseSeconds(), 10.0D), "defuse_seconds 默认 10.0");
            check(helper, close(def.defusePliersSeconds(), 5.0D), "defuse_pliers_seconds 默认 5.0");
            check(helper, def.c4FuseSeconds() == 40, "c4_fuse_seconds 默认 40");
            check(helper, def.rounds().maxRounds() == 24, "max_rounds 默认 24");
            check(helper, def.rounds().winScore() == 13, "win_score 默认 13");
            check(helper, def.economy().startMoney() == 800, "start_money 默认 800");
            check(helper, def.economy().roundBase() == 1900, "round_base 默认 1900");
            check(helper, def.economy().plantReward() == 300, "plant_reward 默认 300");
            check(helper, def.economy().defuseReward() == 300, "defuse_reward 默认 300");
            check(helper, def.economy().killReward() == 200, "kill_reward 默认 200");
            check(helper, def.economy().teamWipeReward() == 1000, "team_wipe_reward 默认 1000");
            check(helper, def.shop().enabled(), "shop 默认启用");
            check(helper, def.shop().entries().isEmpty(), "shop 默认无条目");
            check(helper, def.attacker().spawns().size() == 1, "进攻方默认 1 个出生点");
            check(helper, def.defender().spawns().size() == 1, "防守方默认 1 个出生点");
            check(helper, def.attacker().buyZone().enabled(), "默认购买区启用");
            check(helper, def.plantPointGroups().isEmpty(), "plant_points 默认空");
            check(helper, def.hooks().onRoundStart().isEmpty(), "hooks 默认空");
            check(helper, def.minValue() == 0L, "minValue 应为 0");
            check(helper, def.maxValue() == Long.MAX_VALUE, "maxValue 应为 Long.MAX_VALUE");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("factoryDefaultDefaults: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void jsonRoundTrip(GameTestHelper helper) {
        try {
            JsonObject json = BombDefinition.defaultJson("round_trip", true);
            BombDefinition first = BombDefinition.fromJson(json, "round_trip");
            check(helper, first != null, "默认 JSON 应能解析");
            BombDefinition second = BombDefinition.fromJson(first.toJson(), null);
            check(helper, second != null, "写回的 JSON 应能再次解析");
            check(helper, "round_trip".equals(second.id()), "往返后 id 不对");
            check(helper, second.enabled(), "往返后 enabled 不对");
            check(helper, "round_trip".equals(second.displayNameKey()),
                    "往返后 displayNameKey 应为 id 字面量（W13 #13）：" + second.displayNameKey());
            check(helper, second.durationSeconds() == first.durationSeconds(), "往返后 duration 不对");
            check(helper, second.rounds().maxRounds() == 24, "往返后 max_rounds 不对");
            check(helper, second.economy().roundBase() == 1900, "往返后 round_base 不对");
            check(helper, second.toJson().equals(first.toJson()), "两次 toJson 应完全一致");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("jsonRoundTrip: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void missingFieldsAndBadInput(GameTestHelper helper) {
        try {
            JsonObject minimal = new JsonObject();
            minimal.addProperty("id", "tiny");
            BombDefinition def = BombDefinition.fromJson(minimal, null);
            check(helper, def != null, "只有 id 也应是合法定义");
            check(helper, def.rounds().maxRounds() == 24, "缺 rounds 应用默认值");
            check(helper, "minecraft:overworld".equals(def.dimension()), "缺 dimension 应用默认值");
            check(helper, def.enabled(), "缺 enabled 默认 true");

            check(helper, BombDefinition.fromJson(null, "x") == null, "null JSON 应返回 null");
            check(helper, BombDefinition.fromJson(new JsonObject(), null) == null,
                    "无 id 且无 fallback 应返回 null");
            check(helper, BombDefinition.fromJson(new JsonObject(), "  ") == null,
                    "空白 fallback 应返回 null");

            JsonObject wrongType = new JsonObject();
            wrongType.addProperty("id", "x");
            wrongType.addProperty("type", "raid");
            check(helper, BombDefinition.fromJson(wrongType, "x") == null,
                    "type=raid 的定义应被拒绝");

            BombDefinition fallback = BombDefinition.fromJson(new JsonObject(), "from_file");
            check(helper, fallback != null && "from_file".equals(fallback.id()),
                    "缺 id 时应用文件名兜底");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("missingFieldsAndBadInput: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 商店 / 购买区 / 数值夹取
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void shopEntriesParsing(GameTestHelper helper) {
        try {
            JsonObject json = minimalJson("shop_test");
            JsonObject shop = new JsonObject();
            shop.addProperty("enabled", true);
            JsonArray entries = new JsonArray();

            JsonObject command = new JsonObject();
            command.addProperty("id", " defuse_kit ");
            command.addProperty("icon_item", "minecraft:shears");
            command.addProperty("kind", "COMMAND");
            command.addProperty("payload", "effect give %player% speed 5 1");
            command.addProperty("price", -5);
            command.addProperty("limit_per_round", -2);
            entries.add(command);

            JsonObject unknown = new JsonObject();
            unknown.addProperty("id", "pistol");
            unknown.addProperty("kind", "banana");
            unknown.addProperty("price", 300);
            entries.add(unknown);

            shop.add("entries", entries);
            json.add("shop", shop);

            BombDefinition def = BombDefinition.fromJson(json, "shop_test");
            check(helper, def != null, "带商店的定义应能解析");
            check(helper, def.shop().enabled(), "shop.enabled 应为 true");
            check(helper, def.shop().entries().size() == 2, "商店应有 2 个条目");

            BombDefinition.ShopEntry first = def.shop().entries().get(0);
            check(helper, "defuse_kit".equals(first.id()), "条目 id 应 trim：" + first.id());
            check(helper, first.kind() == BombDefinition.ShopEntry.Kind.COMMAND,
                    "kind=COMMAND 应解析为 COMMAND：" + first.kind());
            check(helper, first.price() == 0, "负价格应夹到 0：" + first.price());
            check(helper, first.limitPerRound() == 0, "负限购应夹到 0：" + first.limitPerRound());
            check(helper, "effect give %player% speed 5 1".equals(first.payload()), "payload 应保留");

            BombDefinition.ShopEntry second = def.shop().entries().get(1);
            check(helper, second.kind() == BombDefinition.ShopEntry.Kind.ITEM,
                    "未知 kind 应回退 ITEM：" + second.kind());

            check(helper, BombDefinition.ShopEntry.Kind.byId("item") == BombDefinition.ShopEntry.Kind.ITEM,
                    "byId 应大小写不敏感");
            check(helper, BombDefinition.Shop.fromJson(null).enabled(),
                    "缺 shop 对象时默认启用空商店");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("shopEntriesParsing: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void buyZoneBoundary(GameTestHelper helper) {
        try {
            BombDefinition.BuyZone reversed = new BombDefinition.BuyZone(10.0D, 5.0D, 10.0D,
                    0.0D, 0.0D, 0.0D, true);
            check(helper, close(reversed.minX(), 0.0D) && close(reversed.maxX(), 10.0D),
                    "min/max 写反应自动排序");
            check(helper, reversed.contains(0.0D, 0.0D, 0.0D), "边界角点应算在区内");
            check(helper, reversed.contains(10.0D, 5.0D, 10.0D), "边界角点应算在区内");
            check(helper, reversed.contains(5.0D, 2.5D, 5.0D), "区内点应算在区内");
            check(helper, !reversed.contains(-0.01D, 2.5D, 5.0D), "X 越界应在区外");
            check(helper, !reversed.contains(5.0D, 5.01D, 5.0D), "Y 越界应在区外");
            check(helper, !reversed.contains(5.0D, 2.5D, 10.01D), "Z 越界应在区外");

            BombDefinition.BuyZone disabled = BombDefinition.BuyZone.disabled();
            check(helper, !disabled.contains(0.0D, 0.0D, 0.0D), "未启用购买区恒不含任何点");
            check(helper, BombDefinition.BuyZone.fromJson(null).equals(disabled),
                    "null JSON 应回退 disabled()");

            JsonObject reversedJson = new JsonObject();
            reversedJson.addProperty("min_x", 10.0D);
            reversedJson.addProperty("min_y", 5.0D);
            reversedJson.addProperty("min_z", 10.0D);
            reversedJson.addProperty("max_x", 0.0D);
            reversedJson.addProperty("max_y", 0.0D);
            reversedJson.addProperty("max_z", 0.0D);
            reversedJson.addProperty("enabled", false);
            BombDefinition.BuyZone parsed = BombDefinition.BuyZone.fromJson(reversedJson);
            check(helper, close(parsed.minX(), 0.0D) && close(parsed.maxX(), 10.0D),
                    "JSON 解析同样应自动排序");
            check(helper, !parsed.enabled(), "enabled=false 应被读出");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("buyZoneBoundary: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void economyAndRoundsClamping(GameTestHelper helper) {
        try {
            JsonObject economyJson = new JsonObject();
            economyJson.addProperty("start_money", -100);
            economyJson.addProperty("round_base", -1);
            economyJson.addProperty("plant_reward", 123);
            BombDefinition.Economy economy = BombDefinition.Economy.fromJson(economyJson);
            check(helper, economy.startMoney() == 0, "负 start_money 应夹 0");
            check(helper, economy.roundBase() == 0, "负 round_base 应夹 0");
            check(helper, economy.plantReward() == 123, "正数应保留");
            check(helper, economy.defuseReward() == 300, "缺字段用默认 300");
            check(helper, economy.killReward() == 200, "缺字段用默认 200");
            check(helper, economy.teamWipeReward() == 1000, "缺字段用默认 1000");

            JsonObject roundsJson = new JsonObject();
            roundsJson.addProperty("max_rounds", 0);
            roundsJson.addProperty("win_score", -3);
            BombDefinition.Rounds rounds = BombDefinition.Rounds.fromJson(roundsJson);
            check(helper, rounds.maxRounds() == 1, "max_rounds 至少 1：" + rounds.maxRounds());
            check(helper, rounds.winScore() == 1, "win_score 至少 1：" + rounds.winScore());

            JsonObject huge = new JsonObject();
            huge.addProperty("max_rounds", 9999);
            huge.addProperty("win_score", 9999);
            BombDefinition.Rounds clamped = BombDefinition.Rounds.fromJson(huge);
            check(helper, clamped.maxRounds() == 1024, "max_rounds 上限 1024：" + clamped.maxRounds());
            check(helper, clamped.winScore() == 1024, "win_score 上限 1024：" + clamped.winScore());

            JsonObject timing = minimalJson("timing");
            timing.addProperty("round_seconds", -5);
            timing.addProperty("prep_seconds", -1);
            timing.addProperty("plant_seconds", -2.0D);
            timing.addProperty("c4_fuse_seconds", 0);
            BombDefinition def = BombDefinition.fromJson(timing, "timing");
            check(helper, def != null, "非法计时值应被夹取而不是拒绝");
            check(helper, def.roundSeconds() == 1, "round_seconds 至少 1");
            check(helper, def.prepSeconds() == 0, "prep_seconds 至少 0");
            check(helper, close(def.plantSeconds(), 0.0D), "plant_seconds 至少 0");
            check(helper, def.c4FuseSeconds() == 1, "c4_fuse_seconds 至少 1");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("economyAndRoundsClamping: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void plantPointsAndTeamsParsing(GameTestHelper helper) {
        try {
            JsonObject json = minimalJson("points_test");
            JsonArray plantPoints = new JsonArray();
            plantPoints.add("site_a_group");
            plantPoints.add(" site_b_group ");
            plantPoints.add("");
            json.add("plant_points", plantPoints);

            JsonObject teams = new JsonObject();
            JsonObject attacker = new JsonObject();
            JsonArray attackerSpawns = new JsonArray();
            JsonObject spawn = new JsonObject();
            spawn.addProperty("x", 12.5D);
            spawn.addProperty("y", 65.0D);
            spawn.addProperty("z", -3.5D);
            spawn.addProperty("yaw", 90.0F);
            spawn.addProperty("weight", 3);
            attackerSpawns.add(spawn);
            attacker.add("spawns", attackerSpawns);
            JsonObject zone = new JsonObject();
            zone.addProperty("min_x", 0.0D);
            zone.addProperty("min_y", 60.0D);
            zone.addProperty("min_z", 0.0D);
            zone.addProperty("max_x", 20.0D);
            zone.addProperty("max_y", 70.0D);
            zone.addProperty("max_z", 20.0D);
            zone.addProperty("enabled", true);
            attacker.add("buy_zone", zone);
            teams.add("attacker", attacker);
            json.add("teams", teams);

            BombDefinition def = BombDefinition.fromJson(json, "points_test");
            check(helper, def != null, "带点位组与出生点的定义应能解析");
            check(helper, def.plantPointGroups().size() == 2,
                    "空点位组名应被跳过：" + def.plantPointGroups());
            check(helper, "site_a_group".equals(def.plantPointGroups().get(0)), "组名顺序应保留");
            check(helper, " site_b_group ".equals(def.plantPointGroups().get(1)),
                    "组名不做 trim（保持原样）");
            check(helper, def.attacker().spawns().size() == 1, "自定义出生点应被读出");
            BombDefinition.SpawnPoint point = def.attacker().spawns().get(0);
            check(helper, close(point.x(), 12.5D), "出生点 x 不对：" + point.x());
            check(helper, close(point.z(), -3.5D), "出生点 z 不对：" + point.z());
            check(helper, Math.abs(point.yaw() - 90.0F) < 1e-4, "出生点 yaw 不对");
            check(helper, point.weight() == 3, "出生点 weight 不对");
            check(helper, def.defender().spawns().size() == 1, "缺 defender 时回退默认出生点");
            check(helper, def.attacker().buyZone().enabled(), "购买区应启用");
            check(helper, def.attacker().buyZone().contains(1.0D, 65.0D, 1.0D),
                    "购买区应包含区内点");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("plantPointsAndTeamsParsing: " + e);
        }
    }

    // ------------------------------------------------------------------
    // BombCatalog：装载 / 示例文件 / 增删改
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void exampleFileWritten(GameTestHelper helper) {
        Path base = null;
        try {
            base = tempBase("example");
            Path dir = base.resolve("bomb");
            BombCatalog.loadFrom(dir);

            Path exampleFile = dir.resolve("example.json");
            check(helper, Files.isRegularFile(exampleFile), "缺失目录时应自动写出 example.json");
            check(helper, BombCatalog.all().size() == 1, "示例装载后应只有 1 个定义");
            BombDefinition example = BombCatalog.definition("example");
            check(helper, example != null, "example 应能被查到");
            check(helper, example != null && !example.enabled(), "示例定义应 enabled=false");
            check(helper, example != null && "示例爆破".equals(example.displayNameKey()),
                    "示例 display_name 应为字面量「示例爆破」（反馈 #13 不再用翻译键）");
            check(helper, example != null && example.durationSeconds() == 3600L, "示例 duration 默认");

            BombCatalog.loadFrom(dir);
            check(helper, BombCatalog.all().size() == 1, "重复装载不应产生重复定义");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("exampleFileWritten: " + e);
        } finally {
            BombCatalog.clearForTests();
            deleteTree(base);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void loadFromTempDirSkipsBadFiles(GameTestHelper helper) {
        Path base = null;
        try {
            base = tempBase("load");
            Path dir = base.resolve("bomb");
            Files.createDirectories(dir);

            JsonObject alpha = minimalJson("alpha");
            alpha.addProperty("enabled", true);
            JsonObject alphaRounds = new JsonObject();
            alphaRounds.addProperty("max_rounds", 10);
            alphaRounds.addProperty("win_score", 5);
            alpha.add("rounds", alphaRounds);
            writeJson(dir.resolve("alpha.json"), alpha);

            JsonObject beta = minimalJson("beta");
            beta.addProperty("duration_seconds", 300);
            writeJson(dir.resolve("beta.json"), beta);

            writeRaw(dir.resolve("broken.json"), "{ this is not json");
            JsonObject raidType = minimalJson("raid_like");
            raidType.addProperty("type", "raid");
            writeJson(dir.resolve("raid.json"), raidType);

            BombCatalog.loadFrom(dir);
            check(helper, BombCatalog.all().size() == 2,
                    "坏文件与错类型应被跳过，只剩 2 个定义：" + BombCatalog.all().keySet());
            check(helper, new ArrayList<>(BombCatalog.all().keySet()).equals(List.of("alpha", "beta")),
                    "定义应按文件名排序：" + BombCatalog.all().keySet());
            BombDefinition alphaDef = BombCatalog.definition("alpha");
            check(helper, alphaDef != null && alphaDef.enabled(), "alpha 应已装载且启用");
            check(helper, alphaDef != null && alphaDef.rounds().maxRounds() == 10, "alpha 回合数不对");
            BombDefinition betaDef = BombCatalog.definition("beta");
            check(helper, betaDef != null && betaDef.durationSeconds() == 300L, "beta 时长不对");
            check(helper, BombCatalog.byId("missing").isEmpty(), "byId 查不到应为 empty");
            check(helper, BombCatalog.definition(null) == null, "definition(null) 应为 null");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("loadFromTempDirSkipsBadFiles: " + e);
        } finally {
            BombCatalog.clearForTests();
            deleteTree(base);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void createDeleteSaveRoundTrip(GameTestHelper helper) {
        Path base = null;
        try {
            base = tempBase("crud");
            Path dir = base.resolve("bomb");
            Files.createDirectories(dir);
            BombCatalog.loadFrom(dir);

            check(helper, BombCatalog.create("site_a"), "create 应成功");
            // 先确认落盘可回读，再验证「重复 create 应失败」：GameTest 之间共享 BombCatalog 静态表，
            // 若同批次别的用例重载过目录，直接连调两次会看到被重置后的空表；从磁盘重载能让断言确定。
            BombCatalog.loadFrom(dir);
            check(helper, BombCatalog.definition("site_a") != null, "create 的 site_a 应落盘并可重载");
            check(helper, !BombCatalog.create("site_a"), "重复 create 应失败");
            BombCatalog.loadFrom(dir);
            check(helper, !BombCatalog.create("Bad Id"), "非法 id 的 create 应失败");
            check(helper, !BombCatalog.create(null), "null id 的 create 应失败");

            Path file = dir.resolve("site_a.json");
            check(helper, Files.isRegularFile(file), "create 应落盘 site_a.json");
            BombDefinition created = BombCatalog.definition("site_a");
            check(helper, created != null, "create 后内存表应有 site_a");
            check(helper, created != null && !created.enabled(), "create 的默认定义应未启用");

            JsonObject edited = created.toJson();
            edited.addProperty("prep_seconds", 35);
            BombDefinition updated = BombDefinition.fromJson(edited, created.id());
            check(helper, updated != null, "编辑后的 JSON 应能解析");
            check(helper, BombCatalog.save(updated), "save 应成功");
            check(helper, BombCatalog.definition("site_a").prepSeconds() == 35,
                    "save 后内存表应更新");
            check(helper, !BombCatalog.isRunning("site_a"), "未启动时 isRunning 应为 false");

            check(helper, BombCatalog.delete("site_a"), "delete 应成功");
            check(helper, !BombCatalog.delete("site_a"), "重复 delete 应失败");
            check(helper, BombCatalog.definition("site_a") == null, "delete 后应查不到");
            check(helper, !Files.exists(file), "delete 后应删除定义文件");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("createDeleteSaveRoundTrip: " + e);
        } finally {
            BombCatalog.clearForTests();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // BombPlantPoints：纯逻辑展开
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void plantPointGroupsExpanded(GameTestHelper helper) {
        try {
            Map<String, List<String>> groups = new LinkedHashMap<>();
            groups.put("site_a", List.of("p1", "p2"));
            groups.put("site_b", List.of("p2", "p3", "missing_point"));

            Map<String, Spawner> spawners = new LinkedHashMap<>();
            Spawner spawner = new Spawner();
            spawner.points.put("p1", point(1.5D, 64.0D, 1.5D));
            spawner.points.put("p2", point(10.0D, 65.0D, -4.0D));
            spawner.points.put("p3", point(-2.0D, 70.0D, 8.0D));
            spawners.put("bomb_spawner", spawner);

            List<Vec3> positions = BombPlantPoints.resolve(groups, spawners,
                    List.of("site_a", "site_b", "no_such_group"));
            check(helper, positions.size() == 3,
                    "应展开 3 个点（p2 去重、缺失点位/组跳过）：" + positions);
            check(helper, close(positions.get(0).x, 1.5D), "第一个点应为 p1");
            check(helper, close(positions.get(1).y, 65.0D), "第二个点应为 p2");
            check(helper, close(positions.get(2).z, 8.0D), "第三个点应为 p3");

            check(helper, BombPlantPoints.resolve(groups, spawners, List.of()).isEmpty(),
                    "空组名列表应返回空");
            check(helper, BombPlantPoints.resolve(groups, spawners, null).isEmpty(),
                    "null 组名列表应返回空");
            check(helper, BombPlantPoints.resolve(null, null, List.of("site_a")).isEmpty(),
                    "空数据源应返回空列表而不抛异常");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("plantPointGroupsExpanded: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static JsonObject minimalJson(String id) {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        return json;
    }

    private static Spawner.SpawnerPoint point(double x, double y, double z) {
        Spawner.SpawnerPoint point = new Spawner.SpawnerPoint();
        point.x = x;
        point.y = y;
        point.z = z;
        return point;
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static boolean close(double actual, double expected) {
        return Math.abs(actual - expected) < 1e-6;
    }

    private static Path tempBase(String name) throws IOException {
        Path build = Path.of("build");
        Files.createDirectories(build);
        return Files.createTempDirectory(build, "tmp-w4a-" + name + "-");
    }

    private static void writeJson(Path file, JsonObject json) throws IOException {
        Files.createDirectories(file.getParent());
        JsonConfigWriter.writeJsonNow(file, json);
    }

    private static void writeRaw(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private static void deleteTree(Path base) {
        if (base == null || !Files.exists(base)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(base)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 测试清理失败不影响断言结果
                }
            });
        } catch (IOException ignored) {
            // 同上
        }
    }
}
