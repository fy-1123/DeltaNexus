package com.deltanexus.system.api;

import com.deltanexus.system.common.Task;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ICapabilitySerializable;
import net.minecraftforge.items.ItemStackHandler;

import java.util.BitSet;
import java.util.Deque;
import java.util.Map;

/**
 * 玩家数据能力接口（对外 API）。
 *
 * <p>仓库：BitSet 记录已解锁槽位索引（而非 List&lt;Boolean&gt;），内存占用最小化；
 * 物品存放在容量固定的 {@link ItemStackHandler} 中。</p>
 *
 * <p>任务：每个工作台（动态注册表 id）独立存储 {@code ConcurrentLinkedDeque<Task>}，
 * 时间戳驱动，无 Tick 依赖。</p>
 */
public interface IPlayerData extends ICapabilitySerializable<CompoundTag> {

    /** 仓库物品存储（容量 = 配置的仓库最大容量）。 */
    ItemStackHandler getWarehouseHandler();

    /** 仓库总容量（硬编码上限 108）。 */
    int getCapacity();

    /** 已解锁槽位索引集合。 */
    BitSet getUnlockedSlots();

    /** 指定槽位是否已解锁。 */
    boolean isSlotUnlocked(int index);

    /** 当前仓库等级（由升级树驱动）。 */
    int getWarehouseLevel();

    /** 设置仓库等级。 */
    void setWarehouseLevel(int level);

    /** 解锁到前 totalSlots 个槽位（只增不减）。 */
    void unlockUpTo(int totalSlots);

    /**
     * 精确设置解锁槽位数量（前 totalSlots 个解锁，其余锁定；越界按容量截断）。
     * 仅供管理指令使用：缩小会锁定多余槽位，其中物品将暂时无法取出。
     */
    void setUnlockedSlots(int totalSlots);

    /**
     * 扩容仓库存储容量（仅增大，保留已有物品）。
     * 页数配置扩容后调用，使在线玩家会话内立即获得新容量（无需重登）。
     */
    void resizeWarehouse(int newCapacity);

    /** 某个工作台（id）的制造任务队列（WAITING + COMPLETED）。 */
    Deque<Task> getTasks(String workbenchId);

    /** 全部工作台的制造任务。 */
    Map<String, Deque<Task>> getAllTasks();

    /** 下一个任务唯一 ID（自增）。 */
    int nextTaskId();

    /** 取回指定槽位的物品。 */
    ItemStack getWarehouseItem(int slot);

    /** 设置指定槽位的物品（越界/未解锁返回 false）。 */
    boolean setWarehouseItem(int slot, ItemStack stack);

    // ------------------------------------------------------------------
    // 安全箱（1.1.0Alpha）：独立小仓储，最大 3x3=9 格，尺寸随安全箱升级树增长
    // ------------------------------------------------------------------

    /** 安全箱物品存储（固定容量 9 = 最大 3x3）。 */
    ItemStackHandler getSafeBoxHandler();

    /** 当前安全箱等级（0 = 配置默认尺寸）。 */
    int getSafeBoxLevel();

    /** 设置安全箱等级。 */
    void setSafeBoxLevel(int level);

    /** 安全箱当前解锁格数（0 级 = 配置默认 w x h；等级 > 0 按安全箱升级树，且不低于默认尺寸）。 */
    int getSafeBoxUnlockedSlots();

    /** 安全箱显示宽度（1 ~ 3 格）。 */
    int getSafeBoxWidth();

    /** 安全箱显示高度（1 ~ 3 格）。 */
    int getSafeBoxHeight();

    /** 指定安全箱槽位是否已解锁。 */
    boolean isSafeSlotUnlocked(int index);

    // ------------------------------------------------------------------
    // 装备（0.5.0Beta）：背包 / 胸挂（格子容器，内容存物品自身 NBT）
    // ------------------------------------------------------------------

    /**
     * 已装备的指定种类装备（未装备返回 {@link ItemStack#EMPTY}）。
     *
     * <p>「哪些物品算背包/胸挂」由配置决定（{@code GearConfig}），因此装备槽按<b>种类</b>而不是按槽位编号管理：
     * 种类为背包的物品只能进背包槽，胸挂只能进胸挂槽。</p>
     */
    ItemStack getEquipped(com.deltanexus.system.grid.GearKind kind);

    /**
     * 设置指定种类的装备槽（传空栈 = 卸下）。
     *
     * <p>调用方必须先保证物品确实是该种类的装备且已从原位置扣除；本方法只做「种类校验 + 落槽」，
     * 不做背包空间判定。</p>
     *
     * @return 是否写入成功（false = 该物品不是这种装备，槽位保持原样）
     */
    boolean setEquipped(com.deltanexus.system.grid.GearKind kind, ItemStack stack);

    /** 是否已装备某种类。 */
    default boolean hasEquipped(com.deltanexus.system.grid.GearKind kind) {
        return !getEquipped(kind).isEmpty();
    }

    /** 标记数据已变化（任务状态等直接字段修改后调用，确保存档）。 */
    default void markTasksDirty() {
    }

    // ------------------------------------------------------------------
    // 上次起装（B11c）：行前战备的「上次起装」快照
    // ------------------------------------------------------------------

    /**
     * 上一次保存的起装快照（B11c 行前战备的「上次起装」）。
     *
     * <p>结构由 {@code LoadoutService} 定义，目前是：</p>
     * <ul>
     *   <li>{@code rig} / {@code backpack} —— 装备本体的完整 {@link ItemStack} NBT（含 {@code gear} 网格段）；</li>
     *   <li>{@code pockets} —— {@link net.minecraft.nbt.ListTag}，5 个口袋槽位；</li>
     *   <li>{@code hotbar} —— {@link net.minecraft.nbt.ListTag}，9 个快捷栏槽位。</li>
     * </ul>
     *
     * <p><b>返回空 tag 表示「还没有保存过」</b>，调用方必须区分「没存过」与「存过但是空的」：
     * 前者应该提示「先保存一次起装」，后者应该如实说「上次起装是空的」。</p>
     *
     * <p>默认实现返回空 tag——这样任何 {@link IPlayerData} 的其他实现（测试桩、未来的替代实现）
     * 都不用改就能编译，代价只是没有「上次起装」功能。</p>
     */
    default CompoundTag getLastLoadout() {
        return new CompoundTag();
    }

    /**
     * 写入起装快照（传空 tag 等价于清空）。
     *
     * <p>实现方负责把内容序列化进存档；调用方不保证传入的 tag 之后不再被修改，
     * 因此实现方应当<b>复制一份</b>再存。</p>
     */
    default void setLastLoadout(CompoundTag loadout) {
    }
}
