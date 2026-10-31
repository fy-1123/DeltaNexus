package com.deltanexus.system.bullet;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

import java.util.List;

/**
 * 本模组创造模式标签页 {@code deltanexus:bullet_tiers}：分级弹药取用页。
 *
 * <p><b>内容</b> = {@link BulletItemCatalog#tabEntries()}：所有 TACZ 弹药 id × 等级
 * 1..{@link BulletConfig#maxLevel()}，每个等级一整组（同 id 不同 {@code dn.BulletTier} NBT）。
 * TACZ 未加载时列表为空 —— 标签页存在但为空，不会崩。</p>
 *
 * <p><b>自动跟进</b>：{@code displayItems} 在每次标签页构建时重新枚举注册表，因此服主以后
 * 新增 TACZ 弹药（或 {@code /dn bullet reload} 改变等级上限）后无需改配置，重新打开创造栏
 * 即可看到新弹药的各等级物品。</p>
 *
 * <p><b>接线</b>（Lead 侧，最小改动）：{@code DeltaNexus} 构造器里
 * {@code BulletCreativeTab.register(modBus);}（必须与其它 {@code DeferredRegister} 一起
 * 在构造期调用，不能放进 {@code enqueueWork} / commonSetup，否则注册表已冻结）。</p>
 */
public final class BulletCreativeTab {

    /** 注册名（完整 id = {@code deltanexus:bullet_tiers}）。 */
    public static final String REGISTRY_ID = "bullet_tiers";

    /** 标签页标题语言键（lang 文件需补中英两版，见 W7 报告）。 */
    public static final String TITLE_KEY = "itemGroup.deltanexus.bullet_tiers";

    /** 创造标签页注册器（由 {@link #register(IEventBus)} 挂到 mod 事件总线）。 */
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, DeltaNexus.MODID);

    /** 分级弹药标签页本体。 */
    public static final RegistryObject<CreativeModeTab> BULLET_TIERS = TABS.register(REGISTRY_ID,
            () -> CreativeModeTab.builder()
                    .title(Component.translatable(TITLE_KEY))
                    .icon(BulletItemCatalog::iconStack)
                    .displayItems((parameters, output) -> {
                        for (ItemStack stack : safeEntries()) {
                            output.accept(stack, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
                        }
                    })
                    .build());

    private BulletCreativeTab() {
    }

    /**
     * 把标签页注册器挂到 mod 事件总线。
     *
     * <p>必须在 {@code DeltaNexus} 构造器内（注册表冻结前）调用一次。</p>
     *
     * @param modBus mod 事件总线，{@code null} 时忽略
     */
    public static void register(IEventBus modBus) {
        if (modBus == null) {
            return;
        }
        TABS.register(modBus);
    }

    /** 构建条目并吞掉异常：任何目录侧故障都不应让玩家打不开创造栏。 */
    private static List<ItemStack> safeEntries() {
        try {
            return BulletItemCatalog.tabEntries();
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 分级弹药创造页构建失败，页面回落为空：{}", e.toString());
            return List.of();
        }
    }
}
