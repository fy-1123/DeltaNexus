package com.deltanexus.system.container;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.loot.LootItems;
import com.deltanexus.system.loot.LootSearchService;
import com.deltanexus.system.loot.LootTable;

/**
 * 战利品容器菜单（0.6.0Beta W12 建立，W21 改为「真物品留在槽里」）。
 *
 * <p>绑定方块（<b>任意</b>非空气 / 非流体方块，不要求是容器）右键时由
 * {@code com.deltanexus.system.loot.LootContainerEvents} 打开本菜单：</p>
 * <ul>
 *     <li>固定 {@value #SLOTS} 格（9 列 × {@value #ROWS} 行），从 {@code (8, 18)} 开始；</li>
 *     <li>玩家背包 27 格 + 快捷栏 9 格：整体下移到容器行数之后，间距与原版箱子一致；</li>
 *     <li><b>W21 起容器是真实内容源</b>（用户 m05417「要和插件的效果一样」）：开箱时
 *         {@link LootSearchService#beginLoot} 一次性掷表、把结果铺进这些格子——未揭开的格铺
 *         {@code deltanexus:loot_search_item} 占位（拿不走），到点由
 *         {@link LootSearchService#tick} 换成真物品，<b>真物品留在槽里由玩家自己拿</b>；</li>
 *     <li><b>绝不读取目标方块自带容器</b>（箱子/熔炉等的原版物品不会被读出，也不会打开原版菜单）。</li>
 * </ul>
 *
 * <p><b>双端构造</b>：服务端由 {@link #serverMenu(int, Inventory, BlockPos, String)} 直接给容器；
 * 客户端由 {@code IForgeMenuType} 的工厂从 {@link FriendlyByteBuf} 读方块位置，用本地空容器兜底
 * （界面必须永远能开，不能因为区块没同步就崩）。客户端的容器内容由
 * {@link AbstractContainerMenu#broadcastChanges()} 的槽位同步填充，无需自行计算。</p>
 */
public class LootContainerMenu extends AbstractContainerMenu {

    /** 容器区每行格数（与原版箱子一致）。 */
    public static final int COLUMNS = 9;

    /** 容器区行数（6 行 = 54 格）。 */
    public static final int ROWS = 6;

    /** 战利品容器格数（9 × 6）。 */
    public static final int SLOTS = COLUMNS * ROWS;

    /** 玩家背包 + 快捷栏格数。 */
    public static final int PLAYER_SLOTS = 36;

    /** 界面打开的有效距离平方（8 格）。 */
    public static final double MAX_DISTANCE_SQ = 64.0D;

    private static final int CONTAINER_X = 8;
    private static final int CONTAINER_Y = 18;
    private static final int PLAYER_TOP = CONTAINER_Y + ROWS * 18 + 14;
    private static final int HOTBAR_TOP = PLAYER_TOP + 58;

    /** 容器内容的数据源（W21 起是真实内容：真物品 + 占位物品）。 */
    private final Container container;

    /** 绑定的方块坐标（客户端从缓冲区读到；null = 未知，不做距离校验）。 */
    private final BlockPos pos;

    /** 该方块绑定的战利品表 id（客户端为 null）。 */
    private final String tableId;

    /**
     * 客户端构造：从缓冲区读方块位置，用空容器兜底。
     *
     * @param containerId 窗口 id
     * @param inventory   玩家背包
     * @param buf         缓冲区（null → 坐标为 null）
     */
    public LootContainerMenu(int containerId, Inventory inventory, FriendlyByteBuf buf) {
        this(containerId, inventory, new SimpleContainer(SLOTS), readPos(buf), null);
    }

