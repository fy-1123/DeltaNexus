package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求 DFS 改枪台兑换规则快照（0.6.0Beta，游戏内配置页用）。
 *
 * <p>与 {@link C2SDoorConfigRequestPacket} 同一个理由：配置文件只存在于服务端
 * （{@code config/deltanexus/dfs/dfs_workbench.json}），ModularUI 界面在构造期就要把控件建出来，
 * 所以流程是「先请求 → 收到数据 → 再打开界面」，见 {@code ClientConfigCommand#openDfs}。</p>
 *
 * <p>权限：玩家功能开关 + OP2。无权限的玩家收到的是默认快照，界面会提示需要管理员权限。</p>
 */
public class C2SDfsWorkbenchConfigRequestPacket {

    public C2SDfsWorkbenchConfigRequestPacket() {
    }

    public static void encode(C2SDfsWorkbenchConfigRequestPacket msg, FriendlyByteBuf buf) {
        // 无字段
    }

    public static C2SDfsWorkbenchConfigRequestPacket decode(FriendlyByteBuf buf) {
        return new C2SDfsWorkbenchConfigRequestPacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.DfsWorkbenchHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SDfsWorkbenchConfigRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
