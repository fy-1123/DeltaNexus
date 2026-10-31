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

import com.deltanexus.system.loot.LootSearchService;

/**
 * 战利品容器菜单（0.6.0Beta W12：54 格「逐格搜刮」界面）。
 *
 * <p>绑定方块（<b>任意</b>非空气 / 非流体方块，不要求是容器）右键时由
 * {@code com.deltanexus.system.loot.LootContainerEvents} 打开本菜单：</p>
 * <ul>
 *     <li>固定 {@value #SLOTS} 格（9 列 × {@value #ROWS} 行），从 {@code (8, 18)} 开始；</li>
 *     <li>玩家背包 27 格 + 快捷栏 9 格：整体下移到容器行数之后，间距与原版箱子一致；</li>
 *     <li>容器槽本身是<b>空占位</b>：真正的内容在玩家按住左键搜刮某一格时由服务端
 *         {@link com.deltanexus.system.loot.LootService#revealForSearch} 结算进背包
 *         （因此重开界面不会复制物品，搜过的格由 {@link LootSearchService#isSearched} 记住）；</li>
 *     <li><b>绝不读取目标方块自带容器</b>（箱子/熔炉等的原版物品不会被读出，也不会打开原版菜单）。</li>
 * </ul>
 *
 * <p><b>双端构造</b>：服务端由 {@link #serverMenu(int, Inventory, BlockPos, String)} 直接给容器；
 * 客户端由 {@code IForgeMenuType} 的工厂从 {@link FriendlyByteBuf} 读方块位置，用本地空容器兜底
 * （界面必须永远能开，不能因为区块没同步就崩）。</p>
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

    /** 容器内容的数据源（固定 54 格空容器；内容不落在这里）。 */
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
        // 容器槽位：固定 54 格（9 × 6）。
        for (int index = 0; index < SLOTS; index++) {
            int row = index / COLUMNS;
            int column = index % COLUMNS;
            addSlot(new Slot(this.container, index, CONTAINER_X + column * 18,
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
     * 服务端开界面用：一份全新的 54 格空容器。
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

    /** @return 容器内容数据源（测试/调试用；恒为 54 格空容器） */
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

    /** @return 界面标题（需要 lang 键 {@code container.deltanexus.loot}） */
    public static Component defaultTitle() {
        return Component.translatable("container.deltanexus.loot");
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) {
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
            // 只取消进行中的会话：SEARCHED（已搜过哪些格）必须保留，否则重开界面可重复刷取。
            LootSearchService.cancel(serverPlayer);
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
