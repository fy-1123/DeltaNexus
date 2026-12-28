package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端：取消制造中任务。
 *
 * <p>用于工作台总览 UI「制造中」按钮状态：点击取消后服务端移除任务并退还输入材料。</p>
 */
public class C2SCancelTaskPacket {

    public final String workbenchId;
    public final int taskId;

    public C2SCancelTaskPacket(String workbenchId, int taskId) {
        this.workbenchId = workbenchId;
        this.taskId = taskId;
    }

    public static void encode(C2SCancelTaskPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.workbenchId);
        buf.writeVarInt(msg.taskId);
    }

    public static C2SCancelTaskPacket decode(FriendlyByteBuf buf) {
        return new C2SCancelTaskPacket(buf.readUtf(), buf.readVarInt());
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.TaskHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SCancelTaskPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
