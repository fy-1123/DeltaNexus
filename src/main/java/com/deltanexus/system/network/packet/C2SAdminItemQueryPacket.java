package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.AdminItemService;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：管理员物品属性后台查询某个物品（可选 NBT 变体）的当前配置（0.6.14 / 0.6.17）。
 *
 * <p>{@code nbt} 为空 = 物品级条目；非空 = 某个 NBT 变体（模板 SNBT，口径见
 * {@code ItemVariants}）。无权限时同样回包（{@code no_perm}），界面不会卡在「加载中」。</p>
 */
public final class C2SAdminItemQueryPacket {

    private static final int MAX_ID = 128;
    private static final int MAX_NBT = 8192;
    public final String itemId;
    /** 变体 NBT 模板（SNBT）；空串 = 物品级。 */
    public final String nbt;

    public C2SAdminItemQueryPacket(String itemId) {
        this(itemId, "");
    }

    public C2SAdminItemQueryPacket(String itemId, String nbt) {
        this.itemId = itemId == null ? "" : itemId;
        this.nbt = nbt == null ? "" : nbt;
    }

    public static void encode(C2SAdminItemQueryPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.itemId, MAX_ID);
        buf.writeUtf(msg.nbt, MAX_NBT);
    }

    public static C2SAdminItemQueryPacket decode(FriendlyByteBuf buf) {
        return new C2SAdminItemQueryPacket(buf.readUtf(MAX_ID), buf.readUtf(MAX_NBT));
    }

    public static void handle(C2SAdminItemQueryPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!isAdmin(player)) {
                PacketHandler.sendToPlayer(player, AdminItemService.denied(msg.itemId, msg.nbt));
                return;
            }
            PacketHandler.sendToPlayer(player, AdminItemService.query(msg.itemId, msg.nbt));
        });
    }

    /** 管理员口径：功能未被禁用 且 有 OP2。 */
    static boolean isAdmin(net.minecraft.server.level.ServerPlayer player) {
        return PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
    }
}
