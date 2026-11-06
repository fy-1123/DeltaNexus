package com.deltanexus.system.loot;

import javax.annotation.Nullable;

import com.deltanexus.system.api.ILootBinding;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 战利品方块绑定门面（0.6.0 重建计划 B1：绑定数据改挂方块实体的 capability）。
 *
 * <p><b>0.6.0 变更</b>：绑定关系不再存世界存档级的 {@code deltanexus_loot_links.dat}
 * （旧 {@link LootLinkData} 已删除，不读不写），而是存进被绑定方块自己的方块实体
 * （{@link LootBindingCapability}）。于是：</p>
 * <ul>
 *   <li>克隆方块 / 结构方块复制粘贴 / 搬世界 / 存档复制，绑定<b>自动跟着走</b>；</li>
 *   <li>方块被拆掉或换成别的方块，绑定<b>自动消失</b>，不会在世界里留下指向空气的悬空记录；</li>
 *   <li>只有<b>带方块实体</b>的方块能被绑定（石头/泥土/玻璃没有承载位置）。</li>
 * </ul>
 *
 * <p>绑定是<b>单方块、单坐标</b>行为：绑定器在哪个方块上右键就只记哪一格，不会扩散到相邻方块；
 * 绑定后也<b>不影响方块破坏掉落</b>——战利品只在玩家右键这个绑定方块、通过
 * {@link LootContainerEvents} 打开容器后由服务端逐格揭开时结算
 * （{@link LootService#prepareForContainer}，W21 起）。</p>
 *
 * <p>绑定器物品自身的表 id 仍存在物品 NBT 的 {@value #ITEM_TABLE_KEY} 下（不随方块走），
 * 提供 {@link #itemTableId(ItemStack)} / {@link #itemWithTable(ItemStack, String)} 两个静态工具。</p>
 *
 * <p><b>写盘</b>：capability 的改动不会自动标脏方块实体，本门面每次写入都会补
 * {@link BlockEntity#setChanged()}，否则数据只在内存里、存档重进即丢。</p>
 */
public final class LootBinding {

    /** 绑定器物品 NBT 中保存表 id 的键。 */
    public static final String ITEM_TABLE_KEY = "dn.loot_table";

    private LootBinding() {
    }

    /**
     * 取某个坐标上的绑定数据（内部用；不标脏）。
     *
     * @param level 服务端世界（null → null）
     * @param pos   方块坐标（null → null）
     * @return 绑定数据；方块不存在 / 没有方块实体 / 不支持该能力时返回 {@code null}
     */
    @Nullable
    private static ILootBinding dataAt(@Nullable ServerLevel level, @Nullable BlockPos pos) {
        if (level == null || pos == null) {
            return null;
        }
        BlockEntity be = level.getBlockEntity(pos);
        return LootBindingCapability.of(be);
    }

    /**
     * 查某个方块的绑定表 id。
     *
     * @param level 服务端世界（null → null）
     * @param pos   方块坐标（null → null）
     * @return 表 id；未绑定 / 方块无方块实体时返回 {@code null}
     */
    @Nullable
    public static String tableAt(ServerLevel level, BlockPos pos) {
        ILootBinding data = dataAt(level, pos);
        if (data == null) {
            return null;
        }
        String id = data.tableId();
        return id == null || id.isEmpty() ? null : id;
    }

    /**
     * 绑定方块 → 战利品表。
     *
     * <p>只做两件事：方块必须带方块实体（否则没有承载位置）、表 id 不能为空。
     * <b>表是否存在由调用方校验</b>（{@link LootBinderItem} 与 {@code /dn loot bind} 都先查
     * {@link LootConfig#table(String)}），这样诊断命令可以在表缺失时仍写进绑定以便排查。</p>
     *
     * @param level   服务端世界
     * @param pos     方块坐标
     * @param tableId 战利品表 id
     * @return 是否写入成功（参数非法 / 方块无方块实体 → false）
     */
    public static boolean bind(ServerLevel level, BlockPos pos, String tableId) {
        if (level == null || pos == null) {
            return false;
        }
        String id = tableId == null ? null : tableId.trim();
        if (id == null || id.isEmpty()) {
            return false;
        }
        ILootBinding data = dataAt(level, pos);
        if (data == null) {
            return false;
        }
        if (id.equals(data.tableId())) {
            // 同一个表重复绑定：数据没变，不必标脏。
            return false;
        }
        data.setTableId(id);
        markDirty(level, pos);
        return true;
    }

    /**
     * 解除方块绑定（同时把 {@code open_mode} 与「已发放」标记一起复位）。
     *
     * @param level 服务端世界
     * @param pos   方块坐标
     * @return 是否原本存在绑定
     */
    public static boolean unbind(ServerLevel level, BlockPos pos) {
        ILootBinding data = dataAt(level, pos);
        if (data == null || data.isEmpty()) {
            return false;
        }
        data.setTableId("");
        markDirty(level, pos);
        return true;
    }

    /**
     * 查方块绑定容器的打开方式。
     *
     * @param level 服务端世界
     * @param pos   方块坐标
     * @return 打开方式；未绑定 / 方块无方块实体时返回 {@link LootOpenMode#DIRECT}
     */
    public static LootOpenMode openModeAt(ServerLevel level, BlockPos pos) {
        ILootBinding data = dataAt(level, pos);
        return data == null ? LootOpenMode.DIRECT : data.openMode();
    }

    /**
     * 设置方块绑定容器的打开方式（只能设在已绑定的方块上）。
     *
     * @param level 服务端世界
     * @param pos   方块坐标
     * @param mode  打开方式（null 视作 {@link LootOpenMode#DIRECT}）
     * @return 是否写入成功（未绑定 / 方块无方块实体 → false）
     */
    public static boolean setOpenMode(ServerLevel level, BlockPos pos, LootOpenMode mode) {
        ILootBinding data = dataAt(level, pos);
        if (data == null || data.tableId().isEmpty()) {
            return false;
        }
        LootOpenMode target = mode == null ? LootOpenMode.DIRECT : mode;
        if (data.openMode() == target) {
            return false;
        }
        data.setOpenMode(target);
        markDirty(level, pos);
        return true;
    }

    /**
     * 查方块是否已经发放过战利品（「只生成一次」标记，随方块 NBT 持久）。
     *
     * @param level 服务端世界
     * @param pos   方块坐标
     * @return 是否已生成
     */
    public static boolean isGenerated(ServerLevel level, BlockPos pos) {
        ILootBinding data = dataAt(level, pos);
        return data instanceof LootBindingCapability.Impl impl && impl.generated();
    }

    /**
     * 标记方块已发放战利品（持久化）。
     *
     * @param level 服务端世界
     * @param pos   方块坐标
     */
    public static void markGenerated(ServerLevel level, BlockPos pos) {
        ILootBinding data = dataAt(level, pos);
        if (data instanceof LootBindingCapability.Impl impl && !impl.generated()) {
            impl.setGenerated(true);
            markDirty(level, pos);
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
        ILootBinding data = dataAt(level, pos);
        if (data instanceof LootBindingCapability.Impl impl && impl.generated()) {
            impl.setGenerated(false);
            markDirty(level, pos);
            return true;
        }
        return false;
    }

    /**
     * 方块形态是否可作为绑定承载（只判方块本身，不判是否已绑定）。
     *
     * @param state 方块状态（null → false）
     * @return 带方块实体 → true
     */
    public static boolean isBindableState(@Nullable BlockState state) {
        return state != null && !state.isAir() && state.hasBlockEntity();
    }

    /**
     * 标脏方块实体（capability 状态变化后必须做，否则不写盘）。
     *
     * @param level 服务端世界
     * @param pos   方块坐标
     */
    private static void markDirty(ServerLevel level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be != null) {
            be.setChanged();
        }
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
