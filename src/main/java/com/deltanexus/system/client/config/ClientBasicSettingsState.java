package com.deltanexus.system.client.config;

import com.deltanexus.system.network.packet.S2CBasicSettingsPacket;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;

/**
 * 客户端缓存的一份「基本设置」快照（0.6.25，服务端通过 {@link S2CBasicSettingsPacket} 下发）。
 * 界面打开后等这份数据到达再构建输入控件；{@link #version()} 递增用来让已打开的界面刷新。
 */
@OnlyIn(Dist.CLIENT)
public final class ClientBasicSettingsState {

    private static boolean received;
    private static String currencyType = "scoreboard";
    private static String currencyScoreboard = "dn_money";
    private static String priceLoreKeyword = "价格";
    private static String manufactureMode = "offline";
    private static double timeMultiplier = 1.0D;
    private static int maxQueueSize = 5;
    private static int saveDebounceMs = 500;
    private static int warehouseRows = 12;
    private static int baseSlots = 9;
    private static int safeBoxWidth = 1;
    private static int safeBoxHeight = 1;
    private static List<String> uiWhitelist = List.of();
    private static boolean editable;
    private static boolean vaultAvailable;
    private static boolean playerPointsAvailable;
    private static int version;

    private ClientBasicSettingsState() {
    }

    /** 收到服务端快照：覆盖全部字段并递增版本号。 */
    public static void set(S2CBasicSettingsPacket p) {
        if (p == null) {
            return;
        }
        currencyType = p.currencyType == null ? "" : p.currencyType;
        currencyScoreboard = p.currencyScoreboard == null ? "" : p.currencyScoreboard;
        priceLoreKeyword = p.priceLoreKeyword == null ? "" : p.priceLoreKeyword;
        manufactureMode = p.manufactureMode == null ? "offline" : p.manufactureMode;
        timeMultiplier = p.timeMultiplier;
        maxQueueSize = p.maxQueueSize;
        saveDebounceMs = p.saveDebounceMs;
        warehouseRows = p.warehouseRows;
        baseSlots = p.baseSlots;
        safeBoxWidth = p.safeBoxWidth;
        safeBoxHeight = p.safeBoxHeight;
        uiWhitelist = p.uiWhitelist;
        editable = p.editable;
        vaultAvailable = p.vaultAvailable;
        playerPointsAvailable = p.playerPointsAvailable;
        received = true;
        version++;
    }

    public static void clear() {
        received = false;
        version++;
    }

    public static boolean received() {
        return received;
    }

    public static int version() {
        return version;
    }

    public static String currencyType() {
        return currencyType;
    }

    public static String currencyScoreboard() {
        return currencyScoreboard;
    }

    public static String priceLoreKeyword() {
        return priceLoreKeyword;
    }

    public static String manufactureMode() {
        return manufactureMode;
    }

    public static double timeMultiplier() {
        return timeMultiplier;
    }

    public static int maxQueueSize() {
        return maxQueueSize;
    }

    public static int saveDebounceMs() {
        return saveDebounceMs;
    }

    public static int warehouseRows() {
        return warehouseRows;
    }

    public static int baseSlots() {
        return baseSlots;
    }

    public static int safeBoxWidth() {
        return safeBoxWidth;
    }

    public static int safeBoxHeight() {
        return safeBoxHeight;
    }

    public static List<String> uiWhitelist() {
        return uiWhitelist;
    }

    public static boolean editable() {
        return editable;
    }

    public static boolean vaultAvailable() {
        return vaultAvailable;
    }

    public static boolean playerPointsAvailable() {
        return playerPointsAvailable;
    }
}
