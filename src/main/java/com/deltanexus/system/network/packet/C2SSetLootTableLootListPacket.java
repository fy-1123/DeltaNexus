package com.deltanexus.system.network.packet;

import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.loot.LootTable;
import com.deltanexus.system.server.PermissionManager;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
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

    public static void handle(C2SSetLootTableLootListPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                return;
            }
            if (!player.hasPermissions(2)) {
                return;
            }
            apply(player, msg.tableId, msg.lootJson);
        });
    }

    /**
     * 校验并落盘（抽成静态方法便于 GameTest 直接调用）。
     *
     * @param player   发起者（只用于日志）
     * @param tableId  表 id
     * @param lootJson 新的 {@code loot_list} JSON 数组文本
     * @return 是否写盘成功
     */
    public static boolean apply(ServerPlayer player, String tableId, String lootJson) {
        String key = tableId == null ? "" : tableId.trim();
        if (key.isEmpty() || LootConfig.table(key) == null) {
            return false;
        }
        JsonArray array = parseArray(lootJson);
        if (array == null) {
            return false;
        }
        if (!LootConfig.updateTableLootList(key, array)) {
            return false;
        }
        com.deltanexus.system.DeltaNexus.LOGGER.info("[DN] 战利品条目树改自游戏内界面：{}（{}）",
                key, player.getGameProfile().getName());
        return true;
    }

    /**
     * 把传输文本解析成 JSON 数组。
     *
     * @param lootJson 文本（空白 = 空数组）
     * @return 数组；解析失败 / 不是数组返回 {@code null}
     */
    private static JsonArray parseArray(String lootJson) {
        String text = lootJson == null ? "" : lootJson.trim();
        if (text.isEmpty()) {
            return new JsonArray();
        }
        try {
            JsonElement element = JsonParser.parseString(text);
            return element.isJsonArray() ? element.getAsJsonArray() : null;
        } catch (RuntimeException e) {
            com.deltanexus.system.DeltaNexus.LOGGER.warn("[DN] 战利品条目树 JSON 解析失败：{}", e.toString());
            return null;
        }
    }
}
