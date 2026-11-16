package com.deltanexus.system.match.core;

/**
 * 大厅列表条目（0.6.0Beta W12 拆系统）。
 *
 * <p>与 {@link MatchSummary}（只描述「正在跑的战局」）不同，本记录描述的是
 * <b>大厅要展示的一行</b>：一个 {@code enabled} 的定义 + 它当前的运行状态。没有活实例时
 * {@code status = NOT_STARTED}、人数 0，但 {@code joinable} <b>仍可能为 true</b>——B10c 起
 * 「未开始」也算可加入，点下去由服务端自动开局（用户 m06802 拍板）。</p>
 *
 * <p>字段全部是「展示所需的最小集合」，不含出生点、战利品、队伍等重数据；网络包
 * {@code S2CMatchListPacket} 按此顺序编码。</p>
 *
 * @param id          战局定义 id（文件名主干，{@code [a-z0-9_-]{1,64}}）
 * @param type        所属系统（{@link MatchType#RAID} / {@link MatchType#BOMB}）
 * @param displayName 已解析的展示名（配置字面量；旧翻译键已回退为 id，见 {@link MatchNames}）
 * @param status      展示状态（未开始 / 进行中 / 已结束）
 * @param phase       内部阶段（客户端画准备/结算细节时用）
 * @param players     当前人数（无实例时 0）
 * @param maxPlayers  人数上限（无实例时取定义的 max_players）
 * @param secondsLeft 剩余秒数（无实例或非 RUNNING 时 0）
 * @param joinable    大厅是否允许点「加入」（未开始且未满 / 进行中 + 中途加入窗口内且未满）
 * @param minValue    准入价值下限（0 = 不限）
 * @param maxValue    准入价值上限（{@link Long#MAX_VALUE} = 不限）
 */
public record MatchLobbyEntry(String id, MatchType type, String displayName, MatchStatus status,
                              MatchPhase phase, int players, int maxPlayers, int secondsLeft,
                              boolean joinable, long minValue, long maxValue) {

    public MatchLobbyEntry {
        id = id == null ? "" : id.trim();
        type = type == null ? MatchType.RAID : type;
        displayName = displayName == null || displayName.isBlank() ? id : displayName;
        status = status == null ? MatchStatus.NOT_STARTED : status;
        phase = phase == null ? MatchPhase.IDLE : phase;
        players = Math.max(0, players);
        maxPlayers = Math.max(0, maxPlayers);
        secondsLeft = Math.max(0, secondsLeft);
        minValue = Math.max(0L, minValue);
        maxValue = Math.max(0L, maxValue);
    }

    /**
     * 空条目（只有 id 与系统，其余按「未开始」兜底）。
     *
     * @param id   战局 id
     * @param type 所属系统
     * @return 未开始条目
     */
    public static MatchLobbyEntry notStarted(String id, MatchType type) {
        return new MatchLobbyEntry(id, type, id, MatchStatus.NOT_STARTED, MatchPhase.IDLE,
                0, 0, 0, false, 0L, 0L);
    }

    /**
     * @return 是否已结束（结算中/已结束）
     */
    public boolean ended() {
        return status == MatchStatus.ENDED;
    }

    /**
     * @return 是否进行中
     */
    public boolean running() {
        return status == MatchStatus.RUNNING;
    }

    /**
     * @return 人数展示文本，形如 {@code 3/8}
     */
    public String playersText() {
        return players + "/" + maxPlayers;
    }
}
