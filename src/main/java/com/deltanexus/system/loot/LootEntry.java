package com.deltanexus.system.loot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import com.deltanexus.system.DeltaNexus;

import net.minecraft.resources.ResourceLocation;

/**
 * 战利品叶子节点（0.6.0Beta W9，v3：PhatLoots 语义）。
 *
 * <p>三种类型：</p>
 * <ul>
 *   <li>{@code item}：物品（id / count_min / count_max / name / lore / nbt），
 *       另有 {@code tiered} / {@code auto_enchant} / {@code generate_name} 三个装饰开关；</li>
 *   <li>{@code currency}：货币（amount_min / amount_max）；</li>
 *   <li>{@code command}：指令（command，{@code %player%} 会被替换成玩家名）。</li>
 * </ul>
 *
 * <p><b>概率一律 0–100（double）</b>：{@code rand(0,100) < min(100, probability)}。
 * 在「{@code roll_for_each=false} 的集合」里，概率被当作<b>权重</b>使用（见
 * {@link LootRoll}）。</p>
 *
 * <p>v3 JSON：</p>
 * <pre>{@code
 * {"type":"item","probability":50.0,
 *  "item":{"id":"minecraft:diamond","count_min":1,"count_max":2,"name":null,"lore":[],"nbt":null},
 *  "tiered":false,"auto_enchant":false,"generate_name":false}
 * {"type":"currency","probability":20.0,"amount_min":5,"amount_max":20}
 * {"type":"command","probability":5.0,"command":"say hi"}
 * }</pre>
 */
