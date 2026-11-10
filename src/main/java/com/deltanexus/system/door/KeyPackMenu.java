package com.deltanexus.system.door;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.NonNullList;
import net.minecraft.world.InteractionHand;

/**
 * 钥匙包菜单（0.6.0Beta B2）：9 格，内容存在钥匙包物品自身的 NBT 里。
 *
 * <p><b>为什么不用 {@code ChestMenu}</b>：{@code ChestMenu} 的 {@code threeRows(int, Inventory, Container)}
 * 是 27 格（javap 实测），拿它装 9 格会多出 18 个空槽；自写 {@code AbstractContainerMenu} 更直接，
 * 也能顺手把「战局内只读」的门闸做在槽位层（{@link Slot#mayPlace}/{@link Slot#mayPickup}）。</p>
 *
 * <p><b>内容同步</b>：钥匙包在玩家手上，客户端手里也有同一个物品堆，所以客户端构造时
 * 直接从自己的物品 NBT 读内容，不额外发同步包——这与 {@code LootContainerMenu} 的
 * 「客户端本地空容器兜底」不同，因为那里内容由服务端权威生成、客户端无从得知。</p>
 */
public class KeyPackMenu extends AbstractContainerMenu {

    /** 每行格数。 */
    public static final int COLUMNS = 9;

    /** 玩家背包 + 快捷栏格数。 */
    public static final int PLAYER_SLOTS = 36;

    private static final int CONTAINER_X = 8;
    private static final int CONTAINER_Y = 18;
    private static final int PLAYER_TOP = CONTAINER_Y + 18 + 14;
    private static final int HOTBAR_TOP = PLAYER_TOP + 58;

    /** 背包内容（服务端权威；客户端是本地副本）。 */
    private final SimpleContainer container;

    /** 钥匙包物品堆（服务端是手里的那个；客户端是本地副本）。 */
    private final ItemStack pack;

    /** 是哪只手的钥匙包。 */
    private final InteractionHand hand;

    /**
     * 客户端构造：从缓冲区读手，再读本地物品 NBT。
     *
     * @param containerId 窗口 id
     * @param inventory   玩家背包
     * @param buf         缓冲区
     */
    public KeyPackMenu(int containerId, Inventory inventory, FriendlyByteBuf buf) {
        this(containerId, inventory, stackInHand(inventory.player, readHand(buf)), readHand(buf));
    }

    /**
     * 服务端/测试构造。
     *
     * @param containerId 窗口 id
     * @param inventory   玩家背包
     * @param pack        钥匙包物品堆
     * @param hand        哪只手
     */
    public KeyPackMenu(int containerId, Inventory inventory, ItemStack pack, InteractionHand hand) {
        super(menuTypeOrNull(), containerId);
        this.pack = pack == null ? ItemStack.EMPTY : pack;
        this.hand = hand == null ? InteractionHand.MAIN_HAND : hand;
        this.container = new SimpleContainer(KeyPackItem.SLOTS);
        loadFromNbt();

        boolean editable = inventory != null && DoorKeyPackService.editable(inventory.player);
        for (int index = 0; index < KeyPackItem.SLOTS; index++) {
            addSlot(new KeyPackSlot(container, index, CONTAINER_X + index * 18, CONTAINER_Y, editable));
        }
        if (inventory == null) {
            return;
        }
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

    /** @return 背包容器（测试与指令读内容用） */
    public Container container() {
        return container;
    }

    /** @return 是哪只手的钥匙包 */
    public InteractionHand hand() {
        return hand;
    }

    /** @return 钥匙包物品堆 */
    public ItemStack pack() {
        return pack;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (player == null || player.level().isClientSide) {
            return;
        }
        // 只读时不动 NBT：只读意味着「不能改包」，但玩家仍然可以看
        if (!DoorKeyPackService.editable(player)) {
            return;
        }
        saveToNbt();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        if (!DoorKeyPackService.editable(player)) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        boolean moved;
        if (index < KeyPackItem.SLOTS) {
            moved = moveItemStackTo(stack, KeyPackItem.SLOTS, KeyPackItem.SLOTS + PLAYER_SLOTS, true);
        } else {
            moved = moveItemStackTo(stack, 0, KeyPackItem.SLOTS, false);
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
        // 手里的钥匙包不会「走远」，只校验还拿着同一件
        return ItemStack.isSameItemSameTags(player.getItemInHand(hand), pack);
    }

    // ------------------------------------------------------------------
    // NBT 往返
    // ------------------------------------------------------------------

    private void loadFromNbt() {
        ListTag list = KeyPackItem.listOf(pack);
        NonNullList<ItemStack> items = NonNullList.withSize(KeyPackItem.SLOTS, ItemStack.EMPTY);
        if (!list.isEmpty()) {
            CompoundTag wrapper = new CompoundTag();
            wrapper.put("Items", list);
            try {
                ContainerHelper.loadAllItems(wrapper, items);
            } catch (RuntimeException e) {
                // 手改坏了就退回空包，不让界面打不开
                items = NonNullList.withSize(KeyPackItem.SLOTS, ItemStack.EMPTY);
            }
        }
        for (int i = 0; i < KeyPackItem.SLOTS; i++) {
            container.setItem(i, items.get(i));
        }
    }

    private void saveToNbt() {
        NonNullList<ItemStack> items = NonNullList.withSize(KeyPackItem.SLOTS, ItemStack.EMPTY);
        for (int i = 0; i < KeyPackItem.SLOTS; i++) {
            items.set(i, container.getItem(i));
        }
        CompoundTag wrapper = new CompoundTag();
        ContainerHelper.saveAllItems(wrapper, items);
        ListTag list = wrapper.getList("Items", net.minecraft.nbt.Tag.TAG_COMPOUND);
        KeyPackItem.setList(pack, list);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 安全取菜单类型（未注册时返回 null）。 */
    private static MenuType<?> menuTypeOrNull() {
        try {
            return DoorMenus.KEY_PACK_MENU.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static InteractionHand readHand(FriendlyByteBuf buf) {
        if (buf == null) {
            return InteractionHand.MAIN_HAND;
        }
        try {
            return buf.readBoolean() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        } catch (RuntimeException e) {
            return InteractionHand.MAIN_HAND;
        }
    }

    private static ItemStack stackInHand(Player player, InteractionHand hand) {
        if (player == null || hand == null) {
            return ItemStack.EMPTY;
        }
        return player.getItemInHand(hand);
    }

    /** 钥匙包槽位：只读时不可放、不可拿（但可以看）。 */
    public static class KeyPackSlot extends Slot {

        private final boolean editable;

        public KeyPackSlot(Container container, int index, int x, int y, boolean editable) {
            super(container, index, x, y);
            this.editable = editable;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return editable;
        }

        @Override
        public boolean mayPickup(Player player) {
            return editable;
        }

        @Override
        public boolean allowModification(Player player) {
            return editable;
        }
    }

}
