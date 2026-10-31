package com.deltanexus.system.tool;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.extract.ExtractConfig;
import com.deltanexus.system.extract.ExtractPoint;
import com.deltanexus.system.match.bomb.BombCatalog;
import com.deltanexus.system.match.bomb.BombDefinition;
import com.deltanexus.system.match.bomb.BombPlantPoints;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.PointMarkersPacket;
import com.deltanexus.system.network.packet.PointMarkersTypes;
import com.deltanexus.system.network.packet.PointMarkersTypes.MarkerPoint;
import com.deltanexus.system.spawner.Spawner;
import com.deltanexus.system.spawner.SpawnerManager;
import com.deltanexus.system.spawner.SpawnerWorldStore;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 点位显示系统的服务端逻辑（0.6.0Beta W12）。
 *
 * <p><b>做什么</b>：把「已经配置好的世界点位」从各配置文件里抓出来，转成
 * {@link MarkerPoint} 列表，发给有权限的客户端：</p>
 * <ul>
 *   <li>撤离点 —— {@code extract/points.json}（{@link ExtractConfig#points()}）；</li>
 *   <li>战局出生点 —— {@code match/raids/*.json} 的 {@code spawns}（{@link RaidDefinition#spawns()}，
 *       逐点 {@code dimension} 缺省跟随战局维度）；</li>
 *   <li>爆破出生点 / 购买区 / C4 下包点 / 拆包点 —— {@code match/bomb/*.json}
 *       （{@link BombDefinition#attacker()}、{@link BombDefinition#defender()}、
 *       {@link BombDefinition#plantPointGroups()}、{@link BombDefinition#defusePointGroups()}，
 *       点位组经 {@link BombPlantPoints#resolve} 展开）；</li>
 *   <li>刷兵点 —— 本世界的 {@code spawners.json}（{@link SpawnerWorldStore#spawnersMutable()}）。</li>
 * </ul>
 *
 * <p><b>谁能看</b>：权限等级 &ge; {@link #REQUIRED_PERMISSION}（= 2，OP2）<b>且</b>个人开关打开。
 * 开关存在玩家持久化 NBT 的 {@link #TAG_ENABLED} 里，默认<b>开</b>（管理员戴上就看得见，
 * 想关就 {@code /dnpoints} 关掉）。开关翻转后立刻回推一次，客户端不用等下一次触发。</p>
 *
 * <p><b>什么时候推</b>：</p>
 * <ul>
 *   <li>{@link #push}：登录 / 换维度 / 该玩家用标记棒改过配置之后（{@code ToolStickItem} 调）；</li>
 *   <li>{@link #toggle}：客户端按开关（{@link com.deltanexus.system.network.packet.PointMarkersTogglePacket}）；</li>
 *   <li>定时刷新：客户端叠加层自己在本地做距离/可见性过滤，服务端不必每 tick 发。</li>
 * </ul>
 *
 * <p><b>只按维度过滤</b>：本类只发「玩家当前维度」的点位，客户端还会再对比一次包里的维度 id
 * （切维度与包到达之间存在竞态），保证不会把 A 维度的标记画到 B 维度里。</p>
 */
public final class PointMarkerService {

    /** 玩家持久化 NBT 里的开关键。 */
    public static final String TAG_ENABLED = "dn.point.markers";

    /** 需要的权限等级（2 = OP2）。 */
    public static final int REQUIRED_PERMISSION = 2;

    /** 语言键：开关已开。 */
    public static final String KEY_TOGGLE_ON = "msg.dn.point.toggle.on";

    /** 语言键：开关已关。 */
    public static final String KEY_TOGGLE_OFF = "msg.dn.point.toggle.off";

    /** 语言键：权限不足。 */
    public static final String KEY_DENIED = "msg.dn.point.denied";

    /** 语言键：已下发 N 个点位。 */
    public static final String KEY_PUSHED = "msg.dn.point.pushed";

    private PointMarkerService() {
    }

    // ------------------------------------------------------------------
    // 开关 / 权限
    // ------------------------------------------------------------------

    /**
     * 是否有权限看点位。
     *
     * @param player 玩家（null 返回 false）
     * @return 权限等级 &ge; 2
     */
    public static boolean hasAccess(ServerPlayer player) {
        return player != null && player.hasPermissions(REQUIRED_PERMISSION);
    }

    /**
     * 个人开关是否打开（缺省开）。
     *
     * @param player 玩家（null 返回 false）
     * @return 打开返回 true
     */
    public static boolean isEnabled(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        CompoundTag data = player.getPersistentData();
        return data == null || !data.contains(TAG_ENABLED) || data.getBoolean(TAG_ENABLED);
    }

    /**
     * 直接设置开关（不推送）。
     *
     * @param player 玩家（null 忽略）
     * @param value  新值
     */
    public static void setEnabled(ServerPlayer player, boolean value) {
        if (player == null) {
            return;
        }
        player.getPersistentData().putBoolean(TAG_ENABLED, value);
    }

    /**
     * 翻转开关并回推点位（客户端开关包 / 客户端命令的入口）。
     *
     * @param player 玩家（null 忽略）
     * @return 翻转后的状态
     */
    public static boolean toggle(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        if (!hasAccess(player)) {
            player.displayClientMessage(ToolText.fail(KEY_DENIED,
                    "需要 OP2 权限才能使用点位显示。"), true);
            return false;
        }
        boolean next = !isEnabled(player);
        setEnabled(player, next);
        player.displayClientMessage(next
                ? ToolText.ok(KEY_TOGGLE_ON, "点位显示：开")
                : ToolText.info(KEY_TOGGLE_OFF, "点位显示：关"), true);
        push(player);
        return next;
    }

    // ------------------------------------------------------------------
    // 下发
    // ------------------------------------------------------------------

    /**
     * 按当前权限/开关下发点位（关着就发空表，让客户端清屏）。
     *
     * @param player 玩家（null 忽略）
     * @return 实际下发的点位数量（无权限时 0）
     */
    public static int push(ServerPlayer player) {
        if (player == null) {
            return 0;
        }
        if (!hasAccess(player)) {
            return 0;
        }
        ServerLevel level = player.serverLevel();
        List<MarkerPoint> points = isEnabled(player) ? collect(level) : List.of();
        try {
            PacketHandler.sendToPlayer(player, new PointMarkersPacket(dimensionId(level), points));
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 点位标记包未注册（PointMarkersPacket），"
                    + "请在 PacketHandler#register() 追加注册行：{}", e.toString());
            return 0;
        }
        return points.size();
    }

    /**
     * 推点位并在聊天栏报数量（管理命令/标记棒改完配置后用）。
     *
     * @param player 玩家（null 忽略）
     * @return 下发数量
     */
    public static int pushAndReport(ServerPlayer player) {
        int count = push(player);
        if (player != null && hasAccess(player)) {
            player.displayClientMessage(ToolText.info(KEY_PUSHED, "点位显示已刷新：%s 个", String.valueOf(count)),
                    true);
        }
        return count;
    }

    // ------------------------------------------------------------------
    // 采集
    // ------------------------------------------------------------------

    /**
     * 采集某维度里已配置的点位。
     *
     * <p>纯读取，不写盘、不改配置；配置缺失时静默跳过（只按整体 catch 记一条 warn），
     * 保证「配置坏了一半」时另一半仍能显示。</p>
     *
     * @param level 服务端世界（null 返回空表）
     * @return 点位列表（不可变，按 出生 → 撤离 → 爆破 → 刷兵 顺序，最多
     *         {@link PointMarkersPacket#MAX_MARKERS} 条）
     */
    public static List<MarkerPoint> collect(ServerLevel level) {
        if (level == null) {
            return List.of();
        }
        String dimension = dimensionId(level);
        List<MarkerPoint> out = new ArrayList<>();
        try {
            addExtractPoints(level, dimension, out);
            addRaidSpawns(level, dimension, out);
            addBombPoints(level, dimension, out);
            addSpawnerPoints(level, out);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 采集点位标记失败（已返回已采集的部分）：{}", e.toString());
        }
        if (out.size() > PointMarkersPacket.MAX_MARKERS) {
            return List.copyOf(out.subList(0, PointMarkersPacket.MAX_MARKERS));
        }
        return List.copyOf(out);
    }

    /** 撤离点：box 取中心，cylinder 取中心高度。 */
    private static void addExtractPoints(ServerLevel level, String dimension, List<MarkerPoint> out) {
        for (ExtractPoint point : ExtractConfig.points().values()) {
            if (point == null || !point.enabled() || !dimension.equals(point.dimension())) {
                continue;
            }
            double x;
            double y;
            double z;
            ExtractPoint.Box box = point.box();
            ExtractPoint.Cylinder cylinder = point.cylinder();
            if (point.shape() == com.deltanexus.system.extract.ExtractShape.CYLINDER && cylinder != null) {
                x = cylinder.x();
                y = cylinder.y() + cylinder.height() / 2.0D;
                z = cylinder.z();
            } else if (box != null) {
                x = (box.minX() + box.maxX()) / 2.0D;
                y = (box.minY() + box.maxY()) / 2.0D;
                z = (box.minZ() + box.maxZ()) / 2.0D;
            } else {
                continue;
            }
            out.add(PointMarkersTypes.of(PointMarkersTypes.TYPE_EXTRACT, x, y, z, point.id()));
        }
    }

    /** 战局出生点：逐点看自己的 dimension 覆盖，缺省跟随战局维度。 */
    private static void addRaidSpawns(ServerLevel level, String dimension, List<MarkerPoint> out) {
        for (RaidDefinition raid : MatchRegistry.all().values()) {
            if (raid == null) {
                continue;
            }
            String fallback = raid.dimension();
            for (RaidDefinition.SpawnPoint spawn : raid.spawns()) {
                if (spawn == null) {
                    continue;
                }
                // RaidDefinition.SpawnPoint 没有 per-spawn 维度：整份战局共用 raid.dimension()
                if (!dimension.equals(spawnDimension(fallback, level))) {
                    continue;
                }
                out.add(PointMarkersTypes.of(PointMarkersTypes.TYPE_SPAWN,
                        spawn.x(), spawn.y() + 1.0D, spawn.z(), raid.id()));
            }
        }
    }

    /**
     * 爆破点位：攻防出生点、购买区中心、下包点、拆包点。
     *
     * <p>下包点/拆包点来自 {@link BombDefinition#plantPointGroups()} 与
     * {@link BombDefinition#defusePointGroups()}，用 {@link BombPlantPoints#resolve} 逐个组展开
     * （逐组展开是为了保留「组名」当标签，比一次性展开后丢掉归属更有用）。</p>
     */
    private static void addBombPoints(ServerLevel level, String dimension, List<MarkerPoint> out) {
        for (BombDefinition bomb : BombCatalog.all().values()) {
            if (bomb == null || !dimension.equals(normalizeDimension(bomb.dimension()))) {
                continue;
            }
            addTeamSpawns(bomb.attacker(), bomb.id(), out);
            addTeamSpawns(bomb.defender(), bomb.id(), out);
            BombDefinition.BuyZone zone = bomb.attacker() == null ? null : bomb.attacker().buyZone();
            if (zone != null && zone.enabled()) {
                out.add(PointMarkersTypes.of(PointMarkersTypes.TYPE_BUY_ZONE,
                        (zone.minX() + zone.maxX()) / 2.0D,
                        (zone.minY() + zone.maxY()) / 2.0D,
                        (zone.minZ() + zone.maxZ()) / 2.0D,
                        bomb.id() + ":buy"));
            }
            addGroups(level, bomb, bomb.plantPointGroups(), PointMarkersTypes.TYPE_BOMB_PLANT, out);
            addGroups(level, bomb, bomb.defusePointGroups(), PointMarkersTypes.TYPE_BOMB_DEFUSE, out);
        }
    }

    /** 一个队伍的出生点（攻/防共用标签 = 爆破局 id）。 */
    private static void addTeamSpawns(BombDefinition.TeamSpawns team, String bombId, List<MarkerPoint> out) {
        if (team == null) {
            return;
        }
        for (BombDefinition.SpawnPoint spawn : team.spawns()) {
            if (spawn == null) {
                continue;
            }
            out.add(PointMarkersTypes.of(PointMarkersTypes.TYPE_SPAWN,
                    spawn.x(), spawn.y() + 1.0D, spawn.z(), bombId));
        }
    }

    /** 逐个组名展开点位，标签用组名。 */
    private static void addGroups(ServerLevel level, BombDefinition bomb, List<String> groups, int type,
                                 List<MarkerPoint> out) {
        if (groups == null || groups.isEmpty()) {
            return;
        }
        for (String group : groups) {
            if (group == null || group.isBlank()) {
                continue;
            }
            for (Vec3 pos : BombPlantPoints.resolve(level, List.of(group))) {
                out.add(PointMarkersTypes.of(type, pos.x, pos.y + 1.0D, pos.z, group));
            }
        }
    }

    /** 刷兵点：本世界刷兵器里的散点（{@link Spawner} 没有维度字段，按「本世界的世界存档就是本维度」处理）。 */
    private static void addSpawnerPoints(ServerLevel level, List<MarkerPoint> out) {
        SpawnerWorldStore store = SpawnerManager.world(level);
        if (store == null) {
            return;
        }
        Set<String> seen = new HashSet<>();
        for (Spawner spawner : store.spawnersMutable().values()) {
            if (spawner == null) {
                continue;
            }
            for (String name : spawner.points.keySet()) {
                Spawner.SpawnerPoint point = spawner.points.get(name);
                if (point == null || !point.enabled) {
                    continue;
                }
                String key = name.toLowerCase(Locale.ROOT)
                        + '@' + Math.round(point.x) + ',' + Math.round(point.y) + ',' + Math.round(point.z);
                if (!seen.add(key)) {
                    continue;
                }
                out.add(PointMarkersTypes.of(PointMarkersTypes.TYPE_SPAWNER,
                        point.x, point.y + 1.0D, point.z, name));
            }
        }
    }

    // ------------------------------------------------------------------
    // 小工具（公开：选项列表与测试都要用）
    // ------------------------------------------------------------------

    /**
     * 维度 id（{@code level.dimension().location().toString()}）。
     *
     * @param level 世界（null 返回空串）
     * @return 维度 id，例 {@code "minecraft:overworld"}
     */
    public static String dimensionId(Level level) {
        if (level == null) {
            return "";
        }
        ResourceKey<Level> key = level.dimension();
        return key == null || key.location() == null ? "" : key.location().toString();
    }

    /**
     * 维度 id 归一化：空白 → {@code minecraft:overworld}，无命名空间则补 {@code minecraft:}。
     *
     * @param dimension 原始 id（可为 null）
     * @return 归一化后的 id（永不为 null）
     */
    public static String normalizeDimension(String dimension) {
        if (dimension == null) {
            return "minecraft:overworld";
        }
        String id = dimension.trim().toLowerCase(Locale.ROOT);
        if (id.isEmpty()) {
            return "minecraft:overworld";
        }
        return id.indexOf(':') >= 0 ? id : "minecraft:" + id;
    }

    /**
     * 出生点的维度（配置里可能写 {@code overworld} 这种省略命名空间的短写）。
     *
     * @param spawnDimension 出生点维度 id（可为 null / 空）
     * @param level          当前世界（可为 null）
     * @return 归一化后的维度 id
     */
    static String spawnDimension(String spawnDimension, ServerLevel level) {
        if (spawnDimension == null || spawnDimension.isBlank()) {
            return level == null ? "" : dimensionId(level);
        }
        return normalizeDimension(spawnDimension);
    }

    /**
     * 玩家能看到的所有点位（传送棒选点、测试都要用）。
     *
     * @param player 玩家（null 返回空表）
     * @return 点位列表（不可变）
     */
    public static List<MarkerPoint> collectFor(ServerPlayer player) {
        return player == null ? List.of() : collect(player.serverLevel());
    }

    /**
     * 玩家提示用的短文本（{@code TYPE label}）。
     *
     * @param point 点位
     * @return 例 {@code "EXT / extract_a (12.3m)"}
     */
    public static String describe(MarkerPoint point) {
        if (point == null) {
            return "";
        }
        return PointMarkersTypes.shortLabelOf(point.type()) + " " + point.label();
    }

    /**
     * 把点位转成一条「选项值」，供选择界面回传：{@code dim|x|y|z|label}。
     *
     * @param dimension 维度 id
     * @param point     点位
     * @return 选项值
     */
    public static String encodeOption(String dimension, MarkerPoint point) {
        if (point == null) {
            return "";
        }
        return normalizeDimension(dimension) + '|' + point.x() + '|' + point.y() + '|' + point.z()
                + '|' + point.label();
    }

    /**
     * 解析 {@link #encodeOption} 产出的选项值。
     *
     * @param value 选项值（null / 格式不对返回 null）
     * @return {@code {dimension, x, y, z, label}}；解析失败返回 null
     */
    public static TeleportTarget decodeOption(String value) {
        if (value == null) {
            return null;
        }
        String[] parts = value.split("\\|", 5);
        if (parts.length < 4) {
            return null;
        }
        try {
            String dimension = normalizeDimension(parts[0]);
            double x = Double.parseDouble(parts[1]);
            double y = Double.parseDouble(parts[2]);
            double z = Double.parseDouble(parts[3]);
            String label = parts.length > 4 ? parts[4] : "";
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                return null;
            }
            return new TeleportTarget(dimension, x, y, z, label);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 传送目标（{@link #decodeOption} 的结果）。 */
    public record TeleportTarget(String dimension, double x, double y, double z, String label) {
    }
}
