package com.deltanexus.system.client.compat;

import com.deltanexus.system.grid.ItemVariants;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * TACZ 物品变体枚举（0.6.17，16 期反馈 ③）。
 *
 * <p>管理员后台要「看到 TACZ 的枪和按 NBT 区分的子弹」，而 TACZ 是本模组的编译期外部依赖
 * （不引 compileOnly），所以这里全走反射：调用 TACZ 创造页签用的
 * {@code AbstractGunItem.fillItemCategory(GunTabType)} / {@code AmmoItem.fillItemCategory()} /
 * {@code AttachmentItem.fillItemCategory(AttachmentType)} 拿到带完整 NBT 的物品堆，
 * 再把「身份键」抽成最小模板（{@code {GunId:"..."}} / {@code {AmmoId:"..."}} /
 * {@code {AttachmentId:"..."}}）——这正是 {@link ItemVariants} 的部分匹配口径。</p>
 *
 * <p>整段包 {@code try/catch Throwable}：未装 TACZ 或版本不匹配时返回空列表，界面退化成只有原版物品。</p>
 */
public final class TaczVariants {

    private static final String GUN_ITEM = "com.tacz.guns.api.item.gun.AbstractGunItem";
    private static final String GUN_TAB = "com.tacz.guns.api.item.GunTabType";
    private static final String AMMO_ITEM = "com.tacz.guns.item.AmmoItem";
    private static final String ATTACHMENT_ITEM = "com.tacz.guns.item.AttachmentItem";
    private static final String ATTACHMENT_TYPE = "com.tacz.guns.api.item.attachment.AttachmentType";

    private static final String TAG_GUN = "GunId";
    private static final String TAG_AMMO = "AmmoId";
    private static final String TAG_ATTACHMENT = "AttachmentId";

    /** 一个 TACZ 变体条目：带 NBT 的示例物品堆 + 物品 id + 最小模板（SNBT）。 */
    public record Variant(ItemStack stack, String itemId, String nbt) {
    }

    private static List<Variant> cache;
    private static boolean attempted;

    private TaczVariants() {
    }

    /** 清缓存（资源重载 / 重新打开界面时调用）。 */
    public static void invalidate() {
        cache = null;
        attempted = false;
    }

    /** 全部 TACZ 变体（惰性缓存；未装 TACZ 返回空列表）。 */
    public static List<Variant> all() {
        if (!attempted) {
            attempted = true;
            cache = load();
        }
        return cache == null ? List.of() : cache;
    }

    private static List<Variant> load() {
        try {
            if (!ModList.get().isLoaded("tacz")) {
                return List.of();
            }
        } catch (Throwable ignored) {
            return List.of();
        }
        List<Variant> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        try {
            collectGuns(out, seen);
        } catch (Throwable ignored) {
        }
        try {
            collectAmmo(out, seen);
        } catch (Throwable ignored) {
        }
        try {
            collectAttachments(out, seen);
        } catch (Throwable ignored) {
        }
        return List.copyOf(out);
    }

    private static void collectGuns(List<Variant> out, Set<String> seen) throws Exception {
        Class<?> tabClass = Class.forName(GUN_TAB);
        Object[] tabs = (Object[]) tabClass.getMethod("values").invoke(null);
        Class<?> gunClass = Class.forName(GUN_ITEM);
        Method fill = gunClass.getMethod("fillItemCategory", tabClass);
        for (Object tab : tabs) {
            addAll(out, seen, fill.invoke(null, tab), TAG_GUN);
        }
    }

    private static void collectAmmo(List<Variant> out, Set<String> seen) throws Exception {
        Class<?> ammoClass = Class.forName(AMMO_ITEM);
        Method fill = ammoClass.getMethod("fillItemCategory");
        addAll(out, seen, fill.invoke(null), TAG_AMMO);
    }

    private static void collectAttachments(List<Variant> out, Set<String> seen) throws Exception {
        Class<?> typeClass = Class.forName(ATTACHMENT_TYPE);
        Object[] types = (Object[]) typeClass.getMethod("values").invoke(null);
        Class<?> attClass = Class.forName(ATTACHMENT_ITEM);
        Method fill = attClass.getMethod("fillItemCategory", typeClass);
        for (Object type : types) {
            if ("NONE".equals(String.valueOf(type))) {
                continue;
            }
            addAll(out, seen, fill.invoke(null, type), TAG_ATTACHMENT);
        }
    }

    @SuppressWarnings("unchecked")
    private static void addAll(List<Variant> out, Set<String> seen, Object result, String tagKey) {
        if (!(result instanceof Iterable<?>)) {
            return;
        }
        Iterable<ItemStack> stacks = (Iterable<ItemStack>) result;
        for (ItemStack stack : stacks) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (id == null) {
                continue;
            }
            CompoundTag tag = stack.getTag();
            String value = tag == null ? "" : tag.getString(tagKey);
            if (value.isEmpty()) {
                continue;
            }
            String nbt = identityTemplate(tagKey, value);
            String key = id + "|" + nbt;
            if (!seen.add(key)) {
                continue;
            }
            out.add(new Variant(stack.copy(), id.toString(), nbt));
        }
    }

    /** 最小身份模板：{@code {GunId:"tacz:ak47"}} 这类只有一项的 SNBT。 */
    private static String identityTemplate(String tagKey, String value) {
        CompoundTag tpl = new CompoundTag();
        tpl.putString(tagKey, value);
        String norm = ItemVariants.normalize(tpl.toString());
        return norm == null || norm.isEmpty() ? tpl.toString() : norm;
    }
}
