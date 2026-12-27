package com.deltanexus.system.test;

import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.spawner.Spawner;
import com.deltanexus.system.spawner.Spawner.SpawnerPoint;
import com.deltanexus.system.spawner.SpawnerMigration;
import com.deltanexus.system.spawner.SpawnerWorldStore;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 刷怪器重构（0.6.28）回归测试：新格式落盘 / 旧格式内联迁移 / 损坏文件保护 / 旧存档目录迁移 / count 规范化。
 *
 * <p>所有用例都在 {@code build/tmp-spawnertest-*} 临时目录操作，绝不触碰真实 config 或世界存档。</p>
 */
public class SpawnerRefactorTests {

    /** 由 {@code DeltaNexus} 构造器调用（普通服务器注册无害，仅 GameTestServer 执行）。 */
    public static void register() {
        GameTestRegistry.register(SpawnerRefactorTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void countNormalize(GameTestHelper helper) {
        check(helper, "1".equals(Spawner.normalizeCount("1")), "count 1 应原样");
        check(helper, "3-5".equals(Spawner.normalizeCount("3-5")), "区间应保留");
        check(helper, "5-5".equals(Spawner.normalizeCount("5-3")), "倒序区间应收敛为 max-max");
        check(helper, "2 per_point".equals(Spawner.normalizeCount("2 per_point")), "旧 per_point 应保留兼容");
        check(helper, "1".equals(Spawner.normalizeCount("")), "空串回退 1");
        check(helper, Spawner.normalizeCount("abc") == null, "非法 count 应返回 null");
        check(helper, Spawner.normalizeCount("0") == null, "0 应非法");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void storeRoundTrip(GameTestHelper helper) {
        Path dir = null;
        try {
            dir = tempDir("roundtrip");
            SpawnerWorldStore store = new SpawnerWorldStore(dir);
            spawnerPoint(store, "p1", 10.0D, 64.0D, 20.0D, 8.0D);
            spawnerPoint(store, "p2", 30.0D, 70.0D, 40.0D, 0.0D);
            store.groupsMutable().put("g1", new ArrayList<>(List.of("p1", "p2")));

            Spawner s = new Spawner();
            s.entity = "minecraft:zombie";
            s.count = "2-4";
            s.points.add("p1");
            s.points.add("g:g1");
            s.behavior.glowing = true;
            s.behavior.persistent = false;
            s.safety.avoidLava = false;
            s.condition.playerOnlineMin = 3;
            store.spawnersMutable().put("s1", s);

            check(helper, store.saveNow(), "saveNow 应成功");
            check(helper, Files.exists(store.spawnersPath()), "spawners.json 应生成");
            check(helper, Files.exists(store.groupsPath()), "groups.json 应生成");

            SpawnerWorldStore back = new SpawnerWorldStore(dir);
            back.load();
            check(helper, !back.loadFailed(), "回读不应失败");
            check(helper, back.point("p1") != null, "点位 p1 应回读");
            check(helper, Math.abs(back.point("p1").x - 10.0D) < 1e-6, "点位 x 应保留");
            check(helper, Math.abs(back.point("p1").radius - 8.0D) < 1e-6, "点位半径应保留");
            check(helper, back.groups().get("g1") != null && back.groups().get("g1").size() == 2, "点组应回读");
            Spawner bs = back.get("s1");
            check(helper, bs != null, "刷兵器应回读");
            check(helper, "minecraft:zombie".equals(bs.entity), "实体应保留");
            check(helper, "2-4".equals(bs.count), "count 应保留");
            check(helper, bs.points.contains("g:g1"), "组引用应保留");
            check(helper, bs.behavior.glowing && !bs.behavior.persistent, "行为标签应保留");
            check(helper, !bs.safety.avoidLava, "安全开关应保留");
            check(helper, bs.condition.playerOnlineMin == 3, "条件应保留");
            List<String> expanded = back.resolvePointTargets(bs);
            check(helper, expanded.size() == 2 && expanded.contains("p1") && expanded.contains("p2"),
                    "点组应展开为 p1/p2，实际 " + expanded);
            check(helper, !back.needsRewrite(), "新格式回读不应标记 needsRewrite");
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(dir);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void legacyInlineMigration(GameTestHelper helper) {
        Path dir = null;
        try {
            JsonObject spawners = new JsonObject();
            JsonObject s1 = new JsonObject();
            s1.addProperty("entity", "minecraft:zombie");
            s1.addProperty("count", "not-a-count");
            s1.addProperty("point", "p1");
            JsonObject inline = new JsonObject();
            inline.add("p1", pointJson(1.0D, 2.0D, 3.0D, 4.0D));
            s1.add("points", inline);
            spawners.add("s1", s1);

            JsonObject s2 = new JsonObject();
            s2.addProperty("entity", "minecraft:skeleton");
            s2.addProperty("count", "2");
            JsonObject inline2 = new JsonObject();
            inline2.add("p1", pointJson(5.0D, 6.0D, 7.0D, 0.0D));
            s2.add("points", inline2);
            spawners.add("s2", s2);

            JsonObject oldGroups = new JsonObject();
            JsonArray members = new JsonArray();
            members.add("p1");
            oldGroups.add("g1", members);

            dir = tempDir("legacy");
            SpawnerWorldStore store = new SpawnerWorldStore(dir);
            store.importRoots(spawners, oldGroups);
            check(helper, store.needsRewrite(), "旧格式应标记 needsRewrite");
            check(helper, store.points().containsKey("p1"), "s1 内联点 p1 应进池");
            check(helper, !store.points().containsKey("p1_2") || store.points().size() == 2,
                    "重名点应自动改名，点池大小应为 2，实际 " + store.points().keySet());
            Spawner m1 = store.get("s1");
            check(helper, m1 != null && "1".equals(m1.count), "非法 count 应回退 1，实际 " + (m1 == null ? "null" : m1.count));
            check(helper, m1.points.contains("p1"), "s1 的旧 point 引用应保留为 p1，实际 " + m1.points);
            check(helper, !m1.hasLegacyContent(), "迁移后不应再有 legacy 内容");
            Spawner m2 = store.get("s2");
            check(helper, m2 != null && m2.points.size() == 1 && m2.points.get(0).startsWith("g:"),
                    "无显式引用的内联点应拆成组引用，实际 " + (m2 == null ? "null" : m2.points));
            check(helper, store.groups().get("g1") != null, "旧点组 g1 应保留");
            check(helper, store.loadNotes().size() > 0, "迁移应留下提示");

            check(helper, store.saveNow(), "迁移后 saveNow 应成功");
            SpawnerWorldStore back = new SpawnerWorldStore(dir);
            back.load();
            check(helper, !back.loadFailed() && !back.needsRewrite(), "落盘后回读应为新格式且无需重写");
            check(helper, back.points().size() == 2, "回读点池大小 2，实际 " + back.points().keySet());
            check(helper, back.get("s1") != null && back.get("s2") != null, "回读刷兵器");
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(dir);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void corruptFileRefusesOverwrite(GameTestHelper helper) {
        Path dir = null;
        try {
            dir = tempDir("corrupt");
            Files.createDirectories(dir);
            Path bad = dir.resolve("spawners.json");
            Files.writeString(bad, "{not json", StandardCharsets.UTF_8);
            SpawnerWorldStore store = new SpawnerWorldStore(dir);
            store.load();
            check(helper, store.loadFailed(), "坏文件应标记 loadFailed");
            check(helper, store.spawnersMutable().isEmpty(), "坏文件不应加载数据");
            check(helper, !store.saveNow(), "坏文件状态 saveNow 应拒绝覆盖");
            check(helper, Files.exists(bad), "原文件应保留");
            String text = Files.readString(bad, StandardCharsets.UTF_8);
            check(helper, "{not json".equals(text), "原文件内容不应被改动");
            check(helper, !Files.exists(store.groupsPath()), "损坏时不应写 groups.json");
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(dir);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void migrationFromWorldFolder(GameTestHelper helper) {
        Path legacy = null;
        Path dir = null;
        try {
            legacy = tempDir("legacy-save");
            dir = tempDir("legacy-new");
            Files.createDirectories(legacy);
            Files.createDirectories(dir);

            JsonObject spawners = new JsonObject();
            JsonObject s1 = new JsonObject();
            s1.addProperty("entity", "minecraft:zombie");
            s1.addProperty("point", "p1");
            JsonObject inline = new JsonObject();
            inline.add("p1", pointJson(1.0D, 2.0D, 3.0D, 0.0D));
            s1.add("points", inline);
            spawners.add("s1", s1);
            JsonConfigWriter.writeJsonNow(legacy.resolve("spawners.json"), spawners);

            JsonObject oldGroups = new JsonObject();
            JsonArray members = new JsonArray();
            members.add("p1");
            oldGroups.add("g1", members);
            JsonConfigWriter.writeJsonNow(legacy.resolve("pointgroups.json"), oldGroups);

            check(helper, SpawnerMigration.migrateIfNeeded(legacy, dir), "首次迁移应返回 true");
            check(helper, Files.exists(dir.resolve("spawners.json")), "应写出新 spawners.json");
            check(helper, Files.exists(dir.resolve("groups.json")), "应写出新 groups.json");
            check(helper, Files.exists(legacy.resolve("spawners.json")), "旧文件应只读保留");
            check(helper, Files.exists(legacy.resolve("pointgroups.json")), "旧点组应只读保留");

            check(helper, !SpawnerMigration.migrateIfNeeded(legacy, dir), "已有新配置后不应再次迁移");
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(legacy);
            deleteTree(dir);
        }
        helper.succeed();
    }

    /** 旧存档只有 spawners.json（没有 pointgroups.json）：迁移日志不应 NPE。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void migrationWithoutPointGroups(GameTestHelper helper) {
        Path legacy = null;
        Path dir = null;
        try {
            legacy = tempDir("legacy-save2");
            dir = tempDir("legacy-new2");
            Files.createDirectories(legacy);
            Files.createDirectories(dir);

            JsonObject spawners = new JsonObject();
            JsonObject s1 = new JsonObject();
            s1.addProperty("entity", "minecraft:zombie");
            s1.addProperty("point", "p1");
            spawners.add("s1", s1);
            JsonConfigWriter.writeJsonNow(legacy.resolve("spawners.json"), spawners);

            check(helper, SpawnerMigration.migrateIfNeeded(legacy, dir), "无点组文件也应能迁移刷兵器");
            SpawnerWorldStore store = new SpawnerWorldStore(dir);
            store.load();
            check(helper, store.get("s1") != null && store.get("s1").points.contains("p1"),
                    "点名引用应保留，实际 " + (store.get("s1") == null ? "null" : store.get("s1").points));
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(legacy);
            deleteTree(dir);
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------

    private static void spawnerPoint(SpawnerWorldStore store, String name,
                                     double x, double y, double z, double radius) {
        SpawnerPoint p = new SpawnerPoint();
        p.x = x;
        p.y = y;
        p.z = z;
        p.radius = radius;
        store.pointsMutable().put(name, p);
    }

    private static JsonObject pointJson(double x, double y, double z, double radius) {
        JsonObject obj = new JsonObject();
        obj.addProperty("x", x);
        obj.addProperty("y", y);
        obj.addProperty("z", z);
        obj.addProperty("radius", radius);
        return obj;
    }

    private static Path tempDir(String tag) throws IOException {
        Path dir = Path.of("build", "tmp-spawnertest-" + tag + "-" + System.nanoTime());
        Files.createDirectories(dir);
        return dir;
    }

    private static void deleteTree(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        List<Path> paths = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(paths::add);
        } catch (IOException ignored) {
            return;
        }
        for (Path p : paths) {
            try {
                Files.deleteIfExists(p);
            } catch (IOException ignored) {
                // best-effort
            }
        }
    }

    private static void check(GameTestHelper helper, boolean ok, String message) {
        if (!ok) {
            helper.fail(message);
        }
    }
}
