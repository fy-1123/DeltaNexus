package com.deltanexus.system.tool;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 配置辅助物品注册（W7 收尾，用户需求⑥：加更多物品来帮助配置）。
 *
 * <p>36 期起只剩搜打撤组 4 根标记棒（撤离点 / 战局出生点 / 刷兵点 / 门卡绑定），
 * 都是独立物品 id，<b>都进创造页</b> {@code deltanexus:items}（「三角联结：辅助工具」，
 * 同时放战利品绑定器；仍然保留 {@code /dn tool ...} 发放方式）。模型统一用原版木棍
 * （{@code minecraft:item/stick}）：见 {@code assets/deltanexus/models/item/*_stick.json}。</p>
 *
 * <p>目标不必再用指令写：手持右键会弹选择界面（{@link ToolSelectionService}），
 * 选完写进物品 NBT（{@code dn.tool.target} / {@code dn.tool.group}）。</p>
 */
public final class ToolItems {

    /** 物品注册器（由 {@link #register(IEventBus)} 挂到 mod 事件总线）。 */
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, DeltaNexus.MODID);

    /** 撤离点标记棒。 */
    public static final RegistryObject<Item> EXTRACT_STICK = ITEMS.register("extract_stick",
            () -> new ToolStickItem(new Item.Properties().stacksTo(1), ToolStickItem.Mode.EXTRACT));

    /** 战局出生点标记棒。 */
    public static final RegistryObject<Item> RAID_SPAWN_STICK = ITEMS.register("raid_spawn_stick",
            () -> new ToolStickItem(new Item.Properties().stacksTo(1), ToolStickItem.Mode.RAID_SPAWN));

    /** 刷兵点标记棒。 */
    public static final RegistryObject<Item> SPAWNER_POINT_STICK = ITEMS.register("spawner_point_stick",
            () -> new ToolStickItem(new Item.Properties().stacksTo(1), ToolStickItem.Mode.SPAWNER_POINT));

    /** 门卡绑定棒（26期新增：选卡后右键门登记并绑定，潜行右键解除登记）。 */
    public static final RegistryObject<Item> DOOR_CARD_STICK = ITEMS.register("door_card_stick",
            () -> new ToolStickItem(new Item.Properties().stacksTo(1), ToolStickItem.Mode.DOOR_CARD));

    private ToolItems() {
    }

    /**
     * 把物品注册器挂到 mod 事件总线。
     *
     * @param modBus mod 事件总线（{@code null} 忽略）
     */
    public static void register(IEventBus modBus) {
        if (modBus != null) {
            ITEMS.register(modBus);
        }
    }
}
