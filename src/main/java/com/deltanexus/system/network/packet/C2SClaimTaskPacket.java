package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端：领取已完成任务。
 */
public class C2SClaimTaskPacket {

    public final String workbenchId;
    public final int taskId;

    public C2SClaimTaskPacket(String workbenchId, int taskId) {
        this.workbenchId = workbenchId;
        this.taskId = taskId;
    }

    public static void encode(C2SClaimTaskPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.workbenchId);
        buf.writeVarInt(msg.taskId);
    }

    public static C2SClaimTaskPacket decode(FriendlyByteBuf buf) {
        return new C2SClaimTaskPacket(buf.readUtf(), buf.readVarInt());
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.TaskHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SClaimTaskPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
