package com.deltanexus.system.server.handler;

import com.deltanexus.system.door.DoorCardDef;
import com.deltanexus.system.door.DoorCards;
import com.deltanexus.system.door.DoorEntry;
import com.deltanexus.system.door.DoorManager;
import com.deltanexus.system.door.DoorStateService;
import com.deltanexus.system.door.DoorWorldStore;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SDoorConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SDoorEditPacket;
import com.deltanexus.system.network.packet.S2CDoorConfigPacket;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.network.NetworkEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/** 31期 P2：DoorHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class DoorHandlers {

    private DoorHandlers() {
    }

    public static void handleDoorConfigRequest(C2SDoorConfigRequestPacket msg, ServerPlayer player) {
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

    public static void handleDoorEdit(C2SDoorEditPacket msg, ServerPlayer player) {
        String statusKey = apply(player, msg);
        DoorWorldStore store = DoorManager.world(player.serverLevel());
        if (statusKey != null) {
            // 20期反馈：发卡回执带占位符（「已发放 %s 张「%s」」），必须补参数，否则动作栏显示原始 %s
            Component feedback;
            if ("msg.dn.door.card.given".equals(statusKey)) {
                DoorCardDef def = store == null ? null : store.card(msg.cardId);
                int want = Math.max(1, Math.min(msg.count, 64));
                feedback = Component.translatable(statusKey, want,
                        def == null ? msg.cardId : def.label());
            } else {
                feedback = Component.translatable(statusKey);
            }
            player.displayClientMessage(feedback, true);
        }
        // 无论成功失败都回最新快照：失败时界面也能回到真实状态（避免本地显示已被拒绝的改动）。
        PacketHandler.sendToPlayer(player, new S2CDoorConfigPacket(
                DoorHandlers.doorRows(store),
                DoorHandlers.cardRows(store)));
    }

/**
     * 执行一次编辑（抽成静态方法便于 GameTest 直接调，不必造网络包）。
     *
     * @param player 操作者
     * @param msg    请求
     * @return 回执语言键；{@code null} 表示无回执（不该发生，仅防御）
     */

    public static String apply(ServerPlayer player, C2SDoorEditPacket msg) {
        if (player == null || msg == null) {
            return null;
        }
        if (!PermissionManager.canUseFeatures(player) || !player.hasPermissions(2)) {
            return "msg.dn.door.no_permission";
        }
        ServerLevel level = player.serverLevel();
        DoorWorldStore store = DoorManager.world(level);
        if (store == null) {
            return "msg.dn.door.no_world";
        }
        switch (msg.action) {
            case C2SDoorEditPacket.ADD_LOOKED:
                return addLooked(player, level, store, msg.cards, msg.onceOnly);
            case C2SDoorEditPacket.REMOVE: {
                boolean removed = store.removeDoor(msg.dimension, msg.x, msg.y, msg.z);
                if (removed) {
                    store.saveNow();
                }
                return removed ? "msg.dn.door.removed" : "msg.dn.door.not_managed";
            }
            case C2SDoorEditPacket.SET_ONCE: {
                DoorEntry existing = store.doorAt(msg.dimension, msg.x, msg.y, msg.z);
                if (existing == null) {
                    return "msg.dn.door.not_managed";
                }
                store.putDoor(new DoorEntry(existing.dimension, existing.x, existing.y, existing.z,
                        existing.cards, msg.onceOnly));
                store.saveNow();
                return "msg.dn.door.updated";
            }
            case C2SDoorEditPacket.SET_CARDS: {
                DoorEntry existing = store.doorAt(msg.dimension, msg.x, msg.y, msg.z);
                if (existing == null) {
                    return "msg.dn.door.not_managed";
                }
                for (String card : msg.cards) {
                    if (store.card(card) == null) {
                        return "msg.dn.door.card.unknown";
                    }
                }
                store.putDoor(new DoorEntry(existing.dimension, existing.x, existing.y, existing.z,
                        List.copyOf(msg.cards), existing.onceOnly));
                store.saveNow();
                return "msg.dn.door.updated";
            }
            case C2SDoorEditPacket.GIVE_CARD: {
                DoorCardDef def = store.card(msg.cardId);
                if (def == null) {
                    return "msg.dn.door.card.unknown";
                }
                int want = Math.max(1, Math.min(msg.count, 64));
                ItemStack stack = DoorCards.create(def, want);
                if (!player.getInventory().add(stack)) {
                    player.drop(stack, false);
                }
                return "msg.dn.door.card.given";
            }
            case C2SDoorEditPacket.SET_CARD: {
                DoorCardDef.Kind parsed = DoorCardDef.Kind.parse(msg.kind);
                if (parsed == null) {
                    return "msg.dn.door.card.bad_kind";
                }
                String id = msg.cardId.trim().toLowerCase(Locale.ROOT);
                if (id.isEmpty()) {
                    return "msg.dn.door.card.bad_id";
                }
                DoorCardDef existing = store.card(id);
                String askedDisplay = msg.displayName.trim();
                String display = askedDisplay.isEmpty()
                        ? (existing == null ? id : existing.displayName) : askedDisplay;
                String item = msg.itemId.isBlank() ? "minecraft:iron_ingot" : msg.itemId.trim();
                store.putCard(new DoorCardDef(id, display, parsed, msg.uses, item));
                store.saveNow();
                return "msg.dn.door.card.saved";
            }
            case C2SDoorEditPacket.REMOVE_CARD: {
                boolean removed = store.removeCard(msg.cardId);
                if (removed) {
                    store.saveNow();
                }
                return removed ? "msg.dn.door.card.removed" : "msg.dn.door.card.unknown";
            }
            default:
                return "msg.dn.door.unknown_action";
        }
    
    }

/** 「把准星所指的门加进来」：服务端自己射线，客户端不传坐标。 */

    public static String addLooked(ServerPlayer player, ServerLevel level, DoorWorldStore store, List<String> cards, boolean onceOnly) {
        if (cards.isEmpty()) {
            return "msg.dn.door.cards.missing";
        }
        for (String card : cards) {
            if (store.card(card) == null) {
                return "msg.dn.door.card.unknown";
            }
        }
        HitResult hit = player.pick(C2SDoorEditPacket.LOOK_RANGE, 0.0F, false);
        if (!(hit instanceof BlockHitResult blockHit) || blockHit.getType() != HitResult.Type.BLOCK) {
            return "msg.dn.door.pos.missing";
        }
        BlockPos target = blockHit.getBlockPos();
        BlockPos lower = DoorStateService.lowerHalf(level, target);
        if (lower == null) {
            return "msg.dn.door.not_a_door";
        }
        String dimension = level.dimension().location().toString();
        store.putDoor(new DoorEntry(dimension, lower.getX(), lower.getY(), lower.getZ(),
                List.copyOf(cards), onceOnly));
        store.saveNow();
        return "msg.dn.door.added_simple";
    
    }
}
