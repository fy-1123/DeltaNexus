package com.deltanexus.system.loot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;

/**
 * 战利品配置（0.6.0Beta W12，v4：「只服务绑定方块」）。
 *
 * <p>文件：{@code config/deltanexus/loot/tables.json}（{@link ConfigPaths.Module#LOOT}），
 * 结构：</p>
 * <pre>{@code
 * {"version":4,
 *  "tables":{"example":{"loot_list":[{"type":"collection", ...}]}}}
 * }</pre>
 *
 * <p><b>v4 与 v3 的差异</b>：删除了全部触发语义 ——</p>
 * <ul>
 *   <li>顶层 {@code by_trigger} 不再读取也不再写回（旧文件里存在时只记一条 warn + 计数）；</li>
 *   <li>表级 {@code auto_loot} / {@code break_and_respawn} / {@code global} /
 *       {@code loot_conditions} / {@code triggers_default} 全部不再读取也不再写回；</li>
 *   <li>战利品只通过世界存档绑定（{@link LootBinding}）服务「被绑定的方块」。</li>
 * </ul>
 *
 * <p><b>容错策略</b>：未知字段读时忽略、写回保留未识别的<b>顶层键</b>；坏表隔离（跳过并 warn，
 * 其余表照常装载）；坏文件备份为 {@code tables.json.broken-<时间戳>} 后写默认；
 * 嵌套深度 / 条目数量上限见 {@link LootCollection} / {@link LootTable}。</p>
 *
 * <p><b>迁移</b>：v1/v2/v3 读入内存时转 v4（{@code entries → loot_list}、
 * table 级 {@code rolls} 包一层集合、丢弃全部触发字段），首次写盘即 {@code version:4}。</p>
 *
 * <p>线程模型：{@code volatile} 快照 + {@code LOCK} 串行化装载 / 写盘，读方法无锁。</p>
 */
public final class LootConfig {

    /** 配置文件名。 */
    public static final String FILE_NAME = "tables.json";

    /** 当前配置版本。 */
    public static final int VERSION = 4;

    /** 坏文件备份后缀。 */
    public static final String BROKEN_SUFFIX = ".broken-";

    private static final Object LOCK = new Object();

    /** 兼容契约写法的单例（业务方法均为静态）。 */
    private static final LootConfig INSTANCE = new LootConfig();

    private static volatile Map<String, LootTable> tables = Map.of();

    /** 未识别的顶层键（写回时保留）。 */
    private static volatile JsonObject extraRoot = new JsonObject();

    /** 上次装载时被忽略的 {@code by_trigger} 映射条目数（测试 / 诊断用）。 */
    private static volatile int legacyTriggerMappings = 0;

    /** 上次装载时的文件版本（测试 / 诊断用；新文件与损坏重建都记为 {@link #VERSION}）。 */
    private static volatile int loadedVersion = VERSION;

    private static volatile Path source = safeStandardPath();

    private LootConfig() {
    }

    /**
     * @return 单例（兼容契约写法 {@code LootConfig.get().reload()}；业务方法均为静态）
     */
    public static LootConfig get() {
        return INSTANCE;
    }

    /**
     * @return 标准配置路径 {@code config/deltanexus/loot/tables.json}
     */
    public static Path standardPath() {
        return ConfigPaths.standard().dir(ConfigPaths.Module.LOOT).resolve(FILE_NAME);
    }

    private static Path safeStandardPath() {
        try {
            return standardPath();
        } catch (RuntimeException e) {
            return Path.of("config", "deltanexus", "loot", FILE_NAME);
        }
    }

    /**
     * @return 当前使用的配置文件路径
     */
    public static Path source() {
        return source;
    }

    /**
     * 从指定路径装载（测试注入用；{@code null} → 标准路径）。
     *
     * @param file 配置文件
     */
    public static void load(Path file) {
        synchronized (LOCK) {
            source = file == null ? safeStandardPath() : file;
            reloadLocked();
        }
    }

    /**
     * 重新装载当前文件（存在则读，缺失 / 损坏则写默认）。
     */
    public static void reload() {
        synchronized (LOCK) {
            reloadLocked();
        }
    }

    /**
     * 配置文件不存在时写出默认内容（已存在则什么也不做）。
     */
    public static void writeDefaultIfMissing() {
        synchronized (LOCK) {
            Path file = source;
            if (file != null && Files.exists(file)) {
                return;
            }
            writeDefaultLocked();
        }
    }

    /**
     * @return 全部表（只读快照，按 key 排序）
     */
    public static Map<String, LootTable> tables() {
        return tables;
    }

    /**
     * @param id 表 id
     * @return 表；不存在 / 空白返回 {@code null}
     */
    public static LootTable table(String id) {
        if (id == null) {
            return null;
        }
        String key = id.trim();
        return key.isEmpty() ? null : tables.get(key);
    }

    /**
     * @return 上次装载时被忽略的 {@code by_trigger} 映射条目数（v3 → v4 迁移诊断用）
     */
    public static int legacyTriggerMappings() {
        return legacyTriggerMappings;
    }

    /**
     * @return 上次装载的文件版本号（新文件 / 损坏重建记为 {@link #VERSION}）
     */
    public static int loadedVersion() {
        return loadedVersion;
    }

    /**
     * @return 默认配置 JSON（version 4 + 一张示例表，不含任何触发字段）
     */
    public static JsonObject defaultJson() {
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        JsonObject tableObjects = new JsonObject();
        tableObjects.add("example", LootTable.explicitExampleTableJson());
        root.add("tables", tableObjects);
        return root;
    }

