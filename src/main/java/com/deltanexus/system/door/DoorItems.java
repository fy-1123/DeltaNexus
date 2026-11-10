package com.deltanexus.system.door;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 门禁物品注册（0.6.0Beta B2）。
 *
 * <p>只注册<b>钥匙包</b>一种物品。门禁卡本身是「普通物品 + NBT」（{@link DoorCards}），
 * 外壳可由服主在 {@code doors.json} 里随便配——这样加一种新卡不需要重启，也不需要
 * 注册表写入（{@code AGENTS.md} §3-1 运行期禁止写 {@code BuiltInRegistries}）。</p>
 */
public final class DoorItems {

    /** 物品注册表。 */
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, DeltaNexus.MODID);

    /** 钥匙包（9 格容器物品，右键打开）。 */
    public static final RegistryObject<Item> KEY_PACK =
            ITEMS.register("key_pack", () -> new KeyPackItem(new Item.Properties().stacksTo(1)));

    private DoorItems() {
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
        ITEMS.register(modBus);
    }
}
