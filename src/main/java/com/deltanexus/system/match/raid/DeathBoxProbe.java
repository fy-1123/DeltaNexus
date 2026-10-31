package com.deltanexus.system.match.raid;

/**
 * 死亡盒世界探针（0.6.0Beta / W2-C D4）。
 *
 * <p>把「死亡盒落点算法」与「真实世界读写」隔开的唯一接缝：
 * {@link DeathBoxPlacement} 只依赖本接口，因此落点/回滚/队列逻辑可以完全用假探针做 GameTest；
 * 真实实现见 {@link DeathBoxService} 内部的 {@code WorldProbe}（服务端 {@code ServerLevel}）。</p>
 *
 * <p><b>坐标约定</b>：所有 {@code (x,y,z)} 都是方块坐标；{@code y} 使用世界高度（含负值维度）。
 * 探针实现必须在越界坐标上安全返回（默认 false），不得抛异常。</p>
 *
 * <p><b>不变量</b>：</p>
 * <ul>
 *   <li>{@link #canPlace} 应等价于「{@link #canReplace} 为真且 {@link #hasSolidSupport} 为真」；</li>
 *   <li>{@link #setBlock} 成功写入后，{@link #verifyContainer} 应能确认该位置方块实体是容器；</li>
 *   <li>{@link #restore} 的 {@code backup} 由实现自行定义（真实实现内部记录原状态，
 *       参数仅作为契约占位，测试实现可用它携带整数状态）。</li>
 * </ul>
 */
public interface DeathBoxProbe {

    /**
     * 该位置方块是否可被替换（空气 / 草 / 雪层 / 地毯 / 水等）。
     *
     * @param x 方块 x
     * @param y 方块 y
     * @param z 方块 z
     * @return true = 可替换
     */
    boolean canReplace(int x, int y, int z);

    /**
     * 该位置下方是否有实体支撑（{@code isFaceSturdy(..., Direction.UP)}）。
     *
     * @param x 方块 x
     * @param y 方块 y
     * @param z 方块 z
     * @return true = 有实心支撑
     */
    boolean hasSolidSupport(int x, int y, int z);

    /**
     * 该位置能否直接落位（可替换 + 有支撑）。
     *
     * @param x 方块 x
     * @param y 方块 y
     * @param z 方块 z
     * @return true = 可放
     */
    boolean canPlace(int x, int y, int z);

    /** @return 该维度最低可建造 y（含）。 */
    int minBuildY();

    /** @return 该维度最高可建造 y（含）。 */
    int maxBuildY();

    /**
     * 该位置是否已被占用（同一坐标已存在死亡盒 / 容器方块实体）。
     *
     * @param x 方块 x
     * @param y 方块 y
     * @param z 方块 z
     * @return true = 被占位，算法应跳过
     */
    boolean occupied(int x, int y, int z);

    /**
     * 在实际世界放置方块（真实实现应在写入前记录原状态，供 {@link #restore} 回滚）。
     *
     * @param x 方块 x
     * @param y 方块 y
     * @param z 方块 z
     * @return true = 写入成功；false = 被保护/权限/其他原因拒绝
     */
    boolean setBlock(int x, int y, int z);

    /**
     * 回查该位置方块实体是否为容器（且方块 id 符合预期）。
     *
     * @param x 方块 x
     * @param y 方块 y
     * @param z 方块 z
     * @return true = 校验通过
     */
    boolean verifyContainer(int x, int y, int z);

    /**
     * 回滚该位置（恢复 {@link #setBlock} 之前的方块状态）。
     *
     * @param x      方块 x
     * @param y      方块 y
     * @param z      方块 z
     * @param backup 实现自定义备份句柄（{@link DeathBoxPlacement#place} 传 0）
     */
    void restore(int x, int y, int z, int backup);
}
