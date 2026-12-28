package com.deltanexus.system.grid;

import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.grid.InventoryGridHandler.ItemDim;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 物品尺寸配置（格式背包）。
 *
 * <p>配置文件：{@code config/deltanexus/grid/deltanexus-sizes.json}。物品级写法仍为
 * {@code "item_id": {"w": n, "h": m}}（向后兼容）；按 NBT 区分的变体（TACZ 枪 / 子弹 / 配件等）
 * 写在同一物品对象的 {@code "variants"} 数组里：</p>
 * <pre>
 * { "tacz:modern_kinetic_gun": {
 *     "w": 2, "h": 1,
 *     "variants": [ { "nbt": "{GunId:\"tacz:ak47\"}", "w": 3, "h": 1 } ] } }
 * </pre>
 *
 * <p>查询时「变体优先，回退物品级」（{@link #getSize(ItemStack)}）；只有物品 id 的查询
 * （{@link #getSize(Item)} / {@link #sizeOf(Item)}）只看物品级条目。</p>
 *
 * <p>2.0.2Alpha：支持指令/Web 运行时修改（{@link #setSize}/{@link #removeSize}），
 * 修改后服务端广播 {@code SyncGridSizesPacket}，客户端以运行时覆盖（不写客户端文件）保持一致。</p>
 */
public class ItemSizeConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MAX_SIDE = 9;
    /** 物品级尺寸：item id → 尺寸。 */
    private static final Map<String, SizeDef> ITEM_SIZES = new HashMap<>();
    /** 客户端运行时覆盖（来自服务端同步包，会话内有效）。 */
    private static final Map<String, SizeDef> RUNTIME = new HashMap<>();
    /** 变体条目：{@code itemId|nbtTemplate} → 变体尺寸。 */
    private static final Map<String, VariantSize> VARIANT_SIZES = new LinkedHashMap<>();
    /** 客户端运行时变体覆盖。 */
    private static final Map<String, VariantSize> VARIANT_RUNTIME = new LinkedHashMap<>();
    private static final Path CONFIG_PATH =
            ConfigPaths.standard().resolve(ConfigPaths.Module.GRID, "deltanexus-sizes.json");

    /** 磁盘形态：物品级字段可缺省（只有变体条目时）；variants 可缺省（旧文件）。 */
    private static class SizeDef {
        Integer w;
        Integer h;

        SizeDef(int w, int h) {
            this.w = w;
            this.h = h;
        }
    }

    /** 变体条目（内存形态）：模板已解析，避免每次查询重复解析 SNBT。 */
    private record VariantSize(String itemId, String nbt, CompoundTag template, int w, int h) {
    }

    public static synchronized void load() {
        ensureParent();
        if (!Files.exists(CONFIG_PATH)) {
            generateDefaults();
            save();
            return;
        }
        ITEM_SIZES.clear();
        VARIANT_SIZES.clear();
        try (Reader reader = Files.newBufferedReader(CONFIG_PATH)) {
            JsonElement rootEl = JsonParser.parseReader(reader);
            if (rootEl != null && rootEl.isJsonObject()) {
                JsonObject root = rootEl.getAsJsonObject();
                for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                    String itemId = e.getKey() == null ? "" : e.getKey().trim();
                    if (itemId.isEmpty() || !e.getValue().isJsonObject()) {
                        continue;
                    }
                    JsonObject obj = e.getValue().getAsJsonObject();
                    Integer w = intField(obj, "w");
                    Integer h = intField(obj, "h");
                    if (w != null && h != null && w >= 1 && h >= 1) {
                        ITEM_SIZES.put(itemId, new SizeDef(clamp(w), clamp(h)));
                    }
                    if (obj.has("variants") && obj.get("variants").isJsonArray()) {
                        for (JsonElement ve : obj.getAsJsonArray("variants")) {
                            if (!ve.isJsonObject()) {
                                continue;
                            }
                            JsonObject vo = ve.getAsJsonObject();
                            String nbt = ItemVariants.normalize(stringField(vo, "nbt"));
                            Integer vw = intField(vo, "w");
                            Integer vh = intField(vo, "h");
                            if (nbt == null || nbt.isEmpty() || vw == null || vh == null || vw < 1 || vh < 1) {
                                continue;
                            }
                            CompoundTag template = ItemVariants.parseTemplate(nbt);
                            if (template == null || template.isEmpty()) {
                                continue;
                            }
                            VARIANT_SIZES.put(ItemVariants.key(itemId, nbt),
                                    new VariantSize(itemId, nbt, template, clamp(vw), clamp(vh)));
                        }
                    }
                }
            }
        } catch (IOException | JsonParseException e) {
            e.printStackTrace();
        }
    }

    private static void ensureParent() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /** 当前内存配置的 JSON 形态（配置页默认骨架用）。 */
    public static synchronized JsonObject toJson() {
        return buildJson();
    }

    public static synchronized void save() {
        ensureParent();
        try (Writer writer = Files.newBufferedWriter(CONFIG_PATH)) {
            GSON.toJson(buildJson(), writer);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /** 落盘形态：物品级 + 按物品分组的 variants 数组（物品 id 与变体模板都排序）。 */
    private static JsonObject buildJson() {
        Map<String, List<VariantSize>> byItem = new TreeMap<>();
        for (VariantSize v : VARIANT_SIZES.values()) {
            byItem.computeIfAbsent(v.itemId(), k -> new ArrayList<>()).add(v);
        }
        Map<String, SizeDef> items = new TreeMap<>(ITEM_SIZES);
        JsonObject root = new JsonObject();
        for (Map.Entry<String, SizeDef> e : items.entrySet()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("w", e.getValue().w);
            obj.addProperty("h", e.getValue().h);
            appendVariants(obj, byItem.remove(e.getKey()));
            root.add(e.getKey(), obj);
        }
        for (Map.Entry<String, List<VariantSize>> e : byItem.entrySet()) {
            JsonObject obj = new JsonObject();
            appendVariants(obj, e.getValue());
            root.add(e.getKey(), obj);
        }
        return root;
    }

    private static void appendVariants(JsonObject obj, List<VariantSize> variants) {
        if (variants == null || variants.isEmpty()) {
            return;
        }
        variants.sort((a, b) -> a.nbt().compareTo(b.nbt()));
        JsonArray arr = new JsonArray();
        for (VariantSize v : variants) {
            JsonObject vo = new JsonObject();
            vo.addProperty("nbt", v.nbt());
            vo.addProperty("w", v.w());
            vo.addProperty("h", v.h());
            arr.add(vo);
        }
        obj.add("variants", arr);
    }

    private static Integer intField(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || !obj.get(key).isJsonPrimitive()) {
            return null;
        }
        try {
            return obj.get(key).getAsInt();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String stringField(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || !obj.get(key).isJsonPrimitive()) {
            return null;
        }
        try {
            return obj.get(key).getAsString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 2.0.2Alpha：设置物品自定义尺寸（写入配置并落盘）；返回是否成功。 */
    public static synchronized boolean setSize(String itemId, int w, int h) {
        if (itemId == null || itemId.isBlank() || w < 1 || h < 1) {
            return false;
        }
        ITEM_SIZES.put(itemId.trim(), new SizeDef(clamp(w), clamp(h)));
        save();
        return true;
    }

    /** 2.0.2Alpha：移除物品自定义尺寸（恢复内置规则）；返回是否成功。 */
    public static synchronized boolean removeSize(String itemId) {
        if (itemId == null || itemId.isBlank() || ITEM_SIZES.remove(itemId.trim()) == null) {
            return false;
        }
        save();
        return true;
    }

    /** 设置某个 NBT 变体的自定义尺寸（变体优先于物品级条目）；返回是否成功（非法 NBT / 空模板返回 false）。 */
    public static synchronized boolean setVariantSize(String itemId, String nbt, int w, int h) {
        if (itemId == null || itemId.isBlank() || w < 1 || h < 1) {
            return false;
        }
        String id = itemId.trim();
        String norm = ItemVariants.normalize(nbt);
        if (norm == null || norm.isEmpty()) {
            return false;
        }
        CompoundTag template = ItemVariants.parseTemplate(norm);
        if (template == null || template.isEmpty()) {
            return false;
        }
        VARIANT_SIZES.put(ItemVariants.key(id, norm),
                new VariantSize(id, norm, template, clamp(w), clamp(h)));
        save();
        return true;
    }

    /** 移除某个 NBT 变体的自定义尺寸；返回是否确有该项。 */
    public static synchronized boolean removeVariantSize(String itemId, String nbt) {
        if (itemId == null || itemId.isBlank()) {
            return false;
        }
        String norm = ItemVariants.normalize(nbt);
        if (norm == null || norm.isEmpty()) {
            return false;
        }
        if (VARIANT_SIZES.remove(ItemVariants.key(itemId.trim(), norm)) == null) {
            return false;
        }
        save();
        return true;
    }

    /** 该物品变体是否配置了自定义尺寸。 */
    public static synchronized boolean hasVariantSize(String itemId, String nbt) {
        if (itemId == null || itemId.isBlank()) {
            return false;
        }
        String norm = ItemVariants.normalize(nbt);
        if (norm == null || norm.isEmpty()) {
            return false;
        }
        return VARIANT_SIZES.containsKey(ItemVariants.key(itemId.trim(), norm));
    }

    /** 2.0.2Alpha：全部自定义尺寸（指令/Web 展示用；只含物品级条目）。 */
    public static synchronized LinkedHashMap<String, int[]> allCustom() {
        LinkedHashMap<String, int[]> out = new LinkedHashMap<>();
        for (Map.Entry<String, SizeDef> e : ITEM_SIZES.entrySet()) {
            if (e.getValue().w != null && e.getValue().h != null) {
                out.put(e.getKey(), new int[]{e.getValue().w, e.getValue().h});
            }
        }
        return out;
    }

    /** 全部变体自定义尺寸（同步包用；键 = {@code itemId|nbtTemplate}）。 */
    public static synchronized LinkedHashMap<String, int[]> allVariantCustom() {
        LinkedHashMap<String, int[]> out = new LinkedHashMap<>();
        for (Map.Entry<String, VariantSize> e : VARIANT_SIZES.entrySet()) {
            VariantSize v = e.getValue();
            out.put(e.getKey(), new int[]{v.w(), v.h()});
        }
        return out;
    }

    /** 2.0.2Alpha：应用客户端运行时覆盖（服务端同步包；清空后回退本地配置）。 */
    public static synchronized void applyRuntime(Map<String, int[]> sizes) {
        applyRuntime(sizes, null);
    }

    /** 应用客户端运行时覆盖（物品级 + 变体级；变体键 = {@code itemId|nbtTemplate}）。 */
    public static synchronized void applyRuntime(Map<String, int[]> sizes, Map<String, int[]> variantSizes) {
        RUNTIME.clear();
        VARIANT_RUNTIME.clear();
        if (sizes != null) {
            for (Map.Entry<String, int[]> e : sizes.entrySet()) {
                if (e.getValue() != null && e.getValue().length >= 2) {
                    RUNTIME.put(e.getKey(), new SizeDef(Math.max(1, e.getValue()[0]), Math.max(1, e.getValue()[1])));
                }
            }
        }
        if (variantSizes != null) {
            for (Map.Entry<String, int[]> e : variantSizes.entrySet()) {
                if (e.getValue() == null || e.getValue().length < 2) {
                    continue;
                }
                String itemId = ItemVariants.itemIdOf(e.getKey());
                String nbt = ItemVariants.nbtOf(e.getKey());
                CompoundTag template = ItemVariants.parseTemplate(nbt);
                if (itemId.isEmpty() || template == null || template.isEmpty()) {
                    continue;
                }
                VARIANT_RUNTIME.put(e.getKey(), new VariantSize(itemId, nbt, template,
                        Math.max(1, e.getValue()[0]), Math.max(1, e.getValue()[1])));
            }
        }
    }

    public static ItemDim getSize(Item item) {
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(item);
        if (key == null) {
            return null;
        }
        SizeDef def = RUNTIME.get(key.toString());
        if (def == null) {
            def = ITEM_SIZES.get(key.toString());
        }
        if (def != null && def.w != null && def.h != null) {
            return new ItemDim(def.w, def.h);
        }
        return null;
    }

    /**
     * 物品堆占用尺寸：先找匹配的 NBT 变体（运行时覆盖 → 本地配置），再回退物品级条目。
     * 未配置返回 {@code null}。
     */
    public static synchronized ItemDim getSize(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (key == null) {
            return null;
        }
        String itemId = key.toString();
        ItemDim variant = matchVariant(VARIANT_RUNTIME, itemId, stack.getTag());
        if (variant == null) {
            variant = matchVariant(VARIANT_SIZES, itemId, stack.getTag());
        }
        if (variant != null) {
            return variant;
        }
        SizeDef def = RUNTIME.get(itemId);
        if (def == null) {
            def = ITEM_SIZES.get(itemId);
        }
        if (def != null && def.w != null && def.h != null) {
            return new ItemDim(def.w, def.h);
        }
        return null;
    }

    private static ItemDim matchVariant(Map<String, VariantSize> variants, String itemId, CompoundTag actual) {
        if (variants.isEmpty() || actual == null) {
            return null;
        }
        // 按配置顺序先命中先用；模板键更多（更具体）的优先。
        VariantSize best = null;
        int bestKeys = -1;
        for (VariantSize v : variants.values()) {
            if (!v.itemId().equals(itemId)) {
                continue;
            }
            if (!ItemVariants.matchesParsed(v.template(), actual)) {
                continue;
            }
            int keys = v.template().size();
            if (keys > bestKeys) {
                best = v;
                bestKeys = keys;
            }
        }
        return best == null ? null : new ItemDim(best.w(), best.h());
    }

    /**
     * 物品堆占用尺寸：变体 → 物品级 → 1x1，永不返回 {@code null}。
     */
    public static GridSize sizeOf(ItemStack stack) {
        ItemDim cfg = getSize(stack);
        return cfg == null ? GridSize.SINGLE : new GridSize(cfg.w(), cfg.h());
    }

    /**
     * 物品占用尺寸（0.5.0Beta 新内核入口）：未配置一律 1x1，永不返回 {@code null}。
     *
     * <p>与 {@link #getSize(Item)} 的区别：这里把「未配置」与「已配置」都折算成可直接使用的
     * {@link GridSize}，调用方不再需要空判断——新内核（{@code GridStore}/{@code GridEntry}）
     * 只走这一条路径。</p>
     */
    public static GridSize sizeOf(Item item) {
        ItemDim cfg = getSize(item);
        return cfg == null ? GridSize.SINGLE : new GridSize(cfg.w(), cfg.h());
    }

    private static int clamp(int v) {
        return Math.max(1, Math.min(MAX_SIDE, v));
    }

    private static void generateDefaults() {
        add(Items.IRON_INGOT, 1, 1);
    }

    private static void add(Item item, int w, int h) {
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(item);
        if (key != null) {
            ITEM_SIZES.put(key.toString(), new SizeDef(w, h));
        }
    }
}
