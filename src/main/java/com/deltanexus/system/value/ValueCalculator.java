package com.deltanexus.system.value;

import com.deltanexus.system.api.IPlayerData;
import com.deltanexus.system.common.FormatUtil;
import com.deltanexus.system.grid.GearData;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.grid.GridEntry;
import com.deltanexus.system.grid.GridStore;
import com.deltanexus.system.grid.InventoryGridHandler;
import com.deltanexus.system.server.DnGate;
import com.deltanexus.system.server.GearService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * 准入价值总口径计算器（0.6.0Beta W3-C，方案文档 §6.2 / §六 模块五）。
 *
 * <p>总口径 = <b>背包 + 快捷栏 + 护甲 + 副手 + 鼠标光标 + 已装备胸挂/背包（递归其网格内容）</b>，
 * 逐格价值 = 单件价值（{@link ItemValueService}，静态表 + {@code from_trade_price} 动态兜底 × 数量），
 * 全部求和（饱和加法防溢出）。</p>
 *
 * <p><b>安全箱不计入</b>：安全箱存在玩家数据自带的独立 handler 里（{@code IPlayerData#getSafeBoxHandler()}），
 * 不在原版背包中。本类把它的内容显式读出来再<b>丢弃</b>（见
 * {@link #total(List, ItemStack, List, Iterable)} 的 {@code safeBox} 参数），
 * 目的是让“安全箱排除”成为一条可被 GameTest 覆盖的显式约定，而不是“恰好没读”的巧合。</p>
 *
 * <p><b>递归上限</b> {@value #MAX_DEPTH} 层：胸挂里放背包、背包再放装备的套娃是合法玩法，
 * 但损坏 NBT / 恶意数据可能构造自引用容器，深度上限保证计算一定会终止。</p>
 *
 * <p>纯逻辑求值接缝：{@link #total(List, ItemStack, List, Iterable)}（背包栈列表 + 光标 + 已装备栈 +
 * 安全箱内容）与 {@link #totalOf(Iterable, ContainerReader)}（自定义容器内容读取器，测试用假容器）。
 * 生产入口 {@link #total(ServerPlayer)} 只负责把真实玩家数据摊平成这几个列表。</p>
 */
public final class ValueCalculator {

    /** 容器递归深度上限（最多 {@value #MAX_DEPTH} 层“容器套容器”内容）。 */
    public static final int MAX_DEPTH = 8;

    /** 不限上限哨兵（与 {@link ItemValueService#meetsAccess} 语义一致）。 */
    public static final long UNLIMITED = Long.MAX_VALUE;

    /** 容器内容读取器：给一个物品栈，返回它“里面”的物品栈（非容器返回空列表）。 */
    @FunctionalInterface
    public interface ContainerReader {

        /**
         * @param stack 容器物品栈（非 {@code null}、非 empty）
         * @return 容器内的物品栈列表；没有内容返回空列表（不要返回 {@code null}）
         */
        List<ItemStack> contentsOf(ItemStack stack);
    }

    /** 生产用读取器：识别格子背包/胸挂（{@link GearData}），不认则视为空容器。 */
    private static final ContainerReader GEAR_READER = stack -> {
        GridStore store = GearData.read(stack);
        if (store == null || store.entries().isEmpty()) {
            return List.of();
        }
        List<ItemStack> out = new ArrayList<>(store.entries().size());
        for (GridEntry entry : store.entries().values()) {
            if (entry != null && entry.stack() != null && !entry.stack().isEmpty()) {
                out.add(entry.stack());
            }
        }
        return out;
    };

    private ValueCalculator() {
    }

    // ------------------------------------------------------------------
    // 生产入口
    // ------------------------------------------------------------------

    /**
     * 玩家当前携带的总准入价值（服务端调用）。
     *
     * <p>安全箱内容会被读取但不计入（见类注释）；返回值为饱和结果，不会为负。</p>
     *
     * @param player 服务端玩家，可为 {@code null}
     * @return 总价值（≥0）
     */
    public static long total(ServerPlayer player) {
        if (player == null) {
            return 0L;
        }

        List<ItemStack> inventoryStacks = new ArrayList<>();
        Inventory inventory = player.getInventory();
        if (inventory != null) {
            addNonEmpty(inventoryStacks, inventory.items);
            addNonEmpty(inventoryStacks, inventory.armor);
            addNonEmpty(inventoryStacks, inventory.offhand);
        }

        ItemStack cursor = player.containerMenu == null
                ? ItemStack.EMPTY
                : player.containerMenu.getCarried();

        List<ItemStack> equipped = new ArrayList<>(GearKind.values().length);
        for (GearKind kind : GearKind.values()) {
            ItemStack gear = GearService.equipped(player, kind);
            if (gear != null && !gear.isEmpty()) {
                equipped.add(gear);
            }
        }

        IPlayerData data = DnGate.data(player);
        List<ItemStack> safeBox = data == null
                ? List.of()
                : handlerContents(data.getSafeBoxHandler());

        return total(inventoryStacks, cursor, equipped, safeBox);
    }

    // ------------------------------------------------------------------
    // 纯逻辑接缝（可测）
    // ------------------------------------------------------------------

    /**
     * 纯逻辑总口径：背包栈列表 + 光标 + 已装备栈；不含安全箱（没有该参数）。
     *
     * @param inventoryStacks 背包/快捷栏/护甲/副手物品列表，可为 {@code null}
     * @param cursor          鼠标光标物品，可为 {@code null}/empty
     * @param equippedStacks  已装备胸挂/背包物品列表，可为 {@code null}
     * @return 总价值（≥0）
     */
    public static long total(List<ItemStack> inventoryStacks, ItemStack cursor,
                             List<ItemStack> equippedStacks) {
        return total(inventoryStacks, cursor, equippedStacks, List.of());
    }

    /**
     * 纯逻辑总口径（含显式安全箱参数，用于覆盖“安全箱排除”约定）。
     *
     * <p><b>{@code safeBoxContents} 本身不计入任何价值</b>：参数存在只为让调用方（生产入口与测试）
     * 都把安全箱内容摆到台面上，由本方法统一丢弃。</p>
     *
     * @param inventoryStacks 背包/快捷栏/护甲/副手物品列表，可为 {@code null}
     * @param cursor          鼠标光标物品，可为 {@code null}/empty
     * @param equippedStacks  已装备胸挂/背包物品列表，可为 {@code null}
     * @param safeBoxContents 安全箱内容（<b>不计入</b>），可为 {@code null}
     * @return 总价值（≥0）
     */
    public static long total(List<ItemStack> inventoryStacks, ItemStack cursor,
                             List<ItemStack> equippedStacks, Iterable<ItemStack> safeBoxContents) {
        long sum = scan(inventoryStacks, GEAR_READER, 0);
        if (cursor != null && !cursor.isEmpty()) {
            sum = saturatedAdd(sum, scan(List.of(cursor), GEAR_READER, 0));
        }
        sum = saturatedAdd(sum, scan(equippedStacks, GEAR_READER, 0));
        // safeBoxContents 刻意不参与计算：安全箱价值不计入准入价值（§6.2）。
        return sum;
    }

    /**
     * 递归求一组物品栈的总价值（生产读取器：识别格子背包/胸挂）。
     *
     * @param stacks 物品栈列表，可为 {@code null}
     * @return 总价值（≥0）
     */
    public static long totalOf(Iterable<ItemStack> stacks) {
        return scan(stacks, GEAR_READER, 0);
    }

    /**
     * 递归求一组物品栈的总价值（自定义容器读取器，测试用假容器）。
     *
     * @param stacks 物品栈列表，可为 {@code null}
     * @param reader 容器内容读取器；{@code null} 视为“任何物品都不是容器”
     * @return 总价值（≥0）
     */
    public static long totalOf(Iterable<ItemStack> stacks, ContainerReader reader) {
        return scan(stacks, reader, 0);
    }

    // ------------------------------------------------------------------
    // 判定 / 显示
    // ------------------------------------------------------------------

    /**
     * 准入判定：{@code min <= total <= max}。
     *
     * <p>{@code max <= 0} 或 {@code max == Long.MAX_VALUE} 表示<b>不限上限</b>——
     * 这是与 {@link ItemValueService#meetsAccess} 的唯一差异（后者只把 {@code Long.MAX_VALUE}
     * 视为不限，W2 的既有调用点保持不变）。</p>
     *
     * @param total 已携带价值
     * @param min   下限（含）
     * @param max   上限（含）；{@code <= 0} 或 {@code Long.MAX_VALUE} = 不限
     * @return 是否满足准入
     */
    public static boolean meetsAccess(long total, long min, long max) {
        if (total < min) {
            return false;
        }
        if (max <= 0L || max == UNLIMITED) {
            return true;
        }
        return total <= max;
    }

    /**
     * 价值显示格式：{@code Long.MAX_VALUE} → {@code ∞}（不限），非正数 → {@code 0}，
     * 其余千分位（复用 {@link FormatUtil#plain(long)}）。
     *
     * @param value 价值
     * @return 展示字符串（非 {@code null}）
     */
    public static String format(long value) {
        if (value >= UNLIMITED) {
            return "∞";
        }
        if (value <= 0L) {
            return FormatUtil.plain(0L);
        }
        return FormatUtil.plain(value);
    }

    /** 使动态价值缓存失效（当前只有交易行价缓存；配置热重载/交易行重载后调用）。 */
    public static void invalidate() {
        ItemValueService.invalidateTradeCache();
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 递归扫描：先算容器本身价值，再按读取器展开内容，深度受 {@link #MAX_DEPTH} 约束。 */
    private static long scan(Iterable<ItemStack> stacks, ContainerReader reader, int depth) {
        if (stacks == null) {
            return 0L;
        }
        long sum = 0L;
        for (ItemStack stack : stacks) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            // 格子背包的“占位物”（slave）不是真实物品，不能计入价值。
            if (InventoryGridHandler.isSlave(stack)) {
                continue;
            }
            sum = saturatedAdd(sum, ItemValueService.valueOf(stack));
            if (depth >= MAX_DEPTH || reader == null) {
                continue;
            }
            List<ItemStack> children;
            try {
                children = reader.contentsOf(stack);
            } catch (RuntimeException e) {
                // 坏 NBT / 读容器异常：按“无内容”处理，绝不让价值计算炸掉调用方。
                children = null;
            }
            if (children == null || children.isEmpty()) {
                continue;
            }
            sum = saturatedAdd(sum, scan(children, reader, depth + 1));
        }
        return sum;
    }

    private static void addNonEmpty(List<ItemStack> out, List<ItemStack> stacks) {
        if (stacks == null) {
            return;
        }
        for (ItemStack stack : stacks) {
            if (stack != null && !stack.isEmpty()) {
                out.add(stack);
            }
        }
    }

    /** 把 {@link ItemStackHandler} 的内容摊平成列表（安全箱读取用；不修改 handler）。 */
    private static List<ItemStack> handlerContents(ItemStackHandler handler) {
        if (handler == null) {
            return List.of();
        }
        int slots = handler.getSlots();
        List<ItemStack> out = new ArrayList<>(Math.max(0, slots));
        for (int i = 0; i < slots; i++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (stack != null && !stack.isEmpty()) {
                out.add(stack);
            }
        }
        return out;
    }

    private static long saturatedAdd(long a, long b) {
        long r = a + b;
        // 只加非负值；同号相加变负即溢出。
        if (r < 0L) {
            return Long.MAX_VALUE;
        }
        return r;
    }
}
