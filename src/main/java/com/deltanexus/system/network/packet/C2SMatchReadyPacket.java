package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;
import com.deltanexus.system.match.core.MatchManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：设置自己的准备状态（协议 dn4 新增；大厅界面「准备」按钮）。
 *
 * <p>服务端从 {@code MatchManager.byPlayer} 反查玩家所在战局，避免客户端传入可伪造的 matchId。
 * 仅 IDLE/QUEUED/PREPARING 阶段接受（开局后准备无意义）；成功回 {@link S2CMatchStatePacket}
 * 便于客户端刷新倒计时/状态。</p>
 */
public class C2SMatchReadyPacket {

    /** true = 已准备；false = 取消准备。 */
    public final boolean ready;

    public C2SMatchReadyPacket(boolean ready) {
        this.ready = ready;
    }

    public static void encode(C2SMatchReadyPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.ready);
    }

    public static C2SMatchReadyPacket decode(FriendlyByteBuf buf) {
        return new C2SMatchReadyPacket(buf.readBoolean());
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.MatchHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SMatchReadyPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
