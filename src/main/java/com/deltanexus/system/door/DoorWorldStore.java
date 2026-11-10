package com.deltanexus.system.door;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 世界层门禁配置（{@code saves/<世界>/deltanexus/doors.json}）。
 *
 * <p>照 {@code spawner/SpawnerWorldStore} 的路径模式（{@code docs/0.6.0REBUILD-PLAN.md} §6-3）：
 * 以「世界文件夹路径」为键、不持有任何世界引用，克隆世界文件夹后配置自动携带。</p>
 *
 * <p>文件形状：</p>
 * <pre>{@code
 * {
 *   "doors": {
 *     "deltanexus:match_raid_demo|10,64,-3": {
 *       "x": 10, "y": 64, "z": -3,
 *       "dimension": "deltanexus:match_raid_demo",
 *       "cards": ["red_key", "master_key"],
 *       "once_only": false
 *     }
 *   },
 *   "cards": {
 *     "red_key": { "display_name": "红钥匙", "kind": "permanent", "uses": 0,
 *                  "item": "minecraft:iron_ingot" }
 *   }
 * }
 * }</pre>
 *
 * <p><b>只存门与卡的定义，不存门的开/关</b>：开关是原版 {@code DoorBlock.OPEN} 方块状态，
 * 崩服重进天然是关的（{@code REF-KEYACCESS.md} §9.1 第 1 条）。</p>
 */
public final class DoorWorldStore {

    private final Path dir;
    private final Path doorsPath;

    /** 受管门（键 = {@link DoorEntry#keyOf}，插入序）。 */
    private final Map<String, DoorEntry> doors = new LinkedHashMap<>();
    /** 卡定义（卡 id → 定义，插入序）。 */
    private final Map<String, DoorCardDef> cards = new LinkedHashMap<>();

    public DoorWorldStore(Path worldFolderPath) {
        this.dir = worldFolderPath.resolve("deltanexus");
        this.doorsPath = dir.resolve("doors.json");
    }

    /** @return 本世界门禁配置所在目录 */
    public Path dir() {
        return dir;
    }

    /** @return {@code doors.json} 路径 */
    public Path doorsPath() {
        return doorsPath;
    }

    // ------------------------------------------------------------------
    // 读写
    // ------------------------------------------------------------------

    public synchronized void load() {
        doors.clear();
        cards.clear();
        JsonObject root = JsonConfigWriter.readJson(doorsPath);
        if (root != null) {
            JsonObject doorObj = obj(root, "doors");
            if (doorObj != null) {
                for (Map.Entry<String, JsonElement> e : doorObj.entrySet()) {
                    if (!e.getValue().isJsonObject()) {
                        continue;
                    }
                    DoorEntry entry = doorFromJson(e.getKey(), e.getValue().getAsJsonObject());
                    if (entry != null) {
                        doors.put(entry.key(), entry);
                    }
                }
            }
            JsonObject cardObj = obj(root, "cards");
            if (cardObj != null) {
                for (Map.Entry<String, JsonElement> e : cardObj.entrySet()) {
                    if (!e.getValue().isJsonObject()) {
                        continue;
                    }
                    DoorCardDef def = cardFromJson(e.getKey(), e.getValue().getAsJsonObject());
                    if (def != null && !def.id.isEmpty()) {
                        cards.put(def.id.toLowerCase(java.util.Locale.ROOT), def);
                    }
                }
            }
        }
    }

    /** @return 是否还有内容（决定要不要写盘） */
    public synchronized boolean isEmpty() {
        return doors.isEmpty() && cards.isEmpty();
    }

    public synchronized void saveNow() {
        JsonConfigWriter.writeJsonNow(doorsPath, toJson());
    }

    public synchronized void save() {
        JsonConfigWriter.saveJsonDebounced(doorsPath, toJson());
    }

