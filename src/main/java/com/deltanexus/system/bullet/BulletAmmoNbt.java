package com.deltanexus.system.bullet;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 逐发子弹等级 / 弹匣等级的 NBT 读写（W7「混合弹夹 + 逐发记录」）。
 *
 * <p>数据布局（全部使用 {@code dn.} 命名空间，避免与 TACZ 自带 NBT 冲突）：</p>
 * <ul>
 *   <li><b>弹药物品</b>：{@code dn.BulletTier}（int）= 这一发/这一堆子弹的等级。
 *       普通 TACZ 弹药没有该标签时按 {@link BulletConfig#defaultLevelOf(String, Set)} 的默认等级处理；</li>
 *   <li><b>弹匣盒</b>（TACZ {@code IAmmoBox}）：{@code dn.BulletTier}（int）= 盒内整盒子弹的等级；</li>
 *   <li><b>枪械</b>：{@code dn.MagLevels}（int 列表，<b>按开火顺序</b>从前往后）= 弹匣内/膛内每一发的等级；
 *       列表长度应等于 TACZ 的「弹匣数 +（膛内有弹 ? 1 : 0）」，写入方在每次换弹完成/开火后负责同步；</li>
 *   <li><b>弹丸实体</b>：{@code dn.BulletLevel}（int，写在实体 {@code getPersistentData()} 上）。</li>
 * </ul>
 *
 * <p>本类只用 Minecraft 基础类型，不含 TACZ 类型；TACZ 专属判定在
 * {@code com.deltanexus.system.compat.tacz} 包内，未装 TACZ 时本类仍可安全加载。</p>
 */
public final class BulletAmmoNbt {

    /** 弹药/弹匣盒等级标签。 */
    public static final String TIER_TAG = "dn.BulletTier";

    /** 枪械弹匣逐发等级列表标签。 */
    public static final String MAGAZINE_TAG = "dn.MagLevels";

    /** 弹丸实体等级标签。 */
    public static final String BULLET_LEVEL_TAG = "dn.BulletLevel";

    /** 弹药/弹药盒弹种标签（物品 id 字符串，如 {@code tacz:ammo_9mm}；W13 #7）。 */
    public static final String AMMO_TAG = "dn.BulletAmmo";

    /** 枪械弹匣逐发弹种列表标签（与 {@link #MAGAZINE_TAG} 并行，按开火顺序）。 */
    public static final String MAGAZINE_AMMO_TAG = "dn.MagAmmo";

    /**
     * TACZ 弹药物品的真实弹种标签（{@code tacz:ammo} 共用物品，弹种写在 {@code AmmoId} 里）。
     *
     * <p>软依赖约定：本类只按字符串读这个键，不引用任何 TACZ 类型；未装 TACZ 时标签自然不存在。</p>
     */
    public static final String TACZ_AMMO_ID_TAG = "AmmoId";

    private BulletAmmoNbt() {
    }

    // ------------------------------------------------------------------
    // 弹药 / 弹药盒
    // ------------------------------------------------------------------

    /**
     * 弹药物品的等级：优先读 NBT，未写则按物品 id/标签匹配配置默认等级。
     *
     * @param ammo 弹药/弹药盒物品（{@code null}/空 → 配置默认等级）
     * @return 等级（≥1）
     */
    public static int ammoLevel(ItemStack ammo) {
        if (ammo == null || ammo.isEmpty()) {
            return BulletConfig.get().defaultLevel();
        }
        CompoundTag tag = ammo.getTag();
        if (tag != null && tag.contains(TIER_TAG)) {
            return BulletTier.clampLevel(tag.getInt(TIER_TAG));
        }
        return BulletConfig.get().defaultLevelOf(itemId(ammo), tagLocations(ammo));
    }

    /**
     * 写入弹药等级（在物品 NBT 上打标，同一物品 id 可带不同等级）。
     *
     * @param ammo  弹药物品（{@code null}/空 → 忽略）
     * @param level 等级（自动夹取到 1..16）
     */
    public static void setAmmoLevel(ItemStack ammo, int level) {
        if (ammo == null || ammo.isEmpty()) {
            return;
        }
        ammo.getOrCreateTag().putInt(TIER_TAG, BulletTier.clampLevel(level));
    }

    /** 弹药是否显式写了等级（区分默认映射与玩家选择）。 */
    public static boolean hasExplicitAmmoLevel(ItemStack ammo) {
        if (ammo == null || ammo.isEmpty()) {
            return false;
        }
        CompoundTag tag = ammo.getTag();
        return tag != null && tag.contains(TIER_TAG);
    }

    /**
     * 弹药物品的弹种 id（W13 #7：子弹身份 = 弹药物品 id × 等级）。
     *
     * <p>优先读显式 NBT {@link #AMMO_TAG}；旧存档没有该标签时用物品注册名兜底，
     * 因此旧弹药堆也能正常参与「按弹种选择/结算」。</p>
     *
     * @param ammo 弹药/弹药盒物品（{@code null}/空 → {@code ""}）
     * @return 规范化的物品 id（小写）；无法识别 → {@code ""}
     */
    public static String ammoId(ItemStack ammo) {
        if (ammo == null || ammo.isEmpty()) {
            return "";
        }
        CompoundTag tag = ammo.getTag();
        if (tag != null && tag.contains(AMMO_TAG, Tag.TAG_STRING)) {
            String explicit = tag.getString(AMMO_TAG);
            if (explicit != null && !explicit.isBlank()) {
                return explicit.trim().toLowerCase(java.util.Locale.ROOT);
            }
        }
        // TACZ 的所有弹药共用一个物品 tacz:ammo，真实弹种写在 NBT AmmoId 里。这里是软依赖：
        // 只按字符串读这个约定键（不引用任何 TACZ 类），未装 TACZ 时该标签不存在、自动跳过。
        if (tag != null && tag.contains(TACZ_AMMO_ID_TAG, Tag.TAG_STRING)) {
            String taczAmmoId = tag.getString(TACZ_AMMO_ID_TAG);
            if (taczAmmoId != null && !taczAmmoId.isBlank()) {
                return taczAmmoId.trim().toLowerCase(java.util.Locale.ROOT);
            }
        }
        return itemId(ammo).toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * 写入弹药弹种 id（与等级一起写在物品 NBT 上；空白 id = 移除标签）。
     *
     * @param ammo   弹药物品（{@code null}/空 → 忽略）
     * @param ammoId 物品 id（如 {@code tacz:ammo_9mm}）
     */
    public static void setAmmoId(ItemStack ammo, String ammoId) {
        if (ammo == null || ammo.isEmpty()) {
            return;
        }
        CompoundTag tag = ammo.getOrCreateTag();
        if (ammoId == null || ammoId.isBlank()) {
            tag.remove(AMMO_TAG);
            return;
        }
        tag.putString(AMMO_TAG, ammoId.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /** 弹药是否显式写了弹种 id（旧存档为 {@code false}）。 */
    public static boolean hasExplicitAmmoId(ItemStack ammo) {
        if (ammo == null || ammo.isEmpty()) {
            return false;
        }
        CompoundTag tag = ammo.getTag();
        return tag != null && tag.contains(AMMO_TAG, Tag.TAG_STRING);
    }

    // ------------------------------------------------------------------
    // 弹匣逐发等级（枪械 NBT）
    // ------------------------------------------------------------------

    /**
     * 读取枪械的逐发等级列表（按开火顺序）。
     *
     * @param gun 枪械物品（{@code null}/空 → 空列表）
     * @return 不可变列表；非法元素被夹取到 1..16
     */
    public static List<Integer> magazineLevels(ItemStack gun) {
        if (gun == null || gun.isEmpty()) {
            return List.of();
        }
        CompoundTag tag = gun.getTag();
        if (tag == null || !tag.contains(MAGAZINE_TAG, Tag.TAG_LIST)) {
            return List.of();
        }
        ListTag list = tag.getList(MAGAZINE_TAG, Tag.TAG_INT);
        List<Integer> levels = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            levels.add(BulletTier.clampLevel(list.getInt(i)));
        }
        return java.util.Collections.unmodifiableList(levels);
    }

    /**
     * 写入逐发等级列表（覆盖）。
     *
     * @param gun    枪械物品（{@code null}/空 → 忽略）
     * @param levels 等级列表（{@code null} 视为空）
     */
    public static void setMagazineLevels(ItemStack gun, List<Integer> levels) {
        if (gun == null || gun.isEmpty()) {
            return;
        }
        CompoundTag tag = gun.getOrCreateTag();
        ListTag list = new ListTag();
        if (levels != null) {
            for (Integer level : levels) {
                int value = level == null ? BulletConfig.get().defaultLevel() : level;
                list.add(net.minecraft.nbt.IntTag.valueOf(BulletTier.clampLevel(value)));
            }
        }
        tag.put(MAGAZINE_TAG, list);
    }

    /**
     * 弹匣尾部追加一发（换弹时按开火顺序装入，新的弹在末尾）。
     *
     * @param gun   枪械物品
     * @param level 等级
     */
    public static void pushMagazineLevel(ItemStack gun, int level) {
        if (gun == null || gun.isEmpty()) {
            return;
        }
        List<Integer> levels = new ArrayList<>(magazineLevels(gun));
        levels.add(BulletTier.clampLevel(level));
        setMagazineLevels(gun, levels);
    }

    /**
     * 移除最前面一发（开火预扣）。
     *
     * @param gun 枪械物品
     * @return 被移除的等级；列表为空时返回配置默认等级
     */
    public static int removeFrontMagazineLevel(ItemStack gun) {
        List<Integer> levels = new ArrayList<>(magazineLevels(gun));
        if (levels.isEmpty()) {
            return BulletConfig.get().defaultLevel();
        }
        int removed = levels.remove(0);
        setMagazineLevels(gun, levels);
        return removed;
    }

    /**
     * 读取下一发（最前面）的等级，不修改列表。
     *
     * @param gun 枪械物品
     * @return 等级；列表为空 → 配置默认等级
     */
    public static int peekFrontMagazineLevel(ItemStack gun) {
        List<Integer> levels = magazineLevels(gun);
        return levels.isEmpty() ? BulletConfig.get().defaultLevel() : levels.get(0);
    }

    /**
     * 把逐发等级列表同步到目标长度：过长截尾，过短用默认等级补齐。
     *
     * <p>以 TACZ 的计数为权威（弹匣数 + 膛内），本方法只负责让等级列表不漂移。
     * 补齐排在末尾（新装填的弹在开火顺序末尾），截尾从末尾截（刚打的弹在前端已被移除）。</p>
     *
     * @param gun         枪械物品
     * @param targetCount 目标长度（{@code <= 0} 清空）
     * @param padLevel    补齐使用的等级（{@code <= 0} 用配置默认等级）
     */
    public static void syncMagazineLevels(ItemStack gun, int targetCount, int padLevel) {
        if (gun == null || gun.isEmpty()) {
            return;
        }
        if (targetCount <= 0) {
            setMagazineLevels(gun, List.of());
            return;
        }
        List<Integer> levels = new ArrayList<>(magazineLevels(gun));
        int pad = padLevel > 0 ? padLevel : BulletConfig.get().defaultLevel();
        while (levels.size() > targetCount) {
            levels.remove(levels.size() - 1);
        }
        while (levels.size() < targetCount) {
            levels.add(BulletTier.clampLevel(pad));
        }
        setMagazineLevels(gun, levels);
    }

    /** 清空枪械逐发等级（换枪/测试用）。 */
    public static void clearMagazineLevels(ItemStack gun) {
        if (gun == null || gun.isEmpty()) {
            return;
        }
        CompoundTag tag = gun.getTag();
        if (tag != null) {
            tag.remove(MAGAZINE_TAG);
        }
    }

    // ------------------------------------------------------------------
    // 弹匣逐发弹种（枪械 NBT，与 dn.MagLevels 并行；W13 #7）
    // ------------------------------------------------------------------

    /**
     * 读取枪械的逐发弹种列表（与 {@link #magazineLevels(ItemStack)} 同序）。
     *
     * @param gun 枪械物品（{@code null}/空 → 空列表）
     * @return 不可变列表（元素已小写；非法元素跳过）
     */
    public static List<String> magazineAmmoIds(ItemStack gun) {
        if (gun == null || gun.isEmpty()) {
            return List.of();
        }
        CompoundTag tag = gun.getTag();
        if (tag == null || !tag.contains(MAGAZINE_AMMO_TAG, Tag.TAG_LIST)) {
            return List.of();
        }
        ListTag list = tag.getList(MAGAZINE_AMMO_TAG, Tag.TAG_STRING);
        List<String> ids = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            String value = list.getString(i);
            ids.add(value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT));
        }
        return java.util.Collections.unmodifiableList(ids);
    }

    /**
     * 读取与逐发等级列表对齐的弹种列表（W13 #7）。
     *
     * <p>旧存档只有 {@code dn.MagLevels}、没有 {@code dn.MagAmmo}：这里用空串补齐，
     * 调用方按「空串 = 未知弹种，回落按等级结算」处理，不会因为缺标签而少结算或不结算。</p>
     *
     * @param gun 枪械物品
     * @return 长度 = max(逐发等级数, 逐发弹种数)；缺失部分补 {@code ""}
     */
    public static List<String> alignedMagazineAmmoIds(ItemStack gun) {
        List<Integer> levels = magazineLevels(gun);
        List<String> ids = new ArrayList<>(magazineAmmoIds(gun));
        int target = Math.max(levels.size(), ids.size());
        if (target == 0) {
            return List.of();
        }
        while (ids.size() < target) {
            ids.add("");
        }
        while (ids.size() > target) {
            ids.remove(ids.size() - 1);
        }
        return java.util.Collections.unmodifiableList(ids);
    }

    /**
     * 写入逐发弹种列表（覆盖；会过滤 {@code null}）。
     *
     * @param gun   枪械物品（{@code null}/空 → 忽略）
     * @param ids   弹种 id 列表（{@code null} 视为空）
     */
    public static void setMagazineAmmoIds(ItemStack gun, List<String> ids) {
        if (gun == null || gun.isEmpty()) {
            return;
        }
        CompoundTag tag = gun.getOrCreateTag();
        ListTag list = new ListTag();
        if (ids != null) {
            for (String id : ids) {
                list.add(net.minecraft.nbt.StringTag.valueOf(
                        id == null ? "" : id.trim().toLowerCase(java.util.Locale.ROOT)));
            }
        }
        tag.put(MAGAZINE_AMMO_TAG, list);
    }

    /**
     * 弹匣尾部追加一发弹种（与 {@link #pushMagazineLevel(ItemStack, int)} 成对调用）。
     *
     * @param gun    枪械物品
     * @param ammoId 弹种 id
     */
    public static void pushMagazineAmmo(ItemStack gun, String ammoId) {
        if (gun == null || gun.isEmpty()) {
            return;
        }
        List<String> ids = new ArrayList<>(magazineAmmoIds(gun));
        ids.add(ammoId == null ? "" : ammoId.trim().toLowerCase(java.util.Locale.ROOT));
        setMagazineAmmoIds(gun, ids);
    }

    /**
     * 移除最前面一发弹种（开火预扣，与 {@link #removeFrontMagazineLevel(ItemStack)} 成对调用）。
     *
     * @param gun 枪械物品
     * @return 被移除的弹种 id；列表为空 → {@code ""}
     */
    public static String removeFrontMagazineAmmo(ItemStack gun) {
        List<String> ids = new ArrayList<>(magazineAmmoIds(gun));
        if (ids.isEmpty()) {
            return "";
        }
        String removed = ids.remove(0);
        setMagazineAmmoIds(gun, ids);
        return removed;
    }

    /**
     * 读取下一发（最前面）的弹种，不修改列表。
     *
     * @param gun 枪械物品
     * @return 弹种 id；列表为空/未记录 → {@code ""}
     */
    public static String peekFrontMagazineAmmo(ItemStack gun) {
        List<String> ids = magazineAmmoIds(gun);
        return ids.isEmpty() ? "" : ids.get(0);
    }

    /**
     * 把逐发弹种列表同步到目标长度（与 {@link #syncMagazineLevels(ItemStack, int, int)} 同口径）。
     *
     * @param gun         枪械物品
     * @param targetCount 目标长度（{@code <= 0} 清空）
     * @param padAmmoId   补齐使用的弹种（{@code null}/空 → {@code ""}，即按等级回落）
     */
    public static void syncMagazineAmmo(ItemStack gun, int targetCount, String padAmmoId) {
        if (gun == null || gun.isEmpty()) {
            return;
        }
        if (targetCount <= 0) {
            setMagazineAmmoIds(gun, List.of());
            return;
        }
        List<String> ids = new ArrayList<>(magazineAmmoIds(gun));
        String pad = padAmmoId == null ? "" : padAmmoId.trim().toLowerCase(java.util.Locale.ROOT);
        while (ids.size() > targetCount) {
            ids.remove(ids.size() - 1);
        }
        while (ids.size() < targetCount) {
            ids.add(pad);
        }
        setMagazineAmmoIds(gun, ids);
        // 并行列表必须与等级列表同长：只同步弹种会把 dn.MagLevels 留成旧长度，
        // 读取端（alignedMagazineAmmoIds）按等级数量补齐后又把结果撑回去。
        List<Integer> levels = new ArrayList<>(magazineLevels(gun));
        int padLevel = levels.isEmpty() ? 1 : levels.get(levels.size() - 1);
        while (levels.size() > targetCount) {
            levels.remove(levels.size() - 1);
        }
        while (levels.size() < targetCount) {
            levels.add(padLevel);
        }
        setMagazineLevels(gun, levels);
    }

    /** 清空枪械逐发弹种（换枪/测试用）。 */
    public static void clearMagazineAmmo(ItemStack gun) {
        if (gun == null || gun.isEmpty()) {
            return;
        }
        CompoundTag tag = gun.getTag();
        if (tag != null) {
            tag.remove(MAGAZINE_AMMO_TAG);
        }
    }

    // ------------------------------------------------------------------
    // 弹丸实体
    // ------------------------------------------------------------------

    /**
     * 给弹丸实体打等级标记。
     *
     * @param bullet 弹丸实体（{@code null} 忽略）
     * @param level  等级
     */
    public static void setBulletLevel(Entity bullet, int level) {
        if (bullet == null) {
            return;
        }
        bullet.getPersistentData().putInt(BULLET_LEVEL_TAG, BulletTier.clampLevel(level));
    }

    /**
     * 读取弹丸实体的等级标记。
     *
     * @param bullet 弹丸实体（{@code null} → 配置默认等级）
     * @return 等级（≥1）
     */
    public static int bulletLevel(Entity bullet) {
        if (bullet == null) {
            return BulletConfig.get().defaultLevel();
        }
        CompoundTag data = bullet.getPersistentData();
        if (!data.contains(BULLET_LEVEL_TAG)) {
            return BulletConfig.get().defaultLevel();
        }
        return BulletTier.clampLevel(data.getInt(BULLET_LEVEL_TAG));
    }

    /**
     * 给弹丸实体打弹种标记（W13 #7）。
     *
     * @param bullet 弹丸实体（{@code null} 忽略）
     * @param ammoId 弹种 id（空白 = 移除标签）
     */
    public static void setBulletAmmoId(Entity bullet, String ammoId) {
        if (bullet == null) {
            return;
        }
        CompoundTag data = bullet.getPersistentData();
        if (ammoId == null || ammoId.isBlank()) {
            data.remove(AMMO_TAG);
            return;
        }
        data.putString(AMMO_TAG, ammoId.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * 读取弹丸实体的弹种标记（旧存档/未标记 → {@code ""}，调用方按等级回落结算）。
     *
     * @param bullet 弹丸实体（{@code null} → {@code ""}）
     * @return 弹种 id 或 {@code ""}
     */
    public static String bulletAmmoId(Entity bullet) {
        if (bullet == null) {
            return "";
        }
        CompoundTag data = bullet.getPersistentData();
        if (!data.contains(AMMO_TAG, Tag.TAG_STRING)) {
            return "";
        }
        String value = data.getString(AMMO_TAG);
        return value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private static String itemId(ItemStack stack) {
        try {
            ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
            return key == null ? "" : key.toString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static Set<String> tagLocations(ItemStack stack) {
        Set<String> locations = new HashSet<>();
        try {
            stack.getTags().forEach(tag -> locations.add(tag.location().toString()));
        } catch (RuntimeException ignored) {
            // 标签不可用：按无标签处理
        }
        return locations;
    }
}
