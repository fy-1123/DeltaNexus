package com.deltanexus.system.match.core;

import com.deltanexus.system.DeltaNexus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 战局实例注册表（进程级单例，静态方法即入口）。
 *
 * <p>职责：登记/查询/移除 {@link MatchInstance}，为大厅列表生成快照，并在服务端 tick 里
 * 统一推进所有实例。所有方法线程安全（底层 ConcurrentHashMap）；{@link #tickAll(long)}
 * 约定只在服务端主线程调用，单个实例抛异常不会中断其它实例。</p>
 *
 * <p>W1 不负责创建战局定义对应的实例列表——那属于 W2 的配置加载；W1 提供注册/查询地基。</p>
 */
public final class MatchManager {

    private static final Map<String, MatchInstance> INSTANCES = new ConcurrentHashMap<>();
    private static final Comparator<MatchInstance> BY_ID = Comparator.comparing(MatchInstance::id);

    /** 排序快照缓存（null = 需重建）。稳态下每 tick 多个调用点共用同一实例。 */
    private static volatile List<MatchInstance> SNAPSHOT;

    /** 快照重建次数（诊断用：稳态下每 tick 不应增长）。 */
    private static final AtomicLong SNAPSHOT_REBUILDS = new AtomicLong();

    private MatchManager() {
    }

    /** 让排序快照失效（登记表任何变更后调用，下次 {@link #instances()} 会重建一次）。 */
    private static void invalidateSnapshot() {
        synchronized (INSTANCES) {
            SNAPSHOT = null;
        }
    }

    /**
     * 登记一个战局实例。同 id 覆盖旧实例（W2 重建战局时使用）；因实例 id 取自定义，
     * 覆盖前调用方应先确保旧实例已被 {@link #unregister(String)} 或不再被引用。
     *
     * @param instance 战局实例；null 时忽略
     */
    public static void register(MatchInstance instance) {
        if (instance == null) {
            return;
        }
        INSTANCES.put(instance.id(), instance);
        invalidateSnapshot();
    }

    /**
     * 移除登记（不 reset 实例本身，调用方自行决定是否回收）。
     *
     * @param id 战局 id；null 时忽略
     */
    public static void unregister(String id) {
        if (id == null) {
            return;
        }
        INSTANCES.remove(id);
        invalidateSnapshot();
    }

    /**
     * @param id 战局 id
     * @return 对应实例；null / 未登记返回 empty
     */
    public static Optional<MatchInstance> byId(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(INSTANCES.get(id));
    }

    /**
     * 按玩家反查所在战局（一个玩家同时只应在一个战局里）。
     *
     * @param playerId 玩家 UUID
     * @return 所在战局；null / 不在任何战局返回 empty
     */
    public static Optional<MatchInstance> byPlayer(UUID playerId) {
        if (playerId == null) {
            return Optional.empty();
        }
        for (MatchInstance instance : instances()) {
            if (instance.playersView().containsKey(playerId)) {
                return Optional.of(instance);
            }
        }
        return Optional.empty();
    }

    /**
     * @return 所有已登记实例的只读快照（按 id 字典序，保证客户端列表顺序稳定）
     *
     * <p>返回<b>缓存快照</b>，调用方不得修改；登记表变更（{@link #register} /
     * {@link #unregister} / {@link #clear}）后自动重建一次。稳态下多个调用点（tickAll、
     * MatchEvents、ExtractService）共用同一实例，不再每 tick 重复排序分配。</p>
     */
    public static List<MatchInstance> instances() {
        List<MatchInstance> cached = SNAPSHOT;
        if (cached != null) {
            return cached;
        }
        List<MatchInstance> snapshot;
        synchronized (INSTANCES) {
            cached = SNAPSHOT;
            if (cached != null) {
                return cached;
            }
            List<MatchInstance> list = new ArrayList<>(INSTANCES.values());
            list.sort(BY_ID);
            snapshot = List.copyOf(list);
            SNAPSHOT = snapshot;
            SNAPSHOT_REBUILDS.incrementAndGet();
        }
        return snapshot;
    }

    /** @return 排序快照重建次数（诊断用：稳态下每 tick 不应增长）。 */
    public static long snapshotRebuilds() {
        return SNAPSHOT_REBUILDS.get();
    }

    /** @return 当前时刻的列表条目快照（按 id 字典序）。 */
    public static List<MatchSummary> summaries() {
        return summaries(System.currentTimeMillis());
    }

    /**
     * @param nowMs 统一时间戳，保证同一帧内所有条目的剩余秒数一致
     * @return 列表条目快照（按 id 字典序）
     */
    public static List<MatchSummary> summaries(long nowMs) {
        List<MatchSummary> out = new ArrayList<>(INSTANCES.size());
        for (MatchInstance instance : instances()) {
            out.add(instance.currentSummary(nowMs));
        }
        return List.copyOf(out);
    }

    /**
     * 推进所有战局状态机（由服务端 ServerTickEvent 每 tick 调用）。
     *
     * @param nowMs 当前时间戳（毫秒）
     */
    public static void tickAll(long nowMs) {
        for (MatchInstance instance : instances()) {
            try {
                instance.tick(nowMs);
            } catch (RuntimeException e) {
                // 单局异常不能拖垮其它战局；战局数据保留，等待 W2/管理员处理。
                DeltaNexus.LOGGER.error("[DN] 战局 {} tick 失败，已跳过本 tick", instance.id(), e);
            }
        }
    }

    /** @return 已登记实例数（调试/测试用）。 */
    public static int size() {
        return INSTANCES.size();
    }

    /** 清空所有登记（测试/关服清理用）。 */
    public static void clear() {
        INSTANCES.clear();
        invalidateSnapshot();
    }
}
