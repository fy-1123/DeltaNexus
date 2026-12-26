package com.deltanexus.system.door;

import com.deltanexus.system.DeltaNexus;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code /dn door ...}：门禁管理（0.6.0Beta B2）。
 *
 * <p>三类子指令：</p>
 * <ul>
 *   <li><b>门</b>：{@code add [pos] [card...]} / {@code remove [pos]} / {@code list} /
 *       {@code once <pos> <true|false>} / {@code info [pos]}；</li>
 *   <li><b>卡定义</b>：{@code card list} / {@code card set <id> <kind> [uses] [item]} /
 *       {@code card remove <id>}；</li>
 *   <li><b>发卡</b>：{@code card give <id> [count] [player]}（§6-1「卡是物品不是权限」）。</li>
 * </ul>
 *
 * <p><b>为什么用「视线取方块」而不是新增第 10 根标记棒</b>：{@code docs/0.6.0REBUILD-PLAN.md}
 * §6-6 明确「工具棒保留 9 根，item id 不变」。{@code add} / {@code remove} / {@code info}
 * 不传坐标时取玩家视线所指方块（照 {@code LootCommand.lookedAtBlock}），要精确时再传坐标。</p>
 */
public final class DoorCommand {

    /** 视线距离（与 {@code LootCommand} 一致）。 */
    private static final double LOOK_RANGE = 6.0D;

    /**
     * 卡 id 自动补全（用户验收 m10087：「除了 tab 补全与 help 文本描述以外没有问题」）。
     *
     * <p>数据源是当前世界的 {@link DoorWorldStore#allCards()}，因此补全列表与
     * {@code /dn door card list} 的输出一致；世界未就绪或 store 为空时返回空列表，
     * 不会因为空表而抛异常（照 {@code LootCommand.TABLE_ID_SUGGESTIONS} 的写法）。</p>
     */
    private static final SuggestionProvider<CommandSourceStack> CARD_ID_SUGGESTIONS = (context, builder) -> {
        DoorWorldStore store = storeOf(context.getSource());
        if (store == null) {
            return builder.buildFuture();
        }
        List<String> ids = new ArrayList<>();
        for (DoorCardDef def : store.allCards()) {
            ids.add(def.id);
        }
        return SharedSuggestionProvider.suggest(ids, builder);
    };

    /** 卡类型补全（{@link DoorCardDef.Kind} 的三个小写 id）。 */
    private static final SuggestionProvider<CommandSourceStack> CARD_KIND_SUGGESTIONS = (context, builder) ->
            SharedSuggestionProvider.suggest(
                    List.of(DoorCardDef.Kind.PERMANENT.id(),
                            DoorCardDef.Kind.ONCE.id(),
                            DoorCardDef.Kind.DURABLE.id()),
                    builder);

    private DoorCommand() {
    }