public record LootEntry(String id, Kind kind, double probability, String itemId,
                        int countMin, int countMax, String command,
                        long amountMin, long amountMax, String nbt,
                        String name, List<String> lore,
                        boolean tiered, boolean autoEnchant, boolean generateName)
        implements LootNode {

    /** 默认概率（百分比）。 */
    public static final double DEFAULT_PROBABILITY = 100.0D;

    /** 单次发放数量上限（防止手写 JSON 打爆背包）。 */
    public static final int MAX_COUNT = 1_000_000;

    /** 单次货币数量上限。 */
    public static final long MAX_AMOUNT = 1_000_000_000_000L;

    /** lore 行数上限。 */
    public static final int MAX_LORE = 64;

    /** 条目类型。 */
    public enum Kind {

        /** 物品。 */
        ITEM("item"),

        /** 货币。 */
        CURRENCY("currency"),

        /** 指令。 */
        COMMAND("command");

        private final String id;

        Kind(String id) {
            this.id = id;
        }

        /**
         * @return JSON 文本键
         */
        public String id() {
            return id;
        }

        /**
         * 按文本解析类型（大小写不敏感）。
         *
         * @param value 文本（可为 null）
         * @return 类型；未知 → {@code null}
         */
        public static Kind byId(String value) {
            if (value == null) {
                return null;
            }
            String key = value.trim().toLowerCase(Locale.ROOT);
            for (Kind kind : values()) {
                if (kind.id.equals(key)) {
                    return kind;
                }
            }
            return null;
        }
    }

    public LootEntry {
        kind = kind == null ? Kind.ITEM : kind;
        probability = LootJson.clamp(probability, 0.0D, 100.0D);
        itemId = itemId == null || itemId.isBlank() ? null : itemId.trim();
        countMin = LootJson.clamp(countMin, 0, MAX_COUNT);
        countMax = LootJson.clamp(countMax, countMin, MAX_COUNT);
        command = command == null || command.isBlank() ? null : command.trim();
        amountMin = LootJson.clamp(amountMin, 0L, MAX_AMOUNT);
        amountMax = LootJson.clamp(amountMax, amountMin, MAX_AMOUNT);
        nbt = nbt == null || nbt.isBlank() || !nbt.trim().startsWith("{") ? null : nbt.trim();
        name = name == null || name.isBlank() ? null : name.trim();
        lore = copyLore(lore);
        if (id == null || id.isBlank()) {
            id = deriveId(kind, itemId, command);
        } else {
            id = id.trim();
        }
    }

    /** @return 概率百分比（0..100） */
    @Override
    public double probability() {
        return probability;
    }

    /** @return 展示名（条目 id） */
    @Override
    public String displayName() {
        return id;
    }

    /**
     * @return 加权随机用的权重（= 概率；负数按 0）
     */
    public double weight() {
        return Math.max(0.0D, probability);
    }

    /**
     * @return 单次判定概率（0..1）
     */
    public double chance() {
        return probability / 100.0D;
    }

    /**
     * 按 v3 JSON 形状写回。
     *
     * @return JSON 对象
     */
    @Override
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("type", kind.id());
        json.addProperty("probability", probability);
        switch (kind) {
            case ITEM -> {
                JsonObject item = new JsonObject();
                item.addProperty("id", itemId == null ? "" : itemId);
                item.addProperty("count_min", countMin);
                item.addProperty("count_max", countMax);
                if (name == null) {
                    item.add("name", com.google.gson.JsonNull.INSTANCE);
                } else {
                    item.addProperty("name", name);
                }
                JsonArray loreArray = new JsonArray();
                for (String line : lore) {
                    loreArray.add(line);
                }
                item.add("lore", loreArray);
                if (nbt == null) {
                    item.add("nbt", com.google.gson.JsonNull.INSTANCE);
                } else {
                    item.addProperty("nbt", nbt);
                }
                json.add("item", item);
                json.addProperty("tiered", tiered);
                json.addProperty("auto_enchant", autoEnchant);
                json.addProperty("generate_name", generateName);
            }
            case CURRENCY -> {
                json.addProperty("amount_min", amountMin);
                json.addProperty("amount_max", amountMax);
            }
            case COMMAND -> json.addProperty("command", command == null ? "" : command);
        }
        return json;
    }

    /**
     * 按 v3 JSON 解析叶子节点（容错：字段缺失 / 非法 → 默认值；无法构成有效条目 → null）。
     *
     * <p>同时兼容 v2 字段：{@code kind}、{@code item} 为字符串、{@code min_count/max_count}、
     * {@code min/max}、{@code chance}（0..1）。</p>
     *
     * @param json 条目对象（null → null）
     * @return 条目；非法返回 {@code null}
     */
    public static LootEntry fromJson(JsonObject json) {
        if (json == null) {
            return null;
        }
        try {
            Kind kind = parseKind(json);
            if (kind == null) {
                return null;
            }
            double probability = parseProbability(json);
            String id = LootJson.str(json, "id");
            String nbt = LootJson.str(json, "nbt");
            boolean tiered = LootJson.boolOr(json, "tiered", false);
            boolean autoEnchant = LootJson.boolOr(json, "auto_enchant", false);
            boolean generateName = LootJson.boolOr(json, "generate_name", false);
            switch (kind) {
                case ITEM -> {
                    String itemId;
                    int countMin;
                    int countMax;
                    String name = null;
                    List<String> lore = List.of();
                    JsonObject item = LootJson.obj(json, "item");
                    if (item != null) {
                        itemId = LootJson.str(item, "id");
                        countMin = LootJson.intOr(item, "count_min",
                                LootJson.intOr(item, "min_count", LootJson.intOr(item, "count", 1)));
                        countMax = LootJson.intOr(item, "count_max",
                                LootJson.intOr(item, "max_count", countMin));
                        name = LootJson.str(item, "name");
                        lore = LootJson.stringList(item, "lore");
                        String itemNbt = LootJson.str(item, "nbt");
                        if (itemNbt != null) {
                            nbt = itemNbt;
                        } else if (nbt == null) {
                            nbt = LootJson.str(json, "nbt");
                        }
                        String range = LootJson.str(item, "count");
                        int[] parsed = LootJson.parseCountRange(range);
                        if (parsed != null) {
                            countMin = parsed[0];
                            countMax = parsed[1];
                        }
                    } else {
                        // v2 简写：{"kind":"item","item":"minecraft:xxx","min_count":..}
                        itemId = LootJson.str(json, "item");
                        countMin = LootJson.intOr(json, "count_min",
                                LootJson.intOr(json, "min_count", 1));
                        countMax = LootJson.intOr(json, "count_max",
                                LootJson.intOr(json, "max_count", countMin));
                        int[] parsed = LootJson.parseCountRange(LootJson.str(json, "count"));
                        if (parsed != null) {
                            countMin = parsed[0];
                            countMax = parsed[1];
                        }
                    }
                    if (itemId == null || ResourceLocation.tryParse(itemId) == null) {
                        DeltaNexus.LOGGER.warn("[DN] 战利品物品条目缺少合法 item 字段，已跳过");
                        return null;
                    }
                    return new LootEntry(id, Kind.ITEM, probability, itemId, countMin, countMax,
                            null, 0L, 0L, nbt, name, lore, tiered, autoEnchant, generateName);
                }
                case CURRENCY -> {
                    long amountMin;
                    long amountMax;
                    JsonObject currency = LootJson.obj(json, "currency");
                    if (currency != null) {
                        amountMin = LootJson.longOr(currency, "amount_min",
                                LootJson.longOr(currency, "min", 0L));
                        amountMax = LootJson.longOr(currency, "amount_max",
                                LootJson.longOr(currency, "max", amountMin));
                    } else {
                        amountMin = LootJson.longOr(json, "amount_min",
                                LootJson.longOr(json, "min", 0L));
                        amountMax = LootJson.longOr(json, "amount_max",
                                LootJson.longOr(json, "max", amountMin));
                        long[] parsed = LootJson.parseAmountRange(LootJson.str(json, "amount"));
                        if (parsed != null) {
                            amountMin = parsed[0];
                            amountMax = parsed[1];
                        }
                    }
                    return new LootEntry(id, Kind.CURRENCY, probability, null, 0, 0,
                            null, amountMin, amountMax, null, null, List.of(), false, false, false);
                }
                case COMMAND -> {
                    String command = LootJson.str(json, "command");
                    if (command == null) {
                        DeltaNexus.LOGGER.warn("[DN] 战利品指令条目缺少 command 字段，已跳过");
                        return null;
                    }
                    return new LootEntry(id, Kind.COMMAND, probability, null, 0, 0,
                            command, 0L, 0L, null, null, List.of(), false, false, false);
                }
                default -> {
                    return null;
                }
            }
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 战利品条目解析失败，已跳过：{}", e.toString());
            return null;
        }
    }

    /**
     * 便捷构造：物品条目。
     *
     * @param itemId     物品 id
     * @param countMin   最小数量
     * @param countMax   最大数量
     * @param probability 概率（0..100）
     * @return 条目
     */
    public static LootEntry item(String itemId, int countMin, int countMax, double probability) {
        return new LootEntry(null, Kind.ITEM, probability, itemId, countMin, countMax,
                null, 0L, 0L, null, null, List.of(), false, false, false);
    }

    /**
     * 便捷构造：货币条目。
     *
     * @param amountMin   最小金额
     * @param amountMax   最大金额
     * @param probability 概率（0..100）
     * @return 条目
     */
    public static LootEntry currency(long amountMin, long amountMax, double probability) {
        return new LootEntry(null, Kind.CURRENCY, probability, null, 0, 0,
                null, amountMin, amountMax, null, null, List.of(), false, false, false);
    }

    /**
     * 便捷构造：指令条目。
     *
     * @param command     指令（不含前导斜杠）
     * @param probability 概率（0..100）
     * @return 条目
     */
    public static LootEntry command(String command, double probability) {
        return new LootEntry(null, Kind.COMMAND, probability, null, 0, 0,
                command, 0L, 0L, null, null, List.of(), false, false, false);
    }

    private static Kind parseKind(JsonObject json) {
        Kind kind = Kind.byId(LootJson.str(json, "type"));
        if (kind == null) {
            kind = Kind.byId(LootJson.str(json, "kind"));
        }
        if (kind != null) {
            return kind;
        }
        // 旧配置省略 type/kind 时按字段推断
        if (json.has("item")) {
            return Kind.ITEM;
        }
        if (json.has("command")) {
            return Kind.COMMAND;
        }
        if (json.has("amount") || json.has("amount_min") || json.has("min")) {
            return Kind.CURRENCY;
        }
        return null;
    }

    private static double parseProbability(JsonObject json) {
        if (json.has("probability")) {
            return LootJson.clamp(LootJson.doubleOr(json, "probability", DEFAULT_PROBABILITY),
                    0.0D, 100.0D);
        }
        if (json.has("chance")) {
            return LootJson.clamp(LootJson.doubleOr(json, "chance", 1.0D) * 100.0D, 0.0D, 100.0D);
        }
        return DEFAULT_PROBABILITY;
    }

    private static String deriveId(Kind kind, String itemId, String command) {
        return switch (kind) {
            case ITEM -> itemId == null ? "item" : itemId;
            case CURRENCY -> "currency";
            case COMMAND -> {
                String value = command == null ? "command" : command;
                yield value.length() > 24 ? value.substring(0, 24) : value;
            }
        };
    }

    private static List<String> copyLore(List<String> lore) {
        if (lore == null || lore.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>(Math.min(lore.size(), MAX_LORE));
        for (String line : lore) {
            if (out.size() >= MAX_LORE) {
                break;
            }
            if (line != null && !line.isBlank()) {
                out.add(line.trim());
            }
        }
        return List.copyOf(out);
    }
}
