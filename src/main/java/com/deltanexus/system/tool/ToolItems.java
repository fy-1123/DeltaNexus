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
 * <p>九根标记棒都是独立物品 id，<b>都进创造页</b> {@code deltanexus:items}（「三角联结：辅助工具」，
 * B10c 起该页同时放战利品绑定器与全部标记棒，按 绑定器 → 搜打撤 → 战利品 → 爆破 → 世界 排序；
 * 仍然保留 {@code /dn tool ...} 发放方式）。模型统一用原版木棍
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

    /** 炸弹安放点标记棒。 */
    public static final RegistryObject<Item> BOMB_PLANT_STICK = ITEMS.register("bomb_plant_stick",
            () -> new ToolStickItem(new Item.Properties().stacksTo(1), ToolStickItem.Mode.BOMB_PLANT));

    /** 刷兵点标记棒。 */
    public static final RegistryObject<Item> SPAWNER_POINT_STICK = ITEMS.register("spawner_point_stick",
            () -> new ToolStickItem(new Item.Properties().stacksTo(1), ToolStickItem.Mode.SPAWNER_POINT));

    /** 炸弹拆包点标记棒（W12 新增：写 {@code bomb/<id>.json} 的 {@code defuse_points}）。 */
    public static final RegistryObject<Item> BOMB_DEFUSE_STICK = ITEMS.register("bomb_defuse_stick",
            () -> new ToolStickItem(new Item.Properties().stacksTo(1), ToolStickItem.Mode.BOMB_DEFUSE));

    /** 战利品试抽棒（W12 新增：只 roll 不发放，聊天回显）。 */
    public static final RegistryObject<Item> LOOT_ROLL_STICK = ITEMS.register("loot_roll_stick",
            () -> new ToolStickItem(new Item.Properties().stacksTo(1), ToolStickItem.Mode.LOOT_ROLL));

    /** 价值棒（W12 新增：读 ItemValue 配置回显价值）。 */
    public static final RegistryObject<Item> VALUE_STICK = ITEMS.register("value_stick",
            () -> new ToolStickItem(new Item.Properties().stacksTo(1), ToolStickItem.Mode.VALUE));

    /** 世界规则快捷棒（W12 新增：选维度+功能后右键切换开关）。 */
    public static final RegistryObject<Item> WORLD_RULE_STICK = ITEMS.register("world_rule_stick",
            () -> new ToolStickItem(new Item.Properties().stacksTo(1), ToolStickItem.Mode.WORLD_RULE));

    /** 传送/观察点棒（W12 新增：选点位后右键传送，Shift 旁观）。 */
    public static final RegistryObject<Item> TELEPORT_STICK = ITEMS.register("teleport_stick",
            () -> new ToolStickItem(new Item.Properties().stacksTo(1), ToolStickItem.Mode.TELEPORT));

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
