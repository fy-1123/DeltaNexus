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
 * <p>四个开关：{@code raid}（搜打撤战局，我们自己的功能总开关）、
 * {@code home}（把「可进入地区」即「图1」接管成我们的战局大厅，管理员级）、
 * {@code special}（禁用 DFS 的 GTI 特勤处界面与换角色界面，管理员级，用户 m20931）、
 * {@code reselect}（换角色不再需要浮木物品，管理员级，用户 m20931）。</p>
 *
 * <p>开关的<b>主要</b>入口是 DFS 自己的设置界面（「三角联结」页签里的两条），
 * 由 {@link DfsLinkBridge} 通过 DFS 的配置 SPI 挂进去。但配置页签只在客户端存在，
 * 专用服务器 / 无客户端环境 / 排查问题时需要一个服务端权威入口——这就是本指令。
 * 用户 m12193 要求「图2 的这个应该做成服务器端的管理员全局开关」，所以
 * {@code home} 子命令带 {@code requires(s -> s.hasPermission(2))}，普通玩家改不了。</p>
 *
 * <p><b>语义变更（用户 m13853）</b>：{@code home} 原来叫「禁用可进入地区」
 * （{@code home_disabled}），现在改成「接管可进入地区」（{@code home_takeover}）——
 * 为真时玩家点图2 的「无目标」直接进我们的战局大厅，而不是被挡在一个纯色底上。</p>
 *
 * <p>与改枪台那套（{@code DfsWorkbenchCommand}）完全同构：只做「读配置 → 改一项 → 写回 →
 * 回一条提示」，判定与副作用全在 {@link DfsLinkConfig} 与服务端拦截里。</p>
 */
public final class DfsLinkCommand {

    /** 管理子命令所需权限等级（与其它 {@code /dn admin} 级指令一致）。 */
    private static final int ADMIN_LEVEL = 2;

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
                                .executes(DfsLinkCommand::setRaidEnabled)))
                .then(Commands.literal("home")
                        .requires(source -> source.hasPermission(ADMIN_LEVEL))
                        .executes(ctx -> info(ctx.getSource()))
                        .then(Commands.argument("takeover", BoolArgumentType.bool())
                                .executes(DfsLinkCommand::setHomeTakeover)))
                .then(Commands.literal("special")
                        .requires(source -> source.hasPermission(ADMIN_LEVEL))
                        .executes(ctx -> info(ctx.getSource()))
                        .then(Commands.argument("disabled", BoolArgumentType.bool())
                                .executes(DfsLinkCommand::setSpecialOpsDisabled)))
                .then(Commands.literal("reselect")
                        .requires(source -> source.hasPermission(ADMIN_LEVEL))
                        .executes(ctx -> info(ctx.getSource()))
                        .then(Commands.argument("unlimited", BoolArgumentType.bool())
                                .executes(DfsLinkCommand::setUnlimitedReselect)));
    }

    private static int info(CommandSourceStack source) {
        source.sendSuccess(() -> header("msg.dn.dfs.link.title"), false);
        source.sendSuccess(() -> line("msg.dn.dfs.link.raid",
                Component.literal(onOff(DfsLinkConfig.raidEnabled()))), false);
        source.sendSuccess(() -> line("msg.dn.dfs.link.home",
                Component.literal(onOff(DfsLinkConfig.homeTakeover()))), false);
        source.sendSuccess(() -> line("msg.dn.dfs.link.special",
                Component.literal(onOff(DfsLinkConfig.specialOpsDisabled()))), false);
        source.sendSuccess(() -> line("msg.dn.dfs.link.reselect",
                Component.literal(onOff(DfsLinkConfig.unlimitedReselect()))), false);
        source.sendSuccess(() -> line("msg.dn.dfs.link.file",
                Component.literal(DfsLinkConfig.path().toString())), false);
        source.sendSuccess(() -> hint("msg.dn.dfs.link.hint"), false);
        return 1;
    }

    private static int setRaidEnabled(CommandContext<CommandSourceStack> ctx) {
        boolean value = BoolArgumentType.getBool(ctx, "enabled");
        DfsLinkConfig.setRaidEnabled(value);
        return report(ctx.getSource(), "msg.dn.dfs.link.set", value);
    }

    /**
     * {@code /dn dfs link home <takeover>}：是否把 DFS 的「可进入地区」接管成我们的战局大厅。
     *
     * <p>参数名 {@code takeover}（用户 m13853 改义）：为真时玩家点「无目标」直接进
     * {@code MatchLobbyScreen}，而不是被挡在一个纯色底上。</p>
     */
    private static int setHomeTakeover(CommandContext<CommandSourceStack> ctx) {
        boolean takeover = BoolArgumentType.getBool(ctx, "takeover");
        DfsLinkConfig.setHomeTakeover(takeover);
        return report(ctx.getSource(), "msg.dn.dfs.link.home_set", takeover);
    }

    /**
     * {@code /dn dfs link special <disabled>}：是否禁用 DFS 的 GTI 特勤处界面与换角色界面。
     *
     * <p><b>参数名 {@code disabled}（开关打开 = 禁用）</b>：字面直译——
     * 这个开关叫「特勤处」，打开它 = 关掉 DFS 的特勤处界面。
     * 别把它读成「启用特勤处」，那是反的。</p>
     */
    private static int setSpecialOpsDisabled(CommandContext<CommandSourceStack> ctx) {
        boolean disabled = BoolArgumentType.getBool(ctx, "disabled");
        DfsLinkConfig.setSpecialOpsDisabled(disabled);
        return report(ctx.getSource(), "msg.dn.dfs.link.special_set", disabled);
    }

    /**
     * {@code /dn dfs link reselect <unlimited>}：换角色是否不再需要浮木物品。
     *
     * <p>为真时服务端把 {@code hasCharacterReselection} 当成恒真，于是
     * {@code C2S_SelectCharacter} 既不查浮木也不扣浮木，{@code C2S_OpenSelectionOrShop}
     * 也会直接放行换角色界面。</p>
     */
    private static int setUnlimitedReselect(CommandContext<CommandSourceStack> ctx) {
        boolean unlimited = BoolArgumentType.getBool(ctx, "unlimited");
        DfsLinkConfig.setUnlimitedReselect(unlimited);
        return report(ctx.getSource(), "msg.dn.dfs.link.reselect_set", unlimited);
    }

    private static int report(CommandSourceStack source, String key, boolean value) {
        Component state = Component.literal(onOff(value));
        ServerPlayer player = source.getPlayer();
        if (player != null) {
            // 复用统一的 actionbar 反馈通道，与其它管理指令手感一致。
            ServerFeedback.hotbar(player, key, state);
        }
        source.sendSuccess(() -> Component.translatable(key, state)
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
