package com.deltanexus.system.bullet;

/**
 * 弹甲伤害结算的纯数学部分（W7「高级弹打低级甲 / 同级 / 打肉体 / 低级弹打高级甲」）。
 *
 * <p>输入只有等级（弹药等级、护甲等级）与子弹等级定义，<b>不触碰任何 Minecraft 类</b>，
 * 因此可完整 GameTest 覆盖四种组合：</p>
 *
 * <ul>
 *   <li>高级弹打低级甲：{@code armorLevel > 0} 且 {@code Δ = ammo - armor ≥ 2} → 肉伤 100%、护甲正常掉耐久；</li>
 *   <li>同级弹打同级甲：{@code Δ = 0} → 肉伤 60%、护甲掉耐久加快（部分穿透）；</li>
 *   <li>打肉体：{@code armorLevel <= 0} → 肉伤 100%、不产生护甲伤害；</li>
 *   <li>低级弹打高级甲：{@code Δ ≤ -1} → 肉伤 35%/20%（钝击）、护甲掉耐久更多。</li>
 * </ul>
 *
 * <p>倍率表来自 {@link BulletConfig#fleshMultiplier(int, int)} 与
 * {@link BulletConfig#armorDamageMultiplier(int, int)}（支持 JSON 稀疏覆盖）。</p>
 */
public final class BulletMath {

    /** 护甲耐久伤害上限（防止异常配置一击碎甲）。 */
    public static final int MAX_ARMOR_DURABILITY = 1000;

    private BulletMath() {
    }

    /**
     * 计算一次命中的结算结果（旧签名：按 {@code baseAmount = 1} 结算，仅供无实际伤害的展示/测试）。
     *
     * @param config     子弹配置（{@code null} → {@link BulletConfig#get()}）
     * @param ammoLevel  弹药等级（已解析逐发等级）
     * @param armorLevel 目标护甲等级（0 = 无甲/肉体）
     * @return 结算结果，永不为 {@code null}
     */
    public static Result resolve(BulletConfig config, int ammoLevel, int armorLevel) {
        return resolve(config, ammoLevel, armorLevel, 1.0F);
    }

    /**
     * 计算一次命中的结算结果。
     *
     * <p>W11（用户反馈：分级数值应是「当前枪械伤害的倍率」而不是定值）：
     * 肉伤倍率 = {@code tier.fleshDamageMultiplier × 矩阵肉伤倍率}（再由 {@link #fleshDamage(float, double)}
     * 乘上基础伤害）；护甲耐久伤害 = {@code round(baseAmount × tier.armorDamageMultiplier × 矩阵护甲倍率)}。</p>
     *
     * @param config     子弹配置（{@code null} → {@link BulletConfig#get()}）
     * @param ammoLevel  弹药等级（已解析逐发等级）
     * @param armorLevel 目标护甲等级（0 = 无甲/肉体）
     * @param baseAmount 本次命中的基础伤害（TACZ {@code EntityHurtByGunEvent#getBaseAmount()}）
     * @return 结算结果，永不为 {@code null}
     */
    public static Result resolve(BulletConfig config, int ammoLevel, int armorLevel, float baseAmount) {
        return resolve(config, null, ammoLevel, armorLevel, baseAmount);
    }

