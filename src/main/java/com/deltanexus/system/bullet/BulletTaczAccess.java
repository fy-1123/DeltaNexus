package com.deltanexus.system.bullet;

import com.deltanexus.system.compat.TaczRuntime;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/**
 * TACZ 软依赖访问层（W10）。
 *
 * <p>本类集中承载 W10 需要、但 {@code TaczBridge}/{@code TaczBulletSync} 没有暴露的三件事：
 * <b>换弹时长</b>、<b>服务端触发/取消换弹</b>、<b>单发装填与选级转发</b>。其余可复用的能力
 * （弹匣容量、物品判定）转调同包的 {@link BulletTaczInternal}，不重复实现。</p>
 *
 * <h2>软依赖约定（照抄 {@link TaczRuntime} 范式）</h2>
 * <ul>
 *   <li>本类<b>不 import、不声明任何 TACZ 类型</b>，因此在没装 TACZ 的客户端/服务端也能安全链接
 *       （TACZ 类型只在 {@link BulletTaczInternal} 里出现）；</li>
 *   <li>每个方法先判 {@link TaczRuntime#taczLoaded()}，再用 {@code try/catch (Throwable)} 包住，
 *       把 {@code NoClassDefFoundError}/{@code LinkageError}/运行时异常统一降级为「不生效」；</li>
 *   <li>因此未装 TACZ 时调用本类<b>不会</b>引发类加载崩溃，只会拿到降级值（见各方法注释）。</li>
 * </ul>
 *
 * <p>线程模型：全部方法都在服务端主线程调用（{@code DnPacket.runOnServer} / tick），无状态。</p>
 */
public final class BulletTaczAccess {

    /** TACZ 数据缺失时的换弹时长兜底（毫秒）：2.5s，与 {@code GunReloadTime.empty} 默认值一致。 */
    public static final long FALLBACK_RELOAD_TIME_MS = 2500L;

    /** 单次换弹时长上限（毫秒）：防止异常枪械数据把队列拖到不可玩。 */
    public static final long MAX_RELOAD_TIME_MS = 30_000L;

    private BulletTaczAccess() {
    }

