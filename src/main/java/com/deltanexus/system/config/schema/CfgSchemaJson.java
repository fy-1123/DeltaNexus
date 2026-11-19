package com.deltanexus.system.config.schema;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link CfgSchema} 与 {@link CfgField} 的 JSON 编解码（0.6.0Beta B7）。
 *
 * <p>schema 要过网络，而字段树是递归结构、还带 {@code null} 范围与空表——直接写进
 * {@code FriendlyByteBuf} 需要为每种情况各写一遍长度前缀，容易错。这里统一转成 JSON 字符串走
 * {@code writeUtf}，客户端用 Gson 解回来：<b>一份代码同时服务于网络、调试日志与测试断言</b>。</p>
 *
 * <p>字段名取短名（{@code k}/{@code p}/{@code t}/...）是为了省带宽——一份战局 schema 有几十个字段，
 * 长名会把包撑到几 KB。解码端容忍短名与长名并存，方便手写调试。</p>
 *
 * <p>本类是纯逻辑，无 Minecraft 依赖。</p>
 */
public final class CfgSchemaJson {

    private CfgSchemaJson() {
    }

    // ---------------------------------------------------------------- schema

    /** 把整份 schema 编成 JSON。 */
    public static JsonObject encode(CfgSchema schema) {
        JsonObject out = new JsonObject();
        if (schema == null) {
            return out;
        }
        out.addProperty("id", schema.id());
        out.addProperty("title", schema.titleKey());
        out.addProperty("desc", schema.descKey());
        out.addProperty("module", schema.module());
        out.addProperty("file", schema.file());
        out.addProperty("readonly", schema.readonly());
        JsonArray hints = new JsonArray();
        for (String hint : schema.reloadHint()) {
            hints.add(hint);
        }
        out.add("reload", hints);
        out.add("fields", encodeFields(schema.fields()));
        return out;
    }

    /** 从 JSON 解出 schema；结构不对时返回一个空 schema（不抛异常）。 */
    public static CfgSchema decode(JsonObject json) {
        if (json == null) {
            return new CfgSchema("", "", "", "", "", null, null, true);
        }
        return new CfgSchema(
                str(json, "id"),
                str(json, "title"),
                str(json, "desc"),
                str(json, "module"),
                str(json, "file"),
                decodeFields(json.get("fields")),
                strList(json.get("reload")),
                bool(json, "readonly", true));
    }

    // ---------------------------------------------------------------- fields

    private static JsonArray encodeFields(List<CfgField> fields) {
        JsonArray array = new JsonArray();
        for (CfgField field : fields) {
            array.add(encodeField(field));
        }
        return array;
    }

    /** 单个字段编码。 */
    public static JsonObject encodeField(CfgField field) {
        JsonObject out = new JsonObject();
        if (field == null) {
            return out;
        }
        out.addProperty("k", field.key());
        out.addProperty("p", field.path());
        out.addProperty("t", field.type().id());
        if (field.hasLabel()) {
            out.addProperty("l", field.labelKey());
        }
        if (field.hasHint()) {
            out.addProperty("h", field.hintKey());
        }
        if (!field.options().isEmpty()) {
            JsonArray options = new JsonArray();
            for (String option : field.options()) {
                options.add(option);
            }
            out.add("o", options);
        }
        if (!field.children().isEmpty()) {
            out.add("c", encodeFields(field.children()));
        }
        // B11 补全：候选值走短名 "s"。schema 本体是静态的，候选值由服务端在
        // C2SCfgRequestPacket 里现算后挂到字段副本上（撤离点 id 会增删，写死会过期）。
        if (field.hasSuggest()) {
            JsonArray suggest = new JsonArray();
            for (String option : field.suggest()) {
                suggest.add(option);
            }
            out.add("s", suggest);
        }
        if (field.min() != null) {
            out.addProperty("min", field.min());
        }
        if (field.max() != null) {
            out.addProperty("max", field.max());
        }
        if (field.multiline()) {
            out.addProperty("ml", true);
        }
        return out;
    }

    private static List<CfgField> decodeFields(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return List.of();
        }
        List<CfgField> out = new ArrayList<>();
        for (JsonElement item : element.getAsJsonArray()) {
            if (item != null && item.isJsonObject()) {
                out.add(decodeField(item.getAsJsonObject()));
            }
        }
        return out;
    }

    /** 单个字段解码（短名优先，兼容长名）。 */
    public static CfgField decodeField(JsonObject json) {
        if (json == null) {
            return CfgField.text("", "", "");
        }
        String key = firstStr(json, "k", "key");
        String path = firstStr(json, "p", "path");
        CfgFieldType type = CfgFieldType.byId(firstStr(json, "t", "type"));
        String label = firstStr(json, "l", "labelKey");
        String hint = firstStr(json, "h", "hintKey");
        return new CfgField(
                key, path, type, label, hint,
                strList(json.get("o")),
                decodeFields(json.get("c")),
                num(json, "min"),
                num(json, "max"),
                bool(json, "ml", false),
                strList(json.get("s")));
    }

    // ---------------------------------------------------------------- 小工具

    private static String str(JsonObject json, String key) {
        JsonElement e = json.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static String firstStr(JsonObject json, String a, String b) {
        String v = str(json, a);
        return v.isBlank() ? str(json, b) : v;
    }

    private static boolean bool(JsonObject json, String key, boolean fallback) {
        JsonElement e = json.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()
                ? e.getAsBoolean() : fallback;
    }

    private static Double num(JsonObject json, String key) {
        JsonElement e = json.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()
                ? e.getAsDouble() : null;
    }

    private static List<String> strList(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (JsonElement item : element.getAsJsonArray()) {
            if (item != null && item.isJsonPrimitive()) {
                out.add(item.getAsString());
            }
        }
        return out;
    }
}
