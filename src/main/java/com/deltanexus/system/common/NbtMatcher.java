package com.deltanexus.system.common;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;

/**
 * NBT 工具类。
 *
 * <p>NBT 匹配口径统一由 {@link NbtSpec} 承担（{@code id / full_nbt / partial_nbt} + 键规则），
 * 本类只保留 SNBT 文本解析能力与「按模板构造物品栈」。</p>
 */
public final class NbtMatcher {

    private NbtMatcher() {
    }

    /** 解析 NBT 字符串；空串 / 非法返回 null（不抛异常）。 */
    @Nullable
    public static CompoundTag parseTag(@Nullable String nbtString) {
        if (nbtString == null || nbtString.isBlank()) {
            return null;
        }
        try {
            return TagParser.parseTag(nbtString.trim());
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 非法 NBT 字符串 '{}': {}", nbtString, e.getMessage());
            return null;
        }
    }

    /**
     * 按模板构造物品栈（配方输出 / 交易行商品共用）。
     *
     * <p>itemId 不可解析时返回 {@link ItemStack#EMPTY}；count 至少为 1；
     * 空 NBT / 非法 NBT <b>不写入 tag</b>（保持「无 NBT」状态）。</p>
     */
    public static ItemStack buildStack(String itemId, int count, @Nullable String nbt) {
        Item item = ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(itemId));
        if (item == null) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(item, Math.max(1, count));
        CompoundTag tag = parseTag(nbt);
        if (tag != null && !tag.isEmpty()) {
            stack.setTag(tag);
        }
        return stack;
    }
}
