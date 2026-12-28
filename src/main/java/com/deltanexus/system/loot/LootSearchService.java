package com.deltanexus.system.loot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.container.LootContainerMenu;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldRuleService;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * 战利品容器「开箱逐格揭开」服务（W21 重写，PhatLoots 式手感）。
 *
 * <p><b>用户 m05417 原话</b>「搜刮我不是要这种，要和插件的效果一样」——把旧的
 * 「长按 0.1 秒 + 进度条 + 搜到即入包」整套换成插件的手感：</p>
 * <ol>
 *   <li><b>开箱整表掷一次</b>：{@link LootService#prepareForContainer} 一次性算出所有战利品，
 *       切成「每格一份」；</li>
 *   <li><b>全铺占位物品</b>：还没揭开的格子先填 {@code deltanexus:loot_search_item}
 *       （拿不走，见 {@link LootContainerMenu} 的 {@code mayPickup}）；</li>
 *   <li><b>到点自动换真物品</b>：{@link #tick(long)} 按每格时长逐个把占位换成真物品并播音效，
 *       玩家全程只看着，<b>没有长按、没有进度条</b>；</li>
 *   <li><b>真物品留在槽里</b>：{@link LootContainerMenu} 的容器是真实内容源，玩家自己拿；</li>
 *   <li><b>单格时长按物品所属类</b>：{@link com.deltanexus.system.grid.GridClassConfig#searchSecondsOf}
 *       （{@code grid_classes.json} 的 {@code search_seconds}），越稀有摸得越久；</li>
 *   <li><b>关箱子暂停、重开续上</b>：{@link #pause} 保进度（对应插件 {@code pauseAnimation}），
 *       重开时 {@link #beginLoot} 从 {@link #PAUSED} 取出会话接着走。</li>
 * </ol>
 *
 * <p><b>搜空与冷却</b>：全部格子揭开且表配了 {@code reset_seconds} 时进入冷却并提示
 * （沿用 W19 的冷却链路，用户 m01413 第 5 条）。冷却只存内存。</p>
 *
 * <p><b>线程模型</b>：全部方法在服务端主线程调用（{@code DeltaNexus#onServerTick} 驱动
 * {@link #tick}）；内部 Map 用并发容器兜底。</p>
 */
public final class LootSearchService {

    /** 允许打开/搜刮的最大距离平方（6 格 → 36）。 */
    public static final double MAX_DISTANCE_SQ = 36.0D;

    /** 每多少 tick 回收一次闲置容器登记（600 tick = 30 秒）。 */
    private static final long PRUNE_INTERVAL_TICKS = 600L;

    /** 登记表比「有记录的容器」多出多少条才真的回收（小服不做无意义遍历）。 */
    private static final int PRUNE_SLACK = 256;

    /** 玩家 UUID → 正在开着的容器会话。 */
    private static final Map<UUID, LootSearchSession> SESSIONS = new ConcurrentHashMap<>();

    /**
     * 「containerId|playerId」→ 关箱子时暂停的会话（重开续上，对应插件 {@code pauseAnimation}）。
     *
     * <p>进度只存内存：服务器重启后容器回到「未搜过」状态，与冷却语义一致。</p>
     */
    private static final Map<String, LootSearchSession> PAUSED = new ConcurrentHashMap<>();

    /** 玩家 UUID → 在线玩家引用（写回容器 / 播音效用）。 */
    private static final Map<UUID, ServerPlayer> PLAYERS = new ConcurrentHashMap<>();

    /**
     * 「containerId|playerId」→ 关箱子时容器里剩下的物品（W22，用户 m06308）。
     *
     * <p>用户原话：「容器被搜索过了也要可以打开」「别人打开过的我再打开不会跳过（即每一个独立
     * 搜索进度）」。旧实现里搜完的容器再打开是<b>一片空</b>，玩家看不到自己没拿走的东西。</p>
     *
     * <p>快照<b>按玩家分键</b>：每个玩家各自一份，互不影响；占位物品不入快照（它不是真战利品）。
     * 与其它进度表一样只存内存，服务器重启后容器回到「未搜过」。</p>
     */
    private static final Map<String, List<ItemStack>> LEFTOVERS = new ConcurrentHashMap<>();

    /** 容器 UUID → 世界坐标（距离校验用；打开容器时登记）。 */
    private static final Map<UUID, double[]> CONTAINER_POSITIONS = new ConcurrentHashMap<>();

    /** 「containerId|playerId」→ 已揭示槽位（幂等去重：同一格只发一次奖）。 */
    private static final Map<String, Set<Integer>> SEARCHED = new ConcurrentHashMap<>();

    /** 打开中的菜单实例 → 稳定容器 UUID。 */
    private static final Map<AbstractContainerMenu, UUID> MENU_IDS =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** 容器 UUID → 绑定的战利品表 id。 */
    private static final Map<UUID, String> CONTAINER_TABLES = new ConcurrentHashMap<>();

    /**
     * 方块坐标 + 维度 → 稳定容器 UUID（同一方块重复打开时复用同一个 UUID，
     * 保证「已搜过格位」在重开容器后仍然幂等）。
     *
     * <p>键必须带维度（用户 m04977：跨维度同坐标曾共用同一个 UUID，导致在一个维度
     * reset 会把另一个维度的记录一起清掉）。</p>
     */
    private static final Map<PositionKey, UUID> POSITION_IDS = new ConcurrentHashMap<>();

    /**
     * 容器定位键：维度 + 方块坐标。
     *
     * <p>用 record 而不是拼字符串：{@code /dn loot reset} 的「按维度」「按双角盒」两种形态
     * 都要反查这张表，结构化键可以直接比较，不必解析字符串。</p>
     */
    private record PositionKey(ResourceLocation dimension, BlockPos pos) {
    }

    /**
     * 冷却键 → 冷却结束时刻（{@link System#currentTimeMillis()}）。
     *
     * <p>W19 用户 m01413 第 5 条「像插件一样来个冷却间隔与提示」：表配了
     * {@code reset_seconds} 时，容器被<b>搜空</b>后进入冷却；冷却结束自动清掉该容器的
     * 「已搜格」，同一容器可以再搜一遍。</p>
     */
    private static final Map<String, Long> COOLDOWN_UNTIL = new ConcurrentHashMap<>();

    /** tick 计数（诊断用）。 */
    private static final AtomicLong TICK_COUNTER = new AtomicLong();

    /**
     * 战局 id → 本局内打开过的容器 UUID（{@link #resetForRaid} 开局 / 终局整批清理用）。
     *
     * <p>多实例空维度里，容器坐标会随战局格子平移；按「战局 id」记一份打开过的容器，
     * 就能在开局与终局两处都无条件清掉本局记录，不依赖能不能算出实际坐标范围。</p>
     */
    private static final Map<String, Set<UUID>> RAID_CONTAINERS = new ConcurrentHashMap<>();

    /**
     * 「每局一次」表（{@code reset_mode = match}）里搜空的容器键。
     *
     * <p>搜空后写进这里，直到 {@link #resetForRaid} / {@link #clearContainerRecords} 清掉之前
     * 不再允许重新掷表；玩家重开只能看到上次没拿走的剩货（{@link #LEFTOVERS}）。</p>
     */
    private static final Set<String> MATCH_LOCKED = ConcurrentHashMap.newKeySet();

    private LootSearchService() {
    }

    // ------------------------------------------------------------------ 开箱：掷一次 → 铺占位

    /**
     * 打开战利品容器后调用：掷一次表、把结果铺进容器、排定逐格揭示时序。
     *
     * <p>四种情形（W22 用户 m06308 调整后）：</p>
     * <ul>
     *   <li><b>冷却中</b> → 只提示，容器留空（玩家看到的是「等冷却」）；</li>
     *   <li><b>关过箱子还没揭完</b> → 从 {@link #PAUSED} 取出会话续上：已揭示的格放回
     *       <b>玩家自己没拿走的那份</b>（{@link #LEFTOVERS}），其余放占位；</li>
     *   <li><b>这个容器该玩家已经搜完</b> → <b>仍然能打开，并且看得到自己没拿走的东西</b>
     *       （旧实现是一片空，用户明确要求改）；不会重掷、不会刷取；</li>
     *   <li>以上都不是 → 新掷一次。</li>
     * </ul>
     *
     * <p><b>为什么重开不会跳过搜索</b>：暂停期间时间不推进（{@link LootSearchSession#pause}），
     * 重开时 {@link LootSearchSession#resume} 从当前时刻<b>重新排定剩余格</b>，所以「打开立刻
     * 关闭再打开」拿不到任何额外进度；而「已揭示格」的内容来自 {@link #LEFTOVERS} 快照，
     * 玩家拿走的不会凭空长回来。</p>
     *
     * @param player  玩家
     * @param pos     方块坐标
     * @param tableId 绑定的战利品表 id（null / 空白 = 只揭开、不发放）
     * @param nowMs   当前时间戳
     * @return 是否真的开始了（false = 冷却中 / 参数非法 / 没打开战利品菜单）
     */
    public static boolean beginLoot(ServerPlayer player, BlockPos pos, String tableId, long nowMs) {
        if (player == null || pos == null) {
            return false;
        }
        UUID containerId = containerIdOf(player, pos);
        if (containerId == null) {
            return false;
        }
        registerContainer(containerId, pos);
        registerTableId(containerId, tableId);
        registerMatchContainer(player.getUUID(), containerId);
        UUID playerId = player.getUUID();
        String key = stateKey(containerId, playerId);
        LootContainerMenu menu = menuOf(player);
        if (menu == null) {
            DeltaNexus.LOGGER.debug("[DN][战利品] 玩家 {} 当前菜单不是战利品容器，跳过开箱揭格",
                    player.getGameProfile().getName());
            return false;
        }
        // 冷却中：界面照常打开（用户 m07644「搜空了也要可以打开」），但里面没有可搜的东西。
        // 有剩货 → 继续往下走，把玩家自己没拿走的东西摆回去（用户 m07096）。
        long cooling = cooldownRemainingMs(containerId, playerId, tableId, nowMs);
        if (cooling > 0L) {
            announceCooldown(player, cooling);
            if (!hasLeftovers(containerId, playerId)) {
                // 不掷表、不铺占位：容器保持空的，玩家看到的是「空箱子 + 冷却提示」
                return false;
            }
        }
        // 每局一次：本局内搜空过 → 不再掷表；有剩货就摆回剩货（玩家可以回来拿东西）
        LootTable boundTable = tableId == null || tableId.isBlank() ? null : LootConfig.table(tableId);
        if (boundTable != null && boundTable.matchOnce() && MATCH_LOCKED.contains(key)) {
            if (!hasLeftovers(containerId, playerId)) {
                announceMatchEmpty(player);
                return false;
            }
        }
        // 关过箱子：续上未完成的会话（对应插件 resumeAnimation）
        LootSearchSession paused = PAUSED.remove(key);
        List<ItemStack> leftovers = LEFTOVERS.remove(key);
        if (paused != null && !paused.cancelled() && !paused.allRevealed()) {
            paused.resume(nowMs);
            restoreContainer(menu, paused, leftovers);
            SESSIONS.put(playerId, paused);
            PLAYERS.put(playerId, player);
            return true;
        }
        // 该玩家已经搜过这个容器：仍可打开，摆回「自己没拿走的东西」（W22 用户 m06308）
        Set<Integer> searched = SEARCHED.get(key);
        if (searched != null && !searched.isEmpty()) {
            restoreLeftovers(menu, leftovers);
            LEFTOVERS.put(key, snapshotOf(menu.container(), menu.container().getContainerSize()));
            return true;
        }
        LootService.PreparedLoot prepared = LootService.prepareForContainer(player, tableId,
                menu.container().getContainerSize());
        LootSearchSession session = new LootSearchSession(playerId, containerId,
                menu.container().getContainerSize(), prepared.contents(),
                slotSeconds(prepared.contents()), tableId, nowMs);
        fillContainer(menu, session);
        SESSIONS.put(playerId, session);
        PLAYERS.put(playerId, player);
        return true;
    }

    /**
     * 每格揭示时长：按物品所属「类」取值（{@code grid_classes.json} 的 {@code search_seconds}）。
     *
     * @param contents 每格一份的物品清单
     * @return 与 contents 等长的秒数数组
     */
    private static double[] slotSeconds(List<ItemStack> contents) {
        int size = contents == null ? 0 : contents.size();
        double[] out = new double[size];
        for (int i = 0; i < size; i++) {
            ItemStack stack = contents.get(i);
            out[i] = stack == null || stack.isEmpty()
                    ? com.deltanexus.system.grid.GridClassConfig.searchDefaultSeconds()
                    : com.deltanexus.system.grid.GridClassConfig.searchSecondsOf(stack);
        }
        return out;
    }

    /**
     * 把会话内容铺进容器：已揭示的格放真物品，未揭示的格放占位物品（拿不走）。
     *
     * @param menu    战利品菜单
     * @param session 会话
     */
    private static void fillContainer(LootContainerMenu menu, LootSearchSession session) {
        Container container = menu.container();
        int size = Math.min(container.getContainerSize(), session.slotCount());
        for (int slot = 0; slot < size; slot++) {
            ItemStack real = session.contentsAt(slot);
            if (real.isEmpty()) {
                container.setItem(slot, ItemStack.EMPTY);
            } else if (session.isRevealed(slot)) {
                container.setItem(slot, real.copy());
            } else {
                container.setItem(slot, LootItems.searchPlaceholder());
            }
        }
    }

    /**
     * 续上未揭完的会话时铺容器：<b>已揭示的格取 {@code leftovers} 快照</b>（玩家自己没拿走的那份），
     * 未揭示且有内容的格放占位。
     *
     * <p>为什么不能直接拿 {@link LootSearchSession#contentsAt} 铺已揭示格：玩家可能已经把其中
     * 一部分拿走了，重开再把它们摆回去就是<b>凭空复制</b>。</p>
     *
     * @param menu      战利品菜单
     * @param session   会话
     * @param leftovers 关箱子时容器里真实剩余（null → 按会话内容铺，仅用于「从未关过箱子」的兜底）
     */
    private static void restoreContainer(LootContainerMenu menu, LootSearchSession session,
                                         List<ItemStack> leftovers) {
        Container container = menu.container();
        int size = Math.min(container.getContainerSize(), session.slotCount());
        for (int slot = 0; slot < size; slot++) {
            ItemStack real = session.contentsAt(slot);
            if (real.isEmpty()) {
                container.setItem(slot, ItemStack.EMPTY);
            } else if (session.isRevealed(slot)) {
                ItemStack kept = leftovers == null ? real : at(leftovers, slot);
                container.setItem(slot, kept.isEmpty() ? ItemStack.EMPTY : kept.copy());
            } else {
                container.setItem(slot, LootItems.searchPlaceholder());
            }
        }
    }

    /**
     * 铺「已搜完、但还有没拿走的东西」的容器（W22 用户 m06308）。
     *
     * @param menu      战利品菜单
     * @param leftovers 关箱子时容器里真实剩余（null → 全空）
     */
    private static void restoreLeftovers(LootContainerMenu menu, List<ItemStack> leftovers) {
        Container container = menu.container();
        int size = container.getContainerSize();
        for (int slot = 0; slot < size; slot++) {
            ItemStack kept = at(leftovers, slot);
            container.setItem(slot, kept.isEmpty() ? ItemStack.EMPTY : kept.copy());
        }
    }

    /**
     * 快照容器当前的真实内容（跳过占位物品）。
     *
     * @param container 容器
     * @param size      槽位数
     * @return 每格一份的不可变快照（长度 = size）
     */
    private static List<ItemStack> snapshotOf(Container container, int size) {
        List<ItemStack> out = new ArrayList<>(Math.max(0, size));
        for (int slot = 0; slot < size; slot++) {
            ItemStack stack = container == null ? ItemStack.EMPTY : container.getItem(slot);
            if (stack.isEmpty() || LootContainerMenu.LootSlot.isPlaceholder(stack)) {
                out.add(ItemStack.EMPTY);
            } else {
                out.add(stack.copy());
            }
        }
        return List.copyOf(out);
    }

    /** 安全取快照某格（越界 / null → {@link ItemStack#EMPTY}）。 */
    private static ItemStack at(List<ItemStack> list, int slot) {
        if (list == null || slot < 0 || slot >= list.size()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = list.get(slot);
        return stack == null ? ItemStack.EMPTY : stack;
    }

    /**
     * 取玩家当前打开的战利品菜单。
     *
     * @param player 玩家
     * @return 菜单；当前菜单不是战利品容器返回 null
     */
    private static LootContainerMenu menuOf(ServerPlayer player) {
        if (player == null) {
            return null;
        }
        AbstractContainerMenu menu = player.containerMenu;
        return menu instanceof LootContainerMenu lootMenu ? lootMenu : null;
    }

    // ------------------------------------------------------------------ 暂停 / 取消

    /**
     * 关箱子：暂停揭示但保留进度（对应插件 {@code pauseAnimation}）。
     *
     * <p>W22（用户 m06308）：同时<b>快照容器里剩下的真实物品</b>，重开时按这份快照摆回去——
     * 玩家已经拿走的不会长回来，没拿走的还在原位。</p>
     *
     * <p>即使该玩家已经搜完（没有活跃会话，只是回来拿东西），也要更新快照，否则拿走的物品
     * 会在下次打开时凭空长回来。</p>
     *
     * @param player 玩家
     * @return 是否确实暂停了一个进行中的会话
     */
    public static boolean pause(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        UUID playerId = player.getUUID();
        LootSearchSession session = SESSIONS.remove(playerId);
        PLAYERS.remove(playerId);
        LootContainerMenu menu = menuOf(player);
        if (session == null) {
            // 已搜完、只是回来拿东西：把「拿走后剩下什么」记下来
            UUID containerId = menu == null ? null : containerIdOf(player, null);
            if (containerId != null) {
                String key = stateKey(containerId, playerId);
                Set<Integer> searched = SEARCHED.get(key);
                if (searched != null && !searched.isEmpty()) {
                    LEFTOVERS.put(key,
                            snapshotOf(menu.container(), menu.container().getContainerSize()));
                }
            }
            return false;
        }
        session.pause(System.currentTimeMillis());
        String key = stateKey(session.containerId(), playerId);
        PAUSED.put(key, session);
        // 容器内容此刻就是「这一局剩下的东西」：占位跳过，真物品快照留着重开摆回
        if (menu != null) {
            LEFTOVERS.put(key, snapshotOf(menu.container(), menu.container().getContainerSize()));
        }
        return true;
    }

    /**
     * 彻底取消玩家会话（管理员重置 / 玩家离开 / 断线）：不保留进度。
     *
     * @param player 玩家
     * @return 是否确实取消了一个会话
     */
    public static boolean cancel(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        UUID playerId = player.getUUID();
        LootSearchSession session = SESSIONS.remove(playerId);
        PLAYERS.remove(playerId);
        String suffix = '|' + playerId.toString();
        // 共享表（global=true）的暂停键只有容器 UUID，按会话归属精确清；非共享按 playerId 后缀清
        PAUSED.entrySet().removeIf(entry -> entry.getKey().endsWith(suffix)
                || playerId.equals(entry.getValue().playerId()));
        LEFTOVERS.keySet().removeIf(key -> key.endsWith(suffix));
        if (session == null) {
            return false;
        }
        session.cancel();
        return true;
    }

    // ------------------------------------------------------------------ tick：到点换真物品

    /**
     * 服务端 tick 驱动（由 {@code DeltaNexus#onServerTick} 每 tick 调一次）。
     *
     * <p>对每个进行中的会话：到点的格子把占位换成真物品、播一声拾取音效、记「已搜」；
     * 全部揭完后按表的 {@code reset_seconds} 进入冷却。</p>
     *
     * @param nowMs 当前时间戳
     */
    public static void tick(long nowMs) {
        TICK_COUNTER.incrementAndGet();
        if (TICK_COUNTER.get() % PRUNE_INTERVAL_TICKS == 0L) {
            pruneIdleContainers();
        }
        // 30 期性能：直接遍历 entrySet（ConcurrentHashMap 迭代安全，不再每 tick 拷贝 key 集）。
        for (Map.Entry<UUID, LootSearchSession> entry : SESSIONS.entrySet()) {
            UUID playerId = entry.getKey();
            LootSearchSession session = entry.getValue();
            if (session == null) {
                continue;
            }
            ServerPlayer player = PLAYERS.get(playerId);
            if (player == null || player.isRemoved()) {
                SESSIONS.remove(playerId);
                PLAYERS.remove(playerId);
                continue;
            }
            LootContainerMenu menu = menuOf(player);
            UUID current = menu == null ? null : containerIdOf(player, null);
            if (current == null || !current.equals(session.containerId())) {
                // 菜单已换（玩家关了箱子或开了别的界面）：暂停保进度
                pause(player);
                continue;
            }
            revealDue(player, session, menu, nowMs);
            if (session.allRevealed()) {
                finish(player, session, nowMs);
            }
        }
    }

    /**
     * 把到点的格子逐个换成真物品。
     *
     * @param player  玩家
     * @param session 会话
     * @param menu    战利品菜单
     * @param nowMs   当前时间戳
     * @return 本次揭开的格数
     */
    private static int revealDue(ServerPlayer player, LootSearchSession session,
                                 LootContainerMenu menu, long nowMs) {
        Container container = menu.container();
        int revealed = 0;
        for (int guard = 0; guard < session.slotCount(); guard++) {
            int slot = session.nextDueSlot(nowMs);
            if (slot == LootSearchSession.NO_SLOT) {
                break;
            }
            ItemStack real = session.contentsAt(slot);
            if (!session.revealSlot(slot)) {
                break;
            }
            if (slot < container.getContainerSize()) {
                container.setItem(slot, real.copy());
            }
            markSearched(session.containerId(), player.getUUID(), slot);
            revealed++;
        }
        if (revealed > 0) {
            // 30 期性能：同一 tick 揭开的格子合并成一次同步 + 一声音效（原先逐格各发包各播音）。
            menu.broadcastChanges();
            playRevealSound(player);
        }
        return revealed;
    }

    /**
     * 全部揭开：按表的 {@code reset_seconds} 进冷却，并移除会话。
     *
     * <p>W22（用户 m06308）：揭完不代表结束——玩家可能还没拿走东西。这里把容器里剩下的
     * 真实物品快照进 {@link #LEFTOVERS}，重开时按快照摆回；有 {@code reset_seconds} 的表
     * 仍然进冷却（冷却到点由 {@link #expireCooldown} 一并清掉快照）。</p>
     *
     * @param player  玩家
     * @param session 会话
     * @param nowMs   当前时间戳
     */
    private static void finish(ServerPlayer player, LootSearchSession session, long nowMs) {
        String tableId = session.tableId();
        LootTable table = tableId == null ? null : LootConfig.table(tableId);
        UUID playerId = player.getUUID();
        String key = stateKey(session.containerId(), playerId);
        LootContainerMenu menu = menuOf(player);
        if (menu != null) {
            LEFTOVERS.put(key, snapshotOf(menu.container(), menu.container().getContainerSize()));
        }
        if (table != null && table.matchOnce()) {
            // 每局一次：搜空即锁，本局内不再掷表；开局 / 终局由 resetForRaid 解锁
            MATCH_LOCKED.add(key);
        } else if (table != null && table.resets()) {
            startCooldown(session.containerId(), playerId, table.resetSeconds(),
                    table.global(), nowMs);
            announceCooldown(player, table.resetSeconds() * 1000L);
        }
        SESSIONS.remove(playerId);
        PLAYERS.remove(playerId);
    }

    /**
     * 播一声「揭开了」的音效（拾取音，对应插件的 {@code DefaultSearchSound}）。
     *
     * @param player 玩家（无连接对象的假玩家直接跳过）
     */
    private static void playRevealSound(ServerPlayer player) {
        if (player == null || player.connection == null) {
            return;
        }
        try {
            player.playNotifySound(SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5F, 1.0F);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.debug("[DN][战利品] 揭示音效播放失败：{}", e.toString());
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

    /** @return 暂停中的会话数（测试/诊断用）。 */
    public static int pausedCount() {
        return PAUSED.size();
    }

    /**
     * 登记容器坐标（打开容器时调用，用于距离校验）。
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
     * 注销容器坐标（同时清掉该容器的绑定表映射与稳定 UUID）。
     *
     * @param containerId 容器 UUID
     */
    public static void unregisterContainer(UUID containerId) {
        if (containerId != null) {
            CONTAINER_POSITIONS.remove(containerId);
            CONTAINER_TABLES.remove(containerId);
            POSITION_IDS.values().removeIf(id -> containerId.equals(id));
        }
    }

    /**
     * 登记容器绑定的战利品表。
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
     * 从玩家当前打开的容器菜单推导稳定容器 UUID。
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
     * （同一方块重复打开时复用同一 UUID，「已搜过格位」跨重开仍然幂等）。
     *
     * <p><b>坐标优先（W22 用户 m07096 修复）</b>：{@link #POSITION_IDS} 是唯一事实源，
     * {@link #MENU_IDS} 只做「当前菜单 → 刚才那个坐标」的桥。旧实现用
     * {@code MENU_IDS.computeIfAbsent} 兜底，导致<b>右键时</b>（此时
     * {@code player.containerMenu} 还是玩家背包菜单）把背包菜单永久绑到第一个容器的 UUID，
     * 之后打开<b>任何</b>容器都会拿到同一个 UUID —— 于是「A 搜空了进冷却，B 也打不开」。</p>
     *
     * @param player 玩家
     * @param pos    方块坐标（null 时退化为按菜单推导）
     * @return 容器 UUID；没有打开容器返回 null
     */
    public static UUID containerIdOf(ServerPlayer player, BlockPos pos) {
        if (player == null || player.containerMenu == null) {
            return null;
        }
        if (pos == null) {
            return containerIdOf(player);
        }
        PositionKey key = positionKey(player.serverLevel(), pos);
        UUID id = POSITION_IDS.computeIfAbsent(key, p -> UUID.randomUUID());
        // 每次都用「当前坐标」覆盖菜单映射，绝不让背包菜单的旧绑定粘住别的容器
        MENU_IDS.put(player.containerMenu, id);
        return id;
    }

    /**
     * 构造「维度 + 坐标」定位键（{@link #POSITION_IDS} 的键类型）。
     *
     * @param level 方块所在维度（null → 用 {@code minecraft:overworld} 兜底，避免 NPE）
     * @param pos   方块坐标
     * @return 定位键；{@code pos == null} 返回 null
     */
    private static PositionKey positionKey(Level level, BlockPos pos) {
        if (pos == null) {
            return null;
        }
        return new PositionKey(dimensionOf(level), pos.immutable());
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
        Set<Integer> slots = SEARCHED.get(stateKey(containerId, playerId));
        return slots != null && slots.contains(slot);
    }

    /** 标记已搜过（幂等）。 */
    private static void markSearched(UUID containerId, UUID playerId, int slot) {
        SEARCHED.computeIfAbsent(stateKey(containerId, playerId),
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
        Set<Integer> slots = SEARCHED.get(stateKey(containerId, playerId));
        return slots == null ? Collections.emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(slots));
    }

    /**
     * 该玩家在这个容器里是否还有「搜出来但没拿走的东西」。
     *
     * <p>W22 用户 m07096：搜完的容器在冷却期间仍应能打开取货，只是不能重新搜。
     * 判定依据是 {@link #LEFTOVERS} 快照里还有非空格。</p>
     *
     * @param containerId 容器 UUID
     * @param playerId    玩家 UUID
     * @return 还有剩货返回 true
     */
    public static boolean hasLeftovers(UUID containerId, UUID playerId) {
        if (containerId == null || playerId == null) {
            return false;
        }
        List<ItemStack> leftovers = LEFTOVERS.get(stateKey(containerId, playerId));
        if (leftovers == null || leftovers.isEmpty()) {
            return false;
        }
        for (ItemStack stack : leftovers) {
            if (stack != null && !stack.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 该容器当前还剩多少毫秒冷却（{@code 0} = 没有冷却，可以正常搜刮）。
     *
     * <p>语义（用户 m01413 第 5 条，参考 PhatLoots 的 {@code Reset{Days,Hours,...}} 与 {@code Global}）：</p>
     * <ul>
     *   <li>表没配 {@code reset_seconds}（或表不存在）→ 永无冷却，返回 {@code 0}；</li>
     *   <li>容器被<b>搜空</b>时由 {@link #finish} 记账，冷却到点后<b>自动清空</b>该容器的
     *       「已搜格」，同一容器可以再搜一遍；</li>
     *   <li>{@code global=true} → 冷却与已搜格全服共享（先到先得）；
     *       {@code global=false} → 每个玩家各自的冷却与进度。</li>
     * </ul>
     *
     * @param containerId 容器 UUID（null → 0）
     * @param playerId    玩家 UUID（null → 0）
     * @param tableId     容器绑定的表 id（null / 空白 → 0）
     * @param nowMs       当前时间戳
     * @return 剩余冷却毫秒；{@code 0} 表示可搜
     */
    public static long cooldownRemainingMs(UUID containerId, UUID playerId, String tableId,
                                           long nowMs) {
        if (containerId == null || playerId == null) {
            return 0L;
        }
        LootTable table = tableId == null || tableId.isBlank() ? null : LootConfig.table(tableId);
        if (table == null || !table.resets()) {
            return 0L;
        }
        String key = cooldownKey(containerId, playerId, table.global());
        Long until = COOLDOWN_UNTIL.get(key);
        if (until == null) {
            return 0L;
        }
        if (nowMs >= until) {
            // 冷却到点：清掉这个容器的搜刮进度，容器重新装满
            expireCooldown(containerId, playerId, table.global());
            return 0L;
        }
        return until - nowMs;
    }

    /**
     * 让该容器进入冷却（搜空时由 {@link #finish} 调用；也可由管理员指令手动触发）。
     *
     * @param containerId  容器 UUID（null → 忽略）
     * @param playerId     玩家 UUID（null → 忽略）
     * @param resetSeconds 冷却秒数（{@code <= 0} → 忽略）
     * @param global       冷却与已搜格是否全服共享
     * @param nowMs        当前时间戳
     */
    public static void startCooldown(UUID containerId, UUID playerId, long resetSeconds,
                                     boolean global, long nowMs) {
        if (containerId == null || playerId == null || resetSeconds <= 0L) {
            return;
        }
        long capped = Math.min(resetSeconds, LootTable.MAX_RESET_SECONDS);
        COOLDOWN_UNTIL.put(cooldownKey(containerId, playerId, global),
                nowMs + capped * 1000L);
    }

    /**
     * 清掉一个容器的搜刮进度（冷却到点时调用；也供测试与管理员重置使用）。
     *
     * @param containerId 容器 UUID
     * @param playerId    玩家 UUID（{@code global=true} 时被忽略，清全部玩家）
     * @param global      是否清全部玩家
     */
    public static void expireCooldown(UUID containerId, UUID playerId, boolean global) {
        if (containerId == null) {
            return;
        }
        if (global) {
            // 共享表的键是裸容器 UUID（stateKey），旧数据还可能有 containerId|playerId 形态
            String prefix = containerId + "|";
            String bare = containerId.toString();
            COOLDOWN_UNTIL.keySet().removeIf(key -> key.startsWith(prefix) || key.equals(bare));
            SEARCHED.keySet().removeIf(key -> key.startsWith(prefix) || key.equals(bare));
            PAUSED.keySet().removeIf(key -> key.startsWith(prefix) || key.equals(bare));
            LEFTOVERS.keySet().removeIf(key -> key.startsWith(prefix) || key.equals(bare));
            return;
        }
        if (playerId == null) {
            return;
        }
        String key = searchKey(containerId, playerId);
        COOLDOWN_UNTIL.remove(key);
        SEARCHED.remove(key);
        PAUSED.remove(key);
        LEFTOVERS.remove(key);
    }

    /**
     * 冷却键。
     *
     * @param containerId 容器 UUID
     * @param playerId    玩家 UUID
     * @param global      全服共享时只用容器 UUID
     * @return 冷却键
     */
    private static String cooldownKey(UUID containerId, UUID playerId, boolean global) {
        return global ? containerId.toString() : searchKey(containerId, playerId);
    }

    /**
     * 搜刮状态键（已搜格 / 暂停会话 / 剩货 / 每局一次锁共用）。
     *
     * <p>{@code global=true} 的表用裸容器 UUID（全服 / 全队共享一份状态）；
     * 否则用 {@code containerId|playerId}（每人独立）。</p>
     *
     * @param containerId 容器 UUID
     * @param playerId    玩家 UUID
     * @return 状态键
     */
    private static String stateKey(UUID containerId, UUID playerId) {
        return sharedFor(containerId) ? containerId.toString() : searchKey(containerId, playerId);
    }

    /**
     * @param containerId 容器 UUID
     * @return 该容器当前绑定的表是否 {@code global=true}（共享一份搜刮状态）
     */
    private static boolean sharedFor(UUID containerId) {
        if (containerId == null) {
            return false;
        }
        String tableId = CONTAINER_TABLES.get(containerId);
        if (tableId == null) {
            return false;
        }
        LootTable table = LootConfig.table(tableId);
        return table != null && table.global();
    }

    /**
     * 把容器记到玩家当前所在战局的账下（战局开局 / 终局整批清空用）。
     *
     * <p>玩家不在任何战局里（大厅里开箱子）时什么也不记。</p>
     *
     * @param playerId    玩家 UUID
     * @param containerId 容器 UUID
     */
    private static void registerMatchContainer(UUID playerId, UUID containerId) {
        if (playerId == null || containerId == null) {
            return;
        }
        MatchManager.byPlayer(playerId).ifPresent(match ->
                RAID_CONTAINERS.computeIfAbsent(match.id(), id -> ConcurrentHashMap.newKeySet())
                        .add(containerId));
    }

    /**
     * 清空某个战局内打开过的全部容器的搜刮记录（开局 / 终局清场用）。
     *
     * <p>配合 {@code MatchEvents} 在「进入 RUNNING」与「进入 ENDED」两处调用：
     * 一局开始前与本局结束后，本局碰过的容器重新变回「没搜过」，包括
     * {@code reset_mode = match} 的每局一次锁。战局 id 没有记录时返回 0。</p>
     *
     * @param raidId 战局 id
     * @return 清掉的记录条数
     */
    public static int resetForRaid(String raidId) {
        if (raidId == null || raidId.isBlank()) {
            return 0;
        }
        Set<UUID> containers = RAID_CONTAINERS.remove(raidId.trim());
        if (containers == null || containers.isEmpty()) {
            return 0;
        }
        int removed = 0;
        for (UUID containerId : containers) {
            removed += clearContainerRecords(containerId);
        }
        return removed;
    }

    /**
     * 给玩家弹一条「冷却中」提示（{@code msg.dn.loot.search.cooling}）。
     *
     * @param player      玩家（null → 忽略）
     * @param remainingMs 剩余冷却毫秒
     */
    public static void announceCooldown(ServerPlayer player, long remainingMs) {
        if (player == null || remainingMs <= 0L) {
            return;
        }
        // 假玩家（GameTest）没有连接对象，displayClientMessage 会在发包时 NPE；
        // 与 PacketHandler.sendToPlayer 的空连接判断保持一致：「发不出去」就当不用发。
        if (player.connection == null) {
            return;
        }
        long seconds = (remainingMs + 999L) / 1000L;
        player.displayClientMessage(
                Component.translatable("msg.dn.loot.search.cooling", durationComponent(seconds)),
                true);
    }

    /**
     * 给玩家弹一条「本局已经搜过」提示（{@code msg.dn.loot.search.match_empty}）。
     *
     * @param player 玩家（null / 假玩家无连接 → 忽略）
     */
    public static void announceMatchEmpty(ServerPlayer player) {
        if (player == null || player.connection == null) {
            return;
        }
        player.displayClientMessage(Component.translatable("msg.dn.loot.search.match_empty"), true);
    }

    /**
     * 把秒数组合成可读时长（走语言键，客户端语言决定单位文案）。
     *
     * @param totalSeconds 总秒数（{@code <= 0} → 0 秒）
     * @return 时长组件（恒非 null）
     */
    public static Component durationComponent(long totalSeconds) {
        long seconds = Math.max(0L, totalSeconds);
        long hours = seconds / 3600L;
        long minutes = (seconds % 3600L) / 60L;
        long rest = seconds % 60L;
        MutableComponent out = Component.empty();
        if (hours > 0L) {
            out.append(Component.translatable("gui.dn.duration.hours", hours));
        }
        if (minutes > 0L) {
            if (hours > 0L) {
                out.append(" ");
            }
            out.append(Component.translatable("gui.dn.duration.minutes", minutes));
        }
        if (rest > 0L || out.getString().isEmpty()) {
            if (!out.getString().isEmpty()) {
                out.append(" ");
            }
            out.append(Component.translatable("gui.dn.duration.seconds", rest));
        }
        return out;
    }

    /**
     * 按「维度 + 方块坐标」清空该容器的全部搜刮记录（{@code /dn loot reset} 用）。
     *
     * @param level 方块所在维度（null → overworld 兜底）
     * @param pos   方块坐标（null → 0）
     * @return 清掉的记录条数（0 = 该方块本来就没有搜刮记录）
     */
    public static int resetContainerAt(Level level, BlockPos pos) {
        PositionKey key = positionKey(level, pos);
        if (key == null) {
            return 0;
        }
        UUID containerId = POSITION_IDS.get(key);
        return containerId == null ? 0 : clearContainerRecords(containerId);
    }

    /**
     * 清空「维度 + 双角盒」范围内所有容器的搜刮记录（{@code /dn loot reset <角1> <角2> [维度]}）。
     *
     * @param level  方块所在维度（null → overworld 兜底）
     * @param first  角点一
     * @param second 角点二
     * @return 清掉的记录条数 + 命中容器数（见返回的 {@link ResetReport}）
     */
    public static ResetReport resetContainersIn(Level level, BlockPos first, BlockPos second) {
        if (first == null || second == null) {
            return new ResetReport(0, 0);
        }
        ResourceLocation dimension = dimensionOf(level);
        int minX = Math.min(first.getX(), second.getX());
        int minY = Math.min(first.getY(), second.getY());
        int minZ = Math.min(first.getZ(), second.getZ());
        int maxX = Math.max(first.getX(), second.getX());
        int maxY = Math.max(first.getY(), second.getY());
        int maxZ = Math.max(first.getZ(), second.getZ());
        int containers = 0;
        int removed = 0;
        for (Map.Entry<PositionKey, UUID> entry : new ArrayList<>(POSITION_IDS.entrySet())) {
            PositionKey key = entry.getKey();
            if (!key.dimension().equals(dimension)
                    || !inside(key.pos(), minX, minY, minZ, maxX, maxY, maxZ)) {
                continue;
            }
            containers++;
            removed += clearContainerRecords(entry.getValue());
        }
        return new ResetReport(containers, removed);
    }

    /**
     * 清空某个维度内所有容器的搜刮记录（{@code /dn loot reset <维度>}）。
     *
     * @param level 目标维度（null → 0 条）
     * @return 清掉的记录条数 + 命中容器数
     */
    public static ResetReport resetContainersIn(Level level) {
        if (level == null) {
            return new ResetReport(0, 0);
        }
        ResourceLocation dimension = dimensionOf(level);
        int containers = 0;
        int removed = 0;
        for (Map.Entry<PositionKey, UUID> entry : new ArrayList<>(POSITION_IDS.entrySet())) {
            if (!entry.getKey().dimension().equals(dimension)) {
                continue;
            }
            containers++;
            removed += clearContainerRecords(entry.getValue());
        }
        return new ResetReport(containers, removed);
    }

    /** 一次批量重置的结果（容器数 + 记录条数）。 */
    public record ResetReport(int containers, int removed) {

        /** @return 是否真的清掉了什么（用于区分「本来就没有记录」） */
        public boolean isEmpty() {
            return containers <= 0 && removed <= 0;
        }
    }

    /**
     * 清掉某个 containerId 的全部「已搜格 / 暂停会话 / 冷却」。
     *
     * @param containerId 容器 UUID
     * @return 清掉的条目数
     */
    private static int clearContainerRecords(UUID containerId) {
        if (containerId == null) {
            return 0;
        }
        String prefix = containerId + "|";
        String bare = containerId.toString();
        int removed = 0;
        for (String key : new ArrayList<>(SEARCHED.keySet())) {
            if (key.startsWith(prefix) || key.equals(bare)) {
                SEARCHED.remove(key);
                removed++;
            }
        }
        for (String key : new ArrayList<>(PAUSED.keySet())) {
            if (key.startsWith(prefix) || key.equals(bare)) {
                PAUSED.remove(key);
                removed++;
            }
        }
        for (String key : new ArrayList<>(LEFTOVERS.keySet())) {
            if (key.startsWith(prefix) || key.equals(bare)) {
                LEFTOVERS.remove(key);
                removed++;
            }
        }
        for (String key : new ArrayList<>(COOLDOWN_UNTIL.keySet())) {
            if (key.startsWith(prefix) || key.equals(bare)) {
                COOLDOWN_UNTIL.remove(key);
                removed++;
            }
        }
        // 每局一次锁也随容器记录一起清（战局重置 / 管理员重置 / 改表）
        for (String key : new ArrayList<>(MATCH_LOCKED)) {
            if (key.startsWith(prefix) || key.equals(bare)) {
                MATCH_LOCKED.remove(key);
                removed++;
            }
        }
        // 正在开着的会话也一并丢掉（重置后立刻可再搜）
        SESSIONS.values().removeIf(session -> containerId.equals(session.containerId()));
        return removed;
    }

    /**
     * 方块是否落在两个角点围成的盒内（含边界，角点顺序任意）。
     *
     * @param pos             方块坐标
     * @param minX/minY/minZ  归一后的最小角
     * @param maxX/maxY/maxZ  归一后的最大角
     * @return 在盒内返回 true
     */
    private static boolean inside(BlockPos pos, int minX, int minY, int minZ,
                                  int maxX, int maxY, int maxZ) {
        return pos.getX() >= minX && pos.getX() <= maxX
                && pos.getY() >= minY && pos.getY() <= maxY
                && pos.getZ() >= minZ && pos.getZ() <= maxZ;
    }

    /**
     * @param level 维度（null → overworld）
     * @return 该维度的 {@link ResourceLocation} id
     */
    private static ResourceLocation dimensionOf(Level level) {
        return level == null
                ? ResourceLocation.withDefaultNamespace("overworld")
                : level.dimension().location();
    }

    /**
     * 该坐标当前还有多少毫秒冷却（{@code /dn loot info} 用）。
     *
     * @param level   方块所在维度（null → overworld 兜底）
     * @param pos     方块坐标
     * @param tableId 该方块绑定的表 id
     * @param nowMs   当前时间戳
     * @return 剩余冷却毫秒；没有冷却 / 没有记录返回 0
     */
    public static long cooldownRemainingAt(Level level, BlockPos pos, String tableId, long nowMs) {
        PositionKey key = positionKey(level, pos);
        if (key == null) {
            return 0L;
        }
        UUID containerId = POSITION_IDS.get(key);
        if (containerId == null) {
            return 0L;
        }
        LootTable table = tableId == null || tableId.isBlank() ? null : LootConfig.table(tableId);
        if (table == null || !table.resets()) {
            return 0L;
        }
        Long until = COOLDOWN_UNTIL.get(cooldownKey(containerId, null, table.global()));
        if (until == null) {
            return 0L;
        }
        return Math.max(0L, until - nowMs);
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
        PAUSED.keySet().removeIf(key -> key.endsWith(suffix));
        LEFTOVERS.keySet().removeIf(key -> key.endsWith(suffix));
        COOLDOWN_UNTIL.keySet().removeIf(key -> key.endsWith(suffix));
    }

    /**
     * 回收「没有任何搜刮记录」的容器登记，防止服务器长期运行时三张登记表无界增长。
     *
     * <p>安全前提：只有当容器<b>完全没有</b>进度（已搜格 / 暂停会话 / 剩货 / 冷却）时才回收它的
     * 坐标、绑定表与稳定 UUID —— 此时丢掉身份不会丢任何玩家进度；重新打开会拿到新的 UUID，
     * 与新容器等价。</p>
     */
    private static void pruneIdleContainers() {
        Set<UUID> live = new HashSet<>();
        collectContainerIds(SEARCHED.keySet(), live);
        collectContainerIds(PAUSED.keySet(), live);
        collectContainerIds(LEFTOVERS.keySet(), live);
        collectContainerIds(COOLDOWN_UNTIL.keySet(), live);
        collectContainerIds(MATCH_LOCKED, live);
        for (LootSearchSession session : SESSIONS.values()) {
            live.add(session.containerId());
        }
        int registered = CONTAINER_POSITIONS.size() + CONTAINER_TABLES.size() + POSITION_IDS.size();
        if (registered <= live.size() + PRUNE_SLACK) {
            return;
        }
        CONTAINER_POSITIONS.keySet().removeIf(id -> !live.contains(id));
        CONTAINER_TABLES.keySet().removeIf(id -> !live.contains(id));
        POSITION_IDS.values().removeIf(id -> !live.contains(id));
    }

    /**
     * 把「containerId|playerId」形态（或裸 UUID，冷却 global 键）的键解析成容器 UUID 收进集合。
     *
     * @param keys 键集
     * @param out  输出集合
     */
    private static void collectContainerIds(Set<String> keys, Set<UUID> out) {
        for (String key : keys) {
            int bar = key.indexOf('|');
            String idPart = bar < 0 ? key : key.substring(0, bar);
            try {
                out.add(UUID.fromString(idPart));
            } catch (IllegalArgumentException ignored) {
                // 非 UUID 形态的键（理论上不存在）直接跳过
            }
        }
    }

    /** 测试专用：清空全部静态状态。 */
    public static void clearForTests() {
        SESSIONS.clear();
        PAUSED.clear();
        LEFTOVERS.clear();
        PLAYERS.clear();
        CONTAINER_POSITIONS.clear();
        CONTAINER_TABLES.clear();
        POSITION_IDS.clear();
        SEARCHED.clear();
        COOLDOWN_UNTIL.clear();
        MATCH_LOCKED.clear();
        RAID_CONTAINERS.clear();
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

    /** @return 三张容器登记表的合计条目数（诊断 / 测试用）。 */
    public static int containerRegistrySize() {
        return CONTAINER_POSITIONS.size() + CONTAINER_TABLES.size() + POSITION_IDS.size();
    }

    /**
     * @param containerId 容器 UUID
     * @return 该容器是否还登记在任一登记表里
     */
    public static boolean isRegisteredContainer(UUID containerId) {
        if (containerId == null) {
            return false;
        }
        return CONTAINER_POSITIONS.containsKey(containerId)
                || CONTAINER_TABLES.containsKey(containerId)
                || POSITION_IDS.containsValue(containerId);
    }

    /**
     * 已揭示槽位与物品快照（诊断 / 测试用）。
     *
     * @param containerId 容器 UUID
     * @param playerId    玩家 UUID
     * @return 槽位 → 物品；从未揭示返回空表（绝不返回 null）
     */
    public static Map<Integer, ItemStack> revealedSnapshot(UUID containerId, UUID playerId) {
        if (containerId == null || playerId == null) {
            return Collections.emptyMap();
        }
        Map<Integer, ItemStack> out = new LinkedHashMap<>();
        LootSearchSession session = PAUSED.get(stateKey(containerId, playerId));
        if (session == null) {
            session = SESSIONS.get(playerId);
            if (session != null && !containerId.equals(session.containerId())) {
                session = null;
            }
        }
        if (session == null) {
            return Collections.emptyMap();
        }
        for (Integer slot : session.revealedSlots()) {
            out.put(slot, session.contentsAt(slot));
        }
        return Collections.unmodifiableMap(out);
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
