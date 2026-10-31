package com.deltanexus.system.ballistic;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * 弹甲分级 Tooltip（0.6.0Beta 模块六 §7.1）。
 *
 * <p>纯展示：在物品悬浮提示末尾追加「子弹等级 / 护甲分级」信息。
 * <b>不写 NBT、不改物品数据</b>（语言键见 {@value #KEY_AMMO}/{@value #KEY_ARMOR}）。</p>
 *
 * <p>W12 起：子弹等级行来自 W11 {@code bullets.json}（写显式等级 NBT 的弹药才有），
 * 护甲分级行只认护甲物品自有 NBT {@code dn.ArmorTier}；旧的
 * {@code ammo_tiers.json}/{@code armor_tiers.json} 映射查询已随分级子系统删除。
 * 所有查询失败一律静默跳过，不影响原版 tooltip。</p>
 *
 * <p>注册方式：{@code @Mod.EventBusSubscriber} 自动挂到 FORGE 事件总线，
 * 无需 Lead 手工接线。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class BallisticTooltipHandler {

    /** 弹药分级 tooltip 语言键：{@code 弹药分级 %s} / {@code Ammo Tier %s}。 */
    public static final String KEY_AMMO = "tooltip.dn.ballistic.ammo";

    /** 护甲分级 tooltip 语言键：{@code 护甲分级 %s} / {@code Armor Tier %s}。 */
    public static final String KEY_ARMOR = "tooltip.dn.ballistic.armor";

    /** 提示行颜色（灰，贴近原版信息行）。 */
    private static final ChatFormatting COLOR = ChatFormatting.GRAY;

    /** 改进版弹药等级标签颜色（金，和灰色倍率行形成层级）。 */
    private static final ChatFormatting COLOR_LEVEL = ChatFormatting.GOLD;

    private static final String[] ROMAN = {
            "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII"
    };

    private BallisticTooltipHandler() {
    }

    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        if (event == null) {
            return;
        }
        try {
            ItemStack stack = event.getItemStack();
            if (stack == null || stack.isEmpty()) {
                return;
            }
            List<Component> lines = event.getToolTip();
            if (lines == null) {
                return;
            }
            // W11 需求⑤：先尝试「改进行」（等级 + 倍率）；成功时不再追加旧的「弹药分级」灰行，
            // 避免同一信息出现两遍（旧行只保留给没有显式等级 NBT 的其它分级弹药）。
            appendBulletTierLine(stack, lines);
            // W12：护甲分级只认物品自己的 NBT dn.ArmorTier（旧的 armor_tiers.json 映射已删除）
            int armorLevel = BallisticService.armorLevel(stack);
            if (armorLevel > 0) {
                lines.add(armorLine(armorLevel));
            }
        } catch (RuntimeException e) {
            // tooltip 渲染绝不能因配置问题抛异常（会打断整个物品提示）
            DeltaNexus.LOGGER.debug("[DN] 弹甲 tooltip 生成失败：{}", e.toString());
        }
    }

    /**
     * 改进版弹药等级提示行（W11 需求⑤）：金色等级标签 + 灰色倍率摘要。
     *
     * <p>形如：<span style="color:gold">3级弹</span> <span style="color:gray">肉伤 ×0.8 / 护甲 ×0.7</span>。
     * 分级数值在 W11 改成了「相对当前枪械伤害的倍率」，所以这里必须用 {@code ×N} 展示，
     * 否则玩家会把 {@code 0.8} 误读成固定伤害。</p>
     *
     * <p>只对写了显式等级 NBT（{@link com.deltanexus.system.bullet.BulletAmmoNbt#TIER_TAG}）的
     * 弹药生效；开关与文本格式来自 {@code bullets.json} 的
     * {@code tier_tooltip_enabled}/{@code tier_tooltip_format}。</p>
     *
     * @param stack 物品堆
     * @param lines tooltip 行列表（原地追加）
     * @return 是否追加了改进行（{@code true} 时调用方跳过旧的「弹药分级」灰行，避免重复）
     */
    private static boolean appendBulletTierLine(ItemStack stack, List<Component> lines) {
        try {
            if (!com.deltanexus.system.bullet.BulletAmmoNbt.hasExplicitAmmoLevel(stack)) {
                return false;
            }
            com.deltanexus.system.bullet.BulletConfig config =
                    com.deltanexus.system.bullet.BulletConfig.get();
            if (config == null || !config.tierTooltipEnabled()) {
                return false;
            }
            int level = com.deltanexus.system.bullet.BulletAmmoNbt.ammoLevel(stack);
            // W13 #7：数值按「弹种 × 等级」取（同等级不同弹种各有独立倍率）；旧弹药无弹种标记时回落按等级
            com.deltanexus.system.bullet.BulletTier tier = config.tierFor(
                    com.deltanexus.system.bullet.BulletAmmoNbt.ammoId(stack), level);
            Component label = Component.literal(config.tierTooltipText(level))
                    .withStyle(COLOR_LEVEL);
            String stats = com.deltanexus.system.bullet.BulletText.multiplierSummary(tier);
            lines.add(stats.isEmpty()
                    ? label
                    : label.copy().append(Component.literal("  " + stats).withStyle(COLOR)));
            return true;
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.debug("[DN] 弹药等级 tooltip 生成失败：{}", e.toString());
            return false;
        }
    }

    /**
     * 弹药分级提示行。
     *
     * @param level 弹药分级
     * @return 形如 {@code 弹药分级 II} 的组件
     */
    public static Component ammoLine(int level) {
        return Component.translatable(KEY_AMMO, formatTier(level)).withStyle(COLOR);
    }

    /**
     * 护甲分级提示行。
     *
     * @param level 护甲分级
     * @return 形如 {@code 护甲分级 III} 的组件
     */
    public static Component armorLine(int level) {
        return Component.translatable(KEY_ARMOR, formatTier(level)).withStyle(COLOR);
    }

    /**
     * 分级展示文本：0 显示 {@code 0}，1..12 显示罗马数字，其余显示十进制。
     *
     * @param level 分级
     * @return 展示文本，永不 {@code null}
     */
    public static String formatTier(int level) {
        if (level <= 0) {
            return "0";
        }
        if (level <= ROMAN.length) {
            return ROMAN[level - 1];
        }
        return Integer.toString(level);
    }
}
