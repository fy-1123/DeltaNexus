package com.deltanexus.system.container;

import com.deltanexus.system.DeltaNexus;

import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 容器注册表（0.6.0Beta W12：只剩战利品容器的<b>菜单</b>）。
 *
 * <p><b>W12 删除</b>：{@code computer} / {@code safe} 两个方块、它们的方块物品、方块实体类型
 * （{@code puzzle_container}）以及旧解谜菜单 {@code puzzle_container} 全部下线 ——
 * 世界里不再有这两种方块，物品栏 / 创造模式标签里也不再出现它们。
 * 解谜（lock / decrypt）的底层算法类保留，但没有方块入口。</p>
 *
 * <p><b>W12 保留</b>：{@code loot_container} 菜单（{@link LootContainerMenu}，54 格逐格搜刮）。
 * 它不依赖任何方块实体：绑定方块右键时由
 * {@link com.deltanexus.system.loot.LootContainerEvents} 直接 {@code NetworkHooks.openScreen}。</p>
 *
 * <p>注册仍由 {@code DeltaNexus} 构造器里的 {@link #register(IEventBus)} 调用，签名不变。</p>
 */
public final class ContainerRegistry {

    /** 菜单类型注册表（1.20.1：{@code BuiltInRegistries.MENU}）。 */
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(ForgeRegistries.MENU_TYPES, DeltaNexus.MODID);

    /** 战利品容器菜单（54 格，绑定方块右键打开）。 */
    public static final RegistryObject<MenuType<LootContainerMenu>> LOOT_CONTAINER_MENU =
            MENUS.register("loot_container",
                    () -> IForgeMenuType.<LootContainerMenu>create(
                            (windowId, inventory, buf) -> new LootContainerMenu(windowId, inventory, buf)));

    /**
     * 旧名兼容别名（W12 起指向 {@link #LOOT_CONTAINER_MENU}）。
     *
     * <p>之所以保留：{@code client/ClientSetup.java} 仍按旧名把菜单绑到
     * {@code DnContainerScreen}（禁改文件）。Lead 把 ClientSetup 改成直接用
     * {@link #LOOT_CONTAINER_MENU} 之后即可删除本别名。</p>
     *
     * @deprecated 用 {@link #LOOT_CONTAINER_MENU}
     */
    @Deprecated(forRemoval = false)
    public static final RegistryObject<MenuType<LootContainerMenu>> PUZZLE_CONTAINER_MENU =
            LOOT_CONTAINER_MENU;

    private ContainerRegistry() {
    }

    /**
     * 把菜单类型挂到 mod 事件总线（由 {@code DeltaNexus} 构造器调用）。
     *
     * @param modBus mod 事件总线（null → 什么也不做）
     */
    public static void register(IEventBus modBus) {
        if (modBus == null) {
            return;
        }
        MENUS.register(modBus);
    }
}
