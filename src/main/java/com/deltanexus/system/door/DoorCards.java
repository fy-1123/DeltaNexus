package com.deltanexus.system.door;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;

/**
 * 门禁卡的 NBT 读写（0.6.0Beta B2）。
 *
 * <p>卡是<b>普通物品 + NBT</b>，不注册独立物品（{@code REF-KEYACCESS.md} §9.2「必须换掉」：
 * 参考插件用 {@code CustomModelData} 三元组区分卡，我们改成 NBT 标记 + 可配置外壳）。</p>
 *
 * <p>NBT 键（固定，改了就断存档兼容）：</p>
 * <ul>
 *   <li>{@code deltanexus.keycard.id}——卡 id（对应 {@link DoorCardDef#id}）；</li>
 *   <li>{@code deltanexus.keycard.uses}——耐久卡剩余次数（永久/一次性卡不写）；</li>
 *   <li>{@code deltanexus.keycard.max_uses}——耐久卡耐久上限（0.6.21 起由 {@link #create} 写入，
 *       旧卡没有这个键时靠客户端 {@code ClientDoorConfigState} 的卡定义兜底）。</li>
 * </ul>
 *
 * <p><b>不写 lore</b>：显示名与剩余次数由客户端 {@code ItemTooltipEvent} 渲染
 * （{@code AGENTS.md} §3-9）。</p>
 */
public final class DoorCards {

    /** 卡 id 的 NBT 键。 */
    public static final String KEY_ID = "deltanexus.keycard.id";
    /** 剩余次数的 NBT 键（耐久卡）。 */
    public static final String KEY_USES = "deltanexus.keycard.uses";
    /** 耐久上限的 NBT 键（耐久卡，0.6.21 起写入）。 */
    public static final String KEY_MAX_USES = "deltanexus.keycard.max_uses";

    private DoorCards() {
    }

    /**
     * 造一张卡。
     *
     * @param def   卡定义
     * @param count 数量（一次性卡建议 1）
     * @return 物品堆；定义或外壳非法时返回空栈
     */
    public static ItemStack create(DoorCardDef def, int count) {
        if (def == null || def.id.isEmpty()) {
            return ItemStack.EMPTY;
        }
        Item item = itemOf(def.itemId);
        if (item == null) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(item, Math.max(1, Math.min(count, item.getMaxStackSize())));
        setCardId(stack, def.id);
        if (def.kind == DoorCardDef.Kind.DURABLE) {
            setUses(stack, def.maxUses());
            setMaxUses(stack, def.maxUses());
        }
        return stack;
    }

    /**
     * 解析外壳物品。
     *
     * @param itemId 物品 id
     * @return 物品；无法解析返回 {@code null}
     */
    @Nullable
    public static Item itemOf(String itemId) {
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

    /**
     * 写入卡 id。
     *
     * @param stack  物品堆
     * @param cardId 卡 id
     */
    public static void setCardId(ItemStack stack, String cardId) {
        if (stack == null || stack.isEmpty() || cardId == null || cardId.isBlank()) {
            return;
        }
        stack.getOrCreateTag().putString(KEY_ID, cardId.trim());
    }

    /**
     * 读卡 id。
     *
     * @param stack 物品堆
     * @return 卡 id；不是卡返回 {@code null}
     */
    @Nullable
    public static String cardIdOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(KEY_ID)) {
            return null;
        }
        String id = tag.getString(KEY_ID);
        return id == null || id.isBlank() ? null : id.trim();
    }

    /**
     * 是不是卡。
     *
     * @param stack 物品堆
     * @return 带卡 id 返回 true
     */
    public static boolean isCard(ItemStack stack) {
        return cardIdOf(stack) != null;
    }

    /**
     * 写剩余次数。
     *
     * @param stack 物品堆
     * @param uses  剩余次数
     */
    public static void setUses(ItemStack stack, int uses) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        stack.getOrCreateTag().putInt(KEY_USES, Math.max(0, uses));
    }

    /**
     * 读剩余次数。
     *
     * @param stack 物品堆
     * @param fallback 没有该键时的返回值
     * @return 剩余次数
     */
    public static int usesOf(ItemStack stack, int fallback) {
        if (stack == null || stack.isEmpty()) {
            return fallback;
        }
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(KEY_USES)) {
            return fallback;
        }
        return Math.max(0, tag.getInt(KEY_USES));
    }

    /**
     * 写耐久上限。
     *
     * @param stack 物品堆
     * @param maxUses 耐久上限（至少 1）
     */
    public static void setMaxUses(ItemStack stack, int maxUses) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        stack.getOrCreateTag().putInt(KEY_MAX_USES, Math.max(1, maxUses));
    }

    /**
     * 读耐久上限。
     *
     * @param stack 物品堆
     * @param fallback 没有该键时的返回值
     * @return 耐久上限；没有键返回 {@code fallback}
     */
    public static int maxUsesOf(ItemStack stack, int fallback) {
        if (stack == null || stack.isEmpty()) {
            return fallback;
        }
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(KEY_MAX_USES)) {
            return fallback;
        }
        int value = tag.getInt(KEY_MAX_USES);
        return value <= 0 ? fallback : value;
    }

    /**
     * 是否还有剩余次数。
     *
     * @param stack 物品堆
     * @param def   卡定义（用来取默认值）
     * @return 还能用返回 true
     */
    public static boolean hasUsesLeft(ItemStack stack, DoorCardDef def) {
        if (def == null || def.kind != DoorCardDef.Kind.DURABLE) {
            return true;
        }
        return usesOf(stack, def.maxUses()) > 0;
    }
}
