package com.deltanexus.system.extract;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 撤离点「拉杆/按钮」进度（W14，用户反馈：撤离点拉杆不只是拉杆，按钮也算）。
 *
 * <p>按「撤离点 id + 全局点位名」记已激活状态：同一个点位重复点击不会重复计数。
 * 战局维度内不回收/不回滚，战局结束或重载配置时整体清理。</p>
 *
 * <p>纯逻辑（无 Minecraft 依赖），便于在 GameTest 里直接验证。</p>
 */
public final class ExtractLeverProgress {

    /** key = 战局 id + '\u0000' + 撤离点 id → 已激活的全局点位名集合。 */
    private static final Map<String, Set<String>> TRIGGERED = new ConcurrentHashMap<>();

    private ExtractLeverProgress() {
    }

    /**
     * 记录一个点位被激活。
     *
     * @param matchId   战局 id
     * @param pointId   撤离点 id
     * @param pointName 全局点位名（刷兵点组内的点名，含来源刷兵器名）
     * @return 该撤离点当前已激活的去重点位数（0 表示参数非法）
     */
    public static int trigger(String matchId, String pointId, String pointName) {
        if (blank(matchId) || blank(pointId) || blank(pointName)) {
            return 0;
        }
        Set<String> set = TRIGGERED.computeIfAbsent(key(matchId, pointId),
                ignored -> ConcurrentHashMap.newKeySet());
        set.add(pointName.trim());
        return set.size();
    }

    /**
     * @param matchId 战局 id
     * @param pointId 撤离点 id
     * @return 已激活的去重点位数
     */
    public static int count(String matchId, String pointId) {
        if (blank(matchId) || blank(pointId)) {
            return 0;
        }
        Set<String> set = TRIGGERED.get(key(matchId, pointId));
        return set == null ? 0 : set.size();
    }

    /**
     * 需求是否达成（永久有效，不回滚）。
     *
     * <p>{@code needAll=true} → 全部点位；否则优先按 {@code needCount}，未配置则等同全部。</p>
     *
     * @param activated 已激活数
     * @param total     点位总数
     * @param needAll   是否需要全部
     * @param needCount 需要的数量（&lt;=0 表示未配置）
     * @return 是否达成
     */
    public static boolean satisfied(int activated, int total, boolean needAll, int needCount) {
        if (total <= 0) {
            return false;
        }
        if (needAll) {
            return activated >= total;
        }
        int need = needCount <= 0 ? total : Math.min(needCount, total);
        return activated >= need;
    }

    /** 清理某个战局的全部进度（战局结束/强制停止时调用）。 */
    public static void clearRaid(String matchId) {
        if (blank(matchId)) {
            return;
        }
        String prefix = matchId.trim() + '\u0000';
        TRIGGERED.keySet().removeIf(key -> key.startsWith(prefix));
    }

    /** 清理某战局某个撤离点的全部拉闸进度（round_end 一轮结束后重置，等待下一次拉闸）。 */
    public static void clearPoint(String matchId, String pointId) {
        if (blank(matchId) || blank(pointId)) {
            return;
        }
        TRIGGERED.remove(key(matchId, pointId));
    }

    /** 清理全部进度（配置热重载 / GameTest）。 */
    public static void clearAll() {
        TRIGGERED.clear();
    }

    private static String key(String matchId, String pointId) {
        return matchId.trim() + '\u0000' + pointId.trim();
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
