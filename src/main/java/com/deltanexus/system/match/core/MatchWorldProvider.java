package com.deltanexus.system.match.core;

import com.deltanexus.system.compat.infiniverse.InfiniverseBridge;
import com.deltanexus.system.match.world.DynamicMatchWorldProvider;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;

/**
 * 战局世界提供者（可插拔的地图/维度适配层）。
 *
 * <p>边界：{@code match/core} 除本接口与 {@link FixedMatchWorldProvider} 外不依赖服务端世界类；
 * W2 需要多地图/动态复制地图时，实现本接口并在配置里换实现即可，{@code MatchInstance}
 * 不感知地图细节。</p>
 *
 * <p>调用时机约定（由 W2 的规则/管理器调用）：{@link #prepare} 在开局前（准备阶段进入 RUNNING
 * 之前）调用；{@link #teleport} 在玩家加入/开局时调用；{@link #reset} 在战局回收时调用以清理
 * 战场状态；{@link #release} 在实例彻底销毁前调用。</p>
 *
 * <p>线程模型：约定在服务端主线程调用；实现方不要做长时间阻塞（传送/清理都是快操作）。</p>
 */
public interface MatchWorldProvider {

    /**
     * 按当前配置选择默认实现（0.6.0Beta W12 动态维度接入点）。
     *
     * <p>选择规则：{@code match/global.json → world.dynamic_dimensions} 为 true
     * <b>且</b> Infiniverse 可用（{@link InfiniverseBridge#available()}）→
     * {@link DynamicMatchWorldProvider}（一局一维度，可并发）；否则回落
     * {@link FixedMatchWorldProvider}（定义里写死的共享维度）。
     * 开关默认 true，未安装 Infiniverse 时自动回落并只提示一次，不会让服务器起不来。</p>
     *
     * @return 可用的战局世界提供者单例（永不返回 null）
     */
    static MatchWorldProvider select() {
        return select(MatchGlobalConfig.get().world().dynamicDimensions());
    }

    /**
     * 显式指定"是否优先动态维度"的选择逻辑（配置开关之外的测试/管理入口）。
     *
     * @param preferDynamic 是否优先动态维度；false 时直接固定世界
     * @return 动态维度可用且 {@code preferDynamic} 为 true 时返回动态实现，否则固定世界
     */
    static MatchWorldProvider select(boolean preferDynamic) {
        if (preferDynamic) {
            if (InfiniverseBridge.available()) {
                return DynamicMatchWorldProvider.instance();
            }
            InfiniverseBridge.logFallbackOnce();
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
