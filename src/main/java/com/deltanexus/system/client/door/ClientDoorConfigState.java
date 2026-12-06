package com.deltanexus.system.client.door;

import com.deltanexus.system.network.packet.S2CDoorConfigPacket;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;
import java.util.Locale;

/**
 * 客户端门禁配置快照（0.6.0Beta B2；B12-B 起由 {@link com.deltanexus.system.client.gui.DnDoorConfigScreen} 读取）。
 *
 * <p>只存「服务端最近一次下发的快照」。界面打开前由 {@code ClientConfigCommand#openDoor}
 * 先请求、收到包后写入这里，再打开界面 —— 与 {@code ClientLootConfigState} 同一套路。</p>
 *
 * <p>改动一律走服务端回包刷新，客户端<b>不</b>自行增删列表：避免「本地改了但服务端拒绝」时
 * 界面显示与实际配置不一致。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class ClientDoorConfigState {

    private static volatile List<S2CDoorConfigPacket.DoorRow> doors = List.of();
    private static volatile List<S2CDoorConfigPacket.CardRow> cards = List.of();

    /**
     * 是否已经收到过服务端快照。
     *
     * <p><b>不能</b>用 {@code !doors.isEmpty()} 判断：一个刚建好的世界没有任何受管门，
     * 那时服务端回的就是空列表，用非空判会让界面永远打不开。</p>
     */
    private static volatile boolean received = false;

    /**
     * 快照版本号，每收到一次服务端回包 +1。
     *
     * <p>界面用它判断「要不要重建行」：{@code buildUI} 只跑一次，而编辑后服务端会回新快照，
     * 不重建行的话界面还显示旧数据。</p>
     */
    private static volatile int version = 0;

    private ClientDoorConfigState() {
    }

    public static void set(List<S2CDoorConfigPacket.DoorRow> newDoors,
                           List<S2CDoorConfigPacket.CardRow> newCards) {
        doors = newDoors == null ? List.of() : List.copyOf(newDoors);
        cards = newCards == null ? List.of() : List.copyOf(newCards);
        received = true;
        version++;
    }

    public static int version() {
        return version;
    }

    public static List<S2CDoorConfigPacket.DoorRow> doors() {
        return doors;
    }

    public static List<S2CDoorConfigPacket.CardRow> cards() {
        return cards;
    }

    public static boolean received() {
        return received;
    }

    /** 按 id 找卡定义（大小写不敏感）。 */
    public static S2CDoorConfigPacket.CardRow card(String cardId) {
        if (cardId == null || cardId.isBlank()) {
            return null;
        }
        String key = cardId.trim().toLowerCase(Locale.ROOT);
        for (S2CDoorConfigPacket.CardRow row : cards) {
            if (row.id().equalsIgnoreCase(key)) {
                return row;
            }
        }
        return null;
    }

    /** 按门键找门。 */
    public static S2CDoorConfigPacket.DoorRow door(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        for (S2CDoorConfigPacket.DoorRow row : doors) {
            if (row.key().equals(key)) {
                return row;
            }
        }
        return null;
    }

    /** 断线/退出时清空。 */
    public static void clear() {
        doors = List.of();
        cards = List.of();
        received = false;
        version++;
    }
}
