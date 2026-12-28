package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;
import com.deltanexus.system.loot.LootConfig;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：在游戏内战利品配置页新建 / 删除一张表（0.6.19）。
 *
 * <p>「新建表」会写出一张空表（无条目、无标题、冷却 0、非全服共享）；「删除表」把表从
 * {@code tables.json} 移除。两者都走 {@link LootConfig} 的写盘 + 回读校验，失败时回滚内存态。</p>
 *
 * <p>处理完会回一份新的表清单 {@link S2CLootTablesPacket}（以及存在时该表的明细
 * {@link S2CLootTableDetailPacket}），界面据此刷新。</p>
 */
public class C2SLootTableEditPacket {

    public static final String ACTION_CREATE = "create";
    public static final String ACTION_DELETE = "delete";

    public final String action;
    public final String tableId;

    public C2SLootTableEditPacket(String action, String tableId) {
        this.action = action == null ? "" : action;
        this.tableId = tableId == null ? "" : tableId;
    }

    public static C2SLootTableEditPacket create(String tableId) {
        return new C2SLootTableEditPacket(ACTION_CREATE, tableId);
    }

    public static C2SLootTableEditPacket delete(String tableId) {
        return new C2SLootTableEditPacket(ACTION_DELETE, tableId);
    }

    public static void encode(C2SLootTableEditPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.action, 16);
        buf.writeUtf(msg.tableId, 128);
    }

    public static C2SLootTableEditPacket decode(FriendlyByteBuf buf) {
        return new C2SLootTableEditPacket(buf.readUtf(16), buf.readUtf(128));
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.LootHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SLootTableEditPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
