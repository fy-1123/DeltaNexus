package com.deltanexus.system.network.packet;

import com.deltanexus.system.server.LoadoutService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：行前战备里「快捷购买」一件商品（B11c）。
 *
 * <p>只传三样：商品 id、数量、目标格。价格、库存、货币扣除<b>全部由服务端算</b>——
 * 客户端连价格都不该参与决策，否则改个包就能一块钱买枪。</p>
 *
 * <p>{@code targetSlot} 的取值见 {@link LoadoutService#SLOT_AUTO} / {@link LoadoutService#SLOT_RIG} /
 * {@link LoadoutService#SLOT_BACKPACK} / {@link LoadoutService#SLOT_HEAD} / {@link LoadoutService#SLOT_CHEST}，
 * 或 0..13 表示背包的具体槽位。<b>哨兵全是负数</b>，所以服务端必须先判哨兵再判下标区间——
 * 顺序反了会把 {@code -4} 当成「第 -4 格」静默忽略。</p>
 */
public class C2SLoadoutBuyPacket {

    public static final int MAX_ID_LEN = 64;
    public static final int MAX_QTY = 64;

    public final String goodId;
    public final int qty;
    public final int targetSlot;

    public C2SLoadoutBuyPacket(String goodId, int qty, int targetSlot) {
        this.goodId = goodId == null ? "" : goodId;
        this.qty = Math.max(1, Math.min(qty, MAX_QTY));
        this.targetSlot = targetSlot;
    }

    public static void encode(C2SLoadoutBuyPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.goodId, MAX_ID_LEN);
        buf.writeVarInt(msg.qty);
        buf.writeVarInt(msg.targetSlot);
    }

    public static C2SLoadoutBuyPacket decode(FriendlyByteBuf buf) {
        return new C2SLoadoutBuyPacket(buf.readUtf(MAX_ID_LEN), buf.readVarInt(), buf.readVarInt());
    }

    public static void handle(C2SLoadoutBuyPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!com.deltanexus.system.server.PermissionManager.canUseFeatures(player)) {
                return;
            }
            if (!com.deltanexus.system.server.DnGate.check(player, com.deltanexus.system.server.DnGate.Feature.TRADE,
                    "msg.dn.perm.denied.trade")) {
                return;
            }
            int moved = LoadoutService.buyAndEquip(player, msg.goodId, msg.qty, msg.targetSlot);
            if (moved <= 0) {
                com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.buy.fail");
            } else {
                com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.buy.ok", moved);
            }
        });
    }
}
