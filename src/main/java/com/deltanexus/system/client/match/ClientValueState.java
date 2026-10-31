package com.deltanexus.system.client.match;

import com.deltanexus.system.value.ValueCalculator;

/**
 * 客户端准入价值缓存（0.6.0Beta W3-C 新增）。
 *
 * <p>服务端下发 {@code S2CMatchValuePacket} 时由包的 {@code handle} 写入本类；大厅界面
 * （{@code MatchLobbyScreen}）与 {@code /dnmatch} 只读这里，不自己保存任何价值数据。
 * 写法与 {@link ClientMatchState} 一致：全静态、{@code volatile}、快照做不可变副本
 * （网络线程写、渲染线程读）。</p>
 *
 * <p><b>本类只做展示</b>：{@link Value#meetsAccess()} 只是界面的“预计可入场”提示，
 * 真准入判定永远在服务端 {@code C2SMatchJoinPacket} 里做。</p>
 */
public final class ClientValueState {

    /**
     * 一次价值快照。
     *
     * @param matchId 目标战局 id；空串 = 没有可用数据（服务端下发 {@code none()}）
     * @param total   已携带准入价值（≥0）
     * @param min     准入下限（含，≥0）
     * @param max     准入上限（含）；{@code Long.MAX_VALUE} = 不限
     * @param allowed 服务端预判是否满足准入（仅展示）
     */
    public record Value(String matchId, long total, long min, long max, boolean allowed) {

        /** 空快照：还没有收到服务端数据。 */
        public static final Value EMPTY = new Value("", 0L, 0L, 0L, false);

        /** @return 是否有可用数据（服务端回的是 {@code none()} 时为 false） */
        public boolean hasData() {
            return matchId != null && !matchId.isEmpty();
        }

        /** @return 界面提示“预计可入场”（上限不限时只看下限；无数据恒 false） */
        public boolean meetsAccess() {
            return hasData() && ValueCalculator.meetsAccess(total, min, max);
        }
    }

    /** 最近一次收到的价值快照（永远非 {@code null}）。 */
    private static volatile Value value = Value.EMPTY;

    private ClientValueState() {
    }

    /**
     * 写入一次快照（网络线程调用）。
     *
     * @param matchId 目标战局 id；空串 = 无数据
     * @param total   已携带准入价值
     * @param min     准入下限
     * @param max     准入上限（{@code Long.MAX_VALUE} = 不限）
     * @param allowed 服务端预判是否可入场
     */
    public static void set(String matchId, long total, long min, long max, boolean allowed) {
        long safeMax = max <= 0L ? Long.MAX_VALUE : max;
        value = new Value(
                matchId == null ? "" : matchId,
                Math.max(0L, total),
                Math.max(0L, min),
                safeMax,
                allowed);
    }

    /** @return 当前快照（永远非 {@code null}） */
    public static Value value() {
        return value;
    }

    /** @return 是否拿到过有效数据（服务端 {@code none()} 后为 false） */
    public static boolean received() {
        return value.hasData();
    }

    /** 清空缓存（断线 / 退服时调用）。 */
    public static void clear() {
        value = Value.EMPTY;
    }
}
