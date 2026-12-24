package com.deltanexus.system.test;

import com.deltanexus.system.config.ConfigPaths;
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
import java.util.stream.Stream;

/**
 * 配置分目录基座回归测试（0.6.0Beta / W1-A）。
 *
 * <p>只在 GameTestServer（{@code gradlew runGameTestServer}）执行，覆盖 {@link ConfigPaths}：</p>
 * <ol>
 *   <li>新旧都不存在 → 不创建文件、不产生备份；</li>
 *   <li>仅旧（扁平）存在 → 复制到模块目录 + 旧文件改名 {@code .legacy.bak}；</li>
 *   <li>新旧同时存在 → 以新为准、旧文件保留、不改名；</li>
 *   <li>幂等 → 连跑两次只有一个 {@code .legacy.bak}；</li>
 *   <li>写失败（{@code core} 被普通文件占位）→ 回退旧路径并记警告，不抛异常；</li>
 *   <li>{@link ConfigPaths.Module} 目录映射正确；</li>
 *   <li>目录型配置（{@code recipes/}）整树迁移；</li>
 *   <li>极旧位置 {@code config/deltanexus-sizes.json}（模组文件夹上一级）迁移。</li>
 * </ol>
 *
 * <p><b>所有用例 base 都在 {@code build/tmp-cfgtest-*} 临时目录，绝不触碰真实 config。</b></p>
 */
public class ConfigPathTests {

    /** 由 {@code DeltaNexus} 构造器调用（普通服务器注册无害，仅 GameTestServer 执行）。 */
    public static void register() {
        GameTestRegistry.register(ConfigPathTests.class);
    }

    // ------------------------------------------------------------------
    // 用例
    // ------------------------------------------------------------------

    /** 1) 新旧都不存在：不创建新路径、不产生 .bak、全部 ABSENT。 */
    private void run_absentBothNoop(GameTestHelper helper) {
        Path base = null;
        try {
            base = tempBase("absent");
            ConfigPaths paths = new ConfigPaths(base);
            ConfigPaths.MigrationReport report = paths.migrateAll();

            check(helper, report.migratedCount() == 0,
                    "无旧配置时不应发生迁移，实际 " + report.migratedCount());
            check(helper, report.failedCount() == 0, "无旧配置时不应有失败项");
            check(helper, !Files.exists(paths.of(ConfigPaths.Module.CORE, "global_lore.json")),
                    "新路径不应被创建");
            check(helper, countBackups(base) == 0, "不应产生 .legacy.bak");
            check(helper, report.forFile(ConfigPaths.Module.CORE, "global_lore.json").status
                    == ConfigPaths.Status.ABSENT, "global_lore.json 应为 ABSENT");
            check(helper, report.forFile(ConfigPaths.Module.ROOT, "permissions.json").status
                    == ConfigPaths.Status.ABSENT, "permissions.json 应为 ABSENT");
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(base);
        }
    }

    /** 2) 仅旧（扁平）存在 → 复制到模块目录 + 旧文件改名 .legacy.bak。 */
    private void run_legacyOnlyMigrated(GameTestHelper helper) {
        Path base = null;
        try {
            base = tempBase("migrated");
            Path legacy = base.resolve("global_lore.json");
            write(legacy, "OLD-LORE");

            ConfigPaths paths = new ConfigPaths(base);
            ConfigPaths.MigrationReport report = paths.migrateAll();

            Path target = paths.of(ConfigPaths.Module.CORE, "global_lore.json");
            ConfigPaths.Entry entry = report.forFile(ConfigPaths.Module.CORE, "global_lore.json");
            check(helper, entry.status == ConfigPaths.Status.MIGRATED,
                    "应标记为 MIGRATED，实际 " + entry.status);
            check(helper, entry.effective.equals(target), "effective 应为新路径 " + target);
            check(helper, Files.exists(target), "新路径应已生成: " + target);
            check(helper, "OLD-LORE".equals(read(target)), "新路径内容应与旧配置一致");
            check(helper, !Files.exists(legacy), "旧扁平文件应已改名");

            Path backup = base.resolve("global_lore.json.legacy.bak");
            check(helper, Files.exists(backup), "旧文件应改名为 .legacy.bak");
            check(helper, "OLD-LORE".equals(read(backup)), "备份内容应与旧配置一致");
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(base);
        }
    }

