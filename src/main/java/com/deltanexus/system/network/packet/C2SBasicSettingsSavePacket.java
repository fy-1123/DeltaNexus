package com.deltanexus.system.network.packet;

import com.deltanexus.system.server.BasicSettingsService;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：保存「基本设置」（0.6.25，设置 → 基本设置）。
 *
 * <p>全量覆盖 12 个字段；服务端 {@link BasicSettingsService#apply} 负责权限、范围与货币来源校验，
 * 保存后带 {editable} 回发一份 {@link S2CBasicSettingsPacket} 刷新界面（失败也回，以还原界面状态）。</p>
 */
public class C2SBasicSettingsSavePacket {

    public final String currencyType;
    public final String currencyScoreboard;
    public final String priceLoreKeyword;
    public final String manufactureMode;
    public final double timeMultiplier;
    public final int maxQueueSize;
    public final int saveDebounceMs;
    public final int warehouseRows;
    public final int baseSlots;
    public final int safeBoxWidth;
    public final int safeBoxHeight;
    public final List<String> uiWhitelist;

    public C2SBasicSettingsSavePacket(String currencyType, String currencyScoreboard, String priceLoreKeyword,
                                      String manufactureMode, double timeMultiplier, int maxQueueSize, int saveDebounceMs,
                                      int warehouseRows, int baseSlots, int safeBoxWidth, int safeBoxHeight,
                                      List<String> uiWhitelist) {
        this.currencyType = currencyType;
        this.currencyScoreboard = currencyScoreboard;
        this.priceLoreKeyword = priceLoreKeyword;
        this.manufactureMode = manufactureMode;
        this.timeMultiplier = timeMultiplier;
        this.maxQueueSize = maxQueueSize;
        this.saveDebounceMs = saveDebounceMs;
        this.warehouseRows = warehouseRows;
        this.baseSlots = baseSlots;
        this.safeBoxWidth = safeBoxWidth;
        this.safeBoxHeight = safeBoxHeight;
        this.uiWhitelist = uiWhitelist == null ? List.of() : List.copyOf(uiWhitelist);
    }

    public static void encode(C2SBasicSettingsSavePacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.currencyType == null ? "" : msg.currencyType, 32);
        buf.writeUtf(msg.currencyScoreboard == null ? "" : msg.currencyScoreboard, 128);
        buf.writeUtf(msg.priceLoreKeyword == null ? "" : msg.priceLoreKeyword, 128);
        buf.writeUtf(msg.manufactureMode == null ? "offline" : msg.manufactureMode, 16);
        buf.writeDouble(msg.timeMultiplier);
        buf.writeInt(msg.maxQueueSize);
        buf.writeInt(msg.saveDebounceMs);
        buf.writeInt(msg.warehouseRows);
        buf.writeInt(msg.baseSlots);
        buf.writeInt(msg.safeBoxWidth);
        buf.writeInt(msg.safeBoxHeight);
        buf.writeVarInt(msg.uiWhitelist.size());
        for (String s : msg.uiWhitelist) {
            buf.writeUtf(s == null ? "" : s, 256);
        }
    }

    public static C2SBasicSettingsSavePacket decode(FriendlyByteBuf buf) {
        String currencyType = buf.readUtf(32);
        String scoreboard = buf.readUtf(128);
        String lore = buf.readUtf(128);
        String mode = buf.readUtf(16);
        double mult = buf.readDouble();
        int queue = buf.readInt();
        int debounce = buf.readInt();
        int rows = buf.readInt();
        int baseSlots = buf.readInt();
        int safeW = buf.readInt();
        int safeH = buf.readInt();
        int n = buf.readVarInt();
        List<String> whitelist = new ArrayList<>(Math.min(n, 4096));
        for (int i = 0; i < n; i++) {
            whitelist.add(buf.readUtf(256));
        }
        return new C2SBasicSettingsSavePacket(currencyType, scoreboard, lore, mode, mult, queue, debounce,
                rows, baseSlots, safeW, safeH, whitelist);
    }

    public static void handle(C2SBasicSettingsSavePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            boolean editable = BasicSettingsService.canEdit(player);
            if (editable) {
                BasicSettingsService.apply(player, msg);
            } else {
                com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.basic.no_permission");
            }
            com.deltanexus.system.network.PacketHandler.sendToPlayer(player, BasicSettingsService.snapshot(editable));
        });
    }
}
