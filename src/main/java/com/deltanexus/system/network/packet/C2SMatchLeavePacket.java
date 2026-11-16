package com.deltanexus.system.network.packet;

import com.deltanexus.system.match.core.MatchEvents;
import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import com.deltanexus.system.value.ItemValueService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：离开当前战局（协议 dn4 新增）。
 *
 * <p>服务端反查玩家所在战局：</p>
 * <ul>
 *   <li>战局处于 RUNNING 且 {@code global.json.raid.allow_manual_leave=false} 时拒绝
 *       （方案 §2.4：摸金默认禁止战斗中手动离开，避免「打不过就退」）；</li>
 *   <li>允许离开则移除登记、把玩家送回主世界出生点、清空客户端 HUD。</li>
 * </ul>
 */
public class C2SMatchLeavePacket {

    public C2SMatchLeavePacket() {
    }

    public static void encode(C2SMatchLeavePacket msg, FriendlyByteBuf buf) {
        // 无载荷
    }

    public static C2SMatchLeavePacket decode(FriendlyByteBuf buf) {
        return new C2SMatchLeavePacket();
    }

    public static void handle(C2SMatchLeavePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                return;
            }
            Optional<MatchInstance> own = MatchManager.byPlayer(player.getUUID());
            if (own.isEmpty()) {
                return;
            }
            MatchInstance instance = own.get();
            if (!mayLeave(instance)) {
                reject(player, instance);
                return;
            }
            if (!instance.leave(player.getUUID())) {
                return;
            }
            // 0.6.0Beta（W2-E）：离场后的世界侧动作——送回大厅 + 清空客户端战局状态
            MatchEvents.afterLeave(player);
            // B10d（用户 m06261「人数还是 0/16」）：离场同样改变人数，主动刷新所有大厅。
            S2CMatchListPacket.broadcast(player.getServer(), instance.type());
        });
    }

    /** 战斗阶段是否允许手动离开：由 {@code global.json.raid.allow_manual_leave} 决定。 */
    private static boolean mayLeave(MatchInstance instance) {
        if (instance.phase() != MatchPhase.RUNNING) {
            return true;
        }
        MatchGlobalConfig.Raid raid = MatchGlobalConfig.get() == null ? null : MatchGlobalConfig.get().raid();
        // 配置缺失时保守放行（宁可让玩家退出，也不要把人锁死在已结束的战局里）。
        return raid == null || raid.allowManualLeave();
    }

    /** 拒绝离开：复用加入结果回执，客户端会把它显示在大厅/聊天栏的失败原因行。 */
    private static void reject(ServerPlayer player, MatchInstance instance) {
        PacketHandler.sendToPlayer(player, S2CMatchJoinResultPacket.failure(
                instance.id(), S2CMatchJoinResultPacket.REASON_PHASE,
                ItemValueService.carriedValue(player), 0L, 0L));
    }
}
