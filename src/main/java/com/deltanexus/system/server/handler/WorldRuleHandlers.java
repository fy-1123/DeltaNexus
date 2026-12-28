package com.deltanexus.system.server.handler;

import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldRuleConfig;
import com.deltanexus.system.match.worldrule.WorldRuleService;
import com.deltanexus.system.network.packet.C2SSetWorldRulePacket;
import com.deltanexus.system.network.packet.DnPacket;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** 31期 P2：WorldRuleHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class WorldRuleHandlers {

    private WorldRuleHandlers() {
    }

    public static void handleSetWorldRule(C2SSetWorldRulePacket msg, ServerPlayer player) {
        // 权限门留在 lambda 体内，不进公共骨架（DnPacket 的约定）
        if (!PermissionManager.canUseFeatures(player)) {
            return;
        }
        if (!player.hasPermissions(2)) {
            return;
        }
        WorldFeature feature = WorldFeature.byId(msg.featureId);
        if (feature == null) {
            return;
        }
        String dimensionId = msg.dimensionId.trim();
        if (dimensionId.isEmpty()) {
            return;
        }
        apply(player, dimensionId, feature, msg.enabled);
    }

/**
     * 落盘 + 失效缓存 + 广播。抽成静态方法便于 GameTest 直接调用（不经过网络）。
     *
     * @param player      操作的玩家（只用于取服务端与日志）
     * @param dimensionId 维度 id
     * @param feature     功能
     * @param enabled     目标状态
     * @return 是否真的执行了写盘
     */

    public static boolean apply(ServerPlayer player, String dimensionId, WorldFeature feature, boolean enabled) {
        if (player == null || feature == null) {
            return false;
        }
        WorldRuleConfig config = WorldRuleConfig.get();
        config.setDimension(dimensionId, feature, enabled);
        config.save();
        WorldRuleService.invalidate();
        if (player.getServer() != null) {
            WorldRuleService.sendToAll(player.getServer());
        }
        com.deltanexus.system.DeltaNexus.LOGGER.info("[DN] 世界规则改自游戏内界面：维度 {} 功能 {} → {}（{}）",
                dimensionId, feature.id(), enabled ? "开" : "关", player.getGameProfile().getName());
        return true;
    
    }
}
