package com.deltanexus.system.extract;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.raid.RaidInventoryService;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.S2CExtractionStatesPacket;
import com.deltanexus.system.server.CurrencyManager;
import com.deltanexus.system.server.DnGate;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 撤离点运行时服务（0.6.0Beta W3-B，方案 §5）。
 *
 * <p>职责：</p>
 * <ul>
 *   <li>驱动每个「在局玩家 × 该玩家队伍可用的撤离点」的计时状态（{@link ExtractTimer}）。可用集合见
 *       {@link com.deltanexus.system.match.raid.RaidDefinition#allowedExtractPoints(String)}：
 *       全局 {@code extract_points} 对所有队伍开放，{@code team_extract_points} 只给指定队伍追加专属点（W15 D4）；</li>
 *   <li>按判定节拍检查「是否在区域内」（维度 + 形状）与「前置需求是否满足」
 *       （{@link ExtractRequirementChecker} + {@link RaidInventoryService} + {@link CurrencyManager}）；</li>
 *   <li>计时待满后调用 {@link ExtractSettlement#settle} 结算；</li>
 *   <li>把状态通过 {@link S2CExtractionStatesPacket} 推给客户端（阶段变化立即推、否则每 10 tick 全量刷）。</li>
 * </ul>
 *
 * <p><b>性能设计</b>：区域/需求判定（可能遍历背包、查货币）按 {@value #PROBE_INTERVAL} tick 一次
 * （500ms @20tps），其余 tick 只用缓存值走计时，避免每 tick 全量扫描。</p>
 *
 * <p><b>拉闸（lever 需求）</b>：本波次不实现拉杆方块实体；W5 的拉杆接线在条件满足时调用
 * {@link #openLevers(String, String)} 标记该撤离点已开启，本服务把它视为需求满足。
 * 这样需求判定与协议保持稳定，后续接真实拉杆只改调用方。</p>
 *
 * <p>线程模型：只在服务端主线程调用（{@code MatchEvents.onServerTick} / 指令 / 方块交互）。
 * 状态表用并发容器 + {@code volatile} 只是为了容忍测试线程读取，不支持多线程推进。</p>
 */
public final class ExtractService {

    /** 区域/需求判定间隔（tick）。 */
    public static final int PROBE_INTERVAL = 10;

    /** 需求摘要：无前置需求。 */
    public static final String LANG_NEED_NONE = "msg.dn.extract.need.none";
    /** 需求摘要：还需拉闸（参数：点位组 / needAll / needCount）。 */
    public static final String LANG_NEED_LEVERS = "msg.dn.extract.need.levers";
    /** 需求摘要：还需拉闸，撤离点自带坐标（B5；参数：点位总数 / needAll / needCount）。 */
    public static final String LANG_NEED_LEVERS_POINTS = "msg.dn.extract.need.levers.points";
    /** 需求摘要：拉闸已完成。 */
    public static final String LANG_NEED_LEVERS_DONE = "msg.dn.extract.need.levers.done";
    /** 需求摘要：需要物品（参数：每项 {@code 物品id=数量}）。 */
    public static final String LANG_NEED_ITEMS = "msg.dn.extract.need.items";
    /** 需求摘要：需要货币（参数：金额）。 */
    public static final String LANG_NEED_CURRENCY = "msg.dn.extract.need.currency";

    /** 「语言键|参数」内联格式的分隔符（客户端 HUD 解析用）。 */
    public static final String SUMMARY_SEPARATOR = "|";

    /** 单个「玩家 × 撤离点」的运行时状态。 */
    private static final class Cell {
        ExtractTimer.State state;
        boolean inRegion;
        boolean requirementOk;
    }

    /** 状态表键：战局 id + 玩家 UUID + 撤离点 id。 */
    private record Key(String matchId, UUID playerId, String pointId) {
    }

    private static final ConcurrentMap<Key, Cell> CELLS = new ConcurrentHashMap<>();
    /** 已开启（拉闸完成）的撤离点：战局 id -> 点位 id 集合。 */
    private static final ConcurrentMap<String, Set<String>> OPEN_LEVERS = new ConcurrentHashMap<>();
    /** 每个玩家上次下发的状态条数（用于在清空时补一包空列表）。 */
    private static final ConcurrentMap<UUID, Integer> LAST_SENT_SIZE = new ConcurrentHashMap<>();

    /** round_end 模式的共享倒计时窗口（每个「战局 × 撤离点」一个）。 */
    private static final class RoundState {
        long startMs;
        long deadlineMs;
        int opensUsed;
    }

    /** round_end 共享窗口表：键 = matchId + '\u0000' + pointId。 */
    private static final ConcurrentMap<String, RoundState> ROUND_STATES = new ConcurrentHashMap<>();

    private static volatile long tickCounter;
    /** 30 期：按战局 id 请求下一次判定节拍全量重探（此前是全局布尔，一个战局拉闸会让所有战局一起重探）。 */
    private static final Set<String> PROBE_REQUESTED = ConcurrentHashMap.newKeySet();
    /** 全量重探（配置热重载 / 全部失效时用）。 */
    private static volatile boolean probeAll;

    private ExtractService() {
    }

    /**
     * 服务端每 tick 调用。
     *
     * <p>遍历所有 {@code RUNNING} 状态的 {@link RaidMatchInstance}，对其在线玩家推进各撤离点计时；
     * 计时达到 {@link ExtractTimer.Phase#DONE} 立即结算（撤离成功会让玩家离开战局）。
     * 已不在战局的追踪项会在末尾被清理。</p>
     *
     * @param server 服务端实例（null 忽略）
     * @param nowMs  当前毫秒时间戳（由调用方统一提供，便于测试）
     */
    public static void tick(MinecraftServer server, long nowMs) {
        if (server == null) {
            return;
        }
        long tick = ++tickCounter;
        boolean periodicProbe = tick % PROBE_INTERVAL == 0L;
        boolean probeAllNow = probeAll;
        if (probeAllNow) {
            probeAll = false;
        }
        Set<String> probeIds = new HashSet<>(PROBE_REQUESTED);
        PROBE_REQUESTED.clear();
        Set<Key> seen = new HashSet<>();
        Set<UUID> phaseChanged = new HashSet<>();
        List<ServerPlayer> online = server.getPlayerList().getPlayers();
        for (MatchInstance instance : MatchManager.instances()) {
            if (!(instance instanceof RaidMatchInstance raid)) {
                continue;
            }
            if (raid.phase() != MatchPhase.RUNNING) {
                continue;
            }
            var definition = raid.raid();
            if (definition == null) {
                continue;
            }
            boolean probe = periodicProbe || probeAllNow || probeIds.contains(raid.id());
            tickRoundEnd(server, raid, nowMs, online, phaseChanged);
            for (ServerPlayer player : online) {
                if (!raid.playersView().containsKey(player.getUUID())) {
                    continue;
                }
                // D4：可用点按玩家所在队伍过滤（全局 extract_points ∪ team_extract_points[teamId]）。
                // 必须放到玩家循环内：同一战局不同队伍看到的点可能不同，且「只配了队伍点」时全局为空。
                List<String> pointRefs = raid.allowedExtractsFor(raid.teamIdOf(player.getUUID()));
                if (pointRefs.isEmpty()) {
                    continue;
                }
                String dimensionId = dimensionId(player);
                for (String pointRef : pointRefs) {
                    ExtractPoint point = ExtractConfig.byId(pointRef);
                    if (point == null || !point.enabled()) {
                        continue;
                    }
                    if (point.settlement() == ExtractSettlementMode.ROUND_END) {
                        // round_end：共享倒计时由 tickRoundEnd 统一推进与结算，不走上限每人计时器
                        continue;
                    }
                    Key key = new Key(raid.id(), player.getUUID(), point.id());
                    Cell cell = CELLS.computeIfAbsent(key, ignored -> new Cell());
                    if (probe || cell.state == null) {
                        cell.inRegion = point.contains(dimensionId, player.getX(), player.getY(), player.getZ());
                        cell.requirementOk = requirementSatisfied(player, raid, point);
                    }
                    seen.add(key);
                    ExtractTimer.State previous = cell.state;
                    ExtractTimer.State next = ExtractTimer.advance(previous, nowMs,
                            point.time().warmupMs(), point.time().stayMs(), cell.inRegion, cell.requirementOk);
                    cell.state = next;
                    if (next.phase() == ExtractTimer.Phase.DONE) {
                        ExtractSettlement.Result result = ExtractSettlement.settle(server, player, raid, point);
                        if (result.success()) {
                            CELLS.remove(key);
                            // 结算后客户端撤离点列表应为空
                            sendTo(player);
                        } else {
                            // 30 期：结算失败（需求/物品在最后一刻失效、点位被关等）不再静默丢状态：
                            // 记日志并把该点计时重置，玩家重新看到等待状态而不是永远卡在 DONE。
                            DeltaNexus.LOGGER.warn("[DN] 战局 {}：玩家 {} 在撤离点 {} 结算失败：{}",
                                    raid.id(), player.getGameProfile().getName(), point.id(), result.reasonKey());
                            cell.state = ExtractTimer.advance(null, nowMs, point.time().warmupMs(),
                                    point.time().stayMs(), cell.inRegion, cell.requirementOk);
                            PROBE_REQUESTED.add(raid.id());
                            phaseChanged.add(player.getUUID());
                        }
                        break;
                    }
                    boolean changed = previous == null
                            ? next.phase() != ExtractTimer.Phase.WAITING_WARMUP
                            : previous.phase() != next.phase();
                    if (changed) {
                        phaseChanged.add(player.getUUID());
                    }
                }
            }
        }
        CELLS.keySet().retainAll(seen);
        boolean periodic = tick % PROBE_INTERVAL == 0L;
        for (UUID playerId : phaseChanged) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player != null) {
                sendTo(player);
            }
        }
        if (periodic) {
            sendToAll(server);
        }
    }

    /**
     * 玩家当前可见的撤离点状态列表（HUD 数据源）。
     *
     * <p>不在战局 / 战局非 {@code RUNNING} 时返回空列表。未被 {@link #tick} 追踪过的点位会临时推导一个
     * 初始状态（不落表），保证 HUD 首帧就有数据。</p>
     *
     * @param player 玩家（null 返回空列表）
     * @return 不可变状态列表
     */
    public static List<ExtractStateView> statesFor(ServerPlayer player) {
        if (player == null) {
            return List.of();
        }
        MatchInstance found = MatchManager.byPlayer(player.getUUID()).orElse(null);
        if (!(found instanceof RaidMatchInstance raid) || raid.phase() != MatchPhase.RUNNING) {
            return List.of();
        }
        var definition = raid.raid();
        if (definition == null) {
            return List.of();
        }
        // D4：HUD 只下发该玩家队伍实际可用的点（否则客户端会显示不可用的撤离点）
        List<String> pointRefs = raid.allowedExtractsFor(raid.teamIdOf(player.getUUID()));
        if (pointRefs.isEmpty()) {
            return List.of();
        }
        long now = System.currentTimeMillis();
        String dimensionId = dimensionId(player);
        List<ExtractStateView> views = new ArrayList<>();
        for (String pointRef : pointRefs) {
            ExtractPoint point = ExtractConfig.byId(pointRef);
            if (point == null || !point.enabled()) {
                continue;
            }
            boolean roundEnd = point.settlement() == ExtractSettlementMode.ROUND_END;
            Key key = new Key(raid.id(), player.getUUID(), point.id());
            Cell cell = CELLS.get(key);
            ExtractTimer.State state;
            if (roundEnd) {
                state = roundEndState(raid, point, now);
            } else if (cell != null && cell.state != null) {
                state = cell.state;
            } else {
                boolean inRegion = point.contains(dimensionId, player.getX(), player.getY(), player.getZ());
                boolean requirementOk = inRegion && requirementSatisfied(player, raid, point);
                state = ExtractTimer.advance(null, now, point.time().warmupMs(),
                        point.time().stayMs(), inRegion, requirementOk);
            }
            double[] center = centerOf(point);
            double[] geometry = geometryOf(point);
            // B11 第 6 条：usable = 条件是否满足（与玩家位置无关，用户 m09194 定的判据）
            boolean usable = requirementSatisfied(player, raid, point)
                    && (!roundEnd || !isRoundEndExhausted(raid.id(), point));
            int seconds = ExtractTimer.secondsLeft(state, now, point.time().warmupMs(),
                    roundEnd ? point.time().roundMs() : point.time().stayMs());
            // B12-F：把拉闸点解析成坐标一起下发（自带坐标优先，老配置回落刷兵点位组）
            List<ExtractLeverService.LeverTarget> leverTargets = List.of();
            if (point.requirement() != null
                    && point.requirement().mode() == ExtractRequirement.Mode.LEVER) {
                ExtractRequirement.Levers levers = point.requirement().levers();
                if (levers != null) {
                    leverTargets = levers.hasOwnPoints()
                            ? ExtractLeverService.ownTargets(levers)
                            : ExtractLeverService.groupTargets((ServerLevel) player.level(), levers.pointGroup());
                }
            }
            views.add(new ExtractStateView(
                    point.id(),
                    point.displayNameKey(),
                    state.phase().ordinal(),
                    requirementSummary(player, point),
                    seconds,
                    center[0], center[1], center[2],
                    point.dimension(),
                    point.shape() == null ? "" : point.shape().id(),
                    usable,
                    geometry[0], geometry[1], geometry[2],
                    geometry[3], geometry[4], geometry[5],
                    leverTargets));
        }
        return List.copyOf(views);
    }

    /**
     * 推送撤离点状态给单个玩家。
     *
     * <p>若当前没有可见撤离点且上次也没发过，则不发包（避免空转）；若上次发过而现在为空，
     * 补发一包空列表让客户端清屏。</p>
     */
    public static void sendTo(ServerPlayer player) {
        if (player == null) {
            return;
        }
        List<ExtractStateView> views = statesFor(player);
        List<S2CExtractionStatesPacket.Entry> entries = new ArrayList<>(views.size());
        for (ExtractStateView view : views) {
            List<S2CExtractionStatesPacket.Lever> levers = new ArrayList<>(view.levers().size());
            for (ExtractLeverService.LeverTarget lever : view.levers()) {
                levers.add(new S2CExtractionStatesPacket.Lever(
                        lever.key(), lever.x(), lever.y(), lever.z()));
            }
            entries.add(new S2CExtractionStatesPacket.Entry(
                    view.pointId(),
                    view.displayNameKey(),
                    view.phaseOrdinal(),
                    view.requirementSummary(),
                    view.secondsRemaining(),
                    view.centerX(),
                    view.centerY(),
                    view.centerZ(),
                    view.dimension(),
                    view.shape(),
                    view.usable(),
                    view.g0(),
                    view.g1(),
                    view.g2(),
                    view.g3(),
                    view.g4(),
                    view.g5(),
                    levers));
        }
        Integer previous = LAST_SENT_SIZE.get(player.getUUID());
        if (entries.isEmpty() && previous == null) {
            return;
        }
        LAST_SENT_SIZE.put(player.getUUID(), entries.size());
        PacketHandler.sendToPlayer(player, new S2CExtractionStatesPacket(entries));
    }

    /**
     * 推送撤离点状态给在线玩家。
     *
     * <p>30 期：只给「在某个战局里」的玩家推送——不在局的玩家 {@code statesFor} 恒为空，且离开时
     * 已由 {@code clearPlayer} 清掉发送记录，每 10 tick 给全服构造空表纯属浪费。</p>
     */
    public static void sendToAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (MatchManager.byPlayer(player.getUUID()).isEmpty()) {
                continue;
            }
            sendTo(player);
        }
    }

    /**
     * 玩家主动与撤离点交互（{@code C2SExtractInteractPacket} 的服务端入口）。
     *
     * <p>完整校验：权限已由包处理器校验；这里校验在局 + 阶段 + 点位引用 + 区域 + 需求，
     * 之后推进一次计时；<b>只有计时已待满（DONE）才结算</b>——正常情况下 {@link #tick} 会先一步结算，
     * 本入口主要用于玩家主动确认/兜底。</p>
     *
     * @param player  玩家
     * @param pointId 撤离点 id
     * @return 是否结算成功
     */
    public static boolean interact(ServerPlayer player, String pointId) {
        if (player == null || pointId == null || pointId.isBlank()) {
            return false;
        }
        // B6（§5 第 21 条）：世界规则 EXTRACT 关掉的维度不能撤离。
        // 静默返回 false，与本方法既有的「任何一项不满足就 false」风格一致。
        if (!DnGate.worldAllows(WorldFeature.EXTRACT, player)) {
            return false;
        }
        MatchInstance found = MatchManager.byPlayer(player.getUUID()).orElse(null);
        if (!(found instanceof RaidMatchInstance raid) || raid.phase() != MatchPhase.RUNNING) {
            return false;
        }
        var definition = raid.raid();
        if (definition == null) {
            return false;
        }
        ExtractPoint point = ExtractConfig.byId(pointId.trim());
        // D4：只有该玩家队伍可用的点才允许结算（全局点 ∪ 队伍专属点；队伍点为空时等价于旧的全局判断）
        if (point == null || !point.enabled()
                || !raid.allowedExtractsFor(raid.teamIdOf(player.getUUID())).contains(point.id())) {
            return false;
        }
        if (point.settlement() == ExtractSettlementMode.ROUND_END) {
            // round_end：倒计时结束由 tick 统一把区域内玩家全部撤离，无需手动确认
            return false;
        }
        String dimensionId = dimensionId(player);
        if (!point.contains(dimensionId, player.getX(), player.getY(), player.getZ())) {
            return false;
        }
        if (!requirementSatisfied(player, raid, point)) {
            return false;
        }
        long now = System.currentTimeMillis();
        Key key = new Key(raid.id(), player.getUUID(), point.id());
        Cell cell = CELLS.computeIfAbsent(key, ignored -> new Cell());
        ExtractTimer.State next = ExtractTimer.advance(cell.state, now,
                point.time().warmupMs(), point.time().stayMs(), true, true);
        cell.state = next;
        cell.inRegion = true;
        cell.requirementOk = true;
        if (next.phase() != ExtractTimer.Phase.DONE) {
            return false;
        }
        ExtractSettlement.Result result = ExtractSettlement.settle(player.getServer(), player, raid, point);
        if (result.success()) {
            CELLS.remove(key);
            sendTo(player);
            return true;
        }
        // 30 期：主动交互结算失败时保留并重置计时（不再删状态静默失败）
        DeltaNexus.LOGGER.warn("[DN] 战局 {}：玩家 {} 主动交互撤离点 {} 结算失败：{}",
                raid.id(), player.getGameProfile().getName(), point.id(), result.reasonKey());
        cell.state = ExtractTimer.advance(null, now, point.time().warmupMs(), point.time().stayMs(),
                cell.inRegion, cell.requirementOk);
        PROBE_REQUESTED.add(raid.id());
        sendTo(player);
        return false;
    }

    /**
     * 标记某撤离点的拉闸需求已满足（W5 拉杆接线调用）。
     *
     * <p>调用后下一次判定节拍会重新评估需求并开始连续停留计时。</p>
     *
     * @param matchId 战局 id
     * @param pointId 撤离点 id
     */
    public static void openLevers(String matchId, String pointId) {
        if (matchId == null || matchId.isBlank() || pointId == null || pointId.isBlank()) {
            return;
        }
        ExtractPoint point = ExtractConfig.byId(pointId);
        if (point != null && point.settlement() == ExtractSettlementMode.ROUND_END
                && isRoundEndExhausted(matchId, point)) {
            return;
        }
        OPEN_LEVERS.computeIfAbsent(matchId, ignored -> ConcurrentHashMap.newKeySet()).add(pointId);
        PROBE_REQUESTED.add(matchId);
    }

    /** 战局结束/强制停止时清掉该局的拉杆需求与点位进度（W14）。 */
    public static void clearLeversForRaid(String matchId) {
        if (matchId == null || matchId.isBlank()) {
            return;
        }
        OPEN_LEVERS.remove(matchId);
        ExtractLeverProgress.clearRaid(matchId);
        ROUND_STATES.keySet().removeIf(key -> key.startsWith(matchId + '\u0000'));
    }

    /** @return 某战局某撤离点的拉闸需求是否已满足。 */
    public static boolean isLeverOpen(String matchId, String pointId) {
        if (matchId == null || pointId == null) {
            return false;
        }
        Set<String> open = OPEN_LEVERS.get(matchId);
        return open != null && open.contains(pointId);
    }

    /**
     * 生成撤离点需求摘要（「语言键|参数…」内联格式）。
     *
     * <p>格式约定（客户端 HUD 按 {@link #SUMMARY_SEPARATOR} 切分）：</p>
     * <ul>
     *   <li>{@code msg.dn.extract.need.none}；</li>
     *   <li>{@code msg.dn.extract.need.levers|<点位组>|<needAll>|<needCount>}；</li>
     *   <li>{@code msg.dn.extract.need.levers.done}；</li>
     *   <li>{@code msg.dn.extract.need.items|<物品id>=<数量>|<物品id>=<数量>…}；</li>
     *   <li>{@code msg.dn.extract.need.currency|<金额>}。</li>
     * </ul>
     *
     * @param player 玩家（可为 null，用于查拉闸/货币状态）
     * @param point  撤离点（null 返回 {@link #LANG_NEED_NONE}）
     * @return 需求摘要（永不 null/空）
     */
    public static String requirementSummary(ServerPlayer player, ExtractPoint point) {
        if (point == null) {
            return LANG_NEED_NONE;
        }
        ExtractRequirement requirement = point.requirement();
        if (requirement == null) {
            return LANG_NEED_NONE;
        }
        String matchId = "";
        if (player != null) {
            matchId = MatchManager.byPlayer(player.getUUID()).map(MatchInstance::id).orElse("");
        }
        switch (requirement.mode()) {
            case NONE -> {
                return LANG_NEED_NONE;
            }
            case LEVER -> {
                if (!matchId.isEmpty() && isLeverOpen(matchId, point.id())) {
                    return LANG_NEED_LEVERS_DONE;
                }
                ExtractRequirement.Levers levers = requirement.levers();
                // B5：自带坐标优先，摘要改用「本撤离点 N 个点位」的文案；老配置仍显示点位组。
                if (levers != null && levers.hasOwnPoints()) {
                    return LANG_NEED_LEVERS_POINTS
                            + SUMMARY_SEPARATOR + levers.enabledPointCount()
                            + SUMMARY_SEPARATOR + levers.needAll()
                            + SUMMARY_SEPARATOR + levers.needCount();
                }
                return LANG_NEED_LEVERS
                        + SUMMARY_SEPARATOR + (levers == null ? "" : levers.pointGroup())
                        + SUMMARY_SEPARATOR + (levers != null && levers.needAll())
                        + SUMMARY_SEPARATOR + (levers == null ? 0 : levers.needCount());
            }
            case ITEM -> {
                StringBuilder builder = new StringBuilder(LANG_NEED_ITEMS);
                ExtractRequirement.Items items = requirement.items();
                if (items != null) {
                    for (ExtractRequirement.Entry entry : items.entries()) {
                        if (entry == null) {
                            continue;
                        }
                        builder.append(SUMMARY_SEPARATOR).append(entry.item()).append('=').append(entry.count());
                    }
                }
                return builder.toString();
            }
            case CURRENCY -> {
                ExtractRequirement.Currency currency = requirement.currency();
                return LANG_NEED_CURRENCY + SUMMARY_SEPARATOR + (currency == null ? 0L : currency.amount());
            }
            default -> {
                return LANG_NEED_NONE;
            }
        }
    }

    // ------------------------------------------------------------------
    // round_end 模式：拉闸后共享倒计时，时间到后区域内所有玩家全部撤离
    // ------------------------------------------------------------------

    private static String roundKey(String matchId, String pointId) {
        return matchId + '\u0000' + pointId;
    }

    private static RoundState roundState(RaidMatchInstance raid, ExtractPoint point) {
        return ROUND_STATES.computeIfAbsent(roundKey(raid.id(), point.id()), ignored -> new RoundState());
    }

    private static boolean isRoundEndExhausted(String matchId, ExtractPoint point) {
        if (point == null || point.maxOpens() <= 0) {
            return false;
        }
        RoundState state = ROUND_STATES.get(roundKey(matchId, point.id()));
        return state != null && state.opensUsed >= point.maxOpens();
    }

    private static boolean roundEndLeverOpen(RaidMatchInstance raid, ExtractPoint point) {
        ExtractRequirement requirement = point.requirement();
        return requirement != null && requirement.mode() == ExtractRequirement.Mode.LEVER
                && isLeverOpen(raid.id(), point.id());
    }

    private static ExtractTimer.State roundEndState(RaidMatchInstance raid, ExtractPoint point, long nowMs) {
        RoundState state = ROUND_STATES.get(roundKey(raid.id(), point.id()));
        if (state != null && state.deadlineMs > 0L) {
            return new ExtractTimer.State(ExtractTimer.Phase.COUNTING, state.startMs, state.startMs);
        }
        if (roundEndLeverOpen(raid, point) && !isRoundEndExhausted(raid.id(), point)) {
            // 倒计时将在下一 tick 的 tickRoundEnd 里开启
            return new ExtractTimer.State(ExtractTimer.Phase.COUNTING, nowMs, nowMs);
        }
        return new ExtractTimer.State(ExtractTimer.Phase.WAITING_REQUIREMENT, nowMs, 0L);
    }

    private static void tickRoundEnd(MinecraftServer server, RaidMatchInstance raid, long nowMs,
                                     List<ServerPlayer> online, Set<UUID> phaseChanged) {
        for (String pointRef : raid.availableExtracts()) {
            ExtractPoint point = ExtractConfig.byId(pointRef);
            if (point == null || !point.enabled() || point.settlement() != ExtractSettlementMode.ROUND_END) {
                continue;
            }
            RoundState state = roundState(raid, point);
            if (state.deadlineMs <= 0L) {
                if (roundEndLeverOpen(raid, point) && !isRoundEndExhausted(raid.id(), point)) {
                    state.startMs = nowMs;
                    state.deadlineMs = nowMs + point.time().roundMs();
                    for (ServerPlayer player : online) {
                        if (raid.playersView().containsKey(player.getUUID())) {
                            phaseChanged.add(player.getUUID());
                        }
                    }
                }
                continue;
            }
            if (nowMs < state.deadlineMs) {
                continue;
            }
            // 时间到：一次性把区域内所有可用玩家全部撤离，然后重置拉闸、允许下一次拉闸
            state.deadlineMs = 0L;
            state.startMs = 0L;
            state.opensUsed++;
            Set<String> open = OPEN_LEVERS.get(raid.id());
            if (open != null) {
                open.remove(point.id());
                if (open.isEmpty()) {
                    OPEN_LEVERS.remove(raid.id(), open);
                }
            }
            ExtractLeverProgress.clearPoint(raid.id(), point.id());
            List<ServerPlayer> toEvacuate = new ArrayList<>();
            for (ServerPlayer player : online) {
                if (!raid.playersView().containsKey(player.getUUID())) {
                    continue;
                }
                if (!raid.allowedExtractsFor(raid.teamIdOf(player.getUUID())).contains(point.id())) {
                    continue;
                }
                if (!point.contains(dimensionId(player), player.getX(), player.getY(), player.getZ())) {
                    continue;
                }
                toEvacuate.add(player);
            }
            for (ServerPlayer player : toEvacuate) {
                ExtractSettlement.Result result = ExtractSettlement.settle(server, player, raid, point);
                if (result.success()) {
                    sendTo(player);
                    phaseChanged.add(player.getUUID());
                } else {
                    // 30 期：失败不当作已撤离——不能让客户端以为人走了而服务端还留着
                    DeltaNexus.LOGGER.warn("[DN] 战局 {}：round_end 批量撤离时玩家 {} 结算失败：{}",
                            raid.id(), player.getGameProfile().getName(), result.reasonKey());
                }
            }
            PROBE_REQUESTED.add(raid.id());
        }
    }

    /**
     * 清掉某玩家全部撤离点追踪（玩家退出/死亡移除时调用，避免状态表残留）。
     *
     * @param playerId 玩家 UUID
     */
    public static void clearPlayer(UUID playerId) {
        if (playerId == null) {
            return;
        }
        CELLS.keySet().removeIf(key -> key.playerId().equals(playerId));
        LAST_SENT_SIZE.remove(playerId);
    }

    /**
     * 全量失效：清空追踪表并请求下一次判定节拍重新判定（配置热重载 / 战局重置后调用）。
     */
    public static void invalidateAll() {
        CELLS.clear();
        OPEN_LEVERS.clear();
        ROUND_STATES.clear();
        ExtractLeverProgress.clearAll();
        probeAll = true;
        PROBE_REQUESTED.clear();
    }

    /** 清空全部运行时状态（GameTest 用）。 */
    public static void clearForTests() {
        CELLS.clear();
        OPEN_LEVERS.clear();
        ROUND_STATES.clear();
        ExtractLeverProgress.clearAll();
        LAST_SENT_SIZE.clear();
        tickCounter = 0L;
        probeAll = false;
        PROBE_REQUESTED.clear();
    }

    /** @return 当前追踪的「玩家 × 撤离点」数量（测试/诊断用）。 */
    public static int trackedCount() {
        return CELLS.size();
    }

    /**
     * 判断玩家当前是否满足某撤离点的前置需求。
     *
     * <p>LEVER 模式的判定依赖 {@link #openLevers(String, String)} 的标记；
     * ITEM 模式按背包计数；CURRENCY 模式按货币余额。</p>
     */
    /**
     * 对外暴露的前置需求判定（30 期：{@link ExtractSettlement#settle} 需要独立复检，
     * 不能只信调用方上一 tick 的结论）。
     *
     * @param player 玩家
     * @param raid   所在战局
     * @param point  撤离点
     * @return 需求是否已满足（任一侧为 null 返回 false）
     */
    public static boolean requirementMet(ServerPlayer player, RaidMatchInstance raid, ExtractPoint point) {
        if (player == null || raid == null || point == null) {
            return false;
        }
        return requirementSatisfied(player, raid, point);
    }

    private static boolean requirementSatisfied(ServerPlayer player, RaidMatchInstance raid, ExtractPoint point) {
        ExtractRequirement requirement = point.requirement();
        if (requirement == null) {
            return true;
        }
        switch (requirement.mode()) {
            case NONE -> {
                return true;
            }
            case LEVER -> {
                return isLeverOpen(raid.id(), point.id());
            }
            case ITEM -> {
                ExtractRequirement.Items items = requirement.items();
                if (items == null) {
                    return true;
                }
                return ExtractRequirementChecker.items(
                        RaidInventoryService.inventoryCounts(player), items.entries());
            }
            case CURRENCY -> {
                ExtractRequirement.Currency currency = requirement.currency();
                if (currency == null) {
                    return true;
                }
                return ExtractRequirementChecker.currency(
                        CurrencyManager.getBalance(player), currency.amount());
            }
            default -> {
                return false;
            }
        }
    }

    private static String dimensionId(ServerPlayer player) {
        return player.level().dimension().location().toString();
    }

    /**
     * 单个撤离点在某玩家客户端上的显示状态（协议 {S2CExtractionStatesPacket.Entry} 的服务端来源）。
     *
     * <p>B8-4：{@code centerX/Y/Z} + {@code dimension} 供 HUD 算距离与方向箭头。</p>
     *
     * <p>B11（用户 m08885 第 6 条）：新增 {@code shape} / {@code usable} / {@code g0..g5}，
     * 让客户端能在世界里画出撤离范围（box 画边框、cylinder 在地面画圆）并按条件满足与否
     * 着色（绿 = 现在就能撤，白 = 还不能）。几何分量按形状解释：</p>
     * <ul>
     *   <li>{@code box} → {@code g0..g5} = minX / minY / minZ / maxX / maxY / maxZ</li>
     *   <li>{@code cylinder} → {@code g0..g4} = x / y / z / radius / height，{@code g5} = 0</li>
     * </ul>
     *
     * <p>{@code usable} 是<b>条件</b>判定（拉闸是否开、物品是否齐、货币是否够），
     * 与玩家站在哪里无关——用户 m09194 明确「条件满足 = 绿」。</p>
     */
    public record ExtractStateView(String pointId,
                                   String displayNameKey,
                                   int phaseOrdinal,
                                   String requirementSummary,
                                   int secondsRemaining,
                                   double centerX,
                                   double centerY,
                                   double centerZ,
                                   String dimension,
                                   String shape,
                                   boolean usable,
                                   double g0,
                                   double g1,
                                   double g2,
                                   double g3,
                                   double g4,
                                   double g5,
                                   List<ExtractLeverService.LeverTarget> levers) {
    }

    /**
     * 撤离点范围的中心点（HUD 距离/方向用）。
     *
     * <p>box 取 AABB 六轴中点，cylinder 取圆心 + 高度一半；形状缺失时回落原点（HUD 会显示
     * 距离但方向无意义——总比整块不显示好，而且这种配置本身就是坏的）。</p>
     *
     * @param point 撤离点（null 返回原点）
     * @return {@code {x, y, z}} 三元数组
     */
    public static double[] centerOf(ExtractPoint point) {
        if (point == null) {
            return new double[]{0.0D, 0.0D, 0.0D};
        }
        ExtractPoint.Box box = point.box();
        if (point.shape() == ExtractShape.BOX && box != null) {
            return new double[]{
                    (box.minX() + box.maxX()) / 2.0D,
                    (box.minY() + box.maxY()) / 2.0D,
                    (box.minZ() + box.maxZ()) / 2.0D};
        }
        ExtractPoint.Cylinder cylinder = point.cylinder();
        if (point.shape() == ExtractShape.CYLINDER && cylinder != null) {
            return new double[]{
                    cylinder.x(),
                    cylinder.y() + cylinder.height() / 2.0D,
                    cylinder.z()};
        }
        return new double[]{0.0D, 0.0D, 0.0D};
    }

    /**
     * 撤离点范围的几何分量（B11 第 6 条：客户端画范围用）。
     *
     * <p>形状与分量一一对应，见 {@link ExtractStateView} 的 javadoc。形状缺失或几何非法时
     * 返回六个 0——客户端 {@code hasGeometry()} 会判 false，于是不画（画一个 0 体积的框没有意义）。</p>
     *
     * @param point 撤离点（null 返回全 0）
     * @return {@code {g0, g1, g2, g3, g4, g5}}
     */
    public static double[] geometryOf(ExtractPoint point) {
        if (point == null) {
            return new double[6];
        }
        ExtractPoint.Box box = point.box();
        if (point.shape() == ExtractShape.BOX && box != null) {
            return new double[]{box.minX(), box.minY(), box.minZ(),
                    box.maxX(), box.maxY(), box.maxZ()};
        }
        ExtractPoint.Cylinder cylinder = point.cylinder();
        if (point.shape() == ExtractShape.CYLINDER && cylinder != null) {
            return new double[]{cylinder.x(), cylinder.y(), cylinder.z(),
                    cylinder.radius(), cylinder.height(), 0.0D};
        }
        return new double[6];
    }
}