    /** 3) 新旧同时存在 → 以新为准、旧文件保留且不改名。 */
    private void run_bothPresentNewWins(GameTestHelper helper) {
        Path base = null;
        try {
            base = tempBase("both");
            Path legacy = base.resolve("global_lore.json");
            write(legacy, "OLD");
            Path target = base.resolve("core/global_lore.json");
            write(target, "NEW");

            ConfigPaths paths = new ConfigPaths(base);
            ConfigPaths.MigrationReport report = paths.migrateAll();

            ConfigPaths.Entry entry = report.forFile(ConfigPaths.Module.CORE, "global_lore.json");
            check(helper, entry.status == ConfigPaths.Status.BOTH_PRESENT,
                    "应标记为 BOTH_PRESENT，实际 " + entry.status);
            check(helper, entry.effective.equals(target), "effective 应为新路径");
            check(helper, "NEW".equals(read(target)), "新配置不应被旧配置覆盖");
            check(helper, Files.exists(legacy), "旧文件应保留");
            check(helper, !Files.exists(base.resolve("global_lore.json.legacy.bak")),
                    "以新为准时不应再改名旧文件");
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(base);
        }
    }

    /** 4) 幂等：连跑两次只有一个 .legacy.bak，第二次为 ALREADY_NEW。 */
    private void run_idempotentOneBackup(GameTestHelper helper) {
        Path base = null;
        try {
            base = tempBase("idempotent");
            write(base.resolve("gear.json"), "{}");

            ConfigPaths paths = new ConfigPaths(base);
            ConfigPaths.MigrationReport first = paths.migrateAll();
            ConfigPaths.MigrationReport second = paths.migrateAll();

            check(helper, first.forFile(ConfigPaths.Module.GRID, "gear.json").status
                    == ConfigPaths.Status.MIGRATED, "首次应迁移");
            check(helper, second.forFile(ConfigPaths.Module.GRID, "gear.json").status
                    == ConfigPaths.Status.ALREADY_NEW, "第二次应为 ALREADY_NEW");
            check(helper, countBackups(base) == 1,
                    "连跑两次应只有一个 .legacy.bak，实际 " + countBackups(base));
            check(helper, Files.exists(base.resolve("grid/gear.json")), "新路径应存在");
            check(helper, !Files.exists(base.resolve("gear.json")), "旧扁平文件应已改名");
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(base);
        }
    }

    /** 5) 写失败（core 被普通文件占位）→ 回退旧路径、不抛异常、不产生备份。 */
    private void run_failedMigrationFallsBack(GameTestHelper helper) {
        Path base = null;
        try {
            base = tempBase("readonly");
            Path legacy = base.resolve("global_lore.json");
            write(legacy, "OLD");
            // 用普通文件占住 core，使 Files.createDirectories(base/core) 失败（模拟只读盘）
            Files.createFile(base.resolve("core"));

            ConfigPaths paths = new ConfigPaths(base);
            ConfigPaths.MigrationReport report = paths.migrateAll();
            ConfigPaths.Entry entry = report.forFile(ConfigPaths.Module.CORE, "global_lore.json");

            check(helper, entry.status == ConfigPaths.Status.FAILED,
                    "应标记为 FAILED，实际 " + entry.status);
            check(helper, !report.allOk(), "存在失败项时 allOk 应为 false");
            check(helper, entry.effective.equals(legacy), "effective 应回退旧路径 " + legacy);
            check(helper, paths.resolve(ConfigPaths.Module.CORE, "global_lore.json").equals(legacy),
                    "resolve 应回退旧路径");
            check(helper, Files.exists(legacy), "旧配置必须保留（不丢存档）");
            check(helper, countBackups(base) == 0, "迁移失败时不应产生 .legacy.bak");
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(base);
        }
    }

