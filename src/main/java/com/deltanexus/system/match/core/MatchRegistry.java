package com.deltanexus.system.match.core;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * 摸金战局注册表（0.6.0Beta W2-A）：战局定义的唯一装载入口。
 *
 * <p>负责三件事：</p>
 * <ol>
 *   <li><b>装载</b>：扫描 {@code config/deltanexus/match/raids/*.json}，解析为 {@link RaidDefinition}；</li>
 *   <li><b>热重载</b>：{@link #reload()} 重建内存表（运行中的实例不受影响，仅影响后续 start）；</li>
 *   <li><b>实例编排</b>：{@link #start(String, long)} 创建 {@link RaidMatchInstance} 并注册到
 *       {@link MatchManager}；{@link #stop}/{@link #reset}/删除定义时同步清理实例。</li>
 * </ol>
 *
 * <p><b>容错</b>：单个定义文件损坏只跳过该文件（warn 日志），不影响其它战局；目录缺失时自动
 * 写出 {@code raids/example.json} 示例。所有公开方法都不向调用方抛异常。</p>
 *
 * <p><b>测试注入</b>：{@link #loadFrom(Path)} 允许 GameTest 用 {@code build/} 下的临时目录装载，
 * 绝不触碰真实 {@code config/}。</p>
 *
 * <p><b>线程模型</b>：内存表整体替换，读方法读 volatile 快照；写操作（create/delete/save/load）
 * 在类锁内串行化。</p>
 */
public final class MatchRegistry {

    /** 战局定义子目录名。 */
    public static final String RAIDS_DIR = "raids";

    /** 缺省示例定义 id。 */
    public static final String EXAMPLE_ID = "example";

    private static final Object LOCK = new Object();

    /** 当前内存表（不可变快照，按文件名排序）。 */
    private static volatile Map<String, RaidDefinition> definitions = Map.of();

    /** 当前装载根目录（{@code config/deltanexus/match} 或测试注入目录）。 */
    private static volatile Path matchDir = safeStandardMatchDir();

    private MatchRegistry() {
    }

    // ------------------------------------------------------------------
    // 路径
    // ------------------------------------------------------------------

    /** @return 标准装载根目录 {@code config/deltanexus/match}。 */
    public static Path standardMatchDir() {
        return ConfigPaths.standard().dir(ConfigPaths.Module.MATCH);
    }

    /**
     * 类初始化安全版：正常游戏内等价于 {@link #standardMatchDir()}；在 Forge 尚未初始化路径
     * （例如脱离 FML 的纯 JVM 自检）时退化为相对路径，避免整个类初始化失败。
     */
    private static Path safeStandardMatchDir() {
        try {
            return standardMatchDir();
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 标准战局目录暂不可用（{}），先以相对路径占位", e.toString());
            return Path.of("config", "deltanexus", "match");
        }
    }

    /** @return 当前装载根目录（测试注入时为临时目录）。 */
    public static Path matchDir() {
        return matchDir;
    }

    /** @return 当前战局定义目录（{@code <matchDir>/raids}）。 */
    public static Path raidsDir() {
        return matchDir.resolve(RAIDS_DIR);
    }

    // ------------------------------------------------------------------
    // 装载 / 重载
    // ------------------------------------------------------------------

    /**
     * 从标准目录装载全部战局定义（目录缺失时先写示例文件）。
     * <p>失败只记日志，不抛异常。</p>
     */
    public static void loadAll() {
        loadFrom(standardMatchDir());
    }

    /**
     * 从指定装载根目录装载全部战局定义（测试注入入口）。
     *
     * @param baseDir 装载根目录（其下 {@code raids/} 存定义；null 时回落标准目录）
     */
    public static void loadFrom(Path baseDir) {
        Path base = baseDir == null ? standardMatchDir() : baseDir;
        synchronized (LOCK) {
            matchDir = base;
            Path raids = base.resolve(RAIDS_DIR);
            try {
                if (!Files.exists(raids)) {
                    writeDefaultExample(raids);
                }
                definitions = readDefinitions(raids);
                DeltaNexus.LOGGER.info("[DN] 摸金战局定义已装载：{} 个（{}）", definitions.size(), raids);
            } catch (RuntimeException e) {
                DeltaNexus.LOGGER.warn("[DN] 摸金战局定义装载失败，保留空表：{}", e.toString());
                definitions = Map.of();
            }
        }
    }

    /** 从当前目录重新装载（热重载）。 */
    public static void reload() {
        Path base;
        synchronized (LOCK) {
            base = matchDir;
        }
        loadFrom(base);
    }

    private static Map<String, RaidDefinition> readDefinitions(Path raids) {
        List<Path> files = listJsonFiles(raids);
        Map<String, RaidDefinition> loaded = new LinkedHashMap<>();
        for (Path file : files) {
            String fileName = file.getFileName().toString();
            String fallbackId = fileName.endsWith(".json")
                    ? fileName.substring(0, fileName.length() - ".json".length())
                    : fileName;
            JsonObject json = JsonConfigWriter.readJson(file);
            if (json == null) {
                DeltaNexus.LOGGER.warn("[DN] 摸金战局定义文件无法读取，已跳过：{}", file);
                continue;
            }
            RaidDefinition definition = RaidDefinition.fromJson(json, fallbackId);
            if (definition == null) {
                DeltaNexus.LOGGER.warn("[DN] 摸金战局定义非法，已跳过：{}", file);
                continue;
            }
            if (loaded.containsKey(definition.id())) {
                DeltaNexus.LOGGER.warn("[DN] 摸金战局定义 id 重复，后者覆盖：{}（{} 与 {}）",
                        definition.id(), loaded.get(definition.id()).id(), file.getFileName());
            }
            loaded.put(definition.id(), definition);
        }
        return Collections.unmodifiableMap(loaded);
    }

    private static List<Path> listJsonFiles(Path raids) {
        List<Path> files = new ArrayList<>();
        if (!Files.isDirectory(raids)) {
            return files;
        }
        try (Stream<Path> stream = Files.list(raids)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .forEach(files::add);
        } catch (IOException e) {
            DeltaNexus.LOGGER.warn("[DN] 扫描摸金战局目录失败：{}", e.toString());
        }
        return files;
    }

    // ------------------------------------------------------------------
    // 默认文件 / 查询
    // ------------------------------------------------------------------

    /** 标准战局目录缺少示例文件时写出 {@code example.json}（enabled=false）。 */
    public static void writeDefaultExample() {
        writeDefaultExample(raidsDir());
    }

    /**
     * 指定战局目录缺少示例文件时写出 {@code example.json}。
     *
     * @param raids 战局定义目录（null 时用标准目录）
     */
    public static void writeDefaultExample(Path raids) {
        Path dir = raids == null ? raidsDir() : raids;
        Path target = dir.resolve(EXAMPLE_ID + ".json");
        try {
            if (Files.exists(target)) {
                return;
            }
            Files.createDirectories(dir);
            JsonConfigWriter.writeJsonNow(target, RaidDefinition.factoryDefault(EXAMPLE_ID, false).toJson());
            DeltaNexus.LOGGER.info("[DN] 已生成摸金战局示例定义：{}", target);
        } catch (IOException | RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 无法写出摸金战局示例定义 {}：{}", target, e.toString());
        }
    }

    /** @return 全部战局定义（不可变，按文件名排序；无定义时为空表）。 */
    public static Map<String, RaidDefinition> all() {
        return definitions;
    }

    /**
     * 按 id 查定义。
     *
     * @param id 战局 id（可为 null）
     * @return 定义；不存在时 {@link Optional#empty()}
     */
    public static Optional<RaidDefinition> byId(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(definitions.get(id.trim()));
    }

    /**
     * 按 id 取定义（不抛异常的便捷版）。
     *
     * @param id 战局 id
     * @return 定义，不存在时 null
     */
    public static RaidDefinition definition(String id) {
        return id == null ? null : definitions.get(id.trim());
    }

    // ------------------------------------------------------------------
    // 管理写操作
    // ------------------------------------------------------------------

    /**
     * 新建战局定义：校验 id → 写出出厂默认 JSON → 立即装载进内存表。
     *
     * @param id   战局 id（{@code [a-z0-9_-]{1,64}}）
     * @param type 战局类型；当前仅 {@link MatchType#RAID} 受支持
     * @return 创建成功返回 true；id 非法 / 已存在 / 不支持的类型返回 false
     */
    public static boolean create(String id, MatchType type) {
        String key = normalizeId(id);
        if (key == null || type != MatchType.RAID) {
            return false;
        }
        synchronized (LOCK) {
            if (definitions.containsKey(key)) {
                return false;
            }
            RaidDefinition definition = RaidDefinition.factoryDefault(key, false);
            if (definition == null) {
                return false;
            }
            Path target = raidsDir().resolve(key + ".json");
            try {
                Files.createDirectories(raidsDir());
                JsonConfigWriter.writeJsonNow(target, definition.toJson());
            } catch (IOException | RuntimeException e) {
                DeltaNexus.LOGGER.warn("[DN] 无法写出战局定义 {}：{}", key, e.toString());
                return false;
            }
            Map<String, RaidDefinition> next = new LinkedHashMap<>(definitions);
            next.put(key, definition);
            definitions = Collections.unmodifiableMap(next);
            return true;
        }
    }

    /**
     * 删除战局定义：先停掉同名实例，再删文件与内存项。
     *
     * @param id 战局 id
     * @return 删除成功返回 true；id 不存在返回 false
     */
    public static boolean delete(String id) {
        String key = normalizeId(id);
        if (key == null) {
            return false;
        }
        synchronized (LOCK) {
            if (!definitions.containsKey(key)) {
                return false;
            }
            stop(key, System.currentTimeMillis());
            Map<String, RaidDefinition> next = new LinkedHashMap<>(definitions);
            next.remove(key);
            definitions = Collections.unmodifiableMap(next);
            Path target = raidsDir().resolve(key + ".json");
            try {
                Files.deleteIfExists(target);
            } catch (IOException e) {
                DeltaNexus.LOGGER.warn("[DN] 删除战局定义文件失败 {}：{}", target, e.toString());
            }
            return true;
        }
    }

    /**
     * 保存定义到磁盘（{@link RaidDefinition} 写回 §2.3 形状 JSON）并更新内存表。
     *
     * @param definition 定义（null / 非 raid 定义返回 false）
     * @return 保存成功返回 true
     */
    public static boolean save(MatchDefinition definition) {
        if (!(definition instanceof RaidDefinition raidDefinition)) {
            return false;
        }
        String key = normalizeId(raidDefinition.id());
        if (key == null) {
            return false;
        }
        synchronized (LOCK) {
            Path target = raidsDir().resolve(key + ".json");
            try {
                Files.createDirectories(raidsDir());
                JsonConfigWriter.writeJsonNow(target, raidDefinition.toJson());
            } catch (IOException | RuntimeException e) {
                DeltaNexus.LOGGER.warn("[DN] 保存战局定义 {} 失败：{}", key, e.toString());
                return false;
            }
            Map<String, RaidDefinition> next = new LinkedHashMap<>(definitions);
            next.put(key, raidDefinition);
            definitions = Collections.unmodifiableMap(next);
            return true;
        }
    }

    // ------------------------------------------------------------------
    // 实例编排
    // ------------------------------------------------------------------

    /**
     * 启动指定定义的实例并注册到 {@link MatchManager}。
     * <p>多开限制：定义 {@code multi_open} 关闭时同名实例只能有一个；开启时按
     * {@code MatchGlobalConfig.raid().maxConcurrentInstances()} 限制（0 表示不限制）。</p>
     *
     * @param id    战局 id
     * @param nowMs 当前时间
     * @return 启动成功返回 true；定义不存在 / 超出并发上限 / 创建失败返回 false
     */
    public static boolean start(String id, long nowMs) {
        RaidDefinition definition = definition(id);
        if (definition == null) {
            return false;
        }
        synchronized (LOCK) {
            if (MatchManager.byId(definition.id()).isPresent()) {
                DeltaNexus.LOGGER.warn("[DN] 战局 {} 已有运行中实例，拒绝重复启动", definition.id());
                return false;
            }
            int maxConcurrent = MatchGlobalConfig.get().raid().maxConcurrentInstances();
            if (definition.multiOpen().enabled() && maxConcurrent > 0
                    && countInstances(definition.id()) >= maxConcurrent) {
                DeltaNexus.LOGGER.warn("[DN] 战局 {} 已达多开上限 {}", definition.id(), maxConcurrent);
                return false;
            }
            // B13-C（用户 m18615）：开局前准备本局世界——多实例开启时把战局范围排进空维度的格子并起复制任务，
            // 关闭时直接用战局定义里写死的固定维度。prepare 只登记不搬方块，真正的复制由
            // MatchEvents.onServerTick 分帧推进（几万格一次性搬会卡死服务端）。
            try {
                if (!MatchWorldProvider.forDefinition(definition).prepare(definition)) {
                    DeltaNexus.LOGGER.warn("[DN] 战局 {} 世界准备失败，取消启动", definition.id());
                    return false;
                }
            } catch (RuntimeException e) {
                DeltaNexus.LOGGER.warn("[DN] 战局 {} 世界准备异常，取消启动：{}", definition.id(), e.toString());
                return false;
            }
            try {
                // W14：同名战局重开时清理上一局残留的拉杆/按钮进度
                com.deltanexus.system.extract.ExtractService.clearLeversForRaid(definition.id());
                MatchManager.register(new RaidMatchInstance(definition, nowMs));
                DeltaNexus.LOGGER.info("[DN] 战局 {} 已启动", definition.id());
                return true;
            } catch (RuntimeException e) {
                DeltaNexus.LOGGER.warn("[DN] 启动战局 {} 失败：{}", definition.id(), e.toString());
                return false;
            }
        }
    }

    /**
     * 强制停止并注销指定战局实例。
     *
     * @param id    战局 id
     * @param nowMs 当前时间
     * @return 存在实例并被停止返回 true
     */
    public static boolean stop(String id, long nowMs) {
        String key = normalizeId(id);
        if (key == null) {
            return false;
        }
        return MatchManager.byId(key).map(instance -> {
            instance.forceStop(nowMs);
            MatchManager.unregister(instance.id());
            com.deltanexus.system.extract.ExtractService.clearLeversForRaid(instance.id());
            // W13（反馈 #4）：强制停止也释放本局世界（动态维度按配置回收）。
            try {
                MatchWorldProvider.forDefinition(instance.definition()).release(instance.definition());
            } catch (RuntimeException e) {
                DeltaNexus.LOGGER.warn("[DN] 释放战局 {} 世界失败：{}", instance.id(), e.toString());
            }
            return true;
        }).orElse(false);
    }

    /**
     * 重置指定战局实例（回到 IDLE、清空参与者）。
     *
     * @param id 战局 id
     * @return 存在实例并被重置返回 true
     */
    public static boolean reset(String id) {
        String key = normalizeId(id);
        if (key == null) {
            return false;
        }
        return MatchManager.byId(key).map(instance -> {
            instance.reset(System.currentTimeMillis());
            return true;
        }).orElse(false);
    }

    /** @return 当前是否有该战局的运行中实例。 */
    public static boolean isRunning(String id) {
        String key = normalizeId(id);
        return key != null && MatchManager.byId(key).isPresent();
    }

    private static long countInstances(String id) {
        long count = 0L;
        for (MatchInstance instance : MatchManager.instances()) {
            if (instance.id().equals(id)) {
                count++;
            }
        }
        return count;
    }

    // ------------------------------------------------------------------
    // 摘要（供大厅数据层）
    // ------------------------------------------------------------------

    /** @return 全部实例摘要（当前时间）。 */
    public static List<MatchSummary> summaries() {
        return MatchManager.summaries();
    }

    /**
     * @param nowMs 当前时间
     * @return 全部实例摘要（委托 {@link MatchManager#summaries(long)}，W2-D 大厅数据直接消费）
     */
    public static List<MatchSummary> summaries(long nowMs) {
        return MatchManager.summaries(nowMs);
    }

    /** 清空内存表（仅测试用：配合 {@link #loadAll()} 恢复真实配置）。 */
    public static void clearForTests() {
        synchronized (LOCK) {
            definitions = Map.of();
            matchDir = standardMatchDir();
        }
    }

    private static String normalizeId(String id) {
        if (id == null) {
            return null;
        }
        String key = id.trim();
        if (key.isEmpty() || key.length() > 64 || !key.matches("[a-z0-9_-]+")) {
            return null;
        }
        return key;
    }
}
