package com.deltanexus.system.ballistic;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 弹甲配置兼容层（0.6.0Beta W12 清理后，W13 增加旧文件一次性清理）。
 *
 * <p>W6 的 {@code ballistic/ammo_tiers.json}、{@code armor_tiers.json}、{@code rules.json}
 * 分级子系统已经整体删除：</p>
 * <ul>
 *   <li>子弹等级 / 等级倍率矩阵 → W11 {@code bullets.json}（{@code system/bullet/BulletConfig}）；</li>
 *   <li>护甲等级 → 护甲物品 NBT {@code dn.ArmorTier}（{@link BallisticArmorNbt}）。</li>
 * </ul>
 *
 * <p>本类因此不再读写任何文件，只保留调用方需要的入口（{@code DeltaNexus} 构造期与
 * Web 编辑器保存后的 {@code reload()} / {@code writeDefaultIfMissing()}）与
 * 部位倍率兜底值，避免破坏既有接线。</p>
 *
 * <p><b>W13 旧文件一次性清理</b>（用户反馈 #9：升级后 {@code config/deltanexus/ballistic/}
 * 里仍躺着 {@code ammo_tiers.json} / {@code armor_tiers.json} / {@code rules.json}）：
 * 上面这些兼容入口会在首次调用时尝试删除这三个确切文件名（仅删除<b>服务端配置目录</b>里的
 * 这些旧文件，不碰 {@code bullets.json} / {@code magazines.json}），成功/失败都只记日志、
 * 吞掉异常，绝不阻塞启动；整个进程生命周期只扫一次盘。旧 {@code ammo_0} 类文件在仓库内
 * 从未由任何代码生成（已 grep 确认），因此不做通配删除，避免误删用户自己的 JSON。</p>
 */
public final class BallisticConfig {

    /** 头部倍率默认值（无 {@code bullets.json} 时的兜底）。 */
    public static final double DEFAULT_HEADSHOT_MULTIPLIER = 1.5D;

    /** 四肢倍率默认值（无 {@code bullets.json} 时的兜底）。 */
    public static final double DEFAULT_LIMB_MULTIPLIER = 0.75D;

    /** 旧 rules.json 的公式标识（保留常量，便于文档/测试引用）。 */
    public static final String DEFAULT_FORMULA = "vanilla_then_multiplier";

    /** W6 旧分级子系统遗留的文件名（只清理这三个确切名字）。 */
    private static final String[] LEGACY_FILE_NAMES = {
            "ammo_tiers.json", "armor_tiers.json", "rules.json"
    };

    /** 一次性清理是否已经执行过（整个进程只扫一次盘）。 */
    private static final AtomicBoolean LEGACY_CLEANED = new AtomicBoolean(false);

    private static volatile BallisticConfig instance = new BallisticConfig();

    private BallisticConfig() {
    }

    /** 旧弹甲配置目录（{@code config/deltanexus/ballistic/}，现仅 W11 bullets.json 使用）。 */
    public static Path standardDir() {
        return ConfigPaths.standard().dir(ConfigPaths.Module.BALLISTIC);
    }

    /** 当前快照（无文件 IO，恒返回同一实例）。 */
    public static BallisticConfig get() {
        return instance;
    }

    /** 配置来源目录（兼容旧调用；W12 起不再读取文件）。 */
    public Path sourceDir() {
        return standardDir();
    }

    /**
     * 头部命中倍率。
     *
     * <p>优先取 W11 {@code bullets.json} 的 {@code headshot_multiplier}，读取失败回落 1.5。</p>
     *
     * @return 倍率，恒 {@code >= 0}
     */
    public double headshotMultiplier() {
        try {
            double value = com.deltanexus.system.bullet.BulletConfig.get().headshotMultiplier();
            return Double.isNaN(value) || value < 0.0D ? DEFAULT_HEADSHOT_MULTIPLIER : value;
        } catch (RuntimeException e) {
            return DEFAULT_HEADSHOT_MULTIPLIER;
        }
    }

