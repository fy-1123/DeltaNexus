package com.deltanexus.system.bullet;

import com.deltanexus.system.ballistic.BallisticService;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/**
 * 子弹分级服务端入口（W7 模块四）。
 *
 * <p>职责：把「逐发等级 → 命中结算」接到 Minecraft 实体上，但<b>不包含任何 TACZ 类型</b>，
 * 因此未安装 TACZ 时本类也能安全加载（TACZ 专属的事件接线在
 * {@code com.deltanexus.system.compat.tacz} 包，由运行期检测决定是否注册）。</p>
 *
 * <p>结算口径（与 {@link BulletMath} 一致）：</p>
 * <ol>
 *   <li>目标护甲等级复用 W6-A 的 {@link BallisticService#armorLevel(LivingEntity)}（
 *       由 {@code config/deltanexus/ballistic/armor_tiers.json} 的 items/tags 映射）；</li>
 *   <li>肉伤倍率 = {@link BulletConfig#fleshMultiplier(int, int)}（等级差矩阵，支持稀疏覆盖）；</li>
 *   <li>护甲伤害 = {@code round(基础伤害 × }{@link BulletTier#armorDamageMultiplier()}{@code  ×
 *       }{@link BulletConfig#armorDamageMultiplier(int, int)}{@code )}，按命中部位打到对应的护甲件上；</li>
 *   <li>肉伤 = {@code 基础伤害 × }{@link BulletTier#fleshDamageMultiplier()}{@code  ×
 *       }{@link BulletConfig#fleshMultiplier(int, int)}。</li>
 * </ol>
 *
 * <p>W11（用户反馈）：分级数值一律是「当前枪械伤害的倍率」，因此结算必须带上本次命中的
 * {@code baseAmount}（TACZ {@code EntityHurtByGunEvent#getBaseAmount()}），见
 * {@link #applyHit(LivingEntity, int, float)}。</p>
 *
 * <p>玩家当前选择的弹药等级（切换子弹用）保存在服务端内存（{@link #selectedLevel(UUID)}），
 * 由子弹切换包写入、HUD 读取；不持久化（重进默认取背包里最低等级或 1 级）。</p>
 */
public final class BulletService {

    /** 玩家选择的「装填弹种 × 等级」（UUID → 选择）；仅服务端内存，重登后回退默认。 */
    private static final java.util.Map<UUID, Selection> SELECTED = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 玩家当前选择：弹种（弹药物品 id）+ 等级（W13 #7：同等级不同弹种可分别选择）。
     *
     * @param ammoId 弹种 id（小写；空串 = 未指定，按等级旧语义）
     * @param level  等级（≥1）
     */
    public record Selection(String ammoId, int level) {

        public Selection {
            ammoId = ammoId == null ? "" : ammoId.trim().toLowerCase(java.util.Locale.ROOT);
            level = BulletTier.clampLevel(level);
        }
    }

    private BulletService() {
    }

    // ------------------------------------------------------------------
    // 命中结算
    // ------------------------------------------------------------------

    /**
     * 解析一次枪械命中的肉伤倍率与护甲耐久伤害（旧签名：{@code baseAmount = 1}）。
     *
     * @param victim     受害者（{@code null} → 视为无甲肉体，倍率 1.0、无护甲伤害）
     * @param ammoLevel  这一发的弹药等级（逐发 NBT 解析结果）
     * @return 结算结果，永不为 {@code null}
     */
    public static BulletMath.Result resolveHit(LivingEntity victim, int ammoLevel) {
        return resolveHit(victim, ammoLevel, 1.0F);
    }

    /**
     * 解析一次枪械命中的肉伤倍率与护甲耐久伤害。
     *
     * @param victim     受害者（{@code null} → 视为无甲肉体，倍率 1.0、无护甲伤害）
     * @param ammoLevel  这一发的弹药等级（逐发 NBT 解析结果）
     * @param baseAmount 本次命中的基础伤害（TACZ 事件值；分级倍率乘在它上面）
     * @return 结算结果，永不为 {@code null}
     */
    public static BulletMath.Result resolveHit(LivingEntity victim, int ammoLevel, float baseAmount) {
        return resolveHit(victim, null, ammoLevel, baseAmount);
    }

