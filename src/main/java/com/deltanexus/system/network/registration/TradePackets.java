package com.deltanexus.system.network.registration;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2STradeAdminActionPacket;
import com.deltanexus.system.network.packet.C2STradeAdminRequestPacket;
import com.deltanexus.system.network.packet.C2STradeAdminSettingsPacket;
import com.deltanexus.system.network.packet.C2STradeBuyPacket;
import com.deltanexus.system.network.packet.C2STradeOpenPacket;
import com.deltanexus.system.network.packet.C2STradeSellPacket;
import com.deltanexus.system.network.packet.S2CTradeAdminStatePacket;
import com.deltanexus.system.network.packet.SyncTradeCatalogPacket;

/** 31期 P2：Trade 域的包表注册（由 {@link PacketHandler#register()} 调用）。 */
public final class TradePackets {

    private TradePackets() {
    }

    public static void register() {
        // 交易行（0.2.0Beta）：打开 / 买入
        PacketHandler.c2s(C2STradeOpenPacket.class,
        C2STradeOpenPacket::encode, C2STradeOpenPacket::decode, C2STradeOpenPacket::handle);
        PacketHandler.c2s(C2STradeBuyPacket.class,
        C2STradeBuyPacket::encode, C2STradeBuyPacket::decode, C2STradeBuyPacket::handle);

        // 交易行（0.2.0Beta）：仓库界面卖出（多槽位）
        PacketHandler.c2s(C2STradeSellPacket.class,
        C2STradeSellPacket::encode, C2STradeSellPacket::decode, C2STradeSellPacket::handle);

        // 交易行目录（0.2.0Beta：打开前/成交后/补货后下发）
        PacketHandler.s2c(SyncTradeCatalogPacket.class,
        SyncTradeCatalogPacket::encode, SyncTradeCatalogPacket::decode, SyncTradeCatalogPacket::handle);

        // 0.6.25：设置 → 交易行管理（快照请求 / 全局设置 / 动作 / 状态包）
        PacketHandler.c2s(C2STradeAdminRequestPacket.class,
        C2STradeAdminRequestPacket::encode, C2STradeAdminRequestPacket::decode,
        C2STradeAdminRequestPacket::handle);
        PacketHandler.s2c(S2CTradeAdminStatePacket.class,
        S2CTradeAdminStatePacket::encode, S2CTradeAdminStatePacket::decode,
        S2CTradeAdminStatePacket::handle);
        PacketHandler.c2s(C2STradeAdminSettingsPacket.class,
        C2STradeAdminSettingsPacket::encode, C2STradeAdminSettingsPacket::decode,
        C2STradeAdminSettingsPacket::handle);
        PacketHandler.c2s(C2STradeAdminActionPacket.class,
        C2STradeAdminActionPacket::encode, C2STradeAdminActionPacket::decode,
        C2STradeAdminActionPacket::handle);

    }
}
