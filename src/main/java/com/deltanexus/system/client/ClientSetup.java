package com.deltanexus.system.client;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.gui.WarehouseScreen;
import com.deltanexus.system.init.ModMenus;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * 客户端 MOD 总线事件（屏幕绑定、按键注册、冲突检测）。
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {

    private ClientSetup() {
    }

    /**
     * ★ B12-B（用户 m14724 第 3 条）：原来这里在 {@code FMLCommonSetupEvent} 里登记 ModularUI 的
     * {@code dn} 主题（配色见 {@code DnModularTheme}）。整个 ModularUI 依赖已删除——配置界面改成
     * 自绘的 {@code DnConfigScreen} 与四个专用页，配色统一走 {@code DnTokens}，
     * 不再需要「向第三方主题系统登记一套色板」这一步，也不再受
     * {@code ThemeManager} 重载时序（{@code ClientModLoader#onResourceReload} 把 mod 加载拆成
     * {@code loadMods} / {@code finishMods} 两半，主题必须在屏障之前登记）的约束。
     */
    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        KeyBindings.checkConflicts();
        com.deltanexus.system.menu.MenuClientShadow.install(new ClientMenuShadowProvider());
        ClientPacketHandlers.register();
        MenuScreens.register(ModMenus.WAREHOUSE.get(), WarehouseScreen::new);
        MenuScreens.register(ModMenus.GEAR.get(), com.deltanexus.system.client.gui.GearScreen::new);
        // 0.6.0Beta（B11c）：行前战备界面（左装备区 / 右交易行快捷购买）
        MenuScreens.register(ModMenus.LOADOUT.get(),
                com.deltanexus.system.client.gui.LoadoutScreen::new);
        // 战利品容器菜单——W7 起这两个方块是战利品方块，界面直接复用 DnContainerScreen
        // （三列布局 + 逐格搜刮覆盖层），不再注册解谜专用界面。
        // DnContainerScreen 以 AbstractContainerMenu 为泛型基类，故这里按原始 MenuType 注册。
        @SuppressWarnings({"unchecked", "rawtypes"})
        net.minecraft.world.inventory.MenuType<net.minecraft.world.inventory.AbstractContainerMenu> lootMenu =
                (net.minecraft.world.inventory.MenuType) com.deltanexus.system.container.ContainerRegistry
                        .LOOT_CONTAINER_MENU.get();
        // 隐式类型 lambda 无法参与双类型变量的推断，这里给构造器接口显式类型
        MenuScreens.ScreenConstructor<net.minecraft.world.inventory.AbstractContainerMenu,
                com.deltanexus.system.client.gui.DnContainerScreen> lootFactory =
                (menu, inventory, title) ->
                        new com.deltanexus.system.client.gui.DnContainerScreen(menu, inventory.player, title, 9);
        MenuScreens.register(lootMenu, lootFactory);
        // 0.6.0Beta（B2）：门禁钥匙包界面（9 格一行）
        MenuScreens.register(com.deltanexus.system.door.DoorMenus.KEY_PACK_MENU.get(),
                com.deltanexus.system.client.gui.KeyPackScreen::new);
        // 0.6.0Beta（B11 第 5 条）：把「搜打撤战局」开关挂进 DFS 自己的设置界面。
        // DFS 未安装时 register() 内部直接返回 false，不类加载任何 mccfk.* 类型。
        com.deltanexus.system.compat.dfs.DfsLinkBridge.register();
    }

    @SubscribeEvent
    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        KeyBindings.register(event);
    }
}
