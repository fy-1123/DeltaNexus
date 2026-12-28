package com.deltanexus.system.network.registration;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SLootConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SLootTableDetailRequestPacket;
import com.deltanexus.system.network.packet.C2SLootTableEditPacket;
import com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket;
import com.deltanexus.system.network.packet.C2SSetLootTableLootListPacket;
import com.deltanexus.system.network.packet.S2CLootTableDetailPacket;
import com.deltanexus.system.network.packet.S2CLootTablesPacket;
import com.deltanexus.system.network.packet.S2COpenLootConfigPacket;

/** 31期 P2：Loot 域的包表注册（由 {@link PacketHandler#register()} 调用）。 */
public final class LootPackets {

    private LootPackets() {
    }

    public static void register() {
        // W19：游戏内战利品配置页改表级字段（容器标题 / 冷却秒数 / 全服共享）
        PacketHandler.c2s(C2SSetLootTableFieldsPacket.class,
        C2SSetLootTableFieldsPacket::encode, C2SSetLootTableFieldsPacket::decode,
        C2SSetLootTableFieldsPacket::handle);

        // W19：游戏内战利品配置页拉取表清单（客户端没有 tables.json，先请求再开界面）
        PacketHandler.c2s(C2SLootConfigRequestPacket.class,
        C2SLootConfigRequestPacket::encode, C2SLootConfigRequestPacket::decode,
        C2SLootConfigRequestPacket::handle);
        PacketHandler.s2c(S2CLootTablesPacket.class,
        S2CLootTablesPacket::encode, S2CLootTablesPacket::decode,
        S2CLootTablesPacket::handle);

        // W19：绑定器物品「潜行 + 手持右键」打开战利品配置页（服务端不能直接开客户端界面）
        PacketHandler.s2c(S2COpenLootConfigPacket.class,
        S2COpenLootConfigPacket::encode, S2COpenLootConfigPacket::decode,
        S2COpenLootConfigPacket::handle);

        // W19：游戏内条目编辑（拉一张表的完整 loot_list / 整棵写回）
        PacketHandler.c2s(C2SLootTableDetailRequestPacket.class,
        C2SLootTableDetailRequestPacket::encode, C2SLootTableDetailRequestPacket::decode,
        C2SLootTableDetailRequestPacket::handle);
        PacketHandler.s2c(S2CLootTableDetailPacket.class,
        S2CLootTableDetailPacket::encode, S2CLootTableDetailPacket::decode,
        S2CLootTableDetailPacket::handle);
        PacketHandler.c2s(C2SSetLootTableLootListPacket.class,
        C2SSetLootTableLootListPacket::encode, C2SSetLootTableLootListPacket::decode,
        C2SSetLootTableLootListPacket::handle);
        PacketHandler.c2s(C2SLootTableEditPacket.class,
        C2SLootTableEditPacket::encode, C2SLootTableEditPacket::decode,
        C2SLootTableEditPacket::handle);

    }
}
