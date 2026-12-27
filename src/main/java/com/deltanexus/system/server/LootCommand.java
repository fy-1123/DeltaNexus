package com.deltanexus.system.server;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.deltanexus.system.loot.LootBinderItem;
import com.deltanexus.system.loot.LootBinding;
import com.deltanexus.system.loot.LootCollection;
import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.loot.LootEntry;
import com.deltanexus.system.loot.LootItems;
import com.deltanexus.system.loot.LootNode;
import com.deltanexus.system.loot.LootOpenMode;
import com.deltanexus.system.loot.LootSearchService;
import com.deltanexus.system.loot.LootTable;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * {@code /dn loot} 管理命令（0.6.0Beta W12：v4 PhatLoots 语义 + 世界存档绑定）。
 *
 * <p>节点结构：</p>
 * <ul>
 *   <li>{@code loot table list} / {@code loot table info <id>} / {@code loot table reload}
 *       （另有 {@code loot reload} 别名）——v4 表结构展示（collections / entries /
 *       loot_list；<b>不再有</b> auto_loot / break_and_respawn / global / loot_conditions /
 *       triggers —— W12 起触发语义整体删除）；</li>
 *   <li>{@code loot bind <表id> [pos] [world]}——把<b>带方块实体的方块</b>绑定到表
 *       （省略 pos 时取玩家视线 6 格内的方块），绑定后右键该方块即按 {@code open_mode}
 *       打开战利品容器，绑定数据写进该方块自己的方块实体（{@link com.deltanexus.system.loot.LootBindingCapability}）；</li>
 *   <li>{@code loot unbind [pos] [world]}——清除方块绑定（同时清生成标记）；</li>
 *   <li>{@code loot info [pos] [world]}——查看坐标当前绑定、生成状态与打开方式；</li>
 *   <li>{@code loot binder <表id>}——发给执行者一个已写入表 id 的战利品绑定器物品
 *       （{@link LootItems#LOOT_BINDER}）。</li>
 * </ul>
 *
 * <p>本类<b>不做 OP 校验</b>，由 {@code CommandDN} 接线处统一加
 * {@code .requires(s -> s.hasPermission(2))}。文案键统一为 {@code msg.dn.loot.admin.*}。</p>
 */
public final class LootCommand {

    /** 视线方块搜索距离（格）。 */
    private static final double LOOK_RANGE = 6.0D;

    /** 战利品节点树最大展示深度。 */
    private static final int MAX_INFO_DEPTH = 4;

    /**
     * 表 id 自动补全（用户反馈 m00976：{@code /dn loot table info} 等命令的 id 没有补全）。
     *
     * <p>数据源是 {@link LootConfig#tableIds()}（已按字典序排序），因此补全列表与
     * {@code /dn loot table list} 的输出顺序一致。配置尚未加载时返回空列表，
     * 不会因为空表而抛异常。</p>
     */
    private static final SuggestionProvider<CommandSourceStack> TABLE_ID_SUGGESTIONS =
            (context, builder) -> SharedSuggestionProvider.suggest(LootConfig.tableIds(), builder);

    private LootCommand() {
    }

    /**
     * 构造 {@code loot} 命令节点（由 {@code CommandDN} 挂到 {@code /dn} 下）。
     *
     * @return 节点工厂
     */
    public static LiteralArgumentBuilder<CommandSourceStack> lootNode() {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("loot");
        root.then(Commands.literal("table")
                .then(Commands.literal("list")
                        .executes(LootCommand::listTables))
                .then(Commands.literal("info")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .suggests(TABLE_ID_SUGGESTIONS)
                                .executes(LootCommand::tableInfo)))
                .then(Commands.literal("reload")
                        .executes(LootCommand::reload))
                // W19：表级字段也能用指令改（此前只有游戏内配置页能改，指令侧空白）
                .then(Commands.literal("name")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .suggests(TABLE_ID_SUGGESTIONS)
                                .then(Commands.argument("title", StringArgumentType.greedyString())
                                        .executes(LootCommand::setTableName))))
                .then(Commands.literal("clear-name")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .suggests(TABLE_ID_SUGGESTIONS)
                                .executes(LootCommand::clearTableName)))
                .then(Commands.literal("reset-seconds")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .suggests(TABLE_ID_SUGGESTIONS)
                                .then(Commands.argument("seconds",
                                                IntegerArgumentType.integer(0, (int) LootTable.MAX_RESET_SECONDS))
                                        .executes(LootCommand::setTableResetSeconds))))
                .then(Commands.literal("reset-mode")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .suggests(TABLE_ID_SUGGESTIONS)
                                .then(Commands.argument("mode", StringArgumentType.word())
                                        .suggests((context, builder) -> {
                                            builder.suggest("time");
                                            builder.suggest("match");
                                            builder.suggest("never");
                                            return builder.buildFuture();
                                        })
                                        .executes(LootCommand::setTableResetMode))))
                .then(Commands.literal("global")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .suggests(TABLE_ID_SUGGESTIONS)
                                .then(Commands.argument("value", BoolArgumentType.bool())
                                        .executes(LootCommand::setTableGlobal))))
                // 29期：自动绑定方块（方块 id / #方块标签，逗号或空格分隔；clear 清空）
                .then(Commands.literal("auto-bind")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .suggests(TABLE_ID_SUGGESTIONS)
                                .then(Commands.literal("clear")
                                        .executes(LootCommand::clearTableAutoBind))
                                .then(Commands.argument("targets", StringArgumentType.greedyString())
                                        .executes(LootCommand::setTableAutoBind)))));
        // 便利别名：/dn loot reload
        root.then(Commands.literal("reload")
                .executes(LootCommand::reload));

        // /dn loot bind <id> [pos] [world]
        root.then(Commands.literal("bind")
                .then(Commands.argument("id", StringArgumentType.string())
                        .suggests(TABLE_ID_SUGGESTIONS)
                        .executes(context -> bindLookedAt(context,
                                StringArgumentType.getString(context, "id")))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(context -> bindAt(context,
                                        StringArgumentType.getString(context, "id"),
                                        BlockPosArgument.getLoadedBlockPos(context, "pos"),
                                        context.getSource().getLevel()))
                                .then(Commands.argument("world", DimensionArgument.dimension())
                                        .executes(context -> bindAt(context,
                                                StringArgumentType.getString(context, "id"),
                                                BlockPosArgument.getLoadedBlockPos(context, "pos"),
                                                DimensionArgument.getDimension(context, "world")))))));

        // /dn loot unbind [pos] [world]
        root.then(Commands.literal("unbind")
                .executes(LootCommand::unbindLookedAt)
                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .executes(context -> unbindAt(context,
                                BlockPosArgument.getLoadedBlockPos(context, "pos"),
                                context.getSource().getLevel()))
                        .then(Commands.argument("world", DimensionArgument.dimension())
                                .executes(context -> unbindAt(context,
                                        BlockPosArgument.getLoadedBlockPos(context, "pos"),
                                        DimensionArgument.getDimension(context, "world"))))));

        // /dn loot info [pos] [world]
        root.then(Commands.literal("info")
                .executes(LootCommand::infoLookedAt)
                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .executes(context -> infoAt(context,
                                BlockPosArgument.getLoadedBlockPos(context, "pos"),
                                context.getSource().getLevel()))
                        .then(Commands.argument("world", DimensionArgument.dimension())
                                .executes(context -> infoAt(context,
                                        BlockPosArgument.getLoadedBlockPos(context, "pos"),
                                        DimensionArgument.getDimension(context, "world"))))));

        // /dn loot openmode <direct|lock|decrypt> [pos] [world]：设置已绑定方块的打开方式
        ArgumentBuilder<CommandSourceStack, ?> openModeWorld =
                Commands.argument("world", DimensionArgument.dimension())
                        .executes(context -> openModeAt(context,
                                StringArgumentType.getString(context, "mode"),
                                BlockPosArgument.getLoadedBlockPos(context, "pos"),
                                DimensionArgument.getDimension(context, "world")));
        ArgumentBuilder<CommandSourceStack, ?> openModePos =
                Commands.argument("pos", BlockPosArgument.blockPos())
                        .executes(context -> openModeAt(context,
                                StringArgumentType.getString(context, "mode"),
                                BlockPosArgument.getLoadedBlockPos(context, "pos"),
                                context.getSource().getLevel()))
                        .then(openModeWorld);
        ArgumentBuilder<CommandSourceStack, ?> openModeMode =
                Commands.argument("mode", StringArgumentType.word())
                        .suggests((context, builder) -> {
                            builder.suggest("direct");
                            builder.suggest("lock");
                            builder.suggest("decrypt");
                            return builder.buildFuture();
                        })
                        .executes(context -> openModeLookedAt(context,
                                StringArgumentType.getString(context, "mode")))
                        .then(openModePos);
        root.then(Commands.literal("openmode").then(openModeMode));

        // /dn loot binder <id>：发一个写好表 id 的绑定器
        root.then(Commands.literal("binder")
                .then(Commands.argument("id", StringArgumentType.string())
                        .suggests(TABLE_ID_SUGGESTIONS)
                        .executes(LootCommand::giveBinder)));

        // /dn loot reset 的四种形态（用户 m04977：除 [pos] [world] 外还要双角坐标与整维度两种）：
        //   reset                          清视线所指方块的记录
        //   reset <pos> [world]            清单个方块
        //   reset <pos> <pos2> [world]     清两角围成盒内所有容器
        //   reset <world>                  清整个维度内所有容器
        // 注意 pos 与 world 同级不同名（BlockPos 与 Dimension 类型不重叠，Brigadier 能区分）。
        ArgumentBuilder<CommandSourceStack, ?> resetBoxWorld =
                Commands.argument("world", DimensionArgument.dimension())
                        .executes(context -> resetInBox(context,
                                BlockPosArgument.getLoadedBlockPos(context, "pos"),
                                BlockPosArgument.getLoadedBlockPos(context, "pos2"),
                                DimensionArgument.getDimension(context, "world")));
        ArgumentBuilder<CommandSourceStack, ?> resetBoxPos2 =
                Commands.argument("pos2", BlockPosArgument.blockPos())
                        .executes(context -> resetInBox(context,
                                BlockPosArgument.getLoadedBlockPos(context, "pos"),
                                BlockPosArgument.getLoadedBlockPos(context, "pos2"),
                                context.getSource().getLevel()))
                        .then(resetBoxWorld);
        ArgumentBuilder<CommandSourceStack, ?> resetSingleWorld =
                Commands.argument("world", DimensionArgument.dimension())
                        .executes(context -> resetAt(context,
                                BlockPosArgument.getLoadedBlockPos(context, "pos"),
                                DimensionArgument.getDimension(context, "world")));
        ArgumentBuilder<CommandSourceStack, ?> resetPos =
                Commands.argument("pos", BlockPosArgument.blockPos())
                        .executes(context -> resetAt(context,
                                BlockPosArgument.getLoadedBlockPos(context, "pos"),
                                context.getSource().getLevel()))
                        .then(resetBoxPos2)
                        .then(resetSingleWorld);
        root.then(Commands.literal("reset")
                .executes(LootCommand::resetLookedAt)
                .then(resetPos)
                .then(Commands.argument("world", DimensionArgument.dimension())
                        .executes(context -> resetInDimension(context,
                                DimensionArgument.getDimension(context, "world")))));
        return root;
    }

    // ------------------------------------------------------------------
    // 绑定 / 解绑 / 查看
    // ------------------------------------------------------------------

    private static int bindLookedAt(CommandContext<CommandSourceStack> context, String tableId)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        BlockPos pos = lookedAtBlock(player);
        if (pos == null) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.no_target"));
            return 0;
        }
        return bindAt(context, tableId, pos, (ServerLevel) player.level());
    }

    private static int bindAt(CommandContext<CommandSourceStack> context, String tableId,
                              BlockPos pos, ServerLevel level) {
        CommandSourceStack source = context.getSource();
        if (LootConfig.table(tableId) == null) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.not_found", tableId));
            return 0;
        }
        BlockState state = level.getBlockState(pos);
        if (!LootBinding.isBindableState(state)) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.bind.invalid_block",
                    posText(pos)));
            return 0;
        }
        if (!LootBinding.bind(level, pos, tableId)) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.bind.failed", tableId));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.bind.ok",
                tableId, posText(pos)), true);
        return 1;
    }

    private static int unbindLookedAt(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        BlockPos pos = lookedAtBlock(player);
        if (pos == null) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.no_target"));
            return 0;
        }
        return unbindAt(context, pos, (ServerLevel) player.level());
    }

    private static int unbindAt(CommandContext<CommandSourceStack> context, BlockPos pos,
                                ServerLevel level) {
        CommandSourceStack source = context.getSource();
        String tableId = LootBinding.tableAt(level, pos);
        if (tableId == null) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.unbind.none", posText(pos)));
            return 0;
        }
        LootBinding.unbind(level, pos);
        LootBinding.clearGenerated(level, pos);
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.unbind.ok", posText(pos)), true);
        return 1;
    }

    private static int infoLookedAt(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {        ServerPlayer player = context.getSource().getPlayerOrException();
        BlockPos pos = lookedAtBlock(player);
        if (pos == null) {
            CommandSourceStack source = context.getSource();
            source.sendFailure(Component.translatable("msg.dn.loot.admin.no_target"));
            return 0;
        }
        return infoAt(context, pos, (ServerLevel) player.level());
    }

    private static int infoAt(CommandContext<CommandSourceStack> context, BlockPos pos,
                              ServerLevel level) {
        CommandSourceStack source = context.getSource();
        String tableId = LootBinding.tableAt(level, pos);
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.block",
                level.dimension().location().toString(), posText(pos)), false);
        if (tableId == null) {
            source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.unbound"), false);
        } else {
            source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.bound", tableId), false);
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.field", "generated",
                String.valueOf(LootBinding.isGenerated(level, pos))), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.field", "open_mode",
                LootBinding.openModeAt(level, pos).id()), false);
        // 冷却与重置信息（W19 用户 m01413 第 5 条：要有冷却间隔与提示）
        LootTable bound = tableId == null ? null : LootConfig.table(tableId);
        long remaining = LootSearchService.cooldownRemainingAt(level, pos, tableId,
                System.currentTimeMillis());
        Component cooldownText = remaining > 0L
                ? LootSearchService.durationComponent((remaining + 999L) / 1000L)
                : Component.translatable("gui.dn.duration.none");
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.cooldown",
                cooldownText), false);
        if (bound != null) {
            source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.field",
                    "reset_mode", bound.resetModeId()), false);
            if (bound.resets()) {
                source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.field",
                        "reset_seconds", String.valueOf(bound.resetSeconds())), false);
            }
            source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.field",
                    "global", String.valueOf(bound.global())), false);
        }
        if (bound != null && bound.hasDisplayName()) {
            source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.field",
                    "display_name", bound.displayName()), false);
        }
        return 1;
    }

    // ------------------------------------------------------------------
    // 搜刮记录重置（/dn loot reset）
    // ------------------------------------------------------------------

    private static int resetLookedAt(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        BlockPos pos = lookedAtBlock(player);
        if (pos == null) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.no_target"));
            return 0;
        }
        return resetAt(context, pos, (ServerLevel) player.level());
    }

    private static int resetAt(CommandContext<CommandSourceStack> context, BlockPos pos,
                               ServerLevel level) {
        CommandSourceStack source = context.getSource();
        int cleared = LootSearchService.resetContainerAt(level, pos);
        if (cleared <= 0) {
            source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.reset.none",
                    posText(pos)), false);
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.reset.ok",
                posText(pos)), true);
        return 1;
    }

    /**
     * 双角坐标形态：{@code /dn loot reset <角1> <角2> [维度]}，清空两角围成盒内所有容器的搜刮记录。
     */
    private static int resetInBox(CommandContext<CommandSourceStack> context, BlockPos first,
                                  BlockPos second, ServerLevel level) {
        CommandSourceStack source = context.getSource();
        LootSearchService.ResetReport report =
                LootSearchService.resetContainersIn(level, first, second);
        if (report.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.reset.none.box",
                    posText(first), posText(second)), false);
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.reset.ok.box",
                posText(first), posText(second), report.containers(), report.removed()), true);
        return report.containers();
    }

    /**
     * 按维度形态：{@code /dn loot reset <维度>}，清空该维度内所有容器的搜刮记录。
     */
    private static int resetInDimension(CommandContext<CommandSourceStack> context,
                                        ServerLevel level) {
        CommandSourceStack source = context.getSource();
        LootSearchService.ResetReport report = LootSearchService.resetContainersIn(level);
        String dimensionId = level.dimension().location().toString();
        if (report.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.reset.none.dimension",
                    dimensionId), false);
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.reset.ok.dimension",
                dimensionId, report.containers(), report.removed()), true);
        return report.containers();
    }

    // ------------------------------------------------------------------
    // 打开方式（open_mode）
    // ------------------------------------------------------------------

    private static int openModeLookedAt(CommandContext<CommandSourceStack> context, String mode)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        BlockPos pos = lookedAtBlock(player);
        if (pos == null) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.no_target"));
            return 0;
        }
        return openModeAt(context, mode, pos, (ServerLevel) player.level());
    }

    private static int openModeAt(CommandContext<CommandSourceStack> context, String mode,
                                  BlockPos pos, ServerLevel level) {
        CommandSourceStack source = context.getSource();
        LootOpenMode target = LootOpenMode.byId(mode);
        String wanted = mode == null ? "" : mode.trim().toLowerCase(Locale.ROOT);
        if (!target.id().equals(wanted)) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.openmode.invalid", mode));
            return 0;
        }
        if (LootBinding.tableAt(level, pos) == null) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.unbind.none", posText(pos)));
            return 0;
        }
        if (!LootBinding.setOpenMode(level, pos, target)) {
            // 已经是这个值：不报错，只提示一次（幂等命令）。
            source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.openmode.unchanged",
                    target.id(), posText(pos)), false);
            return 1;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.openmode.ok",
                target.id(), posText(pos)), true);
        return 1;
    }

    // ------------------------------------------------------------------
    // 表查看 / 重载 / 发绑定器
    // ------------------------------------------------------------------

    private static int listTables(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        Map<String, LootTable> tables = LootConfig.tables();
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.list.header",
                tables.size(), String.valueOf(LootConfig.source())), false);
        for (LootTable table : tables.values()) {
            // v4：不再展示 auto_loot / break_and_respawn（触发语义已删除）。
            source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.list.entry.v4",
                    table.id(), table.collectionCount(), table.entryCount()), false);
        }
        return Math.max(1, tables.size());
    }

    private static int tableInfo(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String id = StringArgumentType.getString(context, "id");
        LootTable table = LootConfig.table(id);
        if (table == null) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.not_found", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.header", table.id()), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.field",
                "version", String.valueOf(LootConfig.VERSION)), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.field",
                "collections", String.valueOf(table.collectionCount())), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.field",
                "entries", String.valueOf(table.entryCount())), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.field",
                "reset_mode", table.resetModeId()), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.field",
                "auto_bind", table.autoBindBlocks().isEmpty()
                        ? "-" : String.join(", ", table.autoBindBlocks())), false);
        appendNodes(source, table.lootList(), 0);
        return 1;
    }

    // ------------------------------------------------------------------
    // 表级字段（W19：display_name / reset_seconds / global 的指令侧入口）
    // ------------------------------------------------------------------

    /** {@code /dn loot table name <id> <标题…>}：写容器标题（字面量，允许空格）。 */
    private static int setTableName(CommandContext<CommandSourceStack> context) {
        String id = StringArgumentType.getString(context, "id");
        String title = StringArgumentType.getString(context, "title");
        LootTable table = LootConfig.table(id);
        if (table == null) {
            return notFound(context, id);
        }
        return applyFields(context, id, title, table.resetSeconds(), table.resetModeId(), table.global());
    }

    /** {@code /dn loot table clear-name <id>}：清掉容器标题，回落默认标题。 */
    private static int clearTableName(CommandContext<CommandSourceStack> context) {
        String id = StringArgumentType.getString(context, "id");
        LootTable table = LootConfig.table(id);
        if (table == null) {
            return notFound(context, id);
        }
        return applyFields(context, id, "", table.resetSeconds(), table.resetModeId(), table.global());
    }

    /**
     * {@code /dn loot table reset-seconds <id> <秒>}：改搜空后冷却秒数。
     *
     * <p>{@code seconds > 0} → 刷新方式切到 {@code time}；{@code 0} → 切到 {@code never}。</p>
     */
    private static int setTableResetSeconds(CommandContext<CommandSourceStack> context) {
        String id = StringArgumentType.getString(context, "id");
        int seconds = IntegerArgumentType.getInteger(context, "seconds");
        LootTable table = LootConfig.table(id);
        if (table == null) {
            return notFound(context, id);
        }
        String mode = seconds > 0 ? "time" : "never";
        return applyFields(context, id, table.displayName(), seconds, mode, table.global());
    }

    /**
     * {@code /dn loot table reset-mode <id> <time|match|never>}：改刷新方式。
     *
     * <p>切到 {@code time} 时若原秒数为 0（之前是永不刷新 / 每局一次），默认给 600 秒，
     * 之后可用 {@code reset-seconds} 再改。</p>
     */
    private static int setTableResetMode(CommandContext<CommandSourceStack> context) {
        String id = StringArgumentType.getString(context, "id");
        String raw = StringArgumentType.getString(context, "mode");
        LootTable table = LootConfig.table(id);
        if (table == null) {
            return notFound(context, id);
        }
        LootTable.ResetMode mode = LootTable.ResetMode.parse(raw);
        if (mode == null) {
            context.getSource().sendFailure(
                    Component.translatable("msg.dn.loot.admin.fields.bad_mode", raw));
            return 0;
        }
        long seconds;
        if (mode == LootTable.ResetMode.TIME) {
            seconds = table.resetSeconds() > 0L
                    ? Math.min(table.resetSeconds(), LootTable.MAX_RESET_SECONDS) : 600L;
        } else {
            seconds = 0L;
        }
        return applyFields(context, id, table.displayName(), seconds, mode.id(), table.global());
    }

    /** {@code /dn loot table global <id> <true|false>}：只改全服共享开关。 */
    private static int setTableGlobal(CommandContext<CommandSourceStack> context) {
        String id = StringArgumentType.getString(context, "id");
        boolean value = BoolArgumentType.getBool(context, "value");
        LootTable table = LootConfig.table(id);
        if (table == null) {
            return notFound(context, id);
        }
        return applyFields(context, id, table.displayName(), table.resetSeconds(), table.resetModeId(), value);
    }

    /** {@code /dn loot table auto-bind <id> <方块 id…>}：设置自动绑定目标（支持 #标签）。 */
    private static int setTableAutoBind(CommandContext<CommandSourceStack> context) {
        String id = StringArgumentType.getString(context, "id");
        String raw = StringArgumentType.getString(context, "targets");
        LootTable table = LootConfig.table(id);
        if (table == null) {
            return notFound(context, id);
        }
        java.util.List<String> targets = new java.util.ArrayList<>();
        for (String part : raw.split("[,，;；\\s]+")) {
            if (part.isBlank()) {
                continue;
            }
            String target = LootTable.normalizeBindTarget(part);
            if (target == null) {
                context.getSource().sendFailure(Component.translatable("gui.dn.loot.err_autobind"));
                return 0;
            }
            targets.add(target);
        }
        return writeTableAutoBind(context, id, table, targets);
    }

    /** {@code /dn loot table auto-bind <id> clear}：清空自动绑定目标。 */
    private static int clearTableAutoBind(CommandContext<CommandSourceStack> context) {
        String id = StringArgumentType.getString(context, "id");
        LootTable table = LootConfig.table(id);
        if (table == null) {
            return notFound(context, id);
        }
        return writeTableAutoBind(context, id, table, java.util.List.of());
    }

    private static int writeTableAutoBind(CommandContext<CommandSourceStack> context, String id,
                                          LootTable table, java.util.List<String> targets) {
        CommandSourceStack source = context.getSource();
        if (!LootConfig.updateTableFields(id, table.displayName(), table.resetSeconds(),
                table.resetModeId(), table.global(), targets)) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.fields.failed", id));
            return 0;
        }
        LootTable updated = LootConfig.table(id);
        String joined = updated == null || updated.autoBindBlocks().isEmpty()
                ? "-" : String.join(", ", updated.autoBindBlocks());
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.autobind.ok",
                id, joined), true);
        return 1;
    }

    /**
     * 表级字段指令的统一落点：合并「只改一个字段」的当前值，交给
     * {@link LootConfig#updateTableFields} 写盘并回读校验。
     *
     * @return 命令返回值（成功 1 / 失败 0）
     */
    private static int applyFields(CommandContext<CommandSourceStack> context, String id,
                                   String displayName, long resetSeconds, String resetMode, boolean global) {
        CommandSourceStack source = context.getSource();
        if (!LootConfig.updateTableFields(id, displayName, resetSeconds, resetMode, global)) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.fields.failed", id));
            return 0;
        }
        LootTable updated = LootConfig.table(id);
        String title = updated == null ? "" : (updated.hasDisplayName() ? updated.displayName() : "");
        String mode = updated == null ? resetMode : updated.resetModeId();
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.fields.ok",
                id, title, String.valueOf(updated == null ? 0L : updated.resetSeconds()), mode,
                String.valueOf(updated != null && updated.global())), true);
        return 1;
    }

    private static int notFound(CommandContext<CommandSourceStack> context, String id) {
        context.getSource().sendFailure(Component.translatable("msg.dn.loot.admin.not_found", id));
        return 0;
    }

    /** 递归展示 v4 节点树（集合 → 子节点）。 */
    private static void appendNodes(CommandSourceStack source, List<LootNode> nodes, int depth) {
        if (nodes == null || nodes.isEmpty() || depth > MAX_INFO_DEPTH) {
            return;
        }
        for (LootNode node : nodes) {
            if (node == null) {
                continue;
            }
            if (node instanceof LootCollection collection) {
                source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.collection",
                        collection.name(), format(collection.probability()),
                        collection.lowerNumberOfLoots(), collection.upperNumberOfLoots(),
                        String.valueOf(collection.leafEntries().size()),
                        String.valueOf(collection.rollForEach())), false);
                appendNodes(source, collection.lootList(), depth + 1);
            } else if (node instanceof LootEntry entry) {
                source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.info.leaf.v3",
                        entry.id(), entry.kind().id(), format(entry.probability()),
                        rangeText(entry), extraText(entry)), false);
            }
        }
    }

    private static int reload(CommandContext<CommandSourceStack> context) {
        LootConfig.reload();
        int count = LootConfig.tables().size();
        context.getSource().sendSuccess(() -> Component.translatable("msg.dn.loot.admin.reload.done", count), true);
        return count;
    }

    private static int giveBinder(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        String tableId = StringArgumentType.getString(context, "id");
        if (LootConfig.table(tableId) == null) {
            source.sendFailure(Component.translatable("msg.dn.loot.admin.not_found", tableId));
            return 0;
        }
        ItemStack stack = LootBinderItem.withTable(
                new ItemStack(LootItems.LOOT_BINDER.get()), tableId);
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.loot.admin.binder.given", tableId), true);
        return 1;
    }

    // ------------------------------------------------------------------
    // 小工具
    // ------------------------------------------------------------------

    /**
     * 玩家视线 6 格内命中的方块坐标。
     *
     * @param player 玩家
     * @return 方块坐标；没命中方块返回 {@code null}
     */
    private static BlockPos lookedAtBlock(ServerPlayer player) {
        HitResult hit = player.pick(LOOK_RANGE, 0.0F, false);
        if (hit instanceof BlockHitResult blockHit && blockHit.getType() == HitResult.Type.BLOCK) {
            return blockHit.getBlockPos();
        }
        return null;
    }

    private static String posText(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String rangeText(LootEntry entry) {
        return switch (entry.kind()) {
            case ITEM -> entry.countMin() + "-" + entry.countMax();
            case CURRENCY -> entry.amountMin() + "-" + entry.amountMax();
            case COMMAND -> "-";
        };
    }

    private static String extraText(LootEntry entry) {
        return switch (entry.kind()) {
            case ITEM -> entry.itemId() + (entry.nbt() == null ? "" : " +nbt");
            case CURRENCY -> "";
            case COMMAND -> entry.command();
        };
    }
}
