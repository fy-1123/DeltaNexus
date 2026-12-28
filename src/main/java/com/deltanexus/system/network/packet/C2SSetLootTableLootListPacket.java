package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;
import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.loot.LootTable;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：把整棵掉落条目树写回一张表（0.6.0Beta / W19，游戏内条目编辑用）。
 *
 * <p><b>为什么整棵写回而不是「增删改一条」</p>：条目是可嵌套的树（{@code LootCollection} 里还能有
 * 集合），单条增删需要「父节点路径 + 下标」协议，父节点一改路径就失效；整棵写回让协议只表达
 * 「这张表现在长这样」，与 {@code LootCollection.parseChild} 的输入形状完全一致，服务端解析一次
 * 就能定案。代价是一次传输的字节数，但单表条目上限 {@link LootTable#MAX_ENTRIES} = 4096、
 * 单包 {@link S2CLootTableDetailPacket#MAX_JSON_LENGTH} = 600 000 字符，实测远够。</p>
 *
 * <p><b>校验分工</b>：本包只做「能拒就拒」的三件事 —— 权限（玩家功能开关 + OP2）、表存在、
 * JSON 形状（能不能解析成数组）。<b>条目本身的合法性</b>（概率范围、数量上下界、物品 id 合法性、
 * 嵌套深度、条目上限）由 {@link LootConfig#updateTableLootList} 走
 * {@code LootCollection.parseChild} 统一处理，与装载配置时用的是同一套规则 —— 不在这里重写一遍，
 * 避免「界面能存、重启后读不回来」。</p>
 */
public class C2SSetLootTableLootListPacket {

    /** 表 id。 */
    public final String tableId;

    /** 新的 {@code loot_list} JSON 数组文本。 */
    public final String lootJson;

    public C2SSetLootTableLootListPacket(String tableId, String lootJson) {
        this.tableId = tableId == null ? "" : tableId;
        this.lootJson = lootJson == null ? "" : lootJson;
    }

    public static void encode(C2SSetLootTableLootListPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.tableId, 128);
        buf.writeUtf(msg.lootJson, S2CLootTableDetailPacket.MAX_JSON_LENGTH);
    }

    public static C2SSetLootTableLootListPacket decode(FriendlyByteBuf buf) {
        return new C2SSetLootTableLootListPacket(buf.readUtf(128),
                buf.readUtf(S2CLootTableDetailPacket.MAX_JSON_LENGTH));
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.LootHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SSetLootTableLootListPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
