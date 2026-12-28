package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 行前战备：保存当前起装（B11c）。
 *
 * <p>无载荷。存的是<b>服务端此刻看到的</b>那一套（装备本体 + 口袋 + 快捷栏），
 * 不接受客户端上传的物品清单——那等于让客户端决定「我的上次起装里有什么」。</p>
 */
public class C2SLoadoutSavePacket {

    public C2SLoadoutSavePacket() {
    }

    public static void encode(C2SLoadoutSavePacket msg, FriendlyByteBuf buf) {
        // 无载荷
    }

    public static C2SLoadoutSavePacket decode(FriendlyByteBuf buf) {
        return new C2SLoadoutSavePacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.LoadoutHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SLoadoutSavePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
