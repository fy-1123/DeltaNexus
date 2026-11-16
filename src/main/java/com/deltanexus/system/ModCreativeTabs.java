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
 * DeltaNexus 创造模式标签页。
 *
 * <p><b>两页分工</b>（B10c，用户 m06737「我不是把创造标签页物品和标记棒合并吗」+ m06802
 * 「合成一个页，叫：三角联结：辅助工具」）：</p>
 * <ul>
 *   <li>{@code deltanexus:items} — <b>「三角联结：辅助工具」</b>：战利品绑定器 + 9 根配置辅助
 *       标记棒，一页拿全。标记棒 B6 起按场景分四组显示（搜打撤：撤离 → 战局出生 → 刷兵；
 *       战利品：试抽 → 价值；爆破：安放 → 拆包；世界：世界规则 → 传送），
 *       <b>item id 与注册顺序不变</b>，只改显示顺序。</li>
 *   <li>{@code deltanexus:bullet_tiers} — 「三角联结：分级弹药」，由 {@code BulletCreativeTab}
 *       单独承载。</li>
 * </ul>
 *
 * <p><b>为什么合并</b>：旧版拆成「物品」和「标记棒」两页，物品页里只有战利品绑定器一个东西，
 * 等于一个空页 + 一个满页；玩家要在两个页签之间来回跳才能凑齐配置一套搜打撤要用的东西。
 * 合并后一页即可。</p>
 *
 * <p><b>注册名为什么不改</b>：注册名 {@code deltanexus:items} 是注册表键，改了没有任何玩家
 * 可见收益，却要动一次注册表 id；标题（玩家真正看到的）由语言键
 * {@link #TITLE_KEY} 决定，改语言键就够了。</p>
 *
 * <p><b>历史</b>：W7 建立单页 → W9-B 扩充标记棒 → W14 拆成两页 → <b>B10c 合回一页</b>。
 * B10（用户 m04941）已把标题统一成「三角联结：X」带冒号，并删掉零引用的
 * {@code itemGroup.deltanexus} 死键。</p>
 *
 * <p><b>接线</b>：必须在 {@code DeltaNexus} 构造器内、注册表冻结前调用
 * {@link #register(IEventBus)}。</p>
 */
public final class ModCreativeTabs {

    /** 辅助工具页注册名（完整 id = {@code deltanexus:items}）。 */
    public static final String REGISTRY_ID = "items";

    /** 辅助工具页标题语言键（zh = 「三角联结：辅助工具」）。 */
    public static final String TITLE_KEY = "itemGroup.deltanexus.items";

    /** 创造标签页注册器（由 {@link #register(IEventBus)} 挂到 mod 事件总线）。 */
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, DeltaNexus.MODID);

    /**
     * DeltaNexus 辅助工具页：战利品绑定器 + 9 根配置辅助标记棒。
     *
     * <p>顺序：绑定器（玩法物品，图标）→ 搜打撤组 → 战利品组 → 爆破组 → 世界组。
     * 组内保持 {@code ToolItems} 的原注册顺序。</p>
     */
    public static final RegistryObject<CreativeModeTab> ITEMS = TABS.register(REGISTRY_ID,
            () -> CreativeModeTab.builder()
                    .title(Component.translatable(TITLE_KEY))
                    .icon(() -> new ItemStack(LootItems.LOOT_BINDER.get()))
                    .displayItems((parameters, output) -> {
                        // 玩法物品
                        accept(output, LootItems.LOOT_BINDER);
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
