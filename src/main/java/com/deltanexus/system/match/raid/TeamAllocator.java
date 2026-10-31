package com.deltanexus.system.match.raid;

import com.deltanexus.system.match.core.MatchTeam;

import java.util.Collections;
import java.util.Map;

/**
 * 队伍分配器（0.6.0Beta W2-B，纯逻辑，无 Minecraft 依赖）。
 *
 * <p>规则（与方案 §2.3 {@code team} 字段一致）：
 * <ol>
 *   <li>优先选"未满且人数最少"的队伍；并列时取 id 字典序最小，保证确定性。</li>
 *   <li>所有队伍都满、且队伍数未达 {@code maxTeams} 时，创建新队伍 {@code team-<n>}
 *       （n 从 1 递增，取第一个没被占用的名字）。</li>
 *   <li>队伍数已达 {@code maxTeams} → 返回 null（调用方把玩家放进观战/等待队列）。</li>
 * </ol>
 *
 * <p>本类只"决定 id"，不修改传入的 map、也不创建 {@link MatchTeam}：
 * 创建对象由调用方负责（{@code RaidMatchInstance.reconcileTeams}），便于单测只断言算法。</p>
 *
 * <p>边界约定：{@code teams == null} 视为空表；{@code maxTeamSize < 1} 按 1 处理；
 * {@code maxTeams <= 0} 恒返回 null（没有可用队伍）。</p>
 *
 * <p>线程模型：无状态静态工具，任何线程可安全调用。</p>
 */
public final class TeamAllocator {

    /** 新队伍 id 前缀（{@code team-1}、{@code team-2}…）。 */
    public static final String TEAM_ID_PREFIX = "team-";

    private TeamAllocator() {
    }

    /**
     * 为"下一名玩家"决定应加入的队伍 id。
     *
     * @param teams       现有队伍表（键为归一化队伍 id，值可为 null 元素，自动跳过）
     * @param maxTeamSize 每队人数上限（&lt; 1 按 1）
     * @param maxTeams    同时存在的队伍上限（&lt;= 0 恒返回 null）
     * @return 队伍 id；没有可用队伍时返回 null
     */
    public static String assign(Map<String, MatchTeam> teams, int maxTeamSize, int maxTeams) {
        int sizeLimit = Math.max(1, maxTeamSize);
        int teamLimit = Math.max(0, maxTeams);
        Map<String, MatchTeam> pool = teams == null ? Collections.emptyMap() : teams;

        String bestId = null;
        int bestCount = Integer.MAX_VALUE;
        for (MatchTeam team : pool.values()) {
            if (team == null) {
                continue;
            }
            int count = team.size();
            if (count >= sizeLimit) {
                continue;
            }
            if (count < bestCount || (count == bestCount && (bestId == null || team.id().compareTo(bestId) < 0))) {
                bestId = team.id();
                bestCount = count;
            }
        }
        if (bestId != null) {
            return bestId;
        }
        if (pool.size() >= teamLimit) {
            return null;
        }
        // 鸽笼原理：最多 pool.size() 个名字被占，所以从 1 试到 size()+1 必有一个空闲。
        for (int n = 1; n <= pool.size() + 1; n++) {
            String candidate = TEAM_ID_PREFIX + n;
            if (!pool.containsKey(candidate)) {
                return candidate;
            }
        }
        return null;
    }
}
