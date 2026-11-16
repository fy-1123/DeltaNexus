package com.deltanexus.system;

import com.deltanexus.system.loot.LootItems;
import com.deltanexus.system.tool.ToolItems;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * DeltaNexus 创造模式标签页（W7 收尾，W9-B 扩充，W14 拆分为两页）。
 *
 * <p><b>三页分工</b>（用户反馈：9 根标记棒混在物品页里不认识哪根是哪根）：</p>
 * <ul>
 *   <li>{@code deltanexus:items} — 通用物品页：战利品绑定器等玩法物品，
 *       <b>不再放标记棒</b>；</li>
 *   <li>{@code deltanexus:tools} — 标记棒页：9 根配置辅助标记棒，B6 起按场景分四组
 *       显示（搜打撤：撤离 → 战局出生 → 刷兵；战利品：试抽 → 价值；爆破：安放 → 拆包；
 *       世界：世界规则 → 传送）。<b>item id 与注册顺序不变</b>，只改显示顺序。</li>
 * </ul>
 *
 * <p>标记棒是配置各种点位 / 绑定的唯一入口，必须让创造模式玩家能直接拿到；
 * C4 / 拆弹钳 / 电脑 / 安全箱等仍走指令或正常玩法获取，不塞进这两页。分级弹药
 * （{@code deltanexus:bullet_tiers}）由 {@code BulletCreativeTab} 单独承载。</p>
 *
 * <p><b>B10 命名统一</b>（用户 m04941「把「三角联结：物品」和「三角联结标记棒」统一一下」）：
 * 三页标题一律「三角联结：X」带冒号；原先零引用的 {@code itemGroup.deltanexus}（无冒号）
 * 死键已从 zh/en 一并删除，避免以后有人误用成第四个不一致的名字。</p>
 *
 * <p><b>接线</b>：必须在 {@code DeltaNexus} 构造器内、注册表冻结前调用
 * {@link #register(IEventBus)}。</p>
 */
public final class ModCreativeTabs {

    /** 通用物品页注册名（完整 id = {@code deltanexus:items}）。 */
    public static final String REGISTRY_ID = "items";

    /** 标记棒页注册名（完整 id = {@code deltanexus:tools}）。 */
    public static final String TOOLS_REGISTRY_ID = "tools";

    /** 通用物品页标题语言键（zh/en 均已补）。 */
    public static final String TITLE_KEY = "itemGroup.deltanexus.items";

    /** 标记棒页标题语言键（W14 新增，zh/en 均已补）。 */
    public static final String TOOLS_TITLE_KEY = "itemGroup.deltanexus.tools";

    /** 创造标签页注册器（由 {@link #register(IEventBus)} 挂到 mod 事件总线）。 */
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, DeltaNexus.MODID);

    /** DeltaNexus 通用物品页（战利品绑定器等；标记棒已移到 {@link #TOOLS}）。 */
    public static final RegistryObject<CreativeModeTab> ITEMS = TABS.register(REGISTRY_ID,
            () -> CreativeModeTab.builder()
                    .title(Component.translatable(TITLE_KEY))
                    .icon(() -> new ItemStack(LootItems.LOOT_BINDER.get()))
                    .displayItems((parameters, output) -> accept(output, LootItems.LOOT_BINDER))
                    .build());

    /**
     * DeltaNexus 标记棒页（9 根配置辅助标记棒，W14 新增，B6 按场景分组排序）。
     *
     * <p><b>B6（§6-6）</b>：显示顺序改成「搜打撤组 → 战利品组 → 爆破组 → 世界组」，
     * 组内保持原注册顺序。item id 与 {@code ToolItems} 的注册顺序都没动——排序只发生在这里，
     * 旧存档里的棒照样认得。</p>
     */
    public static final RegistryObject<CreativeModeTab> TOOLS = TABS.register(TOOLS_REGISTRY_ID,
            () -> CreativeModeTab.builder()
                    .title(Component.translatable(TOOLS_TITLE_KEY))
                    .icon(() -> new ItemStack(ToolItems.EXTRACT_STICK.get()))
                    .displayItems((parameters, output) -> {
                        // 搜打撤组
                        accept(output, ToolItems.EXTRACT_STICK);
                        accept(output, ToolItems.RAID_SPAWN_STICK);
                        accept(output, ToolItems.SPAWNER_POINT_STICK);
                        // 战利品组
                        accept(output, ToolItems.LOOT_ROLL_STICK);
                        accept(output, ToolItems.VALUE_STICK);
                        // 爆破组
                        accept(output, ToolItems.BOMB_PLANT_STICK);
                        accept(output, ToolItems.BOMB_DEFUSE_STICK);
                        // 世界组
                        accept(output, ToolItems.WORLD_RULE_STICK);
                        accept(output, ToolItems.TELEPORT_STICK);
                    })
                    .build());

    private ModCreativeTabs() {
    }

    /**
     * 把标签页注册器挂到 mod 事件总线。
     *
     * @param modBus mod 事件总线，{@code null} 时忽略
     */
    public static void register(IEventBus modBus) {
        if (modBus != null) {
            TABS.register(modBus);
        }
    }

    /**
     * 安全地往标签页里放一个已注册物品：单个物品缺失只跳过该物品，绝不让整个页面构建失败。
     *
     * @param output 标签页输出
     * @param item   物品注册对象（可为 {@code null}）
     */
    private static void accept(CreativeModeTab.Output output, RegistryObject<Item> item) {
        if (output == null || item == null) {
            return;
        }
        Item value;
        try {
            value = item.get();
        } catch (RuntimeException e) {
            return;
        }
        if (value != null) {
            output.accept(new ItemStack(value));
        }
    }
}
