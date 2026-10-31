package com.deltanexus.system.bullet;

import com.deltanexus.system.compat.tacz.TaczBridge;
import com.deltanexus.system.compat.tacz.TaczBulletSync;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.pojo.data.gun.GunReloadData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/**
 * TACZ 类型承载层（W10，<b>唯一允许出现 TACZ import 的类</b>）。
 *
 * <p>为什么要单独一层：{@link BulletTaczAccess} 会在<b>任何</b>服务端（包括没装 TACZ 的）被加载，
 * 一旦它自己引用了 TACZ 类型，HotSpot 在类链接阶段就会校验这些类型，未装 TACZ 时抛
 * {@code NoClassDefFoundError} 且发生在 try/catch 之外 —— 直接崩服。所以把 TACZ 引用全部关进本类：
 * 本类只有在 {@link BulletTaczAccess} 判定 {@code taczLoaded()} 之后才会被首次链接，
 * 届时抛出的 {@code LinkageError} 落在 {@link BulletTaczAccess} 的 {@code catch (Throwable)} 里。</p>
 *
 * <p><b>不要在任何其它类里 import com.tacz.*</b>（除非同属 TACZ 加载后才触达的 compat 包装）。</p>
 *
 * <p>本类方法不吞异常：异常一律向上抛，由 {@link BulletTaczAccess} 统一降级。</p>
 */
final class BulletTaczInternal {

    private BulletTaczInternal() {
    }

    /**
     * 枪械「把弹匣压满」的基准时长（毫秒）。
     *
     * <p>口径与 TACZ 一致：{@code GunReloadData.cooldown.empty}（秒）× 1000。TACZ 的空仓换弹用
     * {@code cooldown.empty}、战术换弹用 {@code cooldown.tactical}；这里统一取 {@code empty}
     * （缺省 2.5s），因为它代表「弹匣从 0 到满」的基准。</p>
     *
     * @param gun 枪械栈
     * @return 毫秒；数据缺失时返回 {@code 0}（由上层决定兜底值）
     */
    static long reloadTimeMs(ItemStack gun) {
        IGun iGun = TaczBridge.gunOrNull(gun);
        if (iGun == null) {
            return 0L;
        }
        Optional<CommonGunIndex> index = TimelessAPI.getCommonGunIndex(iGun.getGunId(gun));
        if (index.isEmpty()) {
            return 0L;
        }
        GunReloadData reload = index.get().getGunData().getReloadData();
        if (reload == null || reload.getCooldown() == null) {
            return 0L;
        }
        float seconds = reload.getCooldown().getEmptyTime();
        if (!(seconds > 0.0F) || !Float.isFinite(seconds)) {
            seconds = reload.getCooldown().getTacticalTime();
        }
        if (!(seconds > 0.0F) || !Float.isFinite(seconds)) {
            return 0L;
        }
        return (long) (seconds * 1000.0F);
    }

    static int magazineCapacity(ItemStack gun) {
        return TaczBridge.magazineCapacity(gun);
    }

    static boolean isGun(ItemStack stack) {
        return TaczBridge.isGun(stack);
    }

    static boolean isAmmo(ItemStack stack) {
        return TaczBridge.isAmmo(stack);
    }

    static int tierOf(ItemStack stack) {
        return TaczBridge.tierOf(stack);
    }

    /**
     * 服务端权威换弹入口（与 TACZ {@code ClientMessagePlayerReloadGun} 同一路径）。
     *
     * @param player 玩家
     */
    static void startReload(ServerPlayer player) {
        IGunOperator.fromLivingEntity(player).reload();
    }

    static void cancelReload(ServerPlayer player) {
        IGunOperator.fromLivingEntity(player).cancelReload();
    }

    static boolean isReloading(ServerPlayer player) {
        return TaczBridge.reloadStateType(player).isReloading();
    }

    static void loadOne(ServerPlayer player, int target, int cell) {
        TaczBulletSync.loadOne(player, target, cell);
    }

    static void selectLevel(ServerPlayer player, int level) {
        TaczBulletSync.selectLevel(player, level);
    }

    static void selectAmmo(ServerPlayer player, String ammoId, int level) {
        TaczBulletSync.selectAmmo(player, ammoId, level);
    }

    static BulletAmmoEntry highestAvailableAmmo(ServerPlayer player) {
        return BulletAmmoEntry.highest(TaczBulletSync.availableAmmo(player));
    }

    static int highestAvailableLevel(ServerPlayer player) {
        return Math.max(scanHighest(player.getInventory().items),
                scanHighest(player.getInventory().offhand));
    }

    private static int scanHighest(Iterable<ItemStack> stacks) {
        int best = 0;
        for (ItemStack stack : stacks) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            if (TaczBridge.isAmmo(stack) || TaczBridge.isAmmoBox(stack)) {
                best = Math.max(best, BulletTier.clampLevel(TaczBridge.tierOf(stack)));
            }
        }
        return best;
    }
}
