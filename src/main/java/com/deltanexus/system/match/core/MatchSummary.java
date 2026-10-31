package com.deltanexus.system.match.core;

/**
 * 战局列表条目快照（只读）。
 *
 * <p>这是服务端 → 客户端的列表协议载荷，也是 {@code S2CMatchListPacket} 的编码对象。
 * 字段名与既有客户端 {@code ClientMatchCommand} / {@code MatchLobbyScreen} 的读取方法
 * （{@code type()}、{@code id()}、{@code players()}、{@code maxPlayers()}、{@code phase()}、
 * {@code secondsLeft()}）严格一致，不要改名。</p>
 *
 * <p>{@code minValue}/{@code maxValue} 是 W2 经济/计分预留字段：W1 的
 * {@code MatchInstance#currentSummary} 默认给 0，W2 覆盖规则后填真实值。</p>
 *
 * @param id          战局实例 id
 * @param type        玩法类型
 * @param phase       当前阶段
 * @param players     当前人数
 * @param maxPlayers  人数上限
 * @param secondsLeft 剩余秒数（未开始/已结束按调用方语义）
 * @param minValue    预留：最小经济/分值
 * @param maxValue    预留：最大经济/分值
 */
public record MatchSummary(
        String id,
        MatchType type,
        MatchPhase phase,
        int players,
        int maxPlayers,
        int secondsLeft,
        long minValue,
        long maxValue) {
}
