package com.deltanexus.system.compat.tacz;

import com.deltanexus.system.bullet.AmmoPlan;
import com.deltanexus.system.bullet.BulletAmmoNbt;
import com.deltanexus.system.bullet.BulletConfig;
import com.deltanexus.system.bullet.BulletService;
import com.deltanexus.system.bullet.BulletTier;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.ReloadState;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.event.common.GunReloadEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.entity.EntityKineticBullet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.common.MinecraftForge;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * TACZ 弹夹/子弹分级运行期事件接线（W7 模块二、四）。
 *
 * <p>本类引用了 TACZ 类型，<b>只在 TACZ 已加载时</b>由
 * {@code com.deltanexus.system.compat.TaczRuntime#register()} 注册到 Forge 事件总线；
 * Minecraft 的 {@code ItemStack} 等基础类型不受影响。</p>
 *
 * <h2>四个数据流</h2>
 * <ol>
 *   <li><b>换弹开始</b>（{@link GunReloadEvent}）：按玩家选中等级重排背包（让 TACZ 的槽位顺序消耗
 *       优先取选中等级），并用 {@link AmmoPlan#planReload} 推演出「这一轮会装进哪些等级的子弹」；</li>
 *   <li><b>换弹结束</b>（服务端 tick 轮询 {@link ReloadState}）：把推演结果写进枪械 NBT
 *       {@code dn.MagLevels}（发射顺序，膛内弹在前）；</li>
 *   <li><b>开火</b>（{@link GunFireEvent}，发生在扣弹之前）：预测本发子弹等级（膛内弹/弹匣首），
 *       记录到 {@code LAST_SHOT}；子弹实体生成时（{@link EntityJoinLevelEvent}）打上
 *       {@code dn.BulletLevel} 标记；</li>
 *   <li><b>命中</b>（{@link EntityHurtByGunEvent.Pre}）：读子弹实体上的等级 →
 *       {@link BulletService#applyHit} 结算肉伤倍率与护甲耐久 → {@code setBaseAmount} 写回。</li>
 * </ol>
 */
public final class TaczBulletEvents {

    /** 待完成的换弹（UUID → 推演结果）。 */
    private static final Map<UUID, PendingReload> PENDING = new ConcurrentHashMap<>();

    /** 玩家最近一次开火的逐发「弹种 × 等级」（UUID → 本次开火的子弹身份，W13 #7）。 */
    private static final Map<UUID, Shot> LAST_SHOT = new ConcurrentHashMap<>();

    /** 换弹超时（毫秒）：超过即丢弃，避免状态卡死。 */
    private static final long RELOAD_TIMEOUT_MS = 15_000L;

    private TaczBulletEvents() {
    }

    /**
     * 注册到 FORGE 事件总线（只应在 TACZ 已加载时调用）。
     */
    public static void register() {
        MinecraftForge.EVENT_BUS.register(TaczBulletEvents.class);
    }

    // ------------------------------------------------------------------
    // 换弹开始
    // ------------------------------------------------------------------

    /**
     * 换弹开始：按选中等级重排背包，并推演逐发等级写入待完成表。
     *
     * @param event TACZ 换弹事件
     */
    @SubscribeEvent
    public static void onGunReload(GunReloadEvent event) {
        if (event.getLogicalSide() != LogicalSide.SERVER) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ItemStack gun = event.getGunItemStack();
        if (TaczBridge.gunOrNull(gun) == null || TaczBridge.useInventoryAmmo(gun)) {
            return;
        }
        try {
            int selectedLevel = BulletService.selectedLevel(player.getUUID());
            String selectedAmmoId = BulletService.selectedAmmoId(player.getUUID());
            TaczBridge.reorderForSelection(player, gun, selectedAmmoId, selectedLevel);

            List<AmmoPlan.AmmoSlot> slots = TaczBridge.ammoSlots(player, gun);
            int needed = TaczBridge.neededAmmo(gun);
            AmmoPlan.Plan plan = AmmoPlan.planReload(slots, needed, selectedAmmoId, selectedLevel);
            boolean wasTactical = TaczBridge.currentAmmoCount(gun) + (TaczBridge.hasBulletInBarrel(gun) ? 1 : 0) > 0;
            List<Integer> previousLevels = new ArrayList<>(TaczBridge.magazineLevels(gun));
            List<String> previousAmmoIds = new ArrayList<>(TaczBridge.magazineAmmoIds(gun));
            PENDING.put(player.getUUID(), new PendingReload(gun, plan, wasTactical, previousLevels,
                    previousAmmoIds, System.currentTimeMillis()));
        } catch (RuntimeException ignored) {
            // 兼容层失败不影响换弹本身
        }
    }

    // ------------------------------------------------------------------
    // 换弹结束（服务端 tick 轮询）
    // ------------------------------------------------------------------

    /**
     * 服务端 tick：检测换弹状态从「换弹中」落到「未换弹」，完成一次逐发等级写回。
     *
     * <p>由 {@code ServerEvents.onServerTick} 在 TACZ 已加载时每 tick 调用。</p>
     *
     * @param server 当前服务端
     */
    public static void tick(MinecraftServer server) {
        if (server == null) {
            return;
        }
        // 子弹等级同步（W7 模块四）：按 20 tick 节流，仅在构成变化时发包
        try {
            TaczBulletSync.tick(server);
        } catch (RuntimeException ignored) {
            // 同步失败不影响换弹状态机
        }
        if (PENDING.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID id = player.getUUID();
            PendingReload pending = PENDING.get(id);
            if (pending == null) {
                continue;
            }
            if (now - pending.startedAt() > RELOAD_TIMEOUT_MS) {
                PENDING.remove(id);
                continue;
            }
            ReloadState.StateType state = TaczBridge.reloadStateType(player);
            boolean reloading = state != null && state.isReloading();
            if (reloading) {
                pending.markStarted();
                continue;
            }
            if (!pending.started()) {
                // 事件刚触发、TACZ 还没来得及进入换弹状态：下一 tick 再看
                continue;
            }
            PENDING.remove(id);
            try {
                // 引用失效（枪被替换）时跳过，避免写坏别的物品
                if (TaczBridge.gunOrNull(pending.gun()) == null) {
                    continue;
                }
                TaczBridge.applyReloadResult(pending.gun(), pending.plan(), pending.tactical(),
                        pending.previousLevels(), pending.previousAmmoIds());
            } catch (RuntimeException ignored) {
                // 写回失败忽略
            }
        }
    }

    // ------------------------------------------------------------------
    // 开火 / 子弹生成
    // ------------------------------------------------------------------

    /**
     * 开火（在扣弹之前触发）：预测本发子弹等级并记录，供子弹实体标记使用。
     *
     * @param event TACZ 开火事件
     */
    @SubscribeEvent
    public static void onGunFire(GunFireEvent event) {
        if (event.getLogicalSide() != LogicalSide.SERVER) {
            return;
        }
        if (!(event.getShooter() instanceof ServerPlayer player)) {
            return;
        }
        ItemStack gun = event.getGunItemStack();
        if (TaczBridge.gunOrNull(gun) == null) {
            return;
        }
        try {
            int level;
            String ammoId;
            List<Integer> levels = TaczBridge.magazineLevels(gun);
            if (TaczBridge.useInventoryAmmo(gun)) {
                level = TaczBridge.firstInventoryAmmoLevel(player, gun);
                ammoId = TaczBridge.firstInventoryAmmoId(player, gun);
            } else if (!levels.isEmpty()) {
                level = BulletTier.clampLevel(levels.get(0));
                List<String> ammoIds = TaczBridge.magazineAmmoIds(gun);
                ammoId = ammoIds.isEmpty() ? "" : ammoIds.get(0);
                boolean canConsume = TaczBridge.hasBulletInBarrel(gun)
                        || TaczBridge.currentAmmoCount(gun) > 0
                        || IGun.getIGunOrNull(gun).hasInventoryAmmo(player, gun, false);
                if (canConsume) {
                    BulletAmmoNbt.removeFrontMagazineLevel(gun);
                    BulletAmmoNbt.removeFrontMagazineAmmo(gun);
                }
            } else {
                level = BulletService.selectedLevel(player.getUUID());
                ammoId = BulletService.selectedAmmoId(player.getUUID());
            }
            LAST_SHOT.put(player.getUUID(), new Shot(BulletTier.clampLevel(level), ammoId));
        } catch (RuntimeException ignored) {
            // 预测失败则子弹保持默认等级
        }
    }

    /**
     * 子弹实体加入世界：给它打上逐发等级标记（同一轮开火的多发霰弹共享同一等级）。
     *
     * @param event 实体加入事件
     */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof EntityKineticBullet bullet)) {
            return;
        }
        Level level = event.getLevel();
        if (level.isClientSide) {
            return;
        }
        if (!(bullet.getOwner() instanceof ServerPlayer player)) {
            return;
        }
        Shot shot = LAST_SHOT.getOrDefault(player.getUUID(),
                new Shot(BulletConfig.get().defaultLevel(), ""));
        try {
            BulletAmmoNbt.setBulletLevel(bullet, shot.level());
            BulletAmmoNbt.setBulletAmmoId(bullet, shot.ammoId());
        } catch (RuntimeException ignored) {
            // 标记失败不影响子弹飞行
        }
    }

    // ------------------------------------------------------------------
    // 命中结算
    // ------------------------------------------------------------------

    /**
     * 枪击命中前：读逐发等级 → 肉伤倍率/护甲耐久结算 → 写回基础伤害。
     *
     * @param event TACZ 枪械命中前事件（可取消）
     */
    @SubscribeEvent
    public static void onHurtByGunPre(EntityHurtByGunEvent.Pre event) {
        if (!(event.getHurtEntity() instanceof LivingEntity victim)) {
            return;
        }
        // 世界规则：本维度关闭 bullet 时回落原版/TACZ 默认伤害
        if (!com.deltanexus.system.match.worldrule.WorldRuleService.enabled(victim.level(),
                com.deltanexus.system.match.worldrule.WorldFeature.BULLET)) {
            return;
        }
        try {
            int tier = event.getBullet() instanceof EntityKineticBullet
                    ? BulletAmmoNbt.bulletLevel(event.getBullet())
                    : BulletConfig.get().defaultLevel();
            String ammoId = event.getBullet() instanceof EntityKineticBullet
                    ? BulletAmmoNbt.bulletAmmoId(event.getBullet())
                    : "";
            float resolved = BulletService.applyHit(victim, ammoId, tier, event.getBaseAmount());
            event.setBaseAmount(Math.max(0.0F, resolved));
            if (event.isHeadShot()) {
                // 爆头倍率改由本模组配置决定（TACZ 在 Pre 之后乘 headshotMultiplier）
                event.setHeadshotMultiplier((float) BulletConfig.get().headshotMultiplier());
            }
        } catch (RuntimeException ignored) {
            // 结算失败则保留 TACZ 原伤害
        }
    }

    // ------------------------------------------------------------------
    // 清理
    // ------------------------------------------------------------------

    /**
     * 玩家登出：清理内存状态。
     *
     * @param event 登出事件
     */
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        PENDING.remove(id);
        LAST_SHOT.remove(id);
        BulletService.clearPlayer(id);
        TaczBulletSync.clear(id);
    }

    /**
     * 玩家登录：立即下发一次子弹等级状态（HUD 首帧即有数据）。
     *
     * @param event 登录事件
     */
    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            try {
                TaczBulletSync.sync(player);
            } catch (RuntimeException ignored) {
                // 同步失败不阻塞登录
            }
        }
    }

    /** 一次开火预测出的子弹身份（W13 #7：弹种 + 等级）。 */
    private record Shot(int level, String ammoId) {
    }

    /** 待完成的换弹状态。 */
    private static final class PendingReload {

        private final ItemStack gun;
        private final AmmoPlan.Plan plan;
        private final boolean tactical;
        private final List<Integer> previousLevels;
        private final List<String> previousAmmoIds;
        private final long startedAt;
        private volatile boolean started;

        private PendingReload(ItemStack gun, AmmoPlan.Plan plan, boolean tactical,
                              List<Integer> previousLevels, List<String> previousAmmoIds, long startedAt) {
            this.gun = gun;
            this.plan = plan;
            this.tactical = tactical;
            this.previousLevels = previousLevels;
            this.previousAmmoIds = previousAmmoIds;
            this.startedAt = startedAt;
        }

        private ItemStack gun() {
            return gun;
        }

        private AmmoPlan.Plan plan() {
            return plan;
        }

        private boolean tactical() {
            return tactical;
        }

        private List<Integer> previousLevels() {
            return previousLevels;
        }

        private List<String> previousAmmoIds() {
            return previousAmmoIds;
        }

        private long startedAt() {
            return startedAt;
        }

        private boolean started() {
            return started;
        }

        private void markStarted() {
            this.started = true;
        }
    }
}
