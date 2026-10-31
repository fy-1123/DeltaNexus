package com.deltanexus.system.extract;

/**
 * 撤离点计时状态机（0.6.0Beta W3-B，对应方案 §5.1 / §5.2）。
 *
 * <p><b>纯逻辑</b>：不依赖任何 Minecraft 类，便于 GameTest 直接单测。语义：</p>
 * <ul>
 *   <li>{@link Phase#WAITING_WARMUP} —— 玩家在区域内、{@code warmup_seconds} 尚未走完；离开区域即从头计时；</li>
 *   <li>{@link Phase#WAITING_REQUIREMENT} —— 等待时间已过但前置需求未满足；</li>
 *   <li>{@link Phase#COUNTING} —— 需求已满足，{@code stay_seconds} 连续计时中；需求一旦丢失或离开区域，
 *       计时<b>立刻清零</b>（回到 {@link Phase#WAITING_REQUIREMENT} / {@link Phase#WAITING_WARMUP}）；</li>
 *   <li>{@link Phase#DONE} —— 连续待满，等待上层执行撤离结算；终态不可逆
 *       （结算失败需上层显式 {@code ExtractService.invalidateAll()} 重建）。</li>
 * </ul>
 *
 * <p>线程模型：{@link State} 不可变，可跨线程传递；状态推进由服务端主线程负责。</p>
 */
public final class ExtractTimer {

    /**
     * 撤离点计时阶段。
     *
     * <p>序数即网络协议里的 {@code phaseOrdinal}，客户端
     * {@code ClientExtractState.PHASE_WAITING_WARMUP .. PHASE_DONE} 与之对齐，
     * <b>新增阶段只能追加在末尾</b>。</p>
     */
    public enum Phase {
        /** 开启前等待（玩家在区域内）。 */
        WAITING_WARMUP,
        /** 等待时间已过，等待前置需求满足。 */
        WAITING_REQUIREMENT,
        /** 需求已满足，连续停留计时中。 */
        COUNTING,
        /** 已待满，等待撤离结算。 */
        DONE
    }

    /**
     * 某个玩家在某个撤离点上的计时状态。
     *
     * @param phase        当前阶段（永不 null）
     * @param phaseStartMs 当前阶段的起始时间（毫秒时间戳）
     * @param stayStartMs  连续停留的起始时间；未在计时时为 {@code 0}
     */
    public record State(Phase phase, long phaseStartMs, long stayStartMs) {

        public State {
            if (phase == null) {
                phase = Phase.WAITING_WARMUP;
            }
            if (phaseStartMs < 0L) {
                phaseStartMs = 0L;
            }
            if (stayStartMs < 0L) {
                stayStartMs = 0L;
            }
        }

        /**
         * 构造「刚进入区域」的初始状态。
         *
         * @param nowMs 当前毫秒时间戳
         * @return 处于 {@link Phase#WAITING_WARMUP} 的初始状态
         */
        public static State initial(long nowMs) {
            return new State(Phase.WAITING_WARMUP, Math.max(0L, nowMs), 0L);
        }

        /** @return 是否已待满（终态）。 */
        public boolean done() {
            return phase == Phase.DONE;
        }

        /** @return 是否处于连续停留计时中。 */
        public boolean counting() {
            return phase == Phase.COUNTING;
        }
    }

    private ExtractTimer() {
    }

