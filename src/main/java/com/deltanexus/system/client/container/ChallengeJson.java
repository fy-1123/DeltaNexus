package com.deltanexus.system.client.container;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 解谜挑战参数 JSON 的容错读取工具（0.6.0Beta / W5-D）。
 *
 * <p>服务端 {@code S2CPuzzleChallengePacket} 会把「谜题参数」放进一段 JSON 字符串随挑战下发，
 * 两个 {@code Network*PuzzleSource} 用它还原出与 W5-C {@code PuzzleVerifier} 完全一致的谜题。
 * 字段名与既有的 {@code config/deltanexus/lock_demo.json} / {@code decrypt_demo.json} 保持一致，
 * 便于服务端直接复用同一套配置文档。</p>
 *
 * <p><b>容错原则</b>：字段缺失 / 类型不符 / 整段 JSON 非法都只回退到调用方给的默认值，
 * 绝不抛异常——一个手改坏的 JSON 不能把玩家卡在「挑战已下发但界面打不开」的状态。</p>
 */
final class ChallengeJson {

    private ChallengeJson() {
    }

    /**
     * 解析 JSON 文本；非法或不是对象时返回空对象（后续全部走默认值）。
     *
     * @param json JSON 文本，可为 {@code null} / 空串
     */
    static JsonObject parse(String json) {
        if (json == null || json.isBlank()) {
            return new JsonObject();
        }
        try {
            JsonElement element = JsonParser.parseString(json);
            return element != null && element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
        } catch (RuntimeException ex) {
            return new JsonObject();
        }
    }

    /**
     * 取子对象：优先 {@code key} 下的对象，缺失或不是对象时返回 {@code fallback}
     * （用于「难度旋钮统一放在 settings 子对象里」与「直接平铺」两种写法兼容）。
     */
    static JsonObject optObject(JsonObject root, String key, JsonObject fallback) {
        if (root == null) {
            return fallback;
        }
        JsonElement element = root.get(key);
        if (element != null && element.isJsonObject()) {
            return element.getAsJsonObject();
        }
        return fallback;
    }

    /** 取字符串；缺失 / JSON null / 非基本类型回退。 */
    static String optString(JsonObject root, String key, String fallback) {
        if (root == null) {
            return fallback;
        }
        JsonElement element = root.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return element.getAsString();
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    /** 取字符串数组形式的第一个非空值（多键兼容，如 {@code password} / {@code lock_password}）。 */
    static String optFirstString(JsonObject root, String fallback, String... keys) {
        if (keys != null) {
            for (String key : keys) {
                String value = optString(root, key, null);
                if (value != null && !value.isBlank()) {
                    return value;
                }
            }
        }
        return fallback;
    }

    /** 取整数；缺失 / 非数值回退。 */
    static int optInt(JsonObject root, String key, int fallback) {
        if (root == null) {
            return fallback;
        }
        JsonElement element = root.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        try {
            return element.getAsInt();
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    /** 取浮点数；非有限值回退。 */
    static double optDouble(JsonObject root, String key, double fallback) {
        if (root == null) {
            return fallback;
        }
        JsonElement element = root.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        try {
            double value = element.getAsDouble();
            return Double.isFinite(value) ? value : fallback;
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    /**
     * 自动破解 / 自动解锁时长：优先毫秒键，其次秒键，都没有则用 {@code fallbackMs}。
     *
     * <p>上限夹到 1 小时（与 W5-C 的配置夹取一致），非正数视为「关闭」。</p>
     */
    static int durationMs(JsonObject root, String msKey, String secondsKey, int fallbackMs) {
        if (root != null && root.has(msKey)) {
            return sanitizeMs(optInt(root, msKey, fallbackMs));
        }
        if (root != null && root.has(secondsKey)) {
            double seconds = optDouble(root, secondsKey, -1.0);
            if (Double.isFinite(seconds) && seconds > 0.0) {
                return sanitizeMs((int) Math.min(3_600_000.0, Math.round(seconds * 1000.0)));
            }
            return 0;
        }
        return sanitizeMs(fallbackMs);
    }

    /** 毫秒时长夹取：0..1 小时。 */
    static int sanitizeMs(int ms) {
        return Math.max(0, Math.min(3_600_000, ms));
    }
}
