package com.deltanexus.system.match.party;

import java.util.UUID;

/**
 * 小队入局门槛（0.6.0Beta B11b，用户 m08885 第 2/3 条，纯逻辑无 Minecraft 依赖）。
 *
 * <p>「人数不符战局要求就无法选地图」与「队长点了开始、队员没准备就不能开」这两条规则
 * 全在这里，只吃原始数据、不碰 {@code MatchInstance} / {@code ServerPlayer}，
 * 因此可以被 GameTest 直接断言（不用造玩家、不用开世界）。</p>
 *
 * <p><b>为什么独立成一个类</b>：判定点有两处——{@code C2SMatchJoinPacket}（真正拦截）
 * 与大厅界面（置灰 + 提示文案）。两处必须同一套规则，否则会出现「界面能点、点下去被拒」
 * 或者「界面灰着、其实能进」。把它们写成纯函数是唯一能保证不漂移的做法。</p>
 *
 * <p><b>两道闸是分开的</b>：</p>
 * <ul>
 *   <li>{@code party.max_size}（{@code match/global.json}）＝<b>队伍能建多大</b>，硬上限；</li>
 *   <li>{@code team.min_size} / {@code team.max_size}（每个战局）=<b>这张图每队要多少人</b>。</li>
 * </ul>
 * <p>8 人队遇到「每队最多 4 人」的图 → 建得起来、但进不去，原因就是 {@link #REASON_TOO_LARGE}。</p>
 */
public final class PartyGate {

    /** 通过。 */
    public static final String REASON_OK = "";
    /** 只有队长能代表全队点开始。 */
    public static final String REASON_NOT_LEADER = "party_not_leader";
    /** 还有队员没点准备。 */
    public static final String REASON_NOT_READY = "party_not_ready";
    /** 队伍人数少于本图的 {@code team.min_size}。 */
    public static final String REASON_TOO_SMALL = "party_too_small";
    /** 队伍人数多于本图的 {@code team.max_size}。 */
    public static final String REASON_TOO_LARGE = "party_too_large";
    /** 有队员不在线——整队进局要求全员在线，否则「一起进」只是空话。 */
    public static final String REASON_OFFLINE = "party_offline";

    /** 大厅条目的通用阻塞原因（与队伍无关的那些，全局共享同一份，故可放进列表包）。 */
    public static final String REASON_FULL = "full";
    public static final String REASON_PHASE = "phase";
    public static final String REASON_VALUE = "value";
    public static final String REASON_WORLD = "world";

    private PartyGate() {
    }

    /**
     * 判定「这支队现在能不能由 {@code requester} 代表入局」。
     *
     * @param party       队伍（null 表示单干，直接通过）
     * @param requester   发起请求的玩家（必须是队长）
     * @param teamMinSize 本图 {@code team.min_size}（0 = 不限）
     * @param teamMaxSize 本图 {@code team.max_size}（0 = 不限）
     * @return {@link #REASON_OK} 或某个 {@code party_*} 原因
     */
    public static String check(Party party, UUID requester, int teamMinSize, int teamMaxSize) {
        if (party == null) {
            return REASON_OK;
        }
        if (!party.isOwner(requester)) {
            return REASON_NOT_LEADER;
        }
        if (!party.allOthersReady()) {
            return REASON_NOT_READY;
        }
        if (teamMinSize > 0 && party.size() < teamMinSize) {
            return REASON_TOO_SMALL;
        }
        if (teamMaxSize > 0 && party.size() > teamMaxSize) {
            return REASON_TOO_LARGE;
        }
        return REASON_OK;
    }

    /**
     * 判定「这支队进得去吗」——只看人数，不看准备状态与队长身份。
     *
     * <p>大厅是广播给所有人的，一行只有一个 {@code blockReason}，装不下「你个人是不是队长」
     * 这种每人不同的信息；所以大厅侧只做人数判断，队长/准备两条留给点下去之后的服务端拦截
     * 与客户端本地置灰。</p>
     *
     * @param partySize   队伍人数（0 或 1 表示单干）
     * @param teamMinSize 本图 {@code team.min_size}（0 = 不限）
     * @param teamMaxSize 本图 {@code team.max_size}（0 = 不限）
     * @return {@link #REASON_OK} / {@link #REASON_TOO_SMALL} / {@link #REASON_TOO_LARGE}
     */
    public static String checkSize(int partySize, int teamMinSize, int teamMaxSize) {
        if (partySize <= 1) {
            return REASON_OK;
        }
        if (teamMinSize > 0 && partySize < teamMinSize) {
            return REASON_TOO_SMALL;
        }
        if (teamMaxSize > 0 && partySize > teamMaxSize) {
            return REASON_TOO_LARGE;
        }
        return REASON_OK;
    }

    /**
     * @param playersNow 战局当前人数
     * @param maxPlayers 战局人数上限
     * @param slots      本次要占的坑位数（单干 1，整队 = 队伍人数）
     * @return 塞得下返回 true
     */
    public static boolean fits(int playersNow, int maxPlayers, int slots) {
        int cap = Math.max(1, maxPlayers);
        int need = Math.max(1, slots);
        return playersNow + need <= cap;
    }

    /**
     * 把原因映射成下发到客户端的语言键。
     *
     * @param reason {@link #check} / {@link #checkSize} 的返回值
     * @return 语言键；{@link #REASON_OK} 返回空串
     */
    public static String langKey(String reason) {
        if (reason == null || reason.isBlank()) {
            return "";
        }
        return switch (reason) {
            case REASON_NOT_LEADER -> "msg.dn.match.fail.party_not_leader";
            case REASON_NOT_READY -> "msg.dn.match.fail.party_not_ready";
            case REASON_TOO_SMALL -> "msg.dn.match.fail.party_too_small";
            case REASON_TOO_LARGE -> "msg.dn.match.fail.party_too_large";
            case REASON_OFFLINE -> "msg.dn.match.fail.party_offline";
            case REASON_FULL -> "msg.dn.match.fail.full";
            case REASON_PHASE -> "msg.dn.match.fail.phase";
            case REASON_VALUE -> "msg.dn.match.fail.value";
            case REASON_WORLD -> "msg.dn.match.fail.world";
            default -> "";
        };
    }

    /**
     * 把原因映射成大厅行里的短文案语言键（用于在战局名后面点一句）。
     *
     * @param reason 原因
     * @return 语言键；无原因返回空串
     */
    public static String shortKey(String reason) {
        if (reason == null || reason.isBlank()) {
            return "";
        }
        return switch (reason) {
            case REASON_FULL -> "gui.dn.match.block.full";
            case REASON_PHASE -> "gui.dn.match.block.phase";
            case REASON_VALUE -> "gui.dn.match.block.value";
            case REASON_WORLD -> "gui.dn.match.block.world";
            case REASON_TOO_SMALL -> "gui.dn.match.block.party_too_small";
            case REASON_TOO_LARGE -> "gui.dn.match.block.party_too_large";
            default -> "";
        };
    }
}