    /** 6) Module 目录映射正确。 */
    private void run_moduleDirectoryMapping(GameTestHelper helper) {
        Path base = null;
        try {
            base = tempBase("modules");
            ConfigPaths paths = new ConfigPaths(base);

            check(helper, paths.base().equals(base), "base() 应为注入目录");
            check(helper, paths.dir(ConfigPaths.Module.ROOT).equals(base), "ROOT 不加子目录");
            check(helper, paths.dir(ConfigPaths.Module.SPAWNER).equals(base), "SPAWNER 不加子目录");
            check(helper, paths.dir(ConfigPaths.Module.WEB).equals(base), "WEB 不加子目录");
            check(helper, paths.dir(ConfigPaths.Module.CORE).equals(base.resolve("core")), "CORE -> core/");
            check(helper, paths.dir(ConfigPaths.Module.GRID).equals(base.resolve("grid")), "GRID -> grid/");
            check(helper, paths.dir(ConfigPaths.Module.WAREHOUSE).equals(base.resolve("warehouse")),
                    "WAREHOUSE -> warehouse/");
            check(helper, paths.dir(ConfigPaths.Module.CONTAINER).equals(base.resolve("container")),
                    "CONTAINER -> container/");
            check(helper, paths.of(ConfigPaths.Module.GRID, "gear.json")
                    .equals(base.resolve("grid/gear.json")), "of() 应拼模块目录");
            check(helper, paths.legacy("gear.json").equals(base.resolve("gear.json")),
                    "legacy() 应为模组根下扁平路径");
            check(helper, ConfigPaths.Module.values().length == 13,
                    "Module 应有 13 个值，实际 " + ConfigPaths.Module.values().length);
            for (ConfigPaths.Module m : ConfigPaths.Module.values()) {
                boolean flat = m == ConfigPaths.Module.ROOT
                        || m == ConfigPaths.Module.SPAWNER
                        || m == ConfigPaths.Module.WEB;
                if (flat) {
                    check(helper, m.subdir() == null, m + " 应无子目录");
                } else {
                    check(helper, m.subdir() != null && paths.dir(m).equals(base.resolve(m.subdir())),
                            m + " 子目录映射错误");
                }
            }
            check(helper, "deltanexus".equals(ConfigPaths.standard().base().getFileName().toString()),
                    "standard() 应指向 config/deltanexus");
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(base);
        }
    }

    /** 7) 目录型配置：recipes/ 整树迁移并改名 .legacy.bak。 */
    private void run_recipeDirectoryMigrated(GameTestHelper helper) {
        Path base = null;
        try {
            base = tempBase("recipe-dir");
            write(base.resolve("recipes/lieshi/c1.json"), "R1");
            write(base.resolve("recipes/jinzhi/c2.json"), "R2");

            ConfigPaths paths = new ConfigPaths(base);
            ConfigPaths.MigrationReport report = paths.migrateAll();
            ConfigPaths.Entry entry = report.forFile(ConfigPaths.Module.GRID, "recipes");

            check(helper, entry.status == ConfigPaths.Status.MIGRATED,
                    "recipes/ 应迁移，实际 " + entry.status);
            check(helper, "R1".equals(read(base.resolve("grid/recipes/lieshi/c1.json"))),
                    "子目录文件应整树复制");
            check(helper, "R2".equals(read(base.resolve("grid/recipes/jinzhi/c2.json"))),
                    "第二个子目录文件应整树复制");
            check(helper, !Files.exists(base.resolve("recipes")), "旧 recipes/ 应已改名");
            check(helper, Files.isDirectory(base.resolve("recipes.legacy.bak")), "应生成 recipes.legacy.bak 目录");
            check(helper, "R1".equals(read(base.resolve("recipes.legacy.bak/lieshi/c1.json"))),
                    "备份目录应保留原内容");
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(base);
        }
    }

