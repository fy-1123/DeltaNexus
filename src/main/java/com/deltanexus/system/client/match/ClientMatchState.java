package com.deltanexus.system.client.match;

import com.deltanexus.system.match.core.MatchLobbyEntry;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchType;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端战局缓存（0.6.0Beta W1-D / W2-D）。
 *
 * <p>服务端下发 {@code S2CMatchListPacket} / {@code S2CMatchStatePacket} / {@code S2CMatchJoinResultPacket}
 * 时由包的 {@code handle} 写入本类；大厅界面（{@code MatchLobbyScreen}）、战局 HUD
 * （{@code MatchHudOverlay}）与客户端命令 {@code /dnmatch} 只读这里，不自己保存任何战局数据。
 * 写法与 {@code TradeClientState} 一致：全静态、{@code volatile}、列表做不可变副本
 * （网络线程写、渲染线程读）。</p>
 *
 * <p>「自己在哪个战局」由服务端状态包确认；「是否已准备」在协议里没有对应字段，
 * 所以由界面/命令按「上次发出的意图」本地乐观记录。{@link #clear()} 只用于断线 / 退服时整体清空。</p>
 *
 * <p>W2-D 新增 {@link JoinResult}：加入请求的原始回执（成功/失败原因键/携带价值/准入区间），
 * 大厅用它拼「准入价值 12,400 / 0 ~ 20,000」明细，HUD 用它显示准入价值。</p>
 */
public final class ClientMatchState {

    /**
     * 最近一次加入请求的服务端回执（W2-D）。
     *
     * @param matchId      目标战局 id
     * @param success      是否加入成功
     * @param reasonKey    失败原因语言键（成功时为空串）
     * @param carriedValue 服务端算出的玩家携带价值
     * @param minValue     目标战局准入下限
     * @param maxValue     目标战局准入上限（{@code Long.MAX_VALUE} = 不限）
     */
    public record JoinResult(String matchId, boolean success, String reasonKey,
                             long carriedValue, long minValue, long maxValue) {
    }

    /** RAID 大厅列表（永远非 null，元素非 null；W12 起按系统分表）。 */
    private static volatile List<MatchLobbyEntry> raidEntries = List.of();
    /** BOMB 大厅列表（永远非 null，元素非 null；W12 起按系统分表）。 */
    private static volatile List<MatchLobbyEntry> bombEntries = List.of();
    /** 是否收到过列表快照（区分「还没收到」与「已收到但为空」）。 */
    private static volatile boolean arrived = false;
    /** 哪些系统收到过快照（按系统判断「首次打开要不要主动请求」）。 */
    private static volatile boolean raidArrived = false;
    private static volatile boolean bombArrived = false;

    /** 自己所在战局 id；空串表示不在任何战局里。 */
    private static volatile String selfMatchId = "";
    /** 自己所在战局的阶段序号（{@code MatchPhase.ordinal()}，-1 = 未知）。 */
    private static volatile int selfPhaseOrdinal = -1;
    /** 自己所在队伍 id；空串表示未分队。 */
    private static volatile String selfTeamId = "";
    /** 自己所在战局剩余秒数（服务端同步，0 = 无倒计时）。 */
    private static volatile int selfSecondsLeft = 0;
    /** 状态包到达时间戳（毫秒），用于本地推算倒计时（{@link #selfSecondsLeftLive()}）。 */
    private static volatile long selfSyncedAtMs = 0L;
    /** 本地乐观记录的「已准备」状态（状态包里没有 ready 字段）。 */
    private static volatile boolean ready = false;

    /** 最近一次加入请求的回执（null = 本次登录还没请求过）。 */
    private static volatile JoinResult joinResult = null;

    /** 最近一次失败原因（界面用 warning 色显示；空串 = 无错误）。 */
    private static volatile String lastError = "";

    private ClientMatchState() {
    }

    // ------------------------------------------------------------------
    // 战局列表
    // ------------------------------------------------------------------

    /**
     * 接收服务端某个系统的列表快照：内部做不可变副本并过滤 null；null / 空列表都视为「空」。
     *
     * @param type  系统（null 视为 {@link MatchType#RAID}）
     * @param list  条目（可空）
     */
    public static void setEntries(MatchType type, List<MatchLobbyEntry> list) {
        List<MatchLobbyEntry> copy;
        if (list == null || list.isEmpty()) {
            copy = List.of();
        } else {
            List<MatchLobbyEntry> builder = new ArrayList<>(list.size());
            for (MatchLobbyEntry entry : list) {
                if (entry != null) {
                    builder.add(entry);
                }
            }
            copy = List.copyOf(builder);
        }
        if (type == MatchType.BOMB) {
            bombEntries = copy;
            bombArrived = true;
        } else {
            raidEntries = copy;
            raidArrived = true;
        }
        arrived = true;
        // 新数据到手，旧失败原因已过期。
        lastError = "";
    }

    /**
     * 某个系统最近一次收到的列表（不可变；未收到时为空列表）。
     *
     * @param type 系统（null 视为 RAID）
     * @return 条目列表
     */
    public static List<MatchLobbyEntry> entries(MatchType type) {
        return type == MatchType.BOMB ? bombEntries : raidEntries;
    }

    /** RAID 系统的最近一次列表（兼容旧调用点）。 */
    public static List<MatchLobbyEntry> entries() {
        return raidEntries;
    }

    /** 是否收到过列表快照（用于界面判断「首次打开要不要主动请求」）。 */
    public static boolean arrived() {
        return arrived;
    }

    /**
     * @param type 系统（null 视为 RAID）
     * @return 该系统的快照是否到达过
     */
    public static boolean arrived(MatchType type) {
        return type == MatchType.BOMB ? bombArrived : raidArrived;
    }

    // ------------------------------------------------------------------
    // 自己所在战局
    // ------------------------------------------------------------------

    /**
     * 接收服务端下发的「自己所在战局」状态。
     *
     * @param matchId     战局 id；null / 空串表示已不在任何战局（等价于 {@link #clearSelf()}）
     * @param phaseOrdinal {@code MatchPhase.ordinal()}，-1 = 未知
     * @param teamId      队伍 id，可空
     * @param secondsLeft 剩余秒数
     */
    public static void setSelf(String matchId, int phaseOrdinal, String teamId, int secondsLeft) {
        if (matchId == null || matchId.isEmpty()) {
            clearSelf();
            return;
        }
        boolean switched = !matchId.equals(selfMatchId);
        selfMatchId = matchId;
        selfPhaseOrdinal = phaseOrdinal;
        selfTeamId = teamId == null ? "" : teamId;
        selfSecondsLeft = Math.max(0, secondsLeft);
        selfSyncedAtMs = System.currentTimeMillis();
        if (switched) {
            // 换了一个战局，旧的准备意图不再成立。
            ready = false;
        }
    }

    /** 是否已在某个战局里。 */
    public static boolean hasSelf() {
        return !selfMatchId.isEmpty();
    }

    public static String selfMatchId() {
        return selfMatchId;
    }

    public static int selfPhaseOrdinal() {
        return selfPhaseOrdinal;
    }

    public static String selfTeamId() {
        return selfTeamId;
    }

    /** 服务端同步时的剩余秒数（会随状态包刷新）。 */
    public static int selfSecondsLeft() {
        return selfSecondsLeft;
    }

    /**
     * 按本地时钟推算的剩余秒数（只对 RUNNING 生效）。
     *
     * <p>状态包不是每 tick 都发，直接拿 {@link #selfSecondsLeft()} 画 HUD 会看到僵死倒计时；
     * 这里用「同步时刻 + 本地流逝」外推，下次状态包到达时自动回正。非 RUNNING 阶段
     * （准备期由服务端结算、结算期无意义）原样返回同步值。</p>
     */
    public static int selfSecondsLeftLive() {
        int base = selfSecondsLeft;
        if (base <= 0 || selfSyncedAtMs <= 0L) {
            return base;
        }
        if (selfPhaseOrdinal != MatchPhase.RUNNING.ordinal()) {
            return base;
        }
        long elapsedSeconds = (System.currentTimeMillis() - selfSyncedAtMs) / 1000L;
        if (elapsedSeconds <= 0L) {
            return base;
        }
        return (int) Math.max(0L, (long) base - elapsedSeconds);
    }

    /** 本地乐观记录的「已准备」状态（服务端状态包里没有该字段）。 */
    public static boolean ready() {
        return ready;
    }

    /** 记录「已准备」意图（与发出的 {@code C2SMatchReadyPacket} 保持一致）。 */
    public static void setReady(boolean value) {
        ready = value;
    }

    /** 清空「自己所在战局」信息（离开成功 / 服务端说已不在局内时调用）。 */
    public static void clearSelf() {
        selfMatchId = "";
        selfPhaseOrdinal = -1;
        selfTeamId = "";
        selfSecondsLeft = 0;
        selfSyncedAtMs = 0L;
        ready = false;
        joinResult = null;
    }

    // ------------------------------------------------------------------
    // 加入回执（W2-D）
    // ------------------------------------------------------------------

    /**
     * 接收加入结果回执：成功清空错误，失败把原因翻译后写进 {@link #lastError()}。
     *
     * <p>失败时只翻译原因本身（不含区间数值），区间明细由大厅界面
     * 读 {@link #joinResult()} 拼 {@code msg.dn.match.fail.value.detail}，HUD 直接读数值。</p>
     */
    public static void setJoinResult(String matchId, boolean success, String reasonKey,
                                     long carriedValue, long minValue, long maxValue) {
        joinResult = new JoinResult(matchId == null ? "" : matchId, success,
                reasonKey == null ? "" : reasonKey,
                Math.max(0L, carriedValue), Math.max(0L, minValue), Math.max(0L, maxValue));
        if (success) {
            lastError = "";
            return;
        }
        String key = joinResult.reasonKey().isEmpty()
                ? "msg.dn.match.fail.phase" : joinResult.reasonKey();
        lastError = Component.translatable(key).getString();
    }

    /** 最近一次加入请求的回执（null = 还没请求过）。 */
    public static JoinResult joinResult() {
        return joinResult;
    }

    /** 丢弃旧的加入回执（新的加入请求发出时调用，避免界面显示上一次的失败/价值）。 */
    public static void clearJoinResult() {
        joinResult = null;
    }

    // ------------------------------------------------------------------
    // 错误与整体清空
    // ------------------------------------------------------------------

    /** 最近一次失败原因（空串 = 无）。 */
    public static String lastError() {
        return lastError;
    }

    /** 记录失败原因，供大厅界面与 {@code /dnmatch} 显示。 */
    public static void setLastError(String message) {
        lastError = message == null ? "" : message;
    }

    /** 断线 / 退服时整体清空（列表、自己、回执、错误）。 */
    public static void clear() {
        raidEntries = List.of();
        bombEntries = List.of();
        arrived = false;
        raidArrived = false;
        bombArrived = false;
        clearSelf();
        lastError = "";
    }
}
