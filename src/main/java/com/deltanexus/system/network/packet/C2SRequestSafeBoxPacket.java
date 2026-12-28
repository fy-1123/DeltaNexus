package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端：请求安全箱状态（1.1.0Alpha）。
 *
 * <p>客户端打开背包界面（原版 InventoryScreen）时发送一次，
 * 服务端回复 {@link SyncSafeBoxPacket}（含权限判定，无权时 allowed=false）。</p>
 */
public class C2SRequestSafeBoxPacket {

    public C2SRequestSafeBoxPacket() {
    }

    public static void encode(C2SRequestSafeBoxPacket msg, FriendlyByteBuf buf) {
    }

    public static C2SRequestSafeBoxPacket decode(FriendlyByteBuf buf) {
        return new C2SRequestSafeBoxPacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.WarehouseHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SRequestSafeBoxPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
