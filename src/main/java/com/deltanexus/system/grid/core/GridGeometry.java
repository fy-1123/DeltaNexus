package com.deltanexus.system.grid.core;

/**
 * 网格几何（0.3.0Beta）：格号 ↔ (列, 行) 与足迹展开的<b>唯一</b>实现。
 *
 * <p>此前 {@code (row + dy) * width + col + dx} 这句话在
 * {@link GridContext}、{@code GridStore}、{@code PlayerInventoryView}、{@code StoreContainer}
 * 等处各写了一遍——同一份几何分散在四处，任何一处写错都只会在特定宽度的容器上暴露。
 * 现在全部收敛到这里，调用方只做语义判断。</p>
 *
 * <p><b>只共享几何，不共享判定</b>：可用格掩码 / 快捷栏分区 / 限制项 / 占位物归属
 * 各自的校验策略仍然分开（{@code GridStore.canPlace}、{@code GridLayout}、
 * {@code GridSolver}、{@code PlayerInventoryView} 的口径不同，属有意设计）。</p>
 */
public final class GridGeometry {

    private GridGeometry() {
    }

    /** 格号 → 列（0 起）。 */
    public static int col(int index, int width) {
        return index % width;
    }

    /** 格号 → 行（0 起）。 */
    public static int row(int index, int width) {
        return index / width;
    }

    /** 以 {@code anchor} 为左上的 (dx, dy) 偏移格号。 */
    public static int offset(int anchor, int dx, int dy, int width) {
        return (row(anchor, width) + dy) * width + col(anchor, width) + dx;
    }

    /** 足迹尺寸是否整体落在 {@code width x rows} 内。 */
    public static boolean fits(int anchor, int w, int h, int width, int rows) {
        return col(anchor, width) + w <= width && row(anchor, width) + h <= rows;
    }

    /** 足迹展开（行优先，长度 {@code w * h}；不做越界裁剪）。 */
    public static int[] footprint(int anchor, int w, int h, int width) {
        int[] cells = new int[w * h];
        int k = 0;
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                cells[k++] = offset(anchor, dx, dy, width);
            }
        }
        return cells;
    }

    /** {@link GridDim} 重载。 */
    public static int[] footprint(int anchor, GridDim dim, int width) {
        return footprint(anchor, dim.w(), dim.h(), width);
    }
}
