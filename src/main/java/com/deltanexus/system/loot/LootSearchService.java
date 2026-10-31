package com.deltanexus.system.loot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldRuleService;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.S2CLootRevealPacket;
import com.deltanexus.system.network.packet.S2CSearchProgressPacket;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/**
 * 搜索动画服务（0.6.0Beta / W5-B；W12 起只服务「绑定方块」的战利品容器）。
 *
 * <p>服务端权威：客户端只发「开始搜索某格 / 取消」，服务端按 {@code nowMs} 计算线性进度，
 * 每 {@value #PROGRESS_INTERVAL_TICKS} tick 同步一次进度，进度满后揭示该格并发放战利品。</p>
 *
 * <p>协议时序：</p>
 * <ol>
 *   <li>{@code C2SSearchStartPacket(slotIndex)} → {@link #startSlot}；</li>
 *   <li>服务端 {@link #tick(long)} → {@code S2CSearchProgressPacket(slotIndex, progress)}（节流）；</li>
 *   <li>进度满 → {@link #reveal} → {@link LootService#revealForSearch}（会话绑定了表时）
 *       → {@code S2CLootRevealPacket(slotIndex, stacks)}；未绑定表只揭示不发放；</li>
 *   <li>中途松开 → {@code C2SSearchCancelPacket} → {@link #cancel}（进度作废）。</li>
 * </ol>
 *
 * <p><b>距离校验</b>：{@link #registerContainer} 登记容器坐标后 {@link #start} 会拒绝 6 格以外的搜索；
 * 未登记时不做距离限制——<b>W12 打开战利品容器（{@code LootContainerEvents}）时会先登记</b>。</p>
 *
 * <p><b>已搜过标记</b>：{@code containerId + playerId} 维度记录已揭示槽位（见 {@link #isSearched}），
 * 同一容器重复搜索同一格不会重复发奖。跨「重新打开容器」的持久化由 W5-C 容器模块负责
 * （本服务只保证同一 containerId 内幂等）。</p>
 *
 * <p>线程模型：全部方法在服务端主线程调用（协议 handler 经 {@code runOnServer}、tick 由
 * 服务端 tick 事件驱动）；内部 Map 用并发容器兜底。</p>
 */
public final class LootSearchService {

    /** 进度同步间隔（tick）。 */
    public static final int PROGRESS_INTERVAL_TICKS = 4;

    /** 允许搜索的最大距离平方（6 格 → 36）。 */
    public static final double MAX_DISTANCE_SQ = 36.0D;

    /** 默认单格搜索时长（秒），对应方案 4.2 的 {@code search_hold_seconds} 缺省 1.2s。 */
    public static final double DEFAULT_HOLD_SECONDS = 1.2D;

    /** 会话总时长上限（秒）：超时强制取消，防止玩家挂机占会话。 */
    public static final double MAX_SESSION_SECONDS = 30.0D;

    /** 玩家 UUID → 进行中会话。 */
    private static final Map<UUID, LootSearchSession> SESSIONS = new ConcurrentHashMap<>();

    /** 玩家 UUID → 在线玩家引用（发同步包用）。 */
    private static final Map<UUID, ServerPlayer> PLAYERS = new ConcurrentHashMap<>();

    /** 容器 UUID → 世界坐标（距离校验用；W5-C 打开容器时登记）。 */
    private static final Map<UUID, double[]> CONTAINER_POSITIONS = new ConcurrentHashMap<>();

    /** 「containerId|playerId」→ 已揭示槽位（幂等去重）。 */
    private static final Map<String, Set<Integer>> SEARCHED = new ConcurrentHashMap<>();

