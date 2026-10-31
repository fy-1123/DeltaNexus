package com.deltanexus.system.client.lock;

import java.util.List;

/**
 * 保险箱密码锁的「盘面定义」（0.6.0Beta）。
 *
 * <p><b>纯数据、零 Minecraft 依赖</b>：本记录只描述「锁长什么样」，不含任何渲染或时间推进逻辑，
 * 因此可以在 GameTest（专用服务端）里直接构造并断言，不会把客户端 Screen 类拉进服务端类加载。</p>
 *
 * <p>盘面模型：{@link #columnCount()} 列并排（左 → 右），每列是一条<b>环形文字带</b>——
 * 列内有 {@link #rows()} 条候选文字首尾相接，窗口高度也正好是 {@code rows} 行，
 * 因此任意时刻每列的每条候选都恰好可见一次。文字带自上而下滚动，玩家要在
 * {@link #targetRow()} 这条「锁定线」上等到该列的 {@link Column#correct() 正确文字}，再按下按钮固定。</p>
 *
 * @param id                   盘面标识（日志/调试用，例如 {@code "safe_lock"}）
 * @param rows                 每列的候选文字条数，同时是可见行数（环形长度 = 窗口高度）
 * @param targetRow            锁定线所在行，0 基，必须落在 {@code [0, rows)}
 * @param hint                 目标文字的显示策略（见 {@link HintMode}）
 * @param rowsPerSecond        第 0 列的滚动速度（行/秒）；后续列按 {@code speedGainPerColumn} 递增
 * @param speedGainPerColumn   每右移一列的速度增幅（0.15 = 每列快 15%），负数表示越靠右越慢
 * @param perfectToleranceRows 判定为 {@link LockBoard.Hit#PERFECT} 的中心容差（单位：行）
 * @param hitWindowRows        判定窗口半宽（单位：行）：正确文字距锁定线超过它一律判 WRONG，
 *                             调小 = 要求压得更准（默认 0.5 = 关掉「压空了」这一档，行为同 0.6.0Beta 初版）
 * @param maxMisses            允许的失误次数，{@code 0} = 不限（见 {@link LockBoard.Phase#FAILED}）
 * @param missCooldownMs       按错后的冷却毫秒数，冷却期间按键被忽略（{@code 0} = 无冷却）
 * @param autoUnlockMs         自动解锁计时长度（毫秒），与手动开锁<b>并行</b>；{@code 0} = 关闭
 * @param columns              自左向右的列定义，非空；每列候选数必须等于 {@code rows}
 */
public record LockPuzzle(
        String id,
        int rows,
        int targetRow,
        HintMode hint,
        double rowsPerSecond,
        double speedGainPerColumn,
        double perfectToleranceRows,
        double hitWindowRows,
        int maxMisses,
        int missCooldownMs,
        int autoUnlockMs,
        List<Column> columns) {

    /** 目标文字对玩家可见的程度。密码由管理员配置，这里只决定「玩家看不看得见答案」。 */
    public enum HintMode {
        /** 完全不显示目标：玩家必须已经从别处知道密码。 */
        NONE,
        /** 只显示当前正在处理那一列的目标文字（默认：给手感留提示，又不像直接给答案）。 */
        ACTIVE,
        /** 五列目标全部显示。 */
        ALL;

        /** 宽容解析配置字符串；无法识别时回退 {@link #ACTIVE}。 */
        public static HintMode parse(String raw) {
            if (raw == null) {
                return ACTIVE;
            }
            return switch (raw.trim().toLowerCase(java.util.Locale.ROOT)) {
                case "none", "hidden", "off" -> NONE;
                case "all", "full" -> ALL;
                default -> ACTIVE;
            };
        }
    }

    /**
     * 一列的候选文字环。
     *
     * @param candidates   环上的候选文字，互不相同，且 {@code candidates.get(correctIndex)} 必须是正确文字
     * @param correctIndex 正确文字在 {@code candidates} 中的下标
     */
    public record Column(List<String> candidates, int correctIndex) {

        public Column {
            candidates = List.copyOf(candidates);
            if (candidates.isEmpty()) {
                throw new IllegalArgumentException("锁列候选文字不能为空");
            }
            if (correctIndex < 0 || correctIndex >= candidates.size()) {
                throw new IllegalArgumentException(
                        "correctIndex " + correctIndex + " 越界（候选数 " + candidates.size() + "）");
            }
        }

        /** 本列的正确文字。 */
        public String correct() {
            return candidates.get(correctIndex);
        }

        public int size() {
            return candidates.size();
        }
    }

    public LockPuzzle {
        columns = List.copyOf(columns);
        if (columns.isEmpty()) {
            throw new IllegalArgumentException("锁盘至少需要一列");
        }
        if (rows < 2 || rows > 16) {
            throw new IllegalArgumentException("rows 必须在 2..16 之间：" + rows);
        }
        for (int i = 0; i < columns.size(); i++) {
            Column column = columns.get(i);
            if (column.size() != rows) {
                throw new IllegalArgumentException("第 " + i + " 列候选数 " + column.size()
                        + " 与 rows " + rows + " 不一致（环形长度必须等于窗口行数）");
            }
        }
        // 锁定线必须落在可见范围内；越界时夹回，而不是抛异常（配置来自磁盘，容错优先）。
        targetRow = Math.max(0, Math.min(rows - 1, targetRow));
        // 判定容差同样是磁盘配置：PERFECT 容差不得大于判定窗口，否则「正中」以外没有 GOOD 区间。
        perfectToleranceRows = clampTolerance(perfectToleranceRows, 0.28);
        hitWindowRows = clampTolerance(hitWindowRows, 0.5);
        if (perfectToleranceRows > hitWindowRows) {
            perfectToleranceRows = hitWindowRows;
        }
        missCooldownMs = Math.max(0, Math.min(60_000, missCooldownMs));
        autoUnlockMs = Math.max(0, Math.min(3_600_000, autoUnlockMs));
    }

    /** 容差类字段的夹取：非有限值回退默认值，再夹到 {@code [0.02, 0.5]} 行。 */
    private static double clampTolerance(double value, double fallback) {
        if (!Double.isFinite(value)) {
            return fallback;
        }
        return Math.max(0.02, Math.min(0.5, value));
    }

    /** 是否启用了自动解锁计时（{@link #autoUnlockMs()} 大于 0）。 */
    public boolean autoUnlockEnabled() {
        return autoUnlockMs > 0;
    }

    /** 是否启用了按错冷却（{@link #missCooldownMs()} 大于 0）。 */
    public boolean missCooldownEnabled() {
        return missCooldownMs > 0;
    }

    public int columnCount() {
        return columns.size();
    }

    /** 第 {@code column} 列的目标（正确）文字。 */
    public String requiredText(int column) {
        return columns.get(column).correct();
    }

    /** 第 {@code column} 列的滚动速度（行/秒）。 */
    public double speedOf(int column) {
        return Math.max(0.05, rowsPerSecond * (1.0 + speedGainPerColumn * column));
    }

    /** 是否应当把第 {@code column} 列的目标文字画给玩家看。 */
    public boolean showsHintFor(int column, int activeColumn) {
        return switch (hint) {
            case NONE -> false;
            case ALL -> true;
            case ACTIVE -> column == activeColumn;
        };
    }
}
