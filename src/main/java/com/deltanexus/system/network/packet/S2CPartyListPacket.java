package com.deltanexus.system.network.packet;

import com.deltanexus.system.match.party.Party;
import com.deltanexus.system.match.party.PartyManager;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：全部小队列表（0.6.0Beta B11a，用户 m08885 第 2 条）。
 *
 * <p>给「找队加入」用：玩家点开队伍界面时先看到有哪些队、各多少人、队长是谁，
 * 再决定申请哪一支。与 {@link S2CMatchListPacket} 同构（同一个界面骨架风格）。</p>
 */
public class S2CPartyListPacket {

    /** 条目数上限。 */
    public static final int MAX_ENTRIES = 128;
    /** 队伍 id 最大长度。 */
    public static final int MAX_ID_LEN = 32;
    /** 队长名最大长度。 */
    public static final int MAX_NAME_LEN = 32;

    /**
     * 列表中的一支队伍。
     *
     * @param id          队伍 id
     * @param ownerName   队长显示名
     * @param memberCount 当前人数
     * @param maxSize     人数上限
     * @param autoAssign  进局后是否整队同阵营
     */
    public record Entry(String id, String ownerName, int memberCount, int maxSize, boolean autoAssign) {
    }

    /** 全部队伍（按建队时刻升序）。 */
    public final List<Entry> entries;

    public S2CPartyListPacket(List<Entry> entries) {
        this.entries = entries == null ? List.of() : List.copyOf(entries);
    }

    /**
     * 由当前注册表构造列表快照。
     *
     * @param server 服务端实例（用于把队长 UUID 翻成名字）
     * @return 列表包
     */
    public static S2CPartyListPacket of(MinecraftServer server) {
        List<Entry> out = new ArrayList<>();
        int maxSize = PartyManager.maxSize();
        for (Party party : PartyManager.all()) {
            if (out.size() >= MAX_ENTRIES) {
                break;
            }
            out.add(new Entry(party.id(), ownerName(server, party.owner()),
                    party.size(), maxSize, party.autoAssign()));
        }
        return new S2CPartyListPacket(out);
    }

    private static String ownerName(MinecraftServer server, UUID owner) {
        ServerPlayer online = server == null || owner == null ? null : server.getPlayerList().getPlayer(owner);
        if (online != null) {
            return online.getGameProfile().getName();
        }
        String raw = owner == null ? "" : owner.toString();
        return raw.length() >= 8 ? raw.substring(0, 8) : raw;
    }

    /**
     * 把最新列表推给所有能使用功能的玩家（建队/解散/人数变化后调用）。
     *
     * @param server 服务端实例（null 时静默返回）
     */
    public static void broadcast(MinecraftServer server) {
        if (server == null) {
            return;
        }
        S2CPartyListPacket msg = of(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (PermissionManager.canUseFeatures(player)) {
                com.deltanexus.system.network.PacketHandler.sendToPlayer(player, msg);
            }
        }
    }

    public static void encode(S2CPartyListPacket msg, FriendlyByteBuf buf) {
        int count = Math.min(msg.entries.size(), MAX_ENTRIES);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            Entry e = msg.entries.get(i);
            buf.writeUtf(e.id(), MAX_ID_LEN);
            buf.writeUtf(e.ownerName(), MAX_NAME_LEN);
            buf.writeVarInt(Math.max(0, e.memberCount()));
            buf.writeVarInt(Math.max(1, e.maxSize()));
            buf.writeBoolean(e.autoAssign());
        }
    }

    public static S2CPartyListPacket decode(FriendlyByteBuf buf) {
        int count = Math.min(buf.readVarInt(), MAX_ENTRIES);
        List<Entry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            entries.add(new Entry(buf.readUtf(MAX_ID_LEN), buf.readUtf(MAX_NAME_LEN),
                    buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
        }
        return new S2CPartyListPacket(entries);
    }

    public static void handle(S2CPartyListPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理（专用服务器不加载）。 */
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CPartyListPacket msg) {
            com.deltanexus.system.client.party.ClientPartyState.setList(msg.entries);
        }
    }
}
