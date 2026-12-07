package com.deltanexus.system.network.packet;

import com.deltanexus.system.match.core.MatchLobbyEntry;
import com.deltanexus.system.match.core.MatchLobbyService;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchStatus;
import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：单个系统的<b>大厅列表快照</b>（0.6.0Beta W12 拆系统改造）。
 *
 * <p>与 W1/W2 的旧版差异（需求③）：</p>
 * <ul>
 *   <li>载荷从 {@code MatchSummary}（只描述运行中实例）改成 {@link MatchLobbyEntry}
 *       （<b>全部 enabled 定义</b> + 当前状态），因此大厅能列出「未开始」的战局；</li>
 *   <li>新增 {@link #type} 字段：一个包只装一个系统的列表（B13-A 后只剩 raid），客户端按系统分表缓存，
 *       两个大厅彻底分开；</li>
 *   <li>新增 {@code displayName}（<b>配置字面量</b>，客户端不再翻译）与 {@code joinable}
 *       （服务端算好的「现在能不能加入」，避免客户端各写一套窗口判断）。</li>
 * </ul>
 *
 * <p>不改类名、不改注册：{@code PacketHandler} 里既有的 {@code S2CMatchListPacket} 注册继续有效，
 * W12 无需新增注册项。</p>
 *
 * <p>编码上限：条目数 {@value #MAX_ENTRIES}、id 长度 {@value #MAX_ID_LEN}、名称长度
 * {@value #MAX_NAME_LEN}、类型 id 长度 {@value #MAX_TYPE_LEN}。解码侧对未知类型回退
 * {@link MatchType#RAID}、非法状态/阶段序号回退未开始，保证恶意/版本不匹配的包不会抛异常。</p>
 */
public class S2CMatchListPacket {

    /** 单包最多下发的条目数（防御性上限，远超实际大厅数量级）。 */
    public static final int MAX_ENTRIES = 256;
    /** 战局 id 最大长度。 */
    public static final int MAX_ID_LEN = 64;
    /** 展示名最大长度。 */
    public static final int MAX_NAME_LEN = 128;
    /** 类型 id 最大长度。 */
    public static final int MAX_TYPE_LEN = 32;
    /** 不能加入的原因键最大长度（B11b）。 */
    public static final int MAX_REASON_LEN = 32;

    /** 本包属于哪个系统（B13-A 后只剩 raid）。 */
    public final MatchType type;

    /** 该系统的全部 enabled 定义 + 状态（不可变，元素非 null，最多 {@value #MAX_ENTRIES} 条）。 */
    public final List<MatchLobbyEntry> entries;

    /**
     * 用服务端当前数据装配一个包。
     *
     * @param type 系统（null 视为 {@link MatchType#RAID}）
     */
    public S2CMatchListPacket(MatchType type) {
        this(type, MatchLobbyService.entries(type));
    }

    /**
     * @param type    系统（null 视为 {@link MatchType#RAID}）
     * @param entries 条目（可空；内部做不可变副本并截断）
     */
    public S2CMatchListPacket(MatchType type, List<MatchLobbyEntry> entries) {
        this.type = type == null ? MatchType.RAID : type;
        if (entries == null || entries.isEmpty()) {
            this.entries = List.of();
            return;
        }
        List<MatchLobbyEntry> copy = new ArrayList<>(Math.min(entries.size(), MAX_ENTRIES));
        for (MatchLobbyEntry entry : entries) {
            if (entry != null) {
                copy.add(entry);
            }
            if (copy.size() >= MAX_ENTRIES) {
                break;
            }
        }
        this.entries = List.copyOf(copy);
    }

    public static void encode(S2CMatchListPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.type.id(), MAX_TYPE_LEN);
        buf.writeVarInt(msg.entries.size());
        for (MatchLobbyEntry entry : msg.entries) {
            buf.writeUtf(entry.id() == null ? "" : entry.id(), MAX_ID_LEN);
            buf.writeUtf(entry.displayName() == null ? "" : entry.displayName(), MAX_NAME_LEN);
            MatchStatus status = entry.status() == null ? MatchStatus.NOT_STARTED : entry.status();
            buf.writeVarInt(status.ordinal());
            MatchPhase phase = entry.phase() == null ? MatchPhase.IDLE : entry.phase();
            buf.writeVarInt(phase.ordinal());
            buf.writeVarInt(entry.players());
            buf.writeVarInt(entry.maxPlayers());
            buf.writeVarInt(entry.secondsLeft());
            buf.writeBoolean(entry.joinable());
            buf.writeVarLong(entry.minValue());
            buf.writeVarLong(entry.maxValue());
            // B11b（用户 m08885 第 2 条）：队伍门槛与不能加入的原因
            buf.writeUtf(entry.blockReason(), MAX_REASON_LEN);
            buf.writeVarInt(entry.teamSize());
            buf.writeVarInt(entry.teamMaxSize());
        }
    }

    public static S2CMatchListPacket decode(FriendlyByteBuf buf) {
        MatchType type = MatchType.byId(buf.readUtf(MAX_TYPE_LEN));
        if (type == null) {
            type = MatchType.RAID;
        }
        int size = buf.readVarInt();
        if (size < 0) {
            size = 0;
        }
        size = Math.min(size, MAX_ENTRIES);
        List<MatchLobbyEntry> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            String id = buf.readUtf(MAX_ID_LEN);
            String displayName = buf.readUtf(MAX_NAME_LEN);
            MatchStatus status = MatchStatus.byOrdinal(buf.readVarInt());
            MatchPhase phase = MatchPhase.byOrdinal(buf.readVarInt());
            int players = buf.readVarInt();
            int maxPlayers = buf.readVarInt();
            int secondsLeft = buf.readVarInt();
            boolean joinable = buf.readBoolean();
            long minValue = buf.readVarLong();
            long maxValue = buf.readVarLong();
            String blockReason = buf.readUtf(MAX_REASON_LEN);
            int teamSize = buf.readVarInt();
            int teamMaxSize = buf.readVarInt();
            entries.add(new MatchLobbyEntry(id, type, displayName, status, phase,
                    players, maxPlayers, secondsLeft, joinable, minValue, maxValue,
                    blockReason, teamSize, teamMaxSize));
        }
        return new S2CMatchListPacket(type, entries);
    }

    public static void handle(S2CMatchListPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    // ------------------------------------------------------------------
    // 服务端主动推送（B10d，用户 m06261「人数还是 0/16」）
    // ------------------------------------------------------------------

    /**
     * 把某个系统的最新大厅快照推给「所有在线且功能未被禁用的玩家」。
     *
     * <p><b>为什么需要主动推</b>：B10c 之后「点加入」会真的把人算进 {@code playerCount}，
     * 但 {@link C2SMatchJoinPacket} / {@link C2SMatchReadyPacket} / {@link C2SMatchLeavePacket}
     * 都只回单个玩家的状态包（{@code S2CMatchStatePacket}），<b>从不刷新大厅列表</b>。
     * 客户端列表只被动接收，于是「加入成功」之后大厅仍显示加入前的 0/16，
     * 必须手点「刷新」或按 R 才更新。</p>
     *
     * <p>代价：每次入局/准备/离开各推一次全量列表（条目数量级是「战局定义数」，
     * 通常个位数，远小于交易行），可以接受。</p>
     *
     * <p><b>只推给有权限的玩家</b>：{@code canUseFeatures} 不通过的人本来就被
     * {@link C2SMatchListQueryPacket} 挡住（服务端直接 return，不回包），
     * 主动推也要守住同一条线，否则等于给他们开了一个绕过口子。</p>
     *
     * @param server 服务端（null 直接返回）
     * @param type   系统（null 视为 {@link MatchType#RAID}）
     */
    public static void broadcast(MinecraftServer server, MatchType type) {
        if (server == null) {
            return;
        }
        S2CMatchListPacket packet = new S2CMatchListPacket(type);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!PermissionManager.canUseFeatures(player)) {
                continue;
            }
            PacketHandler.sendToPlayer(player, packet);
        }
    }

    /** 客户端处理（专用服务器不加载）。 */
    @OnlyIn(Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CMatchListPacket msg) {
            com.deltanexus.system.client.match.ClientMatchState.setEntries(msg.type, msg.entries);
        }
    }
}