    /** @return TACZ 是否已加载（未加载时所有访问器走降级）。 */
    public static boolean available() {
        try {
            return TaczRuntime.taczLoaded();
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 枪械数据
    // ------------------------------------------------------------------

    /**
     * 当前枪械的「一次完整换弹」时长（毫秒）。
     *
     * <p>口径与 TACZ 一致：{@code GunReloadData.cooldown.empty}（秒）× 1000；
     * 空仓换弹用 {@code empty}，战术换弹 TACZ 用 {@code tactical}，这里统一取
     * {@code empty}（配置缺省 2.5s），语义是「把弹匣压满的基准时长」。</p>
     *
     * @param gun 枪械栈
     * @return 时长（毫秒），TACZ 不可用/数据缺失时 {@link #FALLBACK_RELOAD_TIME_MS}
     */
    public static long reloadTimeMs(ItemStack gun) {
        if (!available() || gun == null || gun.isEmpty()) {
            return FALLBACK_RELOAD_TIME_MS;
        }
        try {
            long ms = BulletTaczInternal.reloadTimeMs(gun);
            if (ms <= 0L) {
                return FALLBACK_RELOAD_TIME_MS;
            }
            return Math.max(1L, Math.min(MAX_RELOAD_TIME_MS, ms));
        } catch (Throwable ignored) {
            // TACZ 类型缺失/数据异常：按兜底时长
            return FALLBACK_RELOAD_TIME_MS;
        }
    }

    /** @return 弹匣容量（含扩容配件）；TACZ 不可用/未识别 → {@code 0}。 */
    public static int magazineCapacity(ItemStack gun) {
        if (!available() || gun == null || gun.isEmpty()) {
            return 0;
        }
        try {
            return Math.max(0, BulletTaczInternal.magazineCapacity(gun));
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** @return 是否为 TACZ 枪械；TACZ 不可用 → {@code false}。 */
    public static boolean isGun(ItemStack stack) {
        if (!available() || stack == null || stack.isEmpty()) {
            return false;
        }
        try {
            return BulletTaczInternal.isGun(stack);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** @return 是否为 TACZ 弹药；TACZ 不可用 → {@code false}。 */
    public static boolean isAmmo(ItemStack stack) {
        if (!available() || stack == null || stack.isEmpty()) {
            return false;
        }
        try {
            return BulletTaczInternal.isAmmo(stack);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** @return 弹药堆的等级（≥1）；TACZ 不可用 → 配置默认等级。 */
    public static int tierOf(ItemStack stack) {
        if (!available() || stack == null || stack.isEmpty()) {
            return BulletConfig.get().defaultLevel();
        }
        try {
            return BulletTier.clampLevel(BulletTaczInternal.tierOf(stack));
        } catch (Throwable ignored) {
            return BulletConfig.get().defaultLevel();
        }
    }

    // ------------------------------------------------------------------
    // 服务端换弹动作
    // ------------------------------------------------------------------

    /**
     * 服务端权威入口：让玩家开始 TACZ 换弹。
     *
     * <p><b>注意（W11 需求①）</b>：服务端 {@code IGunOperator#reload()} 只推进服务端状态机与
     * 第三人称同步，<b>不会</b>播放第一人称 viewmodel 动画/音效——动画只存在于客户端
     * {@code LocalPlayerReload#reload()}。所以换弹按键与等级轮盘已改为
     * 「客户端先发选级包 → 客户端调 TACZ 客户端 API」，本方法<b>不再</b>被按键路径使用，
     * 仅保留给确实需要服务端单方面推进换弹状态的场合。</p>
     *
     * <p>与 TACZ 自己的 {@code ClientMessagePlayerReloadGun} 走同一入口
     * {@code IGunOperator.fromLivingEntity(player).reload()}，因此 {@code GunReloadEvent}
     * 照常触发、逐发等级写入逻辑不受影响。</p>
     *
     * @param player 玩家
     * @return 已触发返回 {@code true}；TACZ 不可用/异常返回 {@code false}
     */
    public static boolean startReload(ServerPlayer player) {
        if (!available() || player == null) {
            return false;
        }
        try {
            BulletTaczInternal.startReload(player);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 服务端权威入口：打断当前换弹。
     *
     * @param player 玩家
     * @return 已调用返回 {@code true}；TACZ 不可用/异常返回 {@code false}
     */
    public static boolean cancelReload(ServerPlayer player) {
        if (!available() || player == null) {
            return false;
        }
        try {
            BulletTaczInternal.cancelReload(player);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** @return 玩家是否正在 TACZ 换弹；TACZ 不可用 → {@code false}。 */
    public static boolean isReloading(ServerPlayer player) {
        if (!available() || player == null) {
            return false;
        }
        try {
            return BulletTaczInternal.isReloading(player);
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 转发：单发装填 / 选级
    // ------------------------------------------------------------------

    /**
     * 转发到 {@code TaczBulletSync.loadOne}（唯一装填实现，W10 只改「何时调用」）。
     *
     * @param player 玩家
     * @param target {@code C2SLoadBulletPacket.TARGET_*}
     * @param cell   网格格号 / 菜单槽位下标
     */
    public static void loadOne(ServerPlayer player, int target, int cell) {
        if (!available() || player == null || player.isRemoved()) {
            return;
        }
        try {
            BulletTaczInternal.loadOne(player, target, cell);
        } catch (Throwable ignored) {
            // 装填失败按无操作处理，绝不打断服务端 tick
        }
    }

    /**
     * 转发到 {@code TaczBulletSync.selectLevel}：服务端把选中等级夹到「真实可用集合」内。
     *
     * <p>{@code level = }{@link BulletTier#MAX_LEVEL} 时会被夹到<b>可用集合里的最高等级</b>
     * （内部按最近可用等级兜底），这就是需求 ③「短按换弹优先装填最高等级子弹」的实现方式。</p>
     *
     * @param player 玩家
     * @param level  目标等级（{@code >=1}）
     */
    public static void selectLevel(ServerPlayer player, int level) {
        if (!available() || player == null) {
            return;
        }
        try {
            BulletTaczInternal.selectLevel(player, level);
        } catch (Throwable ignored) {
            // 选级失败按无操作处理
        }
    }

    /**
     * 转发到 {@code TaczBulletSync.selectAmmo}：按「弹种 × 等级」选择（W13 #7）。
     *
     * <p>同一等级可以有多条不同数值的 tier（配置用 {@code items[]} 区分弹种），因此选择必须带弹种；
     * {@code ammoId} 为空时退回只按等级。</p>
     *
     * @param player 玩家
     * @param ammoId 弹种 id（null/空白 → 只按等级）
     * @param level  目标等级（{@code >=1}）
     */
    public static void selectAmmo(ServerPlayer player, String ammoId, int level) {
        if (!available() || player == null) {
            return;
        }
        try {
            BulletTaczInternal.selectAmmo(player, ammoId, level);
        } catch (Throwable ignored) {
            // 选择失败按无操作处理
        }
    }

    /**
     * 玩家背包里最高等级的「弹种 × 等级」条目（短按 R 优先装填它）。
     *
     * @param player 玩家
     * @return 最高条目；TACZ 不可用/没有弹药 → {@code null}
     */
    public static BulletAmmoEntry highestAvailableAmmo(ServerPlayer player) {
        if (!available() || player == null) {
            return null;
        }
        try {
            return BulletTaczInternal.highestAvailableAmmo(player);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * 玩家背包（主背包 + 副手）里可用的最高弹药等级。
     *
     * @param player 玩家
     * @return 最高可用等级；TACZ 不可用/没有弹药 → {@code 0}
     */
    public static int highestAvailableLevel(ServerPlayer player) {
        if (!available() || player == null) {
            return 0;
        }
        try {
            return BulletTaczInternal.highestAvailableLevel(player);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /**
     * 玩家 UUID 的空安全取值（供队列日志/测试使用）。
     *
     * @param player 玩家
     * @return UUID；{@code null} 玩家返回 {@code null}
     */
    public static UUID idOf(ServerPlayer player) {
        return player == null ? null : player.getUUID();
    }
}
