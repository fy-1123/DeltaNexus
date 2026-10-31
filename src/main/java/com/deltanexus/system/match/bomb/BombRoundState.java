package com.deltanexus.system.match.bomb;

import java.util.Objects;
import java.util.UUID;

/**
 * 爆破单回合状态机（0.6.0Beta W4-B，纯逻辑，无 Minecraft 依赖、不读系统时钟）。
 *
 * <p>职责：只管理<b>一个回合</b>内的阶段、计时、C4 安装/拆包进度与胜负原因；
 * 队伍/比分/整场规则由 {@link BombMatchInstance} 负责。这样本类可以脱离服务端在 GameTest
 * 里用固定时间戳精确断言。</p>
 *
 * <p>阶段流转：
 * {@link BombRoundPhase#PREP} →（计时到点）{@link BombRoundPhase#ROUND}
 * →（C4 安装）{@link BombRoundPhase#BOMB_PLANTED} →（拆完/爆炸/超时/全灭）
 * {@link BombRoundPhase#ROUND_END}；整场结束用 {@link #toMatchEnd(long, BombTeam)} 直接进
 * {@link BombRoundPhase#MATCH_END}。所有推进方法都由外部 tick/交互驱动。</p>
 *
 * <p>时间约定：所有 {@code nowMs} 由调用方传入；本类不调用 {@link System#currentTimeMillis()}。
 * 秒转毫秒统一用饱和乘法，避免配置写超大数导致溢出。</p>
 *
 * <p>线程模型：非线程安全（由 {@link BombMatchInstance} 的 synchronized 方法保护）；
 * 单独做单测时按单线程使用。</p>
 */
public final class BombRoundState {

    /** 回合结束原因：回合时间耗尽且未下包（CT 胜）。 */
    public static final String REASON_TIMEOUT = "msg.dn.bomb.round.timeout";
    /** 回合结束原因：C4 爆炸（C 方胜）。 */
    public static final String REASON_EXPLODED = "msg.dn.bomb.round.exploded";
    /** 回合结束原因：C4 被拆除（CT 胜）。 */
    public static final String REASON_DEFUSED = "msg.dn.bomb.round.defused";
    /** 回合结束原因：一方全灭（对方胜）。 */
    public static final String REASON_ELIMINATED = "msg.dn.bomb.round.eliminated";

    /** 回合号（从 1 开始；0 表示尚未开始任何回合）。 */
    private int roundNumber;
    /** 当前阶段。 */
    private BombRoundPhase phase = BombRoundPhase.WAITING;
    /** 当前阶段的起始时间戳（毫秒）。 */
    private long phaseStartMs;
    /** 当前阶段的结束时间戳（毫秒）；无计时阶段等于 phaseStartMs。 */
    private long phaseEndMs;
    /** 胜方；未判定为 null。 */
    private BombTeam winner;
    /** 回合结束原因语言键；未判定为 null。 */
    private String endReasonKey;
    /** 是否已安装 C4。 */
    private boolean planted;
    /** C4 安装点坐标。 */
    private double plantX;
    private double plantY;
    private double plantZ;
    /** 下包者 UUID；未下包为 null。 */
    private UUID planter;
    /** 是否由 C4 爆炸结束本回合（区分爆炸与其它我方胜因）。 */
    private boolean exploded;
    /** 拆包进度 0..1。 */
    private double defuseProgress;
    /** 正在拆包的玩家 UUID；无人拆包为 null。 */
    private UUID defuser;

    /**
     * @param roundNumber 回合号（负数按 0 处理）
     * @param startMs     创建/起始时间戳（毫秒）
     */
    public BombRoundState(int roundNumber, long startMs) {
        this.roundNumber = Math.max(0, roundNumber);
        this.phaseStartMs = startMs;
        this.phaseEndMs = startMs;
    }

    // ------------------------------------------------------------------ 只读查询

    /** @return 当前回合阶段。 */
    public BombRoundPhase phase() {
        return phase;
    }

