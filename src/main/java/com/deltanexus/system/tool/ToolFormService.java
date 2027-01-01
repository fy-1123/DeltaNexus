package com.deltanexus.system.tool;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.extract.ExtractConfig;
import com.deltanexus.system.extract.ExtractNames;
import com.deltanexus.system.extract.ExtractPoint;
import com.deltanexus.system.extract.ExtractRequirement;
import com.deltanexus.system.extract.ExtractSettlementMode;
import com.deltanexus.system.extract.ExtractShape;
import com.deltanexus.system.extract.ExtractTime;
import com.deltanexus.system.match.core.ExtractOwnership;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldRuleConfig;
import com.deltanexus.system.match.worldrule.WorldRuleService;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SToolFormActionPacket;
import com.deltanexus.system.network.packet.S2CToolFormPacket;
import com.deltanexus.system.network.packet.S2CToolFormPacket.Field;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket.Option;
import com.deltanexus.system.server.PermissionManager;
import com.deltanexus.system.spawner.Spawner;
import com.deltanexus.system.spawner.SpawnerManager;
import com.deltanexus.system.spawner.SpawnerWorldStore;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * 配置棒「单页表单」的服务端逻辑（33 期）。
 *
 * <p>36 期起撤离点棒 / 刷兵点棒与管理员页的撤离点详细配置 / 出生点白名单共用一张单页表单
 * （{@link S2CToolFormPacket}）：服务端从真实配置（{@code points.json} + {@code raids/<id>.json} +
 * 世界刷兵存储）读出当前值填进表单；客户端只回传 {@link C2SToolFormActionPacket}，
 * 这里逐项校验、写盘、回读校验后重推新表单原地刷新。</p>
 *
 * <p>棒的 NBT 只保留「当前选中的目标」（撤离点 id / 所属战局 / 规则维度与功能 / 刷兵器与录入模式），
 * 不再承载点位自己的配置值——那些值一律读写文件。</p>
 */
public final class ToolFormService {

    /** 表单 id：撤离点棒。 */
    public static final String FORM_EXTRACT = "extract";
    /** 表单 id：刷兵点棒。 */
    public static final String FORM_SPAWNER = "spawner";
    /** 表单 id：管理员页的撤离点详细配置（34 期，不依赖手持物品）。 */
    public static final String FORM_ADMIN_EXTRACT = "admin_extract";
    /** 表单 id：管理员页的出生点可用撤离点开关（35 期）。 */
    public static final String FORM_ADMIN_SPAWN = "admin_spawn";

    /** 下拉框里的「＋ 新建撤离点」。 */
    public static final String OPTION_NEW = "@new";

    /** 时间字段上限（秒，与 CfgSchemas 的 0..86400 一致）。 */
    public static final int TIME_MAX_SECONDS = 86_400;

    /** 每局最多次数上限（与 CfgSchemas 的 max_opens 0..99 一致）。 */
    public static final int MAX_OPENS_LIMIT = 99;

    /** 坐标输入允许的绝对值上限（与原版世界边界同量级）。 */
    public static final double COORD_LIMIT = 30_000_000.0D;

    /** 区域步长范围。 */
    public static final int STEP_MIN = 1;
    public static final int STEP_MAX = 32;

    /** 标题语言键。 */
    public static final String KEY_TITLE_EXTRACT = "gui.dn.tool.panel.extract";
    public static final String KEY_TITLE_SPAWNER = "gui.dn.tool.panel.spawner";
    public static final String KEY_TITLE_ADMIN_EXTRACT = "gui.dn.extract.detail.title";
    public static final String KEY_TITLE_ADMIN_SPAWN = "gui.dn.spawn.extract.title";

    private static volatile boolean networkWarned;

    /** 管理员页详细配置当前打开的战局与撤离点（按玩家记，写盘后自动更新为独立副本 id）。 */
    private static final Map<UUID, String[]> ADMIN_EXTRACT_CONTEXT = new ConcurrentHashMap<>();

    /** 管理员页出生点撤离点白名单当前打开的战局与出生点下标（按玩家记）。 */
    private static final Map<UUID, String[]> ADMIN_SPAWN_CONTEXT = new ConcurrentHashMap<>();

    private ToolFormService() {
    }

    // ------------------------------------------------------------------
    // 打开
    // ------------------------------------------------------------------

    /**
     * 按手持的棒打开对应单页表单（服务端调用）。
     *
     * @param player 玩家
     * @param hand   手持槽位
     */
    public static void open(ServerPlayer player, InteractionHand hand) {
        if (player == null) {
            return;
        }
        InteractionHand effective = hand == null ? InteractionHand.MAIN_HAND : hand;
        ItemStack stack = player.getItemInHand(effective);
        if (!(stack.getItem() instanceof ToolStickItem stick)) {
            present(player, "msg.dn.tool.select.item.missing", null, ChatFormatting.RED);
            return;
        }
        switch (stick.mode()) {
            case EXTRACT -> openExtract(player, effective, stack, "", "");
            case SPAWNER_POINT -> openSpawner(player, effective, stack, "", "");
            default -> ToolSelectionService.openFor(player, effective);
        }
    }

    // ------------------------------------------------------------------
    // 构造表单：撤离点
    // ------------------------------------------------------------------

    private static void openExtract(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                    String statusKey, String statusArg) {
        ExtractOwnership.migrateShared();
        RaidDefinition raid = currentRaid(stack, true);
        String raidId = raid == null ? "" : raid.id();
        ExtractPoint point = pointInRaid(stack, raid, true);
        String pointId = point == null ? "" : point.id();
        if (point != null) {
            stack.getOrCreateTag().putString(ToolStickItem.TAG_TARGET, point.id());
            stack.getOrCreateTag().putString(ToolStickItem.TAG_SHAPE, point.shape().id());
        }

        List<Field> fields = new ArrayList<>();
        fields.add(Field.select("raid", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.raid",
                raidId, raidOptions()));
        fields.add(Field.select("point", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.point",
                pointId, pointOptions(raid)));
        String shape = point == null ? ExtractShape.BOX.id() : point.shape().id();
        fields.add(Field.select("shape", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.option.shape",
                shape, shapeOptions()));
        String region = point == null ? "未选择撤离点" : regionSummary(point);
        fields.add(Field.info("region", 2, "gui.dn.tool.form.field.region", region));
        fields.add(Field.button("circle", 2, "gui.dn.tool.form.btn.circle", S2CToolFormPacket.STYLE_NORMAL));
        fields.add(Field.button("open_detail", S2CToolFormPacket.SPAN_FULL,
                "gui.dn.tool.form.btn.open_detail", S2CToolFormPacket.STYLE_ACCENT));
        send(player, hand.ordinal(), FORM_EXTRACT, KEY_TITLE_EXTRACT, statusKey, statusArg, fields);
    }

