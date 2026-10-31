package com.deltanexus.system.compat.tacz;

import com.deltanexus.system.ballistic.BallisticService;
import com.deltanexus.system.bullet.AmmoPlan;
import com.deltanexus.system.bullet.BulletAmmoNbt;
import com.deltanexus.system.bullet.BulletConfig;
import com.deltanexus.system.bullet.BulletTier;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ReloadState;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAmmoBox;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.nbt.GunItemDataAccessor;
import com.tacz.guns.resource.index.CommonAmmoIndex;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * TACZ 物品栏/弹药桥接（W7 模块二、四）。
 *
 * <p>把 TACZ 的 {@link IGun}/{@link IAmmo}/{@link IAmmoBox} 世界翻译成本模组的纯逻辑类型
 * （{@link AmmoPlan.AmmoSlot}、逐发等级），并为事件处理器提供背包交换、换弹结束写入
 * {@code dn.MagLevels} 等底层操作。</p>
 *
 * <p><b>只有在 TACZ 已加载时才会被类加载</b>（入口 {@code TaczRuntime.register()}）。</p>
 */
public final class TaczBridge {

    private TaczBridge() {
    }

    // ------------------------------------------------------------------
    // 基础判定
    // ------------------------------------------------------------------

    /** @return 该物品堆是 TACZ 枪械时返回其 {@link IGun}，否则 {@code null}。 */
    @Nullable
    public static IGun gunOrNull(@Nullable ItemStack stack) {
        return IGun.getIGunOrNull(stack);
    }

    /** @return 是否为 TACZ 弹药。 */
    public static boolean isAmmo(@Nullable ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof IAmmo;
    }

    /** @return 是否为 TACZ 弹药盒。 */
    public static boolean isAmmoBox(@Nullable ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof IAmmoBox;
    }

    /** @return 枪械的弹种 ID（未识别 → {@code null}）。 */
    @Nullable
    public static ResourceLocation ammoIdOf(ItemStack gun) {
        IGun iGun = gunOrNull(gun);
        if (iGun == null) {
            return null;
        }
        Optional<CommonGunIndex> index = TimelessAPI.getCommonGunIndex(iGun.getGunId(gun));
        return index.map(commonGunIndex -> commonGunIndex.getGunData().getAmmoId()).orElse(null);
    }

    /** @return 该弹药堆是否可装入这把枪。 */
    public static boolean isAmmoOfGun(ItemStack gun, ItemStack ammo) {
        return isAmmo(ammo) && ((IAmmo) ammo.getItem()).isAmmoOfGun(gun, ammo);
    }

    // ------------------------------------------------------------------
    // 等级
    // ------------------------------------------------------------------

