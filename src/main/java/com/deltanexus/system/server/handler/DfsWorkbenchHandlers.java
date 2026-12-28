package com.deltanexus.system.server.handler;

import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import com.deltanexus.system.compat.dfs.DfsWorkbenchConfig;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SDfsWorkbenchConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SSetDfsWorkbenchConfigPacket;
import com.deltanexus.system.network.packet.S2CDfsWorkbenchConfigPacket;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** 31期 P2：DfsWorkbenchHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class DfsWorkbenchHandlers {

    private DfsWorkbenchHandlers() {
    }

    public static void handleDfsWorkbenchConfigRequest(C2SDfsWorkbenchConfigRequestPacket msg, ServerPlayer player) {
        // 无权限也回包：客户端在「收到回包 → 再开界面」的流程里等这个包，
        // 不回包会让界面永远打不开。
        boolean allowed = PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
        PacketHandler.sendToPlayer(player, allowed
                ? S2CDfsWorkbenchConfigPacket.ofCurrent(true)
                : S2CDfsWorkbenchConfigPacket.ofCurrent(false));
    }

    public static void handleSetDfsWorkbenchConfig(C2SSetDfsWorkbenchConfigPacket msg, ServerPlayer player) {
        boolean ok = apply(player, msg);
        // 无论成败都回一份新快照：界面用它刷新，玩家也能立刻看到「到底存成了什么」。
        PacketHandler.sendToPlayer(player, S2CDfsWorkbenchConfigPacket.ofCurrent(
                PermissionManager.canUseFeatures(player) && player.hasPermissions(2)));
        if (!ok) {
            return;
        }
    }

/**
     * 落盘并立刻生效（抽成静态方法便于 GameTest 直接调用，不走网络）。
     *
     * @return 是否有权限并成功写入
     */

    public static boolean apply(ServerPlayer player, C2SSetDfsWorkbenchConfigPacket msg) {
        if (player == null || msg == null) {
            return false;
        }
        if (!PermissionManager.canUseFeatures(player) || !player.hasPermissions(2)) {
            player.sendSystemMessage(Component.translatable("msg.dn.dfs.workbench.no_permission"));
            return false;
        }
        DfsWorkbenchConfig.save(new DfsWorkbenchConfig.Rules(msg.enabled, msg.exchangeGain,
                msg.sacrificePercent, msg.improvePercent));
        DfsLinkConfig.save(new DfsLinkConfig.Rules(msg.raidEnabled, msg.homeTakeover,
                msg.specialOpsDisabled, msg.unlimitedReselect));
        player.sendSystemMessage(Component.translatable("msg.dn.dfs.workbench.saved"));
        return true;
    
    }
}