    /**
     * 解析一次枪械命中的肉伤倍率与护甲耐久伤害（W13 #7：按「弹种 × 等级」取独立倍率）。
     *
     * @param victim     受害者（{@code null} → 视为无甲肉体，倍率 1.0、无护甲伤害）
     * @param ammoId     这一发的弹种（弹药物品 id；{@code null}/空 → 按等级旧语义）
     * @param ammoLevel  这一发的弹药等级（逐发 NBT 解析结果）
     * @param baseAmount 本次命中的基础伤害（TACZ 事件值；分级倍率乘在它上面）
     * @return 结算结果，永不为 {@code null}
     */
    public static BulletMath.Result resolveHit(LivingEntity victim, String ammoId, int ammoLevel,
                                               float baseAmount) {
        int armorLevel = victim == null ? 0 : armorLevel(victim);
        return BulletMath.resolve(BulletConfig.get(), ammoId, ammoLevel, armorLevel, baseAmount);
    }

    /**
     * 应用一次命中：计算肉伤倍率、对护甲件扣耐久。
     *
     * @param victim     受害者（{@code null} → 直接返回基础伤害）
     * @param ammoLevel  逐发弹药等级
     * @param baseAmount 基础伤害（TACZ {@code EntityHurtByGunEvent} 的 baseAmount）
     * @return 最终肉伤（≥0）；护甲耐久伤害作为副作用已应用
     */
    public static float applyHit(LivingEntity victim, int ammoLevel, float baseAmount) {
        return applyHit(victim, null, ammoLevel, baseAmount);
    }

    /**
     * 应用一次命中（W13 #7：弹种 × 等级独立倍率）。
     *
     * @param victim     受害者（{@code null} → 直接返回基础伤害）
     * @param ammoId     这一发的弹种（{@code null}/空 → 按等级旧语义）
     * @param ammoLevel  逐发弹药等级
     * @param baseAmount 基础伤害（TACZ {@code EntityHurtByGunEvent} 的 baseAmount）
     * @return 最终肉伤（≥0）；护甲耐久伤害作为副作用已应用
     */
    public static float applyHit(LivingEntity victim, String ammoId, int ammoLevel, float baseAmount) {
        if (victim == null) {
            return BulletMath.fleshDamage(baseAmount, 1.0D);
        }
        BulletMath.Result result = resolveHit(victim, ammoId, ammoLevel, baseAmount);
        if (result.armorDurability() > 0) {
            damageArmor(victim, result.armorDurability());
        }
        return BulletMath.fleshDamage(baseAmount, result.fleshMultiplier());
    }

