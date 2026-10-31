package com.deltanexus.system.bullet;

import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * 子弹分级数值的统一定宽/倍率文本（W11 需求③④⑤）。
 *
 * <p>W11 起 {@code bullets.json} 的分级字段语义从「固定伤害」改成「相对当前枪械伤害的倍率」，
 * 因此所有展示位置（HUD / 等级轮盘 / 指令列表 / 物品 tooltip）都要用同一套格式，避免
 * 出现「肉伤 0.6」这种看不出是倍率的写法：</p>
 * <ul>
 *   <li>{@link #formatStat(double)}：穿透等普通数值（整数不写小数，否则两位）；</li>
 *   <li>{@link #multiplier(double)}：倍率，带 {@code ×} 前缀并去掉多余的尾随 0
 *       （如 {@code 0.6 → "×0.6"}、{@code 1.2 → "×1.2"}、{@code 2.0 → "×2.0"}）。</li>
 * </ul>
 *
 * <p>放在 {@code bullet} 包（而非 client 包）是因为服务端指令列表也要用同样的格式。</p>
 */
public final class BulletText {

    private BulletText() {
    }

    /**
     * 普通数值的展示格式：整数不带小数点，其余四舍五入到两位。
     *
     * @param value 数值（NaN/Inf 视作 0）
     * @return 展示文本
     */
    public static String formatStat(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return "0";
        }
        if (Math.abs(value - Math.rint(value)) < 1.0E-9D) {
            return Long.toString((long) Math.rint(value));
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    /**
     * 倍率的展示格式：{@code ×0.6} / {@code ×1.2} / {@code ×2.0}。
     *
     * @param value 倍率（负数按 0 处理，与 {@link BulletTier#clampStat(double)} 一致）
     * @return 带 {@code ×} 前缀的展示文本
     */
    public static String multiplier(double value) {
        double safe = Double.isNaN(value) || Double.isInfinite(value) ? 0.0D : Math.max(0.0D, value);
        String text = String.format(Locale.ROOT, "%.2f", safe);
        // 去掉多余的尾随 0，但至少保留一位小数（0.60 → 0.6，2.00 → 2.0）
        while (text.endsWith("0") && !text.endsWith(".0")) {
            text = text.substring(0, text.length() - 1);
        }
        return "×" + text;
    }

    /**
     * 一发的「肉伤 / 护甲」倍率摘要，例：{@code 肉伤 ×1.2 / 护甲 ×0.8}。
     *
     * @param tier 分级（{@code null} → 空串）
     * @return 摘要文本
     */
    public static String multiplierSummary(BulletTier tier) {
        if (tier == null) {
            return "";
        }
        return "肉伤 " + multiplier(tier.fleshDamageMultiplier())
                + " / 护甲 " + multiplier(tier.armorDamageMultiplier());
    }

    /**
     * 等级标签，例：{@code 3级弹}（走 {@code bullets.json} 的 {@code tier_tooltip_format}）。
     *
     * @param level 等级（会被夹到 1..maxLevel）
     * @return 等级标签文本
     */
    public static Component levelLabel(int level) {
        return Component.literal(BulletConfig.get().tierTooltipText(level));
    }

    /**
     * 分级数值行（沿用既有语言键 {@code gui.dn.bullet.stats}：{@code 穿透 %s · 护甲伤害 %s · 肉伤 %s}）。
     *
     * <p>W11 起后两个槽位传的是倍率（{@code ×0.5} 这类），所以读起来是
     * 「穿透 30 · 护甲伤害 ×0.5 · 肉伤 ×0.6」——无需新增语言键。</p>
     *
     * @param tier 分级（{@code null} → 空组件）
     * @return 数值行组件
     */
    public static Component statsLine(BulletTier tier) {
        if (tier == null) {
            return Component.empty();
        }
        return Component.translatable("gui.dn.bullet.stats",
                formatStat(tier.armorPenetration()),
                multiplier(tier.armorDamageMultiplier()),
                multiplier(tier.fleshDamageMultiplier()));
    }
}