    /** 当前战局下的撤离点（不在该战局列表里视作未选中）；allowDefault 时回退到第一个。 */
    private static ExtractPoint pointInRaid(ItemStack stack, RaidDefinition raid, boolean allowDefault) {
        if (raid == null) {
            return null;
        }
        String id = ToolStickItem.tagString(stack, ToolStickItem.TAG_TARGET);
        if (raid.extractPoints().contains(id)) {
            ExtractPoint point = ExtractConfig.byId(id);
            if (point != null) {
                return point;
            }
        }
        if (!allowDefault) {
            return null;
        }
        for (String ref : raid.extractPoints()) {
            ExtractPoint point = ExtractConfig.byId(ref);
            if (point != null) {
                return point;
            }
        }
        return null;
    }

    /** 当前选中的战局；{@code allowDefault} 时自动选第一个并写回棒 NBT。 */
    private static RaidDefinition currentRaid(ItemStack stack, boolean allowDefault) {
        String id = ToolStickItem.tagString(stack, ToolStickItem.TAG_RAID);
        RaidDefinition raid = id.isEmpty() ? null : MatchRegistry.byId(id).orElse(null);
        if (raid == null && allowDefault) {
            List<String> ids = sorted(MatchRegistry.all().keySet());
            if (!ids.isEmpty()) {
                raid = MatchRegistry.all().get(ids.get(0));
                if (raid != null) {
                    stack.getOrCreateTag().putString(ToolStickItem.TAG_RAID, raid.id());
                }
            }
        }
        return raid;
    }

    /** 当前战局可选的撤离点（只列这个战局自己的；末尾附「＋ 新建撤离点」）。 */
    private static List<Option> pointOptions(RaidDefinition raid) {
        List<Option> options = new ArrayList<>();
        if (raid != null) {
            for (String ref : raid.extractPoints()) {
                ExtractPoint point = ExtractConfig.byId(ref);
                if (point != null) {
                    options.add(new Option(point.id(),
                            ExtractNames.readable(point.displayNameKey(), point.id()), ""));
                }
            }
        }
        options.add(new Option(OPTION_NEW, "gui.dn.tool.option.new_extract", ""));
        return options;
    }

    private static List<Option> raidOptions() {
        List<String> ids = sorted(MatchRegistry.all().keySet());
        List<Option> options = new ArrayList<>(ids.size());
        for (String id : ids) {
            RaidDefinition raid = MatchRegistry.all().get(id);
            options.add(new Option(id, raid == null ? "" : raid.displayNameKey(), ""));
        }
        return options;
    }

    private static List<Option> shapeOptions() {
        List<Option> options = new ArrayList<>();
        for (ExtractShape shape : ExtractShape.values()) {
            options.add(new Option(shape.id(), "gui.dn.tool.shape." + shape.id(), ""));
        }
        return options;
    }

    private static List<Option> requirementOptions() {
        List<Option> options = new ArrayList<>();
        for (ExtractRequirement.Mode mode : ExtractRequirement.Mode.values()) {
            options.add(new Option(mode.id(), "gui.dn.tool.req." + mode.id(), ""));
        }
        return options;
    }

    private static List<Option> settlementOptions() {
        List<Option> options = new ArrayList<>();
        for (ExtractSettlementMode mode : ExtractSettlementMode.values()) {
            options.add(new Option(mode.id(), "gui.dn.tool.settlement." + mode.id(), ""));
        }
        return options;
    }

