package com.deltanexus.system.compat.dfs;

import com.deltanexus.system.server.ServerFeedback;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /dn dfs link ...}：三角联结 ↔ DFS 联动开关（B11 第 5 条）。
 *
 * <p>开关的<b>主要</b>入口是 DFS 自己的设置界面（「三角联结」页签里的「搜打撤战局」），
 * 由 {@link DfsLinkBridge} 通过 DFS 的配置 SPI 挂进去。但配置页签只在客户端存在，
 * 专用服务器 / 无客户端环境 / 排查问题时需要一个服务端权威入口——这就是本指令。</p>
 *
 * <p>与改枪台那套（{@code DfsWorkbenchCommand}）完全同构：只做「读配置 → 改一项 → 写回 →
 * 回一条提示」，判定与副作用全在 {@link DfsLinkConfig} 与服务端拦截里。</p>
 */
public final class DfsLinkCommand {

    private DfsLinkCommand() {
    }

    /** @return {@code link} 指令节点（挂在 {@code /dn dfs} 下） */
    public static LiteralArgumentBuilder<CommandSourceStack> linkNode() {
        return Commands.literal("link")
                .executes(ctx -> info(ctx.getSource()))
                .then(Commands.literal("info").executes(ctx -> info(ctx.getSource())))
                .then(Commands.literal("raid")
                        .executes(ctx -> info(ctx.getSource()))
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(DfsLinkCommand::setRaidEnabled)));
    }

    private static int info(CommandSourceStack source) {
        source.sendSuccess(() -> header("msg.dn.dfs.link.title"), false);
        source.sendSuccess(() -> line("msg.dn.dfs.link.raid",
                Component.literal(onOff(DfsLinkConfig.raidEnabled()))), false);
        source.sendSuccess(() -> line("msg.dn.dfs.link.file",
                Component.literal(DfsLinkConfig.path().toString())), false);
        source.sendSuccess(() -> hint("msg.dn.dfs.link.hint"), false);
        return 1;
    }

    private static int setRaidEnabled(CommandContext<CommandSourceStack> ctx) {
        boolean value = BoolArgumentType.getBool(ctx, "enabled");
        DfsLinkConfig.setRaidEnabled(value);
        Component state = Component.literal(onOff(value));
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayer();
        if (player != null) {
            // 复用统一的 actionbar 反馈通道，与其它管理指令手感一致。
            ServerFeedback.hotbar(player, "msg.dn.dfs.link.set", state);
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.dfs.link.set", state)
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
}
