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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;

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
 *   <li>顶层 {@code by_trigger} 不读也不写（读到时直接丢弃，不再计数、不再 warn）；</li>
 *   <li>表级 {@code auto_loot} / {@code break_and_respawn} / {@code global} /
 *       {@code loot_conditions} / {@code triggers_default} 全部不读也不写；</li>
 *   <li>战利品只通过方块实体 capability（{@link LootBinding}）服务「被绑定的方块」。</li>
 * </ul>
 *
 * <p><b>容错策略</b>：未知字段读时忽略、写回保留未识别的<b>顶层键</b>；坏表隔离（跳过并 warn，
 * 其余表照常装载）；坏文件备份为 {@code tables.json.broken-<时间戳>} 后写默认；
 * 嵌套深度 / 条目数量上限见 {@link LootCollection} / {@link LootTable}。</p>
 *
 * <p><b>W19：只认 v4</b>。v1 {@code entries[]}、v2 {@code collections[]} + 表级 {@code rolls}、
 * v3 {@code by_trigger} 的迁移逻辑已全部删除（0.6.0 未发布，不需要兼容任何旧存档）。
 * 没有 {@code loot_list} 的表读成空表；{@code by_trigger} 直接丢弃，不再计数、不再写回。</p>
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
     * 按方块 id / 方块标签查找「自动绑定」到它的战利品表。
     *
     * <p>命中顺序：表 id 字典序（配置异常时同一方块被多张表声明也保持确定性，
     * 第一张命中的表生效）。目标写法：{@code minecraft:chest} 匹配方块 id；
     * {@code #minecraft:chests} 匹配方块标签。</p>
     *
     * @param state 被右键的方块状态
     * @return 命中表的 id；没有命中返回空串
     */
    public static String autoBindTableFor(BlockState state) {
        if (state == null) {
            return "";
        }
        ResourceLocation blockId = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        if (blockId == null) {
            return "";
        }
        String idText = blockId.toString();
        Map<String, LootTable> snapshot = tables;
        List<String> ids = new ArrayList<>(snapshot.keySet());
        Collections.sort(ids);
        for (String tableId : ids) {
            LootTable table = snapshot.get(tableId);
            if (table == null || table.autoBindBlocks().isEmpty()) {
                continue;
            }
            for (String target : table.autoBindBlocks()) {
                if (target.startsWith("#")) {
                    ResourceLocation tagId = ResourceLocation.tryParse(target.substring(1));
                    if (tagId != null && state.is(TagKey.create(Registries.BLOCK, tagId))) {
                        return tableId;
                    }
                } else if (target.equals(idText)) {
                    return tableId;
                }
            }
        }
        return "";
    }

    /**
     * @param target 自动绑定目标（方块 id / {@code #标签}）
     * @return 声明了该目标的表 id 列表（按字典序）
     */
    public static List<String> autoBindOwners(String target) {
        String normalized = LootTable.normalizeBindTarget(target);
        if (normalized == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, LootTable> entry : tables.entrySet()) {
            LootTable table = entry.getValue();
            if (table != null && table.autoBindBlocks().contains(normalized)) {
                out.add(entry.getKey());
            }
        }
        Collections.sort(out);
        return out;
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
        int version = LootJson.intOr(root, "version", VERSION);
        apply(root);
        if (version != VERSION) {
            // W19：不再迁移旧版本，直接把文件重写成 v4（内容只保留读得懂的 loot_list）。
            DeltaNexus.LOGGER.info("[DN] 战利品配置版本 v{} 不受支持，已按 v{} 重写：{}",
                    version, VERSION, file);
            writeRootLocked();
        }
        loadedVersion = VERSION;
    }

    private static void apply(JsonObject root) {
        Map<String, LootTable> loaded = new LinkedHashMap<>();
        JsonObject extra = new JsonObject();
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
            // W19：by_trigger 不再读取、不再计数、也不再写回（旧触发语义整体删除）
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

    /**
     * 把内存态整体写回 {@code tables.json}（保留未识别顶层键、只写非默认值、写后回读校验）。
     *
     * @return 是否写盘成功（{@code false} = 无路径 / 写失败 / 回读失败）
     */
    private static boolean writeRootLocked() {
        Path file = source;
        if (file == null) {
            return false;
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
        return writeJson(file, root);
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

    /**
     * 只改一张表的三个<b>表级展示 / 冷却字段</b>（游戏内配置页用，W19）。
     *
     * <p>为什么单独给一个入口：这三个字段不参与掉落抽取，改它们不需要重新构造
     * {@code loot_list}；但写盘必须走 {@link #writeRootLocked()}（保留未识别顶层键、
     * 只写非默认值、写后回读校验）。{@link #writeRootLocked()} 是私有的，所以对外暴露这一个
     * 「字段级」写入口，而不是把整个表对象交给调用方去替换。</p>
     *
     * <p><b>只改字段、不增删表</b>：表 id 不存在直接返回 {@code false}（不在游戏内页里新建表，
     * 新建走「设置 → 战利品表」，避免两套创建逻辑各写一份默认结构）。</p>
     *
     * @param id           表 id（必须已存在）
     * @param displayName  容器标题（空白 = 清除自定义标题，回落默认标题）
     * @param resetSeconds 时间冷却模式下的重置秒数（{@code 0} = 不冷却；上限 {@link LootTable#MAX_RESET_SECONDS}）
     * @param resetMode    刷新方式：{@code time} / {@code match} / {@code never}（未知值拒绝写入）
     * @param global       是否全服 / 全队共享
     * @return 是否真的改了并写盘成功
     */
    public static boolean updateTableFields(String id, String displayName, long resetSeconds,
                                            String resetMode, boolean global) {
        return updateTableFields(id, displayName, resetSeconds, resetMode, global, null);
    }

    /**
     * 表级字段 + 自动绑定目标一起改（游戏内配置页「保存表设置」用）。
     *
     * @param autoBindBlocks 自动绑定目标（方块 id / {@code #方块标签}）；{@code null} = 保留原值
     * @return 是否真的改了并写盘成功
     */
    public static boolean updateTableFields(String id, String displayName, long resetSeconds,
                                            String resetMode, boolean global, List<String> autoBindBlocks) {
        String key = id == null ? "" : id.trim();
        if (key.isEmpty()) {
            return false;
        }
        LootTable.ResetMode mode = LootTable.ResetMode.parse(resetMode);
        if (mode == null) {
            return false;
        }
        synchronized (LOCK) {
            LootTable existing = tables.get(key);
            if (existing == null) {
                return false;
            }
            List<String> bindTargets = autoBindBlocks == null ? existing.autoBindBlocks() : autoBindBlocks;
            LootTable updated = new LootTable(key, existing.lootList(), displayName, resetSeconds, global, mode, bindTargets);
            Map<String, LootTable> next = new LinkedHashMap<>(tables);
            next.put(key, updated);
            tables = Collections.unmodifiableMap(next);
            if (!writeRootLocked()) {
                // 写盘失败 → 回滚内存态，避免「界面显示已改、重启后消失」
                Map<String, LootTable> rolledBack = new LinkedHashMap<>(tables);
                rolledBack.put(key, existing);
                tables = Collections.unmodifiableMap(rolledBack);
                return false;
            }
            DeltaNexus.LOGGER.info("[DN] 战利品表 {} 表级字段已更新：display_name={} reset_mode={} reset_seconds={} global={} auto_bind={}",
                    key, updated.hasDisplayName() ? updated.displayName() : "(默认)", updated.resetModeId(),
                    updated.resetSeconds(), updated.global(), updated.autoBindBlocks());
            return true;
        }
    }

    /**
     * 只改一张表的<b>掉落条目树</b>（游戏内条目编辑用，W19）。
     *
     * <p>为什么单独给一个入口：{@code loot_list} 是一棵可嵌套的树，界面传过来的是 JSON 数组，
     * 必须在这里用 {@link LootCollection#parseChild(JsonObject, int)} 逐个解析成 {@link LootNode}
     * ——解析规则（v4 形状、深度上限、条目上限、非法子项跳过）只能有一份实现，不能把解析逻辑
     * 复制到网络包或客户端里。写盘同样走 {@link #writeRootLocked()}（保留未识别顶层键、
     * 只写非默认值、写后回读校验）。</p>
     *
     * <p><b>只改条目、不增删表</b>：表 id 不存在直接返回 {@code false}；表级字段（标题 / 冷却 /
     * 全服共享）保持原值，改它们走 {@link #updateTableFields}。</p>
     *
     * <p><b>非法子项的处理</b>：{@code parseChild} 对坏子项返回 {@code null}（并已各自 warn），
     * 这里直接跳过，不整体拒绝——与装载时的容错策略一致（坏条目隔离、其余照常生效）。</p>
     *
     * @param id       表 id（必须已存在）
     * @param lootList 新的顶层 {@code loot_list} 数组（{@code null} 视为空表；上限
     *                 {@link LootTable#MAX_ROOT_NODES}）
     * @return 是否真的改了并写盘成功
     */
    public static boolean updateTableLootList(String id, JsonArray lootList) {
        String key = id == null ? "" : id.trim();
        if (key.isEmpty()) {
            return false;
        }
        synchronized (LOCK) {
            LootTable existing = tables.get(key);
            if (existing == null) {
                return false;
            }
            List<LootNode> parsed = new ArrayList<>();
            if (lootList != null) {
                for (JsonElement element : lootList) {
                    if (!element.isJsonObject()) {
                        continue;
                    }
                    LootNode node = LootCollection.parseChild(element.getAsJsonObject(), 0);
                    if (node != null) {
                        parsed.add(node);
                    }
                }
            }
            LootTable updated = new LootTable(key, parsed, existing.displayName(),
                    existing.resetSeconds(), existing.global(), existing.resetMode(), existing.autoBindBlocks());
            Map<String, LootTable> next = new LinkedHashMap<>(tables);
            next.put(key, updated);
            tables = Collections.unmodifiableMap(next);
            if (!writeRootLocked()) {
                // 写盘失败 → 回滚内存态，避免「界面显示已改、重启后消失」
                Map<String, LootTable> rolledBack = new LinkedHashMap<>(tables);
                rolledBack.put(key, existing);
                tables = Collections.unmodifiableMap(rolledBack);
                return false;
            }
            DeltaNexus.LOGGER.info("[DN] 战利品表 {} 条目树已更新：顶层 {} 个节点 / 叶子 {} 条",
                    key, updated.rootNodeCount(), updated.entryCount());
            return true;
        }
    }

    /**
     * 规范化表 id（游戏内新建表用）：去空白、转小写，只允许 {@code [a-z0-9_.-]}，最长 64 字符。
     *
     * @param id 原始文本
     * @return 规范 id；非法返回空串
     */
    public static String normalizeTableId(String id) {
        if (id == null) {
            return "";
        }
        String key = id.trim().toLowerCase(java.util.Locale.ROOT);
        if (key.isEmpty() || key.length() > 64 || !key.matches("[a-z0-9_.-]+")) {
            return "";
        }
        return key;
    }

    /**
     * 新建一张空表（游戏内配置页用）。
     *
     * <p>新建的表没有任何条目、没有自定义标题、冷却 0、非全服共享。写盘走
     * {@link #writeRootLocked()}，失败时回滚内存态。</p>
     *
     * @param id 表 id（会经 {@link #normalizeTableId} 规范化）
     * @return 是否真的新建并写盘成功（已存在 / 非法 id / 写盘失败 → {@code false}）
     */
    public static boolean addTable(String id) {
        String key = normalizeTableId(id);
        if (key.isEmpty()) {
            return false;
        }
        synchronized (LOCK) {
            if (tables.containsKey(key)) {
                return false;
            }
            LootTable created = new LootTable(key, List.of(), "", 0L, false);
            Map<String, LootTable> next = new LinkedHashMap<>(tables);
            next.put(key, created);
            tables = Collections.unmodifiableMap(next);
            if (!writeRootLocked()) {
                Map<String, LootTable> rolledBack = new LinkedHashMap<>(tables);
                rolledBack.remove(key);
                tables = Collections.unmodifiableMap(rolledBack);
                return false;
            }
            DeltaNexus.LOGGER.info("[DN] 已新建空战利品表：{}", key);
            return true;
        }
    }

    /**
     * 删除一张表（游戏内配置页用）。
     *
     * @param id 表 id（会经 {@link #normalizeTableId} 规范化）
     * @return 是否真的删除并写盘成功（不存在 / 非法 id / 写盘失败 → {@code false}）
     */
    public static boolean removeTable(String id) {
        String key = normalizeTableId(id);
        if (key.isEmpty()) {
            return false;
        }
        synchronized (LOCK) {
            LootTable existing = tables.get(key);
            if (existing == null) {
                return false;
            }
            Map<String, LootTable> next = new LinkedHashMap<>(tables);
            next.remove(key);
            tables = Collections.unmodifiableMap(next);
            if (!writeRootLocked()) {
                Map<String, LootTable> rolledBack = new LinkedHashMap<>(tables);
                rolledBack.put(key, existing);
                tables = Collections.unmodifiableMap(rolledBack);
                return false;
            }
            DeltaNexus.LOGGER.info("[DN] 已删除战利品表：{}", key);
            return true;
        }
    }
}
