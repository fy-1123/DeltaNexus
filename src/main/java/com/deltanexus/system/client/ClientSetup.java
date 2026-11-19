package com.deltanexus.system.client;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.gui.WarehouseScreen;
import com.deltanexus.system.init.ModMenus;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

/**
 * 客户端 MOD 总线事件（屏幕绑定、按键注册、冲突检测）。
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {

    private ClientSetup() {
    }

    /**
     * 通用初始化阶段登记 ModularUI 主题 {@code dn}（配色见 {@code DnModularTheme}）。
     *
     * <p><b>为什么必须是 {@code FMLCommonSetupEvent} 而不是 {@code FMLClientSetupEvent}</b>：
     * Forge 的 {@code ClientModLoader#onResourceReload} 自己就是一个资源重载监听器，它把 mod 加载拆成两半——
     * {@code loadMods}（含 {@code FMLCommonSetupEvent}）跑在 {@code stage.wait} <b>之前</b>，
     * {@code finishMods}（含 {@code FMLClientSetupEvent}）跑在 <b>之后</b>。而 {@code ThemeManager} 的
     * {@code apply} 也是过屏障之后才执行，两者在第一次资源重载里是并发的——放在 {@code FMLClientSetupEvent}
     * 就可能晚于 {@code ThemeManager.apply}，主题第一次重载时就丢一次（必须等 {@code /mui reload_themes} 才回来）。
     * 放在 {@code FMLCommonSetupEvent} 则严格早于屏障，必然早于任何 {@code ThemeManager.apply}。</p>
     *
     * <p>另外 {@code ThemeManager} 每次重载都会 {@code ThemeAPI.onReload()} 清空已解析主题，只保留
     * Java 侧登记的 {@code defaultThemes}——所以「早登记一次」就永久有效，不用每次重载都补。</p>
     *
     * <p>未安装 ModularUI 时 {@code registerTheme()} 直接返回，不会类加载任何 {@code brachy.*} 类型。</p>
     */
    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(com.deltanexus.system.client.modularui.ModularUIRuntime::registerTheme);
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        KeyBindings.checkConflicts();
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
