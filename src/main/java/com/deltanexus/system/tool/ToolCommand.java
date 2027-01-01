package com.deltanexus.system.tool;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.spawner.SpawnerManager;
import com.deltanexus.system.spawner.SpawnerWorldStore;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * {@code /dn tool ...}：发放「配置辅助物品」（36 期只保留搜打撤组 4 根标记棒）。
 *
 * <p>4 根标记棒都写同一个物品基类 {@link ToolStickItem}，本类只负责把目标 id
 * 写进物品 NBT 并放进玩家背包。两种写法等价：</p>
 * <ul>
 *   <li>结构化快捷子指令：{@code /dn tool extract <pointId>}、{@code /dn tool raid <raidId>}、
 *       {@code /dn tool spawner <spawner>}；</li>
 *   <li>通用写法（4 种物品 id 全支持，带 Tab 补全）：
 *       {@code /dn tool give <stick_id> [target] [group]}，{@code stick_id} 为
 *       {@code extract_stick} / {@code raid_spawn_stick} / {@code spawner_point_stick} /
 *       {@code door_card_stick} 之一（可省略命名空间，也可写短名）。</li>
 * </ul>
 *
 * <p>仅 OP（权限 2+）可用；注册入口见 {@code CommandDN}。</p>
 */
public final class ToolCommand {

    private static final String KEY_GIVEN = "msg.dn.tool.given";
    private static final String KEY_SPAWNER_MISSING = "msg.dn.tool.spawner.missing";
    private static final String KEY_TARGET_MISSING = "msg.dn.tool.target.missing";
    private static final String KEY_STICK_UNKNOWN = "msg.dn.tool.stick.unknown";

    /** 通用 {@code give} 的 4 种物品 id（与 {@link ToolItems} 一一对应）。 */
    private static final List<String> STICK_IDS = List.of(
            "extract_stick",
            "raid_spawn_stick",
            "spawner_point_stick",
            "door_card_stick");

    private ToolCommand() {
    }

    /**
     * @return {@code tool} 指令节点
     */
    public static LiteralArgumentBuilder<CommandSourceStack> toolNode() {
        return Commands.literal("tool")
                .then(Commands.literal("extract")
                        .then(Commands.argument("point_id", StringArgumentType.string())
                                .executes(ctx -> give(ctx, ToolItems.EXTRACT_STICK.get(),
                                        StringArgumentType.getString(ctx, "point_id"), null))))
                .then(Commands.literal("raid")
                        .then(Commands.argument("raid_id", StringArgumentType.string())
                                .executes(ctx -> give(ctx, ToolItems.RAID_SPAWN_STICK.get(),
                                        StringArgumentType.getString(ctx, "raid_id"), null))))
                .then(Commands.literal("spawner")
                        .then(Commands.argument("spawner", StringArgumentType.word())
                                .executes(ctx -> giveSpawner(ctx))))
                .then(Commands.literal("give")
                        .then(Commands.argument("stick_id", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(STICK_IDS, builder))
                                .executes(ctx -> giveGeneric(ctx, null, null))
                                .then(Commands.argument("target", StringArgumentType.string())
                                        .executes(ctx -> giveGeneric(ctx,
                                                StringArgumentType.getString(ctx, "target"), null))
                                        .then(Commands.argument("group", StringArgumentType.word())
                                                .executes(ctx -> giveGeneric(ctx,
                                                        StringArgumentType.getString(ctx, "target"),
                                                        StringArgumentType.getString(ctx, "group")))))));
    }

