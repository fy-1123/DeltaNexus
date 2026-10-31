package com.deltanexus.system.match.bomb;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchDefinition;
import com.deltanexus.system.match.core.MatchType;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 爆破对局定义（0.6.0Beta W4-A），对应方案文档 §3.2
 * {@code config/deltanexus/match/bomb/<id>.json}。
 *
 * <p>继承 W1 的 {@link MatchDefinition}（公共字段：id/displayNameKey/enabled/dimension/人数/时长/
 * 出生点），追加爆破专属字段：双方出生点与购买区、准备/回合/下包/拆包/C4 计时、点位组引用、
 * 回合与胜分、经济数值、商店条目与指令钩子。</p>
 *
 * <p><b>容错原则</b>：所有字段都可缺省（用默认值），解析全程 {@code try/catch}，任何异常都返回
 * {@code null} 并记日志，绝不向上抛——坏配置只让该爆破定义不可用，不影响服务器启动与其它战局。</p>
 *
 * <p>线程模型：实例创建后不可变（所有集合在构造时做了不可变副本），可安全跨线程读取。</p>
 */
public class BombDefinition extends MatchDefinition {

    /** {@code spawns} 缺省时的唯一出生点（X/Z 取方块中心）。 */
    public static final SpawnPoint DEFAULT_SPAWN = new SpawnPoint(0.5D, 64.0D, 0.5D, 0.0F, 0.0F, 1);

    /** {@code duration_seconds} 缺省值（一局总时长，秒）。 */
    public static final long DEFAULT_DURATION_SECONDS = 3600L;

    // ------------------------------------------------------------------
    // 嵌套值对象（与 §3.2 JSON 子对象一一对应）
    // ------------------------------------------------------------------

    /**
     * 出生点。
     *
     * @param x      X 坐标
     * @param y      Y 坐标
     * @param z      Z 坐标
     * @param yaw    朝向 yaw
     * @param pitch  朝向 pitch
     * @param weight 权重（&lt;=0 由分配器按 1 处理）
     */
    public record SpawnPoint(double x, double y, double z, float yaw, float pitch, int weight) {

        /**
         * 从 JSON 解析出生点（字段全缺省时用 (0.5, 64, 0.5) 朝 0/0 权重 1）。
         *
         * @param json 出生点 JSON（可为 null）
         * @return 出生点，永不返回 null
         */
        public static SpawnPoint fromJson(JsonObject json) {
            return new SpawnPoint(
                    doubleOr(json, "x", 0.5D),
                    doubleOr(json, "y", 64.0D),
                    doubleOr(json, "z", 0.5D),
                    floatOr(json, "yaw", 0.0F),
                    floatOr(json, "pitch", 0.0F),
                    intOr(json, "weight", 1));
        }