    private static String regionSummary(ExtractPoint point) {
        if (point.shape() == ExtractShape.CYLINDER && point.cylinder() != null) {
            ExtractPoint.Cylinder c = point.cylinder();
            return String.format("圆柱 中心 %.1f,%.1f,%.1f 半径 %.1f 高 %.1f",
                    c.x(), c.y(), c.z(), c.radius(), c.height());
        }
        if (point.box() != null) {
            ExtractPoint.Box b = point.box();
            return String.format("方形 %.1f,%.1f,%.1f → %.1f,%.1f,%.1f",
                    b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
        }
        return "未设置区域";
    }

    // ------------------------------------------------------------------
    // 构造表单：刷兵点
    // ------------------------------------------------------------------

    private static void openSpawner(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                    String statusKey, String statusArg) {
        List<Field> fields = new ArrayList<>();
        SpawnerWorldStore store = storeOf(player);
        List<String> names = store == null ? List.of() : sorted(store.spawnersMutable().keySet());
        String target = ToolStickItem.tagString(stack, ToolStickItem.TAG_TARGET);
        if (store == null || store.get(target) == null) {
            target = names.isEmpty() ? "" : names.get(0);
            if (!target.isEmpty()) {
                stack.getOrCreateTag().putString(ToolStickItem.TAG_TARGET, target);
            }
        }
        List<Option> spawnerOptions = new ArrayList<>(names.size());
        for (String name : names) {
            spawnerOptions.add(new Option(name, "", ""));
        }
        fields.add(Field.select("spawner", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.spawner",
                target, spawnerOptions));

        String mode = ToolStickItem.areaOf(stack) ? "area" : "single";
        List<Option> modeOptions = List.of(
                new Option("single", "gui.dn.tool.option.single", ""),
                new Option("area", "gui.dn.tool.option.area", ""));
        fields.add(Field.select("mode", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.mode",
                mode, modeOptions));

        fields.add(Field.text("step", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.step",
                String.valueOf(ToolStickItem.areaStepOf(stack))));

        fields.add(Field.info("points", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.points",
                spawnerPointsSummary(store, target)));

        fields.add(Field.button("save", 2, "gui.dn.tool.form.btn.save", S2CToolFormPacket.STYLE_ACCENT));

        send(player, hand.ordinal(), FORM_SPAWNER, KEY_TITLE_SPAWNER, statusKey, statusArg, fields);
    }

    private static String spawnerPointsSummary(SpawnerWorldStore store, String target) {
        if (store == null || target.isEmpty()) {
            return "未选择刷兵器";
        }
        Spawner spawner = store.get(target);
        if (spawner == null) {
            return "未选择刷兵器";
        }
        List<String> points = store.resolvePointTargets(spawner);
        if (points.isEmpty()) {
            return "尚无点位";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(points.size()).append(" 个：");
        int shown = Math.min(points.size(), 4);
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(points.get(i));
        }
        if (points.size() > shown) {
            sb.append(" …");
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // 动作处理入口
    // ------------------------------------------------------------------

    /**
     * 处理客户端表单动作（服务端主线程）。
     *
     * @param player 玩家
     * @param msg    动作包
     */
    public static void handleAction(ServerPlayer player, C2SToolFormActionPacket msg) {
        if (player == null || msg == null) {
            return;
        }
        if (C2SToolFormActionPacket.ACTION_CLOSE.equals(msg.action)) {
            return;
        }
        if (FORM_ADMIN_EXTRACT.equals(msg.formId)) {
            handleAdminExtract(player, msg);
            return;
        }
        if (FORM_ADMIN_SPAWN.equals(msg.formId)) {
            handleAdminSpawn(player, msg);
            return;
        }
        InteractionHand hand = handOf(msg.hand);
        ItemStack stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof ToolStickItem stick)) {
            present(player, "msg.dn.tool.select.item.missing", null, ChatFormatting.RED);
            return;
        }
        switch (msg.formId) {
            case FORM_EXTRACT -> {
                if (stick.mode() != ToolStickItem.Mode.EXTRACT) {
                    return;
                }
                handleExtract(player, hand, stack, msg);
            }
            case FORM_SPAWNER -> {
                if (stick.mode() != ToolStickItem.Mode.SPAWNER_POINT) {
                    return;
                }
                handleSpawner(player, hand, stack, msg);
            }
            default -> {
                // 未知表单：忽略
            }
        }
    }

    // ------------------------------------------------------------------
    // 动作：撤离点
    // ------------------------------------------------------------------

    private static void handleExtract(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                      C2SToolFormActionPacket msg) {
        if (C2SToolFormActionPacket.ACTION_SET.equals(msg.action)) {
            switch (msg.field) {
                case "point" -> selectPoint(player, hand, stack, msg.value);
                case "raid" -> selectRaid(player, hand, stack, msg.value);
                case "shape" -> setExtractShape(player, hand, stack, msg.value);
                default -> replyExtract(player, hand, stack, "msg.dn.tool.form.unknown", msg.field);
            }
            return;
        }
        if (C2SToolFormActionPacket.ACTION_BUTTON.equals(msg.action) && "circle".equals(msg.field)) {
            prepareCircle(player, hand, stack);
            return;
        }
        replyExtract(player, hand, stack, "msg.dn.tool.form.unknown", msg.action);
    }

    private static void replyExtract(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                     String statusKey, String statusArg) {
        openExtract(player, hand, stack, statusKey, statusArg);
    }

    private static void selectPoint(ServerPlayer player, InteractionHand hand, ItemStack stack, String value) {
        RaidDefinition raid = currentRaid(stack, false);
        if (raid == null) {
            replyExtract(player, hand, stack, "msg.dn.tool.form.need.raid", "");
            return;
        }
        if (OPTION_NEW.equals(value)) {
            String created = createPoint(player, raid);
            if (created == null) {
                replyExtract(player, hand, stack, "msg.dn.tool.form.write.failed", "points.json");
                return;
            }
            stack.getOrCreateTag().putString(ToolStickItem.TAG_TARGET, created);
            ExtractPoint createdPoint = ExtractConfig.byId(created);
            if (createdPoint != null) {
                stack.getOrCreateTag().putString(ToolStickItem.TAG_SHAPE, createdPoint.shape().id());
            }
            syncHand(player);
            ToolStickItem.pushMapSnapshot(player, raid.id());
            replyExtract(player, hand, stack, "msg.dn.tool.form.created",
                    ExtractNames.readable(createdPoint == null ? null : createdPoint.displayNameKey(), created));
            return;
        }
        if (!raid.extractPoints().contains(value) || ExtractConfig.byId(value) == null) {
            replyExtract(player, hand, stack, "msg.dn.tool.form.invalid", "point");
            return;
        }
        String owned = ExtractOwnership.ensureOwned(raid.id(), value);
        ExtractPoint point = ExtractConfig.byId(owned);
        if (point == null) {
            replyExtract(player, hand, stack, "msg.dn.tool.form.invalid", "point");
            return;
        }
        stack.getOrCreateTag().putString(ToolStickItem.TAG_TARGET, point.id());
        stack.getOrCreateTag().putString(ToolStickItem.TAG_SHAPE, point.shape().id());
        syncHand(player);
        replyExtract(player, hand, stack, "msg.dn.tool.form.selected",
                ExtractNames.readable(point.displayNameKey(), point.id()));
    }

    private static void selectRaid(ServerPlayer player, InteractionHand hand, ItemStack stack, String value) {
        RaidDefinition raid = MatchRegistry.byId(value).orElse(null);
        if (raid == null) {
            replyExtract(player, hand, stack, "msg.dn.tool.form.invalid", "raid");
            return;
        }
        stack.getOrCreateTag().putString(ToolStickItem.TAG_RAID, raid.id());
        ExtractPoint point = pointInRaid(stack, raid, true);
        if (point == null) {
            stack.getOrCreateTag().remove(ToolStickItem.TAG_TARGET);
        } else {
            stack.getOrCreateTag().putString(ToolStickItem.TAG_TARGET, point.id());
            stack.getOrCreateTag().putString(ToolStickItem.TAG_SHAPE, point.shape().id());
        }
        syncHand(player);
        ToolStickItem.pushMapSnapshot(player, raid.id());
        replyExtract(player, hand, stack, "msg.dn.tool.form.selected", raid.id());
    }

    /** 棒上切换形状：写回该撤离点并同步棒 NBT（圈选区域按这个形状走）。 */
    private static void setExtractShape(ServerPlayer player, InteractionHand hand, ItemStack stack, String value) {
        ExtractOwnership.migrateShared();
        RaidDefinition raid = currentRaid(stack, false);
        ExtractPoint point = pointInRaid(stack, raid, false);
        if (raid == null || point == null) {
            replyExtract(player, hand, stack, "msg.dn.tool.form.need.point", "");
            return;
        }
        ExtractShape shape = ExtractShape.byId(value);
        if (shape == null) {
            replyExtract(player, hand, stack, "msg.dn.tool.form.invalid", "shape");
            return;
        }
        String owned = ExtractOwnership.ensureOwned(raid.id(), point.id());
        boolean saved = mutatePoint(owned, json -> {
            writeShape(json, shape);
            json.addProperty("dimension", raid.dimension());
        });
        if (saved) {
            stack.getOrCreateTag().putString(ToolStickItem.TAG_TARGET, owned);
            stack.getOrCreateTag().putString(ToolStickItem.TAG_SHAPE, shape.id());
            syncHand(player);
        }
        replyExtract(player, hand, stack, saved ? "msg.dn.tool.form.saved" : "msg.dn.tool.form.write.failed",
                saved ? "" : owned);
    }

    /** 切换形状；缺少目标形状的几何时从另一种几何尽量推导一份，保证点位仍可解析。 */
    private static void writeShape(JsonObject json, ExtractShape shape) {
        if (shape == ExtractShape.CYLINDER) {
            json.addProperty("shape", ExtractShape.CYLINDER.id());
            if (!json.has("cylinder") || !json.get("cylinder").isJsonObject()) {
                JsonObject box = json.has("box") && json.get("box").isJsonObject()
                        ? json.getAsJsonObject("box") : null;
                double minX = num(box, "min_x", 0.0D);
                double minY = num(box, "min_y", 64.0D);
                double minZ = num(box, "min_z", 0.0D);
                double maxX = num(box, "max_x", minX + 10.0D);
                double maxZ = num(box, "max_z", minZ + 10.0D);
                double radius = Math.max(0.5D, Math.max(maxX - minX, maxZ - minZ) / 2.0D);
                JsonObject cylinder = new JsonObject();
                cylinder.addProperty("x", (minX + maxX) / 2.0D);
                cylinder.addProperty("y", minY);
                cylinder.addProperty("z", (minZ + maxZ) / 2.0D);
                cylinder.addProperty("radius", radius);
                cylinder.addProperty("height", 16.0D);
                json.add("cylinder", cylinder);
            }
        } else {
            json.addProperty("shape", ExtractShape.BOX.id());
            if (!json.has("box") || !json.get("box").isJsonObject()) {
                JsonObject cyl = json.has("cylinder") && json.get("cylinder").isJsonObject()
                        ? json.getAsJsonObject("cylinder") : null;
                double cx = num(cyl, "x", 0.0D);
                double cy = num(cyl, "y", 64.0D);
                double cz = num(cyl, "z", 0.0D);
                double radius = Math.max(0.5D, num(cyl, "radius", 5.0D));
                double height = Math.max(1.0D, num(cyl, "height", 16.0D));
                JsonObject box = new JsonObject();
                box.addProperty("min_x", cx - radius);
                box.addProperty("min_y", cy);
                box.addProperty("min_z", cz - radius);
                box.addProperty("max_x", cx + radius);
                box.addProperty("max_y", cy + height);
                box.addProperty("max_z", cz + radius);
                json.add("box", box);
            }
        }
    }

    private static void prepareCircle(ServerPlayer player, InteractionHand hand, ItemStack stack) {
        ExtractOwnership.migrateShared();
        RaidDefinition raid = currentRaid(stack, false);
        ExtractPoint point = pointInRaid(stack, raid, false);
        if (raid == null || point == null) {
            replyExtract(player, hand, stack, "msg.dn.tool.form.need.point", "");
            return;
        }
        String owned = ExtractOwnership.ensureOwned(raid.id(), point.id());
        stack.getOrCreateTag().putString(ToolStickItem.TAG_TARGET, owned);
        stack.getOrCreateTag().putString(ToolStickItem.TAG_SHAPE, point.shape().id());
        syncHand(player);
        // 圈选由客户端关掉表单后右键两个方块完成，这里不回推表单（否则界面会被重新打开）
        present(player, "msg.dn.tool.form.circle.ready", null, ChatFormatting.YELLOW);
    }

    // ------------------------------------------------------------------
    // 管理员页：撤离点详细配置（34 期，复用同一套单页表单）
    // ------------------------------------------------------------------

    /**
     * 打开管理员页的「撤离点详细配置」表单（服务端推送，不依赖手持物品）。
     *
     * @param raidId  战局 id
     * @param pointId 该战局引用的撤离点 id（共享点会先自动分家成独立副本）
     */
    public static void openAdminExtract(ServerPlayer player, String raidId, String pointId,
                                        String statusKey, String statusArg) {
        if (player == null) {
            return;
        }
        RaidDefinition raid = MatchRegistry.byId(raidId).orElse(null);
        if (raid == null) {
            return;
        }
        String owned = ExtractOwnership.ensureOwned(raid.id(), pointId);
        // ensureOwned 可能刚把共享点分家并重载了战局定义 → 重新取一次，避免用旧引用判归属
        raid = MatchRegistry.byId(raid.id()).orElse(raid);
        ExtractPoint point = ExtractConfig.byId(owned);
        if (point == null || !ExtractOwnership.references(raid, owned)) {
            present(player, "msg.dn.tool.form.detail.missing", null, ChatFormatting.RED);
            return;
        }
        ADMIN_EXTRACT_CONTEXT.put(player.getUUID(), new String[]{raid.id(), owned});

        List<Field> fields = new ArrayList<>();
        fields.add(Field.info("owner", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.raid_info",
                raid.id() + " · " + raid.dimension()));
        fields.add(Field.textString("display_name", S2CToolFormPacket.SPAN_FULL,
                "gui.dn.tool.form.field.display_name", point.displayName()));
        fields.add(Field.toggle("enabled", S2CToolFormPacket.SPAN_FULL,
                "gui.dn.tool.form.field.enabled", point.enabled()));
        fields.add(Field.select("shape", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.option.shape",
                point.shape().id(), shapeOptions()));
        if (point.shape() == ExtractShape.CYLINDER) {
            ExtractPoint.Cylinder c = point.cylinder();
            double cx = c == null ? 0.0D : c.x();
            double cy = c == null ? 64.0D : c.y();
            double cz = c == null ? 0.0D : c.z();
            double radius = c == null ? 5.0D : c.radius();
            double height = c == null ? 16.0D : c.height();
            if (c == null && point.box() != null) {
                ExtractPoint.Box b = point.box();
                cx = (b.minX() + b.maxX()) / 2.0D;
                cy = b.minY();
                cz = (b.minZ() + b.maxZ()) / 2.0D;
                radius = Math.max(1.0D, Math.max(b.maxX() - b.minX(), b.maxZ() - b.minZ()) / 2.0D);
                height = Math.max(1.0D, b.maxY() - b.minY());
            }
            fields.add(Field.text("cx", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.center_x", fmt(cx)));
            fields.add(Field.text("cy", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.center_y", fmt(cy)));
            fields.add(Field.text("cz", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.center_z", fmt(cz)));
            fields.add(Field.text("radius", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.radius", fmt(radius)));
            fields.add(Field.text("height", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.height", fmt(height)));
        } else {
            ExtractPoint.Box b = point.box();
            double minX = b == null ? 0.0D : b.minX();
            double minY = b == null ? 64.0D : b.minY();
            double minZ = b == null ? 0.0D : b.minZ();
            double maxX = b == null ? 5.0D : b.maxX();
            double maxY = b == null ? 67.0D : b.maxY();
            double maxZ = b == null ? 5.0D : b.maxZ();
            fields.add(Field.text("min_x", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.min_x", fmt(minX)));
            fields.add(Field.text("min_y", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.min_y", fmt(minY)));
            fields.add(Field.text("min_z", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.min_z", fmt(minZ)));
            fields.add(Field.text("max_x", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.max_x", fmt(maxX)));
            fields.add(Field.text("max_y", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.max_y", fmt(maxY)));
            fields.add(Field.text("max_z", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.max_z", fmt(maxZ)));
        }
        fields.add(Field.select("requirement", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.option.requirement",
                point.requirement().mode().id(), requirementOptions()));
        fields.add(Field.select("settlement", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.option.settlement",
                point.settlement().id(), settlementOptions()));
        fields.add(Field.text("warmup", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.time.warmup",
                String.valueOf(point.time().warmupSeconds())));
        fields.add(Field.text("open", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.time.open",
                String.valueOf(point.time().openSeconds())));
        fields.add(Field.text("stay", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.time.stay",
                String.valueOf(point.time().staySeconds())));
        fields.add(Field.text("round", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.time.round",
                String.valueOf(point.time().roundSeconds())));
        fields.add(Field.text("maxopens", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.maxopens",
                String.valueOf(point.maxOpens())));
        fields.add(Field.text("probability", S2CToolFormPacket.SPAN_FULL,
                "gui.dn.tool.form.field.probability", String.valueOf(probabilityPercent(raid, point.id()))));
        fields.add(Field.button("save", 2, "gui.dn.tool.form.btn.save", S2CToolFormPacket.STYLE_ACCENT));
        fields.add(Field.button("back", 2, "gui.dn.tool.form.btn.back", S2CToolFormPacket.STYLE_NORMAL));
        send(player, 0, FORM_ADMIN_EXTRACT, KEY_TITLE_ADMIN_EXTRACT, statusKey, statusArg, fields);
    }

    private static int probabilityPercent(RaidDefinition raid, String pointId) {
        return (int) Math.round(Math.max(0.0D, Math.min(1.0D,
                raid.extractProbabilities().getOrDefault(pointId, 1.0D))) * 100.0D);
    }

    private static String fmt(double value) {
        if (value == Math.rint(value)) {
            return String.valueOf((long) value);
        }
        return String.valueOf(Math.round(value * 1000.0D) / 1000.0D);
    }

    private static void handleAdminExtract(ServerPlayer player, C2SToolFormActionPacket msg) {
        if (!player.hasPermissions(2) || !PermissionManager.canUseFeatures(player)) {
            present(player, "msg.dn.basic.no_permission", null, ChatFormatting.RED);
            return;
        }
        String[] ctx = ADMIN_EXTRACT_CONTEXT.get(player.getUUID());
        if (ctx == null) {
            present(player, "msg.dn.tool.form.detail.missing", null, ChatFormatting.RED);
            return;
        }
        RaidDefinition raid = MatchRegistry.byId(ctx[0]).orElse(null);
        if (raid == null) {
            present(player, "msg.dn.tool.form.detail.missing", null, ChatFormatting.RED);
            return;
        }
        if (C2SToolFormActionPacket.ACTION_SET.equals(msg.action)) {
            handleAdminExtractSet(player, raid, ctx, msg.field, msg.value);
            return;
        }
        if (C2SToolFormActionPacket.ACTION_TOGGLE.equals(msg.action)) {
            if ("enabled".equals(msg.field)) {
                Boolean next = parseBool(msg.value);
                if (next == null) {
                    replyAdminExtract(player, ctx, raid, "msg.dn.tool.form.invalid", "enabled");
                    return;
                }
                String owned = ExtractOwnership.ensureOwned(raid.id(), ctx[1]);
                ctx[1] = owned;
                boolean saved = mutatePoint(owned, json -> {
                    json.addProperty("enabled", next);
                    json.addProperty("dimension", raid.dimension());
                });
                replyAdminExtract(player, ctx, raid,
                        saved ? "msg.dn.tool.form.saved" : "msg.dn.tool.form.write.failed", saved ? "" : owned);
                return;
            }
            replyAdminExtract(player, ctx, raid, "msg.dn.tool.form.unknown", msg.field);
            return;
        }
        if (C2SToolFormActionPacket.ACTION_SAVE.equals(msg.action)
                || (C2SToolFormActionPacket.ACTION_BUTTON.equals(msg.action) && "save".equals(msg.field))) {
            saveAdminExtract(player, raid, ctx, msg);
            return;
        }
        replyAdminExtract(player, ctx, raid, "msg.dn.tool.form.unknown", msg.action);
    }

    private static void handleAdminExtractSet(ServerPlayer player, RaidDefinition raid, String[] ctx,
                                              String field, String value) {
        String owned = ExtractOwnership.ensureOwned(raid.id(), ctx[1]);
        ctx[1] = owned;
        boolean saved;
        String statusKey = "msg.dn.tool.form.saved";
        String statusArg = "";
        switch (field) {
            case "shape" -> {
                ExtractShape shape = ExtractShape.byId(value);
                if (shape == null) {
                    replyAdminExtract(player, ctx, raid, "msg.dn.tool.form.invalid", "shape");
                    return;
                }
                saved = mutatePoint(owned, json -> {
                    writeShape(json, shape);
                    json.addProperty("dimension", raid.dimension());
                });
            }
            case "requirement" -> {
                ExtractRequirement.Mode mode = ExtractRequirement.Mode.byId(value);
                if (mode == null) {
                    replyAdminExtract(player, ctx, raid, "msg.dn.tool.form.invalid", "requirement");
                    return;
                }
                saved = mutatePoint(owned, json -> {
                    JsonObject req = json.has("requirement") && json.get("requirement").isJsonObject()
                            ? json.getAsJsonObject("requirement") : new JsonObject();
                    req.addProperty("mode", mode.id());
                    json.add("requirement", req);
                    json.addProperty("dimension", raid.dimension());
                });
            }
            case "settlement" -> {
                ExtractSettlementMode mode = ExtractSettlementMode.byId(value);
                if (mode == null) {
                    replyAdminExtract(player, ctx, raid, "msg.dn.tool.form.invalid", "settlement");
                    return;
                }
                saved = mutatePoint(owned, json -> {
                    json.addProperty("settlement", mode.id());
                    json.addProperty("dimension", raid.dimension());
                });
            }
            default -> {
                replyAdminExtract(player, ctx, raid, "msg.dn.tool.form.unknown", field);
                return;
            }
        }
        replyAdminExtract(player, ctx, raid, saved ? statusKey : "msg.dn.tool.form.write.failed",
                saved ? statusArg : owned);
    }

    private static void saveAdminExtract(ServerPlayer player, RaidDefinition raid, String[] ctx,
                                         C2SToolFormActionPacket msg) {
        String owned = ExtractOwnership.ensureOwned(raid.id(), ctx[1]);
        ctx[1] = owned;
        ExtractPoint point = ExtractConfig.byId(owned);
        if (point == null) {
            replyAdminExtract(player, ctx, raid, "msg.dn.tool.form.detail.missing", "");
            return;
        }
        String displayName = msg.valueOf("display_name");
        if (displayName == null) {
            displayName = "";
        }
        displayName = displayName.trim();
        Integer warmup = parseInt(msg.valueOf("warmup"), 0, TIME_MAX_SECONDS);
        Integer open = parseInt(msg.valueOf("open"), 0, TIME_MAX_SECONDS);
        Integer stay = parseInt(msg.valueOf("stay"), 0, TIME_MAX_SECONDS);
        Integer round = parseInt(msg.valueOf("round"), 0, TIME_MAX_SECONDS);
        Integer maxOpens = parseInt(msg.valueOf("maxopens"), 0, MAX_OPENS_LIMIT);
        Integer probPercent = parseInt(msg.valueOf("probability"), 0, 100);
        String invalid = null;
        if (displayName.isEmpty() || displayName.length() > 48) {
            invalid = "display_name";
        } else if (warmup == null) {
            invalid = "warmup";
        } else if (open == null) {
            invalid = "open";
        } else if (stay == null) {
            invalid = "stay";
        } else if (round == null) {
            invalid = "round";
        } else if (maxOpens == null) {
            invalid = "maxopens";
        } else if (probPercent == null) {
            invalid = "probability";
        }
        if (invalid != null) {
            replyAdminExtract(player, ctx, raid, "msg.dn.tool.form.invalid", invalid);
            return;
        }
        // 几何按当前形状读取对应字段
        JsonObject boxJson = null;
        JsonObject cylinderJson = null;
        if (point.shape() == ExtractShape.CYLINDER) {
            Double cx = parseDecimal(msg.valueOf("cx"), -COORD_LIMIT, COORD_LIMIT);
            Double cy = parseDecimal(msg.valueOf("cy"), -COORD_LIMIT, COORD_LIMIT);
            Double cz = parseDecimal(msg.valueOf("cz"), -COORD_LIMIT, COORD_LIMIT);
            Double radius = parseDecimal(msg.valueOf("radius"), 0.5D, 64.0D);
            Double height = parseDecimal(msg.valueOf("height"), 1.0D, 256.0D);
            if (cx == null) {
                invalid = "cx";
            } else if (cy == null) {
                invalid = "cy";
            } else if (cz == null) {
                invalid = "cz";
            } else if (radius == null) {
                invalid = "radius";
            } else if (height == null) {
                invalid = "height";
            }
            if (invalid == null) {
                cylinderJson = new JsonObject();
                cylinderJson.addProperty("x", cx);
                cylinderJson.addProperty("y", cy);
                cylinderJson.addProperty("z", cz);
                cylinderJson.addProperty("radius", radius);
                cylinderJson.addProperty("height", height);
            }
        } else {
            Double minX = parseDecimal(msg.valueOf("min_x"), -COORD_LIMIT, COORD_LIMIT);
            Double minY = parseDecimal(msg.valueOf("min_y"), -COORD_LIMIT, COORD_LIMIT);
            Double minZ = parseDecimal(msg.valueOf("min_z"), -COORD_LIMIT, COORD_LIMIT);
            Double maxX = parseDecimal(msg.valueOf("max_x"), -COORD_LIMIT, COORD_LIMIT);
            Double maxY = parseDecimal(msg.valueOf("max_y"), -COORD_LIMIT, COORD_LIMIT);
            Double maxZ = parseDecimal(msg.valueOf("max_z"), -COORD_LIMIT, COORD_LIMIT);
            if (minX == null) {
                invalid = "min_x";
            } else if (minY == null) {
                invalid = "min_y";
            } else if (minZ == null) {
                invalid = "min_z";
            } else if (maxX == null) {
                invalid = "max_x";
            } else if (maxY == null) {
                invalid = "max_y";
            } else if (maxZ == null) {
                invalid = "max_z";
            }
            if (invalid == null) {
                double x1 = Math.min(minX, maxX);
                double x2 = Math.max(minX, maxX);
                double y1 = Math.min(minY, maxY);
                double y2 = Math.max(minY, maxY);
                double z1 = Math.min(minZ, maxZ);
                double z2 = Math.max(minZ, maxZ);
                if (y2 - y1 < 3.0D) {
                    y2 = y1 + 3.0D;
                }
                boxJson = new JsonObject();
                boxJson.addProperty("min_x", x1);
                boxJson.addProperty("min_y", y1);
                boxJson.addProperty("min_z", z1);
                boxJson.addProperty("max_x", x2);
                boxJson.addProperty("max_y", y2);
                boxJson.addProperty("max_z", z2);
            }
        }
        if (invalid != null) {
            replyAdminExtract(player, ctx, raid, "msg.dn.tool.form.invalid", invalid);
            return;
        }
        final JsonObject finalBox = boxJson;
        final JsonObject finalCylinder = cylinderJson;
        final String finalName = displayName;
        boolean saved = mutatePoint(owned, json -> {
            json.addProperty("display_name", finalName);
            json.addProperty("dimension", raid.dimension());
            JsonObject time = json.has("time") && json.get("time").isJsonObject()
                    ? json.getAsJsonObject("time") : new JsonObject();
            time.addProperty("warmup_seconds", warmup);
            time.addProperty("open_seconds", Math.max(1, open));
            time.addProperty("stay_seconds", Math.max(1, stay));
            time.addProperty("round_seconds", round);
            json.add("time", time);
            json.addProperty("max_opens", maxOpens);
            if (finalCylinder != null) {
                json.addProperty("shape", ExtractShape.CYLINDER.id());
                json.add("cylinder", finalCylinder);
            } else if (finalBox != null) {
                json.addProperty("shape", ExtractShape.BOX.id());
                json.add("box", finalBox);
            }
        });
        if (!saved) {
            replyAdminExtract(player, ctx, raid, "msg.dn.tool.form.write.failed", owned);
            return;
        }
        boolean probSaved = mutateRaid(raid.id(), json -> {
            JsonObject probs = json.has("extract_probabilities")
                    && json.get("extract_probabilities").isJsonObject()
                    ? json.getAsJsonObject("extract_probabilities") : new JsonObject();
            double chance = probPercent / 100.0D;
            if (chance >= 0.999D) {
                probs.remove(owned);
            } else {
                probs.addProperty(owned, chance);
            }
            if (probs.size() == 0) {
                json.remove("extract_probabilities");
            } else {
                json.add("extract_probabilities", probs);
            }
        });
        if (!probSaved) {
            replyAdminExtract(player, ctx, raid, "msg.dn.tool.form.write.failed", raid.id());
            return;
        }
        ToolStickItem.pushMapSnapshot(player, raid.id());
        replyAdminExtract(player, ctx, raid, "msg.dn.tool.form.saved", "");
    }

    private static void replyAdminExtract(ServerPlayer player, String[] ctx, RaidDefinition raid,
                                          String statusKey, String statusArg) {
        ToolStickItem.pushMapSnapshot(player, raid.id());
        openAdminExtract(player, ctx[0], ctx[1], statusKey, statusArg);
    }

    // ------------------------------------------------------------------
    // 管理员页：出生点可用撤离点（35 期，复用同一套单页表单）
    // ------------------------------------------------------------------

    /**
     * 打开某个出生点的「可用撤离点」开关表单（服务端推送，不依赖手持物品）。
     *
     * @param raidId     战局 id
     * @param spawnIndex 出生点在 {@code spawns} 数组里的下标
     */
    public static void openAdminSpawn(ServerPlayer player, String raidId, int spawnIndex,
                                      String statusKey, String statusArg) {
        if (player == null) {
            return;
        }
        RaidDefinition raid = MatchRegistry.byId(raidId).orElse(null);
        if (raid == null || spawnIndex < 0 || spawnIndex >= raid.spawns().size()) {
            present(player, "msg.dn.tool.form.spawn.missing", null, ChatFormatting.RED);
            return;
        }
        ADMIN_SPAWN_CONTEXT.put(player.getUUID(), new String[]{raid.id(), String.valueOf(spawnIndex)});
        RaidDefinition.SpawnPoint spawn = raid.spawns().get(spawnIndex);
        List<Field> fields = new ArrayList<>();
        fields.add(Field.info("owner", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.spawn_info",
                raid.id() + " · #" + (spawnIndex + 1) + " (" + fmt(spawn.x()) + ", "
                        + fmt(spawn.y()) + ", " + fmt(spawn.z()) + ")"));
        fields.add(Field.info("mode", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.spawn_mode",
                spawn.hasExtractWhitelist() ? "仅勾选的撤离点可用" : "全部撤离点可用（不限制）"));
        List<String> extracts = raid.extractPoints();
        if (extracts.isEmpty()) {
            fields.add(Field.info("none", S2CToolFormPacket.SPAN_FULL, "gui.dn.tool.form.field.spawn_none",
                    "这个战局还没有配置撤离点"));
        } else {
            for (String pointId : extracts) {
                ExtractPoint point = ExtractConfig.byId(pointId);
                String label = point == null ? pointId : point.displayName() + " (" + pointId + ")";
                boolean on = !spawn.hasExtractWhitelist() || spawn.extractPoints().contains(pointId);
                fields.add(Field.toggle("ex:" + pointId, S2CToolFormPacket.SPAN_FULL, label, on));
            }
        }
        fields.add(Field.button("back", S2CToolFormPacket.SPAN_FULL,
                "gui.dn.tool.form.btn.back", S2CToolFormPacket.STYLE_NORMAL));
        send(player, 0, FORM_ADMIN_SPAWN, KEY_TITLE_ADMIN_SPAWN, statusKey, statusArg, fields);
    }

    private static void handleAdminSpawn(ServerPlayer player, C2SToolFormActionPacket msg) {
        if (!player.hasPermissions(2) || !PermissionManager.canUseFeatures(player)) {
            present(player, "msg.dn.basic.no_permission", null, ChatFormatting.RED);
            return;
        }
        String[] ctx = ADMIN_SPAWN_CONTEXT.get(player.getUUID());
        if (ctx == null) {
            present(player, "msg.dn.tool.form.spawn.missing", null, ChatFormatting.RED);
            return;
        }
        RaidDefinition raid = MatchRegistry.byId(ctx[0]).orElse(null);
        int index;
        try {
            index = Integer.parseInt(ctx[1]);
        } catch (RuntimeException e) {
            index = -1;
        }
        if (raid == null || index < 0 || index >= raid.spawns().size()) {
            present(player, "msg.dn.tool.form.spawn.missing", null, ChatFormatting.RED);
            return;
        }
        if (!C2SToolFormActionPacket.ACTION_TOGGLE.equals(msg.action) || !msg.field.startsWith("ex:")) {
            openAdminSpawn(player, raid.id(), index, "msg.dn.tool.form.unknown", msg.action);
            return;
        }
        String pointId = msg.field.substring(3);
        Boolean next = parseBool(msg.value);
        if (next == null || !raid.extractPoints().contains(pointId)) {
            openAdminSpawn(player, raid.id(), index, "msg.dn.tool.form.invalid", pointId);
            return;
        }
        RaidDefinition.SpawnPoint spawn = raid.spawns().get(index);
        List<String> all = raid.extractPoints();
        Set<String> allowed = new LinkedHashSet<>(spawn.hasExtractWhitelist() ? spawn.extractPoints() : all);
        if (next) {
            allowed.add(pointId);
        } else {
            allowed.remove(pointId);
        }
        List<String> ordered = new ArrayList<>();
        for (String id : all) {
            if (allowed.contains(id)) {
                ordered.add(id);
            }
        }
        final boolean unrestricted = ordered.size() == all.size();
        final int spawnIndex = index;
        final List<String> finalOrdered = ordered;
        boolean saved = mutateRaid(raid.id(), json -> {
            if (!json.has("spawns") || !json.get("spawns").isJsonArray()) {
                return;
            }
            JsonArray spawns = json.getAsJsonArray("spawns");
            if (spawnIndex >= spawns.size() || !spawns.get(spawnIndex).isJsonObject()) {
                return;
            }
            JsonObject obj = spawns.get(spawnIndex).getAsJsonObject();
            if (unrestricted) {
                obj.remove("extract_points");
            } else {
                JsonArray arr = new JsonArray();
                for (String id : finalOrdered) {
                    arr.add(id);
                }
                obj.add("extract_points", arr);
            }
        });
        if (!saved) {
            openAdminSpawn(player, raid.id(), index, "msg.dn.tool.form.write.failed", raid.id());
            return;
        }
        ToolStickItem.pushMapSnapshot(player, raid.id());
        openAdminSpawn(player, raid.id(), index, "msg.dn.tool.form.saved", "");
    }

    // ------------------------------------------------------------------
    // 动作：刷兵点
    // ------------------------------------------------------------------

    private static void handleSpawner(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                      C2SToolFormActionPacket msg) {
        SpawnerWorldStore store = storeOf(player);
        if (C2SToolFormActionPacket.ACTION_SET.equals(msg.action)) {
            if ("spawner".equals(msg.field)) {
                if (store == null || store.get(msg.value) == null) {
                    openSpawner(player, hand, stack, "msg.dn.tool.form.invalid", "spawner");
                    return;
                }
                stack.getOrCreateTag().putString(ToolStickItem.TAG_TARGET, msg.value);
                syncHand(player);
                openSpawner(player, hand, stack, "msg.dn.tool.form.selected", msg.value);
                return;
            }
            if ("mode".equals(msg.field)) {
                if (!"single".equals(msg.value) && !"area".equals(msg.value)) {
                    openSpawner(player, hand, stack, "msg.dn.tool.form.invalid", "mode");
                    return;
                }
                stack.getOrCreateTag().putBoolean(ToolStickItem.TAG_AREA, "area".equals(msg.value));
                syncHand(player);
                openSpawner(player, hand, stack, "", "");
                return;
            }
            openSpawner(player, hand, stack, "msg.dn.tool.form.unknown", msg.field);
            return;
        }
        if (C2SToolFormActionPacket.ACTION_SAVE.equals(msg.action)
                || (C2SToolFormActionPacket.ACTION_BUTTON.equals(msg.action) && "save".equals(msg.field))) {
            Integer step = parseInt(msg.valueOf("step"), STEP_MIN, STEP_MAX);
            if (step == null) {
                openSpawner(player, hand, stack, "msg.dn.tool.form.invalid", "step");
                return;
            }
            stack.getOrCreateTag().putInt(ToolStickItem.TAG_STEP, step);
            syncHand(player);
            openSpawner(player, hand, stack, "msg.dn.tool.form.saved", "");
            return;
        }
        openSpawner(player, hand, stack, "msg.dn.tool.form.unknown", msg.action);
    }

    // ------------------------------------------------------------------
    // 文件读写（写盘一律回读校验，失败不静默）
    // ------------------------------------------------------------------

    private static JsonObject pointsRoot() {
        JsonObject root = JsonConfigWriter.readJson(ExtractConfig.standardPath());
        if (root == null) {
            root = new JsonObject();
            root.addProperty("version", ExtractConfig.DEFAULT_VERSION);
        }
        return root;
    }

    private static JsonObject pointsObject(JsonObject root) {
        if (root.has("points") && root.get("points").isJsonObject()) {
            return root.getAsJsonObject("points");
        }
        JsonObject points = new JsonObject();
        root.add("points", points);
        return points;
    }

    private static boolean mutatePoint(String pointId, Consumer<JsonObject> mutator) {
        if (pointId == null || pointId.isEmpty()) {
            return false;
        }
        JsonObject root = pointsRoot();
        JsonObject points = pointsObject(root);
        if (!points.has(pointId) || !points.get(pointId).isJsonObject()) {
            return false;
        }
        JsonObject pointJson = points.getAsJsonObject(pointId);
        mutator.accept(pointJson);
        if (ExtractPoint.fromJson(pointId, pointJson) == null) {
            return false;
        }
        if (!writeVerified(ExtractConfig.standardPath(), root)) {
            return false;
        }
        ExtractConfig.reload();
        return true;
    }

    private static boolean removePoint(String pointId) {
        JsonObject root = pointsRoot();
        JsonObject points = pointsObject(root);
        if (!points.has(pointId)) {
            return true;
        }
        points.remove(pointId);
        if (!writeVerified(ExtractConfig.standardPath(), root)) {
            return false;
        }
        ExtractConfig.reload();
        return ExtractConfig.byId(pointId) == null;
    }

    /** 在指定战局下新建一个默认撤离点并挂进该战局（34 期：不再存在无归属的孤立点）。 */
    private static String createPoint(ServerPlayer player, RaidDefinition raid) {
        if (raid == null) {
            return null;
        }
        JsonObject root = pointsRoot();
        JsonObject points = pointsObject(root);
        String id = ExtractOwnership.newPointId(raid.id(), points);
        if (id == null) {
            return null;
        }
        JsonObject point = ExtractPoint.defaultJson(id);
        point.addProperty("display_name", "撤离点 " + (raid.extractPoints().size() + 1));
        point.addProperty("dimension", raid.dimension());
        point.addProperty("shape", ExtractShape.BOX.id());
        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        JsonObject box = new JsonObject();
        box.addProperty("min_x", x - 2.0D);
        box.addProperty("min_y", y - 1.0D);
        box.addProperty("min_z", z - 2.0D);
        box.addProperty("max_x", x + 2.0D);
        box.addProperty("max_y", y + 3.0D);
        box.addProperty("max_z", z + 2.0D);
        point.add("box", box);
        point.remove("cylinder");
        point.addProperty("enabled", true);
        points.add(id, point);
        if (!writeVerified(ExtractConfig.standardPath(), root)) {
            return null;
        }
        ExtractConfig.reload();
        boolean attached = mutateRaid(raid.id(), json -> {
            JsonArray extracts = json.has("extract_points") && json.get("extract_points").isJsonArray()
                    ? json.getAsJsonArray("extract_points") : new JsonArray();
            if (!containsString(extracts, id)) {
                extracts.add(id);
            }
            json.add("extract_points", extracts);
        });
        if (!attached) {
            removePoint(id);
            return null;
        }
        return ExtractConfig.byId(id) == null ? null : id;
    }

    private static boolean mutateRaid(String raidId, Consumer<JsonObject> mutator) {
        if (raidId == null || raidId.isEmpty()) {
            return false;
        }
        Path file = MatchRegistry.raidsDir().resolve(raidId + ".json");
        if (!Files.isRegularFile(file)) {
            return false;
        }
        JsonObject json = JsonConfigWriter.readJson(file);
        if (json == null) {
            return false;
        }
        mutator.accept(json);
        if (RaidDefinition.fromJson(json, raidId) == null) {
            return false;
        }
        if (!writeVerified(file, json)) {
            return false;
        }
        MatchRegistry.reload();
        return true;
    }

    private static boolean writeVerified(Path file, JsonObject expected) {
        try {
            JsonConfigWriter.writeJsonNow(file, expected);
            JsonObject back = JsonConfigWriter.readJson(file);
            if (back == null) {
                DeltaNexus.LOGGER.warn("[DN] 表单写盘回读失败：{}", file);
                return false;
            }
            JsonElement normalized = JsonParser.parseString(expected.toString());
            if (!back.equals(normalized)) {
                DeltaNexus.LOGGER.warn("[DN] 表单写盘回读内容不一致：{}", file);
                return false;
            }
            return true;
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 表单写盘失败 {}：{}", file, e.toString());
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 小工具
    // ------------------------------------------------------------------

    private static boolean raidReferences(RaidDefinition raid, String pointId) {
        return raid != null && pointId != null && !pointId.isEmpty()
                && raid.extractPoints().contains(pointId);
    }

    private static boolean containsString(JsonArray array, String value) {
        if (array == null || value == null) {
            return false;
        }
        for (JsonElement element : array) {
            if (element != null && element.isJsonPrimitive()
                    && element.getAsJsonPrimitive().isString()
                    && value.equals(element.getAsString())) {
                return true;
            }
        }
        return false;
    }

    private static void removeString(JsonArray array, String value) {
        if (array == null || value == null) {
            return;
        }
        for (int i = array.size() - 1; i >= 0; i--) {
            JsonElement element = array.get(i);
            if (element != null && element.isJsonPrimitive()
                    && element.getAsJsonPrimitive().isString()
                    && value.equals(element.getAsString())) {
                array.remove(i);
            }
        }
    }

    private static double num(JsonObject obj, String key, double fallback) {
        if (obj == null) {
            return fallback;
        }
        try {
            JsonElement element = obj.get(key);
            if (element != null && element.isJsonPrimitive()
                    && element.getAsJsonPrimitive().isNumber()) {
                return element.getAsDouble();
            }
        } catch (RuntimeException ignored) {
            // 容错：坏值按缺省处理
        }
        return fallback;
    }

    /** 解析范围 [min, max] 内的整数；空白 / 非数字 / 越界返回 null。 */
    public static Integer parseInt(String raw, int min, int max) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            int value = Integer.parseInt(text);
            return value >= min && value <= max ? value : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 解析范围 [min, max] 内的小数（坐标 / 半径 / 高度）；空白 / 非数字 / 越界返回 null。 */
    public static Double parseDecimal(String raw, double min, double max) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            double value = Double.parseDouble(text);
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                return null;
            }
            return value >= min && value <= max ? value : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 解析开关文本（true/false/on/off/1/0）；无法识别返回 null。 */
    public static Boolean parseBool(String raw) {
        if (raw == null) {
            return null;
        }
        return switch (raw.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "true", "on", "1" -> Boolean.TRUE;
            case "false", "off", "0" -> Boolean.FALSE;
            default -> null;
        };
    }

    private static List<String> sorted(Collection<String> keys) {
        List<String> out = new ArrayList<>(keys == null ? List.of() : keys);
        Collections.sort(out);
        return out;
    }

    private static InteractionHand handOf(int ordinal) {
        InteractionHand[] values = InteractionHand.values();
        if (ordinal < 0 || ordinal >= values.length) {
            return InteractionHand.MAIN_HAND;
        }
        return values[ordinal];
    }

    private static SpawnerWorldStore storeOf(ServerPlayer player) {
        if (player == null) {
            return null;
        }
        var level = player.serverLevel();
        return level == null ? null : SpawnerManager.world(level);
    }

    private static void syncHand(ServerPlayer player) {
        try {
            player.containerMenu.broadcastChanges();
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 配置棒 NBT 同步失败：{}", e.toString());
        }
    }

    private static void send(ServerPlayer player, int hand, String formId, String titleKey, String statusKey,
                             String statusArg, List<Field> fields) {
        if (player == null) {
            return;
        }
        try {
            PacketHandler.sendToPlayer(player, new S2CToolFormPacket(hand, formId, titleKey, statusKey,
                    statusArg == null ? "" : statusArg, fields));
        } catch (RuntimeException e) {
            if (!networkWarned) {
                networkWarned = true;
                DeltaNexus.LOGGER.warn("[DN] 单页表单网络包未注册（S2CToolFormPacket / "
                        + "C2SToolFormActionPacket），请在 ToolPackets#register() 追加注册行：{}", e.toString());
            }
            present(player, "msg.dn.tool.select.net.missing", null, ChatFormatting.RED);
        }
    }

    private static void present(ServerPlayer player, String key, String arg, ChatFormatting color) {
        if (player == null) {
            return;
        }
        Component message = arg == null
                ? Component.translatable(key).withStyle(color)
                : Component.translatable(key, arg).withStyle(color);
        player.displayClientMessage(message, true);
    }
}
