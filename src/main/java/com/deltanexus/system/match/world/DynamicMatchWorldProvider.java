package com.deltanexus.system.match.world;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.compat.infiniverse.InfiniverseBridge;
import com.deltanexus.system.match.core.MatchDefinition;
import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.core.MatchWorldProvider;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * 动态维度实现：每个战局分配一个独立维度，靠 Infiniverse 创建/卸载，实现「一局一维度」并发。
 *
 * <p>维度 id 由配置 {@code match/global.json → world.dynamic_dimension_prefix}（默认
 * {@code deltanexus:match_}）+ 战局定义 id 拼成，例如 {@code raid_demo} →
 * {@code deltanexus:match_raid_demo}。定义 id 里不合法的字符会被规整为 {@code _}，
 * 因此同一份配置在任意 id 下都能拿到合法维度名。</p>
 *
 * <p>生命周期映射：</p>
 * <ul>
 *   <li>{@link #prepare} → {@code InfiniverseBridge.allocateDimension}（已存在则复用，不重建）；</li>
 *   <li>{@link #teleport} → 维度未加载时先 {@code prepare} 再传送到定义出生点；</li>
 *   <li>{@link #reset} → 维度在就复用，不在就重建（真清场交给战局规则模块，本类不破坏方块）；</li>
 *   <li>{@link #release} → {@code release_on_match_end=true} 时提交卸载，Infiniverse 随后 post
 *       {@code UnregisterDimensionEvent} 回收，本类通过反射注册的回调把本地登记表清干净。</li>
 * </ul>
 *
 * <p><b>降级</b>：Infiniverse 未安装/API 不可用时 {@link #available()} 为 false，所有方法返回
 * false 或空操作并只 warn，不抛异常；{@link MatchWorldProvider#select()} 会自动改选固定世界。</p>
 *
 * <p><b>线程模型</b>：分配表是 {@link ConcurrentHashMap} 的 keySet，其余无可变状态；
 * 方法须在服务端主线程调用（创建/传送维度要求）。</p>
 */
public final class DynamicMatchWorldProvider implements MatchWorldProvider {

    /** 动态维度实现 id（配置/日志里使用）。 */
    public static final String ID = "dynamic";

    /** 维度 id 前缀的出厂默认值（{@code <namespace>:<pathPrefix>}）。 */
    public static final String DEFAULT_PREFIX = "deltanexus:match_";

    /** 前缀缺省时使用的命名空间。 */
    private static final String DEFAULT_NAMESPACE = "deltanexus";

    /** 维度 path 段的最大长度（超长截断，避免非法 id）。 */
    private static final int MAX_PATH_LENGTH = 128;

    private static final DynamicMatchWorldProvider INSTANCE = new DynamicMatchWorldProvider();

    /** 本 provider 分配过的维度（用于 release 与卸载回调清理）。 */
    private final Set<ResourceLocation> allocated = ConcurrentHashMap.newKeySet();

    /** 卸载回调只向桥登记一次。 */
    private final AtomicBoolean installed = new AtomicBoolean();

    /** @return 全局单例（内部有分配表，建议共享）。 */
    public static DynamicMatchWorldProvider instance() {
        return INSTANCE;
    }

    /** 允许按配置实例化；实例各自持有分配表，接线方应尽量用 {@link #instance()}。 */
    public DynamicMatchWorldProvider() {
    }

    @Override
    public String id() {
        return ID;
    }

    /** @return Infiniverse 是否可用（纯能力判定，不看配置开关）。 */
    @Override
    public boolean available() {
        return InfiniverseBridge.available();
    }

    @Override
    public boolean prepare(@Nullable MatchDefinition definition) {
        if (definition == null) {
            return false;
        }
        install();
        if (!InfiniverseBridge.available()) {
            InfiniverseBridge.logFallbackOnce();
            return false;
        }
        ResourceLocation id = dimensionId(definition);
        if (id == null) {
            DeltaNexus.LOGGER.warn("[DN] 战局 {} 无法推导动态维度 id（定义 id={}）", definition.id(), definition.id());
            return false;
        }
        if (!InfiniverseBridge.allocateDimension(id)) {
            DeltaNexus.LOGGER.warn("[DN] 战局 {} 的动态维度 {} 准备失败，本局应中止或回落固定世界",
                    definition.id(), id);
            return false;
        }
        allocated.add(id);
        DeltaNexus.LOGGER.info("[DN] 战局 {} 使用动态维度 {}", definition.id(), id);
        return true;
    }

    @Override
    public boolean teleport(@Nullable ServerPlayer player, @Nullable MatchDefinition definition) {
        if (player == null || definition == null) {
            return false;
        }
        ResourceLocation id = dimensionId(definition);
        if (id == null) {
            return false;
        }
        if (!InfiniverseBridge.isLoaded(id) && !prepare(definition)) {
            return false;
        }
        return InfiniverseBridge.teleport(player, id,
                definition.spawnX(), definition.spawnY(), definition.spawnZ(),
                definition.spawnYaw(), definition.spawnPitch());
    }

    /** W13：确保动态维度已分配并返回其服务端世界；未加载时先分配。 */
    @Override
    public ServerLevel level(MinecraftServer server, MatchDefinition definition) {
        if (server == null || definition == null) {
            return null;
        }
        ResourceLocation id = dimensionId(definition);
        if (id == null) {
            return null;
        }
        if (!InfiniverseBridge.isLoaded(id) && !prepare(definition)) {
            return null;
        }
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
    }

    @Override
    public boolean reset(@Nullable MatchDefinition definition) {        if (definition == null) {
            return false;
        }
        if (!InfiniverseBridge.available()) {
            InfiniverseBridge.logFallbackOnce();
            return false;
        }
        ResourceLocation id = dimensionId(definition);
        if (id == null) {
            return false;
        }
        if (!InfiniverseBridge.isLoaded(id)) {
            // 维度已被回收：重建后即可复用（动态维度不需要"清场"，重建本身即干净状态）。
            DeltaNexus.LOGGER.info("[DN] 战局 {} 的动态维度 {} 已不在，重新分配", definition.id(), id);
            return prepare(definition);
        }
        DeltaNexus.LOGGER.info("[DN] 战局 {} 复用动态维度 {}（方块/实体清理由战局规则模块负责）",
                definition.id(), id);
        return true;
    }

    @Override
    public void release(@Nullable MatchDefinition definition) {
        if (definition == null) {
            return;
        }
        ResourceLocation id = dimensionId(definition);
        if (id == null) {
            return;
        }
        if (!MatchGlobalConfig.get().world().releaseOnMatchEnd()) {
            DeltaNexus.LOGGER.info("[DN] 战局 {} 结束：按配置保留动态维度 {}", definition.id(), id);
            return;
        }
        if (!InfiniverseBridge.available()) {
            allocated.remove(id);
            return;
        }
        if (InfiniverseBridge.releaseDimension(id)) {
            allocated.remove(id);
        }
    }

    /** @return 本 provider 已分配（尚未回收）的维度 id 只读视图。 */
    public Set<ResourceLocation> allocatedDimensions() {
        return Collections.unmodifiableSet(allocated);
    }

    /**
     * 推导战局对应的动态维度 id：{@code prefix + 规整后的定义 id}。
     *
     * @param definition 战局定义（null 返回 null）
     * @return 合法维度 id；前缀/结果非法时返回 null
     */
    @Nullable
    public static ResourceLocation dimensionId(@Nullable MatchDefinition definition) {
        return definition == null ? null : dimensionId(definition.id());
    }

    /**
     * @param matchId 战局定义 id（如 {@code raid_demo}；null/空白返回 null）
     * @return 合法维度 id，例如 {@code deltanexus:match_raid_demo}
     */
    @Nullable
    public static ResourceLocation dimensionId(@Nullable String matchId) {
        if (matchId == null || matchId.trim().isEmpty()) {
            return null;
        }
        String prefix = prefix();
        String namespace = DEFAULT_NAMESPACE;
        String pathPrefix = prefix;
        int colon = prefix.indexOf(':');
        if (colon >= 0) {
            namespace = prefix.substring(0, colon);
            pathPrefix = prefix.substring(colon + 1);
        }
        String path = sanitizePath(pathPrefix + matchId);
        return ResourceLocation.tryParse(namespace + ":" + path);
    }

    private static String prefix() {
        try {
            String configured = MatchGlobalConfig.get().world().dynamicDimensionPrefix();
            if (configured != null && !configured.trim().isEmpty()) {
                return configured.trim();
            }
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 读取 dynamic_dimension_prefix 失败，使用默认前缀：{}", e.toString());
        }
        return DEFAULT_PREFIX;
    }

    /** 把任意 id 规整成合法 resource path（小写、非法字符换下划线、限长）。 */
    private static String sanitizePath(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = Character.toLowerCase(raw.charAt(i));
            boolean valid = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-' || c == '.' || c == '/';
            sb.append(valid ? c : '_');
        }
        String out = sb.toString();
        while (out.startsWith("/")) {
            out = out.substring(1);
        }
        if (out.isEmpty()) {
            out = "match";
        }
        return out.length() > MAX_PATH_LENGTH ? out.substring(0, MAX_PATH_LENGTH) : out;
    }

    /** 登记卸载回调（幂等）：维度被 Infiniverse 回收时清掉本地分配记录。 */
    private void install() {
        if (installed.compareAndSet(false, true)) {
            Consumer<ResourceLocation> callback = this::onDimensionUnregistered;
            if (!InfiniverseBridge.addUnregisterListener(callback)) {
                installed.set(false);
            }
        }
    }

    /** Infiniverse {@code UnregisterDimensionEvent} 回调（服务端主线程）。 */
    private void onDimensionUnregistered(ResourceLocation id) {
        if (allocated.remove(id)) {
            DeltaNexus.LOGGER.info("[DN] 动态维度 {} 已被 Infiniverse 回收，相关战局需重新分配", id);
        }
    }
}
