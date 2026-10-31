package com.deltanexus.system.network.packet;

import com.deltanexus.system.bullet.BulletAmmoEntry;
import com.deltanexus.system.bullet.BulletTaczAccess;
import com.deltanexus.system.bullet.BulletTier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：同步「本次要装填哪种子弹」（W10 需求 ③ 短按 R；W11 需求①改义；W13 #7 带弹种）。
 *
 * <p><b>W11 起本包只选级、不换弹</b>：TACZ 的第一人称换弹动画/音效只在客户端
 * {@code LocalPlayerReload#reload()} 触发，服务端 {@code IGunOperator#reload()} 不会播动画。
 * 因此换弹改由客户端在发完本包后调用 TACZ 客户端换弹入口完成
 * （见 {@code client/bullet/TaczClientReload}）；服务端这里只负责把「选中子弹」写进
 * {@code BulletService} 并同步回客户端。</p>
 *
 * <p><b>顺序约定（TCP 保序）</b>：客户端必须<b>先</b>发本包、<b>再</b>触发 TACZ 换弹，
 * 这样服务端处理 TACZ 的换弹包时（{@code GunReloadEvent} → 本模组按选中子弹重排弹药）
 * 读到的已经是新选择。</p>
 *
 * <ul>
 *   <li>{@code level > 0} 且 {@code ammoId} 非空：按「弹种 × 等级」选择（W13 #7）；</li>
 *   <li>{@code level > 0} 且 {@code ammoId} 为空：退回旧「只按等级」选择；</li>
 *   <li>{@code level <= 0}：服务端自行挑最高可用条目并同步。</li>
 * </ul>
 *
 * <p>未安装 TACZ 时服务端直接忽略。</p>
 */
public class C2SBulletReloadRequestPacket {

    /** 目标弹种 id（空串 = 未指定，只按等级）。 */
    public final String ammoId;

    /** 目标等级（{@code <=0} = 由服务端挑最高可用条目）。 */
    public final int level;

    /** 兼容构造器：只按等级请求。 */
    public C2SBulletReloadRequestPacket(int level) {
        this("", level);
    }

    /**
     * @param ammoId 目标弹种 id（null → 空串）
     * @param level  目标等级（{@code <=0} = 服务端挑最高）
     */
    public C2SBulletReloadRequestPacket(String ammoId, int level) {
        this.ammoId = ammoId == null ? "" : ammoId;
        this.level = level;
    }

    public static void encode(C2SBulletReloadRequestPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.ammoId);
        buf.writeVarInt(Math.max(0, msg.level));
    }

    public static C2SBulletReloadRequestPacket decode(FriendlyByteBuf buf) {
        String ammoId = buf.readUtf(64);
        return new C2SBulletReloadRequestPacket(ammoId, buf.readVarInt());
    }

    public static void handle(C2SBulletReloadRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!BulletTaczAccess.available()) {
                return;
            }
            int level = msg.level;
            if (level > 0) {
                if (msg.ammoId == null || msg.ammoId.isBlank()) {
                    BulletTaczAccess.selectLevel(player, BulletTier.clampLevel(level));
                } else {
                    BulletTaczAccess.selectAmmo(player, msg.ammoId, BulletTier.clampLevel(level));
                }
                return;
            }
            // 短按（level<=0）：优先装填当前最高等级子弹
            BulletAmmoEntry highest = BulletTaczAccess.highestAvailableAmmo(player);
            if (highest != null) {
                if (highest.ammoId().isEmpty()) {
                    BulletTaczAccess.selectLevel(player, highest.level());
                } else {
                    BulletTaczAccess.selectAmmo(player, highest.ammoId(), highest.level());
                }
                return;
            }
            int highestLevel = BulletTaczAccess.highestAvailableLevel(player);
            if (highestLevel > 0) {
                BulletTaczAccess.selectLevel(player, highestLevel);
            }
        });
    }
}