    /**
     * 清空内存状态（测试用，不写盘）。
     */
    public static void clearForTests() {
        synchronized (LOCK) {
            tables = Map.of();
            extraRoot = new JsonObject();
            legacyTriggerMappings = 0;
            loadedVersion = VERSION;
            source = safeStandardPath();
        }
    }

    // ------------------------------------------------------------------
    // 装载
    // ------------------------------------------------------------------

    private static void reloadLocked() {
        Path file = source;
        JsonObject root = file == null ? null : JsonConfigWriter.readJson(file);
        if (root == null && file != null && Files.exists(file)) {
            DeltaNexus.LOGGER.warn("[DN] 战利品配置损坏，已备份并重建默认：{}", file);
            backupBroken(file);
            writeDefaultLocked();
            root = JsonConfigWriter.readJson(file);
            loadedVersion = VERSION;
        } else if (root == null) {
            writeDefaultLocked();
            root = JsonConfigWriter.readJson(file);
            loadedVersion = VERSION;
        }
        if (root == null) {
            apply(null);
            return;
        }
        int version = LootJson.intOr(root, "version", 1);
        loadedVersion = version;
        apply(root);
        if (version < VERSION) {
            DeltaNexus.LOGGER.info("[DN] 战利品配置从 v{} 迁移到 v{}（触发字段已删除）：{}",
                    version, VERSION, file);
            writeRootLocked();
            loadedVersion = VERSION;
        }
    }

    private static void apply(JsonObject root) {
        Map<String, LootTable> loaded = new LinkedHashMap<>();
        JsonObject extra = new JsonObject();
        int ignoredTriggers = 0;
        if (root != null) {
            JsonObject tableObjects = LootJson.obj(root, "tables");
            if (tableObjects != null) {
                for (Map.Entry<String, JsonElement> entry : tableObjects.entrySet()) {
                    String key = entry.getKey();
                    JsonElement value = entry.getValue();
                    if (key == null || value == null || !value.isJsonObject()) {
                        DeltaNexus.LOGGER.warn("[DN] 战利品表 {} 不是对象，已跳过", key);
                        continue;
                    }
                    LootTable table;
                    try {
                        table = LootTable.fromJson(value.getAsJsonObject(), key);
                    } catch (RuntimeException e) {
                        DeltaNexus.LOGGER.warn("[DN] 战利品表 {} 解析失败，已跳过：{}", key,
                                e.toString());
                        continue;
                    }
                    if (table == null) {
                        DeltaNexus.LOGGER.warn("[DN] 战利品表 {} 非法，已跳过", key);
                        continue;
                    }
                    loaded.put(key, table);
                }
            }
            // v3 遗留：by_trigger 只统计不复用（W12 起触发语义整体删除）
            JsonObject byTrigger = LootJson.obj(root, "by_trigger");
            if (byTrigger != null) {
                ignoredTriggers = byTrigger.size();
                DeltaNexus.LOGGER.warn("[DN] 战利品配置里的 by_trigger（{} 个触发）已废弃，"
                        + "触发语义被忽略；战利品只服务绑定方块", ignoredTriggers);
            }
            for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                String key = entry.getKey();
                if ("version".equals(key) || "tables".equals(key) || "by_trigger".equals(key)) {
                    continue;
                }
                extra.add(key, entry.getValue());
            }
        }
        tables = Collections.unmodifiableMap(loaded);
        extraRoot = extra;
        legacyTriggerMappings = ignoredTriggers;
    }

    private static void writeDefaultLocked() {
        Path file = source;
        if (file == null) {
            return;
        }
        if (writeJson(file, defaultJson())) {
            DeltaNexus.LOGGER.info("[DN] 已写出战利品默认配置：{}", file);
        }
    }

    private static void writeRootLocked() {
        Path file = source;
        if (file == null) {
            return;
        }
        JsonObject root = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : extraRoot.entrySet()) {
            root.add(entry.getKey(), entry.getValue());
        }
        root.addProperty("version", VERSION);
        JsonObject tableObjects = new JsonObject();
        for (Map.Entry<String, LootTable> entry : tables.entrySet()) {
            tableObjects.add(entry.getKey(), entry.getValue().toJson());
        }
        root.add("tables", tableObjects);
        writeJson(file, root);
    }

    private static boolean writeJson(Path file, JsonObject json) {
        if (file == null || json == null) {
            return false;
        }
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            JsonConfigWriter.writeJsonNow(file, json);
            // JsonConfigWriter 吞 IOException，必须回读校验
            JsonObject written = JsonConfigWriter.readJson(file);
            if (written == null) {
                DeltaNexus.LOGGER.warn("[DN] 战利品配置写盘后回读失败：{}", file);
                return false;
            }
            return true;
        } catch (IOException | RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 无法写出战利品配置 {}：{}", file, e.toString());
            return false;
        }
    }

    private static void backupBroken(Path file) {
        try {
            Path target = file.resolveSibling(FILE_NAME + BROKEN_SUFFIX
                    + System.currentTimeMillis());
            Files.copy(file, target);
            DeltaNexus.LOGGER.warn("[DN] 战利品配置已备份为：{}", target);
        } catch (IOException | RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 备份战利品配置失败：{}", e.toString());
        }
    }

    /**
     * @return 全部表 id（按字典序，便于命令展示）
     */
    public static List<String> tableIds() {
        Set<String> ids = new LinkedHashSet<>(tables.keySet());
        List<String> sorted = new ArrayList<>(ids);
        sorted.sort(String::compareTo);
        return List.copyOf(sorted);
    }
}
