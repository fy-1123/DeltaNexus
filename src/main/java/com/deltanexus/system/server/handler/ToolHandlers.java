package com.deltanexus.system.server.handler;

import com.deltanexus.system.network.packet.C2SToolSelectPacket;
import com.deltanexus.system.tool.ToolSelectionService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** 31期 P2：ToolHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class ToolHandlers {

    private ToolHandlers() {
    }

/**
     * 处理：切回服务端主线程后写物品 NBT。
     *
     * @param msg 包体
     * @param ctx 网络上下文
     */

    public static void handleToolSelect(C2SToolSelectPacket msg, ServerPlayer player) {
        ToolSelectionService.applySelection(player, msg.kind, msg.hand, msg.value);
    }
}
