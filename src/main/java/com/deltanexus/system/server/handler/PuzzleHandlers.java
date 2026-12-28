package com.deltanexus.system.server.handler;

import com.deltanexus.system.container.PuzzleSessionService;
import com.deltanexus.system.network.packet.C2SPuzzleSolvedPacket;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** 31期 P2：PuzzleHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class PuzzleHandlers {

    private PuzzleHandlers() {
    }

    public static void handlePuzzleSolved(C2SPuzzleSolvedPacket msg, ServerPlayer player) {
        PuzzleSessionService.solve(player, msg.token, msg.answer);
    }
}
