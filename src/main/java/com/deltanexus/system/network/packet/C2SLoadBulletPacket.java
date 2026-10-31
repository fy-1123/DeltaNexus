package com.deltanexus.system.network.packet;

import com.deltanexus.system.compat.TaczRuntime;
import com.deltanexus.system.compat.tacz.TaczBulletSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：把光标上的子弹「单发装填」进指定枪械（W7 模块四 · 背包拖拽装填）。
 *
 * <p>交互：在背包界面把子弹拖到某把可装填的枪械上（命中即视为一次装填）。
 * 服务端以玩家当前容器的光标栈为权威弹药来源，校验「该弹药原本能装进这把枪」后
 * 扣 1 发、枪械弹匣 +1 发，并把这一发的等级追加到 {@code dn.MagLevels}（逐发等级）。
 * 未安装 TACZ 时忽略。</p>
 *
 * <ul>
 *   <li>{@link #TARGET_RIG} / {@link #TARGET_BACKPACK}：装备网格格号（枪械在胸挂/背包里）；</li>
 *   <li>{@link #TARGET_MENU}：菜单槽位下标（枪械在原版背包/快捷栏槽里）。</li>
 * </ul>
 */
public class C2SLoadBulletPacket {

    /** 胸挂网格。 */
    public static final int TARGET_RIG = 0;
    /** 背包网格。 */
    public static final int TARGET_BACKPACK = 1;
    /** 当前菜单槽位。 */
    public static final int TARGET_MENU = 2;

    /** 目标容器类型。 */
    public final int target;
    /** 网格格号 / 菜单槽位下标。 */
    public final int cell;

    public C2SLoadBulletPacket(int target, int cell) {
        this.target = target;
        this.cell = cell;
    }

    public static void encode(C2SLoadBulletPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.target);
        buf.writeVarInt(msg.cell);
    }

    public static C2SLoadBulletPacket decode(FriendlyByteBuf buf) {
        return new C2SLoadBulletPacket(buf.readVarInt(), buf.readVarInt());
    }

    public static void handle(C2SLoadBulletPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!TaczRuntime.taczLoaded()) {
                return;
            }
            TaczBulletSync.loadOne(player, msg.target, msg.cell);
        });
    }
}
