package com.deltanexus.system.server;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.extract.ExtractConfig;
import com.deltanexus.system.extract.ExtractPoint;
import com.deltanexus.system.extract.ExtractRequirement;
import com.deltanexus.system.extract.ExtractSettlementMode;
import com.deltanexus.system.extract.ExtractShape;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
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
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ExtractCommand::info)))
                .then(Commands.literal("create")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ExtractCommand::create)))
                .then(Commands.literal("delete")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ExtractCommand::delete)))
                .then(Commands.literal("enable")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> setEnabled(ctx, true))))
                .then(Commands.literal("disable")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> setEnabled(ctx, false))))
                .then(Commands.literal("pos")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ExtractCommand::pos)))
                .then(Commands.literal("edit")
                        .then(Commands.argument("id", StringArgumentType.word())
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
        JsonObject root = readFile(file);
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
        JsonObject root = readFile(file);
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
        JsonObject root = readFile(file);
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
        JsonObject root = readFile(file);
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
        JsonObject root = readFile(file);
        JsonObject points = pointsObject(root);
        JsonElement element = points.get(id);
        if (element == null || !element.isJsonObject()) {
            return notFound(source, id);
        }
        JsonObject pointJson = element.getAsJsonObject();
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
    // 工具
    // ------------------------------------------------------------------

    /**
     * 把「字段路径 → 值」应用到单个点位 JSON（供 {@code edit} 与测试复用）。
     *
     * <p>支持字段：{@code display_name / enabled / dimension / shape / requirement.mode /
     * time.warmup_seconds / time.open_seconds / time.stay_seconds / settlement}。</p>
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
                    putInt(childObject(pointJson, "time"), "warmup_seconds", text);
                    return true;
                case "time.open_seconds":
                    putInt(childObject(pointJson, "time"), "open_seconds", text);
                    return true;
                case "time.stay_seconds":
                    putInt(childObject(pointJson, "time"), "stay_seconds", text);
                    return true;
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

    private static JsonObject readFile(Path file) {
        JsonObject root = JsonConfigWriter.readJson(file);
        return root == null ? ExtractConfig.defaultJson() : root;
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

    private static void putInt(JsonObject parent, String key, String value) {
        parent.addProperty(key, Math.max(0, Integer.parseInt(value.trim())));
    }

    private static boolean parseBoolean(String text) {
        String trimmed = text == null ? "" : text.trim();
        if ("true".equalsIgnoreCase(trimmed) || "1".equals(trimmed)) {
            return true;
        }
        if ("false".equalsIgnoreCase(trimmed) || "0".equals(trimmed)) {
            return false;
        }
        throw new NumberFormatException("非法布尔值：" + text);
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
