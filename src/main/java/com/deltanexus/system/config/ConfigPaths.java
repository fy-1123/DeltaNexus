package com.deltanexus.system.config;

import com.deltanexus.system.DeltaNexus;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * 配置路径的唯一来源（0.6.0Beta / W1-A「配置分目录基座」）。
 *
 * <p>模组配置从「{@code config/deltanexus/} 下一个平铺文件夹」改为<b>按模块分目录</b>：
 * {@code config/deltanexus/core|grid|warehouse|trade|match|extract|value|loot|container/}。
 * 所有模块的配置只允许通过本类取路径，禁止再手写 {@code FMLPaths.CONFIGDIR.get().resolve("deltanexus/…")}。</p>
 *
 * <p>本类可注入 base 目录（{@link #ConfigPaths(Path)}），测试用 {@code build/tmp-cfgtest-*} 临时目录，
 * 绝不触碰真实 config；生产代码统一用 {@link #standard()}。</p>
 *
 * <p>迁移语义（{@link #migrateAll()} / {@link #migrate(Module, String)}）：</p>
 * <ul>
 *   <li>新路径不存在 && 旧（扁平）路径存在 → 复制到新路径，旧文件改名 {@code <名>.legacy.bak}；</li>
 *   <li>新路径存在 && 旧路径也存在 → 以新为准，仅记警告，旧文件保留（不改名）；</li>
 *   <li>复制/创建目录失败 → 回退用旧路径（{@link Entry#effective}）并记警告，配置仍可读写；</li>
 *   <li>幂等：旧文件已改名为 {@code .legacy.bak} 后不再产生新备份；备份已存在时跳过改名。</li>
 * </ul>
 *
 * <p>全程 {@code java.nio} + {@link DeltaNexus#LOGGER}，<b>不抛异常</b>（读写失败只记日志/降级）。</p>
 */
public final class ConfigPaths {

    /** 模组配置模块：决定子目录名（ROOT / WEB 不加子目录）。 */
    public enum Module {
        /** 模组配置根（{@code config/deltanexus/}），如 permissions.json。 */
        ROOT(null),
        /** 核心（全局 lore、安全箱限制、工作台注册表）。 */
        CORE("core"),
        /** 格式背包（尺寸、类、装备、升级树、配方）。 */
        GRID("grid"),
        WAREHOUSE("warehouse"),
        TRADE("trade"),
        MATCH("match"),
        EXTRACT("extract"),
        VALUE("value"),
        LOOT("loot"),
        CONTAINER("container"),
        /** DFS（dealt_force_skills）改枪台规则：兑换比与兑换上下限。 */
        DFS("dfs"),
        /** 刷怪器（0.6.28 起在 config/deltanexus/spawner/）。 */
        SPAWNER("spawner"),
        /** 旧 Web 编辑器目录占位（无子目录）。 */
        WEB(null);

        private final String subdir;

        Module(String subdir) {
            this.subdir = subdir;
        }

        /** 子目录名；{@code null} = 无子目录（直接放模组配置根）。 */
        public String subdir() {
            return subdir;
        }
    }

    /** 迁移状态。 */
    public enum Status {
        /** 旧文件已复制到新位置并改名 {@code .legacy.bak}。 */
        MIGRATED,
        /** 新位置已存在，无需迁移。 */
        ALREADY_NEW,
        /** 新旧同时存在：以新为准（旧文件保留，仅告警）。 */
        BOTH_PRESENT,
        /** 新旧都不存在。 */
        ABSENT,
        /** 复制/建目录失败：已回退旧路径（{@link Entry#effective}）。 */
        FAILED
    }

    /** 单个已知配置项的迁移描述。 */
    public static final class KnownFile {
        /** 目标模块。 */
        public final Module module;
        /** 文件名（目录迁移时为目录名）。 */
        public final String fileName;
        /** 是否为目录（如 {@code recipes/} 这类整目录迁移）。 */
        public final boolean directory;
        /** 旧位置是否可能是 {@code config/<名>}（模组文件夹的上一级，0.5.1Beta 前的极旧位置）。 */
        public final boolean legacyAtConfigRoot;
        /**
         * 旧位置是否可能是模组根下的同名平铺文件（分目录前的 {@code config/deltanexus/<名>}）。
         *
         * <p>默认 {@code true}。仅当同名平铺文件属于<b>另一个</b>配置时置 {@code false}——
         * 例如 {@code match/global.json} 与刷兵的根下 {@code global.json} 同名不同物，
         * 若按同名平铺去迁移会把刷兵全局保护偷成战局全局规则。</p>
         */
        public final boolean legacyFlat;

        KnownFile(Module module, String fileName, boolean directory, boolean legacyAtConfigRoot) {
            this(module, fileName, directory, legacyAtConfigRoot, true);
        }

        KnownFile(Module module, String fileName, boolean directory, boolean legacyAtConfigRoot, boolean legacyFlat) {
            this.module = module;
            this.fileName = fileName;
            this.directory = directory;
            this.legacyAtConfigRoot = legacyAtConfigRoot;
            this.legacyFlat = legacyFlat;
        }

        @Override
        public String toString() {
            return module + "/" + fileName;
        }
    }

    /** 单条迁移结果。 */
    public static final class Entry {
        /** 所属模块。 */
        public final Module module;
        /** 文件名。 */
        public final String fileName;
        /** 迁移状态。 */
        public final Status status;
        /** 迁移后应使用的路径：成功/已在新位置 → 新路径；失败 → 回退的旧路径。 */
        public final Path effective;
        /** 实际参与迁移的旧路径（没有旧文件时为 {@code null}）。 */
        public final Path legacyPath;
        /** 人读说明（日志/报告用）。 */
        public final String detail;

        private Entry(KnownFile known, Status status, Path effective, Path legacyPath, String detail) {
            this.module = known.module;
            this.fileName = known.fileName;
            this.status = status;
            this.effective = effective;
            this.legacyPath = legacyPath;
            this.detail = detail;
        }

        /** 本次是否真的发生了迁移。 */
        public boolean migrated() {
            return status == Status.MIGRATED;
        }

        /** 配置是否可用（迁移成功 / 已在新位置 / 以新为准 / 旧位置都没有 → 交由调用方写默认）。 */
        public boolean usable() {
            return status != Status.FAILED;
        }

        @Override
        public String toString() {
            return module + "/" + fileName + " -> " + status + " (" + effective + ")";
        }
    }

    /** 批量迁移报告。 */
    public static final class MigrationReport {
        private final List<Entry> entries;

        private MigrationReport(List<Entry> entries) {
            this.entries = List.copyOf(entries);
        }

        /** 全部结果（与 {@link #knownFiles()} 顺序一致）。 */
        public List<Entry> entries() {
            return entries;
        }

        /** 按模块 + 文件名取结果；未知项返回 {@code null}。 */
        public Entry forFile(Module module, String fileName) {
            for (Entry e : entries) {
                if (e.module == module && e.fileName.equals(fileName)) {
                    return e;
                }
            }
            return null;
        }

        /** 真正发生迁移的条目数。 */
        public int migratedCount() {
            int n = 0;
            for (Entry e : entries) {
                if (e.status == Status.MIGRATED) {
                    n++;
                }
            }
            return n;
        }

        /** 迁移失败（已回退旧路径）的条目数。 */
        public int failedCount() {
            int n = 0;
            for (Entry e : entries) {
                if (e.status == Status.FAILED) {
                    n++;
                }
            }
            return n;
        }

        /** 没有失败条目即视为正常（只读盘会返回 false，但不会抛异常）。 */
        public boolean allOk() {
            return failedCount() == 0;
        }

        @Override
        public String toString() {
            return "MigrationReport{migrated=" + migratedCount() + ", failed=" + failedCount()
                    + ", entries=" + entries.size() + "}";
        }
    }

    /** 已知配置清单（迁移 + {@link #migrate(Module, String)} 的目录/旧位置判定都以此为准）。 */
    private static final List<KnownFile> KNOWN_FILES = List.of(
            // ---- 核心模块 config/deltanexus/core/ ----
            new KnownFile(Module.CORE, "global_lore.json", false, false),
            new KnownFile(Module.CORE, "safe_box_restrictions.json", false, false),
            new KnownFile(Module.CORE, "workbenches.json", false, false),
            new KnownFile(Module.CORE, "map_preview.json", false, false),
            new KnownFile(Module.CORE, "hud.json", false, false),
            // ---- 网格模块 config/deltanexus/grid/ ----
            new KnownFile(Module.GRID, "upgrade_tree.json", false, false),
            new KnownFile(Module.GRID, "recipes", true, false),
            new KnownFile(Module.GRID, "deltanexus-sizes.json", false, true),
            new KnownFile(Module.GRID, "grid_classes.json", false, false),
            new KnownFile(Module.GRID, "gear.json", false, false),
            // ---- 模组根 config/deltanexus/（新旧同路径） ----
            new KnownFile(Module.ROOT, "permissions.json", false, false),
            new KnownFile(Module.ROOT, "world_rules.json", false, false),
            new KnownFile(Module.ROOT, "trade.json", false, false),
            new KnownFile(Module.ROOT, "trade-stock.json", false, false),
            new KnownFile(Module.ROOT, "global.json", false, false),
            new KnownFile(Module.ROOT, "logging.json", false, false),
            new KnownFile(Module.ROOT, "lock_demo.json", false, false),
            new KnownFile(Module.ROOT, "decrypt_demo.json", false, false),
            // ---- DFS config/deltanexus/dfs/ ----
            new KnownFile(Module.DFS, "dfs_workbench.json", false, false),
            new KnownFile(Module.DFS, "dfs_link.json", false, false),
            // ---- 刷怪器 config/deltanexus/spawner/ ----
            new KnownFile(Module.SPAWNER, "spawners.json", false, false),
            new KnownFile(Module.SPAWNER, "groups.json", false, false),
            // ---- 战局 config/deltanexus/match/ ----
            // match/global.json 与根下刷兵的 global.json 同名不同物：不按同名平铺迁移
            new KnownFile(Module.MATCH, "global.json", false, false, false),
            new KnownFile(Module.MATCH, "bot_presets.json", false, false),
            new KnownFile(Module.MATCH, "raids", true, false),
            // ---- 撤离点 / 战利品 / 物品价值 / 解谜容器 ----
            new KnownFile(Module.EXTRACT, "points.json", false, false),
            new KnownFile(Module.LOOT, "tables.json", false, false),
            new KnownFile(Module.VALUE, "item_values.json", false, false),
            new KnownFile(Module.CONTAINER, "puzzle_containers.json", false, false)
    );

    /** 串行化迁移（多线程首次初始化时避免同一文件被并发改名的噪音日志）。 */
    private static final Object MIGRATION_LOCK = new Object();

    private final Path base;

    /** 注入 base 目录（{@code FMLPaths.CONFIGDIR.get().resolve("deltanexus")} 或测试临时目录）。 */
    public ConfigPaths(Path base) {
        this.base = Objects.requireNonNull(base, "base");
    }

    /** 生产环境：{@code config/deltanexus/}。 */
    public static ConfigPaths standard() {
        return new ConfigPaths(FMLPaths.CONFIGDIR.get().resolve("deltanexus"));
    }

    /** 模组配置根目录。 */
    public Path base() {
        return base;
    }

    /** 模块目录（ROOT / WEB 返回 {@link #base()}）。 */
    public Path dir(Module module) {
        String sub = module == null ? null : module.subdir();
        return sub == null || sub.isEmpty() ? base : base.resolve(sub);
    }

    /** 模块目录下的文件路径。 */
    public Path of(Module module, String fileName) {
        return dir(module).resolve(fileName);
    }

    /** 旧扁平路径（模组配置根 {@code deltanexus/} 下同名文件，即分目录前的位置）。 */
    public Path legacy(String fileName) {
        return base.resolve(fileName);
    }

    /** 已知配置清单（只读）。 */
    public static List<KnownFile> knownFiles() {
        return KNOWN_FILES;
    }

    /**
     * 懒迁移单个配置并返回<b>应使用的路径</b>（供各配置类静态初始化用）。
     *
     * <p>迁移成功/已在新位置 → 新路径；迁移失败 → 旧路径（降级）；不存在 → 新路径（调用方可写默认）。</p>
     */
    public Path resolve(Module module, String fileName) {
        return migrate(module, fileName).effective;
    }

    /** 迁移单个配置项（幂等、不抛异常）。 */
    public Entry migrate(Module module, String fileName) {
        return migrateOne(knownFileFor(module, fileName));
    }

    /** 按已知清单批量迁移（幂等、不抛异常）。 */
    public MigrationReport migrateAll() {
        List<Entry> result = new ArrayList<>(KNOWN_FILES.size());
        synchronized (MIGRATION_LOCK) {
            for (KnownFile known : KNOWN_FILES) {
                result.add(migrateOne(known));
            }
        }
        MigrationReport report = new MigrationReport(result);
        DeltaNexus.LOGGER.info("[DN] 配置分目录迁移完成：{}（回退 {} 项）",
                report, report.failedCount());
        return report;
    }

    // ------------------------------------------------------------------
    // 实现
    // ------------------------------------------------------------------

    private static KnownFile knownFileFor(Module module, String fileName) {
        for (KnownFile known : KNOWN_FILES) {
            if (known.module == module && known.fileName.equals(fileName)) {
                return known;
            }
        }
        return new KnownFile(module, fileName, false, false);
    }

    /** 旧位置候选（按优先级：模组根扁平 → 模组根的上一级 config/，仅显式声明的条目）。 */
    private List<Path> legacyCandidates(KnownFile known) {
        List<Path> out = new ArrayList<>(2);
        if (known.legacyFlat) {
            Path flat = legacy(known.fileName);
            if (!samePath(flat, of(known.module, known.fileName))) {
                out.add(flat);
            }
        }
        Path parent = base.getParent();
        if (known.legacyAtConfigRoot && parent != null) {
            Path configRoot = parent.resolve(known.fileName);
            if (!samePath(configRoot, of(known.module, known.fileName))) {
                out.add(configRoot);
            }
        }
        return out;
    }

    private Entry migrateOne(KnownFile known) {
        synchronized (MIGRATION_LOCK) {
            return migrateOneLocked(known);
        }
    }

    private Entry migrateOneLocked(KnownFile known) {
        Path target = of(known.module, known.fileName);
        boolean targetExists = Files.exists(target);

        Path legacyHit = null;
        for (Path candidate : legacyCandidates(known)) {
            if (Files.exists(candidate)) {
                legacyHit = candidate;
                break;
            }
        }

        // ROOT 模块新旧同路径（permissions.json 等）：本来就在最终位置
        if (legacyHit != null && samePath(legacyHit, target)) {
            return new Entry(known, targetExists ? Status.ALREADY_NEW : Status.ABSENT,
                    target, null, "新旧同路径，无需迁移");
        }
        if (targetExists && legacyHit != null) {
            DeltaNexus.LOGGER.warn("[DN] 配置迁移：新位置与旧位置同时存在，以新为准 {}（旧文件保留 {}）",
                    target, legacyHit);
            return new Entry(known, Status.BOTH_PRESENT, target, legacyHit, "以新为准，旧文件保留");
        }
        if (targetExists) {
            return new Entry(known, Status.ALREADY_NEW, target, null, "已在新位置");
        }
        if (legacyHit == null) {
            return new Entry(known, Status.ABSENT, target, null, "旧配置不存在");
        }

        // 复制（目录递归复制整棵树）
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (known.directory) {
                copyTree(legacyHit, target);
            } else {
                Files.copy(legacyHit, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 配置迁移失败，回退旧路径 {}（{}）", legacyHit, e.toString());
            return new Entry(known, Status.FAILED, legacyHit, legacyHit, "复制失败，已回退旧路径");
        }

        // 旧文件改名 <名>.legacy.bak（幂等：备份已存在则跳过，旧文件改名失败也保留原文件）
        Path backup = legacyHit.resolveSibling(legacyHit.getFileName() + ".legacy.bak");
        if (!Files.exists(backup)) {
            try {
                Files.move(legacyHit, backup);
            } catch (Exception e) {
                DeltaNexus.LOGGER.warn("[DN] 旧配置改名失败（原文件保留）：{}（{}）", legacyHit, e.toString());
            }
        }
        DeltaNexus.LOGGER.info("[DN] 配置迁移：{} -> {}", legacyHit, target);
        return new Entry(known, Status.MIGRATED, target, legacyHit, "已迁移并备份旧文件");
    }

    /** 递归复制目录（不跟随符号链接；目标已存在时覆盖文件）。 */
    private static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> walk = Files.walk(from)) {
            for (Path source : (Iterable<Path>) walk::iterator) {
                Path dest = to.resolve(from.relativize(source).toString());
                if (Files.isDirectory(source)) {
                    Files.createDirectories(dest);
                } else {
                    Files.copy(source, dest, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static boolean samePath(Path a, Path b) {
        return a.normalize().equals(b.normalize());
    }
}
