package com.deltanexus.system.network.packet;

import com.deltanexus.system.door.DoorCardDef;
import com.deltanexus.system.door.DoorEntry;
import com.deltanexus.system.door.DoorManager;
import com.deltanexus.system.door.DoorWorldStore;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求门禁配置快照（0.6.0Beta B2，游戏内配置页用）。
 *
 * <p>与 {@link C2SLootConfigRequestPacket} 同一个理由：{@code doors.json} 只存在于服务端
 * （{@code saves/<世界>/deltanexus/doors.json}），客户端连「有哪些受管门、有哪些卡定义」都不知道，
 * 而 ModularUI 界面在构造期就要把控件建出来。所以流程是「先请求 → 收到数据 → 再打开界面」，
 * 见 {@code ClientConfigCommand#openDoor}。</p>
 *
 * <p>权限：玩家功能开关 + OP2（与其它管理包一致）。无权限的玩家收到的是空快照，
 * 界面会提示「需要管理员权限」而不是显示别人的配置。</p>
 */
public class C2SDoorConfigRequestPacket {

    public C2SDoorConfigRequestPacket() {
    }

    public static void encode(C2SDoorConfigRequestPacket msg, FriendlyByteBuf buf) {
        // 无字段
    }

    public static C2SDoorConfigRequestPacket decode(FriendlyByteBuf buf) {
        return new C2SDoorConfigRequestPacket();
    }

    public static void handle(C2SDoorConfigRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            // 无权限也回一个空快照：客户端在「收到回包 → 再开界面」的流程里等这个包，
            // 不回包会让界面永远打不开、玩家也不知道为什么。
            boolean allowed = PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
            List<S2CDoorConfigPacket.DoorRow> doors = List.of();
            List<S2CDoorConfigPacket.CardRow> cards = List.of();
            if (allowed) {
                DoorWorldStore store = DoorManager.world(player.serverLevel());
                if (store != null) {
                    doors = doorRows(store);
                    cards = cardRows(store);
                }
            }
            PacketHandler.sendToPlayer(player, new S2CDoorConfigPacket(doors, cards));
        });
    }

    /**
     * 从 store 拼出门列表（抽成静态方法便于 GameTest 直接调用）。
     *
     * @param store 世界层 store
     * @return 每扇门的 (维度, x, y, z, 认哪些卡, 是否一次性)
     */
    public static List<S2CDoorConfigPacket.DoorRow> doorRows(DoorWorldStore store) {
        if (store == null) {
            return List.of();
        }
        List<S2CDoorConfigPacket.DoorRow> out = new ArrayList<>();
        for (DoorEntry door : store.allDoors()) {
            out.add(new S2CDoorConfigPacket.DoorRow(door.dimension, door.x, door.y, door.z,
                    List.copyOf(door.cards), door.onceOnly));
        }
        return List.copyOf(out);
    }

    /**
     * 从 store 拼出卡定义列表。
     *
     * @param store 世界层 store
     * @return 每种卡的 (id, 显示名, 种类, 耐久, 外壳物品)
     */
    public static List<S2CDoorConfigPacket.CardRow> cardRows(DoorWorldStore store) {
        if (store == null) {
            return List.of();
        }
        List<S2CDoorConfigPacket.CardRow> out = new ArrayList<>();
        for (DoorCardDef def : store.allCards()) {
            out.add(new S2CDoorConfigPacket.CardRow(def.id, def.displayName, def.kind.id(),
                    def.uses, def.itemId));
        }
        return List.copyOf(out);
    }

    /**
     * 服务端入口（测试/内部调用用，避免为了拿一个 store 走网络）。
     *
     * @param level 任意服务端世界（用于定位世界文件夹）
     * @return 当前世界的 store；拿不到返回 {@code null}
     */
    public static DoorWorldStore storeOf(ServerLevel level) {
        return level == null ? null : DoorManager.world(level);
    }
}
