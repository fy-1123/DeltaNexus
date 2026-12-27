package com.deltanexus.system.spawner;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 刷兵系统总管理器（0.6.28 重构后：数据在 {@code config/deltanexus/spawner/}，不再按世界分目录）。
 *
 * <p>遵守「零主动」：不监听加载/卸载事件；配置首次访问时懒加载（先按需从旧世界存档迁移），
 * {@code /dn reload} 时全量重读。缓存以服务端世界根目录为键。</p>
 */
public final class SpawnerManager {

    private static final Map<String, SpawnerWorldStore> STORES = new ConcurrentHashMap<>();

    private SpawnerManager() {
    }

    /** 启动生成全局配置与日志配置（全球层）；刷兵配置懒加载。 */
    public static void writeDefaultsIfMissing() {
        GlobalConfig.writeDefaultIfMissing();
        LogConfig.writeDefaultIfMissing();
    }

    // ------------------------------------------------------------------
    // 配置存储
    // ------------------------------------------------------------------

    private static String keyOf(MinecraftServer server) {
        return normalize(server.getWorldPath(LevelResource.ROOT));
    }

    private static String normalize(Path p) {
        return p.toAbsolutePath().normalize().toString();
    }

    private static Path spawnerDir() {
        return ConfigPaths.standard().dir(ConfigPaths.Module.SPAWNER);
    }

    private static SpawnerWorldStore loadStore(MinecraftServer server) {
        Path dir = spawnerDir();
        if (server != null) {
            try {
                Path legacy = server.getWorldPath(LevelResource.ROOT).resolve("deltanexus");
                SpawnerMigration.migrateIfNeeded(legacy, dir);
            } catch (RuntimeException e) {
                DeltaNexus.LOGGER.error("[DN] 刷怪器旧配置迁移异常：{}", e.toString());
            }
        }
        SpawnerWorldStore store = new SpawnerWorldStore(dir);
        store.load();
        if (!store.loadFailed()) {
            if (store.needsRewrite() || !java.nio.file.Files.exists(store.spawnersPath())) {
                store.saveNow();
            }
        }
        store.logLoadSummary();
        return store;
    }

    /** 根据世界获取（懒加载并缓存）。 */
    public static SpawnerWorldStore world(ServerLevel level) {
        return world(level == null ? null : level.getServer());
    }

    public static SpawnerWorldStore world(MinecraftServer server) {
        if (server == null) {
            return null;
        }
        String key = keyOf(server);
        SpawnerWorldStore cached = STORES.get(key);
        if (cached != null) {
            return cached;
        }
        synchronized (STORES) {
            cached = STORES.get(key);
            if (cached != null) {
                return cached;
            }
            SpawnerWorldStore store = loadStore(server);
            STORES.put(key, store);
            return store;
        }
    }

    /** 获取某服务端世界根目录对应的存储；不存在则返回 null。 */
    public static SpawnerWorldStore byFolder(Path worldFolderPath) {
        return STORES.get(normalize(worldFolderPath));
    }

    // ------------------------------------------------------------------
    // 重载
    // ------------------------------------------------------------------

    /** 全量重载：全球层配置 + 已加载的刷兵配置（/dn reload 触发）。 */
    public static void reloadAll(MinecraftServer server) {
        synchronized (STORES) {
            GlobalConfig.get().reload();
            LogConfig.get().reload();
            for (SpawnerWorldStore store : STORES.values()) {
                store.load();
                if (!store.loadFailed() && store.needsRewrite()) {
                    store.saveNow();
                }
                store.logLoadSummary();
            }
            if (server != null) {
                String key = keyOf(server);
                if (!STORES.containsKey(key)) {
                    SpawnerWorldStore store = loadStore(server);
                    if (!store.loadFailed() && !java.nio.file.Files.exists(store.spawnersPath())) {
                        store.saveNow();
                    }
                    STORES.put(key, store);
                }
            }
        }
        DeltaNexus.LOGGER.info("[DN] 刷兵系统配置热加载完成：配置目录 {}", spawnerDir());
    }

    /** 仅重读已缓存的刷兵配置（不依赖服务器实例；供通用配置页保存后调用）。 */
    public static void reloadCached() {
        synchronized (STORES) {
            for (SpawnerWorldStore store : STORES.values()) {
                store.load();
                if (!store.loadFailed() && store.needsRewrite()) {
                    store.saveNow();
                }
                store.logLoadSummary();
            }
        }
    }

    /** 关服/测试清理缓存（文件保留）。 */
    public static void clearAll() {
        STORES.clear();
    }
}
