package com.deltanexus.system.match.core;

import java.util.Objects;
import java.util.UUID;

/**
 * 战局内单个玩家的可变视图。
 *
 * <p>职责边界：只存"这场战局里这个玩家的状态"，不缓存背包/血量等 Player 数据（那些仍归
 * 玩家自身与 W2 的规则模块）；{@link #teamId()} / {@link #ready()} 均为可空/可写字段，
 * 由 {@code MatchInstance} 与 W2 规则更新。</p>
 *
 * <p>线程模型：字段非 volatile，约定只在服务端主线程读写；{@link #statusLine()} 加
 * synchronized 以支持 GUI/调试的并发读取。</p>
 */
public final class MatchPlayerView {

    private final UUID uuid;
    private final String matchId;
    private final long joinedAtMs;
    private String teamId;
    private String preferredTeamId;
    private boolean ready;
    private int deathCount;

    /**
     * @param uuid       玩家 UUID（不能为 null）
     * @param matchId    所属战局 id（可为 null，表示尚未绑定）
     * @param joinedAtMs 加入时间戳（毫秒）
     */
    public MatchPlayerView(UUID uuid, String matchId, long joinedAtMs) {
        this.uuid = Objects.requireNonNull(uuid, "uuid 不能为 null");
        this.matchId = matchId;
        this.joinedAtMs = joinedAtMs;
    }

    /** @return 玩家 UUID。 */
    public UUID uuid() {
        return uuid;
    }

    /** @return 所属战局 id；未绑定返回 null。 */
    public String matchId() {
        return matchId;
    }

    /** @return 加入时间戳（毫秒）。 */
    public long joinedAtMs() {
        return joinedAtMs;
    }

    /** @return 阵营 id；未分队返回 null。 */
    public synchronized String teamId() {
        return teamId;
    }

    /** 设置阵营 id；传 null 表示未分队。 */
    public synchronized void setTeamId(String teamId) {
        this.teamId = teamId;
    }

    /**
     * @return 「进局后想跟谁一队」的偏好 id（B11b，用户 m08885 第 2 条）。
     *         整队加入时由服务端写成小队 id；null = 无偏好（走 {@code TeamAllocator} 自动分配）。
     */
    public synchronized String preferredTeamId() {
        return preferredTeamId;
    }

    /**
     * 设置同阵营偏好；传 null 清除。
     *
     * <p><b>这只是「偏好」不是「结果」</b>：{@code RaidMatchInstance.assignTeams()} 会先尝试
     * 把同偏好的玩家整组塞进同一个 {@code team-&lt;n&gt;}，塞不下（超 {@code team.max_size}
     * 或超过 {@code team.max_teams}）时放弃该组偏好并回落到自动分配。所以
     * {@link #teamId()} 与它不保证一致。</p>
     */
    public synchronized void setPreferredTeamId(String preferredTeamId) {
        this.preferredTeamId = preferredTeamId == null || preferredTeamId.isBlank()
                ? null : preferredTeamId.trim();
    }

    /** @return 是否已准备。 */
    public synchronized boolean ready() {
        return ready;
    }

    /** 设置准备状态。 */
    public synchronized void setReady(boolean ready) {
        this.ready = ready;
    }

    /** @return 本局死亡次数（W1 只存计数，死亡判定/惩罚归 W2）。 */
    public synchronized int deathCount() {
        return deathCount;
    }

    /** 设置死亡次数；负数按 0 处理。 */
    public synchronized void setDeathCount(int deathCount) {
        this.deathCount = Math.max(0, deathCount);
    }

    /** 死亡次数 +1 并返回新值。 */
    public synchronized int incrementDeathCount() {
        return ++deathCount;
    }

    /** @return 供日志/调试使用的一行摘要（不参与业务判断）。 */
    public synchronized String statusLine() {
        return uuid + "[" + (teamId == null ? "未分队" : teamId) + "," + (ready ? "已准备" : "未准备")
                + ",death=" + deathCount
                + (preferredTeamId == null ? "" : ",want=" + preferredTeamId) + "]";
    }
}
