package com.deltanexus.system.match.world;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchDefinition;
import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.core.MatchWorldProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 多实例战局世界提供者（B13-C，用户 m18615 + m18653 拍板）。
 *
 * <h2>它解决什么问题</h2>
 * <p>同一张战局地图要能同时开好几局，玩家互不打扰。做法是：把管理员在源世界里搭好的那块
 * 长方体（{@link MatchDefinition.Bounds}）<b>整块复制</b>到模组自带的空维度里，每局占一格。
 * 格子与格子之间至少留 {@code world.min_spacing} 格空地（默认 1024）。</p>
 *
 * <h2>为什么不依赖 InfiniVerse</h2>
 * <p>B13-B 起删掉了它。原版机制就够了：把
 * {@code data/deltanexus/dimension/matches.json} 与
 * {@code data/deltanexus/dimension_type/match_void.json} 放进模组 jar，
 * {@code MinecraftServer#createLevels} 启动时会遍历 {@code Registries.LEVEL_STEM}
 * 自动创建这个维度。之后 {@code server.getLevel(...)} 就能拿到，永远存在。</p>
 *
 * <h2>为什么要分帧</h2>
 * <p>一块 128×128×64 的地是 100 万格，一口气复制完服务器会卡住好几秒。
 * 所以 {@link #prepare} 只<b>登记</b>复制任务并返回 true，真正搬运在
 * {@link #tick(MinecraftServer)} 里按 {@code world.blocks_per_tick}（默认 4096）逐 tick 推进。
 * 准备阶段的时长由 {@code MatchInstance} 的 PREPARING 阶段兜着——本类通过
 * {@link #isReady(MatchDefinition)} 告诉它「这一局的地铺完了没有」。</p>
 *
 * <h2>格子怎么摆</h2>
 * <p>沿 X 轴排开（Z 固定为 0 起），每个格子占
 * {@code sizeX + minSpacing} 宽。选择「沿 X 排」而不是二维打包，是因为一维排布没有
 * 装箱失败的可能，且管理员一眼能从坐标算出第 N 局在哪：
 * {@code originX = Σ(前面所有格子的 sizeX + minSpacing)}。</p>
 *
 * <p>线程模型：{@link #prepare} / {@link #tick} / {@link #release} 都在服务端主线程调用
 * （{@code MatchEvents.onServerTick} 与 {@code MatchRegistry} 都在主线程）。
 * 复制任务表用 {@link ConcurrentHashMap} 只是为了让 GameTest 的假玩家线程能读。</p>
 */
public final class VoidMatchWorldProvider implements MatchWorldProvider {

    /** 提供者 id（写进日志用）。 */
    public static final String ID = "void";

    /**
     * 空维度 id 的默认值——与
     * {@code src/main/resources/data/deltanexus/dimension/matches.json} 对应。
     */
    public static final String DEFAULT_DIMENSION = "deltanexus:matches";

    private static final VoidMatchWorldProvider INSTANCE = new VoidMatchWorldProvider();

    /**
     * 每局一个复制任务。键 = 战局定义 id。
     *
     * <p>战局结束（{@link #release}）时移除；若配置要求清场，则换成「清空任务」继续跑。</p>
     */
    private final Map<String, CopyJob> jobs = new ConcurrentHashMap<>();

    /** 格子分配表：战局定义 id → 格子原点（X 与 Z）。 */
    private final Map<String, Grid> grids = new ConcurrentHashMap<>();

    /**
     * 复制完成的战局 id（30 期：{@code isReady} 只在复制真正结束、且任务未被释放时返回 true；
     * 此前「没有任务」也返回 true，准备期未登记/已释放时会误判就绪）。
     */
    private final Set<String> readyIds = ConcurrentHashMap.newKeySet();

    private VoidMatchWorldProvider() {
    }

    /** @return 单例。 */
    public static VoidMatchWorldProvider instance() {
        return INSTANCE;
    }

    // ------------------------------------------------------------------
    // MatchWorldProvider
    // ------------------------------------------------------------------

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean available() {
        return true;
    }

    /**
     * 登记复制任务（真正的方块搬运在 {@link #tick} 里分帧做）。
     *
     * <p>返回 true 只表示「任务已登记」，不表示地已经铺好——铺好与否由
     * {@link #isReady(MatchDefinition)} 回答。</p>
     *
     * @param definition 本局定义
     * @return 登记成功（定义没配范围时返回 false，调用方应回落固定世界）
     */
    @Override
    public boolean prepare(MatchDefinition definition) {
        if (definition == null) {
            return false;
        }
        MatchDefinition.Bounds bounds = definition.bounds();
        if (bounds == null || bounds.isSingleBlock()) {
            DeltaNexus.LOGGER.warn("[DN] 战局 {} 的 bounds 无效（{}），无法放进空维度；请用 /dn raid world 选区后再开多实例",
                    definition.id(), bounds == null ? "未配置" : "单点选区");
            return false;
        }
        // 格子按「当前边界尺寸」分配；管理员改了边界大小后必须重算，否则新范围会和旧格子错位。
        Grid grid = grids.get(definition.id());
        if (grid == null || grid.sizeX() != bounds.sizeX() || grid.sizeZ() != bounds.sizeZ()) {
            if (grid != null) {
                grids.remove(definition.id());
            }
            grid = allocateGrid(definition);
            grids.put(definition.id(), grid);
        }
        readyIds.remove(definition.id());
        jobs.put(definition.id(), CopyJob.copy(definition.id(), bounds, grid, definition.dimension()));
        DeltaNexus.LOGGER.info("[DN] 战局 {} 已排入空维度复制队列：格子原点 ({}, {})，范围 {}×{}×{} = {} 格",
                definition.id(), grid.originX(), grid.originZ(),
                bounds.sizeX(), bounds.sizeY(), bounds.sizeZ(), bounds.volume());
        return true;
    }

    /**
     * 推进所有复制/清场任务（每服务端 tick 调一次）。
     *
     * @param server 服务端（null 时直接返回）
     */
    public void tick(@Nullable MinecraftServer server) {
        if (server == null || jobs.isEmpty()) {
            return;
        }
        ServerLevel level = levelOf(server);
        if (level == null) {
            return;
        }
        int budget = Math.max(64, MatchGlobalConfig.get().world().blocksPerTick());
        Iterator<Map.Entry<String, CopyJob>> it = jobs.entrySet().iterator();
        while (it.hasNext()) {
            CopyJob job = it.next().getValue();
            job.advance(level, budget);
            if (job.done()) {
                it.remove();
                if (job.clearMode()) {
                    grids.remove(job.matchId());
                    readyIds.remove(job.matchId());
                } else {
                    readyIds.add(job.matchId());
                    DeltaNexus.LOGGER.info("[DN] 战局 {} 的地已铺完（{} 格）", job.matchId(), job.total());
                }
            }
        }
    }

    /**
     * @param definition 本局定义
     * @return 这一局的地是否已经铺好（未登记过复制任务 / 已释放 / 正在清场时返回 false）
     */
    public boolean isReady(@Nullable MatchDefinition definition) {
        if (definition == null) {
            return false;
        }
        return readyIds.contains(definition.id());
    }

    @Override
    public boolean teleport(ServerPlayer player, MatchDefinition definition) {
        if (player == null || definition == null) {
            return false;
        }
        MinecraftServer server = player.getServer();
        ServerLevel level = levelOf(server);
        if (level == null) {
            DeltaNexus.LOGGER.warn("[DN] 空维度 {} 未加载，无法传送玩家", dimensionId());
            return false;
        }
        double[] mapped = mapSpawn(definition, definition.spawnX(), definition.spawnY(), definition.spawnZ());
        player.teleportTo(level, mapped[0], mapped[1], mapped[2],
                definition.spawnYaw(), definition.spawnPitch());
        return true;
    }

    /**
     * 把源世界坐标平移进本局的格子。
     *
     * <p>Y 不变（空维度的 Y 范围与主世界一致，-64..319）。没配范围或还没分配格子时原样返回——
     * 那种情况下这一局本来就走不通，传送失败由调用方兜底。</p>
     */
    @Override
    public double[] mapSpawn(@Nullable MatchDefinition definition, double x, double y, double z) {
        if (definition == null) {
            return new double[]{x, y, z};
        }
        MatchDefinition.Bounds bounds = definition.bounds();
        Grid grid = grids.get(definition.id());
        if (bounds == null || grid == null) {
            return new double[]{x, y, z};
        }
        int[] mapped = bounds.mapTo((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z),
                grid.originX(), grid.originZ());
        return new double[]{mapped[0] + 0.5D, mapped[1], mapped[2] + 0.5D};
    }

    @Override
    @Nullable
    public MatchDefinition.Bounds placedBounds(@Nullable MatchDefinition definition) {
        if (definition == null) {
            return null;
        }
        MatchDefinition.Bounds bounds = definition.bounds();
        if (bounds == null) {
            return null;
        }
        Grid grid = grids.get(definition.id());
        if (grid == null) {
            // 还没分配格子：不知道这一局会落在哪，交给按战局 id 记录的清理路径
            return null;
        }
        return new MatchDefinition.Bounds(grid.originX(), bounds.minY(), grid.originZ(),
                grid.originX() + bounds.sizeX() - 1, bounds.maxY(),
                grid.originZ() + bounds.sizeZ() - 1);
    }

    @Override
    @Nullable
    public ServerLevel level(@Nullable MinecraftServer server, @Nullable MatchDefinition definition) {
        return levelOf(server);
    }

    @Override
    public boolean reset(MatchDefinition definition) {
        return prepare(definition);
    }

    @Override
    public void release(MatchDefinition definition) {
        if (definition == null) {
            return;
        }
        readyIds.remove(definition.id());
        MatchDefinition.Bounds bounds = definition.bounds();
        if (bounds == null) {
            jobs.remove(definition.id());
            return;
        }
        if (MatchGlobalConfig.get().world().clearOnRelease()) {
            Grid grid = grids.get(definition.id());
            if (grid != null) {
                jobs.put(definition.id(), CopyJob.clear(definition.id(), bounds, grid));
            }
        } else {
            jobs.remove(definition.id());
        }
    }

    // ------------------------------------------------------------------
    // 格子分配
    // ------------------------------------------------------------------

    /**
     * 给一个战局分配格子原点。
     *
     * <p>沿 X 轴依次排开：每个已分配的格子占 {@code sizeX + minSpacing}，
     * 新格子的 {@code originX} 接在最后面。Z 恒为 0——一维排布不会装箱失败。</p>
     *
     * @param definition 本局定义
     * @return 格子（原点 + 尺寸）
     */
    private Grid allocateGrid(MatchDefinition definition) {
        MatchDefinition.Bounds bounds = definition.bounds();
        if (bounds == null) {
            return new Grid(0, 0, 0, 0);
        }
        int spacing = Math.max(0, MatchGlobalConfig.get().world().minSpacing());
        int cursor = 0;
        for (Grid existing : grids.values()) {
            cursor = Math.max(cursor, existing.originX() + existing.sizeX() + spacing);
        }
        return new Grid(cursor, 0, bounds.sizeX(), bounds.sizeZ());
    }

    /**
     * @param server 服务端（可为 null）
     * @return 空维度；未加载或 id 非法时返回 null
     */
    @Nullable
    private ServerLevel levelOf(@Nullable MinecraftServer server) {
        if (server == null) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(dimensionId());
        if (id == null) {
            return null;
        }
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
    }

    /** @return 当前配置的空维度 id（缺省 {@link #DEFAULT_DIMENSION}）。 */
    public String dimensionId() {
        String configured = MatchGlobalConfig.get().world().voidDimension();
        return configured == null || configured.trim().isEmpty() ? DEFAULT_DIMENSION : configured.trim();
    }

    /**
     * 供 GameTest 用：清空所有任务与格子分配。
     */
    public void clearForTests() {
        jobs.clear();
        grids.clear();
        readyIds.clear();
    }

    /**
     * 供 GameTest 用：当前还在排队/进行中的任务数。
     *
     * @return 任务数
     */
    public int pendingJobs() {
        return jobs.size();
    }

    /**
     * 供 GameTest 用：某个战局分配到的格子原点 X（没分配过返回 {@link Integer#MIN_VALUE}）。
     *
     * @param matchId 战局 id
     * @return 原点 X
     */
    public int originXOf(String matchId) {
        Grid grid = grids.get(matchId);
        return grid == null ? Integer.MIN_VALUE : grid.originX();
    }

    // ------------------------------------------------------------------
    // 内部类型
    // ------------------------------------------------------------------

    /**
     * 一个格子。
     *
     * @param originX 原点 X（空维度里的坐标）
     * @param originZ 原点 Z
     * @param sizeX   X 跨度
     * @param sizeZ   Z 跨度
     */
    private record Grid(int originX, int originZ, int sizeX, int sizeZ) {
    }

    /**
     * 一个分帧任务：把源世界的长方体搬进空维度（或反过来清空）。
     *
     * <p>游标 {@code cursor} 是「已经处理到第几格」，按 {@code x → y → z} 的嵌套顺序推进，
     * 每次 {@link #advance} 最多处理 {@code budget} 格。</p>
     */
    private static final class CopyJob {

        private final String matchId;
        private final MatchDefinition.Bounds bounds;
        private final Grid grid;
        private final boolean clearMode;
        /** 源维度 id（30 期：取战局定义里的 dimension，不再写死主世界）。 */
        private final String sourceDimensionId;

        private long cursor;
        private final long total;
        /** 上一次确保加载的目标区块坐标；游标跨区块时才重新 ensure，避免每格查 9 次。 */
        private int lastEnsureChunkX = Integer.MIN_VALUE;
        private int lastEnsureChunkZ = Integer.MIN_VALUE;
        /** 已经 ensure 过的目标区块（打包成 long 键）；30 期：复用已加载区块，每个只加载一次。 */
        private final Set<Long> ensuredChunks = new java.util.HashSet<>();
        /** 源维度缺失的警告只打一次，避免每 tick 刷日志。 */
        private boolean warnedSource;

        private CopyJob(String matchId, MatchDefinition.Bounds bounds, Grid grid, boolean clearMode,
                        @Nullable String sourceDimensionId) {
            this.matchId = matchId;
            this.bounds = bounds;
            this.grid = grid;
            this.clearMode = clearMode;
            this.sourceDimensionId = sourceDimensionId;
            this.total = bounds.volume();
        }

        static CopyJob copy(String matchId, MatchDefinition.Bounds bounds, Grid grid, @Nullable String sourceDimensionId) {
            return new CopyJob(matchId, bounds, grid, false, sourceDimensionId);
        }

        static CopyJob clear(String matchId, MatchDefinition.Bounds bounds, Grid grid) {
            return new CopyJob(matchId, bounds, grid, true, null);
        }

        String matchId() {
            return matchId;
        }

        boolean clearMode() {
            return clearMode;
        }

        long total() {
            return total;
        }

        boolean done() {
            return cursor >= total;
        }

        /**
         * 推进最多 {@code budget} 格。
         *
         * @param target 空维度
         * @param budget 本 tick 的方块预算
         */
        void advance(ServerLevel target, int budget) {
            if (done()) {
                return;
            }
            MinecraftServer server = target.getServer();
            ServerLevel source = resolveSource(server);
            int sizeX = bounds.sizeX();
            int sizeZ = bounds.sizeZ();
            int processed = 0;
            while (cursor < total && processed < budget) {
                long index = cursor++;
                processed++;
                int localX = (int) (index % sizeX);
                long remainder = index / sizeX;
                int localZ = (int) (remainder % sizeZ);
                int localY = (int) (remainder / sizeZ);

                int sourceX = bounds.minX() + localX;
                int sourceY = bounds.minY() + localY;
                int sourceZ = bounds.minZ() + localZ;
                int targetX = grid.originX() + localX;
                int targetY = sourceY;
                int targetZ = grid.originZ() + localZ;

                int targetChunkX = targetX >> 4;
                int targetChunkZ = targetZ >> 4;
                if (targetChunkX != lastEnsureChunkX || targetChunkZ != lastEnsureChunkZ) {
                    // 目标区块及其 3×3 邻域先 ensure FULL：南瓜类方块 onPlace → BlockPattern.find
                    // 用 loadChunks=false 读邻居，未加载区块会让 BlockInWorld.getState() 返回 null → NPE。
                    // 30 期：ensure 过的区块记进 ensuredChunks，跨区块时只补新缺的，避免逐格 9 次尖刺。
                    ensureChunksAround(target, targetChunkX, targetChunkZ, ensuredChunks);
                    lastEnsureChunkX = targetChunkX;
                    lastEnsureChunkZ = targetChunkZ;
                }

                BlockPos targetPos = new BlockPos(targetX, targetY, targetZ);
                if (clearMode) {
                    if (!target.getBlockState(targetPos).isAir()) {
                        target.setBlock(targetPos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),
                                Block.UPDATE_CLIENTS);
                    }
                    continue;
                }
                if (source == null) {
                    continue;
                }
                BlockPos sourcePos = new BlockPos(sourceX, sourceY, sourceZ);
                BlockState state = source.getBlockState(sourcePos);
                // 30 期：空气也要写——复用同一格位时上一局残留的方块必须被清掉，不能跳过。
                // ★ 只用 UPDATE_CLIENTS：带 UPDATE_NEIGHBORS 会让每放一格都触发邻居更新，
                //   几万格就是几万次连锁（青苗、红石、流体），服务器直接卡死。
                target.setBlock(targetPos, state, Block.UPDATE_CLIENTS);
                if (state.isAir()) {
                    continue;
                }
                BlockEntity sourceEntity = source.getBlockEntity(sourcePos);
                if (sourceEntity != null) {
                    var tag = sourceEntity.saveWithoutMetadata();
                    BlockEntity targetEntity = BlockEntity.loadStatic(targetPos, state, tag);
                    if (targetEntity != null) {
                        target.setBlockEntity(targetEntity);
                    }
                }
            }
            if (done()) {
                // 收尾：把改动过的区块一次性推给客户端，比逐格发包便宜得多。
                flushChunks(target);
            }
        }

        /**
         * 解析源维度（30 期：取战局定义里的 dimension；缺失/失败时回落主世界并只警告一次）。
         *
         * @param server 服务端（null 返回 null）
         * @return 源维度；无法解析返回 null
         */
        @Nullable
        private ServerLevel resolveSource(@Nullable MinecraftServer server) {
            if (server == null) {
                return null;
            }
            if (sourceDimensionId != null && !sourceDimensionId.isBlank()) {
                ResourceLocation id = ResourceLocation.tryParse(sourceDimensionId);
                if (id != null) {
                    ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
                    if (level != null) {
                        return level;
                    }
                }
                if (!warnedSource) {
                    warnedSource = true;
                    DeltaNexus.LOGGER.warn("[DN] 战局 {} 的源维度 {} 未加载，复制回落到主世界",
                            matchId, sourceDimensionId);
                }
            }
            return server.overworld();
        }

        /** 把目标区块及其 3×3 邻域以 FULL 状态加载到内存（已确保过的区块跳过）。 */
        private static void ensureChunksAround(ServerLevel target, int chunkX, int chunkZ, Set<Long> ensured) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int cx = chunkX + dx;
                    int cz = chunkZ + dz;
                    long key = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
                    if (ensured.add(key)) {
                        target.getChunk(cx, cz, ChunkStatus.FULL, true);
                    }
                }
            }
        }

        /** 把本次复制涉及的区块标记为已改动，让客户端拿到完整数据。 */
        private void flushChunks(ServerLevel target) {
            int minChunkX = grid.originX() >> 4;
            int maxChunkX = (grid.originX() + bounds.sizeX()) >> 4;
            int minChunkZ = grid.originZ() >> 4;
            int maxChunkZ = (grid.originZ() + bounds.sizeZ()) >> 4;
            for (int cx = minChunkX; cx <= maxChunkX; cx++) {
                for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                    LevelChunk chunk = target.getChunk(cx, cz);
                    chunk.setUnsaved(true);
                }
            }
        }
    }
}
