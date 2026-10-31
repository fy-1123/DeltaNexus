package com.deltanexus.system.client.config;

import com.deltanexus.system.client.modularui.ModularUIRuntime;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/**
 * 游戏内配置入口 {@code /dn config}（0.6.0Beta / W16）。
 *
 * <pre>
 * /dn config            打印可用配置页
 * /dn config world      打开「世界规则 16 个开关」页（需安装 ModularUI）
 * </pre>
 *
 * <p>纯客户端指令（不需要 OP，真正的权限门在服务端 {@code C2SSetWorldRulePacket}：
 * 玩家功能开关 + OP2，没权限的改动会被服务端丢弃）。本类只负责打开界面，
 * 不读写任何配置文件——配置权威永远在服务端。</p>
 *
 * <p>为什么挂在客户端而不是服务端指令树：界面是客户端资源，服务端注册的指令无法打开客户端 Screen；
 * 且未装 ModularUI 的玩家点进来只会拿到一条提示，不影响其它功能。后续配置页（战局/撤离点/战利品等）
 * 都在这里继续挂 {@code .then(...)} 子节点，与 {@code /dn config world} 并列。</p>
 */
public final class ClientConfigCommand {

    private static final String ROOT = "config";
    private static final String WORLD = "world";

    private ClientConfigCommand() {
    }

    /** 构建挂到 {@code /dn} 下的子指令节点。 */
    public static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal(ROOT)
                .executes(context -> list(context.getSource()))
                .then(Commands.literal(WORLD)
                        .executes(context -> openWorld(context.getSource())));
    }

    /** 无参：列出可用配置页（不打开界面）。 */
    private static int list(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.config.prefix")
                .append(Component.translatable("msg.dn.config.world.title")), false);
        source.sendSuccess(() -> Component.literal("  /dn config " + WORLD), false);
        return 1;
    }

    /** {@code /dn config world}：打开世界规则开关页。 */
    private static int openWorld(CommandSourceStack source) {
        // 客户端指令的 source 不是 ServerPlayer，getPlayer() 恒为 null；判本地玩家对象
        if (Minecraft.getInstance().player == null) {
            source.sendFailure(Component.translatable("msg.dn.config.no_player"));
            return 0;
        }
        if (!ModularUIRuntime.openWorldRuleConfig()) {
            source.sendFailure(Component.translatable("msg.dn.config.modularui_missing"));
            return 0;
        }
        return 1;
    }
}
