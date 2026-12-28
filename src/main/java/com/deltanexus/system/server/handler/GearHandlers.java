package com.deltanexus.system.server.handler;

import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.network.packet.C2SGearWindowClickPacket;
import com.deltanexus.system.network.packet.C2SOpenGearPacket;
import com.deltanexus.system.network.packet.C2SOpenGearWindowPacket;
import com.deltanexus.system.network.packet.C2SOverlayClickPacket;
import com.deltanexus.system.server.GearGridService;
import com.deltanexus.system.server.GearService;
import com.deltanexus.system.server.GearWindowService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** 31期 P2：GearHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class GearHandlers {

    private GearHandlers() {
    }

    public static void handleGearWindowClick(C2SGearWindowClickPacket msg, ServerPlayer player) {
        GearWindowService.click(player, msg.rootType, msg.rootRef, msg.path, msg.cell, msg.button, msg.shift);
    }

    public static void handleOpenGear(C2SOpenGearPacket msg, ServerPlayer player) {
        GearKind kind = GearKind.values()[msg.kindOrdinal];
        // 左键点装备槽：装上去（不打开独立界面）
        GearService.equipFromCursor(player, kind);
    }

    public static void handleOpenGearWindow(C2SOpenGearWindowPacket msg, ServerPlayer player) {
        GearWindowService.open(player, msg.rootType, msg.rootRef, msg.path);
    }

    public static void handleOverlayClick(C2SOverlayClickPacket msg, ServerPlayer player) {
        GearGridService.handleOverlayClick(player, msg.target, msg.index, msg.button, msg.shift);
    }
}
