package com.deltanexus.system.bullet;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.compat.TaczRuntime;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 分级弹药目录（W7 · 「弹级子弹自动生成 + 可获取的分级弹药物品」）。
 *
 * <p><b>核心思想（用户明确）</b>：不新增任何注册物品。同一弹药 {@code item id} 通过逐发 NBT
 * {@code dn.BulletTier}（见 {@link BulletAmmoNbt#setAmmoLevel(ItemStack, int)}）区分等级，
 * 因此「N 个弹药 id × M 个等级」天然就是 {@code N×M} 个可选物品，服主以后新增 TACZ 弹药
 * <b>无需改配置</b>：目录在每次构建时从注册表实时枚举。</p>
 *
 * <p><b>可用范围</b>：</p>
 * <ul>
 *   <li>{@link #tiered(ItemStack, int)} / {@link #tiered(ItemStack, int[])}：给任意物品打上等级 NBT；</li>
 *   <li>{@link #ammoItemIds()}：可参与分级的弹药 id（TACZ 未加载 → 空列表，永不抛异常）；</li>
 *   <li>{@link #createTabEntries(Collection, int, int)}：纯逻辑编排「id × 等级」条目，GameTest 可直接测；</li>
 *   <li>{@link #tabEntries()}：创造页实际内容（= 上述两者组合 + {@link BulletConfig#maxLevel()}）；</li>
 *   <li>{@link #giveStack(String, int, int)}：{@code /dn bullet give} 用，非 TACZ 弹药 → {@link ItemStack#EMPTY}。</li>
 * </ul>
 *
 * <p><b>TACZ 类加载安全</b>：唯一引用 {@code com.tacz.guns.api.item.IAmmo} 的方法
 * （{@link #isTaczAmmoItem(Item)}）是 {@code private static}，只由
 * {@link TaczRuntime#taczLoaded()} 为 {@code true} 的路径调用；本类的公开签名中<b>不出现</b>
 * 任何 TACZ 类型，未装 TACZ 时 {@code instanceof} 字节码根本不会执行，故不会触发
 * {@code NoClassDefFoundError}。</p>
 *
 * <p>无客户端依赖，可在服务端专用环境安全调用。</p>
 */
public final class BulletItemCatalog {

    /** 单条目/单次给予的最大数量（与 {@code /give} 上限一致）。 */
    public static final int MAX_COUNT = 64;

    /** 数量下限。 */
    public static final int MIN_COUNT = 1;

    private BulletItemCatalog() {
    }

    // ------------------------------------------------------------------
    // 单件 / 等级列表
    // ------------------------------------------------------------------

    /**
     * 给弹药打上等级（返回副本，{@code base} 本身不被修改）。
     *
     * @param base  基础弹药（{@code null}/空 → {@link ItemStack#EMPTY}）
     * @param level 等级（自动夹取到 1..16）
     * @return 同 item id、同数量的分级弹药
     */
    public static ItemStack tiered(ItemStack base, int level) {
        if (base == null || base.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack copy = base.copy();
        BulletAmmoNbt.setAmmoLevel(copy, BulletTier.clampLevel(level));
        return copy;
    }

    /**
     * 按等级列表批量生成分级弹药。
     *
     * @param base   基础弹药
     * @param levels 等级序列（{@code null}/空 → 空列表；重复等级保留重复项）
     * @return 不可变列表，元素顺序同 {@code levels}
     */
    public static List<ItemStack> tiered(ItemStack base, int[] levels) {
        if (base == null || base.isEmpty() || levels == null || levels.length == 0) {
            return List.of();
        }
        List<ItemStack> out = new ArrayList<>(levels.length);
        for (int level : levels) {
            out.add(tiered(base, level));
        }
        return List.copyOf(out);
    }

    /**
     * 解析物品 id → 单件物品（未知/空气 → {@link ItemStack#EMPTY}）。
     *
     * @param itemId 形如 {@code tacz:ammo} 的物品 id
     * @return 数量 1 的物品；无法解析时 {@link ItemStack#EMPTY}
     */
    public static ItemStack stackForId(String itemId) {
        Item item = itemForId(itemId);
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    /**
     * 该弹药物品「一整组」的数量（用于创造页/自动生成时的合适数量）。
     *
     * @param itemId 物品 id
     * @return 1..64；无法解析 → 1
     */
    public static int defaultCountFor(String itemId) {
        Item item = itemForId(itemId);
        return item == null ? MIN_COUNT : defaultCount(item);
    }

    // ------------------------------------------------------------------
    // 弹药枚举（TACZ 分支）
    // ------------------------------------------------------------------

    /**
     * 可参与分级的 TACZ <b>弹药 id</b>（形如 {@code tacz:308}，按字典序）。
     *
     * <p><b>为什么不是物品 id</b>：TACZ 的所有弹药共用同一个物品 {@code tacz:ammo}，
     * 具体弹种由 NBT {@code AmmoId} 决定（例：{@code {id:"tacz:ammo",tag:{AmmoId:"tacz:308"}}}）。
     * 只按「Item 是否实现 {@code IAmmo}」枚举只能拿到一个 {@code tacz:ammo}，且不带
     * {@code AmmoId}，于是创造页只有一种物品、贴图也错（用户实测反馈）。本方法改从
     * TACZ 的弹药索引 {@code TimelessAPI.getAllCommonAmmoIndex()} 枚举真实弹种。</p>
     *
     * <p>TACZ 未加载 → 空列表；任何异常/链接错误 → 空列表（绝不崩创造栏）。</p>
     *
     * @return 不可变弹药 id 列表，永不为 {@code null}
     */
    public static List<String> ammoIds() {
        if (!TaczRuntime.taczLoaded()) {
            return List.of();
        }
        try {
            return List.copyOf(scanAmmoTypeIds());
        } catch (LinkageError | RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] TACZ 弹药 id 枚举失败，分级物品清单回落为空：{}", e.toString());
            return List.of();
        }
    }

    /**
     * 构造一件「真实」的分级弹药：{@code tacz:ammo} + {@code AmmoId}（TACZ 官方 builder）
     * + {@code dn.BulletTier}（本模组等级）。
     *
     * @param ammoId 弹药 id（{@code tacz:308}；允许省略命名空间，如 {@code 308}）
     * @param level  等级（夹取到 1..16）
     * @param count  数量（夹取到 1..64）
     * @return 分级弹药；TACZ 未加载 / 非法或未知弹药 id → {@link ItemStack#EMPTY}
     */
    public static ItemStack ammoStack(String ammoId, int level, int count) {
        int amount = Math.max(MIN_COUNT, Math.min(MAX_COUNT, count));
        if (!TaczRuntime.taczLoaded()) {
            return ItemStack.EMPTY;
        }
        String normalized = normalizeAmmoId(ammoId);
        if (normalized == null) {
            return ItemStack.EMPTY;
        }
        ResourceLocation id = ResourceLocation.tryParse(normalized);
        if (id == null || !isKnownAmmoId(id)) {
            return ItemStack.EMPTY;
        }
        try {
            ItemStack base = buildTaczAmmo(id, amount);
            if (base == null || base.isEmpty()) {
                return ItemStack.EMPTY;
            }
            BulletAmmoNbt.setAmmoLevel(base, BulletTier.clampLevel(level));
            // W13 #7：子弹身份 = 弹种 × 等级，创造页物品把真实弹种一并写进本模组 NBT
            // （TACZ 的 AmmoId 仍是权威来源；这里再写一份，保证卸载/降级 TACZ 后本模组仍能按弹种区分）
            BulletAmmoNbt.setAmmoId(base, normalized);
            return base;
        } catch (LinkageError | RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }

    /**
     * 把用户输入的弹药 id 规范成 {@code tacz:<id>} 形式（纯逻辑，可测）。
     *
     * <ul>
     *   <li>{@code null}/空白 → {@code null}</li>
     *   <li>{@code "308"} → {@code "tacz:308"}</li>
     *   <li>{@code "tacz:308"} / {@code "other:308"} → 原样（trim）</li>
     * </ul>
     *
     * @param raw 原始输入
     * @return 规范 id 字符串；非法输入 {@code null}
     */
    public static String normalizeAmmoId(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        String withNamespace = trimmed.indexOf(':') >= 0 ? trimmed : "tacz:" + trimmed;
        ResourceLocation parsed = ResourceLocation.tryParse(withNamespace);
        // tryParse 允许空 path（如 "tacz:"），这里按非法 id 处理
        return parsed == null || parsed.getPath().isEmpty() ? null : withNamespace;
    }

    /**
     * 可参与分级的弹药 item id（形如 {@code tacz:ammo_xxx}，按字典序）。
     *
     * <p><b>保留兼容</b>：TACZ 1.1.x 的弹药共用一个 {@code tacz:ammo} 物品，本方法因此通常只
     * 返回一项；创造页/给予已改用 {@link #ammoIds()}（真实弹种）。TACZ 未加载 → 空列表。</p>
     *
     * @return 不可变 id 列表，永不为 {@code null}
     */
    public static List<String> ammoItemIds() {
        if (!TaczRuntime.taczLoaded()) {
            return List.of();
        }
        try {
            return List.copyOf(scanAmmoIds());
        } catch (LinkageError | RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] TACZ 弹药枚举失败，分级物品清单回落为空：{}", e.toString());
            return List.of();
        }
    }

    /** 是否 TACZ 弹药（未装 TACZ / 物品不存在 / 非弹药 → {@code false}）。 */
    public static boolean isTaczAmmo(String itemId) {
        if (!TaczRuntime.taczLoaded()) {
            return false;
        }
        Item item = itemForId(itemId);
        if (item == null) {
            return false;
        }
        try {
            return isTaczAmmoItem(item);
        } catch (LinkageError | RuntimeException e) {
            return false;
        }
    }

    /** 实时扫描注册表（只在 TACZ 已加载时调用）。 */
    private static List<String> scanAmmoIds() {
        List<String> ids = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (!isTaczAmmoItem(item)) {
                continue;
            }
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(item);
            if (key != null) {
                ids.add(key.toString());
            }
        }
        ids.sort(String::compareTo);
        return ids;
    }

    /**
     * 唯一的 TACZ 类型引用点。
     *
     * <p>只能由 {@link TaczRuntime#taczLoaded()} 为 {@code true} 的分支调用（见
     * {@link #scanAmmoIds()} / {@link #isTaczAmmo(String)}），未装 TACZ 时本方法不会执行，
     * 因此字节码中的 {@code IAmmo} 也不会被解析。</p>
     */
    private static boolean isTaczAmmoItem(Item item) {
        return item instanceof com.tacz.guns.api.item.IAmmo;
    }

    /** 从 TACZ 弹药索引枚举真实弹种 id（只在 TACZ 已加载时调用）。 */
    private static List<String> scanAmmoTypeIds() {
        List<String> ids = new ArrayList<>();
        for (java.util.Map.Entry<ResourceLocation, com.tacz.guns.resource.index.CommonAmmoIndex> entry
                : com.tacz.guns.api.TimelessAPI.getAllCommonAmmoIndex()) {
            ResourceLocation id = entry.getKey();
            if (id != null) {
                ids.add(id.toString());
            }
        }
        ids.sort(String::compareTo);
        return ids;
    }

    /**
     * 用 TACZ 官方 builder 造一件真实弹药：{@code tacz:ammo} 物品 + {@code AmmoId} NBT
     * （未知弹药 id 会得到带 {@code AmmoId} 但无模型的栈，调用方需先自行校验 id 有效）。
     *
     * <p>只能由 {@link TaczRuntime#taczLoaded()} 为 {@code true} 的分支调用。</p>
     */
    private static ItemStack buildTaczAmmo(ResourceLocation ammoId, int count) {
        return com.tacz.guns.api.item.builder.AmmoItemBuilder.create()
                .setId(ammoId)
                .setCount(count)
                .build();
    }

    // ------------------------------------------------------------------
    // 创造页条目（纯逻辑，可测）
    // ------------------------------------------------------------------

    /**
     * 按「弹药 id × 等级 1..maxLevel」生成条目（纯逻辑，不依赖 TACZ，GameTest 可测）。
     *
     * <p>顺序：外层按 {@code itemIds} 给出顺序（去重），内层等级升序。无法解析的 id 静默跳过。</p>
     *
     * @param itemIds       弹药 id 集合（{@code null}/空 → 空列表）
     * @param maxLevel      等级上限（夹取到 1..16）
     * @param countPerEntry 每条目数量（{@code <= 0} → 取该物品的整组数量，见 {@link #defaultCountFor(String)}）
     * @return 不可变条目列表
     */
    public static List<ItemStack> createTabEntries(Collection<String> itemIds, int maxLevel,
                                                   int countPerEntry) {
        if (itemIds == null || itemIds.isEmpty()) {
            return List.of();
        }
        int max = BulletTier.clampLevel(maxLevel);
        int fixedCount = countPerEntry <= 0 ? 0 : Math.min(MAX_COUNT, countPerEntry);
        List<ItemStack> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String raw : itemIds) {
            Item item = itemForId(raw);
            if (item == null) {
                continue;
            }
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(item);
            if (key == null || !seen.add(key.toString())) {
                continue;
            }
            int count = fixedCount > 0 ? fixedCount : defaultCount(item);
            for (int level = BulletTier.MIN_LEVEL; level <= max; level++) {
                ItemStack stack = new ItemStack(item, count);
                BulletAmmoNbt.setAmmoLevel(stack, level);
                out.add(stack);
            }
        }
        return List.copyOf(out);
    }

    /**
     * 创造页实际内容：所有 TACZ <b>真实弹种</b> × 等级 1..{@link BulletConfig#maxLevel()}。
     *
     * <p>每条 = {@code tacz:ammo} + {@code AmmoId:"<弹种>"} + {@code dn.BulletTier:"<等级>"}，
     * 数量 1（与 TACZ 官方弹药创造页一致，创造模式玩家可取整组）。
     * TACZ 未加载 → 空列表（页面为空但不崩）。</p>
     *
     * @return 不可变条目列表
     */
    public static List<ItemStack> tabEntries() {
        List<String> ids = ammoIds();
        if (ids.isEmpty()) {
            return List.of();
        }
        int maxLevel = BulletConfig.get().maxLevel();
        List<ItemStack> out = new ArrayList<>(ids.size() * maxLevel);
        for (String ammoId : ids) {
            for (int level = BulletTier.MIN_LEVEL; level <= maxLevel; level++) {
                ItemStack stack = ammoStack(ammoId, level, 1);
                if (!stack.isEmpty()) {
                    out.add(stack);
                }
            }
        }
        return List.copyOf(out);
    }

    /**
     * 创造页图标：第一个真实弹种的 1 级形态；无 TACZ 弹药时回落箭矢（保证图标永不为空）。
     *
     * @return 非空 {@link ItemStack}
     */
    public static ItemStack iconStack() {
        for (String id : ammoIds()) {
            ItemStack base = ammoStack(id, BulletTier.MIN_LEVEL, 1);
            if (!base.isEmpty()) {
                return base;
            }
        }
        return new ItemStack(Items.ARROW);
    }

    // ------------------------------------------------------------------
    // /dn bullet give
    // ------------------------------------------------------------------

    /**
     * 构造给予用的分级弹药。
     *
     * <p><b>参数口径（W7 收尾修正）</b>：{@code ammoId} 优先按 <b>TACZ 弹药 id</b> 解析
     * （{@code tacz:308}，允许省略命名空间写成 {@code 308}），生成真实的
     * {@code tacz:ammo} + {@code AmmoId} 物品；若该字符串不是已知弹种，则回落到旧口径
     * 「物品 id」（如 {@code tacz:ammo}）并按默认 {@code AmmoId} 生成。</p>
     *
     * @param ammoId 弹药 id（{@code tacz:308} / {@code 308}）或物品 id（{@code tacz:ammo}）
     * @param level  等级（夹取到 1..16）
     * @param count  数量（夹取到 1..64）
     * @return 分级弹药；无法解析 → {@link ItemStack#EMPTY}
     */
    public static ItemStack giveStack(String ammoId, int level, int count) {
        int amount = Math.max(MIN_COUNT, Math.min(MAX_COUNT, count));
        ItemStack typed = giveAmmoById(ammoId, level, amount);
        if (!typed.isEmpty()) {
            return typed;
        }
        // 旧口径兼容：参数是物品 id（例如 tacz:ammo）时按默认弹药生成
        if (!isTaczAmmo(ammoId)) {
            return ItemStack.EMPTY;
        }
        Item item = itemForId(ammoId);
        if (item == null) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(item, amount);
        BulletAmmoNbt.setAmmoLevel(stack, BulletTier.clampLevel(level));
        return stack;
    }

    /** 按真实弹种 id 给予；不是已知弹种 → {@link ItemStack#EMPTY}。 */
    private static ItemStack giveAmmoById(String raw, int level, int count) {
        String normalized = normalizeAmmoId(raw);
        if (normalized == null) {
            return ItemStack.EMPTY;
        }
        ResourceLocation id = ResourceLocation.tryParse(normalized);
        if (id == null || !isKnownAmmoId(id)) {
            return ItemStack.EMPTY;
        }
        return ammoStack(normalized, level, count);
    }

    /** 该 id 是否在 TACZ 弹药索引里（TACZ 未加载 → {@code false}）。 */
    private static boolean isKnownAmmoId(ResourceLocation id) {
        if (!TaczRuntime.taczLoaded() || id == null) {
            return false;
        }
        try {
            return com.tacz.guns.api.TimelessAPI.getCommonAmmoIndex(id).isPresent();
        } catch (LinkageError | RuntimeException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static Item itemForId(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(itemId.trim());
        if (id == null) {
            return null;
        }
        Item item = ForgeRegistries.ITEMS.getValue(id);
        return item == null || item == Items.AIR ? null : item;
    }

    private static int defaultCount(Item item) {
        int max = new ItemStack(item).getMaxStackSize();
        return Math.max(MIN_COUNT, Math.min(MAX_COUNT, max));
    }
}
