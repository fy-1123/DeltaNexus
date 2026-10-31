package com.deltanexus.system.match.core;

import java.util.Collections;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 战局阵营（队伍）：一个稳定的 id/name + 成员集合。
 *
 * <p>职责边界：W1 只提供"队伍数据容器"（加人/减人/成员快照）与 id 归一化；分队、平衡、
 * 观战席分配等算法属于 W2，本类不做任何自动分配。玩家的阵营在 {@link MatchPlayerView#teamId()}
 * 里以本类的 {@link #id()} 字符串保存，因此协议层不需要额外类型。</p>
 *
 * <p>线程模型：{@link #members()} 用 {@code ConcurrentHashMap.newKeySet()}，加人/减人可在
 * 任意线程安全并发；{@link #members()} 返回不可变快照。</p>
 */
public final class MatchTeam {

    private final String id;
    private final String name;
    private final Set<UUID> members = ConcurrentHashMap.newKeySet();

    /**
     * @param id   阵营 id（不能为 null/空白；会 trim 并转小写，作为协议与配置的稳定键）
     * @param name 展示名（可为 null，null 时回退为 id）
     * @throws IllegalArgumentException id 为 null/空白
     */
    public MatchTeam(String id, String name) {
        this.id = normalizeId(id);
        String trimmed = name == null ? null : name.trim();
        this.name = (trimmed == null || trimmed.isEmpty()) ? this.id : trimmed;
    }

    /** @return 稳定的阵营 id（全小写，永不为 null）。 */
    public String id() {
        return id;
    }

    /** @return 展示名（永不为 null，缺省等于 {@link #id()}）。 */
    public String name() {
        return name;
    }

    /**
     * 加入一名成员。
     *
     * @param uuid 玩家 UUID（null 忽略）
     * @return 真的加入成功（原本不在队伍里）才返回 true
     */
    public boolean add(UUID uuid) {
        return uuid != null && members.add(uuid);
    }

    /**
     * 移除一名成员。
     *
     * @param uuid 玩家 UUID（null 忽略）
     * @return 原本在队伍里并成功移除才返回 true
     */
    public boolean remove(UUID uuid) {
        return uuid != null && members.remove(uuid);
    }

    /** @return 是否包含该玩家；uuid 为 null 返回 false。 */
    public boolean contains(UUID uuid) {
        return uuid != null && members.contains(uuid);
    }

    /** @return 成员数量。 */
    public int size() {
        return members.size();
    }

    /** @return 是否没有成员。 */
    public boolean isEmpty() {
        return members.isEmpty();
    }

    /** @return 成员 UUID 的不可变快照（顺序不保证）。 */
    public Set<UUID> members() {
        return Collections.unmodifiableSet(Set.copyOf(members));
    }

    /** 清空成员（队伍对象本身保留）。 */
    public void clear() {
        members.clear();
    }

    /**
     * 归一化阵营 id：trim + 小写。
     *
     * @param id 原始 id
     * @return 归一化后的 id（永不为 null）
     * @throws IllegalArgumentException id 为 null/空白
     */
    public static String normalizeId(String id) {
        Objects.requireNonNull(id, "阵营 id 不能为 null");
        String key = id.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) {
            throw new IllegalArgumentException("阵营 id 不能为空");
        }
        return key;
    }

    /**
     * 按 id 比较（忽略 name 与成员）。
     *
     * @param other 另一个对象
     * @return 类型相同且 id 相同
     */
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof MatchTeam team)) {
            return false;
        }
        return id.equals(team.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "MatchTeam[" + id + "(" + name + ")," + members.size() + "人]";
    }
}
