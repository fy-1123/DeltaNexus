package com.deltanexus.system.server;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 模组内置货币「N币」（{@code id = nexus}）的余额存储。
 *
 * <ul>
 *   <li>存储位置：{@code saves/<世界>/deltanexus/economy.json}，随存档走；</li>
 *   <li>余额类型：{@code long}（不做 int 截断，封顶 {@link Long#MAX_VALUE}）；</li>
 *   <li>所有加减都做溢出 / 负数保护，失败时返回 false 且内存余额不变；</li>
 *   <li>每次写盘后都回读校验，校验不通过则回滚内存并返回 false（调用方不得报告成功）；</li>
 *   <li>文件损坏时先备份为 {@code economy.json.broken-<时间戳>}，再从空余额起步，不静默覆盖旧档。</li>
 * </ul>
 *
 * <p>服务器启动（{@code ServerStartedEvent}）经 {@link CurrencyManager#ensureReady} 绑定当前存档。</p>
 */
public final class InternalEconomy {

    /** 货币类型 id（写进 {@code server.toml} 的 {@code currency_type}）。 */
    public static final String CURRENCY_ID = "nexus";

    /** 存档内文件名（{@code saves/<世界>/deltanexus/economy.json}）。 */
    public static final String FILE_NAME = "economy.json";

    private static final int FILE_VERSION = 1;
    private static final String KEY_VERSION = "version";
    private static final String KEY_BALANCES = "balances";

    private static final Object LOCK = new Object();
    private static final Map<UUID, Long> BALANCES = new LinkedHashMap<>();
    private static Path path;
    private static boolean loaded;

    private InternalEconomy() {
    }

    /** 某存档对应的余额文件路径。 */
    public static Path storePath(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("deltanexus").resolve(FILE_NAME);
    }

    /**
     * 绑定当前存档的余额文件并加载（服务器启动时调用；换存档 / 重启都会重新加载）。
     */
    public static void ensureReady(MinecraftServer server) {
        if (server == null) {
            return;
        }
        synchronized (LOCK) {
            bindLocked(storePath(server));
        }
    }

    /** 测试 / 内部用：绑定指定文件并重新加载。 */
    public static void bindForTests(Path file) {
        synchronized (LOCK) {
            bindLocked(file);
        }
    }

    /** 当前绑定的文件（未绑定时 null）。 */
    public static Path currentPath() {
        synchronized (LOCK) {
            return path;
        }
    }

    /** 是否已绑定存档文件（未就绪时 {@link CurrencyManager} 视为货币不可用）。 */
    public static boolean isReady() {
        synchronized (LOCK) {
            return loaded;
        }
    }

    /** 清空内存并解绑（测试收尾用）。 */
    public static void resetForTests() {
        synchronized (LOCK) {
            BALANCES.clear();
            path = null;
            loaded = false;
        }
    }

    private static void bindLocked(Path file) {
        BALANCES.clear();
        path = file;
        loaded = true;
        if (file == null) {
            return;
        }
        JsonObject root = JsonConfigWriter.readJson(file);
        if (root == null) {
            if (Files.exists(file)) {
                backupBrokenLocked(file);
            }
            return;
        }
        JsonObject balances = root.has(KEY_BALANCES) && root.get(KEY_BALANCES).isJsonObject()
                ? root.getAsJsonObject(KEY_BALANCES) : new JsonObject();
        int skipped = 0;
        for (Map.Entry<String, JsonElement> e : balances.entrySet()) {
            UUID id;
            try {
                id = UUID.fromString(e.getKey());
            } catch (IllegalArgumentException ex) {
                skipped++;
                continue;
            }
            long value = parseLong(e.getValue(), Long.MIN_VALUE);
            if (value == Long.MIN_VALUE || value < 0L) {
                skipped++;
                continue;
            }
            if (value > 0L) {
                BALANCES.put(id, value);
            }
        }
        if (skipped > 0) {
            DeltaNexus.LOGGER.warn("[DN] N币余额文件 {} 有 {} 条无效条目已忽略", file, skipped);
        }
        DeltaNexus.LOGGER.info("[DN] 已加载 N币（nexus）余额：{} 个账户（{}）", BALANCES.size(), file);
    }

    private static void backupBrokenLocked(Path file) {
        try {
            Path backup = file.resolveSibling(file.getFileName() + ".broken-" + System.currentTimeMillis());
            Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
            DeltaNexus.LOGGER.warn("[DN] N币余额文件损坏，已备份为 {}，本次从空余额起步", backup.getFileName());
        } catch (Exception ex) {
            DeltaNexus.LOGGER.warn("[DN] N币余额文件损坏且备份失败: {}", ex.getMessage());
        }
    }

    /** JSON 值转 long：支持数字与数字字符串；非法或非整数返回 fallback。 */
    private static long parseLong(JsonElement el, long fallback) {
        if (el == null || !el.isJsonPrimitive()) {
            return fallback;
        }
        String raw = el.getAsJsonPrimitive().getAsString().trim();
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    /** 当前余额（无记录为 0）。 */
    public static long get(UUID id) {
        if (id == null) {
            return 0L;
        }
        synchronized (LOCK) {
            return BALANCES.getOrDefault(id, 0L);
        }
    }

    /** 加钱（奖励 / 收款）：超过 {@link Long#MAX_VALUE} 或写盘校验失败返回 false。 */
    public static boolean add(UUID id, long amount) {
        if (id == null || amount < 0L) {
            return false;
        }
        if (amount == 0L) {
            return true;
        }
        synchronized (LOCK) {
            long cur = BALANCES.getOrDefault(id, 0L);
            if (cur > Long.MAX_VALUE - amount) {
                return false;
            }
            long next = cur + amount;
            BALANCES.put(id, next);
            if (!persistLocked()) {
                BALANCES.put(id, cur);
                return false;
            }
            return true;
        }
    }

    /** 扣钱（消费）：余额不足或写盘校验失败返回 false，余额不变。 */
    public static boolean subtract(UUID id, long amount) {
        if (id == null || amount < 0L) {
            return false;
        }
        if (amount == 0L) {
            return true;
        }
        synchronized (LOCK) {
            long cur = BALANCES.getOrDefault(id, 0L);
            if (cur < amount) {
                return false;
            }
            long next = cur - amount;
            if (next == 0L) {
                BALANCES.remove(id);
            } else {
                BALANCES.put(id, next);
            }
            if (!persistLocked()) {
                if (cur > 0L) {
                    BALANCES.put(id, cur);
                } else {
                    BALANCES.remove(id);
                }
                return false;
            }
            return true;
        }
    }

    /** 直接设余额（管理员 /dn econ set）；负数返回 false。 */
    public static boolean set(UUID id, long value) {
        if (id == null || value < 0L) {
            return false;
        }
        synchronized (LOCK) {
            long prev = BALANCES.getOrDefault(id, 0L);
            boolean had = BALANCES.containsKey(id);
            if (value == 0L) {
                BALANCES.remove(id);
            } else {
                BALANCES.put(id, value);
            }
            if (!persistLocked()) {
                if (had) {
                    BALANCES.put(id, prev);
                } else {
                    BALANCES.remove(id);
                }
                return false;
            }
            return true;
        }
    }

    /**
     * 玩家间转账：同一事务里完成扣 from 加 to；任一方越界（余额不足 / 溢出）或写盘校验失败都整体回滚。
     */
    public static boolean transfer(UUID from, UUID to, long amount) {
        if (from == null || to == null || from.equals(to) || amount <= 0L) {
            return false;
        }
        synchronized (LOCK) {
            long fromBal = BALANCES.getOrDefault(from, 0L);
            if (fromBal < amount) {
                return false;
            }
            long toBal = BALANCES.getOrDefault(to, 0L);
            if (toBal > Long.MAX_VALUE - amount) {
                return false;
            }
            long fromNext = fromBal - amount;
            long toNext = toBal + amount;
            if (fromNext == 0L) {
                BALANCES.remove(from);
            } else {
                BALANCES.put(from, fromNext);
            }
            BALANCES.put(to, toNext);
            if (!persistLocked()) {
                BALANCES.put(from, fromBal);
                if (toBal == 0L) {
                    BALANCES.remove(to);
                } else {
                    BALANCES.put(to, toBal);
                }
                return false;
            }
            return true;
        }
    }

    /**
     * 写盘 + 回读校验。校验失败返回 false（由调用方回滚内存）。
     *
     * <p>未绑定路径时只在内存里生效（不落盘）——正常流程下 {@code ServerStartedEvent}
     * 已经绑定当前存档，不会走到这里。</p>
     */
    private static boolean persistLocked() {
        if (path == null) {
            return true;
        }
        JsonObject root = new JsonObject();
        root.addProperty(KEY_VERSION, FILE_VERSION);
        JsonObject balances = new JsonObject();
        for (Map.Entry<UUID, Long> e : BALANCES.entrySet()) {
            Long v = e.getValue();
            if (v != null && v > 0L) {
                balances.addProperty(e.getKey().toString(), v);
            }
        }
        root.add(KEY_BALANCES, balances);
        JsonConfigWriter.writeJsonNow(path, root);
        JsonObject back = JsonConfigWriter.readJson(path);
        if (back == null || !back.has(KEY_BALANCES) || !back.get(KEY_BALANCES).isJsonObject()) {
            DeltaNexus.LOGGER.warn("[DN] N币余额写盘校验失败（{}）：回读结果非法，已回滚本次操作", path);
            return false;
        }
        JsonObject backBalances = back.getAsJsonObject(KEY_BALANCES);
        if (backBalances.size() != balances.size()) {
            DeltaNexus.LOGGER.warn("[DN] N币余额写盘校验失败（{}）：条目数不一致，已回滚本次操作", path);
            return false;
        }
        for (Map.Entry<String, JsonElement> e : balances.entrySet()) {
            if (!backBalances.has(e.getKey())
                    || parseLong(backBalances.get(e.getKey()), Long.MIN_VALUE)
                    != parseLong(e.getValue(), Long.MIN_VALUE)) {
                DeltaNexus.LOGGER.warn("[DN] N币余额写盘校验失败（{}）：{} 的值不一致，已回滚本次操作", path, e.getKey());
                return false;
            }
        }
        return true;
    }
}
