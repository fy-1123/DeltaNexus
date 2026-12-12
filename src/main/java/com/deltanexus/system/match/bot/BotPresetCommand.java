package com.deltanexus.system.match.bot;

import com.deltanexus.system.server.ServerFeedback;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.List;

/**
 * {@code /dn botpreset ...}：人机预设管理（B14-B，用户 m21880）。
 *
 * <p><b>为什么要有指令入口</b>：预设表也能在 Web 编辑器与 {@code /dn config botpresets} 里改，
 * 但那两个入口都要「打开界面 → 找到页面 → 填字段 → 保存」。管理员临时调一个权重、
 * 或者只想看看当前有哪些预设 id 时，指令是最短的路径——与
 * {@code /dn dfs workbench} / {@code /dn dfs link} 同一套设计。</p>
 *
 * <p><b>只在装了 DFS 时有意义</b>：没装 DFS 时这些预设造不出任何东西，
 * 但<b>仍然允许增删改</b>——管理员可以先配好，等装了 DFS 直接用。所以本指令
 * <b>不</b>做「没装 DFS 就拒绝」的判定，只在 {@code info} 里提示一句。</p>
 *
 * <p><b>改完不影响正在打的局</b>：{@link BotFillService#fill} 只在开局那一刻读一次池子，
 * 人机造完就与预设表脱钩。想换预设必须等下一局——这与 TACZ 的「对局开始冻结」是同一个道理。</p>
 */
public final class BotPresetCommand {

    /** 管理子命令所需权限等级（与其它 {@code /dn} 管理指令一致）。 */
    private static final int ADMIN_LEVEL = 2;

    /** 新建预设时的默认数量（与 {@link BotPreset#of} 的缺省一致）。 */
    private static final int DEFAULT_COUNT = 4;

    private BotPresetCommand() {
    }