    /**
     * 四肢命中倍率。
     *
     * <p>优先取 W11 {@code bullets.json} 的 {@code limb_multiplier}，读取失败回落 0.75。</p>
     *
     * @return 倍率，恒 {@code >= 0}
     */
    public double limbMultiplier() {
        try {
            double value = com.deltanexus.system.bullet.BulletConfig.get().limbMultiplier();
            return Double.isNaN(value) || value < 0.0D ? DEFAULT_LIMB_MULTIPLIER : value;
        } catch (RuntimeException e) {
            return DEFAULT_LIMB_MULTIPLIER;
        }
    }

    /** 兼容入口：W12 起无文件可重载，保留为空实现；首次调用顺带清理 W6 旧分级文件。 */
    public static void reload() {
        cleanupLegacyFilesOnce();
    }

    /** 兼容入口：W12 起无文件可重载，保留为空实现；首次调用顺带清理 W6 旧分级文件。 */
    public static void reload(Path baseDir) {
        cleanupLegacyFilesOnce(baseDir);
    }

    /** 兼容入口：返回当前快照（不再解析目录）；首次调用顺带清理 W6 旧分级文件。 */
    public static BallisticConfig load(Path baseDir) {
        cleanupLegacyFilesOnce(baseDir);
        return instance;
    }

    /**
     * 兼容入口：W12 起不再写 {@code ammo_tiers.json}/{@code armor_tiers.json}/{@code rules.json}。
     *
     * <p>默认文件由 {@code DeltaNexus} 构造期的
     * {@code BulletConfig.writeDefaultIfMissing(...)} 负责（{@code bullets.json}）。
     * 本方法在首次调用时顺带清理 W6 遗留的旧分级文件。</p>
     */
    public static void writeDefaultIfMissing() {
        cleanupLegacyFilesOnce();
    }

    /** 兼容入口：同上（指定目录版本）。 */
    public static void writeDefaultIfMissing(Path baseDir) {
        cleanupLegacyFilesOnce(baseDir);
    }

    // ------------------------------------------------------------------
    // W13：旧分级文件一次性清理
    // ------------------------------------------------------------------

    /** 标准配置目录版本（{@code config/deltanexus/ballistic/}）。 */
    private static void cleanupLegacyFilesOnce() {
        try {
            cleanupLegacyFilesOnce(standardDir());
        } catch (RuntimeException e) {
            // 配置根目录都解析不出来时绝不阻塞启动
            DeltaNexus.LOGGER.warn("[DN] 无法定位弹甲配置目录，跳过旧文件清理：{}", e.toString());
        }
    }

    /**
     * 一次性清理旧分级文件。
     *
     * <p>只删除 {@link #LEGACY_FILE_NAMES} 里的确切文件名，且只删普通文件；
     * 目录不存在 / 没有这些文件时静默跳过。删除后回读（{@link Files#exists}）确认，
     * 任何异常都吞掉只记日志——配置清理绝不能影响服务端启动。</p>
     *
     * @param baseDir 弹甲配置目录（{@code config/deltanexus/ballistic/}；null 时静默跳过）
     */
    private static void cleanupLegacyFilesOnce(Path baseDir) {
        if (baseDir == null || !LEGACY_CLEANED.compareAndSet(false, true)) {
            return;
        }
        int removed = 0;
        for (String name : LEGACY_FILE_NAMES) {
            Path file = baseDir.resolve(name);
            try {
                if (!Files.isRegularFile(file)) {
                    continue;
                }
                Files.deleteIfExists(file);
                // 回读校验：确认真的删掉了
                if (Files.exists(file)) {
                    DeltaNexus.LOGGER.warn("[DN] 弹甲旧配置文件删除失败（仍存在）：{}", file);
                    continue;
                }
                removed++;
                DeltaNexus.LOGGER.info("[DN] 已清理弹甲旧配置文件（W6 分级子系统已删除）：{}", file);
            } catch (IOException | RuntimeException e) {
                DeltaNexus.LOGGER.warn("[DN] 清理弹甲旧配置文件失败 {}：{}", file, e.toString());
            }
        }
        if (removed > 0) {
            DeltaNexus.LOGGER.info("[DN] 弹甲旧文件清理完成：共删除 {} 个（ammo_tiers/armor_tiers/rules）", removed);
        }
    }

    /** 测试用：重置为默认快照（并允许下一次调用重新执行旧文件清理）。 */
    public static void clearForTests() {
        instance = new BallisticConfig();
        LEGACY_CLEANED.set(false);
    }
}
