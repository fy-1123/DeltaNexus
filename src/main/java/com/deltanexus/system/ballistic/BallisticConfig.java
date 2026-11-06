package com.deltanexus.system.ballistic;

import com.deltanexus.system.config.ConfigPaths;

import java.nio.file.Path;

/**
 * 弹甲配置兼容层（0.6.0Beta W12 清理后；W19 起连旧文件清理也一并删除）。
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
 * <p><b>W19 起不再清理旧文件</b>：0.6.0 未发布，{@code ammo_tiers.json} /
 * {@code armor_tiers.json} / {@code rules.json} 三个文件名已从代码里彻底消失，
 * 用户要求「大胆切割」，因此兼容入口全部退化为空实现，不再扫盘、不再删任何文件。</p>
 */
public final class BallisticConfig {

    /** 头部倍率默认值（无 {@code bullets.json} 时的兜底）。 */
    public static final double DEFAULT_HEADSHOT_MULTIPLIER = 1.5D;

    /** 四肢倍率默认值（无 {@code bullets.json} 时的兜底）。 */
    public static final double DEFAULT_LIMB_MULTIPLIER = 0.75D;

    /** 旧 rules.json 的公式标识（保留常量，便于文档/测试引用）。 */
    public static final String DEFAULT_FORMULA = "vanilla_then_multiplier";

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

    /** 兼容入口：W12 起无文件可重载，保留为空实现。 */
    public static void reload() {
        // W19 起不再做旧文件清理（ammo_tiers/armor_tiers/rules 已彻底切割）
    }

    /** 兼容入口：W12 起无文件可重载，保留为空实现。 */
    public static void reload(Path baseDir) {
        // W19 起不再做旧文件清理（ammo_tiers/armor_tiers/rules 已彻底切割）
    }

    /** 兼容入口：返回当前快照（不再解析目录）。 */
    public static BallisticConfig load(Path baseDir) {
        return instance;
    }

    /**
     * 兼容入口：W12 起不再写 {@code ammo_tiers.json}/{@code armor_tiers.json}/{@code rules.json}。
     *
     * <p>默认文件由 {@code DeltaNexus} 构造期的
     * {@code BulletConfig.writeDefaultIfMissing(...)} 负责（{@code bullets.json}）。</p>
     */
    public static void writeDefaultIfMissing() {
        // 空实现：默认文件由 BulletConfig 负责
    }

    /** 兼容入口：同上（指定目录版本）。 */
    public static void writeDefaultIfMissing(Path baseDir) {
        // 空实现：默认文件由 BulletConfig 负责
    }

    /** 测试用：重置为默认快照。 */
    public static void clearForTests() {
        instance = new BallisticConfig();
    }
}
