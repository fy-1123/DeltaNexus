package com.deltanexus.system.network.registration;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SToolSelectPacket;
import com.deltanexus.system.network.packet.GiveItemPacket;
import com.deltanexus.system.network.packet.OpenScreenPacket;
import com.deltanexus.system.network.packet.S2CToolPanelPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket;

/** 31期 P2：Tool 域的包表注册（由 {@link PacketHandler#register()} 调用）。 */
public final class ToolPackets {

    private ToolPackets() {
    }

    public static void register() {
        // 服务端 -> 客户端
        PacketHandler.s2c(OpenScreenPacket.class, OpenScreenPacket::encode, OpenScreenPacket::decode, OpenScreenPacket::handle);
        PacketHandler.s2c(GiveItemPacket.class, GiveItemPacket::encode, GiveItemPacket::decode, GiveItemPacket::handle);

        // W7 模块四：子弹等级状态（选中等级 + 背包可用等级集合）
        // W10 需求①：压弹进度（总耗时毫秒；0 = 结束）
        // W11：配置辅助物品的右键选择界面（S2C 选项列表 / C2S 回传选择）
        PacketHandler.c2s(C2SToolSelectPacket.class,
        C2SToolSelectPacket::encode, C2SToolSelectPacket::decode, C2SToolSelectPacket::handle);
        PacketHandler.s2c(S2CToolSelectOptionsPacket.class,
        S2CToolSelectOptionsPacket::encode, S2CToolSelectOptionsPacket::decode,
        S2CToolSelectOptionsPacket::handle);
        PacketHandler.s2c(S2CToolPanelPacket.class,
        S2CToolPanelPacket::encode, S2CToolPanelPacket::decode,
        S2CToolPanelPacket::handle);

    }
}
