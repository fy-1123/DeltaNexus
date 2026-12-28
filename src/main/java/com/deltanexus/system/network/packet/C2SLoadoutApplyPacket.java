package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 行前战备：应用「上次起装」（B11c）。
 *
 * <p>无载荷。<b>「尝试」语义在服务端实现</b>（{@link LoadoutService#applyLast}）：
 * 仓库里有的搬回来、没有的记进缺失清单，结果通过 {@link S2CLoadoutStatePacket} 回给界面。</p>
 */
public class C2SLoadoutApplyPacket {

    public C2SLoadoutApplyPacket() {
    }

    public static void encode(C2SLoadoutApplyPacket msg, FriendlyByteBuf buf) {
        // 无载荷
    }

    public static C2SLoadoutApplyPacket decode(FriendlyByteBuf buf) {
        return new C2SLoadoutApplyPacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.LoadoutHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SLoadoutApplyPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