    /**
     * 弹药堆的「弹种 id」（W13 #7 子弹身份 = 弹种 × 等级 的弹种维度）。
     *
     * <p><b>为什么不能直接用物品 id</b>：TACZ 的所有弹药共用一个物品 {@code tacz:ammo}，
     * 真正区分弹种的是 TACZ 的 AmmoId（如 {@code tacz:308}，存在物品 NBT/接口里）。
     * 因此这里优先取 {@link IAmmo#getAmmoId}/{@link IAmmoBox#getAmmoId}，
     * 取不到（非 TACZ 物品）才回退到物品注册名。弹药物品自身显式写下的
     * {@code dn.BulletAmmo} 由 {@link BulletAmmoNbt#ammoId} 在更外层优先处理。</p>
     *
     * @param stack 弹药/弹药盒物品（可为 {@code null}）
     * @return 规范化的弹种 id（小写）；无法识别 → 物品注册名或 {@code ""}
     */
    public static String ammoTypeId(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        try {
            if (isAmmo(stack)) {
                ResourceLocation ammoId = ((IAmmo) stack.getItem()).getAmmoId(stack);
                if (ammoId != null) {
                    return ammoId.toString().toLowerCase(java.util.Locale.ROOT);
                }
            } else if (isAmmoBox(stack)) {
                ResourceLocation ammoId = ((IAmmoBox) stack.getItem()).getAmmoId(stack);
                if (ammoId != null) {
                    return ammoId.toString().toLowerCase(java.util.Locale.ROOT);
                }
            }
        } catch (RuntimeException ignored) {
            // 接口异常：回退物品 id
        }
        return itemId(stack).toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * 弹药堆作为「子弹身份」使用的弹种 id：显式 NBT {@code dn.BulletAmmo} 优先，
     * 否则取 TACZ AmmoId / 物品 id（W13 #7）。
     *
     * @param stack 弹药/弹药盒物品（可为 {@code null}）
     * @return 规范化弹种 id；无法识别 → {@code ""}
     */
    public static String tierAmmoId(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        if (BulletAmmoNbt.hasExplicitAmmoId(stack)) {
            String explicit = BulletAmmoNbt.ammoId(stack);
            if (!explicit.isEmpty()) {
                return explicit;
            }
        }
        return ammoTypeId(stack);
    }

    /**
     * 解析一个弹药堆的等级：优先读显式 NBT（{@code dn.BulletTier}），
     * 否则按 {@code bullets.json} 的 items/tags 映射，再不行回退配置默认等级。
     *
     * <p>W13 #7：先按「真实弹种 id」（TACZ AmmoId，如 {@code tacz:308}）查 tier 映射，
     * 没有再回退物品 id（如 {@code tacz:ammo}）。这样管理员既能按真实弹种分别配数值，
     * 旧配置（items 里写 {@code tacz:ammo}）也继续生效。</p>
     *
     * @param stack 弹药堆（可为 {@code null}）
     * @return 等级（≥1）
     */
    public static int tierOf(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return BulletConfig.get().defaultLevel();
        }
        if (BulletAmmoNbt.hasExplicitAmmoLevel(stack)) {
            return BulletTier.clampLevel(BulletAmmoNbt.ammoLevel(stack));
        }
        String ammoTypeId = ammoTypeId(stack);
        Set<String> tags = tagsOf(stack);
        BulletConfig config = BulletConfig.get();
        if (!ammoTypeId.isEmpty() && !config.tiersFor(ammoTypeId).isEmpty()) {
            return config.defaultLevelOf(ammoTypeId, tags);
        }
        return config.defaultLevelOf(itemId(stack), tags);
    }

