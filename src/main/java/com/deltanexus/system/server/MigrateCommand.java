package com.deltanexus.system.server;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * 配置迁移命令 {@code /dn migrate ...}（0.6.0Beta W6-D，对应方案 §10.2 / 风险表「配置迁移弄坏现有存档」）。
 *
 * <p>子命令：</p>
 * <ul>
 *   <li>{@code /dn migrate config} —— 手动触发 {@link ConfigPaths#migrateAll()}（幂等、可重复执行），
 *       把 0.5.x 及更早的扁平配置迁移到 {@code config/deltanexus/<模块>/}，旧文件改名 {@code .legacy.bak}；
 *       逐项打印迁移状态与汇总，并写服务端日志。</li>
 *   <li>{@code /dn migrate help}（或裸 {@code /dn migrate}）—— 用法说明。</li>
 * </ul>
 *
 * <p>本类只返回 {@link LiteralArgumentBuilder}，<b>节点内不做 OP 校验</b>——由 {@code CommandDN} 接线时统一加
 * {@code .requires(s -> s.hasPermission(2))}（与 {@code TradeAdminHandler}/{@code WorldRuleCommand} 同模式）：</p>
 * <pre>{@code
 * // CommandDN 的 .then(...) 链上
 * .then(MigrateCommand.migrateNode().requires(s -> s.hasPermission(2)))
 * }</pre>
 *
 * <p>迁移本身<b>不抛异常</b>（{@link ConfigPaths} 全捕获：只读盘回退旧路径并记 FAILED）；本命令在存在失败项时
 * 返回 0 并在聊天栏标红汇总，正常时返回 1。语言键前缀 {@code msg.dn.migrate.*}（中英镜像，见交付报告）。</p>
 */
public final class MigrateCommand {

    /** 语言键前缀（方案 §10.4）。 */
    private static final String LANG = "msg.dn.migrate.";

    private MigrateCommand() {
    }

    /**
     * @return {@code migrate} 根节点（由 {@code CommandDN} 挂到 {@code /dn} 下）
     */
    public static LiteralArgumentBuilder<CommandSourceStack> migrateNode() {
        return Commands.literal("migrate")
                .executes(context -> help(context.getSource()))
                .then(Commands.literal("help")
                        .executes(context -> help(context.getSource())))
                .then(Commands.literal("config")
                        .executes(context -> migrateConfig(context.getSource())));
    }

    // ------------------------------------------------------------------
    // 子命令实现
    // ------------------------------------------------------------------

    /** {@code /dn migrate help}：用法说明。 */
    private static int help(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable(LANG + "help"), false);
        return 1;
    }

    /**
     * {@code /dn migrate config}：执行整批配置迁移（幂等），逐项打印状态与汇总。
     *
     * <p>迁移是纯文件操作（{@code Files.copy}/{@code Files.move}），耗时与配置文件数量成正比（当前 9 项），
     * 直接在命令线程执行；{@link ConfigPaths#migrateAll()} 内部串行化并吞掉全部异常。</p>
     */
    private static int migrateConfig(CommandSourceStack source) {
        ConfigPaths paths = ConfigPaths.standard();
        source.sendSuccess(() -> Component.translatable(LANG + "config.header", paths.base().toString()), false);

        ConfigPaths.MigrationReport report = paths.migrateAll();
        for (ConfigPaths.Entry entry : report.entries()) {
            String file = entry.module + "/" + entry.fileName;
            String path = entry.effective == null ? "-" : entry.effective.toString();
            Component status = Component.translatable(
                    LANG + "status." + entry.status.name().toLowerCase(Locale.ROOT));
            source.sendSuccess(
                    () -> Component.translatable(LANG + "config.entry", file, status, path), false);
            DeltaNexus.LOGGER.info("[DN] /dn migrate config：{} {} -> {}（{}）",
                    entry.module, entry.fileName, path, entry.status);
        }

        source.sendSuccess(() -> Component.translatable(LANG + "config.summary",
                report.migratedCount(), report.failedCount(), report.entries().size()), true);
        if (!report.allOk()) {
            source.sendFailure(Component.translatable(LANG + "config.failed", report.failedCount()));
        }
        DeltaNexus.LOGGER.info("[DN] /dn migrate config 完成：{}", report);
        return report.allOk() ? 1 : 0;
    }
}