    /** @return 回合号（0 = 尚未开始）。 */
    public int round() {
        return roundNumber;
    }

    /** @return 当前阶段起始时间戳（毫秒）。 */
    public long phaseStartMs() {
        return phaseStartMs;
    }

    /** @return 当前阶段结束时间戳（毫秒）。 */
    public long phaseEndMs() {
        return phaseEndMs;
    }

    /** @return 本回合胜方；未判定返回 null。 */
    public BombTeam winner() {
        return winner;
    }

    /** @return 回合结束原因语言键；未判定返回 null。 */
    public String endReasonKey() {
        return endReasonKey;
    }

    /** @return 是否已安装 C4。 */
    public boolean planted() {
        return planted;
    }

    /** @return C4 安装点 X（未安装为 0）。 */
    public double plantX() {
        return plantX;
    }

    /** @return C4 安装点 Y（未安装为 0）。 */
    public double plantY() {
        return plantY;
    }

    /** @return C4 安装点 Z（未安装为 0）。 */
    public double plantZ() {
        return plantZ;
    }

    /** @return 下包者 UUID；未安装为 null。 */
    public UUID planter() {
        return planter;
    }

    /** @return 是否由 C4 爆炸结束本回合。 */
    public boolean exploded() {
        return exploded;
    }

    /** @return 拆包进度（0..1）。 */
    public double defuseProgress() {
        return defuseProgress;
    }

    /** @return 正在拆包的玩家 UUID；无人拆包为 null。 */
    public UUID defuser() {
        return defuser;
    }

    /**
     * @param nowMs 当前时间戳
     * @return 本阶段剩余毫秒（非计时阶段/已到点为 0）
     */
    public long remainingMs(long nowMs) {
        if (!hasTimer()) {
            return 0L;
        }
        return Math.max(0L, phaseEndMs - nowMs);
    }

    /**
     * @param nowMs 当前时间戳
     * @return 本阶段剩余秒数（向上取整，避免剩 0.2 秒显示 0）
     */
    public int secondsLeft(long nowMs) {
        long remaining = remainingMs(nowMs);
        if (remaining <= 0L) {
            return 0;
        }
        long seconds = (remaining + 999L) / 1_000L;
        return (int) Math.min(Integer.MAX_VALUE, seconds);
    }

    /** @return 是否允许下包（战斗阶段且尚未下包）。 */
    public boolean plantWindowOpen() {
        return phase == BombRoundPhase.ROUND && !planted;
    }

    /** @return 是否有阶段计时（PREP / ROUND / BOMB_PLANTED）。 */
    public boolean hasTimer() {
        return phase == BombRoundPhase.PREP || phase == BombRoundPhase.ROUND
                || phase == BombRoundPhase.BOMB_PLANTED;
    }

    // ------------------------------------------------------------------ 阶段推进

    /**
     * 进入准备阶段（含额外购买时间）。
     *
     * @param now              当前时间戳
     * @param prepSeconds      准备秒数（负数按 0）
     * @param extraBuySeconds  额外购买秒数（负数按 0）
     */
    public void enterPrep(long now, int prepSeconds, int extraBuySeconds) {
        long durationMs = secondsToMs((long) Math.max(0, prepSeconds) + Math.max(0, extraBuySeconds));
        this.phase = BombRoundPhase.PREP;
        this.phaseStartMs = now;
        this.phaseEndMs = saturatingAdd(now, durationMs);
    }

    /**
     * 进入战斗阶段（清除本回合 C4/拆包/胜负状态）。
     *
     * @param now          当前时间戳
     * @param roundSeconds 回合秒数（小于 1 按 1）
     */
    public void enterRound(long now, int roundSeconds) {
        this.phase = BombRoundPhase.ROUND;
        this.phaseStartMs = now;
        this.phaseEndMs = saturatingAdd(now, secondsToMs(Math.max(1, roundSeconds)));
        this.planted = false;
        this.plantX = 0;
        this.plantY = 0;
        this.plantZ = 0;
        this.planter = null;
        this.exploded = false;
        this.defuseProgress = 0;
        this.defuser = null;
        this.winner = null;
        this.endReasonKey = null;
    }