        /** @return §3.2 形状的出生点 JSON。 */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("x", x);
            json.addProperty("y", y);
            json.addProperty("z", z);
            json.addProperty("yaw", yaw);
            json.addProperty("pitch", pitch);
            json.addProperty("weight", weight);
            return json;
        }
    }

    /**
     * 购买区（闭区间 AABB）。
     *
     * <p>构造时自动排序坐标（min/max 写反也能用）；{@link #contains(double, double, double)}
     * 只在 {@code enabled} 时返回 true。</p>
     */
    public record BuyZone(double minX, double minY, double minZ,
                          double maxX, double maxY, double maxZ,
                          boolean enabled) {

        /** 紧凑构造器：坐标自动排序，写反 min/max 不报错（先在局部变量算好再赋值）。 */
        public BuyZone {
            double lowX = Math.min(minX, maxX);
            double lowY = Math.min(minY, maxY);
            double lowZ = Math.min(minZ, maxZ);
            double highX = Math.max(minX, maxX);
            double highY = Math.max(minY, maxY);
            double highZ = Math.max(minZ, maxZ);
            minX = lowX;
            minY = lowY;
            minZ = lowZ;
            maxX = highX;
            maxY = highY;
            maxZ = highZ;
        }

        /** @return 未启用的空购买区（safest 默认值）。 */
        public static BuyZone disabled() {
            return new BuyZone(0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, false);
        }

        /**
         * 从 JSON 解析购买区（缺字段用 0，缺 {@code enabled} 默认 true）。
         *
         * @param json 购买区 JSON（可为 null，此时返回 {@link #disabled()}）
         * @return 购买区，永不返回 null
         */
        public static BuyZone fromJson(JsonObject json) {
            if (json == null) {
                return disabled();
            }
            return new BuyZone(
                    doubleOr(json, "min_x", 0.0D),
                    doubleOr(json, "min_y", 0.0D),
                    doubleOr(json, "min_z", 0.0D),
                    doubleOr(json, "max_x", 0.0D),
                    doubleOr(json, "max_y", 0.0D),
                    doubleOr(json, "max_z", 0.0D),
                    boolOr(json, "enabled", true));
        }

        /**
         * @param x X 坐标
         * @param y Y 坐标
         * @param z Z 坐标
         * @return 是否落在购买区内（闭区间，未启用恒 false）
         */
        public boolean contains(double x, double y, double z) {
            return enabled
                    && x >= minX && x <= maxX
                    && y >= minY && y <= maxY
                    && z >= minZ && z <= maxZ;
        }

        /** @return §3.2 形状的购买区 JSON。 */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("min_x", minX);
            json.addProperty("min_y", minY);
            json.addProperty("min_z", minZ);
            json.addProperty("max_x", maxX);
            json.addProperty("max_y", maxY);
            json.addProperty("max_z", maxZ);
            json.addProperty("enabled", enabled);
            return json;
        }
    }

    /**
     * 单方的出生点集合 + 购买区。
     *
     * @param spawns 出生点（空集合时回退为 {@link #DEFAULT_SPAWN}，构造后不可变）
     * @param buyZone 购买区（null 时回退为 {@link BuyZone#disabled()}）
     */
    public record TeamSpawns(List<SpawnPoint> spawns, BuyZone buyZone) {

        /** 紧凑构造器：空出生点回退默认点，购买区 null 回退禁用。 */
        public TeamSpawns {
            List<SpawnPoint> list = new ArrayList<>();
            if (spawns != null) {
                for (SpawnPoint point : spawns) {
                    if (point != null) {
                        list.add(point);
                    }
                }
            }
            spawns = list.isEmpty() ? List.of(DEFAULT_SPAWN) : List.copyOf(list);
            buyZone = buyZone == null ? BuyZone.disabled() : buyZone;
        }

        /**
         * 从 JSON 解析单方配置（{@code spawns} 数组 + {@code buy_zone} 对象）。
         *
         * @param json 单方 JSON（可为 null）
         * @return 单方出生点配置，永不返回 null
         */
        public static TeamSpawns fromJson(JsonObject json) {
            List<SpawnPoint> points = new ArrayList<>();
            if (json != null) {
                JsonElement element = json.get("spawns");
                if (element != null && element.isJsonArray()) {
                    for (JsonElement item : element.getAsJsonArray()) {
                        if (item != null && item.isJsonObject()) {
                            points.add(SpawnPoint.fromJson(item.getAsJsonObject()));
                        }
                    }
                }
            }
            return new TeamSpawns(points, BuyZone.fromJson(objOr(json, "buy_zone")));
        }

        /** @return §3.2 形状的单方 JSON。 */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            JsonArray spawnArray = new JsonArray();
            for (SpawnPoint point : spawns) {
                spawnArray.add(point.toJson());
            }
            json.add("spawns", spawnArray);
            json.add("buy_zone", buyZone.toJson());
            return json;
        }
    }

    /** 经济数值（全部为每回合发放的 {@code match_money}）。 */
    public record Economy(int startMoney, int roundBase, int plantReward,
                          int defuseReward, int killReward, int teamWipeReward) {

        /** 紧凑构造器：负数一律夹到 0。 */
        public Economy {
            startMoney = Math.max(0, startMoney);
            roundBase = Math.max(0, roundBase);
            plantReward = Math.max(0, plantReward);
            defuseReward = Math.max(0, defuseReward);
            killReward = Math.max(0, killReward);
            teamWipeReward = Math.max(0, teamWipeReward);
        }

        /** @return 出厂默认经济（800/1900/300/300/200/1000）。 */
        public static Economy defaults() {
            return new Economy(800, 1900, 300, 300, 200, 1000);
        }

        /**
         * 从 JSON 解析经济数值（缺字段用默认值，负数夹 0）。
         *
         * @param json 经济 JSON（可为 null）
         * @return 经济数值，永不返回 null
         */
        public static Economy fromJson(JsonObject json) {
            Economy d = defaults();
            return new Economy(
                    intOr(json, "start_money", d.startMoney),
                    intOr(json, "round_base", d.roundBase),
                    intOr(json, "plant_reward", d.plantReward),
                    intOr(json, "defuse_reward", d.defuseReward),
                    intOr(json, "kill_reward", d.killReward),
                    intOr(json, "team_wipe_reward", d.teamWipeReward));
        }

        /** @return §3.2 形状的经济 JSON。 */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("start_money", startMoney);
            json.addProperty("round_base", roundBase);
            json.addProperty("plant_reward", plantReward);
            json.addProperty("defuse_reward", defuseReward);
            json.addProperty("kill_reward", killReward);
            json.addProperty("team_wipe_reward", teamWipeReward);
            return json;
        }
    }

    /** 回合规则。 */
    public record Rounds(int maxRounds, int winScore) {

        /** 紧凑构造器：至少 1 回合、至少 1 胜分。 */
        public Rounds {
            maxRounds = Math.max(1, maxRounds);
            winScore = Math.max(1, winScore);
        }

        /** @return 出厂默认回合（24 回合 / 13 胜分）。 */
        public static Rounds defaults() {
            return new Rounds(24, 13);
        }

        /**
         * 从 JSON 解析回合规则（缺字段用默认值，越界夹取）。
         *
         * @param json 回合 JSON（可为 null）
         * @return 回合规则，永不返回 null
         */
        public static Rounds fromJson(JsonObject json) {
            Rounds d = defaults();
            return new Rounds(
                    clampInt(intOr(json, "max_rounds", d.maxRounds), 1, 1024),
                    clampInt(intOr(json, "win_score", d.winScore), 1, 1024));
        }

        /** @return §3.2 形状的回合 JSON。 */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("max_rounds", maxRounds);
            json.addProperty("win_score", winScore);
            return json;
        }
    }

    /**
     * 商店条目。
     *
     * @param id            条目 id（配置唯一键）
     * @param iconItem      图标物品 id（仅 GUI 展示用，可为空）
     * @param kind          {@link Kind#ITEM} 直接给物品 / {@link Kind#COMMAND} 以玩家身份执行指令
     * @param payload       物品三元组或指令模板（{@code %player%} 占位符）
     * @param price         价格（负数夹 0）
     * @param limitPerRound 每人每回合限购（0 = 不限，负数夹 0）
     */
    public record ShopEntry(String id, String iconItem, Kind kind, String payload,
                            int price, int limitPerRound) {

        /** 紧凑构造器：字符串 null → 空串，数值负数夹 0。 */
        public ShopEntry {
            id = id == null ? "" : id.trim();
            iconItem = iconItem == null ? "" : iconItem.trim();
            kind = kind == null ? Kind.ITEM : kind;
            payload = payload == null ? "" : payload;
            price = Math.max(0, price);
            limitPerRound = Math.max(0, limitPerRound);
        }

        /** 商店条目的发放方式。 */
        public enum Kind {

            /** 直接给物品（payload = 物品 id + 数量 + NBT 三元组）。 */
            ITEM("item"),

            /** 以玩家身份执行指令（payload = 指令模板）。 */
            COMMAND("command");

            private final String id;

            Kind(String id) {
                this.id = id;
            }

            /** @return 配置里的 kind 文本。 */
            public String id() {
                return id;
            }

            /**
             * 按文本解析 kind（大小写不敏感）。
             *
             * @param value kind 文本
             * @return 对应枚举；null / 未知一律回退 {@link #ITEM}（不抛异常）
             */
            public static Kind byId(String value) {
                if (value == null) {
                    return ITEM;
                }
                String key = value.trim();
                for (Kind kind : values()) {
                    if (kind.id.equalsIgnoreCase(key)) {
                        return kind;
                    }
                }
                return ITEM;
            }
        }

        /**
         * 从 JSON 解析商店条目（全部字段可缺省）。
         *
         * @param json 条目 JSON（可为 null）
         * @return 条目，永不返回 null
         */
        public static ShopEntry fromJson(JsonObject json) {
            return new ShopEntry(
                    strOr(json, "id", ""),
                    strOr(json, "icon_item", ""),
                    Kind.byId(strOr(json, "kind", Kind.ITEM.id())),
                    strOr(json, "payload", ""),
                    intOr(json, "price", 0),
                    intOr(json, "limit_per_round", 0));
        }

        /** @return §3.2 形状的商店条目 JSON。 */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("id", id);
            json.addProperty("icon_item", iconItem);
            json.addProperty("kind", kind.id());
            json.addProperty("payload", payload);
            json.addProperty("price", price);
            json.addProperty("limit_per_round", limitPerRound);
            return json;
        }
    }

    /** 商店配置。 */
    public record Shop(boolean enabled, List<ShopEntry> entries) {

        /** 紧凑构造器：过滤 null 条目并做不可变副本。 */
        public Shop {
            List<ShopEntry> list = new ArrayList<>();
            if (entries != null) {
                for (ShopEntry entry : entries) {
                    if (entry != null) {
                        list.add(entry);
                    }
                }
            }
            entries = List.copyOf(list);
        }

        /** @return 出厂默认商店（启用、无条目）。 */
        public static Shop defaults() {
            return new Shop(true, List.of());
        }

        /**
         * 从 JSON 解析商店配置（缺字段用默认值）。
         *
         * @param json 商店 JSON（可为 null）
         * @return 商店配置，永不返回 null
         */
        public static Shop fromJson(JsonObject json) {
            List<ShopEntry> entries = new ArrayList<>();
            JsonElement element = json == null ? null : json.get("entries");
            if (element != null && element.isJsonArray()) {
                for (JsonElement item : element.getAsJsonArray()) {
                    if (item != null && item.isJsonObject()) {
                        entries.add(ShopEntry.fromJson(item.getAsJsonObject()));
                    }
                }
            }
            return new Shop(boolOr(json, "enabled", true), entries);
        }

        /** @return §3.2 形状的商店 JSON。 */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("enabled", enabled);
            JsonArray array = new JsonArray();
            for (ShopEntry entry : entries) {
                array.add(entry.toJson());
            }
            json.add("entries", array);
            return json;
        }
    }

    /** 指令钩子模板（占位符由 W4-B 的钩子执行器渲染，本类只存模板）。 */
    public record Hooks(List<String> onRoundStart,
                        List<String> onPlant,
                        List<String> onDefuse,
                        List<String> onMatchEnd) {

        /** 紧凑构造器：null 列表回退空列表。 */
        public Hooks {
            onRoundStart = onRoundStart == null ? List.of() : List.copyOf(onRoundStart);
            onPlant = onPlant == null ? List.of() : List.copyOf(onPlant);
            onDefuse = onDefuse == null ? List.of() : List.copyOf(onDefuse);
            onMatchEnd = onMatchEnd == null ? List.of() : List.copyOf(onMatchEnd);
        }

        /** @return 空钩子集合。 */
        public static Hooks empty() {
            return new Hooks(List.of(), List.of(), List.of(), List.of());
        }

        /**
         * 从 JSON 解析钩子（缺字段为空列表）。
         *
         * @param json 钩子 JSON（可为 null）
         * @return 钩子集合，永不返回 null
         */
        public static Hooks fromJson(JsonObject json) {
            return new Hooks(
                    stringList(json, "on_round_start"),
                    stringList(json, "on_plant"),
                    stringList(json, "on_defuse"),
                    stringList(json, "on_match_end"));
        }

        /** @return §3.2 形状的钩子 JSON。 */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.add("on_round_start", toArray(onRoundStart));
            json.add("on_plant", toArray(onPlant));
            json.add("on_defuse", toArray(onDefuse));
            json.add("on_match_end", toArray(onMatchEnd));
            return json;
        }
    }

    // ------------------------------------------------------------------
    // 字段
    // ------------------------------------------------------------------

    private final TeamSpawns attacker;
    private final TeamSpawns defender;
    private final int queueMinWaitSeconds;
    private final int prepSeconds;
    private final int extraBuySeconds;
    private final int roundSeconds;
    private final double plantSeconds;
    private final double defuseSeconds;
    private final double defusePliersSeconds;
    private final int c4FuseSeconds;
    private final List<String> plantPointGroups;
    private final List<String> defusePointGroups;
    private final Rounds rounds;
    private final Economy economy;
    private final Shop shop;
    private final Hooks hooks;

    private BombDefinition(String id,
                           String displayNameKey,
                           boolean enabled,
                           String dimension,
                           long durationSeconds,
                           TeamSpawns attacker,
                           TeamSpawns defender,
                           int queueMinWaitSeconds,
                           int prepSeconds,
                           int extraBuySeconds,
                           int roundSeconds,
                           double plantSeconds,
                           double defuseSeconds,
                           double defusePliersSeconds,
                           int c4FuseSeconds,
                           List<String> plantPointGroups,
                           List<String> defusePointGroups,
                           Rounds rounds,
                           Economy economy,
                           Shop shop,
                           Hooks hooks) {
        super(id, displayNameKey, MatchType.BOMB, enabled, dimension,
                // 爆破的人数下限固定 2（至少 1v1），上限取双方出生点总数
                Math.max(2, Math.min(1024, attacker.spawns().size() + defender.spawns().size())),
                Math.max(2, Math.min(1024, attacker.spawns().size() + defender.spawns().size())),
                Math.max(1, Math.max(attacker.spawns().size(), defender.spawns().size())),
                durationSeconds,
                attacker.spawns().get(0).x(), attacker.spawns().get(0).y(), attacker.spawns().get(0).z(),
                attacker.spawns().get(0).yaw(), attacker.spawns().get(0).pitch());
        this.attacker = attacker;
        this.defender = defender;
        this.queueMinWaitSeconds = queueMinWaitSeconds;
        this.prepSeconds = prepSeconds;
        this.extraBuySeconds = extraBuySeconds;
        this.roundSeconds = roundSeconds;
        this.plantSeconds = plantSeconds;
        this.defuseSeconds = defuseSeconds;
        this.defusePliersSeconds = defusePliersSeconds;
        this.c4FuseSeconds = c4FuseSeconds;
        this.plantPointGroups = plantPointGroups;
        this.defusePointGroups = defusePointGroups;
        this.rounds = rounds;
        this.economy = economy;
        this.shop = shop;
        this.hooks = hooks;
    }

    // ------------------------------------------------------------------
    // 解析
    // ------------------------------------------------------------------

    /**
     * 从 JSON 解析爆破定义（id 缺失时返回 null；文件装载请用带文件名回退的重载）。
     *
     * @param json 定义 JSON（可为 null）
     * @return 解析结果；json 为 null / 无 id / 字段缺陷无法构造时返回 null（不抛异常）
     */
    public static BombDefinition fromJson(JsonObject json) {
        return fromJson(json, null);
    }

    /**
     * 从 JSON 解析爆破定义，缺 id 时用文件名（去 {@code .json}）兜底。
     *
     * @param json       定义 JSON（可为 null）
     * @param fallbackId 文件名回退 id（可为 null/空白）
     * @return 解析结果；无法构造时返回 null（不抛异常，只记日志）
     */
    public static BombDefinition fromJson(JsonObject json, String fallbackId) {
        if (json == null) {
            return null;
        }
        try {
            String rawId = strOr(json, "id", null);
            String id = rawId != null ? rawId : fallbackId;
            if (id == null || id.trim().isEmpty()) {
                DeltaNexus.LOGGER.warn("[DN] 爆破战局定义缺少 id 且没有文件名兜底，已跳过");
                return null;
            }
            id = id.trim();

            String typeId = strOr(json, "type", MatchType.BOMB.id());
            MatchType type = MatchType.byId(typeId);
            if (type != MatchType.BOMB) {
                DeltaNexus.LOGGER.warn("[DN] 爆破战局定义 {} 的 type={} 不是 bomb，已跳过", id, typeId);
                return null;
            }

            JsonObject teamsJson = objOr(json, "teams");
            TeamSpawns attacker = TeamSpawns.fromJson(objOr(teamsJson, "attacker"));
            TeamSpawns defender = TeamSpawns.fromJson(objOr(teamsJson, "defender"));

            int queueMinWaitSeconds = clampInt(intOr(json, "queue_min_wait_seconds", 20), 0, 86_400);
            int prepSeconds = clampInt(intOr(json, "prep_seconds", 20), 0, 86_400);
            int extraBuySeconds = clampInt(intOr(json, "extra_buy_seconds", 10), 0, 86_400);
            int roundSeconds = clampInt(intOr(json, "round_seconds", 115), 1, 86_400);
            double plantSeconds = clampDouble(doubleOr(json, "plant_seconds", 3.0D), 0.0D, 600.0D);
            double defuseSeconds = clampDouble(doubleOr(json, "defuse_seconds", 10.0D), 0.0D, 600.0D);
            double defusePliersSeconds = clampDouble(doubleOr(json, "defuse_pliers_seconds", 5.0D), 0.0D, 600.0D);
            int c4FuseSeconds = clampInt(intOr(json, "c4_fuse_seconds", 40), 1, 86_400);
            long durationSeconds = clampLong(longOr(json, "duration_seconds", DEFAULT_DURATION_SECONDS),
                    1L, Integer.MAX_VALUE);

            return new BombDefinition(
                    id,
                    strOr(json, "display_name", null),
                    boolOr(json, "enabled", true),
                    strOr(json, "dimension", "minecraft:overworld"),
                    durationSeconds,
                    attacker,
                    defender,
                    queueMinWaitSeconds,
                    prepSeconds,
                    extraBuySeconds,
                    roundSeconds,
                    plantSeconds,
                    defuseSeconds,
                    defusePliersSeconds,
                    c4FuseSeconds,
                    stringList(json, "plant_points"),
                    stringList(json, "defuse_points"),
                    Rounds.fromJson(objOr(json, "rounds")),
                    Economy.fromJson(objOr(json, "economy")),
                    Shop.fromJson(objOr(json, "shop")),
                    Hooks.fromJson(objOr(json, "hooks")));
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 爆破战局定义解析失败，已跳过：{}", e.toString());
            return null;
        }
    }

    /**
     * 生成一份「出厂默认」定义（管理员 {@code create} 用；测试也用它造最小合法定义）。
     *
     * @param id      战局 id（不能为空）
     * @param enabled 是否启用
     * @return 定义；id 非法时返回 null
     */
    public static BombDefinition factoryDefault(String id, boolean enabled) {
        return fromJson(defaultJson(id, enabled), id);
    }

    /**
     * 生成 §3.2 形状的默认 JSON（所有字段齐全，便于管理员编辑）。
     *
     * @param id      战局 id
     * @param enabled 是否启用
     * @return 默认 JSON
     */
    /**
     * 默认展示名：示例 id 用固定中文名，其它 id 直接用 id 作字面量。
     *
     * @param safeId 已 trim 的 id
     * @return 非空字面量
     */
    private static String defaultDisplayName(String safeId) {
        if (safeId == null || safeId.isEmpty()) {
            return "未命名爆破";
        }
        return "example".equals(safeId) ? "示例爆破" : safeId;
    }

    public static JsonObject defaultJson(String id, boolean enabled) {
        String safeId = id == null ? "" : id.trim();
        JsonObject json = new JsonObject();
        json.addProperty("id", safeId);
        // W13（反馈 #13）：display_name 写用户可读的字面量，不再用翻译键。
        json.addProperty("display_name", defaultDisplayName(safeId));
        json.addProperty("enabled", enabled);
        json.addProperty("dimension", "minecraft:overworld");

        JsonObject attacker = new JsonObject();
        JsonArray attackerSpawns = new JsonArray();
        attackerSpawns.add(DEFAULT_SPAWN.toJson());
        attacker.add("spawns", attackerSpawns);
        JsonObject attackerZone = new JsonObject();
        attackerZone.addProperty("min_x", -8.0D);
        attackerZone.addProperty("min_y", 60.0D);
        attackerZone.addProperty("min_z", -8.0D);
        attackerZone.addProperty("max_x", 8.0D);
        attackerZone.addProperty("max_y", 72.0D);
        attackerZone.addProperty("max_z", 8.0D);
        attackerZone.addProperty("enabled", true);
        attacker.add("buy_zone", attackerZone);

        JsonObject defender = new JsonObject();
        JsonArray defenderSpawns = new JsonArray();
        defenderSpawns.add(DEFAULT_SPAWN.toJson());
        defender.add("spawns", defenderSpawns);
        JsonObject defenderZone = new JsonObject();
        defenderZone.addProperty("min_x", -8.0D);
        defenderZone.addProperty("min_y", 60.0D);
        defenderZone.addProperty("min_z", -8.0D);
        defenderZone.addProperty("max_x", 8.0D);
        defenderZone.addProperty("max_y", 72.0D);
        defenderZone.addProperty("max_z", 8.0D);
        defenderZone.addProperty("enabled", true);
        defender.add("buy_zone", defenderZone);

        JsonObject teams = new JsonObject();
        teams.add("attacker", attacker);
        teams.add("defender", defender);
        json.add("teams", teams);

        json.addProperty("queue_min_wait_seconds", 20);
        json.addProperty("prep_seconds", 20);
        json.addProperty("extra_buy_seconds", 10);
        json.addProperty("round_seconds", 115);
        json.addProperty("plant_seconds", 3.0D);
        json.addProperty("defuse_seconds", 10.0D);
        json.addProperty("defuse_pliers_seconds", 5.0D);
        json.addProperty("c4_fuse_seconds", 40);
        json.addProperty("duration_seconds", DEFAULT_DURATION_SECONDS);
        json.add("plant_points", new JsonArray());
        json.add("defuse_points", new JsonArray());

        JsonObject rounds = new JsonObject();
        rounds.addProperty("max_rounds", 24);
        rounds.addProperty("win_score", 13);
        json.add("rounds", rounds);

        json.add("economy", Economy.defaults().toJson());
        json.add("shop", Shop.defaults().toJson());
        json.add("hooks", Hooks.empty().toJson());
        return json;
    }

    /** @return §3.2 形状的完整 JSON（供管理命令写回 / 测试往返断言）。 */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("id", id());
        json.addProperty("display_name", displayNameKey());
        json.addProperty("enabled", enabled());
        json.addProperty("dimension", dimension());

        JsonObject teams = new JsonObject();
        teams.add("attacker", attacker.toJson());
        teams.add("defender", defender.toJson());
        json.add("teams", teams);

        json.addProperty("queue_min_wait_seconds", queueMinWaitSeconds);
        json.addProperty("prep_seconds", prepSeconds);
        json.addProperty("extra_buy_seconds", extraBuySeconds);
        json.addProperty("round_seconds", roundSeconds);
        json.addProperty("plant_seconds", plantSeconds);
        json.addProperty("defuse_seconds", defuseSeconds);
        json.addProperty("defuse_pliers_seconds", defusePliersSeconds);
        json.addProperty("c4_fuse_seconds", c4FuseSeconds);
        json.addProperty("duration_seconds", durationSeconds());

        JsonArray plantPoints = new JsonArray();
        for (String group : plantPointGroups) {
            plantPoints.add(group);
        }
        json.add("plant_points", plantPoints);

        JsonArray defusePoints = new JsonArray();
        for (String group : defusePointGroups) {
            defusePoints.add(group);
        }
        json.add("defuse_points", defusePoints);

        json.add("rounds", rounds.toJson());
        json.add("economy", economy.toJson());
        json.add("shop", shop.toJson());
        json.add("hooks", hooks.toJson());
        return json;
    }

    // ------------------------------------------------------------------
    // Getter
    // ------------------------------------------------------------------

    /** @return 进攻方（C 方）出生点与购买区。 */
    public TeamSpawns attacker() {
        return attacker;
    }

    /** @return 防守方（CT 方）出生点与购买区。 */
    public TeamSpawns defender() {
        return defender;
    }

    /** @return 未满人数时的最短匹配等待秒数。 */
    public int queueMinWaitSeconds() {
        return queueMinWaitSeconds;
    }

    /** @return 开局准备时间（秒）。 */
    public int prepSeconds() {
        return prepSeconds;
    }

    /** @return 准备结束后额外购买时间（秒）。 */
    public int extraBuySeconds() {
        return extraBuySeconds;
    }

    /** @return 单回合时长（秒）。 */
    public int roundSeconds() {
        return roundSeconds;
    }

    /** @return 下包耗时（秒，浮点）。 */
    public double plantSeconds() {
        return plantSeconds;
    }

    /** @return 普通拆包耗时（秒，浮点）。 */
    public double defuseSeconds() {
        return defuseSeconds;
    }

    /** @return 钳子拆包耗时（秒，浮点）。 */
    public double defusePliersSeconds() {
        return defusePliersSeconds;
    }

    /** @return C4 爆炸倒计时（秒）。 */
    public int c4FuseSeconds() {
        return c4FuseSeconds;
    }

    /** @return 下包允许点位组名列表（不可变，可为空；由 {@code BombPlantPoints} 展开为坐标）。 */
    public List<String> plantPointGroups() {
        return plantPointGroups;
    }

    /**
     * @return 允许拆包的点位组名列表（不可变，可为空；JSON 缺 {@code defuse_points} 时为空）
     */
    public List<String> defusePointGroups() {
        return defusePointGroups;
    }

    /** @return 回合规则。 */
    public Rounds rounds() {
        return rounds;
    }

    /** @return 经济数值。 */
    public Economy economy() {
        return economy;
    }

    /** @return 商店配置。 */
    public Shop shop() {
        return shop;
    }

    /** @return 指令钩子模板。 */
    public Hooks hooks() {
        return hooks;
    }

    /**
     * 爆破不设准入价值门槛（与摸金不同）。
     *
     * <p>注意：{@link MatchDefinition} 未声明该方法，这里与 {@code RaidDefinition} 保持一致，
     * 以「子类新增公开方法」的形式提供，便于未来基类统一。</p>
     *
     * @return 准入价值下限固定 0
     */
    public long minValue() {
        return 0L;
    }

    /**
     * 爆破不设准入价值门槛。
     *
     * @return 准入价值上限固定 {@link Long#MAX_VALUE}
     */
    public long maxValue() {
        return Long.MAX_VALUE;
    }

    // ------------------------------------------------------------------
    // 内部解析工具（全部容错，异常回默认值）
    // ------------------------------------------------------------------

    private static JsonArray toArray(List<String> values) {
        JsonArray array = new JsonArray();
        if (values != null) {
            for (String value : values) {
                if (value != null) {
                    array.add(value);
                }
            }
        }
        return array;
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

    private static boolean boolOr(JsonObject json, String key, boolean fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()) {
                return element.getAsBoolean();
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

    private static long longOr(JsonObject json, String key, long fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()) {
                return element.getAsLong();
            }
        } catch (RuntimeException ignored) {
            // 类型不符按缺省处理
        }
        return fallback;
    }

    private static double doubleOr(JsonObject json, String key, double fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()) {
                return element.getAsDouble();
            }
        } catch (RuntimeException ignored) {
            // 类型不符按缺省处理
        }
        return fallback;
    }

    private static float floatOr(JsonObject json, String key, float fallback) {
        return (float) doubleOr(json, key, fallback);
    }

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
            // 类型不符按缺省处理
        }
        return null;
    }

    private static List<String> stringList(JsonObject json, String key) {
        if (json == null) {
            return List.of();
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonArray()) {
                List<String> values = new ArrayList<>();
                for (JsonElement item : element.getAsJsonArray()) {
                    if (item != null && item.isJsonPrimitive()) {
                        String value = item.getAsString();
                        if (value != null && !value.isBlank()) {
                            values.add(value);
                        }
                    }
                }
                return List.copyOf(values);
            }
        } catch (RuntimeException ignored) {
            // 类型不符按空列表处理
        }
        return List.of();
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static long clampLong(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clampDouble(double value, double min, double max) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }
}
