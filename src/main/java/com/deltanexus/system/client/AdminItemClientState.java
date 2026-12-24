package com.deltanexus.system.client;

import com.deltanexus.system.network.packet.S2CAdminItemStatePacket;

/**
 * 客户端管理员物品属性后台缓存（0.6.14）。
 *
 * <p>只保存服务端最近一次回包的全量快照 + 一个递增版本号；界面在 {@code tick()} 里比对版本号，
 * 变了就把新快照套进本地字段（不复用 {@code ClientMapConfigState} 的消息时间戳机制，
 * 因为本界面每次动作的结果提示都随快照一起回来，直接看 version 即可）。</p>
 */
public final class AdminItemClientState {

    private static volatile S2CAdminItemStatePacket snapshot;
    private static volatile long version;

    private AdminItemClientState() {
    }

    public static void accept(S2CAdminItemStatePacket packet) {
        if (packet == null) {
            return;
        }
        snapshot = packet;
        version++;
    }

    public static S2CAdminItemStatePacket get() {
        return snapshot;
    }

    public static long version() {
        return version;
    }
}
