package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端：特勤处「补全缺失材料」（0.5.1Beta / P12）。
 *
 * <p>服务端按下一级升级所需的缺失材料，从交易行自动买入并放入仓库。
 * {@code safeBox=true} 表示处理安全箱升级，否则处理仓库升级。</p>
 */
public class C2SCompleteMissingItemsPacket {

    /** true = 安全箱升级；false = 仓库升级。 */
    public final boolean safeBox;

    public C2SCompleteMissingItemsPacket(boolean safeBox) {
        this.safeBox = safeBox;
    }

    public static void encode(C2SCompleteMissingItemsPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.safeBox);
    }

    public static C2SCompleteMissingItemsPacket decode(FriendlyByteBuf buf) {
        return new C2SCompleteMissingItemsPacket(buf.readBoolean());
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.TaskHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SCompleteMissingItemsPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
