package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;
import com.deltanexus.system.network.PacketHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：游戏内门禁配置页的一次编辑操作（0.6.0Beta B2）。
 *
 * <p>所有写操作合成一个包，用 {@link #action()} 区分。理由：门禁的写操作都很小（改一扇门 / 一种卡），
 * 每个操作单独开一个包会让注册项无谓膨胀，而 {@code PacketHandler} 里每多一个包就多一次
 * 「协议兼容性」的心智负担。</p>
 *
 * <p><b>为什么「加门」不让客户端传坐标</b>：玩家在界面里看着的是自己的准星，服务端
 * {@code player.pick(...)} 与客户端视线一致（同一 {@code LOOK_RANGE}），让服务端自己射线更准，
 * 也避免客户端伪造任意坐标批量登记门。</p>
 *
 * <p>处理完一律回一份新的 {@link S2CDoorConfigPacket} 快照 + 一条状态消息，界面据此刷新。</p>
 */
public class C2SDoorEditPacket {

    /** 把准星所指的门加入受管表。 */
    public static final int ADD_LOOKED = 0;
    /** 删除一扇受管门（按维度 + 坐标）。 */
    public static final int REMOVE = 1;
    /** 切换某扇门的一次性标记。 */
    public static final int SET_ONCE = 2;
    /** 发卡给玩家。 */
    public static final int GIVE_CARD = 3;
    /** 新建或覆盖一种卡定义。 */
    public static final int SET_CARD = 4;
    /** 删除一种卡定义。 */
    public static final int REMOVE_CARD = 5;
    /** 改一扇受管门认哪些卡（整份替换）。 */
    public static final int SET_CARDS = 6;

    /** 与 {@code DoorCommand.LOOK_RANGE} 保持一致。 */
    public static final double LOOK_RANGE = 6.0D;

    public final int action;
    public final String dimension;
    public final int x;
    public final int y;
    public final int z;
    public final List<String> cards;
    public final boolean onceOnly;
    public final String cardId;
    public final String kind;
    public final int uses;
    public final String itemId;
    public final int count;
    public final String displayName;

    public C2SDoorEditPacket(int action, String dimension, int x, int y, int z, List<String> cards,
                             boolean onceOnly, String cardId, String kind, int uses, String itemId,
                             int count) {
        this(action, dimension, x, y, z, cards, onceOnly, cardId, kind, uses, itemId, count, "");
    }

    public C2SDoorEditPacket(int action, String dimension, int x, int y, int z, List<String> cards,
                             boolean onceOnly, String cardId, String kind, int uses, String itemId,
                             int count, String displayName) {
        this.action = action;
        this.dimension = dimension == null ? "" : dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.cards = cards == null ? List.of() : List.copyOf(cards);
        this.onceOnly = onceOnly;
        this.cardId = cardId == null ? "" : cardId;
        this.kind = kind == null ? "" : kind;
        this.uses = uses;
        this.itemId = itemId == null ? "" : itemId;
        this.count = count;
        this.displayName = displayName == null ? "" : displayName;
    }

    /** 构造「加门」请求（服务端自己射线取坐标，其余字段留空）。 */
    public static C2SDoorEditPacket addLooked(List<String> cards) {
        return addLooked(cards, false);
    }

    /** 构造「加门」请求（带一次性标记；服务端自己射线取坐标）。 */
    public static C2SDoorEditPacket addLooked(List<String> cards, boolean onceOnly) {
        return new C2SDoorEditPacket(ADD_LOOKED, "", 0, 0, 0, cards, onceOnly, "", "", 0, "", 0);
    }

    /** 构造「改门认的卡」请求（整份替换）。 */
    public static C2SDoorEditPacket setCards(String dimension, int x, int y, int z, List<String> cards) {
        return new C2SDoorEditPacket(SET_CARDS, dimension, x, y, z, cards, false, "", "", 0, "", 0);
    }

    /** 构造「删门」请求。 */
    public static C2SDoorEditPacket remove(String dimension, int x, int y, int z) {
        return new C2SDoorEditPacket(REMOVE, dimension, x, y, z, List.of(), false, "", "", 0, "", 0);
    }

    /** 构造「切换一次性」请求。 */
    public static C2SDoorEditPacket setOnce(String dimension, int x, int y, int z, boolean onceOnly) {
        return new C2SDoorEditPacket(SET_ONCE, dimension, x, y, z, List.of(), onceOnly, "", "", 0, "", 0);
    }

    /** 构造「发卡」请求。 */
    public static C2SDoorEditPacket giveCard(String cardId, int count) {
        return new C2SDoorEditPacket(GIVE_CARD, "", 0, 0, 0, List.of(), false, cardId, "", 0, "", count);
    }

    /** 构造「写卡定义」请求（不传显示名：保留旧显示名，新建时回落 id）。 */
    public static C2SDoorEditPacket setCard(String cardId, String kind, int uses, String itemId) {
        return new C2SDoorEditPacket(SET_CARD, "", 0, 0, 0, List.of(), false, cardId, kind, uses, itemId, 0);
    }

    /** 构造「写卡定义」请求（带显示名；空白显示名在服务端回落旧值 / id）。 */
    public static C2SDoorEditPacket setCard(String cardId, String displayName, String kind, int uses,
                                            String itemId) {
        return new C2SDoorEditPacket(SET_CARD, "", 0, 0, 0, List.of(), false, cardId, kind, uses, itemId,
                0, displayName);
    }

    /** 构造「删卡定义」请求。 */
    public static C2SDoorEditPacket removeCard(String cardId) {
        return new C2SDoorEditPacket(REMOVE_CARD, "", 0, 0, 0, List.of(), false, cardId, "", 0, "", 0);
    }

    public int action() {
        return action;
    }

    public String dimension() {
        return dimension;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    public List<String> cards() {
        return cards;
    }

    public boolean onceOnly() {
        return onceOnly;
    }

    public String cardId() {
        return cardId;
    }

    public String kind() {
        return kind;
    }

    public int uses() {
        return uses;
    }

    public String itemId() {
        return itemId;
    }

    public int count() {
        return count;
    }

    public String displayName() {
        return displayName;
    }

    public static void encode(C2SDoorEditPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.action);
        buf.writeUtf(msg.dimension, 128);
        buf.writeVarInt(msg.x);
        buf.writeVarInt(msg.y);
        buf.writeVarInt(msg.z);
        buf.writeVarInt(msg.cards.size());
        for (String card : msg.cards) {
            buf.writeUtf(card, 64);
        }
        buf.writeBoolean(msg.onceOnly);
        buf.writeUtf(msg.cardId, 64);
        buf.writeUtf(msg.kind, 16);
        buf.writeVarInt(msg.uses);
        buf.writeUtf(msg.itemId, 128);
        buf.writeVarInt(msg.count);
        buf.writeUtf(msg.displayName, 64);
    }

    public static C2SDoorEditPacket decode(FriendlyByteBuf buf) {
        int action = buf.readVarInt();
        String dimension = buf.readUtf(128);
        int x = buf.readVarInt();
        int y = buf.readVarInt();
        int z = buf.readVarInt();
        int cardCount = buf.readVarInt();
        List<String> cards = new ArrayList<>(Math.min(cardCount, 64));
        for (int i = 0; i < cardCount; i++) {
            cards.add(buf.readUtf(64));
        }
        boolean onceOnly = buf.readBoolean();
        String cardId = buf.readUtf(64);
        String kind = buf.readUtf(16);
        int uses = buf.readVarInt();
        String itemId = buf.readUtf(128);
        int count = buf.readVarInt();
        String displayName = buf.readUtf(64);
        return new C2SDoorEditPacket(action, dimension, x, y, z, cards, onceOnly, cardId, kind, uses,
                itemId, count, displayName);
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.DoorHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SDoorEditPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
