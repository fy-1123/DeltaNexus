package com.deltanexus.system.ballistic;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

/**
 * 护甲物品等级 NBT（W10 模块五 §护甲解绑）。
 *
 * <p>定位：把「护甲分级」从弹药等级上彻底解绑 —— 护甲等级由<b>护甲物品自己</b>携带，
 * 键为 {@value #ARMOR_TIER_TAG}（1..{@link ArmorTier#MAX_LEVEL}）。弹甲结算
 * （{@link BallisticService#armorLevel(ItemStack)} / {@link BallisticService#armorLevel(net.minecraft.world.entity.LivingEntity)}）
 * 优先读本键，只有未写该键时才回落到 {@code armor_tiers.json} 的
 * {@code items/tags} 映射（旧配置照常生效），最后回落 {@code default_tier}。</p>
 *
 * <p>与弹药侧 {@code dn.BulletTier} 的关系：<b>互不推断</b>。子弹等级只决定穿透与伤害，
 * 护甲等级只保护穿戴者；两侧 NBT 键名不同、读写互不引用。</p>
 *
 * <p>线程模型：纯 NBT 读写，无静态可变状态，可在任意服务端线程调用。</p>
 */
public final class BallisticArmorNbt {

    /** 护甲物品等级 NBT 键（整数，{@code 1..}{@link ArmorTier#MAX_LEVEL}）。 */
    public static final String ARMOR_TIER_TAG = "dn.ArmorTier";

    private BallisticArmorNbt() {
    }

    /**
     * 读取护甲物品等级。
     *
     * @param stack 护甲物品（{@code null}/空/未写键 → {@code 0}）
     * @return 等级 {@code 1..}{@link ArmorTier#MAX_LEVEL}，未写返回 {@code 0}
     */
    public static int armorTier(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        try {
            CompoundTag tag = stack.getTag();
            if (tag == null || !tag.contains(ARMOR_TIER_TAG)) {
                return 0;
            }
            return clampTier(tag.getInt(ARMOR_TIER_TAG));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * 是否显式写了护甲等级。
     *
     * @param stack 物品（可为 {@code null}）
     * @return 写了合法等级（{@code >=1}）返回 {@code true}
     */
    public static boolean hasArmorTier(ItemStack stack) {
        return armorTier(stack) > 0;
    }

    /**
     * 写入护甲物品等级。
     *
     * <p>等级先夹到 {@code 1..}{@link ArmorTier#MAX_LEVEL}；{@code tier <= 0} 等价于
     * {@link #clearArmorTier(ItemStack)}。</p>
     *
     * @param stack 护甲物品（{@code null}/空 → 忽略）
     * @param tier  等级
     * @return 实际写入的等级（{@code 0} = 已清除/未写入）
     */
    public static int setArmorTier(ItemStack stack, int tier) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        if (tier <= 0) {
            clearArmorTier(stack);
            return 0;
        }
        int clamped = clampTier(tier);
        try {
            stack.getOrCreateTag().putInt(ARMOR_TIER_TAG, clamped);
        } catch (RuntimeException e) {
            return 0;
        }
        return clamped;
    }

    /**
     * 清除护甲等级（连带清掉空 NBT，避免无意义 tag）。
     *
     * @param stack 护甲物品（{@code null}/空 → 忽略）
     */
    public static void clearArmorTier(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        try {
            CompoundTag tag = stack.getTag();
            if (tag == null || !tag.contains(ARMOR_TIER_TAG)) {
                return;
            }
            tag.remove(ARMOR_TIER_TAG);
            if (tag.isEmpty()) {
                stack.setTag(null);
            }
        } catch (RuntimeException ignored) {
            // 忽略：清理失败不影响结算
        }
    }

    /**
     * 等级夹取：{@code <1 → 1}，{@code >MAX_LEVEL → MAX_LEVEL}。
     *
     * @param tier 原始等级
     * @return 合法等级 {@code 1..}{@link ArmorTier#MAX_LEVEL}
     */
    public static int clampTier(int tier) {
        return Math.max(1, Math.min(ArmorTier.MAX_LEVEL, tier));
    }
}