    /**
     * 安装 C4：仅当 {@link #plantWindowOpen()} 为 true 时生效（否则忽略）。
     *
     * @param now          当前时间戳
     * @param x            安装点 X
     * @param y            安装点 Y
     * @param z            安装点 Z
     * @param planter      下包者 UUID（可为 null，仅用于事件展示）
     * @param fuseSeconds  C4 引爆倒计时秒数（小于 1 按 1）
     */
    public void plant(long now, double x, double y, double z, UUID planter, int fuseSeconds) {
        if (!plantWindowOpen()) {
            return;
        }
        this.planted = true;
        this.plantX = x;
        this.plantY = y;
        this.plantZ = z;
        this.planter = planter;
        this.phase = BombRoundPhase.BOMB_PLANTED;
        this.phaseStartMs = now;
        this.phaseEndMs = saturatingAdd(now, secondsToMs(Math.max(1, fuseSeconds)));
        this.defuseProgress = 0;
        this.defuser = null;
    }

    /**
     * 推进计时。
     *
     * <p>PREP 到点 → {@link #enterRound(long, int)}；ROUND 到点 → CT 胜（超时）；
     * BOMB_PLANTED 到点 → C 方胜（爆炸）。ROUND_END / MATCH_END / WAITING 不自动流转
     * （由 {@link BombMatchInstance} 决定下一回合或整场结束）。</p>
     *
     * @param now          当前时间戳
     * @param roundSeconds 进入战斗时使用的回合秒数
     * @param fuseSeconds  C4 引爆倒计时秒数
     * @return 本次调用是否发生了阶段切换
     */
    public boolean tick(long now, int roundSeconds, int fuseSeconds) {
        switch (phase) {
            case PREP -> {
                if (now >= phaseEndMs) {
                    enterRound(now, roundSeconds);
                    return true;
                }
            }
            case ROUND -> {
                if (now >= phaseEndMs) {
                    endRound(now, BombTeam.DEFENDER, REASON_TIMEOUT);
                    return true;
                }
            }
            case BOMB_PLANTED -> {
                if (now >= phaseEndMs) {
                    this.exploded = true;
                    endRound(now, BombTeam.ATTACKER, REASON_EXPLODED);
                    return true;
                }
            }
            default -> {
                // WAITING / ROUND_END / MATCH_END 由外部驱动。
            }
        }
        return false;
    }

    /**
     * 累加拆包进度。
     *
     * <p>换人拆包会从 0 重新开始（{@link #resetDefuse()} 也会重置）；进度达到 1 时本回合
     * 立即判定 CT 胜（原因 {@link #REASON_DEFUSED}）。</p>
     *
     * @param now           当前时间戳
     * @param player        拆包玩家 UUID（null 直接无操作）
     * @param hasPliers     是否持有钳子（本类不直接用；调用方通过 neededSeconds 体现速度差异）
     * @param neededSeconds 本次拆包所需总秒数（≤0 视为立即完成）
     * @param dtSeconds     本次推进的秒数（≤0 直接无操作）
     * @return 本次调用是否「拆包完成」
     */
    public boolean defuseTick(long now, UUID player, boolean hasPliers, double neededSeconds,
                              double dtSeconds) {
        if (phase != BombRoundPhase.BOMB_PLANTED || player == null || dtSeconds <= 0) {
            return false;
        }
        if (!player.equals(defuser)) {
            // 换人拆包：进度从 0 重新累计。
            this.defuser = player;
            this.defuseProgress = 0;
        }
        if (neededSeconds <= 0) {
            this.defuseProgress = 1.0;
        } else {
            this.defuseProgress += dtSeconds / neededSeconds;
        }
        if (defuseProgress >= 1.0) {
            this.defuseProgress = 1.0;
            endRound(now, BombTeam.DEFENDER, REASON_DEFUSED);
            return true;
        }
        return false;
    }

