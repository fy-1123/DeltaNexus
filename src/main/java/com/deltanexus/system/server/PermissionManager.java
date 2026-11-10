package com.deltanexus.system.server;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.common.JsonReads;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 权限管理（1.1.0Alpha / 2.0.3Alpha / 2.1Alpha / 0.6.0Beta）：控制玩家能否通过指令/按键打开仓库、配方工作台、
 * 特勤处、安全箱，以及能否进入/管理战局。
 *
 * <p>配置文件 {@code config/deltanexus/permissions.json}（热加载，/dn reload 生效）：</p>
 * <pre>{@code
 * {
 *   "op_exempt": true,             // OP（权限等级 4）是否豁免权限判定（2.1Alpha）
 *   "default_warehouse": true,     // 全局默认：是否允许打开仓库
 *   "default_workbench": true,     // 全局默认：是否允许打开配方工作台
 *   "default_special": true,       // 全局默认：是否允许打开特勤处
 *   "default_safe_box": true,      // 全局默认：是否允许打开安全箱
 *   "default_trade": true,         // 全局默认：是否允许使用交易行
 *   "default_gear": true,          // 全局默认：是否允许打开胸挂/背包装备容器
 *   "default_match_play": true,    // 全局默认：是否允许进入战局（0.6.0Beta W6-D）
 *   "default_match_admin": false,  // 全局默认：是否允许战局管理命令（0.6.0Beta W6-D，默认仅 OP）
 *   "players": {                   // 按玩家覆盖（键名为小写玩家名）
 *     "steve": { "warehouse": false, "workbench": true, "special": false, "safe_box": false, "features": false }
 *   }
 * }
 * }</pre>
 *
 * <p>规则：默认 OP（权限等级 4）始终允许（op_exempt=false 时 OP 同样受权限限制）；
 * 否则先查玩家覆盖，再查全局默认。权限判定在服务端打开仓库/工作台/特勤处/安全箱/胸挂背包交互时强制执行
 * （指令与按键同源）。玩家 {@code features=false}（2.1Alpha）为硬开关：禁用该玩家全部 mod 功能，
 * 客户端 UI 恢复原版（由 SyncServerUiPacket 同步）。</p>
 *
 * <p>0.6.0Beta（W6-D）类型从 6 项扩到 8 项：{@code match_play}（默认 true，进战局校验）与
 * {@code match_admin}（默认 false，战局管理命令；OP 恒允许的既有逻辑保留）。旧配置文件缺少这两项时
 * 按工厂默认（match_play=true / match_admin=false）回退，不覆盖玩家既有设置。</p>
 */
public final class PermissionManager {

    /** 权限类型索引。 */
    public static final int TYPE_WAREHOUSE = 0;
    public static final int TYPE_WORKBENCH = 1;
    /** 特勤处。 */
    public static final int TYPE_SPECIAL = 2;
    /** 安全箱（2.1Alpha：独立权限，不再跟随仓库）。 */
    public static final int TYPE_SAFE_BOX = 3;
    /** 交易行（0.2.0Beta）。 */
    public static final int TYPE_TRADE = 4;
    /** 胸挂/背包装备容器（0.5.0Beta）。 */
    public static final int TYPE_GEAR = 5;
    /** 进战局权限（0.6.0Beta W6-D：默认可进，服务端加入校验用）。 */
    public static final int TYPE_MATCH_PLAY = 6;
    /** 战局管理权限（0.6.0Beta W6-D：默认关闭，战局管理命令用；OP 恒允许的既有逻辑保留）。 */
    public static final int TYPE_MATCH_ADMIN = 7;
    /**
     * 钥匙包编辑权限（0.6.0Beta B2 / {@code docs/0.6.0REBUILD-PLAN.md} §5 第 22 条）：
     * 默认关闭 —— 战局内谁都不能改钥匙包，管理员在 {@code permissions.json} 单独放开某人救场。
     */
    public static final int TYPE_KEY_PACK_EDIT = 8;
    /** 权限类型数量（覆盖数组长度）。 */
    public static final int TYPE_COUNT = 9;
    /** 权限类型键（与下标一一对应；指令/Web 展示用）。 */
    public static final String[] TYPE_KEYS = {
            "warehouse", "workbench", "special", "safe_box", "trade", "gear", "match_play", "match_admin",
            "key_pack_edit"
    };

    private static final Path PATH =
            ConfigPaths.standard().resolve(ConfigPaths.Module.ROOT, "permissions.json");

