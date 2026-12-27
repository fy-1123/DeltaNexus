package com.deltanexus.system.client.config;

import com.deltanexus.system.network.packet.S2CTradeAdminStatePacket;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;

/**
 * 客户端缓存的一份「交易行管理」快照（0.6.25，服务端通过 {@link S2CTradeAdminStatePacket} 下发）。
 * 界面打开后等这份数据到达再构建控件；{@link #version()} 递增让已打开的界面刷新。
 */
@OnlyIn(Dist.CLIENT)
public final class ClientTradeAdminState {

    private static boolean received;
    private static S2CTradeAdminStatePacket current;
    private static int version;

    private ClientTradeAdminState() {
    }

    public static void set(S2CTradeAdminStatePacket p) {
        if (p == null) {
            return;
        }
        current = p;
        received = true;
        version++;
    }

    public static void clear() {
        received = false;
        current = null;
        version++;
    }

    public static boolean received() {
        return received;
    }

    public static int version() {
        return version;
    }

    public static S2CTradeAdminStatePacket current() {
        return current;
    }

    public static double multiplier() {
        return current == null ? 1.0D : current.multiplier;
    }

    public static int feedRefreshIntervalS() {
        return current == null ? 600 : current.feedRefreshIntervalS;
    }

    public static int evalTimeoutMs() {
        return current == null ? 20 : current.evalTimeoutMs;
    }

    public static boolean sellEnabled() {
        return current == null || current.sellEnabled;
    }

    public static String sellSpreadGuard() {
        return current == null ? "warn" : current.sellSpreadGuard;
    }

    public static int refillAmount() {
        return current == null ? 1 : current.refillAmount;
    }

    public static boolean emptyRefillEnabled() {
        return current != null && current.emptyRefillEnabled;
    }

    public static int emptyRefillAmount() {
        return current == null ? 1 : current.emptyRefillAmount;
    }

    public static int emptyRefillIntervalS() {
        return current == null ? 60 : current.emptyRefillIntervalS;
    }

    public static boolean timerRefillEnabled() {
        return current != null && current.timerRefillEnabled;
    }

    public static int timerRefillAmount() {
        return current == null ? 1 : current.timerRefillAmount;
    }

    public static int timerRefillIntervalS() {
        return current == null ? 600 : current.timerRefillIntervalS;
    }

    public static List<S2CTradeAdminStatePacket.Cat> categories() {
        return current == null ? List.of() : current.categories;
    }

    public static List<S2CTradeAdminStatePacket.Good> goods() {
        return current == null ? List.of() : current.goods;
    }

    public static boolean editable() {
        return current != null && current.editable;
    }
}
