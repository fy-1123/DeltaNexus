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
 * 服务端 -&gt; 客户端：自己所在队伍的完整快照（0.6.0Beta B11a，用户 m08885 第 2 条）。
 *
 * <p>字段刻意做全：客户端要在一个界面里同时显示「成员 + 谁准备了 + 待审批列表 + 开关状态」，
 * 分多个包推会有一致性窗口（比如成员数已变、ready 还是旧的）。一个快照包一次到位。</p>
 *
 * <p><b>成员名字为什么在包里带</b>：客户端拿不到服务端离线玩家的名字（{@code GameProfile} 只在
 * 服务端有）。队长要看到「谁申请了」必须靠服务端把名字一起送来；这里用 {@code PlayerList} 查，
 * 查不到（已下线）就用 UUID 前 8 位兜底，不让界面出现空白行。</p>
 */
public class S2CPartyStatePacket {

    /** 队伍 id 最大长度。 */
    public static final int MAX_ID_LEN = 32;
    /** 成员名最大长度。 */
    public static final int MAX_NAME_LEN = 32;
    /** 成员数上限（与 {@code Party.MAX_PENDING} 同量级，防恶意包撑爆内存）。 */
    public static final int MAX_MEMBERS = 64;
    /** 待审批数上限。 */
    public static final int MAX_PENDING = 32;

    /**
     * 单个成员。
     *
     * @param uuid   成员 UUID
     * @param name   显示名（服务端查不到时是 UUID 前 8 位）
     * @param ready  是否已准备（队长恒 false——队长的「开始」不是 ready）
     * @param online 是否在线
     */
    public record Member(UUID uuid, String name, boolean ready, boolean online) {
    }

    /**
     * 单条待审批申请。
     *
     * @param uuid 申请者 UUID
     * @param name 显示名
     */
    public record Pending(UUID uuid, String name) {
    }

    /** 队伍 id；空串表示不在任何队伍。 */
    public final String partyId;
    /** 队长 UUID；不在队伍时为 {@link #NIL_UUID}。 */
    public final UUID owner;
    /** 进局后是否整队同阵营。 */
    public final boolean autoAssign;
    /** 队伍人数硬上限（来自全局配置）。 */
    public final int maxSize;
    /** 一次性提示键（成功/失败原因），空串 = 无提示。 */
    public final String noticeKey;
    /** 成员列表（队长排第一）。 */
    public final List<Member> members;
    /** 待审批申请列表。 */
    public final List<Pending> pending;

    /** 空 UUID（{@link #none()} 用）。 */
    public static final UUID NIL_UUID = new UUID(0L, 0L);

    public S2CPartyStatePacket(String partyId, UUID owner, boolean autoAssign, int maxSize,
                               String noticeKey, List<Member> members, List<Pending> pending) {
        this.partyId = partyId == null ? "" : partyId;
        this.owner = owner == null ? NIL_UUID : owner;
        this.autoAssign = autoAssign;
        this.maxSize = Math.max(1, maxSize);
        this.noticeKey = noticeKey == null ? "" : noticeKey;
        this.members = members == null ? List.of() : List.copyOf(members);
        this.pending = pending == null ? List.of() : List.copyOf(pending);
    }

    /** @return "不在任何队伍"的空状态。 */
    public static S2CPartyStatePacket none() {
        return new S2CPartyStatePacket("", NIL_UUID, true, PartyManager.maxSize(), "", List.of(), List.of());
    }