    /** OP（权限等级 4）是否豁免权限判定（2.1Alpha：默认豁免；关闭后 OP 同样受权限限制）。 */
    private static volatile boolean opExempt = true;

    /** 全局默认（下标 = {@code TYPE_*}）；写操作均在 synchronized 方法内，读取为 volatile 数组引用。 */
    private static volatile boolean[] DEFAULTS = new boolean[TYPE_COUNT];

    /** 工厂默认（旧配置文件缺项时的回退值）：除 {@code match_admin} 外全部允许。 */
    private static final boolean[] FACTORY_DEFAULTS = new boolean[TYPE_COUNT];

    /** 玩家名（小写） -> 各类型覆盖（{@link #TYPE_COUNT} 项）；null = 跟随全局默认（部分覆盖不冻结另一项）。 */
    private static final Map<String, Boolean[]> OVERRIDES = new ConcurrentHashMap<>();
    /** 禁用 mod 功能的玩家名（小写）（2.1Alpha：禁用后无法使用任何 mod 功能，UI 恢复原版）。 */
    private static final Set<String> FEATURES_DISABLED = ConcurrentHashMap.newKeySet();

    private PermissionManager() {
    }

    static {
        java.util.Arrays.fill(FACTORY_DEFAULTS, true);
        // 0.6.0Beta（W6-D）：战局管理默认关闭（OP 恒允许由 opExempt 的既有逻辑保证）
        FACTORY_DEFAULTS[TYPE_MATCH_ADMIN] = false;
        // 0.6.0Beta（B2 / §5 第 22 条）：钥匙包战局内默认只读，管理员按需放开
        FACTORY_DEFAULTS[TYPE_KEY_PACK_EDIT] = false;
        DEFAULTS = FACTORY_DEFAULTS.clone();
    }

    // ------------------------------------------------------------------
    // 加载 / 保存
    // ------------------------------------------------------------------