    /** 8) 极旧位置 config/deltanexus-sizes.json（模组文件夹上一级）也能迁移。 */
    private void run_sizesMigratedFromConfigRoot(GameTestHelper helper) {
        Path configRoot = null;
        try {
            configRoot = Files.createTempDirectory(buildDir(), "tmp-cfgtest-sizes-");
            Path base = configRoot.resolve("deltanexus");
            Files.createDirectories(base);
            Path veryOld = configRoot.resolve("deltanexus-sizes.json");
            write(veryOld, "SIZES");

            ConfigPaths paths = new ConfigPaths(base);
            ConfigPaths.MigrationReport report = paths.migrateAll();
            ConfigPaths.Entry entry = report.forFile(ConfigPaths.Module.GRID, "deltanexus-sizes.json");

            check(helper, entry.status == ConfigPaths.Status.MIGRATED,
                    "极旧位置应迁移，实际 " + entry.status);
            Path target = base.resolve("grid/deltanexus-sizes.json");
            check(helper, "SIZES".equals(read(target)), "新路径内容应与极旧配置一致");
            check(helper, !Files.exists(veryOld), "极旧配置应已改名");
            check(helper, Files.exists(configRoot.resolve("deltanexus-sizes.json.legacy.bak")),
                    "极旧配置应备份为 .legacy.bak");
        } catch (IOException e) {
            helper.fail("IO 异常: " + e);
        } finally {
            deleteTree(configRoot);
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /** GameTest 工作目录下的 build/（不存在则创建）。 */
    private static Path buildDir() throws IOException {
        Path build = Path.of("build");
        Files.createDirectories(build);
        return build;
    }

    /** 唯一的临时 base 目录：build/tmp-cfgtest-<name>-XXXX。 */
    private static Path tempBase(String name) throws IOException {
        return Files.createTempDirectory(buildDir(), "tmp-cfgtest-" + name + "-");
    }

    private static void write(Path file, String text) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private static String read(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    /** 统计 base 下所有 {@code .legacy.bak}（含目录名）数量。 */
    private static long countBackups(Path base) throws IOException {
        if (!Files.isDirectory(base)) {
            return 0;
        }
        try (Stream<Path> walk = Files.walk(base)) {
            return walk.filter(p -> p.getFileName().toString().endsWith(".legacy.bak")).count();
        }
    }

    /** 递归删除临时目录（best-effort，失败忽略）。 */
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

    /** 断言；失败时 helper.fail 会抛 GameTest 异常（不会被 catch (IOException) 吞掉）。 */
    private static void check(GameTestHelper helper, boolean ok, String message) {
        if (!ok) {
            helper.fail(message);
        }
    }

    // ---------------- 合并后的用例（精简 @GameTest 数量） ----------------

    /** 合并用例：absentBothNoop / legacyOnlyMigrated / bothPresentNewWins / idempotentOneBackup（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void migrationBasics(GameTestHelper helper) {
        run_absentBothNoop(helper);
        run_legacyOnlyMigrated(helper);
        run_bothPresentNewWins(helper);
        run_idempotentOneBackup(helper);
        helper.succeed();
    }

    /** 合并用例：failedMigrationFallsBack（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void migrationFailure(GameTestHelper helper) {
        run_failedMigrationFallsBack(helper);
        helper.succeed();
    }

    /** 合并用例：moduleDirectoryMapping / recipeDirectoryMigrated / sizesMigratedFromConfigRoot（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void moduleMapping(GameTestHelper helper) {
        run_moduleDirectoryMapping(helper);
        run_recipeDirectoryMigrated(helper);
        run_sizesMigratedFromConfigRoot(helper);
        helper.succeed();
    }
}
