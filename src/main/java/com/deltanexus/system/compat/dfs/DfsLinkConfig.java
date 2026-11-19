package com.deltanexus.system.compat.dfs;

import com.deltanexus.system.common.JsonReads;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonObject;

import java.nio.file.Path;

/**
 * 三角联结 ↔ DFS（{@code dealt_force_skills}）联动开关配置（B11 第 5 条，2026-11-19）。
 *
 * <p>用户的原始要求是「图1 的开关替换成『搜打撤战局』默认开」。图1 = DFS 的
 * <b>可进入地区</b>（{@code HomeScreen}），但用户随后拍板改成「用 DFS 的 SPI 挂一个
 * 『三角联结』页签，里面放『搜打撤战局』开关」。于是这个开关不再是 DFS 家园界面上
 * 那两组「准星生物 / 周围 2 格」的 allow/forbid，而是<b>我们自己的一个功能总开关</b>，
 * 借 DFS 自己的设置界面（{@code SettingsScreen} + {@code IConfigProvider}）呈现。</p>
 *
 * <p><b>它到底控制什么</b>：{@link Rules#raidEnabled()} 为 {@code false} 时</p>
 * <ul>
 *   <li>DFS 开始游戏页右下角的「行前战备」按钮<b>不再被本模组接管</b>
 *       （{@code DfsStartGameMixin} 直接放行，DFS 自己那一句 {@code return true} 照旧吞掉点击）；</li>
 *   <li>战局大厅里搜打撤条目一律标成不可加入（{@code blockReason = "world"}），
 *       服务端 {@code C2SMatchJoinPacket} 也早退，避免只改客户端造成「按钮亮着但进不去」。</li>
 * </ul>
 *
 * <p><b>为什么这个文件放在 {@code compat/dfs} 却管着战局</b>：它是「联动」配置而不是
 * DFS 自己的配置，语义是「三角联结与 DFS 之间的联动行为」。放在 {@code compat/dfs}
 * 是为了与 {@link DfsWorkbenchConfig} 同一目录、同一套读写范式。DFS 未安装时本配置
 * 照常工作（{@link #get()} 永远给默认值 {@code raidEnabled = true}），只是没人来改它。</p>
 *
 * <p><b>第二个开关：禁用「可进入地区」（用户 m12193 / m12387）</b>。
 * 用户把 DFS 的两张图分了号：<b>图1 = 可进入地区（{@code HomeScreen}）、
 * 图2 = 开始游戏页（{@code DFGUI_MAIN}）</b>，并要求「图2 的这个应该做成服务器端的管理员
 * 全局开关，添加服务器端全局功能：禁用图一」。所以
 * {@link Rules#homeDisabled()} 是一个<b>管理员级、服务器端权威</b>的开关：为真时
 * DFS 的「可进入地区」界面整个<b>用不了</b>——入口被拦住，万一已经停在那个界面上，
 * 它会被改成一块纯色底（不画标题、不画地区卡片、不画按钮），点击一律吞掉。
 * 与 {@code raidEnabled} 的区别是：那个是我们自己的功能总开关（客户端与服务端都能读），
 * 这个禁的是<b>别人的界面</b>，所以判定必须在服务端做权威、客户端只负责不让人点。</p>
 *
 * <p><b>两个开关都关时显示纯色背景</b>（用户 m12193 原话「如果即禁用了图一搜打撤战局开关
 * 又是关的，那么就显示纯色背景」）：这一条由 {@code DfsHomeMixin} 实现——
 * {@code homeDisabled} 为真时它本来就把界面画成纯色底，{@code raidEnabled} 为假时
 * 再把底部那行提示文字也省掉，于是屏幕上只剩一块纯色。</p>
 *
 * <p>读写范式与 {@link DfsWorkbenchConfig} 完全一致：内存里一个 {@code volatile} 快照，
 * 写盘走 {@link JsonConfigWriter} 的防反跳，读盘失败回落默认值。</p>
 */
public final class DfsLinkConfig {

    /** 配置文件名（位于 {@code config/deltanexus/dfs/}）。 */
    public static final String FILE_NAME = "dfs_link.json";

    /** 配置结构版本；将来字段改名时用于迁移。 */
    public static final int VERSION = 1;

    /** 出厂默认：搜打撤战局开关为<b>开</b>（用户原话「默认开」）。 */
    public static final boolean DEFAULT_RAID_ENABLED = true;

    /** 出厂默认：「可进入地区」<b>不禁用</b>（禁用是管理员显式动作，默认不能替玩家关掉别人的界面）。 */
    public static final boolean DEFAULT_HOME_DISABLED = false;

