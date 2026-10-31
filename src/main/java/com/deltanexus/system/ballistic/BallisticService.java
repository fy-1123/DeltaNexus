package com.deltanexus.system.ballistic;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingHurtEvent;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 弹甲叠乘服务（0.6.0Beta 模块六 §7.1，W12 精简版）。
 *
 * <p>W12 之前这里叠乘两个系数：旧 {@code ammo_tiers.json}/{@code armor_tiers.json}/
 * {@code rules.json} 的穿透矩阵 + 命中部位系数。旧弹药/护甲分级子系统删除后：</p>
 * <ul>
 *   <li>子弹等级与等级倍率矩阵由 W11 {@code bullets.json}（{@code system/bullet/BulletMath}）
 *       在枪械链路里结算，本类<b>不再</b>参与，避免同一系数被算两遍；</li>
 *   <li>护甲等级只看护甲物品自有 NBT {@value BallisticArmorNbt#ARMOR_TIER_TAG}
 *       （{@link BallisticArmorNbt}），不再按物品 id/标签映射；</li>
 *   <li>本类只负责<b>命中部位系数</b>：{@code headshot_multiplier}/{@code limb_multiplier}
 *       （来自 {@code bullets.json}，兜底 1.5/0.75）× 该护甲等级的部位系数（默认 1.0）。</li>
 * </ul>
 *
 * <p>最终：{@code amount = amount × bodyPartMultiplier}，系数恒 {@code >= 0}，
 * 不产生治疗/负伤害。全静态无状态，可在任意服务端线程调用。</p>
 *
 * <p>分部：{@link #apply(LivingHurtEvent)} 计算并返回最终伤害（不改事件，便于测试）；
 * {@link #onLivingHurt(LivingHurtEvent)} 调 {@link #apply} 后写回 {@code event.setAmount}。</p>
 */
public final class BallisticService {

    /** 命中部位。 */
    public enum HitPart {
        /** 头部。 */
        HEAD,
        /** 躯干。 */
        BODY,
        /** 四肢。 */
        LIMB
    }

    /** 命中判定：躯干以上的高度比例（含），按实体包围盒高度归一。 */
    private static final double HEAD_RATIO = 0.8D;

    /** 命中判定：躯干以下的高度比例（含）。 */
    private static final double LIMB_RATIO = 0.4D;

    /** 倍率上限：防止异常配置放大到不可控。 */
    private static final double MAX_MULTIPLIER = 100.0D;

    private BallisticService() {
    }

    // ------------------------------------------------------------------
    // 护甲等级（NBT 唯一来源）
    // ------------------------------------------------------------------

    /**
     * 护甲分级：只读护甲物品自己的 {@value BallisticArmorNbt#ARMOR_TIER_TAG}。
     *
     * <p>未写 NBT 时返回 0（无分级）。护甲等级与子弹等级<b>互不推断</b>。</p>
     *
     * @param stack 护甲物品（{@code null}/空 → 0）
     * @return 护甲分级，恒 {@code >= 0}
     */
    public static int armorLevel(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        return Math.max(0, BallisticArmorNbt.armorTier(stack));
    }

    /**
     * 受害者的护甲分级：遍历四件护甲，取 NBT 等级的最大值（护甲越硬分级越高）。
     *
     * @param victim 受害者（{@code null} → 0）
     * @return 护甲分级，恒 {@code >= 0}
     */
    public static int armorLevel(LivingEntity victim) {
        if (victim == null) {
            return 0;
        }
        int result = 0;
        for (ItemStack piece : victim.getArmorSlots()) {
            if (piece == null || piece.isEmpty()) {
                continue;
            }
            result = Math.max(result, BallisticArmorNbt.armorTier(piece));
        }
        return Math.max(0, result);
    }

    /**
     * 护甲物品的分级定义：NBT 等级 → 合成一个部位系数全为 1.0 的分级定义。
     *
     * <p>旧 {@code armor_tiers.json} 的物品/标签映射已删除，因此未写 NBT 时返回空。</p>
     *
     * @param stack 护甲物品（{@code null}/空 → 空）
     * @return 命中的分级定义
     */
    public static Optional<ArmorTier> armorTierOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Optional.empty();
        }
        return armorTierByLevel(BallisticArmorNbt.armorTier(stack));
    }

    /**
     * 按等级合成护甲分级定义（W12：不再查配置）。
     *
     * @param level 护甲等级（{@code <= 0} → 空）
     * @return 该等级的分级定义
     */
    public static Optional<ArmorTier> armorTierByLevel(int level) {
        int safeLevel = ArmorTier.clampLevel(level);
        if (safeLevel <= 0) {
            return Optional.empty();
        }
        return Optional.of(new ArmorTier("armor_" + safeLevel, safeLevel, List.of(), List.of(),
                ArmorTier.DEFAULT_HEAD_MULTIPLIER,
                ArmorTier.DEFAULT_BODY_MULTIPLIER,
                ArmorTier.DEFAULT_LIMB_MULTIPLIER));
    }

    // ------------------------------------------------------------------
    // 部位与倍率
    // ------------------------------------------------------------------

    /**
     * 命中部位判定：按伤害源位置相对受害者脚底的高度比例。
     *
     * <p>伤害源位置不可用（{@code getSourcePosition()==null}）时按 {@link HitPart#BODY}。
     * 比例阈值：{@code >= 0.8 身高} 头部，{@code <= 0.4 身高} 四肢，其余躯干。</p>
     *
     * @param victim 受害者
     * @param source 伤害源
     * @return 命中部位，永不 {@code null}
     */
    public static HitPart hitPart(LivingEntity victim, DamageSource source) {
        if (victim == null || source == null) {
            return HitPart.BODY;
        }
        Vec3 position;
        try {
            position = source.getSourcePosition();
        } catch (RuntimeException e) {
            return HitPart.BODY;
        }
        if (position == null) {
            return HitPart.BODY;
        }
        double height = Math.max(0.1D, victim.getBbHeight());
        double relative = (position.y - victim.getY()) / height;
        if (relative >= HEAD_RATIO) {
            return HitPart.HEAD;
        }
        if (relative <= LIMB_RATIO) {
            return HitPart.LIMB;
        }
        return HitPart.BODY;
    }

    /**
     * 命中部位倍率：{@code bullets.json} 的基础系数 × 受害者护甲等级的部位系数。
     *
     * <p>基础系数：头部 {@link BallisticConfig#headshotMultiplier()}、
     * 四肢 {@link BallisticConfig#limbMultiplier()}、躯干 1.0。
     * 护甲系数默认 1.0（{@link ArmorTier#DEFAULT_HEAD_MULTIPLIER} 等）。</p>
     *
     * @param victim 受害者（{@code null} 时只取基础系数）
     * @param part   命中部位（{@code null} 按躯干）
     * @return 倍率，恒 {@code >= 0}
     */
    public static double bodyPartMultiplier(LivingEntity victim, HitPart part) {
        BallisticConfig config = BallisticConfig.get();
        HitPart actual = part == null ? HitPart.BODY : part;
        double base;
        switch (actual) {
            case HEAD:
                base = config.headshotMultiplier();
                break;
            case LIMB:
                base = config.limbMultiplier();
                break;
            default:
                base = 1.0D;
                break;
        }
        double armorFactor = 1.0D;
        if (victim != null) {
            Optional<ArmorTier> tier = armorTierOf(armorPiece(victim));
            if (tier.isPresent()) {
                ArmorTier armorTier = tier.get();
                switch (actual) {
                    case HEAD:
                        armorFactor = armorTier.headMultiplier();
                        break;
                    case LIMB:
                        armorFactor = armorTier.limbMultiplier();
                        break;
                    default:
                        armorFactor = armorTier.bodyMultiplier();
                        break;
                }
            }
        }
        return sanitize(base * armorFactor);
    }

    /**
     * 便捷重载：按伤害源判定部位后取部位倍率。
     *
     * @param victim 受害者
     * @param source 伤害源（{@code null} 按躯干）
     * @return 倍率，恒 {@code >= 0}
     */
    public static double bodyPartMultiplier(LivingEntity victim, DamageSource source) {
        return bodyPartMultiplier(victim, hitPart(victim, source));
    }

    // ------------------------------------------------------------------
    // 叠乘
    // ------------------------------------------------------------------

    /**
     * 计算最终弹甲叠乘倍率（不含原版伤害）。
     *
     * <p>W12 起不再乘穿透矩阵（矩阵归 W11 {@code BulletMath}），
     * 因此这里只剩受害者护甲等级带来的躯干系数（默认 1.0）。</p>
     *
     * @param attacker 攻击者（忽略，保留参数以便调用方兼容）
     * @param victim   受害者（可为 {@code null}）
     * @param weapon   武器（忽略）
     * @param ammo     弹药（忽略）
     * @return 倍率，恒 {@code >= 0}
     */
    public static double resolveMultiplier(LivingEntity attacker, LivingEntity victim,
                                           ItemStack weapon, ItemStack ammo) {
        double armorBodyFactor = 1.0D;
        Optional<ArmorTier> armorTier = armorTierOf(armorPiece(victim));
        if (armorTier.isPresent()) {
            armorBodyFactor = armorTier.get().bodyMultiplier();
        }
        return sanitize(armorBodyFactor);
    }

    /**
     * 计算事件伤害的最终值（<b>不修改事件</b>，供测试与调试）。
     *
     * <p>{@code final = event.getAmount() × bodyPartMultiplier}。</p>
     *
     * @param event 受伤事件（{@code null} 返回 0）
     * @return 最终伤害，恒 {@code >= 0}
     */
    public static double apply(LivingHurtEvent event) {
        if (event == null) {
            return 0.0D;
        }
        float amount = event.getAmount();
        if (amount <= 0.0F) {
            return 0.0D;
        }
        LivingEntity victim = event.getEntity();
        DamageSource source = event.getSource();
        double part = bodyPartMultiplier(victim, hitPart(victim, source));
        return sanitize((double) amount * part);
    }

    /**
     * Forge 事件入口：计算叠乘并把结果写回事件（供 Lead 在事件总线接线）。
     *
     * <p>内部吞掉一切异常并 warn —— 伤害链路上绝不允许因配置问题中断原版结算。</p>
     *
     * @param event 受伤事件（{@code null} 直接返回）
     */
    public static void onLivingHurt(LivingHurtEvent event) {
        if (event == null) {
            return;
        }
        // 世界规则：本维度关闭弹甲系统时完全保持原版伤害
        if (event.getEntity() == null
                || !com.deltanexus.system.match.worldrule.WorldRuleService.enabled(event.getEntity().level(),
                        com.deltanexus.system.match.worldrule.WorldFeature.BALLISTIC)) {
            return;
        }
        try {
            float amount = event.getAmount();
            if (amount <= 0.0F) {
                return;
            }
            double result = apply(event);
            if (result <= 0.0D) {
                return;
            }
            event.setAmount((float) Math.min(Float.MAX_VALUE, result));
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 弹甲叠乘结算失败，保持原版伤害：{}", e.toString());
        }
    }

    /**
     * 统一的倍率格式化：保留两位小数，供指令/调试输出。
     *
     * @param multiplier 倍率
     * @return 形如 {@code 0.64} 的文本
     */
    public static String format(double multiplier) {
        double value = sanitize(multiplier);
        return String.format(Locale.ROOT, "%.2f", value);
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private static ItemStack armorPiece(LivingEntity victim) {
        if (victim == null) {
            return ItemStack.EMPTY;
        }
        try {
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.CHEST, EquipmentSlot.HEAD,
                    EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                ItemStack stack = victim.getItemBySlot(slot);
                if (stack != null && !stack.isEmpty()) {
                    return stack;
                }
            }
        } catch (RuntimeException ignored) {
            // 忽略：按无护甲处理
        }
        return ItemStack.EMPTY;
    }

    private static double sanitize(double value) {
        if (Double.isNaN(value) || value < 0.0D) {
            return 0.0D;
        }
        return Math.min(MAX_MULTIPLIER, value);
    }
}
