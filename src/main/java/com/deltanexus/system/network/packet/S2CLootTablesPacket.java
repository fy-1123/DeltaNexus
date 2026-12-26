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
 * （条目数量），编辑仍在 Web 编辑器（两处都做完整条目编辑器会翻倍维护成本，见
 * {@code docs/0.6.0REBUILD-PLAN.md} §5 第 20 条「配置主入口 = 游戏内 GUI，条目级编辑仍走 Web」）。</p>
 *
 * <p>收到后写入 {@code ClientLootConfigState}，随后界面才打开（见 {@code ClientConfigCommand}）。</p>
 */
public class S2CLootTablesPacket {

    /** 一行表摘要。 */
    public record Row(String tableId, String displayName, long resetSeconds, String resetMode,
                      boolean global, int entryCount) {

        public Row {
            tableId = tableId == null ? "" : tableId;
            displayName = displayName == null ? "" : displayName;
            resetMode = resetMode == null ? "" : resetMode;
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
        }
    }

    public static S2CLootTablesPacket decode(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        List<Row> rows = new ArrayList<>(Math.min(size, 512));
        for (int i = 0; i < size; i++) {
            rows.add(new Row(buf.readUtf(), buf.readUtf(128), buf.readLong(), buf.readUtf(16),
                    buf.readBoolean(), buf.readVarInt()));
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
