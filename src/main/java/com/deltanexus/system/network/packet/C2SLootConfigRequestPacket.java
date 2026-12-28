package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;
import com.deltanexus.system.loot.LootConfig;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求战利品表清单（0.6.0Beta / W19，游戏内配置页用）。
 *
 * <p>客户端<b>没有</b> {@code tables.json}（配置是服务端权威的，见 {@code LootConfig}），
 * 所以游戏内配置页必须先把「有哪些表、每张表的标题 / 冷却 / 全服共享」要过来。
 * 服务端回 {@link S2CLootTablesPacket}。</p>
 *
 * <p>为什么不是「打开界面时顺带查」：界面在客户端构造期就要把控件建出来（{@code buildUI}
 * 在 {@code CustomModularScreen} 构造器里被调用一次），拿不到数据就只能建个空壳。
 * 因此流程是「先请求 → 收到数据 → 再打开界面」，见 {@code ClientConfigCommand}。</p>
 *
 * <p>权限：玩家功能开关 + OP2（与其它管理包一致）。无权限的玩家收到的是空清单，
 * 界面会提示「需要管理员权限」而不是显示别人的配置。</p>
 */
public class C2SLootConfigRequestPacket {

    public C2SLootConfigRequestPacket() {
    }

    public static void encode(C2SLootConfigRequestPacket msg, FriendlyByteBuf buf) {
        // 无字段
    }

    public static C2SLootConfigRequestPacket decode(FriendlyByteBuf buf) {
        return new C2SLootConfigRequestPacket();
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.LootHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SLootConfigRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