    /** @return 物品注册名（如 {@code tacz:ammo}）；未注册 → {@code ""}。 */
    public static String itemId(ItemStack stack) {
        try {
            ResourceLocation id = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem());
            return id == null ? "" : id.toString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** @return 物品所属标签（形如 {@code tacz:ammo}，不带 {@code #}）。 */
    public static Set<String> tagsOf(ItemStack stack) {
        Set<String> tags = new LinkedHashSet<>();
        try {
            stack.getTags().forEach(tag -> tags.add(tag.location().toString()));
        } catch (RuntimeException ignored) {
            // 标签不可用时按空集合处理
        }
        return tags;
    }

    /**
     * 弹药盒内弹药的等级：弹药盒整盒同等级（读弹药盒自身的 {@code dn.BulletTier}）。
     *
     * @param ammoBox 弹药盒堆
     * @return 等级（≥1）
     */
    public static int ammoBoxTier(ItemStack ammoBox) {
        return tierOf(ammoBox);
    }

    // ------------------------------------------------------------------
    // 枪械状态
    // ------------------------------------------------------------------

    /** @return 当前弹匣内发数（背包直读枪械返回 0）。 */
    public static int currentAmmoCount(ItemStack gun) {
        IGun iGun = gunOrNull(gun);
        return iGun == null ? 0 : Math.max(0, iGun.getCurrentAmmoCount(gun));
    }

    /**
     * 直接设置弹匣内发数（W7 背包拖拽单发装填用）。
     *
     * @param gun   枪械
     * @param count 目标发数（负数按 0 处理）
     */
    public static void setCurrentAmmoCount(ItemStack gun, int count) {
        IGun iGun = gunOrNull(gun);
        if (iGun != null) {
            iGun.setCurrentAmmoCount(gun, Math.max(0, count));
        }
    }

    /** @return 是否为 TACZ 枪械物品。 */
    public static boolean isGun(@Nullable ItemStack stack) {
        return gunOrNull(stack) != null;
    }

    /** @return 枪膛内是否有一发（背包直读枪械视为 false）。 */
    public static boolean hasBulletInBarrel(ItemStack gun) {
        IGun iGun = gunOrNull(gun);
        return iGun != null && iGun.hasBulletInBarrel(gun);
    }

    /** @return 是否「背包直读弹药」枪械（不做弹匣/换弹，射击直接扣背包）。 */
    public static boolean useInventoryAmmo(ItemStack gun) {
        IGun iGun = gunOrNull(gun);
        return iGun != null && iGun.useInventoryAmmo(gun);
    }

    /** @return 弹匣容量（含配件扩容；未识别 → 0）。 */
    public static int magazineCapacity(ItemStack gun) {
        IGun iGun = gunOrNull(gun);
        if (iGun == null) {
            return 0;
        }
        try {
            Optional<CommonGunIndex> index = TimelessAPI.getCommonGunIndex(iGun.getGunId(gun));
            if (index.isEmpty()) {
                return 0;
            }
            GunData data = index.get().getGunData();
            return Math.max(0, com.tacz.guns.util.AttachmentDataUtils.getAmmoCountWithAttachment(gun, data));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** @return 本次换弹还需要装填的发数。 */
    public static int neededAmmo(ItemStack gun) {
        int capacity = magazineCapacity(gun);
        if (capacity <= 0) {
            return 0;
        }
        int needed = capacity - currentAmmoCount(gun);
        if (hasBulletInBarrel(gun)) {
            needed -= 1;
        }
        return Math.max(0, needed);
    }

    /** @return 玩家服务端权威换弹状态类型（未在换弹 → {@code NOT_RELOADING}）。 */
    public static ReloadState.StateType reloadStateType(ServerPlayer player) {
        try {
            return IGunOperator.fromLivingEntity(player).getSynReloadState().getStateType();
        } catch (RuntimeException e) {
            return ReloadState.StateType.NOT_RELOADING;
        }
    }

    // ------------------------------------------------------------------
    // 物品栏快照与交换
    // ------------------------------------------------------------------

    /** @return 玩家的物品栏 capability（不可用 → {@code null}）。 */
    @Nullable
    public static IItemHandler handlerOf(ServerPlayer player) {
        return player.getCapability(ForgeCapabilities.ITEM_HANDLER, null).orElse(null);
    }

    /**
     * 按 TACZ 的消耗顺序（槽位 0..N）快照与这把枪兼容的弹药堆。
     *
     * @param player 玩家
     * @param gun    枪械
     * @return 弹药槽位列表（可能为空，永不为 {@code null}）
     */
    public static List<AmmoPlan.AmmoSlot> ammoSlots(ServerPlayer player, ItemStack gun) {
        IItemHandler handler = handlerOf(player);
        if (handler == null || gunOrNull(gun) == null) {
            return List.of();
        }
        List<AmmoPlan.AmmoSlot> slots = new ArrayList<>();
        int size = handler.getSlots();
        for (int i = 0; i < size; i++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (stack.isEmpty()) {
                continue;
            }
            if (isAmmoOfGun(gun, stack)) {
                slots.add(new AmmoPlan.AmmoSlot(i, stack.getCount(), tierOf(stack), ammoTypeId(stack), false));
            } else if (isAmmoBox(stack) && ((IAmmoBox) stack.getItem()).isAmmoBoxOfGun(gun, stack)) {
                IAmmoBox box = (IAmmoBox) stack.getItem();
                int count = Math.max(0, box.getAmmoCount(stack));
                if (count > 0) {
                    slots.add(new AmmoPlan.AmmoSlot(i, count, ammoBoxTier(stack), ammoTypeId(stack), true));
                }
            }
        }
        return slots;
    }

    /**
     * 交换物品栏两格的整堆物品（用 capability 操作，避免与 {@code Inventory} 索引不一致）。
     *
     * @param player 玩家
     * @param a      槽位 A
     * @param b      槽位 B
     * @return 是否成功交换
     */
    public static boolean swapStacks(ServerPlayer player, int a, int b) {
        if (a == b) {
            return true;
        }
        IItemHandler handler = handlerOf(player);
        if (handler == null || a < 0 || b < 0 || a >= handler.getSlots() || b >= handler.getSlots()) {
            return false;
        }
        try {
            ItemStack first = handler.getStackInSlot(a);
            ItemStack second = handler.getStackInSlot(b);
            if (first.isEmpty() && second.isEmpty()) {
                return true;
            }
            ItemStack extractedFirst = handler.extractItem(a, first.getCount(), false);
            ItemStack extractedSecond = handler.extractItem(b, second.getCount(), false);
            if (!extractedFirst.isEmpty()) {
                ItemStack remainder = handler.insertItem(b, extractedFirst, false);
                if (!remainder.isEmpty()) {
                    player.getInventory().placeItemBackInInventory(remainder);
                }
            }
            if (!extractedSecond.isEmpty()) {
                ItemStack remainder = handler.insertItem(a, extractedSecond, false);
                if (!remainder.isEmpty()) {
                    player.getInventory().placeItemBackInInventory(remainder);
                }
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * 按选中等级重排物品栏（把该等级的弹药堆换到前面，使 TACZ 优先消耗）。
     *
     * @param player        玩家
     * @param selectedLevel 选中等级（{@code <= 0} 不重排）
     * @return 实际执行的交换数
     */
    public static int reorderForSelection(ServerPlayer player, ItemStack gun, int selectedLevel) {
        return reorderForSelection(player, gun, null, selectedLevel);
    }

    /**
     * 按选中的「弹种 × 等级」重排物品栏（W13 #7）。
     *
     * <p>弹种非空时只把该弹种堆换到前面（同等级不同弹种不再混为一谈）；
     * 弹种为空时退回旧的「按等级重排」语义。</p>
     *
     * @param player        玩家
     * @param gun           枪械
     * @param selectedAmmoId 选中弹种 id（null/空 → 按等级）
     * @param selectedLevel 选中等级（{@code <= 0} 且无弹种 → 不重排）
     * @return 实际执行的交换数
     */
    public static int reorderForSelection(ServerPlayer player, ItemStack gun, @Nullable String selectedAmmoId,
                                          int selectedLevel) {
        List<AmmoPlan.AmmoSlot> slots = ammoSlots(player, gun);
        int applied = 0;
        for (AmmoPlan.Swap swap : AmmoPlan.swapsForSelection(slots, selectedAmmoId, selectedLevel)) {
            if (swapStacks(player, swap.from(), swap.to())) {
                applied++;
            }
        }
        return applied;
    }

    // ------------------------------------------------------------------
    // 换弹结束：逐发等级写回
    // ------------------------------------------------------------------

    /**
     * 换弹结束时把推演出的逐发等级写入枪械 NBT（{@code dn.MagLevels}，按发射顺序：膛内弹在前）。
     *
     * @param gun           枪械
     * @param plan          换弹开始时推演的计划（可为 {@code null}）
     * @param wasTactical   是否为战术换弹（保留原膛内弹）
     * @param previousLevels 换弹前的等级列表（战术换弹时取膛内弹等级）
     */
    public static void applyReloadResult(ItemStack gun, @Nullable AmmoPlan.Plan plan, boolean wasTactical,
                                         List<Integer> previousLevels) {
        applyReloadResult(gun, plan, wasTactical, previousLevels, List.of());
    }

    /**
     * 换弹结束时把推演出的逐发等级 + 弹种写入枪械 NBT（W13 #7）。
     *
     * <p>等级写 {@code dn.MagLevels}，弹种写并行的 {@code dn.MagAmmo}；两者同序——
     * 膛内弹在前，其余按装填顺序。弹种缺失（旧存档/未推演）时写空串，结算按等级回落。</p>
     *
     * @param gun             枪械
     * @param plan            换弹开始时推演的计划（可为 {@code null}）
     * @param wasTactical     是否为战术换弹（保留原膛内弹）
     * @param previousLevels  换弹前的等级列表（战术换弹时取膛内弹等级）
     * @param previousAmmoIds 换弹前的弹种列表（与 {@code previousLevels} 并行；战术换弹取膛内弹弹种）
     */
    public static void applyReloadResult(ItemStack gun, @Nullable AmmoPlan.Plan plan, boolean wasTactical,
                                         List<Integer> previousLevels, List<String> previousAmmoIds) {
        if (gunOrNull(gun) == null) {
            return;
        }
        int defaultLevel = BulletConfig.get().defaultLevel();
        boolean barrel = hasBulletInBarrel(gun);
        int ammoCount = currentAmmoCount(gun);
        int total = ammoCount + (barrel ? 1 : 0);
        List<Integer> levels = new ArrayList<>(Math.max(0, total));
        List<String> ammoIds = new ArrayList<>(Math.max(0, total));

        List<Integer> consumed = plan == null ? List.of() : plan.levels();
        if (barrel) {
            if (wasTactical) {
                int chamber = previousLevels == null || previousLevels.isEmpty()
                        ? defaultLevel
                        : BulletTier.clampLevel(previousLevels.get(0));
                levels.add(chamber);
                ammoIds.add(previousAmmoIds == null || previousAmmoIds.isEmpty()
                        ? "" : previousAmmoIds.get(0));
            } else {
                levels.add(consumed.isEmpty() ? defaultLevel : consumed.get(0));
                ammoIds.add(plan == null ? "" : plan.ammoIdAt(0));
            }
        }
        int start = (barrel && !wasTactical) ? 1 : 0;
        for (int i = start; i < consumed.size(); i++) {
            levels.add(consumed.get(i));
            ammoIds.add(plan == null ? "" : plan.ammoIdAt(i));
        }
        // 与真实发数对齐：多出的截断、不足的用默认等级补齐
        while (levels.size() > total) {
            levels.remove(levels.size() - 1);
        }
        while (levels.size() < total) {
            levels.add(defaultLevel);
        }
        while (ammoIds.size() > total) {
            ammoIds.remove(ammoIds.size() - 1);
        }
        while (ammoIds.size() < total) {
            ammoIds.add("");
        }
        BulletAmmoNbt.setMagazineLevels(gun, levels);
        BulletAmmoNbt.setMagazineAmmoIds(gun, ammoIds);
    }

    /** @return 这把枪当前发射顺序的等级列表（无记录 → 空列表）。 */
    public static List<Integer> magazineLevels(ItemStack gun) {
        return BulletAmmoNbt.magazineLevels(gun);
    }

    /** @return 这把枪当前发射顺序的弹种列表（与 {@link #magazineLevels} 并行；无记录 → 空串补齐）。 */
    public static List<String> magazineAmmoIds(ItemStack gun) {
        return BulletAmmoNbt.alignedMagazineAmmoIds(gun);
    }

    /** @return 与这把枪兼容的弹药在背包中第一堆的等级（找不到 → 配置默认等级）。 */
    public static int firstInventoryAmmoLevel(ServerPlayer player, ItemStack gun) {
        IItemHandler handler = handlerOf(player);
        if (handler == null) {
            return BulletConfig.get().defaultLevel();
        }
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (isAmmoOfGun(gun, stack)) {
                return tierOf(stack);
            }
            if (isAmmoBox(stack) && ((IAmmoBox) stack.getItem()).isAmmoBoxOfGun(gun, stack)
                    && ((IAmmoBox) stack.getItem()).getAmmoCount(stack) > 0) {
                return ammoBoxTier(stack);
            }
        }
        return BulletConfig.get().defaultLevel();
    }

    /**
     * 与这把枪兼容的弹药在背包中第一堆的弹种 id（W13 #7；开火预判弹道用）。
     *
     * @param player 玩家
     * @param gun    枪械
     * @return 弹种 id；找不到 → {@code ""}
     */
    public static String firstInventoryAmmoId(ServerPlayer player, ItemStack gun) {
        IItemHandler handler = handlerOf(player);
        if (handler == null) {
            return "";
        }
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (isAmmoOfGun(gun, stack)) {
                return ammoTypeId(stack);
            }
            if (isAmmoBox(stack) && ((IAmmoBox) stack.getItem()).isAmmoBoxOfGun(gun, stack)
                    && ((IAmmoBox) stack.getItem()).getAmmoCount(stack) > 0) {
                return ammoTypeId(stack);
            }
        }
        return "";
    }

    /** @return 该弹种在 TACZ 的堆叠上限（用于弹药盒拆分/显示；未识别 → 64）。 */
    public static int ammoStackSize(@Nullable ResourceLocation ammoId) {
        if (ammoId == null) {
            return 64;
        }
        try {
            Optional<CommonAmmoIndex> index = TimelessAPI.getCommonAmmoIndex(ammoId);
            return index.map(CommonAmmoIndex::getStackSize).orElse(64);
        } catch (RuntimeException e) {
            return 64;
        }
    }

    /** @return 目标当前护甲等级（复用 W6-A；异常 → 0）。 */
    public static int armorLevelOf(net.minecraft.world.entity.LivingEntity entity) {
        try {
            return Math.max(0, BallisticService.armorLevel(entity));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** @return 枪械物品的 {@link GunItemDataAccessor}（非枪 → {@code null}）。 */
    @Nullable
    public static GunItemDataAccessor dataAccessorOrNull(@Nullable ItemStack gun) {
        if (gun != null && gun.getItem() instanceof GunItemDataAccessor accessor) {
            return accessor;
        }
        return null;
    }
}