    /** 打开中的菜单实例 → 稳定容器 UUID（C2S 包只带 slotIndex，服务端据此定位容器）。 */
    private static final Map<AbstractContainerMenu, UUID> MENU_IDS =
            Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * 容器 UUID → 绑定的战利品表 id（W7：方块 NBT 绑定后，C2S 搜刮包据此带表；
     * 见 {@link LootBinding} 与 {@link #registerTableId(UUID, String)}）。
     */
    private static final Map<UUID, String> CONTAINER_TABLES = new ConcurrentHashMap<>();

    /**
     * 方块坐标 → 稳定容器 UUID（同一方块重复打开时复用同一个 UUID，
     * 保证「已搜过格位」在重开容器后仍然幂等）。
     */
    private static final Map<BlockPos, UUID> POSITION_IDS = new ConcurrentHashMap<>();

    /** tick 计数（进度节流）。 */
    private static final AtomicLong TICK_COUNTER = new AtomicLong();

    private LootSearchService() {
    }

    // ------------------------------------------------------------------ 会话生命周期

    /**
     * 开始一次搜索（默认 {@value #DEFAULT_HOLD_SECONDS}s 单格时长）。
     *
     * @param player      玩家
     * @param containerId 容器 UUID
     * @param slotCount   容器槽位总数
     * @param nowMs       当前时间戳
     * @return 是否成功开始（参数非法 / 距离过远返回 false；同玩家旧会话先取消）
     */
    public static boolean start(ServerPlayer player, UUID containerId, int slotCount, long nowMs) {
        return start(player, containerId, slotCount, nowMs, DEFAULT_HOLD_SECONDS, null);
    }

    /**
     * 开始一次搜索（显式单格时长）。
     *
     * @param player      玩家
     * @param containerId 容器 UUID
     * @param slotCount   容器槽位总数
     * @param nowMs       当前时间戳
     * @param holdSeconds 单格搜索秒数（&lt;=0 走默认值）
     * @return 是否成功开始
     */
    public static boolean start(ServerPlayer player, UUID containerId, int slotCount, long nowMs,
                                double holdSeconds) {
        return start(player, containerId, slotCount, nowMs, holdSeconds, null);
    }

    /**
     * 开始一次搜索（W7：绑定指定战利品表）。
     *
     * @param player      玩家
     * @param containerId 容器 UUID
     * @param slotCount   容器槽位总数
     * @param nowMs       当前时间戳
     * @param holdSeconds 单格搜索秒数（&lt;=0 走默认值）
     * @param tableId     绑定的表 id（null / 空白 = 只揭示、不发放）
     * @return 是否成功开始
     */
    public static boolean start(ServerPlayer player, UUID containerId, int slotCount, long nowMs,
                                double holdSeconds, String tableId) {
        if (player == null || containerId == null || slotCount <= 0) {
            return false;
        }
        // 世界规则：本维度关闭「战利品搜索」时不下发搜索会话（容器仍可按原版打开）
        if (!WorldRuleService.enabled(player.serverLevel(), WorldFeature.LOOT_SEARCH)) {
            return false;
        }
        if (!withinDistance(player, containerId)) {
            DeltaNexus.LOGGER.debug("[DN][战利品] 玩家 {} 距离容器 {} 过远，拒绝搜索",
                    player.getGameProfile().getName(), containerId);
            return false;
        }
        UUID playerId = player.getUUID();
        LootSearchSession existing = SESSIONS.get(playerId);
        if (existing != null) {
            existing.cancel(nowMs);
        }
        double hold = holdSeconds > 0.0D ? holdSeconds : DEFAULT_HOLD_SECONDS;
        LootSearchSession session = new LootSearchSession(playerId, containerId, slotCount, nowMs,
                hold, tableId);
        SESSIONS.put(playerId, session);
        PLAYERS.put(playerId, player);
        return true;
    }

    /**
     * 开始搜索指定槽位（C2S 包入口：先建会话再把计时目标切到 slotIndex）。
     *
     * @param player      玩家
     * @param containerId 容器 UUID
     * @param slotCount   容器槽位总数
     * @param slotIndex   目标槽位
     * @param nowMs       当前时间戳
     * @return 是否成功（槽位越界 / 已搜过返回 false，且不会留下会话）
     */
    public static boolean startSlot(ServerPlayer player, UUID containerId, int slotCount,
                                    int slotIndex, long nowMs) {
        return startSlot(player, containerId, slotCount, slotIndex, nowMs, null);
    }

    /**
     * 开始搜索指定槽位（W7：绑定指定战利品表；揭示时走 {@link LootService#revealForSearch}）。
     *
     * @param player      玩家
     * @param containerId 容器 UUID
     * @param slotCount   容器槽位总数
     * @param slotIndex   目标槽位
     * @param nowMs       当前时间戳
     * @param tableId     绑定的表 id（null / 空白 = 只揭示、不发放）
     * @return 是否成功（槽位越界 / 已搜过返回 false，且不会留下会话）
     */
    public static boolean startSlot(ServerPlayer player, UUID containerId, int slotCount,
                                    int slotIndex, long nowMs, String tableId) {
        if (!start(player, containerId, slotCount, nowMs, DEFAULT_HOLD_SECONDS, tableId)) {
            return false;
        }
        UUID playerId = player.getUUID();
        LootSearchSession session = SESSIONS.get(playerId);
        if (session == null) {
            return false;
        }
        if (session.isRevealed(slotIndex) || isSearched(containerId, playerId, slotIndex)) {
            session.cancel(nowMs);
            SESSIONS.remove(playerId);
            PLAYERS.remove(playerId);
            return false;
        }
        if (!session.beginSlot(slotIndex, nowMs)) {
            session.cancel(nowMs);
            SESSIONS.remove(playerId);
            PLAYERS.remove(playerId);
            return false;
        }
        return true;
    }

    /**
     * 查询玩家当前会话进度。
     *
     * @param player 玩家
     * @param nowMs  当前时间戳
     * @return 进度快照；没有会话返回 null
     */
    public static LootSearchSession.Progress progress(ServerPlayer player, long nowMs) {
        LootSearchSession session = sessionOf(player);
        return session == null ? null : session.progress(nowMs);
    }

    /**
     * 取消玩家搜索会话。
     *
     * @param player 玩家
     * @return 是否确实取消了一个活跃会话
     */
    public static boolean cancel(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        UUID playerId = player.getUUID();
        LootSearchSession session = SESSIONS.remove(playerId);
        PLAYERS.remove(playerId);
        if (session == null) {
            return false;
        }
        session.cancel();
        return true;
    }

    /**
     * 揭示某槽位并发放战利品（幂等：已揭示/已搜过返回 false）。
     *
     * @param player    玩家
     * @param slotIndex 槽位
     * @param nowMs     当前时间戳
     * @return 本次是否真正完成揭示与发放
     */
    public static boolean reveal(ServerPlayer player, int slotIndex, long nowMs) {
        if (player == null || slotIndex < 0) {
            return false;
        }
        UUID playerId = player.getUUID();
        LootSearchSession session = SESSIONS.get(playerId);
        if (session == null || session.cancelled() || slotIndex >= session.slotCount()) {
            return false;
        }
        if (session.isRevealed(slotIndex) || isSearched(session.containerId(), playerId, slotIndex)) {
            return false;
        }
        if (!session.reveal(slotIndex)) {
            return false;
        }
        markSearched(session.containerId(), playerId, slotIndex);
        String tableId = session.tableId();
        List<ItemStack> stacks;
        String source;
        if (tableId != null) {
            // W12：绑定表 → 逐格揭示时整表结算（物品进背包，货币/指令直接生效）
            stacks = LootService.revealForSearch(player, tableId);
            source = tableId;
        } else {
            // 未登记表（正常不会发生）：只揭示、不发放；绝不回退到已删除的触发映射。
            stacks = List.of();
            source = "unbound";
        }
        DeltaNexus.LOGGER.debug("[DN][战利品] 揭示槽位 {}（源 {}），发放 {} 堆",
                slotIndex, source, stacks.size());
        PacketHandler.sendToPlayer(player, new S2CLootRevealPacket(slotIndex, stacks));
        if (session.exhausted()) {
            SESSIONS.remove(playerId);
            PLAYERS.remove(playerId);
        }
        return true;
    }

    /**
     * 服务端 tick 驱动（由 Lead 在 {@code ServerTickEvent.End} 调一次）。
     *
     * <p>每 {@value #PROGRESS_INTERVAL_TICKS} tick 给进行中会话发一次进度；
     * 进度满自动揭示当前槽位；超时（{@value #MAX_SESSION_SECONDS}s）强制取消。</p>
     *
     * @param nowMs 当前时间戳
     */
    public static void tick(long nowMs) {
        long counter = TICK_COUNTER.incrementAndGet();
        boolean sendProgress = counter % PROGRESS_INTERVAL_TICKS == 0L;
        for (UUID playerId : new ArrayList<>(SESSIONS.keySet())) {
            LootSearchSession session = SESSIONS.get(playerId);
            if (session == null) {
                continue;
            }
            ServerPlayer player = PLAYERS.get(playerId);
            if (player == null || player.isRemoved()) {
                SESSIONS.remove(playerId);
                PLAYERS.remove(playerId);
                continue;
            }
            if (session.cancelled()) {
                // 会话已被取消：补一包「无会话」让客户端收起进度条后清理
                PacketHandler.sendToPlayer(player,
                        new S2CSearchProgressPacket(LootSearchSession.NO_SLOT, 0.0F));
                SESSIONS.remove(playerId);
                PLAYERS.remove(playerId);
                continue;
            }
            if (session.expired(nowMs, MAX_SESSION_SECONDS)) {
                session.cancel(nowMs);
                PacketHandler.sendToPlayer(player,
                        new S2CSearchProgressPacket(LootSearchSession.NO_SLOT, 0.0F));
                SESSIONS.remove(playerId);
                PLAYERS.remove(playerId);
                continue;
            }
            LootSearchSession.Progress progress = session.progress(nowMs);
            if (progress.idle()) {
                SESSIONS.remove(playerId);
                PLAYERS.remove(playerId);
                continue;
            }
            if (progress.done()) {
                reveal(player, progress.slotIndex(), nowMs);
                continue;
            }
            if (sendProgress) {
                PacketHandler.sendToPlayer(player,
                        new S2CSearchProgressPacket(progress.slotIndex(), progress.value()));
            }
        }
    }

    // ------------------------------------------------------------------ 查询 / 登记

    /**
     * 玩家当前会话。
     *
     * @param player 玩家
     * @return 会话；没有返回 null
     */
    public static LootSearchSession sessionOf(ServerPlayer player) {
        return player == null ? null : sessionOf(player.getUUID());
    }

    /**
     * 玩家当前会话。
     *
     * @param playerId 玩家 UUID
     * @return 会话；没有返回 null
     */
    public static LootSearchSession sessionOf(UUID playerId) {
        return playerId == null ? null : SESSIONS.get(playerId);
    }

    /** @return 当前活跃会话数（测试/诊断用）。 */
    public static int sessionCount() {
        return SESSIONS.size();
    }

    /**
     * 登记容器坐标（W5-C 打开容器时调用，用于距离校验）。
     *
     * @param containerId 容器 UUID
     * @param x           X
     * @param y           Y
     * @param z           Z
     */
    public static void registerContainer(UUID containerId, double x, double y, double z) {
        if (containerId != null) {
            CONTAINER_POSITIONS.put(containerId, new double[]{x, y, z});
        }
    }

    /**
     * 登记容器坐标（BlockPos 便捷重载）。
     *
     * @param containerId 容器 UUID
     * @param pos         方块坐标
     */
    public static void registerContainer(UUID containerId, BlockPos pos) {
        if (containerId != null && pos != null) {
            registerContainer(containerId, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
        }
    }

    /**
     * 注销容器坐标（同时清掉该容器的绑定表映射）。
     *
     * @param containerId 容器 UUID
     */
    public static void unregisterContainer(UUID containerId) {
        if (containerId != null) {
            CONTAINER_POSITIONS.remove(containerId);
            CONTAINER_TABLES.remove(containerId);
        }
    }

    /**
     * 登记容器绑定的战利品表（W7：方块 NBT 绑定后，C2S 搜刮包据此让揭示走
     * {@link LootService#revealForSearch}）。
     *
     * @param containerId 容器 UUID（null 忽略）
     * @param tableId     表 id（null / 空白 = 清除登记）
     */
    public static void registerTableId(UUID containerId, String tableId) {
        if (containerId == null) {
            return;
        }
        if (tableId == null || tableId.isBlank()) {
            CONTAINER_TABLES.remove(containerId);
        } else {
            CONTAINER_TABLES.put(containerId, tableId.trim());
        }
    }

    /**
     * @param containerId 容器 UUID（可为 null）
     * @return 该容器绑定的表 id；未绑定返回 {@code null}
     */
    public static String tableIdOf(UUID containerId) {
        return containerId == null ? null : CONTAINER_TABLES.get(containerId);
    }

    /**
     * 从玩家当前打开的容器菜单推导稳定容器 UUID（C2S 包只带 slotIndex，服务端据此定位）。
     *
     * @param player 玩家
     * @return 容器 UUID；没有打开容器返回 null
     */
    public static UUID containerIdOf(ServerPlayer player) {
        if (player == null || player.containerMenu == null) {
            return null;
        }
        return MENU_IDS.computeIfAbsent(player.containerMenu, menu -> UUID.randomUUID());
    }

    /**
     * 从玩家当前打开的容器菜单推导稳定容器 UUID，并优先用<b>方块坐标</b>做稳定键
     * （W7：同一方块重复打开时复用同一 UUID，「已搜过格位」跨重开仍然幂等）。
     *
     * @param player 玩家
     * @param pos    方块坐标（null 时退化为随机 UUID）
     * @return 容器 UUID；没有打开容器返回 null
     */
    public static UUID containerIdOf(ServerPlayer player, BlockPos pos) {
        if (player == null || player.containerMenu == null) {
            return null;
        }
        if (pos == null) {
            return containerIdOf(player);
        }
        BlockPos key = pos.immutable();
        return MENU_IDS.computeIfAbsent(player.containerMenu,
                menu -> POSITION_IDS.computeIfAbsent(key, p -> UUID.randomUUID()));
    }

    /**
     * 玩家当前容器槽位数。
     *
     * @param player 玩家
     * @return 槽位数；没有打开容器返回 0
     */
    public static int slotCountOf(ServerPlayer player) {
        return player == null || player.containerMenu == null ? 0 : player.containerMenu.slots.size();
    }

    /**
     * 指定容器某格是否已被该玩家搜过（幂等去重）。
     *
     * @param containerId 容器 UUID
     * @param playerId    玩家 UUID
     * @param slot        槽位
     * @return 已搜过返回 true
     */
    public static boolean isSearched(UUID containerId, UUID playerId, int slot) {
        if (containerId == null || playerId == null) {
            return false;
        }
        Set<Integer> slots = SEARCHED.get(searchKey(containerId, playerId));
        return slots != null && slots.contains(slot);
    }

    /** 标记已搜过（幂等）。 */
    private static void markSearched(UUID containerId, UUID playerId, int slot) {
        SEARCHED.computeIfAbsent(searchKey(containerId, playerId),
                key -> ConcurrentHashMap.newKeySet()).add(slot);
    }

    /**
     * 已搜过槽位快照。
     *
     * @param containerId 容器 UUID
     * @param playerId    玩家 UUID
     * @return 不可变快照（从未搜过返回空集）
     */
    public static Set<Integer> searchedSlots(UUID containerId, UUID playerId) {
        if (containerId == null || playerId == null) {
            return Collections.emptySet();
        }
        Set<Integer> slots = SEARCHED.get(searchKey(containerId, playerId));
        return slots == null ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(slots));
    }

    /**
     * 清理某玩家全部会话与搜索记录（断线/离开战局时调用）。
     *
     * @param playerId 玩家 UUID
     */
    public static void clearPlayer(UUID playerId) {
        if (playerId == null) {
            return;
        }
        LootSearchSession session = SESSIONS.remove(playerId);
        if (session != null) {
            session.cancel();
        }
        PLAYERS.remove(playerId);
        String suffix = '|' + playerId.toString();
        SEARCHED.keySet().removeIf(key -> key.endsWith(suffix));
    }

    /** 测试专用：清空全部静态状态。 */
    public static void clearForTests() {
        SESSIONS.clear();
        PLAYERS.clear();
        CONTAINER_POSITIONS.clear();
        CONTAINER_TABLES.clear();
        POSITION_IDS.clear();
        SEARCHED.clear();
        MENU_IDS.clear();
        TICK_COUNTER.set(0L);
    }

    /**
     * 清理并返回当前会话列表（诊断用）。
     *
     * @return 快照
     */
    public static List<LootSearchSession> sessions() {
        return List.copyOf(SESSIONS.values());
    }

    /** @return 单格搜索时长的调试文本（日志用）。 */
    public static String describeHold(ServerPlayer player) {
        LootSearchSession session = sessionOf(player);
        if (session == null) {
            return "none";
        }
        return String.format(Locale.ROOT, "%.2fs", session.holdSeconds());
    }

    private static boolean withinDistance(ServerPlayer player, UUID containerId) {
        double[] pos = CONTAINER_POSITIONS.get(containerId);
        if (pos == null) {
            return true;
        }
        return player.distanceToSqr(pos[0], pos[1], pos[2]) <= MAX_DISTANCE_SQ;
    }

    private static String searchKey(UUID containerId, UUID playerId) {
        return containerId + "|" + playerId;
    }
}
