package com.deltanexus.system.match.core;

import java.util.Locale;

/**
 * 大厅展示用的战局状态（0.6.0Beta W12 拆系统）。
 *
 * <p>需求只认三种状态：<b>未开始 / 进行中 / 已结束</b>。它们与内部
 * {@link MatchPhase} 的映射关系是：</p>
 * <ul>
 *   <li>{@link MatchPhase#IDLE} / {@link MatchPhase#QUEUED} /
 *       {@link MatchPhase#PREPARING} → {@link #NOT_STARTED}；</li>
 *   <li>{@link MatchPhase#RUNNING} → {@link #RUNNING}；</li>
 *   <li>{@link MatchPhase#SETTLING} / {@link MatchPhase#ENDED} → {@link #ENDED}。</li>
 * </ul>
 *
 * <p>没有活实例（服务端还没 {@code start}，或已 {@code stop}/{@code reset} 摘掉实例）的定义
 * 一律算 {@link #NOT_STARTED}——大厅列的是「全部 enabled 定义」，不是「正在跑的战局」。</p>
 *
 * <p>线程模型：枚举常量不可变，可被任意线程读取；网络协议用 {@link #ordinal()}，
 * 因此<b>常量顺序不可调整</b>。</p>
 */
public enum MatchStatus {

    /** 未开始：没有活实例，或实例还在 IDLE/QUEUED/PREPARING。 */
    NOT_STARTED("not_started"),
    /** 进行中：实例处于 RUNNING。 */
    RUNNING("running"),
    /** 已结束：实例处于 SETTLING/ENDED。 */
    ENDED("ended");

    private final String id;

    MatchStatus(String id) {
        this.id = id;
    }

    /**
     * @return 稳定的字符串 id（配置文件/日志/协议降级都用它，不用 {@link #name()}）
     */
    public String id() {
        return id;
    }

    /**
     * 按字符串 id 解析。
     *
     * @param id 字符串 id（大小写/空格容错）
     * @return 对应状态；null 回退 {@link #NOT_STARTED}；未知 id 返回 null
     *         （与协议降级语义一致，W13 由 MatchCoreTests 锁定）
     */
    public static MatchStatus byId(String id) {
        if (id == null) {
            return NOT_STARTED;
        }
        String key = id.trim().toLowerCase(Locale.ROOT);
        for (MatchStatus status : values()) {
            if (status.id.equals(key)) {
                return status;
            }
        }
        return null;
    }

    /**
     * 按序号安全取状态（网络包只传 ordinal）。
     *
     * @param ordinal 序号，越界或负数视为未知
     * @return 对应状态；未知返回 {@link #NOT_STARTED}
     */
    public static MatchStatus byOrdinal(int ordinal) {
        MatchStatus[] all = values();
        if (ordinal < 0 || ordinal >= all.length) {
            return NOT_STARTED;
        }
        return all[ordinal];
    }

    /**
     * 由内部阶段推导展示状态。
     *
     * @param phase 内部阶段（null 视为 {@link MatchPhase#IDLE}）
     * @return 展示状态，永不 null
     */
    public static MatchStatus of(MatchPhase phase) {
        if (phase == null) {
            return NOT_STARTED;
        }
        switch (phase) {
            case RUNNING:
                return RUNNING;
            case SETTLING:
            case ENDED:
                return ENDED;
            default:
                return NOT_STARTED;
        }
    }

    /**
     * @return 该状态下「是否允许大厅加入」的<b>必要条件</b>（还要叠人数上限；进行中还要叠中途加入窗口）
     */
    public boolean joinWindowOpen() {
        // B10c（用户 m06735「无法进入」）：旧实现只认 RUNNING，把「还没开局」当成「不许进」，
        // 结果 IDLE/QUEUED/PREPARING 三个本来最该进的阶段全被拦住；等真到 RUNNING 又要过
        // mid_join 窗口，而推进到 RUNNING 本身要求先有人加入并准备 —— 单人永远进不去。
        // 正确语义：未开始 = 「还没开局，进来准备」，本来就该能进；只有已结束不该进。
        return this == NOT_STARTED || this == RUNNING;
    }
}
