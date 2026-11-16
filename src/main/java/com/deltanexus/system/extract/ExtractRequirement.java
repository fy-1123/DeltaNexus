package com.deltanexus.system.extract;

import com.deltanexus.system.DeltaNexus;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 撤离点前置需求（0.6.0Beta W3-A，对应方案 §5.1 {@code requirement}）。
 *
 * <p>四类模式：</p>
 * <ul>
 *   <li>{@code none} —— 无需求；</li>
 *   <li>{@code lever} —— 撤离点自带坐标列表内拉闸，支持「全部」与「指定数量」；
 *       未配自带坐标时回落到刷兵点位组（老配置兼容）；</li>
 *   <li>{@code item} —— 上交物品（可配置是否消耗）；</li>
 *   <li>{@code currency} —— 支付货币（可配置是否消耗）。</li>
 * </ul>
 *
 * <p>不可变；未配置的部分返回空对象 / 空列表，<b>getter 永不返回 null</b>。
 * JSON 容错：坏值按默认处理，只在日志里 warn，不抛异常。</p>
 */
public final class ExtractRequirement {

    /** 需求模式（JSON {@code requirement.mode}）。 */
    public enum Mode {
        /** 无需求。 */
        NONE("none"),
        /** 拉闸。 */
        LEVER("lever"),
        /** 上交物品。 */
        ITEM("item"),
        /** 支付货币。 */
        CURRENCY("currency");

        private final String id;

        Mode(String id) {
            this.id = id;
        }

        /** @return JSON 中的 id（{@code none} / {@code lever} / {@code item} / {@code currency}）。 */
        public String id() {
            return id;
        }

        /**
         * 按 JSON id 解析模式（大小写不敏感）。
         *
         * @param id JSON 值（可为 null / 空白）
         * @return 对应模式；未知返回 {@code null}
         */
        public static Mode byId(String id) {
            if (id == null) {
                return null;
            }
            String trimmed = id.trim();
            if (trimmed.isEmpty()) {
                return null;
            }
            for (Mode mode : values()) {
                if (mode.id.equalsIgnoreCase(trimmed)) {
                    return mode;
                }
            }
            return null;
        }
    }

    /**
     * 单个拉闸点位（0.6.0Beta B5：撤离点<b>自带</b>坐标，不再借刷兵点位组）。
     *
     * @param name    点位名（同一撤离点内唯一，用于进度去重与指令增删）
     * @param x       坐标 X（方块坐标，判距时按块中心 +0.5 处理，与刷兵点位一致）
     * @param y       坐标 Y
     * @param z       坐标 Z
     * @param radius  水平匹配半径（&lt; 默认容差时按默认容差，0 = 只用默认容差）
     * @param enabled 是否启用（禁用的点不参与匹配，但仍占用点位名）
     */
    public record LeverPoint(String name, double x, double y, double z, double radius, boolean enabled) {

        public LeverPoint {
            name = name == null ? "" : name.trim();
            radius = Math.max(0.0D, radius);
        }

        /**
         * 从 JSON 解析单个点位（容错，缺字段按默认）。
         *
         * @param json 点位 JSON（可为 null）
         * @return 解析结果；{@code name} 为空时返回 {@code null}
         */
        public static LeverPoint fromJson(JsonObject json) {
            if (json == null) {
                return null;
            }
            String name = strOr(json, "name", "");
            if (name.isEmpty()) {
                return null;
            }
            return new LeverPoint(name,
                    doubleOr(json, "x", 0.0D),
                    doubleOr(json, "y", 64.0D),
                    doubleOr(json, "z", 0.0D),
                    doubleOr(json, "radius", 0.0D),
                    boolOr(json, "enabled", true));
        }

