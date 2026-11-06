package com.deltanexus.system.loot;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 战利品模块物品登记（W7 建立，W21 追加占位物品）。
 *
 * <ul>
 *   <li>{@code deltanexus:loot_binder}：战利品绑定器（不可堆叠）。手持右键方块，把物品自身 NBT 的
 *       {@code dn.loot_table} 写进方块实体的持久化 NBT（见 {@link LootBinding} 与
 *       {@link LootBinderItem}）。暂用木棍贴图（{@code minecraft:item/stick}），不新增纹理文件。</li>
 *   <li>{@code deltanexus:loot_search_item}（W21 新增）：搜刮中的<b>占位物品</b>。战利品容器还没揭开
 *       的格子先铺它，到点后由 {@link LootSearchService#tick} 换成真物品。
 *       对应 PhatLoots 的 {@code LootSearchItem}（默认 COMPASS，名 {@code &f&lLoot Search}）；
 *       这里用罗盘贴图，名字走语言键 {@code item.deltanexus.loot_search_item}。</li>
 * </ul>
 *
 * <p><b>获取方式</b>：{@code loot_binder} 用 {@code /dn loot binder <表id>} 领取（服务端指令，
 * 需 OP 或权限 2）；{@code loot_search_item} 不给玩家，只由搜刮流程内部铺设。</p>
 *
 * <p><b>接线方式</b>（由 Lead 在 {@code DeltaNexus} 构造器里调用一次）：
 * {@code LootItems.register(modBus);}</p>
 */
public final class LootItems {

    /** 战利品物品的延迟注册器。 */
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, DeltaNexus.MODID);

    /** 战利品绑定器（不可堆叠；右键方块写入绑定）。 */
    public static final RegistryObject<Item> LOOT_BINDER = ITEMS.register("loot_binder",
            () -> new LootBinderItem(new Item.Properties().stacksTo(1)));

    /**
     * 搜刮占位物品（W21）：战利品容器未揭开的格子先铺它，到点换成真物品。
     *
     * <p>不可堆叠到 1 是刻意的：占位物品永远只占一格，玩家即使侥幸拿到也拿不到「一叠」，
     * 与插件行为一致（插件里它是 {@code CustomModelData 99999} 的独立物品）。</p>
     */
    public static final RegistryObject<Item> LOOT_SEARCH_ITEM = ITEMS.register("loot_search_item",
            () -> new Item(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));

    private LootItems() {
    }

    /**
     * 把延迟注册器挂到 mod 事件总线（由 Lead 在 {@code DeltaNexus} 构造器里调用）。
     *
     * @param eventBus mod 事件总线
     */
    public static void register(IEventBus eventBus) {
        if (eventBus == null) {
            return;
        }
        ITEMS.register(eventBus);
    }

    /**
     * 生成一份「搜刮中」的占位物品堆。
     *
     * <p>名字与 lore 都走语言键，客户端语言决定文案；物品本身没有任何 NBT，
     * 是否「可拿取」由 {@link com.deltanexus.system.container.LootContainerMenu} 的槽位判定
     * （见 {@code LootContainerMenu#mayPickup}），不依赖 NBT 标记。</p>
     *
     * @return 占位物品堆；注册表未就绪（GameTest 早期）时返回 {@link ItemStack#EMPTY}
     */
    public static ItemStack searchPlaceholder() {
        if (!LOOT_SEARCH_ITEM.isPresent()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(LOOT_SEARCH_ITEM.get());
        stack.setHoverName(Component.translatable("item.deltanexus.loot_search_item"));
        return stack;
    }
}
