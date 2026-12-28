package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端：请求仓库升级。
 *
 * <p>体验优先：升级点击不受网络限流约束（避免误吞玩家操作），
 * 服务端仍以配置/材料校验兜底。</p>
 */
public class C2SUpgradeWarehousePacket {

    public C2SUpgradeWarehousePacket() {
    }

    public static void encode(C2SUpgradeWarehousePacket msg, FriendlyByteBuf buf) {
    }

    public static C2SUpgradeWarehousePacket decode(FriendlyByteBuf buf) {
        return new C2SUpgradeWarehousePacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.WarehouseHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SUpgradeWarehousePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
