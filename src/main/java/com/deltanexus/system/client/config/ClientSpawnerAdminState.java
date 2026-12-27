package com.deltanexus.system.client.config;

import com.deltanexus.system.network.packet.S2CSpawnerAdminPacket;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;

/**
 * 客户端缓存的「刷怪器管理」快照（0.6.28，服务端通过 {@link S2CSpawnerAdminPacket} 下发）。
 *
 * <p>与 {@link ClientTradeAdminState} 同一套约定：收到第一份快照后 {@link #received()} 为 true，
 * 界面等它到达再构建；{@link #version()} 每次 set 递增，界面可按需重填输入框。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class ClientSpawnerAdminState {

    private static boolean received;
    private static S2CSpawnerAdminPacket current;
    private static int version;

    private ClientSpawnerAdminState() {
    }

    public static void set(S2CSpawnerAdminPacket p) {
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

    public static S2CSpawnerAdminPacket current() {
        return current;
    }

    public static boolean editable() {
        return current != null && current.editable;
    }

    public static String messageKey() {
        return current == null ? "" : current.messageKey;
    }

    public static String messageArg() {
        return current == null ? "" : current.messageArg;
    }

    public static List<S2CSpawnerAdminPacket.SpawnerInfo> spawners() {
        return current == null ? List.of() : current.spawners;
    }

    public static List<S2CSpawnerAdminPacket.PointInfo> points() {
        return current == null ? List.of() : current.points;
    }

    public static List<S2CSpawnerAdminPacket.GroupInfo> groups() {
        return current == null ? List.of() : current.groups;
    }

    /** 按名字找刷兵器。 */
    public static S2CSpawnerAdminPacket.SpawnerInfo spawner(String name) {
        for (S2CSpawnerAdminPacket.SpawnerInfo s : spawners()) {
            if (name != null && name.equals(s.name())) {
                return s;
            }
        }
        return null;
    }

    /** 按名字找点。 */
    public static S2CSpawnerAdminPacket.PointInfo point(String name) {
        for (S2CSpawnerAdminPacket.PointInfo p : points()) {
            if (name != null && name.equals(p.name())) {
                return p;
            }
        }
        return null;
    }

    /** 按名字找点组。 */
    public static S2CSpawnerAdminPacket.GroupInfo group(String name) {
        for (S2CSpawnerAdminPacket.GroupInfo g : groups()) {
            if (name != null && name.equals(g.name())) {
                return g;
            }
        }
        return null;
    }
}
