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
import com.deltanexus.system.loot.LootTable;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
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
 *   <li>{@code loot bind <表id> [pos] [world]}——把<b>任意非空气/非流体方块</b>绑定到表
 *       （省略 pos 时取玩家视线 6 格内的方块），绑定后右键该方块即打开 54 格战利品容器，
 *       写世界存档 {@link com.deltanexus.system.loot.LootLinkData}；</li>
 *   <li>{@code loot unbind [pos] [world]}——清除方块绑定（同时清生成标记）；</li>
 *   <li>{@code loot info [pos] [world]}——查看坐标当前绑定与生成状态；</li>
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
                                .executes(LootCommand::tableInfo)))
                .then(Commands.literal("reload")
                        .executes(LootCommand::reload)));
        // 便利别名：/dn loot reload
        root.then(Commands.literal("reload")
                .executes(LootCommand::reload));

        // /dn loot bind <id> [pos] [world]
        root.then(Commands.literal("bind")
                .then(Commands.argument("id", StringArgumentType.string())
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

        // /dn loot binder <id>：发一个写好表 id 的绑定器
        root.then(Commands.literal("binder")
                .then(Commands.argument("id", StringArgumentType.string())
                        .executes(LootCommand::giveBinder)));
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
        if (state == null || state.isAir()
                || !state.getFluidState().isEmpty() || state.liquid()) {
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
            throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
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
        appendNodes(source, table.lootList(), 0);
        return 1;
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
