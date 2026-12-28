package com.deltanexus.system.network.registration;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SSpawnerAdminActionPacket;
import com.deltanexus.system.network.packet.C2SSpawnerAdminRequestPacket;
import com.deltanexus.system.network.packet.S2COpenSpawnerAdminPacket;
import com.deltanexus.system.network.packet.S2CSpawnerAdminPacket;

/** 31期 P2：Spawner 域的包表注册（由 {@link PacketHandler#register()} 调用）。 */
public final class SpawnerPackets {

    private SpawnerPackets() {
    }

    public static void register() {
        PacketHandler.c2s(C2SSpawnerAdminRequestPacket.class,
        C2SSpawnerAdminRequestPacket::encode, C2SSpawnerAdminRequestPacket::decode,
        C2SSpawnerAdminRequestPacket::handle);
        PacketHandler.c2s(C2SSpawnerAdminActionPacket.class,
        C2SSpawnerAdminActionPacket::encode, C2SSpawnerAdminActionPacket::decode,
        C2SSpawnerAdminActionPacket::handle);
        PacketHandler.s2c(S2CSpawnerAdminPacket.class,
        S2CSpawnerAdminPacket::encode, S2CSpawnerAdminPacket::decode,
        S2CSpawnerAdminPacket::handle);
        PacketHandler.s2c(S2COpenSpawnerAdminPacket.class,
        S2COpenSpawnerAdminPacket::encode, S2COpenSpawnerAdminPacket::decode,
        S2COpenSpawnerAdminPacket::handle);

    }
}
