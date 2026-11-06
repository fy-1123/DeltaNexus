package com.deltanexus.system.client.loot;

import com.deltanexus.system.network.packet.S2CLootTablesPacket;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户端战利品表缓存（0.6.0Beta / W19，游戏内配置页用）。
 *
 * <p>两份数据，两种生命周期：</p>
 * <ul>
 *   <li><b>表清单</b>（{@link #rows()}）——由 {@link S2CLootTablesPacket} 写入，一次性拿到全部表的
 *       表级摘要（id / 标题 / 冷却 / 全服共享 / 条目数），界面构造期就要用它建下拉；</li>
 *   <li><b>条目树</b>（{@link #detail(String)}）——由 {@code S2CLootTableDetailPacket} 按表写入，
 *       只缓存玩家实际看过的那几张表（一次只编一张表，没必要把全部表的条目都留在内存里）。</li>
 * </ul>
 *
 * <p><b>为什么需要客户端缓存</b>：{@code tables.json} 只存在于服务端，客户端连「有哪些表 id」
 * 都不知道；ModularUI 界面在构造期就要建控件（{@code buildUI} 只被调用一次），没法边打开边等数据。
 * 所以流程是「{@code /dn config loot} → 发请求 → 收到本状态 → 再打开界面」，
 * 见 {@code ClientConfigCommand} 与 {@code C2SLootConfigRequestPacket}。</p>
 *
 * <p>本类只在客户端被类加载（网络包的 {@code @OnlyIn(Dist.CLIENT)} 内部类引用它），服务端不会触达。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class ClientLootConfigState {

    private static volatile List<S2CLootTablesPacket.Row> rows = List.of();

    /** 条目树缓存：表 id → {@code loot_list} 的 JSON 数组文本（空串 = 空表）。 */
    private static volatile Map<String, String> details = Map.of();

    private ClientLootConfigState() {
    }

    /** 收到服务端清单后写入（{@code null} 视为空清单）。 */
    public static void set(List<S2CLootTablesPacket.Row> newRows) {
        rows = newRows == null ? List.of() : List.copyOf(newRows);
    }

    /** @return 当前清单（不可变；未收到 → 空清单，绝不 {@code null}） */
    public static List<S2CLootTablesPacket.Row> rows() {
        return rows;
    }

    /** @return 是否已收到过清单（用于区分「还没回来」与「服务端就是没有表」） */
    public static boolean received() {
        return !rows.isEmpty();
    }

    /**
     * 按 id 找一行。
     *
     * @param tableId 表 id
     * @return 行；不存在返回 {@code null}
     */
    public static S2CLootTablesPacket.Row find(String tableId) {
        if (tableId == null) {
            return null;
        }
        for (S2CLootTablesPacket.Row row : rows) {
            if (row.tableId().equals(tableId)) {
                return row;
            }
        }
        return null;
    }

    /**
     * 收到一张表的条目树后写入缓存。
     *
     * <p>整表替换而不是合并：服务端每次下发的就是这张表的<b>全部</b>条目，合并会把已删除的条目留下。</p>
     *
     * @param tableId  表 id（空串忽略）
     * @param lootJson {@code loot_list} 的 JSON 数组文本（{@code null} 视为空表）
     */
    public static void setDetail(String tableId, String lootJson) {
        if (tableId == null || tableId.isBlank()) {
            return;
        }
        Map<String, String> next = new HashMap<>(details);
        next.put(tableId.trim(), lootJson == null ? "" : lootJson);
        details = Map.copyOf(next);
    }

    /**
     * @param tableId 表 id
     * @return 该表的 {@code loot_list} JSON 文本；没请求过返回 {@code null}（区别于「请求过但是空表」）
     */
    public static String detail(String tableId) {
        if (tableId == null) {
            return null;
        }
        return details.get(tableId.trim());
    }

    /** @return 是否已拿到这张表的条目树 */
    public static boolean hasDetail(String tableId) {
        return detail(tableId) != null;
    }

    /** 断线 / 切服时清空（清单与条目树一起清）。 */
    public static void clear() {
        rows = List.of();
        details = Map.of();
    }
}
