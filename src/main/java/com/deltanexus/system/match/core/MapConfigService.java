package com.deltanexus.system.match.core;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.extract.ExtractConfig;
import com.deltanexus.system.extract.ExtractPoint;
import com.deltanexus.system.extract.ExtractShape;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.network.packet.S2CMapConfigPacket;
import com.deltanexus.system.tool.ToolFormService;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 地图配置面板的服务端（B12-F，用户 m00001 / m00262 / m00776）。
 *
 * <p>「地图」在本模组里就是一份战局定义（{@code match/raids/<id>.json}）：地图库、新建、
 * 删除、改名、启停、脚下记录 A/B 边界，全部落在这一个文件上；出生点直接写战局 JSON，
 * 撤离点写全局 {@code extract/points.json} 并在战局里引用 id。</p>
 *
 * <p>所有写操作都走同一套保险：读原 JSON → 改一个键 → {@link RaidDefinition#fromJson} /
 * {@link ExtractPoint#fromJson} 解析校验 → 写盘 → reload。解析失败绝不写盘。</p>
 */
public final class MapConfigService {

    /** 面板一行出生点；{@code extractPoints} 为空 = 不限制可用撤离点。 */
    public record SpawnView(double x, double y, double z, float yaw, float pitch, int weight,
                            List<String> extractPoints) {
    }

    /** 面板一行撤离点。 */
    public record ExtractView(String id, String name, String dimension, String shape,
                              double minX, double minY, double minZ,
                              double maxX, double maxY, double maxZ,
                              double centerX, double centerY, double centerZ,
                              double radius, double height, boolean enabled,
                              double probability) {
    }

    /** 面板一行地图摘要 + 两套列表。 */
    public record MapEntry(String id, String name, String dimension, boolean enabled,
                           boolean hasBounds,
                           int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                           int teamMaxTeams, int teamMaxSize,
                           int spawns, int extracts, boolean running,
                           List<SpawnView> spawnList, List<ExtractView> extractList) {
    }

    /** 一次动作的结果。 */
    public record Result(boolean ok, String messageKey, String messageArg,
                         List<MapEntry> entries) {
    }

    private record Corner(String mapId, String dimension, int x, int y, int z) {
    }

    private record ExtractCorner(String pointId, String dimension, double x, double y, double z) {
    }

    /** 改坐标设置边界的待定角：还没有有效边界时先记一个角，另一角到了再一起落盘。 */
    private record BoundsCorner(String mapId, String dimension, int x, int y, int z, boolean cornerA) {
    }

    private static final Map<UUID, Corner> PENDING = new ConcurrentHashMap<>();
    private static final Map<UUID, ExtractCorner> EXTRACT_PENDING = new ConcurrentHashMap<>();
    private static final Map<UUID, BoundsCorner> BOUNDS_PENDING = new ConcurrentHashMap<>();
    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_-]{1,64}");
    private static final int MAX_NAME = 64;
    private static final int MAX_DIMENSION = 96;
    private static final int MAX_EXTRACTS = 64;
    private static final double MIN_RADIUS = 1.0D;
    private static final double MAX_RADIUS = 64.0D;

    private MapConfigService() {
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    public static List<MapEntry> list() {
        // 34 期：先把共享撤离点按战局拆成独立副本，管理员页 / 棒看到的都是各战局自己的点
        ExtractOwnership.migrateShared();
        List<MapEntry> out = new ArrayList<>();
        for (RaidDefinition definition : MatchRegistry.all().values()) {
            MatchDefinition.Bounds bounds = definition.bounds();
            List<SpawnView> spawns = new ArrayList<>();
            for (RaidDefinition.SpawnPoint spawn : definition.spawns()) {
                spawns.add(new SpawnView(spawn.x(), spawn.y(), spawn.z(),
                        spawn.yaw(), spawn.pitch(), spawn.weight(), spawn.extractPoints()));
            }
            List<ExtractView> extracts = new ArrayList<>();
            for (String pointId : definition.extractPoints()) {
                ExtractPoint point = ExtractConfig.byId(pointId);
                if (point == null) {
                    continue;
                }
                ExtractPoint.Box box = point.box();
                ExtractPoint.Cylinder cylinder = point.cylinder();
                extracts.add(new ExtractView(
                        point.id(), point.displayName(), point.dimension(), point.shape().id(),
                        box == null ? 0.0D : box.minX(),
                        box == null ? 0.0D : box.minY(),
                        box == null ? 0.0D : box.minZ(),
                        box == null ? 0.0D : box.maxX(),
                        box == null ? 0.0D : box.maxY(),
                        box == null ? 0.0D : box.maxZ(),
                        cylinder == null ? 0.0D : cylinder.x(),
                        cylinder == null ? 0.0D : cylinder.y(),
                        cylinder == null ? 0.0D : cylinder.z(),
                        cylinder == null ? 0.0D : cylinder.radius(),
                        cylinder == null ? 0.0D : cylinder.height(),
                        point.enabled(),
                        definition.extractProbabilities().getOrDefault(point.id(), 1.0D)));
            }
            out.add(new MapEntry(
                    definition.id(),
                    definition.displayNameKey(),
                    definition.dimension(),
                    definition.enabled(),
                    bounds != null,
                    bounds == null ? 0 : bounds.minX(),
                    bounds == null ? 0 : bounds.minY(),
                    bounds == null ? 0 : bounds.minZ(),
                    bounds == null ? 0 : bounds.maxX(),
                    bounds == null ? 0 : bounds.maxY(),
                    bounds == null ? 0 : bounds.maxZ(),
                    definition.team().maxTeams(), definition.team().maxSize(),
                    definition.spawns().size(),
                    extracts.size(),
                    MatchManager.byId(definition.id()).isPresent(),
                    List.copyOf(spawns), List.copyOf(extracts)));
        }
        return List.copyOf(out);
    }

    // ------------------------------------------------------------------
    // 动作入口
    // ------------------------------------------------------------------

    public static Result handle(ServerPlayer player, String action, String mapId,
                                String name, String dimension, boolean enabled,
                                int index, String pointId, String shape, double value) {
        return handle(player, action, mapId, name, dimension, enabled, index, pointId, shape,
                value, 0.0D, 0.0D);
    }

    /**
     * 动作入口（带完整坐标）。
     *
     * <p>{@code value / value2 / value3} 是「一组坐标」的三个分量，含义由动作决定：
     * 边界 A/B 与出生点是 x/y/z，撤离点是 min_x/min_y/min_z 或 x/y/z。</p>
     */
    public static Result handle(ServerPlayer player, String action, String mapId,
                                String name, String dimension, boolean enabled,
                                int index, String pointId, String shape,
                                double value, double value2, double value3) {
        String verb = action == null ? "" : action.trim().toLowerCase(Locale.ROOT);
        String id = normalizeId(mapId);
        try {
            ExtractOwnership.migrateShared();
            return switch (verb) {
                case "extract_detail_open" -> openExtractDetail(player, id, pointId);
                case "spawn_extract_open" -> openSpawnExtract(player, id, index);
                case "list" -> ok("msg.dn.mapcfg.loaded", "", list());
                case "create" -> create(id, name, dimension);
                case "delete" -> delete(id);
                case "rename" -> rename(id, name);
                case "set_dimension" -> setDimension(id, dimension);
                case "set_enabled" -> setEnabled(id, enabled);
                case "corner_a" -> cornerA(player, id);
                case "corner_b" -> cornerB(player, id);
                case "bounds_a_set" -> setBoundsCorner(player, id, true, value, value2, value3);
                case "bounds_b_set" -> setBoundsCorner(player, id, false, value, value2, value3);
                case "add_spawn" -> addSpawn(player, id);
                case "spawn_place" -> placeSpawn(id, value, value2, value3);
                case "del_spawn" -> deleteSpawn(id, index);
                case "tp_spawn" -> teleportSpawn(player, id, index);
                case "spawn_set" -> setSpawn(id, index, value, value2, value3);
                case "add_extract" -> addExtract(player, id);
                case "extract_place" -> placeExtract(id, value, value2, value3);
                case "del_extract" -> deleteExtract(id, pointId);
                case "tp_extract" -> teleportExtract(player, id, pointId);
                case "extract_shape" -> setExtractShape(id, pointId, shape);
                case "extract_corner_a" -> extractCornerA(player, id, pointId);
                case "extract_corner_b" -> extractCornerB(player, id, pointId);
                case "extract_center" -> setExtractCenter(player, id, pointId);
                case "extract_center_set" -> setExtractCenterAt(id, pointId, value, value2, value3);
                case "extract_radius" -> setExtractRadius(id, pointId, value);
                case "extract_box_set" -> setExtractBox(id, pointId, value, value2, value3);
                case "extract_min_set" -> setExtractBoxCorner(id, pointId, value, value2, value3, true);
                case "extract_max_set" -> setExtractBoxCorner(id, pointId, value, value2, value3, false);
                case "extract_box_center" -> setExtractBoxCenter(id, pointId, value, value2, value3);
                case "extract_chance" -> setExtractChance(id, pointId, value);
                case "team_max_teams" -> setTeamLimit(id, "max_teams", (int) Math.round(value));
                case "team_max_size" -> setTeamLimit(id, "max_size", (int) Math.round(value));
                default -> fail("msg.dn.mapcfg.unknown", verb);
            };
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 地图配置动作 {} 失败：{}", verb, e.toString());
            return fail("msg.dn.mapcfg.error", e.toString());
        }
    }

    // ------------------------------------------------------------------
    // 新建 / 删除
    // ------------------------------------------------------------------

    private static Result create(String id, String name, String dimension) {
        if (id == null) {
            return fail("msg.dn.mapcfg.bad_id", "");
        }
        if (MatchRegistry.byId(id).isPresent()) {
            return fail("msg.dn.mapcfg.exists", id);
        }
        if (!MatchRegistry.create(id, MatchType.RAID)) {
            return fail("msg.dn.mapcfg.create_failed", id);
        }
        String display = clamp(name, MAX_NAME);
        if (display.isBlank()) {
            display = id;
        }
        String dim = clamp(dimension, MAX_DIMENSION);
        if (dim.isBlank()) {
            dim = "minecraft:overworld";
        }
        final String displayName = display;
        final String dimensionId = dim;
        if (!writeRaid(id, json -> {
            json.addProperty("display_name", displayName);
            json.addProperty("dimension", dimensionId);
        })) {
            return fail("msg.dn.mapcfg.create_failed", id);
        }
        return ok("msg.dn.mapcfg.created", id, list());
    }

    private static Result delete(String id) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        if (MatchManager.byId(id).isPresent()) {
            return fail("msg.dn.mapcfg.running", id);
        }
        return MatchRegistry.delete(id)
                ? ok("msg.dn.mapcfg.deleted", id, list())
                : fail("msg.dn.mapcfg.delete_failed", id);
    }

    // ------------------------------------------------------------------
    // 改名 / 维度 / 启停
    // ------------------------------------------------------------------

    private static Result rename(String id, String name) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        String display = clamp(name, MAX_NAME);
        if (display.isBlank()) {
            return fail("msg.dn.mapcfg.bad_name", "");
        }
        return writeRaid(id, json -> json.addProperty("display_name", display))
                ? ok("msg.dn.mapcfg.renamed", display, list())
                : fail("msg.dn.mapcfg.save_failed", id);
    }

    private static Result setDimension(String id, String dimension) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        String dim = clamp(dimension, MAX_DIMENSION);
        if (dim.isBlank()) {
            return fail("msg.dn.mapcfg.bad_dimension", "");
        }
        return writeRaid(id, json -> json.addProperty("dimension", dim))
                ? ok("msg.dn.mapcfg.saved", id, list())
                : fail("msg.dn.mapcfg.save_failed", id);
    }

    private static Result setEnabled(String id, boolean enabled) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        return writeRaid(id, json -> json.addProperty("enabled", enabled))
                ? ok("msg.dn.mapcfg.saved", id, list())
                : fail("msg.dn.mapcfg.save_failed", id);
    }

    // ------------------------------------------------------------------
    // 脚下记录边界 A/B
    // ------------------------------------------------------------------

    private static Result cornerA(ServerPlayer player, String id) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        BlockPos pos = player.blockPosition();
        PENDING.put(player.getUUID(), new Corner(id,
                player.level().dimension().location().toString(),
                pos.getX(), pos.getY(), pos.getZ()));
        return ok("msg.dn.mapcfg.corner_a", pos.getX() + ", " + pos.getY() + ", " + pos.getZ(), list());
    }

    private static Result cornerB(ServerPlayer player, String id) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        Corner a = PENDING.get(player.getUUID());
        if (a == null || !a.mapId().equals(id)) {
            return fail("msg.dn.mapcfg.need_a", id);
        }
        String dim = player.level().dimension().location().toString();
        if (!a.dimension().equals(dim)) {
            return fail("msg.dn.mapcfg.dim_mismatch", a.dimension() + " / " + dim);
        }
        BlockPos pos = player.blockPosition();
        MatchDefinition.Bounds bounds = new MatchDefinition.Bounds(
                a.x(), a.y(), a.z(), pos.getX(), pos.getY(), pos.getZ());
        if (bounds.isSingleBlock()) {
            return fail("msg.dn.mapcfg.bounds_too_small", id);
        }
        if (!writeRaid(id, json -> json.add("bounds", bounds.toJson()))) {
            return fail("msg.dn.mapcfg.save_failed", id);
        }
        PENDING.remove(player.getUUID());
        return ok("msg.dn.mapcfg.corner_b", id, list());
    }

    // ------------------------------------------------------------------
    // 直接改坐标（用户 m13190 反馈 1 期第 2 条：「这些我想要可以直接编辑坐标」）
    //
    // 面板上每一行坐标原来只读，只能靠「站到那儿点记录」。下面这几个动作让输入框
    // 把改完的 x/y/z 直接写回配置。三个分量一次到齐，服务端一次落盘。
    // ------------------------------------------------------------------

    /**
     * 直接写边界的一个角。
     *
     * <p>已经有有效边界时，另一个角沿用旧值；还没有边界（或只有旧的单点退化边界）时，
     * 这一次先记成待定角，等另一个角到了再一起落盘——<b>绝不单独写出一份 1×1×1 的边界</b>。
     * 2026-12-20 反馈 2 期第 1 条：以前单写一个角会落出退化边界，多实例把战场复制成
     * 一格大小，玩家一进去就是虚空。</p>
     */
    private static Result setBoundsCorner(ServerPlayer player, String id, boolean cornerA,
                                          double x, double y, double z) {
        RaidDefinition definition = id == null ? null : MatchRegistry.byId(id).orElse(null);
        if (definition == null) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        int iz = (int) Math.floor(z);
        String dimension = player == null ? "" : player.level().dimension().location().toString();
        MatchDefinition.Bounds old = definition.bounds();
        if (old == null || old.isSingleBlock()) {
            BoundsCorner pending = player == null ? null : BOUNDS_PENDING.get(player.getUUID());
            if (pending == null || (player == null) || !pending.mapId().equals(id)
                    || !pending.dimension().equals(dimension) || pending.cornerA() == cornerA) {
                if (player != null) {
                    BOUNDS_PENDING.put(player.getUUID(),
                            new BoundsCorner(id, dimension, ix, iy, iz, cornerA));
                }
                return ok(cornerA ? "msg.dn.mapcfg.bounds_pending_a" : "msg.dn.mapcfg.bounds_pending_b",
                        id, list());
            }
            MatchDefinition.Bounds bounds = cornerA
                    ? new MatchDefinition.Bounds(ix, iy, iz, pending.x(), pending.y(), pending.z())
                    : new MatchDefinition.Bounds(pending.x(), pending.y(), pending.z(), ix, iy, iz);
            return saveBounds(player, id, bounds);
        }
        int ox = cornerA ? old.maxX() : old.minX();
        int oy = cornerA ? old.maxY() : old.minY();
        int oz = cornerA ? old.maxZ() : old.minZ();
        MatchDefinition.Bounds bounds = cornerA
                ? new MatchDefinition.Bounds(ix, iy, iz, ox, oy, oz)
                : new MatchDefinition.Bounds(ox, oy, oz, ix, iy, iz);
        return saveBounds(player, id, bounds);
    }

    /** 校验并落盘一份边界；单点选区拒绝，成功时清掉待定角。 */
    private static Result saveBounds(ServerPlayer player, String id, MatchDefinition.Bounds bounds) {
        if (bounds.isSingleBlock()) {
            return fail("msg.dn.mapcfg.bounds_too_small", id);
        }
        if (!writeRaid(id, json -> json.add("bounds", bounds.toJson()))) {
            return fail("msg.dn.mapcfg.save_failed", id);
        }
        if (player != null) {
            BOUNDS_PENDING.remove(player.getUUID());
        }
        return ok("msg.dn.mapcfg.bounds_saved", id, list());
    }

    /** 直接改一个出生点的坐标；朝向与权重保持不变。 */
    private static Result setSpawn(String id, int index, double x, double y, double z) {
        RaidDefinition definition = id == null ? null : MatchRegistry.byId(id).orElse(null);
        if (definition == null) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        if (index < 0 || index >= definition.spawns().size()) {
            return fail("msg.dn.mapcfg.bad_index", Integer.toString(index));
        }
        if (!writeRaid(id, json -> {
            JsonArray spawns = json.getAsJsonArray("spawns");
            if (spawns == null || index >= spawns.size() || !spawns.get(index).isJsonObject()) {
                return;
            }
            JsonObject spawn = spawns.get(index).getAsJsonObject();
            spawn.addProperty("x", x);
            spawn.addProperty("y", y);
            spawn.addProperty("z", z);
        })) {
            return fail("msg.dn.mapcfg.save_failed", id);
        }
        return ok("msg.dn.mapcfg.spawn_saved", id, list());
    }

    /** 直接改圆柱撤离点的圆心坐标；半径与高度保持不变。 */
    private static Result setExtractCenterAt(String id, String pointId,
                                             double x, double y, double z) {
        if (!belongsTo(id, pointId)) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        ExtractPoint point = ExtractConfig.byId(pointId);
        if (point == null) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        double radius = point.cylinder() == null ? 8.0D : point.cylinder().radius();
        double height = point.cylinder() == null ? 16.0D : point.cylinder().height();
        boolean saved = mutatePoint(pointId, json -> {
            json.addProperty("shape", "cylinder");
            JsonObject cylinder = new JsonObject();
            cylinder.addProperty("x", x);
            cylinder.addProperty("y", y);
            cylinder.addProperty("z", z);
            cylinder.addProperty("radius", radius);
            cylinder.addProperty("height", height);
            json.add("cylinder", cylinder);
        });
        return saved ? ok("msg.dn.mapcfg.extract_saved", pointId, list())
                : fail("msg.dn.mapcfg.save_extract_failed", pointId);
    }

    /**
     * 直接改矩形撤离点的一个角（{@code value} 是 x/y/z）。
     *
     * <p>另一角沿用已有 box；没有 box 时用圆柱圆心/半径推一个出来，
     * 再没有就两个角重合（随后玩家改另一个角即正常）。Y 同样至少补 3 格——
     * 和 {@link #extractCornerB} 一样的道理，0 高的盒子等于「撤不了」。</p>
     */
    private static Result setExtractBox(String id, String pointId,
                                        double x, double y, double z) {
        if (!belongsTo(id, pointId)) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        ExtractPoint point = ExtractConfig.byId(pointId);
        if (point == null) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        double ox;
        double oy;
        double oz;
        if (point.box() != null) {
            ox = point.box().maxX();
            oy = point.box().maxY();
            oz = point.box().maxZ();
        } else if (point.cylinder() != null) {
            ox = point.cylinder().x() + point.cylinder().radius();
            oy = point.cylinder().y() + point.cylinder().height();
            oz = point.cylinder().z() + point.cylinder().radius();
        } else {
            ox = x;
            oy = y + 3.0D;
            oz = z;
        }
        double minX = Math.min(x, ox);
        double maxX = Math.max(x, ox);
        double minY = Math.min(y, oy);
        double maxY = Math.max(y, oy);
        if (maxY - minY < 3.0D) {
            maxY = minY + 3.0D;
        }
        // lambda 只捕获 effectively final：maxY 上面被改过，这里转存一份。
        final double boxMinX = minX;
        final double boxMaxX = maxX;
        final double boxMinY = minY;
        final double boxMaxY = maxY;
        double minZ = Math.min(z, oz);
        double maxZ = Math.max(z, oz);
        final double boxMinZ = minZ;
        final double boxMaxZ = maxZ;
        boolean saved = mutatePoint(pointId, json -> {
            json.addProperty("shape", "box");
            json.addProperty("enabled", true);
            JsonObject box = new JsonObject();
            box.addProperty("min_x", boxMinX);
            box.addProperty("min_y", boxMinY);
            box.addProperty("min_z", boxMinZ);
            box.addProperty("max_x", boxMaxX);
            box.addProperty("max_y", boxMaxY);
            box.addProperty("max_z", boxMaxZ);
            json.add("box", box);
        });
        return saved ? ok("msg.dn.mapcfg.extract_saved", pointId, list())
                : fail("msg.dn.mapcfg.save_extract_failed", pointId);
    }

    // ------------------------------------------------------------------
    // 出生点
    // ------------------------------------------------------------------

    private static Result addSpawn(ServerPlayer player, String id) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        RaidDefinition definition = MatchRegistry.byId(id).orElse(null);
        if (definition == null) {
            return fail("msg.dn.mapcfg.not_found", id);
        }
        // 出生点只存 x/y/z，维度由战局决定：站在别的维度记点会写进一组「回不去的坐标」。
        String dim = player.level().dimension().location().toString();
        if (!definition.dimension().equals(dim)) {
            return fail("msg.dn.mapcfg.spawn_dim_mismatch", definition.dimension() + " / " + dim);
        }
        if (!writeRaid(id, json -> {
            JsonArray spawns = json.has("spawns") && json.get("spawns").isJsonArray()
                    ? json.getAsJsonArray("spawns") : new JsonArray();
            JsonObject spawn = new JsonObject();
            spawn.addProperty("x", player.getX());
            spawn.addProperty("y", player.getY());
            spawn.addProperty("z", player.getZ());
            spawn.addProperty("yaw", player.getYRot());
            spawn.addProperty("pitch", player.getXRot());
            spawn.addProperty("weight", 1);
            spawns.add(spawn);
            json.add("spawns", spawns);
        })) {
            return fail("msg.dn.mapcfg.save_failed", id);
        }
        return ok("msg.dn.mapcfg.spawn_added", id, list());
    }

    /** 在指定坐标直接放置一个出生点（26 期图形编辑器用；yaw/pitch 记 0、weight 1）。 */
    private static Result placeSpawn(String id, double x, double y, double z) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        if (!writeRaid(id, json -> {
            JsonArray spawns = json.has("spawns") && json.get("spawns").isJsonArray()
                    ? json.getAsJsonArray("spawns") : new JsonArray();
            JsonObject spawn = new JsonObject();
            spawn.addProperty("x", x);
            spawn.addProperty("y", y);
            spawn.addProperty("z", z);
            spawn.addProperty("yaw", 0.0D);
            spawn.addProperty("pitch", 0.0D);
            spawn.addProperty("weight", 1);
            spawns.add(spawn);
            json.add("spawns", spawns);
        })) {
            return fail("msg.dn.mapcfg.save_failed", id);
        }
        return ok("msg.dn.mapcfg.spawn_added", id, list());
    }

    private static Result deleteSpawn(String id, int index) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        RaidDefinition definition = MatchRegistry.byId(id).orElse(null);
        if (definition == null || definition.spawns().size() <= 1) {
            return fail("msg.dn.mapcfg.spawn_keep_one", id);
        }
        if (index < 0 || index >= definition.spawns().size()) {
            return fail("msg.dn.mapcfg.bad_index", Integer.toString(index));
        }
        if (!writeRaid(id, json -> {
            JsonArray spawns = json.getAsJsonArray("spawns");
            if (spawns != null && index < spawns.size()) {
                spawns.remove(index);
            }
        })) {
            return fail("msg.dn.mapcfg.save_failed", id);
        }
        return ok("msg.dn.mapcfg.spawn_deleted", id, list());
    }

    private static Result teleportSpawn(ServerPlayer player, String id, int index) {
        RaidDefinition definition = MatchRegistry.byId(id).orElse(null);
        if (definition == null || index < 0 || index >= definition.spawns().size()) {
            return fail("msg.dn.mapcfg.bad_index", Integer.toString(index));
        }
        RaidDefinition.SpawnPoint spawn = definition.spawns().get(index);
        ServerLevel level = level(player, definition.dimension());
        if (level == null) {
            return fail("msg.dn.mapcfg.bad_dimension", definition.dimension());
        }
        player.teleportTo(level, spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch());
        return ok("msg.dn.mapcfg.teleported", id, list());
    }

    // ------------------------------------------------------------------
    // 撤离点
    // ------------------------------------------------------------------

    private static Result addExtract(ServerPlayer player, String id) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        RaidDefinition definition = MatchRegistry.byId(id).orElse(null);
        if (definition == null || definition.extractPoints().size() >= MAX_EXTRACTS) {
            return fail("msg.dn.mapcfg.extract_full", id);
        }
        String pointId = newExtractId(id);
        if (pointId == null) {
            return fail("msg.dn.mapcfg.extract_full", id);
        }
        String dimension = definition.dimension();
        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        JsonObject point = ExtractPoint.defaultJson(pointId);
        point.addProperty("display_name", "撤离点 " + (definition.extractPoints().size() + 1));
        point.addProperty("dimension", dimension);
        point.addProperty("shape", "box");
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
        if (!writePoint(pointId, point)) {
            return fail("msg.dn.mapcfg.save_extract_failed", pointId);
        }
        if (!writeRaid(id, json -> {
            JsonArray extracts = json.has("extract_points") && json.get("extract_points").isJsonArray()
                    ? json.getAsJsonArray("extract_points") : new JsonArray();
            extracts.add(pointId);
            json.add("extract_points", extracts);
        })) {
            return fail("msg.dn.mapcfg.save_failed", id);
        }
        return ok("msg.dn.mapcfg.extract_added", pointId, list());
    }

    /** 在指定坐标直接放置一个默认 4×4×4 矩形撤离点（26 期图形编辑器用）。 */
    private static Result placeExtract(String id, double x, double y, double z) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        RaidDefinition definition = MatchRegistry.byId(id).orElse(null);
        if (definition == null || definition.extractPoints().size() >= MAX_EXTRACTS) {
            return fail("msg.dn.mapcfg.extract_full", id);
        }
        String pointId = newExtractId(id);
        if (pointId == null) {
            return fail("msg.dn.mapcfg.extract_full", id);
        }
        JsonObject point = ExtractPoint.defaultJson(pointId);
        point.addProperty("display_name", "撤离点 " + (definition.extractPoints().size() + 1));
        point.addProperty("dimension", definition.dimension());
        point.addProperty("shape", "box");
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
        if (!writePoint(pointId, point)) {
            return fail("msg.dn.mapcfg.save_extract_failed", pointId);
        }
        if (!writeRaid(id, json -> {
            JsonArray extracts = json.has("extract_points") && json.get("extract_points").isJsonArray()
                    ? json.getAsJsonArray("extract_points") : new JsonArray();
            extracts.add(pointId);
            json.add("extract_points", extracts);
        })) {
            return fail("msg.dn.mapcfg.save_failed", id);
        }
        return ok("msg.dn.mapcfg.extract_added", pointId, list());
    }

    private static Result deleteExtract(String id, String pointId) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        if (pointId == null || pointId.isBlank()) {
            return fail("msg.dn.mapcfg.bad_extract", "");
        }
        RaidDefinition definition = MatchRegistry.byId(id).orElse(null);
        if (definition == null || !referencesExtract(definition, pointId)) {
            return fail("msg.dn.mapcfg.bad_extract", pointId);
        }
        if (!writeRaid(id, json -> {
            removeString(json.getAsJsonArray("extract_points"), pointId);
            if (json.has("extract_probabilities") && json.get("extract_probabilities").isJsonObject()) {
                JsonObject probs = json.getAsJsonObject("extract_probabilities");
                probs.remove(pointId);
                if (probs.size() == 0) {
                    json.remove("extract_probabilities");
                }
            }
        })) {
            return fail("msg.dn.mapcfg.save_failed", id);
        }
        if (!referencedByOtherMap(id, pointId)) {
            writePointRemoval(pointId);
        }
        return ok("msg.dn.mapcfg.extract_deleted", pointId, list());
    }

    /** 35 期：打开某个出生点的「可用撤离点」开关表单。 */
    private static Result openSpawnExtract(ServerPlayer player, String id, int index) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        RaidDefinition definition = MatchRegistry.byId(id).orElse(null);
        if (definition == null || index < 0 || index >= definition.spawns().size()) {
            return fail("msg.dn.mapcfg.bad_spawn", String.valueOf(index));
        }
        ToolFormService.openAdminSpawn(player, id, index, "", "");
        return ok("msg.dn.mapcfg.loaded", "", list());
    }

    /** 34 期：打开管理员页的撤离点详细配置表单（保证该点只属于这个战局）。 */
    private static Result openExtractDetail(ServerPlayer player, String id, String pointId) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        if (pointId == null || pointId.isBlank() || !belongsTo(id, pointId)) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        String owned = ExtractOwnership.ensureOwned(id, pointId);
        ToolFormService.openAdminExtract(player, id, owned, "", "");
        return ok("msg.dn.mapcfg.loaded", "", list());
    }

    /** 撤离点是否被这张地图引用。 */
    private static boolean referencesExtract(RaidDefinition definition, String pointId) {
        return definition.extractPoints().contains(pointId);
    }

    /**
     * 撤离点是否属于这张地图——防止在 A 地图的面板里改 / 传送到 B 地图的点。
     *
     * <p>面板按 {@code mapId} 打开，但撤离点存在全局 {@code extract/points.json} 里，
     * 光凭 {@code ExtractConfig.byId(pointId)} 查得到就动手，等于任何一个地图面板都能改别人的点。</p>
     */
    private static boolean belongsTo(String mapId, String pointId) {
        if (mapId == null || pointId == null) {
            return false;
        }
        RaidDefinition definition = MatchRegistry.byId(mapId).orElse(null);
        return definition != null && referencesExtract(definition, pointId);
    }

    private static Result teleportExtract(ServerPlayer player, String id, String pointId) {
        if (!belongsTo(id, pointId)) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        ExtractPoint point = ExtractConfig.byId(pointId);
        if (point == null) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        ServerLevel level = level(player, point.dimension());
        if (level == null) {
            return fail("msg.dn.mapcfg.bad_dimension", point.dimension());
        }
        double x;
        double y;
        double z;
        if (point.shape() == ExtractShape.CYLINDER && point.cylinder() != null) {
            x = point.cylinder().x();
            y = point.cylinder().y();
            z = point.cylinder().z();
        } else if (point.box() != null) {
            x = (point.box().minX() + point.box().maxX()) / 2.0D;
            y = point.box().minY() + 0.5D;
            z = (point.box().minZ() + point.box().maxZ()) / 2.0D;
        } else {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        player.teleportTo(level, x, y, z, player.getYRot(), player.getXRot());
        return ok("msg.dn.mapcfg.teleported", id, list());
    }

    /**
     * 2D 图形编辑器用：只改矩形撤离点的一个角，另一个角保持不变。
     *
     * @param minCorner true 改 min 角、false 改 max 角；两个角自动按大小排序，
     *                  Y 至少补 3 格（与 A/B 记录一致）
     */
    private static Result setExtractBoxCorner(String id, String pointId,
                                              double x, double y, double z, boolean minCorner) {
        if (!belongsTo(id, pointId)) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        ExtractPoint point = ExtractConfig.byId(pointId);
        if (point == null) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        double ox;
        double oy;
        double oz;
        if (point.box() != null) {
            ox = minCorner ? point.box().maxX() : point.box().minX();
            oy = minCorner ? point.box().maxY() : point.box().minY();
            oz = minCorner ? point.box().maxZ() : point.box().minZ();
        } else if (point.cylinder() != null) {
            ox = point.cylinder().x() + (minCorner ? point.cylinder().radius() : -point.cylinder().radius());
            oy = point.cylinder().y() + (minCorner ? point.cylinder().height() : 0.0D);
            oz = point.cylinder().z() + (minCorner ? point.cylinder().radius() : -point.cylinder().radius());
        } else {
            ox = x;
            oy = y;
            oz = z;
        }
        double minY = Math.min(y, oy);
        double maxY = Math.max(y, oy);
        if (maxY - minY < 3.0D) {
            maxY = minY + 3.0D;
        }
        final double boxMinX = Math.min(x, ox);
        final double boxMaxX = Math.max(x, ox);
        final double boxMinY = minY;
        final double boxMaxY = maxY;
        final double boxMinZ = Math.min(z, oz);
        final double boxMaxZ = Math.max(z, oz);
        boolean saved = mutatePoint(pointId, json -> {
            json.addProperty("shape", "box");
            json.addProperty("enabled", true);
            JsonObject box = new JsonObject();
            box.addProperty("min_x", boxMinX);
            box.addProperty("min_y", boxMinY);
            box.addProperty("min_z", boxMinZ);
            box.addProperty("max_x", boxMaxX);
            box.addProperty("max_y", boxMaxY);
            box.addProperty("max_z", boxMaxZ);
            json.add("box", box);
        });
        return saved ? ok("msg.dn.mapcfg.extract_saved", pointId, list())
                : fail("msg.dn.mapcfg.save_extract_failed", pointId);
    }

    /** 2D 图形编辑器用：按中心移动矩形撤离点，长宽高保持不变（y 视为新的 minY）。 */
    private static Result setExtractBoxCenter(String id, String pointId,
                                              double x, double y, double z) {
        if (!belongsTo(id, pointId)) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        ExtractPoint point = ExtractConfig.byId(pointId);
        if (point == null) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        double width;
        double depth;
        double height;
        if (point.box() != null) {
            width = point.box().maxX() - point.box().minX();
            depth = point.box().maxZ() - point.box().minZ();
            height = point.box().maxY() - point.box().minY();
        } else if (point.cylinder() != null) {
            width = point.cylinder().radius() * 2.0D;
            depth = point.cylinder().radius() * 2.0D;
            height = point.cylinder().height();
        } else {
            width = 4.0D;
            depth = 4.0D;
            height = 3.0D;
        }
        if (height < 3.0D) {
            height = 3.0D;
        }
        final double boxMinX = x - width / 2.0D;
        final double boxMaxX = x + width / 2.0D;
        final double boxMinY = y;
        final double boxMaxY = y + height;
        final double boxMinZ = z - depth / 2.0D;
        final double boxMaxZ = z + depth / 2.0D;
        boolean saved = mutatePoint(pointId, json -> {
            json.addProperty("shape", "box");
            json.addProperty("enabled", true);
            JsonObject box = new JsonObject();
            box.addProperty("min_x", boxMinX);
            box.addProperty("min_y", boxMinY);
            box.addProperty("min_z", boxMinZ);
            box.addProperty("max_x", boxMaxX);
            box.addProperty("max_y", boxMaxY);
            box.addProperty("max_z", boxMaxZ);
            json.add("box", box);
        });
        return saved ? ok("msg.dn.mapcfg.extract_saved", pointId, list())
                : fail("msg.dn.mapcfg.save_extract_failed", pointId);
    }

    private static Result setExtractShape(String id, String pointId, String shape) {
        ExtractShape target = ExtractShape.byId(shape);
        if (target == null) {
            return fail("msg.dn.mapcfg.bad_shape", shape == null ? "" : shape);
        }
        if (!belongsTo(id, pointId)) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        ExtractPoint point = ExtractConfig.byId(pointId);
        if (point == null) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        boolean saved = mutatePoint(pointId, json -> {
            json.addProperty("shape", target.id());
            if (target == ExtractShape.BOX) {
                if (!json.has("box") || !json.get("box").isJsonObject()) {
                    ExtractPoint.Box old = point.box();
                    ExtractPoint.Cylinder cylinder = point.cylinder();
                    JsonObject box = new JsonObject();
                    if (old != null) {
                        box = old.toJson();
                    } else {
                        double cx = cylinder == null ? 0.0D : cylinder.x();
                        double cy = cylinder == null ? 64.0D : cylinder.y();
                        double cz = cylinder == null ? 0.0D : cylinder.z();
                        double r = cylinder == null ? 4.0D : Math.max(1.0D, cylinder.radius());
                        box.addProperty("min_x", cx - r);
                        box.addProperty("min_y", cy);
                        box.addProperty("min_z", cz - r);
                        box.addProperty("max_x", cx + r);
                        box.addProperty("max_y", cy + (cylinder == null ? 8.0D : cylinder.height()));
                        box.addProperty("max_z", cz + r);
                    }
                    json.add("box", box);
                }
            } else {
                if (!json.has("cylinder") || !json.get("cylinder").isJsonObject()) {
                    ExtractPoint.Box box = point.box();
                    ExtractPoint.Cylinder old = point.cylinder();
                    JsonObject cylinder = new JsonObject();
                    if (old != null) {
                        cylinder = old.toJson();
                    } else {
                        double cx = box == null ? 0.0D : (box.minX() + box.maxX()) / 2.0D;
                        double cy = box == null ? 64.0D : box.minY();
                        double cz = box == null ? 0.0D : (box.minZ() + box.maxZ()) / 2.0D;
                        cylinder.addProperty("x", cx);
                        cylinder.addProperty("y", cy);
                        cylinder.addProperty("z", cz);
                        cylinder.addProperty("radius", 8.0D);
                        cylinder.addProperty("height", 16.0D);
                    }
                    json.add("cylinder", cylinder);
                }
            }
        });
        return saved ? ok("msg.dn.mapcfg.extract_saved", pointId, list())
                : fail("msg.dn.mapcfg.save_extract_failed", pointId);
    }

    private static Result extractCornerA(ServerPlayer player, String id, String pointId) {
        if (!belongsTo(id, pointId)) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        EXTRACT_PENDING.put(player.getUUID(), new ExtractCorner(pointId,
                player.level().dimension().location().toString(),
                player.getX(), player.getY(), player.getZ()));
        return ok("msg.dn.mapcfg.extract_a", pointId, list());
    }

    private static Result extractCornerB(ServerPlayer player, String id, String pointId) {
        if (!belongsTo(id, pointId)) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        ExtractCorner a = EXTRACT_PENDING.get(player.getUUID());
        if (a == null || !a.pointId().equals(pointId)) {
            return fail("msg.dn.mapcfg.extract_need_a", pointId == null ? "" : pointId);
        }
        String dim = player.level().dimension().location().toString();
        if (!a.dimension().equals(dim)) {
            return fail("msg.dn.mapcfg.dim_mismatch", a.dimension() + " / " + dim);
        }
        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        // 0.6.10：A/B 通常都站在脚下，两个 y 相同会让盒子变成 0 高——
        // 表现就是「没有边框、也撤不了」。至少向上补 3 格。
        double minY = Math.min(a.y(), y);
        double maxY = Math.max(a.y(), y);
        if (maxY - minY < 3.0D) {
            maxY = minY + 3.0D;
        }
        double fy = minY;
        double ty = maxY;
        boolean saved = mutatePoint(pointId, json -> {
            json.addProperty("shape", "box");
            json.addProperty("dimension", dim);
            json.addProperty("enabled", true);
            JsonObject box = new JsonObject();
            box.addProperty("min_x", Math.min(a.x(), x));
            box.addProperty("min_y", fy);
            box.addProperty("min_z", Math.min(a.z(), z));
            box.addProperty("max_x", Math.max(a.x(), x));
            box.addProperty("max_y", ty);
            box.addProperty("max_z", Math.max(a.z(), z));
            json.add("box", box);
        });
        if (!saved) {
            return fail("msg.dn.mapcfg.save_extract_failed", pointId);
        }
        EXTRACT_PENDING.remove(player.getUUID());
        return ok("msg.dn.mapcfg.extract_b", pointId, list());
    }

    private static Result setExtractCenter(ServerPlayer player, String id, String pointId) {
        if (!belongsTo(id, pointId)) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        ExtractPoint point = ExtractConfig.byId(pointId);
        if (point == null) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        double radius = point.cylinder() == null ? 8.0D : point.cylinder().radius();
        double height = point.cylinder() == null ? 16.0D : point.cylinder().height();
        boolean saved = mutatePoint(pointId, json -> {
            json.addProperty("shape", "cylinder");
            json.addProperty("dimension", player.level().dimension().location().toString());
            json.addProperty("enabled", true);
            JsonObject cylinder = new JsonObject();
            cylinder.addProperty("x", player.getX());
            cylinder.addProperty("y", player.getY());
            cylinder.addProperty("z", player.getZ());
            cylinder.addProperty("radius", radius);
            cylinder.addProperty("height", height);
            json.add("cylinder", cylinder);
        });
        return saved ? ok("msg.dn.mapcfg.extract_center", pointId, list())
                : fail("msg.dn.mapcfg.save_extract_failed", pointId);
    }

    /** 设置撤离点出现概率（0..1；≥0.999 视为必出，写盘时去掉该键）。写进战局定义 extract_probabilities。 */
    private static Result setExtractChance(String id, String pointId, double value) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        if (!belongsTo(id, pointId)) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        double chance = Math.max(0.0D, Math.min(1.0D, value));
        boolean clear = chance >= 0.999D;
        if (!writeRaid(id, json -> {
            JsonObject probs = json.has("extract_probabilities")
                    && json.get("extract_probabilities").isJsonObject()
                    ? json.getAsJsonObject("extract_probabilities") : new JsonObject();
            if (clear) {
                probs.remove(pointId);
            } else {
                probs.addProperty(pointId, chance);
            }
            if (probs.size() == 0) {
                json.remove("extract_probabilities");
            } else {
                json.add("extract_probabilities", probs);
            }
        })) {
            return fail("msg.dn.mapcfg.save_failed", id);
        }
        return ok("msg.dn.mapcfg.extract_chance", id, list());
    }

    private static Result setExtractRadius(String id, String pointId, double value) {
        if (!belongsTo(id, pointId)) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        ExtractPoint point = ExtractConfig.byId(pointId);
        if (point == null) {
            return fail("msg.dn.mapcfg.bad_extract", pointId == null ? "" : pointId);
        }
        double radius = Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, value));
        boolean saved = mutatePoint(pointId, json -> {
            json.addProperty("shape", "cylinder");
            JsonObject cylinder = json.has("cylinder") && json.get("cylinder").isJsonObject()
                    ? json.getAsJsonObject("cylinder") : new JsonObject();
            if (!cylinder.has("x")) {
                cylinder.addProperty("x", point.box() == null ? 0.0D
                        : (point.box().minX() + point.box().maxX()) / 2.0D);
                cylinder.addProperty("y", point.box() == null ? 64.0D : point.box().minY());
                cylinder.addProperty("z", point.box() == null ? 0.0D
                        : (point.box().minZ() + point.box().maxZ()) / 2.0D);
                cylinder.addProperty("height", 16.0D);
            }
            cylinder.addProperty("radius", radius);
            json.add("cylinder", cylinder);
        });
        return saved ? ok("msg.dn.mapcfg.extract_radius", pointId, list())
                : fail("msg.dn.mapcfg.save_extract_failed", pointId);
    }

    /** 队伍数量上限 / 每队人数上限（用户 m01479），写回 {@code team.max_teams|max_size}。 */
    private static Result setTeamLimit(String id, String key, int value) {
        if (id == null || MatchRegistry.byId(id).isEmpty()) {
            return fail("msg.dn.mapcfg.not_found", id == null ? "" : id);
        }
        RaidDefinition definition = MatchRegistry.byId(id).orElse(null);
        if (definition == null) {
            return fail("msg.dn.mapcfg.not_found", id);
        }
        int min = "max_teams".equals(key) ? definition.team().minTeams() : definition.team().minSize();
        int clamped = Math.max(min, Math.min(1024, value));
        boolean saved = writeRaid(id, json -> {
            JsonObject team = json.has("team") && json.get("team").isJsonObject()
                    ? json.getAsJsonObject("team") : new JsonObject();
            if (!team.has("min_teams")) {
                team.addProperty("min_teams", definition.team().minTeams());
            }
            if (!team.has("min_size")) {
                team.addProperty("min_size", definition.team().minSize());
            }
            if (!team.has("queue_min_wait_seconds")) {
                team.addProperty("queue_min_wait_seconds", definition.team().queueMinWaitSeconds());
            }
            team.addProperty(key, clamped);
            json.add("team", team);
        });
        return saved ? ok("msg.dn.mapcfg.saved", id, list())
                : fail("msg.dn.mapcfg.save_failed", id);
    }

    // ------------------------------------------------------------------
    // 写盘
    // ------------------------------------------------------------------

    private static boolean writeRaid(String id, java.util.function.Consumer<JsonObject> mutator) {
        Path file = MatchRegistry.raidsDir().resolve(id + ".json");
        if (!Files.isRegularFile(file)) {
            return false;
        }
        JsonObject json = JsonConfigWriter.readJson(file);
        if (json == null) {
            return false;
        }
        mutator.accept(json);
        RaidDefinition parsed = RaidDefinition.fromJson(json, id);
        if (parsed == null) {
            return false;
        }
        if (!writeVerified(file, json)) {
            return false;
        }
        MatchRegistry.reload();
        return true;
    }

    private static boolean mutatePoint(String pointId, java.util.function.Consumer<JsonObject> mutator) {
        if (pointId == null || ExtractConfig.byId(pointId) == null) {
            return false;
        }
        JsonObject root = JsonConfigWriter.readJson(ExtractConfig.standardPath());
        if (root == null) {
            return false;
        }
        JsonObject points = root.has("points") && root.get("points").isJsonObject()
                ? root.getAsJsonObject("points") : null;
        if (points == null || !points.has(pointId) || !points.get(pointId).isJsonObject()) {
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

    private static boolean writePoint(String pointId, JsonObject pointJson) {
        JsonObject root = JsonConfigWriter.readJson(ExtractConfig.standardPath());
        if (root == null) {
            return false;
        }
        JsonObject points = root.has("points") && root.get("points").isJsonObject()
                ? root.getAsJsonObject("points") : new JsonObject();
        points.add(pointId, pointJson);
        root.add("points", points);
        if (!writeVerified(ExtractConfig.standardPath(), root)) {
            return false;
        }
        ExtractConfig.reload();
        return true;
    }

    private static void writePointRemoval(String pointId) {
        JsonObject root = JsonConfigWriter.readJson(ExtractConfig.standardPath());
        if (root == null) {
            return;
        }
        JsonObject points = root.has("points") && root.get("points").isJsonObject()
                ? root.getAsJsonObject("points") : null;
        if (points == null) {
            return;
        }
        points.remove(pointId);
        if (!writeVerified(ExtractConfig.standardPath(), root)) {
            return;
        }
        ExtractConfig.reload();
    }

    /**
     * 写盘 + 回读校验（AGENTS.md §3 第 3 条：{@link JsonConfigWriter} 吞 {@code IOException}，
     * 写完必须回读确认文件真在、真能解析、内容与期望一致）。
     *
     * <p>期望值先按「写出去再读回来」重新解析一遍再比：内存里的 float（如出生点 {@code yaw}
     * 的 {@code 89.24995f}）写成 {@code 89.24995} 后，回读得到的是十进制数
     * （doubleValue {@code 89.24995}），而 {@link com.google.gson.JsonPrimitive#equals}
     * 按 doubleValue 比，会把它和 float 的 {@code 89.24994659423828} 判成不相等，
     * 导致「写成功 + 回读失败」（19期反馈：添加出生点报保存失败、日志刷回读不一致）。</p>
     */
    private static boolean writeVerified(Path file, JsonObject expected) {
        JsonConfigWriter.writeJsonNow(file, expected);
        JsonObject back = JsonConfigWriter.readJson(file);
        if (back == null) {
            DeltaNexus.LOGGER.warn("[DN] 配置回读失败 {}", file);
            return false;
        }
        JsonElement normalized = JsonParser.parseString(expected.toString());
        if (!back.equals(normalized)) {
            DeltaNexus.LOGGER.warn("[DN] 配置回读内容不一致 {}", file);
            return false;
        }
        return true;
    }

    private static boolean referencedByOtherMap(String mapId, String pointId) {
        for (RaidDefinition definition : MatchRegistry.all().values()) {
            if (definition.id().equals(mapId)) {
                continue;
            }
            if (definition.extractPoints().contains(pointId)) {
                return true;
            }
        }
        return false;
    }

    private static String newExtractId(String mapId) {
        for (int i = 1; i <= MAX_EXTRACTS; i++) {
            String candidate = mapId + "_ex_" + i;
            if (candidate.length() > 64) {
                candidate = "ex_" + i;
            }
            if (ExtractConfig.byId(candidate) == null) {
                return candidate;
            }
        }
        return null;
    }

    private static ServerLevel level(ServerPlayer player, String dimension) {
        try {
            ResourceLocation location = ResourceLocation.tryParse(dimension);
            if (location == null || player.server == null) {
                return null;
            }
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, location);
            return player.server.getLevel(key);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static void removeString(JsonArray array, String value) {
        if (array == null) {
            return;
        }
        for (int i = array.size() - 1; i >= 0; i--) {
            JsonElement element = array.get(i);
            if (element != null && element.isJsonPrimitive()
                    && value.equals(element.getAsString())) {
                array.remove(i);
            }
        }
    }

    private static String normalizeId(String raw) {
        if (raw == null) {
            return null;
        }
        String id = raw.trim().toLowerCase(Locale.ROOT);
        return ID_PATTERN.matcher(id).matches() ? id : null;
    }

    private static String clamp(String value, int max) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    private static Result ok(String key, String arg, List<MapEntry> entries) {
        return new Result(true, key, arg == null ? "" : arg, entries);
    }

    private static Result fail(String key, String arg) {
        return new Result(false, key, arg == null ? "" : arg, list());
    }

    /** 31期 P2：从 {@code C2SMapConfigActionPacket} 迁入的视图映射（包只负责编解码）。 */
    public static List<S2CMapConfigPacket.Entry> map(List<MapEntry> entries) {

        java.util.List<S2CMapConfigPacket.Entry> out = new java.util.ArrayList<>();
        if (entries != null) {
            for (MapConfigService.MapEntry entry : entries) {
                java.util.List<S2CMapConfigPacket.SpawnInfo> spawns = new java.util.ArrayList<>();
                for (MapConfigService.SpawnView spawn : entry.spawnList()) {
                    spawns.add(new S2CMapConfigPacket.SpawnInfo(
                            spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch(), spawn.weight(),
                            spawn.extractPoints()));
                }
                java.util.List<S2CMapConfigPacket.ExtractInfo> extracts = new java.util.ArrayList<>();
                for (MapConfigService.ExtractView extract : entry.extractList()) {
                    extracts.add(new S2CMapConfigPacket.ExtractInfo(
                            extract.id(), extract.name(), extract.dimension(), extract.shape(),
                            extract.minX(), extract.minY(), extract.minZ(),
                            extract.maxX(), extract.maxY(), extract.maxZ(),
                            extract.centerX(), extract.centerY(), extract.centerZ(),
                            extract.radius(), extract.height(), extract.enabled(),
                            extract.probability()));
                }
                out.add(new S2CMapConfigPacket.Entry(
                        entry.id(), entry.name(), entry.dimension(), entry.enabled(),
                        entry.hasBounds(), entry.minX(), entry.minY(), entry.minZ(),
                        entry.maxX(), entry.maxY(), entry.maxZ(),
                        entry.teamMaxTeams(), entry.teamMaxSize(),
                        entry.spawns(), entry.extracts(), entry.running(),
                        java.util.List.copyOf(spawns), java.util.List.copyOf(extracts)));
            }
        }
        return out;
    }
}
