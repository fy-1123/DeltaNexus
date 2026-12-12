package com.deltanexus.system.server;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchDefinition;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.worldrule.WorldRuleCommand;
import com.deltanexus.system.match.worldrule.WorldSystem;
import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.SpawnStrategy;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Optional;

/**
 * 搜打撤（raid）管理命令（0.6.0Beta W2-A；W12 拆系统后改为 {@code /dn raid ...} 根节点）。
 *
 * <p>由 Lead 以 {@code .then(MatchCommand.raidNode())} 挂到 {@code /dn} 指令树下，
 * 形成 {@code /dn raid ...}。本类<b>不自行注册</b>指令树之外的东西。</p>
 *
 * <p><b>W12 变化</b>：原先的 {@code /dn administer match raid ...}（及更早的
 * {@code /dn admin}）整体删除，raid 升级为独立根节点；撤离点管理也并进本节点
 * （{@code /dn raid extract ...}，节点实现仍在 {@link ExtractCommand}）。</p>
 *
 * <p>命令（管理子命令要求权限等级 2，即 OP2；根节点与「无参开大厅」由客户端负责）：</p>
 * <pre>
 * /dn raid list
 * /dn raid info &lt;id&gt; | create &lt;id&gt; | delete &lt;id&gt;
 * /dn raid start &lt;id&gt; | stop &lt;id&gt; | reset &lt;id&gt;
 * /dn raid kick &lt;id&gt; &lt;player&gt; | forcejoin &lt;id&gt; &lt;player&gt;
 * /dn raid edit &lt;id&gt; &lt;field&gt; &lt;value&gt;
 * /dn raid extract [list|info|create|delete|enable|disable|pos|edit]
 * </pre>
 *
 * <p>所有反馈使用 {@code Component.translatable("msg.dn.match.admin.*")}，语言键清单见交付报告；
 * 本类不改语言文件。每次写操作追加留痕到 {@code logs/deltanexus/match/admin-<date>.log}，
 * 写日志失败只记服务端日志，不影响命令本身。</p>
 */
public final class MatchCommand {

    /** 管理命令所需权限等级（W12 起统一 OP2；OP 恒为 ≥2）。 */
    public static final int PERMISSION_LEVEL = 2;

    /** 管理子命令的权限谓词（挂在每个子命令上，根节点保持开放）。 */
    private static final java.util.function.Predicate<CommandSourceStack> ADMIN =
            s -> s.hasPermission(PERMISSION_LEVEL);

    private static final String LOG_DIR = "logs/deltanexus/match";
    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");

    private MatchCommand() {
    }

    // ------------------------------------------------------------------
    // 指令树
    // ------------------------------------------------------------------

