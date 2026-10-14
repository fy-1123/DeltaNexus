package com.deltanexus.system.config;

import com.deltanexus.system.common.JsonReads;
import com.deltanexus.system.common.NbtMatcher;
import com.deltanexus.system.common.NbtSpec;
import com.deltanexus.system.DeltaNexus;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * 配方 POJO（"代码即配置，游戏内可改"）。
 *
 * <p>JSON 格式（与 Plan.md 阶段 1 一致）：</p>
 * <pre>{@code
 * {
 *   "type": "armor_workbench",
 *   "recipe_id": "iron_vest_mk1",
 *   "required_level": 1,
 *   "base_duration": 30,
 *   "input":  [ { "item": "minecraft:iron_ingot", "count": 5, "match_mode": "id" } ],
 *   "output": [ { "item": "minecraft:iron_chestplate", "count": 1, "nbt": "{Enchantments:[{id:\"minecraft:protection\",lvl:2}]}" } ]
 * }
 * }</pre>
 */
public class Recipe {

    /** 配方输入物品定义（NBT 匹配口径继承 {@link NbtSpec}）。 */
    public static class Ingredient extends NbtSpec {
        public String item = "minecraft:air";
        public int count = 1;

        public JsonObject toJson() {
            JsonObject obj = new JsonObject();
            obj.addProperty("item", item);
            obj.addProperty("count", count);
            writeNbtJson(obj);
            return obj;
        }

        /**
         * 序列化；{@code includeEmptyNbt} 为 true 时空 NBT 也写出 {@code "nbt": ""}。
         *
         * <p>Web 编辑器沿用旧输出口径：只写非空 NBT，故传 {@code false}。</p>
         */
        public JsonObject toJson(boolean includeEmptyNbt) {
            JsonObject obj = toJson();
            if (includeEmptyNbt && !obj.has("nbt")) {
                obj.addProperty("nbt", "");
            }
            return obj;
        }

        public static Ingredient fromJson(JsonObject obj) {
            Ingredient ing = new Ingredient();
            ing.item = JsonReads.rawStr(obj, "item", "minecraft:air");
            ing.count = obj.has("count") ? Math.max(1, obj.get("count").getAsInt()) : 1;
            if (obj.has("nbt") && obj.get("nbt").isJsonObject()) {
                // 旧格式：nbt: { match_type, nbt } —— 读取时自动迁移
                JsonObject nbtObj = obj.getAsJsonObject("nbt");
                ing.nbt = JsonReads.rawStr(nbtObj, "nbt", "");
                ing.matchMode = MatchMode.parse(
                        JsonReads.rawStr(nbtObj, "match_type", null));
                ing.normalizeMatch();
            } else {
                ing.readNbtJson(obj);
            }
            return ing;
        }
    }

    /** 配方输出物品定义。 */
    public static class Output {
        public String item = "minecraft:air";
        public int count = 1;
        /** NBT 字符串，如 "{Damage:0}"；空串表示无 NBT。 */
        public String nbt = "";

        public JsonObject toJson() {
            JsonObject obj = new JsonObject();
            obj.addProperty("item", item);
            obj.addProperty("count", count);
            obj.addProperty("nbt", nbt == null ? "" : nbt);
            return obj;
        }

        /**
         * 序列化；{@code includeEmptyNbt} 为 false 时省略空 NBT 字段（Web 编辑器沿用旧口径：总是写出）。
         */
        public JsonObject toJson(boolean includeEmptyNbt) {
            if (includeEmptyNbt) {
                return toJson();
            }
            JsonObject obj = new JsonObject();
            obj.addProperty("item", item);
            obj.addProperty("count", count);
            if (nbt != null && !nbt.isBlank()) {
                obj.addProperty("nbt", nbt);
            }
            return obj;
        }

        public static Output fromJson(JsonObject obj) {
            Output out = new Output();
            out.item = JsonReads.rawStr(obj, "item", "minecraft:air");
            out.count = obj.has("count") ? Math.max(1, obj.get("count").getAsInt()) : 1;
            out.nbt = JsonReads.rawStr(obj, "nbt", "");
            return out;
        }

