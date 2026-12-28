package com.deltanexus.system.server;

import com.deltanexus.system.common.NbtSpec;
import com.deltanexus.system.config.GlobalLoreConfig;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.Locale;

/**
 * {@code /dn lore} 指令树（0.5.1Beta 全局 lore，P8）。
 *
 * <p>与 {@code /dn gear}、{@code /dn spawner} 同级，整棵子树权限等级 2（OP）。
 * 规则写入 {@code config/deltanexus/core/global_lore.json} 并经 {@code LoreRuleService}
 * 即时对在线玩家重新下发（虚 lore）。</p>
 *
 * <pre>
 * /dn lore list                              列出全部规则
 * /dn lore add &lt;id&gt;                          以手持物品新增规则
 * /dn lore remove &lt;id&gt;                       删除规则
 * /dn lore enable|disable &lt;id&gt;               启用/停用规则
 * /dn lore item &lt;id&gt; [物品ID]                设置规则匹配的物品（缺省用主手物品）
 * /dn lore mode &lt;id&gt; &lt;id|full_nbt|partial_nbt&gt;  设置匹配模式
 * /dn lore nbt &lt;id&gt; &lt;nbt&gt;                    设置 NBT 模板（SNBT）
 * /dn lore lore &lt;id&gt; &lt;文本&gt;                  追加一行自定义 lore
 * /dn lore clearlore &lt;id&gt;                    清空规则的自定义 lore
 * </pre>
 */
public final class LoreCommand {

    /** 规则 id 动态补全。 */
    private static final SuggestionProvider<CommandSourceStack> RULE_IDS = (ctx, b) -> {
        for (GlobalLoreConfig.Rule r : GlobalLoreConfig.get().rules()) {
            Component tip = r.enabled
                    ? Component.literal(r.item)
                    : Component.literal(r.item).append(Component.translatable("msg.dn.lore.suggest.disabled"));
            b.suggest(r.id, tip);
        }
        return b.buildFuture();
    };

    /** 匹配模式补全。 */
    private static final SuggestionProvider<CommandSourceStack> MODES = (ctx, b) -> {
        b.suggest("id", Component.translatable("msg.dn.lore.suggest.mode.id"));
        b.suggest("full_nbt", Component.translatable("msg.dn.lore.suggest.mode.full_nbt"));
        b.suggest("partial_nbt", Component.translatable("msg.dn.lore.suggest.mode.partial_nbt"));
        return b.buildFuture();
    };

    private LoreCommand() {
    }

