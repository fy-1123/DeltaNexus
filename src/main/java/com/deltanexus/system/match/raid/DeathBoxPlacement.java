package com.deltanexus.system.match.raid;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 死亡盒落点与落位（0.6.0Beta / W2-C D4，纯逻辑、可 GameTest）。
 *
 * <p>落点算法（方案文档 §2.6）：</p>
 * <ol>
 *   <li>死亡点本身可落位（{@link DeathBoxProbe#canPlace} 且未被占用）→ {@link Kind#DIRECT}；</li>
 *   <li>否则从死亡点向下扫 ≤ {@value #MAX_DOWN_SCAN} 格，找可落位点 → {@link Kind#DOWN_SCAN}；</li>
 *   <li>否则以死亡点为中心、半径 ≤ {@value #MAX_SPIRAL_RADIUS} 做螺旋扫描
 *       （按距死亡点距离平方升序，同距按 {@code (dx,dz)} 字典序，保证确定性）→ {@link Kind#SPIRAL}；</li>
 *   <li>死亡点 y 超出维度可建造范围（{@code < minBuildY} 或 {@code > maxBuildY}）→ {@link Kind#FALLBACK}；</li>
 *   <li>以上全部失败 → {@link Kind#FALLBACK}，坐标为死亡点。</li>
 * </ol>
 *
 * <p>落位 {@link #place(Placement, DeathBoxProbe)}：{@code setBlock} 成功且 {@code verifyContainer} 为真
 * 才算成功；任一步失败都调用 {@link DeathBoxProbe#restore} 回滚并返回 false（绝不留下半成品方块）。</p>
 *
 * <p>延迟队列 {@link Queue}：区块未加载时先入队（同坐标幂等去重），区块就绪后 {@link Queue#drainReady()}
 * 取出重试；{@link Kind#FALLBACK} 不入队。</p>
 */
public final class DeathBoxPlacement {

    /** 向下扫描最大格数。 */
    public static final int MAX_DOWN_SCAN = 8;
    /** 螺旋扫描最大半径（切比雪夫距离，含 4）。 */
    public static final int MAX_SPIRAL_RADIUS = 4;

    private DeathBoxPlacement() {
    }

    /** 落点类型。 */
    public enum Kind {
        /** 死亡点本身。 */
        DIRECT,
        /** 从死亡点向下找到的位置。 */
        DOWN_SCAN,
        /** 从死亡点水平螺旋找到的位置。 */
        SPIRAL,
        /** 找不到合法落点，交给 fallback（丢弃/保留）。 */
        FALLBACK
    }

    /**
     * 落点。
     *
     * @param x    方块 x
     * @param y    方块 y
     * @param z    方块 z
     * @param kind 落点类型
     */
    public record Placement(int x, int y, int z, Kind kind) {
        /** 归一化：{@code kind == null} 视为 {@link Kind#FALLBACK}。 */
        public Placement {
            if (kind == null) {
                kind = Kind.FALLBACK;
            }
        }

        /** @return 是否为 fallback 落点（不可落位）。 */
        public boolean isFallback() {
            return kind == Kind.FALLBACK;
        }
    }

    /**
     * 规划落点。
     *
     * @param deathX 死亡点方块 x
     * @param deathY 死亡点方块 y（脚部向下取整）
     * @param deathZ 死亡点方块 z
     * @param probe  世界探针，{@code null} 时返回 FALLBACK
     * @return 落点，永不为 {@code null}
     */
    public static Placement plan(int deathX, int deathY, int deathZ, DeathBoxProbe probe) {
        if (probe == null) {
            return new Placement(deathX, deathY, deathZ, Kind.FALLBACK);
        }
        int minY = probe.minBuildY();
        int maxY = probe.maxBuildY();
        if (deathY < minY || deathY > maxY) {
            return new Placement(deathX, deathY, deathZ, Kind.FALLBACK);
        }
        if (available(probe, deathX, deathY, deathZ)) {
            return new Placement(deathX, deathY, deathZ, Kind.DIRECT);
        }
        // 向下扫描：从死亡点下一格开始，最多 MAX_DOWN_SCAN 格，且不低于 minBuildY。
        int lowestY = Math.max(minY, deathY - MAX_DOWN_SCAN);
        for (int y = deathY - 1; y >= lowestY; y--) {
            if (available(probe, deathX, y, deathZ)) {
                return new Placement(deathX, y, deathZ, Kind.DOWN_SCAN);
            }
        }
        Placement spiral = spiral(deathX, deathY, deathZ, probe);
        if (spiral != null) {
            return spiral;
        }
        return new Placement(deathX, deathY, deathZ, Kind.FALLBACK);
    }

    /** 落点位置是否可用：可落位且未被占用。 */
    private static boolean available(DeathBoxProbe probe, int x, int y, int z) {
        return probe.canPlace(x, y, z) && !probe.occupied(x, y, z);
    }

    /**
     * 螺旋扫描：距离平方升序、同距按 {@code (dx,dx)} 的字典序，返回首个可用点。
     *
     * @return 落点；没有可用点返回 {@code null}
     */
    private static Placement spiral(int deathX, int deathY, int deathZ, DeathBoxProbe probe) {
        List<int[]> offsets = new ArrayList<>();
        for (int dx = -MAX_SPIRAL_RADIUS; dx <= MAX_SPIRAL_RADIUS; dx++) {
            for (int dz = -MAX_SPIRAL_RADIUS; dz <= MAX_SPIRAL_RADIUS; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                offsets.add(new int[]{dx, dz, dx * dx + dz * dz});
            }
        }
        offsets.sort(Comparator
                .comparingInt((int[] o) -> o[2])
                .thenComparingInt(o -> o[0])
                .thenComparingInt(o -> o[1]));
        for (int[] o : offsets) {
            int x = deathX + o[0];
            int z = deathZ + o[1];
            if (available(probe, x, deathY, z)) {
                return new Placement(x, deathY, z, Kind.SPIRAL);
            }
        }
        return null;
    }

    /**
     * 执行落位：{@code setBlock} 成功且 {@code verifyContainer} 为真 → 成功；
     * 否则 {@code restore} 回滚并返回 false。
     *
     * @param placement 落点，可为 {@code null}
     * @param probe     世界探针，可为 {@code null}
     * @return true = 方块已放好且回查通过（调用方可以开始装填容器）
     */
    public static boolean place(Placement placement, DeathBoxProbe probe) {
        if (placement == null || probe == null || placement.kind() == Kind.FALLBACK) {
            return false;
        }
        int x = placement.x();
        int y = placement.y();
        int z = placement.z();
        boolean placed = probe.setBlock(x, y, z);
        if (placed && probe.verifyContainer(x, y, z)) {
            return true;
        }
        probe.restore(x, y, z, 0);
        return false;
    }

    /**
     * 延迟补生成队列（区块未加载场景）。
     *
     * <p>同一坐标幂等去重；{@link Kind#FALLBACK} 不入队。线程安全（synchronized）。</p>
     */
    public static final class Queue {

        /** 坐标打包键 → 落点；LinkedHashMap 保持入队顺序（确定性）。 */
        private final Map<Long, Placement> pending = new LinkedHashMap<>();

        /**
         * 入队。
         *
         * @param placement 落点，可为 {@code null}
         * @return true = 新入队；false = 空/fallback/同坐标已存在
         */
        public synchronized boolean enqueue(Placement placement) {
            if (placement == null || placement.kind() == Kind.FALLBACK) {
                return false;
            }
            long key = pack(placement.x(), placement.y(), placement.z());
            if (pending.containsKey(key)) {
                return false;
            }
            pending.put(key, placement);
            return true;
        }

        /**
         * 取出并清空全部待处理落点（按入队顺序）。
         *
         * @return 落点列表（只读快照；永不 {@code null}）
         */
        public synchronized List<Placement> drainReady() {
            if (pending.isEmpty()) {
                return List.of();
            }
            List<Placement> out = new ArrayList<>(pending.values());
            pending.clear();
            return List.copyOf(out);
        }

        /** @return 当前队列长度。 */
        public synchronized int size() {
            return pending.size();
        }

        /** @return 队列是否为空。 */
        public synchronized boolean isEmpty() {
            return pending.isEmpty();
        }

        /**
         * 指定坐标是否已在队列中。
         *
         * @param x 方块 x
         * @param y 方块 y
         * @param z 方块 z
         * @return true = 已入队
         */
        public synchronized boolean contains(int x, int y, int z) {
            return pending.containsKey(pack(x, y, z));
        }

        /** 坐标打包（同坐标 → 同 key，用于幂等去重）。 */
        private static long pack(int x, int y, int z) {
            return BlockPosKey.pack(x, y, z);
        }
    }

    /** 坐标打包工具（避免与 Minecraft 的 {@code BlockPos} 耦合，纯逻辑可测）。 */
    static final class BlockPosKey {
        private BlockPosKey() {
        }

        /** 26 位 x、26 位 z、12 位 y 打包；与 {@code BlockPos.asLong} 布局一致。 */
        static long pack(int x, int y, int z) {
            return ((long) (x & 0x3FFFFFF) << 38)
                    | ((long) (z & 0x3FFFFFF) << 12)
                    | (y & 0xFFF);
        }
    }
}
