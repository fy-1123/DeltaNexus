package com.deltanexus.system.server;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.worldrule.WorldRuleCommand;
import com.deltanexus.system.match.worldrule.WorldSystem;
import com.deltanexus.system.match.bomb.BombCatalog;
import com.deltanexus.system.match.bomb.BombDefinition;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * 爆破战局管理指令 {@code /dn bomb ...}（0.6.0Beta W4-A）。
 *
 * <p>只管定义层：列出/查看/新建/删除/启停/改字段。对局内的操作（加入、买枪、下包）走
 * W4-B 的协议与实例逻辑，不在这里。</p>
 *
 * <p><b>权限</b>（W12 拆系统后改动）：{@code /dn bomb} 现在是<b>根节点</b>，玩家侧的无参
 * {@code /dn bomb} 由客户端补 {@code executes} 打开爆破大厅，所以根上<b>不能</b>加
 * {@code .requires(...)}（否则非 OP 打不开大厅）。因此权限收敛到每个管理子命令：
 * 统一 {@code .requires(ADMIN)}，即 {@code hasPermission}{@code (2)}（OP2）。</p>
 *
 * <p><b>编辑</b>：{@code edit <id> <字段> <值>} 只改 {@link BombCatalog} 装载的那份 JSON 的
 * 可编辑字段，改完用 {@link BombDefinition#fromJson(JsonObject, String)} 重新解析校验，
 * 非法值拒绝写盘；成功则经 {@link BombCatalog#save(BombDefinition)} 落盘并刷新内存表。</p>
 *
 * <p><b>留痕</b>：每次管理操作追加到 {@code logs/deltanexus/match/admin-<date>.log}
 * （与 {@code MatchCommand} 同一目录、同一行格式）。</p>
 */
public final class BombCommand {

    /** 指令根名（{@code /dn bomb}）。 */
    public static final String ROOT = "bomb";

    /** 管理子命令所需权限等级（W12 起统一 OP2）。 */
    public static final int PERMISSION_LEVEL = 2;

    /** 管理子命令的权限谓词（挂在每个子命令上，根节点保持开放）。 */
    private static final java.util.function.Predicate<CommandSourceStack> ADMIN =
            s -> s.hasPermission(PERMISSION_LEVEL);

    /** 语言键前缀。 */
    private static final String LANG = "msg.dn.bomb.admin.";

    private static final String LOG_DIR = "logs/deltanexus/match";

    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");

    private BombCommand() {
    }

    /**
     * @return {@code /dn bomb} 根节点：管理子命令各自 {@code .requires(ADMIN)}（OP2），
     *         根节点本身不设权限，好让客户端补上「无参开大厅」的 {@code executes}
     */
    public static LiteralArgumentBuilder<CommandSourceStack> bombNode() {
        return Commands.literal(ROOT)
                // 只读查询：玩家也能用（不加 requires，避免客户端同名节点被服务端覆盖后无权限）
                .then(Commands.literal("list")
                        .executes(BombCommand::list))
                .then(Commands.literal("info").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(BombCommand::info)))
                .then(Commands.literal("create").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(BombCommand::create)))
                .then(Commands.literal("delete").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(BombCommand::delete)))
                .then(Commands.literal("enable").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> setEnabled(ctx, true))))
                .then(Commands.literal("disable").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> setEnabled(ctx, false))))
                .then(Commands.literal("start").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(BombCommand::start)))
                .then(Commands.literal("stop").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(BombCommand::stop)))
                .then(Commands.literal("reset").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(BombCommand::reset)))
                .then(Commands.literal("edit").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("field", StringArgumentType.word())
                                        .then(Commands.argument("value", StringArgumentType.greedyString())
                                                .executes(BombCommand::edit)))))
                // W13（反馈 #2）：爆破世界规则独立入口，与搜打撤分开
                .then(WorldRuleCommand.worldNode(WorldSystem.BOMB).requires(ADMIN));
    }

    // ------------------------------------------------------------------
    // 只读子命令
    // ------------------------------------------------------------------

    private static int list(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        Map<String, BombDefinition> all = BombCatalog.all();
        if (all.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(LANG + "list.empty"), false);
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(LANG + "list.header", all.size()), false);
        for (BombDefinition definition : all.values()) {
            source.sendSuccess(() -> Component.translatable(LANG + "list.entry",
                    definition.id(),
                    definition.dimension(),
                    String.valueOf(definition.enabled()),
                    definition.rounds().maxRounds(),
                    definition.rounds().winScore()), false);
        }
        return 1;
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        BombDefinition definition = BombCatalog.definition(id);
        if (definition == null) {
            source.sendFailure(Component.translatable(LANG + "not_found", id));
            return 0;
        }
        sendField(source, "id", definition.id());
        sendField(source, "display_name", definition.displayNameKey());
        sendField(source, "dimension", definition.dimension());
        sendField(source, "enabled", String.valueOf(definition.enabled()));
        sendField(source, "duration_seconds", String.valueOf(definition.durationSeconds()));
        sendField(source, "queue_min_wait_seconds", String.valueOf(definition.queueMinWaitSeconds()));
        sendField(source, "prep_seconds", String.valueOf(definition.prepSeconds()));
        sendField(source, "extra_buy_seconds", String.valueOf(definition.extraBuySeconds()));
        sendField(source, "round_seconds", String.valueOf(definition.roundSeconds()));
        sendField(source, "plant_seconds", String.valueOf(definition.plantSeconds()));
        sendField(source, "defuse_seconds", String.valueOf(definition.defuseSeconds()));
        sendField(source, "defuse_pliers_seconds", String.valueOf(definition.defusePliersSeconds()));
        sendField(source, "c4_fuse_seconds", String.valueOf(definition.c4FuseSeconds()));
        sendField(source, "rounds", definition.rounds().maxRounds() + "/" + definition.rounds().winScore());
        sendField(source, "economy", String.join("/",
                String.valueOf(definition.economy().startMoney()),
                String.valueOf(definition.economy().roundBase()),
                String.valueOf(definition.economy().plantReward()),
                String.valueOf(definition.economy().defuseReward()),
                String.valueOf(definition.economy().killReward()),
                String.valueOf(definition.economy().teamWipeReward())));
        sendField(source, "attacker_spawns", String.valueOf(definition.attacker().spawns().size()));
        sendField(source, "defender_spawns", String.valueOf(definition.defender().spawns().size()));
        sendField(source, "buy_zone", definition.attacker().buyZone().toJson().toString());
        sendField(source, "plant_points", String.join(",", definition.plantPointGroups()));
        sendField(source, "shop", String.valueOf(definition.shop().enabled())
                + "/" + definition.shop().entries().size());
        sendField(source, "hooks", String.join(",", definition.hooks().onRoundStart()));
        return 1;
    }

    // ------------------------------------------------------------------
    // 写子命令
    // ------------------------------------------------------------------

    private static int create(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        if (BombCatalog.definition(id) != null) {
            source.sendFailure(Component.translatable(LANG + "create.exists", id));
            return 0;
        }
        if (!BombCatalog.create(id)) {
            source.sendFailure(Component.translatable(LANG + "create.fail", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(LANG + "create.ok", id), true);
        log(source, "create", id);
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        if (!BombCatalog.delete(id)) {
            source.sendFailure(Component.translatable(LANG + "delete.fail", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(LANG + "delete.ok", id), true);
        log(source, "delete", id);
        return 1;
    }

    private static int setEnabled(CommandContext<CommandSourceStack> ctx, boolean value) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        BombDefinition definition = BombCatalog.definition(id);
        if (definition == null) {
            source.sendFailure(Component.translatable(LANG + "not_found", id));
            return 0;
        }
        JsonObject json = definition.toJson();
        json.addProperty("enabled", value);
        BombDefinition updated = BombDefinition.fromJson(json, definition.id());
        if (updated == null || !BombCatalog.save(updated)) {
            source.sendFailure(Component.translatable(LANG + "save.fail", id));
            return 0;
        }
        String key = value ? "enable.ok" : "disable.ok";
        source.sendSuccess(() -> Component.translatable(LANG + key, id), true);
        log(source, value ? "enable" : "disable", id);
        return 1;
    }

    private static int start(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        if (!BombCatalog.start(id, System.currentTimeMillis())) {
            source.sendFailure(Component.translatable(LANG + "start.fail", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(LANG + "start.ok", id), true);
        log(source, "start", id);
        return 1;
    }

    private static int stop(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        long now = System.currentTimeMillis();
        if (!BombCatalog.stop(id, now)) {
            source.sendFailure(Component.translatable(LANG + "stop.fail", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(LANG + "stop.ok", id), true);
        log(source, "stop", id);
        return 1;
    }

    private static int reset(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        if (!BombCatalog.reset(id)) {
            source.sendFailure(Component.translatable(LANG + "reset.fail", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(LANG + "reset.ok", id), true);
        log(source, "reset", id);
        return 1;
    }

    private static int edit(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        String field = StringArgumentType.getString(ctx, "field");
        String value = StringArgumentType.getString(ctx, "value");
        BombDefinition definition = BombCatalog.definition(id);
        if (definition == null) {
            source.sendFailure(Component.translatable(LANG + "not_found", id));
            return 0;
        }
        JsonObject json = definition.toJson();
        if (!applyEdit(json, field, value)) {
            source.sendFailure(Component.translatable(LANG + "edit.invalid", id, field, value));
            return 0;
        }
        BombDefinition updated = BombDefinition.fromJson(json, definition.id());
        if (updated == null || !BombCatalog.save(updated)) {
            source.sendFailure(Component.translatable(LANG + "edit.fail", id, field, value));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(LANG + "edit.ok", id, field, value), true);
        log(source, "edit", id + " " + field + "=" + value);
        return 1;
    }

    // ------------------------------------------------------------------
    // 字段编辑（只接受白名单字段，类型不符拒绝）
    // ------------------------------------------------------------------

    /**
     * 把 {@code field=value} 写进定义 JSON。
     *
     * <p>白名单字段：display_name / enabled / dimension / queue_min_wait_seconds / prep_seconds /
     * extra_buy_seconds / round_seconds / plant_seconds / defuse_seconds / defuse_pliers_seconds /
     * c4_fuse_seconds / rounds.max_rounds / rounds.win_score / economy.* / shop.enabled。
     * 其余字段、非数字、非布尔一律返回 false（不写盘）。</p>
     *
     * @param json  定义 JSON（会被就地修改）
     * @param field 字段路径（支持 {@code a.b} 两段）
     * @param value 新值文本
     * @return 是否成功写入
     */
    static boolean applyEdit(JsonObject json, String field, String value) {
        if (json == null || field == null || value == null) {
            return false;
        }
        String path = field.trim();
        String text = value.trim();
        try {
            switch (path) {
                case "display_name":
                    json.addProperty("display_name", text);
                    return true;
                case "dimension":
                    json.addProperty("dimension", text);
                    return true;
                case "enabled":
                    json.addProperty("enabled", parseBoolean(text));
                    return true;
                case "queue_min_wait_seconds":
                    json.addProperty("queue_min_wait_seconds", nonNegative(text));
                    return true;
                case "prep_seconds":
                    json.addProperty("prep_seconds", nonNegative(text));
                    return true;
                case "extra_buy_seconds":
                    json.addProperty("extra_buy_seconds", nonNegative(text));
                    return true;
                case "round_seconds":
                    json.addProperty("round_seconds", positive(text));
                    return true;
                case "c4_fuse_seconds":
                    json.addProperty("c4_fuse_seconds", positive(text));
                    return true;
                case "plant_seconds":
                    json.addProperty("plant_seconds", nonNegative(text));
                    return true;
                case "defuse_seconds":
                    json.addProperty("defuse_seconds", nonNegative(text));
                    return true;
                case "defuse_pliers_seconds":
                    json.addProperty("defuse_pliers_seconds", nonNegative(text));
                    return true;
                case "rounds.max_rounds":
                    child(json, "rounds").addProperty("max_rounds", positive(text));
                    return true;
                case "rounds.win_score":
                    child(json, "rounds").addProperty("win_score", positive(text));
                    return true;
                case "economy.start_money":
                    child(json, "economy").addProperty("start_money", nonNegative(text));
                    return true;
                case "economy.round_base":
                    child(json, "economy").addProperty("round_base", nonNegative(text));
                    return true;
                case "economy.plant_reward":
                    child(json, "economy").addProperty("plant_reward", nonNegative(text));
                    return true;
                case "economy.defuse_reward":
                    child(json, "economy").addProperty("defuse_reward", nonNegative(text));
                    return true;
                case "economy.kill_reward":
                    child(json, "economy").addProperty("kill_reward", nonNegative(text));
                    return true;
                case "economy.team_wipe_reward":
                    child(json, "economy").addProperty("team_wipe_reward", nonNegative(text));
                    return true;
                case "shop.enabled":
                    child(json, "shop").addProperty("enabled", parseBoolean(text));
                    return true;
                default:
                    return false;
            }
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static JsonObject child(JsonObject root, String key) {
        JsonElement element = root.get(key);
        if (element != null && element.isJsonObject()) {
            return element.getAsJsonObject();
        }
        JsonObject created = new JsonObject();
        root.add(key, created);
        return created;
    }

    private static boolean parseBoolean(String text) {
        String value = text.trim();
        if ("true".equalsIgnoreCase(value) || "1".equals(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value) || "0".equals(value)) {
            return false;
        }
        throw new NumberFormatException("不是布尔值：" + value);
    }

    private static int nonNegative(String text) {
        return Math.max(0, Integer.parseInt(text.trim()));
    }

    private static int positive(String text) {
        return Math.max(1, Integer.parseInt(text.trim()));
    }

    // ------------------------------------------------------------------
    // 回显 / 留痕
    // ------------------------------------------------------------------

    private static void sendField(CommandSourceStack source, String field, String value) {
        source.sendSuccess(() -> Component.translatable(LANG + "info.field", field, value), false);
    }

    /**
     * 追加一条管理操作留痕（沿用 {@code MatchCommand} 的格式：时间 操作者 动作 详情）。
     *
     * @param source 命令来源
     * @param action 动作名
     * @param detail 详情
     */
    static void log(CommandSourceStack source, String action, String detail) {
        try {
            Path dir = FMLPaths.GAMEDIR.get().resolve(LOG_DIR);
            Files.createDirectories(dir);
            Path file = dir.resolve("admin-" + LocalDate.now() + ".log");
            String line = LocalDateTime.now().format(LOG_TIME) + ' '
                    + operatorName(source) + ' ' + action + ' ' + detail;
            Files.writeString(file, line + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 爆破管理命令留痕失败：{}", e.toString());
        }
    }

    private static String operatorName(CommandSourceStack source) {
        if (source != null && source.getEntity() instanceof ServerPlayer player) {
            String name = player.getGameProfile().getName();
            if (name != null && !name.isBlank()) {
                return name;
            }
        }
        return "console";
    }
}