    /** 配置路径（首次访问时求值，与其它 Config 一致）。 */
    private static final Path PATH = ConfigPaths.standard().resolve(ConfigPaths.Module.DFS, FILE_NAME);

    /** 当前生效的规则；{@code save()} / {@code reload()} 整体替换，读方无需加锁。 */
    private static volatile Rules rules = Rules.DEFAULT;

    private DfsLinkConfig() {
    }

    /**
     * 生效中的联动规则快照。
     *
     * @param raidEnabled  搜打撤战局开关；{@code false} 时行前战备按钮不接管、大厅搜打撤条目不可加入
     * @param homeDisabled 「可进入地区」（图1）是否被管理员禁用；{@code true} 时那个界面用不了
     */
    public record Rules(boolean raidEnabled, boolean homeDisabled) {

        /** 出厂默认（战局开、家园不禁用）。 */
        public static final Rules DEFAULT = new Rules(DEFAULT_RAID_ENABLED, DEFAULT_HOME_DISABLED);

        /** 构造时归一，避免 {@code null} 语义混进调用点。 */
        public Rules {
            // 两个布尔字段，无需夹取；保留紧凑构造器以便将来加字段时有统一入口。
        }
    }

    // ------------------------------------------------------------------ 读写

    /** 当前生效的规则（永不返回 {@code null}）。 */
    public static Rules get() {
        return rules;
    }

    /** 搜打撤战局是否开启（最常用的单值读取）。 */
    public static boolean raidEnabled() {
        return rules.raidEnabled();
    }

    /** 「可进入地区」（图1）是否被管理员禁用。 */
    public static boolean homeDisabled() {
        return rules.homeDisabled();
    }

    /** 配置路径（诊断与 Web 用）。 */
    public static Path path() {
        return PATH;
    }

    /** 从磁盘重读；文件缺失/损坏时回到默认值并重新写一份默认文件。 */
    public static synchronized void reload() {
        JsonObject root = JsonConfigWriter.readJson(PATH);
        if (root == null) {
            rules = Rules.DEFAULT;
            writeDefaultIfMissing();
            return;
        }
        rules = fromJson(root);
    }

    /** 写盘（防反跳）+ 立即生效。 */
    public static synchronized void save(Rules next) {
        Rules safe = next == null ? Rules.DEFAULT : next;
        rules = safe;
        JsonConfigWriter.saveJsonDebounced(PATH, toJson(safe));
    }

    /** 写盘（防反跳）当前生效值。 */
    public static void save() {
        save(rules);
    }

    /** 只改搜打撤战局开关并写盘（另一个开关保持不变）。 */
    public static synchronized void setRaidEnabled(boolean enabled) {
        save(new Rules(enabled, rules.homeDisabled()));
    }

    /** 只改「禁用可进入地区」并写盘（另一个开关保持不变）。 */
    public static synchronized void setHomeDisabled(boolean disabled) {
        save(new Rules(rules.raidEnabled(), disabled));
    }

    /** 文件不存在时写一份默认配置，返回是否真的写了。 */
    public static synchronized boolean writeDefaultIfMissing() {
        if (java.nio.file.Files.exists(PATH)) {
            return false;
        }
        JsonConfigWriter.writeJsonNow(PATH, toJson(Rules.DEFAULT));
        return true;
    }

    /** 仅供测试：直接覆盖内存值，不写盘。 */
    public static void overrideForTests(Rules next) {
        rules = next == null ? Rules.DEFAULT : next;
    }

    /** 仅供测试：恢复默认值。 */
    public static void resetForTests() {
        rules = Rules.DEFAULT;
    }

    /** 序列化为 JSON（字段名即 Web / 指令 / DFS 页签暴露的键名）。 */
    public static JsonObject toJson(Rules r) {
        Rules safe = r == null ? Rules.DEFAULT : r;
        JsonObject out = new JsonObject();
        out.addProperty("version", VERSION);
        out.addProperty("raid_enabled", safe.raidEnabled());
        out.addProperty("home_disabled", safe.homeDisabled());
        return out;
    }

    /** 从 JSON 解析；缺字段回落默认值。 */
    public static Rules fromJson(JsonObject json) {
        if (json == null) {
            return Rules.DEFAULT;
        }
        return new Rules(
                JsonReads.boolOr(json, "raid_enabled", DEFAULT_RAID_ENABLED),
                JsonReads.boolOr(json, "home_disabled", DEFAULT_HOME_DISABLED));
    }
}
