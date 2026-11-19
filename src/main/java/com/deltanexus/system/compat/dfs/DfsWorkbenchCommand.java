package com.deltanexus.system.compat.dfs;

import com.deltanexus.system.DeltaNexus;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * {@code /dn dfs workbench ...}：DFS 改枪台兑换规则（兑换比 + 兑换上下限）。
 *
 * <p>子指令：</p>
 * <ul>
 *   <li>{@code info}（默认）——打印当前四项配置与 DFS 原版对照；</li>
 *   <li>{@code enabled <true|false>}——总开关；</li>
 *   <li>{@code gain <数值>}——降低 1 步换多少点（默认 2.0）；</li>
 *   <li>{@code sacrifice <百分比|-1>}——最多降低多少百分比（默认 75，{@code -1} = 不额外限制）；</li>
 *   <li>{@code improve <百分比|-1|-2>}——最多提升多少百分比（{@code -2} = 沿用 DFS 原版公式，
 *       {@code -1} = 不额外限制）；</li>
 *   <li>{@code reset}——恢复出厂默认并写盘。</li>
 * </ul>
 *
 * <p>每次写操作都会<b>立刻生效</b>（{@link DfsWorkbenchConfig#save} 更新内存值 + 防反跳写盘），
 * 满足用户 m09508 的「热重载」要求，不需要 {@code /dn reload}。</p>
 */
public final class DfsWorkbenchCommand {

    /** 百分比字段的最小值（{@code -2} = 沿用原版，{@code -1} = 不限制）。 */
    private static final double PERCENT_MIN = -2.0D;

    /** 百分比字段的最大值。 */
    private static final double PERCENT_MAX = 1000.0D;

    /** 兑换比最小值（0 = 降低不换点）。 */
    private static final double GAIN_MIN = 0.0D;

    /** 兑换比最大值。 */
    private static final double GAIN_MAX = 1024.0D;

    private DfsWorkbenchCommand() {
    }

    /**
     * @return {@code workbench} 指令节点（挂在 {@code /dn dfs} 下）
     */
    public static LiteralArgumentBuilder<CommandSourceStack> workbenchNode() {
        return Commands.literal("workbench")
                .executes(ctx -> info(ctx.getSource()))
                .then(Commands.literal("info").executes(ctx -> info(ctx.getSource())))
                .then(Commands.literal("enabled")
                        .then(Commands.literal("true").executes(ctx -> setEnabled(ctx.getSource(), true)))
                        .then(Commands.literal("false").executes(ctx -> setEnabled(ctx.getSource(), false))))
                .then(Commands.literal("gain")
                        .then(Commands.argument("value", DoubleArgumentType.doubleArg(GAIN_MIN, GAIN_MAX))
                                .executes(ctx -> setGain(ctx))))
                .then(Commands.literal("sacrifice")
                        .then(Commands.argument("percent",
                                        DoubleArgumentType.doubleArg(PERCENT_MIN, PERCENT_MAX))
                                .executes(ctx -> setSacrifice(ctx))))
                .then(Commands.literal("improve")
                        .then(Commands.argument("percent",
                                        DoubleArgumentType.doubleArg(PERCENT_MIN, PERCENT_MAX))
                                .executes(ctx -> setImprove(ctx))))
                .then(Commands.literal("reset").executes(ctx -> reset(ctx.getSource())));
    }

    /**
     * @return {@code dfs} 指令节点（{@code /dn dfs workbench ...} / {@code /dn dfs link ...}）
     */
    public static LiteralArgumentBuilder<CommandSourceStack> dfsNode() {
        return Commands.literal("dfs")
                .then(workbenchNode())
                // B11 第 5 条：三角联结 ↔ DFS 联动开关（DFS 设置界面里那个「搜打撤战局」的服务端入口）
                .then(DfsLinkCommand.linkNode());
    }

    // ------------------------------------------------------------------ 子指令

    private static int info(CommandSourceStack source) {
        DfsWorkbenchConfig.Rules r = DfsWorkbenchConfig.get();
        source.sendSuccess(() -> header("msg.dn.dfs.workbench.title"), false);
        source.sendSuccess(() -> line("msg.dn.dfs.workbench.enabled",
                Component.literal(onOff(r.enabled()))), false);
        source.sendSuccess(() -> line("msg.dn.dfs.workbench.gain",
                Component.literal(num(r.exchangeGain()))), false);
        source.sendSuccess(() -> line("msg.dn.dfs.workbench.sacrifice",
                percent(r.sacrificePercent())), false);
        source.sendSuccess(() -> line("msg.dn.dfs.workbench.improve",
                improvePercent(r.improvePercent())), false);
        source.sendSuccess(() -> hint("msg.dn.dfs.workbench.vanilla_hint"), false);
        source.sendSuccess(() -> hint("msg.dn.dfs.workbench.dfs_missing"), false);
        return 1;
    }

    private static int setEnabled(CommandSourceStack source, boolean value) {
        DfsWorkbenchConfig.Rules r = DfsWorkbenchConfig.get();
        DfsWorkbenchConfig.save(new DfsWorkbenchConfig.Rules(value, r.exchangeGain(),
                r.sacrificePercent(), r.improvePercent()));
        return ok(source, "msg.dn.dfs.workbench.set.enabled", Component.literal(onOff(value)));
    }

    private static int setGain(CommandContext<CommandSourceStack> ctx) {
        double value = DoubleArgumentType.getDouble(ctx, "value");
        DfsWorkbenchConfig.Rules r = DfsWorkbenchConfig.get();
        DfsWorkbenchConfig.save(new DfsWorkbenchConfig.Rules(r.enabled(), value,
                r.sacrificePercent(), r.improvePercent()));
        return ok(ctx.getSource(), "msg.dn.dfs.workbench.set.gain", Component.literal(num(value)));
    }

    private static int setSacrifice(CommandContext<CommandSourceStack> ctx) {
        double value = DoubleArgumentType.getDouble(ctx, "percent");
        DfsWorkbenchConfig.Rules r = DfsWorkbenchConfig.get();
        DfsWorkbenchConfig.save(new DfsWorkbenchConfig.Rules(r.enabled(), r.exchangeGain(),
                value, r.improvePercent()));
        return ok(ctx.getSource(), "msg.dn.dfs.workbench.set.sacrifice", percent(value));
    }

    private static int setImprove(CommandContext<CommandSourceStack> ctx) {
        double value = DoubleArgumentType.getDouble(ctx, "percent");
        DfsWorkbenchConfig.Rules r = DfsWorkbenchConfig.get();
        DfsWorkbenchConfig.save(new DfsWorkbenchConfig.Rules(r.enabled(), r.exchangeGain(),
                r.sacrificePercent(), value));
        return ok(ctx.getSource(), "msg.dn.dfs.workbench.set.improve", improvePercent(value));
    }

    private static int reset(CommandSourceStack source) {
        DfsWorkbenchConfig.save(DfsWorkbenchConfig.Rules.DEFAULT);
        return ok(source, "msg.dn.dfs.workbench.set.reset", Component.empty());
    }

    // ------------------------------------------------------------------ 文案

    private static int ok(CommandSourceStack source, String key, Component value) {
        source.sendSuccess(() -> Component.translatable(key, value)
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static Component header(String key) {
        return Component.translatable(key).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
    }

    private static Component line(String key, Component value) {
        return Component.translatable(key, value).withStyle(ChatFormatting.GRAY);
    }

    private static Component hint(String key) {
        return Component.translatable(key).withStyle(ChatFormatting.DARK_GRAY);
    }

    private static String onOff(boolean value) {
        return value ? "ON" : "OFF";
    }

    private static String num(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    /** 降低上限的显示：{@code -1} 走单独的翻译键，其余按百分比。 */
    private static Component percent(double value) {
        if (value == DfsWorkbenchConfig.UNLIMITED) {
            return Component.translatable("msg.dn.dfs.workbench.unlimited");
        }
        return Component.literal(num(value) + "%");
    }

    /** 提升上限的显示：{@code -2} = 沿用原版，{@code -1} = 不限制。 */
    private static Component improvePercent(double value) {
        if (value == DfsWorkbenchConfig.IMPROVE_VANILLA) {
            return Component.translatable("msg.dn.dfs.workbench.vanilla");
        }
        return percent(value);
    }
}