    /**
     * 服务端/测试构造：显式给出容器、坐标与绑定表。
     *
     * @param containerId 窗口 id
     * @param inventory   玩家背包
     * @param container   容器（null → 空 54 格兜底）
     * @param pos         绑定方块坐标（可空）
     * @param tableId     绑定表 id（可空，仅服务端使用）
     */
    public LootContainerMenu(int containerId, Inventory inventory, Container container,
                            BlockPos pos, String tableId) {
        super(menuTypeOrNull(), containerId);
        this.container = container == null ? new SimpleContainer(SLOTS) : container;
        this.pos = pos == null ? null : pos.immutable();
        this.tableId = tableId == null || tableId.isBlank() ? null : tableId.trim();
        if (inventory != null && this.container.getContainerSize() > 0) {
            this.container.startOpen(inventory.player);
        }
        // 容器槽位：固定 54 格（9 × 6）；未揭开的占位格拿不走（见 LootSlot#mayPickup）。
        for (int index = 0; index < SLOTS; index++) {
            int row = index / COLUMNS;
            int column = index % COLUMNS;
            addSlot(new LootSlot(this.container, index, CONTAINER_X + column * 18,
                    CONTAINER_Y + row * 18));
        }
        if (inventory == null) {
            return;
        }
        // 玩家背包与快捷栏：整体下移到 6 行容器之后。
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9, CONTAINER_X + column * 18,
                        PLAYER_TOP + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, CONTAINER_X + column * 18, HOTBAR_TOP));
        }
    }

    /**
     * 服务端开界面用：一份全新的 54 格容器（内容由 {@link LootSearchService#beginLoot} 填充）。
     *
     * @param containerId 窗口 id
     * @param inventory   玩家背包
     * @param pos         绑定方块坐标
     * @param tableId     绑定表 id
     * @return 菜单
     */
    public static LootContainerMenu serverMenu(int containerId, Inventory inventory, BlockPos pos,
                                               String tableId) {
        return new LootContainerMenu(containerId, inventory, new SimpleContainer(SLOTS), pos, tableId);
    }

    /** @return 容器内容数据源（真物品 + 占位物品） */
    public Container container() {
        return container;
    }

    /** @return 绑定的方块坐标（客户端为缓冲区读到的值；可空） */
    public BlockPos pos() {
        return pos;
    }

    /** @return 绑定的战利品表 id（客户端为 null） */
    public String tableId() {
        return tableId;
    }

    /** @return 兜底界面标题（lang 键 {@code container.deltanexus.loot}） */
    public static Component defaultTitle() {
        return Component.translatable("container.deltanexus.loot");
    }

    /**
     * 按战利品表算出界面标题（W19 用户 m01413 第 5 条：容器标题要可配置）。
     *
     * <p>优先级：表级 {@code display_name}（写字面量，见 AGENTS §3.7）→ 兜底翻译键
     * {@code container.deltanexus.loot}。表不存在 / 没配名字时一律回落到兜底键，
     * <b>绝不把裸表 id 或裸翻译键显示给玩家</b>。</p>
     *
     * @param tableId 战利品表 id（null / 空白 → 兜底标题）
     * @return 标题组件（恒非 null）
     */
    public static Component titleFor(String tableId) {
        if (tableId != null && !tableId.isBlank()) {
            LootTable table = LootConfig.table(tableId);
            if (table != null && table.hasDisplayName()) {
                return Component.literal(table.displayName());
            }
        }
        return defaultTitle();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        // 未揭开的占位格不能被 shift-click 拿走（与 mayPickup 的判定保持同一条规则）。
        if (index < SLOTS && LootSlot.isPlaceholder(slot.getItem())) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        boolean moved;
        if (index < SLOTS) {
            // 容器 → 玩家背包/快捷栏。
            moved = moveItemStackTo(stack, SLOTS, SLOTS + PLAYER_SLOTS, true);
        } else {
            // 玩家背包 → 容器。
            moved = moveItemStackTo(stack, 0, SLOTS, false);
        }
        if (!moved) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        if (stack.getCount() == original.getCount()) {
            return ItemStack.EMPTY;
        }
        slot.onTake(player, stack);
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        if (player == null) {
            return false;
        }
        if (pos == null) {
            return true;
        }
        return player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D)
                <= MAX_DISTANCE_SQ;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        container.stopOpen(player);
        if (player instanceof ServerPlayer serverPlayer) {
            // W21：关箱子只「暂停」揭格动画，保留进度（对应插件 pauseAnimation）；
            // SEARCHED（已搜过哪些格）与暂停的会话都保留，重开时续上、不重复刷取。
            LootSearchService.pause(serverPlayer);
        }
    }

    /**
     * 战利品容器槽位：未揭开的格子（内容是占位物品）<b>不允许拿取</b>。
     *
     * <p>对应 PhatLoots {@code listeners/PhatLootsListener.java:142-197}「搜刮中禁止拿取」：
     * 插件靠 PDC 标记 + 事件拦截，这里直接在槽位层判定——{@code AbstractContainerMenu#doClick}
     * 的各个分支都会先问 {@link Slot#mayPickup}（javap 核实 5 处），所以覆盖它就够了。</p>
     *
     * <p>判定依据是<b>物品本身是不是占位物品</b>，不是服务端另存的布尔数组：这样客户端也能
     * 得到同样的结论（客户端容器内容由槽位同步填充），不必再为「哪一格揭开了」加一份同步状态。</p>
     */
    public static class LootSlot extends Slot {

        /**
         * 构造一个战利品槽位。
         *
         * @param container 容器
         * @param index     槽位下标
         * @param x         屏幕 X
         * @param y         屏幕 Y
         */
        public LootSlot(Container container, int index, int x, int y) {
            super(container, index, x, y);
        }

        /**
         * 判定一个物品堆是不是「搜刮中」的占位物品。
         *
         * @param stack 物品堆
         * @return 是占位物品返回 true
         */
        public static boolean isPlaceholder(ItemStack stack) {
            if (stack == null || stack.isEmpty()) {
                return false;
            }
            if (!LootItems.LOOT_SEARCH_ITEM.isPresent()) {
                return false;
            }
            return stack.getItem() == LootItems.LOOT_SEARCH_ITEM.get();
        }

        @Override
        public boolean mayPickup(Player player) {
            return !isPlaceholder(getItem());
        }

        @Override
        public boolean allowModification(Player player) {
            return !isPlaceholder(getItem());
        }
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 安全取菜单类型：未注册（单测环境）时返回 null，{@link AbstractContainerMenu} 允许 null。 */
    private static MenuType<?> menuTypeOrNull() {
        try {
            return ContainerRegistry.LOOT_CONTAINER_MENU.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 从缓冲区读方块位置（空缓冲区 → null）。 */
    private static BlockPos readPos(FriendlyByteBuf buf) {
        if (buf == null) {
            return null;
        }
        try {
            return buf.readBlockPos();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
