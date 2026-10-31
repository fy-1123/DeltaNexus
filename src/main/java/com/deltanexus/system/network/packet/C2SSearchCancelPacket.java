package com.deltanexus.system.network.packet;

import java.util.function.Supplier;

import com.deltanexus.system.loot.LootSearchService;
import com.deltanexus.system.server.PermissionManager;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

/**
 * 客户端 → 服务端：取消当前搜索（0.6.0Beta / W5-B，方案 §四 4.2）。
 *
 * <p>玩家中途松开搜索键时发送；服务端作废当前会话进度（已揭示的槽位不受影响）。</p>
 */
public class C2SSearchCancelPacket {

    /** 空包 */
    public C2SSearchCancelPacket() {
    }

    /**
     * 编码（无载荷）。
     *
     * @param msg 包
     * @param buf 缓冲
     */
    public static void encode(C2SSearchCancelPacket msg, FriendlyByteBuf buf) {
        // 无载荷
    }

    /**
     * 解码（无载荷）。
     *
     * @param buf 缓冲
     * @return 包
     */
    public static C2SSearchCancelPacket decode(FriendlyByteBuf buf) {
        return new C2SSearchCancelPacket();
    }

    /**
     * 服务端处理：功能权限校验 → 取消会话。
     *
     * @param msg 包
     * @param ctx 网络上下文
     */
    public static void handle(C2SSearchCancelPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                return;
            }
            LootSearchService.cancel(player);
        });
    }

    /** @return 调试文本 */
    @Override
    public String toString() {
        return "C2SSearchCancelPacket[]";
    }
}
