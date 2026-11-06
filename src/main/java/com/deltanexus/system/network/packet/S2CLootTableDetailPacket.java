package com.deltanexus.system.network.packet;

import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.loot.LootTable;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：下发一张表的<b>完整掉落条目树</b>（0.6.0Beta / W19，游戏内条目编辑用）。
 *
 * <p><b>为什么单独一个包</b>：{@link S2CLootTablesPacket} 只发表级摘要（id / 标题 / 冷却 / 全服共享 /
 * 条目数），够画「选表 + 改字段」，但不够画条目列表。条目是一棵可嵌套的树，若塞进清单包会让
 * 每次打开界面都传全部表的所有条目；单独按需请求一张表更省流量，也让「刷新条目」有独立入口。</p>
 *
 * <p><b>传输格式</b>：{@code loot_list} 序列化成一段 JSON 字符串（{@code writeUtf}），客户端用
 * {@code JsonParser.parseString(...).getAsJsonArray()} 解析。选字符串而不是自定义二进制格式的
 * 理由：服务端权威的解析入口是 {@code LootCollection.parseChild(JsonObject, int)}，它吃 JSON；
 * 走字符串可以让客户端与服务端用<b>同一份</b>形状，不必维护两套序列化。</p>
 *
 * <p><b>安全</b>：与 {@link S2CLootTablesPacket} 一致，无权限的玩家收到的是空数组
 * （{@link #of(String)} 在服务端已判权限），界面显示「没有条目」而不是别人的配置。</p>
 */
public class S2CLootTableDetailPacket {

    /** 条目 JSON 的传输上限（字符数）：{@link LootTable#MAX_ENTRIES} × 每条约 120 字符 + 余量。 */
    public static final int MAX_JSON_LENGTH = 600_000;

    /** 表 id（空串 = 表不存在 / 无权限）。 */
    public final String tableId;

    /** {@code loot_list} 的 JSON 数组文本（空串 = 空表）。 */
    public final String lootJson;

    public S2CLootTableDetailPacket(String tableId, String lootJson) {
        this.tableId = tableId == null ? "" : tableId;
        this.lootJson = lootJson == null ? "" : lootJson;
    }

    public static void encode(S2CLootTableDetailPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.tableId, 128);
        buf.writeUtf(msg.lootJson, MAX_JSON_LENGTH);
    }

    public static S2CLootTableDetailPacket decode(FriendlyByteBuf buf) {
        return new S2CLootTableDetailPacket(buf.readUtf(128), buf.readUtf(MAX_JSON_LENGTH));
    }

    public static void handle(S2CLootTableDetailPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /**
     * 从配置快照拼一个详情包（抽成静态方法便于 GameTest 直接调用）。
     *
     * @param tableId 表 id
     * @return 详情包；表不存在返回空数组的包（{@code lootJson} 为 {@code "[]"}）
     */
    public static S2CLootTableDetailPacket of(String tableId) {
        LootTable table = LootConfig.table(tableId);
        if (table == null) {
            return new S2CLootTableDetailPacket(tableId, "[]");
        }
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        for (com.deltanexus.system.loot.LootNode node : table.lootList()) {
            if (node != null) {
                array.add(node.toJson());
            }
        }
        return new S2CLootTableDetailPacket(tableId, array.toString());
    }

    /** 客户端处理（专用服务器不加载）。 */
    @OnlyIn(Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CLootTableDetailPacket msg) {
            com.deltanexus.system.client.loot.ClientLootConfigState.setDetail(msg.tableId, msg.lootJson);
        }
    }
}
