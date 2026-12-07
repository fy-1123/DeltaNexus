package com.deltanexus.system.config.scene;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.deltanexus.system.extract.ExtractConfig;
import com.deltanexus.system.extract.ExtractPoint;
import com.deltanexus.system.extract.ExtractShape;
import com.deltanexus.system.match.bomb.BombCatalog;
import com.deltanexus.system.match.bomb.BombDefinition;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.PointMarkersTypes;
import com.deltanexus.system.network.packet.PointMarkersTypes.MarkerPoint;
import com.deltanexus.system.network.packet.S2CConfigScenePacket;
import com.deltanexus.system.network.packet.S2CConfigScenePacket.FieldHint;
import com.deltanexus.system.network.packet.S2CConfigScenePacket.WorldObject;
import com.deltanexus.system.tool.PointMarkerService;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * 配置场景服务（B12-E）：把「配置里的世界空间对象」翻译成「世界里能看见的东西」。
 *
 * <p><b>为什么需要它</b>：用户 m17407 的原话是「填表单只比写指令好一点点」。
 * 根因不是表单不好用，而是<b>表单把空间问题变成了数字问题</b>：
 * 「这个撤离点放在这儿合适吗」被翻译成「min_x = 100、max_x = 120」，
 * 而玩家真正想问的是「走过去看看那块地」。表单永远回答不了后者。</p>
 *
 * <p>这个类不做界面，只做翻译：给一个场景 id，吐一串
 * {@link WorldObject}（位置 + 几何 + 人话）与 {@link FieldHint}（表单行 ↔ 世界对象）。
 * 客户端拿到后在世界上画出来，玩家一边看一边改。</p>
 *
 * <p><b>场景 id 约定</b>：</p>
 * <ul>
 *   <li>{@code extract} —— 全部撤离点（含 box / cylinder 范围）；</li>
 *   <li>{@code raid:<战局id>} —— 某个战局的出生点、引用的撤离点、刷兵点；</li>
 *   <li>{@code bomb:<爆破id>} —— 某个爆破战局的双方出生点、购买区、安放/拆包点位组；</li>
 *   <li>{@code spawner} —— 全部刷兵点（跨战局）。</li>
 * </ul>
 *
 * <p><b>权限</b>：与「点位显示」共用 {@link PointMarkerService#REQUIRED_PERMISSION}（OP 2）——
 * 两者都是「看见服务端配置」的能力。不足时静默下发空场景（客户端清屏）并给一条提示；
 * <b>不回错误码</b>，因为界面已经在打开了，报错只会让玩家以为界面坏了。</p>
 *
 * <p><b>为什么不缓存</b>：配置随时可能被改（表单保存、Web 编辑、指令），
 * 缓存的代价是「玩家改了但画面上还是旧的」，那比慢一点糟得多。一次场景构建
 * 只遍历几十个对象，开销远小于一次网络往返。</p>
 */
public final class ConfigSceneService {

    /** 场景前缀：撤离点（无参数）。 */
    public static final String SCENE_EXTRACT = "extract";

    /** 场景前缀：战局（{@code raid:<id>}）。 */
    public static final String SCENE_RAID_PREFIX = "raid:";

    /** 场景前缀：爆破（{@code bomb:<id>}）。 */
    public static final String SCENE_BOMB_PREFIX = "bomb:";

    /** 场景前缀：刷兵点（无参数）。 */
    public static final String SCENE_SPAWNER = "spawner";

    /** 提示：权限不足。 */
    public static final String KEY_DENIED = "msg.dn.scene.denied";

    /** 提示：场景已构建（带对象数量）。 */
    public static final String KEY_BUILT = "msg.dn.scene.built";

    /** 提示：未知场景。 */
    public static final String KEY_UNKNOWN = "msg.dn.scene.unknown";

    /** 提示：战局 / 爆破不存在。 */
    public static final String KEY_NOT_FOUND = "msg.dn.scene.not_found";

    /** 颜色：撤离点（绿，与 {@code ExtractRangeRenderer} 的可用色一致）。 */
    public static final int COLOR_EXTRACT = 0xFF4CAF50;

    /** 颜色：未启用的对象（灰）。 */
    public static final int COLOR_UNSET = 0xFF9E9E9E;

    /** 颜色：出生点（金）。 */
    public static final int COLOR_SPAWN = 0xFFFFC107;

    /** 颜色：刷兵点（灰蓝）。 */
    public static final int COLOR_SPAWNER = 0xFF78909C;

    /** 颜色：炸弹相关（红）。 */
    public static final int COLOR_BOMB = 0xFFE53935;

    /** 颜色：购买区（琥珀）。 */
    public static final int COLOR_BUY = 0xFFFFB300;

    /** 每个玩家当前的场景 id（用于重登/切维度后重新推送）。 */
    private static final Map<UUID, String> CURRENT = new ConcurrentHashMap<>();

    private ConfigSceneService() {
    }

    /**
     * 进入 / 离开配置场景。
     *
     * <p>{@code scene} 为空 = 离开（下发空场景，客户端清屏并停止渲染）。</p>
     *
     * @param player 玩家（null → 忽略）
     * @param scene  场景 id
     */
    public static void enter(ServerPlayer player, String scene) {
        if (player == null) {
            return;
        }
        String wanted = scene == null ? "" : scene.trim();
        if (wanted.isEmpty()) {
            CURRENT.remove(player.getUUID());
            PacketHandler.sendToPlayer(player, S2CConfigScenePacket.empty());
            return;
        }
        if (!PointMarkerService.hasAccess(player)) {
            // 不下发任何数据，也不留状态：权限被收回后不该还能看到旧场景
            CURRENT.remove(player.getUUID());
            PacketHandler.sendToPlayer(player, S2CConfigScenePacket.empty());
            player.sendSystemMessage(Component.translatable(KEY_DENIED));
            return;
        }
        CURRENT.put(player.getUUID(), wanted);
        PacketHandler.sendToPlayer(player, build(player, wanted));
    }

    /**
     * 玩家换维度 / 重登后重推当前场景（几何是绝对坐标，维度不对就不该画）。
     *
     * @param player 玩家
     */
    public static void refresh(ServerPlayer player) {
        if (player == null) {
            return;
        }
        String scene = CURRENT.get(player.getUUID());
        if (scene == null || scene.isEmpty()) {
            return;
        }
        PacketHandler.sendToPlayer(player, build(player, scene));
    }

    /**
     * 清掉某个玩家的场景状态（掉线 / 退出时调用）。
     *
     * @param playerId 玩家 UUID
     */
    public static void forget(UUID playerId) {
        if (playerId != null) {
            CURRENT.remove(playerId);
        }
    }

    /** 清空全部状态（测试用）。 */
    public static void clearForTests() {
        CURRENT.clear();
    }

    /**
     * @param playerId 玩家 UUID
     * @return 该玩家当前场景 id（空串 = 无）
     */
    public static String currentScene(UUID playerId) {
        String scene = playerId == null ? null : CURRENT.get(playerId);
        return scene == null ? "" : scene;
    }

    /**
     * 构建场景（纯函数，测试可直接调）。
     *
     * @param player 玩家（取维度与所在服务器）
     * @param scene  场景 id
     * @return 包体（永不 null；未知场景 → 空包 + 一条提示）
     */
    public static S2CConfigScenePacket build(ServerPlayer player, String scene) {
        if (player == null || scene == null || scene.isEmpty()) {
            return S2CConfigScenePacket.empty();
        }
        String id = scene.toLowerCase(Locale.ROOT);
        Builder builder = new Builder();
        if (SCENE_EXTRACT.equals(id)) {
            appendExtract(builder);
        } else if (id.startsWith(SCENE_RAID_PREFIX)) {
            if (!appendRaid(builder, player, scene.substring(SCENE_RAID_PREFIX.length()))) {
                player.sendSystemMessage(Component.translatable(KEY_NOT_FOUND, scene));
                return S2CConfigScenePacket.empty();
            }
        } else if (id.startsWith(SCENE_BOMB_PREFIX)) {
            if (!appendBomb(builder, player, scene.substring(SCENE_BOMB_PREFIX.length()))) {
                player.sendSystemMessage(Component.translatable(KEY_NOT_FOUND, scene));
                return S2CConfigScenePacket.empty();
            }
        } else if (SCENE_SPAWNER.equals(id)) {
            appendSpawner(builder, player);
        } else {
            player.sendSystemMessage(Component.translatable(KEY_UNKNOWN, scene));
            return S2CConfigScenePacket.empty();
        }
        S2CConfigScenePacket packet = builder.build(scene);
        player.sendSystemMessage(Component.translatable(KEY_BUILT, packet.objects().size()));
        return packet;
    }

    // ------------------------------------------------------------------
    // 各场景
    // ------------------------------------------------------------------

    /** 全部撤离点：每个点一个对象（box / cylinder），并给出「表单第 i 项」的映射。 */
    private static void appendExtract(Builder builder) {
        Map<String, ExtractPoint> points = ExtractConfig.points();
        if (points == null || points.isEmpty()) {
            return;
        }
        int index = 0;
        for (Map.Entry<String, ExtractPoint> entry : points.entrySet()) {
            ExtractPoint point = entry.getValue();
            if (point == null) {
                continue;
            }
            int flag = point.enabled() ? 0 : WorldObject.FLAG_UNSET;
            if (!geometryValid(point)) {
                flag |= WorldObject.FLAG_BROKEN;
            }
            builder.add(shapeOf(point), point, entry.getKey(), "gui.dn.scene.note.extract",
                    flag, point.enabled() ? COLOR_EXTRACT : COLOR_UNSET);
            builder.hint("extract_points[" + index + "]", builder.size() - 1,
                    "gui.dn.scene.hint.extract_point");
            index++;
        }
    }

    /** 某个战局：出生点（点）+ 引用的撤离点（范围）+ 刷兵组（点）。 */
    private static boolean appendRaid(Builder builder, ServerPlayer player, String raidId) {
        String wanted = raidId == null ? "" : raidId.trim();
        if (wanted.isEmpty()) {
            return false;
        }
        RaidDefinition raid = MatchRegistry.byId(wanted).orElse(null);
        if (raid == null) {
            return false;
        }
        // 出生点
        List<RaidDefinition.SpawnPoint> spawns = raid.spawns();
        for (int i = 0; i < spawns.size(); i++) {
            RaidDefinition.SpawnPoint spawn = spawns.get(i);
            if (spawn == null) {
                continue;
            }
            builder.addPoint(spawn.x(), spawn.y(), spawn.z(),
                    "spawns[" + i + "]", "gui.dn.scene.note.spawn", 0, COLOR_SPAWN);
            builder.hint("spawns[" + i + "]", builder.size() - 1, "gui.dn.scene.hint.spawn");
        }
        // 引用的撤离点（只画这个战局真正用到的）
        Map<String, ExtractPoint> allPoints = ExtractConfig.points();
        for (String pointId : raid.extractPoints()) {
            ExtractPoint point = allPoints == null ? null : allPoints.get(pointId);
            if (point == null) {
                continue;
            }
            builder.add(shapeOf(point), point, pointId, "gui.dn.scene.note.extract",
                    0, COLOR_EXTRACT);
            builder.hint("extract_points", builder.size() - 1, "gui.dn.scene.hint.extract_point");
        }
        // 刷兵组（组名 → 点位）
        for (String group : raid.spawner().groups()) {
            appendSpawnerGroup(builder, player, group);
        }
        return true;
    }

    /** 某个爆破战局：双方出生点、购买区、安放 / 拆包点位组。 */
    private static boolean appendBomb(Builder builder, ServerPlayer player, String bombId) {
        String wanted = bombId == null ? "" : bombId.trim();
        if (wanted.isEmpty()) {
            return false;
        }
        BombDefinition bomb = BombCatalog.byId(wanted).orElse(null);
        if (bomb == null) {
            return false;
        }
        appendBombTeam(builder, "attacker", bomb.attacker());
        appendBombTeam(builder, "defender", bomb.defender());
        for (String group : bomb.plantPointGroups()) {
            appendSpawnerGroup(builder, player, group);
        }
        for (String group : bomb.defusePointGroups()) {
            appendSpawnerGroup(builder, player, group);
        }
        return true;
    }

    private static void appendBombTeam(Builder builder, String prefix, BombDefinition.TeamSpawns team) {
        if (team == null) {
            return;
        }
        List<BombDefinition.SpawnPoint> spawns = team.spawns();
        for (int i = 0; i < spawns.size(); i++) {
            BombDefinition.SpawnPoint spawn = spawns.get(i);
            if (spawn == null) {
                continue;
            }
            String path = prefix + ".spawns[" + i + "]";
            builder.addPoint(spawn.x(), spawn.y(), spawn.z(), path,
                    "gui.dn.scene.note.spawn", 0, COLOR_SPAWN);
            builder.hint(path, builder.size() - 1, "gui.dn.scene.hint.spawn");
        }
        BombDefinition.BuyZone zone = team.buyZone();
        if (zone != null && zone.enabled()) {
            builder.addBox(zone.minX(), zone.minY(), zone.minZ(),
                    zone.maxX(), zone.maxY(), zone.maxZ(),
                    prefix + ".buy_zone", "gui.dn.scene.note.buy_zone", 0, COLOR_BUY);
            builder.hint(prefix + ".buy_zone", builder.size() - 1, "gui.dn.scene.hint.buy_zone");
        }
    }

    /** 全部刷兵点（跨战局）。 */
    private static void appendSpawner(Builder builder, ServerPlayer player) {
        for (MarkerPoint point : spawnerPoints(player)) {
            builder.addPoint(point.x(), point.y(), point.z(), point.label(),
                    "gui.dn.scene.note.spawner", 0, COLOR_SPAWNER);
            builder.hint("spawner_groups", builder.size() - 1, "gui.dn.scene.hint.spawner");
        }
    }

    private static void appendSpawnerGroup(Builder builder, ServerPlayer player, String group) {
        if (group == null || group.isBlank()) {
            return;
        }
        for (MarkerPoint point : spawnerPoints(player)) {
            if (!group.equals(point.label())) {
                continue;
            }
            builder.addPoint(point.x(), point.y(), point.z(), point.label(),
                    "gui.dn.scene.note.spawner", 0, COLOR_SPAWNER);
            builder.hint("spawner_groups", builder.size() - 1, "gui.dn.scene.hint.spawner");
        }
    }

    // ------------------------------------------------------------------
    // 数据适配
    // ------------------------------------------------------------------

    /** 撤离点几何是否可用（box 六轴有效 / cylinder 半径与高度 > 0）。 */
    static boolean geometryValid(ExtractPoint point) {
        if (point == null) {
            return false;
        }
        if (point.shape() == ExtractShape.BOX) {
            ExtractPoint.Box box = point.box();
            return box != null && box.maxX() > box.minX()
                    && box.maxY() > box.minY() && box.maxZ() > box.minZ();
        }
        if (point.shape() == ExtractShape.CYLINDER) {
            ExtractPoint.Cylinder cylinder = point.cylinder();
            return cylinder != null && cylinder.radius() > 0.0D && cylinder.height() > 0.0D;
        }
        return false;
    }

    /** 撤离点 → 形状常量。 */
    static int shapeOf(ExtractPoint point) {
        if (point == null) {
            return S2CConfigScenePacket.SHAPE_POINT;
        }
        if (point.shape() == ExtractShape.BOX) {
            return S2CConfigScenePacket.SHAPE_BOX;
        }
        if (point.shape() == ExtractShape.CYLINDER) {
            return S2CConfigScenePacket.SHAPE_CYLINDER;
        }
        return S2CConfigScenePacket.SHAPE_POINT;
    }

    /** 刷兵点：走既有的点位收集器，避免另写一套世界存档读取。 */
    private static List<MarkerPoint> spawnerPoints(ServerPlayer player) {
        List<MarkerPoint> all = new ArrayList<>();
        MinecraftServer server = player == null ? null : player.server;
        if (server == null) {
            return all;
        }
        for (ServerLevel level : server.getAllLevels()) {
            for (MarkerPoint point : PointMarkerService.collect(level)) {
                if (point.type() == PointMarkersTypes.TYPE_SPAWNER) {
                    all.add(point);
                }
            }
        }
        return all;
    }

    /** 构建器：攒对象与字段提示，顺便把几何分量拆成六个 double。 */
    private static final class Builder {

        private final List<WorldObject> objects = new ArrayList<>();
        private final List<FieldHint> fields = new ArrayList<>();

        int size() {
            return objects.size();
        }

        void add(int shape, ExtractPoint point, String label, String noteKey, int flag, int color) {
            if (point == null) {
                return;
            }
            double[] geometry = geometryOf(point);
            objects.add(new WorldObject(shape,
                    geometry[0], geometry[1], geometry[2],
                    geometry[3], geometry[4], geometry[5],
                    label, noteKey, color, flag));
        }

        void addPoint(double x, double y, double z, String label, String noteKey,
                      int flag, int color) {
            objects.add(new WorldObject(S2CConfigScenePacket.SHAPE_POINT,
                    x, y, z, 0.0D, 0.0D, 0.0D, label, noteKey, color, flag));
        }

        void addBox(double minX, double minY, double minZ,
                    double maxX, double maxY, double maxZ,
                    String label, String noteKey, int flag, int color) {
            objects.add(new WorldObject(S2CConfigScenePacket.SHAPE_BOX,
                    minX, minY, minZ, maxX, maxY, maxZ, label, noteKey, color, flag));
        }

        void hint(String path, int index, String noteKey) {
            fields.add(new FieldHint(path, index, noteKey));
        }

        S2CConfigScenePacket build(String scene) {
            return new S2CConfigScenePacket(scene, objects, fields);
        }

        /** 与 {@code ExtractService.geometryOf} 同约定（box 六轴 / cylinder 圆心+半径+高度）。 */
        private static double[] geometryOf(ExtractPoint point) {
            ExtractPoint.Box box = point.box();
            if (point.shape() == ExtractShape.BOX && box != null) {
                return new double[]{box.minX(), box.minY(), box.minZ(),
                        box.maxX(), box.maxY(), box.maxZ()};
            }
            ExtractPoint.Cylinder cylinder = point.cylinder();
            if (point.shape() == ExtractShape.CYLINDER && cylinder != null) {
                return new double[]{cylinder.x(), cylinder.y(), cylinder.z(),
                        cylinder.radius(), cylinder.height(), 0.0D};
            }
            return new double[6];
        }
    }
}
