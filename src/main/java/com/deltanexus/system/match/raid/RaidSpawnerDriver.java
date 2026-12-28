package com.deltanexus.system.match.raid;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.spawner.Spawner;
import com.deltanexus.system.spawner.SpawnerManager;
import com.deltanexus.system.spawner.SpawnerService;
import com.deltanexus.system.spawner.SpawnerWorldStore;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 战局刷兵驱动（0.6.0Beta W12）：把刷兵作为「搜打撤」战局的子系统运行。
 *
 * <p>职责边界：本类只决定「哪个战局、在第几秒、往哪些点位组、最多几个」，
 * 真正的生成/安全检查/行为/NBT 全部复用 {@link SpawnerService}（W12 新增的
 * {@link SpawnerService#execute} 非指令入口），不重写刷怪算法。</p>
 *
 * <p>语义：</p>
 * <ul>
 *   <li>战局 {@link MatchPhase#RUNNING} 期间，按 {@link RaidDefinition.SpawnerSettings} 排期刷兵
 *       （见 {@link RaidSpawnerSession}）；</li>
 *   <li>战局进入结算/结束/被强制停止 → 会话立即丢弃，之后不再刷；同一战局再次进入 RUNNING
 *       会新建会话（从 {@code start_seconds} 重新计时）；</li>
 *   <li>点位：{@code spawner_groups} 里的组名经 {@link SpawnerWorldStore#groups()} 展开为点名，
 *       只在这些点位上刷；组缺失时静默跳过并只告警一次；</li>
 *   <li>{@code spawner_max_alive > 0} 时按「本战局刷出的、仍存活的实体」软上限截断本轮数量。</li>
 * </ul>
 *
 * <p>线程模型：只在服务端主线程（{@code ServerTickEvent} END 阶段）执行；注册表为
 * ConcurrentHashMap，仅用于跨 tick 保存进度。</p>
 */
public final class RaidSpawnerDriver {

    /** 单 tick 最多触发的轮数（透传会话上限，便于外部诊断/测试引用）。 */
    public static final int MAX_ROUNDS_PER_TICK = RaidSpawnerSession.MAX_ROUNDS_PER_ADVANCE;

    /** 战局 id → 刷兵会话状态。 */
    private static final Map<String, SessionState> SESSIONS = new ConcurrentHashMap<>();

    private RaidSpawnerDriver() {
    }

    /**
     * 推进所有摸金战局的刷兵（每个服务端 tick 调用一次）。
     *
     * @param server 服务端（null 时直接返回）
     * @param nowMs  统一时间戳（毫秒），与 {@link MatchManager#tickAll(long)} 同源
     */
    public static void tick(MinecraftServer server, long nowMs) {
        if (server == null) {
            return;
        }
        Set<String> live = new HashSet<>();
        for (MatchInstance instance : MatchManager.instances()) {
            if (!(instance instanceof RaidMatchInstance raid)) {
                continue;
            }
            String matchId = raid.id();
            boolean running = raid.phase() == MatchPhase.RUNNING;
            SessionState state = SESSIONS.get(matchId);
            if (state == null) {
                RaidDefinition.SpawnerSettings settings = raid.raid().spawner();
                if (!running || !settings.active()) {
                    continue;
                }
                state = new SessionState(new RaidSpawnerSession(settings));
                SESSIONS.put(matchId, state);
                DeltaNexus.LOGGER.info("[DN] 战局 {} 刷兵会话开始：组={} 起始={}s 间隔={}s 上限={}",
                        matchId, settings.groups(), settings.startSeconds(),
                        settings.intervalSeconds(), settings.maxAlive());
            }

            long elapsedSeconds = raid.runningElapsedMs(nowMs) / 1000L;
            int rounds = state.session.advance(elapsedSeconds, running);
            if (!state.session.active()) {
                // 战局停止（或配置失效）：会话结束，直到该战局重新进入 RUNNING
                SESSIONS.remove(matchId);
                if (state.session.stopped()) {
                    DeltaNexus.LOGGER.info("[DN] 战局 {} 刷兵会话结束：共 {} 轮，跳过 {} 轮",
                            matchId, state.session.roundsFired(), state.session.roundsSkipped());
                }
                continue;
            }
            live.add(matchId);
            if (rounds <= 0) {
                continue;
            }
            ServerLevel level = resolveLevel(server, raid, state.session.settings());
            if (level == null) {
                state.warnMissingLevel(raid);
                continue;
            }
            for (int i = 0; i < rounds; i++) {
                spawnRound(level, state, nowMs);
            }
        }
        // 已从 MatchManager 移除的战局（含测试 clear）不再保留进度
        SESSIONS.keySet().retainAll(live);
    }

    /** 清空所有会话（关服/测试用）。 */
    public static void clear() {
        SESSIONS.clear();
    }

    /** @return 当前活跃会话数（诊断/测试用）。 */
    public static int activeSessions() {
        return SESSIONS.size();
    }

    // ------------------------------------------------------------------
    // 单轮生成
    // ------------------------------------------------------------------

    /** 按配置的点位组刷一轮（点位组 → 点名 → 与刷兵器自身点位求交）。 */
    private static void spawnRound(ServerLevel level, SessionState state, long nowMs) {
        RaidDefinition.SpawnerSettings settings = state.session.settings();
        SpawnerWorldStore store = SpawnerManager.world(level);

        // 30 期性能：每 tick 重建 groupPoints、拷贝整张刷兵器表 → 按 store 实例缓存。
        if (state.cachedStore != store || state.cachedGroupPoints == null || state.cachedEntries == null) {
            Set<String> expanded = new LinkedHashSet<>();
            Map<String, List<String>> groups = store.groups();
            for (String group : settings.groups()) {
                List<String> points = groups.get(group);
                if (points != null) {
                    expanded.addAll(points);
                }
            }
            state.cachedStore = store;
            state.cachedGroupPoints = Set.copyOf(expanded);
            // snapshot：store 的映射可被 /dn spawner 编辑线程修改，遍历前先复制
            state.cachedEntries = List.copyOf(new ArrayList<>(store.spawnersMutable().entrySet()));
        }
        Set<String> groupPoints = state.cachedGroupPoints;
        if (groupPoints.isEmpty()) {
            state.warnMissingGroups(settings, level);
            return;
        }

        int cap = settings.maxAlive();
        if (cap > 0) {
            // 软上限修剪最多每秒一次；两次修剪之间靠本次实际刷出的数量累加。
            if (nowMs - state.lastPruneMs >= 1000L) {
                state.lastPruneMs = nowMs;
                state.prune(level);
            }
        }

        for (Map.Entry<String, Spawner> entry : state.cachedEntries) {
            Spawner spawner = entry.getValue();
            if (spawner == null) {
                continue;
            }
            List<String> targets = new ArrayList<>();
            for (String target : store.resolvePointTargets(spawner)) {
                if (groupPoints.contains(target)) {
                    targets.add(target);
                }
            }
            if (targets.isEmpty()) {
                continue;
            }
            int maxEntities = 0;
            if (cap > 0) {
                int remaining = cap - state.aliveCount();
                if (remaining <= 0) {
                    return;
                }
                maxEntities = remaining;
            }
            SpawnerService.SpawnOutcome outcome =
                    SpawnerService.execute(level, entry.getKey(), targets, maxEntities, false);
            if (outcome.ok()) {
                state.track(outcome.spawnedIds());
            }
        }
    }

    /** 解析刷兵世界：{@code spawner_world} 优先，否则跟随战局维度。 */
    private static ServerLevel resolveLevel(MinecraftServer server, RaidMatchInstance raid,
                                            RaidDefinition.SpawnerSettings settings) {
        String dimension = settings.dimensionOr(raid.raid().dimension());
        ResourceLocation location = ResourceLocation.tryParse(dimension);
        if (location == null) {
            return null;
        }
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, location));
    }

    // ------------------------------------------------------------------
    // 会话状态
    // ------------------------------------------------------------------

    /** 单个战局的会话 + 存活追踪（软上限用）。 */
    private static final class SessionState {

        private final RaidSpawnerSession session;
        private final Set<UUID> alive = new LinkedHashSet<>();
        private boolean warnedGroups;
        private boolean warnedLevel;
        /** 30 期性能：组 → 点位展开结果按 store 实例缓存，配置/点位改动换了 store 才重算。 */
        private SpawnerWorldStore cachedStore;
        private Set<String> cachedGroupPoints;
        private List<Map.Entry<String, Spawner>> cachedEntries;
        /** 上次清理存活列表的时间（毫秒）；软上限修剪最多每秒做一次。 */
        private long lastPruneMs;

        private SessionState(RaidSpawnerSession session) {
            this.session = session;
        }

        /** 记录本轮刷出的实体 UUID。 */
        private void track(List<UUID> ids) {
            if (ids != null && !ids.isEmpty()) {
                alive.addAll(ids);
            }
        }

        /** @return 仍在场上的本战局实体数（软上限口径）。 */
        private int aliveCount() {
            return alive.size();
        }

        /** 剔除已消失/已死亡/所在区块未加载的实体，避免软上限只增不减。 */
        private void prune(ServerLevel level) {
            alive.removeIf(uuid -> {
                Entity entity = level.getEntity(uuid);
                return entity == null || entity.isRemoved() || !entity.isAlive();
            });
        }

        private void warnMissingGroups(RaidDefinition.SpawnerSettings settings, ServerLevel level) {
            if (warnedGroups) {
                return;
            }
            warnedGroups = true;
            DeltaNexus.LOGGER.warn("[DN] 战局刷兵点位组在 {} 中不存在：{}（本战局不会刷兵）",
                    level.dimension().location(), settings.groups());
        }

        private void warnMissingLevel(RaidMatchInstance raid) {
            if (warnedLevel) {
                return;
            }
            warnedLevel = true;
            DeltaNexus.LOGGER.warn("[DN] 战局 {} 的刷兵维度不可用：{}",
                    raid.id(), session.settings().dimensionOr(raid.raid().dimension()));
        }
    }

    // ------------------------------------------------------------------
    // 服务端 tick 自动驱动（无需改 DeltaNexus.ServerEvents）
    // ------------------------------------------------------------------

    /** 独立的事件订阅：与 {@code DeltaNexus.ServerEvents} 并列，避免改动主类。 */
    @Mod.EventBusSubscriber(modid = DeltaNexus.MODID)
    public static final class ServerEvents {

        @SubscribeEvent
        public static void onServerTick(TickEvent.ServerTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return;
            }
            try {
                tick(server, System.currentTimeMillis());
            } catch (RuntimeException exception) {
                // 刷兵失败不能拖垮战局 tick
                DeltaNexus.LOGGER.error("[DN] 战局刷兵驱动 tick 失败，已跳过本 tick", exception);
            }
        }
    }
}
