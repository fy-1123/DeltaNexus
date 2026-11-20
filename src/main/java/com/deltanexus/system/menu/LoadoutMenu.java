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

import javax.annotation.Nullable;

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
 *   ┌ 装备区 ─────────────────────────────────────────────┐
 *   │  [头盔]                    [胸挂]                   │
 *   │         ┌ 玩家模型 ┐                               │
 *   │  [胸甲]  └──────────┘      [背包]                   │
 *   └─────────────────────────────────────────────────────┘
 *   胸挂网格（RIG）                          背包网格（BACKPACK）
 *   口袋 5 格
 *   快捷栏 9 格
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

    // ---- 装备区（B11-5c：中间玩家模型 + 四周四个装备槽，用户 m12796 参照图2）----

    /**
     * 装备区顶部（相对面板）。
     *
     * <p><b>为什么是 38 而不是 30</b>（用户 m13850「还是有轻微错位」）：主标题条占
     * {@code y+4 .. y+18}，而槽位标签画在 {@code slot.y - 11} 处、{@code drawSectionLabel}
     * 的条带又从基线往上 4px 往下 14px（高 18）。{@code EQUIP_TOP = 30} 时标签条带是
     * 19..37，与标题条只差 1px，视觉上「行前战备」和「头盔 / 胸挂」挤在同一带。
     * 抬到 38 之后标签条带是 23..41，与标题条之间留出 5px 呼吸。</p>
     */
    public static final int EQUIP_TOP = 38;
    /** 装备槽边长（与原版盔甲槽一致，18px）。 */
    public static final int EQUIP_CELL = 18;
    /** 左侧槽与模型、模型与右侧槽之间的水平间隙。 */
    public static final int EQUIP_GAP = 6;
    /** 中间玩家模型的占位宽度（像素）。 */
    public static final int MODEL_W = 88;
    /** 装备区高度：模型高度（74）刚好容下两个 18px 槽 + 间距。 */
    public static final int EQUIP_H = 74;
    /** 装备区的最小左边距（装备区在左侧内容区里居中，但不会比这个更靠左）。 */
    public static final int EQUIP_LEFT_X = 8;
    /** 装备区总宽：左槽 + 间隙 + 模型 + 间隙 + 右槽。 */
    public static final int EQUIP_W = EQUIP_CELL * 2 + EQUIP_GAP * 2 + MODEL_W;
    /** 上下两个槽之间的垂直间距。 */
    public static final int EQUIP_ROW_GAP = 20;
    /** 装备区底边。 */
    public static final int EQUIP_BOTTOM = EQUIP_TOP + EQUIP_H;

    /** 装备网格的左上角（相对面板）。 */
    public static final int GEAR_TOP = EQUIP_BOTTOM + 26;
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
    /**
     * 玩家区三组（口袋 / 快捷栏 / 主背包）之间的垂直间距。
     *
     * <p><b>这一条踩过坑</b>（用户 m12796「UI错位(图1)」）：组标题画在槽位上方 13px，
     * 而 {@code DnUiTheme.drawSectionLabel} 的条带是从 {@code y-4} 到 {@code y+14}（高 18）。
     * 原来组间距只有 {@code CELL + 4 = 22}，于是上一组标题的条带会向下盖住上一组槽位的下半部分
     * ——图1 里「口袋」「快捷栏」两个标题几乎压在一起就是这么来的。
     * 组间距必须 ≥ 标题条带高度（18）+ 槽行高（18）的差值，取 18 即两组标题基线相差 36px。</p>
     */
    public static final int GROUP_GAP = 18;

    /** 四个装备槽的枚举顺序即下标。 */
    private static final LoadoutSlot[] EQUIP_SLOTS = LoadoutSlot.values();

    private final StoreContainer rigGrid;
    private final StoreContainer backpackGrid;
    private final Player player;

    /** 四个装备槽（按 {@link LoadoutSlot#ordinal()} 索引）。 */
    private final LoadoutEquipSlot[] equipSlots = new LoadoutEquipSlot[EQUIP_SLOTS.length];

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

        // ---- 四个装备槽（必须最先加：下标 = LoadoutSlot.ordinal()）----
        int equipOrigin = equipOriginX(panelWidth());
        for (LoadoutSlot kind : EQUIP_SLOTS) {
            int x = equipSlotX(kind, equipOrigin);
            int y = equipSlotY(kind);
            LoadoutEquipSlot slot = kind.equipment() != null
                    ? new LoadoutEquipSlot(inv, kind, x, y)
                    : new LoadoutEquipSlot(player, kind, x, y);
            this.equipSlots[kind.ordinal()] = slot;
            addSlot(slot);
        }

        // ---- 装备网格 ----
        this.rigSlotStart = this.slots.size();
        this.rigSlotCount = this.rigGrid.store().size();
        addGridSlots(this.rigGrid, RIG_X);

        this.backpackSlotStart = this.slots.size();
        this.backpackSlotCount = this.backpackGrid.store().size();
        addGridSlots(this.backpackGrid, BACKPACK_X);

        // ---- 玩家区 ----
        int playerTop = playerTop();
        // 口袋：inv 9..13（GearPolicy.KEEP_SLOTS 以内的前 5 格）
        for (int i = 0; i < POCKETS; i++) {
            addSlot(new GridAwareSlot(inv, 9 + i, RIG_X + i * CELL, playerTop, player));
        }
        // 快捷栏：inv 0..8
        int hotbarY = hotbarY();
        for (int i = 0; i < HOTBAR; i++) {
            addSlot(new GridAwareSlot(inv, i, RIG_X + i * CELL, hotbarY, player));
        }
        // 主背包：inv 14..40（3 行 9 列）
        int mainY = mainTop();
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
    // 装备区坐标（界面画高亮与命中判定都读这里，避免两处各算一遍）
    // ------------------------------------------------------------------

    /**
     * 装备区整块的左边距（相对面板）。
     *
     * <p>装备区按「左槽 + 间隙 + 模型 + 间隙 + 右槽」定宽 = {@link #EQUIP_W}，
     * 在左侧内容区里居中；内容区比它窄时退回 {@link #EQUIP_LEFT_X}，
     * 宁可贴左边也不让槽位越出面板。</p>
     */
    public static int equipOriginX(int leftWidth) {
        return Math.max(EQUIP_LEFT_X, (leftWidth - EQUIP_W) / 2);
    }

    /** 装备槽的 X（左列两个在左，右列两个在右）。{@code originX} = {@link #equipOriginX(int)}。 */
    public static int equipSlotX(LoadoutSlot kind, int originX) {
        return switch (kind) {
            case HEAD, CHEST -> originX;
            case RIG, BACKPACK -> originX + EQUIP_CELL + EQUIP_GAP + MODEL_W + EQUIP_GAP;
        };
    }

    /** 装备槽的 Y（每列上槽在前）。 */
    public static int equipSlotY(LoadoutSlot kind) {
        return switch (kind) {
            case HEAD, RIG -> EQUIP_TOP;
            case CHEST, BACKPACK -> EQUIP_TOP + EQUIP_CELL + EQUIP_ROW_GAP;
        };
    }

    /** 玩家模型在装备区里的中心 X（相对面板）。 */
    public static int modelCenterX(int originX) {
        return originX + EQUIP_CELL + EQUIP_GAP + MODEL_W / 2;
    }

    /** 玩家模型脚底的 Y（相对面板）——{@code renderEntityInInventoryFollowsMouse} 的 y 就是这个。 */
    public static int modelFeetY() {
        return EQUIP_TOP + EQUIP_H - 4;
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

    /** 四个装备槽（按 {@link LoadoutSlot#ordinal()} 索引）。 */
    public LoadoutEquipSlot[] equipSlots() {
        return equipSlots;
    }

    /** 指定装备槽。 */
    public LoadoutEquipSlot equipSlot(LoadoutSlot kind) {
        return equipSlots[kind.ordinal()];
    }

    /** 菜单槽位下标 → 装备槽；不是装备槽则为 null。 */
    @Nullable
    public LoadoutEquipSlot equipSlotAt(int menuIndex) {
        return menuIndex >= 0 && menuIndex < EQUIP_SLOTS.length ? equipSlots[menuIndex] : null;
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

    /** 口袋那一行的 Y（相对面板）。 */
    public int playerTop() {
        return GEAR_TOP + gearRows() * CELL + GAP;
    }

    /** 快捷栏那一行的 Y（相对面板）。 */
    public int hotbarY() {
        return playerTop() + CELL + GROUP_GAP;
    }

    /** 主背包第一行的 Y（相对面板）。 */
    public int mainTop() {
        return playerTop() + (CELL + GROUP_GAP) * 2;
    }

    /** 面板建议宽度（背包网格右边缘 + 内边距，且不窄于装备区）。 */
    public int panelWidth() {
        int gearRight = BACKPACK_X + Math.max(1, backpackGrid.store().width()) * CELL + RIG_X;
        int equipRight = EQUIP_LEFT_X * 2 + EQUIP_W;
        return Math.max(gearRight, equipRight);
    }

    /**
     * 面板高度（相对坐标）。
     *
     * <p><b>底部为什么留 20 而不是 8</b>（用户 m13850「还是有轻微错位」）：主背包最后一行
     * 的下边缘就在 {@code mainTop() + 3 * CELL}，而 {@link com.deltanexus.system.client.gui.LoadoutScreen}
     * 还要在这下面画一行状态提示（{@code statusLine}）和三个按钮。原来只留 8px，
     * 状态行被算到 {@code panelH - BTN_H - PAD*2 - 10} 时正好压在背包最后一行的底边上。
     * 留 20 之后：内容底 = {@code mainTop+54}，状态行在 +10 处，按钮再往下 {@code PAD}。</p>
     */
    public int panelHeight() {
        return mainTop() + 3 * CELL + 20;
    }

    /** 指定槽位是否属于装备网格（界面据此区分「交易面板能往里放什么」）。 */
    public boolean isGearSlot(int menuIndex) {
        return (menuIndex >= rigSlotStart && menuIndex < rigSlotStart + rigSlotCount)
                || (menuIndex >= backpackSlotStart && menuIndex < backpackSlotStart + backpackSlotCount);
    }

    /** 指定槽位是否属于四个装备槽。 */
    public boolean isEquipSlot(int menuIndex) {
        return menuIndex >= 0 && menuIndex < EQUIP_SLOTS.length;
    }

    // ------------------------------------------------------------------
    // 原版契约
    // ------------------------------------------------------------------

    /**
     * Shift 快捷移动：装备槽 / 装备网格 → 玩家背包，玩家背包 → 先装备网格、再装备槽。
     *
     * <p>装备网格内部<b>不互相搬</b>（胸挂里塞背包要走手动拖拽，由 {@link GearSlot#mayPlace} 判嵌套），
     * 否则一次 Shift 就能把整件胸挂里的东西倒进背包，玩家很难预期。</p>
     *
     * <p>玩家区 → 装备槽这一步只在「装备网格都放不下」时才试：胸挂里能装的东西通常也能
     * 直接穿上，但先塞进网格更符合玩家的第一直觉（Shift 一般是「收进容器」）。</p>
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
            // 装备槽或装备网格 → 玩家区
            if (!moveItemStackTo(stack, gearEnd, slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            // 玩家区 → 先装备网格
            if (!moveItemStackTo(stack, rigSlotStart, gearEnd, false)) {
                // 网格放不下，再试四个装备槽
                if (!moveItemStackTo(stack, 0, EQUIP_SLOTS.length, false)) {
                    return ItemStack.EMPTY;
                }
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
