package com.deltanexus.system.network.packet;

import java.util.UUID;
import java.util.function.Supplier;

import com.deltanexus.system.loot.LootSearchService;
import com.deltanexus.system.server.PermissionManager;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/**
 * 客户端 → 服务端：开始搜索容器某一格（0.6.0Beta / W5-B，方案 §四 4.2）。
 *
 * <p>只带槽位下标：容器 UUID 与槽位总数由服务端根据玩家当前打开的菜单推导
 * （{@link LootSearchService#containerIdOf} / {@link LootSearchService#slotCountOf}），
 * 因此客户端无法伪造任意容器。</p>
 */
public class C2SSearchStartPacket {

    /** 目标槽位下标。 */
    public final int slotIndex;

    /**
     * 构造。
     *
     * @param slotIndex 槽位下标（负数在服务端会被拒绝）
     */
    public C2SSearchStartPacket(int slotIndex) {
        this.slotIndex = slotIndex;
    }

    /**
     * 编码。
     *
     * @param msg 包
     * @param buf 缓冲
     */
    public static void encode(C2SSearchStartPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.slotIndex);
    }

    /**
     * 解码。
     *
     * @param buf 缓冲
     * @return 包
     */
    public static C2SSearchStartPacket decode(FriendlyByteBuf buf) {
        return new C2SSearchStartPacket(buf.readVarInt());
    }

    /**
     * 服务端处理：功能权限 → 起会话并切到目标槽位。
     *
     * <p>W7：不再限定「战局内」——战利品方块绑定表后，任意维度只要世界规则
     * {@code loot_search} 开启即可搜索（开关判定在 {@link LootSearchService#start} 内）；
     * 容器绑定的表由服务端登记表查出后传给 {@code startSlot}，客户端无法伪造。</p>
     *
     * @param msg 包
     * @param ctx 网络上下文
     */
    public static void handle(C2SSearchStartPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                return;
            }
            UUID containerId = LootSearchService.containerIdOf(player);
            int slotCount = LootSearchService.slotCountOf(player);
            if (containerId == null || slotCount <= 0) {
                return;
            }
            String tableId = LootSearchService.tableIdOf(containerId);
            LootSearchService.startSlot(player, containerId, slotCount, msg.slotIndex,
                    System.currentTimeMillis(), tableId);
        });
    }

    /** @return 调试文本 */
    @Override
    public String toString() {
        return "C2SSearchStartPacket[slot=" + slotIndex + ']';
    }
}
