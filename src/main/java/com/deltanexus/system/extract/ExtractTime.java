package com.deltanexus.system.extract;

import com.deltanexus.system.DeltaNexus;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * 撤离点时间规则（0.6.0Beta W3-A，对应方案 §5.1 {@code time} / §5.2）。
 *
 * <ul>
 *   <li>{@code warmup_seconds} —— 玩家进入区域后开始计时的开启前等待；</li>
 *   <li>{@code open_seconds} —— 拉闸后开放持续时长（{@code 0} = 永久开启）；</li>
 *   <li>{@code stay_seconds} —— {@code settlement=stay} 时需连续待满的时长，JSON 缺省为 {@code 5}；</li>
 *   <li>{@code round_seconds} —— {@code settlement=round_end} 时拉闸后共享倒计时的时长，JSON 缺省为 {@code 60}。</li>
 * </ul>
 *
 * <p>不可变；负值一律按 {@code 0} 处理（{@code stay_seconds} 的缺省值仍为 5）。</p>
 */
public final class ExtractTime {

    /** {@code open_seconds} 缺省值。 */
    public static final int DEFAULT_OPEN_SECONDS = 120;

    /** {@code stay_seconds} 缺省值（方案 §5.2：JSON 里可省略）。 */
    public static final int DEFAULT_STAY_SECONDS = 5;

    /** {@code round_seconds} 缺省值（round_end 拉闸后共享倒计时）。 */
    public static final int DEFAULT_ROUND_SECONDS = 60;

    private final int warmupSeconds;
    private final int openSeconds;
    private final int staySeconds;
    private final int roundSeconds;

    private ExtractTime(int warmupSeconds, int openSeconds, int staySeconds, int roundSeconds) {
        this.warmupSeconds = Math.max(0, warmupSeconds);
        this.openSeconds = Math.max(0, openSeconds);
        this.staySeconds = Math.max(0, staySeconds);
        this.roundSeconds = Math.max(0, roundSeconds);
    }

    /** @return 缺省时间规则：warmup=0、open=120、stay=5、round=60。 */
    public static ExtractTime defaults() {
        return new ExtractTime(0, DEFAULT_OPEN_SECONDS, DEFAULT_STAY_SECONDS, DEFAULT_ROUND_SECONDS);
    }

    /** @return 开启前等待秒数（≥0）。 */
    public int warmupSeconds() {
        return warmupSeconds;
    }

    /** @return 开放持续秒数（≥0，0 = 永久）。 */
    public int openSeconds() {
        return openSeconds;
    }

    /** @return 需连续待满的秒数（≥0）。 */
    public int staySeconds() {
        return staySeconds;
    }

    /** @return round_end 拉闸后共享倒计时秒数（≥0）。 */
    public int roundSeconds() {
        return roundSeconds;
    }

    /** @return 开启前等待毫秒数。 */
    public long warmupMs() {
        return (long) warmupSeconds * 1000L;
    }

    /** @return 开放持续毫秒数（0 = 永久）。 */
    public long openMs() {
        return (long) openSeconds * 1000L;
    }

    /** @return 需连续待满的毫秒数。 */
    public long stayMs() {
        return (long) staySeconds * 1000L;
    }

    /** @return round_end 拉闸后共享倒计时毫秒数。 */
    public long roundMs() {
        return (long) roundSeconds * 1000L;
    }

    /**
     * 从 JSON 解析时间规则（容错，不抛异常）。
     *
     * <p>为方便调用，参数既可以是 {@code time} 子对象，也可以是整份撤离点 JSON
     * （内部会自动下钻 {@code time}）。</p>
     *
     * @param json {@code time} 对象或撤离点 JSON（可为 null）
     * @return 时间规则；损坏时返回 {@link #defaults()}
     */
    public static ExtractTime fromJson(JsonObject json) {
        if (json == null) {
            return defaults();
        }
        try {
            JsonObject time = objOr(json, "time");
            if (time == null) {
                time = json;
            }
            return new ExtractTime(
                    intOr(time, "warmup_seconds", 0),
                    intOr(time, "open_seconds", DEFAULT_OPEN_SECONDS),
                    intOr(time, "stay_seconds", DEFAULT_STAY_SECONDS),
                    intOr(time, "round_seconds", DEFAULT_ROUND_SECONDS));
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 撤离点 time 解析失败，按默认值处理：{}", e.toString());
            return defaults();
        }
    }

    /**
     * @return §5.1 形状的 {@code time} JSON（三个字段齐全）
     */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("warmup_seconds", warmupSeconds);
        json.addProperty("open_seconds", openSeconds);
        json.addProperty("stay_seconds", staySeconds);
        json.addProperty("round_seconds", roundSeconds);
        return json;
    }

    @Override
    public String toString() {
        return "ExtractTime{warmup=" + warmupSeconds + "s, open=" + openSeconds
                + "s, stay=" + staySeconds + "s, round=" + roundSeconds + "s}";
    }

    // ------------------------------------------------------------------
    // JSON 容错工具
    // ------------------------------------------------------------------

    private static JsonObject objOr(JsonObject json, String key) {
        if (json == null) {
            return null;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonObject()) {
                return element.getAsJsonObject();
            }
        } catch (RuntimeException ignored) {
            // 容错：坏类型按缺失处理
        }
        return null;
    }

    private static int intOr(JsonObject json, String key, int fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()
                    && element.getAsJsonPrimitive().isNumber()) {
                return element.getAsInt();
            }
        } catch (RuntimeException ignored) {
            // 容错：坏值返回 fallback
        }
        return fallback;
    }
}
