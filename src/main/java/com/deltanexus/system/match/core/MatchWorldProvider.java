package com.deltanexus.system.match.core;

import com.deltanexus.system.match.world.VoidMatchWorldProvider;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;

/**
 * 战局世界提供者（可插拔的地图/维度适配层）。
 *
 * <p>边界：{@code match/core} 除本接口与 {@link FixedMatchWorldProvider} 外不依赖服务端世界类；
 * 多实例时由 {@link VoidMatchWorldProvider} 把战局复制到模组自带的空维度里，
 * {@code MatchInstance} 不感知地图细节。</p>
 *
 * <p>调用时机约定：{@link #prepare} 在开局前（准备阶段进入 RUNNING 之前）调用；
 * {@link #teleport} 在玩家加入/开局时调用；{@link #reset} 在战局回收时调用以清理
 * 战场状态；{@link #release} 在实例彻底销毁前调用。</p>
 *
 * <p>线程模型：约定在服务端主线程调用；实现方不要做长时间阻塞（传送/清理都是快操作）。</p>
 */
public interface MatchWorldProvider {

    /**
     * 按当前配置选择默认实现。
     *
     * <p>选择规则：{@code match/global.json → world.multi_instance} 为 true 时用
     * {@link VoidMatchWorldProvider}（把战局复制到模组自带空维度，一局一格），
     * 否则用 {@link FixedMatchWorldProvider}（定义里写死的共享维度）。</p>
     *
     * <p><b>B13-B</b>：这里原来还有一层「装了 InfiniVerse 才开动态维度」的判定，
     * 该依赖已整块删除——空维度现在由模组自己的数据包提供，原版机制就够了。</p>
     *
     * @return 可用的战局世界提供者单例（永不返回 null）
     */
    static MatchWorldProvider select() {
        return select(MatchGlobalConfig.get().world().multiInstance());
    }

    /**
     * 显式指定「是否优先多实例」的选择逻辑（配置开关之外的测试/管理入口）。
     *
     * @param preferMultiInstance 是否优先多实例；false 时直接固定世界
     * @return {@code preferMultiInstance} 为 true 时返回多实例实现，否则固定世界
     */
    static MatchWorldProvider select(boolean preferMultiInstance) {
        return preferMultiInstance ? VoidMatchWorldProvider.instance() : FixedMatchWorldProvider.instance();
    }

    /**
     * 按<b>具体这一局</b>选提供者（B13-C 修正，2026-12-08）。
     *
     * <p>{@link #select()} 只看全局开关 {@code world.multi_instance}，但「多实例」对一局能不能生效
     * 还取决于它有没有配 {@code bounds}——没有范围的战局无从复制，强行走空维度只会让
     * {@link VoidMatchWorldProvider#prepare} 返回 false、把开局整个否掉（老战局升级后集体开不了局）。</p>
     *
     * <p>所以凡是「针对某一局」的调用点（prepare / release / teleport / level / mapSpawn / 就绪判定）
     * 都必须走这里，而不是 {@link #select()}：</p>
     * <ul>
     *   <li>开关开着 <b>且</b> 这一局配了 {@code bounds} → 空维度多实例；</li>
     *   <li>否则 → 固定世界（定义里写死的共享维度），行为与 B13-C 之前完全一致。</li>
     * </ul>
     *
     * @param definition 本局定义（可为 null，null 时退回 {@link #select()}）
     * @return 该局应使用的提供者（永不返回 null）
     */
    static MatchWorldProvider forDefinition(@Nullable MatchDefinition definition) {
        if (definition == null) {
            return select();
        }
        MatchDefinition.Bounds bounds = definition.bounds();
        if (MatchGlobalConfig.get().world().multiInstance()
                && bounds != null && !bounds.isSingleBlock()) {
            return VoidMatchWorldProvider.instance();
        }
        return FixedMatchWorldProvider.instance();
    }

    /** @return 提供者唯一 id（配置里选择实现用，如 {@code "fixed"}）。 */
    String id();

    /**
     * @return 当前服务端环境是否可用（例如依赖的地图模板/维度是否已加载）。
     *         无状态实现可恒返回 true，把真实校验推迟到 {@link #teleport}。
     */
    boolean available();

    /**
     * 开局前的世界准备（加载/重置出生区、清理上一局残留实体等）。
     *
     * @param definition 本局定义
     * @return 是否准备成功；false 时调用方应取消开局
     */
    boolean prepare(MatchDefinition definition);

    /**
     * 把玩家传送到本局出生点。
     *
     * @param player     目标玩家（服务端实体）
     * @param definition 本局定义（提供维度与出生点）
     * @return 是否传送成功；false 时调用方应提示玩家并回滚加入
     */
    boolean teleport(ServerPlayer player, MatchDefinition definition);

    /**
     * 解析本局实际所在的服务端世界（动态维度接入后的统一入口）。
     *
     * <p>W13：战局里既有「按玩家分配的出生点」（摸金），也有「按队伍分配的出生点」（爆破），
     * 因此传送不能一律走 {@link #teleport}（它只有定义级出生点）。调用方用本方法拿到真正的
     * {@link ServerLevel}，再用自己的出生点坐标传送。默认返回 null 表示实现不提供解析，
     * 调用方回退旧的「按定义 dimension() 查表」逻辑。</p>
     *
     * @param server     服务端（可为 null）
     * @param definition 本局定义（可为 null）
     * @return 目标世界；无法解析时返回 null（调用方回退）
     */
    @Nullable
    default ServerLevel level(@Nullable MinecraftServer server, @Nullable MatchDefinition definition) {
        return null;
    }

    /**
     * 把「源世界里的坐标」映射成「本局实际所在世界里的坐标」（B13-C）。
     *
     * <p>固定世界路径下坐标原样返回（默认实现）。多实例路径下，战局被复制到空维度里的一块
     * 格子上，源世界的 {@code (x, y, z)} 要按格子的原点平移——否则玩家会被送到空维度里
     * 错误的位置（通常是 (0, y, 0) 附近的虚空）。</p>
     *
     * @param definition 本局定义（可为 null）
     * @param x          源世界 X
     * @param y          源世界 Y
     * @param z          源世界 Z
     * @return 映射后的 {@code {x, y, z}}
     */
    default double[] mapSpawn(@Nullable MatchDefinition definition, double x, double y, double z) {
        return new double[]{x, y, z};
    }

    /**
     * 本局里「定义的 bounds」在实际世界中对应的坐标范围（清场 / 清记录用）。
     *
     * <p>固定世界路径下坐标原样返回（默认实现）；多实例路径下战局被复制到空维度的格子里，
     * 需要按格子原点平移——例如 {@code /dn loot reset} 与战局开局 / 终局清理本局容器记录时，
     * 按真实坐标范围查找才能命中。</p>
     *
     * @param definition 本局定义（可为 null）
     * @return 实际坐标范围；定义没配范围 / 无法解析时返回 {@code null}
     */
    @Nullable
    default MatchDefinition.Bounds placedBounds(@Nullable MatchDefinition definition) {
        return definition == null ? null : definition.bounds();
    }

    /**
     * 重置世界状态（清场、恢复破坏的方块等），用于战局回收/复用。
     *
     * @param definition 本局定义
     * @return 是否重置成功
     */
    boolean reset(MatchDefinition definition);

    /**
     * 释放世界资源（卸载动态维度、删除临时地图等）。{@link FixedMatchWorldProvider} 是空实现。
     *
     * @param definition 本局定义
     */
    void release(MatchDefinition definition);
}
