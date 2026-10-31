package com.deltanexus.system.match.bomb;

/**
 * 爆破单回合的进程阶段（0.6.0Beta W4-B）。
 *
 * <p><b>序数即协议序号</b>：{@code S2CBombStatePacket} 直接传 {@link #ordinal()}，
 * 客户端 {@code ClientBombState} 用同一序数做文案映射，<b>禁止调整声明顺序</b>，
 * 也禁止在中间插入新常量（只能追加到末尾并同步客户端）。</p>
 *
 * <p>正常流转：
 * {@link #WAITING} → {@link #PREP} → {@link #ROUND} →（下包）{@link #BOMB_PLANTED}
 * → {@link #ROUND_END} →（下一回合回到 PREP，或整场结束）{@link #MATCH_END}。</p>
 *
 * <p>线程模型：枚举常量不可变，任意线程可安全读取。</p>
 */
public enum BombRoundPhase {

    /** 等待开局（整场尚未进入 RUNNING，或回合间尚未开始）。 */
    WAITING,
    /** 准备阶段（含额外购买时间）：可购买、不可下包/拆包。 */
    PREP,
    /** 回合战斗进行中：可下包；C4 未安装。 */
    ROUND,
    /** C4 已安装：C4 倒计时与拆包进行中。 */
    BOMB_PLANTED,
    /** 本回合已判定胜负，等待结算/下一回合。 */
    ROUND_END,
    /** 整场结束（比分达标或回合上限）。 */
    MATCH_END;

    /**
     * @return 是否处于「回合进行中」（准备、战斗、已下包）；{@link #WAITING} /
     *         {@link #ROUND_END} / {@link #MATCH_END} 返回 false。
     */
    public boolean isActive() {
        return this == PREP || this == ROUND || this == BOMB_PLANTED;
    }

    /**
     * @return 是否处于「允许交战/死亡判定」的战斗窗口（{@link #ROUND} 或
     *         {@link #BOMB_PLANTED}）；准备阶段与之外阶段返回 false。
     */
    public boolean isCombating() {
        return this == ROUND || this == BOMB_PLANTED;
    }
}
