package com.deltanexus.system.match.core;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.raid.DeathBoxService;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.match.world.VoidMatchWorldProvider;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.S2CMatchStatePacket;
import com.deltanexus.system.value.ItemValueService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 战局（模块一）的世界侧接线（0.6.0Beta / W2-E）。
 *
 * <p>W2 的四个子任务把「纯逻辑」做完了：状态机（{@link MatchInstance}）、摸金实例
 * （{@link RaidMatchInstance}）、准入价值与死亡盒（{@link DeathBoxService}）、大厅与回执包。
 * 本类只负责把这些纯逻辑接到 Minecraft 世界里——**所有方法都必须在服务端主线程调用**：</p>
 *
 * <ul>
 *   <li>{@link #afterJoin}：入局成功后传送到出生点 + 执行 {@code hooks.on_join}；</li>
 *   <li>{@link #onPlayerDeath}：死亡登记（{@code recordDeath}）→ 按 §2.6 生成死亡盒 →
 *       执行 {@code hooks.on_death} → 不允许重入则移出战局；</li>
 *   <li>{@link #onPlayerRespawn}：允许重入时把玩家传回出生点；</li>
 *   <li>{@link #afterLeave}：离开/被移出后送回主世界出生点；</li>
 *   <li>{@link #onServerTick}：阶段迁移钩子（{@code on_start}）、终局收尾（{@code on_end} + 全员送回）；</li>
 *   <li>{@link #onPlayerLoggedOut}：登出时移出战局，避免幽灵占位。</li>
 * </ul>
 *
 * <p>设计边界（W2 本轮）：不实现「带入带出快照」与撤离点结算（方案 §2.7 明确手动全流程不含撤离点），
 * 死亡盒装入的是死亡当刻背包内的物品；未取走的死亡盒记录只在内存里（W4/W5 再做归属拦截与到期清理）。</p>
 */
public final class MatchEvents {

    /** 已观测到的阶段（用于识别「刚进入 RUNNING / ENDED」的一次性钩子）。 */
    private static final Map<String, MatchPhase> LAST_PHASE = new ConcurrentHashMap<>();

    /** 死亡后需要送回大厅的玩家（死亡瞬间不能传送，等重生事件再处理）。 */
    private static final Set<UUID> PENDING_EXIT = ConcurrentHashMap.newKeySet();

    /**
     * 开局倒计时的「上一次播报的秒数」（B10e，用户 m06619「开局倒计时要有提示」）。
     *
     * <p>键 = 战局 id，值 = 上次已经播报过的剩余秒数。<b>只在秒数变化时播报</b>：
     * 每 tick 都发 actionbar 会刷屏，也浪费带宽；20 tick/秒里只挑第一帧播。</p>
     */
    private static final Map<String, Integer> LAST_COUNTDOWN = new ConcurrentHashMap<>();

    /** 倒计时播报的节流间隔（毫秒）——一秒一次。 */
    private static final long COUNTDOWN_INTERVAL_MS = 1000L;

    /** 每个战局上次播报倒计时的时间戳（毫秒）。 */
    private static final Map<String, Long> LAST_COUNTDOWN_AT = new ConcurrentHashMap<>();

    private MatchEvents() {
    }

    // ------------------------------------------------------------------
    // 入局 / 离开
    // ------------------------------------------------------------------

    /**
     * 加入时是否应当立刻传送（B10d 契约，纯函数便于 GameTest 断言）。
     *
     * <p>只有「本局已经 RUNNING」= 中途加入才立刻送进战场；未开局（IDLE / QUEUED /
     * PREPARING）留在原地，等 {@link #onServerTick} 在整场进入 RUNNING 时统一传送。
     * 已结束（SETTLING / ENDED）同样不送——那时玩家马上要被送回大厅。</p>
     *
     * @param phase 本局当前阶段（null 视为未开局）
     * @return true = 加入即传送
     */
    public static boolean shouldTeleportOnJoin(MatchPhase phase) {
        return phase == MatchPhase.RUNNING;
    }

    /**
     * 玩家成功加入战局后调用（{@code C2SMatchJoinPacket}）。
     *
     * <p><b>传送时机（B10d，用户 m06261）</b>：不再「一加入就传送」。未开局（IDLE / QUEUED /
     * PREPARING）的玩家留在原地等开局，由 {@link #onServerTick} 在整场进入 {@code RUNNING}
     * 时<b>统一传送</b>；只有「RUNNING 中途加入」才立刻送进战场——否则中途加入的人会站在
     * 大厅里打不到人。</p>
     *
     * <p>背包快照与 {@code hooks.on_join} 仍在这里做：它们描述的是「这个人进局了」，
     * 与「人被放在哪里」无关。</p>
     */
    public static void afterJoin(ServerPlayer player, MatchInstance instance) {
        if (player == null || instance == null) {
            return;
        }
        if (!(instance instanceof RaidMatchInstance raid)) {
            return;
        }
        String name = playerName(player);
        // B10d（用户 m06261「加入之后不要传送到出生点，而是等对局开始后统一传送」）：
        // 只有本局已经在 RUNNING（中途加入）才立刻传送；未开局时留在原地，等 onServerTick 统一送。
        boolean alreadyRunning = shouldTeleportOnJoin(raid.phase());
        if (alreadyRunning) {
            teleportToSpawn(player, raid);
        } else {
            // B10d：明确告诉玩家「还没传送」是设计如此，不然会以为传送坏了。
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "msg.dn.match.join.waiting", raid.id()));
        }
        // 0.6.0Beta（W3-B）：进局背包快照（撤离时按增量结算战利品；不接会把带入物品当成战利品）
        if (raid.raid() != null && raid.raid().inventory().snapshotOnJoin()) {
            com.deltanexus.system.match.raid.RaidInventoryService.snapshotOnJoin(player);
        }
        long value = ItemValueService.carriedValue(player);
        dispatch(player, raid.hookCommandsOnJoin(player.getUUID(), name, value));
        DeltaNexus.LOGGER.info("[DN] 玩家 {} 进入战局 {}{}", name, raid.id(),
                alreadyRunning ? "（中途加入，已传送出生点）" : "（等待开局统一传送）");
    }

    /** 玩家离开或被移出战局后调用（{@code C2SMatchLeavePacket} / 终局收尾）。 */
    public static void afterLeave(ServerPlayer player) {
        if (player == null) {
            return;
        }
        PENDING_EXIT.remove(player.getUUID());
        // 0.6.0Beta（W3-B）：清背包快照（撤离路径已先清，此处幂等；防死亡/掉线/终局残留）
        com.deltanexus.system.match.raid.RaidInventoryService.clear(player.getUUID());
        teleportOut(player);
        PacketHandler.sendToPlayer(player, S2CMatchStatePacket.none());
    }

    // ------------------------------------------------------------------
    // 死亡 / 重生
    // ------------------------------------------------------------------

    /**
     * 玩家死亡（由 {@code CapabilityAttacher#onPlayerDeath} 在写快照之后调用）。
     *
     * <p>物品处理顺序很关键：先按 {@code global.json.death_box.enabled} 决定是否接管背包，
     * 接管时把背包物品<b>取出来</b>再交给 {@link DeathBoxService}，避免「既进死亡盒又原地掉落」
     * 的物品复制；死亡盒禁用时不碰背包，走原版掉落。</p>
     */
    public static void onPlayerDeath(ServerPlayer player) {
        onPlayerDeath(player, player != null && player.getLastHurtByMob() instanceof ServerPlayer killer ? killer : null);
    }

    /**
     * 玩家死亡（带击杀者信息；爆破局需要击杀奖励）。
     *
     * @param player 死者
     * @param killer 击杀者（可为 null，如环境伤害）
     */
    public static void onPlayerDeath(ServerPlayer player, ServerPlayer killer) {
        if (player == null) {
            return;
        }
        Optional<MatchInstance> found = MatchManager.byPlayer(player.getUUID());
        if (found.isEmpty()) {
            return;
        }
        MatchInstance instance = found.get();
        if (!(instance instanceof RaidMatchInstance raid)) {
            return;
        }
        long now = System.currentTimeMillis();
        String name = playerName(player);
        boolean canRejoin = raid.recordDeath(player.getUUID(), now);
        int deaths = raid.deathCount(player.getUUID());

        // 死亡盒：只在全局开关打开时接管背包（关掉就保持原版掉落语义）。
        boolean boxEnabled = MatchGlobalConfig.get() != null
                && MatchGlobalConfig.get().deathBox() != null
                && MatchGlobalConfig.get().deathBox().enabled();
        if (boxEnabled) {
            List<ItemStack> loot = takeInventory(player);
            if (!loot.isEmpty()) {
                boolean boxed = DeathBoxService.spawnFor(player, loot, now);
                if (!boxed) {
                    // 死亡盒未生成（禁用/空/异常）：把物品还回背包，保证「绝不静默丢物品」。
                    restoreInventory(player, loot);
                }
            }
        }

        dispatch(player, raid.hookCommandsOnDeath(player.getUUID(), name));

        if (!canRejoin) {
            // 不允许重入：立刻登记离场，重生后送回大厅（死亡瞬间不能传送）。
            instance.leave(player.getUUID());
            PENDING_EXIT.add(player.getUUID());
            PacketHandler.sendToPlayer(player, S2CMatchStatePacket.none());
            DeltaNexus.LOGGER.info("[DN] 玩家 {} 在战局 {} 死亡（第 {} 次），不允许重入，已移出战局",
                    name, raid.id(), deaths);
        } else {
            DeltaNexus.LOGGER.info("[DN] 玩家 {} 在战局 {} 死亡（第 {} 次），允许重入",
                    name, raid.id(), deaths);
        }
    }

    /** 玩家重生（由 {@code CapabilityAttacher#onPlayerRespawn} 调用）。 */
    public static void onPlayerRespawn(ServerPlayer player) {
        if (player == null) {
            return;
        }
        if (PENDING_EXIT.remove(player.getUUID())) {
            teleportOut(player);
            return;
        }
        Optional<MatchInstance> found = MatchManager.byPlayer(player.getUUID());
        if (found.isEmpty() || !(found.get() instanceof RaidMatchInstance raid)) {
            return;
        }
        // 允许重入：传回本局分配到的出生点（死亡事件里 rejoinCount 已 +1）。
        teleportToSpawn(player, raid);
        dispatch(player, raid.hookCommandsOnJoin(player.getUUID(), playerName(player),
                ItemValueService.carriedValue(player)));
    }

    /** 玩家登出：移出战局，避免幽灵玩家一直占位/被 HUD 引用。 */
    public static void onPlayerLoggedOut(ServerPlayer player) {
        if (player == null) {
            return;
        }
        MatchManager.byPlayer(player.getUUID()).ifPresent(instance -> {
            if (instance.leave(player.getUUID())) {
                DeltaNexus.LOGGER.info("[DN] 玩家 {} 登出，已移出战局 {}",
                        playerName(player), instance.id());
            }
        });
        PENDING_EXIT.remove(player.getUUID());
    }

    // ------------------------------------------------------------------
    // 服务端 tick：阶段钩子 + 终局收尾
    // ------------------------------------------------------------------

    /**
     * 每 tick 调用（在 {@code MatchManager.tickAll} 之后）。
     *
     * <p>只做两件事：把「刚进入 RUNNING」的战局执行一次 {@code hooks.on_start}；
     * 把「刚进入 ENDED」的战局执行一次 {@code hooks.on_end} 并把在线玩家全部送回大厅。</p>
     */
    public static void onServerTick(MinecraftServer server) {
        onServerTick(server, System.currentTimeMillis());
    }

    /**
     * 每 tick 调用，显式传入时间戳（便于测试与统一时钟）。
     *
     * <p>B10e（用户 m06619「开局倒计时要有提示」）起多了一件事：<b>准备阶段每秒播报一次倒计时</b>。
     * 它不能挂在下面那个「阶段变化才执行」的循环里——那个循环带
     * {@code if (phase == previous) { continue; }}，只在切换的那一 tick 跑一次，
     * 而倒计时需要在整个 PREPARING 期间持续。</p>
     *
     * @param server 服务端实例（null 直接返回）
     * @param nowMs  当前时间戳（毫秒）
     */
    public static void onServerTick(MinecraftServer server, long nowMs) {
        if (server == null) {
            return;
        }
        // B13-C：推进空维度里的分帧复制任务。每 tick 只搬 blocks_per_tick 格，
        // 所以这一句的开销是有上界的，不会因为管理员圈了一大块地就卡服。
        VoidMatchWorldProvider.instance().tick(server);
        broadcastStartCountdown(server, nowMs);
        for (MatchInstance instance : MatchManager.instances()) {
            MatchPhase phase = instance.phase();
            MatchPhase previous = LAST_PHASE.put(instance.id(), phase);
            if (phase == previous) {
                continue;
            }
            if (phase == MatchPhase.RUNNING && instance instanceof RaidMatchInstance raid) {
                // 新一局开局：清掉本局容器的战利品搜刮记录（含 reset_mode=match 的每局一次锁）
                resetLootForRaid(server, raid);
                dispatch(null, raid.hookCommandsOnStart());
                // 0.6.0Beta（W6-B）：按全局规则在摸金开局重置 Delta Force Skills 技能/角色状态。
                if (MatchGlobalConfig.get() != null && MatchGlobalConfig.get().raid() != null
                        && MatchGlobalConfig.get().raid().resetSkillsOnStart()) {
                    for (UUID uuid : raid.playersView().keySet()) {
                        ServerPlayer online = server.getPlayerList().getPlayer(uuid);
                        if (online != null) {
                            com.deltanexus.system.compat.DfsCompat.resetSkills(online);
                        }
                    }
                }
                // B10d（用户 m06261「等对局开始后统一传送」）：开局这一刻把已入局的人一次性送到出生点。
                // 加入时不再传送，所以这里是绝大多数玩家的唯一传送点——漏掉就等于开局还站在大厅。
                int moved = 0;
                for (UUID uuid : new ArrayList<>(raid.playersView().keySet())) {
                    ServerPlayer online = server.getPlayerList().getPlayer(uuid);
                    if (online != null && teleportToSpawn(online, raid)) {
                        moved++;
                    }
                }
                DeltaNexus.LOGGER.info("[DN] 战局 {} 进入 RUNNING（统一传送 {} 人）", raid.id(), moved);
                // B14-B（用户 m21880）：真人全部就位之后，把空着的队伍用 DFS 干员人机填满。
                // 必须排在传送后面——人机按队伍分出生点，队伍在 onPhaseChanged 里才分好；
                // 而且「有真人的队不填」要读的是传送后稳定的 playersView。
                try {
                    com.deltanexus.system.match.bot.BotFillService.fill(raid, server);
                } catch (RuntimeException e) {
                    DeltaNexus.LOGGER.warn("[DN] 战局 {} 人机填充失败：{}", raid.id(), e.toString());
                }
            } else if (phase == MatchPhase.ENDED) {
                if (instance instanceof RaidMatchInstance raid) {
                    // 一局结束：清掉本局容器的战利品搜刮记录，下一局从干净状态开始
                    resetLootForRaid(server, raid);
                    dispatch(null, raid.hookCommandsOnEnd());
                    for (UUID uuid : new ArrayList<>(raid.playersView().keySet())) {
                        raid.leave(uuid);
                        ServerPlayer online = server.getPlayerList().getPlayer(uuid);
                        if (online != null) {
                            afterLeave(online);
                        }
                    }
                    // B14-B：人机必须在释放世界**之前**删掉——空维度格子会被下一局复用，
                    // 上一局的人机留着就会站在新一局里继续开枪。
                    try {
                        com.deltanexus.system.match.bot.BotFillService.release(raid, server);
                    } catch (RuntimeException e) {
                        DeltaNexus.LOGGER.warn("[DN] 战局 {} 人机回收失败：{}", raid.id(), e.toString());
                    }
                    // W13（反馈 #4）：玩家全部送回后再回收本局世界（动态维度）。
                    try {
                        MatchWorldProvider.forDefinition(raid.definition()).release(raid.definition());
                    } catch (RuntimeException e) {
                        DeltaNexus.LOGGER.warn("[DN] 战局 {} 世界释放失败：{}", raid.id(), e.toString());
                    }
                    // W14：清理本局撤离点拉杆/按钮进度
                    com.deltanexus.system.extract.ExtractService.clearLeversForRaid(raid.id());
                    // 0.6.0Beta（B2 / §6-2）：门禁状态随战局结束即清（战局内重连/死亡重入不清）
                    int closedDoors = com.deltanexus.system.door.DoorStateService.clearForRaid(raid.id());
                    if (closedDoors > 0) {
                        DeltaNexus.LOGGER.info("[DN] 战局 {} 回收门禁状态 {} 扇", raid.id(), closedDoors);
                    }
                    MatchManager.unregister(raid.id());
                    LAST_PHASE.remove(raid.id());
                    DeltaNexus.LOGGER.info("[DN] 战局 {} 终局结算完毕，已回收", raid.id());
                }
            }
        }
        // 已不再被 MatchManager 管理的战局：清掉阶段缓存，避免 map 无限增长。
        if (LAST_PHASE.size() > 64) {
            LAST_PHASE.keySet().removeIf(id -> MatchManager.byId(id).isEmpty());
        }
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    /**
     * 准备阶段的开局倒计时播报（B10e，用户 m06619「开局倒计时要有提示，可以说聊天框或者弹窗」）。
     *
     * <p><b>为什么用 actionbar 而不是聊天框</b>：倒计时是「每秒刷新的状态」，聊天框会被它刷满；
     * actionbar 就在准星下面，不占聊天记录，玩家低头看路时也能看见。剩余 10 秒以内额外发一次
     * 聊天框提示（只在恰好第 10 / 5 / 3 / 2 / 1 秒各发一次，不刷屏），这样「马上要打了」这件事
     * 不会被漏掉。</p>
     *
     * <p><b>节流</b>：一秒播一次（{@link #COUNTDOWN_INTERVAL_MS}），且只在秒数变化时播——20 tick/秒
     * 里只挑第一帧，避免同一条消息连发 20 次。</p>
     */
    private static void broadcastStartCountdown(MinecraftServer server, long nowMs) {
        Set<String> live = new java.util.HashSet<>();
        for (MatchInstance instance : MatchManager.instances()) {
            String id = instance.id();
            live.add(id);
            if (instance.phase() != MatchPhase.PREPARING) {
                LAST_COUNTDOWN.remove(id);
                LAST_COUNTDOWN_AT.remove(id);
                continue;
            }
            int seconds = instance.secondsToStart(nowMs);
            if (seconds < 0) {
                continue;
            }
            Long lastAt = LAST_COUNTDOWN_AT.get(id);
            if (lastAt != null && nowMs - lastAt < COUNTDOWN_INTERVAL_MS) {
                continue;
            }
            Integer lastSeconds = LAST_COUNTDOWN.get(id);
            if (lastSeconds != null && lastSeconds == seconds) {
                continue;
            }
            LAST_COUNTDOWN_AT.put(id, nowMs);
            LAST_COUNTDOWN.put(id, seconds);
            Component bar = Component.translatable("msg.dn.match.start.countdown", id, seconds);
            for (UUID uuid : new ArrayList<>(instance.playersView().keySet())) {
                ServerPlayer online = server.getPlayerList().getPlayer(uuid);
                if (online == null) {
                    continue;
                }
                online.displayClientMessage(bar, true);
                // 最后十秒的关键节点再发一次聊天框（只在这些秒数上发，不刷屏）
                if (isKeyCountdownSecond(seconds)) {
                    online.sendSystemMessage(
                            Component.translatable("msg.dn.match.start.countdown.chat", seconds));
                }
            }
        }
        // 已不在 MatchManager 里的战局：清掉节流缓存，避免 map 无限增长
        if (LAST_COUNTDOWN.size() > 64) {
            LAST_COUNTDOWN.keySet().retainAll(live);
            LAST_COUNTDOWN_AT.keySet().retainAll(live);
        }
    }

    /**
     * 是否需要在聊天框额外提醒的倒计时秒数（10 / 5 / 3 / 2 / 1）。
     *
     * <p>纯函数，便于 GameTest 断言「不会刷屏」。</p>
     *
     * @param seconds 剩余秒数
     * @return true = 这一刻额外发一条聊天框
     */
    public static boolean isKeyCountdownSecond(int seconds) {
        return seconds == 10 || seconds == 5 || seconds == 3 || seconds == 2 || seconds == 1;
    }

    /**
     * 清掉本局容器的战利品搜刮记录（开局 / 终局各一次）。
     *
     * <p>两路都做：① 按战局 id 清掉本局玩家打开过的容器（覆盖不在定义范围里的容器，
     * 以及多实例平移后坐标变化的情况）；② 按提供者给出的本局实际范围清一遍（覆盖
     * 管理员在战局外/上一局残留的记录）。{@code reset_mode = match} 的每局一次锁随之解除。</p>
     */
    private static void resetLootForRaid(MinecraftServer server, RaidMatchInstance raid) {
        if (server == null || raid == null || raid.definition() == null) {
            return;
        }
        int removed = com.deltanexus.system.loot.LootSearchService.resetForRaid(raid.id());
        MatchWorldProvider provider = MatchWorldProvider.forDefinition(raid.definition());
        MatchDefinition.Bounds area = provider.placedBounds(raid.definition());
        ServerLevel level = provider.level(server, raid.definition());
        if (level == null) {
            String dimension = raid.definition().dimension();
            ResourceLocation id = ResourceLocation.tryParse(
                    dimension == null ? "minecraft:overworld" : dimension);
            level = id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        }
        if (level != null && area != null) {
            com.deltanexus.system.loot.LootSearchService.ResetReport report =
                    com.deltanexus.system.loot.LootSearchService.resetContainersIn(level,
                            new BlockPos(area.minX(), area.minY(), area.minZ()),
                            new BlockPos(area.maxX(), area.maxY(), area.maxZ()));
            removed += report.removed();
        }
        if (removed > 0) {
            DeltaNexus.LOGGER.info("[DN] 战局 {} 清理战利品搜刮记录 {}", raid.id(), removed);
        }
    }

    /** 传送到战局分配到的出生点（维度优先走 {@link MatchWorldProvider}，动态维度下即本局专属世界）。 */
    private static boolean teleportToSpawn(ServerPlayer player, RaidMatchInstance raid) {
        RaidDefinition.SpawnPoint spawn = raid.spawnFor(player.getUUID());
        if (spawn == null) {
            DeltaNexus.LOGGER.warn("[DN] 战局 {} 没有可用出生点，玩家 {} 留在原地",
                    raid.id(), playerName(player));
            return false;
        }
        // W13（反馈 #4）：动态维度接入后不能只按 definition.dimension() 查表。
        MatchWorldProvider provider = MatchWorldProvider.forDefinition(raid.definition());
        ServerLevel level = provider.level(player.getServer(), raid.definition());
        if (level == null) {
            level = resolveLevel(player, raid.definition().dimension());
        }
        if (level == null) {
            return false;
        }
        // B13-C：多实例时这一局被复制到空维度的格子里，源世界坐标要按格子原点平移。
        double[] mapped = provider.mapSpawn(raid.definition(), spawn.x(), spawn.y(), spawn.z());
        player.teleportTo(level, mapped[0], mapped[1], mapped[2], spawn.yaw(), spawn.pitch());
        return true;
    }

    /** 送回主世界共享出生点（离开战局 / 终局后调用）。 */
    private static void teleportOut(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        ServerLevel overworld = server.overworld();
        BlockPos spawn = overworld.getSharedSpawnPos();
        player.teleportTo(overworld, spawn.getX() + 0.5D, spawn.getY(), spawn.getZ() + 0.5D, 0.0F, 0.0F);
    }

    /** 解析维度字符串；缺失/非法/维度未加载都返回 null 并告警。 */
    private static ServerLevel resolveLevel(ServerPlayer player, String dimensionId) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(dimensionId == null ? "minecraft:overworld" : dimensionId);
        if (id == null) {
            DeltaNexus.LOGGER.warn("[DN] 战局维度 id 非法：{}", dimensionId);
            return null;
        }
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (level == null) {
            DeltaNexus.LOGGER.warn("[DN] 战局维度不存在或未加载：{}", id);
        }
        return level;
    }

    /** 取出玩家背包全部物品（含快捷栏/护甲/副手 + 光标），返回非空副本列表。 */
    private static List<ItemStack> takeInventory(ServerPlayer player) {
        List<ItemStack> out = new ArrayList<>();
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty()) {
                out.add(stack.copy());
                inventory.setItem(slot, ItemStack.EMPTY);
            }
        }
        ItemStack carried = player.containerMenu.getCarried();
        if (!carried.isEmpty()) {
            out.add(carried.copy());
            player.containerMenu.setCarried(ItemStack.EMPTY);
        }
        return out;
    }

    /** 把取出的物品还回背包（死亡盒未生成时的兜底，保证物品守恒）。 */
    private static void restoreInventory(ServerPlayer player, List<ItemStack> stacks) {
        for (ItemStack stack : stacks) {
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
        }
    }

    /**
     * 以服务端控制台身份执行战局钩子命令（方案 §2.3：钩子执行身份=控制台）。
     *
     * <p>单条失败只记日志，不中断其它钩子；{@code player} 为 null 表示与玩家无关的钩子。
     * 现有实现把 {@code {%player%}} 渲染成玩家名（由 {@code MatchHookRunner} 完成），
     * 命令串里若需要玩家 UUID 由战局定义自行决定（本轮不注入额外占位符）。</p>
     */
    private static void dispatch(ServerPlayer player, List<String> commands) {
        if (commands == null || commands.isEmpty()) {
            return;
        }
        MinecraftServer server = player != null ? player.getServer()
                : net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        for (String command : commands) {
            if (command == null || command.isBlank()) {
                continue;
            }
            try {
                server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack().withSuppressedOutput(), command);
            } catch (Exception e) {
                DeltaNexus.LOGGER.warn("[DN] 战局钩子执行失败 '{}': {}", command, e.getMessage());
            }
        }
    }

    /**
     * 以服务端控制台身份执行一批命令（供 {@code ExtractSettlement} 等外部调用）。
     *
     * <p>与内部 {@code dispatch} 不同，这里由调用方显式传入 {@code server}，不依赖
     * 「当前服务器」的静态获取，方便撤离结算等跨包调用。</p>
     */
    public static void dispatchCommands(MinecraftServer server, List<String> commands) {
        if (server == null || commands == null || commands.isEmpty()) {
            return;
        }
        for (String command : commands) {
            if (command == null || command.isBlank()) {
                continue;
            }
            try {
                server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack().withSuppressedOutput(), command);
            } catch (Exception e) {
                DeltaNexus.LOGGER.warn("[DN] 战局钩子执行失败 '{}': {}", command, e.getMessage());
            }
        }
    }

    private static String playerName(ServerPlayer player) {
        return player.getGameProfile().getName();
    }
}
