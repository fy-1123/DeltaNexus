package com.deltanexus.system.door;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 门禁系统总管理器（0.6.0Beta B2）。
 *
 * <p>照 {@code spawner/SpawnerManager} 的「零主动」模型：不监听加载/卸载事件，配置以
 * 「世界文件夹路径」为键缓存，首次访问时懒加载，{@code /dn reload} 时全量重读。</p>
 */
public final class DoorManager {

    private static final Map<String, DoorWorldStore> STORES = new ConcurrentHashMap<>();

    private DoorManager() {
    }

    private static String keyOf(MinecraftServer server) {
        return normalize(server.getWorldPath(LevelResource.ROOT));
    }

    private static String normalize(Path p) {
        return p.toAbsolutePath().normalize().toString();
    }

    /**
     * 取世界层门禁配置（懒加载并缓存）。
     *
     * @param level 服务端世界
     * @return 该世界的配置（恒非 null）
     */
    public static DoorWorldStore world(ServerLevel level) {
        return level == null ? null : world(level.getServer());
    }

    /**
     * 取世界层门禁配置（懒加载并缓存）。
     *
     * @param server 服务端
     * @return 该世界的配置（server 为 null 时返回 null）
     */
    public static DoorWorldStore world(MinecraftServer server) {
        if (server == null) {
            return null;
        }
        String key = keyOf(server);
        return STORES.computeIfAbsent(key, k -> {
            DoorWorldStore store = new DoorWorldStore(Path.of(k));
            store.load();
            store.logLoadSummary();
            return store;
        });
    }

    /**
     * 取某世界文件夹对应的配置。
     *
     * @param worldFolderPath 世界文件夹
     * @return 已缓存的配置；未加载返回 {@code null}
     */
    public static DoorWorldStore byFolder(Path worldFolderPath) {
        return worldFolderPath == null ? null : STORES.get(normalize(worldFolderPath));
    }

    /**
     * 全量重载（{@code /dn reload} 触发）。
     *
     * @param server 服务端
     */
    public static void reloadAll(MinecraftServer server) {
        synchronized (STORES) {
            for (DoorWorldStore store : STORES.values()) {
                store.load();
            }
            if (server != null) {
                String key = keyOf(server);
                DoorWorldStore store = STORES.get(key);
                if (store == null) {
                    store = new DoorWorldStore(Path.of(key));
                    store.load();
                    STORES.put(key, store);
                }
                store.writeDefaultIfMissing();
                store.logLoadSummary();
            }
        }
    }

    /** 世界卸载时清理缓存（文件保留）。 */
    public static void clearAll() {
        STORES.clear();
    }
}
