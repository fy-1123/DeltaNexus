package com.deltanexus.system.loot;

import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/**
 * 战利品方块绑定门面（0.6.0Beta W9，v3：世界存档 SavedData；W12/W13 只服务绑定容器）。
 *
 * <p>绑定关系不再写进方块实体 NBT，而是每张世界存档一份
 * {@link LootLinkData}（{@code deltanexus_loot_links.dat}）。绑定是<b>单方块、单坐标</b>行为：
 * 绑定器在哪个方块上右键就只记哪一格，不会扩散到相邻方块；绑定后也<b>不影响方块破坏掉落</b>
 * ——战利品只在玩家右键这个绑定方块、打开模组战利品容器后逐格搜索时结算
 * （{@link LootContainerEvents} → {@link LootService#revealForSearch}）。</p>
 *
 * <p>对外固定 API（契约）：</p>
 * <ul>
 *   <li>{@link #tableAt(ServerLevel, BlockPos)}：查绑定表 id；</li>
 *   <li>{@link #bind(ServerLevel, BlockPos, String)}：绑定（表必须存在于
 *       {@link LootConfig#table(String)}）；</li>
 *   <li>{@link #unbind(ServerLevel, BlockPos)}：解绑；</li>
 *   <li>{@link #links(ServerLevel)}：只读快照。</li>
 * </ul>
 *
 * <p>绑定器物品自身的表 id 仍存在物品 NBT 的 {@value #ITEM_TABLE_KEY} 下（不随方块走），
 * 提供 {@link #itemTableId(ItemStack)} / {@link #itemWithTable(ItemStack, String)} 两个静态工具。</p>
 */
public final class LootBinding {

    /** 绑定器物品 NBT 中保存表 id 的键。 */
    public static final String ITEM_TABLE_KEY = "dn.loot_table";

    private LootBinding() {
    }

    /**
     * 查某个方块的绑定表 id。
     *
     * @param level 服务端世界（null → null）
     * @param pos   方块坐标（null → null）
     * @return 表 id；未绑定返回 {@code null}
     */
    @Nullable
    public static String tableAt(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return null;
        }
        return LootLinkData.get(level).tableAt(pos.immutable());
    }

    /**
     * 绑定方块 → 战利品表。
     *
     * <p>与旧 NBT 版不同：不再要求目标方块有方块实体，空气/流体由调用方
     * （{@link LootBinderItem}）过滤；表不存在时返回 {@code false}。</p>
     *
     * @param level   服务端世界
     * @param pos     方块坐标
     * @param tableId 战利品表 id
     * @return 是否成功（参数非法 / 表不存在 → false）
     */
    public static boolean bind(ServerLevel level, BlockPos pos, String tableId) {
        if (level == null || pos == null) {
            return false;
        }
        String id = tableId == null ? null : tableId.trim();
        if (id == null || id.isEmpty()) {
            return false;
        }
        if (LootConfig.table(id) == null) {
            return false;
        }
        return LootLinkData.get(level).putLink(pos.immutable(), id);
    }

    /**
     * 解除方块绑定。
     *
     * @param level 服务端世界
     * @param pos   方块坐标
     * @return 是否原本存在绑定
     */
    public static boolean unbind(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        return LootLinkData.get(level).removeLink(pos.immutable());
    }

    /**
     * @param level 服务端世界（null → 空表）
     * @return 全部绑定的只读快照（坐标 → 表 id）
     */
    public static Map<BlockPos, String> links(ServerLevel level) {
        if (level == null) {
            return Map.of();
        }
        return LootLinkData.get(level).links();
    }

    /**
     * @param level 服务端世界
     * @return 绑定数量（无世界返回 0）
     */
    public static int linkCount(ServerLevel level) {
        return level == null ? 0 : LootLinkData.get(level).linkCount();
    }

    /**
     * 查方块是否已经发放过战利品（容器/方块路径的「只生成一次」标记，随存档持久）。
     *
     * @param level 服务端世界
     * @param pos   方块坐标
     * @return 是否已生成
     */
    public static boolean isGenerated(ServerLevel level, BlockPos pos) {
        return level != null && pos != null && LootLinkData.get(level).isGenerated(pos.immutable());
    }

    /**
     * 标记方块已发放战利品（持久化）。
     *
     * @param level 服务端世界
     * @param pos   方块坐标
     */
    public static void markGenerated(ServerLevel level, BlockPos pos) {
        if (level != null && pos != null) {
            LootLinkData.get(level).markGenerated(pos.immutable());
        }
    }

    /**
     * 清除方块的「已生成」标记。
     *
     * @param level 服务端世界
     * @param pos   方块坐标
     * @return 是否原本有标记
     */
    public static boolean clearGenerated(ServerLevel level, BlockPos pos) {
        return level != null && pos != null && LootLinkData.get(level).clearGenerated(pos.immutable());
    }

    /**
     * 读取绑定器物品 NBT 里的表 id。
     *
     * @param stack 绑定器物品（null / 空 → null）
     * @return 表 id；未设置返回 {@code null}
     */
    @Nullable
    public static String itemTableId(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasTag()) {
            return null;
        }
        String value = stack.getTag() == null ? null : stack.getTag().getString(ITEM_TABLE_KEY);
        if (value == null) {
            return null;
        }
        String id = value.trim();
        return id.isEmpty() ? null : id;
    }

    /**
     * 给绑定器物品写入表 id（表不存在时原样返回）。
     *
     * @param stack   绑定器物品（null / 空 → 原样）
     * @param tableId 表 id
     * @return 同一个 stack（便于链式调用）
     */
    public static ItemStack itemWithTable(ItemStack stack, String tableId) {
        if (stack == null || stack.isEmpty()) {
            return stack;
        }
        if (LootConfig.table(tableId) == null) {
            return stack;
        }
        stack.getOrCreateTag().putString(ITEM_TABLE_KEY, tableId.trim());
        return stack;
    }
}
