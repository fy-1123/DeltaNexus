package com.deltanexus.system.grid;

import com.deltanexus.system.common.NbtMatcher;
import com.deltanexus.system.grid.core.GridTags;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;

/**
 * 物品变体（按 NBT 区分的物品，如 TACZ 的枪 / 子弹 / 配件）的身份与匹配口径。
 *
 * <p>变体键 = {@code itemId|nbtTemplate}。模板是 SNBT 文本，匹配口径为「部分匹配」：
 * 模板里出现的顶层键在物品实际 NBT（已剥离网格私有键）里必须存在且值相等；
 * 实际 NBT 里多出来的键不影响匹配。模板为空 = 物品级（不看 NBT）。</p>
 *
 * <p>尺寸 / 装备配置用「变体优先，回退物品级」：先找匹配的变体条目，找不到再用物品级条目。</p>
 */
public final class ItemVariants {

    /** 变体键里 itemId 与 nbtTemplate 的分隔符（物品 id 不会含它）。 */
    public static final char SEP = '|';

    /** TACZ 等模组物品上属于「运行时状态」的顶层键：从主手导入模板时剔除，避免变体过细。 */
    private static final String[] VOLATILE_KEYS = {
            "GunCurrentAmmoCount", "HasBulletInBarrel", "GunLevelExp", "HeatAmount", "OverHeated",
            "GunFireMode", "Attachment", "AttachmentLock", "DummyAmmo", "MaxDummyAmmo",
            "ZoomNumber", "LaserColor"
    };

    private ItemVariants() {
    }

    /** 变体键（nbt 会被规范化；非法返回 {@code null}）。 */
    @Nullable
    public static String key(String itemId, @Nullable String nbt) {
        if (itemId == null || itemId.isBlank()) {
            return null;
        }
        String norm = normalize(nbt);
        if (norm == null) {
            return null;
        }
        return itemId.trim() + SEP + norm;
    }

    /** 变体键里的物品 id（无分隔符时原样返回）。 */
    public static String itemIdOf(String key) {
        if (key == null) {
            return "";
        }
        int i = key.indexOf(SEP);
        return i < 0 ? key : key.substring(0, i);
    }

    /** 变体键里的模板（无分隔符时返回空串）。 */
    public static String nbtOf(String key) {
        if (key == null) {
            return "";
        }
        int i = key.indexOf(SEP);
        return i < 0 ? "" : key.substring(i + 1);
    }

    /**
     * 规范化 SNBT 模板：解析 → 剥离网格私有键 → 重新序列化。
     *
     * @return 空串表示「无 NBT / 物品级」；{@code null} 表示非法 SNBT
     */
    @Nullable
    public static String normalize(@Nullable String nbt) {
        if (nbt == null || nbt.isBlank()) {
            return "";
        }
        CompoundTag tag = NbtMatcher.parseTag(nbt);
        if (tag == null) {
            return null;
        }
        GridTags.stripGridKeys(tag);
        if (tag.isEmpty()) {
            return "";
        }
        return tag.toString();
    }

    /** 从物品堆提取变体模板（剥离网格私有键与本模组 DeltaNexus 数据块，再剔除 TACZ 运行时状态键）。 */
    public static String fromStack(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasTag()) {
            return "";
        }
        CompoundTag tag = stack.getTag().copy();
        GridTags.stripGridKeys(tag);
        tag.remove(GridMarker.TAG_ROOT);
        for (String key : VOLATILE_KEYS) {
            tag.remove(key);
        }
        if (tag.isEmpty()) {
            return "";
        }
        return tag.toString();
    }

    /** 模板（SNBT）是否匹配该物品堆的实际 NBT。空模板恒为 true。 */
    public static boolean matches(@Nullable String templateNbt, @Nullable ItemStack stack) {
        String norm = normalize(templateNbt);
        if (norm == null) {
            return false;
        }
        if (norm.isEmpty()) {
            return true;
        }
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        CompoundTag template = NbtMatcher.parseTag(norm);
        return template != null && matchesParsed(template, stack.getTag());
    }

    /**
     * 已解析模板是否匹配实际 NBT（模板应已规范化）。
     *
     * @param template 模板标签（可为空标签 = 恒匹配）
     * @param actual   物品实际 NBT（可为 null；内部复制后剥离网格私有键）
     */
    public static boolean matchesParsed(@Nullable CompoundTag template, @Nullable CompoundTag actual) {
        if (template == null || template.isEmpty()) {
            return true;
        }
        if (actual == null) {
            return false;
        }
        CompoundTag a = actual.copy();
        GridTags.stripGridKeys(a);
        if (a.isEmpty()) {
            return false;
        }
        for (String key : template.getAllKeys()) {
            if (!a.contains(key)) {
                return false;
            }
            if (!Objects.equals(a.get(key), template.get(key))) {
                return false;
            }
        }
        return true;
    }

    /** 以模板文本构造探测用的 NBT（非法或空返回 {@code null}）。 */
    @Nullable
    public static CompoundTag parseTemplate(@Nullable String templateNbt) {
        String norm = normalize(templateNbt);
        if (norm == null || norm.isEmpty()) {
            return null;
        }
        return NbtMatcher.parseTag(norm);
    }
}
