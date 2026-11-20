package com.deltanexus.system.server;

import com.deltanexus.system.api.IPlayerData;
import com.deltanexus.system.grid.GearData;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.grid.GridEntry;
import com.deltanexus.system.grid.GridStore;
import com.deltanexus.system.grid.core.GridService;
import com.deltanexus.system.menu.LoadoutMenu;
import com.deltanexus.system.trade.TradeConfig;
import com.deltanexus.system.trade.TradeGood;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 行前战备服务（B11c，用户 m08885 第 4 条）。
 *
 * <p>三件事：</p>
 * <ol>
 *   <li><b>打开界面</b>——{@link #open(ServerPlayer)} 先发两份装备几何再开菜单
 *       （客户端构造菜单时要用，同通道有序，构造时必定已就绪）；</li>
 *   <li><b>保存 / 应用「上次起装」</b>——{@link #saveCurrent} 把当前身上这一套存进玩家数据，
 *       {@link #applyLast} 再从仓库里把东西<b>尽量</b>搬回来；</li>
 *   <li><b>快捷购买</b>——{@link #buyAndEquip} 复用交易行的成交路径买入，然后立刻从仓库搬到目标格。</li>
 * </ol>
 *
 * <p><b>「上次起装」的语义是「尝试」，不是「还原」</b>（用户原话：「尝试使用上次进入对局的装备」）：
 * 仓库里没有的东西不会凭空造出来，也不会静默跳过——{@link Result#missing()} 会逐条列出缺了什么，
 * 界面必须把这份清单摆给玩家看。这一点是刻意的：如果「上次起装」能无条件还原，
 * 玩家就可以靠「保存一次全装 → 反复点击还原」绕过仓库与货币，那是复制漏洞而不是功能。</p>
 */
public final class LoadoutService {

    /** 快照里的装备段键。 */
    public static final String KEY_RIG = "rig";
    public static final String KEY_BACKPACK = "backpack";
    /** 快照里的口袋段（5 格）。 */
    public static final String KEY_POCKETS = "pockets";
    /** 快照里的快捷栏段（9 格）。 */
    public static final String KEY_HOTBAR = "hotbar";
    /** 快照格式版本（将来改结构时用来判断能不能读）。 */
    public static final String KEY_VERSION = "version";
    public static final int SNAPSHOT_VERSION = 1;

    /** 口袋槽位数（与 {@link LoadoutMenu#POCKETS} 一致）。 */
    public static final int POCKETS = LoadoutMenu.POCKETS;
    /** 快捷栏槽位数（与 {@link LoadoutMenu#HOTBAR} 一致）。 */
    public static final int HOTBAR = LoadoutMenu.HOTBAR;

    /** 购买后自动选格（口袋 → 快捷栏 → 失败留仓库）。 */
    public static final int SLOT_AUTO = -1;
    /** 购买后放进胸挂网格。 */
    public static final int SLOT_RIG = -2;
    /** 购买后放进背包网格。 */
    public static final int SLOT_BACKPACK = -3;
    /**
     * 购买后直接戴到头盔位（原版 {@code EquipmentSlot.HEAD}）。
     *
     * <p>用户 m12796「交易行是在点击头盔，护甲，背包，胸挂检查所有符合指定类型的商品」：
     * 点了头盔槽再买头盔，期待的是「买完就戴上」，不是「进背包自己再戴一次」。
     * 这三个哨兵（连同 {@link #SLOT_RIG} / {@link #SLOT_BACKPACK}）都是负数，
     * 与 0..13 的背包槽位下标不重叠——判断顺序因此必须是「先哨兵、后下标」。</p>
     */
    public static final int SLOT_HEAD = -4;
    /** 购买后直接穿到胸甲位（原版 {@code EquipmentSlot.CHEST}）。 */
    public static final int SLOT_CHEST = -5;

    private LoadoutService() {
    }

    // ------------------------------------------------------------------
    // 打开界面
    // ------------------------------------------------------------------

    /**
     * 打开行前战备界面。
     *
     * <p>顺序不能反：<b>先</b> {@code sendAllSync}（客户端据此建两个只读影子容器），
     * <b>再</b> {@code openMenu}。反过来的话客户端构造 {@link LoadoutMenu} 时拿到的是默认尺寸的空容器，
     * 界面会先画一屏空格子，等几何包到了再跳一下。</p>
     */
    public static void open(ServerPlayer player) {
        if (player == null) {
            return;
        }
        if (!DnGate.check(player, DnGate.Feature.GEAR, "msg.dn.perm.denied.gear")) {
            return;
        }
        GearService.sendAllSync(player);
        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (id, inv, p) -> new LoadoutMenu(id, inv),
                Component.translatable("gui.dn.loadout.title")));
    }

    // ------------------------------------------------------------------
    // 保存 / 应用上次起装
    // ------------------------------------------------------------------

    /**
     * 把当前身上的这一套存成「上次起装」。
     *
     * <p>存的是<b>快照</b>（物品的完整 NBT 副本），不是引用：之后玩家换装、丢东西、死亡，
     * 快照都不受影响。装备本体里的网格段也会先清掉占位物再存——占位物是运行态的中间产物，
     * 落进存档再被读出来会被当成普通物品。</p>
     *
     * @return 存下来的物品件数（含装备本体自身），0 = 身上是空的，没有意义
     */
    public static int saveCurrent(ServerPlayer player) {
        IPlayerData data = data(player);
        if (data == null) {
            return 0;
        }
        CompoundTag root = new CompoundTag();
        root.putInt(KEY_VERSION, SNAPSHOT_VERSION);

        int saved = 0;
        for (GearKind kind : GearKind.values()) {
            ItemStack gear = data.getEquipped(kind);
            if (gear.isEmpty()) {
                continue;
            }
            ItemStack copy = gear.copy();
            // 装备内容里的占位物必须先清掉再落快照
            GridStore store = GearData.read(copy);
            if (store != null) {
                GridService.cleanSlaves(new com.deltanexus.system.grid.StoreContainer(store));
                GearData.write(copy, store);
            }
            root.put(keyOf(kind), copy.save(new CompoundTag()));
            saved++;
        }

        ListTag pockets = new ListTag();
        for (int i = 0; i < POCKETS; i++) {
            ItemStack stack = player.getInventory().getItem(9 + i);
            pockets.add(stack.isEmpty() ? new CompoundTag() : stack.save(new CompoundTag()));
            if (!stack.isEmpty()) {
                saved++;
            }
        }
        root.put(KEY_POCKETS, pockets);

        ListTag hotbar = new ListTag();
        for (int i = 0; i < HOTBAR; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            hotbar.add(stack.isEmpty() ? new CompoundTag() : stack.save(new CompoundTag()));
            if (!stack.isEmpty()) {
                saved++;
            }
        }
        root.put(KEY_HOTBAR, hotbar);

        data.setLastLoadout(root);
        return saved;
    }

    /** 是否保存过（用于界面区分「没存过」与「存过但是空的」）。 */
    public static boolean hasSnapshot(ServerPlayer player) {
        IPlayerData data = data(player);
        return data != null && !data.getLastLoadout().isEmpty();
    }

    /**
     * 尝试把「上次起装」搬回身上。
     *
     * <p>逐件处理，<b>能搬就搬、搬不动就记账</b>，绝不因为一件缺失就整批放弃。
     * 装备（胸挂 / 背包）只有当前位置为空时才会装回去——已经穿着的不会被顶掉，
     * 否则「点一下上次起装」会把玩家正在用的那件（可能装着战利品）直接覆盖掉。</p>
     */
    public static Result applyLast(ServerPlayer player) {
        IPlayerData data = data(player);
        if (data == null) {
            return new Result(0, List.of(), false);
        }
        CompoundTag snapshot = data.getLastLoadout();
        if (snapshot.isEmpty()) {
            return new Result(0, List.of(), false);
        }

        int restored = 0;
        List<String> missing = new ArrayList<>();

        // ---- 装备本体 ----
        for (GearKind kind : GearKind.values()) {
            String key = keyOf(kind);
            if (!snapshot.contains(key, Tag.TAG_COMPOUND)) {
                continue;
            }
            ItemStack wanted = ItemStack.of(snapshot.getCompound(key));
            if (wanted.isEmpty()) {
                continue;
            }
            if (!data.getEquipped(kind).isEmpty()) {
                // 已经穿着了：不覆盖，也不算缺
                continue;
            }
            ItemStack found = takeFromWarehouse(data, wanted, 1);
            if (found.isEmpty()) {
                missing.add(displayName(wanted));
                continue;
            }
            found.setCount(1);
            data.setEquipped(kind, found);
            restored++;
        }

        // ---- 口袋 / 快捷栏 ----
        restored += restoreInto(player, data, snapshot.getList(KEY_POCKETS, Tag.TAG_COMPOUND),
                9, POCKETS, missing);
        restored += restoreInto(player, data, snapshot.getList(KEY_HOTBAR, Tag.TAG_COMPOUND),
                0, HOTBAR, missing);

        if (restored > 0) {
            GearService.sendAllSync(player);
        }
        return new Result(restored, List.copyOf(missing), true);
    }

    /**
     * 把一段快照塞进背包的连续槽位。
     *
     * @param firstInventorySlot 这段快照对应的第一个背包槽位（口袋 = 9，快捷栏 = 0）
     */
    private static int restoreInto(ServerPlayer player, IPlayerData data, ListTag list,
                                   int firstInventorySlot, int count, List<String> missing) {
        int restored = 0;
        for (int i = 0; i < count; i++) {
            if (i >= list.size()) {
                break;
            }
            CompoundTag tag = list.getCompound(i);
            if (tag.isEmpty()) {
                continue;
            }
            ItemStack wanted = ItemStack.of(tag);
            if (wanted.isEmpty()) {
                continue;
            }
            int invSlot = firstInventorySlot + i;
            ItemStack current = player.getInventory().getItem(invSlot);
            if (!current.isEmpty()) {
                // 这一格已经有东西：不覆盖（覆盖会吞掉玩家手上的物品）
                continue;
            }
            ItemStack found = takeFromWarehouse(data, wanted, wanted.getCount());
            if (found.isEmpty()) {
                missing.add(displayName(wanted));
                continue;
            }
            player.getInventory().setItem(invSlot, found);
            restored += found.getCount();
        }
        return restored;
    }

    // ------------------------------------------------------------------
    // 快捷购买
    // ------------------------------------------------------------------

    /**
     * 从交易行买一件商品并立刻塞进目标格。
     *
     * <p>走 {@link TradeService#buyInternal}（不带权限闸、不弹提示）而不是 {@code buy}：
     * 界面自己负责提示，重复提示会让快捷购买连点几下就刷满聊天栏。</p>
     *
     * <p>成交的物品先进仓库（{@code executeBuy} 的既有行为），这里再把它搬出来。
     * 搬不动（目标格被占、装备网格放不下）时物品<b>留在仓库</b>——不会丢，界面提示「已放入仓库」。</p>
     *
     * @return 实际放进目标格的件数；0 = 没买成或没搬进去
     */
    public static int buyAndEquip(ServerPlayer player, String goodId, int qty, int targetSlot) {
        IPlayerData data = data(player);
        if (data == null || goodId == null || goodId.isBlank() || qty <= 0) {
            return 0;
        }
        TradeGood good = TradeConfig.get().good(goodId);
        if (good == null || !good.isListed()) {
            return 0;
        }
        int bought = TradeService.buyInternal(player, good, qty);
        if (bought <= 0) {
            return 0;
        }
        ItemStack proto = good.spec.buildStack(1);
        if (proto.isEmpty()) {
            return 0;
        }
        return moveFromWarehouse(player, data, proto, bought, targetSlot);
    }

    /**
     * 把仓库里匹配 {@code proto} 的物品搬到目标格。
     *
     * @param targetSlot {@link #SLOT_AUTO} / {@link #SLOT_RIG} / {@link #SLOT_BACKPACK} /
     *                   {@link #SLOT_HEAD} / {@link #SLOT_CHEST}，或 0..13 的背包槽位
     * @return 实际搬走的件数
     */
    private static int moveFromWarehouse(ServerPlayer player, IPlayerData data, ItemStack proto,
                                         int count, int targetSlot) {
        if (targetSlot == SLOT_RIG || targetSlot == SLOT_BACKPACK) {
            GearKind kind = targetSlot == SLOT_RIG ? GearKind.RIG : GearKind.BACKPACK;
            return moveIntoGear(player, data, proto, count, kind);
        }
        if (targetSlot == SLOT_HEAD || targetSlot == SLOT_CHEST) {
            net.minecraft.world.entity.EquipmentSlot equipment =
                    targetSlot == SLOT_HEAD
                            ? net.minecraft.world.entity.EquipmentSlot.HEAD
                            : net.minecraft.world.entity.EquipmentSlot.CHEST;
            return wearArmor(player, data, proto, count, equipment);
        }
        int moved = 0;
        int remaining = count;
        if (targetSlot >= 0 && targetSlot < POCKETS + HOTBAR) {
            // 指定背包槽位：只往那一格放，放不下就留在仓库
            int taken = takeIntoSlot(player, data, proto, targetSlot, remaining);
            return taken;
        }
        // 自动：口袋 → 快捷栏
        for (int i = 9; i < 9 + POCKETS && remaining > 0; i++) {
            int taken = takeIntoSlot(player, data, proto, i, remaining);
            remaining -= taken;
            moved += taken;
        }
        for (int i = 0; i < HOTBAR && remaining > 0; i++) {
            int taken = takeIntoSlot(player, data, proto, i, remaining);
            remaining -= taken;
            moved += taken;
        }
        return moved;
    }

    /**
     * 把仓库里的盔甲直接穿到原版装备位。
     *
     * <p>三条硬规矩，少一条就会出问题：</p>
     <ol>
     *   <li><b>先验能不能穿</b>：{@code proto.canEquip(equipment, player)} 为假就直接返回 0
     *       （买到的不是头盔却点了头盔槽），物品留在仓库，不丢。</li>
     *   <li><b>槽里已有东西就不换</b>：原版换装会把旧头盔挤到光标上，而这里是「买完自动穿」，
     *       玩家没在看光标，掉了就找不回来了。已经有装备时返回 0，让物品留在仓库，
     *       界面提示「已放入仓库」。</li>
     *   <li><b>一次只穿一件</b>：装备位只有一格，{@code count > 1} 时只取 1 件，
     *       其余留在仓库。</li>
     </ol>
     *
     * @return 实际穿上的件数（0 或 1）
     */
    private static int wearArmor(ServerPlayer player, IPlayerData data, ItemStack proto,
                                 int count, net.minecraft.world.entity.EquipmentSlot equipment) {
        if (count <= 0 || proto.isEmpty()) {
            return 0;
        }
        if (!proto.canEquip(equipment, player)) {
            return 0;
        }
        if (!player.getItemBySlot(equipment).isEmpty()) {
            return 0;
        }
        ItemStack taken = takeFromWarehouse(data, proto, 1);
        if (taken.isEmpty()) {
            return 0;
        }
        ItemStack one = taken.copyWithCount(1);
        player.setItemSlot(equipment, one);
        // 多取出来的（理论上不会有，takeFromWarehouse 只要 1 件）退回仓库，绝不静默吞掉
        if (taken.getCount() > 1) {
            ItemStack back = taken.copy();
            back.shrink(1);
            com.deltanexus.system.grid.InventoryGridHandler.placeIntoWarehouse(player, back, false);
        }
        return 1;
    }

    /** 往一个指定背包槽位放（空则直接放；同类则并堆）。 */
    private static int takeIntoSlot(ServerPlayer player, IPlayerData data, ItemStack proto,
                                    int invSlot, int want) {
        if (want <= 0) {
            return 0;
        }
        ItemStack current = player.getInventory().getItem(invSlot);
        if (!current.isEmpty() && !ItemStack.isSameItemSameTags(current, proto)) {
            return 0;
        }
        int room = current.isEmpty()
                ? Math.min(want, proto.getMaxStackSize())
                : Math.min(want, current.getMaxStackSize() - current.getCount());
        if (room <= 0) {
            return 0;
        }
        ItemStack taken = takeFromWarehouse(data, proto, room);
        if (taken.isEmpty()) {
            return 0;
        }
        if (current.isEmpty()) {
            player.getInventory().setItem(invSlot, taken);
        } else {
            current.grow(taken.getCount());
        }
        return taken.getCount();
    }

    /** 往装备网格里放（并堆优先，再找空位）。 */
    private static int moveIntoGear(ServerPlayer player, IPlayerData data, ItemStack proto,
                                    int count, GearKind kind) {
        ItemStack gear = data.getEquipped(kind);
        if (gear.isEmpty()) {
            return 0;
        }
        GridStore store = GearData.read(gear);
        if (store == null) {
            return 0;
        }
        int remaining = count;
        int moved = 0;
        while (remaining > 0) {
            ItemStack taken = takeFromWarehouse(data, proto, remaining);
            if (taken.isEmpty()) {
                break;
            }
            GridEntry entry = GridEntry.of(taken, false);
            int left = store.insert(entry);
            moved += taken.getCount() - left;
            if (left > 0) {
                // 放不下：把剩余退回仓库，避免物品消失
                ItemStack back = taken.copy();
                back.setCount(left);
                com.deltanexus.system.grid.InventoryGridHandler.placeIntoWarehouse(player, back, false);
                break;
            }
            remaining = count - moved;
        }
        if (moved > 0) {
            GearData.write(gear, store);
            GearService.sendSync(player, kind);
        }
        return moved;
    }

    // ------------------------------------------------------------------
    // 仓库搬运
    // ------------------------------------------------------------------

    /**
     * 从仓库里取最多 {@code count} 件匹配 {@code proto} 的物品（真取，非模拟）。
     *
     * <p>按槽位顺序逐格取，凑够就停。取出来的栈已从仓库扣除，调用方负责放置；
     * 放置失败必须自己还回去，否则物品凭空消失。</p>
     */
    private static ItemStack takeFromWarehouse(IPlayerData data, ItemStack proto, int count) {
        if (count <= 0) {
            return ItemStack.EMPTY;
        }
        var handler = data.getWarehouseHandler();
        int remaining = count;
        ItemStack first = ItemStack.EMPTY;
        for (int slot = 0; slot < handler.getSlots() && remaining > 0; slot++) {
            ItemStack stack = handler.getStackInSlot(slot);
            if (stack.isEmpty() || !ItemStack.isSameItemSameTags(stack, proto)) {
                continue;
            }
            ItemStack taken = handler.extractItem(slot, Math.min(remaining, stack.getCount()), false);
            if (taken.isEmpty()) {
                continue;
            }
            if (first.isEmpty()) {
                first = taken;
            } else {
                first.grow(taken.getCount());
            }
            remaining -= taken.getCount();
        }
        return first;
    }

    /** 仓库里匹配 {@code proto} 的总件数（界面显示「仓库有 N 件」用）。 */
    public static int warehouseCount(IPlayerData data, ItemStack proto) {
        if (data == null || proto == null || proto.isEmpty()) {
            return 0;
        }
        var handler = data.getWarehouseHandler();
        int total = 0;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stack = handler.getStackInSlot(slot);
            if (!stack.isEmpty() && ItemStack.isSameItemSameTags(stack, proto)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static IPlayerData data(ServerPlayer player) {
        return player == null ? null : ManufacturingService.data(player);
    }

    private static String keyOf(GearKind kind) {
        return kind == GearKind.RIG ? KEY_RIG : KEY_BACKPACK;
    }

    /** 物品显示名（缺失清单里用；不在客户端也要能拼出来）。 */
    private static String displayName(ItemStack stack) {
        return stack.getHoverName().getString();
    }

    /**
     * 「上次起装」的结果。
     *
     * @param restored 成功搬回身上的件数
     * @param missing  仓库里找不到的物品名（逐条，可能重复——同名不同 NBT 的物品会各记一条）
     * @param hadSnapshot 是否存过快照（false = 从没保存过，界面应提示「先保存一次起装」）
     */
    public record Result(int restored, List<String> missing, boolean hadSnapshot) {

        public boolean anyMissing() {
            return !missing.isEmpty();
        }

        /** 一件没搬回来且不是「没存过」——界面用这个判断要不要显示红字。 */
        public boolean failed() {
            return hadSnapshot && restored == 0;
        }
    }
}
