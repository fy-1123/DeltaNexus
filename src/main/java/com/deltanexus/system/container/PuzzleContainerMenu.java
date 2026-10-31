package com.deltanexus.system.container;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * 解谜容器菜单（0.6.0Beta W5-C）。
 *
 * <p>只在玩家解谜成功后才会被服务端打开（{@link PuzzleSessionService#solve} 校验通过后
 * {@code NetworkHooks.openScreen}）。布局沿用原版箱子：</p>
 * <ul>
 *     <li>容器槽位：按配置 {@code slots}（1..54）动态排布，每行 9 格，从 {@code (8, 18)} 开始；</li>
 *     <li>玩家背包 27 格 + 快捷栏 9 格：整体下移到容器行数之后，间距与原版箱子一致。</li>
 * </ul>
 *
 * <p><b>双端构造</b>：服务端由方块实体 {@code createMenu} 直接传 {@link Container}；
 * 客户端由 {@code IForgeMenuType} 的工厂从 {@link FriendlyByteBuf} 读方块位置，
 * 再从本地世界取回同一个方块实体（不掉线的情况下必在，拿不到时用 27 格空容器兜底，保证界面不崩）。</p>
 */
public class PuzzleContainerMenu extends AbstractContainerMenu {

    /** 容器区每行格数（与原版箱子一致）。 */
    private static final int COLUMNS = 9;
    /** 客户端兜底容器格数（正常永远用不到，只是防「界面已开但区块还没同步」的极端情况）。 */
    private static final int FALLBACK_SIZE = 27;

    /** 容器内容的数据源（服务端是方块实体，客户端是本地方块实体或兜底容器）。 */
    private final Container container;

    /** 客户端构造：从缓冲区读方块位置，再解析出本地容器。 */
    public PuzzleContainerMenu(int containerId, Inventory inventory, FriendlyByteBuf buf) {
        this(containerId, inventory, resolveFromBuffer(inventory, buf));
    }

    /** 位置构造：用于测试/调试，从本地世界解析容器。 */
    public PuzzleContainerMenu(int containerId, Inventory inventory, BlockPos pos) {
        this(containerId, inventory, resolve(inventory, pos));
    }

    /** 容器构造：服务端打开菜单、方块实体提供数据时使用。 */
    public PuzzleContainerMenu(int containerId, Inventory inventory, Container container) {
        super(menuTypeOrNull(), containerId);
        this.container = container == null ? new SimpleContainer(FALLBACK_SIZE) : container;
        int size = this.container.getContainerSize();
        if (size > 0) {
            this.container.startOpen(inventory.player);
        }
        // 容器槽位：每行 9 格，最多 6 行（54 格）。
        for (int index = 0; index < size; index++) {
            int row = index / COLUMNS;
            int column = index % COLUMNS;
            addSlot(new Slot(this.container, index, 8 + column * 18, 18 + row * 18));
        }
        // 玩家背包与快捷栏：整体下移到容器行数之后。
        int containerRows = Math.max(1, (size + COLUMNS - 1) / COLUMNS);
        int playerTop = 18 + containerRows * 18 + 14;
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9, 8 + column * 18, playerTop + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 8 + column * 18, playerTop + 58));
        }
    }

    /** @return 容器内容数据源（测试/调试用）。 */
    public Container container() {
        return container;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        int containerSize = container.getContainerSize();
        boolean moved;
        if (index < containerSize) {
            // 容器 → 玩家背包/快捷栏。
            moved = moveItemStackTo(stack, containerSize, containerSize + 36, true);
        } else {
            // 玩家背包 → 容器。
            moved = moveItemStackTo(stack, 0, containerSize, false);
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
        return container.stillValid(player);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        container.stopOpen(player);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 安全取菜单类型：未注册（单测环境）时返回 null，{@link AbstractContainerMenu} 允许 null。 */
    private static MenuType<?> menuTypeOrNull() {
        try {
            return ContainerRegistry.PUZZLE_CONTAINER_MENU.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 从缓冲区读方块位置并解析本地容器。 */
    private static Container resolveFromBuffer(Inventory inventory, FriendlyByteBuf buf) {
        BlockPos pos = buf == null ? BlockPos.ZERO : buf.readBlockPos();
        return resolve(inventory, pos);
    }

    /** 从本地世界解析解谜容器方块实体；失败时用空容器兜底（界面不崩）。 */
    private static Container resolve(Inventory inventory, BlockPos pos) {
        if (inventory == null || inventory.player == null || pos == null) {
            return new SimpleContainer(FALLBACK_SIZE);
        }
        Level level = inventory.player.level();
        if (level == null) {
            return new SimpleContainer(FALLBACK_SIZE);
        }
        try {
            BlockEntity blockEntity = level.getBlockEntity(pos);
            if (blockEntity instanceof PuzzleContainerBlockEntity puzzle) {
                return puzzle;
            }
        } catch (RuntimeException e) {
            // 区块未加载/已卸载：走兜底容器。
        }
        return new SimpleContainer(FALLBACK_SIZE);
    }
}
