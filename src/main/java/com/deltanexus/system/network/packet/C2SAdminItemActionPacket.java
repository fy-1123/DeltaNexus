package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.AdminItemService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：管理员物品属性后台的一次修改动作（0.6.14）。
 *
 * <p>动作字符串：{@code size_set / size_clear / gear_set / gear_clear / trade_add}。
 * 所有字段一次性带上，服务端按动作取用需要的部分；处理完统一回一份
 * {@link S2CAdminItemStatePacket} 快照（含本次结果提示）。</p>
 */
public final class C2SAdminItemActionPacket {

    public static final int MAX_ACTION = 24;
    private static final int MAX_ID = 128;
    private static final int MAX_NAME = 128;
    private static final int MAX_KIND = 16;

    public final String action;
    public final String itemId;
    public final String kind;
    public final String categoryId;
    public final String goodId;
    public final String displayName;
    public final double price;
    public final int w;
    public final int h;

    public C2SAdminItemActionPacket(String action, String itemId, String kind, String categoryId,
                                    String goodId, String displayName, double price, int w, int h) {
        this.action = action == null ? "" : action;
        this.itemId = itemId == null ? "" : itemId;
        this.kind = kind == null ? "" : kind;
        this.categoryId = categoryId == null ? "" : categoryId;
        this.goodId = goodId == null ? "" : goodId;
        this.displayName = displayName == null ? "" : displayName;
        this.price = price;
        this.w = w;
        this.h = h;
    }

    public static void encode(C2SAdminItemActionPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.action, MAX_ACTION);
        buf.writeUtf(msg.itemId, MAX_ID);
        buf.writeUtf(msg.kind, MAX_KIND);
        buf.writeUtf(msg.categoryId, MAX_ID);
        buf.writeUtf(msg.goodId, MAX_ID);
        buf.writeUtf(msg.displayName, MAX_NAME);
        buf.writeDouble(msg.price);
        buf.writeVarInt(msg.w);
        buf.writeVarInt(msg.h);
    }

    public static C2SAdminItemActionPacket decode(FriendlyByteBuf buf) {
        return new C2SAdminItemActionPacket(
                buf.readUtf(MAX_ACTION), buf.readUtf(MAX_ID), buf.readUtf(MAX_KIND),
                buf.readUtf(MAX_ID), buf.readUtf(MAX_ID), buf.readUtf(MAX_NAME),
                buf.readDouble(), buf.readVarInt(), buf.readVarInt());
    }

    public static void handle(C2SAdminItemActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!C2SAdminItemQueryPacket.isAdmin(player)) {
                PacketHandler.sendToPlayer(player, AdminItemService.denied(msg.itemId));
                return;
            }
            PacketHandler.sendToPlayer(player, AdminItemService.handle(player, msg));
        });
    }
}
