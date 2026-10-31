package com.deltanexus.system.match.bomb;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 爆破商店商品 payload 解析器（0.6.0Beta / W4-C，纯逻辑，可 GameTest）。
 *
 * <p>配置里 {@code shop.entries[].payload} 对 {@code kind=item} 的写法是「物品 id + 数量 + NBT」
 * 三元组，取自方案 §3.2 的示例：</p>
 *
 * <pre>{@code
 * minecraft:iron_chestplate
 * minecraft:iron_chestplate[1]
 * minecraft:iron_chestplate[1]{CustomModelData:1}
 * }</pre>
 *
 * <p>解析规则：</p>
 *
 * <ul>
 *   <li>id 部分为第一个 {@code [} / {@code {} 之前的文本，经 {@link ResourceLocation#tryParse}
 *       校验；非法（空、含非法字符）→ 返回 {@code null}。</li>
 *   <li>{@code [count]} 可选；非数字按 1 处理；最终夹到 {@code [1,64]}（再按物品最大堆叠数夹取，
 *       见 {@link #toStack}）。</li>
 *   <li>{@code {snbt}} 可选；存储时<b>去掉外层花括号</b>（{@link Payload#snbt()} 为空串表示无 NBT），
 *       {@link #toStack} 时再补回花括号交给 {@link TagParser#parseTag}；解析失败只告警并忽略 NBT，
 *       不会让整件商品失败。</li>
 * </ul>
 *
 * <p>线程模型：无状态静态工具，任何线程可调用。</p>
 */
public final class BombPayloadParser {

    /** 解析出的最小数量。 */
    public static final int MIN_COUNT = 1;
    /** 解析出的最大数量（再按物品最大堆叠数二次夹取）。 */
    public static final int MAX_COUNT = 64;

    private BombPayloadParser() {
    }

    /**
     * 解析结果（不可变）。
     *
     * @param itemId 物品 id（如 {@code minecraft:iron_chestplate}，永不为 null）
     * @param count  数量（已夹到 [1,64]）
     * @param snbt   NBT 文本（<b>不含</b>外层花括号；空串表示无 NBT，永不为 null）
     */
    public record Payload(String itemId, int count, String snbt) {

        /** 紧凑构造器：null 归一 + 数量夹取，保证 record 的不变量。 */
        public Payload {
            itemId = itemId == null ? "" : itemId.trim();
            count = clampCount(count);
            snbt = snbt == null ? "" : snbt.trim();
        }

        /** @return 是否带 NBT。 */
        public boolean hasSnbt() {
            return !snbt.isEmpty();
        }
    }

    /**
     * 把数量夹到 {@link #MIN_COUNT}..{@link #MAX_COUNT}。
     *
     * @param count 原始数量（任意）
     * @return 夹取后的数量
     */
    public static int clampCount(int count) {
        return Math.max(MIN_COUNT, Math.min(MAX_COUNT, count));
    }

    /**
     * 解析 payload 文本。
     *
     * @param raw 配置原文（可为 null/空白）
     * @return 解析结果；非法 id 或空白文本返回 {@code null}
     */
    public static Payload parse(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return null;
        }
        int bracket = text.indexOf('[');
        int brace = text.indexOf('{');
        int idEnd = text.length();
        if (bracket >= 0) {
            idEnd = Math.min(idEnd, bracket);
        }
        if (brace >= 0) {
            idEnd = Math.min(idEnd, brace);
        }
        String itemId = text.substring(0, idEnd).trim();
        if (itemId.isEmpty() || ResourceLocation.tryParse(itemId) == null) {
            return null;
        }
        int count = MIN_COUNT;
        if (bracket >= 0 && bracket < idEnd + text.length()) {
            int bracketEnd = text.indexOf(']', bracket + 1);
            if (bracketEnd > bracket) {
                count = parseCount(text.substring(bracket + 1, bracketEnd).trim(), count);
            }
        }
        String snbt = "";
        if (brace >= 0) {
            int braceEnd = text.lastIndexOf('}');
            if (braceEnd > brace) {
                snbt = text.substring(brace + 1, braceEnd).trim();
            }
        }
        return new Payload(itemId, count, snbt);
    }

    /**
     * 把解析结果转成物品堆（<b>只读接缝</b>：不注册物品、不产生世界副作用）。
     *
     * <p>物品不存在（未安装该 mod / 拼错 id）→ {@link ItemStack#EMPTY}；数量再按物品最大堆叠数夹取，
     * 避免「配置写 64 但物品只能堆 16」时生成非法堆。</p>
     *
     * @param payload 解析结果（可为 null）
     * @return 物品堆（永不为 null；无对应物品时为空堆）
     */
    public static ItemStack toStack(Payload payload) {
        if (payload == null || payload.itemId().isEmpty()) {
            return ItemStack.EMPTY;
        }
        ResourceLocation id = ResourceLocation.tryParse(payload.itemId());
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
            return ItemStack.EMPTY;
        }
        Item item = BuiltInRegistries.ITEM.get(id);
        ItemStack stack = new ItemStack(item);
        stack.setCount(Math.max(MIN_COUNT, Math.min(payload.count(), stack.getMaxStackSize())));
        if (payload.hasSnbt()) {
            try {
                CompoundTag tag = TagParser.parseTag("{" + payload.snbt() + "}");
                stack.setTag(tag);
            } catch (Exception e) {
                // 配置里的 NBT 写错只影响这件商品的 NBT，不应让整次购买失败。
                DeltaNexus.LOGGER.warn("[DN] 爆破商店 payload NBT 解析失败，已忽略：{}", payload.snbt());
            }
        }
        return stack;
    }

    /** @return 解析数字；非数字返回 fallback。 */
    private static int parseCount(String text, int fallback) {
        if (text.isEmpty()) {
            return fallback;
        }
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
