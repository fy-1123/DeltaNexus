package com.deltanexus.system.spawner;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 刷怪器配置迁移（0.6.28）：旧世界存档 {@code saves/<世界>/deltanexus/spawners.json} +
 * {@code pointgroups.json} → 新配置目录 {@code config/deltanexus/spawner/}。
 *
 * <p>规则：</p>
 * <ul>
 *   <li>新配置已存在（{@code spawner/spawners.json}）→ 什么都不做；</li>
 *   <li>旧文件不存在 → 什么都不做（视为新服，管理页/首次保存会生成空配置）；</li>
 *   <li>旧 {@code spawners.json} 存在但解析失败 → 不迁移、不写新配置，日志报错（原文件保留）；</li>
 *   <li>旧 {@code pointgroups.json} 解析失败 → 忽略点组（日志警告），继续迁移刷兵器；</li>
 *   <li>旧文件原地只读保留，不删除、不改名。</li>
 * </ul>
 */
public final class SpawnerMigration {

    private SpawnerMigration() {
    }

    /**
     * 按需迁移。
     *
     * @param legacyDir  旧目录（{@code saves/<世界>/deltanexus}）
     * @param spawnerDir 新目录（{@code config/deltanexus/spawner}）
     * @return 是否完成了一次迁移
     */
    public static boolean migrateIfNeeded(Path legacyDir, Path spawnerDir) {
        if (legacyDir == null || spawnerDir == null) {
            return false;
        }
        Path newSpawners = spawnerDir.resolve("spawners.json");
        if (Files.exists(newSpawners)) {
            return false;
        }
        Path oldSpawners = legacyDir.resolve("spawners.json");
        if (!Files.exists(oldSpawners)) {
            return false;
        }
        JsonObject sRoot = JsonConfigWriter.readJson(oldSpawners);
        if (sRoot == null) {
            DeltaNexus.LOGGER.error("[DN] 刷怪器旧配置 {} 解析失败，跳过迁移（文件保留）", oldSpawners);
            return false;
        }
        Path oldGroups = legacyDir.resolve("pointgroups.json");
        JsonObject gRoot = null;
        if (Files.exists(oldGroups)) {
            gRoot = JsonConfigWriter.readJson(oldGroups);
            if (gRoot == null) {
                DeltaNexus.LOGGER.warn("[DN] 刷怪器旧点组 {} 解析失败，本次迁移忽略点组", oldGroups);
            }
        }
        SpawnerWorldStore store = new SpawnerWorldStore(spawnerDir);
        store.importRoots(sRoot, gRoot);
        boolean ok = store.saveNow();
        if (ok) {
            DeltaNexus.LOGGER.info("[DN] 刷怪器配置已迁移：{} + {} → {}（刷兵器 {} / 点位 {} / 点组 {}；旧文件保留）",
                    oldSpawners, oldGroups, spawnerDir,
                    store.spawnersMutable().size(), store.points().size(), store.groups().size());
            for (String note : store.loadNotes()) {
                DeltaNexus.LOGGER.warn("[DN] 刷怪器迁移提示：{}", note);
            }
        } else {
            DeltaNexus.LOGGER.error("[DN] 刷怪器配置迁移写盘失败：{}", spawnerDir);
        }
        return ok;
    }
}
