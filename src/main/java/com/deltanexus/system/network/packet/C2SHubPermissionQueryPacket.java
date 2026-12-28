package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：打开功能大厅时询问本玩家是否具备管理员（OP2）能力。
 *
 * <p>专用服务器不会把 OP 等级同步给客户端（{@code LocalPlayer.hasPermissions(2)} 恒为 0，
 * 只有单人内置服务器会写 {@code permissionLevel}），所以在专用服务器上不能靠客户端权限字段
 * 决定「管理员」页签显不显示，只能问服务端。</p>
 */
public class C2SHubPermissionQueryPacket {

    public C2SHubPermissionQueryPacket() {
    }

    public static void encode(C2SHubPermissionQueryPacket msg, FriendlyByteBuf buf) {
    }

    public static C2SHubPermissionQueryPacket decode(FriendlyByteBuf buf) {
        return new C2SHubPermissionQueryPacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.HubHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SHubPermissionQueryPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
