package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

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

    public static final int MAX_ID = 128;
    public static final int MAX_NBT = 8192;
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

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.AdminItemHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SAdminItemQueryPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
