package com.deltanexus.system.bullet;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 弹匣 / 子弹包含关系配置（W7「管理员可配置子弹 ID 与弹夹的包含关系」）。
 *
 * <p>配置文件：{@code config/deltanexus/ballistic/magazines.json}（与子弹分级同目录）。</p>
 *
 * <pre>{@code
 * {
 *   "version": 1,
 *   "default_allow": true,
 *   "magazines": [
 *     {
 *       "id": "tacz:attachment",
 *       "capacity": 30,
 *       "ammo_ids": ["tacz:ammo", "tacz:ammo_762"],
 *       "ammo_tags": []
 *     }
 *   ]
 * }
 * }</pre>
 *
 * <p>语义（按「弹匣 → 可装子弹」方向存储，同时支持「子弹 → 可装弹匣」的查询）：</p>
 * <ul>
 *   <li>{@code id}：弹匣/枪械 id（TACZ 弹匣配件物品 id 或枪械物品 id，取物品注册名）；</li>
 *   <li>{@code ammo_ids}/{@code ammo_tags}：该弹匣接受的弹药物品 id / 标签；两者都为空 = 不限制；</li>
 *   <li>{@code capacity}：可选的弹匣容量覆盖（{@code > 0} 生效，用于压过 TACZ 配件数据；缺省不覆盖）；</li>
 *   <li>{@code default_allow}：没有任何规则命中时是否放行（默认 {@code true}，即完全交给 TACZ 原有兼容性）。</li>
 * </ul>
 *
 * <p>若配置为空（无 {@code magazines} 条目），系统完全不干预装填兼容性，只做等级记录。</p>
 *
 * <p>容错：JSON 缺失/损坏 → 全放行（不阻断玩家装填）；配置热重载；纯逻辑可 GameTest。</p>
 */
public final class MagazineConfig {

    /** 弹匣配置文件。 */
    public static final String MAGAZINES_FILE = "magazines.json";

    /** 缺省：无规则命中时放行。 */
    public static final boolean DEFAULT_ALLOW = true;

    private static final Gson PRETTY_GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private static final Object LOCK = new Object();
    private static volatile MagazineConfig instance;

    private final Path sourceDir;
    private final boolean defaultAllow;
    private final Map<String, MagazineRule> byMagazine;

    private MagazineConfig(Path sourceDir, boolean defaultAllow, Map<String, MagazineRule> byMagazine) {
        this.sourceDir = sourceDir;
        this.defaultAllow = defaultAllow;
        this.byMagazine = Collections.unmodifiableMap(byMagazine);
    }

    // ------------------------------------------------------------------
    // 装载 / 路径
    // ------------------------------------------------------------------

    /** 标准目录：{@code config/deltanexus/ballistic/}。 */
    public static Path standardDir() {
        return ConfigPaths.standard().dir(ConfigPaths.Module.BALLISTIC);
    }

    /** 当前快照（懒加载并补写默认文件）。 */
    public static MagazineConfig get() {
        MagazineConfig current = instance;
        if (current != null) {
            return current;
        }
        synchronized (LOCK) {
            if (instance == null) {
                instance = loadLocked(standardDir(), true);
            }
            return instance;
        }
    }

    /** 从指定目录装载（测试用，不写默认文件）。 */
    public static MagazineConfig load(Path baseDir) {
        return loadLocked(baseDir == null ? standardDir() : baseDir, false);
    }

    /** 从标准目录热重载。 */
    public static MagazineConfig reload() {
        return loadLocked(standardDir(), false);
    }

    private static MagazineConfig loadLocked(Path baseDir, boolean writeDefault) {
        Path dir = baseDir == null ? standardDir() : baseDir;
        synchronized (LOCK) {
            try {
                if (writeDefault) {
                    writeDefaultIfMissing(dir);
                }
                JsonObject json = JsonConfigWriter.readJson(dir.resolve(MAGAZINES_FILE));
                MagazineConfig loaded = parse(dir, json);
                instance = loaded;
                return loaded;
            } catch (RuntimeException e) {
                DeltaNexus.LOGGER.warn("[DN] 弹匣包含关系配置装载失败，按全放行处理：{}", e.toString());
                MagazineConfig fallback = new MagazineConfig(dir, DEFAULT_ALLOW, Map.of());
                instance = fallback;
                return fallback;
            }
        }
    }

    static MagazineConfig parse(Path dir, JsonObject json) {
        if (json == null) {
            return new MagazineConfig(dir, DEFAULT_ALLOW, Map.of());
        }
        boolean defaultAllow = BulletTier.boolOr(json, "default_allow", DEFAULT_ALLOW);
        Map<String, MagazineRule> rules = new LinkedHashMap<>();
        if (json.has("magazines") && json.get("magazines").isJsonArray()) {
            for (JsonElement element : json.getAsJsonArray("magazines")) {
                if (element == null || !element.isJsonObject()) {
                    continue;
                }
                MagazineRule rule = MagazineRule.fromJson(element.getAsJsonObject());
                if (rule != null && !rule.id().isBlank()) {
                    rules.put(rule.id().toLowerCase(java.util.Locale.ROOT), rule);
                }
            }
        }
        return new MagazineConfig(dir, defaultAllow, rules);
    }

