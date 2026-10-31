package com.deltanexus.system.match.worldrule;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 「世界功能开关」配置（W1-B 世界规则），落在 {@code config/deltanexus/world_rules.json}。
 *
 * <p>两层解析：</p>
 * <ol>
 *   <li>{@code default}：所有维度的默认开关（未配置的维度一律用它）；</li>
 *   <li>{@code by_dimension.<维度id>.<featureId>}：按维度覆盖（只覆盖写出的功能，其余仍回落到 default）。</li>
 * </ol>
 *
 * <p>容忍损坏：文件缺失时写出默认文件；JSON 语法/结构非法时记 warn 并整体回退默认（不整服崩）。
 * 本类只管理配置读写与纯逻辑，不直接缓存解析结果（缓存见 {@link WorldRuleService}）。</p>
 */
public final class WorldRuleConfig {

    /** 配置文件当前版本；读取时忽略不认识的字段/版本（向前兼容，非法内容回退默认）。 */
    public static final int CURRENT_VERSION = 1;

    private static final String FILE_NAME = "world_rules.json";

    private static final String COMMENT =
            "DeltaNexus 世界功能开关（W1-B）。default = 所有维度默认；by_dimension.<维度id>.<功能id> 覆盖单个维度。"
                    + "功能 id 见 WorldFeature 枚举；改完可用 /dn world set|reset 热更新，或 /reload 整表重载。";

    private static volatile WorldRuleConfig instance;

    private static final Object INSTANCE_LOCK = new Object();

    private final Path path;

    private final Map<WorldFeature, Boolean> defaults = new EnumMap<>(WorldFeature.class);

    /** 维度 id（小写化后）→ 覆盖表；空覆盖表不保留。 */
    private final Map<String, Map<WorldFeature, Boolean>> byDimension = new LinkedHashMap<>();

    public WorldRuleConfig(Path path) {
        this.path = path;
        resetToDefaults();
    }

    /** 常规配置文件路径：{@code config/deltanexus/world_rules.json}。 */
    public static Path defaultPath() {
        return ConfigPaths.standard().of(ConfigPaths.Module.ROOT, FILE_NAME);
    }

    /** 进程内单例（懒加载，供 Service/命令使用）；首次访问会读取（缺失则写默认）。 */
    public static WorldRuleConfig get() {
        WorldRuleConfig current = instance;
        if (current == null) {
            synchronized (INSTANCE_LOCK) {
                current = instance;
                if (current == null) {
                    current = new WorldRuleConfig(defaultPath());
                    current.reload();
                    instance = current;
                }
            }
        }
        return current;
    }

    public Path path() {
        return this.path;
    }

    /** 重载：先回默认，再读文件；文件缺失则写默认；任何异常都回退默认并记日志。 */
    public void reload() {
        resetToDefaults();
        try {
            if (!Files.exists(this.path)) {
                writeDefault();
                return;
            }
            JsonObject root = JsonConfigWriter.readJson(this.path);
            if (root == null) {
                DeltaNexus.LOGGER.warn("[DN] 世界规则配置读取失败，使用默认值：{}", this.path);
                return;
            }
            applyJson(root);
            DeltaNexus.LOGGER.info("[DN] 世界规则配置已加载：{}", this.path);
        } catch (Throwable t) {
            resetToDefaults();
            DeltaNexus.LOGGER.warn("[DN] 世界规则配置加载异常，已回退默认：{}（{}）", this.path, t.toString());
        }
    }

    /** 无条件写出默认配置（会覆盖文件）；失败只记日志。 */
    public void writeDefault() {
        resetToDefaults();
        try {
            JsonConfigWriter.writeJsonNow(this.path, toJson());
            DeltaNexus.LOGGER.info("[DN] 已写出默认世界规则配置：{}", this.path);
        } catch (Throwable t) {
            DeltaNexus.LOGGER.warn("[DN] 写出默认世界规则配置失败：{}（{}）", this.path, t.toString());
        }
    }

    /** 文件缺失时才写出默认配置（不覆盖已有文件）；供 commonSetup 调用。 */
    public void writeDefaultIfMissing() {
        try {
            if (Files.exists(this.path)) {
                return;
            }
        } catch (Throwable ignored) {
            // 无法判断存在性时按缺失处理
        }
        writeDefault();
    }

    /** 把内存中的当前表格写回文件（失败只记日志，不抛）。 */
    public void save() {
        try {
            JsonConfigWriter.writeJsonNow(this.path, toJson());
        } catch (Throwable t) {
            DeltaNexus.LOGGER.warn("[DN] 保存世界规则配置失败：{}（{}）", this.path, t.toString());
        }
    }

    // ---------------------------------------------------------------- 查询

    /** 某维度的最终开关：维度覆盖优先，否则 default。 */
    public boolean enabled(String dimensionId, WorldFeature feature) {
        if (feature == null) {
            return true;
        }
        if (dimensionId == null || dimensionId.isBlank()) {
            return defaultOf(feature);
        }
        Map<WorldFeature, Boolean> overrides = this.byDimension.get(normalize(dimensionId));
        if (overrides != null) {
            Boolean value = overrides.get(feature);
            if (value != null) {
                return value;
            }
        }
        return defaultOf(feature);
    }

    /** default 表的值（未显式设置时为 true，即默认全开）。 */
    public boolean defaultOf(WorldFeature feature) {
        if (feature == null) {
            return true;
        }
        return this.defaults.getOrDefault(feature, Boolean.TRUE);
    }