    private synchronized JsonObject toJson() {
        JsonObject root = new JsonObject();
        JsonObject doorObj = new JsonObject();
        for (DoorEntry entry : doors.values()) {
            JsonObject o = new JsonObject();
            o.addProperty("dimension", entry.dimension);
            o.addProperty("x", entry.x);
            o.addProperty("y", entry.y);
            o.addProperty("z", entry.z);
            JsonArray arr = new JsonArray();
            for (String id : entry.cards) {
                arr.add(id);
            }
            o.add("cards", arr);
            if (entry.onceOnly) {
                o.addProperty("once_only", true);
            }
            doorObj.add(entry.key(), o);
        }
        root.add("doors", doorObj);

        JsonObject cardObj = new JsonObject();
        for (DoorCardDef def : cards.values()) {
            JsonObject o = new JsonObject();
            if (!def.displayName.isEmpty()) {
                o.addProperty("display_name", def.displayName);
            }
            o.addProperty("kind", def.kind.id());
            if (def.kind == DoorCardDef.Kind.DURABLE) {
                o.addProperty("uses", def.maxUses());
            }
            o.addProperty("item", def.itemId);
            cardObj.add(def.id, o);
        }
        root.add("cards", cardObj);
        return root;
    }

    /** 首次访问时写一份带三种卡示例的空表（不登记任何门）。 */
    public synchronized void writeDefaultIfMissing() {
        if (java.nio.file.Files.exists(doorsPath)) {
            return;
        }
        cards.putIfAbsent("red_key",
                new DoorCardDef("red_key", "红钥匙", DoorCardDef.Kind.PERMANENT, 0, "minecraft:iron_ingot"));
        cards.putIfAbsent("blue_key",
                new DoorCardDef("blue_key", "蓝卡（一次性）", DoorCardDef.Kind.ONCE, 1, "minecraft:paper"));
        cards.putIfAbsent("yellow_key",
                new DoorCardDef("yellow_key", "黄钥匙（耐久 5）", DoorCardDef.Kind.DURABLE, 5,
                        "minecraft:gold_ingot"));
        saveNow();
    }

    /** 日志摘要（首次加载时打一行，便于服主确认文件位置）。 */
    public synchronized void logLoadSummary() {
        DeltaNexus.LOGGER.info("[DN] 门禁配置 {}：{} 扇受管门，{} 种卡", doorsPath,
                doors.size(), cards.size());
    }

    // ------------------------------------------------------------------
    // 门
    // ------------------------------------------------------------------

    /**
     * 按坐标查受管门。
     *
     * @param dimension 维度 id
     * @param x         X
     * @param y         Y
     * @param z         Z
     * @return 登记项；未登记返回 {@code null}
     */
    public synchronized DoorEntry doorAt(String dimension, int x, int y, int z) {
        return doors.get(DoorEntry.keyOf(dimension, x, y, z));
    }

    /**
     * 登记 / 覆盖一扇门。
     *
     * @param entry 登记项
     */
    public synchronized void putDoor(DoorEntry entry) {
        if (entry == null) {
            return;
        }
        doors.put(entry.key(), entry);
        save();
    }

    /**
     * 取消登记一扇门。
     *
     * @param dimension 维度 id
     * @param x         X
     * @param y         Y
     * @param z         Z
     * @return 原来是否登记过
     */
    public synchronized boolean removeDoor(String dimension, int x, int y, int z) {
        boolean removed = doors.remove(DoorEntry.keyOf(dimension, x, y, z)) != null;
        if (removed) {
            save();
        }
        return removed;
    }

    /** @return 全部受管门（副本，插入序） */
    public synchronized List<DoorEntry> allDoors() {
        return new ArrayList<>(doors.values());
    }

    /** @return 受管门数量 */
    public synchronized int doorCount() {
        return doors.size();
    }

    // ------------------------------------------------------------------
    // 卡
    // ------------------------------------------------------------------

