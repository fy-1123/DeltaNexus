package com.deltanexus.system.loot;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 战利品模块物品登记（W7）。
 *
 * <p>本轮只注册一个物品：</p>
 *
 * <ul>
 *   <li>{@code deltanexus:loot_binder}：战利品绑定器（不可堆叠）。手持右键方块，把物品自身 NBT 的
 *       {@code dn.loot_table} 写进方块实体的持久化 NBT（见 {@link LootBinding} 与
 *       {@link LootBinderItem}）。暂用木棍贴图（{@code minecraft:item/stick}），不新增纹理文件。</li>
 * </ul>
 *
 * <p><b>获取方式</b>：项目没有创造模式标签页，用 {@code /dn loot binder <表id>} 领取（服务端指令，
 * 需 OP 或权限 2）。</p>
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
}
