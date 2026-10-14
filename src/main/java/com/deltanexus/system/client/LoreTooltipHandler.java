package com.deltanexus.system.client;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.common.FormatUtil;
import com.deltanexus.system.common.NbtSpec;
import com.deltanexus.system.config.ModConfig;
import com.deltanexus.system.network.packet.SyncLoreRulesPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 客户端 lore 渲染器（0.5.1Beta 虚 lore 改造）。
 *
 * <p>不走物理 NBT：所有 tooltip（原版背包、箱子、JEI 及其他模组界面）在绘制前经
 * {@link ItemTooltipEvent} 实时追加两类 lore：</p>
 * <ul>
 *   <li><b>价格行</b>：世界规则 {@code dnPriceLore} 开启时，用客户端交易目录
 *       （{@link TradePriceIndex}）匹配物品并取展示价，追加一行「关键字: 价格」；</li>
 *   <li><b>全局 lore</b>：遍历规则快照（{@link LoreClientState}），命中物品的追加其自定义 lore 行。</li>
 * </ul>
 *
 * <p>匹配口径与服务端一致（{@code NbtSpec}：id / full_nbt / partial_nbt + 键规则）。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT)
public final class LoreTooltipHandler {

    private static final String PRICE_PREFIX_COLOR = "§6";
    private static final String PRICE_VALUE_COLOR = "§e";

    private LoreTooltipHandler() {
    }

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack == null || stack.isEmpty()) {
            return;
        }
        // 价格行（受世界规则快照约束）
        if (LoreClientState.priceEnabled()) {
            long price = TradePriceIndex.get().price(stack);
            if (price >= 0) {
                String keyword = ModConfig.priceLoreKeyword();
                event.getToolTip().add(Component.literal(PRICE_PREFIX_COLOR + keyword + "§r: "
                        + PRICE_VALUE_COLOR + FormatUtil.plain(price)));
            }
        }
        // 全局 lore 行
        for (SyncLoreRulesPacket.RuleEntry rule : LoreClientState.rules()) {
            if (!rule.enabled || rule.lore.isEmpty() || !matches(rule, stack)) {
                continue;
            }
            for (String line : rule.lore) {
                if (line != null && !line.isEmpty()) {
                    event.getToolTip().add(Component.literal(line));
                }
            }
        }
    }

    /** 客户端复现服务端匹配口径：物品 id 一致 + NBT 规格命中。 */
    private static boolean matches(SyncLoreRulesPacket.RuleEntry rule, ItemStack stack) {
        NbtSpec spec = new NbtSpec();
        spec.nbt = rule.nbt;
        spec.matchMode = NbtSpec.MatchMode.parse(rule.matchMode);
        spec.matchKeys.putAll(rule.matchKeys);
        return spec.matchesItem(rule.item, stack) && spec.matchesNbt(stack.getTag());
    }
}