    /** 标准目录下补齐 {@code magazines.json}（已存在则跳过；空规则 = 不干预兼容性）。 */
    public static void writeDefaultIfMissing() {
        writeDefaultIfMissing(standardDir());
    }

    /** 在指定目录补齐 {@code magazines.json}。 */
    public static void writeDefaultIfMissing(Path baseDir) {
        Path dir = baseDir == null ? standardDir() : baseDir;
        Path file = dir.resolve(MAGAZINES_FILE);
        if (Files.exists(file)) {
            return;
        }
        try {
            Files.createDirectories(dir);
            Files.writeString(file, PRETTY_GSON.toJson(defaultJson()) + System.lineSeparator(),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 弹匣默认配置写入失败 {}：{}", file, e.toString());
        }
    }

    /** 默认配置内容（空规则表，示例写在 {@code _comment}）。 */
    public static JsonObject defaultJson() {
        JsonObject json = new JsonObject();
        json.addProperty("version", 1);
        json.addProperty("default_allow", DEFAULT_ALLOW);
        json.addProperty("_comment",
                "magazines[].id = 弹匣/枪械物品 id；ammo_ids/ammo_tags 为空表示不限制；capacity>0 时覆盖 TACZ 弹匣容量；"
                        + "default_allow=false 时未命中规则的组合一律禁止装填。");
        json.add("magazines", new JsonArray());
        return json;
    }

    // ------------------------------------------------------------------
    // 管理员编辑（W7 模块四 · 需求 ⑨：子弹 id 与弹匣包含关系可配）
    // ------------------------------------------------------------------

    /**
     * 新增 / 覆盖一条弹匣规则并立即写盘（{@code /dn bullet magazine ...} 使用）。
     *
     * @param magazineId 弹匣/枪械物品 id（大小写不敏感）
     * @param capacity   容量覆盖（≤0 = 不覆盖）
     * @param ammoIds    允许的弹药 id 列表（空 = 不按 id 限制）
     * @param ammoTags   允许的弹药标签列表（空 = 不按标签限制）
     * @return 写盘是否成功（内存修改即使写盘失败也生效）
     */
    public static boolean setRule(String magazineId, int capacity,
                                  List<String> ammoIds, List<String> ammoTags) {
        if (magazineId == null || magazineId.isBlank()) {
            return false;
        }
        synchronized (LOCK) {
            MagazineConfig current = get();
            Map<String, MagazineRule> rules = new LinkedHashMap<>(current.byMagazine);
            String key = magazineId.toLowerCase(java.util.Locale.ROOT);
            rules.put(key, new MagazineRule(key, capacity,
                    ammoIds == null ? List.of() : List.copyOf(ammoIds),
                    ammoTags == null ? List.of() : List.copyOf(ammoTags)));
            instance = new MagazineConfig(current.sourceDir, current.defaultAllow, rules);
            return saveLocked(instance);
        }
    }

    /**
     * 删除一条弹匣规则并立即写盘。
     *
     * @param magazineId 弹匣/枪械物品 id
     * @return 是否存在并成功写盘
     */
    public static boolean removeRule(String magazineId) {
        if (magazineId == null || magazineId.isBlank()) {
            return false;
        }
        synchronized (LOCK) {
            MagazineConfig current = get();
            String key = magazineId.toLowerCase(java.util.Locale.ROOT);
            if (!current.byMagazine.containsKey(key)) {
                return false;
            }
            Map<String, MagazineRule> rules = new LinkedHashMap<>(current.byMagazine);
            rules.remove(key);
            instance = new MagazineConfig(current.sourceDir, current.defaultAllow, rules);
            return saveLocked(instance);
        }
    }

    /** 把当前快照写回磁盘（展开格式）。 */
    public static boolean save() {
        synchronized (LOCK) {
            return saveLocked(get());
        }
    }

    private static boolean saveLocked(MagazineConfig config) {
        try {
            Path dir = config.sourceDir;
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(MAGAZINES_FILE),
                    PRETTY_GSON.toJson(config.toJson()) + System.lineSeparator(),
                    StandardCharsets.UTF_8);
            return true;
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 弹匣包含关系配置写入失败：{}", e.toString());
            return false;
        }
    }

