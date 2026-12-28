package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求「基本设置」快照（0.6.25，设置 → 基本设置）。
 *
 * <p>请求者无 OP2 时仍回包（界面只读），由客户端决定能否编辑；与 DFS 配置页同一套口径。</p>
 */
public class C2SBasicSettingsRequestPacket {

    public C2SBasicSettingsRequestPacket() {
    }

    public static void encode(C2SBasicSettingsRequestPacket msg, FriendlyByteBuf buf) {
    }

    public static C2SBasicSettingsRequestPacket decode(FriendlyByteBuf buf) {
        return new C2SBasicSettingsRequestPacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.BasicSettingsHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SBasicSettingsRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
