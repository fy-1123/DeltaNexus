package com.deltanexus.system.grid;

import com.deltanexus.system.config.ConfigPaths;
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
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 装备登记表——<b>用配置声明哪些物品是背包/胸挂，以及各自多大</b>。
 *
 * <p>本模组不注册任何「背包物品」「胸挂物品」：管理员把服务器上<b>已有的任意物品</b>
 * （原版、其他模组、自制）登记成装备即可。这样图标就是那个物品本身的图标，
 * 档位由配置决定（加档位不发版），与本模组「仓库行数 / 安全箱尺寸皆由配置决定」的风格一致。</p>
 *
 * <p>配置文件 {@code config/deltanexus/grid/gear.json}（热加载，挂现有 {@code /dn reload}）：</p>
 * <pre>
 * { "minecraft:bundle":   { "kind": "backpack", "w": 6, "h": 4 },
 *   "tacz:modern_kinetic_gun": { "variants": [
 *       { "nbt": "{GunId:\"tacz:ak47\"}", "kind": "rig", "w": 4, "h": 3 } ] } }
 * </pre>
 *
 * <ul>
 *   <li>{@code kind} —— {@code backpack} 背包 / {@code rig} 胸挂（见 {@link GearKind}）；</li>
 *   <li>{@code w}/{@code h} —— 网格宽高（决定容量）；超出 {@link GearKind#maxSize()} 会被夹取，非法值回退默认；</li>
 *   <li>{@code variants} —— 按 NBT 区分的变体条目（TACZ 枪 / 子弹等），匹配口径见 {@link ItemVariants}；
 *       变体里缺省的 kind/w/h 回退到物品级条目（没有物品级条目时回退到 kind 默认尺寸）。</li>
 * </ul>
 *
 * <p>物品 NBT 只保存「装了什么」（见 {@link GearData}）；尺寸与种类<b>只存在于本表</b>，
 * 因此改配置即可整体调整该物品的容量，不需要迁移任何存档。</p>
 */
public final class GearConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final Path CONFIG_PATH =
            ConfigPaths.standard().resolve(ConfigPaths.Module.GRID, "gear.json");

    /** 物品 id → 物品级装备规格。 */
    private static final Map<String, GearSpec> GEAR = new LinkedHashMap<>();
    /** 变体条目：{@code itemId|nbtTemplate} → 变体规格。 */
    private static final Map<String, VariantGear> VARIANTS = new LinkedHashMap<>();

    private GearConfig() {
    }

    /** 一条物品级登记记录的磁盘形态。 */
    private static class SpecDef {
        String kind;
        Integer w;
        Integer h;
    }

    /** 一条变体登记记录的磁盘形态。 */
    private static class VariantDef {
        String nbt;
        String kind;
        Integer w;
        Integer h;
    }

    /** 对外只读规格：种类 + 网格尺寸。 */
    public record GearSpec(GearKind kind, GridSize size) {

        public GridSize size() {
            return size;
        }
    }

    /** 变体条目（内存形态）：模板已解析。 */
    private record VariantGear(String itemId, String nbt, CompoundTag template, GearSpec spec) {
    }

    // ------------------------------------------------------------------
    // 读写
    // ------------------------------------------------------------------

    /** 读取配置（热加载入口）；文件不存在时写出空表。 */
    public static synchronized void load() {
        if (!Files.exists(CONFIG_PATH)) {
            writeDefaultIfMissing();
            return;
        }
        GEAR.clear();
        VARIANTS.clear();
        try (Reader reader = Files.newBufferedReader(CONFIG_PATH)) {
            JsonElement rootEl = JsonParser.parseReader(reader);
            if (rootEl == null || !rootEl.isJsonObject()) {
                return;
            }
            for (Map.Entry<String, JsonElement> e : rootEl.getAsJsonObject().entrySet()) {
                String itemId = e.getKey() == null ? "" : e.getKey().trim();
                if (itemId.isEmpty() || !e.getValue().isJsonObject()) {
                    continue;
                }
                JsonObject obj = e.getValue().getAsJsonObject();
                SpecDef base = new SpecDef();
                base.kind = stringField(obj, "kind");
                base.w = intField(obj, "w");
                base.h = intField(obj, "h");
                GearSpec itemSpec = toSpec(base);
                if (itemSpec != null) {
                    GEAR.put(itemId, itemSpec);
                }
                if (obj.has("variants") && obj.get("variants").isJsonArray()) {
                    for (JsonElement ve : obj.getAsJsonArray("variants")) {
                        if (!ve.isJsonObject()) {
                            continue;
                        }
                        JsonObject vo = ve.getAsJsonObject();
                        String nbt = ItemVariants.normalize(stringField(vo, "nbt"));
                        if (nbt == null || nbt.isEmpty()) {
                            continue;
                        }
                        CompoundTag template = ItemVariants.parseTemplate(nbt);
                        if (template == null || template.isEmpty()) {
                            continue;
                        }
                        VariantDef vd = new VariantDef();
                        vd.nbt = nbt;
                        vd.kind = stringField(vo, "kind");
                        vd.w = intField(vo, "w");
                        vd.h = intField(vo, "h");
                        GearSpec spec = toVariantSpec(vd, itemSpec);
                        if (spec != null) {
                            VARIANTS.put(ItemVariants.key(itemId, nbt),
                                    new VariantGear(itemId, nbt, template, spec));
                        }
                    }
                }
            }
        } catch (IOException | JsonParseException e) {
            com.deltanexus.system.DeltaNexus.LOGGER.error("[DN] 读取 gear.json 失败", e);
        }
    }

    /** 落盘。 */
    public static synchronized void save() {
        Map<String, List<VariantGear>> byItem = new TreeMap<>();
        for (VariantGear v : VARIANTS.values()) {
            byItem.computeIfAbsent(v.itemId(), k -> new ArrayList<>()).add(v);
        }
        Map<String, GearSpec> items = new TreeMap<>(GEAR);
        JsonObject root = new JsonObject();
        for (Map.Entry<String, GearSpec> e : items.entrySet()) {
            JsonObject obj = specJson(e.getValue());
            appendVariants(obj, byItem.remove(e.getKey()));
            root.add(e.getKey(), obj);
        }
        for (Map.Entry<String, List<VariantGear>> e : byItem.entrySet()) {
            JsonObject obj = new JsonObject();
            appendVariants(obj, e.getValue());
            root.add(e.getKey(), obj);
        }
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            try (Writer writer = Files.newBufferedWriter(CONFIG_PATH)) {
                GSON.toJson(root, writer);
            }
        } catch (IOException e) {
            com.deltanexus.system.DeltaNexus.LOGGER.error("[DN] 写入 gear.json 失败", e);
        }
    }

    private static JsonObject specJson(GearSpec spec) {
        JsonObject obj = new JsonObject();
        obj.addProperty("kind", spec.kind().id());
        obj.addProperty("w", spec.size().w());
        obj.addProperty("h", spec.size().h());
        return obj;
    }

    private static void appendVariants(JsonObject obj, List<VariantGear> variants) {
        if (variants == null || variants.isEmpty()) {
            return;
        }
        variants.sort((a, b) -> a.nbt().compareTo(b.nbt()));
        JsonArray arr = new JsonArray();
        for (VariantGear v : variants) {
            JsonObject vo = new JsonObject();
            vo.addProperty("nbt", v.nbt());
            vo.addProperty("kind", v.spec().kind().id());
            vo.addProperty("w", v.spec().size().w());
            vo.addProperty("h", v.spec().size().h());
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

    /** 首次启动生成空表（不擅自把任何物品登记成装备）。 */
    public static synchronized void writeDefaultIfMissing() {
        if (Files.exists(CONFIG_PATH)) {
            return;
        }
        save();
        com.deltanexus.system.DeltaNexus.LOGGER.info(
                "[DN] 已生成 config/deltanexus/grid/gear.json（空表）：用 /dn gear set <backpack|rig> <宽> <高> 手持物品登记，"
                        + "或直接编辑该文件后 /dn reload");
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /** 该物品是否被登记为装备（只看物品级条目）。 */
    public static synchronized boolean isGear(Item item) {
        return item != null && GEAR.containsKey(idOf(item));
    }

    /** 该物品堆是否被登记为装备（变体条目也算）。 */
    public static synchronized boolean isGear(ItemStack stack) {
        return stack != null && !stack.isEmpty() && specOf(stack) != null;
    }

    /** 装备种类（物品级；未登记返回 {@code null}）。 */
    @Nullable
    public static synchronized GearKind kindOf(Item item) {
        GearSpec spec = specOf(item);
        return spec == null ? null : spec.kind();
    }

    /** 网格尺寸（物品级；未登记返回 {@code null}）。 */
    @Nullable
    public static synchronized GridSize sizeOf(Item item) {
        GearSpec spec = specOf(item);
        return spec == null ? null : spec.size();
    }

    /** 装备种类（物品堆：变体优先，回退物品级；未登记返回 {@code null}）。 */
    @Nullable
    public static synchronized GearKind kindOf(ItemStack stack) {
        GearSpec spec = specOf(stack);
        return spec == null ? null : spec.kind();
    }

    /** 网格尺寸（物品堆：变体优先，回退物品级；未登记返回 {@code null}）。 */
    @Nullable
    public static synchronized GridSize sizeOf(ItemStack stack) {
        GearSpec spec = specOf(stack);
        return spec == null ? null : spec.size();
    }

    /** 规格（物品级；未登记返回 {@code null}）。 */
    @Nullable
    public static synchronized GearSpec specOf(Item item) {
        return item == null ? null : GEAR.get(idOf(item));
    }

    /** 规格（物品堆：先找匹配的 NBT 变体，再回退物品级；未登记返回 {@code null}）。 */
    @Nullable
    public static synchronized GearSpec specOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        String id = idOf(stack.getItem());
        if (!id.isEmpty() && stack.hasTag() && !VARIANTS.isEmpty()) {
            VariantGear best = null;
            int bestKeys = -1;
            for (VariantGear v : VARIANTS.values()) {
                if (!v.itemId().equals(id)) {
                    continue;
                }
                if (!ItemVariants.matchesParsed(v.template(), stack.getTag())) {
                    continue;
                }
                int keys = v.template().size();
                if (keys > bestKeys) {
                    best = v;
                    bestKeys = keys;
                }
            }
            if (best != null) {
                return best.spec();
            }
        }
        return id.isEmpty() ? null : GEAR.get(id);
    }

    /** 全部物品级登记项（指令/Web 展示用，按物品 id 排序）。 */
    public static synchronized Map<String, GearSpec> all() {
        return new TreeMap<>(GEAR);
    }

    public static synchronized int size() {
        return GEAR.size();
    }

    // ------------------------------------------------------------------
    // 修改（指令 / Web / 物品属性后台）
    // ------------------------------------------------------------------

    /** 登记或改写某物品的装备规格；返回是否成功（false = 尺寸非法或种类未知）。 */
    public static synchronized boolean set(Item item, GearKind kind, GridSize size) {
        if (item == null || kind == null) {
            return false;
        }
        String id = idOf(item);
        if (id.isEmpty()) {
            return false;
        }
        GEAR.put(id, new GearSpec(kind, clamp(kind, size)));
        save();
        return true;
    }

    /** 按物品 id 字符串登记（Web 用；物品必须已存在于注册表）。返回是否成功。 */
    public static boolean set(String itemId, String kindId, int w, int h) {
        ResourceLocation key = ResourceLocation.tryParse(itemId == null ? "" : itemId.trim());
        GearKind kind = GearKind.byId(kindId);
        if (key == null || kind == null) {
            return false;
        }
        Item item = ForgeRegistries.ITEMS.getValue(key);
        if (item == null) {
            return false;
        }
        return set(item, kind, new GridSize(w, h));
    }

    /** 登记或改写某个 NBT 变体的装备规格；返回是否成功（非法 NBT / 空模板返回 false）。 */
    public static synchronized boolean setVariant(Item item, String nbt, GearKind kind, GridSize size) {
        if (item == null || kind == null) {
            return false;
        }
        String id = idOf(item);
        return !id.isEmpty() && setVariant(id, nbt, kind, size);
    }

    /** 按物品 id 字符串登记变体装备规格；返回是否成功。 */
    public static synchronized boolean setVariant(String itemId, String nbt, GearKind kind, GridSize size) {
        if (itemId == null || itemId.isBlank() || kind == null) {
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
        VARIANTS.put(ItemVariants.key(id, norm),
                new VariantGear(id, norm, template, new GearSpec(kind, clamp(kind, size))));
        save();
        return true;
    }

    /** 取消登记；返回是否确有该项（物品级）。 */
    public static synchronized boolean remove(Item item) {
        if (item == null || GEAR.remove(idOf(item)) == null) {
            return false;
        }
        save();
        return true;
    }

    /** 按物品 id 字符串取消登记（物品级）。 */
    public static boolean remove(String itemId) {
        ResourceLocation key = ResourceLocation.tryParse(itemId == null ? "" : itemId.trim());
        if (key == null) {
            return false;
        }
        String id = key.toString();
        if (GEAR.remove(id) == null) {
            return false;
        }
        save();
        return true;
    }

    /** 移除某个 NBT 变体的装备登记；返回是否确有该项。 */
    public static synchronized boolean removeVariant(String itemId, String nbt) {
        if (itemId == null || itemId.isBlank()) {
            return false;
        }
        String norm = ItemVariants.normalize(nbt);
        if (norm == null || norm.isEmpty()) {
            return false;
        }
        if (VARIANTS.remove(ItemVariants.key(itemId.trim(), norm)) == null) {
            return false;
        }
        save();
        return true;
    }

    /** 该物品变体是否登记为装备。 */
    public static synchronized boolean hasVariant(String itemId, String nbt) {
        if (itemId == null || itemId.isBlank()) {
            return false;
        }
        String norm = ItemVariants.normalize(nbt);
        if (norm == null || norm.isEmpty()) {
            return false;
        }
        return VARIANTS.containsKey(ItemVariants.key(itemId.trim(), norm));
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private static String idOf(Item item) {
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(item);
        return key == null ? "" : key.toString();
    }

    @Nullable
    private static GearSpec toSpec(SpecDef def) {
        if (def == null) {
            return null;
        }
        GearKind kind = GearKind.byId(def.kind);
        if (kind == null) {
            return null;
        }
        int w = def.w == null ? kind.defaultSize().w() : def.w;
        int h = def.h == null ? kind.defaultSize().h() : def.h;
        return new GearSpec(kind, clamp(kind, new GridSize(w, h)));
    }

    /** 变体规格：缺省 kind / w / h 回退到物品级条目，没有物品级条目再回退到 kind 默认尺寸。 */
    @Nullable
    private static GearSpec toVariantSpec(VariantDef def, @Nullable GearSpec fallback) {
        if (def == null) {
            return null;
        }
        GearKind kind = def.kind == null || def.kind.isBlank()
                ? (fallback == null ? null : fallback.kind())
                : GearKind.byId(def.kind);
        if (kind == null) {
            return null;
        }
        int baseW = fallback == null ? kind.defaultSize().w() : fallback.size().w();
        int baseH = fallback == null ? kind.defaultSize().h() : fallback.size().h();
        int w = def.w == null ? baseW : def.w;
        int h = def.h == null ? baseH : def.h;
        return new GearSpec(kind, clamp(kind, new GridSize(w, h)));
    }

    private static GridSize clamp(GearKind kind, GridSize size) {
        GridSize base = size == null ? kind.defaultSize() : size;
        GridSize max = kind.maxSize();
        return new GridSize(Math.min(max.w(), base.w()), Math.min(max.h(), base.h()));
    }
}
