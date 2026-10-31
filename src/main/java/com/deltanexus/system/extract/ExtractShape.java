package com.deltanexus.system.extract;

/**
 * 撤离点范围形状（0.6.0Beta W3-A，对应方案 §5.1 {@code shape}）。
 *
 * <p>两种形状：</p>
 * <ul>
 *   <li>{@link #BOX} —— 长方形 AABB，闭区间；</li>
 *   <li>{@link #CYLINDER} —— 竖直圆柱：水平距离 ≤ {@code radius} 且 y 落在
 *       {@code [y, y + height]} 内。</li>
 * </ul>
 */
public enum ExtractShape {

    /** 长方形 AABB。 */
    BOX("box"),

    /** 竖直圆柱。 */
    CYLINDER("cylinder");

    private final String id;

    ExtractShape(String id) {
        this.id = id;
    }

    /** @return JSON 中的 id（{@code box} / {@code cylinder}）。 */
    public String id() {
        return id;
    }

    /**
     * 按 JSON id 解析形状（大小写不敏感）。
     *
     * @param id JSON 值（可为 null / 空白）
     * @return 对应形状；未知返回 {@code null}
     */
    public static ExtractShape byId(String id) {
        if (id == null) {
            return null;
        }
        String trimmed = id.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        for (ExtractShape shape : values()) {
            if (shape.id.equalsIgnoreCase(trimmed)) {
                return shape;
            }
        }
        return null;
    }
}
