package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求队伍列表（0.6.0Beta B11a，用户 m08885 第 2 条）。
 *
 * <p>无载荷。打开队伍界面时发一次；界面里点「刷新」再发一次。
 * 服务端回 {@link S2CPartyListPacket} + 自己的 {@link S2CPartyStatePacket}（如果有队）。</p>
 */
public class C2SPartyListQueryPacket {

    public C2SPartyListQueryPacket() {
    }

    public static void encode(C2SPartyListQueryPacket msg, FriendlyByteBuf buf) {
        // 无载荷
    }

    public static C2SPartyListQueryPacket decode(FriendlyByteBuf buf) {
        return new C2SPartyListQueryPacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.PartyHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SPartyListQueryPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
