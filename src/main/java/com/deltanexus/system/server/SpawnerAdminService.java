package com.deltanexus.system.server;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SSpawnerAdminActionPacket;
import com.deltanexus.system.network.packet.S2CSpawnerAdminPacket;
import com.deltanexus.system.spawner.Spawner;
import com.deltanexus.system.spawner.SpawnerManager;
import com.deltanexus.system.spawner.SpawnerService;
import com.deltanexus.system.spawner.SpawnerWorldStore;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 刷怪器管理服务端动作分派（0.6.28）。每个动作：校验 → 改内存模型 → 落盘 → 回一份全量快照。
 *
 * <p>动作约定见 {@link C2SSpawnerAdminActionPacket}：{@code action} 是动词，{@code target} 是目标名，
 * {@code field} 是子字段（如 {@code require_solid_ground} / {@code glowing}），{@code value}/{@code value2}
 * 是参数。遇到非法取值一律不改模型，回一条失败消息；成功则回一条带结果的快照。</p>
 */
public final class SpawnerAdminService {

    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final int MAX_REFS = 64;
    private static final int MAX_COMMANDS = 16;
    private static final int MAX_COMMAND_LEN = 256;
    private static final int MAX_MESSAGE_LEN = 1000;

    private SpawnerAdminService() {
    }

    public static boolean canEdit(ServerPlayer player) {
        return player != null && PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
    }

    /** 把当前世界的刷怪器状态推给某个玩家（带权限位与空消息）。 */
    public static void sendSnapshot(ServerPlayer player) {
        if (player == null) {
            return;
        }
        ServerLevel level = player.serverLevel();
        PacketHandler.sendToPlayer(player, snapshot(level, canEdit(player), "", ""));
    }

    /** 构造一份全量快照。{@code messageKey} 为空串表示无消息。 */
    public static S2CSpawnerAdminPacket snapshot(ServerLevel level, boolean editable, String messageKey, String messageArg) {
        SpawnerWorldStore store = SpawnerManager.world(level);

        List<String> spawnerNames = new ArrayList<>(store.spawnersMutable().keySet());
        Collections.sort(spawnerNames);
        List<S2CSpawnerAdminPacket.SpawnerInfo> spawners = new ArrayList<>(spawnerNames.size());
        for (String n : spawnerNames) {
            Spawner s = store.get(n);
            if (s == null) {
                continue;
            }
            spawners.add(new S2CSpawnerAdminPacket.SpawnerInfo(
                    n, s.enabled,
                    s.entity == null ? "" : s.entity,
                    poolText(s), s.count == null ? "" : s.count,
                    String.join(", ", s.points),
                    String.join(",", s.condition.difficulty),
                    s.condition.playerOnlineMin,
                    s.safety.requireSolidGround, s.safety.avoidLava, s.safety.avoidWater, s.safety.maxAttemptsPerEntity,
                    s.behavior.spawnEffect.particle == null ? "" : s.behavior.spawnEffect.particle,
                    s.behavior.spawnEffect.sound == null ? "" : s.behavior.spawnEffect.sound,
                    String.join("; ", s.behavior.onSpawnCommands),
                    s.behavior.glowing, s.behavior.persistent, s.behavior.silent, s.behavior.noAi));
        }

        List<String> pointNames = new ArrayList<>(store.points().keySet());
        Collections.sort(pointNames);
        List<S2CSpawnerAdminPacket.PointInfo> points = new ArrayList<>(pointNames.size());
        for (String n : pointNames) {
            Spawner.SpawnerPoint p = store.point(n);
            if (p == null) {
                continue;
            }
            points.add(new S2CSpawnerAdminPacket.PointInfo(n, p.x, p.y, p.z, p.radius, p.enabled));
        }

        List<String> groupNames = new ArrayList<>(store.groupsMutable().keySet());
        Collections.sort(groupNames);
        List<S2CSpawnerAdminPacket.GroupInfo> groups = new ArrayList<>(groupNames.size());
        for (String n : groupNames) {
            List<String> members = store.groupsMutable().get(n);
            groups.add(new S2CSpawnerAdminPacket.GroupInfo(n, members == null ? List.of() : List.copyOf(members)));
        }

        return new S2CSpawnerAdminPacket(editable, messageKey, messageArg, spawners, points, groups);
    }

