package com.deltanexus.system.compat.infiniverse;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Infiniverse 软依赖反射桥（0.6.0Beta W12）：把「一局一维度」所需的动态维度 API 包成
 * <b>零编译期依赖</b> 的静态方法，模组未安装/版本不符时全部优雅回落。
 *
 * <p><b>为什么反射</b>：{@code libs/} 里没有 Infiniverse 的 jar，构建必须保持 {@code --offline}
 * 可编译，因此禁止 {@code import commoble.infiniverse.*}。这里只通过
 * {@link Class#forName(String, boolean, ClassLoader)} + {@link Method#invoke} 访问对端 API，
 * 任何一步失败都只 {@code warn} 一次并让方法返回 {@code false}，<b>绝不抛异常、绝不崩溃</b>。</p>
 *
 * <p><b>版本适配</b>：1.20.1 Forge 只发布 1.0.0.5，包名
 * {@code commoble.infiniverse.api}；Infiniverse 2.0.0.0 起把包名挪到 {@code net.commoble.*}
 * 且只发 1.20.4/NeoForge。为了让同一份代码在两种前缀下都能接上，{@link #API_CLASSES} 与
 * {@link #EVENT_CLASSES} 都是「旧前缀优先、新前缀兜底」的候选数组。</p>
 *
 * <p><b>线程模型</b>：所有方法须在服务端主线程调用（{@code getOrCreateLevel} /
 * {@code teleportTo} 要求）；内部缓存的 {@link Method} 在首次解析后只读，可跨线程读。</p>
 *
 * <p><b>测试</b>：{@link #clearCacheForTests()} 清空全部探测缓存（含监听器注册标记），
 * 供 GameTest 复测「未安装 → 回落」路径。</p>
 */
public final class InfiniverseBridge {

    /** Infiniverse 的 modid。 */
    public static final String MOD_ID = "infiniverse";

    /** API 类候选（1.20.1 用 commoble，2.x 用 net.commoble）。 */
    private static final String[] API_CLASSES = {
            "commoble.infiniverse.api.InfiniverseAPI",
            "net.commoble.infiniverse.api.InfiniverseAPI"
    };

    /** 卸载事件类候选（与 {@link #API_CLASSES} 同步）。 */
    private static final String[] EVENT_CLASSES = {
            "commoble.infiniverse.api.UnregisterDimensionEvent",
            "net.commoble.infiniverse.api.UnregisterDimensionEvent"
    };

    /** 「未安装 Infiniverse，已回落固定世界」只提示一次的闸门。 */
    private static final AtomicBoolean FALLBACK_WARNED = new AtomicBoolean();

    /** 「卸载事件监听注册失败」只提示一次的闸门。 */
    private static final AtomicBoolean LISTENER_WARNED = new AtomicBoolean();

    /** 维度被 Infiniverse 卸载时的回调（{@link ResourceLocation} 为维度 id）。 */
    private static final List<Consumer<ResourceLocation>> UNREGISTER_LISTENERS = new CopyOnWriteArrayList<>();

    private static volatile Boolean modLoaded;
    private static volatile Boolean apiAvailable;
    private static volatile Object apiInstance;
    private static volatile String resolvedApiClass;
    private static volatile Method methodGetOrCreateLevel;
    private static volatile Method methodMarkForUnregistration;
    private static volatile Method methodPendingUnregistrations;
    private static volatile boolean listenerRegistered;
    private static volatile boolean eventSupported = true;

    private InfiniverseBridge() {
    }

    // ------------------------------------------------------------------
    // 探测
    // ------------------------------------------------------------------

    /** @return 是否存在 modid 为 {@code infiniverse} 的模组（结果缓存）。 */
    public static boolean isModLoaded() {
        Boolean cached = modLoaded;
        if (cached != null) {
            return cached;
        }
        boolean loaded = false;
        try {
            ModList list = ModList.get();
            loaded = list != null && list.isLoaded(MOD_ID);
        } catch (Throwable t) {
            // ModList 尚未初始化（极早期调用）：按未安装处理，不缓存 false 以免永久误判。
            DeltaNexus.LOGGER.debug("[DN] Infiniverse 探测时 ModList 不可用：{}", t.toString());
            return false;
        }
        modLoaded = loaded;
        return loaded;
    }

    /**
     * @return 动态维度 API 是否可用（模组已装 + API 类/方法齐备）。
     *         首次为 {@code false} 时会打一次「已回落固定世界」的提示。
     */
    public static boolean available() {
        Boolean cached = apiAvailable;
        if (cached != null) {
            return cached;
        }
        boolean ok = resolveApi();
        apiAvailable = ok;
        if (!ok) {
            logFallbackOnce();
            // 仍然尝试注册卸载监听（若事件类在、API 类不在的奇葩版本也能兜住）。
            ensureUnregisterListener();
        }
        return ok;
    }

    /** @return 一行可读状态（写日志/报告用），例如 {@code infiniverse=absent}。 */
    public static String describe() {
        if (!isModLoaded()) {
            return "infiniverse=absent";
        }
        if (!resolveApi()) {
            return "infiniverse=present(api-unresolved)";
        }
        String cls = resolvedApiClass;
        return "infiniverse=present(" + (cls == null ? "api" : cls) + ")";
    }

    /**
     * 打一次「Infiniverse 不可用 → 回落固定世界」的提示（幂等）。
     * 供 {@code MatchWorldProvider} 选择实现时显式调用，避免重复刷屏。
     */
    public static void logFallbackOnce() {
        if (FALLBACK_WARNED.compareAndSet(false, true)) {
            DeltaNexus.LOGGER.info(
                    "[DN] 动态维度未启用（未安装 Infiniverse / API 不可用），战局维度回落为固定世界；"
                            + "如需并发一局一维度请安装 infiniverse 1.20.1-1.0.0.5（可选依赖，缺失不影响启动）");
        }
    }

    private static boolean resolveApi() {
        if (apiInstance != null) {
            return true;
        }
        if (!isModLoaded()) {
            return false;
        }
        synchronized (InfiniverseBridge.class) {
            if (apiInstance != null) {
                return true;
            }
            ClassLoader loader = InfiniverseBridge.class.getClassLoader();
            for (String className : API_CLASSES) {
                try {
                    Class<?> apiClass = Class.forName(className, true, loader);
                    Method get = apiClass.getMethod("get");
                    Object instance = get.invoke(null);
                    if (instance == null) {
                        continue;
                    }
                    Method create = apiClass.getMethod("getOrCreateLevel",
                            MinecraftServer.class, ResourceKey.class, Supplier.class);
                    Method mark = apiClass.getMethod("markDimensionForUnregistration",
                            MinecraftServer.class, ResourceKey.class);
                    Method pending = apiClass.getMethod("getLevelsPendingUnregistration");
                    apiInstance = instance;
                    methodGetOrCreateLevel = create;
                    methodMarkForUnregistration = mark;
                    methodPendingUnregistrations = pending;
                    resolvedApiClass = className;
                    DeltaNexus.LOGGER.info("[DN] Infiniverse 已接入：{}", className);
                    return true;
                } catch (Throwable t) {
                    DeltaNexus.LOGGER.warn("[DN] Infiniverse API {} 不可用：{}", className, t.toString());
                }
            }
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 维度生命周期
    // ------------------------------------------------------------------

    /**
     * 创建（或取用已存在的）动态维度。
     *
     * <p>实现走 Infiniverse 的
     * {@code ServerLevel getOrCreateLevel(MinecraftServer, ResourceKey<Level>, Supplier<LevelStem>)}：
     * 维度已注册时它直接返回既有 {@link ServerLevel}，不会重复创建；否则调用
     * {@code dimensionFactory} 生成 {@link LevelStem}（这里克隆主世界的维度类型与区块生成器）。</p>
     *
     * @param id 维度 id（形如 {@code deltanexus:match_raid_demo}），null 时返回 false
     * @return 是否可用（已存在或新建成功）；任何反射/参数失败都返回 false 并 warn
     */
    public static boolean allocateDimension(@Nullable ResourceLocation id) {
        if (id == null) {
            return false;
        }
        if (!available()) {
            return false;
        }
        MinecraftServer server = currentServer();
        if (server == null) {
            DeltaNexus.LOGGER.warn("[DN] 动态维度 {} 创建失败：当前没有运行中的服务端", id);
            return false;
        }
        try {
            ResourceKey<Level> key = keyOf(id);
            Supplier<LevelStem> factory = () -> {
                LevelStem stem = buildLevelStem(server);
                if (stem == null) {
                    throw new IllegalStateException("[DN] 无法克隆主世界的维度类型/区块生成器");
                }
                return stem;
            };
            Object result = methodGetOrCreateLevel.invoke(apiInstance, server, key, factory);
            if (result instanceof ServerLevel level) {
                DeltaNexus.LOGGER.info("[DN] 动态维度就绪：{}（{}）", id, level.dimension().location());
                return true;
            }
            DeltaNexus.LOGGER.warn("[DN] 动态维度 {} 创建失败：getOrCreateLevel 返回 {}", id, result);
            return false;
        } catch (Throwable t) {
            DeltaNexus.LOGGER.warn("[DN] 动态维度 {} 创建失败（反射调用异常）：{}", id, t.toString());
            return false;
        }
    }

    /**
     * 标记维度待卸载（Infiniverse 会在后续 tick 的 END 阶段通过
     * {@code UnregisterDimensionEvent} 统一回收；监听器可取消，本桥不取消）。
     *
     * @param id 维度 id；维度不存在/未加载时返回 false（幂等，不抛）
     * @return 是否成功提交卸载请求
     */
    public static boolean releaseDimension(@Nullable ResourceLocation id) {
        if (id == null) {
            return false;
        }
        if (!available()) {
            return false;
        }
        MinecraftServer server = currentServer();
        if (server == null) {
            DeltaNexus.LOGGER.warn("[DN] 动态维度 {} 卸载失败：当前没有运行中的服务端", id);
            return false;
        }
        if (!isLoaded(id)) {
            DeltaNexus.LOGGER.info("[DN] 动态维度 {} 未加载，无需卸载", id);
            return false;
        }
        try {
            methodMarkForUnregistration.invoke(apiInstance, server, keyOf(id));
            DeltaNexus.LOGGER.info("[DN] 动态维度 {} 已提交卸载", id);
            return true;
        } catch (Throwable t) {
            DeltaNexus.LOGGER.warn("[DN] 动态维度 {} 卸载失败（反射调用异常）：{}", id, t.toString());
            return false;
        }
    }

    /** @return 维度当前是否已加载（服务端 {@code getLevel} 非空；无服务端时为 false）。 */
    public static boolean isLoaded(@Nullable ResourceLocation id) {
        if (id == null) {
            return false;
        }
        MinecraftServer server = currentServer();
        if (server == null) {
            return false;
        }
        try {
            return server.getLevel(keyOf(id)) != null;
        } catch (Throwable t) {
            DeltaNexus.LOGGER.warn("[DN] 查询维度 {} 加载状态失败：{}", id, t.toString());
            return false;
        }
    }

    /**
     * @param id 维度 id
     * @return 该维度是否已被 Infiniverse 标记为待卸载（API 不可用时 false）
     */
    public static boolean isPendingUnregistration(@Nullable ResourceLocation id) {
        if (id == null || !available()) {
            return false;
        }
        try {
            Object result = methodPendingUnregistrations.invoke(apiInstance);
            if (!(result instanceof Set<?> keys)) {
                return false;
            }
            ResourceKey<Level> key = keyOf(id);
            for (Object entry : new ArrayList<>(keys)) {
                if (key.equals(entry)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            DeltaNexus.LOGGER.warn("[DN] 查询维度 {} 待卸载状态失败：{}", id, t.toString());
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 传送
    // ------------------------------------------------------------------

    /** 传送到维度的共享出生点（无坐标来源时的兜底）。 */
    public static boolean teleport(@Nullable ServerPlayer player, @Nullable ResourceLocation id) {
        if (player == null || id == null) {
            return false;
        }
        ServerLevel level = levelOf(player.getServer(), id);
        if (level == null) {
            DeltaNexus.LOGGER.warn("[DN] 传送到维度 {} 失败：维度不存在或未加载", id);
            return false;
        }
        BlockPos spawn = level.getSharedSpawnPos();
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spawn.getX(), spawn.getZ());
        player.teleportTo(level, spawn.getX() + 0.5D, y, spawn.getZ() + 0.5D, 0.0F, 0.0F);
        return true;
    }

    /** 传送到指定坐标（战局定义里的出生点）。 */
    public static boolean teleport(@Nullable ServerPlayer player,
                                   @Nullable ResourceLocation id,
                                   double x, double y, double z,
                                   float yaw, float pitch) {
        if (player == null || id == null) {
            return false;
        }
        ServerLevel level = levelOf(player.getServer(), id);
        if (level == null) {
            DeltaNexus.LOGGER.warn("[DN] 传送到维度 {} 失败：维度不存在或未加载", id);
            return false;
        }
        player.teleportTo(level, x, y, z, yaw, pitch);
        return true;
    }

    // ------------------------------------------------------------------
    // 卸载事件（反射注册）
    // ------------------------------------------------------------------

    /**
     * 注册维度卸载回调：Infiniverse 回收维度前会 post {@code UnregisterDimensionEvent}，
     * 这里反射读取其 {@code getLevel()} 并转成维度 id 回调给注册者。
     *
     * <p>幂等：同一进程只向 Forge 总线注册一次；事件类不存在（未装 Infiniverse）时静默返回 false。</p>
     *
     * @return 监听器是否处于已注册状态
     */
    public static boolean ensureUnregisterListener() {
        if (listenerRegistered) {
            return true;
        }
        if (!eventSupported) {
            return false;
        }
        synchronized (InfiniverseBridge.class) {
            if (listenerRegistered) {
                return true;
            }
            Class<?> eventClass = resolveEventClass();
            if (eventClass == null) {
                eventSupported = false;
                return false;
            }
            try {
                Method getLevel = eventClass.getMethod("getLevel");
                Consumer<Object> listener = event -> {
                    try {
                        Object level = getLevel.invoke(event);
                        if (level instanceof ServerLevel serverLevel) {
                            ResourceLocation id = serverLevel.dimension().location();
                            for (Consumer<ResourceLocation> callback : UNREGISTER_LISTENERS) {
                                try {
                                    callback.accept(id);
                                } catch (Throwable t) {
                                    DeltaNexus.LOGGER.warn("[DN] 维度卸载回调异常（{}）：{}", id, t.toString());
                                }
                            }
                        }
                    } catch (Throwable t) {
                        DeltaNexus.LOGGER.warn("[DN] 处理 UnregisterDimensionEvent 失败：{}", t.toString());
                    }
                };
                // 事件类型只能运行期确定：用带 Class 的显式重载注册，避免 lambda 泛型推断成 Object。
                addListenerUnchecked(eventClass, listener);
                listenerRegistered = true;
                DeltaNexus.LOGGER.info("[DN] 已注册 Infiniverse 维度卸载监听：{}", eventClass.getName());
                return true;
            } catch (Throwable t) {
                if (LISTENER_WARNED.compareAndSet(false, true)) {
                    DeltaNexus.LOGGER.warn("[DN] 注册 Infiniverse 维度卸载监听失败（功能降级，不影响启动）：{}",
                            t.toString());
                }
                return false;
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void addListenerUnchecked(Class<?> eventClass, Consumer<Object> listener) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, (Class) eventClass, (Consumer) listener);
    }

    /**
     * @param listener 维度卸载回调（参数为被卸载维度 id），null 忽略
     * @return 是否登记成功
     */
    public static boolean addUnregisterListener(@Nullable Consumer<ResourceLocation> listener) {
        if (listener == null) {
            return false;
        }
        if (!UNREGISTER_LISTENERS.contains(listener)) {
            UNREGISTER_LISTENERS.add(listener);
        }
        ensureUnregisterListener();
        return true;
    }

    /** @param listener 要移除的回调 */
    public static void removeUnregisterListener(@Nullable Consumer<ResourceLocation> listener) {
        if (listener != null) {
            UNREGISTER_LISTENERS.remove(listener);
        }
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    /** @return 当前运行中的服务端（无则 null，不抛）。 */
    @Nullable
    public static MinecraftServer currentServer() {
        try {
            return ServerLifecycleHooks.getCurrentServer();
        } catch (Throwable t) {
            return null;
        }
    }

    /** @return 维度 key（{@code ResourceKey.create(Registries.DIMENSION, id)}）。 */
    public static ResourceKey<Level> keyOf(ResourceLocation id) {
        return ResourceKey.create(Registries.DIMENSION, id);
    }

    @Nullable
    private static ServerLevel levelOf(@Nullable MinecraftServer server, ResourceLocation id) {
        if (server == null) {
            return null;
        }
        try {
            return server.getLevel(keyOf(id));
        } catch (Throwable t) {
            return null;
        }
    }

    @Nullable
    private static Class<?> resolveEventClass() {
        ClassLoader loader = InfiniverseBridge.class.getClassLoader();
        for (String className : EVENT_CLASSES) {
            try {
                return Class.forName(className, false, loader);
            } catch (Throwable ignored) {
                // 试下一个候选前缀
            }
        }
        return null;
    }

    /**
     * 克隆主世界的维度形状：{@link DimensionType} 沿用主世界注册项，区块生成器用
     * {@code ChunkGenerator.CODEC} 做一次注册表感知的编码/解码往返（与 Infiniverse 官方
     * ExampleMod 的做法一致，避免两个维度共享同一个生成器实例）。
     *
     * @return 新的 {@link LevelStem}；失败返回 null（由调用方降级）
     */
    @Nullable
    private static LevelStem buildLevelStem(MinecraftServer server) {
        try {
            ServerLevel overworld = server.overworld();
            if (overworld == null) {
                return null;
            }
            Holder<DimensionType> type = overworld.dimensionTypeRegistration();
            ChunkGenerator generator = cloneGenerator(server, overworld);
            if (type == null || generator == null) {
                return null;
            }
            return new LevelStem(type, generator);
        } catch (Throwable t) {
            DeltaNexus.LOGGER.warn("[DN] 构造 LevelStem 失败：{}", t.toString());
            return null;
        }
    }

    @Nullable
    private static ChunkGenerator cloneGenerator(MinecraftServer server, ServerLevel overworld) {
        ChunkGenerator original = overworld.getChunkSource().getGenerator();
        try {
            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, server.registryAccess());
            Tag encoded = ChunkGenerator.CODEC.encodeStart(ops, original).result().orElse(null);
            if (encoded != null) {
                ChunkGenerator copy = ChunkGenerator.CODEC.parse(ops, encoded).result().orElse(null);
                if (copy != null) {
                    return copy;
                }
            }
            DeltaNexus.LOGGER.warn("[DN] 区块生成器 CODEC 往返失败，降级为共享主世界生成器实例");
        } catch (Throwable t) {
            DeltaNexus.LOGGER.warn("[DN] 区块生成器克隆失败，降级为共享主世界生成器实例：{}", t.toString());
        }
        return original;
    }

    /**
     * 清空全部探测/方法缓存（GameTest 复测用）。
     *
     * <p>注意：已注册到 Forge 总线的监听器<b>不会</b>被反注册（Forge 无法按 lambda 反注册），
     * 只清空回调列表与「已注册」标记；真实环境里本方法不会被调用。</p>
     */
    public static void clearCacheForTests() {
        synchronized (InfiniverseBridge.class) {
            modLoaded = null;
            apiAvailable = null;
            apiInstance = null;
            resolvedApiClass = null;
            methodGetOrCreateLevel = null;
            methodMarkForUnregistration = null;
            methodPendingUnregistrations = null;
            eventSupported = true;
            listenerRegistered = false;
            UNREGISTER_LISTENERS.clear();
            FALLBACK_WARNED.set(false);
            LISTENER_WARNED.set(false);
        }
    }

    /** @return 当前登记的回调数量（测试用）。 */
    public static int listenerCount() {
        return UNREGISTER_LISTENERS.size();
    }
}
