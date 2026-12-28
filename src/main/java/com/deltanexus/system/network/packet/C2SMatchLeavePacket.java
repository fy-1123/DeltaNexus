package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：离开当前战局（协议 dn4 新增）。
 *
 * <p>服务端反查玩家所在战局：</p>
 * <ul>
 *   <li>战局处于 RUNNING 且 {@code global.json.raid.allow_manual_leave=false} 时拒绝
 *       （方案 §2.4：摸金默认禁止战斗中手动离开，避免「打不过就退」）；</li>
 *   <li>允许离开则移除登记、把玩家送回主世界出生点、清空客户端 HUD。</li>
 * </ul>
 */
public class C2SMatchLeavePacket {

    public C2SMatchLeavePacket() {
    }

    public static void encode(C2SMatchLeavePacket msg, FriendlyByteBuf buf) {
        // 无载荷
    }

    public static C2SMatchLeavePacket decode(FriendlyByteBuf buf) {
        return new C2SMatchLeavePacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.MatchHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SMatchLeavePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
