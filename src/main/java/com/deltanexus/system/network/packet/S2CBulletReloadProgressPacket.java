package com.deltanexus.system.network.packet;

import com.deltanexus.system.client.ClientBulletState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：压弹进度（W10 · 需求 ①）。
 *
 * <p>服务端是压弹时长的唯一权威：开始压弹时下发总耗时 {@code totalMs > 0}，
 * 客户端本地按真实时间倒计时并在 HUD 上画进度条；装填完成/放弃时下发 {@code 0} 清除。</p>
 *
 * <p>只影响显示，不参与任何判定 —— 客户端改包最多让进度条错乱，无法缩短服务端等待。</p>
 */
public class S2CBulletReloadProgressPacket {

    /** 本次压弹总耗时（毫秒；{@code 0} = 结束/清除）。 */
    public final int totalMs;

    public S2CBulletReloadProgressPacket(int totalMs) {
        this.totalMs = Math.max(0, totalMs);
    }

    public static void encode(S2CBulletReloadProgressPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.totalMs);
    }

    public static S2CBulletReloadProgressPacket decode(FriendlyByteBuf buf) {
        return new S2CBulletReloadProgressPacket(buf.readVarInt());
    }

    public static void handle(S2CBulletReloadProgressPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientBulletState.setReloadProgress(msg.totalMs));
    }
}