    /** 当前快照的 JSON 表示（与 {@link #parse} 互逆）。 */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("version", 1);
        json.addProperty("default_allow", defaultAllow);
        JsonArray array = new JsonArray();
        for (MagazineRule rule : byMagazine.values()) {
            array.add(rule.toJson());
        }
        json.add("magazines", array);
        return json;
    }

    /** 测试用：清空缓存。 */
    public static void clearForTests() {
        synchronized (LOCK) {
            instance = null;
        }
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /** 配置来源目录。 */
    public Path sourceDir() {
        return sourceDir;
    }

    /** 无规则命中时是否放行。 */
    public boolean defaultAllow() {
        return defaultAllow;
    }

    /** 全部弹匣规则（不可变，按配置顺序）。 */
    public List<MagazineRule> rules() {
        return List.copyOf(byMagazine.values());
    }

    /** 按 id 取规则（大小写不敏感；无 → 空）。 */
    public MagazineRule rule(String id) {
        if (id == null) {
            return null;
        }
        return byMagazine.get(id.toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * 某弹匣/枪械是否接受某弹药。
     *
     * <p>没有命中任何规则时返回 {@link #defaultAllow()}；规则接受列表为空 → 接受一切。</p>
     *
     * @param magazineId  弹匣/枪械 id
     * @param ammoId      弹药 id
     * @param ammoTags    弹药标签（去掉 {@code #} 前缀），可为 {@code null}
     * @return 是否允许装填
     */
    public boolean accepts(String magazineId, String ammoId, Set<String> ammoTags) {
        MagazineRule rule = rule(magazineId);
        if (rule == null) {
            return defaultAllow;
        }
        return rule.accepts(ammoId, ammoTags);
    }

    /**
     * 查询弹匣容量覆盖。
     *
     * @param magazineId 弹匣/枪械 id
     * @return 覆盖容量（{@code > 0}）；无覆盖 → -1
     */
    public int capacityOf(String magazineId) {
        MagazineRule rule = rule(magazineId);
        return rule == null ? -1 : rule.capacity();
    }

    /**
     * 反向查询：某弹药可装入哪些弹匣（供指令/调试与 Web 展示）。
     *
     * @param ammoId   弹药 id
     * @param ammoTags 弹药标签，可为 {@code null}
     * @return 命中的弹匣规则列表（不可变）
     */
    public List<MagazineRule> magazinesFor(String ammoId, Set<String> ammoTags) {
        List<MagazineRule> result = new ArrayList<>();
        for (MagazineRule rule : byMagazine.values()) {
            if (rule.accepts(ammoId, ammoTags)) {
                result.add(rule);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * 单条弹匣规则。
     *
     * @param id       弹匣/枪械 id
     * @param capacity 容量覆盖（{@code <= 0} = 不覆盖）
     * @param ammoIds  允许的弹药 id（空 = 不限制）
     * @param ammoTags 允许的弹药标签（空 = 不限制）
     */
    public record MagazineRule(String id, int capacity, List<String> ammoIds, List<String> ammoTags) {

        public MagazineRule {
            id = id == null ? "" : id.trim();
            capacity = capacity <= 0 ? -1 : capacity;
            ammoIds = ammoIds == null ? List.of() : List.copyOf(ammoIds);
            ammoTags = ammoTags == null ? List.of() : List.copyOf(ammoTags);
        }

        /** 解析单条规则（缺 id → {@code null}）。 */
        public static MagazineRule fromJson(JsonObject json) {
            if (json == null) {
                return null;
            }
            String id = BulletTier.strOr(json, "id", "");
            if (id.isBlank()) {
                return null;
            }
            return new MagazineRule(id,
                    BulletTier.intOr(json, "capacity", -1),
                    BulletTier.stringList(json, "ammo_ids"),
                    BulletTier.stringList(json, "ammo_tags"));
        }

        /** 该规则是否接受某弹药（空接受列表 = 接受一切）。 */
        public boolean accepts(String ammoId, Set<String> ammoTags) {
            if (ammoIds.isEmpty() && ammoTags.isEmpty()) {
                return true;
            }
            if (ammoId != null) {
                for (String candidate : ammoIds) {
                    if (candidate.equalsIgnoreCase(ammoId)) {
                        return true;
                    }
                }
            }
            if (ammoTags != null) {
                for (String tag : ammoTags) {
                    for (String candidate : this.ammoTags) {
                        if (candidate.equalsIgnoreCase(tag)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        /** 序列化。 */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("id", id);
            if (capacity > 0) {
                json.addProperty("capacity", capacity);
            }
            JsonArray ids = new JsonArray();
            for (String ammoId : ammoIds) {
                ids.add(ammoId);
            }
            json.add("ammo_ids", ids);
            JsonArray tags = new JsonArray();
            for (String tag : ammoTags) {
                tags.add(tag);
            }
            json.add("ammo_tags", tags);
            return json;
        }
    }
}
