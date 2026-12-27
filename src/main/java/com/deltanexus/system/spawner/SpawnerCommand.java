package com.deltanexus.system.spawner;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /dn spawner} 独立入口（0.6.0Beta B5，§5 第 5 条「刷兵完全独立模块」）。
 *
 * <p>W12 曾把刷兵并进战局、下线了独立指令入口；B5 按决策 5 恢复<b>运行入口</b>：
 * 管理员可以脱离战局手动触发一次刷兵、看预览、调日志级别。配置编辑（建刷兵器、
 * 摆点位、建组）仍走 Web 刷兵页与标记棒，不在本指令树里。</p>
 *
 * <p>子命令：{@code list / info / run / dry-run / log / help}。
 * 节点内不做 OP 校验，由 {@code CommandDN} 接线时统一加 {@code requires}。</p>
 */
public final class SpawnerCommand {

    /** 语言键前缀。 */
    private static final String LANG_PREFIX = "msg.dn.spawner.admin.";

    /** 刷兵器名补全（读当前世界存档）。 */
    static final SuggestionProvider<CommandSourceStack> SPAWNER_NAMES = (ctx, builder) -> {
        List<String> names = namesOf(ctx.getSource());
        return SharedSuggestionProvider.suggest(names, builder);
    };

    /** 日志级别补全。 */
    static final SuggestionProvider<CommandSourceStack> LOG_LEVELS = (ctx, builder) ->
            SharedSuggestionProvider.suggest(List.of(LogConfig.LOG_OFF, LogConfig.LOG_ERROR,
                    LogConfig.LOG_WARN, LogConfig.LOG_INFO, LogConfig.LOG_DEBUG), builder);

    private SpawnerCommand() {
    }

    /**
     * @return {@code spawner} 根节点（由 {@code CommandDN} 挂到 {@code /dn} 下）
     */
    public static LiteralArgumentBuilder<CommandSourceStack> spawnerNode() {
        return Commands.literal("spawner")
                .executes(ctx -> help(ctx.getSource()))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource())))
                .then(Commands.literal("list")
                        .executes(ctx -> list(ctx.getSource(), ""))
                        .then(Commands.argument("pattern", StringArgumentType.greedyString())
                                .executes(ctx -> list(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "pattern")))))
                .then(Commands.literal("info")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .suggests(SPAWNER_NAMES)
                                .executes(SpawnerCommand::info)))
                .then(Commands.literal("run")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .suggests(SPAWNER_NAMES)
                                .executes(ctx -> run(ctx, false))))
                .then(Commands.literal("dry-run")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .suggests(SPAWNER_NAMES)
                                .executes(ctx -> run(ctx, true))))
                .then(Commands.literal("log")
                        .executes(ctx -> logStatus(ctx.getSource()))
                        .then(Commands.argument("level", StringArgumentType.word())
                                .suggests(LOG_LEVELS)
                                .executes(SpawnerCommand::logSet)))
                .then(Commands.literal("admin")
                        .executes(ctx -> admin(ctx.getSource())));
    }

    // ------------------------------------------------------------------
    // 子命令
    // ------------------------------------------------------------------

    private static int list(CommandSourceStack source, String pattern) {
        ServerLevel level = source.getLevel();
        SpawnerWorldStore store = SpawnerManager.world(level);
        List<String> names = pattern == null || pattern.isBlank()
                ? new ArrayList<>(store.spawnersMutable().keySet())
                : store.namesForPattern(pattern.trim());
        names.sort(String::compareTo);
        if (names.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "list.empty",
                    pattern == null || pattern.isBlank() ? "" : pattern.trim()), false);
            return 1;
        }
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "list.header", names.size()), false);
        for (String name : names) {
            Spawner spawner = store.get(name);
            String entity = spawner == null || spawner.entity == null ? "-" : spawner.entity;
            String count = spawner == null ? "-" : spawner.count;
            String key = spawner != null && !spawner.enabled ? LANG_PREFIX + "list.entry.off"
                    : LANG_PREFIX + "list.entry";
            source.sendSuccess(() -> Component.translatable(key, name, entity, count), false);
        }
        return 1;
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");
        Component message = SpawnerService.preview(source, name, source.getLevel());
        source.sendSuccess(() -> message, false);
        return 1;
    }

    private static int run(CommandContext<CommandSourceStack> ctx, boolean dryRun) {
        CommandSourceStack source = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");
        Component message = SpawnerService.run(source, name, source.getLevel(), dryRun);
        source.sendSuccess(() -> message, false);
        return 1;
    }

    private static int logStatus(CommandSourceStack source) {
        LogConfig config = LogConfig.get();
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "log.status",
                config.level, config.logFilePath), false);
        return 1;
    }

    private static int logSet(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String raw = StringArgumentType.getString(ctx, "level");
        String level = raw.trim().toLowerCase(Locale.ROOT);
        if (!List.of(LogConfig.LOG_OFF, LogConfig.LOG_ERROR, LogConfig.LOG_WARN,
                LogConfig.LOG_INFO, LogConfig.LOG_DEBUG).contains(level)) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "log.bad_level", raw));
            return 0;
        }
        LogConfig config = LogConfig.get();
        config.level = level;
        config.saveNow();
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "log.ok", level), false);
        return 1;
    }

    /** 打开客户端管理页（服务端环境下只回一句提示）。 */
    private static int admin(CommandSourceStack source) {
        if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
            com.deltanexus.system.network.PacketHandler.sendToPlayer(player,
                    new com.deltanexus.system.network.packet.S2COpenSpawnerAdminPacket());
            source.sendSuccess(() -> Component.translatable(
                    "msg.dn.spawner.admin.opened"), false);
            return 1;
        }
        source.sendFailure(Component.translatable("msg.dn.spawner.admin.no_player"));
        return 0;
    }

    private static int help(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.spawner"), false);
        return 1;
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static List<String> namesOf(CommandSourceStack source) {
        try {
            SpawnerWorldStore store = SpawnerManager.world(source.getLevel());
            List<String> names = new ArrayList<>(store.spawnersMutable().keySet());
            names.sort(String::compareTo);
            return names;
        } catch (RuntimeException e) {
            return List.of();
        }
    }
}