    /** 维度覆盖值；无覆盖返回 null（区别于「显式设成 false」）。 */
    public Boolean dimensionOverride(String dimensionId, WorldFeature feature) {
        if (dimensionId == null || dimensionId.isBlank() || feature == null) {
            return null;
        }
        Map<WorldFeature, Boolean> overrides = this.byDimension.get(normalize(dimensionId));
        return overrides == null ? null : overrides.get(feature);
    }

    /** 某维度最终的完整解析结果（只读快照），供 Service 缓存。 */
    public Map<WorldFeature, Boolean> resolved(String dimensionId) {
        Map<WorldFeature, Boolean> result = new EnumMap<>(WorldFeature.class);
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            result.put(feature, enabled(dimensionId, feature));
        }
        return Collections.unmodifiableMap(result);
    }

    /** 出现过覆盖的维度 id（小写，可能尚未在服务器上加载）。 */
    public Set<String> dimensionIds() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(this.byDimension.keySet()));
    }

    // ---------------------------------------------------------------- 修改

    public void setDefault(WorldFeature feature, boolean value) {
        if (feature == null) {
            return;
        }
        this.defaults.put(feature, value);
    }

    /** 写入单维度覆盖（不存在则创建）。 */
    public void setDimension(String dimensionId, WorldFeature feature, boolean value) {
        if (dimensionId == null || dimensionId.isBlank() || feature == null) {
            return;
        }
        this.byDimension.computeIfAbsent(normalize(dimensionId), key -> new EnumMap<>(WorldFeature.class))
                .put(feature, value);
    }

    /** 清除某维度的全部覆盖；返回是否真的移除了内容。 */
    public boolean clearDimension(String dimensionId) {
        if (dimensionId == null || dimensionId.isBlank()) {
            return false;
        }
        return this.byDimension.remove(normalize(dimensionId)) != null;
    }

    // ---------------------------------------------------------------- JSON

    /** 全量重置为「默认全开、无维度覆盖」。 */
    public void resetToDefaults() {
        this.defaults.clear();
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            this.defaults.put(feature, Boolean.TRUE);
        }
        this.byDimension.clear();
    }

    /** 从 JSON 应用（先重置；未知 key/非法类型逐项跳过，不抛）。 */
    public void applyJson(JsonObject root) {
        resetToDefaults();
        if (root == null) {
            return;
        }
        JsonObject defaultsJson = asObject(root.get("default"));
        if (defaultsJson != null) {
            for (Map.Entry<String, JsonElement> entry : defaultsJson.entrySet()) {
                WorldFeature feature = WorldFeature.byId(entry.getKey());
                Boolean value = asBoolean(entry.getValue());
                if (feature != null && value != null) {
                    this.defaults.put(feature, value);
                }
            }
        }
        JsonObject dimensionsJson = asObject(root.get("by_dimension"));
        if (dimensionsJson != null) {
            for (Map.Entry<String, JsonElement> dimensionEntry : dimensionsJson.entrySet()) {
                String dimensionId = normalize(dimensionEntry.getKey());
                JsonObject rulesJson = asObject(dimensionEntry.getValue());
                if (dimensionId.isEmpty() || rulesJson == null) {
                    continue;
                }
                Map<WorldFeature, Boolean> rules = new EnumMap<>(WorldFeature.class);
                for (Map.Entry<String, JsonElement> ruleEntry : rulesJson.entrySet()) {
                    WorldFeature feature = WorldFeature.byId(ruleEntry.getKey());
                    Boolean value = asBoolean(ruleEntry.getValue());
                    if (feature != null && value != null) {
                        rules.put(feature, value);
                    }
                }
                if (!rules.isEmpty()) {
                    this.byDimension.put(dimensionId, rules);
                }
            }
        }
    }

    /** 当前内存表格 → JSON（写文件用；顺序稳定便于人工编辑）。 */
    public JsonObject toJson() {
        JsonObject root = new JsonObject();
        root.addProperty("_comment", COMMENT);
        root.addProperty("version", CURRENT_VERSION);
        JsonObject defaultsJson = new JsonObject();
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            defaultsJson.addProperty(feature.id(), defaultOf(feature));
        }
        root.add("default", defaultsJson);
        JsonObject dimensionsJson = new JsonObject();
        for (Map.Entry<String, Map<WorldFeature, Boolean>> dimensionEntry : this.byDimension.entrySet()) {
            JsonObject rulesJson = new JsonObject();
            for (WorldFeature feature : WorldFeature.valuesCopy()) {
                Boolean value = dimensionEntry.getValue().get(feature);
                if (value != null) {
                    rulesJson.addProperty(feature.id(), value);
                }
            }
            dimensionsJson.add(dimensionEntry.getKey(), rulesJson);
        }
        root.add("by_dimension", dimensionsJson);
        return root;
    }

    // ---------------------------------------------------------------- 内部

    /** 维度 id 归一化：trim + 小写（MC 的 ResourceLocation 维度 id 本身即小写）。 */
    private static String normalize(String dimensionId) {
        return dimensionId == null ? "" : dimensionId.trim().toLowerCase(Locale.ROOT);
    }

    private static JsonObject asObject(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static Boolean asBoolean(JsonElement element) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            return null;
        }
        return element.getAsBoolean();
    }
}
