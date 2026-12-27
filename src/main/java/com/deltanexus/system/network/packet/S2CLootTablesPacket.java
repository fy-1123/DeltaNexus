package com.deltanexus.system.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：战利品表清单（0.6.0Beta / W19，游戏内配置页用）。
 *
 * <p>对应 {@link C2SLootConfigRequestPacket}。每行只有四个字段：表 id、容器标题（空串 = 未配置）、
 * 冷却秒数、是否全服共享。<b>不下发 {@code loot_list}</b>——掉落条目在游戏内页里只读展示摘要
 * （条目数量），条目级编辑走「设置 → 战利品表」或直接编辑 {@code loot/tables.json}。</p>
 *
 * <p>收到后写入 {@code ClientLootConfigState}，随后界面才打开（见 {@code ClientConfigCommand}）。</p>
 */
public class S2CLootTablesPacket {

    /** 一行表摘要。 */
    public record Row(String tableId, String displayName, long resetSeconds, String resetMode,
                      boolean global, int entryCount, String autoBind) {

        /** 旧构造（自动绑定为空）。 */
        public Row(String tableId, String displayName, long resetSeconds, String resetMode,
                   boolean global, int entryCount) {
            this(tableId, displayName, resetSeconds, resetMode, global, entryCount, "");
        }

        public Row {
            tableId = tableId == null ? "" : tableId;
            displayName = displayName == null ? "" : displayName;
            resetMode = resetMode == null ? "" : resetMode;
            autoBind = autoBind == null ? "" : autoBind;
        }
    }

    /** 表摘要（按 id 字典序）。 */
    public final List<Row> rows;

    public S2CLootTablesPacket(List<Row> rows) {
        this.rows = rows == null ? List.of() : List.copyOf(rows);
    }

    public static void encode(S2CLootTablesPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.rows.size());
        for (Row row : msg.rows) {
            buf.writeUtf(row.tableId());
            buf.writeUtf(row.displayName(), 128);
            buf.writeLong(row.resetSeconds());
            buf.writeUtf(row.resetMode(), 16);
            buf.writeBoolean(row.global());
            buf.writeVarInt(row.entryCount());
            buf.writeUtf(row.autoBind(), 4096);
        }
    }

    public static S2CLootTablesPacket decode(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        List<Row> rows = new ArrayList<>(Math.min(size, 512));
        for (int i = 0; i < size; i++) {
            rows.add(new Row(buf.readUtf(), buf.readUtf(128), buf.readLong(), buf.readUtf(16),
                    buf.readBoolean(), buf.readVarInt(), buf.readUtf(4096)));
        }
        return new S2CLootTablesPacket(rows);
    }

    public static void handle(S2CLootTablesPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 仅客户端；服务端不会加载（{@link DnPacket#runOnClient} 包了 DistExecutor）。 */
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CLootTablesPacket msg) {
            com.deltanexus.system.client.loot.ClientLootConfigState.set(msg.rows);
        }
    }
}
