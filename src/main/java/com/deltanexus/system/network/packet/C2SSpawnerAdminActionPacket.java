package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：刷怪器管理动作（0.6.28）。
 *
 * <p>一条动作 = 一个动词 + 目标名 + 字段 + 两个值，具体语义由 {@link SpawnerAdminService#handle}
 * 分派；服务端校验权限、校验值、落盘并回 {@link S2CSpawnerAdminPacket} 全量快照。</p>
 */
public class C2SSpawnerAdminActionPacket {

    public final String action;
    public final String target;
    public final String field;
    public final String value;
    public final String value2;

    public C2SSpawnerAdminActionPacket(String action, String target, String field, String value, String value2) {
        this.action = action == null ? "" : action;
        this.target = target == null ? "" : target;
        this.field = field == null ? "" : field;
        this.value = value == null ? "" : value;
        this.value2 = value2 == null ? "" : value2;
    }

    public static void encode(C2SSpawnerAdminActionPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.action, 32);
        buf.writeUtf(msg.target, 64);
        buf.writeUtf(msg.field, 64);
        buf.writeUtf(msg.value, 1024);
        buf.writeUtf(msg.value2, 256);
    }

    public static C2SSpawnerAdminActionPacket decode(FriendlyByteBuf buf) {
        return new C2SSpawnerAdminActionPacket(buf.readUtf(32), buf.readUtf(64), buf.readUtf(64),
                buf.readUtf(1024), buf.readUtf(256));
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.SpawnerHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SSpawnerAdminActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
