package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端：点击跨格物品的非左上角格（占位物格）时，将主物品整件捡起到光标。
 *
 * <p>0.3.0Beta：点击占位物格已由「菜单入口 + 屏幕入口」统一重定向到主格，
 * 正常客户端不再发送本包；保留它是为了兼容旧客户端与外部集成。服务端校验同步补强：
 * 容器必须启用网格、光标必须为空、主格按<b>容器索引</b>解析（不再当菜单索引用）。</p>
 */
public class C2SPickupGridStackPacket {

    public final int slotIndex;

    public C2SPickupGridStackPacket(int slotIndex) {
        this.slotIndex = slotIndex;
    }

    public static void encode(C2SPickupGridStackPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.slotIndex);
    }

    public static C2SPickupGridStackPacket decode(FriendlyByteBuf buf) {
        return new C2SPickupGridStackPacket(buf.readVarInt());
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.GridHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SPickupGridStackPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