    /**
     * 推进一次状态。
     *
     * <p>调用约定：每 tick（或每 10 tick 的判定节拍）对每个「在局玩家 × 该局引用撤离点」调用一次；
     * {@code inRegion} 与 {@code requirementOk} 由调用方按自己的判定节拍提供（可缓存）。</p>
     *
     * @param prev          上一状态（可为 null = 首次进入）
     * @param nowMs         当前毫秒时间戳
     * @param warmupMs      开启前等待毫秒数（≤0 表示无需等待）
     * @param stayMs        需连续待满的毫秒数（≤0 表示立即完成）
     * @param inRegion      玩家当前是否在撤离点范围内（维度 + 形状）
     * @param requirementOk 前置需求是否已满足
     * @return 新状态（永不 null；{@link Phase#DONE} 为不可逆终态）
     */
    public static State advance(State prev,
                                long nowMs,
                                long warmupMs,
                                long stayMs,
                                boolean inRegion,
                                boolean requirementOk) {
        long now = Math.max(0L, nowMs);
        long warmup = Math.max(0L, warmupMs);
        long stay = Math.max(0L, stayMs);
        if (prev == null) {
            prev = new State(Phase.WAITING_WARMUP, now, 0L);
        }
        if (prev.phase() == Phase.DONE) {
            return prev;
        }
        if (!inRegion) {
            // 离开区域：等待与连续停留都从头计时（方案 §5.4「离开区域重置」）
            return new State(Phase.WAITING_WARMUP, now, 0L);
        }
        // 防御：起点若在未来（时钟回拨/测试构造），夹到 now，避免负数计时
        long phaseStart = Math.min(prev.phaseStartMs(), now);
        switch (prev.phase()) {
            case WAITING_WARMUP -> {
                if (now - phaseStart < warmup) {
                    return new State(Phase.WAITING_WARMUP, phaseStart, 0L);
                }
                if (requirementOk) {
                    return stay <= 0L
                            ? new State(Phase.DONE, now, now)
                            : new State(Phase.COUNTING, now, now);
                }
                return new State(Phase.WAITING_REQUIREMENT, now, 0L);
            }
            case WAITING_REQUIREMENT -> {
                if (!requirementOk) {
                    return new State(Phase.WAITING_REQUIREMENT, phaseStart, 0L);
                }
                return stay <= 0L
                        ? new State(Phase.DONE, now, now)
                        : new State(Phase.COUNTING, now, now);
            }
            case COUNTING -> {
                if (!requirementOk) {
                    // 需求丢失（如货币被花掉）：连续停留清零
                    return new State(Phase.WAITING_REQUIREMENT, now, 0L);
                }
                long stayStart = prev.stayStartMs() <= 0L ? now : Math.min(prev.stayStartMs(), now);
                if (now - stayStart >= stay) {
                    return new State(Phase.DONE, now, stayStart);
                }
                return new State(Phase.COUNTING, phaseStart, stayStart);
            }
            default -> {
                return prev;
            }
        }
    }

    /**
     * 剩余秒数（含等待剩余 = {@code warmupMs}）。
     *
     * <p>{@link Phase#WAITING_WARMUP} 返回 warmup 剩余；{@link Phase#COUNTING} 返回 stay 剩余；
     * 其余阶段返回 {@code 0}。秒数向上取整（剩余 1ms 也显示 1 秒，避免提前显示 0）。</p>
     *
     * @param state   当前状态（可为 null）
     * @param nowMs   当前毫秒时间戳
     * @param warmupMs 开启前等待毫秒数
     * @param stayMs  需连续待满的毫秒数
     * @return 剩余秒数（≥0）
     */
    public static int secondsLeft(State state, long nowMs, long warmupMs, long stayMs) {
        if (state == null) {
            return 0;
        }
        long now = Math.max(0L, nowMs);
        switch (state.phase()) {
            case WAITING_WARMUP -> {
                long remain = Math.max(0L, warmupMs) - Math.max(0L, now - state.phaseStartMs());
                return ceilSeconds(remain);
            }
            case COUNTING -> {
                long stay = Math.max(0L, stayMs);
                if (stay <= 0L) {
                    return 0;
                }
                long stayStart = state.stayStartMs() <= 0L ? now : state.stayStartMs();
                long remain = stay - Math.max(0L, now - stayStart);
                return ceilSeconds(remain);
            }
            default -> {
                return 0;
            }
        }
    }

    /**
     * 剩余秒数的简版（不携带 warmup 总时长，用于只关心 stay 的调用方）。
     *
     * <p>{@link Phase#WAITING_WARMUP} 阶段返回 {@code 0}（调用方若需展示 warmup 剩余，
     * 请使用四参数重载）。</p>
     *
     * @param state  当前状态（可为 null）
     * @param nowMs  当前毫秒时间戳
     * @param stayMs 需连续待满的毫秒数
     * @return 剩余秒数（≥0）
     */
    public static int secondsLeft(State state, long nowMs, long stayMs) {
        if (state == null || state.phase() == Phase.WAITING_WARMUP) {
            return 0;
        }
        return secondsLeft(state, nowMs, 0L, stayMs);
    }

    private static int ceilSeconds(long remainMs) {
        if (remainMs <= 0L) {
            return 0;
        }
        long seconds = (remainMs + 999L) / 1000L;
        return (int) Math.min(Integer.MAX_VALUE, seconds);
    }
}