    private static String poolText(Spawner s) {
        if (s.entityPool == null || s.entityPool.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Spawner.PoolEntry e : s.entityPool) {
            if (e == null || e.id == null) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(e.id).append(':').append(Math.max(1, e.weight));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // 动作分派
    // ------------------------------------------------------------------

    public static void handle(ServerPlayer player, C2SSpawnerAdminActionPacket msg) {
        if (player == null || msg == null) {
            return;
        }
        ServerLevel level = player.serverLevel();
        if (!canEdit(player)) {
            PacketHandler.sendToPlayer(player, snapshot(level, false, "msg.dn.spawner.admin.no_permission", ""));
            return;
        }
        SpawnerWorldStore store = SpawnerManager.world(level);
        String action = msg.action;
        String target = msg.target.trim();
        String field = msg.field.trim();
        String value = msg.value.trim();

        switch (action) {
            case "list" -> sendSnapshot(player);
            case "create" -> {
                if (!NAME.matcher(target).matches()) {
                    reply(player, level, "msg.dn.spawner.admin.bad_name", "");
                    return;
                }
                if (store.has(target)) {
                    reply(player, level, "msg.dn.spawner.admin.name_exists", target);
                    return;
                }
                String entity = field.isEmpty() ? "minecraft:zombie" : field;
                if (!entityExists(entity)) {
                    reply(player, level, "msg.dn.spawner.admin.bad_entity", entity);
                    return;
                }
                Spawner s = new Spawner();
                s.entity = entity;
                store.spawnersMutable().put(target, s);
                save(player, level, store, "msg.dn.spawner.admin.created", target);
            }
            case "delete" -> {
                if (store.spawnersMutable().remove(target) == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                save(player, level, store, "msg.dn.spawner.admin.deleted", target);
            }
            case "set_entity" -> {
                Spawner s = store.get(target);
                if (s == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                if (value.isEmpty()) {
                    s.entity = null;
                } else if (!entityExists(value)) {
                    reply(player, level, "msg.dn.spawner.admin.bad_entity", value);
                    return;
                } else {
                    s.entity = value;
                }
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "set_pool" -> {
                Spawner s = store.get(target);
                if (s == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                if (value.isEmpty()) {
                    s.entityPool = null;
                } else {
                    List<Spawner.PoolEntry> pool = new ArrayList<>();
                    for (String part : value.split("[,;]")) {
                        String t = part.trim();
                        if (t.isEmpty()) {
                            continue;
                        }
                        String id = t;
                        int weight = 1;
                        int colon = t.lastIndexOf(':');
                        if (colon > 0) {
                            id = t.substring(0, colon).trim();
                            String w = t.substring(colon + 1).trim();
                            try {
                                weight = Integer.parseInt(w);
                            } catch (NumberFormatException e) {
                                reply(player, level, "msg.dn.spawner.admin.bad_value", w);
                                return;
                            }
                            if (weight < 1) {
                                reply(player, level, "msg.dn.spawner.admin.bad_value", w);
                                return;
                            }
                        }
                        if (!entityExists(id)) {
                            reply(player, level, "msg.dn.spawner.admin.bad_entity", id);
                            return;
                        }
                        Spawner.PoolEntry entry = new Spawner.PoolEntry();
                        entry.id = id;
                        entry.weight = weight;
                        pool.add(entry);
                    }
                    if (pool.isEmpty()) {
                        reply(player, level, "msg.dn.spawner.admin.bad_value", value);
                        return;
                    }
                    s.entityPool = pool;
                }
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "set_count" -> {
                Spawner s = store.get(target);
                if (s == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                String norm = Spawner.normalizeCount(value);
                if (norm == null) {
                    reply(player, level, "msg.dn.spawner.admin.bad_value", value);
                    return;
                }
                s.count = norm;
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "set_refs" -> {
                Spawner s = store.get(target);
                if (s == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                List<String> refs = new ArrayList<>();
                for (String raw : value.split("[,;\\s]+")) {
                    String t = raw.trim();
                    if (t.isEmpty()) {
                        continue;
                    }
                    if (t.startsWith("group:")) {
                        t = "g:" + t.substring("group:".length());
                    }
                    if (t.startsWith("g:")) {
                        if (!store.groupsMutable().containsKey(t.substring(2))) {
                            reply(player, level, "msg.dn.spawner.admin.bad_ref", t);
                            return;
                        }
                    } else if (store.point(t) == null) {
                        reply(player, level, "msg.dn.spawner.admin.bad_ref", t);
                        return;
                    }
                    if (refs.size() >= MAX_REFS) {
                        reply(player, level, "msg.dn.spawner.admin.bad_value", "refs > " + MAX_REFS);
                        return;
                    }
                    refs.add(t);
                }
                s.points.clear();
                s.points.addAll(refs);
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "set_difficulty" -> {
                Spawner s = store.get(target);
                if (s == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                List<String> diffs = new ArrayList<>();
                for (String raw : value.split("[,;\\s]+")) {
                    String t = raw.trim().toLowerCase(Locale.ROOT);
                    if (t.isEmpty()) {
                        continue;
                    }
                    if (!t.equals("peaceful") && !t.equals("easy") && !t.equals("normal") && !t.equals("hard")) {
                        reply(player, level, "msg.dn.spawner.admin.bad_value", t);
                        return;
                    }
                    diffs.add(t);
                }
                s.condition.difficulty.clear();
                s.condition.difficulty.addAll(diffs);
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "set_player_min" -> {
                Spawner s = store.get(target);
                if (s == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                Integer n = parseInt(value, 0, 256);
                if (n == null) {
                    reply(player, level, "msg.dn.spawner.admin.bad_value", value);
                    return;
                }
                s.condition.playerOnlineMin = n;
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "set_max_attempts" -> {
                Spawner s = store.get(target);
                if (s == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                Integer n = parseInt(value, 1, 64);
                if (n == null) {
                    reply(player, level, "msg.dn.spawner.admin.bad_value", value);
                    return;
                }
                s.safety.maxAttemptsPerEntity = n;
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "toggle_safety" -> {
                Spawner s = store.get(target);
                if (s == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                switch (field) {
                    case "require_solid_ground" -> s.safety.requireSolidGround = !s.safety.requireSolidGround;
                    case "avoid_lava" -> s.safety.avoidLava = !s.safety.avoidLava;
                    case "avoid_water" -> s.safety.avoidWater = !s.safety.avoidWater;
                    default -> {
                        reply(player, level, "msg.dn.spawner.admin.bad_action", field);
                        return;
                    }
                }
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "toggle_tag" -> {
                Spawner s = store.get(target);
                if (s == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                switch (field) {
                    case "glowing" -> s.behavior.glowing = !s.behavior.glowing;
                    case "persistent" -> s.behavior.persistent = !s.behavior.persistent;
                    case "silent" -> s.behavior.silent = !s.behavior.silent;
                    case "no_ai" -> s.behavior.noAi = !s.behavior.noAi;
                    default -> {
                        reply(player, level, "msg.dn.spawner.admin.bad_action", field);
                        return;
                    }
                }
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "set_particle" -> {
                Spawner s = store.get(target);
                if (s == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                if (value.isEmpty()) {
                    s.behavior.spawnEffect.particle = null;
                } else {
                    ResourceLocation rl = ResourceLocation.tryParse(value);
                    if (rl == null || !ForgeRegistries.PARTICLE_TYPES.containsKey(rl)) {
                        reply(player, level, "msg.dn.spawner.admin.bad_particle", value);
                        return;
                    }
                    s.behavior.spawnEffect.particle = value;
                }
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "set_sound" -> {
                Spawner s = store.get(target);
                if (s == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                if (value.isEmpty()) {
                    s.behavior.spawnEffect.sound = null;
                } else {
                    ResourceLocation rl = ResourceLocation.tryParse(value);
                    if (rl == null || !ForgeRegistries.SOUND_EVENTS.containsKey(rl)) {
                        reply(player, level, "msg.dn.spawner.admin.bad_sound", value);
                        return;
                    }
                    s.behavior.spawnEffect.sound = value;
                }
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "set_commands" -> {
                Spawner s = store.get(target);
                if (s == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                List<String> commands = new ArrayList<>();
                for (String raw : value.split(";")) {
                    String t = raw.trim();
                    if (t.isEmpty()) {
                        continue;
                    }
                    if (t.length() > MAX_COMMAND_LEN) {
                        reply(player, level, "msg.dn.spawner.admin.bad_value", "command too long");
                        return;
                    }
                    commands.add(t);
                    if (commands.size() > MAX_COMMANDS) {
                        reply(player, level, "msg.dn.spawner.admin.bad_value", "commands > " + MAX_COMMANDS);
                        return;
                    }
                }
                s.behavior.onSpawnCommands.clear();
                s.behavior.onSpawnCommands.addAll(commands);
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "toggle_enabled" -> {
                Spawner s = store.get(target);
                if (s == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                s.enabled = !s.enabled;
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "point_add" -> {
                String name;
                if (target.isEmpty()) {
                    name = store.uniquePointName("p");
                } else if (!NAME.matcher(target).matches()) {
                    reply(player, level, "msg.dn.spawner.admin.bad_name", target);
                    return;
                } else if (store.point(target) != null) {
                    reply(player, level, "msg.dn.spawner.admin.name_exists", target);
                    return;
                } else {
                    name = target;
                }
                Spawner.SpawnerPoint p = new Spawner.SpawnerPoint();
                if (value.isEmpty()) {
                    p.x = player.getX();
                    p.y = player.getY();
                    p.z = player.getZ();
                    p.radius = 4.0D;
                } else {
                    String[] parts = value.split("[,;\\s]+");
                    if (parts.length < 3 || parts.length > 4) {
                        reply(player, level, "msg.dn.spawner.admin.bad_value", value);
                        return;
                    }
                    Double x = parseDouble(parts[0]);
                    Double y = parseDouble(parts[1]);
                    Double z = parseDouble(parts[2]);
                    Double r = parts.length == 4 ? parseDouble(parts[3]) : Double.valueOf(4.0D);
                    if (x == null || y == null || z == null || r == null || r < 0 || r > 128) {
                        reply(player, level, "msg.dn.spawner.admin.bad_value", value);
                        return;
                    }
                    p.x = x;
                    p.y = y;
                    p.z = z;
                    p.radius = r;
                }
                String actual = store.addPoint(name, p);
                save(player, level, store, "msg.dn.spawner.admin.point_added", actual);
            }
            case "point_delete" -> {
                if (!store.removePoint(target)) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                save(player, level, store, "msg.dn.spawner.admin.point_deleted", target);
            }
            case "point_move" -> {
                Spawner.SpawnerPoint p = store.point(target);
                if (p == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                if (value.isEmpty()) {
                    p.x = player.getX();
                    p.y = player.getY();
                    p.z = player.getZ();
                } else {
                    String[] parts = value.split("[,;\\s]+");
                    if (parts.length != 3) {
                        reply(player, level, "msg.dn.spawner.admin.bad_value", value);
                        return;
                    }
                    Double x = parseDouble(parts[0]);
                    Double y = parseDouble(parts[1]);
                    Double z = parseDouble(parts[2]);
                    if (x == null || y == null || z == null) {
                        reply(player, level, "msg.dn.spawner.admin.bad_value", value);
                        return;
                    }
                    p.x = x;
                    p.y = y;
                    p.z = z;
                }
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "point_radius" -> {
                Spawner.SpawnerPoint p = store.point(target);
                if (p == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                Double r = parseDouble(value);
                if (r == null || r < 0 || r > 128) {
                    reply(player, level, "msg.dn.spawner.admin.bad_value", value);
                    return;
                }
                p.radius = r;
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "point_toggle" -> {
                Spawner.SpawnerPoint p = store.point(target);
                if (p == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                p.enabled = !p.enabled;
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "group_add" -> {
                if (!NAME.matcher(target).matches()) {
                    reply(player, level, "msg.dn.spawner.admin.bad_name", "");
                    return;
                }
                if (store.groupsMutable().containsKey(target)) {
                    reply(player, level, "msg.dn.spawner.admin.name_exists", target);
                    return;
                }
                store.groupsMutable().put(target, new ArrayList<>());
                save(player, level, store, "msg.dn.spawner.admin.group_added", target);
            }
            case "group_delete" -> {
                if (store.groupsMutable().remove(target) == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                String gRef = "g:" + target;
                String gRef2 = "group:" + target;
                for (Spawner s : store.spawnersMutable().values()) {
                    s.points.removeIf(r -> gRef.equals(r) || gRef2.equals(r));
                }
                save(player, level, store, "msg.dn.spawner.admin.group_deleted", target);
            }
            case "group_member_add" -> {
                List<String> members = store.groupsMutable().get(target);
                if (members == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                if (store.point(value) == null) {
                    reply(player, level, "msg.dn.spawner.admin.bad_ref", value);
                    return;
                }
                if (!members.contains(value)) {
                    members.add(value);
                }
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "group_member_remove" -> {
                List<String> members = store.groupsMutable().get(target);
                if (members == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                members.remove(value);
                save(player, level, store, "msg.dn.spawner.admin.saved", target);
            }
            case "dry_run" -> {
                if (store.get(target) == null) {
                    reply(player, level, "msg.dn.spawner.admin.not_found", target);
                    return;
                }
                Component m = SpawnerService.execute(level, target, null, 0, true).message();
                String raw = m == null ? "" : m.getString();
                if (raw.length() > MAX_MESSAGE_LEN) {
                    raw = raw.substring(0, MAX_MESSAGE_LEN);
                }
                reply(player, level, "msg.dn.spawner.admin.dry_run", raw);
            }
            default -> reply(player, level, "msg.dn.spawner.admin.bad_action", action);
        }
    }

    private static void reply(ServerPlayer player, ServerLevel level, String key, String arg) {
        PacketHandler.sendToPlayer(player, snapshot(level, true, key, arg));
    }

    private static void save(ServerPlayer player, ServerLevel level, SpawnerWorldStore store, String key, String arg) {
        if (store.saveNow()) {
            reply(player, level, key, arg);
        } else {
            reply(player, level, "msg.dn.spawner.admin.save_failed", "");
        }
    }

    private static boolean entityExists(String id) {
        if (id == null || id.isBlank()) {
            return false;
        }
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl != null && ForgeRegistries.ENTITY_TYPES.containsKey(rl);
    }

    private static Integer parseInt(String s, int min, int max) {
        try {
            int n = Integer.parseInt(s.trim());
            return n >= min && n <= max ? n : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Double parseDouble(String s) {
        try {
            double d = Double.parseDouble(s.trim());
            return Double.isFinite(d) ? d : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

}
