package com.deltanexus.system.server.handler;

import com.deltanexus.system.match.party.Party;
import com.deltanexus.system.match.party.PartyManager;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SPartyActionPacket;
import com.deltanexus.system.network.packet.C2SPartyListQueryPacket;
import com.deltanexus.system.network.packet.S2CPartyListPacket;
import com.deltanexus.system.network.packet.S2CPartyStatePacket;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** 31期 P2：PartyHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class PartyHandlers {

    private PartyHandlers() {
    }

    public static void handlePartyAction(C2SPartyActionPacket msg, ServerPlayer player) {
        if (!PermissionManager.canUseFeatures(player)) {
            return;
        }
        apply(player, msg.action, msg.payload);
        // 无论成功与否都把最新状态推回去：操作失败时客户端至少能刷新出「我到底在不在队里」，
        // 不会卡在按钮点了没反应的假象里。
        syncEmpty(player);
    }

/**
     * 执行动作。每个分支都只调 {@link PartyManager} 的公开方法——权限校验全在那边，
     * 这里不做二次判断，避免两处规则漂移。
     */

    public static void apply(ServerPlayer player, int action, String payload) {
        UUID self = player.getUUID();
        switch (action) {
            case C2SPartyActionPacket.ACTION_CREATE -> PartyManager.create(self);
            case C2SPartyActionPacket.ACTION_APPLY -> PartyManager.apply(self, payload);
            case C2SPartyActionPacket.ACTION_APPROVE -> PartyManager.approve(self, parseUuid(payload));
            case C2SPartyActionPacket.ACTION_DENY -> PartyManager.deny(self, parseUuid(payload));
            case C2SPartyActionPacket.ACTION_LEAVE -> PartyManager.leave(self);
            case C2SPartyActionPacket.ACTION_KICK -> PartyManager.kick(self, parseUuid(payload));
            case C2SPartyActionPacket.ACTION_TRANSFER -> PartyManager.transfer(self, parseUuid(payload));
            case C2SPartyActionPacket.ACTION_DISBAND -> PartyManager.disband(self);
            case C2SPartyActionPacket.ACTION_SET_AUTO_ASSIGN -> PartyManager.setAutoAssign(self, parseFlag(payload));
            case C2SPartyActionPacket.ACTION_SET_READY -> PartyManager.setReady(self, parseFlag(payload));
            default -> {
                // 未知动作静默忽略：客户端与服务端协议版本不一致时不应崩连接。
            }
        }
    
    }

/** @return 解析失败返回 null（{@link PartyManager} 对 null 一律返回 false）。 */

    public static UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    
    }

/** @return 只认字面 "true"（大小写不敏感），其余一律 false。 */

    public static boolean parseFlag(String raw) {
        return raw != null && "true".equalsIgnoreCase(raw.trim());
    
    }

/**
     * 把队伍最新状态推给队内所有在线成员，并刷新他们的队伍列表。
     *
     * @param server 服务端实例（null 时静默返回）
     * @param party  目标队伍
     */

    public static void syncParty(MinecraftServer server, Party party) {
        if (server == null || party == null) {
            return;
        }
        S2CPartyStatePacket state = S2CPartyStatePacket.of(server, party);
        for (UUID member : party.orderedMembers()) {
            ServerPlayer online = server.getPlayerList().getPlayer(member);
            if (online != null) {
                PacketHandler.sendToPlayer(online, state);
            }
        }
        broadcast(server);
    
    }

/**
     * 推「你不在任何队」的空状态（离队/解散/被踢后用）。
     *
     * @param player 目标玩家
     */

    public static void syncEmpty(ServerPlayer player) {
        if (player == null) {
            return;
        }
        Optional<Party> party = PartyManager.byPlayer(player.getUUID());
        if (party.isPresent()) {
            syncParty(player.getServer(), party.get());
        } else {
            PacketHandler.sendToPlayer(player, S2CPartyStatePacket.none());
            broadcast(player.getServer());
        }
    
    }

    public static void handlePartyListQuery(C2SPartyListQueryPacket msg, ServerPlayer player) {
        if (!PermissionManager.canUseFeatures(player)) {
            // 权限不足也必须回包（回空列表），否则客户端界面永远停在「加载中」——
            // 这是 W19 配置页踩过的坑，这里提前避开。
            com.deltanexus.system.network.PacketHandler.sendToPlayer(
                    player, new S2CPartyListPacket(java.util.List.of()));
            com.deltanexus.system.network.PacketHandler.sendToPlayer(
                    player, S2CPartyStatePacket.none());
            return;
        }
        com.deltanexus.system.network.PacketHandler.sendToPlayer(
                player, S2CPartyListPacket.of(player.getServer()));
        PartyHandlers.syncEmpty(player);
    }

    /** 31期 P2：从 {@code S2CPartyListPacket} 迁入的组队列表广播（只推给有权限的玩家）。 */
    public static void broadcast(MinecraftServer server) {
        if (server == null) {
            return;
        }
        S2CPartyListPacket msg = S2CPartyListPacket.of(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (PermissionManager.canUseFeatures(player)) {
                PacketHandler.sendToPlayer(player, msg);
            }
        }
    }
}