        /** @return 该点位的 JSON（{@code name / x / y / z / radius / enabled} 六键齐全）。 */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("name", name);
            json.addProperty("x", x);
            json.addProperty("y", y);
            json.addProperty("z", z);
            json.addProperty("radius", radius);
            json.addProperty("enabled", enabled);
            return json;
        }
    }

    /**
     * 拉闸需求（0.6.0Beta B5 起支持「撤离点自带坐标」）。
     *
     * <p>两种来源，<b>自带坐标优先</b>：</p>
     * <ol>
     *   <li>{@link #points()} 非空 —— 用撤离点自己的坐标列表（{@code levers.points}）；</li>
     *   <li>{@link #points()} 为空 —— 回落到刷兵系统的点位组（{@code pointgroups.json}），
     *       即 W14 起的老行为，保证旧配置继续可用。</li>
     * </ol>
     *
     * @param pointGroup 刷兵点位组名（回落来源；自带坐标非空时忽略）
     * @param needAll    是否需要全部点位
     * @param needCount  需要数量（{@code <=0} 且 {@code needAll=false} 时等同全部）
     * @param points     自带坐标列表（永不 null）
     */
    public record Levers(String pointGroup, boolean needAll, int needCount, List<LeverPoint> points) {

        /** 未配置的拉闸需求。 */
        public static final Levers EMPTY = new Levers("", false, 0, List.of());

        public Levers {
            pointGroup = pointGroup == null ? "" : pointGroup.trim();
            needCount = Math.max(0, needCount);
            List<LeverPoint> copy = new ArrayList<>();
            if (points != null) {
                for (LeverPoint point : points) {
                    if (point != null && !point.name().isEmpty()) {
                        copy.add(point);
                    }
                }
            }
            points = List.copyOf(copy);
        }

        /** @return 是否配置了自带坐标（决定用自带坐标还是回落刷兵点位组）。 */
        public boolean hasOwnPoints() {
            return !points.isEmpty();
        }

        /**
         * 从 {@code requirement.levers} 子对象解析（容错：缺字段按默认、坏元素跳过）。
         *
         * @param leversJson {@code levers} 子对象（可为 null，此时返回 {@link #EMPTY}）
         * @return 拉闸需求（永不 null）
         */
        public static Levers fromJson(JsonObject leversJson) {
            if (leversJson == null) {
                return EMPTY;
            }
            List<LeverPoint> leverPoints = new ArrayList<>();
            JsonArray pointsArray = arrayOr(leversJson, "points");
            if (pointsArray != null) {
                for (JsonElement element : pointsArray) {
                    if (element == null || !element.isJsonObject()) {
                        continue;
                    }
                    LeverPoint point = LeverPoint.fromJson(element.getAsJsonObject());
                    if (point != null) {
                        leverPoints.add(point);
                    }
                }
            }
            return new Levers(strOr(leversJson, "point_group", ""),
                    boolOr(leversJson, "need_all", false),
                    intOr(leversJson, "need_count", 0),
                    leverPoints);
        }

        /** @return 启用的自带坐标数量（{@code hasOwnPoints()} 为 false 时无意义）。 */
        public int enabledPointCount() {
            int count = 0;
            for (LeverPoint point : points) {
                if (point.enabled()) {
                    count++;
                }
            }
            return count;
        }
    }

    /** 上交物品需求。 */
    public record Items(List<Entry> entries, boolean consume) {

        /** 未配置的物品需求。 */
        public static final Items EMPTY = new Items(List.of(), false);

        public Items {
            List<Entry> copy = new ArrayList<>();
            if (entries != null) {
                for (Entry entry : entries) {
                    if (entry != null) {
                        copy.add(entry);
                    }
                }
            }
            entries = List.copyOf(copy);
        }
    }

    /** 单个物品需求项。 */
    public record Entry(String item, int count) {

        public Entry {
            item = item == null ? "" : item.trim();
            count = Math.max(0, count);
        }
    }

    /** 货币需求。 */
    public record Currency(long amount, boolean consume) {

        /** 未配置的货币需求。 */
        public static final Currency EMPTY = new Currency(0L, false);

        public Currency {
            amount = Math.max(0L, amount);
        }
    }

    private final Mode mode;
    private final Levers levers;
    private final Items items;
    private final Currency currency;

    private ExtractRequirement(Mode mode, Levers levers, Items items, Currency currency) {
        this.mode = mode == null ? Mode.NONE : mode;
        this.levers = levers == null ? Levers.EMPTY : levers;
        this.items = items == null ? Items.EMPTY : items;
        this.currency = currency == null ? Currency.EMPTY : currency;
    }

    /** @return 无需求实例（mode={@code none}，子需求全空）。 */
    public static ExtractRequirement none() {
        return new ExtractRequirement(Mode.NONE, Levers.EMPTY, Items.EMPTY, Currency.EMPTY);
    }

    /** @return 需求模式（永不 null）。 */
    public Mode mode() {
        return mode;
    }

    /** @return 拉闸需求（未配置为 {@link Levers#EMPTY}，永不 null）。 */
    public Levers levers() {
        return levers;
    }

    /** @return 物品需求（未配置为 {@link Items#EMPTY}，永不 null）。 */
    public Items items() {
        return items;
    }

    /** @return 货币需求（未配置为 {@link Currency#EMPTY}，永不 null）。 */
    public Currency currency() {
        return currency;
    }

    /**
     * 从 JSON 解析需求（容错，不抛异常）。
     *
     * @param json {@code requirement} 对象（可为 null）
     * @return 需求实例；json 为 null 或整体损坏时返回 {@link #none()}
     */
    public static ExtractRequirement fromJson(JsonObject json) {
        if (json == null) {
            return none();
        }
        try {
            Mode mode = Mode.byId(strOr(json, "mode", Mode.NONE.id()));
            if (mode == null) {
                DeltaNexus.LOGGER.warn("[DN] 撤离点 requirement.mode 未知，按 none 处理：{}",
                        strOr(json, "mode", ""));
                mode = Mode.NONE;
            }

            Levers levers = Levers.EMPTY;
            JsonObject leversJson = objOr(json, "levers");
            if (leversJson != null) {
                levers = Levers.fromJson(leversJson);
            }

            Items items = Items.EMPTY;
            JsonObject itemsJson = objOr(json, "items");
            if (itemsJson != null) {
                List<Entry> entries = new ArrayList<>();
                JsonArray array = arrayOr(itemsJson, "entries");
                if (array != null) {
                    for (JsonElement element : array) {
                        if (element == null || !element.isJsonObject()) {
                            continue;
                        }
                        JsonObject entryJson = element.getAsJsonObject();
                        String item = strOr(entryJson, "item", "");
                        if (item.isEmpty()) {
                            continue;
                        }
                        entries.add(new Entry(item, intOr(entryJson, "count", 1)));
                    }
                }
                items = new Items(entries, boolOr(itemsJson, "consume", true));
            }

            Currency currency = Currency.EMPTY;
            JsonObject currencyJson = objOr(json, "currency");
            if (currencyJson != null) {
                currency = new Currency(longOr(currencyJson, "amount", 0L),
                        boolOr(currencyJson, "consume", true));
            }

            return new ExtractRequirement(mode, levers, items, currency);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 撤离点 requirement 解析失败，按 none 处理：{}", e.toString());
            return none();
        }
    }

    /**
     * @return §5.1 形状的 {@code requirement} JSON（四个子对象齐全，便于管理员编辑与命令写回）
     */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("mode", mode.id());

        JsonObject leversJson = new JsonObject();
        leversJson.addProperty("point_group", levers.pointGroup());
        leversJson.addProperty("need_all", levers.needAll());
        leversJson.addProperty("need_count", levers.needCount());
        JsonArray leverPointsArray = new JsonArray();
        for (LeverPoint point : levers.points()) {
            leverPointsArray.add(point.toJson());
        }
        leversJson.add("points", leverPointsArray);
        json.add("levers", leversJson);

        JsonObject itemsJson = new JsonObject();
        JsonArray entriesArray = new JsonArray();
        for (Entry entry : items.entries()) {
            JsonObject entryJson = new JsonObject();
            entryJson.addProperty("item", entry.item());
            entryJson.addProperty("count", entry.count());
            entriesArray.add(entryJson);
        }
        itemsJson.add("entries", entriesArray);
        itemsJson.addProperty("consume", items.consume());
        json.add("items", itemsJson);

        JsonObject currencyJson = new JsonObject();
        currencyJson.addProperty("amount", currency.amount());
        currencyJson.addProperty("consume", currency.consume());
        json.add("currency", currencyJson);
        return json;
    }

    @Override
    public String toString() {
        return "ExtractRequirement{mode=" + mode.id() + ", levers=" + levers
                + ", items=" + items + ", currency=" + currency + '}';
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

    private static JsonArray arrayOr(JsonObject json, String key) {
        if (json == null) {
            return null;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonArray()) {
                return element.getAsJsonArray();
            }
        } catch (RuntimeException ignored) {
            // 容错：坏类型按缺失处理
        }
        return null;
    }

    private static String strOr(JsonObject json, String key, String fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()
                    && element.getAsJsonPrimitive().isString()) {
                String value = element.getAsString().trim();
                if (!value.isEmpty()) {
                    return value;
                }
            }
        } catch (RuntimeException ignored) {
            // 容错：坏值返回 fallback
        }
        return fallback;
    }

    private static boolean boolOr(JsonObject json, String key, boolean fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()
                    && element.getAsJsonPrimitive().isBoolean()) {
                return element.getAsBoolean();
            }
        } catch (RuntimeException ignored) {
            // 容错：坏值返回 fallback
        }
        return fallback;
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

    private static double doubleOr(JsonObject json, String key, double fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()
                    && element.getAsJsonPrimitive().isNumber()) {
                return element.getAsDouble();
            }
        } catch (RuntimeException ignored) {
            // 容错：坏值返回 fallback
        }
        return fallback;
    }

    private static long longOr(JsonObject json, String key, long fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()
                    && element.getAsJsonPrimitive().isNumber()) {
                return element.getAsLong();
            }
        } catch (RuntimeException ignored) {
            // 容错：坏值返回 fallback
        }
        return fallback;
    }
}
