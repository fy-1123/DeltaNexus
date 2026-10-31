package com.deltanexus.system.container;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.lock.LockPuzzleFactory;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 解谜容器配置（0.6.0Beta W5-C，方案 §四「容器化」），对应
 * {@code config/deltanexus/container/puzzle_containers.json}。
 *
 * <p>把「哪个方块是哪种解谜容器、开几个槽、战利品表是什么、失败几次锁多久、谜题参数」全部外置到磁盘，
 * 服务端权威读取；客户端只通过 {@code S2CPuzzleChallengePacket} 拿到 {@link Entry#challenge() challenge JSON}
 * 复现同一道谜题（同一 seed 必然同一答案，见 {@link PuzzleVerifier}）。</p>
 *
 * <p><b>容错</b>：文件缺失/字段缺失/类型不符一律回落默认值，只记日志不抛异常——服务器必须能启动；
 * 未知 {@code kind} 也回退到 {@link PuzzleKind#COMPUTER_DECRYPT}，避免一条手改配置让方块打不开。</p>
 *
 * <p><b>线程模型</b>：所有条目以不可变 record + 不可变 {@link JsonObject} 快照保存，
 * {@link #get()} 返回不可变快照；重载整体替换。</p>
 *
 * <p><b>W13（用户反馈 #10）</b>：{@code deltanexus:computer} / {@code deltanexus:safe}
 * 两个方块及其方块物品已删除，本配置因此<b>不再默认包含任何条目</b>（默认模板写
 * {@code "containers":{}}）；旧配置文件 / 旧存档里残留的这两个方块 id 条目在
 * {@link #fromJson} 加载时会被过滤并记日志，不再影响运行期行为。整个解谜容器子系统
 * （{@link PuzzleContainerBlockEntity}、{@link PuzzleContainerMenu}、{@link PuzzleSessionService}）
 * 目前只剩无入口的死代码，待 Lead 统一下线。</p>
 */
public final class PuzzleContainerConfig {

    /** 默认配置文件名（相对 {@code config/deltanexus/container/}）。 */
    public static final String FILE_NAME = "puzzle_containers.json";

    /** 默认容器槽位数（3 行 x 9 列，与战利品搜索界面一致）。 */
    public static final int DEFAULT_SLOTS = 27;
    /** 默认失败尝试次数（0 = 不限制）。 */
    public static final int DEFAULT_ATTEMPTS = 3;
    /** 默认锁定时长（秒，0 = 不锁定）。 */
    public static final int DEFAULT_LOCKOUT_SECONDS = 60;
    /** 默认战利品表 id（由 W5-A/W5-B 的战利品模块提供）。 */
    public static final String DEFAULT_LOOT_TABLE = "factory_lockers";
    /** 电脑方块注册 id（<b>W13 已删除该方块</b>，仅保留用于过滤旧配置条目）。 */
    public static final String BLOCK_COMPUTER = DeltaNexus.MODID + ":computer";
    /** 保险箱方块注册 id（<b>W13 已删除该方块</b>，仅保留用于过滤旧配置条目）。 */
    public static final String BLOCK_SAFE = DeltaNexus.MODID + ":safe";

    /**
     * 解谜类型。
     *
     * <p><b>ordinal 与客户端 {@code ClientPuzzleState.KIND_*} 严格对齐</b>：
     * {@code 0 = 电脑解密}、{@code 1 = 保险箱密码锁}。协议里只传 ordinal，禁止调整枚举顺序。</p>
     */
    public enum PuzzleKind {
        /** 电脑解密（摩斯码 → 数字，复用客户端 {@code ComputerDecryptScreen}）。 */
        COMPUTER_DECRYPT("computer_decrypt"),
        /** 保险箱密码锁（多列滚动，复用客户端 {@code SafeLockScreen}）。 */
        SAFE_LOCK("safe_lock");

        private final String id;

        PuzzleKind(String id) {
            this.id = id;
        }

        /** @return 配置里的字符串标识。 */
        public String id() {
            return id;
        }

        /**
         * 宽容解析配置字符串（大小写/空白不敏感；无法识别时回退 {@link #COMPUTER_DECRYPT}）。
         *
         * @param raw 配置值（可为 null）
         * @return 解谜类型，永不为 null
         */
        public static PuzzleKind byId(String raw) {
            if (raw == null) {
                return COMPUTER_DECRYPT;
            }
            String value = raw.trim().toLowerCase(Locale.ROOT);
            for (PuzzleKind kind : values()) {
                if (kind.id.equals(value) || kind.name().equalsIgnoreCase(value)) {
                    return kind;
                }
            }
            return COMPUTER_DECRYPT;
        }

        /**
         * 按 ordinal 解析（协议反向兼容用；越界回退 {@link #COMPUTER_DECRYPT}）。
         *
         * @param ordinal 序号（0/1）
         * @return 解谜类型，永不为 null
         */
        public static PuzzleKind byOrdinal(int ordinal) {
            PuzzleKind[] values = values();
            return ordinal >= 0 && ordinal < values.length ? values[ordinal] : COMPUTER_DECRYPT;
        }
    }

    /**
     * 一个方块对应的解谜容器定义。
     *
     * @param id            方块注册 id（如 {@code deltanexus:computer}）
     * @param kind          解谜类型
     * @param lootTable     战利品表 id（由 W5-A/W5-B 提供；空串 = 空容器）
     * @param slots         容器槽位数（1..54，超出夹取）
     * @param attempts      失败尝试次数（0 = 不限制）
     * @param lockoutSeconds 次数用尽后的锁定秒数（0 = 不锁定）
     * @param challenge     谜题参数 JSON（下发给客户端复现同一道题）
     */
    public record Entry(String id,
                        PuzzleKind kind,
                        String lootTable,
                        int slots,
                        int attempts,
                        int lockoutSeconds,
                        JsonObject challenge) {

        public Entry {
            id = id == null ? "" : id.trim();
            kind = kind == null ? PuzzleKind.COMPUTER_DECRYPT : kind;
            lootTable = lootTable == null ? "" : lootTable.trim();
            slots = clamp(slots, 1, 54);
            attempts = clamp(attempts, 0, 1000);
            lockoutSeconds = clamp(lockoutSeconds, 0, 86_400);
            challenge = challenge == null ? new JsonObject() : challenge.deepCopy();
        }

        /**
         * @return 谜题参数 JSON 的序列化文本（协议/持久化用；空对象返回 {@code "{}"}）
         */
        public String challengeJson() {
            return challenge.toString();
        }
    }

    private static volatile PuzzleContainerConfig instance;

    private final Map<String, Entry> entries;
    private final Path source;

    private PuzzleContainerConfig(Map<String, Entry> entries, Path source) {
        this.entries = entries == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(entries));
        this.source = source;
    }

    // ------------------------------------------------------------------
    // 单例入口
    // ------------------------------------------------------------------

    /** @return 当前配置（首次调用时懒加载标准路径，必要时写出默认文件）。 */
    public static PuzzleContainerConfig get() {
        PuzzleContainerConfig current = instance;
        if (current == null) {
            synchronized (PuzzleContainerConfig.class) {
                current = instance;
                if (current == null) {
                    current = load(standardPath(), true);
                    instance = current;
                }
            }
        }
        return current;
    }

    /** @return {@code config/deltanexus/container/puzzle_containers.json} 的标准路径。 */
    public static Path standardPath() {
        return ConfigPaths.standard().dir(ConfigPaths.Module.CONTAINER).resolve(FILE_NAME);
    }

    /** @return 本配置块的来源文件（可能是标准路径或测试注入路径）。 */
    public Path source() {
        return source;
    }

    /** @return 全部方块定义（不可变视图，键 = 方块 id）。 */
    public Map<String, Entry> all() {
        return entries;
    }

    /**
     * 按方块 id 查定义。
     *
     * @param blockId 方块注册 id（可省略命名空间，缺省按 {@code deltanexus:} 前缀查找）
     * @return 命中的定义；查不到返回 null
     */
    public Entry byBlock(String blockId) {
        if (blockId == null) {
            return null;
        }
        String key = blockId.trim();
        if (key.isEmpty()) {
            return null;
        }
        Entry direct = entries.get(key);
        if (direct != null) {
            return direct;
        }
        if (!key.contains(":")) {
            return entries.get(DeltaNexus.MODID + ":" + key);
        }
        return null;
    }

    /**
     * 按解谜类型找第一条定义（方块 id 查不到时的兜底，保证方块永远可打开）。
     *
     * <p><b>W13 legacy</b>：computer/safe 方块删除后默认配置已没有任何条目，本方法兜底返回的
     * 内置条目只服务尚未删除的死代码调用方（{@link PuzzleContainerBlockEntity#findEntry}），
     * 不再代表任何真实方块；Lead 下线解谜容器子系统时可连同本方法一起删除。</p>
     *
     * @param kind 解谜类型
     * @return 命中的定义；没有任何条目时返回内置默认条目
     */
    public Entry firstOf(PuzzleKind kind) {
        PuzzleKind target = kind == null ? PuzzleKind.COMPUTER_DECRYPT : kind;
        for (Entry entry : entries.values()) {
            if (entry.kind() == target) {
                return entry;
            }
        }
        return defaultEntry(target == PuzzleKind.SAFE_LOCK ? BLOCK_SAFE : BLOCK_COMPUTER, target);
    }

    // ------------------------------------------------------------------
    // 写默认文件 / 重载
    // ------------------------------------------------------------------

    /** 标准路径下缺少配置时写出默认文件（已存在则不动）。 */
    public static void writeDefaultIfMissing() {
        writeDefaultIfMissing(standardPath());
    }

    /**
     * 指定路径下缺少配置时写出默认文件（父目录自动创建，失败只记日志）。
     *
     * @param file 目标文件（null 时回落标准路径）
     */
    public static void writeDefaultIfMissing(Path file) {
        Path target = file == null ? standardPath() : file;
        try {
            if (Files.exists(target)) {
                return;
            }
            Files.createDirectories(target.getParent());
            JsonConfigWriter.writeJsonNow(target, defaultsWithSource(target).toJson());
        } catch (IOException | RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 无法写出解谜容器默认配置 {}：{}", target, e.toString());
        }
    }

    /** 从标准路径重载并替换当前快照。 @return 重载后的配置 */
    public static PuzzleContainerConfig reload() {
        synchronized (PuzzleContainerConfig.class) {
            instance = load(standardPath(), true);
            return instance;
        }
    }

    /**
     * 从指定文件重载并替换当前快照（测试注入临时目录用）。
     *
     * @param file 配置文件（null 时回落标准路径）
     * @return 重载后的配置
     */
    public static PuzzleContainerConfig reload(Path file) {
        Path target = file == null ? standardPath() : file;
        synchronized (PuzzleContainerConfig.class) {
            instance = load(target, false);
            return instance;
        }
    }

    /** @return 全部默认值（不读盘；source = 标准路径）。 */
    public static PuzzleContainerConfig defaults() {
        return defaultsWithSource(standardPath());
    }

    /** @return 默认配置 JSON（供写盘/测试往返断言）。 */
    public static JsonObject defaultJson() {
        return defaults().toJson();
    }

    /** 清除单例快照（仅测试用）。 */
    public static void clearForTests() {
        synchronized (PuzzleContainerConfig.class) {
            instance = null;
        }
    }

    private static PuzzleContainerConfig defaultsWithSource(Path source) {
        // W13（用户反馈 #10）：computer / safe 方块已删除，默认不再有任何解谜容器条目；
        // 默认模板因此只写空 containers，旧文件里的这两个方块条目在 fromJson 里过滤
        return new PuzzleContainerConfig(Map.of(), source);
    }

    /** 内置默认条目（方块 id/类型；其余取默认值）。 */
    public static Entry defaultEntry(String blockId, PuzzleKind kind) {
        return new Entry(blockId, kind, DEFAULT_LOOT_TABLE, DEFAULT_SLOTS,
                DEFAULT_ATTEMPTS, DEFAULT_LOCKOUT_SECONDS, defaultChallenge(kind));
    }

    /**
     * 某种解谜类型的内置默认参数（与客户端本地演示源保持一致）。
     *
     * @param kind 解谜类型（null 视为电脑解密）
     * @return 参数 JSON（可变副本，调用方可以改）
     */
    public static JsonObject defaultChallenge(PuzzleKind kind) {
        JsonObject out = new JsonObject();
        if (kind == PuzzleKind.SAFE_LOCK) {
            LockPuzzleFactory.Settings defaults = LockPuzzleFactory.Settings.defaults();
            out.addProperty("columns", defaults.columns());
            out.addProperty("rows", defaults.rows());
            out.addProperty("target_row", defaults.targetRow());
            out.addProperty("hint", defaults.hint().name().toLowerCase(Locale.ROOT));
            out.addProperty("rows_per_second", defaults.rowsPerSecond());
            out.addProperty("speed_gain_per_column", defaults.speedGainPerColumn());
            out.addProperty("perfect_tolerance_rows", defaults.perfectToleranceRows());
            out.addProperty("hit_window_rows", defaults.hitWindowRows());
            out.addProperty("max_misses", defaults.maxMisses());
            out.addProperty("miss_cooldown_ms", defaults.missCooldownMs());
            out.addProperty("auto_unlock_ms", defaults.autoUnlockMs());
            out.addProperty("alphabet", defaults.alphabet());
        } else {
            out.addProperty("digits", 4);
            out.addProperty("auto_crack_ms", 60_000);
            out.addProperty("max_misses", 0);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // JSON
    // ------------------------------------------------------------------

    /** @return 当前配置的 JSON 形态（写盘/测试往返用）。 */
    public JsonObject toJson() {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        JsonObject containers = new JsonObject();
        for (Map.Entry<String, Entry> pair : entries.entrySet()) {
            containers.add(pair.getKey(), entryToJson(pair.getValue()));
        }
        root.add("containers", containers);
        return root;
    }

    /**
     * 从 JSON 构建（不做文件 IO；字段缺失/类型不符取默认值，不抛异常）。
     *
     * @param json   JSON（null 时返回默认值）
     * @param source 来源路径（可为 null）
     * @return 配置快照
     */
    public static PuzzleContainerConfig fromJson(JsonObject json, Path source) {
        Path src = source == null ? standardPath() : source;
        if (json == null) {
            return defaultsWithSource(src);
        }
        JsonObject containers = objectOrNull(json, "containers");
        if (containers == null || containers.size() == 0) {
            return defaultsWithSource(src);
        }
        Map<String, Entry> map = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> pair : containers.entrySet()) {
            if (pair.getKey() == null || pair.getKey().isBlank()) {
                continue;
            }
            String blockId = pair.getKey().trim();
            JsonElement value = pair.getValue();
            if (value == null || !value.isJsonObject()) {
                continue;
            }
            if (isRemovedBlockId(blockId)) {
                // W13 用户反馈 #10：旧配置/旧存档残留的 computer/safe 条目直接忽略
                DeltaNexus.LOGGER.warn("[DN] 解谜容器配置里的 {} 条目已废弃"
                        + "（computer/safe 方块已删除），加载时已忽略", blockId);
                continue;
            }
            map.put(blockId, entryFromJson(blockId, value.getAsJsonObject()));
        }
        // 注意：W13 起「空」是合法状态（没有任何解谜容器方块），不能再回落成默认两条
        return new PuzzleContainerConfig(map, src);
    }

    /**
     * 是否是已删除的 computer/safe 方块 id（兼容省略命名空间的写法）。
     *
     * @param blockId 配置里的方块 id
     * @return true 表示该条目应被过滤
     */
    private static boolean isRemovedBlockId(String blockId) {
        if (blockId == null || blockId.isBlank()) {
            return false;
        }
        String id = blockId.trim().toLowerCase(Locale.ROOT);
        if (!id.contains(":")) {
            id = DeltaNexus.MODID + ":" + id;
        }
        return BLOCK_COMPUTER.equals(id) || BLOCK_SAFE.equals(id);
    }

    private static PuzzleContainerConfig load(Path file, boolean writeDefault) {
        Path target = file == null ? standardPath() : file;
        try {
            if (writeDefault) {
                writeDefaultIfMissing(target);
            }
            JsonObject json = JsonConfigWriter.readJson(target);
            if (json == null) {
                return defaultsWithSource(target);
            }
            return fromJson(json, target);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 解谜容器配置读取失败，使用默认值：{}", e.toString());
            return defaultsWithSource(target);
        }
    }

    private static JsonObject entryToJson(Entry entry) {
        JsonObject out = new JsonObject();
        out.addProperty("kind", entry.kind().id());
        out.addProperty("loot_table", entry.lootTable());
        out.addProperty("slots", entry.slots());
        out.addProperty("attempts", entry.attempts());
        out.addProperty("lockout_seconds", entry.lockoutSeconds());
        out.add("puzzle", entry.challenge().deepCopy());
        return out;
    }

    private static Entry entryFromJson(String blockId, JsonObject json) {
        PuzzleKind kind = PuzzleKind.byId(str(json, "kind", null));
        String lootTable = str(json, "loot_table", DEFAULT_LOOT_TABLE);
        int slots = clamp(intOr(json, "slots", DEFAULT_SLOTS), 1, 54);
        int attempts = clamp(intOr(json, "attempts", DEFAULT_ATTEMPTS), 0, 1000);
        int lockout = clamp(intOr(json, "lockout_seconds", DEFAULT_LOCKOUT_SECONDS), 0, 86_400);
        JsonObject challenge = mergeChallenge(defaultChallenge(kind), objectOrNull(json, "puzzle"));
        return new Entry(blockId, kind, lootTable, slots, attempts, lockout, challenge);
    }

    /** 默认参数打底，再用磁盘上提供的字段覆盖——保证下发的 challenge JSON 永远是完整的一份。 */
    private static JsonObject mergeChallenge(JsonObject base, JsonObject override) {
        JsonObject out = base == null ? new JsonObject() : base.deepCopy();
        if (override == null) {
            return out;
        }
        for (Map.Entry<String, JsonElement> pair : override.entrySet()) {
            JsonElement value = pair.getValue();
            if (pair.getKey() != null && value != null) {
                out.add(pair.getKey(), value.deepCopy());
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 小工具（不依赖 JSON 类型的容错读取）
    // ------------------------------------------------------------------

    private static JsonObject objectOrNull(JsonObject json, String key) {
        if (json == null) {
            return null;
        }
        JsonElement element = json.get(key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static String str(JsonObject json, String key, String fallback) {
        if (json == null) {
            return fallback;
        }
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        try {
            String value = element.getAsString();
            return value == null || value.isBlank() ? fallback : value.trim();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static int intOr(JsonObject json, String key, int fallback) {
        if (json == null) {
            return fallback;
        }
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return element.getAsInt();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
