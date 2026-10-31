package com.deltanexus.system.extract;

/**
 * 撤离点结算模式（0.6.0Beta W3-A，对应方案 §5.2 {@code settlement}）。
 *
 * <ul>
 *   <li>{@link #STAY} —— 玩家在区域内<b>连续待满</b> {@code stay_seconds} 后撤离，离开区域计时重置；</li>
 *   <li>{@link #ROUND_END} —— 开放到期时区域内所有人一起撤离；<b>仅 {@code lever} 需求模式可用</b>
 *       （由 {@link ExtractRequirementChecker#validate(ExtractPoint)} 校验）。</li>
 * </ul>
 */
public enum ExtractSettlementMode {

    /** 待在区域内满时长即撤离。 */
    STAY("stay"),

    /** 开放结束时统一撤离（仅 lever 模式）。 */
    ROUND_END("round_end");

    private final String id;

    ExtractSettlementMode(String id) {
        this.id = id;
    }

    /** @return JSON 中的 id（{@code stay} / {@code round_end}）。 */
    public String id() {
        return id;
    }

    /**
     * 按 JSON id 解析结算模式（大小写不敏感）。
     *
     * @param id JSON 值（可为 null / 空白）
     * @return 对应模式；未知返回 {@code null}
     */
    public static ExtractSettlementMode byId(String id) {
        if (id == null) {
            return null;
        }
        String trimmed = id.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        for (ExtractSettlementMode mode : values()) {
            if (mode.id.equalsIgnoreCase(trimmed)) {
                return mode;
            }
        }
        return null;
    }
}
