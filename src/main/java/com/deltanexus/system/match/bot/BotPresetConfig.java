package com.deltanexus.system.match.bot;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.common.JsonReads;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 人机预设库（B14-B，用户 m21880）：{@code config/deltanexus/match/bot_presets.json} 的读写与缓存。
 *
 * <p><b>为什么预设单独一个文件而不是塞进 {@code match/global.json}</b>：用户要求「管理员可以配置人机
 * 预设，每个对局还可以配置填充的人机预设池」——预设是<b>跨战局复用的命名模板</b>，战局里只存
 * 预设 id 的列表。把模板放在全局配置里会让 {@code global.json} 变成一个「预设 + 全局规则」的
 * 混合体，Web 编辑器与 schema 都得为它开特例；单独一份文件则天然对应「一个页面改一类东西」。</p>
 *
 * <p><b>热更语义</b>：战局开始那一刻把用到的预设<b>快照</b>进 {@code RaidMatchInstance}，
 * 所以管理员改预设只影响<b>之后新开的局</b>，不会让打了一半的战局里的人机血条突然变。</p>
 *
 * <p>读写范式与 {@code compat/dfs/DfsLinkConfig} 一致：内存里一个 {@code volatile} 快照，
 * 写盘走 {@link JsonConfigWriter} 的防反跳，读盘失败回落默认值（默认 = 空库，一个预设都没有，
 * 因此「开启填充人机但没配预设」不会刷出任何东西，也不会报错）。</p>
 */
public final class BotPresetConfig {

    /** 配置文件名（位于 {@code config/deltanexus/match/}）。 */
    public static final String FILE_NAME = "bot_presets.json";

    /** 配置结构版本；字段改名时用于迁移。 */
    public static final int VERSION = 1;

    /** 预设总数上限（防手滑写几千条把编辑器拖死）。 */
    public static final int MAX_PRESETS = 128;

    /** 配置路径（首次访问时求值，与其它 Config 一致）。 */
    private static final Path PATH = ConfigPaths.standard().resolve(ConfigPaths.Module.MATCH, FILE_NAME);

    /** 当前生效的预设库；整体替换，读方无需加锁。 */
    private static volatile Map<String, BotPreset> presets = Map.of();

    private BotPresetConfig() {
    }

    // ------------------------------------------------------------------ 读取

    /**
     * @param id 预设 id（大小写/空白容错）
     * @return 预设；不存在或 id 为空返回 {@code null}
     */
    @Nullable
    public static BotPreset get(@Nullable String id) {
        String key = BotPreset.normalizeId(id);
        return key.isEmpty() ? null : presets.get(key);
    }

    /** @return 全部预设（按 id 字典序，不可变） */
    public static List<BotPreset> all() {
        return List.copyOf(presets.values());
    }

    /** @return 预设数量 */
    public static int size() {
        return presets.size();
    }

    /** @return 是否一个预设都没有（「开启填充但没配预设」是合法状态） */
    public static boolean isEmpty() {
        return presets.isEmpty();
    }

    /** @return 全部预设 id（按字典序，不可变） */
    public static List<String> ids() {
        return List.copyOf(presets.keySet());
    }