    /**
     * 目标当前护甲等级（复用 W6-A 弹甲分级配置；0 = 无甲/未识别）。
     *
     * @param victim 受害者（{@code null} → 0）
     * @return 护甲等级，恒 ≥0
     */
    public static int armorLevel(LivingEntity victim) {
        if (victim == null) {
            return 0;
        }
        try {
            int level = BallisticService.armorLevel(victim);
            return Math.max(0, level);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * 对目标身上「配置为护甲分级」的装备扣耐久。
     *
     * <p>优先扣与命中部位对应的装备槽（头→头盔、躯干→胸甲、四肢→护腿/靴子），
     * 该槽没有配置护甲时尝试其余槽位；都没有则不扣。</p>
     *
     * @param victim 受害者（{@code null} 忽略）
     * @param amount 耐久伤害点数（{@code <= 0} 忽略）
     */
    public static void damageArmor(LivingEntity victim, int amount) {
        if (victim == null || amount <= 0) {
            return;
        }
        ItemStack armor = armorPieceFor(victim);
        if (armor == null || armor.isEmpty() || !armor.isDamageableItem()) {
            return;
        }
        try {
            int actual = Math.min(BulletMath.MAX_ARMOR_DURABILITY, amount);
            armor.hurtAndBreak(actual, victim, broken -> {
            });
        } catch (RuntimeException ignored) {
            // 护甲结算失败不影响主伤害
        }
    }

    /** 便于测试/调试：只解析不应用。 */
    public static BulletMath.Result preview(int ammoLevel, int armorLevel) {
        return preview(null, ammoLevel, armorLevel);
    }

    /**
     * 便于测试/调试：只解析不应用（W13 #7：可指定弹种）。
     *
     * @param ammoId     弹种（{@code null}/空 → 按等级旧语义）
     * @param ammoLevel  弹药等级
     * @param armorLevel 目标护甲等级
     * @return 结算结果
     */
    public static BulletMath.Result preview(String ammoId, int ammoLevel, int armorLevel) {
        return BulletMath.resolve(BulletConfig.get(), ammoId, ammoLevel, armorLevel, 1.0F);
    }

    // ------------------------------------------------------------------
    // 玩家选择的等级（切换子弹）
    // ------------------------------------------------------------------

    /**
     * 玩家当前选择的装填等级。
     *
     * @param playerId 玩家 UUID（{@code null} → 配置默认等级）
     * @return 等级（≥1）
     */
    public static int selectedLevel(UUID playerId) {
        Selection selected = playerId == null ? null : SELECTED.get(playerId);
        return selected == null ? BulletConfig.get().defaultLevel() : selected.level();
    }

    /**
     * 玩家当前选择的弹种（W13 #7）。
     *
     * @param playerId 玩家 UUID（{@code null}/未选择 → {@code ""}）
     * @return 弹种 id（小写；空串 = 未指定，按等级旧语义）
     */
    public static String selectedAmmoId(UUID playerId) {
        Selection selected = playerId == null ? null : SELECTED.get(playerId);
        return selected == null ? "" : selected.ammoId();
    }

    /**
     * 写入玩家选择的等级（保留已选弹种；自动夹取）。
     *
     * @param playerId 玩家 UUID（{@code null} 忽略）
     * @param level    等级
     */
    public static void setSelectedLevel(UUID playerId, int level) {
        if (playerId == null) {
            return;
        }
        String ammoId = selectedAmmoId(playerId);
        SELECTED.put(playerId, new Selection(ammoId, level));
    }

    /**
     * 写入玩家选择的「弹种 × 等级」（W13 #7：同等级不同弹种分别选择）。
     *
     * @param playerId 玩家 UUID（{@code null} 忽略）
     * @param ammoId   弹种 id（{@code null}/空白 → 清除弹种，按等级旧语义）
     * @param level    等级
     */
    public static void selectAmmo(UUID playerId, String ammoId, int level) {
        if (playerId == null) {
            return;
        }
        SELECTED.put(playerId, new Selection(ammoId, level));
    }

    /** 清理玩家状态（登出/测试）。 */
    public static void clearPlayer(UUID playerId) {
        if (playerId != null) {
            SELECTED.remove(playerId);
        }
    }

    /** 测试用：清空全部玩家状态。 */
    public static void clearForTests() {
        SELECTED.clear();
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /**
     * 取一件「有护甲分级」的装备用于扣耐久。
     *
     * <p>W10：判定改为 {@link BallisticService#armorTierOf(ItemStack)} —— 护甲物品自己写了
     * {@code dn.ArmorTier} 也算命中，不再只认 {@code armor_tiers.json} 的映射。</p>
     */
    private static ItemStack armorPieceFor(LivingEntity victim) {
        try {
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.CHEST, EquipmentSlot.HEAD,
                    EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                ItemStack stack = victim.getItemBySlot(slot);
                if (stack != null && !stack.isEmpty() && BallisticService.armorTierOf(stack).isPresent()) {
                    return stack;
                }
            }
        } catch (RuntimeException ignored) {
            // 忽略：按无护甲处理
        }
        return ItemStack.EMPTY;
    }
}
