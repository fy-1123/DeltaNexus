package com.deltanexus.system.spawner;

import com.deltanexus.system.common.JsonReads;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 刷怪器模型（0.6.28 重构；配置在 {@code config/deltanexus/spawner/spawners.json} 的单个条目）。
 *
 * <p>新格式：{@code points} 是<b>引用列表</b>（点名或 {@code g:组名}），点坐标与点组放在同目录
 * {@code groups.json}（{@code {"points":{...},"groups":{...}}}）。{@code count} 只支持固定值
 * （{@code "3"}）与区间（{@code "1-3"}），旧的 {@code per_point} 后缀兼容读。行为开关合并为
 * {@code behavior.tags}（{@code glowing / persistent / silent / no_ai}）。</p>
 *
 * <p>旧格式（内联 {@code points} 对象、字符串 {@code point}、{@code behavior} 里的布尔键、
 * {@code spawn_effect} 嵌套）仍可读：内联点与旧引用被记到 {@link #legacyPoint} /
 * {@link #legacyInlinePoints}，由 {@link SpawnerWorldStore} 在加载时迁移进全局点池。</p>
 */
public class Spawner {

    /** 随机实体池条目。 */
    public static final class PoolEntry {
        public String id;
        public int weight = 1;

        public static PoolEntry fromJson(JsonObject obj) {
            PoolEntry p = new PoolEntry();
            if (obj.has("id")) {
                p.id = obj.get("id").getAsString();
            }
            if (obj.has("weight")) {
                p.weight = Math.max(1, obj.get("weight").getAsInt());
            }
            return p;
        }

        public JsonObject toJson() {
            JsonObject obj = new JsonObject();
            obj.addProperty("id", id);
            obj.addProperty("weight", weight);
            return obj;
        }
    }

    /** 点位（全局点池里的一项；{@code name} 由所在 Map 的键决定）。 */
    public static final class SpawnerPoint {
        public double x;
        public double y;
        public double z;
        public double radius = 0.0;
        public boolean enabled = true;

        public static SpawnerPoint fromJson(JsonObject obj) {
            SpawnerPoint p = new SpawnerPoint();
            p.x = JsonReads.doubleOr(obj, "x", 0);
            p.y = JsonReads.doubleOr(obj, "y", 64);
            p.z = JsonReads.doubleOr(obj, "z", 0);
            p.radius = obj.has("radius") ? Math.max(0, obj.get("radius").getAsDouble()) : 0;
            p.enabled = JsonReads.boolDefaultTrue(obj, "enabled");
            return p;
        }

        public JsonObject toJson() {
            JsonObject obj = new JsonObject();
            obj.addProperty("x", x);
            obj.addProperty("y", y);
            obj.addProperty("z", z);
            obj.addProperty("radius", radius);
            obj.addProperty("enabled", enabled);
            return obj;
        }
    }

    /** 刷兵条件（不满足则不刷）。 */
    public static final class SpawnerCondition {
        public List<String> difficulty = new ArrayList<>();
        public int playerOnlineMin = 0;

        public static SpawnerCondition fromJson(JsonObject obj) {
            SpawnerCondition c = new SpawnerCondition();
            if (obj == null) {
                return c;
            }
            if (obj.has("difficulty") && obj.get("difficulty").isJsonArray()) {
                for (JsonElement el : obj.getAsJsonArray("difficulty")) {
                    if (el.isJsonPrimitive()) {
                        c.difficulty.add(el.getAsString().toLowerCase(Locale.ROOT));
                    }
                }
            }
            c.playerOnlineMin = obj.has("player_online_min") ? Math.max(0, obj.get("player_online_min").getAsInt()) : 0;
            return c;
        }

        /** 就地加载（保持对象身份，运行时指令/热载用）。 */
        public void loadFrom(JsonObject obj) {
            SpawnerCondition c = fromJson(obj);
            this.difficulty.clear();
            this.difficulty.addAll(c.difficulty);
            this.playerOnlineMin = c.playerOnlineMin;
        }

        public JsonObject toJson() {
            JsonObject obj = new JsonObject();
            JsonArray arr = new JsonArray();
            for (String d : difficulty) {
                arr.add(d);
            }
            obj.add("difficulty", arr);
            obj.addProperty("player_online_min", playerOnlineMin);
            return obj;
        }
    }

    /** 刷兵安全检测。 */
    public static final class SpawnerSafety {
        public boolean requireSolidGround = true;
        public boolean avoidLava = true;
        public boolean avoidWater = true;
        public int maxAttemptsPerEntity = 5;

        public static SpawnerSafety fromJson(JsonObject obj) {
            SpawnerSafety s = new SpawnerSafety();
            if (obj == null) {
                return s;
            }
            s.requireSolidGround = JsonReads.boolDefaultTrue(obj, "require_solid_ground");
            s.avoidLava = JsonReads.boolDefaultTrue(obj, "avoid_lava");
            s.avoidWater = JsonReads.boolDefaultTrue(obj, "avoid_water");
            s.maxAttemptsPerEntity = obj.has("max_attempts_per_entity")
                    ? Math.max(1, obj.get("max_attempts_per_entity").getAsInt()) : 5;
            return s;
        }

        /** 就地加载。 */
        public void loadFrom(JsonObject obj) {
            SpawnerSafety s = fromJson(obj);
            this.requireSolidGround = s.requireSolidGround;
            this.avoidLava = s.avoidLava;
            this.avoidWater = s.avoidWater;
            this.maxAttemptsPerEntity = s.maxAttemptsPerEntity;
        }

        public JsonObject toJson() {
            JsonObject obj = new JsonObject();
            obj.addProperty("require_solid_ground", requireSolidGround);
            obj.addProperty("avoid_lava", avoidLava);
            obj.addProperty("avoid_water", avoidWater);
            obj.addProperty("max_attempts_per_entity", maxAttemptsPerEntity);
            return obj;
        }
    }

    /** 生成后特效。 */
    public static final class SpawnerEffect {
        public String particle; // 可空
        public String sound;    // 可空

        public static SpawnerEffect fromJson(JsonObject obj) {
            SpawnerEffect e = new SpawnerEffect();
            if (obj == null) {
                return e;
            }
            if (obj.has("particle")) {
                e.particle = obj.get("particle").getAsString();
            }
            if (obj.has("sound")) {
                e.sound = obj.get("sound").getAsString();
            }
            return e;
        }

        public JsonObject toJson() {
            JsonObject obj = new JsonObject();
            if (particle != null) {
                obj.addProperty("particle", particle);
            }
            if (sound != null) {
                obj.addProperty("sound", sound);
            }
            return obj;
        }
    }

    /** 生成后行为（开关合并成 {@code tags}，旧布尔键兼容读）。 */
    public static final class SpawnerBehavior {
        public static final String TAG_GLOWING = "glowing";
        public static final String TAG_PERSISTENT = "persistent";
        public static final String TAG_SILENT = "silent";
        public static final String TAG_NO_AI = "no_ai";

        public SpawnerEffect spawnEffect = new SpawnerEffect();
        public List<String> onSpawnCommands = new ArrayList<>();
        public boolean glowing = false;
        public boolean persistent = true;
        public boolean silent = false;
        public boolean noAi = false;

        public static SpawnerBehavior fromJson(JsonObject obj) {
            SpawnerBehavior b = new SpawnerBehavior();
            if (obj == null) {
                return b;
            }
            if (obj.has("spawn_effect") && obj.get("spawn_effect").isJsonObject()) {
                b.spawnEffect = SpawnerEffect.fromJson(obj.getAsJsonObject("spawn_effect"));
            }
            // 新格式把 particle / sound 直接放在 behavior 下
            if (obj.has("particle") && obj.get("particle").isJsonPrimitive()) {
                b.spawnEffect.particle = obj.get("particle").getAsString();
            }
            if (obj.has("sound") && obj.get("sound").isJsonPrimitive()) {
                b.spawnEffect.sound = obj.get("sound").getAsString();
            }
            if (obj.has("on_spawn_commands") && obj.get("on_spawn_commands").isJsonArray()) {
                for (JsonElement el : obj.getAsJsonArray("on_spawn_commands")) {
                    if (el.isJsonPrimitive()) {
                        b.onSpawnCommands.add(el.getAsString());
                    }
                }
            }
            if (obj.has("tags") && obj.get("tags").isJsonArray()) {
                List<String> tags = new ArrayList<>();
                for (JsonElement el : obj.getAsJsonArray("tags")) {
                    if (el.isJsonPrimitive()) {
                        tags.add(el.getAsString().trim().toLowerCase(Locale.ROOT));
                    }
                }
                b.glowing = tags.contains(TAG_GLOWING);
                b.persistent = tags.contains(TAG_PERSISTENT);
                b.silent = tags.contains(TAG_SILENT);
                b.noAi = tags.contains(TAG_NO_AI);
            } else {
                b.glowing = obj.has("glowing") && obj.get("glowing").getAsBoolean();
                b.persistent = JsonReads.boolDefaultTrue(obj, "persistent");
                b.silent = obj.has("silent") && obj.get("silent").getAsBoolean();
                b.noAi = obj.has("no_ai") && obj.get("no_ai").getAsBoolean();
            }
            return b;
        }

        /** 就地加载。 */
        public void loadFrom(JsonObject obj) {
            SpawnerBehavior b = fromJson(obj);
            this.spawnEffect.particle = b.spawnEffect.particle;
            this.spawnEffect.sound = b.spawnEffect.sound;
            this.onSpawnCommands.clear();
            this.onSpawnCommands.addAll(b.onSpawnCommands);
            this.glowing = b.glowing;
            this.persistent = b.persistent;
            this.silent = b.silent;
            this.noAi = b.noAi;
        }

        public JsonObject toJson() {
            JsonObject obj = new JsonObject();
            if (spawnEffect.particle != null) {
                obj.addProperty("particle", spawnEffect.particle);
            }
            if (spawnEffect.sound != null) {
                obj.addProperty("sound", spawnEffect.sound);
            }
            JsonArray arr = new JsonArray();
            for (String c : onSpawnCommands) {
                arr.add(c);
            }
            obj.add("on_spawn_commands", arr);
            JsonArray tags = new JsonArray();
            if (glowing) {
                tags.add(TAG_GLOWING);
            }
            if (persistent) {
                tags.add(TAG_PERSISTENT);
            }
            if (silent) {
                tags.add(TAG_SILENT);
            }
            if (noAi) {
                tags.add(TAG_NO_AI);
            }
            obj.add("tags", tags);
            return obj;
        }
    }

    // ------------------------------------------------------------------
    // 字段
    // ------------------------------------------------------------------

    /** 是否启用（停用后任何入口都不刷；旧文件缺省为 true）。 */
    public boolean enabled = true;
    public String entity;               // 可空（与 entityPool 二选一）
    public List<PoolEntry> entityPool;  // 可空
    public CompoundTag nbt;             // 可空
    public String count = "1";
    /** 点位引用列表：点名 或 {@code g:组名}。 */
    public final List<String> points = new ArrayList<>();
    public final SpawnerCondition condition = new SpawnerCondition();
    public final SpawnerSafety safety = new SpawnerSafety();
    public final SpawnerBehavior behavior = new SpawnerBehavior();

    /** 旧格式：字符串引用（点名 或 {@code group:组名}）；迁移后清空。 */
    public String legacyPoint;
    /** 旧格式：内联点位表；迁移后清空。 */
    public final Map<String, SpawnerPoint> legacyInlinePoints = new LinkedHashMap<>();

    /** @return 是否读到旧格式内容（需要迁移）。 */
    public boolean hasLegacyContent() {
        return (legacyPoint != null && !legacyPoint.isBlank()) || !legacyInlinePoints.isEmpty();
    }

    public static Spawner fromJson(JsonObject obj) {
        Spawner s = new Spawner();
        s.enabled = JsonReads.boolDefaultTrue(obj, "enabled");
        if (obj.has("entity")) {
            s.entity = obj.get("entity").getAsString();
        }
        if (obj.has("entity_pool") && obj.get("entity_pool").isJsonArray()) {
            s.entityPool = new ArrayList<>();
            for (JsonElement el : obj.getAsJsonArray("entity_pool")) {
                if (el.isJsonObject()) {
                    s.entityPool.add(PoolEntry.fromJson(el.getAsJsonObject()));
                }
            }
        }
        if (obj.has("nbt") && obj.get("nbt").isJsonObject()) {
            Tag t = JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE, obj.get("nbt"));
            if (t instanceof CompoundTag c) {
                s.nbt = c;
            }
        }
        if (obj.has("count")) {
            s.count = obj.get("count").getAsString();
        }
        if (obj.has("point") && obj.get("point").isJsonPrimitive()) {
            s.legacyPoint = obj.get("point").getAsString();
        }
        if (obj.has("points")) {
            JsonElement ps = obj.get("points");
            if (ps.isJsonArray()) {
                for (JsonElement el : ps.getAsJsonArray()) {
                    if (el.isJsonPrimitive()) {
                        String ref = el.getAsString().trim();
                        if (!ref.isEmpty() && !s.points.contains(ref)) {
                            s.points.add(ref);
                        }
                    }
                }
            } else if (ps.isJsonObject()) {
                JsonObject po = ps.getAsJsonObject();
                for (Map.Entry<String, JsonElement> e : po.entrySet()) {
                    if (e.getValue().isJsonObject()) {
                        s.legacyInlinePoints.put(e.getKey(),
                                SpawnerPoint.fromJson(e.getValue().getAsJsonObject()));
                    }
                }
            }
        }
        s.condition.loadFrom(obj.has("condition") && obj.get("condition").isJsonObject()
                ? obj.getAsJsonObject("condition") : null);
        s.safety.loadFrom(obj.has("safety") && obj.get("safety").isJsonObject()
                ? obj.getAsJsonObject("safety") : null);
        s.behavior.loadFrom(obj.has("behavior") && obj.get("behavior").isJsonObject()
                ? obj.getAsJsonObject("behavior") : null);
        return s;
    }

    public JsonObject toJson() {
        JsonObject obj = new JsonObject();
        obj.addProperty("enabled", enabled);
        if (entity != null) {
            obj.addProperty("entity", entity);
        }
        if (entityPool != null) {
            JsonArray arr = new JsonArray();
            for (PoolEntry p : entityPool) {
                arr.add(p.toJson());
            }
            obj.add("entity_pool", arr);
        }
        if (nbt != null) {
            obj.add("nbt", NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE, nbt));
        }
        obj.addProperty("count", count);
        JsonArray ps = new JsonArray();
        for (String ref : points) {
            ps.add(ref);
        }
        obj.add("points", ps);
        obj.add("condition", condition.toJson());
        obj.add("safety", safety.toJson());
        obj.add("behavior", behavior.toJson());
        return obj;
    }

    // ------------------------------------------------------------------
    // count / 点位引用规范化（不依赖服务端状态，测试可直接调）
    // ------------------------------------------------------------------

    /**
     * 规范化 {@code count}：固定值 {@code "N"} 或区间 {@code "a-b"}（含旧 {@code per_point} 后缀）。
     * 非法写法返回 {@code null}（调用方回退 {@code "1"}）。
     */
    public static String normalizeCount(String raw) {
        String v = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (v.isEmpty()) {
            return "1";
        }
        boolean perPoint = v.contains("per-point") || v.contains("per_point");
        if (perPoint) {
            v = v.replace("per-point", "").replace("per_point", "").trim().replaceAll("\\s+", "");
        }
        if (v.isEmpty()) {
            return null;
        }
        String core;
        if (v.contains("-")) {
            String[] parts = v.split("-", 2);
            int a = parsePosInt(parts[0].trim());
            int b = parsePosInt(parts[1].trim());
            if (a <= 0 || b <= 0) {
                return null;
            }
            if (b < a) {
                b = a;
            }
            core = a + "-" + b;
        } else {
            int n = parsePosInt(v);
            if (n <= 0) {
                return null;
            }
            core = String.valueOf(n);
        }
        return perPoint ? core + " per_point" : core;
    }

    private static int parsePosInt(String s) {
        try {
            int n = Integer.parseInt(s);
            return n >= 1 ? n : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