    /**
     * 中断拆包（松开按键 / 被击杀 / 移动）：清零进度与拆包者，不影响阶段。
     */
    public void resetDefuse() {
        this.defuseProgress = 0;
        this.defuser = null;
    }

    /**
     * 判定回合胜负，进入 {@link BombRoundPhase#ROUND_END}。
     *
     * @param now       当前时间戳
     * @param winner    胜方（不能为 null，否则忽略本调用）
     * @param reasonKey 原因语言键（null 归一为空串）
     */
    public void endRound(long now, BombTeam winner, String reasonKey) {
        if (winner == null) {
            return;
        }
        this.phase = BombRoundPhase.ROUND_END;
        this.phaseStartMs = now;
        this.phaseEndMs = now;
        this.winner = winner;
        this.endReasonKey = reasonKey == null ? "" : reasonKey;
        this.defuseProgress = 0;
        this.defuser = null;
    }

    /**
     * 整场结束：进入 {@link BombRoundPhase#MATCH_END}。
     *
     * @param now    当前时间戳
     * @param winner 最终胜方（平局传 null）
     */
    public void toMatchEnd(long now, BombTeam winner) {
        this.phase = BombRoundPhase.MATCH_END;
        this.phaseStartMs = now;
        this.phaseEndMs = now;
        this.winner = winner;
        this.endReasonKey = null;
        this.defuseProgress = 0;
        this.defuser = null;
    }

    /**
     * 为下一回合复位并重新进入 PREP。
     *
     * @param now              当前时间戳
     * @param roundNumber      新回合号（负数按 0）
     * @param prepSeconds      准备秒数
     * @param extraBuySeconds  额外购买秒数
     */
    public void resetForNextRound(long now, int roundNumber, int prepSeconds, int extraBuySeconds) {
        this.roundNumber = Math.max(0, roundNumber);
        this.planted = false;
        this.plantX = 0;
        this.plantY = 0;
        this.plantZ = 0;
        this.planter = null;
        this.exploded = false;
        this.resetDefuse();
        this.winner = null;
        this.endReasonKey = null;
        enterPrep(now, prepSeconds, extraBuySeconds);
    }

    // ------------------------------------------------------------------ 内部工具

    /** 秒 → 毫秒（饱和）。 */
    private static long secondsToMs(long seconds) {
        long value = Math.max(0L, seconds);
        if (value > Long.MAX_VALUE / 1_000L) {
            return Long.MAX_VALUE;
        }
        return value * 1_000L;
    }

    /** 饱和加法。 */
    private static long saturatingAdd(long base, long delta) {
        long sum = base + delta;
        if (sum < base) {
            return Long.MAX_VALUE;
        }
        return sum;
    }

    @Override
    public String toString() {
        return "BombRoundState{round=" + roundNumber + ", phase=" + phase + ", planted=" + planted
                + ", winner=" + winner + ", reason=" + endReasonKey + '}';
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BombRoundState state)) {
            return false;
        }
        return roundNumber == state.roundNumber
                && phaseStartMs == state.phaseStartMs
                && phaseEndMs == state.phaseEndMs
                && phase == state.phase
                && winner == state.winner
                && planted == state.planted
                && exploded == state.exploded
                && Double.compare(defuseProgress, state.defuseProgress) == 0
                && Objects.equals(endReasonKey, state.endReasonKey)
                && Objects.equals(planter, state.planter)
                && Objects.equals(defuser, state.defuser);
    }

    @Override
    public int hashCode() {
        return Objects.hash(roundNumber, phase, phaseStartMs, phaseEndMs, winner, endReasonKey,
                planted, exploded, defuseProgress, planter, defuser);
    }
}
