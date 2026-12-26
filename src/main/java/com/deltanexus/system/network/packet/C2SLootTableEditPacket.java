package com.deltanexus.system.network.packet;

import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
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

    private final String action;
    private final String tableId;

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

    public static void handle(C2SLootTableEditPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            String statusKey = apply(player, msg);
            if (statusKey != null) {
                player.displayClientMessage(
                        Component.translatable(statusKey, msg.tableId.trim()), true);
            }
            PacketHandler.sendToPlayer(player,
                    new S2CLootTablesPacket(C2SLootConfigRequestPacket.rows()));
            String id = LootConfig.normalizeTableId(msg.tableId);
            if (!id.isEmpty() && LootConfig.table(id) != null) {
                PacketHandler.sendToPlayer(player, S2CLootTableDetailPacket.of(id));
            }
        });
    }

    /**
     * 执行一次建表 / 删表（抽成静态方法便于 GameTest 直接调用）。
     *
     * @param player 操作者
     * @param msg    请求
     * @return 回执语言键；参数为规范化后的表 id
     */
    public static String apply(ServerPlayer player, C2SLootTableEditPacket msg) {
        if (player == null || msg == null) {
            return null;
        }
        if (!PermissionManager.canUseFeatures(player) || !player.hasPermissions(2)) {
            return "msg.dn.config.loot.no_perm";
        }
        String id = LootConfig.normalizeTableId(msg.tableId);
        if (id.isEmpty()) {
            return "msg.dn.config.loot.bad_id";
        }
        if (ACTION_CREATE.equals(msg.action)) {
            if (LootConfig.table(id) != null) {
                return "msg.dn.config.loot.create_exists";
            }
            return LootConfig.addTable(id)
                    ? "msg.dn.config.loot.created" : "msg.dn.config.loot.write_failed";
        }
        if (ACTION_DELETE.equals(msg.action)) {
            if (LootConfig.table(id) == null) {
                return "msg.dn.config.loot.delete_missing";
            }
            return LootConfig.removeTable(id)
                    ? "msg.dn.config.loot.deleted" : "msg.dn.config.loot.write_failed";
        }
        return "msg.dn.config.loot.bad_action";
    }
}