    public static synchronized void reload() {
        OVERRIDES.clear();
        FEATURES_DISABLED.clear();
        JsonObject root = JsonConfigWriter.readJson(PATH);
        if (root == null) {
            opExempt = true;
            // 0.6.0Beta（W6-D）：缺文件时按工厂默认（match_admin=false）落内存，不整表允许
            System.arraycopy(FACTORY_DEFAULTS, 0, DEFAULTS, 0, TYPE_COUNT);
            return;
        }
        opExempt = JsonReads.boolOr(root, "op_exempt", true);
        boolean missingDefault = false;
        for (int i = 0; i < TYPE_COUNT; i++) {
            // 旧配置缺 default_match_play/default_match_admin 时回退工厂默认（play=true / admin=false）
            if (!root.has("default_" + TYPE_KEYS[i])) {
                missingDefault = true;
            }
            DEFAULTS[i] = boolOf(root, "default_" + TYPE_KEYS[i], FACTORY_DEFAULTS[i]);
        }
        if (root.has("players") && root.get("players").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("players").entrySet()) {
                JsonElement v = e.getValue();
                if (!v.isJsonObject()) {
                    continue;
                }
                JsonObject o = v.getAsJsonObject();
                Boolean[] row = new Boolean[TYPE_COUNT];
                for (int i = 0; i < TYPE_COUNT; i++) {
                    row[i] = o.has(TYPE_KEYS[i]) ? o.get(TYPE_KEYS[i]).getAsBoolean() : null;
                }
                OVERRIDES.put(e.getKey().toLowerCase(Locale.ROOT), row);
                if (o.has("features") && !o.get("features").getAsBoolean()) {
                    FEATURES_DISABLED.add(e.getKey().toLowerCase(Locale.ROOT));
                }
            }
        }
        DeltaNexus.LOGGER.info("[DN] 权限配置热加载完成：OP豁免={} 默认 仓库={} 工作台={} 特勤处={} 安全箱={} 交易行={} 胸挂背包={} 战局入场={} 战局管理={} 钥匙包编辑={}，覆盖 {} 人，禁用功能 {} 人",
                opExempt, DEFAULTS[TYPE_WAREHOUSE], DEFAULTS[TYPE_WORKBENCH], DEFAULTS[TYPE_SPECIAL],
                DEFAULTS[TYPE_SAFE_BOX], DEFAULTS[TYPE_TRADE], DEFAULTS[TYPE_GEAR],
                DEFAULTS[TYPE_MATCH_PLAY], DEFAULTS[TYPE_MATCH_ADMIN], DEFAULTS[TYPE_KEY_PACK_EDIT],
                OVERRIDES.size(), FEATURES_DISABLED.size());
        if (missingDefault) {
            // W14（管理员审计 A-P1）：旧配置文件缺新增权限类时自动补全写回，避免「文件里没有、
            // 游戏里按工厂默认跑」的不可见状态（管理员看不到也改不了）。
            saveNow();
            DeltaNexus.LOGGER.info("[DN] 权限配置缺少默认权限项，已按工厂默认补全并写回 {}", PATH);
        }
    }

    /** 首次启动生成默认权限文件（旧 6 类全允许，match_play=true，match_admin=false）。 */
    public static void writeDefaultIfMissing() {
        if (Files.exists(PATH)) {
            reload();
            return;
        }
        saveNow();
        DeltaNexus.LOGGER.info("[DN] 已生成默认权限配置 {}", PATH);
    }

    public static synchronized void saveNow() {
        JsonConfigWriter.writeJsonNow(PATH, toJson());
    }

    public static Path path() {
        return PATH;
    }

    public static JsonObject toJson() {
        JsonObject root = new JsonObject();
        root.addProperty("op_exempt", opExempt);
        boolean[] defaults = DEFAULTS;
        for (int i = 0; i < TYPE_COUNT; i++) {
            root.addProperty("default_" + TYPE_KEYS[i], defaults[i]);
        }
        JsonObject players = new JsonObject();
        for (Map.Entry<String, Boolean[]> e : OVERRIDES.entrySet()) {
            JsonObject o = new JsonObject();
            Boolean[] v = e.getValue();
            for (int i = 0; i < TYPE_COUNT; i++) {
                if (v.length > i && v[i] != null) {
                    o.addProperty(TYPE_KEYS[i], v[i]);
                }
            }
            // 2.1Alpha：禁用 mod 功能的玩家标记 features=false
            if (FEATURES_DISABLED.contains(e.getKey())) {
                o.addProperty("features", false);
            }
            players.add(e.getKey(), o);
        }
        // 仅禁用功能但无权限覆盖的玩家也要落盘
        for (String name : FEATURES_DISABLED) {
            if (!players.has(name)) {
                JsonObject o = new JsonObject();
                o.addProperty("features", false);
                players.add(name, o);
            }
        }
        root.add("players", players);
        return root;
    }

    private static boolean boolOf(JsonObject o, String key, boolean def) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsBoolean() : def;
    }

    // ------------------------------------------------------------------
    // 判定（服务端调用；OP 豁免由 opExempt 配置控制，2.1Alpha）
    // ------------------------------------------------------------------

    /** OP 是否豁免权限判定（config/deltanexus/permissions.json op_exempt，默认 true）。 */
    public static boolean opExempt() {
        return opExempt;
    }

    /** 设置 OP 豁免开关并落盘。 */
    public static synchronized void setOpExempt(boolean exempt) {
        opExempt = exempt;
        saveNow();
    }

    private static boolean opAllowed(ServerPlayer player) {
        return player != null && opExempt && player.hasPermissions(4);
    }

    /**
     * 按类型索引判定玩家能否打开对应功能：玩家为 {@code null} 或 OP 豁免时放行，
     * 否则先查玩家覆盖、再回退全局默认。
     */
    public static boolean canOpen(int type, ServerPlayer player) {
        if (player == null || opAllowed(player)) {
            return true;
        }
        Boolean v = overrideOf(player, type);
        return v != null ? v : defaultOf(type);
    }

    public static boolean canOpenWarehouse(ServerPlayer player) {
        return canOpen(TYPE_WAREHOUSE, player);
    }

    public static boolean canOpenWorkbench(ServerPlayer player) {
        return canOpen(TYPE_WORKBENCH, player);
    }

    /** 特勤处：独立权限，默认允许。 */
    public static boolean canOpenSpecial(ServerPlayer player) {
        return canOpen(TYPE_SPECIAL, player);
    }

    /** 安全箱：独立权限，默认允许（不再跟随仓库权限）。 */
    public static boolean canOpenSafeBox(ServerPlayer player) {
        return canOpen(TYPE_SAFE_BOX, player);
    }

    /** 交易行：独立权限，默认允许（与仓库权限同策略，可被 /dn perm 覆盖）。 */
    public static boolean canOpenTrade(ServerPlayer player) {
        return canOpen(TYPE_TRADE, player);
    }

    /** 胸挂/背包装备容器：独立权限，默认允许（0.5.0Beta）。 */
    public static boolean canOpenGear(ServerPlayer player) {
        return canOpen(TYPE_GEAR, player);
    }

    /**
     * 能否进入战局（0.6.0Beta W6-D）：`match_play` 权限，默认允许；服务端加入校验（{@code MatchJoinPacket}）用。
     */
    public static boolean canPlayMatch(ServerPlayer player) {
        return canOpen(TYPE_MATCH_PLAY, player);
    }

    /**
     * 能否使用战局管理命令（0.6.0Beta W6-D）：`match_admin` 权限，默认关闭；OP 恒允许的既有逻辑保留。
     */
    public static boolean canAdminMatch(ServerPlayer player) {
        return canOpen(TYPE_MATCH_ADMIN, player);
    }

    /**
     * 玩家是否可使用 mod 功能（2.1Alpha）：禁用后无法使用任何 mod 功能，UI 恢复原版。
     * OP 同样受限（功能禁用为硬开关，不受 opExempt 影响）。
     */
    public static boolean canUseFeatures(ServerPlayer player) {
        return player == null || !FEATURES_DISABLED.contains(normalize(player.getGameProfile().getName()));
    }

    /** 玩家是否禁用 mod 功能（按名字，指令/Web 展示用）。 */
    public static boolean featuresDisabled(String name) {
        return FEATURES_DISABLED.contains(normalize(name));
    }

    /** 全部被禁用 mod 功能的玩家名（小写，指令/Web 展示用）。 */
    public static Set<String> disabledFeatures() {
        return Set.copyOf(FEATURES_DISABLED);
    }

    /** 设置玩家 mod 功能开关（enabled=false 禁用全部 mod 功能）。 */
    public static synchronized void setFeatures(String name, boolean enabled) {
        String key = normalize(name);
        if (enabled) {
            FEATURES_DISABLED.remove(key);
        } else {
            FEATURES_DISABLED.add(key);
        }
        saveNow();
    }

    /** 玩家覆盖值（null = 无覆盖，跟随全局默认）。 */
    public static Boolean overrideOf(ServerPlayer player, int type) {
        return getOverride(player.getGameProfile().getName(), type);
    }

    public static Boolean getOverride(String name, int type) {
        Boolean[] v = OVERRIDES.get(normalize(name));
        if (v == null) {
            return null;
        }
        return type >= 0 && type < v.length ? v[type] : null;
    }

    public static boolean hasOverride(String name) {
        return OVERRIDES.containsKey(normalize(name));
    }

    // ------------------------------------------------------------------
    // 修改（指令 / Web 调用）
    // ------------------------------------------------------------------

    /** 设置玩家权限覆盖（type = TYPE_WAREHOUSE / TYPE_WORKBENCH / TYPE_SPECIAL / TYPE_SAFE_BOX / TYPE_TRADE / TYPE_GEAR /
     *  TYPE_MATCH_PLAY / TYPE_MATCH_ADMIN / -1 表示全部；
     *  未指定的类型保持 null（跟随全局默认，不冻结）。 */
    public static synchronized void setOverride(String name, int type, boolean allow) {
        String key = normalize(name);
        Boolean[] v = OVERRIDES.computeIfAbsent(key, k -> new Boolean[TYPE_COUNT]);
        if (v.length < TYPE_COUNT) {
            v = java.util.Arrays.copyOf(v, TYPE_COUNT);
            OVERRIDES.put(key, v);
        }
        for (int i = 0; i < TYPE_COUNT; i++) {
            if (type == i || type < 0) {
                v[i] = allow;
            }
        }
        saveNow();
    }

    /** 移除玩家权限覆盖（恢复全局默认）。 */
    public static synchronized boolean removeOverride(String name) {
        boolean removed = OVERRIDES.remove(normalize(name)) != null;
        if (removed) {
            saveNow();
        }
        return removed;
    }

    /** 设置全局默认（type = TYPE_WAREHOUSE / TYPE_WORKBENCH / TYPE_SPECIAL / TYPE_SAFE_BOX / TYPE_TRADE / TYPE_GEAR /
     *  TYPE_MATCH_PLAY / TYPE_MATCH_ADMIN / -1 表示全部）。 */
    public static synchronized void setDefault(int type, boolean allow) {
        for (int i = 0; i < TYPE_COUNT; i++) {
            if (type == i || type < 0) {
                DEFAULTS[i] = allow;
            }
        }
        saveNow();
    }

    /** 按类型索引取全局默认；索引越界时回退配方工作台（与既有 switch 的 default 分支一致）。 */
    public static boolean defaultOf(int type) {
        if (type < 0 || type >= TYPE_COUNT) {
            return DEFAULTS[TYPE_WORKBENCH];
        }
        return DEFAULTS[type];
    }

    public static boolean defaultWarehouse() {
        return DEFAULTS[TYPE_WAREHOUSE];
    }

    public static boolean defaultWorkbench() {
        return DEFAULTS[TYPE_WORKBENCH];
    }

    public static boolean defaultSpecial() {
        return DEFAULTS[TYPE_SPECIAL];
    }

    /** 安全箱。 */
    public static boolean defaultSafeBox() {
        return DEFAULTS[TYPE_SAFE_BOX];
    }

    /** 交易行。 */
    public static boolean defaultTrade() {
        return DEFAULTS[TYPE_TRADE];
    }

    /** 胸挂/背包装备容器。 */
    public static boolean defaultGear() {
        return DEFAULTS[TYPE_GEAR];
    }

    /** 进战局（0.6.0Beta W6-D，工厂默认 true）。 */
    public static boolean defaultMatchPlay() {
        return DEFAULTS[TYPE_MATCH_PLAY];
    }

    /** 战局管理（0.6.0Beta W6-D，工厂默认 false）。 */
    public static boolean defaultMatchAdmin() {
        return DEFAULTS[TYPE_MATCH_ADMIN];
    }

    // ------------------------------------------------------------------
    // 按类型键（字符串）的通用入口（0.6.0Beta W6-D）
    // ------------------------------------------------------------------

    /**
     * 类型键 → 下标：{@code "warehouse"…"match_admin"} 等返回 {@code TYPE_*}；
     * {@code "all"} / {@code null} 返回 -1；未知键返回 -2（不抛异常）。
     * 兼容旧别名 {@code "safebox"}（等价 {@code "safe_box"}）。
     */
    public static int typeIndex(String type) {
        if (type == null) {
            return -1;
        }
        String key = type.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty() || key.equals("all")) {
            return -1;
        }
        for (int i = 0; i < TYPE_COUNT; i++) {
            if (TYPE_KEYS[i].equals(key)) {
                return i;
            }
        }
        return key.equals("safebox") ? TYPE_SAFE_BOX : -2;
    }

    /** 下标 → 类型键；-1 → "all"；非法下标 → null。 */
    public static String typeKey(int type) {
        if (type < 0) {
            return type == -1 ? "all" : null;
        }
        return type < TYPE_COUNT ? TYPE_KEYS[type] : null;
    }

    /**
     * 按类型键判定玩家权限（{@code /dn perm get}、Web、战局加入/管理校验的通用入口）。
     * 语义与 {@link #canOpen(int, ServerPlayer)} 一致（OP 豁免、覆盖优先、回退全局默认）；
     * {@code type} 为 {@code "all"} 或未知键时返回 false（没有单一判定语义）。
     */
    public static boolean has(ServerPlayer player, String type) {
        int index = typeIndex(type);
        return index >= 0 && canOpen(index, player);
    }

    /**
     * 按类型键设置玩家覆盖：{@code type="all"} 时设置全部类型（等价 {@link #setOverride(String, int, boolean)} 的 -1）。
     *
     * @return 类型键是否可识别（未知返回 false 且不落盘）
     */
    public static synchronized boolean setOverride(String name, String type, boolean allow) {
        int index = typeIndex(type);
        if (index < -1) {
            return false;
        }
        setOverride(name, index, allow);
        return true;
    }

    /**
     * 按类型键设置全局默认：{@code type="all"} 时设置全部类型。
     *
     * @return 类型键是否可识别（未知返回 false 且不落盘）
     */
    public static synchronized boolean setDefault(String type, boolean allow) {
        int index = typeIndex(type);
        if (index < -1) {
            return false;
        }
        setDefault(index, allow);
        return true;
    }

    /**
     * 取反某玩家某类型的有效权限（无覆盖时以全局默认取反）并落盘。
     *
     * @return 取反后的有效值；{@code type="all"} 或未知键返回 {@code null}（不支持整体取反）
     */
    public static synchronized Boolean toggleOverride(String name, String type) {
        int index = typeIndex(type);
        if (index < 0) {
            return null;
        }
        Boolean current = getOverride(name, index);
        boolean next = !(current != null ? current : defaultOf(index));
        setOverride(name, index, next);
        return next;
    }

    /** 覆盖玩家名集合（小写）。 */
    public static Map<String, Boolean[]> overrides() {
        return OVERRIDES;
    }

    private static String normalize(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }
}
