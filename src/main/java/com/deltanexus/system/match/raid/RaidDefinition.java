package com.deltanexus.system.match.raid;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchDefinition;
import com.deltanexus.system.match.core.MatchPermissions;
import com.deltanexus.system.match.core.MatchTeam;
import com.deltanexus.system.match.core.MatchType;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 摸金战局定义（0.6.0Beta W2-A），对应方案文档 §2.3
 * {@code config/deltanexus/match/raids/<id>.json}。
 *
 * <p>继承 W1 的 {@link MatchDefinition}（公共字段：id/displayNameKey/enabled/dimension/人数/时长/
 * 出生点），追加 raid 专属字段：多出生点、撤离点引用（全局 {@code extract_points} + 按队伍追加的
 * {@code team_extract_points}，见 {@link #allowedExtractPoints(String)}）、开局无敌、中途加入、死亡重入、
 * 组队规则、多开限制、带入带出规则与指令钩子。</p>
 *
 * <p><b>容错原则</b>：所有字段都可缺省（用默认值），解析全程 {@code try/catch}，任何异常都返回
 * {@code null} 并记日志，绝不向上抛——坏配置只让该战局不可用，不影响服务器启动与其它战局。</p>
 *
 * <p>线程模型：实例创建后不可变（所有集合在构造时做了不可变副本），可安全跨线程读取。</p>
 */
public class RaidDefinition extends MatchDefinition {

    /** {@code spawns} 缺省时的唯一出生点（X/Z 取方块中心）。 */
    public static final SpawnPoint DEFAULT_SPAWN = new SpawnPoint(0.5D, 64.0D, 0.5D, 0.0F, 0.0F, 1);

    /** {@code duration_seconds} 缺省值。 */
    public static final long DEFAULT_DURATION_SECONDS = 600L;

    /** 刷兵秒数字段上限（7 天）：防止病态配置把战局时长/间隔写成天文数字。 */
    public static final int SPAWNER_MAX_SECONDS = 7 * 24 * 60 * 60;

    /** {@code team_extract_points} 的队伍数上限（与最大队伍数同量级，防止病态配置）。 */
    public static final int MAX_TEAM_EXTRACT_TEAMS = 64;

    /** {@code team_extract_points} 中单个队伍的撤离点数量上限。 */
    public static final int MAX_TEAM_EXTRACT_POINTS = 64;

    /** {@code bot_pool} 的预设 id 数量上限（防手滑写几百条把开局解析拖慢）。 */
    public static final int MAX_BOT_POOL = 32;

    // ------------------------------------------------------------------
    // 嵌套值对象（与 §2.3 JSON 子对象一一对应）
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
    }

    /** 中途加入规则。 */
    public record MidJoin(boolean enabled, int deadlineSecond) {
    }

    /** 死亡重入规则。 */
    public record DeathRejoin(boolean enabled, int maxTimes) {
    }

    /** 组队规则。 */
    public record TeamSettings(int minTeams, int maxTeams, int minSize, int maxSize, int queueMinWaitSeconds) {
    }

    /** 多开限制。 */
    public record MultiOpen(boolean enabled, int maxConcurrent) {
    }

    /**
     * 刷兵规则（0.6.0Beta W12：刷兵并入摸金战局，战局定义即唯一开关）。
     *
     * <p>JSON 为扁平字段，全部可缺省；缺省即关闭，因此旧战局 JSON 无需任何改动。</p>
     *
     * @param enabled         是否在战局期间刷兵（{@code spawner_enabled}，默认 false）
     * @param world           刷兵维度 id（{@code spawner_world}，空白 = 跟随战局维度）
     * @param startSeconds    战局进入 RUNNING 后多少秒开始（{@code spawner_start_seconds}，默认 0）
     * @param intervalSeconds 循环间隔秒（{@code spawner_interval_seconds}，0 = 只刷一次）
     * @param groups          刷兵点位组名（{@code spawner_groups}，取自
     *                        {@link com.deltanexus.system.spawner.SpawnerWorldStore#groups()} 的键）
     * @param maxAlive        同时在场上限（{@code spawner_max_alive}，0 = 不限；口径为本战局刷出的实体）
     */
    public record SpawnerSettings(boolean enabled,
                                  String world,
                                  int startSeconds,
                                  int intervalSeconds,
                                  List<String> groups,
                                  int maxAlive) {

        /** 紧凑构造器：容错（null/负数一律收敛到安全值，不抛异常）。 */
        public SpawnerSettings {
            world = world == null ? "" : world.trim();
            groups = groups == null ? List.of() : List.copyOf(groups);
            startSeconds = Math.max(0, startSeconds);
            intervalSeconds = Math.max(0, intervalSeconds);
            maxAlive = Math.max(0, maxAlive);
        }

        /** @return 是否会在战局期间实际触发刷兵（启用且至少配置了一个点位组）。 */
        public boolean active() {
            return enabled && !groups.isEmpty();
        }

        /**
         * @param matchDimension 战局维度 id（可为 null）
         * @return 实际刷兵维度：{@code spawner_world} 优先，否则跟随战局维度
         */
        public String dimensionOr(String matchDimension) {
            return world.isEmpty() ? (matchDimension == null ? "" : matchDimension) : world;
        }
    }

    /** 空刷兵规则（未配置 = 不刷）。 */
    public static final SpawnerSettings NO_SPAWNER = new SpawnerSettings(false, "", 0, 0, List.of(), 0);

    /**
     * 人机填充规则（B14-B，用户 m21880）。
     *
     * <p><b>语义</b>：{@code enabled} 打开后，战局进入 {@code RUNNING} 那一刻用 Delta Force Skills 的
     * 干员人机把<b>空着的队伍</b>填满到 {@code team.max_size}；已经有真人玩家的队伍<b>一个都不填</b>
     * （用户 m21983 原话「有真人的队不填人机，空的队填满人机，不同队之间敌对」）。</p>
     *
     * <p><b>{@code pool} 是预设 id 列表</b>，不是干员 id 列表——预设本身（哪个干员、带几个人、
     * 多难）存在 {@code config/deltanexus/match/bot_presets.json}，这里只引用。这样同一套
     * 「重甲狙击手」可以被多个战局共用，改预设等于改所有引用它的战局。</p>
     *
     * <p><b>为什么 pool 为空就等于关闭</b>：{@link #active()} 要求 {@code enabled && !pool.isEmpty()}，
     * 与 {@link SpawnerSettings#active()} 同构。管理员只打开开关却没配池子时不该报错，也不该刷出
     * 一堆「随机干员」——静默不填，配置编辑器里能一眼看出还差什么。</p>
     *
     * <p><b>快照语义</b>：预设库在战局开始那一刻被解析成 {@link BotPreset} 快照存进战局实例，
     * 中途改 {@code bot_presets.json} 不影响正在进行的局（与 TACZ 的「下一局冻结」同一档）。</p>
     *
     * @param enabled 是否填充人机（{@code bot_fill_enabled}，默认 false）
     * @param pool    预设 id 池（{@code bot_pool}；空 = 不填，即使 enabled 为 true）
     */
    public record BotFill(boolean enabled, List<String> pool) {

        /** 紧凑构造器：容错（null → 空表，逐项去空白并丢弃空串，上限 {@value #MAX_BOT_POOL}）。 */
        public BotFill {
            List<String> safe = new ArrayList<>();
            if (pool != null) {
                for (String raw : pool) {
                    if (safe.size() >= MAX_BOT_POOL) {
                        break;
                    }
                    if (raw == null) {
                        continue;
                    }
                    String id = raw.trim();
                    if (id.isEmpty()) {
                        continue;
                    }
                    safe.add(id);
                }
            }
            pool = List.copyOf(safe);
        }

        /** @return 是否会在开局时实际填充人机（启用且池子里至少有一个预设 id）。 */
        public boolean active() {
            return enabled && !pool.isEmpty();
        }
    }

    /** 空人机规则（未配置 = 不填）。 */
    public static final BotFill NO_BOTS = new BotFill(false, List.of());

    /** 带入带出规则（D4）。 */
    public record InventoryRules(boolean snapshotOnJoin, boolean keepOnDeath, boolean lootToWarehouse) {
    }

    /** 指令钩子模板（占位符由 {@link MatchHookRunner} 渲染，本类不执行指令）。 */
    public record Hooks(List<String> onJoin,
                        List<String> onStart,
                        List<String> onExtract,
                        List<String> onDeath,
                        List<String> onEnd) {
    }

    /** 空钩子集合。 */
    public static final Hooks EMPTY_HOOKS = new Hooks(List.of(), List.of(), List.of(), List.of(), List.of());

    // ------------------------------------------------------------------
    // 字段
    // ------------------------------------------------------------------

    private final List<SpawnPoint> spawns;
    private final List<String> extractPoints;
    /** 队伍专属撤离点：teamId（已归一化小写）-> 该队追加可用的撤离点 id（保序、不可变、可为空表）。 */
    private final Map<String, List<String>> teamExtractPoints;
    /**
     * 按队伍预计算的可用撤离点（键为归一化 teamId，值为「全局 ∪ 该队专属」去重后的不可变列表）。
     *
     * <p>{@link #allowedExtractPoints(String)} 原本每次调用都新建 {@code ArrayList + HashSet +
     * List.copyOf}，而它在 tick 里按队伍、按玩家被反复调用（撤离点状态与 HUD），战局定义却是不变
     * 对象——结果天然可在构造期算好。未配置队伍专属点的队伍不进这张表，直接回落全局列表。</p>
     */
    private final Map<String, List<String>> teamAllowedExtractPoints;
    /** 撤离点出现概率（点 id -> 0..1）；缺省 1.0，每局开局按 roundSeedMs 掷一次，掷没的点本局不显示、不可用。 */
    private final Map<String, Double> extractProbabilities;
    private final int invulnerableSeconds;
    private final MidJoin midJoin;
    private final DeathRejoin deathRejoin;
    private final TeamSettings team;
    private final MultiOpen multiOpen;
    private final InventoryRules inventory;
    private final SpawnerSettings spawner;
    /** 人机填充规则（B14-B；未配置时为 {@link #NO_BOTS}）。 */
    private final BotFill botFill;
    private final Hooks hooks;
    private final long accessMin;
    private final long accessMax;
    /**
     * 战局内禁用权限的战局级覆盖（B3，§5 第 6/15 条）。
     *
     * <p>三态：未覆盖的位跟随 {@link com.deltanexus.system.match.core.MatchGlobalConfig#permissions()}
     * 的全局默认；本战局可以逐位强制允许/禁止。</p>
     */
    private final MatchPermissions.Override permissions;
    /**
     * 出生点分配策略（B4，§5 第 13/24 条）：顺序 / 随机 / 同队共用一处。
     *
     * <p>缺省 {@link SpawnStrategy#DEFAULT}（随机）——老配置没有 {@code spawn_strategy} 键时
     * 语义必须与升级前一致，换策略必须显式配置。</p>
     */
    private final SpawnStrategy spawnStrategy;

    private RaidDefinition(String id,
                           String displayNameKey,
                           boolean enabled,
                           String dimension,
                           int minPlayers,
                           int maxPlayers,
                           int teamSize,
                           long durationSeconds,
                           SpawnPoint primarySpawn,
                           List<SpawnPoint> spawns,
                           List<String> extractPoints,
                           Map<String, List<String>> teamExtractPoints,
                           Map<String, Double> extractProbabilities,
                           int invulnerableSeconds,
                           MidJoin midJoin,
                           DeathRejoin deathRejoin,
                           TeamSettings team,
                           MultiOpen multiOpen,
                           InventoryRules inventory,
                           SpawnerSettings spawner,
                           BotFill botFill,
                           Hooks hooks,
                           long accessMin,
                           long accessMax,
                           MatchPermissions.Override permissions,
                           SpawnStrategy spawnStrategy,
                           Bounds bounds) {
        super(id, displayNameKey, MatchType.RAID, enabled, dimension,
                minPlayers, maxPlayers, teamSize, durationSeconds,
                primarySpawn.x(), primarySpawn.y(), primarySpawn.z(),
                primarySpawn.yaw(), primarySpawn.pitch(), bounds);
        this.spawns = spawns;
        this.extractPoints = extractPoints;
        this.teamExtractPoints = teamExtractPoints == null ? Map.of() : teamExtractPoints;
        this.teamAllowedExtractPoints = buildTeamAllowed(extractPoints, this.teamExtractPoints);
        this.extractProbabilities = extractProbabilities == null ? Map.of() : Map.copyOf(extractProbabilities);
        this.invulnerableSeconds = invulnerableSeconds;
        this.midJoin = midJoin;
        this.deathRejoin = deathRejoin;
        this.team = team;
        this.multiOpen = multiOpen;
        this.inventory = inventory;
        this.spawner = spawner;
        this.botFill = botFill == null ? NO_BOTS : botFill;
        this.hooks = hooks;
        this.accessMin = accessMin;
        this.accessMax = accessMax;
        this.permissions = permissions == null ? MatchPermissions.Override.EMPTY : permissions;
        this.spawnStrategy = spawnStrategy == null ? SpawnStrategy.DEFAULT : spawnStrategy;
    }

    // ------------------------------------------------------------------
    // 解析
    // ------------------------------------------------------------------

    /**
     * 从 JSON 解析战局定义（id 缺失时返回 null；文件装载请用带文件名回退的重载）。
     *
     * @param json 定义 JSON（可为 null）
     * @return 解析结果；json 为 null / 无 id / 字段缺陷无法构造时返回 null（不抛异常）
     */
    public static RaidDefinition fromJson(JsonObject json) {
        return fromJson(json, null);
    }

    /**
     * 从 JSON 解析战局定义，缺 id 时用文件名（去 {@code .json}）兜底。
     *
     * @param json       定义 JSON（可为 null）
     * @param fallbackId 文件名回退 id（可为 null/空白）
     * @return 解析结果；无法构造时返回 null（不抛异常，只记日志）
     */
    public static RaidDefinition fromJson(JsonObject json, String fallbackId) {
        if (json == null) {
            return null;
        }
        try {
            String rawId = strOr(json, "id", null);
            String id = rawId != null ? rawId : fallbackId;
            if (id == null || id.trim().isEmpty()) {
                DeltaNexus.LOGGER.warn("[DN] 摸金战局定义缺少 id 且没有文件名兜底，已跳过");
                return null;
            }
            id = id.trim();

            String typeId = strOr(json, "type", MatchType.RAID.id());
            MatchType type = MatchType.byId(typeId);
            if (type != MatchType.RAID) {
                DeltaNexus.LOGGER.warn("[DN] 摸金战局定义 {} 的 type={} 不是 raid，已跳过", id, typeId);
                return null;
            }

            // ---- 组队（其余人数上限由它派生） ----
            JsonObject teamJson = objOr(json, "team");
            int minTeams = clampInt(intOr(teamJson, "min_teams", 1), 1, 1024);
            int maxTeams = clampInt(intOr(teamJson, "max_teams", 4), 1, 1024);
            if (maxTeams < minTeams) {
                maxTeams = minTeams;
            }
            int minSize = clampInt(intOr(teamJson, "min_size", 1), 1, 1024);
            int maxSize = clampInt(intOr(teamJson, "max_size", 4), 1, 1024);
            if (maxSize < minSize) {
                maxSize = minSize;
            }
            int queueMinWaitSeconds = clampInt(intOr(teamJson, "queue_min_wait_seconds", 30), 0, 86_400);
            TeamSettings team = new TeamSettings(minTeams, maxTeams, minSize, maxSize, queueMinWaitSeconds);

            int minPlayers = clampInt(minTeams * minSize, 1, 1024);
            int maxPlayers = clampInt(maxTeams * maxSize, 1, 1024);
            if (maxPlayers < minPlayers) {
                maxPlayers = minPlayers;
            }

            // ---- 出生点 ----
            List<SpawnPoint> spawns = parseSpawns(json);
            SpawnPoint primary = spawns.get(0);

            long durationSeconds = clampLong(longOr(json, "duration_seconds", DEFAULT_DURATION_SECONDS), 1L, Integer.MAX_VALUE);
            int invulnerableSeconds = clampInt(intOr(json, "invulnerable_seconds", 0), 0, 86_400);

            // ---- 子对象 ----
            JsonObject midJoinJson = objOr(json, "mid_join");
            MidJoin midJoin = new MidJoin(boolOr(midJoinJson, "enabled", true),
                    clampInt(intOr(midJoinJson, "deadline_second", 300), 0, Integer.MAX_VALUE));

            JsonObject deathRejoinJson = objOr(json, "death_rejoin");
            DeathRejoin deathRejoin = new DeathRejoin(boolOr(deathRejoinJson, "enabled", false),
                    clampInt(intOr(deathRejoinJson, "max_times", 0), 0, 1024));

            JsonObject multiOpenJson = objOr(json, "multi_open");
            MultiOpen multiOpen = new MultiOpen(boolOr(multiOpenJson, "enabled", false),
                    clampInt(intOr(multiOpenJson, "max_concurrent", 1), 1, 1024));

            JsonObject inventoryJson = objOr(json, "inventory");
            InventoryRules inventory = new InventoryRules(
                    boolOr(inventoryJson, "snapshot_on_join", true),
                    boolOr(inventoryJson, "keep_on_death", false),
                    boolOr(inventoryJson, "loot_to_warehouse", true));

            // ---- 刷兵（W12：刷兵是战局子系统，缺省全关） ----
            SpawnerSettings spawner = parseSpawner(json);

            // ---- 人机填充（B14-B：缺省全关，且需要装 Delta Force Skills 才会真的生效） ----
            BotFill botFill = parseBotFill(json);

            // ---- 指令钩子 ----
            JsonObject hooksJson = objOr(json, "hooks");
            Hooks hooks = new Hooks(
                    stringList(hooksJson, "on_join"),
                    stringList(hooksJson, "on_start"),
                    stringList(hooksJson, "on_extract"),
                    stringList(hooksJson, "on_death"),
                    stringList(hooksJson, "on_end"));

            // ---- 准入价值 ----
            JsonObject accessJson = objOr(json, "access_value");
            long accessMin = Math.max(0L, longOr(accessJson, "min", 0L));
            long accessMax = longOr(accessJson, "max", Long.MAX_VALUE);
            if (accessMax < 0L) {
                accessMax = Long.MAX_VALUE;
            }
            if (accessMax < accessMin) {
                accessMax = Long.MAX_VALUE;
            }

            // ---- 队伍专属撤离点（D4：全局 extract_points 之外，按 teamId 追加可用点） ----
            Map<String, List<String>> teamExtractPoints = parseTeamExtractPoints(json);
            Map<String, Double> extractProbabilities = parseExtractProbabilities(json);

            return new RaidDefinition(
                    id,
                    strOr(json, "display_name", null),
                    boolOr(json, "enabled", true),
                    strOr(json, "dimension", "minecraft:overworld"),
                    minPlayers,
                    maxPlayers,
                    maxSize,
                    durationSeconds,
                    primary,
                    spawns,
                    stringList(json, "extract_points"),
                    teamExtractPoints,
                    extractProbabilities,
                    invulnerableSeconds,
                    midJoin,
                    deathRejoin,
                    team,
                    multiOpen,
                    inventory,
                    spawner,
                    botFill,
                    hooks,
                    accessMin,
                    accessMax,
                    MatchPermissions.overrideFromJson(objOr(json, MatchPermissions.JSON_KEY)),
                    SpawnStrategy.byIdOrDflt(strOr(json, "spawn_strategy", null)),
                    Bounds.fromJson(json));
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 摸金战局定义解析失败，已跳过：{}", e.toString());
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
    public static RaidDefinition factoryDefault(String id, boolean enabled) {
        return fromJson(defaultJson(id, enabled), id);
    }

    /**
     * 生成 §2.3 形状的默认 JSON（所有字段齐全，便于管理员编辑）。
     *
     * @param id      战局 id
     * @param enabled 是否启用
     * @return 默认 JSON
     */
    /**
     * 默认展示名：示例 id 用固定中文名，其它 id 直接用 id 作字面量（管理员随后可改）。
     *
     * @param safeId     已 trim 的 id
     * @param exampleName 示例 id 的展示名
     * @return 非空字面量
     */
    private static String defaultDisplayName(String safeId, String exampleName) {
        if (safeId == null || safeId.isEmpty()) {
            return "未命名战局";
        }
        return "example".equals(safeId) ? exampleName : safeId;
    }

    public static JsonObject defaultJson(String id, boolean enabled) {
        String safeId = id == null ? "" : id.trim();
        JsonObject json = new JsonObject();
        json.addProperty("id", safeId);
        // W13（反馈 #13）：display_name 写用户可读的字面量，不再用翻译键。
        // 旧配置里的 match.* 键由 MatchNames 回退为 id，保证升级不显示原始键。
        json.addProperty("display_name", defaultDisplayName(safeId, "示例战局"));
        json.addProperty("enabled", enabled);
        json.addProperty("dimension", "minecraft:overworld");

        JsonArray spawns = new JsonArray();
        JsonObject spawn = new JsonObject();
        spawn.addProperty("x", DEFAULT_SPAWN.x());
        spawn.addProperty("y", DEFAULT_SPAWN.y());
        spawn.addProperty("z", DEFAULT_SPAWN.z());
        spawn.addProperty("yaw", DEFAULT_SPAWN.yaw());
        spawn.addProperty("weight", 1);
        spawns.add(spawn);
        json.add("spawns", spawns);
        // B4（§5 第 13/24 条）：出生点分配策略。写出来是为了让管理员在文件里直接看见当前值，
        // 26 期起默认 team（同队共用一处，队与队之间随机）；老配置没有该键时仍按随机解析。
        json.addProperty("spawn_strategy", SpawnStrategy.TEAM.id());

        json.add("extract_points", new JsonArray());
        // 26 期：撤离点出现概率（点 id -> 0..1），缺省空对象 = 所有配置的撤离点必出。
        json.add("extract_probabilities", new JsonObject());
        // D4：队伍专属撤离点（缺省空对象 = 所有队伍都只用上面的全局撤离点）
        json.add("team_extract_points", new JsonObject());
        json.addProperty("duration_seconds", DEFAULT_DURATION_SECONDS);
        json.addProperty("invulnerable_seconds", 0);

        // W12 刷兵（默认全关；需要时把 spawner_enabled 改 true 并填 spawner_groups）
        json.addProperty("spawner_enabled", false);
        json.addProperty("spawner_world", "");
        json.addProperty("spawner_start_seconds", 0);
        json.addProperty("spawner_interval_seconds", 0);
        json.add("spawner_groups", new JsonArray());
        json.addProperty("spawner_max_alive", 0);

        // B14-B 人机填充（默认全关；需要时把 bot_fill_enabled 改 true 并填 bot_pool）
        json.addProperty("bot_fill_enabled", false);
        json.add("bot_pool", new JsonArray());

        JsonObject midJoin = new JsonObject();
        midJoin.addProperty("enabled", true);
        midJoin.addProperty("deadline_second", 300);
        json.add("mid_join", midJoin);

        JsonObject deathRejoin = new JsonObject();
        deathRejoin.addProperty("enabled", false);
        deathRejoin.addProperty("max_times", 0);
        json.add("death_rejoin", deathRejoin);

        JsonObject access = new JsonObject();
        access.addProperty("min", 0L);
        access.addProperty("max", Long.MAX_VALUE);
        json.add("access_value", access);

        JsonObject team = new JsonObject();
        team.addProperty("min_teams", 1);
        team.addProperty("max_teams", 4);
        team.addProperty("min_size", 1);
        team.addProperty("max_size", 4);
        team.addProperty("queue_min_wait_seconds", 30);
        json.add("team", team);

        JsonObject multiOpen = new JsonObject();
        multiOpen.addProperty("enabled", false);
        multiOpen.addProperty("max_concurrent", 1);
        json.add("multi_open", multiOpen);

        JsonObject inventory = new JsonObject();
        inventory.addProperty("snapshot_on_join", true);
        inventory.addProperty("keep_on_death", false);
        inventory.addProperty("loot_to_warehouse", true);
        json.add("inventory", inventory);

        JsonObject hooks = new JsonObject();
        hooks.add("on_join", new JsonArray());
        hooks.add("on_start", new JsonArray());
        hooks.add("on_extract", new JsonArray());
        hooks.add("on_death", new JsonArray());
        hooks.add("on_end", new JsonArray());
        json.add("hooks", hooks);
        return json;
    }

    /** @return §2.3 形状的完整 JSON（供管理命令写回 / 测试往返断言）。 */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("id", id());
        json.addProperty("display_name", displayNameKey());
        json.addProperty("enabled", enabled());
        json.addProperty("dimension", dimension());
        // B13-C：战局物理范围（源世界里那块已建好的地）。没配就不写这个键，
        // 管理员用 /dn raid bounds <id> pos1|pos2 选完才会出现。
        if (bounds() != null) {
            json.add("bounds", bounds().toJson());
        }

        JsonArray spawnArray = new JsonArray();
        for (SpawnPoint point : spawns) {
            JsonObject spawn = new JsonObject();
            spawn.addProperty("x", point.x());
            spawn.addProperty("y", point.y());
            spawn.addProperty("z", point.z());
            spawn.addProperty("yaw", point.yaw());
            spawn.addProperty("pitch", point.pitch());
            spawn.addProperty("weight", point.weight());
            spawnArray.add(spawn);
        }
        json.add("spawns", spawnArray);
        // B4：出生点策略恒写出（缺省 random），管理员在文件里能直接看到当前策略。
        json.addProperty("spawn_strategy", spawnStrategy.id());

        JsonArray extractArray = new JsonArray();
        for (String point : extractPoints) {
            extractArray.add(point);
        }
        json.add("extract_points", extractArray);

        // D4：队伍专属撤离点，形状 { "team-1": ["extract_a","extract_b"] }（保序写出）
        JsonObject teamExtractJson = new JsonObject();
        for (Map.Entry<String, List<String>> entry : teamExtractPoints.entrySet()) {
            teamExtractJson.add(entry.getKey(), toArray(entry.getValue()));
        }
        json.add("team_extract_points", teamExtractJson);

        // 26 期：撤离点出现概率（恒写出，空表也写，方便管理员在文件里看见这个字段）
        JsonObject extractProbJson = new JsonObject();
        for (Map.Entry<String, Double> entry : extractProbabilities.entrySet()) {
            extractProbJson.addProperty(entry.getKey(), entry.getValue());
        }
        json.add("extract_probabilities", extractProbJson);

        json.addProperty("duration_seconds", durationSeconds());
        json.addProperty("invulnerable_seconds", invulnerableSeconds);

        json.addProperty("spawner_enabled", spawner.enabled());
        json.addProperty("spawner_world", spawner.world());
        json.addProperty("spawner_start_seconds", spawner.startSeconds());
        json.addProperty("spawner_interval_seconds", spawner.intervalSeconds());
        json.add("spawner_groups", toArray(spawner.groups()));
        json.addProperty("spawner_max_alive", spawner.maxAlive());

        // B14-B：人机填充（恒写出两个键，管理员在文件里能直接看到当前状态）
        json.addProperty("bot_fill_enabled", botFill.enabled());
        json.add("bot_pool", toArray(botFill.pool()));

        JsonObject midJoinJson = new JsonObject();
        midJoinJson.addProperty("enabled", midJoin.enabled());
        midJoinJson.addProperty("deadline_second", midJoin.deadlineSecond());
        json.add("mid_join", midJoinJson);

        JsonObject deathRejoinJson = new JsonObject();
        deathRejoinJson.addProperty("enabled", deathRejoin.enabled());
        deathRejoinJson.addProperty("max_times", deathRejoin.maxTimes());
        json.add("death_rejoin", deathRejoinJson);

        JsonObject access = new JsonObject();
        access.addProperty("min", accessMin);
        access.addProperty("max", accessMax);
        json.add("access_value", access);

        JsonObject teamJson = new JsonObject();
        teamJson.addProperty("min_teams", team.minTeams());
        teamJson.addProperty("max_teams", team.maxTeams());
        teamJson.addProperty("min_size", team.minSize());
        teamJson.addProperty("max_size", team.maxSize());
        teamJson.addProperty("queue_min_wait_seconds", team.queueMinWaitSeconds());
        json.add("team", teamJson);

        JsonObject multiOpenJson = new JsonObject();
        multiOpenJson.addProperty("enabled", multiOpen.enabled());
        multiOpenJson.addProperty("max_concurrent", multiOpen.maxConcurrent());
        json.add("multi_open", multiOpenJson);

        JsonObject inventoryJson = new JsonObject();
        inventoryJson.addProperty("snapshot_on_join", inventory.snapshotOnJoin());
        inventoryJson.addProperty("keep_on_death", inventory.keepOnDeath());
        inventoryJson.addProperty("loot_to_warehouse", inventory.lootToWarehouse());
        json.add("inventory", inventoryJson);

        JsonObject hooksJson = new JsonObject();
        hooksJson.add("on_join", toArray(hooks.onJoin()));
        hooksJson.add("on_start", toArray(hooks.onStart()));
        hooksJson.add("on_extract", toArray(hooks.onExtract()));
        hooksJson.add("on_death", toArray(hooks.onDeath()));
        hooksJson.add("on_end", toArray(hooks.onEnd()));
        json.add("hooks", hooksJson);

        // B3（§5 第 6/15 条）：战局级覆盖只写已覆盖的键，未覆盖的不写（这样全局改动才能传下来）
        JsonObject permissionsJson = MatchPermissions.overrideToJson(permissions);
        if (!permissions.isEmpty()) {
            json.add(MatchPermissions.JSON_KEY, permissionsJson);
        }
        return json;
    }

    // ------------------------------------------------------------------
    // Getter
    // ------------------------------------------------------------------

    /** @return 全部出生点（至少 1 个，不可变）。 */
    public List<SpawnPoint> spawns() {
        return spawns;
    }

    /** @return 撤离点 id 引用列表（不可变，可为空）。 */
    public List<String> extractPoints() {
        return extractPoints;
    }

    /**
     * @return 队伍专属撤离点表（{@code team_extract_points}；键为归一化小写 teamId，值为该队追加的点 id，
     *         均保序且不可变；未配置时为空表）
     */
    public Map<String, List<String>> teamExtractPoints() {
        return teamExtractPoints;
    }

    /** @return 撤离点出现概率表（点 id -> 0..1；缺省 1.0，不可变）。 */
    public Map<String, Double> extractProbabilities() {
        return extractProbabilities;
    }

    /** @return 指定撤离点本局出现概率；未配置时 1.0（必出）。 */
    public double extractProbability(String pointId) {
        Double probability = pointId == null ? null : extractProbabilities.get(pointId);
        return probability == null ? 1.0D : probability;
    }

    /**
     * 该队伍在战局内实际可用的撤离点集合（D4）。
     *
     * <p>语义：{@code extract_points} 是全局点，所有队伍都能用；{@code team_extract_points} 只给指定队伍
     * <b>追加</b>专属点。因此结果是「全局 ∪ 该队专属」，先去全局（按配置顺序）、再队伍专属（按配置顺序），
     * 重复 id 只保留第一次出现的位置。</p>
     *
     * <p>回归约定：{@code team_extract_points} 未配置（或该队没配）时返回值与 {@link #extractPoints()}
     * 内容完全一致，旧战局行为零变化。</p>
     *
     * <p><b>性能</b>：结果在构造期按队伍预计算（{@link #teamAllowedExtractPoints}），同一 teamId
     * 多次调用返回<b>同一实例</b>；调用方不得修改返回的列表。该方法原本每次调用都新建
     * {@code ArrayList + HashSet + List.copyOf}，而它在 tick 里按玩家、按帧被反复调用。</p>
     *
     * @param teamId 玩家所在队伍 id（可为 null/空白；不做 trim 以外的额外校验，大小写不敏感）
     * @return 可用撤离点 id（不可变；队伍未配置时直接返回全局列表）
     */
    public List<String> allowedExtractPoints(String teamId) {
        String key = normalizeTeamId(teamId);
        if (key == null) {
            return extractPoints;
        }
        List<String> cached = teamAllowedExtractPoints.get(key);
        return cached == null ? extractPoints : cached;
    }

    /**
     * 构造期按队伍预计算「全局 ∪ 该队专属」的去重合并列表。
     *
     * @param global    全局撤离点（按配置顺序）
     * @param teamExtra 队伍专属撤离点（键为归一化 teamId）
     * @return 归一化 teamId → 不可变合并列表；无队伍专属点时为空表
     */
    private static Map<String, List<String>> buildTeamAllowed(List<String> global,
                                                              Map<String, List<String>> teamExtra) {
        if (teamExtra == null || teamExtra.isEmpty()) {
            return Map.of();
        }
        Map<String, List<String>> out = new HashMap<>(teamExtra.size() * 2);
        for (Map.Entry<String, List<String>> entry : teamExtra.entrySet()) {
            List<String> extra = entry.getValue();
            if (extra == null || extra.isEmpty()) {
                continue;
            }
            List<String> merged = new ArrayList<>(global.size() + extra.size());
            Set<String> seen = new HashSet<>();
            for (String point : global) {
                if (seen.add(point)) {
                    merged.add(point);
                }
            }
            for (String point : extra) {
                if (seen.add(point)) {
                    merged.add(point);
                }
            }
            out.put(entry.getKey(), List.copyOf(merged));
        }
        return Map.copyOf(out);
    }

    /** @return 开局无敌秒数。 */
    public int invulnerableSeconds() {
        return invulnerableSeconds;
    }

    /** @return 中途加入规则。 */
    public MidJoin midJoin() {
        return midJoin;
    }

    /** @return 死亡重入规则。 */
    public DeathRejoin deathRejoin() {
        return deathRejoin;
    }

    /** @return 组队规则。 */
    public TeamSettings team() {
        return team;
    }

    /** @return 多开限制。 */
    public MultiOpen multiOpen() {
        return multiOpen;
    }

    /** @return 带入带出规则。 */
    public InventoryRules inventory() {
        return inventory;
    }

    /** @return 指令钩子模板。 */
    public Hooks hooks() {
        return hooks;
    }

    /** @return 刷兵规则（W12；未配置时为 {@link #NO_SPAWNER}）。 */
    public SpawnerSettings spawner() {
        return spawner;
    }

    /** @return 本战局是否会在战局期间刷兵（{@code spawner_enabled} 且至少一个点位组）。 */
    public boolean spawnerActive() {
        return spawner.active();
    }

    /** @return 人机填充规则（B14-B；未配置时为 {@link #NO_BOTS}）。 */
    public BotFill botFill() {
        return botFill;
    }

    /** @return 本战局是否会在开局时实际填充人机（{@code bot_fill_enabled} 且池子非空）。 */
    public boolean botFillActive() {
        return botFill.active();
    }

    /**
     * @return 出生点分配策略（B4，§5 第 13/24 条；缺省 {@link SpawnStrategy#RANDOM}，
     *         即老配置没有 {@code spawn_strategy} 键时的加权随机行为）
     */
    public SpawnStrategy spawnStrategy() {
        return spawnStrategy;
    }

    /**
     * @return 战局内禁用权限的战局级覆盖（B3，§5 第 6/15 条；未配置时为
     *         {@link MatchPermissions.Override#EMPTY}，即全部跟随 {@code match/global.json} 的全局默认）
     */
    public MatchPermissions.Override permissions() {
        return permissions;
    }

    /**
     * 本战局内是否允许某一类功能：战局覆盖优先，其次全局默认，最后出厂默认。
     *
     * @param index {@link MatchPermissions} 的类型下标
     * @return 允许返回 true
     */
    public boolean permitsInMatch(int index) {
        return MatchPermissions.allows(
                com.deltanexus.system.match.core.MatchGlobalConfig.get().permissions(),
                permissions, index);
    }

    // ------------------------------------------------------------------
    // W2 准入价值（覆写基类语义：MatchDefinition 本身不计分，故声明为 Raid 新增公开方法）
    // ------------------------------------------------------------------

    /** @return 准入价值下限（{@code access_value.min}，缺省 0）。 */
    public long minValue() {
        return accessMin;
    }

    /** @return 准入价值上限（{@code access_value.max}，缺省 {@link Long#MAX_VALUE}）。 */
    public long maxValue() {
        return accessMax;
    }

    // ------------------------------------------------------------------
    // 内部解析工具（全部容错，异常回默认值）
    // ------------------------------------------------------------------

    private static List<SpawnPoint> parseSpawns(JsonObject json) {
        List<SpawnPoint> points = new ArrayList<>();
        JsonElement element = json.get("spawns");
        if (element != null && element.isJsonArray()) {
            for (JsonElement item : element.getAsJsonArray()) {
                if (item == null || !item.isJsonObject()) {
                    continue;
                }
                JsonObject spawn = item.getAsJsonObject();
                points.add(new SpawnPoint(
                        doubleOr(spawn, "x", 0.5D),
                        doubleOr(spawn, "y", 64.0D),
                        doubleOr(spawn, "z", 0.5D),
                        floatOr(spawn, "yaw", 0.0F),
                        floatOr(spawn, "pitch", 0.0F),
                        intOr(spawn, "weight", 1)));
            }
        }
        if (points.isEmpty()) {
            points.add(DEFAULT_SPAWN);
        }
        return List.copyOf(points);
    }

    /**
     * 解析 W12 刷兵字段（全部可选，缺省即关闭）。
     *
     * <p>秒数字段钳制在 0..{@value #SPAWNER_MAX_SECONDS}（7 天）之间，避免病态配置。</p>
     */
    private static SpawnerSettings parseSpawner(JsonObject json) {
        return new SpawnerSettings(
                boolOr(json, "spawner_enabled", false),
                strOr(json, "spawner_world", ""),
                clampInt(intOr(json, "spawner_start_seconds", 0), 0, SPAWNER_MAX_SECONDS),
                clampInt(intOr(json, "spawner_interval_seconds", 0), 0, SPAWNER_MAX_SECONDS),
                stringList(json, "spawner_groups"),
                Math.max(0, intOr(json, "spawner_max_alive", 0)));
    }

    /**
     * 解析 B14-B 人机填充字段（{@code bot_fill_enabled} + {@code bot_pool}）。
     *
     * <p>全程容错：{@code bot_pool} 缺失/不是数组/元素不是字符串一律跳过；去重保序，
     * 上限 {@value #MAX_BOT_POOL}。预设 id 在这里<b>不校验存在性</b>——预设库是运行期热更的，
     * 校验留给 {@code BotPresetConfig.resolvePool}（它会在开局时把失效 id 剔掉并记一行日志）。</p>
     *
     * @param json 战局定义 JSON（可为 null）
     * @return 人机填充规则；未配置时返回 {@link #NO_BOTS}
     */
    private static BotFill parseBotFill(JsonObject json) {
        if (json == null) {
            return NO_BOTS;
        }
        boolean enabled = boolOr(json, "bot_fill_enabled", false);
        List<String> pool = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        JsonElement element = json.get("bot_pool");
        if (element != null && element.isJsonArray()) {
            for (JsonElement item : element.getAsJsonArray()) {
                if (pool.size() >= MAX_BOT_POOL) {
                    break;
                }
                if (item == null || !item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                    continue;
                }
                String id = item.getAsString().trim();
                if (id.isEmpty() || !seen.add(id.toLowerCase(java.util.Locale.ROOT))) {
                    continue;
                }
                pool.add(id);
            }
        }
        return new BotFill(enabled, pool);
    }

    /**
     * 解析 {@code extract_probabilities}（26 期）：点 id -> 0..1 出现概率，缺省 1.0（必出）。
     * 非法值（非数字 / 空白键 / NaN）跳过；概率夹到 [0,1]。绝不抛出。
     */
    private static Map<String, Double> parseExtractProbabilities(JsonObject json) {
        if (json == null) {
            return Map.of();
        }
        try {
            JsonElement element = json.get("extract_probabilities");
            if (element == null || !element.isJsonObject()) {
                return Map.of();
            }
            Map<String, Double> parsed = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                String pointId = entry.getKey() == null ? null : entry.getKey().trim();
                if (pointId == null || pointId.isEmpty()) {
                    continue;
                }
                JsonElement value = entry.getValue();
                if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
                    continue;
                }
                double probability = value.getAsDouble();
                if (Double.isNaN(probability)) {
                    continue;
                }
                parsed.put(pointId, Math.max(0.0D, Math.min(1.0D, probability)));
            }
            return Map.copyOf(parsed);
        } catch (RuntimeException e) {
            return Map.of();
        }
    }

    /**
     * 解析 {@code team_extract_points}（D4）。
     *
     * <p>结构：JSON 对象，键为 teamId、值为撤离点 id 字符串数组。全程容错——字段缺失、不是对象、
     * 成员值不是数组、数组里混入非字符串/空白，一律跳过；任何异常都兜底空表，绝不抛出。</p>
     *
     * <p>归一化：teamId 走 {@link MatchTeam#normalizeId(String)}（trim + 小写，与运行时队伍 id 同口径），
     * 空白键丢弃；点 id 去首尾空白、丢弃空串、同一队内去重保序。上限：
     * 队伍数 {@value #MAX_TEAM_EXTRACT_TEAMS}、单队点数 {@value #MAX_TEAM_EXTRACT_POINTS}。</p>
     *
     * @param json 战局定义 JSON（可为 null）
     * @return 不可变保序映射；未配置/全部非法时为空表
     */
    private static Map<String, List<String>> parseTeamExtractPoints(JsonObject json) {
        if (json == null) {
            return Map.of();
        }
        try {
            JsonElement element = json.get("team_extract_points");
            if (element == null || !element.isJsonObject()) {
                return Map.of();
            }
            Map<String, List<String>> parsed = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                if (parsed.size() >= MAX_TEAM_EXTRACT_TEAMS) {
                    break;
                }
                String teamId = normalizeTeamId(entry.getKey());
                if (teamId == null) {
                    continue;
                }
                JsonElement value = entry.getValue();
                if (value == null || !value.isJsonArray()) {
                    continue;
                }
                List<String> points = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                for (JsonElement item : value.getAsJsonArray()) {
                    if (points.size() >= MAX_TEAM_EXTRACT_POINTS) {
                        break;
                    }
                    if (item == null || !item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                        continue;
                    }
                    String pointId = item.getAsString();
                    if (pointId == null) {
                        continue;
                    }
                    pointId = pointId.trim();
                    if (pointId.isEmpty() || !seen.add(pointId)) {
                        continue;
                    }
                    points.add(pointId);
                }
                if (points.isEmpty()) {
                    continue;
                }
                // 归一化后同名的键（如 "team-1" 与 "Team-1"）合并去重，仍守单队上限
                List<String> previous = parsed.get(teamId);
                if (previous != null) {
                    List<String> merged = new ArrayList<>(previous);
                    for (String point : points) {
                        if (merged.size() >= MAX_TEAM_EXTRACT_POINTS) {
                            break;
                        }
                        if (!merged.contains(point)) {
                            merged.add(point);
                        }
                    }
                    points = merged;
                }
                parsed.put(teamId, List.copyOf(points));
            }
            return parsed.isEmpty() ? Map.of() : Collections.unmodifiableMap(parsed);
        } catch (RuntimeException ignored) {
            // 结构非法按未配置处理
            return Map.of();
        }
    }

    /** @return 归一化 teamId（trim + 小写，复用运行时口径）；null/空白返回 null */
    private static String normalizeTeamId(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return MatchTeam.normalizeId(raw);
        } catch (RuntimeException ignored) {
            // 空白 id：按未分队处理
            return null;
        }
    }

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
}
