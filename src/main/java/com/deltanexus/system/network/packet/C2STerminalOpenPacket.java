package com.deltanexus.system.network.packet;

import com.deltanexus.system.server.TerminalService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -> 服务端：请求打开 P 键终端面板（{@code TerminalScreen}）。
 *
 * <p>面板里全是配置入口，所以打开权限由服务端判定（OP 2），
 * 通过后回 {@link OpenScreenPacket#SCREEN_TERMINAL} 让客户端开界面；
 * 不足时只在聊天栏回一条提示。</p>
 */
public class C2STerminalOpenPacket {

    public C2STerminalOpenPacket() {
    }

    public static void encode(C2STerminalOpenPacket msg, FriendlyByteBuf buf) {
    }

    public static C2STerminalOpenPacket decode(FriendlyByteBuf buf) {
        return new C2STerminalOpenPacket();
    }

    public static void handle(C2STerminalOpenPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, TerminalService::requestOpen);
    }
}
