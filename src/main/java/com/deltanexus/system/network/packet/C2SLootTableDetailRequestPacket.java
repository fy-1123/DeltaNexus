package com.deltanexus.system.network.packet;

import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求一张表的完整掉落条目树（0.6.0Beta / W19，游戏内条目编辑用）。
 *
 * <p>与 {@link C2SLootConfigRequestPacket} 的分工：那个包要「有哪些表」的摘要清单（打开界面时用一次），
 * 本包要「某一张表有哪些条目」的树（切表 / 点条目页签 / 点刷新时用）。分开的理由是省流量：
 * 表多时把全部表的条目一起下发没有意义，玩家一次只编一张表。</p>
 *
 * <p>权限：玩家功能开关 + OP2（与其它管理包一致）。无权限的玩家收到的是空数组
 * （{@link S2CLootTableDetailPacket#of(String)} 里的表存在但读不到，客户端显示「没有条目」）。
 * 这里也回包，理由同 {@link C2SLootConfigRequestPacket}：不回包会让界面永远停在「正在加载」。</p>
 */
public class C2SLootTableDetailRequestPacket {

    /** 表 id（空串 = 客户端没选中表）。 */
    public final String tableId;

    public C2SLootTableDetailRequestPacket(String tableId) {
        this.tableId = tableId == null ? "" : tableId;
    }

    public static void encode(C2SLootTableDetailRequestPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.tableId, 128);
    }

    public static C2SLootTableDetailRequestPacket decode(FriendlyByteBuf buf) {
        return new C2SLootTableDetailRequestPacket(buf.readUtf(128));
    }

    public static void handle(C2SLootTableDetailRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            boolean allowed = PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
            String id = msg.tableId == null ? "" : msg.tableId.trim();
            if (!allowed || id.isEmpty()) {
                // 无权限 / 没选表 → 回空数组，客户端据此结束「加载中」状态
                com.deltanexus.system.network.PacketHandler.sendToPlayer(player,
                        new S2CLootTableDetailPacket(id, "[]"));
                return;
            }
            com.deltanexus.system.network.PacketHandler.sendToPlayer(player,
                    S2CLootTableDetailPacket.of(id));
        });
    }
}
