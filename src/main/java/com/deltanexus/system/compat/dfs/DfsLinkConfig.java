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
 * <h2>★ 第二个开关：把「可进入地区」接管成我们的战局大厅（用户 m13853 推翻了旧拍板）</h2>
 *
 * <p>用户把 DFS 的两张图分了号：<b>图1 = 可进入地区（{@code HomeScreen}）、
 * 图2 = 开始游戏页（{@code DFGUI_MAIN}）</b>。</p>
 *
 * <p><b>旧拍板（m12193 / m12387，已作废）</b>：「禁用图一」= 那个界面<b>用不了</b>，
 * 入口被拦住，已经停在那里也会被替换成一块纯色底。</p>
 *
 * <p><b>新拍板（用户 m13853 原话）</b>：<i>「然后我不是让你把这个改成我们的对局吗」</i>。
 * 也就是说玩家点图2 的「无目标」不该看到一个被砸掉的空界面，也不该被塞一块纯色底，
 * 而应该<b>直接进我们的战局大厅</b>（{@code MatchLobbyScreen}）。</p>
 *
 * <p>所以 {@link Rules#homeTakeover()} 现在是一个<b>接管开关</b>而不是禁用开关：</p>
 * <ul>
 *   <li>为真（出厂默认）时，{@code DfsStartGameMixin} 在「无目标」命中处直接吞掉点击并
 *       {@code MatchLobbyScreen.open(MatchType.RAID)}；万一玩家已经停在 DFS 的
 *       {@code HomeScreen} 上，{@code DfsHomeMixin} 会在 {@code init} 返回后把它重定向到
 *       同一个大厅，重定向完成前只铺一块纯色底（避免闪一下别人的界面）。</li>
 *   <li>为假时完全不碰 DFS 的家园界面，行为与本模组未安装时一致。</li>
 * </ul>
 *
 * <p><b>为什么接管还要看 {@code raidEnabled}</b>：战局总开关关掉时大厅里每一条都是
 * 「不可加入」，把玩家从 DFS 界面劫持到一张全是灰按钮的列表上比不接管更糟。所以两个
 * 都为真才接管，见 {@link #homeTakeoverActive()}。</p>
 *
 * <p><b>字段名变更</b>：旧键 {@code home_disabled} 已改为 {@code home_takeover}。
 * 0.6.0 未发布，按项目「大胆切割」原则不做迁移——旧文件里的 {@code home_disabled}
 * 会被忽略并回落新默认值（接管开）。</p>
 *
 * <h2>★ 第三、第四个开关（用户 m20931，B14-A）</h2>
 *
 * <p>用户原话：<i>「添加功能：特勤处开关，开启后直接禁用dfs特勤处界面，包括换角色；…
 * 添加开关：无条件换角色，开启后dfs换角色不再需要浮木物品」</i>。</p>
 *
 * <ul>
 *   <li><b>{@link Rules#specialOpsDisabled()}</b>（{@code special_ops_disabled}，出厂
 *       <b>false</b>）——<b>打开 = 禁用</b>（字面直译）。为真时两件事都封：
 *       ① DFS 的 GTI 特勤处界面 {@code GtiSpecialOperationsScreen} 打不开
 *       （{@code DfsGtiScreenMixin} 拦它的 {@code public static void open()}）；
 *       ② 换角色页 {@code DFGUI_MAIN} 的「特战干员」页签打不开
 *       （{@code DfsReselectMixin} 拦 {@code openToOperator()}，一处堵住全部 8 个调用点）。
 *       两个都是纯客户端界面，所以拦在客户端、放 {@code "client"} 数组。</li>
 *   <li><b>{@link Rules#unlimitedReselect()}</b>（{@code unlimited_reselect}，出厂
 *       <b>false</b>）——为真时 DFS 换角色不再检查浮木物品（{@code driftwood}）。
 *       {@code DfsUnlimitedReselectMixin} 把
 *       {@code CharacterSelectionManager.hasCharacterReselection(Player)} 在 HEAD 处
 *       直接改成返回 {@code true}（{@code cir.setReturnValue(true)}）。</li>
 * </ul>
 *
 * <p><b>为什么 {@code unlimitedReselect} 的 Mixin 放 {@code "mixins"} 而不是 {@code "client"}</b>：
 * {@code CharacterSelectionManager} 与它的三个调用点
 * （{@code C2S_SelectCharacter} / {@code C2S_OpenSelectionOrShop} /
 * {@code CharacterSelectionManager} 自己的换维度搬运）都在<b>双端共有</b>代码里。
 * 只拦客户端会出现「单人看着正常、联机全员失效」——这个坑 {@code docs/DECISIONS.md} D-67 记过。</p>
 *
 * <p><b>为什么不直接把 DFS 的 {@code CHARACTER_RESELECTION_TAG} 持久化标记塞进玩家 NBT</b>：
 * 那是写盘数据，开关关掉之后标记还在，玩家会一直免费换角色。注入是即时生效、即时失效。</p>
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

    /**
     * 出厂默认：<b>接管</b> DFS 的「可进入地区」（用户 m13853 要的是「点进去看到我们的对局」）。
     *
     * <p>默认给 {@code true} 而不是 {@code false}：这个开关的语义是「把 DFS 的家园入口
     * 换成我们的战局大厅」，属于装了这个模组就想要的联动行为；不想联动的人显式关掉即可。</p>
     */
    public static final boolean DEFAULT_HOME_TAKEOVER = true;

    /**
     * 出厂默认：<b>不禁用</b> DFS 特勤处界面。
     *
     * <p>给 {@code false} 而不是 {@code true}：装了这个模组不等于要砸掉 DFS 自己的界面。
     * 想要「特勤处由我们接管」的管理员显式打开（{@code true} = 禁用）。</p>
     */
    public static final boolean DEFAULT_SPECIAL_OPS_DISABLED = false;

    /**
     * 出厂默认：换角色<b>仍然需要</b>浮木物品。
     *
     * <p>给 {@code false} 而不是 {@code true}：浮木是 DFS 的玩法约束（稀缺资源），
     * 无条件放开等于把这条约束删掉，必须由管理员显式打开。</p>
     */
    public static final boolean DEFAULT_UNLIMITED_RESELECT = false;

    /** 配置路径（首次访问时求值，与其它 Config 一致）。 */
    private static final Path PATH = ConfigPaths.standard().resolve(ConfigPaths.Module.DFS, FILE_NAME);

    /** 当前生效的规则；{@code save()} / {@code reload()} 整体替换，读方无需加锁。 */
    private static volatile Rules rules = Rules.DEFAULT;

    private DfsLinkConfig() {
    }

    /**
     * 生效中的联动规则快照。
     *
     * @param raidEnabled       搜打撤战局开关；{@code false} 时行前战备按钮不接管、大厅搜打撤条目不可加入
     * @param homeTakeover      是否把「可进入地区」（图1）接管成我们的战局大厅
     * @param specialOpsDisabled 为 {@code true} 时禁用 DFS 的 GTI 特勤处界面与换角色界面（用户 m20931）
     * @param unlimitedReselect 为 {@code true} 时 DFS 换角色不再需要浮木物品（用户 m20931）
     */
    public record Rules(boolean raidEnabled, boolean homeTakeover,
                        boolean specialOpsDisabled, boolean unlimitedReselect) {

        /** 出厂默认（战局开、家园入口接管、不禁用特勤处、换角色仍需浮木）。 */
        public static final Rules DEFAULT = new Rules(DEFAULT_RAID_ENABLED, DEFAULT_HOME_TAKEOVER,
                DEFAULT_SPECIAL_OPS_DISABLED, DEFAULT_UNLIMITED_RESELECT);

        /** 构造时归一，避免 {@code null} 语义混进调用点。 */
        public Rules {
            // 四个布尔字段，无需夹取；保留紧凑构造器以便将来加字段时有统一入口。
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

    /** 是否把 DFS 的「可进入地区」接管成我们的战局大厅。 */
    public static boolean homeTakeover() {
        return rules.homeTakeover();
    }

    /** 是否禁用 DFS 的 GTI 特勤处界面与换角色界面（用户 m20931，开关打开 = 禁用）。 */
    public static boolean specialOpsDisabled() {
        return rules.specialOpsDisabled();
    }

    /** 换角色是否不再需要浮木物品（用户 m20931）。 */
    public static boolean unlimitedReselect() {
        return rules.unlimitedReselect();
    }

    /**
     * 接管<b>是否真的生效</b>——两个开关都为真才算。
     *
     * <p>战局关掉时大厅里全是「不可加入」，把玩家从 DFS 界面劫持过去比不接管更糟。</p>
     */
    public static boolean homeTakeoverActive() {
        return rules.homeTakeover() && rules.raidEnabled();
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

    /** 只改搜打撤战局开关并写盘（其它开关保持不变）。 */
    public static synchronized void setRaidEnabled(boolean enabled) {
        save(new Rules(enabled, rules.homeTakeover(),
                rules.specialOpsDisabled(), rules.unlimitedReselect()));
    }

    /** 只改「接管可进入地区」并写盘（其它开关保持不变）。 */
    public static synchronized void setHomeTakeover(boolean takeover) {
        save(new Rules(rules.raidEnabled(), takeover,
                rules.specialOpsDisabled(), rules.unlimitedReselect()));
    }

    /** 只改「禁用 DFS 特勤处界面」并写盘（其它开关保持不变）。 */
    public static synchronized void setSpecialOpsDisabled(boolean disabled) {
        save(new Rules(rules.raidEnabled(), rules.homeTakeover(),
                disabled, rules.unlimitedReselect()));
    }

    /** 只改「换角色不需要浮木」并写盘（其它开关保持不变）。 */
    public static synchronized void setUnlimitedReselect(boolean unlimited) {
        save(new Rules(rules.raidEnabled(), rules.homeTakeover(),
                rules.specialOpsDisabled(), unlimited));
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
        out.addProperty("home_takeover", safe.homeTakeover());
        out.addProperty("special_ops_disabled", safe.specialOpsDisabled());
        out.addProperty("unlimited_reselect", safe.unlimitedReselect());
        return out;
    }

    /** 从 JSON 解析；缺字段回落默认值。 */
    public static Rules fromJson(JsonObject json) {
        if (json == null) {
            return Rules.DEFAULT;
        }
        return new Rules(
                JsonReads.boolOr(json, "raid_enabled", DEFAULT_RAID_ENABLED),
                JsonReads.boolOr(json, "home_takeover", DEFAULT_HOME_TAKEOVER),
                JsonReads.boolOr(json, "special_ops_disabled", DEFAULT_SPECIAL_OPS_DISABLED),
                JsonReads.boolOr(json, "unlimited_reselect", DEFAULT_UNLIMITED_RESELECT));
    }
}
