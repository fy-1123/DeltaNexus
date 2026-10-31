package com.deltanexus.system.network.packet;

import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

/**
 * 客户端 -&gt; 服务端：切换「点位显示」开关（0.6.0Beta W12 点位显示系统，C2S）。
 *
 * <p>空包体：玩家点一下客户端开关（命令 {@code /dnpoints} 或以后接的键位）就发一条，
 * 服务端在 {@code PointMarkerService} 里翻转该玩家的开关，然后<b>立刻回推一条
 * {@link PointMarkersPacket}</b>：开 → 点位列表；关 → 空列表（客户端随即清屏）。
 * 这样一个「开关」只需要一个包，不需要服务端记「要不要显示」以外的任何状态。</p>
 *
 * <p>开关存在玩家的持久化 NBT（{@code dn.point.markers}）里，跨重登保留；
 * 权限等级 &lt; 2 的玩家即使发本包也只会收到一条提示，服务端不会下发点位。</p>
 *
 * <p><b>注册</b>：由 Lead 在 {@code PacketHandler#register()} 追加一行
 * {@code c2s(PointMarkersTogglePacket.class, PointMarkersTogglePacket::encode,
 * PointMarkersTogglePacket::decode, PointMarkersTogglePacket::handle);}。</p>
 */
public final class PointMarkersTogglePacket {

    /**
     * 编码（无字段）。
     *
     * @param msg 包体
     * @param buf 目标缓冲
     */
    public static void encode(PointMarkersTogglePacket msg, FriendlyByteBuf buf) {
        // 无字段
    }

    /**
     * 解码（无字段）。
     *
     * @param buf 源缓冲
     * @return 包体
     */
    public static PointMarkersTogglePacket decode(FriendlyByteBuf buf) {
        return new PointMarkersTogglePacket();
    }

    /**
     * 处理：切到服务端主线程后翻转开关并回推点位。
     *
     * @param msg 包体
     * @param ctx 网络上下文
     */
    public static void handle(PointMarkersTogglePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> com.deltanexus.system.tool.PointMarkerService.toggle(player));
    }
}
