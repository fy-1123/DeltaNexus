package com.deltanexus.system.match.bomb;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.spawner.Spawner;
import com.deltanexus.system.spawner.SpawnerManager;
import com.deltanexus.system.spawner.SpawnerWorldStore;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 爆破点位组解析（0.6.0Beta §零 D6）：把 {@code plant_points} 里的「点位组名」展开成
 * 世界里的实际坐标。
 *
 * <p>数据来源是既有刷兵配置（{@code config/deltanexus/spawners.json} +
 * {@code pointgroups.json}）：组名 → 点位名列表（{@link SpawnerWorldStore#groups()}），
 * 点位名 → 各刷兵器 {@link Spawner#points} 里的 {@link Spawner.SpawnerPoint}（x/y/z）。
 * 这样爆破的 A/B 点可以直接复用刷兵点位组，管理员不必再配一套坐标。</p>
 *
 * <p><b>规则</b>：保持 {@code groupNames} 的组顺序与组内点位顺序；同名点位只保留第一次出现；
 * 缺失的组 / 点位只记 warn 并跳过，不抛异常；空配置返回空列表。</p>
 *
 * <p><b>可测性</b>：{@link #resolve(Map, Map, List)} 是纯逻辑重载，GameTest 用假数据即可覆盖
 * 展开与去重，无需真实世界。</p>
 */
public final class BombPlantPoints {

    private BombPlantPoints() {
    }

    /**
     * 服务端世界版本：从该世界的刷兵配置里展开点位组。
     *
     * @param level      服务端世界（null 返回空列表）
     * @param groupNames 点位组名列表（null/空返回空列表）
     * @return 展开后的坐标（不可变、保持组顺序、已去重）
     */
    public static List<Vec3> resolve(ServerLevel level, List<String> groupNames) {
        if (level == null || groupNames == null || groupNames.isEmpty()) {
            return List.of();
        }
        try {
            SpawnerWorldStore store = SpawnerManager.world(level);
            if (store == null) {
                return List.of();
            }
            return resolve(store.groups(), store.spawnersMutable(), groupNames);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 爆破点位组解析失败，按空列表处理：{}", e.toString());
            return List.of();
        }
    }

    /**
     * 纯逻辑重载（GameTest 用）：组名 → 点位名 → 坐标。
     *
     * @param groups     点位组表（组名 → 点位名列表；null 视为空表）
     * @param spawners   刷兵器表（点位名可能落在任意一个刷兵器的 points 里；null 视为空表）
     * @param groupNames 要展开的组名列表（null/空返回空列表）
     * @return 展开后的坐标（不可变、保持组顺序、已去重）
     */
    public static List<Vec3> resolve(Map<String, List<String>> groups,
                                     Map<String, Spawner> spawners,
                                     List<String> groupNames) {
        if (groupNames == null || groupNames.isEmpty()) {
            return List.of();
        }
        Map<String, List<String>> groupView = groups == null ? Map.of() : groups;
        Map<String, Spawner> spawnerView = spawners == null ? Map.of() : spawners;

        Set<String> seen = new LinkedHashSet<>();
        List<Vec3> positions = new ArrayList<>();
        for (String groupName : groupNames) {
            if (groupName == null || groupName.isBlank()) {
                continue;
            }
            String key = groupName.trim();
            List<String> pointNames = groupView.get(key);
            if (pointNames == null) {
                DeltaNexus.LOGGER.warn("[DN] 爆破点位组不存在，已跳过：{}", key);
                continue;
            }
            for (String pointName : pointNames) {
                if (pointName == null || pointName.isBlank()) {
                    continue;
                }
                String name = pointName.trim();
                if (!seen.add(name)) {
                    continue;
                }
                Vec3 position = findPoint(spawnerView, name);
                if (position == null) {
                    DeltaNexus.LOGGER.warn("[DN] 爆破点位组 {} 引用的点位 {} 不存在，已跳过", key, name);
                    continue;
                }
                positions.add(position);
            }
        }
        return List.copyOf(positions);
    }

    /**
     * 在所有刷兵器的点位表里查一个点位名。
     *
     * @param spawners  刷兵器表
     * @param pointName 点位名
     * @return 坐标；不存在返回 null
     */
    private static Vec3 findPoint(Map<String, Spawner> spawners, String pointName) {
        for (Spawner spawner : spawners.values()) {
            if (spawner == null) {
                continue;
            }
            Spawner.SpawnerPoint point = spawner.points.get(pointName);
            if (point != null) {
                return new Vec3(point.x, point.y, point.z);
            }
        }
        return null;
    }
}
