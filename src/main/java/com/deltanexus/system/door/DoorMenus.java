package com.deltanexus.system.door;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 门禁菜单注册（0.6.0Beta B2）。
 */
public final class DoorMenus {

    /** 菜单类型注册表。 */
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(ForgeRegistries.MENU_TYPES, DeltaNexus.MODID);

    /** 钥匙包菜单（9 格）。 */
    public static final RegistryObject<MenuType<KeyPackMenu>> KEY_PACK_MENU =
            MENUS.register("key_pack",
                    () -> IForgeMenuType.<KeyPackMenu>create(
                            (windowId, inventory, buf) -> new KeyPackMenu(windowId, inventory, buf)));

    private DoorMenus() {
    }

    /**
     * 挂到 mod 事件总线（由 {@code DeltaNexus} 构造器调用）。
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
