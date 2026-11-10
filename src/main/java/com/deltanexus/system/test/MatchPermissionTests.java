package com.deltanexus.system.test;

import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.core.MatchPermissions;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.server.DnGate;
import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 战局内禁用权限九类回归测试（0.6.0Beta B3，{@code docs/0.6.0REBUILD-PLAN.md} §5 第 6/7/15/22 条）。
 *
 * <p>覆盖四层：</p>
 * <ol>
 *   <li><b>纯逻辑</b>：出厂默认、三态覆盖的优先级（覆盖 &gt; 全局 &gt; 出厂）、键与下标互转；</li>
 *   <li><b>JSON 往返</b>：全局九键全写、覆盖只写已设置的位（未设置的必须能被全局改动穿透）；</li>
 *   <li><b>战局定义</b>：{@code match_permissions} 能进 {@link RaidDefinition#toJson()} 也能读回来，
 *       空覆盖时<b>不写该键</b>；</li>
 *   <li><b>全局配置</b>：{@link MatchGlobalConfig} 第五组规则（{@code match_permissions}）的读写往返。</li>
 * </ol>
 *
 * <p><b>本类不写真实 {@code run/config/}</b>：{@link MatchGlobalConfig} 一律走
 * {@code writeDefaultIfMissing(Path)} / {@code reload(Path)} 的临时文件重载，测完删除并复位。</p>
 */
public final class MatchPermissionTests {

    /** GameTest 需要实例化测试类，因此构造器必须公有。 */
    public MatchPermissionTests() {
    }

    /** 注册到 GameTest 注册表（由 {@code DeltaNexus} 构造器接线）。 */
    public static void register() {
        GameTestRegistry.register(MatchPermissionTests.class);
    }

    // ------------------------------------------------------------------
    // 一、纯逻辑
    // ------------------------------------------------------------------

    /**
     * 出厂默认 = §5 第 6 条：战局内禁四类（仓库 / 工作台 / 交易行 / 卡包编辑），其余允许。
     *
     * <p>这条一旦被改，等于静默放宽了战局限制，所以逐位断言。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void factoryDefaultsDenyFour(GameTestHelper helper) {
        check(helper, MatchPermissions.COUNT == 9, "九类：COUNT 应为 9，实际 " + MatchPermissions.COUNT);
        check(helper, MatchPermissions.KEYS.length == MatchPermissions.COUNT,
                "KEYS 长度应等于 COUNT");
        check(helper, MatchPermissions.factoryAllowed().length == MatchPermissions.COUNT,
                "factoryAllowed() 长度应等于 COUNT");

        check(helper, !MatchPermissions.factoryAllows(MatchPermissions.WAREHOUSE), "出厂应禁仓库");
        check(helper, !MatchPermissions.factoryAllows(MatchPermissions.WORKBENCH), "出厂应禁工作台");
        check(helper, MatchPermissions.factoryAllows(MatchPermissions.SPECIAL), "出厂应允许特勤处");
        check(helper, MatchPermissions.factoryAllows(MatchPermissions.SAFE_BOX), "出厂应允许安全箱");
        check(helper, !MatchPermissions.factoryAllows(MatchPermissions.TRADE), "出厂应禁交易行");
        check(helper, MatchPermissions.factoryAllows(MatchPermissions.GEAR), "出厂应允许胸挂背包");
        check(helper, MatchPermissions.factoryAllows(MatchPermissions.MATCH_PLAY), "出厂应允许进入战局位");
        check(helper, MatchPermissions.factoryAllows(MatchPermissions.MATCH_ADMIN), "出厂应允许战局管理位");
        check(helper, !MatchPermissions.factoryAllows(MatchPermissions.KEY_PACK_EDIT), "出厂应禁卡包编辑");

        // 越界一律收紧
        check(helper, !MatchPermissions.factoryAllows(-1), "越界下标应返回 false");
        check(helper, !MatchPermissions.factoryAllows(MatchPermissions.COUNT), "越界下标应返回 false");

        // 键与下标互转
        for (int i = 0; i < MatchPermissions.COUNT; i++) {
            String key = MatchPermissions.keyOf(i);
            check(helper, MatchPermissions.indexOf(key) == i, "键 " + key + " 应能还原成下标 " + i);
        }
        check(helper, MatchPermissions.indexOf(" WAREHOUSE ") == MatchPermissions.WAREHOUSE,
                "indexOf 应容忍空白与大小写");
        check(helper, MatchPermissions.indexOf("nope") == -1, "未知键应返回 -1");
        check(helper, "?".equals(MatchPermissions.keyOf(99)), "越界 keyOf 应返回 ?");

        helper.succeed();
    }

    /**
     * 三态覆盖的优先级：战局覆盖 &gt; 全局 &gt; 出厂默认。
     *
     * <p>这是整个 B3 的核心语义，也是 {@link DnGate} 第三层判定的依据。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void overrideBeatsGlobalBeatsFactory(GameTestHelper helper) {
        // 全局把仓库放开（出厂是禁）
        boolean[] globalValues = MatchPermissions.factoryAllowed();
        globalValues[MatchPermissions.WAREHOUSE] = true;
        MatchPermissions.Global global = new MatchPermissions.Global(globalValues);
        check(helper, global.allows(MatchPermissions.WAREHOUSE), "全局放开后 allows 应为 true");

        // 无覆盖 → 跟全局
        check(helper, MatchPermissions.allows(global, MatchPermissions.Override.EMPTY,
                        MatchPermissions.WAREHOUSE),
                "无覆盖时应跟随全局（允许）");
        check(helper, MatchPermissions.allows(null, null, MatchPermissions.WAREHOUSE) == false,
                "全局与覆盖都为空时应回落到出厂默认（仓库禁）");

        // 覆盖收紧 → 覆盖优先
        MatchPermissions.Override deny = MatchPermissions.Override.EMPTY
                .with(MatchPermissions.WAREHOUSE, Boolean.FALSE);
        check(helper, !MatchPermissions.allows(global, deny, MatchPermissions.WAREHOUSE),
                "覆盖为 false 时应压过全局的允许");
        check(helper, !deny.isEmpty(), "设置过一位的覆盖不应为空");

        // 覆盖放宽 → 也只能放宽到「允许」，不能越过玩家级权限（那层由 DnGate 的 canOpen 负责）
        MatchPermissions.Override allow = MatchPermissions.Override.EMPTY
                .with(MatchPermissions.TRADE, Boolean.TRUE);
        check(helper, MatchPermissions.allows(null, allow, MatchPermissions.TRADE),
                "覆盖为 true 时应压过出厂的禁止");

        // 不可变性：with 返回新实例，原实例不变
        MatchPermissions.Override base = MatchPermissions.Override.EMPTY;
        base.with(MatchPermissions.TRADE, Boolean.TRUE);
        check(helper, base.isEmpty(), "with 不应修改原实例");
        check(helper, base.at(MatchPermissions.TRADE) == null, "原实例该位应仍为 null");
        check(helper, base.at(-1) == null && base.at(MatchPermissions.COUNT) == null,
                "越界 at 应返回 null");

        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 二、JSON 往返
    // ------------------------------------------------------------------

    /**
     * 全局九键全写；缺键逐位回落出厂默认（老配置文件没有这一段时必须安全）。
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void globalJsonWritesAllNineAndFallsBack(GameTestHelper helper) {
        boolean[] values = MatchPermissions.factoryAllowed();
        values[MatchPermissions.TRADE] = true; // 故意与出厂相反
        MatchPermissions.Global written = new MatchPermissions.Global(values);
        JsonObject json = MatchPermissions.globalToJson(written);

        check(helper, json.size() == MatchPermissions.COUNT,
                "全局应写满九键，实际 " + json.size());
        for (String key : MatchPermissions.KEYS) {
            check(helper, json.has(key), "全局 JSON 缺键 " + key);
        }

        MatchPermissions.Global read = MatchPermissions.globalFromJson(json);
        for (int i = 0; i < MatchPermissions.COUNT; i++) {
            check(helper, read.allows(i) == written.allows(i),
                    "第 " + i + " 位往返不一致：" + read.allows(i) + " vs " + written.allows(i));
        }

        // 缺键 → 出厂默认（交易行回到禁止）
        MatchPermissions.Global empty = MatchPermissions.globalFromJson(new JsonObject());
        check(helper, !empty.allows(MatchPermissions.TRADE),
                "缺键时应回落出厂默认（交易行禁）");
        check(helper, empty.allows(MatchPermissions.SAFE_BOX),
                "缺键时应回落出厂默认（安全箱允许）");
        check(helper, !MatchPermissions.globalFromJson(null).allows(MatchPermissions.WAREHOUSE),
                "null 入参应按出厂默认处理");

        // 长度不足的数组要被补齐（防旧存档/手改 JSON）
        MatchPermissions.Global shorted = new MatchPermissions.Global(new boolean[]{true});
        check(helper, shorted.allows(0), "第 0 位应保留传入值");
        check(helper, !shorted.allows(MatchPermissions.KEY_PACK_EDIT),
                "缺失的位应回落出厂默认");

        helper.succeed();
    }

    /**
     * 战局覆盖只写已设置的位——这是「全局改动能穿透到没单独配置的战局」的前提。
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void overrideJsonWritesOnlySetBits(GameTestHelper helper) {
        MatchPermissions.Override override = MatchPermissions.Override.EMPTY
                .with(MatchPermissions.WAREHOUSE, Boolean.TRUE)
                .with(MatchPermissions.TRADE, Boolean.FALSE);
        JsonObject json = MatchPermissions.overrideToJson(override);

        check(helper, json.size() == 2, "覆盖应只写 2 个键，实际 " + json.size());
        check(helper, json.has("warehouse") && json.has("trade"), "覆盖键名不对：" + json);
        check(helper, !json.has("safe_box"), "未覆盖的位不应写盘");

        MatchPermissions.Override read = MatchPermissions.overrideFromJson(json);
        check(helper, Boolean.TRUE.equals(read.at(MatchPermissions.WAREHOUSE)), "仓库覆盖往返丢了");
        check(helper, Boolean.FALSE.equals(read.at(MatchPermissions.TRADE)), "交易行覆盖往返丢了");
        check(helper, read.at(MatchPermissions.SAFE_BOX) == null, "未覆盖的位读回来应为 null");

        // 空 / null → EMPTY
        check(helper, MatchPermissions.overrideFromJson(new JsonObject()).isEmpty(),
                "空对象应解析为 EMPTY");
        check(helper, MatchPermissions.overrideFromJson(null).isEmpty(), "null 应解析为 EMPTY");
        check(helper, MatchPermissions.overrideToJson(null).size() == 0, "null 应写出空对象");
        check(helper, MatchPermissions.overrideToJson(MatchPermissions.Override.EMPTY).size() == 0,
                "EMPTY 应写出空对象");

        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 三、战局定义
    // ------------------------------------------------------------------

    /**
     * {@code match_permissions} 能进战局定义的 JSON，也能读回来；空覆盖时<b>不写该键</b>。
     *
     * <p>「空覆盖不写键」很关键：写了空对象等于把这一战局钉死在当前全局值上，
     * 以后管理员改全局，这个战局不会跟着变。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raidDefinitionCarriesPermissions(GameTestHelper helper) {
        // ① 带覆盖的定义
        JsonObject json = RaidDefinition.defaultJson("permcase", true);
        JsonObject perms = new JsonObject();
        perms.addProperty("warehouse", true);
        perms.addProperty("trade", true);
        json.add(MatchPermissions.JSON_KEY, perms);

        RaidDefinition def = RaidDefinition.fromJson(json, "permcase");
        check(helper, def != null, "带 match_permissions 的定义应能解析");
        if (def == null) {
            return;
        }
        check(helper, Boolean.TRUE.equals(def.permissions().at(MatchPermissions.WAREHOUSE)),
                "仓库覆盖未读入");
        check(helper, Boolean.TRUE.equals(def.permissions().at(MatchPermissions.TRADE)),
                "交易行覆盖未读入");
        check(helper, def.permissions().at(MatchPermissions.SAFE_BOX) == null,
                "未配置的位应为 null（跟随全局）");

        // 生效值：覆盖优先
        check(helper, def.permitsInMatch(MatchPermissions.WAREHOUSE),
                "覆盖为 true 时 permitsInMatch 应为 true");
        check(helper, def.permitsInMatch(MatchPermissions.TRADE),
                "覆盖为 true 时 permitsInMatch 应为 true");
        check(helper, !def.permitsInMatch(MatchPermissions.KEY_PACK_EDIT),
                "未覆盖的位应跟随全局/出厂（卡包编辑禁）");

        // toJson 保留覆盖
        JsonObject back = def.toJson();
        check(helper, back.has(MatchPermissions.JSON_KEY), "toJson 应保留 match_permissions");
        JsonObject backPerms = back.getAsJsonObject(MatchPermissions.JSON_KEY);
        check(helper, backPerms.size() == 2, "toJson 只应写已覆盖的两位，实际 " + backPerms.size());

        // ② 无覆盖的定义：不写该键
        RaidDefinition plain = RaidDefinition.fromJson(
                RaidDefinition.defaultJson("plaincase", true), "plaincase");
        check(helper, plain != null, "无覆盖的定义应能解析");
        if (plain == null) {
            return;
        }
        check(helper, plain.permissions().isEmpty(), "无覆盖时 permissions 应为空");
        check(helper, !plain.toJson().has(MatchPermissions.JSON_KEY),
                "空覆盖不应写出 match_permissions 键（否则全局改动传不下去）");

        // ③ null 定义不炸
        check(helper, RaidDefinition.fromJson(null, "x") == null, "null 入参应返回 null");

        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 四、全局配置第五组
    // ------------------------------------------------------------------

    /**
     * {@link MatchGlobalConfig} 的第五组规则：{@code match_permissions} 读写往返 + 老文件回落。
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void globalConfigCarriesFifthGroup(GameTestHelper helper) {
        Path file = tempFile("b3-global");
        try {
            // ① 默认写出：必须包含 match_permissions，且等于出厂默认
            MatchGlobalConfig.writeDefaultIfMissing(file);
            check(helper, Files.exists(file), "默认 global.json 应被写出");
            JsonObject written = readJson(file);
            check(helper, written != null && written.has(MatchPermissions.JSON_KEY),
                    "默认 global.json 应包含 match_permissions");
            if (written == null || !written.has(MatchPermissions.JSON_KEY)) {
                return;
            }
            JsonObject perms = written.getAsJsonObject(MatchPermissions.JSON_KEY);
            check(helper, perms.size() == MatchPermissions.COUNT,
                    "默认 match_permissions 应写满九键，实际 " + perms.size());
            check(helper, !perms.get("warehouse").getAsBoolean(), "默认应禁仓库");
            check(helper, !perms.get("key_pack_edit").getAsBoolean(), "默认应禁卡包编辑");

            // ② 改一位再重载
            perms.addProperty("warehouse", true);
            com.deltanexus.system.config.JsonConfigWriter.writeJsonNow(file, written);
            MatchGlobalConfig reloaded = MatchGlobalConfig.reload(file);
            check(helper, reloaded != null, "重载应返回实例");
            if (reloaded == null) {
                return;
            }
            check(helper, reloaded.permissions().allows(MatchPermissions.WAREHOUSE),
                    "重载后仓库应允许");
            check(helper, !reloaded.permissions().allows(MatchPermissions.TRADE),
                    "未改动的位应保持出厂默认（交易行禁）");

            // ③ 老文件（没有 match_permissions）→ 出厂默认，不抛异常
            JsonObject legacy = new JsonObject();
            legacy.add("raid", new JsonObject());
            com.deltanexus.system.config.JsonConfigWriter.writeJsonNow(file, legacy);
            MatchGlobalConfig fromLegacy = MatchGlobalConfig.reload(file);
            check(helper, fromLegacy != null, "老文件应能解析");
            if (fromLegacy != null) {
                check(helper, !fromLegacy.permissions().allows(MatchPermissions.WAREHOUSE),
                        "老文件缺 match_permissions 时应回落出厂默认（仓库禁）");
                check(helper, fromLegacy.permissions().allows(MatchPermissions.SAFE_BOX),
                        "老文件缺 match_permissions 时应回落出厂默认（安全箱允许）");
            }
        } finally {
            try {
                Files.deleteIfExists(file);
            } catch (IOException ignored) {
                // 清理失败不影响断言
            }
            MatchGlobalConfig.reload(file);
        }

        helper.succeed();
    }

    /**
     * 不在战局里时 {@link DnGate#inMatchAllowed} 一律放行（包括 null 玩家）。
     *
     * <p>这条是安全底线：判定写错会让没进战局的玩家平白丢功能。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void gateAllowsOutsideMatch(GameTestHelper helper) {
        check(helper, DnGate.inMatchAllowed(null, MatchPermissions.WAREHOUSE),
                "null 玩家应放行");
        check(helper, DnGate.inMatchAllowed(null, MatchPermissions.KEY_PACK_EDIT),
                "null 玩家应放行（含卡包编辑）");
        check(helper, DnGate.inMatchAllowed(null, -1), "越界下标在无玩家时应放行");
        check(helper, DnGate.inMatchAllowed(null, 999), "越界下标在无玩家时应放行");

        // 每个 Feature 都要能映射到一个合法下标
        for (DnGate.Feature feature : DnGate.Feature.values()) {
            int index = feature.matchIndex();
            check(helper, index >= 0 && index < MatchPermissions.COUNT,
                    "Feature " + feature + " 的 matchIndex 越界：" + index);
        }

        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static Path tempFile(String name) {
        try {
            Path build = Path.of("build");
            Files.createDirectories(build);
            Path dir = Files.createTempDirectory(build, "tmp-" + name + "-");
            return dir.resolve("global.json");
        } catch (IOException e) {
            throw new IllegalStateException("无法创建临时测试目录", e);
        }
    }

    private static JsonObject readJson(Path file) {
        try {
            String text = Files.readString(file, java.nio.charset.StandardCharsets.UTF_8);
            return com.google.gson.JsonParser.parseString(text).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static void check(GameTestHelper helper, boolean ok, String message) {
        if (!ok) {
            helper.fail(message);
        }
    }
}