    /**
     * 按 id 查卡定义。
     *
     * @param cardId 卡 id（大小写不敏感）
     * @return 定义；未定义返回 {@code null}
     */
    public synchronized DoorCardDef card(String cardId) {
        if (cardId == null || cardId.isBlank()) {
            return null;
        }
        return cards.get(cardId.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * 登记 / 覆盖一种卡。
     *
     * @param def 定义
     */
    public synchronized void putCard(DoorCardDef def) {
        if (def == null || def.id.isEmpty()) {
            return;
        }
        cards.put(def.id.toLowerCase(java.util.Locale.ROOT), def);
        save();
    }

    /**
     * 删除一种卡。
     *
     * @param cardId 卡 id
     * @return 原来是否存在
     */
    public synchronized boolean removeCard(String cardId) {
        if (cardId == null || cardId.isBlank()) {
            return false;
        }
        boolean removed = cards.remove(cardId.trim().toLowerCase(java.util.Locale.ROOT)) != null;
        if (removed) {
            save();
        }
        return removed;
    }

    /** @return 全部卡定义（副本，插入序） */
    public synchronized List<DoorCardDef> allCards() {
        return new ArrayList<>(cards.values());
    }

    /** @return 卡定义数量 */
    public synchronized int cardCount() {
        return cards.size();
    }

    // ------------------------------------------------------------------
    // 解析
    // ------------------------------------------------------------------

    private static DoorEntry doorFromJson(String key, JsonObject o) {
        String dimension = string(o, "dimension");
        Integer x = integer(o, "x");
        Integer y = integer(o, "y");
        Integer z = integer(o, "z");
        if (dimension == null || x == null || y == null || z == null) {
            // 键里也能解析出坐标，缺字段时退回键（老文件/手改容错）
            DoorEntry fromKey = parseKey(key);
            if (fromKey == null) {
                return null;
            }
            dimension = fromKey.dimension;
            x = fromKey.x;
            y = fromKey.y;
            z = fromKey.z;
        }
        List<String> cardList = new ArrayList<>();
        JsonArray arr = array(o, "cards");
        if (arr != null) {
            for (JsonElement e : arr) {
                if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                    String id = e.getAsString().trim();
                    if (!id.isEmpty()) {
                        cardList.add(id);
                    }
                }
            }
        }
        boolean onceOnly = bool(o, "once_only");
        return new DoorEntry(dimension, x, y, z, cardList, onceOnly);
    }

    private static DoorCardDef cardFromJson(String key, JsonObject o) {
        String id = key == null ? "" : key.trim();
        if (id.isEmpty()) {
            return null;
        }
        DoorCardDef.Kind kind = DoorCardDef.Kind.parse(string(o, "kind"));
        if (kind == null) {
            kind = DoorCardDef.Kind.PERMANENT;
        }
        Integer uses = integer(o, "uses");
        return new DoorCardDef(id, string(o, "display_name"), kind,
                uses == null ? 0 : uses, string(o, "item"));
    }

    /** 从 {@code 维度|x,y,z} 解析（容错用）。 */
    private static DoorEntry parseKey(String key) {
        if (key == null) {
            return null;
        }
        int bar = key.lastIndexOf('|');
        if (bar <= 0) {
            return null;
        }
        String dimension = key.substring(0, bar);
        String[] parts = key.substring(bar + 1).split(",");
        if (parts.length != 3) {
            return null;
        }
        try {
            return new DoorEntry(dimension, Integer.parseInt(parts[0].trim()),
                    Integer.parseInt(parts[1].trim()), Integer.parseInt(parts[2].trim()),
                    List.of(), false);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static JsonObject obj(JsonObject root, String key) {
        JsonElement e = root.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static JsonArray array(JsonObject root, String key) {
        JsonElement e = root.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : null;
    }

    private static String string(JsonObject root, String key) {
        JsonElement e = root.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            return null;
        }
        String text = e.getAsString().trim();
        return text.isEmpty() ? null : text;
    }

    private static Integer integer(JsonObject root, String key) {
        JsonElement e = root.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        return e.getAsInt();
    }

    private static boolean bool(JsonObject root, String key) {
        JsonElement e = root.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }
}
