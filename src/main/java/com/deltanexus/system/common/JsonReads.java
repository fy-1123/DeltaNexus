package com.deltanexus.system.common;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Gson 读取工具类：统一收敛 {@code obj.has("k") ? obj.get("k").getAsX() : dflt} 样板。
 *
 * <p>语义与手写样板<b>逐字等价</b>：</p>
 * <ul>
 *   <li>键缺失（或 {@code o == null}）时返回调用方给定的默认值；</li>
 *   <li>键存在时直接调用 Gson 的 {@code getAsX()}，<b>不吞异常</b>——类型不符仍抛
 *       {@link UnsupportedOperationException}/{@link NumberFormatException}，
 *       与手写样板完全一致（原站点自己 try/catch 的，由原站点保留）；</li>
 *   <li>{@link #str} 会 {@code trim()}（对应原本就 trim 的站点），
 *       {@link #rawStr} 不 trim（对应原本不 trim 的站点，如 {@code Recipe.Ingredient}）。</li>
 * </ul>
 *
 * <p>范围裁剪（{@code clamp}）只在原本就带 {@code Math.max/Math.min} 的站点使用；
 * 没有范围约束的站点一律用 {@link #intOr}/{@link #doubleOr}，避免把「畸形值应报错」变成「静默取默认」。</p>
 */
public final class JsonReads {

    private JsonReads() {
    }

    // ------------------------------------------------------------------
    // 标量
    // ------------------------------------------------------------------

    /** 读字符串（键缺失返回 {@code dflt}），结果 {@code trim()}。 */
    public static String str(JsonObject o, String k, String dflt) {
        if (o == null || !o.has(k)) {
            return dflt;
        }
        return o.get(k).getAsString().trim();
    }

    /** 读字符串（键缺失返回 {@code dflt}），<b>不</b> {@code trim()}（保留原始空白）。 */
    public static String rawStr(JsonObject o, String k, String dflt) {
        if (o == null || !o.has(k)) {
            return dflt;
        }
        return o.get(k).getAsString();
    }

    /** 读 int（键缺失返回 {@code dflt}，不裁剪）。 */
    public static int intOr(JsonObject o, String k, int dflt) {
        if (o == null || !o.has(k)) {
            return dflt;
        }
        return o.get(k).getAsInt();
    }

    /** 读 int 并裁剪到 {@code [min, max]}（键缺失返回 {@code dflt}，不裁剪默认值）。 */
    public static int intClamped(JsonObject o, String k, int dflt, int min, int max) {
        if (o == null || !o.has(k)) {
            return dflt;
        }
        return Math.max(min, Math.min(max, o.get(k).getAsInt()));
    }

    /** 读 long（键缺失返回 {@code dflt}，不裁剪）。 */
    public static long longOr(JsonObject o, String k, long dflt) {
        if (o == null || !o.has(k)) {
            return dflt;
        }
        return o.get(k).getAsLong();
    }

    /** 读 double（键缺失返回 {@code dflt}，不裁剪）。 */
    public static double doubleOr(JsonObject o, String k, double dflt) {
        if (o == null || !o.has(k)) {
            return dflt;
        }
        return o.get(k).getAsDouble();
    }

    /** 读 double 并裁剪到 {@code [min, max]}（键缺失返回 {@code dflt}，不裁剪默认值）。 */
    public static double doubleClamped(JsonObject o, String k, double dflt, double min, double max) {
        if (o == null || !o.has(k)) {
            return dflt;
        }
        return Math.max(min, Math.min(max, o.get(k).getAsDouble()));
    }

    /** 读 boolean（键缺失返回 {@code dflt}）。 */
    public static boolean boolOr(JsonObject o, String k, boolean dflt) {
        if (o == null || !o.has(k)) {
            return dflt;
        }
        return o.get(k).getAsBoolean();
    }

    /** 默认 true 的 boolean：{@code !o.has(k) || o.get(k).getAsBoolean()}。 */
    public static boolean boolDefaultTrue(JsonObject o, String k) {
        return o == null || !o.has(k) || o.get(k).getAsBoolean();
    }

    // ------------------------------------------------------------------
    // 标量（Web 请求体：带 isJsonPrimitive 守卫 + 吞异常）
    // ------------------------------------------------------------------

    /**
     * 读字符串——<b>带 {@code isJsonPrimitive()} 守卫 + 吞异常</b>，供 Web 请求体读取使用。
     *
     * <p>与不带守卫的 {@link #str} 区分：{@link #str} 只看键是否存在、类型不符照抛；本方法在键缺失、
     * 值非 JSON 原始值时返回 {@code dflt}（存在且原始值时结果同样 {@code trim()}）。</p>
     */
    public static String strPrimitive(JsonObject o, String k, String dflt) {
        if (o == null || !o.has(k) || !o.get(k).isJsonPrimitive()) {
            return dflt;
        }
        return o.get(k).getAsString().trim();
    }

    /**
     * 读 boolean——<b>带 {@code isJsonPrimitive()} 守卫 + 吞异常</b>，供 Web 请求体读取使用。
     *
     * <p>与不带守卫的 {@link #boolOr} 区分：键缺失、值非 JSON 原始值时返回 {@code dflt}，不抛异常。</p>
     */
    public static boolean boolPrimitive(JsonObject o, String k, boolean dflt) {
        if (o == null || !o.has(k) || !o.get(k).isJsonPrimitive()) {
            return dflt;
        }
        return o.get(k).getAsBoolean();
    }

    /**
     * 读 int 并裁剪到 {@code [min, max]}——<b>带 {@code isJsonPrimitive()} 守卫 + 吞解析异常</b>，供 Web 请求体读取使用。
     *
     * <p>与不带守卫的 {@link #intClamped} 区分：键缺失、值非 JSON 原始值或 {@code getAsInt()} 抛异常时返回 {@code dflt}。</p>
     */
    public static int intClampedPrimitive(JsonObject o, String k, int dflt, int min, int max) {
        if (o == null || !o.has(k) || !o.get(k).isJsonPrimitive()) {
            return dflt;
        }
        try {
            return Math.max(min, Math.min(max, o.get(k).getAsInt()));
        } catch (Exception e) {
            return dflt;
        }
    }

    /**
     * 读 double 并裁剪到 {@code [min, max]}——<b>带 {@code isJsonPrimitive()} 守卫 + 吞解析异常</b>，供 Web 请求体读取使用。
     *
     * <p>与不带守卫的 {@link #doubleClamped} 区分：键缺失、值非 JSON 原始值或 {@code getAsDouble()} 抛异常时返回 {@code dflt}。</p>
     */
    public static double doubleClampedPrimitive(JsonObject o, String k, double dflt, double min, double max) {
        if (o == null || !o.has(k) || !o.get(k).isJsonPrimitive()) {
            return dflt;
        }
        try {
            return Math.max(min, Math.min(max, o.get(k).getAsDouble()));
        } catch (Exception e) {
            return dflt;
        }
    }

    // ------------------------------------------------------------------
    // 复合
    // ------------------------------------------------------------------

    /** 读子对象：键缺失或不是 JSON 对象时返回 {@code null}。 */
    @Nullable
    public static JsonObject objectOrNull(JsonObject o, String k) {
        if (o == null || !o.has(k)) {
            return null;
        }
        JsonElement e = o.get(k);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    /** 读子数组：键缺失或不是 JSON 数组时返回空数组（永不为 null）。 */
    public static JsonArray arrayOrEmpty(JsonObject o, String k) {
        if (o == null || !o.has(k)) {
            return new JsonArray();
        }
        JsonElement e = o.get(k);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    /** 读字符串数组：数组项只取 JSON 原始值（非原始值跳过）；键缺失/类型不符返回空列表。 */
    public static List<String> stringList(JsonObject o, String k) {
        List<String> out = new ArrayList<>();
        if (o == null || !o.has(k)) {
            return out;
        }
        JsonElement e = o.get(k);
        if (e == null || !e.isJsonArray()) {
            return out;
        }
        for (JsonElement el : e.getAsJsonArray()) {
            if (el != null && el.isJsonPrimitive()) {
                out.add(el.getAsString());
            }
        }
        return out;
    }

    /** 读对象数组：非对象项跳过，逐项交给 {@code reader}；键缺失/类型不符返回空列表。 */
    public static <T> List<T> objectList(JsonObject o, String k, Function<JsonObject, T> reader) {
        List<T> out = new ArrayList<>();
        if (o == null || !o.has(k)) {
            return out;
        }
        JsonElement e = o.get(k);
        if (e == null || !e.isJsonArray()) {
            return out;
        }
        for (JsonElement el : e.getAsJsonArray()) {
            if (el != null && el.isJsonObject()) {
                out.add(reader.apply(el.getAsJsonObject()));
            }
        }
        return out;
    }
}
