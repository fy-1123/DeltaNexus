package com.deltanexus.system.ballistic;

import com.deltanexus.system.DeltaNexus;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 弹药分级值对象（0.6.0Beta W12 起仅作为兼容值类型保留）。
 *
 * <p>W6 的 {@code config/deltanexus/ballistic/ammo_tiers.json} 分级子系统已经删除：
 * 子弹等级改由 W11 的 {@code bullets.json}（{@code system/bullet/BulletConfig}）管理，
 * 本类不再被 {@link BallisticService} 读取。但 Web 编辑器（{@code WebEditorServer}）
 * 仍用它校验旧分级 JSON 的形状，{@link BallisticTests} 也需要往返序列化断言，
 * 因此保留记录本身与 {@link #fromJson(JsonObject)}/{@link #toJson()}。</p>
 *
 * @param id    分级标识（缺省自动生成 {@code ammo_<level>}）
 * @param level 分级数值（0..{@link #MAX_LEVEL}）
 * @param items 命中该分级的物品 id 列表（不可变，永不 null）
 * @param tags  命中该分级的物品标签列表（不可变，永不 null）
 */
public record AmmoTier(String id, int level, List<String> items, List<String> tags) {

    /** 分级最大值上限。 */
    public static final int MAX_LEVEL = 16;

    /** 规范化：id 空白回落 {@code ammo_<level>}；level 夹取；列表转不可变。 */
    public AmmoTier {
        String safeId = id == null ? "" : id.trim();
        int safeLevel = clampLevel(level);
        if (safeId.isEmpty()) {
            safeId = "ammo_" + safeLevel;
        }
        id = safeId;
        level = safeLevel;
        items = immutableStrings(items);
        tags = immutableStrings(tags);
    }

    /**
     * 解析单个分级对象（全容错）。
     *
     * @param json 分级 JSON 对象；{@code null} 直接返回 {@code null}
     * @return 解析结果，失败返回 {@code null}
     */
    public static AmmoTier fromJson(JsonObject json) {
        if (json == null) {
            return null;
        }
        try {
            int level = clampLevel(intOr(json, "level", intOr(json, "tier", 0)));
            String id = strOr(json, "id", strOr(json, "name", null));
            return new AmmoTier(id, level, stringList(json, "items"), stringList(json, "tags"));
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 弹药分级解析失败，已跳过：{}", e.toString());
            return null;
        }
    }

    /** 写回 JSON（与 {@link #fromJson(JsonObject)} 形状一致）。 */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("level", level);
        JsonArray itemArray = new JsonArray();
        for (String item : items) {
            itemArray.add(item);
        }
        json.add("items", itemArray);
        JsonArray tagArray = new JsonArray();
        for (String tag : tags) {
            tagArray.add(tag);
        }
        json.add("tags", tagArray);
        return json;
    }

    /** 分级夹取：负数按 0，超过 {@link #MAX_LEVEL} 按上限。 */
    public static int clampLevel(int level) {
        return Math.max(0, Math.min(MAX_LEVEL, level));
    }

    /** 过滤 null/空白项并转不可变列表；入参 null 返回空列表。 */
    private static List<String> immutableStrings(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>(raw.size());
        for (String value : raw) {
            if (value == null) {
                continue;
            }
            String trimmed = value.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return List.copyOf(result);
    }

    private static String strOr(JsonObject json, String key, String fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()) {
                String value = element.getAsString();
                if (value != null && !value.trim().isEmpty()) {
                    return value.trim();
                }
            }
        } catch (RuntimeException ignored) {
            // 类型不符按缺省处理
        }
        return fallback;
    }

    private static int intOr(JsonObject json, String key, int fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()) {
                return element.getAsInt();
            }
        } catch (RuntimeException ignored) {
            // 类型不符按缺省处理
        }
        return fallback;
    }

    private static List<String> stringList(JsonObject json, String key) {
        if (json == null) {
            return List.of();
        }
        try {
            JsonElement element = json.get(key);
            if (element == null || !element.isJsonArray()) {
                return List.of();
            }
            JsonArray array = element.getAsJsonArray();
            List<String> result = new ArrayList<>(array.size());
            for (JsonElement item : array) {
                if (item != null && item.isJsonPrimitive()) {
                    String value = item.getAsString();
                    if (value != null && !value.trim().isEmpty()) {
                        result.add(value.trim());
                    }
                }
            }
            return List.copyOf(result);
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }
}