    /**
     * 把战局里配置的预设 id 池解析成实际预设（跳过不存在的 id，并记一次日志）。
     *
     * <p>战局 JSON 里写的是 id 字符串；解析失败的战局<b>不该</b>整个开不了局——
     * 少刷几个人机比拒绝开局好得多，所以这里只 warn。</p>
     *
     * @param ids 预设 id 池（可为 null/空）
     * @return 解析出的预设（不可变；全部失效时为空表）
     */
    public static List<BotPreset> resolvePool(@Nullable List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<BotPreset> out = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String id : ids) {
            BotPreset preset = get(id);
            if (preset == null) {
                if (id != null && !id.isBlank()) {
                    missing.add(id.trim());
                }
                continue;
            }
            out.add(preset);
        }
        if (!missing.isEmpty()) {
            DeltaNexus.LOGGER.warn("[DN] 战局引用了不存在的人机预设 {}，已跳过（现有预设：{}）",
                    missing, ids());
        }
        return List.copyOf(out);
    }

    // ------------------------------------------------------------------ 写入

    /**
     * 新增或替换一个预设并写盘。
     *
     * @param preset 预设（null 忽略）
     * @return 是否写入成功（预设数已达 {@value #MAX_PRESETS} 且是新增时返回 false）
     */
    public static synchronized boolean put(@Nullable BotPreset preset) {
        if (preset == null) {
            return false;
        }
        Map<String, BotPreset> next = new LinkedHashMap<>(presets);
        boolean isNew = !next.containsKey(preset.id());
        if (isNew && next.size() >= MAX_PRESETS) {
            return false;
        }
        next.put(preset.id(), preset);
        apply(next);
        return true;
    }

    /**
     * 删除一个预设并写盘。
     *
     * @param id 预设 id
     * @return 是否真的删掉了（不存在返回 false）
     */
    public static synchronized boolean remove(@Nullable String id) {
        String key = BotPreset.normalizeId(id);
        if (key.isEmpty() || !presets.containsKey(key)) {
            return false;
        }
        Map<String, BotPreset> next = new LinkedHashMap<>(presets);
        next.remove(key);
        apply(next);
        return true;
    }

    /** 从磁盘重读；文件缺失/损坏时回到默认值并重新写一份默认文件。 */
    public static synchronized void reload() {
        JsonObject root = JsonConfigWriter.readJson(PATH);
        if (root == null) {
            presets = Map.of();
            writeDefaultIfMissing();
            return;
        }
        presets = fromJson(root);
    }

    /** 文件不存在时写一份默认（空库）配置，返回是否真的写了。 */
    public static synchronized boolean writeDefaultIfMissing() {
        if (Files.exists(PATH)) {
            return false;
        }
        JsonConfigWriter.writeJsonNow(PATH, toJson(Map.of()));
        return true;
    }

    /** 配置路径（诊断与 Web 用）。 */
    public static Path path() {
        return PATH;
    }

    /** 仅供测试：直接覆盖内存值，不写盘。 */
    public static void overrideForTests(@Nullable Map<String, BotPreset> next) {
        presets = sortById(next);
    }

    /** 仅供测试：清空内存值。 */
    public static void resetForTests() {
        presets = Map.of();
    }

    // ------------------------------------------------------------------ 序列化

    /**
     * 序列化为 JSON。
     *
     * <p>形状：{@code {"version":1,"presets":{ "<id>": {...} }}}——预设用<b>对象</b>而不是数组，
     * 因为 id 天然是键，管理员手改时不用维护 id 字段与键的一致性。</p>
     *
     * @param source 预设表（null → 空库）
     * @return JSON 对象
     */
    public static JsonObject toJson(@Nullable Map<String, BotPreset> source) {
        JsonObject out = new JsonObject();
        out.addProperty("version", VERSION);
        JsonObject list = new JsonObject();
        for (BotPreset preset : sortById(source).values()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("display_name", preset.displayName());
            entry.addProperty("character", preset.characterId());
            entry.addProperty("count", preset.count());
            entry.addProperty("weight", preset.weight());
            entry.addProperty("difficulty_scale", preset.difficultyScale());
            if (!preset.attributes().isEmpty()) {
                JsonObject attrs = new JsonObject();
                preset.attributes().forEach(attrs::addProperty);
                entry.add("attributes", attrs);
            }
            list.add(preset.id(), entry);
        }
        out.add("presets", list);
        return out;
    }

    /**
     * 从 JSON 解析；坏条目单独跳过（一条写错不该让整个库消失）。
     *
     * @param json JSON 对象（null → 空库）
     * @return 解析结果（不可变、按 id 字典序）
     */
    public static Map<String, BotPreset> fromJson(@Nullable JsonObject json) {
        if (json == null) {
            return Map.of();
        }
        JsonObject list = JsonReads.objectOrNull(json, "presets");
        if (list == null) {
            return Map.of();
        }
        Map<String, BotPreset> parsed = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : list.entrySet()) {
            if (parsed.size() >= MAX_PRESETS) {
                break;
            }
            BotPreset preset = parseOne(entry.getKey(), entry.getValue());
            if (preset != null) {
                parsed.put(preset.id(), preset);
            }
        }
        return sortById(parsed);
    }

    @Nullable
    private static BotPreset parseOne(String key, @Nullable JsonElement element) {
        try {
            JsonObject obj = element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
            if (obj == null) {
                return null;
            }
            String id = BotPreset.normalizeId(key);
            if (id.isEmpty()) {
                return null;
            }
            return new BotPreset(
                    id,
                    JsonReads.str(obj, "display_name", ""),
                    JsonReads.str(obj, "character", ""),
                    JsonReads.intOr(obj, "count", 1),
                    JsonReads.intOr(obj, "weight", 1),
                    JsonReads.doubleOr(obj, "difficulty_scale", 1.0D),
                    parseAttributes(JsonReads.objectOrNull(obj, "attributes")));
        } catch (Throwable t) {
            DeltaNexus.LOGGER.warn("[DN] 人机预设 {} 解析失败，已跳过：{}", key, t.toString());
            return null;
        }
    }

    @Nullable
    private static Map<String, Double> parseAttributes(@Nullable JsonObject json) {
        if (json == null) {
            return null;
        }
        Map<String, Double> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            try {
                if (entry.getValue() != null && entry.getValue().isJsonPrimitive()) {
                    out.put(entry.getKey().trim().toLowerCase(Locale.ROOT),
                            entry.getValue().getAsDouble());
                }
            } catch (Throwable ignored) {
                // 单个属性写错不影响别的属性。
            }
        }
        return out.isEmpty() ? null : out;
    }

    /** 落盘 + 立即生效（唯一写入口，保证内存与磁盘形状一致）。 */
    private static void apply(Map<String, BotPreset> next) {
        Map<String, BotPreset> sorted = sortById(next);
        presets = sorted;
        JsonConfigWriter.saveJsonDebounced(PATH, toJson(sorted));
    }

    private static Map<String, BotPreset> sortById(@Nullable Map<String, BotPreset> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        List<BotPreset> values = new ArrayList<>(source.values());
        values.removeIf(java.util.Objects::isNull);
        values.sort(java.util.Comparator.comparing(BotPreset::id));
        Map<String, BotPreset> sorted = new LinkedHashMap<>();
        for (BotPreset preset : values) {
            sorted.put(preset.id(), preset);
        }
        return Map.copyOf(sorted);
    }

    /** 诊断用：把当前库渲染成一行（日志 / 指令 show）。 */
    public static String describe() {
        if (presets.isEmpty()) {
            return "（空库）";
        }
        JsonArray ignored = new JsonArray();
        return presets.keySet().toString();
    }
}