    private static int giveSpawner(CommandContext<CommandSourceStack> ctx)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String name = StringArgumentType.getString(ctx, "spawner");
        SpawnerWorldStore store = SpawnerManager.world(player.serverLevel());
        if (store == null || store.get(name) == null) {
            ctx.getSource().sendFailure(Component.translatable(KEY_SPAWNER_MISSING, name));
            return 0;
        }
        return give(ctx, ToolItems.SPAWNER_POINT_STICK.get(), name, null);
    }

    /**
     * 通用发放：{@code /dn tool give <stick_id> [target] [group]}。
     *
     * <p>{@code target} 写通用目标 NBT，{@code group} 写点位组 NBT。</p>
     */
    private static int giveGeneric(CommandContext<CommandSourceStack> ctx, String target, String group)
            throws CommandSyntaxException {
        String raw = StringArgumentType.getString(ctx, "stick_id");
        String id = normalizeStickId(raw);
        if (id == null) {
            ctx.getSource().sendFailure(Component.translatable(KEY_STICK_UNKNOWN,
                    String.join(" / ", STICK_IDS)));
            return 0;
        }
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ItemStack stack = new ItemStack(itemFor(id));
        String trimmed = target == null ? "" : target.trim();
        if (!trimmed.isEmpty()) {
            stack.getOrCreateTag().putString(ToolStickItem.TAG_TARGET, trimmed);
        }
        if (group != null && !group.isBlank()) {
            stack.getOrCreateTag().putString(ToolStickItem.TAG_GROUP, group.trim());
        }
        if (trimmed.isEmpty()) {
            // 缺目标时也给出去，玩家可再用右键选中
            return handOut(ctx, player, stack, id);
        }
        return handOut(ctx, player, stack, trimmed);
    }

    private static int give(CommandContext<CommandSourceStack> ctx, Item item,
                            String target, String group) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String trimmed = target == null ? "" : target.trim();
        if (trimmed.isEmpty()) {
            ctx.getSource().sendFailure(Component.translatable(KEY_TARGET_MISSING));
            return 0;
        }
        ItemStack stack = new ItemStack(item);
        stack.getOrCreateTag().putString(ToolStickItem.TAG_TARGET, trimmed);
        if (group != null && !group.isBlank()) {
            stack.getOrCreateTag().putString(ToolStickItem.TAG_GROUP, group.trim());
        }
        return handOut(ctx, player, stack, trimmed);
    }

    private static int handOut(CommandContext<CommandSourceStack> ctx, ServerPlayer player,
                               ItemStack stack, String target) {
        player.getInventory().placeItemBackInInventory(stack);
        ctx.getSource().sendSuccess(() -> Component.translatable(KEY_GIVEN, stack.getHoverName()), false);
        DeltaNexus.LOGGER.debug("[DN] 发放配置标记棒 {} → {}", stack.getItem(), target);
        return 1;
    }

    /** @return 规范化的 {@code *_stick} id；不认识返回 {@code null}（接受命名空间 / 旧短名）。 */
    private static String normalizeStickId(String raw) {
        if (raw == null) {
            return null;
        }
        String id = raw.trim().toLowerCase(java.util.Locale.ROOT);
        int colon = id.indexOf(':');
        if (colon >= 0) {
            id = id.substring(colon + 1);
        }
        return switch (id) {
            case "extract" -> "extract_stick";
            case "raid" -> "raid_spawn_stick";
            case "spawner" -> "spawner_point_stick";
            case "door_card", "doorcard", "doorkey" -> "door_card_stick";
            default -> STICK_IDS.contains(id) ? id : null;
        };
    }

    private static Item itemFor(String id) {
        return switch (id) {
            case "extract_stick" -> ToolItems.EXTRACT_STICK.get();
            case "raid_spawn_stick" -> ToolItems.RAID_SPAWN_STICK.get();
            case "spawner_point_stick" -> ToolItems.SPAWNER_POINT_STICK.get();
            case "door_card_stick" -> ToolItems.DOOR_CARD_STICK.get();
            default -> ToolItems.EXTRACT_STICK.get();
        };
    }

    /** 供测试/调试：拿到指令的根节点（未注册用）。 */
    public static void registerForTests(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (dispatcher != null) {
            dispatcher.register(toolNode());
        }
    }
}
