package com.deltanexus.system.match.core;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.extract.ExtractConfig;
import com.deltanexus.system.match.raid.RaidDefinition;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 撤离点「一个战局独立一份」的归属与迁移（34 期）。
 *
 * <p>旧配置里同一个撤离点 id 可以被多个战局引用（全局点库）。34 期起用户要求每个战局
 * 各有一份独立副本：打开 / 操作配置前先调 {@link #migrateShared()} 把共享点按战局复制成
 * 新 id（{@code <战局id>_ex_<n>}）并改写该战局的引用与概率；编辑前再调
 * {@link #ensureOwned(String, String)} 兜底，避免一次编辑串改到别的战局。</p>
 *
 * <p>文件格式保持不变：点位仍存 {@code extract/points.json}，战局仍用 id 引用。</p>
 */
public final class ExtractOwnership {

    private ExtractOwnership() {
    }

    /** 按战局 id 字典序取全部战局（固定顺序，保证复制结果可预期）。 */
    private static List<RaidDefinition> sortedRaids() {
        List<String> ids = new ArrayList<>(MatchRegistry.all().keySet());
        ids.sort(String::compareTo);
        List<RaidDefinition> out = new ArrayList<>();
        for (String id : ids) {
            RaidDefinition raid = MatchRegistry.byId(id).orElse(null);
            if (raid != null) {
                out.add(raid);
            }
        }
        return out;
    }

    /** @return 战局引用的全部撤离点 id（去重保序）。 */
    private static Set<String> refsOf(RaidDefinition raid) {
        return new LinkedHashSet<>(raid.extractPoints());
    }

    /** @return 该战局是否引用了这个撤离点。 */
    public static boolean references(RaidDefinition raid, String pointId) {
        return raid != null && pointId != null && !pointId.isEmpty() && raid.extractPoints().contains(pointId);
    }

    /**
     * 把所有被多个战局共享的撤离点按战局复制成独立副本并改写引用。
     *
     * <p>幂等：没有共享点时直接返回、不读写任何文件。</p>
     */
    public static void migrateShared() {
        List<RaidDefinition> raids = sortedRaids();
        if (raids.isEmpty()) {
            return;
        }
        boolean shared = false;
        Map<String, String> owner = new HashMap<>();
        for (RaidDefinition raid : raids) {
            for (String ref : refsOf(raid)) {
                String first = owner.putIfAbsent(ref, raid.id());
                if (first != null && !first.equals(raid.id())) {
                    shared = true;
                    break;
                }
            }
            if (shared) {
                break;
            }
        }
        if (!shared) {
            return;
        }
        JsonObject root = JsonConfigWriter.readJson(ExtractConfig.standardPath());
        JsonObject points = root != null && root.has("points") && root.get("points").isJsonObject()
                ? root.getAsJsonObject("points") : null;
        if (root == null || points == null) {
            return;
        }
        owner.clear();
        Map<String, Map<String, String>> remaps = new LinkedHashMap<>();
        for (RaidDefinition raid : raids) {
            Map<String, String> remap = new LinkedHashMap<>();
            for (String ref : refsOf(raid)) {
                String first = owner.putIfAbsent(ref, raid.id());
                if (first == null || first.equals(raid.id())) {
                    continue;
                }
                JsonElement raw = points.get(ref);
                if (raw == null || !raw.isJsonObject()) {
                    continue;
                }
                String newId = newPointId(raid.id(), points);
                if (newId == null) {
                    DeltaNexus.LOGGER.warn("[DN] 撤离点独立副本 id 用尽：战局 {} 点位 {}", raid.id(), ref);
                    continue;
                }
                JsonObject copy = raw.getAsJsonObject().deepCopy();
                copy.addProperty("dimension", raid.dimension());
                points.add(newId, copy);
                owner.put(newId, raid.id());
                remap.put(ref, newId);
            }
            if (!remap.isEmpty()) {
                remaps.put(raid.id(), remap);
            }
        }
        if (remaps.isEmpty()) {
            return;
        }
        if (!writeVerified(ExtractConfig.standardPath(), root)) {
            DeltaNexus.LOGGER.warn("[DN] 撤离点独立副本写盘失败，跳过迁移");
            return;
        }
        ExtractConfig.reload();
        boolean anyRaid = false;
        for (Map.Entry<String, Map<String, String>> entry : remaps.entrySet()) {
            if (rewriteRaid(entry.getKey(), entry.getValue())) {
                anyRaid = true;
            }
        }
        if (anyRaid) {
            MatchRegistry.reload();
        }
    }

    /**
     * 编辑前保证该点只属于这个战局：若还被别的战局引用，立即给当前战局复制一份并改写引用。
     *
     * @return 当前战局应当编辑的撤离点 id（未共享 / 不归属时原样返回）
     */
    public static String ensureOwned(String raidId, String pointId) {
        if (raidId == null || raidId.isEmpty() || pointId == null || pointId.isEmpty()) {
            return pointId;
        }
        RaidDefinition raid = MatchRegistry.byId(raidId).orElse(null);
        if (raid == null || !references(raid, pointId)) {
            return pointId;
        }
        boolean shared = false;
        for (RaidDefinition other : MatchRegistry.all().values()) {
            if (!other.id().equals(raidId) && references(other, pointId)) {
                shared = true;
                break;
            }
        }
        if (!shared) {
            return pointId;
        }
        JsonObject root = JsonConfigWriter.readJson(ExtractConfig.standardPath());
        JsonObject points = root != null && root.has("points") && root.get("points").isJsonObject()
                ? root.getAsJsonObject("points") : null;
        if (root == null || points == null) {
            return pointId;
        }
        JsonElement raw = points.get(pointId);
        if (raw == null || !raw.isJsonObject()) {
            return pointId;
        }
        String newId = newPointId(raidId, points);
        if (newId == null) {
            return pointId;
        }
        JsonObject copy = raw.getAsJsonObject().deepCopy();
        copy.addProperty("dimension", raid.dimension());
        points.add(newId, copy);
        if (!writeVerified(ExtractConfig.standardPath(), root)) {
            return pointId;
        }
        ExtractConfig.reload();
        if (!rewriteRaid(raidId, Map.of(pointId, newId))) {
            return pointId;
        }
        MatchRegistry.reload();
        return newId;
    }

    /** 为战局生成一个未被占用的独立撤离点 id（{@code <战局id>_ex_<n>}，超长时退化为带哈希的形式）。 */
    public static String newPointId(String raidId, JsonObject points) {
        String base = raidId == null ? "" : raidId;
        for (int i = 1; i <= 9999; i++) {
            String candidate = base + "_ex_" + i;
            if (candidate.length() > 64) {
                candidate = "ex_" + Integer.toHexString(base.hashCode() & 0x7fffffff) + "_" + i;
            }
            if (!points.has(candidate) && ExtractConfig.byId(candidate) == null) {
                return candidate;
            }
        }
        return null;
    }

    /** 改写战局 JSON 内对撤离点的全部引用（全局列表、队伍专属列表、概率表键）。 */
    private static boolean rewriteRaid(String raidId, Map<String, String> remap) {
        Path file = MatchRegistry.raidsDir().resolve(raidId + ".json");
        if (!Files.isRegularFile(file)) {
            return false;
        }
        JsonObject json = JsonConfigWriter.readJson(file);
        if (json == null) {
            return false;
        }
        replaceRefs(json.get("extract_points"), remap);
        if (json.has("extract_probabilities") && json.get("extract_probabilities").isJsonObject()) {
            JsonObject probs = json.getAsJsonObject("extract_probabilities");
            for (Map.Entry<String, String> entry : remap.entrySet()) {
                if (probs.has(entry.getKey())) {
                    JsonElement value = probs.remove(entry.getKey());
                    if (!probs.has(entry.getValue())) {
                        probs.add(entry.getValue(), value);
                    }
                }
            }
        }
        if (RaidDefinition.fromJson(json, raidId) == null) {
            return false;
        }
        return writeVerified(file, json);
    }

    private static void replaceRefs(JsonElement element, Map<String, String> remap) {
        if (element == null || !element.isJsonArray()) {
            return;
        }
        JsonArray array = element.getAsJsonArray();
        for (int i = 0; i < array.size(); i++) {
            JsonElement item = array.get(i);
            if (item != null && item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                String mapped = remap.get(item.getAsString());
                if (mapped != null) {
                    array.set(i, new com.google.gson.JsonPrimitive(mapped));
                }
            }
        }
    }

    /** 写盘 + 回读校验（与其它配置服务同一口径）。 */
    private static boolean writeVerified(Path file, JsonObject expected) {
        try {
            JsonConfigWriter.writeJsonNow(file, expected);
            JsonObject back = JsonConfigWriter.readJson(file);
            if (back == null) {
                return false;
            }
            JsonElement normalized = JsonParser.parseString(expected.toString());
            return back.equals(normalized);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 撤离点归属写盘失败 {}：{}", file, e.toString());
            return false;
        }
    }
}
