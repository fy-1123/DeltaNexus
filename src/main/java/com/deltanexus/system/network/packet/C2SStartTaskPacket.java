package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端：开始制造任务。
 */
public class C2SStartTaskPacket {

    public final String workbenchId;
    public final String recipeId;

    public C2SStartTaskPacket(String workbenchId, String recipeId) {
        this.workbenchId = workbenchId;
        this.recipeId = recipeId;
    }

    public static void encode(C2SStartTaskPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.workbenchId);
        buf.writeUtf(msg.recipeId);
    }

    public static C2SStartTaskPacket decode(FriendlyByteBuf buf) {
        return new C2SStartTaskPacket(buf.readUtf(), buf.readUtf());
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.TaskHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SStartTaskPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
