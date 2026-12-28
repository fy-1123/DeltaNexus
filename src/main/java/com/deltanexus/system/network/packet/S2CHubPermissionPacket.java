package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ClientPacketRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：本玩家是否具备管理员（OP2）能力（功能大厅「管理员」页签用）。
 *
 * <p>由 {@link C2SHubPermissionQueryPacket} 触发，服务端按
 * {@code PermissionManager.canUseFeatures(player) && player.hasPermissions(2)} 计算。</p>
 */
public final class S2CHubPermissionPacket {

    public final boolean admin;

    public S2CHubPermissionPacket(boolean admin) {
        this.admin = admin;
    }

    public static void encode(S2CHubPermissionPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.admin);
    }

    public static S2CHubPermissionPacket decode(FriendlyByteBuf buf) {
        return new S2CHubPermissionPacket(buf.readBoolean());
    }

    public static void handle(S2CHubPermissionPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientPacketRegistry.dispatch(msg));
    }
}