    /**
     * 由队伍构造快照（服务端调用）。
     *
     * @param server 服务端实例（用于查在线状态与名字；null 时全部按离线处理）
     * @param party  目标队伍
     * @return 快照包
     */
    public static S2CPartyStatePacket of(MinecraftServer server, Party party) {
        if (party == null) {
            return none();
        }
        List<Member> members = new ArrayList<>();
        // 队长排第一：界面第一行永远是「谁在指挥」，不用客户端再排一次。
        UUID owner = party.owner();
        members.add(member(server, party, owner));
        for (UUID uuid : party.orderedMembers()) {
            if (!uuid.equals(owner)) {
                members.add(member(server, party, uuid));
            }
        }
        List<Pending> pending = new ArrayList<>();
        for (UUID uuid : party.pendingView()) {
            pending.add(new Pending(uuid, nameOf(server, uuid)));
        }
        return new S2CPartyStatePacket(party.id(), owner, party.autoAssign(),
                PartyManager.maxSize(), "", members, pending);
    }

    private static Member member(MinecraftServer server, Party party, UUID uuid) {
        ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(uuid);
        return new Member(uuid, nameOf(server, uuid), party.isReady(uuid), online != null);
    }

    /** @return 在线玩家的名字；离线/查不到时用 UUID 前 8 位兜底（界面不留空白）。 */
    private static String nameOf(MinecraftServer server, UUID uuid) {
        ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(uuid);
        if (online != null) {
            return online.getGameProfile().getName();
        }
        String raw = uuid == null ? "" : uuid.toString();
        return raw.length() >= 8 ? raw.substring(0, 8) : raw;
    }

    public static void encode(S2CPartyStatePacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.partyId, MAX_ID_LEN);
        buf.writeUUID(msg.owner);
        buf.writeBoolean(msg.autoAssign);
        buf.writeVarInt(msg.maxSize);
        buf.writeUtf(msg.noticeKey, 64);
        int memberCount = Math.min(msg.members.size(), MAX_MEMBERS);
        buf.writeVarInt(memberCount);
        for (int i = 0; i < memberCount; i++) {
            Member m = msg.members.get(i);
            buf.writeUUID(m.uuid());
            buf.writeUtf(m.name(), MAX_NAME_LEN);
            buf.writeBoolean(m.ready());
            buf.writeBoolean(m.online());
        }
        int pendingCount = Math.min(msg.pending.size(), MAX_PENDING);
        buf.writeVarInt(pendingCount);
        for (int i = 0; i < pendingCount; i++) {
            Pending p = msg.pending.get(i);
            buf.writeUUID(p.uuid());
            buf.writeUtf(p.name(), MAX_NAME_LEN);
        }
    }

    public static S2CPartyStatePacket decode(FriendlyByteBuf buf) {
        String partyId = buf.readUtf(MAX_ID_LEN);
        UUID owner = buf.readUUID();
        boolean autoAssign = buf.readBoolean();
        int maxSize = buf.readVarInt();
        String noticeKey = buf.readUtf(64);
        int memberCount = Math.min(buf.readVarInt(), MAX_MEMBERS);
        List<Member> members = new ArrayList<>(memberCount);
        for (int i = 0; i < memberCount; i++) {
            members.add(new Member(buf.readUUID(), buf.readUtf(MAX_NAME_LEN),
                    buf.readBoolean(), buf.readBoolean()));
        }
        int pendingCount = Math.min(buf.readVarInt(), MAX_PENDING);
        List<Pending> pending = new ArrayList<>(pendingCount);
        for (int i = 0; i < pendingCount; i++) {
            pending.add(new Pending(buf.readUUID(), buf.readUtf(MAX_NAME_LEN)));
        }
        return new S2CPartyStatePacket(partyId, owner, autoAssign, maxSize, noticeKey, members, pending);
    }

    public static void handle(S2CPartyStatePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理（专用服务器不加载）。 */
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CPartyStatePacket msg) {
            com.deltanexus.system.client.party.ClientPartyState.setSelf(msg);
        }
    }

    /** 给 {@link PermissionManager} 之外的调用方（如战局加入时）复用的判定：是否本队成员。 */
    public boolean hasMember(UUID uuid) {
        if (uuid == null) {
            return false;
        }
        for (Member m : members) {
            if (uuid.equals(m.uuid())) {
                return true;
            }
        }
        return false;
    }
}
