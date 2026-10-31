package com.deltanexus.system.match.core;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * 固定世界实现：战局定义直接指定已有维度与出生点，不创建/复制世界。
 *
 * <p>行为：{@link #prepare}/{@link #reset}/{@link #release} 只打日志（W1 不清理战场状态，
 * 那属于 W2 的规则模块）；{@link #teleport} 解析 {@code definition.dimension()}，拿到
 * {@link ServerLevel} 后调用 {@code ServerPlayer.teleportTo(ServerLevel, x, y, z, yaw, pitch)}。
 * 维度不存在或 id 非法时返回 false 并告警，绝不静默把玩家丢到主世界。</p>
 *
 * <p>线程模型：无状态（单例可共享），方法线程安全；须在服务端主线程调用（teleportTo 要求）。</p>
 */
public final class FixedMatchWorldProvider implements MatchWorldProvider {

    /** 固定世界实现的 id。 */
    public static final String ID = "fixed";

    private static final FixedMatchWorldProvider INSTANCE = new FixedMatchWorldProvider();

    /** @return 全局单例（无状态，可安全共享）。 */
    public static FixedMatchWorldProvider instance() {
        return INSTANCE;
    }

    /** 供 W2 按配置实例化（等价于 {@link #instance()}，无状态）。 */
    public FixedMatchWorldProvider() {
    }

    @Override
    public String id() {
        return ID;
    }

    /**
     * 固定世界实现无额外前置条件：维度是否真的存在由 {@link #teleport} 在真正传人时校验，
     * 这样"维度配置写错"不会阻断战局出现在大厅列表里。
     */
    @Override
    public boolean available() {
        return true;
    }

    @Override
    public boolean prepare(MatchDefinition definition) {
        if (definition == null) {
            return false;
        }
        DeltaNexus.LOGGER.info("[DN] 战局 {} 使用固定世界：{}", definition.id(), definition.dimension());
        return true;
    }

    @Override
    public boolean teleport(ServerPlayer player, MatchDefinition definition) {
        if (player == null || definition == null) {
            return false;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return false;
        }
        ResourceLocation location = ResourceLocation.tryParse(definition.dimension());
        if (location == null) {
            DeltaNexus.LOGGER.warn("[DN] 战局 {} 的维度 id 非法：{}", definition.id(), definition.dimension());
            return false;
        }
        ResourceKey<Level> dimensionKey = ResourceKey.create(Registries.DIMENSION, location);
        ServerLevel level = server.getLevel(dimensionKey);
        if (level == null) {
            DeltaNexus.LOGGER.warn("[DN] 战局 {} 的目标维度不存在：{}", definition.id(), definition.dimension());
            return false;
        }
        player.teleportTo(
                level,
                definition.spawnX(),
                definition.spawnY(),
                definition.spawnZ(),
                definition.spawnYaw(),
                definition.spawnPitch());
        return true;
    }

    @Override
    public boolean reset(MatchDefinition definition) {
        if (definition == null) {
            return false;
        }
        DeltaNexus.LOGGER.info("[DN] 战局 {} 重置固定世界（W1 不清理战场状态，交由 W2 规则模块）", definition.id());
        return true;
    }

    /** W13：解析定义写死的维度；未加载返回 null（调用方回退）。 */
    @Override
    public ServerLevel level(MinecraftServer server, MatchDefinition definition) {
        if (server == null || definition == null) {
            return null;
        }
        ResourceLocation location = ResourceLocation.tryParse(definition.dimension());
        if (location == null) {
            return null;
        }
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, location));
    }

    @Override
    public void release(MatchDefinition definition) {
        // 固定世界没有需要释放的资源；保留钩子位给 W2 扩展。
    }
}
