package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端：刷新制造台（被动计算，非 Tick 轮询）。
 */
public class C2SRefreshTasksPacket {

    public final String workbenchId;

    public C2SRefreshTasksPacket(String workbenchId) {
        this.workbenchId = workbenchId;
    }

    public static void encode(C2SRefreshTasksPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.workbenchId);
    }

    public static C2SRefreshTasksPacket decode(FriendlyByteBuf buf) {
        return new C2SRefreshTasksPacket(buf.readUtf());
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.TaskHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SRefreshTasksPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
