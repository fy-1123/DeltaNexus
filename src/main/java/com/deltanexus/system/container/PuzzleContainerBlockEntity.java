package com.deltanexus.system.container;

import com.deltanexus.system.network.packet.S2CPuzzleChallengePacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 解谜容器方块实体（0.6.0Beta W5-C）。
 *
 * <p>一个方块实体同时承担四件事：</p>
 * <ol>
 *     <li><b>容器</b>：实现 {@link Container}，被 {@link PuzzleContainerMenu} 直接挂到菜单槽位上；
 *         内容随方块保存/读取，破坏方块时由方块类 {@code Containers.dropContents} 掉出。</li>
 *     <li><b>解谜规格</b>：记住本次会话的 {@code kind / lootTable / challengeJson / seed}，
 *         难度参数（几列/几位/失败几次/锁多久/战利品表）从 {@link PuzzleContainerConfig} 按方块 id 读取。</li>
 *     <li><b>菜单提供者</b>：实现 {@link MenuProvider}，供解谜通过后 {@code NetworkHooks.openScreen} 打开。</li>
 *     <li><b>会话入口</b>：{@link #openSession(ServerPlayer, PuzzleContainerBlockEntity)} 委托
 *         {@link PuzzleSessionService#open} 发放一次性 token 并下发挑战包。</li>
 * </ol>
 *
 * <p><b>安全模型</b>：客户端无法直接打开菜单——必须先把 token 解出来回传，服务端用同一 seed 重算答案比对
 * （见 {@link PuzzleVerifier}）。token 只存在内存会话表里，重启即失效。</p>
 */
public class PuzzleContainerBlockEntity extends BlockEntity implements Container, MenuProvider {

    /** 解谜类型的 NBT 键。 */
    private static final String TAG_KIND = "Kind";
    /** 战利品表 id 的 NBT 键。 */
    private static final String TAG_LOOT_TABLE = "LootTable";
    /** 挑战参数 JSON 的 NBT 键。 */
    private static final String TAG_CHALLENGE = "ChallengeJson";
    /** 谜题种子的 NBT 键。 */
    private static final String TAG_SEED = "Seed";
    /** 已搜索格位掩码的 NBT 键（W5-D 战利品搜索界面使用）。 */
    private static final String TAG_SEARCHED = "SearchedMask";
    /** 是否已生成过战利品的 NBT 键（避免重复开盒刷物品）。 */
    private static final String TAG_LOOT_GENERATED = "LootGenerated";
    /** 物品列表的 NBT 键。 */
    private static final String TAG_ITEMS = "Items";
    /** 内部物品容量上限（3 行 x 9 列，配置更多槽位也不超过它）。 */
    private static final int MAX_SLOTS = 54;

    /** 内部物品列表：固定 54 格，对外的可视格数以配置为准。 */
    private final NonNullList<ItemStack> items = NonNullList.withSize(MAX_SLOTS, ItemStack.EMPTY);

    /** 解谜类型（由方块决定，存档时保存字符串 id）。 */
    private PuzzleContainerConfig.PuzzleKind kind = PuzzleContainerConfig.PuzzleKind.COMPUTER_DECRYPT;
    /** 战利品表 id；空串表示尚未解析，运行时回落到配置默认值。 */
    private String lootTable = "";
    /** 本次挑战参数 JSON（下发给客户端的同一份，服务端校验也用它）。 */
    private String challengeJson = "{}";
    /** 本次挑战种子（0 = 尚未开局）。 */
    private long seed;
    /** 已搜索格位掩码（bit i = 第 i 格已搜索；W5-D 搜索界面使用）。 */
    private int searchedMask;
    /** 是否已为这个方块生成过战利品。 */
    private boolean lootGenerated;
    /** 本次会话已失败次数（不持久化，重开方块即清零）。 */
    private int attemptsInSession;
    /** 解析后的配置规则缓存。 */
    private transient PuzzleContainerConfig.Entry rulesCache;

    public PuzzleContainerBlockEntity(BlockPos pos, BlockState state) {
        super(typeOrNull(), pos, state);
        this.kind = isSafeState(state)
                ? PuzzleContainerConfig.PuzzleKind.SAFE_LOCK
                : PuzzleContainerConfig.PuzzleKind.COMPUTER_DECRYPT;
    }

    /**
     * 方块实体类型：<b>W12 起恒为 null</b>（computer / safe 方块与方块实体类型已从
     * {@link ContainerRegistry} 下线，本类只作为 lock/decrypt 无入口的底层实现保留）。
     *
     * <p>{@link net.minecraft.world.level.block.entity.BlockEntity} 允许 null 类型；
     * 本类永远不会有实例被放进世界（没有方块注册），NBT 往返测试仍然可用。</p>
     *
     * @return 恒为 {@code null}
     */
    @Deprecated(forRemoval = true)
    private static BlockEntityType<?> typeOrNull() {
        return null;
    }

    /**
     * 是否保险箱方块：<b>W12 起恒为 false</b>（保险箱方块已删除，只剩电脑解谜语义保留在死代码里）。
     *
     * @param state 方块状态（已不再参与判断）
     * @return 恒为 {@code false}
     */
    @Deprecated(forRemoval = true)
    private static boolean isSafeState(BlockState state) {
        return false;
    }

    // ------------------------------------------------------------------
    // 解谜规格
    // ------------------------------------------------------------------

    /**
     * 方块对应的解谜类型（电脑 = 电脑解密，保险箱 = 密码锁）。
     *
     * @param state 方块状态
     * @return 解谜类型，永不 null
     */
    public static PuzzleContainerConfig.PuzzleKind kindFor(BlockState state) {
        return isSafeState(state)
                ? PuzzleContainerConfig.PuzzleKind.SAFE_LOCK
                : PuzzleContainerConfig.PuzzleKind.COMPUTER_DECRYPT;
    }

    /**
     * 方块对应的默认战利品表 id（配置里没有该方块时回落到同类型首条定义）。
     *
     * @param state 方块状态
     * @return 战利品表 id（可能是空串）
     */
    public static String defaultLootTable(BlockState state) {
        PuzzleContainerConfig config = PuzzleContainerConfig.get();
        return findEntry(config, state).lootTable();
    }

    /**
     * 当前方块生效的解谜规格（懒解析并缓存；配置缺失时用同类型首条兜底）。
     *
     * @return 解谜规格，永不 null
     */
    public PuzzleContainerConfig.Entry rules() {
        PuzzleContainerConfig.Entry cached = rulesCache;
        if (cached != null) {
            return cached;
        }
        PuzzleContainerConfig.Entry entry = findEntry(PuzzleContainerConfig.get(),
                level == null ? null : level.getBlockState(worldPosition));
        rulesCache = entry;
        return entry;
    }

    private static PuzzleContainerConfig.Entry findEntry(PuzzleContainerConfig config, BlockState state) {
        Block block = state == null ? null : state.getBlock();
        String blockId = block == null ? null : BuiltInRegistries.BLOCK.getKey(block).toString();
        PuzzleContainerConfig.Entry entry = config.byBlock(blockId);
        return entry != null ? entry : config.firstOf(kindFor(state));
    }

    /** @return 解谜类型（由方块决定，不随配置变化）。 */
    public PuzzleContainerConfig.PuzzleKind kind() {
        return kind;
    }

    /** @param kind 解谜类型（null 视为电脑解密） */
    public void setKind(PuzzleContainerConfig.PuzzleKind kind) {
        this.kind = kind == null ? PuzzleContainerConfig.PuzzleKind.COMPUTER_DECRYPT : kind;
        setChanged();
    }

    /** @return 战利品表 id（优先用存档里存的，没有则回落到配置默认值） */
    public String lootTable() {
        if (lootTable != null && !lootTable.isBlank()) {
            return lootTable;
        }
        return defaultLootTable(level == null ? null : level.getBlockState(worldPosition));
    }

    /** @param lootTable 新战利品表 id（null/空白表示恢复配置默认值） */
    public void setLootTable(String lootTable) {
        this.lootTable = lootTable == null ? "" : lootTable.trim();
        setChanged();
    }

    /** @return 本次挑战参数 JSON 文本（默认 {@code "{}"}）。 */
    public String challengeJson() {
        return challengeJson == null || challengeJson.isBlank() ? "{}" : challengeJson;
    }

    /** @param challengeJson 挑战参数 JSON 文本（null/空白存为 {@code "{}"}） */
    public void setChallengeJson(String challengeJson) {
        this.challengeJson = challengeJson == null || challengeJson.isBlank() ? "{}" : challengeJson;
        setChanged();
    }

    /** @return 本次挑战种子（0 表示尚未开局）。 */
    public long seed() {
        return seed;
    }

    /** @param seed 本次挑战种子 */
    public void setSeed(long seed) {
        this.seed = seed;
        setChanged();
    }

    /** @return 已搜索格位掩码（W5-D 搜索界面同步用）。 */
    public int searchedMask() {
        return searchedMask;
    }

    /** @param searchedMask 已搜索格位掩码 */
    public void setSearchedMask(int searchedMask) {
        this.searchedMask = searchedMask;
        setChanged();
    }

    /**
     * 标记某一格已被搜索。
     *
     * @param slot 槽位下标（0..53，越界忽略）
     */
    public void markSearched(int slot) {
        if (slot >= 0 && slot < MAX_SLOTS) {
            searchedMask |= (1 << slot);
            setChanged();
        }
    }

    /** @return 是否已生成过战利品（玩家重开同一个方块不会重复刷物品）。 */
    public boolean isLootGenerated() {
        return lootGenerated;
    }

    /** 标记「该方块的战利品已生成」，应在塞入战利品后调用（幂等）。 */
    public void markLootGenerated() {
        this.lootGenerated = true;
        setChanged();
    }

    /** @return 本次会话已失败次数（不持久化）。 */
    public int attemptsInSession() {
        return attemptsInSession;
    }

    /**
     * 往容器里塞物品（战利品模块调用）；放不下的部分直接丢弃。
     *
     * @param stack 待放入的物品（null/空栈忽略）
     * @return 未放下的剩余数量（0 表示全部放入）
     */
    public int addItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        ItemStack remaining = stack.copy();
        int size = getContainerSize();
        for (int i = 0; i < size && !remaining.isEmpty(); i++) {
            ItemStack existing = items.get(i);
            if (existing.isEmpty()) {
                items.set(i, remaining.copy());
                remaining = ItemStack.EMPTY;
                break;
            }
            if (ItemStack.isSameItemSameTags(existing, remaining)) {
                int space = Math.min(existing.getMaxStackSize(), remaining.getMaxStackSize()) - existing.getCount();
                if (space > 0) {
                    int moved = Math.min(space, remaining.getCount());
                    existing.grow(moved);
                    remaining.shrink(moved);
                }
            }
        }
        setChanged();
        return remaining.getCount();
    }

    // ------------------------------------------------------------------
    // 会话入口
    // ------------------------------------------------------------------

    /**
     * 方块被右键后调用：发放一次性解谜会话并把挑战下发给客户端。
     *
     * <p>本方法<b>不打开菜单</b>，只让客户端弹出解谜界面；解谜成功后客户端回传
     * {@code C2SPuzzleSolvedPacket}，服务端校验通过才真正打开容器。</p>
     *
     * @param player 触发的玩家（null 直接忽略）
     * @param be     被右键的方块实体（null 直接忽略）
     */
    public static void openSession(ServerPlayer player, PuzzleContainerBlockEntity be) {
        if (player == null || be == null) {
            return;
        }
        be.attemptsInSession = 0;
        PuzzleSessionService.open(player, be);
    }

    // ------------------------------------------------------------------
    // Container 实现
    // ------------------------------------------------------------------

    /** @return 当前对外的容器格数（配置里的 {@code slots}，1..54）。 */
    @Override
    public int getContainerSize() {
        return rules().slots();
    }

    @Override
    public boolean isEmpty() {
        for (int i = 0; i < getContainerSize(); i++) {
            if (!items.get(i).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot >= 0 && slot < items.size() ? items.get(slot) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack removed = ContainerHelper.removeItem(items, slot, amount);
        if (!removed.isEmpty()) {
            setChanged();
        }
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot >= 0 && slot < items.size()) {
            items.set(slot, stack == null ? ItemStack.EMPTY : stack);
            if (stack != null && stack.getCount() > getMaxStackSize()) {
                stack.setCount(getMaxStackSize());
            }
            setChanged();
        }
    }

    @Override
    public boolean stillValid(Player player) {
        // 防御：方块实体未挂到世界（level 为 null，常见于单元测试）或玩家为 null 时一律不可用。
        return player != null && this.level != null && Container.stillValidBlockEntity(this, player);
    }

    @Override
    public void clearContent() {
        items.clear();
        setChanged();
    }

    @Override
    public void setChanged() {
        super.setChanged();
    }

    // ------------------------------------------------------------------
    // MenuProvider
    // ------------------------------------------------------------------

    /**
     * 服务端直接打开菜单时使用（{@link PuzzleSessionService} 校验通过后调用）。
     *
     * <p>正常情况下走 {@code NetworkHooks.openScreen(player, be, buf -> buf.writeBlockPos(...))}
     * 的缓冲区分支，由 {@code IForgeMenuType} 调用 {@link PuzzleContainerMenu#PuzzleContainerMenu(int, Inventory, net.minecraft.network.FriendlyByteBuf)}；
     * 本方法作为 {@link MenuProvider} 的必备实现保留，逻辑一致。</p>
     */
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new PuzzleContainerMenu(containerId, inventory, this);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable(kind == PuzzleContainerConfig.PuzzleKind.SAFE_LOCK
                ? "block.deltanexus.safe"
                : "block.deltanexus.computer");
    }

    // ------------------------------------------------------------------
    // 持久化
    // ------------------------------------------------------------------

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        if (tag == null) {
            return;
        }
        this.kind = PuzzleContainerConfig.PuzzleKind.byId(
                tag.contains(TAG_KIND, Tag.TAG_STRING) ? tag.getString(TAG_KIND) : null);
        this.lootTable = tag.contains(TAG_LOOT_TABLE, Tag.TAG_STRING) ? tag.getString(TAG_LOOT_TABLE) : "";
        this.challengeJson = tag.contains(TAG_CHALLENGE, Tag.TAG_STRING) ? tag.getString(TAG_CHALLENGE) : "{}";
        this.seed = tag.contains(TAG_SEED, Tag.TAG_LONG) ? tag.getLong(TAG_SEED) : 0L;
        this.searchedMask = tag.contains(TAG_SEARCHED, Tag.TAG_INT) ? tag.getInt(TAG_SEARCHED) : 0;
        this.lootGenerated = tag.getBoolean(TAG_LOOT_GENERATED);
        items.clear();
        ContainerHelper.loadAllItems(tag, items);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (tag == null) {
            return;
        }
        tag.putString(TAG_KIND, kind.id());
        if (!lootTable.isBlank()) {
            tag.putString(TAG_LOOT_TABLE, lootTable);
        }
        tag.putString(TAG_CHALLENGE, challengeJson());
        tag.putLong(TAG_SEED, seed);
        tag.putInt(TAG_SEARCHED, searchedMask);
        tag.putBoolean(TAG_LOOT_GENERATED, lootGenerated);
        ContainerHelper.saveAllItems(tag, items, true);
    }

    /** @return 仅测试用：把当前方块实体写成 NBT（不落盘）。 */
    public CompoundTag saveTagForTests() {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag);
        return tag;
    }

    /**
     * 仅测试用：从 NBT 恢复方块实体状态。
     *
     * @param tag 由 {@link #saveTagForTests()} 写出的 NBT
     */
    public void loadTagForTests(CompoundTag tag) {
        load(tag);
    }

    /**
     * 破坏方块/卸载区块时调用方应使用 {@code Containers.dropContents} 掉出内容（方块类负责），
     * 这里只提供只读快照，便于上层的掉落与 GameTest 断言。
     *
     * @return 非空物品列表（副本，修改不影响方块实体）
     */
    public NonNullList<ItemStack> contentsSnapshot() {
        NonNullList<ItemStack> out = NonNullList.withSize(MAX_SLOTS, ItemStack.EMPTY);
        for (int i = 0; i < MAX_SLOTS; i++) {
            ItemStack stack = items.get(i);
            out.set(i, stack.isEmpty() ? ItemStack.EMPTY : stack.copy());
        }
        return out;
    }
}
