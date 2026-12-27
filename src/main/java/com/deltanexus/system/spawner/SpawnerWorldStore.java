package com.deltanexus.system.spawner;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.spawner.Spawner.SpawnerPoint;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 刷怪器配置存储（0.6.28 重构：{@code config/deltanexus/spawner/spawners.json} +
 * {@code spawner/groups.json}）。
 *
 * <p>新格式：</p>
 * <ul>
 *   <li>{@code spawners.json}：{@code { 刷兵器名: { entity, count, points: ["点名", "g:组名"], ... } }}</li>
 *   <li>{@code groups.json}：{@code { "points": { 点名: {x,y,z,radius,enabled} }, "groups": { 组名: [点名...] } }}</li>
 * </ul>
 *
 * <p>旧格式（世界存档 {@code deltanexus/spawners.json} 的内联 {@code points} + 字符串 {@code point}、
 * 旧 {@code pointgroups.json} 的 {@code 组名: [点名...] 或 [刷兵器名...]}）在加载时按内存迁移：
 * 内联点进全局点池（重名自动加 {@code <刷兵器>_} 前缀），旧 {@code group:名字} → {@code g:名字}。
 * 存在旧格式内容时 {@link #needsRewrite()} 为真，由调用方落盘成新格式。</p>
 *
 * <p>坏文件（存在但解析失败）不加载也不允许覆盖：{@link #loadFailed()} 为真时 {@link #saveNow()} 直接拒绝。</p>
 */
public final class SpawnerWorldStore {

    private final Path dir;
    private final Path spawnersPath;
    private final Path groupsPath;

    /** 刷兵器（插入序）。 */
    private final Map<String, Spawner> spawners = new LinkedHashMap<>();
    /** 点位池：点名 → 点位。 */
    private final Map<String, SpawnerPoint> points = new LinkedHashMap<>();
    /** 点位组：组名 → 点名列表。 */
    private final Map<String, List<String>> groups = new LinkedHashMap<>();

    private boolean loadFailed;
    private boolean needsRewrite;
    private final List<String> loadNotes = new ArrayList<>();

    public SpawnerWorldStore(Path spawnerDir) {
        this.dir = spawnerDir;
        this.spawnersPath = dir.resolve("spawners.json");
        this.groupsPath = dir.resolve("groups.json");
    }

    public Path dir() {
        return dir;
    }

    public Path spawnersPath() {
        return spawnersPath;
    }

    public Path groupsPath() {
        return groupsPath;
    }

    // ------------------------------------------------------------------
    // 读写
    // ------------------------------------------------------------------

    public synchronized void load() {
        spawners.clear();
        points.clear();
        groups.clear();
        loadNotes.clear();
        needsRewrite = false;
        loadFailed = false;

        JsonObject sRoot = null;
        JsonObject gRoot = null;
        if (Files.exists(spawnersPath)) {
            sRoot = JsonConfigWriter.readJson(spawnersPath);
            if (sRoot == null) {
                loadFailed = true;
                DeltaNexus.LOGGER.error("[DN] 刷怪器配置损坏，已拒绝加载并保留原文件：{}", spawnersPath);
            }
        }
        if (Files.exists(groupsPath)) {
            gRoot = JsonConfigWriter.readJson(groupsPath);
            if (gRoot == null) {
                loadFailed = true;
                DeltaNexus.LOGGER.error("[DN] 点位组配置损坏，已拒绝加载并保留原文件：{}", groupsPath);
            }
        }
        if (loadFailed) {
            return;
        }
        importRoots(sRoot, gRoot);
    }

    /**
     * 从 JSON 根导入（加载与迁移共用）。会清空当前内存数据。
     *
     * @param spawnersRoot spawners.json 根（null 视为空）
     * @param groupsRoot   groups.json 根（新格式或旧 pointgroups 根；null 视为空）
     */
    public synchronized void importRoots(JsonObject spawnersRoot, JsonObject groupsRoot) {
        spawners.clear();
        points.clear();
        groups.clear();
        loadNotes.clear();
        needsRewrite = false;

        // 1) 解析 groups.json：新格式（points/groups 对象）直接收；旧格式（组名→数组）先记下
        Map<String, List<String>> legacyGroups = new LinkedHashMap<>();
        if (groupsRoot != null) {
            JsonElement pEl = groupsRoot.get("points");
            JsonElement gEl = groupsRoot.get("groups");
            boolean newFormat = pEl != null && pEl.isJsonObject() && gEl != null && gEl.isJsonObject();
            if (newFormat) {
                for (Map.Entry<String, JsonElement> e : pEl.getAsJsonObject().entrySet()) {
                    if (e.getValue().isJsonObject()) {
                        points.put(e.getKey(), SpawnerPoint.fromJson(e.getValue().getAsJsonObject()));
                    }
                }
                for (Map.Entry<String, JsonElement> e : gEl.getAsJsonObject().entrySet()) {
                    if (e.getValue().isJsonArray()) {
                        groups.put(e.getKey(), stringList(e.getValue().getAsJsonArray()));
                    }
                }
            } else {
                for (Map.Entry<String, JsonElement> e : groupsRoot.entrySet()) {
                    if (e.getValue().isJsonArray()) {
                        legacyGroups.put(e.getKey(), stringList(e.getValue().getAsJsonArray()));
                    }
                }
                if (!legacyGroups.isEmpty()) {
                    needsRewrite = true;
                }
            }
        }

        // 2) 解析 spawners.json（新格式 / 旧格式都过 Spawner.fromJson）
        Map<String, Spawner> parsed = new LinkedHashMap<>();
        if (spawnersRoot != null) {
            for (Map.Entry<String, JsonElement> e : spawnersRoot.entrySet()) {
                if (!e.getValue().isJsonObject()) {
                    loadNotes.add("刷兵器 " + e.getKey() + " 不是对象，已忽略");
                    needsRewrite = true;
                    continue;
                }
                Spawner s = Spawner.fromJson(e.getValue().getAsJsonObject());
                String norm = Spawner.normalizeCount(s.count);
                if (norm == null) {
                    loadNotes.add("刷兵器 " + e.getKey() + " 的 count=\"" + s.count + "\" 无法解析，已回退为 1");
                    s.count = "1";
                    needsRewrite = true;
                } else {
                    s.count = norm;
                }
                parsed.put(e.getKey(), s);
            }
        }

        // 3) 旧内联点位 → 全局点池（重名加前缀）
        Map<String, Map<String, String>> perSpawnerRename = new LinkedHashMap<>();
        Map<String, List<String>> oldNameToNew = new LinkedHashMap<>();
        for (Map.Entry<String, Spawner> e : parsed.entrySet()) {
            Spawner s = e.getValue();
            if (s.legacyInlinePoints.isEmpty()) {
                continue;
            }
            needsRewrite = true;
            Map<String, String> rename = new LinkedHashMap<>();
            for (Map.Entry<String, SpawnerPoint> pe : s.legacyInlinePoints.entrySet()) {
                String base = pe.getKey();
                String key = base;
                if (points.containsKey(key)) {
                    key = e.getKey() + "_" + base;
                }
                int n = 2;
                while (points.containsKey(key)) {
                    key = e.getKey() + "_" + base + "_" + n;
                    n++;
                }
                points.put(key, pe.getValue());
                rename.put(base, key);
                oldNameToNew.computeIfAbsent(base, k -> new ArrayList<>()).add(key);
                loadNotes.add("旧内联点位 " + e.getKey() + "/" + base + " → " + key);
            }
            perSpawnerRename.put(e.getKey(), rename);
        }

        // 4) 旧引用（point 字符串 / 内联点位）→ points 引用列表
        for (Map.Entry<String, Spawner> e : parsed.entrySet()) {
            Spawner s = e.getValue();
            Map<String, String> rename = perSpawnerRename.getOrDefault(e.getKey(), Map.of());
            String legacy = s.legacyPoint;
            if (legacy != null && !legacy.isBlank()) {
                needsRewrite = true;
                String ref = legacy.trim();
                if (ref.startsWith("group:")) {
                    addRef(s, "g:" + ref.substring("group:".length()));
                } else if (ref.startsWith("g:")) {
                    addRef(s, ref);
                } else {
                    addRef(s, rename.getOrDefault(ref, ref));
                }
            } else if (!s.legacyInlinePoints.isEmpty()) {
                // 没有显式引用：自动建一个独立组，引用它
                String groupName = e.getKey();
                if (groups.containsKey(groupName) || legacyGroups.containsKey(groupName)) {
                    groupName = e.getKey() + "_points";
                }
                int n = 2;
                while (groups.containsKey(groupName) || legacyGroups.containsKey(groupName)) {
                    groupName = e.getKey() + "_points_" + n;
                    n++;
                }
                List<String> names = new ArrayList<>();
                for (String mapped : rename.values()) {
                    names.add(mapped);
                }
                groups.put(groupName, names);
                addRef(s, "g:" + groupName);
                loadNotes.add("刷兵器 " + e.getKey() + " 的旧内联点位已拆成点组 " + groupName);
            }
            s.legacyPoint = null;
            s.legacyInlinePoints.clear();
        }

        // 5) 旧 pointgroups（成员为点名 / 刷兵器名 / 旧内联点名）→ 新 groups
        for (Map.Entry<String, List<String>> ge : legacyGroups.entrySet()) {
            LinkedHashSet<String> members = new LinkedHashSet<>();
            for (String member : ge.getValue()) {
                if (member == null || member.isBlank()) {
                    continue;
                }
                if (oldNameToNew.containsKey(member)) {
                    members.addAll(oldNameToNew.get(member));
                } else if (parsed.containsKey(member)) {
                    // 旧写法：成员写刷兵器名 → 展开成该刷兵器的点位
                    members.addAll(expandRefs(parsed.get(member).points, groups));
                } else if (points.containsKey(member)) {
                    members.add(member);
                } else {
                    members.add(member);
                    loadNotes.add("点组 " + ge.getKey() + " 引用的点位 " + member + " 不存在（保留原样）");
                }
            }
            groups.put(ge.getKey(), new ArrayList<>(members));
        }

        spawners.putAll(parsed);
    }

    private static void addRef(Spawner s, String ref) {
        if (ref != null && !ref.isBlank() && !s.points.contains(ref)) {
            s.points.add(ref);
        }
    }

    private static List<String> stringList(JsonArray arr) {
        List<String> out = new ArrayList<>();
        for (JsonElement el : arr) {
            if (el.isJsonPrimitive()) {
                out.add(el.getAsString());
            }
        }
        return out;
    }

    /**
     * 写盘（新格式）。坏文件被拒绝加载时返回 {@code false} 且不覆盖原文件；写完回读校验。
     */
    public synchronized boolean saveNow() {
        if (loadFailed) {
            DeltaNexus.LOGGER.error("[DN] 刷怪器配置处于损坏状态，拒绝覆盖写盘（原文件保留）：{}", dir);
            return false;
        }
        JsonObject root = new JsonObject();
        for (Map.Entry<String, Spawner> e : spawners.entrySet()) {
            root.add(e.getKey(), e.getValue().toJson());
        }
        JsonConfigWriter.writeJsonNow(spawnersPath, root);

        JsonObject g = new JsonObject();
        JsonObject pts = new JsonObject();
        for (Map.Entry<String, SpawnerPoint> e : points.entrySet()) {
            pts.add(e.getKey(), e.getValue().toJson());
        }
        JsonObject gr = new JsonObject();
        for (Map.Entry<String, List<String>> e : groups.entrySet()) {
            JsonArray arr = new JsonArray();
            for (String s : e.getValue()) {
                arr.add(s);
            }
            gr.add(e.getKey(), arr);
        }
        g.add("points", pts);
        g.add("groups", gr);
        JsonConfigWriter.writeJsonNow(groupsPath, g);

        // 回读校验（writeJsonNow 吞 IOException，必须确认落盘可解析）
        JsonObject backS = JsonConfigWriter.readJson(spawnersPath);
        JsonObject backG = JsonConfigWriter.readJson(groupsPath);
        if (backS == null || backG == null) {
            DeltaNexus.LOGGER.error("[DN] 刷怪器配置写盘后回读失败：{}", dir);
            return false;
        }
        needsRewrite = false;
        return true;
    }

    public boolean loadFailed() {
        return loadFailed;
    }

    /** @return 是否读到旧格式内容（需要落盘成新格式）。 */
    public boolean needsRewrite() {
        return needsRewrite;
    }

    /** @return 加载/迁移时的提示（重名重命名、count 回退等）。 */
    public List<String> loadNotes() {
        return List.copyOf(loadNotes);
    }

    // ------------------------------------------------------------------
    // 查询 / 修改
    // ------------------------------------------------------------------

    public boolean has(String name) {
        return spawners.containsKey(name);
    }

    public Spawner get(String name) {
        return spawners.get(name);
    }

    public Map<String, Spawner> spawnersMutable() {
        return spawners;
    }

    public Map<String, SpawnerPoint> points() {
        return points;
    }

    public Map<String, SpawnerPoint> pointsMutable() {
        return points;
    }

    public SpawnerPoint point(String name) {
        return name == null ? null : points.get(name);
    }

    /** 全局唯一的点位名（{@code prefix + n}，从 1 递增）。 */
    public String uniquePointName(String prefix) {
        String p = prefix == null ? "p_" : prefix;
        int n = 1;
        while (points.containsKey(p + n)) {
            n++;
        }
        return p + n;
    }

    /**
     * 往全局点池加点位。
     *
     * @return 实际使用的点名（重名自动加后缀 {@code _2}、{@code _3}…）
     */
    public String addPoint(String desiredName, SpawnerPoint point) {
        if (point == null) {
            return null;
        }
        String base = desiredName == null || desiredName.isBlank() ? "p" : desiredName.trim();
        String name = base;
        int n = 2;
        while (points.containsKey(name)) {
            name = base + "_" + n;
            n++;
        }
        points.put(name, point);
        return name;
    }

    /** 删点位：同时从点组与刷兵器引用里清掉。 */
    public boolean removePoint(String name) {
        if (name == null || points.remove(name) == null) {
            return false;
        }
        for (List<String> members : groups.values()) {
            members.removeIf(r -> name.equals(r));
        }
        for (Spawner s : spawners.values()) {
            s.points.removeIf(r -> name.equals(r));
        }
        return true;
    }

    public List<String> namesForPattern(String pattern) {
        List<String> out = new ArrayList<>();
        for (String name : spawners.keySet()) {
            if (GlobalConfig.matches(pattern, name)) {
                out.add(name);
            }
        }
        return out;
    }

    /** 收集全局点池里匹配 pattern 的点名（去重、保持插入序）。 */
    public List<String> collectPointNames(String pattern) {
        List<String> out = new ArrayList<>();
        for (String ptn : points.keySet()) {
            if (GlobalConfig.matches(pattern, ptn)) {
                out.add(ptn);
            }
        }
        return out;
    }

    public Map<String, List<String>> groups() {
        return groups;
    }

    public Map<String, List<String>> groupsMutable() {
        return groups;
    }

    /** 解析刷兵器的目标点位列表（组展开、去重；启用过滤由调用方处理）。 */
    public List<String> resolvePointTargets(Spawner s) {
        if (s == null) {
            return List.of();
        }
        return expandRefs(s.points, groups);
    }

    /**
     * 展开引用列表：点名原样加入；{@code g:组名}（兼容 {@code group:组名}）展开成组内点名。
     */
    public List<String> expandRefs(List<String> refs, Map<String, List<String>> groupsMap) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (refs == null) {
            return List.of();
        }
        for (String ref : refs) {
            if (ref == null || ref.isBlank()) {
                continue;
            }
            String gname = null;
            if (ref.startsWith("g:")) {
                gname = ref.substring(2);
            } else if (ref.startsWith("group:")) {
                gname = ref.substring("group:".length());
            }
            if (gname != null) {
                List<String> g = groupsMap == null ? null : groupsMap.get(gname);
                if (g != null) {
                    for (String m : g) {
                        if (m != null && !m.isBlank()) {
                            out.add(m);
                        }
                    }
                }
            } else {
                out.add(ref);
            }
        }
        return new ArrayList<>(out);
    }

    /** 某个点位被哪些刷兵器引用（用于删除点位前提示/页面展示）。 */
    public List<String> spawnersUsingPoint(String pointName) {
        List<String> out = new ArrayList<>();
        if (pointName == null) {
            return out;
        }
        for (Map.Entry<String, Spawner> e : spawners.entrySet()) {
            if (expandRefs(e.getValue().points, groups).contains(pointName)) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    public void logLoadSummary() {
        DeltaNexus.LOGGER.info("[DN] 刷怪器配置加载完成：{}（刷兵器 {} / 点位 {} / 点位组 {}）",
                dir, spawners.size(), points.size(), groups.size());
        for (String note : loadNotes) {
            DeltaNexus.LOGGER.warn("[DN] 刷怪器迁移提示：{}", note);
        }
        if (needsRewrite) {
            DeltaNexus.LOGGER.info("[DN] 刷怪器配置检测到旧格式，下次保存将写成新格式（points 引用 + groups.json 点池）");
        }
    }
}