    /** @return {@code botpreset} 指令节点（挂在 {@code /dn} 根下） */
    public static LiteralArgumentBuilder<CommandSourceStack> botPresetNode() {
        return Commands.literal("botpreset")
                .requires(source -> source.hasPermission(ADMIN_LEVEL))
                .executes(ctx -> list(ctx.getSource()))
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("info")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> info(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "id")))))
                .then(Commands.literal("create")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> create(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "id"), null, DEFAULT_COUNT))
                                .then(Commands.argument("character", StringArgumentType.greedyString())
                                        .executes(ctx -> create(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"),
                                                StringArgumentType.getString(ctx, "character"),
                                                DEFAULT_COUNT)))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> remove(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "id")))))
                .then(Commands.literal("character")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("character", StringArgumentType.greedyString())
                                        .executes(BotPresetCommand::setCharacter))))
                .then(Commands.literal("count")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("count",
                                                IntegerArgumentType.integer(1, BotPreset.MAX_COUNT))
                                        .executes(BotPresetCommand::setCount))))
                .then(Commands.literal("weight")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("weight",
                                                IntegerArgumentType.integer(1, BotPreset.MAX_WEIGHT))
                                        .executes(BotPresetCommand::setWeight))))
                .then(Commands.literal("difficulty")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("scale",
                                                DoubleArgumentType.doubleArg(
                                                        BotPreset.MIN_SCALE, BotPreset.MAX_SCALE))
                                        .executes(BotPresetCommand::setDifficulty))))
                .then(Commands.literal("name")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("display", StringArgumentType.greedyString())
                                        .executes(BotPresetCommand::setDisplayName))))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource())));
    }

    // ------------------------------------------------------------------ 子指令

    /** 列出全部预设 id（一条一行，带数量/权重/难度摘要）。 */
    private static int list(CommandSourceStack source) {
        source.sendSuccess(() -> header("msg.dn.botpreset.title"), false);
        if (BotPresetConfig.isEmpty()) {
            source.sendSuccess(() -> hint("msg.dn.botpreset.empty"), false);
        } else {
            for (BotPreset preset : BotPresetConfig.all()) {
                source.sendSuccess(() -> Component.literal("  " + summarize(preset))
                        .withStyle(ChatFormatting.GRAY), false);
            }
        }
        source.sendSuccess(() -> hint("msg.dn.botpreset.file",
                Component.literal(BotPresetConfig.path().toString())), false);
        if (!com.deltanexus.system.compat.dfs.DfsOperativeBridge.isLoaded()) {
            source.sendSuccess(() -> hint("msg.dn.botpreset.dfs_missing"), false);
        }
        return 1;
    }

    /** 打印单个预设的全部字段。 */
    private static int info(CommandSourceStack source, String rawId) {
        BotPreset preset = BotPresetConfig.get(rawId);
        if (preset == null) {
            source.sendFailure(Component.translatable("msg.dn.botpreset.not_found", rawId));
            return 0;
        }
        source.sendSuccess(() -> header("msg.dn.botpreset.info.title"), false);
        source.sendSuccess(() -> line("msg.dn.botpreset.info.id",
                Component.literal(preset.id())), false);
        source.sendSuccess(() -> line("msg.dn.botpreset.info.display_name",
                Component.literal(preset.displayName())), false);
        source.sendSuccess(() -> line("msg.dn.botpreset.info.character",
                Component.literal(preset.characterId().isBlank()
                        ? "(DFS 自选)" : preset.characterId())), false);
        source.sendSuccess(() -> line("msg.dn.botpreset.info.count",
                Component.literal(Integer.toString(preset.count()))), false);
        source.sendSuccess(() -> line("msg.dn.botpreset.info.weight",
                Component.literal(Integer.toString(preset.weight()))), false);
        source.sendSuccess(() -> line("msg.dn.botpreset.info.difficulty",
                Component.literal(String.format("%.2f", preset.difficultyScale()))), false);
        return 1;
    }

    /**
     * 新建一个预设。
     *
     * <p>已存在同 id 时<b>不覆盖</b>：管理员手滑重敲一遍 create 不该把调好的权重冲掉。
     * 想改就用 {@code count}/{@code weight}/... 这些单项子命令。</p>
     */
    private static int create(CommandSourceStack source, String rawId,
                              @Nullable String character, int count) {
        String id = BotPreset.normalizeId(rawId);
        if (id.isEmpty()) {
            source.sendFailure(Component.translatable("msg.dn.botpreset.invalid_id", rawId));
            return 0;
        }
        if (BotPresetConfig.get(id) != null) {
            source.sendFailure(Component.translatable("msg.dn.botpreset.exists", id));
            return 0;
        }
        String characterId = character == null ? "" : character.trim();
        if (!characterId.isEmpty()) {
            String resolved = com.deltanexus.system.compat.dfs.DfsOperativeBridge
                    .resolveCharacterId(characterId);
            if (resolved == null) {
                source.sendFailure(Component.translatable("msg.dn.botpreset.bad_character",
                        characterId));
                return 0;
            }
            characterId = resolved;
        }
        BotPreset preset = new BotPreset(id, id, characterId, count, 10, 1.0D, java.util.Map.of());
        if (!BotPresetConfig.put(preset)) {
            source.sendFailure(Component.translatable("msg.dn.botpreset.save_fail", id));
            return 0;
        }
        String createdId = id;
        source.sendSuccess(() -> Component.translatable("msg.dn.botpreset.created", createdId)
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int remove(CommandSourceStack source, String rawId) {
        String id = BotPreset.normalizeId(rawId);
        if (!BotPresetConfig.remove(id)) {
            source.sendFailure(Component.translatable("msg.dn.botpreset.not_found", rawId));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.botpreset.removed", id)
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int setCharacter(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = BotPreset.normalizeId(StringArgumentType.getString(ctx, "id"));
        String raw = StringArgumentType.getString(ctx, "character").trim();
        BotPreset preset = BotPresetConfig.get(id);
        if (preset == null) {
            source.sendFailure(Component.translatable("msg.dn.botpreset.not_found", id));
            return 0;
        }
        String characterId = "";
        if (!raw.isEmpty() && !"-".equals(raw)) {
            String resolved = com.deltanexus.system.compat.dfs.DfsOperativeBridge
                    .resolveCharacterId(raw);
            if (resolved == null) {
                source.sendFailure(Component.translatable("msg.dn.botpreset.bad_character", raw));
                return 0;
            }
            characterId = resolved;
        }
        return save(source, preset.withCharacter(characterId), "msg.dn.botpreset.character_set",
                Component.literal(characterId.isEmpty() ? "(DFS 自选)" : characterId));
    }

    private static int setCount(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = BotPreset.normalizeId(StringArgumentType.getString(ctx, "id"));
        int count = IntegerArgumentType.getInteger(ctx, "count");
        BotPreset preset = BotPresetConfig.get(id);
        if (preset == null) {
            source.sendFailure(Component.translatable("msg.dn.botpreset.not_found", id));
            return 0;
        }
        return save(source, preset.withCount(count), "msg.dn.botpreset.count_set",
                Component.literal(Integer.toString(count)));
    }

    private static int setWeight(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = BotPreset.normalizeId(StringArgumentType.getString(ctx, "id"));
        int weight = IntegerArgumentType.getInteger(ctx, "weight");
        BotPreset preset = BotPresetConfig.get(id);
        if (preset == null) {
            source.sendFailure(Component.translatable("msg.dn.botpreset.not_found", id));
            return 0;
        }
        return save(source, preset.withWeight(weight), "msg.dn.botpreset.weight_set",
                Component.literal(Integer.toString(weight)));
    }

    private static int setDifficulty(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = BotPreset.normalizeId(StringArgumentType.getString(ctx, "id"));
        double scale = DoubleArgumentType.getDouble(ctx, "scale");
        BotPreset preset = BotPresetConfig.get(id);
        if (preset == null) {
            source.sendFailure(Component.translatable("msg.dn.botpreset.not_found", id));
            return 0;
        }
        return save(source, preset.withDifficultyScale(scale), "msg.dn.botpreset.difficulty_set",
                Component.literal(String.format("%.2f", BotPreset.clampScale(scale))));
    }

    private static int setDisplayName(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = BotPreset.normalizeId(StringArgumentType.getString(ctx, "id"));
        String display = StringArgumentType.getString(ctx, "display").trim();
        BotPreset preset = BotPresetConfig.get(id);
        if (preset == null) {
            source.sendFailure(Component.translatable("msg.dn.botpreset.not_found", id));
            return 0;
        }
        return save(source, preset.withDisplayName(display), "msg.dn.botpreset.name_set",
                Component.literal(display));
    }

    private static int help(CommandSourceStack source) {
        source.sendSuccess(() -> header("msg.dn.botpreset.help.title"), false);
        for (String key : List.of("list", "info", "create", "remove", "character",
                "count", "weight", "difficulty", "name")) {
            source.sendSuccess(() -> hint("msg.dn.botpreset.help." + key), false);
        }
        return 1;
    }

    // ------------------------------------------------------------------ 内部工具

    /**
     * 统一的「存盘 + 回执」。
     *
     * @param source  指令来源
     * @param updated 改好的预设（{@code null} 视为失败）
     * @param key     回执语言键（只带一个 {@code %s}，值是 {@code value}）
     * @param value   回执里显示的值
     */
    private static int save(CommandSourceStack source, @Nullable BotPreset updated,
                            String key, Component value) {
        if (updated == null || !BotPresetConfig.put(updated)) {
            source.sendFailure(Component.translatable("msg.dn.botpreset.save_fail", "?"));
            return 0;
        }
        ServerPlayer player = source.getPlayer();
        if (player != null) {
            ServerFeedback.hotbar(player, key, value);
        }
        source.sendSuccess(() -> Component.translatable(key, value)
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    /** @return {@code id（干员/数量×权重/难度）} 这样的一行摘要 */
    private static String summarize(BotPreset preset) {
        String character = preset.characterId().isBlank() ? "DFS 自选" : preset.characterId();
        return preset.id()
                + " · " + character
                + " · " + preset.count() + " 只"
                + " · 权重 " + preset.weight()
                + " · 难度 ×" + String.format("%.2f", preset.difficultyScale());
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

    private static Component hint(String key, Component value) {
        return Component.translatable(key, value).withStyle(ChatFormatting.DARK_GRAY);
    }
}
