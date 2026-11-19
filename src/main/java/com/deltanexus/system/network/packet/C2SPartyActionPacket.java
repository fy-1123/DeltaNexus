package com.deltanexus.system.network.packet;

import com.deltanexus.system.match.party.Party;
import com.deltanexus.system.match.party.PartyManager;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：小队操作（0.6.0Beta B11a，用户 m08885 第 2 条）。
 *
 * <p>一个包承载全部队伍动作，用 {@link #action} 区分，避免为每个按钮各开一个包
 * （协议注册项有限，且这些动作的载荷形状相同：一个 action + 一个字符串）。</p>
 *
 * <p><b>载荷语义</b>：{@code payload} 的含义随 action 变化——</p>
 * <ul>
 *   <li>{@code APPLY}：目标队伍 id</li>
 *   <li>{@code APPROVE} / {@code DENY} / {@code KICK} / {@code TRANSFER}：目标玩家 UUID 字符串</li>
 *   <li>{@code SET_AUTO_ASSIGN}：{@code "true"} / {@code "false"}</li>
 *   <li>{@code SET_READY}：{@code "true"} / {@code "false"}</li>
 *   <li>{@code CREATE} / {@code LEAVE} / {@code DISBAND}：空串</li>
 * </ul>
 *
 * <p><b>为什么不用 UUID 类型字段</b>：action 是异构的，用统一字符串让 encode/decode 只有一条路径，
 * 出错时也只是「解析失败 = 操作被拒」，不会因为某个分支少读一个字段导致整条连接错位。</p>
 *
 * <p>服务端一律以 {@code player.getUUID()} 为准，<b>不信任</b>客户端传来的「我是谁」；
 * {@code payload} 里的 UUID 只作为「操作对象」，权限在 {@link PartyManager} 里逐个校验。</p>
 */
public class C2SPartyActionPacket {

    /** 建队。 */
    public static final int ACTION_CREATE = 0;
    /** 申请加入别人的队（payload = 队 id）。 */
    public static final int ACTION_APPLY = 1;
    /** 批准申请（payload = 申请者 UUID）。 */
    public static final int ACTION_APPROVE = 2;
    /** 拒绝申请（payload = 申请者 UUID）。 */
    public static final int ACTION_DENY = 3;
    /** 离队（队长走转让/解散）。 */
    public static final int ACTION_LEAVE = 4;
    /** 踢人（payload = 目标 UUID）。 */
    public static final int ACTION_KICK = 5;
    /** 转让队长（payload = 新队长 UUID）。 */
    public static final int ACTION_TRANSFER = 6;
    /** 解散（仅队长）。 */
    public static final int ACTION_DISBAND = 7;
    /** 设置自动分队开关（payload = "true"/"false"）。 */
    public static final int ACTION_SET_AUTO_ASSIGN = 8;
    /** 设置自己的准备状态（payload = "true"/"false"；队长不能设）。 */
    public static final int ACTION_SET_READY = 9;

    /** payload 最大长度（队 id 32 / UUID 36，留余量）。 */
    public static final int MAX_PAYLOAD_LEN = 64;

    /** 动作编号（见本类常量）。 */
    public final int action;
    /** 动作载荷；无载荷时为空串，永不为 null。 */
    public final String payload;

    public C2SPartyActionPacket(int action, String payload) {
        this.action = action;
        this.payload = payload == null ? "" : payload;
    }

    /** @return 无载荷动作的便捷构造（CREATE / LEAVE / DISBAND）。 */
    public static C2SPartyActionPacket simple(int action) {
        return new C2SPartyActionPacket(action, "");
    }

    /** @return 布尔载荷的便捷构造（SET_AUTO_ASSIGN / SET_READY）。 */
    public static C2SPartyActionPacket flag(int action, boolean value) {
        return new C2SPartyActionPacket(action, value ? "true" : "false");
    }

    public static void encode(C2SPartyActionPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.action);
        buf.writeUtf(msg.payload, MAX_PAYLOAD_LEN);
    }

    public static C2SPartyActionPacket decode(FriendlyByteBuf buf) {
        int action = buf.readVarInt();
        String payload = buf.readUtf(MAX_PAYLOAD_LEN);
        return new C2SPartyActionPacket(action, payload);
    }

    public static void handle(C2SPartyActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                return;
            }
            apply(player, msg.action, msg.payload);
            // 无论成功与否都把最新状态推回去：操作失败时客户端至少能刷新出「我到底在不在队里」，
            // 不会卡在按钮点了没反应的假象里。
            syncEmpty(player);
        });
    }

    /**
     * 执行动作。每个分支都只调 {@link PartyManager} 的公开方法——权限校验全在那边，
     * 这里不做二次判断，避免两处规则漂移。
     */
    private static void apply(ServerPlayer player, int action, String payload) {
        UUID self = player.getUUID();
        switch (action) {
            case ACTION_CREATE -> PartyManager.create(self);
            case ACTION_APPLY -> PartyManager.apply(self, payload);
            case ACTION_APPROVE -> PartyManager.approve(self, parseUuid(payload));
            case ACTION_DENY -> PartyManager.deny(self, parseUuid(payload));
            case ACTION_LEAVE -> PartyManager.leave(self);
            case ACTION_KICK -> PartyManager.kick(self, parseUuid(payload));
            case ACTION_TRANSFER -> PartyManager.transfer(self, parseUuid(payload));
            case ACTION_DISBAND -> PartyManager.disband(self);
            case ACTION_SET_AUTO_ASSIGN -> PartyManager.setAutoAssign(self, parseFlag(payload));
            case ACTION_SET_READY -> PartyManager.setReady(self, parseFlag(payload));
            default -> {
                // 未知动作静默忽略：客户端与服务端协议版本不一致时不应崩连接。
            }
        }
    }

    /** @return 解析失败返回 null（{@link PartyManager} 对 null 一律返回 false）。 */
    private static UUID parseUuid(String raw) {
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
    private static boolean parseFlag(String raw) {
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
        S2CPartyListPacket.broadcast(server);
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
            S2CPartyListPacket.broadcast(player.getServer());
        }
    }
}
