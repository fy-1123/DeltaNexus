package com.deltanexus.system.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：门禁配置快照（0.6.0Beta B2，游戏内配置页用）。
 *
 * <p>对应 {@link C2SDoorConfigRequestPacket}。两段数据：受管门列表 + 卡定义列表。</p>
 *
 * <p><b>只读快照</b>：本批（B2 收尾）游戏内页只做「看 + 增删门 + 改门的卡/一次性开关」，
 * 卡定义的增删改仍走 {@code /dn door card ...} 与 {@code doors.json}。理由与战利品页一致：
 * 卡定义是低频操作（开服前配一次），做完整编辑器会翻倍维护成本。</p>
 */
public class S2CDoorConfigPacket {

    /** 一扇受管门。 */
    public record DoorRow(String dimension, int x, int y, int z, List<String> cards, boolean onceOnly) {

        public DoorRow {
            dimension = dimension == null ? "" : dimension;
            cards = cards == null ? List.of() : List.copyOf(cards);
        }

        /** 与 {@code DoorEntry.keyOf} 同一格式，界面用来做稳定 id。 */
        public String key() {
            return dimension + "|" + x + "," + y + "," + z;
        }
    }

    /** 一种卡定义。 */
    public record CardRow(String id, String displayName, String kind, int uses, String itemId) {

        public CardRow {
            id = id == null ? "" : id;
            displayName = displayName == null ? "" : displayName;
            kind = kind == null ? "permanent" : kind;
            itemId = itemId == null ? "" : itemId;
        }

        /** 显示名优先，空则回落 id。 */
        public String label() {
            return displayName.isEmpty() ? id : displayName;
        }
    }

    /** 受管门（按维度 + 坐标字典序）。 */
    public final List<DoorRow> doors;
    /** 卡定义（按 id 字典序）。 */
    public final List<CardRow> cards;

    public S2CDoorConfigPacket(List<DoorRow> doors, List<CardRow> cards) {
        this.doors = doors == null ? List.of() : List.copyOf(doors);
        this.cards = cards == null ? List.of() : List.copyOf(cards);
    }

    public static void encode(S2CDoorConfigPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.doors.size());
        for (DoorRow row : msg.doors) {
            buf.writeUtf(row.dimension(), 128);
            buf.writeVarInt(row.x());
            buf.writeVarInt(row.y());
            buf.writeVarInt(row.z());
            buf.writeVarInt(row.cards().size());
            for (String card : row.cards()) {
                buf.writeUtf(card, 64);
            }
            buf.writeBoolean(row.onceOnly());
        }
        buf.writeVarInt(msg.cards.size());
        for (CardRow row : msg.cards) {
            buf.writeUtf(row.id(), 64);
            buf.writeUtf(row.displayName(), 128);
            buf.writeUtf(row.kind(), 16);
            buf.writeVarInt(row.uses());
            buf.writeUtf(row.itemId(), 128);
        }
    }

    public static S2CDoorConfigPacket decode(FriendlyByteBuf buf) {
        int doorCount = buf.readVarInt();
        List<DoorRow> doors = new ArrayList<>(Math.min(doorCount, 1024));
        for (int i = 0; i < doorCount; i++) {
            String dimension = buf.readUtf(128);
            int x = buf.readVarInt();
            int y = buf.readVarInt();
            int z = buf.readVarInt();
            int cardCount = buf.readVarInt();
            List<String> cards = new ArrayList<>(Math.min(cardCount, 64));
            for (int c = 0; c < cardCount; c++) {
                cards.add(buf.readUtf(64));
            }
            boolean onceOnly = buf.readBoolean();
            doors.add(new DoorRow(dimension, x, y, z, cards, onceOnly));
        }
        int cardCount = buf.readVarInt();
        List<CardRow> cards = new ArrayList<>(Math.min(cardCount, 512));
        for (int i = 0; i < cardCount; i++) {
            cards.add(new CardRow(buf.readUtf(64), buf.readUtf(128), buf.readUtf(16),
                    buf.readVarInt(), buf.readUtf(128)));
        }
        return new S2CDoorConfigPacket(doors, cards);
    }

    public static void handle(S2CDoorConfigPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 仅客户端；服务端不会加载（{@link DnPacket#runOnClient} 包了 DistExecutor）。 */
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CDoorConfigPacket msg) {
            com.deltanexus.system.client.door.ClientDoorConfigState.set(msg.doors, msg.cards);
        }
    }
}
