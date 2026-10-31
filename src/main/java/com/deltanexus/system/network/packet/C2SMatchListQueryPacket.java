package com.deltanexus.system.network.packet;

import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求某个系统的<b>大厅列表</b>（0.6.0Beta W12 拆系统改造）。
 *
 * <p>W12 起大厅按系统分表，所以查询必须带系统：{@code /dn raid} 查 RAID、
 * {@code /dn bomb} 查 BOMB。服务端直接回 {@link S2CMatchListPacket}（
 * {@code MatchLobbyService.entries(type)} 生成的只读快照：全部 enabled 定义 + 状态），
 * 不做分页/缓存——战局数量级远小于交易行，一次性下发即可。</p>
 *
 * <p>载荷只有一个 VarInt（系统序号）；旧版无载荷包在新旧两端都不再使用，
 * 类名与合作协议 entry 不变，{@code PacketHandler} 无需改动。</p>
 */
public class C2SMatchListQueryPacket {

    /** 要查询的系统（永远非 null）。 */
    public final MatchType type;

    /**
     * @param type 系统（null 视为 {@link MatchType#RAID}）
     */
    public C2SMatchListQueryPacket(MatchType type) {
        this.type = type == null ? MatchType.RAID : type;
    }

    /** 默认查 raid（兼容旧调用点）。 */
    public C2SMatchListQueryPacket() {
        this(MatchType.RAID);
    }

    public static void encode(C2SMatchListQueryPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.type.ordinal());
    }

    public static C2SMatchListQueryPacket decode(FriendlyByteBuf buf) {
        int ordinal = buf.readVarInt();
        MatchType[] all = MatchType.values();
        MatchType type = ordinal < 0 || ordinal >= all.length ? MatchType.RAID : all[ordinal];
        return new C2SMatchListQueryPacket(type);
    }

    public static void handle(C2SMatchListQueryPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                return;
            }
            PacketHandler.sendToPlayer(player, new S2CMatchListPacket(msg.type));
        });
    }
}
