package com.deltanexus.system.network.packet;

import com.deltanexus.system.compat.TaczRuntime;
import com.deltanexus.system.compat.tacz.TaczBulletSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：切换玩家选中的子弹（W7 模块四；W13 #7 起带弹种）。
 *
 * <p>玩家按子弹切换键时，客户端从「可用条目（弹种 × 等级）」里算出下一个条目并发送本包；
 * 服务端校验后写入选择表并回发 {@link S2CBulletLevelsPacket}。未安装 TACZ 时本包直接忽略
 * （弹夹/分级系统降级）。</p>
 *
 * <p><b>W13 #7</b>：同一等级可以有多条不同数值的 tier（用 {@code items[]} 区分弹种），
 * 所以选择必须带上弹种 id；{@code ammoId} 为空串时退回旧的「只按等级」语义。</p>
 */
public class C2SSelectBulletLevelPacket {

    /** 目标弹种 id（空串 = 未指定，只按等级）。 */
    public final String ammoId;

    /** 目标等级（1..16）。 */
    public final int level;

    /** 兼容构造器：只按等级选择。 */
    public C2SSelectBulletLevelPacket(int level) {
        this("", level);
    }

    /**
     * @param ammoId 目标弹种 id（null → 空串）
     * @param level  目标等级（1..16）
     */
    public C2SSelectBulletLevelPacket(String ammoId, int level) {
        this.ammoId = ammoId == null ? "" : ammoId;
        this.level = level;
    }

    public static void encode(C2SSelectBulletLevelPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.ammoId);
        buf.writeVarInt(Math.max(0, msg.level));
    }

    public static C2SSelectBulletLevelPacket decode(FriendlyByteBuf buf) {
        String ammoId = buf.readUtf(64);
        return new C2SSelectBulletLevelPacket(ammoId, buf.readVarInt());
    }

    public static void handle(C2SSelectBulletLevelPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!TaczRuntime.taczLoaded()) {
                return;
            }
            TaczBulletSync.selectAmmo(player, msg.ammoId, msg.level);
        });
    }
}
