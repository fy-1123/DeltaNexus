package com.deltanexus.system.loot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * 战利品 JSON 读取容错工具（0.6.0Beta W9，v3）。
 *
 * <p>整包原则：<b>坏字段读时忽略、用默认值兜底、绝不抛异常</b>；写回时由各
 * {@code toJson()} 输出规范字段。Gson 的 {@code getAsXxx()} 在类型不符时会抛
 * {@link RuntimeException}，本类统一捕获。</p>
 */
final class LootJson {

    private LootJson() {
    }

    /**
     * 读字符串字段（仅 {@code string} 原始值；空白 → null）。
     *
     * @param json 父对象（null → null）
     * @param key  字段名
     * @return 去空白后的字符串；缺失 / 非字符串 / 空白 → {@code null}
     */
    static String str(JsonObject json, String key) {
        String value = primitiveText(element(json, key));
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 读文本字段（数字 / 布尔等标量也按文本返回，用于兼容 {@code count: "1-3"} 这类写法）。
     *
     * @param json 父对象（null → null）
     * @param key  字段名
     * @return 文本；缺失 / 非标量 → {@code null}
     */
    static String text(JsonObject json, String key) {
        return primitiveText(element(json, key));
    }

    /**
     * 读子对象。
     *
     * @param json 父对象
     * @param key  字段名
     * @return 子对象；缺失 / 非对象 → {@code null}
     */
    static JsonObject obj(JsonObject json, String key) {
        JsonElement element = element(json, key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    /**
     * 读数组。
     *
     * @param json 父对象
     * @param key  字段名
     * @return 数组；缺失 / 非数组 → {@code null}
     */
    static JsonArray array(JsonObject json, String key) {
        JsonElement element = element(json, key);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : null;
    }

    /**
     * 读布尔字段（兼容 {@code true/false/1/0/yes/no} 文本）。
     *
     * @param json         父对象
     * @param key          字段名
     * @param defaultValue 缺失 / 非法时的默认值
     * @return 布尔值
     */
    static boolean boolOr(JsonObject json, String key, boolean defaultValue) {
        JsonElement element = element(json, key);
        if (element == null || !element.isJsonPrimitive()) {
            return defaultValue;
        }
        try {
            if (element.getAsJsonPrimitive().isBoolean()) {
                return element.getAsBoolean();
            }
            String text = element.getAsString().trim().toLowerCase(Locale.ROOT);
            if ("true".equals(text) || "1".equals(text) || "yes".equals(text)) {
                return true;
            }
            if ("false".equals(text) || "0".equals(text) || "no".equals(text)) {
                return false;
            }
        } catch (RuntimeException ignored) {
            // 容错：非法布尔值用默认值
        }
        return defaultValue;
    }

    /**
     * 读整数字段（数字或可解析文本；溢出夹到 int 范围）。
     *
     * @param json         父对象
     * @param key          字段名
     * @param defaultValue 缺失 / 非法时的默认值
     * @return 整数
     */
    static int intOr(JsonObject json, String key, int defaultValue) {
        JsonElement element = element(json, key);
        if (element == null || !element.isJsonPrimitive()) {
            return defaultValue;
        }
        try {
            long value = element.getAsLong();
            return (int) clamp(value, Integer.MIN_VALUE, Integer.MAX_VALUE);
        } catch (RuntimeException ignored) {
            return defaultValue;
        }
    }

    /**
     * 读长整数字段。
     *
     * @param json         父对象
     * @param key          字段名
     * @param defaultValue 缺失 / 非法时的默认值
     * @return 长整数
     */
    static long longOr(JsonObject json, String key, long defaultValue) {
        JsonElement element = element(json, key);
        if (element == null || !element.isJsonPrimitive()) {
            return defaultValue;
        }
        try {
            return element.getAsLong();
        } catch (RuntimeException ignored) {
            return defaultValue;
        }
    }

    /**
     * 读浮点字段。
     *
     * @param json         父对象
     * @param key          字段名
     * @param defaultValue 缺失 / 非法 / NaN 时的默认值
     * @return 浮点数
     */
    static double doubleOr(JsonObject json, String key, double defaultValue) {
        JsonElement element = element(json, key);
        if (element == null || !element.isJsonPrimitive()) {
            return defaultValue;
        }
        try {
            double value = element.getAsDouble();
            return Double.isFinite(value) ? value : defaultValue;
        } catch (RuntimeException ignored) {
            return defaultValue;
        }
    }

    /**
     * 读字符串数组（逐项取标量文本，跳过 null / 空白）。
     *
     * @param json 父对象
     * @param key  字段名
     * @return 不可变列表（缺失 → 空列表）
     */
    static List<String> stringList(JsonObject json, String key) {
        JsonArray array = array(json, key);
        if (array == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (JsonElement element : array) {
            String text = primitiveText(element);
            if (text == null) {
                continue;
            }
            String trimmed = text.trim();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return List.copyOf(out);
    }

    /**
     * 读 {@code {"min":..,"max":..}} / {@code {"count_min":..,"count_max":..}} 形式的整数区间。
     *
     * @param json   父对象
     * @param key   区间对象字段名
     * @param minKey 下界键
     * @param maxKey 上界键
     * @return 长度 2 的数组 {@code [min, max]}；缺失 → {@code null}
     */
    static int[] intRange(JsonObject json, String key, String minKey, String maxKey) {
        JsonObject range = obj(json, key);
        if (range == null) {
            return null;
        }
        int min = intOr(range, minKey, 0);
        int max = intOr(range, maxKey, min);
        return new int[] {Math.min(min, max), Math.max(min, max)};
    }

    /**
     * 读长整数区间。
     *
     * @param json   父对象
     * @param key    区间对象字段名
     * @param minKey 下界键
     * @param maxKey 上界键
     * @return 长度 2 的数组 {@code [min, max]}；缺失 → {@code null}
     */
    static long[] longRange(JsonObject json, String key, String minKey, String maxKey) {
        JsonObject range = obj(json, key);
        if (range == null) {
            return null;
        }
        long min = longOr(range, minKey, 0L);
        long max = longOr(range, maxKey, min);
        return new long[] {Math.min(min, max), Math.max(min, max)};
    }

    /**
     * 解析数量区间文本（兼容 {@code 3}、{@code 1-3}、{@code 1~3}、{@code 1..3}）。
     *
     * @param text 文本（null / 空白 / 无法解析 → null）
     * @return 长度 2 的数组 {@code [min, max]}；无法解析返回 {@code null}
     */
    static int[] parseCountRange(String text) {
        if (text == null) {
            return null;
        }
        String value = text.trim().replace('~', '-').replace("..", "-");
        if (value.isEmpty()) {
            return null;
        }
        try {
            int dash = value.indexOf('-', 1);
            if (dash < 0) {
                int single = Integer.parseInt(value);
                return new int[] {single, single};
            }
            int min = Integer.parseInt(value.substring(0, dash).trim());
            int max = Integer.parseInt(value.substring(dash + 1).trim());
            return new int[] {Math.min(min, max), Math.max(min, max)};
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * 解析金额区间文本（兼容 {@code 5}、{@code 5-20}）。
     *
     * @param text 文本（null / 空白 / 无法解析 → null）
     * @return 长度 2 的数组 {@code [min, max]}；无法解析返回 {@code null}
     */
    static long[] parseAmountRange(String text) {
        if (text == null) {
            return null;
        }
        String value = text.trim().replace('~', '-').replace("..", "-");
        if (value.isEmpty()) {
            return null;
        }
        try {
            int dash = value.indexOf('-', 1);
            if (dash < 0) {
                long single = Long.parseLong(value);
                return new long[] {single, single};
            }
            long min = Long.parseLong(value.substring(0, dash).trim());
            long max = Long.parseLong(value.substring(dash + 1).trim());
            return new long[] {Math.min(min, max), Math.max(min, max)};
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * 取标量文本（字符串 / 数字 / 布尔）；非标量 → null。
     *
     * @param element 元素（可为 null）
     * @return 文本；非标量返回 {@code null}
     */
    static String primitiveText(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) {
            return null;
        }
        try {
            return element.getAsString();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * 夹取浮点数（NaN → min）。
     *
     * @param value 值
     * @param min   下界
     * @param max   上界
     * @return 夹取结果
     */
    static double clamp(double value, double min, double max) {
        if (!Double.isFinite(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }

    /**
     * 夹取整数。
     *
     * @param value 值
     * @param min   下界
     * @param max   上界
     * @return 夹取结果
     */
    static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * 夹取长整数。
     *
     * @param value 值
     * @param min   下界
     * @param max   上界
     * @return 夹取结果
     */
    static long clamp(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    private static JsonElement element(JsonObject json, String key) {
        if (json == null || key == null) {
            return null;
        }
        try {
            return json.get(key);
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