        /** 构造输出物品栈（含 NBT 解析，非法 NBT 返回无 NBT 物品）。 */
        public ItemStack toItemStack() {
            return NbtMatcher.buildStack(item, count, nbt);
        }
    }

    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public String recipeId = "";
    /** 配方显示名（空串时回退 recipeId，展示层使用 {@link #displayName()}）。 */
    public String displayName = "";
    /** 配方所属工作台的配方目录名（= 磁盘子目录名）。 */
    public String type = "armor_workbench";
    public int requiredLevel = 0;
    /** 基础耗时（秒）。 */
    public long baseDuration = 30;
    /** 该配方可同时制作的上限（进行中任务数，默认 1，与制造台按钮三状态联动）。 */
    public int maxParallel = 1;
    public final List<Ingredient> input = new ArrayList<>();
    public final List<Output> output = new ArrayList<>();

    /** 配方所属工作台 id（通过注册表映射目录名）。 */
    public String workbenchId() {
        var wb = com.deltanexus.system.common.WorkbenchRegistry.get().getByRecipesDir(type);
        return wb != null ? wb.id : type;
    }

    /** 显示名（未设置时回退 recipeId）。 */
    public String displayName() {
        return displayName != null && !displayName.isBlank() ? displayName : recipeId;
    }

    /** 配方展示图标：第一个输出物品。 */
    public ItemStack iconItem() {
        if (!output.isEmpty()) {
            return output.get(0).toItemStack();
        }
        return new ItemStack(Items.BARRIER);
    }

    /** 基础耗时毫秒。 */
    public long baseDurationMs() {
        return baseDuration * 1000L;
    }

    /** 合法性：仅需 recipeId 非空（允许空 input/output 骨架，便于先建后补）。 */
    public boolean isValid() {
        return recipeId != null && !recipeId.isBlank();
    }

    public JsonObject toJson() {
        JsonObject obj = new JsonObject();
        obj.addProperty("type", type);
        obj.addProperty("recipe_id", recipeId);
        if (displayName != null && !displayName.isBlank()) {
            obj.addProperty("display_name", displayName);
        }
        obj.addProperty("required_level", requiredLevel);
        obj.addProperty("base_duration", baseDuration);
        obj.addProperty("max_parallel", maxParallel);
        JsonArray in = new JsonArray();
        for (Ingredient i : input) {
            in.add(i.toJson());
        }
        obj.add("input", in);
        JsonArray out = new JsonArray();
        for (Output o : output) {
            out.add(o.toJson());
        }
        obj.add("output", out);
        return obj;
    }

    public String toJsonString() {
        return GSON.toJson(toJson());
    }

    /** 从 JSON 解析；非法字段自动容错。 */
    public static Recipe fromJson(JsonObject obj) {
        Recipe r = new Recipe();
        if (obj == null) {
            return r;
        }
        r.type = JsonReads.rawStr(obj, "type", "armor_workbench");
        r.recipeId = JsonReads.rawStr(obj, "recipe_id", "");
        r.displayName = JsonReads.rawStr(obj, "display_name", "");
        r.requiredLevel = obj.has("required_level") ? Math.max(0, obj.get("required_level").getAsInt()) : 0;
        r.baseDuration = obj.has("base_duration") ? Math.max(1, obj.get("base_duration").getAsLong()) : 30;
        r.maxParallel = JsonReads.intClamped(obj, "max_parallel", 1, 1, 100);
        if (obj.has("input") && obj.get("input").isJsonArray()) {
            for (JsonElement el : obj.getAsJsonArray("input")) {
                if (el.isJsonObject()) {
                    r.input.add(Ingredient.fromJson(el.getAsJsonObject()));
                }
            }
        }
        if (obj.has("output") && obj.get("output").isJsonArray()) {
            for (JsonElement el : obj.getAsJsonArray("output")) {
                if (el.isJsonObject()) {
                    r.output.add(Output.fromJson(el.getAsJsonObject()));
                }
            }
        }
        return r;
    }

    public static Recipe fromJsonString(String json) {
        try {
            return fromJson(com.google.gson.JsonParser.parseString(json).getAsJsonObject());
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 配方 JSON 解析失败: {}", e.getMessage());
            return new Recipe();
        }
    }
}
