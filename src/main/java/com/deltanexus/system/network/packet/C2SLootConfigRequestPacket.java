package com.deltanexus.system.network.packet;

import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.loot.LootTable;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求战利品表清单（0.6.0Beta / W19，游戏内配置页用）。
 *
 * <p>客户端<b>没有</b> {@code tables.json}（配置是服务端权威的，见 {@code LootConfig}），
 * 所以游戏内配置页必须先把「有哪些表、每张表的标题 / 冷却 / 全服共享」要过来。
 * 服务端回 {@link S2CLootTablesPacket}。</p>
 *
 * <p>为什么不是「打开界面时顺带查」：界面在客户端构造期就要把控件建出来（{@code buildUI}
 * 在 {@code CustomModularScreen} 构造器里被调用一次），拿不到数据就只能建个空壳。
 * 因此流程是「先请求 → 收到数据 → 再打开界面」，见 {@code ClientConfigCommand}。</p>
 *
 * <p>权限：玩家功能开关 + OP2（与其它管理包一致）。无权限的玩家收到的是空清单，
 * 界面会提示「需要管理员权限」而不是显示别人的配置。</p>
 */
public class C2SLootConfigRequestPacket {

    public C2SLootConfigRequestPacket() {
    }

    public static void encode(C2SLootConfigRequestPacket msg, FriendlyByteBuf buf) {
        // 无字段
    }

    public static C2SLootConfigRequestPacket decode(FriendlyByteBuf buf) {
        return new C2SLootConfigRequestPacket();
    }

    public static void handle(C2SLootConfigRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            // 无权限也回一个空清单：客户端在「收到回包 → 再开界面」的流程里等这个包
            // （见 ClientConfigCommand#openLoot），不回包会让界面永远打不开、玩家也不知道为什么。
            // 空清单不会泄露任何东西（表 id 与标题本来就在玩家开箱子时可见）。
            boolean allowed = PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
            PacketHandler.sendToPlayer(player, new S2CLootTablesPacket(allowed ? rows() : List.of()));
        });
    }

    /**
     * 从 {@link LootConfig} 的快照拼出下发清单（抽成静态方法便于 GameTest 直接调用）。
     *
     * @return 每张表的 (id, display_name, reset_seconds, global)，按 id 字典序
     */
    public static List<S2CLootTablesPacket.Row> rows() {
        List<S2CLootTablesPacket.Row> out = new ArrayList<>();
        for (String id : LootConfig.tableIds()) {
            LootTable table = LootConfig.table(id);
            if (table == null) {
                continue;
            }
            out.add(new S2CLootTablesPacket.Row(id,
                    table.hasDisplayName() ? table.displayName() : "",
                    table.resetSeconds(), table.resetModeId(), table.global(), table.entryCount(),
                    String.join(", ", table.autoBindBlocks())));
        }
        return List.copyOf(out);
    }
}
