package com.deltanexus.system.capability;

import com.deltanexus.system.api.IPlayerData;
import com.deltanexus.system.common.Task;
import com.deltanexus.system.common.TaskStatus;
import com.deltanexus.system.common.WorkbenchRegistry;
import com.deltanexus.system.config.ModConfig;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.INBTSerializable;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.ItemStackHandler;
import org.jetbrains.annotations.NotNull;

import javax.annotation.Nullable;
import java.util.BitSet;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * 玩家数据实现（Capability）。
 *
 * <p>序列化（正确性优先）：{@link #serializeNBT()} 始终返回完整数据，
 * 杜绝任何路径（异常退出/增量跳过）下的存档丢失；反序列化失败会输出完整堆栈日志。</p>
 */
public class PlayerDataImpl implements IPlayerData, INBTSerializable<CompoundTag>, ICapabilityProvider {

    /**
     * 仓库存储（0.3.0Beta 重写：<b>网格内核 v2 是唯一存储</b>）。
     *
     * <p>{@link com.deltanexus.system.grid.GridHandlerBridge} 把网格暴露成旧的 {@code ItemStackHandler}
     * 形态，因此菜单槽位、制造扣料、交易交付、指令、Web 等既有调用点<b>无需改动</b>；
     * 但底层已经是「只存锚点 + 占用派生 + 唯一入口事务」的模型——占位物、派生标记都不复存在。</p>
     */
    private final com.deltanexus.system.grid.GridHandlerBridge warehouse;
    private final com.deltanexus.system.grid.GridHandlerBridge safeBox;
    private final BitSet unlocked = new BitSet(ModConfig.warehouseRows() * 9);
    private int warehouseLevel = 0;
    /** 安全箱等级（0 = 配置默认尺寸；>0 按安全箱升级树）。 */
    private int safeBoxLevel = 0;
    /** 工作台 id -> 任务队列（动态注册表；未知 id 惰性创建）。 */
    private final Map<String, Deque<Task>> tasks = new LinkedHashMap<>();
    private int nextTaskId = 1;
    /** 装备槽（0.5.0Beta）：下标 = {@link com.deltanexus.system.grid.GearKind#ordinal()}（胸挂 / 背包）。 */
    private final ItemStack[] equipped = {ItemStack.EMPTY, ItemStack.EMPTY};
    /**
     * 上次起装快照（B11c）：行前战备里「保存当前起装」存下的那一套。
     *
     * <p>结构见 {@link IPlayerData#getLastLoadout()}。空 tag = 还没保存过。
     * 用 {@link CompoundTag} 而不是强类型字段，是为了让「行前战备存什么」这件事完全由
     * {@code LoadoutService} 决定，改快照格式不用动存档层。</p>
     */
    private CompoundTag lastLoadout = new CompoundTag();

    public PlayerDataImpl() {
        // 容量 = 行数 x 9（每行 9 格）；配置未加载时（如客户端实体构造）回退默认 6 行 = 54
        int capacity = ModConfig.warehouseRows() * 9;
        int rows = Math.max(1, capacity / 9);
        warehouse = new com.deltanexus.system.grid.GridHandlerBridge(9, rows,
                new com.deltanexus.system.grid.GridHandlerBridge.Access() {
                    @Override
                    public boolean usable(int containerIndex) {
                        return isSlotUnlocked(containerIndex);
                    }
                });
        // 安全箱（0.3.0Beta：同样切到网格内核 v2；宽度 = 解锁列数，行数 = ⌈9/宽度⌉）
        safeBox = createSafeBox(this);
        for (WorkbenchRegistry.Workbench wb : WorkbenchRegistry.get().all()) {
            tasks.put(wb.id, new ConcurrentLinkedDeque<>());
        }
        unlockUpTo(Math.min(ModConfig.safeBaseSlots(), capacity));
        safeBox.refreshUsable();
    }

    /**
     * 安全箱存储（0.3.0Beta 重写：同样由网格内核 v2 持有）。
     *
     * <p>几何（0.5.1Beta 修正）：存储固定为 <b>3x3 网格</b>——解锁形状
     * （{@link #isSafeSlotUnlocked} 按「行 x 列」在 3 列网格左上角排布，索引一律按 3 列换算）
     * 与 UI 索引口径一致。旧实现用配置宽度（默认 1）建 1x9 列，大于 1x1 的物品在网格中
     * 找不到落点，点击放入时被清空光标「消失」。物品准入额外受 {@code SafeBoxRestrictions} 限制。</p>
     */
    private static com.deltanexus.system.grid.GridHandlerBridge createSafeBox(PlayerDataImpl owner) {
        int width = 3;
        int rows = 3;
        return new com.deltanexus.system.grid.GridHandlerBridge(width, rows,
                new com.deltanexus.system.grid.GridHandlerBridge.Access() {
                    @Override
                    public boolean usable(int containerIndex) {
                        return owner.isSafeSlotUnlocked(containerIndex);
                    }

                    @Override
                    public boolean accepts(ItemStack stack) {
                        // 安全箱准入：NBT 限制命中者禁止；0.5.0Beta 起胸挂/背包也不进安全箱
                        return !com.deltanexus.system.config.SafeBoxRestrictions.isRestricted(stack)
                                && !com.deltanexus.system.grid.GearConfig.isGear(stack);
                    }
                });
    }

    @Override
    public ItemStackHandler getWarehouseHandler() {
        return warehouse;
    }

    @Override
    public int getCapacity() {
        return warehouse.getSlots();
    }

    @Override
    public BitSet getUnlockedSlots() {
        return unlocked;
    }

    @Override
    public boolean isSlotUnlocked(int index) {
        return index >= 0 && index < getCapacity() && unlocked.get(index);
    }

    @Override
    public int getWarehouseLevel() {
        return warehouseLevel;
    }

    @Override
    public void setWarehouseLevel(int level) {
        this.warehouseLevel = Math.max(0, level);
    }

    @Override
    public void unlockUpTo(int totalSlots) {
        int cap = Math.min(totalSlots, getCapacity());
        for (int i = 0; i < cap; i++) {
            unlocked.set(i);
        }
        warehouse.refreshUsable();
    }

    @Override
    public void setUnlockedSlots(int totalSlots) {
        int n = Math.max(0, Math.min(totalSlots, getCapacity()));
        unlocked.clear();
        unlocked.set(0, n);
        // 0.3.0Beta v2：锁定“正被跨格物品占用”的格会被内核拒绝（保持容器合法），不会把物品挤掉
        warehouse.refreshUsable();
    }

    @Override
    public void resizeWarehouse(int newCapacity) {
        if (newCapacity <= getCapacity()) {
            return;
        }
        warehouse.resizeRows(Math.max(1, newCapacity / 9));
        warehouse.refreshUsable();
    }

    @Override
    public Deque<Task> getTasks(String workbenchId) {
        return tasks.computeIfAbsent(workbenchId, k -> new ConcurrentLinkedDeque<>());
    }

    @Override
    public Map<String, Deque<Task>> getAllTasks() {
        return tasks;
    }

    @Override
    public int nextTaskId() {
        return nextTaskId++;
    }

    @Override
    public ItemStack getWarehouseItem(int slot) {
        return slot >= 0 && slot < getCapacity() ? warehouse.getStackInSlot(slot) : ItemStack.EMPTY;
    }

    @Override
    public boolean setWarehouseItem(int slot, ItemStack stack) {
        if (!isSlotUnlocked(slot)) {
            return false;
        }
        warehouse.setStackInSlot(slot, stack);
        return true;
    }

    // ------------------------------------------------------------------
    // 安全箱（1.1.0Alpha）
    // ------------------------------------------------------------------

    @Override
    public ItemStackHandler getSafeBoxHandler() {
        return safeBox;
    }

    @Override
    public int getSafeBoxLevel() {
        return safeBoxLevel;
    }

    @Override
    public void setSafeBoxLevel(int level) {
        this.safeBoxLevel = Math.max(0, level);
        // 解锁格随等级变化 → 刷新可用格（锁定“正被跨格物品占用”的格会被内核拒绝，不会挤掉物品）
        safeBox.refreshUsable();
    }

    /** 安全箱解锁格数：0 级 = 配置默认 w x h；等级 > 0 = 升级树累计解锁格数（且不低于默认尺寸，只增不减）。 */
    @Override
    public int getSafeBoxUnlockedSlots() {
        int configDefault = Math.max(1, Math.min(9,
                ModConfig.safeBoxWidth() * ModConfig.safeBoxHeight()));
        if (safeBoxLevel <= 0) {
            return configDefault;
        }
        int treeSlots = com.deltanexus.system.config.UpgradeConfig.get().safeUnlockSlotsForLevel(safeBoxLevel);
        if (treeSlots <= 0) {
            return configDefault;
        }
        return Math.max(1, Math.min(9, Math.max(configDefault, treeSlots)));
    }

    /** 安全箱显示宽度（1 ~ 3 列；2.0.1Alpha 起按升级树解锁列数，0 级 = 配置默认宽度）。 */
    @Override
    public int getSafeBoxWidth() {
        return safeDim(0, ModConfig::safeBoxWidth);
    }

    /** 安全箱显示高度（1 ~ 3 行；2.0.1Alpha 起按升级树解锁行数，0 级 = 配置默认高度）。 */
    @Override
    public int getSafeBoxHeight() {
        return safeDim(1, ModConfig::safeBoxHeight);
    }

    /**
     * 安全箱某一维度（0 = 宽 / 1 = 高）的解锁尺寸。
     *
     * <p>0 级或升级树未给出尺寸时用 {@code configDefault}（配置默认值）；
     * 否则取升级树 {@code safeDimsForLevel} 对应轴并钳到 1 ~ 3。</p>
     */
    private int safeDim(int axis, java.util.function.IntSupplier configDefault) {
        if (safeBoxLevel <= 0) {
            return configDefault.getAsInt();
        }
        int[] dims = com.deltanexus.system.config.UpgradeConfig.get().safeDimsForLevel(safeBoxLevel);
        if (dims == null) {
            return configDefault.getAsInt();
        }
        return Math.max(1, Math.min(3, dims[axis]));
    }

    /**
     * 安全箱槽位是否解锁（2.0.3Alpha 行列形状）：按「行 x 列」形状解锁，
     * 即第 r 行 c 列（3x3 网格）当且仅当 r < 高度 && c < 宽度时可用
     * （2x2 = 2 行 2 列 = 110|110|000，不再是最前 N 格前缀）。
     */
    @Override
    public boolean isSafeSlotUnlocked(int index) {
        if (index < 0 || index >= 9) {
            return false;
        }
        int w = getSafeBoxWidth();
        int h = getSafeBoxHeight();
        return (index % 3) < w && (index / 3) < h;
    }

    // ------------------------------------------------------------------
    // 序列化（正确性优先：始终返回完整数据，杜绝任何路径下的存档丢失）
    // ------------------------------------------------------------------

    // ------------------------------------------------------------------
    // 装备（0.5.0Beta）：背包 / 胸挂
    // ------------------------------------------------------------------

    @Override
    public ItemStack getEquipped(com.deltanexus.system.grid.GearKind kind) {
        if (kind == null || kind.ordinal() >= equipped.length) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = equipped[kind.ordinal()];
        return stack == null ? ItemStack.EMPTY : stack;
    }

    @Override
    public boolean setEquipped(com.deltanexus.system.grid.GearKind kind, ItemStack stack) {
        if (kind == null || kind.ordinal() >= equipped.length) {
            return false;
        }
        ItemStack next = stack == null ? ItemStack.EMPTY : stack;
        // 种类校验：物品必须已被登记为该种类的装备（配置驱动），否则拒绝写入
        if (!next.isEmpty() && com.deltanexus.system.grid.GearConfig.kindOf(next.getItem()) != kind) {
            return false;
        }
        equipped[kind.ordinal()] = next;
        return true;
    }

    @Override
    public CompoundTag getLastLoadout() {
        // 返回副本：调用方（LoadoutService / 界面）会拿去遍历甚至改数量，
        // 直接给内部引用会让「读取」意外变成「修改存档里的快照」。
        return lastLoadout.copy();
    }

    @Override
    public void setLastLoadout(CompoundTag loadout) {
        lastLoadout = loadout == null ? new CompoundTag() : loadout.copy();
    }

    private static final String KEY_WAREHOUSE = "warehouse";
    private static final String KEY_LEVEL = "level";
    private static final String KEY_UNLOCKED = "unlocked";
    private static final String KEY_TASKS = "tasks";
    private static final String KEY_NEXT_TASK_ID = "next_task_id";
    private static final String KEY_ITEMS = "items";
    private static final String KEY_SAFE_BOX = "safe_box";
    private static final String KEY_SAFE_LEVEL = "safe_level";
    /** 装备槽（0.5.0Beta）：{@code { <kind>: <ItemStack NBT> }}，空槽不写。 */
    private static final String KEY_EQUIPMENT = "equipment";
    /** 上次起装（B11c）：行前战备「保存当前起装」存下的快照，空则不写。 */
    private static final String KEY_LAST_LOADOUT = "last_loadout";

    /**
     * 任务 NBT 键清单（写入与读取共用，杜绝读写键名漂移）。
     *
     * <p>NBT 按键取值，写入顺序与读取顺序无关；此处按构造 {@link Task} 的参数顺序排列：</p>
     * <ol>
     *   <li>{@link #TASK_ID}     —— 任务 id（int，全局唯一）</li>
     *   <li>{@link #TASK_RECIPE} —— 配方 id（string）</li>
     *   <li>{@link #TASK_START}  —— 开始时间（long）</li>
     *   <li>{@link #TASK_ACC}    —— 已累计毫秒（long）</li>
     *   <li>{@link #TASK_DUR}    —— 缓存总时长毫秒（long）</li>
     *   <li>{@link #TASK_STATUS} —— 状态 id（int）</li>
     * </ol>
     */
    private static final String TASK_ID = "id";
    private static final String TASK_RECIPE = "recipe";
    private static final String TASK_START = "start";
    private static final String TASK_ACC = "acc";
    private static final String TASK_DUR = "dur";
    private static final String TASK_STATUS = "status";

    @Override
    public CompoundTag serializeNBT() {
        return buildTag();
    }

    /**
     * 强制返回完整序列化数据（与 serializeNBT 一致）。
     * 用于 PlayerEvent.Clone 等需要无条件搬运数据的场景。
     */
    public CompoundTag serializeFull() {
        return buildTag();
    }

    /** 任务状态变化（完成/移除）时标记。保留以兼容调用方（序列化已无增量优化）。 */
    public void markTasksDirty() {
    }

    private CompoundTag buildTag() {
        // 0.3.0Beta：占位物只存在于运行态——任何落盘路径（自动保存 / 备份 / Clone 搬运）
        // 前统一清理，避免占位物写进存档、也避免「只有占位物的仓库」被判定为有进度
        com.deltanexus.system.grid.core.GridService.cleanSlaves(warehouse);
        com.deltanexus.system.grid.core.GridService.cleanSlaves(safeBox);
        CompoundTag root = new CompoundTag();
        CompoundTag wh = new CompoundTag();
        wh.putInt(KEY_LEVEL, warehouseLevel);
        wh.putLongArray(KEY_UNLOCKED, unlocked.toLongArray());
        wh.put(KEY_ITEMS, warehouse.serializeNBT());
        root.put(KEY_WAREHOUSE, wh);

        // 安全箱（1.1.0Alpha）：等级 + 物品（固定 9 格）
        CompoundTag safe = new CompoundTag();
        safe.putInt(KEY_SAFE_LEVEL, safeBoxLevel);
        safe.put(KEY_ITEMS, safeBox.serializeNBT());
        root.put(KEY_SAFE_BOX, safe);

        // 装备（0.5.0Beta）：按种类 id 存物品本体（内容已在物品 NBT 内，空槽不写以减小存档）
        CompoundTag gearTag = new CompoundTag();
        for (com.deltanexus.system.grid.GearKind kind : com.deltanexus.system.grid.GearKind.values()) {
            ItemStack gearStack = getEquipped(kind);
            if (!gearStack.isEmpty()) {
                gearTag.put(kind.id(), gearStack.save(new CompoundTag()));
            }
        }
        root.put(KEY_EQUIPMENT, gearTag);

        // 上次起装（B11c）：行前战备的快照。空则整段不写，旧存档无此段 = 「还没存过」。
        // 注意快照里可能含装备本体的 gear 网格段，占位物同样不能落盘——这里在 LoadoutService
        // 保存时已经 cleanSlaves 过，写入路径不再重复清理（清理需要重建物品栈，会改到快照本体）。
        if (!lastLoadout.isEmpty()) {
            root.put(KEY_LAST_LOADOUT, lastLoadout.copy());
        }

        CompoundTag tasksTag = new CompoundTag();
        for (Map.Entry<String, Deque<Task>> e : tasks.entrySet()) {
            ListTag list = new ListTag();
            for (Task t : e.getValue()) {
                CompoundTag taskTag = new CompoundTag();
                taskTag.putInt(TASK_ID, t.taskId);
                taskTag.putString(TASK_RECIPE, t.recipeId);
                taskTag.putLong(TASK_START, t.startTime);
                taskTag.putLong(TASK_DUR, t.cachedDurationMs);
                taskTag.putLong(TASK_ACC, t.accumulatedMs);
                taskTag.putInt(TASK_STATUS, t.status.id());
                list.add(taskTag);
            }
            tasksTag.put(e.getKey(), list);
        }
        root.put(KEY_TASKS, tasksTag);
        root.putInt(KEY_NEXT_TASK_ID, nextTaskId);
        return root;
    }

    @Override
    public void deserializeNBT(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) {
            com.deltanexus.system.DeltaNexus.LOGGER.debug("[DN] 玩家数据加载：无存档数据");
            return;
        }
        try {
            CompoundTag wh = tag.getCompound(KEY_WAREHOUSE);
            if (wh.contains(KEY_LEVEL)) {
                warehouseLevel = Math.max(0, wh.getInt(KEY_LEVEL));
            }
            if (wh.contains(KEY_UNLOCKED)) {
                unlocked.clear();
                int bit = 0;
                for (long l : wh.getLongArray(KEY_UNLOCKED)) {
                    for (int i = 0; i < 64; i++) {
                        if (((l >> i) & 1L) == 1L) {
                            unlocked.set(bit + i);
                        }
                    }
                    bit += 64;
                }
            }
            if (wh.contains(KEY_ITEMS)) {
                loadIfFits(wh.getCompound(KEY_ITEMS), getCapacity(), "仓库", warehouse);
            }
            // 安全箱（1.1.0Alpha；旧存档无此段则保持默认等级 0 + 空物品）
            if (tag.contains(KEY_SAFE_BOX)) {
                CompoundTag safe = tag.getCompound(KEY_SAFE_BOX);
                if (safe.contains(KEY_SAFE_LEVEL)) {
                    safeBoxLevel = Math.max(0, safe.getInt(KEY_SAFE_LEVEL));
                }
                if (safe.contains(KEY_ITEMS)) {
                    loadIfFits(safe.getCompound(KEY_ITEMS), 9, "安全箱", safeBox);
                }
            }
            // 装备（0.5.0Beta；旧存档无此段则保持空装备）
            CompoundTag gearTag = tag.getCompound(KEY_EQUIPMENT);
            for (com.deltanexus.system.grid.GearKind kind : com.deltanexus.system.grid.GearKind.values()) {
                if (gearTag.contains(kind.id(), Tag.TAG_COMPOUND)) {
                    equipped[kind.ordinal()] = ItemStack.of(gearTag.getCompound(kind.id()));
                }
            }
            // 上次起装（B11c；旧存档无此段则保持「还没存过」）
            if (tag.contains(KEY_LAST_LOADOUT, Tag.TAG_COMPOUND)) {
                lastLoadout = tag.getCompound(KEY_LAST_LOADOUT).copy();
            } else {
                lastLoadout = new CompoundTag();
            }
            CompoundTag tasksTag = tag.getCompound(KEY_TASKS);
            for (WorkbenchRegistry.Workbench wb : WorkbenchRegistry.get().all()) {
                Deque<Task> deque = tasks.computeIfAbsent(wb.id, k -> new ConcurrentLinkedDeque<>());
                deque.clear();
                // 新格式：任务按工作台 id 存储
                boolean hasNewKey = tasksTag.contains(wb.id, Tag.TAG_LIST);
                loadTasksInto(deque, tasksTag.getList(wb.id, Tag.TAG_COMPOUND));
                // 旧存档兼容：任务曾以配方目录名（armor_workbench 等）存储。
                // 严重修复：仅当目录名 ≠ id（默认工作台与 workbench add 均为 recipesDir = id，
                // 同 key 双载会导致任务翻倍、可重复领取奖励）且新 key 缺失时才回退加载
                if (!hasNewKey && !wb.recipesDir.equals(wb.id) && tasksTag.contains(wb.recipesDir, Tag.TAG_LIST)) {
                    loadTasksInto(deque, tasksTag.getList(wb.recipesDir, Tag.TAG_COMPOUND));
                }
            }
            nextTaskId = Math.max(1, tag.getInt(KEY_NEXT_TASK_ID));
            com.deltanexus.system.DeltaNexus.LOGGER.debug(
                    "[DN] 玩家数据加载成功：等级 {}, 解锁槽位 {}, 任务 {}",
                    warehouseLevel, unlocked.cardinality(), tasks.values().stream().mapToInt(Deque::size).sum());
        } catch (Exception e) {
            com.deltanexus.system.DeltaNexus.LOGGER.error("[DN] 玩家数据反序列化失败: {}", e.getMessage(), e);
        }
    }

    /**
     * 容量守卫加载：存档网格的 {@code Size} 不超过当前容量时反序列化，
     * 否则跳过物品加载（保留等级/解锁）并告警。
     *
     * <p>仓库与安全箱共用；{@code label} 只用于告警文案（运维 grep 依赖）。</p>
     *
     * @param itemsTag 存档中的网格 NBT
     * @param limit    当前容量上限
     * @param label    告警中的容器名（{@code 仓库} / {@code 安全箱}）
     * @param target   目标网格处理器
     */
    private static void loadIfFits(CompoundTag itemsTag, int limit, String label,
                                   com.deltanexus.system.grid.GridHandlerBridge target) {
        int stored = itemsTag.getInt("Size");
        if (stored <= limit) {
            target.deserializeNBT(itemsTag);
        } else {
            com.deltanexus.system.DeltaNexus.LOGGER.warn(
                    "[DN] 玩家{}容量不匹配，存档 {} > 当前 {}，跳过物品加载，等级保留",
                    label, stored, limit);
        }
    }

    /** 加载任务列表（按 taskId 去重：taskId 全局唯一，自愈历史双载 bug 造成的重复任务）。 */
    private void loadTasksInto(Deque<Task> deque, ListTag list) {
        for (int i = 0; i < list.size(); i++) {
            CompoundTag taskTag = list.getCompound(i);
            Task task = new Task(
                    taskTag.getInt(TASK_ID),
                    taskTag.getString(TASK_RECIPE),
                    taskTag.getLong(TASK_START),
                    taskTag.getLong(TASK_ACC),
                    taskTag.getLong(TASK_DUR),
                    TaskStatus.fromId(taskTag.getInt(TASK_STATUS)));
            boolean duplicate = false;
            for (Task t : deque) {
                if (t.taskId == task.taskId) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                deque.addLast(task);
            }
        }
    }

    // ------------------------------------------------------------------
    // ICapabilityProvider（作为 provider 提供给实体）
    // ------------------------------------------------------------------

    private final LazyOptional<IPlayerData> lazy = LazyOptional.of(() -> this);

    @Override
    public <T> @NotNull LazyOptional<T> getCapability(@NotNull Capability<T> cap) {
        return CapabilityAttacher.PLAYER_DATA.orEmpty(cap, lazy);
    }

    @Override
    public <T> @NotNull LazyOptional<T> getCapability(@NotNull Capability<T> cap, @org.jetbrains.annotations.Nullable net.minecraft.core.Direction side) {
        return CapabilityAttacher.PLAYER_DATA.orEmpty(cap, lazy);
    }
}
