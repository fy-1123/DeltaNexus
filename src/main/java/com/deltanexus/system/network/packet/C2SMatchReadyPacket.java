package com.deltanexus.system.network.packet;

import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.Optional;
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

    public static void handle(C2SMatchReadyPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                return;
            }
            Optional<MatchInstance> own = MatchManager.byPlayer(player.getUUID());
            if (own.isEmpty()) {
                return;
            }
            MatchInstance instance = own.get();
            if (!instance.setReady(player.getUUID(), msg.ready)) {
                return;
            }
            long now = System.currentTimeMillis();
            PacketHandler.sendToPlayer(player, S2CMatchStatePacket.of(instance, player.getUUID(), now));
            // B10d（用户 m06261「准备之后也是 0/16」）：准备状态也算大厅可见状态，同样主动刷新列表。
            S2CMatchListPacket.broadcast(player.getServer(), instance.type());
        });
    }
}
