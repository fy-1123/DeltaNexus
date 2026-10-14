package com.deltanexus.system.server;

import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * 主手物品快照（0.5.1Beta）：一次性解析出注册名与 NBT 模板，供配方/上架/树形节点等入口复用。
 *
 * <p>此前每个入口都手写同一段：取主手栈 → 空栈判否 → {@code ForgeRegistries.ITEMS.getKey(...)} 判 null → 取 NBT 字符串。
 * 收敛后行为逐字保留，尤其是 NBT 空值口径差异：</p>
 * <ul>
 *   <li>{@link #nbt()} —— {@code tag != null ? tag.toString() : ""}（旧写法直接取 {@code getTag().toString()}，传入的 tag 不会是空表）；</li>
 *   <li>{@link #nbtOrEmpty()} —— 额外把「显式空 NBT」也视为 {@code ""}（旧写法 {@code getTag() == null || getTag().isEmpty() ? "" : ...}）。</li>
 * </ul>
 *
 * @param stack 主手物品栈（非空）
 * @param id    物品注册名（如 {@code minecraft:stone}）
 * @param nbt   NBT 字符串，无 NBT 时为空串
 * @param tag   原始 NBT（无 NBT 时为 {@code null}）
 */
public record HeldItem(ItemStack stack, String id, String nbt, @Nullable CompoundTag tag) {

    /** 解析主手物品；主手为空或无注册名时返回 {@code null}（与各入口原先的「判否返回」一致）。 */
    @Nullable
    public static HeldItem of(ServerPlayer player) {
        if (player == null) {
            return null;
        }
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty()) {
            return null;
        }
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (key == null) {
            return null;
        }
        CompoundTag tag = stack.getTag();
        return new HeldItem(stack, key.toString(), tag != null ? tag.toString() : "", tag);
    }

    /** 仅解析主手物品 ID；主手为空或无注册名时返回 {@code null}。 */
    @Nullable
    public static String idOf(ServerPlayer player) {
        HeldItem held = of(player);
        return held == null ? null : held.id();
    }

    /** 按 {@code getTag() == null || getTag().isEmpty()} 口径取 NBT 字符串（null 与空表都归为 {@code ""}）。 */
    public String nbtOrEmpty() {
        return tag == null || tag.isEmpty() ? "" : nbt;
    }
}
