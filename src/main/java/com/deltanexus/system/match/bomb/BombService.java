package com.deltanexus.system.match.bomb;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchEvents;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchDefinition;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchWorldProvider;
import com.deltanexus.system.match.raid.MatchHookRunner;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.S2CBombStatePacket;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * 爆破世界侧服务（0.6.0Beta / W4-C，仅服务端、主线程）。
 *
 * <p>职责：把 {@link BombMatchInstance} 的<b>纯逻辑事实</b>翻译成世界效果与网络同步，是 W4-B
 * 状态机唯一的「手」：</p>
 *
 * <ol>
 *   <li><b>事件消费</b>：每 tick {@code drainEvents()}，把
 *       {@link BombEvent}（回合开始/结束、下包、拆包、爆炸、整场结束、击杀奖励、指令）变成
 *       爆炸、粒子、音效、标题/聊天广播与指令派发；</li>
 *   <li><b>钩子渲染</b>：{@code drainHookCommands()} 里的模板用 {@link MatchHookRunner} 渲染
 *       {@code %player%/%match%/%team%/%dimension%/%x%/%y%/%z%/%value%} 后交给
 *       {@link MatchEvents#dispatchCommands}（控制台身份执行）；</li>
 *   <li><b>交互进度</b>：下包（按住 C4 3 秒）与拆包（按住 10/5 秒）在服务端按 tick 推进，
 *       校验「位置未移动 &gt; 0.5 格 / 仍持有所需物品 / 在 plant_points 半径内 / 阶段允许」；</li>
 *   <li><b>同步</b>：每 {@link #SYNC_INTERVAL_TICKS} tick 给每个参战在线玩家发
 *       {@link S2CBombStatePacket}；</li>
 *   <li><b>生命周期</b>：{@link #afterJoin}/{@link #afterLeave}/{@link #onPlayerDeath}/
 *       {@link #onPlayerLoggedOut} 负责传送、清进度、死亡计数与击杀奖励。</li>
 * </ol>
 *
 * <p><b>时间</b>：所有时间戳由 {@link #tick(MinecraftServer, long)} 的 {@code nowMs} 驱动；
 * 交互请求（{@link #requestPlant}、{@link #setDefusing}）没有 nowMs 参数，统一用
 * {@link MatchInstance#lastKnownMs()}（每 tick 由 {@link MatchManager#tickAll} 刷新）。
 * 本类绝不调用 {@link System#currentTimeMillis()}。</p>
 *
 * <p>日志：爆炸/下包/拆包/购买/失败路径写 {@code logs/deltanexus/match/bomb-<date>.log}，
 * 同时经 {@link DeltaNexus#LOGGER} 输出。</p>
 *
 * <p>线程模型：全静态、服务端主线程调用；{@link #PENDING} 用并发 Map，元素为可变小对象，
 * 只在主线程读写。</p>
 */
public final class BombService {

    /** 爆炸半径（格）。方案 §3.3 示例 4；实际值由本类夹取后使用。 */
    public static final float DEFAULT_EXPLOSION_RADIUS = 4.0F;
    /** 爆炸半径下限。 */
    public static final float MIN_EXPLOSION_RADIUS = 1.0F;
    /** 爆炸半径上限（防止配置/事件坐标被滥用导致卡服）。 */
    public static final float MAX_EXPLOSION_RADIUS = 16.0F;
    /** 世界坐标绝对值上限（±3e7，超出按边界夹取）。 */
    public static final double MAX_COORDINATE = 3.0E7D;
    /** 下包/拆包时允许的移动容差（格）：超过视为中断。 */
    public static final double MOVE_TOLERANCE_SQ = 0.25D;
    /** 下包点位半径（格）：方案 §3.2 的 plant_points 判定半径。 */
    public static final double PLANT_ZONE_RADIUS = 5.0D;
    /** 状态同步间隔（tick）。 */
    public static final int SYNC_INTERVAL_TICKS = 20;
    /** 日志目录（相对游戏目录）。 */
    public static final String LOG_DIR = "logs/deltanexus/match";

    /** 服务端 tick 计数器（仅用于节流同步）。 */
    private static long ticks;
    /** 待推进的交互（下包/拆包）：UUID → 进度。 */
    private static final Map<UUID, PendingAction> PENDING = new ConcurrentHashMap<>();

    private BombService() {
    }

    // ------------------------------------------------------------------ 主 tick

    /**
     * 服务端每 tick 调用（由 Lead 在 {@code ServerTickEvent.Post} 或
     * {@link MatchEvents#onServerTick} 之后统一接线）。
     *
     * @param server 服务端（可为 null，null 直接返回）
     * @param nowMs  当前时间戳（毫秒）
     */
    public static void tick(MinecraftServer server, long nowMs) {
        if (server == null) {
            return;
        }
        ticks++;
        boolean syncTick = ticks % SYNC_INTERVAL_TICKS == 0L;
        for (MatchInstance candidate : MatchManager.instances()) {
            if (!(candidate instanceof BombMatchInstance instance)) {
                continue;
            }
            if (instance.phase() == MatchPhase.ENDED) {
                continue;
            }
            ServerLevel level = definitionLevel(server, instance.definition());
            String eventPlayer = consumeEvents(server, instance, level);
            consumeHookCommands(server, instance, eventPlayer);
            tickPending(server, instance, level, nowMs);
            if (syncTick) {
                syncState(server, instance, nowMs);
            }
        }
        // 已不在战局/已掉线的玩家：清理悬挂进度，避免 Map 泄漏。
        PENDING.keySet().removeIf(uuid -> server.getPlayerList().getPlayer(uuid) == null);
    }

    // ------------------------------------------------------------------ 生命周期

    /**
     * 玩家加入爆破对局：发状态/商店包；<b>是否立刻传送取决于对局阶段</b>。
     *
     * <p><b>传送时机（B10d，用户 m06261）</b>：与搜打撤一致——未开局时留在原地等
     * {@link #teleportAllToSpawn} 在整场进入 {@code RUNNING} 时统一传送；只有「RUNNING
     * 中途加入」才立刻送进战场。</p>
     *
     * @param player   加入的玩家（可为 null）
     * @param instance 对局（可为 null）
     */
    public static void afterJoin(ServerPlayer player, BombMatchInstance instance) {
        if (player == null || instance == null) {
            return;
        }
        BombDefinition definition = instance.bomb();
        UUID uuid = player.getUUID();
        boolean alreadyRunning = com.deltanexus.system.match.core.MatchEvents.shouldTeleportOnJoin(instance.phase());
        if (alreadyRunning) {
            teleportToTeamSpawn(player, instance, definition);
        }
        PacketHandler.sendToPlayer(player, S2CBombStatePacket.of(instance, uuid, instance.lastKnownMs()));
        BombShopService.sendShop(player, instance);
        if (alreadyRunning) {
            player.sendSystemMessage(Component.translatable("msg.dn.bomb.join.spawned"));
        } else {
            player.sendSystemMessage(Component.translatable("msg.dn.bomb.join.waiting", instance.id()));
        }
        logMatch("玩家加入 player={} match={} team={} teleported={}", nameOf(player), instance.id(),
                String.valueOf(instance.teamOf(uuid)), alreadyRunning);
    }

    /**
     * 把已入局的在线玩家按队伍出生点一次性送进战场（B10d：开局统一传送）。
     *
     * @return 实际传送成功的人数
     */
    public static int teleportAllToSpawn(MinecraftServer server, BombMatchInstance instance) {
        if (server == null || instance == null) {
            return 0;
        }
        BombDefinition definition = instance.bomb();
        int moved = 0;
        for (UUID uuid : new java.util.ArrayList<>(instance.playersView().keySet())) {
            ServerPlayer online = server.getPlayerList().getPlayer(uuid);
            if (online == null) {
                continue;
            }
            teleportToTeamSpawn(online, instance, definition);
            PacketHandler.sendToPlayer(online, S2CBombStatePacket.of(instance, uuid, instance.lastKnownMs()));
            online.sendSystemMessage(Component.translatable("msg.dn.bomb.join.spawned"));
            moved++;
        }
        return moved;
    }

    /**
     * 玩家离开爆破对局：传回主世界共享出生点、清状态与商店限购。
     *
     * @param player 离开的玩家（可为 null）
     */
    public static void afterLeave(ServerPlayer player) {
        if (player == null) {
            return;
        }
        PENDING.remove(player.getUUID());
        BombShopService.resetRound(player.getUUID());
        MinecraftServer server = player.getServer();
        if (server != null) {
            ServerLevel overworld = server.overworld();
            var spawn = overworld.getSharedSpawnPos();
            player.teleportTo(overworld, spawn.getX() + 0.5D, spawn.getY(), spawn.getZ() + 0.5D, 0.0F, 0.0F);
        }
        PacketHandler.sendToPlayer(player, S2CBombStatePacket.none());
        logMatch("玩家离开 player={}", nameOf(player));
    }

    /**
     * 玩家死亡：清下包/拆包进度、记死亡；击杀者同局且跨队时记击杀奖励。
     *
     * @param victim 死者（可为 null）
     * @param killer 击杀者（可为 null，如环境伤害）
     */
    public static void onPlayerDeath(ServerPlayer victim, ServerPlayer killer) {
        if (victim == null) {
            return;
        }
        PENDING.remove(victim.getUUID());
        MatchInstance candidate = MatchManager.byPlayer(victim.getUUID()).orElse(null);
        if (!(candidate instanceof BombMatchInstance instance)) {
            return;
        }
        instance.markDead(victim.getUUID());
        instance.interruptDefuse(victim.getUUID());
        if (killer != null && !killer.getUUID().equals(victim.getUUID())) {
            MatchInstance killerMatch = MatchManager.byPlayer(killer.getUUID()).orElse(null);
            if (killerMatch == instance) {
                instance.recordKill(killer.getUUID(), victim.getUUID());
            }
        }
        logMatch("玩家死亡 victim={} killer={} match={}", nameOf(victim), nameOf(killer), instance.id());
    }

    /**
     * 玩家断线：清进度；若在爆破局内则先走正常离开流程（避免占用名额）。
     *
     * @param player 断线玩家（可为 null）
     */
    public static void onPlayerLoggedOut(ServerPlayer player) {
        if (player == null) {
            return;
        }
        PENDING.remove(player.getUUID());
        MatchInstance candidate = MatchManager.byPlayer(player.getUUID()).orElse(null);
        if (candidate instanceof BombMatchInstance instance) {
            instance.leave(player.getUUID());
            logMatch("玩家断线离开 player={} match={}", nameOf(player), instance.id());
        }
    }

    // ------------------------------------------------------------------ 下包 / 拆包

    /**
     * 客户端请求开始下包（按住 C4）。
     *
     * @param player 请求玩家（可为 null）
     */
    public static void requestPlant(ServerPlayer player) {
        if (player == null) {
            return;
        }
        MatchInstance candidate = MatchManager.byPlayer(player.getUUID()).orElse(null);
        if (!(candidate instanceof BombMatchInstance instance)) {
            message(player, "msg.dn.bomb.plant.fail.not_in_match");
            return;
        }
        BombRoundPhase phase = instance.roundPhase();
        if (phase != BombRoundPhase.ROUND) {
            message(player, "msg.dn.bomb.plant.fail.phase");
            return;
        }
        if (!holdsC4(player)) {
            message(player, "msg.dn.bomb.plant.fail.no_c4");
            return;
        }
        ServerLevel level = definitionLevel(player.getServer(), instance.definition());
        List<Vec3> points = resolvePlantPoints(level, instance.bomb().plantPointGroups());
        if (!withinPlantZone(player.getX(), player.getY(), player.getZ(), points, PLANT_ZONE_RADIUS)) {
            message(player, "msg.dn.bomb.plant.fail.out_of_zone");
            return;
        }
        long now = instance.lastKnownMs();
        PENDING.put(player.getUUID(), new PendingAction(PendingKind.PLANT, now,
                player.getX(), player.getY(), player.getZ()));
        message(player, "msg.dn.bomb.plant.ok");
        logMatch("开始下包 player={} match={} pos={},{},{}", nameOf(player), instance.id(),
                format(player.getX()), format(player.getY()), format(player.getZ()));
    }

    /**
     * 客户端请求开始/停止拆包（按住拆弹键）。
     *
     * @param player 请求玩家（可为 null）
     * @param active true=开始按住；false=松手
     */
    public static void setDefusing(ServerPlayer player, boolean active) {
        if (player == null) {
            return;
        }
        MatchInstance candidate = MatchManager.byPlayer(player.getUUID()).orElse(null);
        if (!(candidate instanceof BombMatchInstance instance)) {
            return;
        }
        UUID uuid = player.getUUID();
        if (!active) {
            PENDING.remove(uuid);
            instance.interruptDefuse(uuid);
            message(player, "msg.dn.bomb.defuse.stop");
            return;
        }
        if (instance.roundPhase() != BombRoundPhase.BOMB_PLANTED) {
            return;
        }
        long now = instance.lastKnownMs();
        PENDING.put(uuid, new PendingAction(PendingKind.DEFUSE, now,
                player.getX(), player.getY(), player.getZ()));
        message(player, "msg.dn.bomb.defuse.start");
        logMatch("开始拆包 player={} match={}", nameOf(player), instance.id());
    }

    // ------------------------------------------------------------------ 纯逻辑辅助（可测）

    /**
     * 夹取爆炸半径（NaN/Infinity → 默认值）。
     *
     * @param radius 原始半径
     * @return [1,16] 内的半径
     */
    public static float clampExplosionRadius(float radius) {
        if (!Float.isFinite(radius)) {
            return DEFAULT_EXPLOSION_RADIUS;
        }
        return Math.max(MIN_EXPLOSION_RADIUS, Math.min(MAX_EXPLOSION_RADIUS, radius));
    }

    /**
     * 夹取爆炸坐标（NaN/Infinity → 0；超出 ±3e7 → 边界）。
     *
     * @param value 原始坐标
     * @return 安全坐标
     */
    public static double clampExplosionCoordinate(double value) {
        if (!Double.isFinite(value)) {
            return 0.0D;
        }
        return Math.max(-MAX_COORDINATE, Math.min(MAX_COORDINATE, value));
    }

    /**
     * 判断坐标是否在任一 plant_point 半径内。
     *
     * <p>点位列表为空表示「未配置点位组」→ 不限制（返回 true），这样默认配置也能下包；
     * 配置了点位组却一个都没解析出来时不限制会静默放行，所以这里返回 true 并只由调用方日志体现。</p>
     *
     * @param x      玩家 X
     * @param y      玩家 Y
     * @param z      玩家 Z
     * @param points 点位列表（可为 null/空）
     * @param radius 半径（格，&lt;=0 视为 0.1）
     * @return 是否在点位半径内
     */
    public static boolean withinPlantZone(double x, double y, double z, List<Vec3> points, double radius) {
        if (points == null || points.isEmpty()) {
            return true;
        }
        double r = radius > 0.0D ? radius : 0.1D;
        double rSq = r * r;
        for (Vec3 point : points) {
            if (point == null) {
                continue;
            }
            double dx = x - point.x;
            double dy = y - point.y;
            double dz = z - point.z;
            if (dx * dx + dy * dy + dz * dz <= rSq) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ 进度推进

    /** 在 tick 里推进某实例内的下包/拆包进度。 */
    private static void tickPending(MinecraftServer server, BombMatchInstance instance, ServerLevel level,
                                    long nowMs) {
        BombDefinition definition = instance.bomb();
        for (Map.Entry<UUID, PendingAction> entry : new ArrayList<>(PENDING.entrySet())) {
            UUID uuid = entry.getKey();
            PendingAction action = entry.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player == null || !instance.playersView().containsKey(uuid)) {
                PENDING.remove(uuid);
                continue;
            }
            if (action.kind == PendingKind.PLANT) {
                if (!tickPlant(player, instance, definition, level, action, nowMs)) {
                    PENDING.remove(uuid);
                }
            } else if (!tickDefuse(player, instance, action, nowMs)) {
                PENDING.remove(uuid);
            }
        }
    }

    /** @return 是否继续保留该下包进度。 */
    private static boolean tickPlant(ServerPlayer player, BombMatchInstance instance, BombDefinition definition,
                                     ServerLevel level, PendingAction action, long nowMs) {
        UUID uuid = player.getUUID();
        if (instance.roundPhase() != BombRoundPhase.ROUND) {
            logMatch("下包取消（阶段变化） player={} match={}", nameOf(player), instance.id());
            return false;
        }
        if (moved(player, action)) {
            message(player, "msg.dn.bomb.plant.fail.moved");
            return false;
        }
        if (!holdsC4(player)) {
            message(player, "msg.dn.bomb.plant.fail.no_c4");
            return false;
        }
        List<Vec3> points = resolvePlantPoints(level, definition.plantPointGroups());
        if (!withinPlantZone(player.getX(), player.getY(), player.getZ(), points, PLANT_ZONE_RADIUS)) {
            message(player, "msg.dn.bomb.plant.fail.out_of_zone");
            return false;
        }
        double neededSeconds = Math.max(0.0D, definition.plantSeconds());
        if (nowMs - action.startMs < neededSeconds * 1_000.0D) {
            return true;
        }
        boolean planted = instance.plant(uuid, player.getX(), player.getY(), player.getZ(), nowMs);
        if (planted) {
            consumeOneC4(player);
            logMatch("下包成功 player={} match={} pos={},{},{}", nameOf(player), instance.id(),
                    format(player.getX()), format(player.getY()), format(player.getZ()));
        } else {
            message(player, "msg.dn.bomb.plant.fail.invalid");
            logMatch("下包被状态机拒绝 player={} match={}", nameOf(player), instance.id());
        }
        return false;
    }

    /** @return 是否继续保留该拆包进度。 */
    private static boolean tickDefuse(ServerPlayer player, BombMatchInstance instance, PendingAction action,
                                      long nowMs) {
        UUID uuid = player.getUUID();
        if (instance.roundPhase() != BombRoundPhase.BOMB_PLANTED) {
            instance.interruptDefuse(uuid);
            return false;
        }
        if (moved(player, action)) {
            instance.interruptDefuse(uuid);
            message(player, "msg.dn.bomb.defuse.fail.moved");
            return false;
        }
        boolean hasPliers = holdsPliers(player);
        // 拆包进度由 W4-B 的 round 状态机维护时间戳（defuseTick 内部累加 dt），这里只驱动 tick。
        boolean done = instance.defuseTick(uuid, nowMs, hasPliers);
        if (done) {
            logMatch("拆包成功 player={} match={} pliers={}", nameOf(player), instance.id(), hasPliers);
            return false;
        }
        return true;
    }

    /** @return 玩家相对记录点是否移动超过 {@link #MOVE_TOLERANCE_SQ}。 */
    private static boolean moved(ServerPlayer player, PendingAction action) {
        double dx = player.getX() - action.x;
        double dy = player.getY() - action.y;
        double dz = player.getZ() - action.z;
        return dx * dx + dy * dy + dz * dz > MOVE_TOLERANCE_SQ;
    }

    // ------------------------------------------------------------------ 事件消费

    /**
     * 消费实例事件并触发世界效果。
     *
     * @return 最近一个与玩家相关的事件玩家名（供钩子 {@code %player%} 使用，可为 null）
     */
    private static String consumeEvents(MinecraftServer server, BombMatchInstance instance, ServerLevel level) {
        String lastPlayer = null;
        for (BombEvent event : instance.drainEvents()) {
            if (event == null || event.kind() == null) {
                continue;
            }
            if (event.player() != null) {
                lastPlayer = playerName(server, event.player());
            }
            switch (event.kind()) {
                case EXPLODED -> explode(level, instance, event);
                case PLANTED -> {
                    broadcast(instance, Component.translatable("msg.dn.bomb.round.planted"));
                    logMatch("C4 已安装 match={} pos={},{},{}", instance.id(),
                            format(event.x()), format(event.y()), format(event.z()));
                }
                case DEFUSED -> {
                    broadcast(instance, Component.translatable("msg.dn.bomb.round.defused.by",
                            nameOrEmpty(lastPlayer)));
                    logMatch("C4 已拆除 match={} by={}", instance.id(), nameOrEmpty(lastPlayer));
                }
                case ROUND_START -> {
                    title(instance, Component.translatable("msg.dn.bomb.round.start", event.value()));
                    broadcast(instance, Component.translatable("msg.dn.bomb.round.start", event.value()));
                }
                case ROUND_END -> {
                    Component text = Component.translatable("msg.dn.bomb.round.end",
                            Component.translatable(event.text().isEmpty()
                                    ? "msg.dn.bomb.round.end.unknown" : event.text()));
                    title(instance, text);
                    broadcast(instance, text);
                }
                case MATCH_END -> {
                    Component text = Component.translatable("msg.dn.bomb.match.end",
                            event.winnerTeam() == null ? "" : event.winnerTeam().id());
                    title(instance, text);
                    broadcast(instance, text);
                }
                case KILL_REWARD -> broadcast(instance, Component.translatable("msg.dn.bomb.round.kill",
                        playerName(server, event.player()), playerName(server, event.target()), event.value()));
                case COMMAND -> MatchEvents.dispatchCommands(server, List.of(event.text()));
                default -> {
                    // 未知种类（未来追加）：忽略，保持向前兼容。
                }
            }
        }
        return lastPlayer;
    }

    /** 渲染并派发实例钩子指令。 */
    private static void consumeHookCommands(MinecraftServer server, BombMatchInstance instance, String playerName) {
        List<String> templates = instance.drainHookCommands();
        if (templates == null || templates.isEmpty()) {
            return;
        }
        List<String> rendered = MatchHookRunner.renderAll(templates, nameOrEmpty(playerName), instance.id(),
                "", instance.definition().dimension(), 0.0D, 0.0D, 0.0D, 0L);
        MatchEvents.dispatchCommands(server, rendered);
    }

    /** 在安装点产生爆炸 + 粒子 + 音效（半径/坐标全部夹取，绝不破坏方块）。 */
    private static void explode(ServerLevel level, BombMatchInstance instance, BombEvent event) {
        double x = clampExplosionCoordinate(event.x());
        double y = clampExplosionCoordinate(event.y());
        double z = clampExplosionCoordinate(event.z());
        float radius = clampExplosionRadius(DEFAULT_EXPLOSION_RADIUS);
        if (level != null) {
            level.explode(null, x, y, z, radius, Level.ExplosionInteraction.NONE);
            level.sendParticles(ParticleTypes.EXPLOSION, x, y, z, 4, 0.5D, 0.5D, 0.5D, 0.0D);
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x, y, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            level.playSound(null, x, y, z, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 6.0F, 1.0F);
        } else {
            logMatch("爆炸时维度未加载 match={} dim={}", instance.id(), instance.definition().dimension());
        }
        logMatch("C4 爆炸 match={} pos={},{},{} radius={}", instance.id(), format(x), format(y), format(z),
                radius);
    }

    /** 每 {@link #SYNC_INTERVAL_TICKS} tick 同步状态给在线参战玩家。 */
    private static void syncState(MinecraftServer server, BombMatchInstance instance, long nowMs) {
        for (UUID uuid : instance.playersView().keySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player != null) {
                PacketHandler.sendToPlayer(player, S2CBombStatePacket.of(instance, uuid, nowMs));
            }
        }
    }

    // ------------------------------------------------------------------ 传送 / 物品

    /** 按队伍出生点传送（用 UUID 哈希做确定性选取，避免同一玩家每次进不同点）。 */
    private static void teleportToTeamSpawn(ServerPlayer player, BombMatchInstance instance,
                                            BombDefinition definition) {
        BombTeam team = instance.teamOf(player.getUUID());
        BombDefinition.TeamSpawns spawns = team == BombTeam.DEFENDER
                ? definition.defender() : definition.attacker();
        List<BombDefinition.SpawnPoint> points = spawns == null ? List.of() : spawns.spawns();
        if (points.isEmpty()) {
            DeltaNexus.LOGGER.warn("[DN] 爆破对局 {} 的队伍 {} 没有出生点，玩家 {} 留在原地",
                    instance.id(), team, nameOf(player));
            return;
        }
        int index = Math.floorMod(player.getUUID().hashCode(), points.size());
        BombDefinition.SpawnPoint spawn = points.get(index);
        ServerLevel level = definitionLevel(player.getServer(), definition);
        if (level == null && player.getServer() != null) {
            // 配置维度未加载：退回主世界出生点，避免玩家卡在旧位置。
            level = player.getServer().overworld();
        }
        if (level == null) {
            return;
        }
        player.teleportTo(level, spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch());
    }

    /** @return 主手或副手是否持有 C4。 */
    private static boolean holdsC4(ServerPlayer player) {
        return isC4(player.getMainHandItem()) || isC4(player.getOffhandItem());
    }

    /** 消耗 1 个 C4（优先主手，其次副手）。 */
    private static void consumeOneC4(ServerPlayer player) {
        if (isC4(player.getMainHandItem())) {
            player.getMainHandItem().shrink(1);
        } else if (isC4(player.getOffhandItem())) {
            player.getOffhandItem().shrink(1);
        }
    }

    /** @return 主手或副手是否持有拆弹钳。 */
    private static boolean holdsPliers(ServerPlayer player) {
        return isPliers(player.getMainHandItem()) || isPliers(player.getOffhandItem());
    }

    /** @return 该物品堆是否为 C4。 */
    private static boolean isC4(ItemStack stack) {
        return !stack.isEmpty() && BombItems.C4.isPresent() && stack.is(BombItems.C4.get());
    }

    /** @return 该物品堆是否为拆弹钳。 */
    private static boolean isPliers(ItemStack stack) {
        return !stack.isEmpty() && BombItems.PLIERS.isPresent() && stack.is(BombItems.PLIERS.get());
    }

    // ------------------------------------------------------------------ 基础设施

    /**
     * 解析维度字符串（非法/未加载返回 null 并告警）。
     *
     * @param server      服务端（可为 null）
     * @param dimensionId 维度 id（可为 null → overworld）
     * @return 服务端世界；不可用返回 null
     */
    /**
     * W13（反馈 #4）：解析对局实际所在世界——动态维度优先，失败回退定义里写死的维度。
     */
    private static ServerLevel definitionLevel(MinecraftServer server, MatchDefinition definition) {
        ServerLevel level = MatchWorldProvider.select().level(server, definition);
        return level != null ? level : resolveLevel(server, definition.dimension());
    }

    private static ServerLevel resolveLevel(MinecraftServer server, String dimensionId) {
        if (server == null) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(
                dimensionId == null || dimensionId.isBlank() ? "minecraft:overworld" : dimensionId);
        if (id == null) {
            DeltaNexus.LOGGER.warn("[DN] 爆破维度 id 非法：{}", dimensionId);
            return null;
        }
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
        ServerLevel level = server.getLevel(key);
        if (level == null) {
            DeltaNexus.LOGGER.warn("[DN] 爆破维度不存在或未加载：{}", id);
        }
        return level;
    }

    /** 解析 plant_points 点位组；解析失败只告警并返回空列表。 */
    private static List<Vec3> resolvePlantPoints(ServerLevel level, List<String> groups) {
        if (groups == null || groups.isEmpty()) {
            return List.of();
        }
        if (level == null) {
            return List.of();
        }
        try {
            return BombPlantPoints.resolve(level, groups);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 爆破点位组解析失败：{}", e.getMessage());
            return List.of();
        }
    }

    /** 广播聊天消息给战局内在线玩家。 */
    private static void broadcast(BombMatchInstance instance, Component message) {
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (instance == null || message == null) {
            return;
        }
        for (UUID uuid : instance.playersView().keySet()) {
            ServerPlayer player = server == null ? null : server.getPlayerList().getPlayer(uuid);
            if (player != null) {
                player.sendSystemMessage(message);
            }
        }
    }

    /** 广播标题给战局内在线玩家。 */
    private static void title(BombMatchInstance instance, Component message) {
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (instance == null || message == null) {
            return;
        }
        for (UUID uuid : instance.playersView().keySet()) {
            ServerPlayer player = server == null ? null : server.getPlayerList().getPlayer(uuid);
            if (player != null) {
                player.connection.send(new ClientboundSetTitleTextPacket(message));
            }
        }
    }

    /** 给单个玩家发一条系统消息。 */
    private static void message(ServerPlayer player, String key) {
        if (player != null) {
            player.sendSystemMessage(Component.translatable(key));
        }
    }

    /** @return 玩家名；UUID 不在线/未知返回空串。 */
    private static String playerName(MinecraftServer server, UUID uuid) {
        if (server == null || uuid == null) {
            return "";
        }
        ServerPlayer player = server.getPlayerList().getPlayer(uuid);
        return player == null ? "" : player.getGameProfile().getName();
    }

    /** @return 玩家名（null 安全）。 */
    private static String nameOf(ServerPlayer player) {
        return player == null ? "" : player.getGameProfile().getName();
    }

    /** @return 字符串或空串。 */
    private static String nameOrEmpty(String value) {
        return value == null ? "" : value;
    }

    /** @return 两位小数的坐标文本（日志用，避免整型截断）。 */
    private static String format(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    /**
     * 写一行爆破日志（同时输出到控制台）。
     *
     * @param template 模板（{} 占位）
     * @param args     参数
     */
    public static void logMatch(String template, Object... args) {
        String text;
        try {
            text = String.format(Locale.ROOT, template, args);
        } catch (RuntimeException e) {
            text = template;
        }
        DeltaNexus.LOGGER.info("[DN][爆破] {}", text);
        try {
            Path file = FMLPaths.GAMEDIR.get().resolve(LOG_DIR)
                    .resolve("bomb-" + LocalDate.now() + ".log");
            Files.createDirectories(file.getParent());
            Files.writeString(file, "[" + java.time.LocalTime.now() + "] " + text
                            + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            DeltaNexus.LOGGER.warn("[DN][爆破] 日志写入失败：{}", e.getMessage());
        }
    }

    /** 测试专用：清空全部交互进度与同步节流计数。 */
    public static void clearForTests() {
        PENDING.clear();
        ticks = 0L;
        BombShopService.clearForTests();
    }

    // ------------------------------------------------------------------ 内部类型

    /** 交互种类。 */
    private enum PendingKind {
        /** 正在下包。 */
        PLANT,
        /** 正在拆包。 */
        DEFUSE
    }

    /** 一次进行中的交互。 */
    private static final class PendingAction {

        private final PendingKind kind;
        private final long startMs;
        private final double x;
        private final double y;
        private final double z;

        private PendingAction(PendingKind kind, long nowMs, double x, double y, double z) {
            this.kind = kind;
            this.startMs = nowMs;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }
}
