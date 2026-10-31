package com.deltanexus.system.match.core;

/**
 * 战局生命周期阶段。
 *
 * <p>正常流转：{@link #IDLE} → {@link #QUEUED} → {@link #PREPARING} → {@link #RUNNING}
 * → {@link #SETTLING} → {@link #ENDED}；异常结束由 {@code MatchInstance#forceStop} 直接进入
 * {@link #ENDED}；{@code MatchInstance#reset} 回到 {@link #IDLE}。</p>
 *
 * <p>为什么不叫 WAITING：客户端（{@code MatchLobbyScreen.phaseLabel}）按枚举名做文案映射，
 * 已有的 W1 客户端文件约定就是 PREPARING，改名会破坏客户端契约。</p>
 *
 * <p>线程模型：枚举常量不可变，可被任意线程读取。</p>
 */
public enum MatchPhase {
    /** 空闲：无玩家，等待加入。 */
    IDLE,
    /** 排队/招募：已有玩家但未全部准备。 */
    QUEUED,
    /** 准备中：人数已满足且全员准备，倒计时进入正式开局。 */
    PREPARING,
    /** 进行中：正式计时。 */
    RUNNING,
    /** 结算中：胜负已定，等待清场/发奖。 */
    SETTLING,
    /** 已结束。 */
    ENDED;

    /**
     * @return 战局是否处于「占用中」阶段（{@link #QUEUED} / {@link #PREPARING} /
     *         {@link #RUNNING} / {@link #SETTLING}）；{@link #IDLE} 与 {@link #ENDED} 返回 false。
     */
    public boolean isActive() {
        return this == QUEUED || this == PREPARING || this == RUNNING || this == SETTLING;
    }

    /**
     * 按序号安全取阶段（客户端通过网络收到的 ordinal 使用）。
     *
     * @param ordinal 阶段序号，越界或负数视为未知
     * @return 对应阶段；未知返回 {@link #IDLE}
     */
    public static MatchPhase byOrdinal(int ordinal) {
        MatchPhase[] all = values();
        if (ordinal < 0 || ordinal >= all.length) {
            return IDLE;
        }
        return all[ordinal];
    }
}
