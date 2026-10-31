package com.deltanexus.system.match.raid;

import com.deltanexus.system.api.IPlayerData;
import com.deltanexus.system.extract.ExtractRequirement;
import com.deltanexus.system.grid.core.GridService;
import com.deltanexus.system.server.GearService;
import com.deltanexus.system.value.ItemValueService;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 战局背包快照与战利品结算服务（0.6.0Beta W3-B，方案 §2.3 的 {@code inventory} 规则）。
 *
 * <p>规则来自战局定义 {@code inventory{snapshot_on_join, keep_on_death, loot_to_warehouse}}：</p>
 * <ul>
 *   <li>{@link #snapshotOnJoin(ServerPlayer)} —— 进局时快照整份背包，撤离/死亡时用它计算「战利品增量」；</li>
 *   <li>{@link #lootDelta(ServerPlayer)} —— 当前背包 − 快照 = 本局新获得的物品；</li>
 *   <li>{@link #depositToWarehouse(ServerPlayer, List)} —— 把撤离战利品放进仓库网格，格子满了退回背包，
 *       背包也满了则掉落在脚下，<b>绝不丢物品</b>；返回实际入库物品的价值。</li>
 * </ul>
 *
 * <p>线程模型：只在服务端主线程调用；快照表为 {@link ConcurrentHashMap} 以容忍跨线程读取测试。</p>
 */
public final class RaidInventoryService {

    /** 进局背包快照：玩家 UUID -> 快照（每件都 {@code copy()} 过，与实时背包解耦）。 */
    private static final Map<UUID, List<ItemStack>> SNAPSHOTS = new ConcurrentHashMap<>();

    private RaidInventoryService() {
    }

    /**
     * 进局快照。已存在快照时不覆盖（例如中途重连），保持「带入基线」不变。
     *
     * @param player 进局玩家，null 忽略
     */
    public static void snapshotOnJoin(ServerPlayer player) {
        if (player == null) {
            return;
        }
        UUID playerId = player.getUUID();
        if (SNAPSHOTS.containsKey(playerId)) {
            return;
        }
        SNAPSHOTS.put(playerId, copyInventory(player));
    }

    /** @return 背包快照副本；没有快照返回空列表（不可变）。 */
    public static List<ItemStack> snapshotOf(UUID playerId) {
        List<ItemStack> snapshot = playerId == null ? null : SNAPSHOTS.get(playerId);
        return snapshot == null ? List.of() : copyStacks(snapshot);
    }

    /** @return 是否有快照。 */
    public static boolean hasSnapshot(UUID playerId) {
        return playerId != null && SNAPSHOTS.containsKey(playerId);
    }

    /** 清掉快照（撤离/死亡结算完成后调用）。 */
    public static void clear(UUID playerId) {
        if (playerId != null) {
            SNAPSHOTS.remove(playerId);
        }
    }

    /**
     * 计算当前背包相对快照的「战利品增量」。
     *
     * <p>按「同物品 + 同 NBT（{@link ItemStack#isSameItemSameTags}）」做计数差：快照里有 3 个钻石、
     * 现在有 5 个，增量是 2 个；快照里没有的物品全部算战利品。<b>快照为空 = 全部战利品</b>。</p>
     *
     * @param player 结算玩家，null 返回空列表
     * @return 增量物品（副本、不可变）
     */
    public static List<ItemStack> lootDelta(ServerPlayer player) {
        if (player == null) {
            return List.of();
        }
        return diff(currentStacks(player), SNAPSHOTS.get(player.getUUID()));
    }

    /**
     * 纯逻辑的计数差实现（便于 GameTest 直接覆盖，不需要玩家）。
     *
     * @param current  当前物品列表（可为 null）
     * @param snapshot 快照物品列表（可为 null = 空快照）
     * @return 增量物品（副本、不可变）
     */
    public static List<ItemStack> diff(List<ItemStack> current, List<ItemStack> snapshot) {
        List<ItemStack> result = new ArrayList<>();
        if (current == null || current.isEmpty()) {
            return List.of();
        }
        List<ItemStack> remaining = new ArrayList<>();
        if (snapshot != null) {
            for (ItemStack stack : snapshot) {
                if (stack != null && !stack.isEmpty()) {
                    remaining.add(stack.copy());
                }
            }
        }
        for (ItemStack stack : current) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            int count = stack.getCount();
            for (int i = 0; i < remaining.size() && count > 0; i++) {
                ItemStack have = remaining.get(i);
                if (!ItemStack.isSameItemSameTags(have, stack)) {
                    continue;
                }
                int used = Math.min(count, have.getCount());
                count -= used;
                int left = have.getCount() - used;
                if (left <= 0) {
                    remaining.remove(i);
                    i--;
                } else {
                    have.setCount(left);
                }
            }
            if (count > 0) {
                ItemStack delta = stack.copy();
                delta.setCount(count);
                result.add(delta);
            }
        }
        return List.copyOf(result);
    }

    /**
     * 把撤离战利品放进仓库网格。
     *
     * <p>逐件调用 {@link GridService#placeInto}（带网格规则、可合并）；放不下的退回玩家背包，
     * 背包也放不下就 {@link ServerPlayer#drop} 在脚下，<b>任何情况下都不丢物品</b>。</p>
     *
     * @param player 结算玩家
     * @param loot   战利品列表（可为 null/空）
     * @return 实际放入仓库的物品价值（{@link ItemValueService#unitValue} × 放入数量，饱和求和）
     */
    public static long depositToWarehouse(ServerPlayer player, List<ItemStack> loot) {
        if (player == null || loot == null || loot.isEmpty()) {
            return 0L;
        }
        ItemStackHandler warehouse = null;
        IPlayerData data = safeData(player);
        if (data != null) {
            warehouse = data.getWarehouseHandler();
        }
        List<ItemStack> overflow = new ArrayList<>();
        long value = 0L;
        for (ItemStack stack : loot) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            int before = stack.getCount();
            ItemStack leftover = stack;
            if (warehouse != null) {
                leftover = GridService.placeInto(player, warehouse, stack.copy(), false);
            }
            int leftoverCount = leftover == null || leftover.isEmpty() ? 0 : leftover.getCount();
            int placed = before - leftoverCount;
            if (placed > 0) {
                long unit = ItemValueService.unitValue(stack);
                value = saturatedAdd(value, saturatedMultiply(unit, placed));
            }
            if (leftoverCount > 0) {
                ItemStack rest = leftover.copy();
                rest.setCount(leftoverCount);
                overflow.add(rest);
            }
        }
        for (ItemStack stack : overflow) {
            giveBack(player, stack);
        }
        return value;
    }

    /**
     * 把玩家背包恢复到进局快照（只增不减式的补偿：快照里有的物品逐件补回，放不下就掉落）。
     *
     * <p>用于「死亡后保留带入物品」等规则；本波次由上层按需调用。</p>
     *
     * @param player 结算玩家，null 忽略
     */
    public static void restoreSnapshot(ServerPlayer player) {
        if (player == null) {
            return;
        }
        List<ItemStack> snapshot = SNAPSHOTS.get(player.getUUID());
        if (snapshot == null || snapshot.isEmpty()) {
            return;
        }
        for (ItemStack stack : snapshot) {
            if (stack != null && !stack.isEmpty()) {
                giveBack(player, stack.copy());
            }
        }
    }

    /** @return 背包物品计数：物品 id -> 数量（忽略空槽）。 */
    public static Map<String, Integer> inventoryCounts(ServerPlayer player) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        if (player == null) {
            return counts;
        }
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            counts.merge(itemId(stack), stack.getCount(), Integer::sum);
        }
        return counts;
    }

    /** @return 背包是否满足全部需求物品。 */
    public static boolean hasItems(ServerPlayer player, List<ExtractRequirement.Entry> need) {
        if (need == null || need.isEmpty()) {
            return true;
        }
        Map<String, Integer> counts = inventoryCounts(player);
        for (ExtractRequirement.Entry entry : need) {
            if (entry == null || entry.count() <= 0) {
                continue;
            }
            if (counts.getOrDefault(entry.item(), 0) < entry.count()) {
                return false;
            }
        }
        return true;
    }

    /**
     * 从背包扣除需求物品（先整体校验，再扣减；不足时<b>一件都不扣</b>并返回 false）。
     *
     * @param player 玩家
     * @param need   需求列表
     * @return 是否扣除成功
     */
    public static boolean consumeItems(ServerPlayer player, List<ExtractRequirement.Entry> need) {
        if (need == null || need.isEmpty()) {
            return true;
        }
        if (!hasItems(player, need)) {
            return false;
        }
        var inventory = player.getInventory();
        for (ExtractRequirement.Entry entry : need) {
            if (entry == null || entry.count() <= 0) {
                continue;
            }
            int left = entry.count();
            for (int slot = 0; slot < inventory.getContainerSize() && left > 0; slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (stack == null || stack.isEmpty() || !entry.item().equals(itemId(stack))) {
                    continue;
                }
                int take = Math.min(left, stack.getCount());
                stack.shrink(take);
                left -= take;
                if (stack.isEmpty()) {
                    inventory.setItem(slot, ItemStack.EMPTY);
                }
            }
            if (left > 0) {
                // hasItems 已校验过，正常不会走到这里；防御性返回失败
                return false;
            }
        }
        return true;
    }

    /** 清空全部快照（测试 / 服务端停服）。 */
    public static void clearForTests() {
        SNAPSHOTS.clear();
    }

    /** @return 快照表大小（测试用）。 */
    public static int snapshotCount() {
        return SNAPSHOTS.size();
    }

    private static List<ItemStack> copyInventory(ServerPlayer player) {
        return List.copyOf(currentStacks(player));
    }

    private static List<ItemStack> currentStacks(ServerPlayer player) {
        List<ItemStack> stacks = new ArrayList<>();
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack != null && !stack.isEmpty()) {
                stacks.add(stack.copy());
            }
        }
        return stacks;
    }

    private static List<ItemStack> copyStacks(List<ItemStack> source) {
        List<ItemStack> copy = new ArrayList<>(source.size());
        for (ItemStack stack : source) {
            if (stack != null && !stack.isEmpty()) {
                copy.add(stack.copy());
            }
        }
        return List.copyOf(copy);
    }

    private static void giveBack(ServerPlayer player, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }

    private static IPlayerData safeData(ServerPlayer player) {
        try {
            return GearService.data(player);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static String itemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id == null ? "" : id.toString();
    }

    private static long saturatedMultiply(long value, long factor) {
        if (value <= 0L || factor <= 0L) {
            return 0L;
        }
        return value > Long.MAX_VALUE / factor ? Long.MAX_VALUE : value * factor;
    }

    private static long saturatedAdd(long a, long b) {
        if (a < 0L) {
            a = 0L;
        }
        if (b < 0L) {
            b = 0L;
        }
        return a > Long.MAX_VALUE - b ? Long.MAX_VALUE : a + b;
    }
}
