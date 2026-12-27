package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.ServerFeedback;
import com.deltanexus.system.server.TradeAdminService;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：保存「交易行管理」全局设置（0.6.25，{@code TradeConfig.Settings} 全 12 项）。
 *
 * <p>服务端 {@link TradeAdminService#applySettings} 校验范围后写入并广播交易目录；
 * 无论成功失败都会回发最新快照刷新界面。</p>
 */
public class C2STradeAdminSettingsPacket {

    public final double multiplier;
    public final int feedRefreshIntervalS;
    public final int evalTimeoutMs;
    public final boolean sellEnabled;
    public final String sellSpreadGuard;
    public final int refillAmount;
    public final boolean emptyRefillEnabled;
    public final int emptyRefillAmount;
    public final int emptyRefillIntervalS;
    public final boolean timerRefillEnabled;
    public final int timerRefillAmount;
    public final int timerRefillIntervalS;

    public C2STradeAdminSettingsPacket(double multiplier, int feedRefreshIntervalS, int evalTimeoutMs,
                                       boolean sellEnabled, String sellSpreadGuard, int refillAmount,
                                       boolean emptyRefillEnabled, int emptyRefillAmount, int emptyRefillIntervalS,
                                       boolean timerRefillEnabled, int timerRefillAmount, int timerRefillIntervalS) {
        this.multiplier = multiplier;
        this.feedRefreshIntervalS = feedRefreshIntervalS;
        this.evalTimeoutMs = evalTimeoutMs;
        this.sellEnabled = sellEnabled;
        this.sellSpreadGuard = sellSpreadGuard;
        this.refillAmount = refillAmount;
        this.emptyRefillEnabled = emptyRefillEnabled;
        this.emptyRefillAmount = emptyRefillAmount;
        this.emptyRefillIntervalS = emptyRefillIntervalS;
        this.timerRefillEnabled = timerRefillEnabled;
        this.timerRefillAmount = timerRefillAmount;
        this.timerRefillIntervalS = timerRefillIntervalS;
    }

    public static void encode(C2STradeAdminSettingsPacket msg, FriendlyByteBuf buf) {
        buf.writeDouble(msg.multiplier);
        buf.writeInt(msg.feedRefreshIntervalS);
        buf.writeInt(msg.evalTimeoutMs);
        buf.writeBoolean(msg.sellEnabled);
        buf.writeUtf(msg.sellSpreadGuard == null ? "warn" : msg.sellSpreadGuard, 16);
        buf.writeInt(msg.refillAmount);
        buf.writeBoolean(msg.emptyRefillEnabled);
        buf.writeInt(msg.emptyRefillAmount);
        buf.writeInt(msg.emptyRefillIntervalS);
        buf.writeBoolean(msg.timerRefillEnabled);
        buf.writeInt(msg.timerRefillAmount);
        buf.writeInt(msg.timerRefillIntervalS);
    }

    public static C2STradeAdminSettingsPacket decode(FriendlyByteBuf buf) {
        return new C2STradeAdminSettingsPacket(buf.readDouble(), buf.readInt(), buf.readInt(), buf.readBoolean(),
                buf.readUtf(16), buf.readInt(), buf.readBoolean(), buf.readInt(), buf.readInt(),
                buf.readBoolean(), buf.readInt(), buf.readInt());
    }

    public static void handle(C2STradeAdminSettingsPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            boolean editable = TradeAdminService.canEdit(player);
            if (editable) {
                TradeAdminService.applySettings(player, msg);
            } else {
                ServerFeedback.hotbar(player, "msg.dn.trade_admin.no_permission");
            }
            PacketHandler.sendToPlayer(player, TradeAdminService.snapshot(editable));
        });
    }
}
