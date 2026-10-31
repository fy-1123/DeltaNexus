package com.deltanexus.system.value;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 准入价值表（0.6.0Beta / W2-C 最小可用版）。
 *
 * <p>配置文件：{@code config/deltanexus/value/item_values.json}，字段全部可选：</p>
 *
 * <pre>{@code
 * {
 *   "version": 1,
 *   "default": 100,
 *   "by_id":   { "minecraft:diamond": 5000 },
 *   "by_tag":  { "#minecraft:logs": 20 },
 *   "by_size": [ { "w": 3, "h": 3, "value": 800 } ],
 *   "from_trade_price": { "enabled": true, "ratio": 0.5 }
 * }
 * }</pre>
 *
 * <p>查表优先级（{@link #valueOf(String, int, int, Set)}）：
 * {@code by_id} &gt; {@code by_tag} &gt; {@code by_size}（按 {@code w*h} 面积精确匹配）&gt;
 * {@code from_trade_price}（W3-C 动态兜底，按 {@code ratio} 折算交易行价；由
 * {@link ItemValueService} 查询交易行后回落）&gt; {@code default}。</p>
 *
 * <p>{@code from_trade_price} 段（W3-C 新增，字段全部可选）：{@code enabled} 缺省 {@code true}、
 * {@code ratio} 缺省 {@value #DEFAULT_TRADE_PRICE_RATIO} 且夹在 {@code [0,1]}。本类只负责解析与暴露
 * 配置，真正的“查交易行价”在 {@link ItemValueService#tradeUnitValue(net.minecraft.world.item.ItemStack)}。</p>
 *
 * <p>容错约定：字段缺失 / 类型非法 / 数值为负 / JSON 损坏 → 该条规则按“未配置”处理并回退，
 * 最坏情况整份配置退化为内置默认（{@link #DEFAULT_VALUE}），<b>任何情况下都不抛异常</b>。
 * 配置只读一次并缓存，{@link #reload()} 可从磁盘重新加载。</p>
 *
 * <p>本类是纯逻辑（不触碰任何 Minecraft 类），GameTest 可直接构造临时文件测试，
 * 见 {@code com.deltanexus.system.test.ValueAndDeathBoxTests}。</p>
 */
public final class ItemValueConfig {

    /** 配置文件相对路径的模块目录。 */
    public static final ConfigPaths.Module MODULE = ConfigPaths.Module.VALUE;
    /** 配置文件名。 */
    public static final String FILE_NAME = "item_values.json";

    /** 内置默认单件价值（配置缺失/损坏时的最终兜底）。 */
    public static final long DEFAULT_VALUE = 100L;

    /** {@code from_trade_price.ratio} 缺省值（W3-C：交易行价按 50% 折算为准入价值）。 */
    public static final double DEFAULT_TRADE_PRICE_RATIO = 0.5D;

    private static final Object LOCK = new Object();
    private static volatile ItemValueConfig instance;

    private final long defaultValue;
    /** 物品 id → 单件价值。 */
    private final Map<String, Long> byId;
    /** 物品 tag（已去掉前缀 '#'，保持与 {@code #minecraft:logs} 写法兼容）→ 单件价值。 */
    private final Map<String, Long> byTag;
    /** 占用面积（w * h）→ 单件价值；by_size 的“精确匹配”即面积相等。 */
    private final Map<Long, Long> bySizeArea;
    /** 是否允许在静态表全部未命中时回落到交易行价（W3-C）。 */
    private final boolean useTradePrice;
    /** 交易行价折算比例（0..1，W3-C）。 */
    private final double tradePriceRatio;

    private ItemValueConfig(long defaultValue, Map<String, Long> byId,
                            Map<String, Long> byTag, Map<Long, Long> bySizeArea,
                            boolean useTradePrice, double tradePriceRatio) {
        this.defaultValue = Math.max(0L, defaultValue);
        this.byId = Collections.unmodifiableMap(byId);
        this.byTag = Collections.unmodifiableMap(byTag);
        this.bySizeArea = Collections.unmodifiableMap(bySizeArea);
        this.useTradePrice = useTradePrice;
        this.tradePriceRatio = clampRatio(tradePriceRatio);
    }

    // ------------------------------------------------------------------
    // 静态入口（生产）
    // ------------------------------------------------------------------

    /** 配置文件路径（{@code config/deltanexus/value/item_values.json}）。 */
    public static Path path() {
        return ConfigPaths.standard().of(MODULE, FILE_NAME);
    }

    /** 取当前生效的价值表；首次调用从磁盘加载，之后走缓存。永不返回 {@code null}。 */
    public static ItemValueConfig get() {
        ItemValueConfig cfg = instance;
        if (cfg != null) {
            return cfg;
        }
        synchronized (LOCK) {
            cfg = instance;
            if (cfg == null) {
                cfg = load(path());
                instance = cfg;
            }
            return cfg;
        }
    }

    /** 首次启动写出默认配置（已存在则跳过；写盘失败只告警，不抛异常）。 */
    public static void writeDefaultIfMissing() {
        Path path = path();
        if (Files.exists(path)) {
            return;
        }
        try {
            JsonConfigWriter.writeJsonNow(path, defaultJson());
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 价值表默认配置写出失败 {}: {}", path, e.getMessage());
        }
    }

    /** 从磁盘重新加载并替换缓存；文件缺失/损坏时退化为默认配置（不抛异常）。 */
    public static ItemValueConfig reload() {
        ItemValueConfig cfg = load(path());
        synchronized (LOCK) {
            instance = cfg;
        }
        return cfg;
    }

    /**
     * 从指定路径加载配置（测试用临时文件；生产请用 {@link #path()}）。
     *
     * <p>文件不存在 / JSON 非法 / 解析异常 → 返回全默认配置，绝不抛异常。</p>
     *
     * @param path 配置路径，可为 {@code null}
     * @return 价值表，永不为 {@code null}
     */
    public static ItemValueConfig load(Path path) {
        if (path == null) {
            return empty();
        }
        JsonObject json = null;
        try {
            json = JsonConfigWriter.readJson(path);
        } catch (RuntimeException e) {
            // readJson 自身已兜底，这里再防一层（例如非对象 JSON）。
            json = null;
        }
        return fromJson(json);
    }

    /** 全默认配置（不读盘；测试与兜底用）。 */
    public static ItemValueConfig empty() {
        return new ItemValueConfig(DEFAULT_VALUE, new LinkedHashMap<>(),
                new LinkedHashMap<>(), new LinkedHashMap<>(),
                true, DEFAULT_TRADE_PRICE_RATIO);
    }

    /**
     * 从 JSON 对象解析（纯函数；{@code null} / 字段缺失 / 类型非法全部回退默认）。
     *
     * @param json 配置对象，可为 {@code null}
     * @return 价值表，永不为 {@code null}
     */
    public static ItemValueConfig fromJson(JsonObject json) {
        if (json == null) {
            return empty();
        }
        long def = DEFAULT_VALUE;
        if (json.has("default")) {
            Long parsed = asLong(json.get("default"));
            if (parsed != null) {
                def = parsed;
            }
        }

        Map<String, Long> byId = new LinkedHashMap<>();
        JsonObject idObj = asObject(json.get("by_id"));
        if (idObj != null) {
            for (Map.Entry<String, JsonElement> e : idObj.entrySet()) {
                Long v = asLong(e.getValue());
                if (e.getKey() != null && !e.getKey().isBlank() && v != null) {
                    byId.put(e.getKey().trim(), v);
                }
            }
        }

        Map<String, Long> byTag = new LinkedHashMap<>();
        JsonObject tagObj = asObject(json.get("by_tag"));
        if (tagObj != null) {
            for (Map.Entry<String, JsonElement> e : tagObj.entrySet()) {
                Long v = asLong(e.getValue());
                if (e.getKey() != null && v != null) {
                    String tag = normalizeTag(e.getKey());
                    if (!tag.isEmpty()) {
                        byTag.put(tag, v);
                    }
                }
            }
        }

        Map<Long, Long> bySize = new LinkedHashMap<>();
        JsonElement sizeEl = json.get("by_size");
        if (sizeEl != null && sizeEl.isJsonArray()) {
            JsonArray arr = sizeEl.getAsJsonArray();
            for (JsonElement el : arr) {
                JsonObject o = asObject(el);
                if (o == null) {
                    continue;
                }
                Long w = asLong(o.get("w"));
                Long h = asLong(o.get("h"));
                Long v = asLong(o.get("value"));
                if (w == null || h == null || v == null) {
                    continue;
                }
                // 宽高夹在 1..9（与 GridSize 的几何约定一致），面积即精确匹配键。
                long cw = Math.max(1L, Math.min(9L, w));
                long ch = Math.max(1L, Math.min(9L, h));
                bySize.put(cw * ch, v);
            }
        }

        // from_trade_price（W3-C）：enabled 缺省 true；ratio 缺省 0.5 并夹在 [0,1]。
        boolean useTradePrice = true;
        double tradePriceRatio = DEFAULT_TRADE_PRICE_RATIO;
        JsonObject tradeObj = asObject(json.get("from_trade_price"));
        if (tradeObj != null) {
            JsonElement enabledEl = tradeObj.get("enabled");
            if (enabledEl != null && enabledEl.isJsonPrimitive()
                    && enabledEl.getAsJsonPrimitive().isBoolean()) {
                useTradePrice = enabledEl.getAsBoolean();
            }
            Double ratio = asDouble(tradeObj.get("ratio"));
            if (ratio != null) {
                tradePriceRatio = ratio;
            }
        }

        return new ItemValueConfig(def, byId, byTag, bySize, useTradePrice, tradePriceRatio);
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /** @return 未命中任何规则时的单件价值（≥0）。 */
    public long defaultValue() {
        return defaultValue;
    }

    /**
     * 查单件价值。优先级 {@code by_id > by_tag > by_size(w*h) > default}。
     *
     * <p>W3-C 起本方法只返回静态表命中值或 {@link #defaultValue()}；动态兜底
     * （{@code from_trade_price}）由 {@link ItemValueService#unitValue} 负责，它先调
     * {@link #findValue} 判断静态表是否命中。</p>
     *
     * @param itemId 物品 id（如 {@code minecraft:diamond}），可为 {@code null}
     * @param width  占用宽（&lt;1 按 1）
     * @param height 占用高（&lt;1 按 1）
     * @param tags   物品 tag 集合（带不带前缀 {@code #} 均可），可为 {@code null}
     * @return 单件价值（≥0；不抛异常）
     */
    public long valueOf(String itemId, int width, int height, Set<String> tags) {
        Long value = findValue(itemId, width, height, tags);
        return value == null ? defaultValue : value;
    }

    /**
     * 只查静态表（{@code by_id > by_tag > by_size(w*h)}），<b>不</b>回落默认值。
     *
     * <p>W3-C 新增：供 {@link ItemValueService} 区分“静态表命中”与“需要动态兜底”，
     * 从而在 {@code from_trade_price} 生效时用交易行价而不是 {@code default}。</p>
     *
     * @param itemId 物品 id，可为 {@code null}
     * @param width  占用宽（&lt;1 按 1）
     * @param height 占用高（&lt;1 按 1）
     * @param tags   物品 tag 集合（带不带前缀 {@code #} 均可），可为 {@code null}
     * @return 命中的单件价值；未命中返回 {@code null}
     */
    public Long findValue(String itemId, int width, int height, Set<String> tags) {
        if (itemId != null) {
            Long v = byId.get(itemId);
            if (v != null) {
                return v;
            }
        }
        if (tags != null && !tags.isEmpty()) {
            // 多条 tag 同时命中时取字典序最小者，保证与 Set 迭代顺序无关、结果确定。
            List<String> sorted = new ArrayList<>(tags.size());
            for (String t : tags) {
                if (t != null) {
                    sorted.add(t);
                }
            }
            Collections.sort(sorted);
            for (String t : sorted) {
                Long v = byTag.get(normalizeTag(t));
                if (v != null) {
                    return v;
                }
            }
        }
        long area = (long) Math.max(1, width) * (long) Math.max(1, height);
        return bySizeArea.get(area);
    }

    /** @return 静态表全部未命中时是否允许回落到交易行价（W3-C）。 */
    public boolean useTradePrice() {
        return useTradePrice;
    }

    /** @return 交易行价折算比例（已夹在 {@code [0,1]}；W3-C）。 */
    public double tradePriceRatio() {
        return tradePriceRatio;
    }

    /** 已配置的 by_id 条数（诊断/测试用）。 */
    public int byIdSize() {
        return byId.size();
    }

    /** 已配置的 by_tag 条数（诊断/测试用）。 */
    public int byTagSize() {
        return byTag.size();
    }

    /** 已配置的 by_size 条数（诊断/测试用）。 */
    public int bySizeSize() {
        return bySizeArea.size();
    }

    // ------------------------------------------------------------------
    // 默认配置
    // ------------------------------------------------------------------

    /** 内置默认 JSON（与方案文档 §6.1 的示例一致）。 */
    public static JsonObject defaultJson() {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.addProperty("default", DEFAULT_VALUE);

        JsonObject byId = new JsonObject();
        byId.addProperty("minecraft:diamond", 5000L);
        byId.addProperty("minecraft:netherite_ingot", 8000L);
        byId.addProperty("minecraft:gold_ingot", 800L);
        byId.addProperty("minecraft:iron_ingot", 300L);
        byId.addProperty("minecraft:emerald", 1200L);
        root.add("by_id", byId);

        JsonObject byTag = new JsonObject();
        byTag.addProperty("#minecraft:logs", 20L);
        byTag.addProperty("#minecraft:planks", 15L);
        byTag.addProperty("#forge:ores", 120L);
        root.add("by_tag", byTag);

        JsonArray bySize = new JsonArray();
        bySize.add(sizeEntry(3, 3, 800L));
        bySize.add(sizeEntry(2, 2, 300L));
        root.add("by_size", bySize);

        // W3-C：静态表未命中时按交易行价折算兜底。
        JsonObject trade = new JsonObject();
        trade.addProperty("enabled", true);
        trade.addProperty("ratio", DEFAULT_TRADE_PRICE_RATIO);
        root.add("from_trade_price", trade);

        return root;
    }

    private static JsonObject sizeEntry(int w, int h, long value) {
        JsonObject o = new JsonObject();
        o.addProperty("w", w);
        o.addProperty("h", h);
        o.addProperty("value", value);
        return o;
    }

    // ------------------------------------------------------------------
    // 解析工具（全部静默容错）
    // ------------------------------------------------------------------

    /** 宽松取 long：非数字 / null → {@code null}。 */
    private static Long asLong(JsonElement el) {
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) {
            return null;
        }
        try {
            return el.getAsLong();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 宽松取 double：非数字 / NaN → {@code null}。 */
    private static Double asDouble(JsonElement el) {
        if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) {
            return null;
        }
        try {
            double v = el.getAsDouble();
            return Double.isNaN(v) || Double.isInfinite(v) ? null : v;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 比例夹取到 {@code [0,1]}；NaN 回退缺省值。 */
    private static double clampRatio(double ratio) {
        if (Double.isNaN(ratio)) {
            return DEFAULT_TRADE_PRICE_RATIO;
        }
        return Math.max(0.0D, Math.min(1.0D, ratio));
    }

    /** 宽松取对象：非对象 / null → {@code null}。 */
    private static JsonObject asObject(JsonElement el) {
        if (el == null || el.isJsonNull() || !el.isJsonObject()) {
            return null;
        }
        try {
            return el.getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** tag 归一化：去掉前导 '#' 与首尾空白（{@code #minecraft:logs} → {@code minecraft:logs}）。 */
    private static String normalizeTag(String tag) {
        if (tag == null) {
            return "";
        }
        String t = tag.trim();
        while (t.startsWith("#")) {
            t = t.substring(1);
        }
        return t.trim();
    }
}
