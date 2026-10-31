package com.deltanexus.system.extract;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * 撤离点配置（0.6.0Beta W3-A，对应方案 §5.1）。
 *
 * <p>文件：{@code config/deltanexus/extract/points.json}，结构为
 * {@code { "version": 1, "points": { "<id>": {...} } }}。</p>
 *
 * <p>线程模型：整份配置以「不可变快照」形式放在 {@code volatile} 静态字段里；
 * 装载在 {@code synchronized} 块内整体替换，读方永不加锁、永不看到半成品。
 * 解析容错：坏点跳过并 warn，{@code version} 字段忽略，任何异常都不外抛。</p>
 */
public final class ExtractConfig {

    /** 配置文件名。 */
    public static final String FILE_NAME = "points.json";

    /** 当前配置版本（仅写入默认文件时使用，读取时忽略）。 */
    public static final int DEFAULT_VERSION = 1;

    private static volatile ExtractConfig instance;

    private final Path source;
    private final Map<String, ExtractPoint> points;

    private ExtractConfig(Path source, Map<String, ExtractPoint> points) {
        this.source = source;
        this.points = points;
    }

    /** @return 生产环境路径 {@code config/deltanexus/extract/points.json}。 */
    public static Path standardPath() {
        return ConfigPaths.standard().of(ConfigPaths.Module.EXTRACT, FILE_NAME);
    }

    /**
     * 取当前快照；首次访问时懒加载标准路径（文件缺失会先写出默认文件）。
     *
     * @return 配置快照（永不 null）
     */
    public static ExtractConfig get() {
        ExtractConfig current = instance;
        if (current == null) {
            synchronized (ExtractConfig.class) {
                current = instance;
                if (current == null) {
                    current = load(standardPath(), true);
                    instance = current;
                }
            }
        }
        return current;
    }

    /** @return 本快照的来源文件（可能为 null，例如测试清空后）。 */
    public Path source() {
        return source;
    }

    /** @return 全部撤离点（按 id 字典序、不可变，可为空）。 */
    public static Map<String, ExtractPoint> points() {
        return get().points;
    }

    /**
     * 按 id 查撤离点。
     *
     * @param id 撤离点 id（可为 null / 空白）
     * @return 对应撤离点；不存在返回 {@code null}
     */
    public static ExtractPoint byId(String id) {
        if (id == null) {
            return null;
        }
        String trimmed = id.trim();
        return trimmed.isEmpty() ? null : points().get(trimmed);
    }

    /** @return 重新从标准路径装载。 */
    public static ExtractConfig reload() {
        return reload(standardPath());
    }

    /**
     * 重新从指定路径装载（供管理命令写回后刷新、测试注入临时目录）。
     *
     * @param file 文件路径（null 回落标准路径）
     * @return 新快照
     */
    public static ExtractConfig reload(Path file) {
        synchronized (ExtractConfig.class) {
            instance = load(file, false);
            return instance;
        }
    }

    /**
     * 从指定路径装载（容错；文件缺失得到空表，不写默认文件）。
     *
     * @param file 文件路径（null 回落标准路径）
     * @return 新快照（同时成为当前快照）
     */
    public static ExtractConfig load(Path file) {
        synchronized (ExtractConfig.class) {
            instance = load(file, false);
            return instance;
        }
    }

    private static ExtractConfig load(Path file, boolean writeDefault) {
        Path target = file == null ? standardPath() : file;
        if (writeDefault) {
            writeDefaultIfMissing(target);
        }
        JsonObject root = JsonConfigWriter.readJson(target);
        Map<String, ExtractPoint> loaded = new TreeMap<>();
        if (root != null) {
            JsonObject pointsJson = objOr(root, "points");
            if (pointsJson != null) {
                for (Map.Entry<String, JsonElement> entry : pointsJson.entrySet()) {
                    String key = entry.getKey();
                    JsonElement value = entry.getValue();
                    if (value == null || !value.isJsonObject()) {
                        DeltaNexus.LOGGER.warn("[DN] 撤离点 {} 不是 JSON 对象，已跳过", key);
                        continue;
                    }
                    ExtractPoint point = ExtractPoint.fromJson(key, value.getAsJsonObject());
                    if (point == null) {
                        continue; // ExtractPoint 内部已 warn
                    }
                    if (loaded.put(point.id(), point) != null) {
                        DeltaNexus.LOGGER.warn("[DN] 撤离点 id 重复，后者覆盖：{}", point.id());
                    }
                }
            }
        } else if (Files.exists(target)) {
            DeltaNexus.LOGGER.warn("[DN] 撤离点配置无法解析，按空配置处理：{}", target);
        }
        Map<String, ExtractPoint> immutable = Collections.unmodifiableMap(new TreeMap<>(loaded));
        return new ExtractConfig(target, immutable);
    }

    /** 标准路径缺失时写出默认文件（已存在直接返回）。 */
    public static void writeDefaultIfMissing() {
        writeDefaultIfMissing(standardPath());
    }

    /**
     * 指定路径缺失时写出默认文件（已存在直接返回）。
     *
     * @param file 文件路径（null 回落标准路径）
     */
    public static void writeDefaultIfMissing(Path file) {
        Path target = file == null ? standardPath() : file;
        if (Files.exists(target)) {
            return;
        }
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            JsonConfigWriter.writeJsonNow(target, defaultJson());
            DeltaNexus.LOGGER.info("[DN] 已生成撤离点默认配置：{}", target);
        } catch (IOException | RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 无法写出撤离点默认配置 {}：{}", target, e.toString());
        }
    }

    /**
     * @return §5.1 形状的默认配置 JSON（含一个 {@code example} 点：box 形状、{@code enabled=false}）
     */
    public static JsonObject defaultJson() {
        JsonObject root = new JsonObject();
        root.addProperty("version", DEFAULT_VERSION);
        JsonObject pointsJson = new JsonObject();
        JsonObject example = ExtractPoint.defaultJson("example");
        example.addProperty("enabled", false);
        pointsJson.add("example", example);
        root.add("points", pointsJson);
        return root;
    }

    /** 清空当前快照（测试用，避免跨用例污染；之后 {@link #get()} 返回空表而不读盘）。 */
    public static void clearForTests() {
        synchronized (ExtractConfig.class) {
            instance = new ExtractConfig(null, Collections.emptyMap());
        }
    }

    // ------------------------------------------------------------------
    // JSON 容错工具
    // ------------------------------------------------------------------

    private static JsonObject objOr(JsonObject json, String key) {
        if (json == null) {
            return null;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonObject()) {
                return element.getAsJsonObject();
            }
        } catch (RuntimeException ignored) {
            // 容错：坏类型按缺失处理
        }
        return null;
    }
}
