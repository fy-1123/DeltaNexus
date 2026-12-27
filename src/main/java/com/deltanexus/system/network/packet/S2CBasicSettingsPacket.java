package com.deltanexus.system.network.packet;

import com.deltanexus.system.client.config.ClientBasicSettingsState;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：「基本设置」快照（0.6.25，设置 → 基本设置）。
 *
 * <p>字段覆盖 {@code ModConfig} 里管理员常用的服务端项：货币来源、计分板目标、价格 lore 关键字、
 * 制造计时模式、制造速度倍率、工作台并行队列、保存防反抖、仓库行数、初始槽位、安全箱默认尺寸、
 * 服务端 GUI 白名单。{@code editable} 表示请求者是否有 OP2；两个 {@code *Available} 是货币来源诊断位
 * （界面据此把 Vault / 点券按钮置灰）。</p>
 */
public class S2CBasicSettingsPacket {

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
    public final boolean editable;
    public final boolean vaultAvailable;
    public final boolean playerPointsAvailable;

    public S2CBasicSettingsPacket(String currencyType, String currencyScoreboard, String priceLoreKeyword,
                                  String manufactureMode, double timeMultiplier, int maxQueueSize, int saveDebounceMs,
                                  int warehouseRows, int baseSlots, int safeBoxWidth, int safeBoxHeight,
                                  List<String> uiWhitelist, boolean editable,
                                  boolean vaultAvailable, boolean playerPointsAvailable) {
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
        this.editable = editable;
        this.vaultAvailable = vaultAvailable;
        this.playerPointsAvailable = playerPointsAvailable;
    }

    public static void encode(S2CBasicSettingsPacket msg, FriendlyByteBuf buf) {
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
        buf.writeBoolean(msg.editable);
        buf.writeBoolean(msg.vaultAvailable);
        buf.writeBoolean(msg.playerPointsAvailable);
    }

    public static S2CBasicSettingsPacket decode(FriendlyByteBuf buf) {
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
        return new S2CBasicSettingsPacket(currencyType, scoreboard, lore, mode, mult, queue, debounce,
                rows, baseSlots, safeW, safeH, whitelist,
                buf.readBoolean(), buf.readBoolean(), buf.readBoolean());
    }

    public static void handle(S2CBasicSettingsPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理（类隔离，专用服务端不会加载）。 */
    @OnlyIn(Dist.CLIENT)
    private static final class ClientHandler {

        private ClientHandler() {
        }

        static void handle(S2CBasicSettingsPacket msg) {
            ClientBasicSettingsState.set(msg);
        }
    }
}