    /**
     * 计算一次命中的结算结果（W13 #7：按「弹种 × 等级」取独立倍率）。
     *
     * <p>{@code ammoId} 为空时回退旧的「按等级」语义（{@link #resolve(BulletConfig, int, int, float)}），
     * 旧配置/旧存档无痛。</p>
     *
     * @param config     子弹配置（{@code null} → {@link BulletConfig#get()}）
     * @param ammoId     这一发的弹药物品 id（可为 {@code null}/空 = 只按等级）
     * @param ammoLevel  弹药等级（已解析逐发等级）
     * @param armorLevel 目标护甲等级（0 = 无甲/肉体）
     * @param baseAmount 本次命中的基础伤害
     * @return 结算结果，永不为 {@code null}
     */
    public static Result resolve(BulletConfig config, String ammoId, int ammoLevel, int armorLevel,
                                 float baseAmount) {
        BulletConfig actual = config == null ? BulletConfig.get() : config;
        BulletTier tier = actual.tierFor(ammoId, ammoLevel);
        // 肉伤 = 基础伤害 × tier.fleshDamageMultiplier × 矩阵肉伤倍率
        double fleshMultiplier = tier.fleshDamageMultiplier() * actual.fleshMultiplier(ammoLevel, armorLevel);
        // 护甲耐久伤害 = round(基础伤害 × tier.armorDamageMultiplier × 矩阵护甲倍率)
        double armorMultiplier = actual.armorDamageMultiplier(ammoLevel, armorLevel);
        float safeBase = safeBaseAmount(baseAmount);
        int armorDurability = armorLevel <= 0 ? 0
                : clampDurability((int) Math.round(safeBase * tier.armorDamageMultiplier() * armorMultiplier));
        return new Result(fleshMultiplier, armorDurability);
    }

    /**
     * 基础伤害的防御性夹取（{@code NaN}/负值 → 0）。
     *
     * @param baseAmount 原始基础伤害
     * @return 可参与乘法的非负伤害
     */
    public static float safeBaseAmount(float baseAmount) {
        if (Float.isNaN(baseAmount) || baseAmount <= 0.0F) {
            return 0.0F;
        }
        return Math.min(MAX_ARMOR_DURABILITY * 1000.0F, baseAmount);
    }

    /**
     * 计算最终肉伤（原版/枪械基础伤害 × 肉伤倍率）。
     *
     * @param baseAmount 基础伤害（TACZ 提供的 {@code baseAmount}）
     * @param fleshMultiplier 肉伤倍率
     * @return 最终肉伤（≥0，NaN/负值 → 0）
     */
    public static float fleshDamage(float baseAmount, double fleshMultiplier) {
        if (Float.isNaN(baseAmount) || baseAmount <= 0.0F) {
            return 0.0F;
        }
        double result = baseAmount * BulletTier.clampStat(fleshMultiplier);
        if (Double.isNaN(result) || result <= 0.0D) {
            return 0.0F;
        }
        return (float) Math.min(Float.MAX_VALUE, result);
    }

    /**
     * 是否属于「高级弹打低级甲」（完全穿透）。
     *
     * @param ammoLevel  弹药等级
     * @param armorLevel 护甲等级
     * @return 完全穿透时 {@code true}
     */
    public static boolean fullPenetration(int ammoLevel, int armorLevel) {
        return armorLevel > 0 && ammoLevel - armorLevel >= 2;
    }

    /**
     * 是否属于「打肉体」（目标无有效护甲）。
     *
     * @param armorLevel 护甲等级
     * @return 无甲时 {@code true}
     */
    public static boolean fleshOnly(int armorLevel) {
        return armorLevel <= 0;
    }

    /**
     * 是否属于「同级弹打同级甲」。
     *
     * @param ammoLevel  弹药等级
     * @param armorLevel 护甲等级
     * @return 等级相同时 {@code true}
     */
    public static boolean sameLevel(int ammoLevel, int armorLevel) {
        return armorLevel > 0 && ammoLevel == armorLevel;
    }

    /**
     * 是否属于「低级弹打高级甲」。
     *
     * @param ammoLevel  弹药等级
     * @param armorLevel 护甲等级
     * @return 弹药等级低于护甲等级时 {@code true}
     */
    public static boolean underPenetration(int ammoLevel, int armorLevel) {
        return armorLevel > 0 && ammoLevel < armorLevel;
    }

    private static int clampDurability(int value) {
        if (value <= 0) {
            return 0;
        }
        return Math.min(MAX_ARMOR_DURABILITY, value);
    }

    /**
     * 一次命中的结算结果。
     *
     * @param fleshMultiplier      肉伤倍率（已含子弹等级倍率与矩阵倍率，直接乘以基础伤害）
     * @param armorDurability      护甲耐久伤害（无甲为 0）
     */
    public record Result(double fleshMultiplier, int armorDurability) {
    }
}
