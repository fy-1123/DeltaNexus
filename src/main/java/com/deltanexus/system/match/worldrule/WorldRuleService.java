package com.deltanexus.system.match.worldrule;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.S2CWorldRulesPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 世界功能开关的查询/缓存/同步（W1-B 世界规则）。
 *
 * <p>各功能服务统一调用 {@link #enabled(Level, WorldFeature)} 判断「当前维度是否允许该功能」：</p>
 * <pre>{@code
 * if (!WorldRuleService.enabled(level, WorldFeature.WAREHOUSE)) {
 *     return false; // 或给玩家发提示
 * }
 * }</pre>
 *
 * <p>解析优先级：gamerule {@code dnWorldRules}=false → 只按 default 表；否则 by_dimension 覆盖优先、default 兜底。
 * 解析结果按维度缓存（{@code ConcurrentHashMap}，维度 id 为 key），{@link #reload()} 后清空重建。
 * 本类只做纯粹的表查询，不加载区块/不扫实体/不写盘（只有 reload 会读盘），可在 tick 和网络线程安全调用。</p>
 */
public final class WorldRuleService {

    /** 维度 id → 该维度完整解析结果（只读 EnumMap）。多维并发安全。 */
    private static final Map<String, Map<WorldFeature, Boolean>> CACHE = new ConcurrentHashMap<>();

    private WorldRuleService() {
    }

    /**
     * 当前维度是否开启某功能。
     *
     * @param level   查询上下文所在维度（客户端/无维度 → 视为全开，不做拦截）
     * @param feature 功能 id；null 视为开启
     */
    public static boolean enabled(Level level, WorldFeature feature) {
        if (feature == null || level == null) {
            return true;
        }
        String dimensionId;
        try {
            dimensionId = level.dimension().location().toString();
        } catch (Throwable t) {
            return true;
        }
        if (!overridesAllowed(level)) {
            return WorldRuleConfig.get().defaultOf(feature);
        }
        return enabledByDimension(dimensionId, feature);
    }

    /** {@link ServerLevel} 便捷重载（避免调用点强转）。 */
    public static boolean enabled(ServerLevel level, WorldFeature feature) {
        return level == null || enabled((Level) level, feature);
    }

    /**
     * 纯逻辑查询：指定维度 id 的最终开关（不看 gamerule，不做维度存在性检查）。
     * 未知维度 → default 表；测试与工具可用它独立验证。
     */
    public static boolean enabledByDimension(String dimensionId, WorldFeature feature) {
        if (feature == null) {
            return true;
        }
        if (dimensionId == null || dimensionId.isBlank()) {
            return WorldRuleConfig.get().defaultOf(feature);
        }
        String key = normalize(dimensionId);
        Map<WorldFeature, Boolean> resolved = CACHE.get(key);
        if (resolved == null) {
            resolved = WorldRuleConfig.get().resolved(key);
            CACHE.put(key, resolved);
        }
        Boolean value = resolved.get(feature);
        return value == null ? WorldRuleConfig.get().defaultOf(feature) : value;
    }

    /** 当前维度全部功能的布尔位图（S2C 同步包用；位序 = {@link WorldFeature} 枚举序，最多 64 位）。 */
    public static long maskFor(Level level) {
        long mask = 0L;
        for (WorldFeature feature : WorldFeature.valuesCopy()) {
            if (enabled(level, feature)) {
                mask |= 1L << feature.ordinal();
            }
        }
        return mask;
    }

    // ---------------------------------------------------------------- 系统分组（W12）

    /** 各系统组的成员缓存（枚举序，含 {@link WorldSystem#BOTH} 组）。 */
    private static final Map<WorldSystem, java.util.List<WorldFeature>> GROUPS = buildGroups();

    private static Map<WorldSystem, java.util.List<WorldFeature>> buildGroups() {
        java.util.EnumMap<WorldSystem, java.util.List<WorldFeature>> map =
                new java.util.EnumMap<>(WorldSystem.class);
        for (WorldSystem group : WorldSystem.values()) {
            java.util.List<WorldFeature> members = new java.util.ArrayList<>();
            for (WorldFeature feature : WorldFeature.valuesCopy()) {
                if (feature.inSystem(group)) {
                    members.add(feature);
                }
            }
            map.put(group, java.util.List.copyOf(members));
        }
        return java.util.Collections.unmodifiableMap(map);
    }

    /**
     * 某系统组包含的功能（枚举序）。
     *
     * <p>{@link WorldSystem#RAID}/{@link WorldSystem#BOMB} 组包含各自的专属功能 + 共用功能；
     * {@link WorldSystem#BOTH} 组返回全部 16 个功能。供 Web 编辑器分组与命令提示使用。</p>
     *
     * @param system 系统组（{@code null} 视为 {@link WorldSystem#BOTH}）
     * @return 不可变列表，永不 {@code null}
     */
    public static java.util.List<WorldFeature> featuresFor(WorldSystem system) {
        return GROUPS.getOrDefault(system == null ? WorldSystem.BOTH : system, java.util.List.of());
    }

    /**
     * 某功能所属的系统组（{@code null} 功能返回 {@link WorldSystem#BOTH}）。
     *
     * @param feature 功能
     */
    public static WorldSystem systemOf(WorldFeature feature) {
        return feature == null ? WorldSystem.BOTH : feature.system();
    }

    /**
     * 某系统组在当前维度的位图（仍是同一套 64 位布局，只是按组过滤）。
     *
     * <p>与 {@link #maskFor(Level)} 的关系：任何分组的位图都是全量位图的子集
     * （{@code (groupMask & ~fullMask) == 0}），因此老的同步包/存档位图照旧可读。</p>
     *
     * @param level  查询上下文维度（{@code null} → 全开）
     * @param system 系统组（{@code null} 视为 {@link WorldSystem#BOTH}）
     */
    public static long maskFor(Level level, WorldSystem system) {
        long mask = 0L;
        for (WorldFeature feature : featuresFor(system)) {
            if (enabled(level, feature)) {
                mask |= 1L << feature.ordinal();
            }
        }
        return mask;
    }

    /** {@link ServerLevel} 便捷重载。 */
    public static long maskFor(ServerLevel level, WorldSystem system) {
        return maskFor((Level) level, system);
    }

    /**
     * 某系统组的「全开掩码」：只按归属算位，不看配置。
     *
     * <p>供 Web 表单/协议自检使用（哪个 bit 属于哪个组）。</p>
     *
     * @param system 系统组（{@code null} 视为 {@link WorldSystem#BOTH}）
     */
    public static long maskOf(WorldSystem system) {
        long mask = 0L;
        for (WorldFeature feature : featuresFor(system)) {
            mask |= 1L << feature.ordinal();
        }
        return mask;
    }

    /**
     * 某系统组在当前维度是否有<b>任一</b>功能开启。
     *
     * @param level  查询上下文维度（{@code null} → {@code true}，与 {@link #enabled} 一致）
     * @param system 系统组（{@code null} 视为 {@link WorldSystem#BOTH}）
     */
    public static boolean enabledFor(Level level, WorldSystem system) {
        if (level == null) {
            return true;
        }
        return maskFor(level, system) != 0L;
    }

    /** {@link ServerLevel} 便捷重载。 */
    public static boolean enabledFor(ServerLevel level, WorldSystem system) {
        return level == null || enabledFor((Level) level, system);
    }

    /** 重载配置表并清空解析缓存（命令 {@code /dn world set|reset}、{@code /reload} 后用）。 */
    public static void reload() {
        WorldRuleConfig.get().reload();
        invalidate();
        DeltaNexus.LOGGER.info("[DN] 世界规则已重载并清空缓存");
    }

    /** 只清空缓存（内存表已改、或需要强制重建时用）。 */
    public static void invalidate() {
        CACHE.clear();
    }

    /** 把当前服务器全部玩家所在维度的开关位图同步下去（登录与命令后调用）。 */
    public static void sendTo(ServerPlayer player) {
        if (player == null) {
            return;
        }
        if (player.level() instanceof ServerLevel level) {
            PacketHandler.sendToPlayer(player, new S2CWorldRulesPacket(maskFor(level)));
        }
    }

    /** 给当前在线玩家全体同步（命令生效后调用）。 */
    public static void sendToAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sendTo(player);
        }
    }

    /** 维度 id（{@code minecraft:overworld} 形式）。 */
    public static String dimensionId(Level level) {
        return level == null ? "" : level.dimension().location().toString();
    }

    // ---------------------------------------------------------------- 内部

    /** gamerule dnWorldRules：false 时忽略 by_dimension 覆盖；未注册/读取失败按 true（避免误关功能）。 */
    private static boolean overridesAllowed(Level level) {
        if (!(level instanceof ServerLevel)) {
            return true;
        }
        try {
            return level.getGameRules().getBoolean(DnWorldRules.WORLD_RULES);
        } catch (Throwable t) {
            return true;
        }
    }

    private static String normalize(String dimensionId) {
        return dimensionId.trim().toLowerCase(java.util.Locale.ROOT);
    }
}
