package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端：请求工作台总览数据（任务二全屏 UI 打开时发送）。
 */
public class C2SRequestWorkbenchDataPacket {

    public C2SRequestWorkbenchDataPacket() {
    }

    public static void encode(C2SRequestWorkbenchDataPacket msg, FriendlyByteBuf buf) {
    }

    public static C2SRequestWorkbenchDataPacket decode(FriendlyByteBuf buf) {
        return new C2SRequestWorkbenchDataPacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.TaskHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SRequestWorkbenchDataPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