    public static LiteralArgumentBuilder<CommandSourceStack> loreNode() {
        return Commands.literal("lore")
                // 裸 /dn lore 也给 help（与 /dn lore help 一致）
                .executes(ctx -> help(ctx.getSource()))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource())))
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("add")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> add(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "id")))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(RULE_IDS)
                                .executes(ctx -> remove(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "id")))))
                .then(Commands.literal("enable")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(RULE_IDS)
                                .executes(ctx -> toggle(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "id"), true))))
                .then(Commands.literal("disable")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(RULE_IDS)
                                .executes(ctx -> toggle(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "id"), false))))
                .then(Commands.literal("item")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(RULE_IDS)
                                .executes(ctx -> item(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "id"), null))
                                .then(Commands.argument("item_id",
                                                net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                        .executes(ctx -> item(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"),
                                                net.minecraft.commands.arguments.ResourceLocationArgument
                                                        .getId(ctx, "item_id").toString())))))
                .then(Commands.literal("mode")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(RULE_IDS)
                                .then(Commands.argument("mode", StringArgumentType.word()).suggests(MODES)
                                        .executes(ctx -> mode(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"),
                                                StringArgumentType.getString(ctx, "mode"))))))
                .then(Commands.literal("nbt")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(RULE_IDS)
                                .then(Commands.argument("nbt", StringArgumentType.greedyString())
                                        .executes(ctx -> nbt(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"),
                                                StringArgumentType.getString(ctx, "nbt"))))))
                .then(Commands.literal("lore")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(RULE_IDS)
                                .then(Commands.argument("line", StringArgumentType.greedyString())
                                        .executes(ctx -> lore(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"),
                                                StringArgumentType.getString(ctx, "line"))))))
                .then(Commands.literal("clearlore")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(RULE_IDS)
                                .executes(ctx -> clearLore(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "id")))));
    }

    // ------------------------------------------------------------------

    private static int list(CommandSourceStack source) {
        List<GlobalLoreConfig.Rule> rules = GlobalLoreConfig.get().rules();
        if (rules.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("msg.dn.lore.list.empty"), false);
            return 1;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.lore.list.header", rules.size()), false);
        for (GlobalLoreConfig.Rule r : rules) {
            Component state = Component.translatable(r.enabled
                    ? "msg.dn.lore.state.enabled" : "msg.dn.lore.state.disabled");
            Component nbt = (r.nbt != null && !r.nbt.isBlank())
                    ? Component.translatable("msg.dn.lore.list.nbt", r.nbt)
                    : Component.empty();
            Component lore = r.lore.isEmpty()
                    ? Component.translatable("msg.dn.lore.list.lore_empty")
                    : Component.literal(String.join(" §8| §r", r.lore));
            source.sendSuccess(() -> Component.translatable("msg.dn.lore.list.entry",
                    r.id, state, r.item, r.matchMode.key, nbt, lore), false);
        }
        return 1;
    }

    private static int add(CommandSourceStack source, String rawId) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) {
            source.sendFailure(Component.translatable("msg.dn.lore.add.no_held"));
            return 0;
        }
        String id = normalizeId(rawId);
        if (id.isEmpty()) {
            source.sendFailure(Component.translatable("msg.dn.lore.add.bad_id"));
            return 0;
        }
        GlobalLoreConfig cfg = GlobalLoreConfig.get();
        if (cfg.idTaken(id)) {
            source.sendFailure(Component.translatable("msg.dn.lore.add.exists", id));
            return 0;
        }
        GlobalLoreConfig.Rule rule = new GlobalLoreConfig.Rule();
        rule.id = id;
        rule.enabled = true;
        rule.item = idOf(held);
        cfg.add(rule);
        cfg.save();
        applyToOnline(source);
        source.sendSuccess(() -> Component.translatable("msg.dn.lore.add.ok", id, rule.item), true);
        return 1;
    }

    private static int remove(CommandSourceStack source, String id) {
        GlobalLoreConfig cfg = GlobalLoreConfig.get();
        if (!cfg.remove(id)) {
            source.sendFailure(Component.translatable("msg.dn.lore.not_found", id));
            return 0;
        }
        cfg.save();
        applyToOnline(source);
        source.sendSuccess(() -> Component.translatable("msg.dn.lore.remove.ok", id), true);
        return 1;
    }

    private static int toggle(CommandSourceStack source, String id, boolean enabled) {
        GlobalLoreConfig.Rule rule = GlobalLoreConfig.get().byId(id);
        if (rule == null) {
            source.sendFailure(Component.translatable("msg.dn.lore.not_found", id));
            return 0;
        }
        rule.enabled = enabled;
        GlobalLoreConfig.get().save();
        applyToOnline(source);
        source.sendSuccess(() -> Component.translatable(enabled
                ? "msg.dn.lore.toggle.enabled" : "msg.dn.lore.toggle.disabled", id), true);
        return 1;
    }

    private static int item(CommandSourceStack source, String id, String itemId) throws CommandSyntaxException {
        GlobalLoreConfig.Rule rule = GlobalLoreConfig.get().byId(id);
        if (rule == null) {
            source.sendFailure(Component.translatable("msg.dn.lore.not_found", id));
            return 0;
        }
        String target = itemId;
        if (target == null) {
            ServerPlayer player = source.getPlayerOrException();
            ItemStack held = player.getMainHandItem();
            if (held.isEmpty()) {
                source.sendFailure(Component.translatable("msg.dn.lore.item.no_held"));
                return 0;
            }
            target = idOf(held);
        }
        target = target.toLowerCase(Locale.ROOT);
        if (ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(target)) == null) {
            source.sendFailure(Component.translatable("msg.dn.lore.item.unknown", target));
            return 0;
        }
        rule.item = target;
        GlobalLoreConfig.get().save();
        applyToOnline(source);
        final String resolved = target;
        source.sendSuccess(() -> Component.translatable("msg.dn.lore.item.ok", id, resolved), true);
        return 1;
    }

    private static int mode(CommandSourceStack source, String id, String modeStr) {
        GlobalLoreConfig.Rule rule = GlobalLoreConfig.get().byId(id);
        if (rule == null) {
            source.sendFailure(Component.translatable("msg.dn.lore.not_found", id));
            return 0;
        }
        NbtSpec.MatchMode mode = NbtSpec.MatchMode.parse(modeStr);
        rule.matchMode = mode;
        rule.normalizeMatch();
        GlobalLoreConfig.get().save();
        applyToOnline(source);
        source.sendSuccess(() -> Component.translatable("msg.dn.lore.mode.ok", id, mode.key), true);
        return 1;
    }

    private static int nbt(CommandSourceStack source, String id, String nbt) {
        GlobalLoreConfig.Rule rule = GlobalLoreConfig.get().byId(id);
        if (rule == null) {
            source.sendFailure(Component.translatable("msg.dn.lore.not_found", id));
            return 0;
        }
        rule.nbt = nbt;
        rule.matchKeys.clear();
        rule.normalizeMatch();
        GlobalLoreConfig.get().save();
        applyToOnline(source);
        source.sendSuccess(() -> Component.translatable("msg.dn.lore.nbt.ok", id), true);
        return 1;
    }

    private static int lore(CommandSourceStack source, String id, String line) {
        GlobalLoreConfig.Rule rule = GlobalLoreConfig.get().byId(id);
        if (rule == null) {
            source.sendFailure(Component.translatable("msg.dn.lore.not_found", id));
            return 0;
        }
        rule.lore.add(line);
        GlobalLoreConfig.get().save();
        applyToOnline(source);
        source.sendSuccess(() -> Component.translatable("msg.dn.lore.lore.ok", id, rule.lore.size()), true);
        return 1;
    }

    private static int clearLore(CommandSourceStack source, String id) {
        GlobalLoreConfig.Rule rule = GlobalLoreConfig.get().byId(id);
        if (rule == null) {
            source.sendFailure(Component.translatable("msg.dn.lore.not_found", id));
            return 0;
        }
        rule.lore.clear();
        GlobalLoreConfig.get().save();
        applyToOnline(source);
        source.sendSuccess(() -> Component.translatable("msg.dn.lore.clearlore.ok", id), true);
        return 1;
    }

    private static int help(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("msg.dn.help.lore"), false);
        return 1;
    }

    // ------------------------------------------------------------------

    /** 规则 id 归一化：小写 + 校验 {@code [a-z0-9_.-]}。 */
    private static String normalizeId(String raw) {
        if (raw == null) {
            return "";
        }
        String id = raw.toLowerCase(Locale.ROOT);
        return id.matches("[a-z0-9_.-]+") ? id : "";
    }

    private static String idOf(ItemStack stack) {
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
        return key == null ? "" : key.toString();
    }

    /** 规则变更后对在线玩家立即重下发（客户端 tooltip 实时生效，无需重登或 /dn reload）。 */
    private static void applyToOnline(CommandSourceStack source) {
        if (source.getServer() == null) {
            return;
        }
        LoreRuleService.sendToAll(source.getServer());
    }
}