    /**
     * @return {@code door} 指令节点
     */
    public static LiteralArgumentBuilder<CommandSourceStack> doorNode() {
        return Commands.literal("door")
                .executes(ctx -> listDoors(ctx.getSource()))
                .then(Commands.literal("list").executes(ctx -> listDoors(ctx.getSource())))
                .then(Commands.literal("add")
                        .executes(ctx -> addDoor(ctx.getSource(), null, null))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> addDoor(ctx.getSource(),
                                        BlockPosArgument.getLoadedBlockPos(ctx, "pos"), null))
                                .then(Commands.argument("cards", StringArgumentType.greedyString())
                                        .executes(ctx -> addDoor(ctx.getSource(),
                                                BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                                StringArgumentType.getString(ctx, "cards"))))))
                .then(Commands.literal("remove")
                        .executes(ctx -> removeDoor(ctx.getSource(), null))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> removeDoor(ctx.getSource(),
                                        BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))
                .then(Commands.literal("info")
                        .executes(ctx -> infoDoor(ctx.getSource(), null))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> infoDoor(ctx.getSource(),
                                        BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))
                .then(Commands.literal("once")
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .then(Commands.argument("value", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                                        .executes(ctx -> setOnce(ctx.getSource(),
                                                BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                                com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx, "value"))))))
                .then(Commands.literal("card")
                        .executes(ctx -> listCards(ctx.getSource()))
                        .then(Commands.literal("list").executes(ctx -> listCards(ctx.getSource())))
                        .then(Commands.literal("set")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests(CARD_ID_SUGGESTIONS)
                                        .then(Commands.argument("kind", StringArgumentType.word())
                                                .suggests(CARD_KIND_SUGGESTIONS)
                                                .executes(ctx -> setCard(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "id"),
                                                        StringArgumentType.getString(ctx, "kind"),
                                                        1, null))
                                                .then(Commands.argument("uses", IntegerArgumentType.integer(1, 999))
                                                        .executes(ctx -> setCard(ctx.getSource(),
                                                                StringArgumentType.getString(ctx, "id"),
                                                                StringArgumentType.getString(ctx, "kind"),
                                                                IntegerArgumentType.getInteger(ctx, "uses"), null))
                                                        .then(Commands.argument("item", StringArgumentType.word())
                                                                .executes(ctx -> setCard(ctx.getSource(),
                                                                        StringArgumentType.getString(ctx, "id"),
                                                                        StringArgumentType.getString(ctx, "kind"),
                                                                        IntegerArgumentType.getInteger(ctx, "uses"),
                                                                        StringArgumentType.getString(ctx, "item"))))))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests(CARD_ID_SUGGESTIONS)
                                        .executes(ctx -> removeCard(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id")))))
                        .then(Commands.literal("give")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests(CARD_ID_SUGGESTIONS)
                                        .executes(ctx -> giveCard(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"), 1))
                                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
                                                .executes(ctx -> giveCard(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "id"),
                                                        IntegerArgumentType.getInteger(ctx, "count")))))))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource())));
    }

    // ------------------------------------------------------------------
    // 门
    // ------------------------------------------------------------------

    private static int listDoors(CommandSourceStack source) {
        DoorWorldStore store = storeOf(source);
        if (store == null) {
            return 0;
        }
        List<DoorEntry> doors = store.allDoors();
        source.sendSuccess(() -> Component.translatable("msg.dn.door.list.header", doors.size())
                .withStyle(ChatFormatting.GOLD), false);
        if (doors.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("msg.dn.door.list.empty")
                    .withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        for (DoorEntry door : doors) {
            String cards = door.cards.isEmpty() ? "—" : String.join(", ", door.cards);
            String once = door.onceOnly ? " [once]" : "";
            source.sendSuccess(() -> Component.literal("  " + door.dimension + " " + door.x + "," + door.y + ","
                    + door.z + " → " + cards + once).withStyle(ChatFormatting.GRAY), false);
        }
        return doors.size();
    }

    private static int addDoor(CommandSourceStack source, @Nullable BlockPos pos, @Nullable String cardsArg) {
        DoorWorldStore store = storeOf(source);
        if (store == null) {
            return 0;
        }
        BlockPos target = pos != null ? pos : lookedAtBlock(source.getPlayer());
        if (target == null) {
            source.sendFailure(Component.translatable("msg.dn.door.pos.missing"));
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos lower = DoorStateService.lowerHalf(level, target);
        if (lower == null) {
            source.sendFailure(Component.translatable("msg.dn.door.not_a_door"));
            return 0;
        }
        List<String> cards = new ArrayList<>();
        if (cardsArg != null && !cardsArg.isBlank()) {
            for (String part : cardsArg.split("[,\\s]+")) {
                if (!part.isBlank()) {
                    cards.add(part.trim());
                }
            }
        }
        if (cards.isEmpty()) {
            source.sendFailure(Component.translatable("msg.dn.door.cards.missing"));
            return 0;
        }
        for (String card : cards) {
            if (store.card(card) == null) {
                source.sendFailure(Component.translatable("msg.dn.door.card.unknown", card));
                return 0;
            }
        }
        String dimension = level.dimension().location().toString();
        DoorEntry entry = new DoorEntry(dimension, lower.getX(), lower.getY(), lower.getZ(), List.copyOf(cards), false);
        store.putDoor(entry);
        store.saveNow();
        source.sendSuccess(() -> Component.translatable("msg.dn.door.added",
                dimension + " " + lower.getX() + "," + lower.getY() + "," + lower.getZ(),
                String.join(", ", cards)).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int removeDoor(CommandSourceStack source, @Nullable BlockPos pos) {
        DoorWorldStore store = storeOf(source);
        if (store == null) {
            return 0;
        }
        BlockPos target = pos != null ? pos : lookedAtBlock(source.getPlayer());
        if (target == null) {
            source.sendFailure(Component.translatable("msg.dn.door.pos.missing"));
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos lower = DoorStateService.lowerHalf(level, target);
        BlockPos use = lower != null ? lower : target;
        String dimension = level.dimension().location().toString();
        boolean removed = store.removeDoor(dimension, use.getX(), use.getY(), use.getZ());
        if (!removed) {
            source.sendFailure(Component.translatable("msg.dn.door.not_registered"));
            return 0;
        }
        store.saveNow();
        source.sendSuccess(() -> Component.translatable("msg.dn.door.removed").withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int infoDoor(CommandSourceStack source, @Nullable BlockPos pos) {
        DoorWorldStore store = storeOf(source);
        if (store == null) {
            return 0;
        }
        BlockPos target = pos != null ? pos : lookedAtBlock(source.getPlayer());
        if (target == null) {
            source.sendFailure(Component.translatable("msg.dn.door.pos.missing"));
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos lower = DoorStateService.lowerHalf(level, target);
        BlockPos use = lower != null ? lower : target;
        String dimension = level.dimension().location().toString();
        DoorEntry entry = store.doorAt(dimension, use.getX(), use.getY(), use.getZ());
        if (entry == null) {
            source.sendFailure(Component.translatable("msg.dn.door.not_registered"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.door.info.head",
                dimension + " " + use.getX() + "," + use.getY() + "," + use.getZ()).withStyle(ChatFormatting.GOLD), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.door.info.cards",
                entry.cards.isEmpty() ? "—" : String.join(", ", entry.cards)).withStyle(ChatFormatting.GRAY), false);
        source.sendSuccess(() -> Component.translatable("msg.dn.door.info.once", entry.onceOnly)
                .withStyle(ChatFormatting.GRAY), false);
        return 1;
    }

    private static int setOnce(CommandSourceStack source, BlockPos pos, boolean once) {
        DoorWorldStore store = storeOf(source);
        if (store == null) {
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos lower = DoorStateService.lowerHalf(level, pos);
        BlockPos use = lower != null ? lower : pos;
        String dimension = level.dimension().location().toString();
        DoorEntry old = store.doorAt(dimension, use.getX(), use.getY(), use.getZ());
        if (old == null) {
            source.sendFailure(Component.translatable("msg.dn.door.not_registered"));
            return 0;
        }
        store.putDoor(new DoorEntry(old.dimension, old.x, old.y, old.z, old.cards, once));
        store.saveNow();
        source.sendSuccess(() -> Component.translatable("msg.dn.door.once.set", once)
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    // ------------------------------------------------------------------
    // 卡
    // ------------------------------------------------------------------

    private static int listCards(CommandSourceStack source) {
        DoorWorldStore store = storeOf(source);
        if (store == null) {
            return 0;
        }
        List<DoorCardDef> cards = store.allCards();
        source.sendSuccess(() -> Component.translatable("msg.dn.door.card.list.header", cards.size())
                .withStyle(ChatFormatting.GOLD), false);
        if (cards.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("msg.dn.door.card.list.empty")
                    .withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        for (DoorCardDef def : cards) {
            String uses = def.kind == DoorCardDef.Kind.DURABLE ? " ×" + def.maxUses() : "";
            source.sendSuccess(() -> Component.literal("  " + def.id + " [" + def.kind.id() + uses + "] "
                    + def.label() + " · " + def.itemId).withStyle(ChatFormatting.GRAY), false);
        }
        return cards.size();
    }

    private static int setCard(CommandSourceStack source, String id, String kindArg, int uses,
                               @Nullable String item) {
        DoorWorldStore store = storeOf(source);
        if (store == null) {
            return 0;
        }
        DoorCardDef.Kind kind = DoorCardDef.Kind.parse(kindArg);
        if (kind == null) {
            source.sendFailure(Component.translatable("msg.dn.door.card.kind.invalid", kindArg));
            return 0;
        }
        DoorCardDef old = store.card(id);
        String itemId = item != null ? item
                : old != null ? old.itemId : "minecraft:iron_ingot";
        if (DoorCards.itemOf(itemId) == null) {
            source.sendFailure(Component.translatable("msg.dn.door.card.item.invalid", itemId));
            return 0;
        }
        String display = old != null ? old.displayName : id;
        store.putCard(new DoorCardDef(id, display, kind, uses, itemId));
        store.saveNow();
        source.sendSuccess(() -> Component.translatable("msg.dn.door.card.set", id, kind.id())
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int removeCard(CommandSourceStack source, String id) {
        DoorWorldStore store = storeOf(source);
        if (store == null) {
            return 0;
        }
        if (!store.removeCard(id)) {
            source.sendFailure(Component.translatable("msg.dn.door.card.unknown", id));
            return 0;
        }
        store.saveNow();
        source.sendSuccess(() -> Component.translatable("msg.dn.door.card.removed", id)
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int giveCard(CommandSourceStack source, String id, int count) {
        DoorWorldStore store = storeOf(source);
        if (store == null) {
            return 0;
        }
        DoorCardDef def = store.card(id);
        if (def == null) {
            source.sendFailure(Component.translatable("msg.dn.door.card.unknown", id));
            return 0;
        }
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable("msg.dn.door.player.missing"));
            return 0;
        }
        ItemStack stack = DoorCards.create(def, count);
        if (stack.isEmpty()) {
            source.sendFailure(Component.translatable("msg.dn.door.card.item.invalid", def.itemId));
            return 0;
        }
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.door.card.given", count, def.label())
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int help(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.door").withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    @Nullable
    private static DoorWorldStore storeOf(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        if (level == null || level.getServer() == null) {
            return null;
        }
        return DoorManager.world(level.getServer());
    }

    @Nullable
    private static BlockPos lookedAtBlock(@Nullable ServerPlayer player) {
        if (player == null) {
            return null;
        }
        HitResult hit = player.pick(LOOK_RANGE, 0.0F, false);
        if (hit instanceof BlockHitResult blockHit && blockHit.getType() == HitResult.Type.BLOCK) {
            return blockHit.getBlockPos();
        }
        return null;
    }
}
