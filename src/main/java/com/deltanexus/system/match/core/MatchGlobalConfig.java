package com.deltanexus.system.match.core;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 摸金模块全局规则（0.6.0Beta W2-A），对应方案文档 §2.4
 * {@code config/deltanexus/match/global.json}。
 *
 * <p>由四组规则组成：战局（{@link Raid}）、死亡盒（{@link DeathBox}）、
 * 战局世界（{@link World}，动态维度开关）、战局内禁用权限（{@link MatchPermissions.Global}，B3）。
 * （B13-A 删爆破后 {@code bomb} 组整体移除，旧 {@code global.json} 里的 {@code "bomb"} 段
 * 会被静默忽略、下次写盘时消失。）
 * 与 W1 的 {@code GlobalLoreConfig} 同构：单例 + 懒加载 + 失败回落默认值 + 写盘前自动建目录。</p>
 *
 * <p><b>容错</b>：任何字段缺失/类型不符都取默认值并继续；配置文件损坏时整份回落默认值，
 * 只记 warn 不抛异常（服务器必须能启动）。</p>
 *
 * <p><b>线程模型</b>：所有配置值以不可变 record 保存，{@link #get()} 返回的是不可变快照，
 * 可安全跨线程读取；重载整体替换快照。</p>
 */
public final class MatchGlobalConfig {

    /** 默认配置文件名（相对 {@code config/deltanexus/match/}）。 */
    public static final String FILE_NAME = "global.json";

    private static final Raid DEFAULT_RAID = new Raid(false, true, 1);
    private static final DeathBox DEFAULT_DEATH_BOX =
            new DeathBox(true, "minecraft:chest", "all", false, 0, 0, true, "drop");
    private static final World DEFAULT_WORLD = new World(true, "deltanexus:matches", 1024, 4096, true);
    private static final Party DEFAULT_PARTY = new Party(8, true);
    private static final MatchPermissions.Global DEFAULT_PERMISSIONS = MatchPermissions.Global.defaults();

    private static volatile MatchGlobalConfig instance;

    private final Raid raid;
    private final DeathBox deathBox;
    private final World world;
    private final Party party;
    private final MatchPermissions.Global permissions;
    private final Path source;

    private MatchGlobalConfig(Raid raid, DeathBox deathBox, World world, Party party,
                              MatchPermissions.Global permissions, Path source) {
        this.raid = raid == null ? DEFAULT_RAID : raid;
        this.deathBox = deathBox == null ? DEFAULT_DEATH_BOX : deathBox;
        this.world = world == null ? DEFAULT_WORLD : world;
        this.party = party == null ? DEFAULT_PARTY : party;
        this.permissions = permissions == null ? DEFAULT_PERMISSIONS : permissions;
        this.source = source;
    }

    // ------------------------------------------------------------------
    // 嵌套规则（与 §2.4 JSON 子对象一一对应）
    // ------------------------------------------------------------------

    /**
     * 摸金全局规则。
     *
     * @param allowManualLeave           RUNNING 中是否允许玩家手动离开
     * @param resetSkillsOnStart         每局开始是否重置技能冷却
     * @param maxConcurrentInstances     同一定义允许同时运行的实例数（0 表示不限制）
     */
    public record Raid(boolean allowManualLeave, boolean resetSkillsOnStart, int maxConcurrentInstances) {
    }

    /**
     * 死亡盒规则（§2.6，供 W2-C 落地；W2-A 只负责读写配置，不生成方块）。
     *
     * @param enabled          是否启用死亡盒
     * @param block            容器方块 id（如 {@code minecraft:chest}）
     * @param contents         装填内容：{@code all} / {@code hotbar} / {@code none}
     * @param ownerOnly        是否仅死者本人可开
     * @param ownerOnlySeconds owner_only 保护的秒数（0 表示永久，直到被清空/消失）
     * @param despawnSeconds   自动消失秒数（0 表示永不消失）
     * @param markerGlow       是否给死亡盒发光标记
     * @param fallback         落位失败时的兜底：{@code drop} / {@code keep}
     */
    public record DeathBox(boolean enabled,
                           String block,
                           String contents,
                           boolean ownerOnly,
                           int ownerOnlySeconds,
                           int despawnSeconds,
                           boolean markerGlow,
                           String fallback) {
    }

    /**
     * 战局世界规则（B13-B/C 重写，用户 m18615「InfiniVerse移除依赖，多实例方式改成这样，
     * 管理员还需要配置战局的范围，开启多实例后，尝试把战局放到一个全空维度当中去拜访，
     * 战局与战局之间至少将1024个距离」）。
     *
     * <p><b>B13-B 起不再依赖 InfiniVerse</b>：空维度由本模组自己的数据包提供
     * （{@code data/deltanexus/dimension/matches.json} + {@code data/deltanexus/dimension_type/match_void.json}），
     * 服务端启动时 {@code MinecraftServer#createLevels} 会遍历 {@code Registries.LEVEL_STEM}
     * 把它一并创建出来——这是原版 datapack 机制，不需要任何第三方库。</p>
     *
     * <p><b>多实例怎么摆</b>：每个战局在空维度里占一块矩形「格子」，格子大小 = 该战局的
     * {@link MatchDefinition.Bounds} 尺寸（各局可以不同），格子与格子之间至少留
     * {@code minSpacing} 格空地（默认 1024，用户 m18653 拍板「边界之间至少留 1024 格空地」）。
     * 分配算法见 {@code VoidMatchWorldProvider}。</p>
     *
     * @param multiInstance     是否开启多实例（把战局复制到空维度）；false = 所有战局共用源世界里那块地
     * @param voidDimension     空维度 id（必须与模组自带 datapack 里的 {@code data/<ns>/dimension/<path>.json} 对上）
     * @param minSpacing        两个格子<b>边界之间</b>至少留多少格空地（夹 0–65536，默认 1024）
     * @param blocksPerTick     复制时每 tick 最多处理多少方块（夹 64–262144，默认 4096；越小越不卡但准备越久）
     * @param clearOnRelease    战局结束后是否把该格子清空（false 表示保留，下一局若尺寸相同可直接覆盖省时间）
     */
    public record World(boolean multiInstance,
                        String voidDimension,
                        int minSpacing,
                        int blocksPerTick,
                        boolean clearOnRelease) {
    }

    /**
     * 小队规则（0.6.0Beta B11a，用户 m08885 第 2 条「队伍人数默认上限 8 人，可更改」）。
     *
     * <p>两个字段的分工：</p>
     * <ul>
     *   <li>{@code maxSize} 是<b>硬上限</b>——一个队最多几个人，第 9 个人申请直接被拒；</li>
     *   <li>{@code autoAssignOnJoin} 是<b>新建队伍的默认值</b>——队伍建好后队长仍可单独改
     *       （{@code Party.autoAssign()}），这里只是「玩家没表态时按什么算」。</li>
     * </ul>
     *
     * <p>注意这跟 {@code RaidDefinition.team()} 是两套东西：{@code team.min_size} /
     * {@code team.max_size} 说的是「这张图收多大的队」，全局这里说的是「队本身能有多大」。
     * 一道 4 人上限的地图遇到 8 人队 → 进不去，原因写在
     * {@code MatchLobbyEntry.blockReason() = "party_too_large"}。</p>
     *
     * @param maxSize            队伍人数硬上限（1–64，默认 8）
     * @param autoAssignOnJoin   新建队伍是否默认「进局后整队同阵营」
     */
    public record Party(int maxSize, boolean autoAssignOnJoin) {
    }

    // ------------------------------------------------------------------
    // 单例入口
    // ------------------------------------------------------------------

    /** @return 当前全局规则（首次调用时懒加载标准路径）。 */
    public static MatchGlobalConfig get() {
        MatchGlobalConfig current = instance;
        if (current == null) {
            synchronized (MatchGlobalConfig.class) {
                current = instance;
                if (current == null) {
                    current = load(standardPath(), true);
                    instance = current;
                }
            }
        }
        return current;
    }

    /** @return {@code config/deltanexus/match/global.json} 的标准路径。 */
    public static Path standardPath() {
        return ConfigPaths.standard().dir(ConfigPaths.Module.MATCH).resolve(FILE_NAME);
    }

    /** @return 本配置块的来源文件（可能是标准路径或测试注入路径）。 */
    public Path source() {
        return source;
    }

    /** @return 当前生效的战局全局规则（不可变）。 */
    public Raid raid() {
        return raid;
    }

    /** @return 当前生效的死亡盒规则（不可变）。 */
    public DeathBox deathBox() {
        return deathBox;
    }

    /** @return 当前生效的战局世界规则（多实例 / 空维度 / 格子间距，不可变）。 */
    public World world() {
        return world;
    }

    /**
     * @return 当前生效的小队规则（人数硬上限 + 新建队伍默认自动分队开关，不可变）
     */
    public Party party() {
        return party;
    }

    /**
     * @return 战局内禁用权限的全局默认（不可变，九类；战局定义可逐位覆盖）
     */
    public MatchPermissions.Global permissions() {
        return permissions;
    }

    /** @return 全部默认值（不读盘，供测试/管理命令展示）。 */
    public static MatchGlobalConfig defaults() {
        return new MatchGlobalConfig(DEFAULT_RAID, DEFAULT_DEATH_BOX, DEFAULT_WORLD, DEFAULT_PARTY,
                DEFAULT_PERMISSIONS, standardPath());
    }

    // ------------------------------------------------------------------
    // 写默认文件 / 重载
    // ------------------------------------------------------------------

    /** 标准路径下缺少 {@code global.json} 时写出默认文件（已存在则不动）。 */
    public static void writeDefaultIfMissing() {
        writeDefaultIfMissing(standardPath());
    }

    /**
     * 指定路径下缺少配置文件时写出默认文件（父目录自动创建）。
     *
     * @param file 目标文件（null 时用标准路径）
     */
    public static void writeDefaultIfMissing(Path file) {
        Path target = file == null ? standardPath() : file;
        try {
            if (Files.exists(target)) {
                return;
            }
            Files.createDirectories(target.getParent());
            JsonConfigWriter.writeJsonNow(target,
                    new MatchGlobalConfig(DEFAULT_RAID, DEFAULT_DEATH_BOX, DEFAULT_WORLD, DEFAULT_PARTY,
                            DEFAULT_PERMISSIONS, target).toJson());
        } catch (IOException | RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 无法写出摸金全局规则默认文件 {}：{}", target, e.toString());
        }
    }

    /**
     * 从标准路径重载并替换当前快照。
     *
     * @return 重载后的配置（文件缺失/损坏时为默认值）
     */
    public static MatchGlobalConfig reload() {
        synchronized (MatchGlobalConfig.class) {
            instance = load(standardPath(), true);
            return instance;
        }
    }

    /**
     * 从指定文件重载并替换当前快照（测试注入临时目录用）。
     *
     * @param file 配置文件路径（null 时回落标准路径）
     * @return 重载后的配置
     */
    public static MatchGlobalConfig reload(Path file) {
        Path target = file == null ? standardPath() : file;
        synchronized (MatchGlobalConfig.class) {
            instance = load(target, false);
            return instance;
        }
    }

    private static MatchGlobalConfig load(Path file, boolean writeDefault) {
        try {
            if (writeDefault) {
                writeDefaultIfMissing(file);
            }
            JsonObject json = JsonConfigWriter.readJson(file);
            if (json == null) {
                return new MatchGlobalConfig(DEFAULT_RAID, DEFAULT_DEATH_BOX, DEFAULT_WORLD, DEFAULT_PARTY,
                        DEFAULT_PERMISSIONS, file);
            }
            return fromJson(json, file);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 摸金全局规则读取失败，使用默认值：{}", e.toString());
            return new MatchGlobalConfig(DEFAULT_RAID, DEFAULT_DEATH_BOX, DEFAULT_WORLD, DEFAULT_PARTY,
                        DEFAULT_PERMISSIONS, file);
        }
    }

    // ------------------------------------------------------------------
    // JSON
    // ------------------------------------------------------------------

    /**
     * 从 JSON 构建（不做文件 IO；字段缺失/类型不符取默认值，不抛异常）。
     *
     * @param json   JSON（null 时返回默认值）
     * @param source 来源路径（可为 null）
     * @return 配置快照
     */
    public static MatchGlobalConfig fromJson(JsonObject json, Path source) {
        if (json == null) {
            return new MatchGlobalConfig(DEFAULT_RAID, DEFAULT_DEATH_BOX, DEFAULT_WORLD, DEFAULT_PARTY,
                    DEFAULT_PERMISSIONS, source);
        }
        JsonObject raidJson = objOrNull(json, "raid");
        Raid raid = new Raid(
                boolOr(raidJson, "allow_manual_leave", DEFAULT_RAID.allowManualLeave()),
                boolOr(raidJson, "reset_skills_on_start", DEFAULT_RAID.resetSkillsOnStart()),
                clampInt(intOr(raidJson, "max_concurrent_instances", DEFAULT_RAID.maxConcurrentInstances()), 0, 1024));

        JsonObject deathBoxJson = objOrNull(json, "death_box");
        String block = strOr(deathBoxJson, "block", DEFAULT_DEATH_BOX.block());
        String contents = strOr(deathBoxJson, "contents", DEFAULT_DEATH_BOX.contents());
        String fallback = strOr(deathBoxJson, "fallback", DEFAULT_DEATH_BOX.fallback());
        if (!"drop".equals(fallback) && !"keep".equals(fallback)) {
            DeltaNexus.LOGGER.warn("[DN] death_box.fallback={} 非法，回落 {}", fallback, DEFAULT_DEATH_BOX.fallback());
            fallback = DEFAULT_DEATH_BOX.fallback();
        }
        DeathBox deathBox = new DeathBox(
                boolOr(deathBoxJson, "enabled", DEFAULT_DEATH_BOX.enabled()),
                block,
                contents,
                boolOr(deathBoxJson, "owner_only", DEFAULT_DEATH_BOX.ownerOnly()),
                clampInt(intOr(deathBoxJson, "owner_only_seconds", DEFAULT_DEATH_BOX.ownerOnlySeconds()), 0, Integer.MAX_VALUE),
                clampInt(intOr(deathBoxJson, "despawn_seconds", DEFAULT_DEATH_BOX.despawnSeconds()), 0, Integer.MAX_VALUE),
                boolOr(deathBoxJson, "marker_glow", DEFAULT_DEATH_BOX.markerGlow()),
                fallback);

        return new MatchGlobalConfig(raid, deathBox, parseWorld(json), parseParty(json),
                MatchPermissions.globalFromJson(objOrNull(json, MatchPermissions.JSON_KEY)), source);
    }

    /** 解析 {@code world} 子对象（缺失/类型不符取默认值）。 */
    private static World parseWorld(JsonObject json) {
        JsonObject worldJson = objOrNull(json, "world");
        String voidDim = strOr(worldJson, "void_dimension", DEFAULT_WORLD.voidDimension());
        if (voidDim.trim().isEmpty()) {
            voidDim = DEFAULT_WORLD.voidDimension();
        }
        return new World(
                boolOr(worldJson, "multi_instance", DEFAULT_WORLD.multiInstance()),
                voidDim,
                clampInt(intOr(worldJson, "min_spacing", DEFAULT_WORLD.minSpacing()), 0, 65_536),
                clampInt(intOr(worldJson, "blocks_per_tick", DEFAULT_WORLD.blocksPerTick()), 64, 262_144),
                boolOr(worldJson, "clear_on_release", DEFAULT_WORLD.clearOnRelease()));
    }

    /**
     * 解析 {@code party} 子对象（缺失/类型不符取默认值）。
     *
     * <p>{@code max_size} 夹到 1–64：0 或负数会让队伍永远建不起来（第一人就满），
     * 超过 64 则跟 {@code RaidDefinition.team().max_size()} 的上限对不上，进局必然被拒。</p>
     */
    private static Party parseParty(JsonObject json) {
        JsonObject partyJson = objOrNull(json, "party");
        return new Party(
                clampInt(intOr(partyJson, "max_size", DEFAULT_PARTY.maxSize()), 1, 64),
                boolOr(partyJson, "auto_assign_on_join", DEFAULT_PARTY.autoAssignOnJoin()));
    }

    /** @return §2.4 形状的完整 JSON（写回 / 测试往返断言用）。 */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();

        JsonObject raidJson = new JsonObject();
        raidJson.addProperty("allow_manual_leave", raid.allowManualLeave());
        raidJson.addProperty("reset_skills_on_start", raid.resetSkillsOnStart());
        raidJson.addProperty("max_concurrent_instances", raid.maxConcurrentInstances());
        json.add("raid", raidJson);

        JsonObject deathBoxJson = new JsonObject();
        deathBoxJson.addProperty("enabled", deathBox.enabled());
        deathBoxJson.addProperty("block", deathBox.block());
        deathBoxJson.addProperty("contents", deathBox.contents());
        deathBoxJson.addProperty("owner_only", deathBox.ownerOnly());
        deathBoxJson.addProperty("owner_only_seconds", deathBox.ownerOnlySeconds());
        deathBoxJson.addProperty("despawn_seconds", deathBox.despawnSeconds());
        deathBoxJson.addProperty("marker_glow", deathBox.markerGlow());
        deathBoxJson.addProperty("fallback", deathBox.fallback());
        json.add("death_box", deathBoxJson);

        JsonObject worldJson = new JsonObject();
        worldJson.addProperty("multi_instance", world.multiInstance());
        worldJson.addProperty("void_dimension", world.voidDimension());
        worldJson.addProperty("min_spacing", world.minSpacing());
        worldJson.addProperty("blocks_per_tick", world.blocksPerTick());
        worldJson.addProperty("clear_on_release", world.clearOnRelease());
        json.add("world", worldJson);

        // B11a（用户 m08885 第 2 条）：小队规则
        JsonObject partyJson = new JsonObject();
        partyJson.addProperty("max_size", party.maxSize());
        partyJson.addProperty("auto_assign_on_join", party.autoAssignOnJoin());
        json.add("party", partyJson);

        // B3（§5 第 6 条）：战局内禁用权限的全局默认，九键全写便于管理员逐位改
        json.add(MatchPermissions.JSON_KEY, MatchPermissions.globalToJson(permissions));

        return json;
    }

    // ------------------------------------------------------------------
    // 解析工具（容错，异常回默认值）
    // ------------------------------------------------------------------

    private static JsonObject objOrNull(JsonObject json, String key) {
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

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
