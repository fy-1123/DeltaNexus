package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求门禁配置快照（0.6.0Beta B2，游戏内配置页用）。
 *
 * <p>与 {@link C2SLootConfigRequestPacket} 同一个理由：{@code doors.json} 只存在于服务端
 * （{@code saves/<世界>/deltanexus/doors.json}），客户端连「有哪些受管门、有哪些卡定义」都不知道，
 * 而 ModularUI 界面在构造期就要把控件建出来。所以流程是「先请求 → 收到数据 → 再打开界面」，
 * 见 {@code ClientConfigCommand#openDoor}。</p>
 *
 * <p>权限：玩家功能开关 + OP2（与其它管理包一致）。无权限的玩家收到的是空快照，
 * 界面会提示「需要管理员权限」而不是显示别人的配置。</p>
 */
public class C2SDoorConfigRequestPacket {

    public C2SDoorConfigRequestPacket() {
    }

    public static void encode(C2SDoorConfigRequestPacket msg, FriendlyByteBuf buf) {
        // 无字段
    }

    public static C2SDoorConfigRequestPacket decode(FriendlyByteBuf buf) {
        return new C2SDoorConfigRequestPacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.DoorHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SDoorConfigRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
