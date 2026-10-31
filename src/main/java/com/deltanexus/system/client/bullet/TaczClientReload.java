package com.deltanexus.system.client.bullet;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.bullet.BulletTaczAccess;
import com.deltanexus.system.compat.TaczRuntime;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SBulletReloadRequestPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * 客户端 TACZ 换弹触发（W11 需求①「换弹没有第一人称动画/音效」的根因修复）。
 *
 * <p><b>根因</b>：TACZ 的第一人称换弹动画与音效只在客户端
 * {@code com.tacz.guns.client.gameplay.LocalPlayerReload#reload()} 里触发；
 * 服务端 {@code IGunOperator#reload()} 只推进服务端状态机与第三人称同步，
 * <b>不会</b>播放 viewmodel 动画。旧实现由服务端 {@code startReload} 发起换弹，
 * 所以玩家看不到动画、听不到声音。</p>
 *
 * <p><b>修法</b>：短按 R / 轮盘确认时，客户端先发本模组的「选级」包
 * （{@link C2SBulletReloadRequestPacket}，服务端只写选中等级、不再启动换弹），
 * 再用 TACZ 客户端 API {@code IClientPlayerGunOperator#reload()} 触发本地动画，
 * 该方法内部会自行把 {@code ClientMessagePlayerReloadGun} 发给服务端由 TACZ 走它自己的
 * 服务端换弹流程。</p>
 *
 * <p><b>顺序为什么重要</b>：Forge 的 {@code SimpleChannel} 保序，而服务端
 * {@code GunReloadEvent}（本模组 {@code TaczBulletEvents#onGunReload} 在这里按选中等级重排弹药）
 * 是在收到 TACZ 的换弹包时才触发的。因此选级包必须<b>先</b>发出，否则服务端会按旧等级装填。</p>
 *
 * <p><b>只触发一次</b>：本类的 {@link #selectThenReload(int)} 是唯一入口，短按与轮盘确认都走它；
 * 长按期间不会再发第二次。TACZ 自身的 R 键在 {@code BulletReloadKeyHandler} 里已解绑，
 * 所以同一次按键只会有一次 TACZ 换弹。</p>
 *
 * <p>仅客户端加载：本类在 {@code client} 包内，服务端专用环境不会触碰；
 * 且所有 TACZ 类型调用都被 {@link TaczRuntime#taczLoaded()} 与 {@code try/catch(LinkageError)}
 * 双重保护，未安装 TACZ 时安全跳过。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class TaczClientReload {

    private TaczClientReload() {
    }

    /**
     * 先同步选中等级，再触发客户端 TACZ 换弹（动画 + 音效）。
     *
     * @param level 目标等级（{@code <= 0} 表示「按客户端已知最高可用等级」，由服务端兜底选择）
     * @return 是否真正触发了换弹（主手不是 TACZ 枪 / 未装 TACZ → {@code false}）
     */
    public static boolean selectThenReload(int level) {
        return selectThenReload("", level);
    }

    /**
     * 先同步选中的「弹种 × 等级」，再触发客户端 TACZ 换弹（W13 #7）。
     *
     * <p>同一等级可以有多条不同数值的 tier（配置用 {@code items[]} 区分弹种），所以换弹必须带上弹种，
     * 否则服务端只能按等级装填、两个同等级不同弹种会被混为一谈。{@code ammoId} 为空时退回旧语义。</p>
     *
     * @param ammoId 目标弹种 id（null/空白 → 只按等级）
     * @param level  目标等级（{@code <= 0} 表示由服务端挑最高可用条目）
     * @return 是否真正触发了换弹（主手不是 TACZ 枪 / 未装 TACZ → {@code false}）
     */
    public static boolean selectThenReload(String ammoId, int level) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.player == null) {
            return false;
        }
        if (!TaczRuntime.taczLoaded()) {
            return false;
        }
        // 1) 先发选级包（TCP 保序：必须排在 TACZ 自己的换弹包之前）
        PacketHandler.sendToServer(new C2SBulletReloadRequestPacket(ammoId, level));
        // 2) 再触发客户端换弹；主手不是枪时 TACZ 自己会直接 return，这里提前判掉避免无意义发包
        return reloadLocal(minecraft);
    }

    /**
     * 只触发客户端 TACZ 换弹（不发本模组的选级包）。
     *
     * @return 是否成功调用到 TACZ 客户端换弹入口
     */
    public static boolean reloadLocal(Minecraft minecraft) {
        if (minecraft == null || !TaczRuntime.taczLoaded()) {
            return false;
        }
        LocalPlayer player = minecraft.player;
        if (player == null || player.isSpectator()) {
            return false;
        }
        ItemStack mainHand = player.getMainHandItem();
        if (mainHand.isEmpty() || !BulletTaczAccess.isGun(mainHand)) {
            return false;
        }
        try {
            // 客户端换弹入口：内部播放 viewmodel 动画/音效，并把 ClientMessagePlayerReloadGun 发给服务端
            com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator
                    .fromLocalPlayer(player)
                    .reload();
            return true;
        } catch (LinkageError | RuntimeException e) {
            DeltaNexus.LOGGER.debug("[DN] 客户端换弹触发失败：{}", e.toString());
            return false;
        }
    }

    /**
     * 主手是否持有 TACZ 枪（未装 TACZ → {@code false}）。
     *
     * <p>供按键处理器做「无枪时长按 R 不生效」的门禁，避免重复实现软依赖判定。</p>
     *
     * @param minecraft 客户端实例（可 {@code null}）
     * @return 主手为 TACZ 枪械时 {@code true}
     */
    public static boolean hasGunInMainHand(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || !TaczRuntime.taczLoaded()) {
            return false;
        }
        try {
            return BulletTaczAccess.isGun(minecraft.player.getMainHandItem());
        } catch (LinkageError | RuntimeException e) {
            return false;
        }
    }
}
