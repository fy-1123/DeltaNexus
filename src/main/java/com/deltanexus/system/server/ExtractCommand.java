package com.deltanexus.system.server;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.extract.ExtractConfig;
import com.deltanexus.system.extract.ExtractPoint;
import com.deltanexus.system.extract.ExtractRequirement;
import com.deltanexus.system.extract.ExtractSettlementMode;
import com.deltanexus.system.extract.ExtractShape;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 撤离点管理命令 {@code /dn extract ...}（0.6.0Beta W3-A，对应方案 §10.2）。
 *
 * <p>子命令：{@code list / info / create / delete / enable / disable / pos / edit}。
 * 本类只返回 {@link LiteralArgumentBuilder}，<b>节点内不做 OP 校验</b>——由
 * {@code CommandDN} 接线时统一加 {@code .requires(s -> s.hasPermission(4))}。</p>
 *
 * <p>所有写操作都「读文件 JSON → 改动 → 原子写回 → {@link ExtractConfig#reload(Path)}」，
 * 并在 {@code logs/deltanexus/extract/admin-<日期>.log} 留痕。</p>
 */
public final class ExtractCommand {

    /** 语言键前缀（方案 §10.4）。 */
    private static final String LANG_PREFIX = "msg.dn.extract.admin.";

    /** 管理操作留痕目录（相对游戏根目录）。 */
    private static final String LOG_DIR = "logs/deltanexus/extract";

    /** 留痕时间格式。 */
    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");

    /** {@code pos} 子命令生成的方形半径（X/Z 各 ±5）。 */
    private static final double POS_RADIUS = 5.0D;

    /** {@code pos} 子命令生成的高度（自脚下起 4 格）。 */
    private static final double POS_HEIGHT = 4.0D;

    /** 视线取方块的搜索距离（与 {@code DoorCommand.LOOK_RANGE} 一致）。 */
    private static final double LOOK_RANGE = 6.0D;

    /** {@code lever} 子命令的撤离点 id 补全。 */
    private static final SuggestionProvider<CommandSourceStack> EXTRACT_IDS = (ctx, builder) -> {
        List<String> ids = new ArrayList<>(ExtractConfig.points().keySet());
        return SharedSuggestionProvider.suggest(ids, builder);
    };

    /** {@code lever} 子命令的点位名补全（读当前撤离点已配的自带坐标）。 */
    private static final SuggestionProvider<CommandSourceStack> LEVER_NAMES = (ctx, builder) -> {
        String id;
        try {
            id = StringArgumentType.getString(ctx, "id");
        } catch (IllegalArgumentException e) {
            return builder.buildFuture();
        }
        ExtractPoint point = ExtractConfig.byId(id);
        if (point == null) {
            return builder.buildFuture();
        }
        List<String> names = new ArrayList<>();
        for (ExtractRequirement.LeverPoint lever : point.requirement().levers().points()) {
            names.add(lever.name());
        }
        return SharedSuggestionProvider.suggest(names, builder);
    };

    private ExtractCommand() {
    }

    /**
     * @return {@code extract} 根节点（由 {@code CommandDN} 挂到 {@code /dn} 下）
     */
    public static LiteralArgumentBuilder<CommandSourceStack> extractNode() {
        return Commands.literal("extract")
                .then(Commands.literal("list")
                        .executes(ExtractCommand::list))
                .then(Commands.literal("info")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(EXTRACT_IDS)
                                .executes(ExtractCommand::info)))
                .then(Commands.literal("create")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ExtractCommand::create)))
                .then(Commands.literal("delete")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(EXTRACT_IDS)
                                .executes(ExtractCommand::delete)))
                .then(Commands.literal("enable")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(EXTRACT_IDS)
                                .executes(ctx -> setEnabled(ctx, true))))
                .then(Commands.literal("disable")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(EXTRACT_IDS)
                                .executes(ctx -> setEnabled(ctx, false))))
                .then(Commands.literal("pos")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(EXTRACT_IDS)
                                .executes(ExtractCommand::pos)))
                .then(leverNode())
                .then(Commands.literal("edit")
                        .then(Commands.argument("id", StringArgumentType.word()).suggests(EXTRACT_IDS)
                                .then(Commands.argument("field", StringArgumentType.word())
                                        .then(Commands.argument("value", StringArgumentType.greedyString())
                                                .executes(ExtractCommand::edit)))));
    }

    // ------------------------------------------------------------------
    // 只读子命令
    // ------------------------------------------------------------------

    private static int list(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        Map<String, ExtractPoint> points = ExtractConfig.points();
        if (points.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "list.empty"), false);
            return 1;
        }
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "list.header", points.size()), false);
        for (ExtractPoint point : points.values()) {
            source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "list.entry",
                    point.id(),
                    point.dimension(),
                    point.shape().id(),
                    point.enabled(),
                    point.requirement().mode().id()), false);
        }
        return 1;
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ExtractPoint point = ExtractConfig.byId(StringArgumentType.getString(ctx, "id"));
        if (point == null) {
            return notFound(source, StringArgumentType.getString(ctx, "id"));
        }
        sendField(source, "id", point.id());
        sendField(source, "display_name", point.displayNameKey());
        sendField(source, "dimension", point.dimension());
        sendField(source, "shape", point.shape().id());
        sendField(source, "enabled", Boolean.toString(point.enabled()));
        sendField(source, "requirement.mode", point.requirement().mode().id());
        sendField(source, "requirement.levers.point_group", point.requirement().levers().pointGroup());
        sendField(source, "requirement.levers.need_all",
                Boolean.toString(point.requirement().levers().needAll()));
        sendField(source, "requirement.levers.need_count",
                Integer.toString(point.requirement().levers().needCount()));
        sendField(source, "time.warmup_seconds", Integer.toString(point.time().warmupSeconds()));
        sendField(source, "time.open_seconds", Integer.toString(point.time().openSeconds()));
        sendField(source, "time.stay_seconds", Integer.toString(point.time().staySeconds()));
        sendField(source, "time.round_seconds", Integer.toString(point.time().roundSeconds()));
        sendField(source, "max_opens", Integer.toString(point.maxOpens()));
        sendField(source, "settlement", point.settlement().id());
        if (point.box() != null) {
            sendField(source, "box", point.box().minX() + "," + point.box().minY() + ","
                    + point.box().minZ() + " -> " + point.box().maxX() + "," + point.box().maxY()
                    + "," + point.box().maxZ());
        }
        if (point.cylinder() != null) {
            sendField(source, "cylinder", point.cylinder().x() + "," + point.cylinder().y() + ","
                    + point.cylinder().z() + " r=" + point.cylinder().radius()
                    + " h=" + point.cylinder().height());
        }
        return 1;
    }

    // ------------------------------------------------------------------
    // 写子命令
    // ------------------------------------------------------------------

    private static int create(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        Path file = ExtractConfig.standardPath();
        JsonObject root = readFile(source, file);
        if (root == null) {
            return 0;
        }
        JsonObject points = pointsObject(root);
        if (points.has(id)) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "create.exists", id));
            return 0;
        }
        ExtractPoint point = ExtractPoint.factoryDefault(id);
        if (point == null) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "invalid_id", id));
            return 0;
        }
        points.add(id, point.toJson());
        if (!writeFile(file, root)) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "write.failed", file.toString()));
            return 0;
        }
        ExtractConfig.reload(file);
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "create.ok", id), false);
        log(source, "create", id);
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        Path file = ExtractConfig.standardPath();
        JsonObject root = readFile(source, file);
        if (root == null) {
            return 0;
        }
        JsonObject points = pointsObject(root);
        if (!points.has(id)) {
            return notFound(source, id);
        }
        points.remove(id);
        if (!writeFile(file, root)) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "write.failed", file.toString()));
            return 0;
        }
        ExtractConfig.reload(file);
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "delete.ok", id), false);
        log(source, "delete", id);
        return 1;
    }

    private static int setEnabled(CommandContext<CommandSourceStack> ctx, boolean enabled) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        Path file = ExtractConfig.standardPath();
        JsonObject root = readFile(source, file);
        if (root == null) {
            return 0;
        }
        JsonObject points = pointsObject(root);
        JsonElement element = points.get(id);
        if (element == null || !element.isJsonObject()) {
            return notFound(source, id);
        }
        element.getAsJsonObject().addProperty("enabled", enabled);
        if (!writeFile(file, root)) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "write.failed", file.toString()));
            return 0;
        }
        ExtractConfig.reload(file);
        String key = enabled ? "enable.ok" : "disable.ok";
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + key, id), false);
        log(source, enabled ? "enable" : "disable", id);
        return 1;
    }

    private static int pos(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (Exception e) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "pos.no_player"));
            return 0;
        }
        Path file = ExtractConfig.standardPath();
        JsonObject root = readFile(source, file);
        if (root == null) {
            return 0;
        }
        JsonObject points = pointsObject(root);

        JsonObject pointJson = points.has(id) && points.get(id).isJsonObject()
                ? points.getAsJsonObject(id) : ExtractPoint.defaultJson(id);
        String dimension = player.level().dimension().location().toString();
        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        pointJson.addProperty("dimension", dimension);
        pointJson.addProperty("shape", ExtractShape.BOX.id());
        pointJson.remove("cylinder");
        JsonObject box = new JsonObject();
        box.addProperty("min_x", x - POS_RADIUS);
        box.addProperty("min_y", y);
        box.addProperty("min_z", z - POS_RADIUS);
        box.addProperty("max_x", x + POS_RADIUS);
        box.addProperty("max_y", y + POS_HEIGHT);
        box.addProperty("max_z", z + POS_RADIUS);
        pointJson.add("box", box);
        points.add(id, pointJson);

        if (!writeFile(file, root)) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "write.failed", file.toString()));
            return 0;
        }
        ExtractConfig.reload(file);
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "pos.ok", id, dimension), false);
        log(source, "pos", id + " " + dimension + " " + x + "," + y + "," + z);
        return 1;
    }

    private static int edit(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        String field = StringArgumentType.getString(ctx, "field");
        String value = StringArgumentType.getString(ctx, "value");
        Path file = ExtractConfig.standardPath();
        JsonObject root = readFile(source, file);
        if (root == null) {
            return 0;
        }
        JsonObject points = pointsObject(root);
        JsonElement element = points.get(id);
        if (element == null || !element.isJsonObject()) {
            return notFound(source, id);
        }
        JsonObject pointJson = element.getAsJsonObject();
        // 数值字段先显式校验：负数/非整数直接报错，不再静默夹成 0
        if (isNonNegativeIntField(field)) {
            try {
                if (Integer.parseInt(value.trim()) < 0) {
                    source.sendFailure(Component.translatable(LANG_PREFIX + "edit.negative", field, value));
                    return 0;
                }
            } catch (NumberFormatException e) {
                source.sendFailure(Component.translatable(LANG_PREFIX + "edit.failed", id, field, value));
                return 0;
            }
        }
        if (!applyEdit(pointJson, field, value)) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "edit.failed", id, field, value));
            return 0;
        }
        ExtractPoint point = ExtractPoint.fromJson(id, pointJson);
        if (point == null) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "edit.invalid", id, field));
            return 0;
        }
        points.add(id, point.toJson());
        if (!writeFile(file, root)) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "write.failed", file.toString()));
            return 0;
        }
        ExtractConfig.reload(file);
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "edit.ok", id, field, value), false);
        log(source, "edit", id + " " + field + "=" + value);
        return 1;
    }

    // ------------------------------------------------------------------
    // 拉闸点位（B5：撤离点自带坐标）
    // ------------------------------------------------------------------

    /**
     * {@code /dn raid extract lever <id> ...} 子树（B5，§5 第 9 条）。
     *
     * <p>让撤离点自带激活组坐标，不再依赖刷兵点位组；未配时仍回落 {@code point_group}。</p>
     */
    static LiteralArgumentBuilder<CommandSourceStack> leverNode() {
        return Commands.literal("lever")
                .then(Commands.argument("id", StringArgumentType.word())
                        .suggests(EXTRACT_IDS)
                        .executes(ExtractCommand::leverList)
                        .then(Commands.literal("list").executes(ExtractCommand::leverList))
                        .then(Commands.literal("add")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .executes(ctx -> leverAdd(ctx, null))
                                        .then(Commands.argument("x", IntegerArgumentType.integer())
                                                .then(Commands.argument("y", IntegerArgumentType.integer())
                                                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                                                .executes(ctx -> leverAdd(ctx, new int[]{
                                                                        IntegerArgumentType.getInteger(ctx, "x"),
                                                                        IntegerArgumentType.getInteger(ctx, "y"),
                                                                        IntegerArgumentType.getInteger(ctx, "z")})))))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .suggests(LEVER_NAMES)
                                        .executes(ExtractCommand::leverRemove)))
                        .then(Commands.literal("radius")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .suggests(LEVER_NAMES)
                                        .then(Commands.argument("radius", DoubleArgumentType.doubleArg(0.0D))
                                                .executes(ExtractCommand::leverRadius))))
                        .then(Commands.literal("enable")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .suggests(LEVER_NAMES)
                                        .executes(ctx -> leverEnabled(ctx, true))))
                        .then(Commands.literal("disable")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .suggests(LEVER_NAMES)
                                        .executes(ctx -> leverEnabled(ctx, false))))
                        .then(Commands.literal("clear").executes(ExtractCommand::leverClear)));
    }

    /** {@code lever} 列出撤离点自带坐标。 */
    private static int leverList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        ExtractPoint point = ExtractConfig.byId(id);
        if (point == null) {
            return notFound(source, id);
        }
        ExtractRequirement.Levers levers = point.requirement().levers();
        List<ExtractRequirement.LeverPoint> points = levers.points();
        if (points.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "lever.list.empty",
                    id, levers.pointGroup()), false);
            return 1;
        }
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "lever.list.header",
                id, points.size(), levers.needAll(), levers.needCount()), false);
        for (ExtractRequirement.LeverPoint lever : points) {
            Component state = Component.translatable(LANG_PREFIX
                    + (lever.enabled() ? "lever.state.on" : "lever.state.off"));
            source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "lever.list.entry",
                    lever.name(),
                    formatCoord(lever.x()) + ", " + formatCoord(lever.y()) + ", " + formatCoord(lever.z()),
                    lever.radius(),
                    state), false);
        }
        return 1;
    }

    /**
     * 加一个自带坐标点。不传坐标时取执行者<b>视线所指方块</b>（照 {@code DoorCommand}）。
     *
     * @param xyz {@code [x, y, z]}；{@code null} 表示用视线所指方块
     */
    private static int leverAdd(CommandContext<CommandSourceStack> ctx, int[] xyz) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        String name = StringArgumentType.getString(ctx, "name").trim();
        if (name.isEmpty() || name.indexOf('/') >= 0) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "lever.bad_name", name));
            return 0;
        }
        ExtractPoint point = ExtractConfig.byId(id);
        if (point == null) {
            return notFound(source, id);
        }
        int[] coords = xyz;
        if (coords == null) {
            BlockPos looked = lookedAtBlock(source.getPlayer());
            if (looked == null) {
                source.sendFailure(Component.translatable(LANG_PREFIX + "lever.no_look"));
                return 0;
            }
            coords = new int[]{looked.getX(), looked.getY(), looked.getZ()};
        }
        Path file = ExtractConfig.standardPath();
        JsonObject root = readFile(source, file);
        if (root == null) {
            return 0;
        }
        JsonObject points = pointsObject(root);
        JsonElement element = points.get(id);
        if (element == null || !element.isJsonObject()) {
            return notFound(source, id);
        }
        JsonObject pointJson = element.getAsJsonObject();
        JsonObject leversJson = childObject(childObject(pointJson, "requirement"), "levers");
        JsonArray array = leverArray(leversJson);
        // 同名覆盖：管理员重复 add 同一名字时按「改坐标」处理，不产生两条
        JsonObject replaced = null;
        for (JsonElement item : array) {
            if (item.isJsonObject() && name.equals(item.getAsJsonObject().has("name")
                    ? item.getAsJsonObject().get("name").getAsString().trim() : "")) {
                replaced = item.getAsJsonObject();
                break;
            }
        }
        JsonObject entry = new JsonObject();
        entry.addProperty("name", name);
        entry.addProperty("x", (double) coords[0]);
        entry.addProperty("y", (double) coords[1]);
        entry.addProperty("z", (double) coords[2]);
        entry.addProperty("radius", replaced != null && replaced.has("radius")
                ? replaced.get("radius").getAsDouble() : 0.0D);
        entry.addProperty("enabled", replaced == null || !replaced.has("enabled")
                || replaced.get("enabled").getAsBoolean());
        if (replaced != null) {
            array.remove(replaced);
        }
        array.add(entry);
        if (!savePoint(file, root, points, id, pointJson, source)) {
            return 0;
        }
        String coordText = coords[0] + ", " + coords[1] + ", " + coords[2];
        final boolean overwritten = replaced != null;
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX
                        + (overwritten ? "lever.add.replaced" : "lever.add.new"),
                id, name, coordText), false);
        log(source, "lever.add", id + " " + name + " " + coordText);
        return 1;
    }

    private static int leverRemove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        String name = StringArgumentType.getString(ctx, "name").trim();
        JsonObject[] holder = new JsonObject[2];
        if (!mutateLevers(source, id, name, holder, leversJson -> {
            JsonArray array = leverArray(leversJson);
            JsonObject found = null;
            for (JsonElement item : array) {
                if (item.isJsonObject() && name.equals(item.getAsJsonObject().has("name")
                        ? item.getAsJsonObject().get("name").getAsString().trim() : "")) {
                    found = item.getAsJsonObject();
                    break;
                }
            }
            if (found != null) {
                array.remove(found);
            }
            return found != null;
        })) {
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "lever.remove.ok", id, name), false);
        log(source, "lever.remove", id + " " + name);
        return 1;
    }

    private static int leverRadius(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        String name = StringArgumentType.getString(ctx, "name").trim();
        double radius = Math.max(0.0D, DoubleArgumentType.getDouble(ctx, "radius"));
        JsonObject[] holder = new JsonObject[2];
        if (!mutateLevers(source, id, name, holder, leversJson -> {
            for (JsonElement item : leverArray(leversJson)) {
                if (item.isJsonObject() && name.equals(item.getAsJsonObject().has("name")
                        ? item.getAsJsonObject().get("name").getAsString().trim() : "")) {
                    item.getAsJsonObject().addProperty("radius", radius);
                    return true;
                }
            }
            return false;
        })) {
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "lever.radius.ok", id, name, radius), false);
        log(source, "lever.radius", id + " " + name + "=" + radius);
        return 1;
    }

    private static int leverEnabled(CommandContext<CommandSourceStack> ctx, boolean enabled) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        String name = StringArgumentType.getString(ctx, "name").trim();
        JsonObject[] holder = new JsonObject[2];
        if (!mutateLevers(source, id, name, holder, leversJson -> {
            for (JsonElement item : leverArray(leversJson)) {
                if (item.isJsonObject() && name.equals(item.getAsJsonObject().has("name")
                        ? item.getAsJsonObject().get("name").getAsString().trim() : "")) {
                    item.getAsJsonObject().addProperty("enabled", enabled);
                    return true;
                }
            }
            return false;
        })) {
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX
                + (enabled ? "lever.enable.ok" : "lever.disable.ok"), id, name), false);
        log(source, enabled ? "lever.enable" : "lever.disable", id + " " + name);
        return 1;
    }

    private static int leverClear(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        ExtractPoint point = ExtractConfig.byId(id);
        if (point == null) {
            return notFound(source, id);
        }
        int before = point.requirement().levers().points().size();
        if (before == 0) {
            source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "lever.clear.empty", id), false);
            return 1;
        }
        JsonObject[] holder = new JsonObject[2];
        if (!mutateLevers(source, id, "", holder, leversJson -> {
            // Gson 2.10 的 JsonArray 没有 clear()：只能倒序 remove
            JsonArray array = leverArray(leversJson);
            for (int i = array.size() - 1; i >= 0; i--) {
                array.remove(i);
            }
            return true;
        })) {
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "lever.clear.ok", id, before), false);
        log(source, "lever.clear", id);
        return 1;
    }

    /**
     * 统一「读文件 → 改 {@code requirement.levers} → 写回 → 重载」流程。
     *
     * @param source 命令源
     * @param id     撤离点 id
     * @param name   被操作的点位名（仅用于「没命中」时的报错文案）
     * @param holder 出参：{@code [0]} = 点位 JSON，{@code [1]} = {@code levers} 对象（供日志）
     * @param action 改动动作，返回 false 表示没命中（点名不存在等）
     * @return 成功返回 true
     */
    private static boolean mutateLevers(CommandSourceStack source, String id, String name,
                                        JsonObject[] holder,
                                        java.util.function.Predicate<JsonObject> action) {
        ExtractPoint point = ExtractConfig.byId(id);
        if (point == null) {
            notFound(source, id);
            return false;
        }
        Path file = ExtractConfig.standardPath();
        JsonObject root = readFile(source, file);
        if (root == null) {
            return false;
        }
        JsonObject points = pointsObject(root);
        JsonElement element = points.get(id);
        if (element == null || !element.isJsonObject()) {
            notFound(source, id);
            return false;
        }
        JsonObject pointJson = element.getAsJsonObject();
        JsonObject leversJson = childObject(childObject(pointJson, "requirement"), "levers");
        holder[0] = pointJson;
        holder[1] = leversJson;
        if (!action.test(leversJson)) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "lever.not_found", id, name));
            return false;
        }
        return savePoint(file, root, points, id, pointJson, source);
    }

    /** 写回单个撤离点并重载配置。 */
    private static boolean savePoint(Path file, JsonObject root, JsonObject points, String id,
                                     JsonObject pointJson, CommandSourceStack source) {
        ExtractPoint updated = ExtractPoint.fromJson(id, pointJson);
        if (updated == null) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "edit.invalid", id, "requirement.levers"));
            return false;
        }
        points.add(id, updated.toJson());
        if (!writeFile(file, root)) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "write.failed", file.toString()));
            return false;
        }
        ExtractConfig.reload(file);
        return true;
    }

    /** 取（必要时建）{@code levers.points} 数组。 */
    private static JsonArray leverArray(JsonObject leversJson) {
        JsonElement element = leversJson.get("points");
        if (element != null && element.isJsonArray()) {
            return element.getAsJsonArray();
        }
        JsonArray created = new JsonArray();
        leversJson.add("points", created);
        return created;
    }

    /** 视线所指方块（与 {@code DoorCommand.lookedAtBlock} 同源实现）。 */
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

    private static String formatCoord(double value) {
        return value == Math.floor(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /**
     * 把「字段路径 → 值」应用到单个点位 JSON（供 {@code edit} 与测试复用）。
     *
     * <p>支持字段：{@code display_name / enabled / dimension / shape / requirement.mode /
     * time.warmup_seconds / time.open_seconds / time.stay_seconds / time.round_seconds /
     * max_opens / settlement}。整数时间字段与 {@code max_opens} 不接受负数。</p>
     *
     * @param pointJson 点位 JSON（会被原地修改）
     * @param field     字段名
     * @param value     新值（字符串形式）
     * @return 字段已知且值合法返回 true；否则 false
     */
    static boolean applyEdit(JsonObject pointJson, String field, String value) {
        if (pointJson == null || field == null || value == null) {
            return false;
        }
        String key = field.trim();
        String text = value.trim();
        try {
            switch (key) {
                case "display_name":
                    pointJson.addProperty("display_name", text);
                    return true;
                case "enabled":
                    pointJson.addProperty("enabled", parseBoolean(text));
                    return true;
                case "dimension":
                    pointJson.addProperty("dimension", text);
                    return true;
                case "shape": {
                    ExtractShape shape = ExtractShape.byId(text);
                    if (shape == null) {
                        return false;
                    }
                    pointJson.addProperty("shape", shape.id());
                    return true;
                }
                case "requirement.mode": {
                    ExtractRequirement.Mode mode = ExtractRequirement.Mode.byId(text);
                    if (mode == null) {
                        return false;
                    }
                    childObject(pointJson, "requirement").addProperty("mode", mode.id());
                    return true;
                }
                case "time.warmup_seconds":
                    return putNonNegativeInt(childObject(pointJson, "time"), "warmup_seconds", text);
                case "time.open_seconds":
                    return putNonNegativeInt(childObject(pointJson, "time"), "open_seconds", text);
                case "time.stay_seconds":
                    return putNonNegativeInt(childObject(pointJson, "time"), "stay_seconds", text);
                case "time.round_seconds":
                    return putNonNegativeInt(childObject(pointJson, "time"), "round_seconds", text);
                case "max_opens":
                    return putNonNegativeInt(pointJson, "max_opens", text);
                case "settlement": {
                    ExtractSettlementMode mode = ExtractSettlementMode.byId(text);
                    if (mode == null) {
                        return false;
                    }
                    pointJson.addProperty("settlement", mode.id());
                    return true;
                }
                default:
                    return false;
            }
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 需要非负整数校验的字段（时间秒数与每局次数）。 */
    private static boolean isNonNegativeIntField(String field) {
        String key = field == null ? "" : field.trim();
        return key.equals("time.warmup_seconds") || key.equals("time.open_seconds")
                || key.equals("time.stay_seconds") || key.equals("time.round_seconds")
                || key.equals("max_opens");
    }

    /**
     * 写盘前读配置。文件不存在 → 返回默认骨架（供 create 新建）；文件存在但解析失败 →
     * 报错并返回 {@code null}，调用方必须中止，避免把损坏的原文件覆盖成默认。
     */
    @Nullable
    private static JsonObject readFile(CommandSourceStack source, Path file) {
        if (!Files.exists(file)) {
            return ExtractConfig.defaultJson();
        }
        JsonObject root = JsonConfigWriter.readJson(file);
        if (root == null) {
            source.sendFailure(Component.translatable(LANG_PREFIX + "read.failed", file.toString()));
            return null;
        }
        return root;
    }

    private static JsonObject pointsObject(JsonObject root) {
        JsonElement element = root.get("points");
        if (element != null && element.isJsonObject()) {
            return element.getAsJsonObject();
        }
        JsonObject points = new JsonObject();
        root.add("points", points);
        return points;
    }

    private static boolean writeFile(Path file, JsonObject json) {
        try {
            // W7 需求 ⑱：统一走 JsonConfigWriter 的展开（pretty-print）写盘，
            // 不再直接 json.toString() 折叠写出。
            JsonConfigWriter.writeJsonNow(file, json);
            return Files.exists(file);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 撤离点配置写入失败 {}：{}", file, e.toString());
            return false;
        }
    }

    private static JsonObject childObject(JsonObject parent, String key) {
        JsonElement element = parent.get(key);
        if (element != null && element.isJsonObject()) {
            return element.getAsJsonObject();
        }
        JsonObject created = new JsonObject();
        parent.add(key, created);
        return created;
    }

    /** 写入非负整数；负数或非整数返回 false（不静默夹 0）。 */
    private static boolean putNonNegativeInt(JsonObject parent, String key, String value) {
        int parsed = Integer.parseInt(value.trim());
        if (parsed < 0) {
            return false;
        }
        parent.addProperty(key, parsed);
        return true;
    }

    private static boolean parseBoolean(String text) {
        String trimmed = text == null ? "" : text.trim();
        if ("true".equalsIgnoreCase(trimmed) || "1".equals(trimmed)) {
            return true;
        }
        if ("false".equalsIgnoreCase(trimmed) || "0".equals(trimmed)) {
            return false;
        }
        throw new NumberFormatException("invalid boolean: " + text);
    }

    private static void sendField(CommandSourceStack source, String field, String value) {
        source.sendSuccess(() -> Component.translatable(LANG_PREFIX + "info.field", field, value), false);
    }

    private static int notFound(CommandSourceStack source, String id) {
        source.sendFailure(Component.translatable(LANG_PREFIX + "not_found", id));
        return 0;
    }

    /** 写一条管理操作留痕（{@code logs/deltanexus/extract/admin-<日期>.log}）。 */
    static void log(CommandSourceStack source, String action, String detail) {
        try {
            Path dir = FMLPaths.GAMEDIR.get().resolve(LOG_DIR);
            Files.createDirectories(dir);
            Path file = dir.resolve("admin-" + LocalDate.now() + ".log");
            String line = LocalDateTime.now().format(LOG_TIME)
                    + ' ' + operatorName(source) + ' ' + action + ' ' + detail;
            try (var writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                writer.write(line);
                writer.newLine();
            }
        } catch (IOException | RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 撤离点管理命令留痕失败：{}", e.toString());
        }
    }

    private static String operatorName(CommandSourceStack source) {
        if (source != null && source.getEntity() instanceof ServerPlayer player) {
            String name = player.getGameProfile().getName();
            if (name != null && !name.trim().isEmpty()) {
                return name;
            }
        }
        return "console";
    }
}
