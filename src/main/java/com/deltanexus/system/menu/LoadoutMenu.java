package com.deltanexus.system.menu;

import com.deltanexus.system.client.GearClientState;
import com.deltanexus.system.grid.GearData;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.grid.GridStore;
import com.deltanexus.system.grid.StoreContainer;
import com.deltanexus.system.init.ModMenus;
import com.deltanexus.system.server.GearService;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * 行前战备菜单（B11c，用户 m08885 第 4 条）：一屏之内同时摆开「身上已有的东西」。
 *
 * <p>为什么必须是一个真的 {@link AbstractContainerMenu} 而不是自绘界面：
 * 装备（胸挂 / 背包）是<b>网格容器</b>，格子里物品的搬动必须走原版槽位通道，
 * 否则客户端与服务端的物品状态会各自漂移。自绘界面只能发指令式网络包，
 * 一次拖拽要拆成十几个包、还会丢掉原版的 Shift 快捷移动与拖拽分发。</p>
 *
 * <p>布局（相对面板左上角，{@link #CELL} = 18）：</p>
 * <pre>
 *   ┌ 胸挂网格（RIG，尺寸随物品 NBT 变化）┐  ┌ 背包网格（BACKPACK）┐
 *   │                                    │  │                    │
 *   └────────────────────────────────────┘  └────────────────────┘
 *   口袋 5 格   快捷栏 9 格
 *   主背包 27 格
 * </pre>
 *
 * <p>装备网格的写入回调与 {@link GearMenu} 完全一致：<b>每次写回都重新取一次当前装备</b>，
 * 因为装备物品本体可能在两次点击之间被别的路径换掉（换装、死亡掉落、指令），
 * 拿旧引用写回会把内容写到一件已经不在身上的装备里。</p>
 */
public class LoadoutMenu extends AbstractContainerMenu {

    /** 单格边长（像素）。 */
    public static final int CELL = 18;

    /** 两个装备网格的左上角（相对面板）。 */
    public static final int GEAR_TOP = 20;
    /** 胸挂网格的 X。 */
    public static final int RIG_X = 8;
    /** 背包网格的 X（胸挂最宽 9 列 = 162px，留 6px 间隙）。 */
    public static final int BACKPACK_X = 176;
    /** 装备网格与下方玩家区之间的间隙。 */
    public static final int GAP = 10;
    /** 口袋槽位数。 */
    public static final int POCKETS = 5;
    /** 快捷栏槽位数。 */
    public static final int HOTBAR = 9;

    private final StoreContainer rigGrid;
    private final StoreContainer backpackGrid;
    private final Player player;

    /** 胸挂网格的槽位区间。 */
    private final int rigSlotStart;
    private final int rigSlotCount;
    /** 背包网格的槽位区间。 */
    private final int backpackSlotStart;
    private final int backpackSlotCount;

    private long sentRigRevision = -1L;
    private long sentBackpackRevision = -1L;

    /** 服务端构造：从玩家当前装备现场建两个可写视图。 */
    public LoadoutMenu(int id, Inventory inv) {
        this(id, inv, true);
    }

    /**
     * @param live {@code true} = 服务端（建可写视图 + 落盘回调）；
     *             {@code false} = 客户端（用 {@link GearClientState} 的只读影子）
     */
    private LoadoutMenu(int id, Inventory inv, boolean live) {
        super(ModMenus.LOADOUT.get(), id);
        this.player = inv.player;
        if (live) {
            this.rigGrid = serverView(player, GearKind.RIG);
            this.backpackGrid = serverView(player, GearKind.BACKPACK);
        } else {
            this.rigGrid = GearClientState.container(GearKind.RIG);
            this.backpackGrid = GearClientState.container(GearKind.BACKPACK);
        }

        // ---- 装备网格 ----
        this.rigSlotStart = this.slots.size();
        this.rigSlotCount = this.rigGrid.store().size();
        addGridSlots(this.rigGrid, RIG_X);

        this.backpackSlotStart = this.slots.size();
        this.backpackSlotCount = this.backpackGrid.store().size();
        addGridSlots(this.backpackGrid, BACKPACK_X);

        // ---- 玩家区 ----
        int gearRows = Math.max(rigGrid.store().rows(), backpackGrid.store().rows());
        int playerTop = GEAR_TOP + gearRows * CELL + GAP;
        // 口袋：inv 9..13（GearPolicy.KEEP_SLOTS 以内的前 5 格）
        for (int i = 0; i < POCKETS; i++) {
            addSlot(new GridAwareSlot(inv, 9 + i, RIG_X + i * CELL, playerTop, player));
        }
        // 快捷栏：inv 0..8
        int hotbarY = playerTop + CELL + 4;
        for (int i = 0; i < HOTBAR; i++) {
            addSlot(new GridAwareSlot(inv, i, RIG_X + i * CELL, hotbarY, player));
        }
        // 主背包：inv 14..40（3 行 9 列）
        int mainY = hotbarY + CELL + 4;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new GridAwareSlot(inv, 14 + row * 9 + col,
                        RIG_X + col * CELL, mainY + row * CELL, player));
            }
        }
    }

    /** 客户端构造：不建可写视图，只读影子。 */
    public static LoadoutMenu client(int id, Inventory inv) {
        return new LoadoutMenu(id, inv, false);
    }

    private void addGridSlots(StoreContainer grid, int originX) {
        int width = Math.max(1, grid.store().width());
        int size = grid.store().size();
        for (int cell = 0; cell < size; cell++) {
            addSlot(new GearSlot(grid, cell,
                    originX + (cell % width) * CELL, GEAR_TOP + (cell / width) * CELL));
        }
    }

    // ------------------------------------------------------------------
    // 访问器（界面排版用）
    // ------------------------------------------------------------------

    public StoreContainer rigGrid() {
        return rigGrid;
    }

    public StoreContainer backpackGrid() {
        return backpackGrid;
    }

    /** 胸挂网格占的行数。 */
    public int rigRows() {
        return Math.max(1, rigGrid.store().rows());
    }

    /** 背包网格占的行数。 */
    public int backpackRows() {
        return Math.max(1, backpackGrid.store().rows());
    }

    /** 两个装备网格里较矮的那一行的行数（决定玩家区起点）。 */
    public int gearRows() {
        return Math.max(rigRows(), backpackRows());
    }

    /** 玩家区（口袋 / 快捷栏 / 主背包）第一格的世界 Y（相对面板）。 */
    public int playerTop() {
        return GEAR_TOP + gearRows() * CELL + GAP;
    }

    /** 面板建议宽度（背包网格右边缘 + 内边距）。 */
    public int panelWidth() {
        return BACKPACK_X + Math.max(1, backpackGrid.store().width()) * CELL + RIG_X;
    }

    /** 面板建议高度（主背包最后一行 + 内边距）。 */
    public int panelHeight() {
        return playerTop() + CELL * 2 + 4 + 3 * CELL + 8;
    }

    /** 指定槽位是否属于装备网格（界面据此区分「交易面板能往里放什么」）。 */
    public boolean isGearSlot(int menuIndex) {
        return (menuIndex >= rigSlotStart && menuIndex < rigSlotStart + rigSlotCount)
                || (menuIndex >= backpackSlotStart && menuIndex < backpackSlotStart + backpackSlotCount);
    }

    // ------------------------------------------------------------------
    // 原版契约
    // ------------------------------------------------------------------

    /**
     * Shift 快捷移动：装备网格 → 玩家背包，玩家背包 → 装备网格。
     *
     * <p>装备网格内部<b>不互相搬</b>（胸挂里塞背包要走手动拖拽，由 {@link GearSlot#mayPlace} 判嵌套），
     * 否则一次 Shift 就能把整件胸挂里的东西倒进背包，玩家很难预期。</p>
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = index >= 0 && index < slots.size() ? slots.get(index) : null;
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        int gearEnd = backpackSlotStart + backpackSlotCount;
        if (index < gearEnd) {
            // 装备 → 玩家区
            if (!moveItemStackTo(stack, gearEnd, slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            // 玩家区 → 装备网格
            if (!moveItemStackTo(stack, rigSlotStart, gearEnd, false)) {
                return ItemStack.EMPTY;
            }
        }
        if (stack.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return original;
    }

    /**
     * 界面是否还能用：<b>永远能</b>。
     *
     * <p><b>这一条踩过坑，不要改回「装备还在才有效」</b>（用户 m12193「战备打不开（闪了一下）」）：
     * 原版 {@code ServerPlayer.tick()} 每 tick 都会判 {@code containerMenu.stillValid(player)}，
     * 一旦为 false 就立刻 {@code closeContainer()}。旧实现要求「胸挂或背包至少有一件」，
     * 于是<b>身上一件装备都没有的新玩家点开战备，界面在同一 tick 里被服务端关掉</b>，
     * 客户端看到的就是「闪了一下」——而这恰恰是最需要这个界面的时刻（就是来配装的）。</p>
     *
     * <p>与 {@link GearMenu} 的语义差别是本质的：{@code GearMenu} 编辑的是<b>某一件</b>装备，
     * 那件被卸下后旧菜单确实该关（否则回调会往一个已经不在身上的物品里写 NBT）；
     * 而行前战备是<b>换装台</b>，它同时持有胸挂和背包两个视图，缺一件是常态，不是失效理由。
     * 两个视图的落盘回调（{@code serverView} 里的 flusher）已经各自重新取当前装备并判空，
     * 所以即使装备中途被换掉，也只会安静地不写，不会写坏东西。</p>
     */
    @Override
    public boolean stillValid(Player player) {
        // 玩家对象存在就有效：战备是随身界面，不依附方块、不依附某件装备。
        return player != null;
    }

    /**
     * 内容变了就整份重发一次几何。
     *
     * <p>装备内容存在物品 NBT 里、不在槽位里，原版槽位同步看不到它，
     * 所以两个装备的格子必须靠 {@code SyncGearPacket} 单独推。两个 revision 分开记，
     * 否则「只动了胸挂」也会让背包白重发一次。</p>
     */
    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (!(player instanceof net.minecraft.server.level.ServerPlayer serverPlayer)) {
            return;
        }
        if (rigGrid.store().revision() != sentRigRevision) {
            sentRigRevision = rigGrid.store().revision();
            GearService.sendSync(serverPlayer, GearKind.RIG);
        }
        if (backpackGrid.store().revision() != sentBackpackRevision) {
            sentBackpackRevision = backpackGrid.store().revision();
            GearService.sendSync(serverPlayer, GearKind.BACKPACK);
        }
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (player != null && !player.level().isClientSide()) {
            // 关界面时把两个网格各刷一次，确保 NBT 里的最终状态已落盘
            rigGrid.setChanged();
            backpackGrid.setChanged();
        }
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /**
     * 服务端可写视图。与 {@link GearMenu} 同一套写法：<b>每次写回都重新取一次当前装备</b>。
     */
    private static StoreContainer serverView(Player player, GearKind kind) {
        ItemStack gear = GearService.equipped(player, kind);
        GridStore store = GearData.read(gear);
        if (store == null) {
            store = new GridStore(kind.defaultSize().w(), kind.defaultSize().h());
        }
        return new StoreContainer(store, changed -> {
            ItemStack live = GearService.equipped(player, kind);
            if (live.isEmpty()) {
                return;
            }
            GearData.write(live, changed);
        });
    }
}
