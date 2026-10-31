package com.deltanexus.system.match.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 匹配队列（W1 地基：定义池 + 等待玩家集合 + 是否可开局的判定）。
 *
 * <p>边界：W1 只回答"这个战局现在能不能开"，不负责真正把玩家塞进战局、不负责跨服匹配、
 * 也不负责组队分组。这些属于 W2 的匹配策略；W2 可直接调用 {@link #canStart(MatchInstance)}
 * 再决定是否放行。</p>
 *
 * <p>线程模型：所有方法线程安全（ConcurrentHashMap / keySet 并发集合）；{@link #canStart}
 * 读的是实例快照，结果只代表调用瞬间。</p>
 */
public final class MatchQueue {

    private final Map<String, MatchDefinition> definitions = new ConcurrentHashMap<>();
    private final Set<UUID> waiting = ConcurrentHashMap.newKeySet();

    /**
     * 登记一个可匹配的战局定义（同 id 覆盖）。
     *
     * @param definition 战局定义；null 时忽略
     */
    public void register(MatchDefinition definition) {
        if (definition == null) {
            return;
        }
        definitions.put(definition.id(), definition);
    }

    /**
     * 注销战局定义（不清理已在该战局里的玩家——由调用方决定是否踢出）。
     *
     * @param matchId 战局定义 id；null 时忽略
     */
    public void unregister(String matchId) {
        if (matchId == null) {
            return;
        }
        definitions.remove(matchId);
    }

    /**
     * @param matchId 战局定义 id
     * @return 对应定义；null / 未登记返回 empty
     */
    public Optional<MatchDefinition> byId(String matchId) {
        if (matchId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(definitions.get(matchId));
    }

    /** @return 已登记定义的只读快照（按 id 字典序）。 */
    public List<MatchDefinition> definitions() {
        List<MatchDefinition> list = new ArrayList<>(definitions.values());
        list.sort(Comparator.comparing(MatchDefinition::id));
        return List.copyOf(list);
    }

    /**
     * 玩家进入匹配等待集合。重复加入/ null 返回 false（幂等语义由调用方决定是否提示）。
     *
     * @param player 玩家 UUID
     * @return 本次是否新加入
     */
    public boolean enqueue(UUID player) {
        if (player == null) {
            return false;
        }
        return waiting.add(player);
    }

    /**
     * 玩家离开匹配等待集合。
     *
     * @param player 玩家 UUID
     * @return 本次是否确实移除
     */
    public boolean dequeue(UUID player) {
        if (player == null) {
            return false;
        }
        return waiting.remove(player);
    }

    /**
     * @param player 玩家 UUID
     * @return 是否在匹配等待集合中
     */
    public boolean isWaiting(UUID player) {
        return player != null && waiting.contains(player);
    }

    /** @return 当前等待人数。 */
    public int waitingCount() {
        return waiting.size();
    }

    /** 清空定义池与等待集合（测试/关服清理用）。 */
    public void clear() {
        definitions.clear();
        waiting.clear();
    }

    /**
     * 判断一个战局实例现在是否满足开局条件。
     *
     * <p>条件：定义存在且 enabled；实例处于 IDLE/QUEUED；人数落在
     * [{@code minPlayers}, {@code maxPlayers}]；人数是 {@code teamSize} 的整数倍
     * （保证能均分队伍）；全员已准备。</p>
     *
     * @param instance 待判定实例
     * @return 是否可开局；instance 为 null 时 false
     */
    public boolean canStart(MatchInstance instance) {
        if (instance == null) {
            return false;
        }
        MatchDefinition def = instance.definition();
        if (def == null || !def.enabled()) {
            return false;
        }
        MatchPhase phase = instance.phase();
        if (phase != MatchPhase.IDLE && phase != MatchPhase.QUEUED) {
            return false;
        }
        int count = instance.playerCount();
        if (count < def.minPlayers() || count > def.maxPlayers()) {
            return false;
        }
        int teamSize = Math.max(1, def.teamSize());
        if (count % teamSize != 0) {
            return false;
        }
        return instance.allReady();
    }
}
