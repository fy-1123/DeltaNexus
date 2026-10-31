package com.deltanexus.system.bullet;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.grid.GridStore;
import com.deltanexus.system.grid.StoreContainer;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SLoadBulletPacket;
import com.deltanexus.system.network.packet.S2CBulletReloadProgressPacket;
import com.deltanexus.system.network.packet.DnPacket;
import com.deltanexus.system.server.GearService;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 压弹排队器（W10 · 需求 ①：压弹时长）。
 *
 * <h2>为什么要排队</h2>
 * <p>旧实现（W7）在背包里把子弹拖到枪上就<b>立刻</b> +1 发。W10 要求「压一发要花时间」：
 * 单发耗时 = <b>当前枪械换弹时长 ÷ 弹匣容量上限 × {@code reload_time_multiplier}</b>
 * （{@link BulletConfig#reloadTimeMultiplier()}）。因此把一次装填请求登记为「待执行」，
 * 到点后再调用唯一的装填实现 {@link BulletTaczAccess#loadOne(ServerPlayer, int, int)}。</p>
 *
 * <h2>权威性</h2>
 * <ul>
 *   <li><b>服务端</b>计算耗时与到点时间，客户端只收到 {@link S2CBulletReloadProgressPacket}
 *       做进度展示，无法靠改包缩短等待；</li>
 *   <li>同一玩家同一时刻只允许一个待执行请求（连点会被拒绝并回 {@code msg.dn.bullet.busy}）；</li>
 *   <li>计时用 {@link System#currentTimeMillis()}（不是 tick 数），服务器卡顿不会「白嫖」时长。</li>
 * </ul>
 *
 * <h2>驱动方式</h2>
 * <p>本类自身在 Forge 总线（{@code @Mod.EventBusSubscriber}）上监听 {@link TickEvent.ServerTickEvent}，
 * 每个服务端 tick 检查一次排队表；到点即执行装填，玩家离线/实体被移除时自动清理。
 * 这样既不需要改 {@code DeltaNexus} 的注册表，也不依赖任何客户端计时。</p>
 *
 * <p>未安装 TACZ 时不排队也不装填（与旧实现一致：{@code C2SLoadBulletPacket} 只在 TACZ 下生效）。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID)
public final class BulletReloadQueue {

    /** 单发压弹耗时上限（毫秒）：配置极端时也不会让玩家无限等待。 */
    public static final long MAX_DELAY_MS = 60_000L;

    /** 玩家 → 待执行装填（一个玩家同时只有一个）。 */
    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();

    private BulletReloadQueue() {
    }

    /**
     * 一个待执行的装填请求。
     *
     * @param target   目标容器（{@code C2SLoadBulletPacket.TARGET_*}）
     * @param cell     网格格号 / 菜单槽位
     * @param readyAt  可执行的系统时间（毫秒）
     * @param totalMs  本次压弹总耗时（毫秒，用于客户端进度）
     */
    public record Pending(int target, int cell, long readyAt, int totalMs) {
    }

    // ------------------------------------------------------------------
    // 纯逻辑：耗时计算（可在 GameTest 中直接断言）
    // ------------------------------------------------------------------

    /**
     * 计算单发压弹耗时。
     *
     * <p>公式：{@code 换弹时长 ÷ 弹匣容量 × 倍率}，四舍五入到毫秒并夹到
     * {@code [0, MAX_DELAY_MS]}。容量/时长未知时返回 {@code 0}（等价旧版的即时装填）。</p>
     *
     * @param reloadTimeMs 当前枪械的完整换弹时长（毫秒）
     * @param capacity     弹匣容量上限（发）
     * @param multiplier   {@code bullets.json} 的 {@code reload_time_multiplier}
     * @return 单发耗时（毫秒），恒 {@code >= 0}
     */
    public static long delayMs(long reloadTimeMs, int capacity, double multiplier) {
        if (reloadTimeMs <= 0L || capacity <= 0) {
            return 0L;
        }
        // 倍率非法（NaN/无穷/<=0）时按旧版即时装填处理，避免算出非法耗时。
        if (!Double.isFinite(multiplier) || multiplier <= 0.0D) {
            return 0L;
        }
        double factor = multiplier;
        double per = (double) reloadTimeMs * factor / (double) capacity;
        long ms = Math.round(per);
        if (ms < 0L) {
            return 0L;
        }
        return Math.min(MAX_DELAY_MS, ms);
    }

    // ------------------------------------------------------------------
    // 网络入口：替换 C2SLoadBulletPacket 的处理（见 PacketHandler 注册行）
    // ------------------------------------------------------------------

    /**
     * {@code C2SLoadBulletPacket} 的新处理器：不再立即装填，而是先排队。
     *
     * <p>校验顺序与旧实现一致（光标子弹 → 目标枪械），只是把「扣弹 +1」推迟到耗时结束。</p>
     *
     * @param msg 客户端请求
     * @param ctx 网络上下文
     */
    public static void handleLoad(C2SLoadBulletPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!BulletTaczAccess.available()) {
                return;
            }
            request(player, msg.target, msg.cell);
        });
    }

    /**
     * 登记一次压弹请求。
     *
     * @param player 玩家
     * @param target 目标容器
     * @param cell   网格格号 / 菜单槽位
     * @return 已登记（或耗时 0 时已立即装填）返回 {@code true}
     */
    public static boolean request(ServerPlayer player, int target, int cell) {
        if (player == null || player.isRemoved()) {
            return false;
        }
        UUID id = player.getUUID();
        Pending existing = PENDING.get(id);
        if (existing != null) {
            // 还在压弹：只刷新进度提示，不叠加请求
            player.displayClientMessage(Component.translatable("msg.dn.bullet.busy"), true);
            sendProgress(player, Math.max(1, remainingMs(existing, System.currentTimeMillis())));
            return false;
        }
        ItemStack carried = player.containerMenu == null ? ItemStack.EMPTY : player.containerMenu.getCarried();
        if (!BulletTaczAccess.isAmmo(carried)) {
            return false;
        }
        ItemStack gun = resolveGun(player, target, cell);
        if (gun == null || gun.isEmpty() || !BulletTaczAccess.isGun(gun)) {
            return false;
        }
        long delay = delayMs(BulletTaczAccess.reloadTimeMs(gun),
                BulletTaczAccess.magazineCapacity(gun),
                BulletConfig.get().reloadTimeMultiplier());
        if (delay <= 0L) {
            // 未装 TACZ / 配置倍率为 0 / 数据缺失：保持旧版即时装填
            BulletTaczAccess.loadOne(player, target, cell);
            player.displayClientMessage(Component.translatable("msg.dn.bullet.reload.done"), true);
            return true;
        }
        int total = (int) Math.min(Integer.MAX_VALUE, delay);
        PENDING.put(id, new Pending(target, cell, System.currentTimeMillis() + delay, total));
        // W12 需求③（用户 m09039）：压弹提示走屏幕上方统一提示区（动作栏，界面内由
        // DnFeedbackPass 重绘到顶部），不再只在右下角 HUD 里显示进度。
        player.displayClientMessage(Component.translatable("msg.dn.bullet.reload.started",
                String.format("%.1f", delay / 1000.0D)), true);
        sendProgress(player, total);
        return true;
    }

    /** @return 该玩家是否正在压弹。 */
    public static boolean isBusy(UUID playerId) {
        return playerId != null && PENDING.containsKey(playerId);
    }

    /**
     * 该玩家剩余压弹时间。
     *
     * @param playerId 玩家 UUID
     * @return 剩余毫秒（不在压弹 → {@code 0}）
     */
    public static int remainingMs(UUID playerId) {
        if (playerId == null) {
            return 0;
        }
        Pending pending = PENDING.get(playerId);
        return pending == null ? 0 : remainingMs(pending, System.currentTimeMillis());
    }

    /** 清理玩家（登出/测试）。 */
    public static void clear(UUID playerId) {
        if (playerId != null) {
            PENDING.remove(playerId);
        }
    }

    /** 测试用：清空全部排队状态。 */
    public static void clearForTests() {
        PENDING.clear();
    }

    // ------------------------------------------------------------------
    // 内部：计时驱动（服务端 tick 轮询排队表）
    // ------------------------------------------------------------------

    /** 服务端每 tick 检查一次排队表，到点执行装填。 */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || PENDING.isEmpty()) {
            return;
        }
        MinecraftServer server = event.getServer();
        long now = System.currentTimeMillis();
        for (UUID id : List.copyOf(PENDING.keySet())) {
            Pending pending = PENDING.get(id);
            if (pending == null) {
                continue;
            }
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null || player.isRemoved()) {
                // 掉线/换维度丢失：直接丢弃，不给已离开的玩家补发
                PENDING.remove(id);
                continue;
            }
            if (now < pending.readyAt()) {
                continue;
            }
            PENDING.remove(id);
            BulletTaczAccess.loadOne(player, pending.target(), pending.cell());
            player.displayClientMessage(Component.translatable("msg.dn.bullet.reload.done"), true);
            sendProgress(player, 0);
        }
    }

    private static int remainingMs(Pending pending, long now) {
        long remain = pending.readyAt() - now;
        if (remain <= 0L) {
            return 0;
        }
        return (int) Math.min(Integer.MAX_VALUE, remain);
    }

    private static void sendProgress(ServerPlayer player, int totalMs) {
        try {
            PacketHandler.sendToPlayer(player, new S2CBulletReloadProgressPacket(Math.max(0, totalMs)));
        } catch (RuntimeException ignored) {
            // 玩家刚掉线：忽略
        }
    }

    /**
     * 解析枪械：胸挂/背包网格按锚点格取；菜单槽位按槽位下标取。
     *
     * <p>与 {@code TaczBulletSync#resolveGun} 同口径（兼容层方法是私有的，这里只用于
     * 「算耗时」这一读操作，真正的装填仍由兼容层执行）。</p>
     *
     * @return 枪械栈；未找到返回 {@code null}
     */
    private static ItemStack resolveGun(ServerPlayer player, int target, int cell) {
        if (target == C2SLoadBulletPacket.TARGET_MENU) {
            if (player.containerMenu == null || cell < 0 || cell >= player.containerMenu.slots.size()) {
                return null;
            }
            return player.containerMenu.slots.get(cell).getItem();
        }
        GearKind kind = target == C2SLoadBulletPacket.TARGET_RIG ? GearKind.RIG : GearKind.BACKPACK;
        ItemStack gear = GearService.equipped(player, kind);
        if (gear.isEmpty()) {
            return null;
        }
        GridStore store = GearService.store(gear);
        if (store == null) {
            return null;
        }
        int anchor = store.anchorAt(cell);
        int targetCell = anchor >= 0 ? anchor : cell;
        return new StoreContainer(store).getItem(targetCell);
    }
}