    /**
     * 构建 {@code /dn raid} 根节点（由 Lead 挂到 {@code /dn} 下）。
     *
     * <p>根节点<b>不设权限、不挂 executes</b>：玩家侧的无参 {@code /dn raid} 由客户端
     * {@code ClientRaidCommand} 补上（打开搜打撤大厅），管理子命令各自 {@code .requires(ADMIN)}。
     * 这样一条 {@code /dn raid} 既能让普通玩家开界面，也能让 OP 管理定义。</p>
     *
     * @return 可直接 {@code .then(...)} 到既有指令树的节点
     */
    public static LiteralArgumentBuilder<CommandSourceStack> raidNode() {
        return Commands.literal("raid")
                // 只读查询：玩家也能用（与大厅同源；不加 requires 以免客户端同名节点被服务端覆盖后无权限）
                .then(Commands.literal("list").executes(MatchCommand::list))
                .then(Commands.literal("info").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(MatchCommand::info)))
                .then(Commands.literal("create").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(MatchCommand::create)))
                .then(Commands.literal("delete").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(MatchCommand::delete)))
                .then(Commands.literal("start").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(MatchCommand::start)))
                .then(Commands.literal("stop").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(MatchCommand::stop)))
                .then(Commands.literal("reset").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(MatchCommand::reset)))
                .then(Commands.literal("kick").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(MatchCommand::kick))))
                .then(Commands.literal("forcejoin").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(MatchCommand::forceJoin))))
                .then(Commands.literal("edit").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("field", StringArgumentType.word())
                                        .then(Commands.argument("value", StringArgumentType.greedyString())
                                                .executes(MatchCommand::edit)))))
                // B13-C（用户 m18615）：战局物理范围（源世界里那块已建好的地）的选区指令。
                // 两个角都选完才写盘；clear 清空；show 只读。
                .then(Commands.literal("bounds").requires(ADMIN)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.literal("pos1").executes(MatchCommand::boundsPos1))
                                .then(Commands.literal("pos2").executes(MatchCommand::boundsPos2))
                                .then(Commands.literal("clear").executes(MatchCommand::boundsClear))
                                .then(Commands.literal("show").executes(MatchCommand::boundsShow))))
                // W13（反馈 #2）：搜打撤世界规则独立入口，与爆破分开
                .then(WorldRuleCommand.worldNode(WorldSystem.RAID).requires(ADMIN))
                // W12：撤离点管理从独立的 /dn extract 根并进 /dn raid extract ...
                .then(ExtractCommand.extractNode().requires(ADMIN))
                // B3（§5 第 6/15 条）：战局内禁用权限的战局级覆盖 —— /dn raid perm <id> ...
                .then(MatchPermissionCommand.raidNode().requires(ADMIN));
    }

    // ------------------------------------------------------------------
    // 子命令
    // ------------------------------------------------------------------

    private static int list(CommandContext<CommandSourceStack> ctx) {
        // W12：这是只读查询（玩家也能用），因此不再做 OP 校验；写审计日志仍只记管理员的操作。
        CommandSourceStack source = ctx.getSource();
        Map<String, RaidDefinition> all = MatchRegistry.all();
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.list.header", all.size()), false);
        for (RaidDefinition definition : all.values()) {
            boolean running = MatchRegistry.isRunning(definition.id());
            source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.list.entry",
                    definition.id(),
                    definition.enabled(),
                    running,
                    definition.minPlayers(),
                    definition.maxPlayers()), false);
        }
        if (source.hasPermission(PERMISSION_LEVEL)) {
            log(source, "list", "count=" + all.size());
        }
        return 1;
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        if (!hasAdmin(ctx)) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        RaidDefinition definition = MatchRegistry.definition(id);
        if (definition == null) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.not_found", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.info.header", definition.id()), false);
        sendField(source, "display_name", definition.displayNameKey());
        sendField(source, "enabled", Boolean.toString(definition.enabled()));
        sendField(source, "dimension", definition.dimension());
        sendField(source, "players", definition.minPlayers() + "-" + definition.maxPlayers());
        sendField(source, "duration_seconds", Long.toString(definition.durationSeconds()));
        sendField(source, "invulnerable_seconds", Integer.toString(definition.invulnerableSeconds()));
        sendField(source, "spawns", Integer.toString(definition.spawns().size()));
        // B4（§5 第 13/24 条）：出生点策略。id 保持英文（要写进配置文件），标签走 lang 键。
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.info.field.value",
                "spawn_strategy",
                definition.spawnStrategy().id(),
                spawnStrategyLabel(definition.spawnStrategy())), false);
        sendField(source, "extract_points", Integer.toString(definition.extractPoints().size()));
        sendField(source, "access_value", definition.minValue() + "-" + definition.maxValue());
        sendField(source, "team",
                definition.team().minTeams() + "-" + definition.team().maxTeams()
                        + "/" + definition.team().minSize() + "-" + definition.team().maxSize());
        sendField(source, "running", Boolean.toString(MatchRegistry.isRunning(definition.id())));
        log(source, "info", "id=" + definition.id());
        return 1;
    }

    private static int create(CommandContext<CommandSourceStack> ctx) {
        if (!hasAdmin(ctx)) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        RaidDefinition existing = MatchRegistry.definition(id);
        if (existing != null) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.create.exists", id));
            return 0;
        }
        if (!MatchRegistry.create(id, MatchType.RAID)) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.create.fail", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.create.ok", id), false);
        log(source, "create", "id=" + id);
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> ctx) {
        if (!hasAdmin(ctx)) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        if (!MatchRegistry.delete(id)) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.delete.fail", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.delete.ok", id), false);
        log(source, "delete", "id=" + id);
        return 1;
    }

    private static int start(CommandContext<CommandSourceStack> ctx) {
        if (!hasAdmin(ctx)) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        if (!MatchRegistry.start(id, System.currentTimeMillis())) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.start.fail", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.start.ok", id), false);
        log(source, "start", "id=" + id);
        return 1;
    }

    private static int stop(CommandContext<CommandSourceStack> ctx) {
        if (!hasAdmin(ctx)) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        if (!MatchRegistry.stop(id, System.currentTimeMillis())) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.stop.fail", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.stop.ok", id), false);
        log(source, "stop", "id=" + id);
        return 1;
    }

    private static int reset(CommandContext<CommandSourceStack> ctx) {
        if (!hasAdmin(ctx)) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        if (!MatchRegistry.reset(id)) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.reset.fail", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.reset.ok", id), false);
        log(source, "reset", "id=" + id);
        return 1;
    }

    private static int kick(CommandContext<CommandSourceStack> ctx) {
        if (!hasAdmin(ctx)) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        ServerPlayer target;
        try {
            target = EntityArgument.getPlayer(ctx, "player");
        } catch (Exception e) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.player_not_found", id));
            return 0;
        }
        Optional<MatchInstance> instance = MatchManager.byId(id);
        if (instance.isEmpty() || !instance.get().leave(target.getUUID())) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.kick.fail",
                    target.getGameProfile().getName(), id));
            return 0;
        }
        String playerName = target.getGameProfile().getName();
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.kick.ok", playerName, id), false);
        log(source, "kick", "id=" + id + " player=" + playerName);
        return 1;
    }

    private static int forceJoin(CommandContext<CommandSourceStack> ctx) {
        if (!hasAdmin(ctx)) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        ServerPlayer target;
        try {
            target = EntityArgument.getPlayer(ctx, "player");
        } catch (Exception e) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.player_not_found", id));
            return 0;
        }
        String playerName = target.getGameProfile().getName();
        Optional<MatchInstance> instance = MatchManager.byId(id);
        if (instance.isEmpty() || !instance.get().join(target.getUUID(), System.currentTimeMillis())) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.forcejoin.fail", playerName, id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.forcejoin.ok", playerName, id), false);
        log(source, "forcejoin", "id=" + id + " player=" + playerName);
        return 1;
    }

    private static int edit(CommandContext<CommandSourceStack> ctx) {
        if (!hasAdmin(ctx)) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        String field = StringArgumentType.getString(ctx, "field");
        String value = StringArgumentType.getString(ctx, "value");
        RaidDefinition definition = MatchRegistry.definition(id);
        if (definition == null) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.not_found", id));
            return 0;
        }
        JsonObject json = definition.toJson();
        if (!applyEdit(json, field, value)) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.edit.invalid", field, value));
            return 0;
        }
        RaidDefinition updated = RaidDefinition.fromJson(json, definition.id());
        if (updated == null || !MatchRegistry.save(updated)) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.edit.fail", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.edit.ok", id, field, value), false);
        log(source, "edit", "id=" + id + " field=" + field + " value=" + value);
        return 1;
    }

    // ------------------------------------------------------------------
    // 战局范围（B13-C，用户 m18615）
    // ------------------------------------------------------------------

    /**
     * 选区过程中暂存的第一角（键 = 玩家 UUID + 战局 id）。
     *
     * <p>只存在内存里、不进存档：管理员改一半掉线就作废，比把半个范围写进
     * {@code raids/<id>.json} 安全得多。</p>
     */
    private static final Map<String, int[]> PENDING_CORNER = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * {@code /dn raid bounds <id> pos1} —— 把玩家当前所在方块记成第一个角。
     *
     * <p>用 {@code blockPosition()} 而不是精确坐标：范围是方块级的长方体，
     * 带小数点的角写进配置只会让管理员以后看不懂。</p>
     */
    private static int boundsPos1(CommandContext<CommandSourceStack> ctx) {
        if (!hasAdmin(ctx)) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        if (MatchRegistry.definition(id) == null) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.not_found", id));
            return 0;
        }
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.bounds.need_player"));
            return 0;
        }
        var pos = player.blockPosition();
        PENDING_CORNER.put(cornerKey(player, id), new int[]{pos.getX(), pos.getY(), pos.getZ()});
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.bounds.pos1",
                id, pos.getX(), pos.getY(), pos.getZ()), false);
        log(source, "bounds-pos1", "id=" + id + " at=" + pos.getX() + "," + pos.getY() + "," + pos.getZ());
        return 1;
    }

    /**
     * {@code /dn raid bounds <id> pos2} —— 记第二个角，两个角齐了就写盘。
     *
     * <p>写盘走 {@link MatchRegistry#save(MatchDefinition)}，与 {@code /dn raid edit}
     * 同一条路（先 {@code toJson} 再整体重解析），所以范围写进去之后立刻生效。</p>
     */
    private static int boundsPos2(CommandContext<CommandSourceStack> ctx) {
        if (!hasAdmin(ctx)) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        RaidDefinition definition = MatchRegistry.definition(id);
        if (definition == null) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.not_found", id));
            return 0;
        }
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.bounds.need_player"));
            return 0;
        }
        String key = cornerKey(player, id);
        int[] first = PENDING_CORNER.remove(key);
        if (first == null) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.bounds.need_pos1", id));
            return 0;
        }
        var pos = player.blockPosition();
        MatchDefinition.Bounds bounds = new MatchDefinition.Bounds(
                first[0], first[1], first[2], pos.getX(), pos.getY(), pos.getZ());
        if (bounds.volume() > MatchDefinition.Bounds.MAX_VOLUME) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.bounds.too_big",
                    bounds.volume(), MatchDefinition.Bounds.MAX_VOLUME));
            return 0;
        }
        JsonObject json = definition.toJson();
        json.add("bounds", bounds.toJson());
        RaidDefinition updated = RaidDefinition.fromJson(json, definition.id());
        if (updated == null || !MatchRegistry.save(updated)) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.edit.fail", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.bounds.ok",
                id, bounds.sizeX(), bounds.sizeY(), bounds.sizeZ(), bounds.volume()), false);
        log(source, "bounds-pos2", "id=" + id + " size=" + bounds.sizeX() + "x" + bounds.sizeY()
                + "x" + bounds.sizeZ());
        return 1;
    }

    /**
     * {@code /dn raid bounds <id> clear} —— 清掉范围（多实例就放不进空维度了）。
     */
    private static int boundsClear(CommandContext<CommandSourceStack> ctx) {
        if (!hasAdmin(ctx)) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        RaidDefinition definition = MatchRegistry.definition(id);
        if (definition == null) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.not_found", id));
            return 0;
        }
        JsonObject json = definition.toJson();
        json.remove("bounds");
        RaidDefinition updated = RaidDefinition.fromJson(json, definition.id());
        if (updated == null || !MatchRegistry.save(updated)) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.edit.fail", id));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.bounds.clear", id), false);
        log(source, "bounds-clear", "id=" + id);
        return 1;
    }

    /**
     * {@code /dn raid bounds <id> show} —— 只读显示当前范围。
     */
    private static int boundsShow(CommandContext<CommandSourceStack> ctx) {
        if (!hasAdmin(ctx)) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        RaidDefinition definition = MatchRegistry.definition(id);
        if (definition == null) {
            source.sendFailure(Component.translatable("msg.dn.match.admin.raid.not_found", id));
            return 0;
        }
        MatchDefinition.Bounds bounds = definition.bounds();
        if (bounds == null) {
            source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.bounds.none", id), false);
            return 1;
        }
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.bounds.show",
                id,
                bounds.minX() + ", " + bounds.minY() + ", " + bounds.minZ(),
                bounds.maxX() + ", " + bounds.maxY() + ", " + bounds.maxZ(),
                bounds.sizeX(), bounds.sizeY(), bounds.sizeZ(), bounds.volume()), false);
        return 1;
    }

    /**
     * @return 选区暂存键（玩家 UUID + 战局 id，同一个管理员可以同时改多个战局）
     */
    private static String cornerKey(ServerPlayer player, String matchId) {
        return player.getUUID() + "|" + matchId.trim();
    }

    // ------------------------------------------------------------------
    // 字段编辑（field 与 §2.3 JSON 路径一一对应，支持点号子对象）
    // ------------------------------------------------------------------

    /**
     * 把 {@code value} 写入 {@code json} 的 {@code field} 路径（点号分隔嵌套对象）。
     * <p>支持字段：display_name/enabled/dimension/spawn_strategy/duration_seconds/invulnerable_seconds/
     * access_value.min、access_value.max、team.xx、mid_join.xx、death_rejoin.xx、multi_open.xx、inventory.xx。</p>
     *
     * @return 是否写入成功（字段未知或数值非法返回 false）
     */
    static boolean applyEdit(JsonObject json, String field, String value) {
        if (json == null || field == null || value == null || field.isBlank()) {
            return false;
        }
        String[] parts = field.split("\\.");
        JsonObject target = json;
        for (int i = 0; i < parts.length - 1; i++) {
            JsonElement element = target.get(parts[i]);
            if (element == null || !element.isJsonObject()) {
                return false;
            }
            target = element.getAsJsonObject();
        }
        String key = parts[parts.length - 1];
        try {
            switch (key) {
                case "display_name", "dimension" -> target.addProperty(key, value.trim());
                // B4（§5 第 13/24 条）：出生点策略。只接受三种已知 id（含别名），
                // 写回时统一成规范 id——这样配置文件里不会留下 "ORDER" 这种能读但难认的写法。
                case "spawn_strategy" -> {
                    SpawnStrategy strategy = SpawnStrategy.byId(value);
                    if (strategy == null) {
                        return false;
                    }
                    target.addProperty(key, strategy.id());
                }
                case "enabled", "snapshot_on_join", "keep_on_death", "loot_to_warehouse",
                        "bot_fill_enabled" ->
                        target.addProperty(key, parseBoolean(value));
                // B14-B（用户 m21880）：人机预设池。值用逗号分隔的预设 id，写回成 JSON 数组。
                // 空串 = 清空池子（等价于关掉填充，但开关本身不动，方便临时换池）。
                case "bot_pool" -> {
                    com.google.gson.JsonArray pool = new com.google.gson.JsonArray();
                    for (String piece : value.split(",")) {
                        String presetId = com.deltanexus.system.match.bot.BotPreset.normalizeId(piece);
                        if (!presetId.isEmpty()) {
                            pool.add(presetId);
                        }
                    }
                    target.add(key, pool);
                }
                case "duration_seconds", "invulnerable_seconds", "deadline_second", "max_times",
                        "max_concurrent", "queue_min_wait_seconds", "min_teams", "max_teams",
                        "min_size", "max_size", "min", "max", "weight" ->
                        target.addProperty(key, Long.parseLong(value.trim()));
                default -> {
                    return false;
                }
            }
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean parseBoolean(String value) {
        String normalized = value.trim().toLowerCase();
        if ("true".equals(normalized) || "1".equals(normalized)) {
            return true;
        }
        if ("false".equals(normalized) || "0".equals(normalized)) {
            return false;
        }
        throw new NumberFormatException("not a boolean: " + value);
    }

    // ------------------------------------------------------------------
    // 权限 / 反馈 / 留痕
    // ------------------------------------------------------------------

    private static boolean hasAdmin(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (source.hasPermission(PERMISSION_LEVEL)) {
            return true;
        }
        source.sendFailure(Component.translatable("msg.dn.match.admin.no_permission"));
        return false;
    }

    private static void sendField(CommandSourceStack source, String field, String value) {
        source.sendSuccess(() -> Component.translatable("msg.dn.match.admin.raid.info.field", field, value), false);
    }

    /**
     * @return 出生点策略的可读标签（{@code /dn raid info} 用；走 lang 键，未知值回落 id 本身）
     */
    private static Component spawnStrategyLabel(SpawnStrategy strategy) {
        if (strategy == null) {
            strategy = SpawnStrategy.DEFAULT;
        }
        return Component.translatable("msg.dn.match.spawn_strategy." + strategy.id());
    }

    /**
     * 追加一条管理操作留痕到 {@code logs/deltanexus/match/admin-<date>.log}。
     * <p>每行格式：{@code MM-dd HH:mm:ss <操作者> <动作> <参数>}；写盘失败只记服务端日志。</p>
     */
    static void log(CommandSourceStack source, String action, String detail) {
        try {
            Path dir = FMLPaths.GAMEDIR.get().resolve(LOG_DIR);
            Files.createDirectories(dir);
            Path file = dir.resolve("admin-" + LocalDate.now() + ".log");
            String line = LocalDateTime.now().format(LOG_TIME)
                    + ' ' + operatorName(source)
                    + ' ' + action
                    + ' ' + detail;
            try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                writer.write(line);
                writer.newLine();
            }
        } catch (IOException | RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 摸金管理命令留痕失败：{}", e.toString());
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
