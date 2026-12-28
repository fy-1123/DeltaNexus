package com.deltanexus.system.test;

import com.deltanexus.system.config.schema.CfgField;
import com.deltanexus.system.config.schema.CfgFieldType;
import com.deltanexus.system.config.schema.CfgJsonPath;
import com.deltanexus.system.config.schema.CfgSchema;
import com.deltanexus.system.config.schema.CfgSchemaDiff;
import com.deltanexus.system.config.schema.CfgSchemaJson;
import com.deltanexus.system.config.schema.CfgSchemaProvider;
import com.deltanexus.system.config.schema.CfgSchemas;
import com.deltanexus.system.config.schema.CfgSuggests;
import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchEvents;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * B7 通用配置编辑器回归（用户 m02161「实现游戏内可视化UI配置，覆盖95%以上的配置」）。
 *
 * <p>守的是五件事：</p>
 * <ol>
 *   <li><b>16 个配置页都在</b>：{@link CfgSchemas#pageIds()} 的每一项都必须能拿到非空 schema，
 *       且 schema 的 id 与请求的 id 一致（防止复制粘贴时漏改 id）；</li>
 *   <li><b>覆盖率够 95%</b>：每页「schema 能编辑的叶子数」对「默认配置里实际存在的叶子数」
 *       必须 ≥95%——这是用户硬指标的自动化证据，不是口头承诺；</li>
 *   <li><b>schema 的 JSON 往返不丢信息</b>：{@link CfgSchemaJson} 编码再解码后，字段数、类型、
 *       范围、枚举选项、子字段都必须一致（网络传输就是走这条路径）；</li>
 *   <li><b>diff 只产出真改动</b>：草稿没动时 diff 必须为空；改一个布尔只产出那一条；
 *       数组增删不算值改动；</li>
 *   <li><b>路径工具正确</b>：{@link CfgJsonPath} 的读写、数组下标、字典键、clamp 夹取都符合约定
 *       （这是保存链路的底座，错了会把坏值写进配置文件）。</li>
 * </ol>
 *
 * <p>全部是纯逻辑断言，不碰文件系统、不碰网络、不建方块，因此不依赖世界状态。</p>
 */
public class B7ConfigSchemaTests {

    public static void register() {
        GameTestRegistry.register(B7ConfigSchemaTests.class);
    }

    // ---------------------------------------------------------------- 1. 18 个页面

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void everyPageHasSchema(GameTestHelper helper) {
        List<String> ids = CfgSchemas.pageIds();
        // B12-A（用户 m14724）：ballistic / magazines 两页随子弹分级与弹甲系统一起删除，18 → 16。
        // B13-A（用户 m18615）：bomb 页随爆破系统一起删除，16 → 15。
        // B14-B（用户 m21880）：新增 botpresets 页（人机预设库），15 → 16。
        // 0.6.28：刷怪器重构新增 spawner / spawngroups 两页（只读配置页），16 → 18。
        if (ids.size() != 18) {
            helper.fail("应有 18 个配置页，实际 " + ids.size());
            return;
        }
        Set<String> seen = new HashSet<>();
        for (String id : ids) {
            if (!seen.add(id)) {
                helper.fail("配置页 id 重复：" + id);
                return;
            }
            CfgSchema schema = CfgSchemas.byPage(id);
            if (schema == null) {
                helper.fail("配置页没有 schema：" + id);
                return;
            }
            if (!schema.id().equals(id)) {
                helper.fail("配置页 id 与 schema.id 不一致：" + id + " vs " + schema.id());
                return;
            }
            if (schema.fields().isEmpty()) {
                helper.fail("配置页字段为空：" + id);
                return;
            }
            if (schema.module() == null || schema.module().isBlank()) {
                helper.fail("配置页没有模块：" + id);
                return;
            }
            if (schema.file() == null || schema.file().isBlank()) {
                helper.fail("配置页没有文件名：" + id);
                return;
            }
        }
        // 未知页必须返回 null（客户端据此报「未知配置页」，而不是崩）
        if (CfgSchemas.byPage("no_such_page") != null) {
            helper.fail("未知配置页应返回 null");
            return;
        }
        if (CfgSchemas.byPage(null) != null) {
            helper.fail("null 配置页应返回 null");
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 2. 覆盖率

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void coverageAtLeast95Percent(GameTestHelper helper) {
        StringBuilder report = new StringBuilder();
        StringBuilder offenders = new StringBuilder();
        int totalCovered = 0;
        int totalPaths = 0;
        int bad = 0;
        for (String id : CfgSchemas.pageIds()) {
            CfgSchema schema = CfgSchemas.byPage(id);
            if (schema == null) {
                helper.fail("配置页没有 schema：" + id);
                return;
            }
            JsonObject defaults = CfgSchemaProvider.snapshot(id, "");
            CfgSchemaDiff.Coverage coverage = CfgSchemaDiff.coverage(schema.fields(), defaults);
            if (coverage.total() <= 0) {
                // 30 期批次 3：每页都有默认骨架了，空对象说明 defaultFor 没接上
                helper.fail("配置页默认快照为空，无法判断覆盖率：" + id);
                return;
            }
            totalCovered += coverage.covered();
            totalPaths += coverage.total();
            report.append(id).append('=').append(String.format("%.2f", coverage.ratio())).append(' ');
            if (coverage.ratio() < 0.95D) {
                bad++;
                offenders.append(id).append('(').append(coverage.covered())
                        .append('/').append(coverage.total()).append(" 未覆盖 ")
                        .append(coverage.uncovered()).append(") ");
            }
        }
        if (totalPaths == 0) {
            helper.fail("所有配置页的实际键路径数都是 0，覆盖率无从判断");
            return;
        }
        double overall = (double) totalCovered / totalPaths;
        if (bad > 0 || overall < 0.95D) {
            // 一次报全，避免改一页跑一轮
            helper.fail("配置覆盖率不足：总体 " + String.format("%.2f", overall)
                    + "（" + totalCovered + " / " + totalPaths + "），"
                    + bad + " 页低于 95%：" + offenders + "｜明细：" + report);
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 3. schema JSON 往返

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void schemaJsonRoundTrips(GameTestHelper helper) {
        for (String id : CfgSchemas.pageIds()) {
            CfgSchema original = CfgSchemas.byPage(id);
            if (original == null) {
                helper.fail("配置页没有 schema：" + id);
                return;
            }
            JsonObject encoded = CfgSchemaJson.encode(original);
            CfgSchema decoded = CfgSchemaJson.decode(encoded);
            if (!decoded.id().equals(original.id())) {
                helper.fail("schema id 往返丢失：" + original.id() + " -> " + decoded.id());
                return;
            }
            if (!decoded.module().equals(original.module())) {
                helper.fail("schema module 往返丢失：" + original.id());
                return;
            }
            if (!decoded.file().equals(original.file())) {
                helper.fail("schema file 往返丢失：" + original.id());
                return;
            }
            if (decoded.fields().size() != original.fields().size()) {
                helper.fail("schema 顶层字段数往返不一致：" + original.id()
                        + " " + original.fields().size() + " -> " + decoded.fields().size());
                return;
            }
            if (decoded.fieldCount() != original.fieldCount()) {
                helper.fail("schema 递归字段数往返不一致：" + original.id()
                        + " " + original.fieldCount() + " -> " + decoded.fieldCount());
                return;
            }
            if (!sameShape(original.fields(), decoded.fields())) {
                helper.fail("schema 字段结构往返不一致：" + original.id());
                return;
            }
        }
        helper.succeed();
    }

    /** 逐字段比对「类型 / 路径 / 枚举选项 / 范围 / 子字段」是否一致。 */
    private static boolean sameShape(List<CfgField> a, List<CfgField> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            CfgField left = a.get(i);
            CfgField right = b.get(i);
            if (left.type() != right.type()) {
                return false;
            }
            if (!left.path().equals(right.path())) {
                return false;
            }
            if (!left.options().equals(right.options())) {
                return false;
            }
            if (!java.util.Objects.equals(left.min(), right.min())
                    || !java.util.Objects.equals(left.max(), right.max())) {
                return false;
            }
            if (left.multiline() != right.multiline()) {
                return false;
            }
            if (!sameShape(left.children(), right.children())) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- 4. diff

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void diffFindsOnlyRealChanges(GameTestHelper helper) {
        List<CfgField> fields = new ArrayList<>();
        fields.add(CfgField.bool("enabled", "enabled", "k.enabled"));
        fields.add(CfgField.integer("seconds", "seconds", "k.seconds", null, 0, 100));
        fields.add(CfgField.text("name", "name", "k.name"));

        JsonObject original = new JsonObject();
        original.addProperty("enabled", true);
        original.addProperty("seconds", 30);
        original.addProperty("name", "alpha");

        // ① 没改动 → 空清单
        List<CfgSchemaProvider.Edit> none = CfgSchemaDiff.diff(fields, original, original.deepCopy());
        if (!none.isEmpty()) {
            helper.fail("没有改动时 diff 应为空，实际 " + none.size() + " 条");
            return;
        }

        // ② 改一个布尔 → 恰好一条，且路径/值都对
        JsonObject draft = original.deepCopy();
        draft.addProperty("enabled", false);
        List<CfgSchemaProvider.Edit> one = CfgSchemaDiff.diff(fields, original, draft);
        if (one.size() != 1) {
            helper.fail("改一个布尔应产出 1 条改动，实际 " + one.size());
            return;
        }
        if (!one.get(0).path().equals("enabled") || !"false".equals(one.get(0).value())) {
            helper.fail("改动路径/值不对：" + one.get(0).path() + " = " + one.get(0).value());
            return;
        }

        // ③ 改三个 → 三条
        JsonObject draft3 = original.deepCopy();
        draft3.addProperty("enabled", false);
        draft3.addProperty("seconds", 45);
        draft3.addProperty("name", "beta");
        if (CfgSchemaDiff.diff(fields, original, draft3).size() != 3) {
            helper.fail("改三个字段应产出 3 条改动");
            return;
        }

        // ④ 数组元素：同下标下的值变化要能抓到
        List<CfgField> listFields = new ArrayList<>();
        listFields.add(CfgField.list("spawns", "spawns", "k.spawns", null,
                CfgField.object(null, "spawns", null, null, List.of(
                        CfgField.decimal("x", "spawns.x", "k.x", null, null, null)))));
        JsonObject listOriginal = new JsonObject();
        JsonArray spawns = new JsonArray();
        JsonObject first = new JsonObject();
        first.addProperty("x", 1.0D);
        spawns.add(first);
        listOriginal.add("spawns", spawns);
        JsonObject listDraft = listOriginal.deepCopy();
        listDraft.getAsJsonArray("spawns").get(0).getAsJsonObject().addProperty("x", 2.5D);
        List<CfgSchemaProvider.Edit> listEdits = CfgSchemaDiff.diff(listFields, listOriginal, listDraft);
        if (listEdits.size() != 1 || !listEdits.get(0).path().equals("spawns[0].x")) {
            helper.fail("数组元素改动路径应为 spawns[0].x，实际 "
                    + (listEdits.isEmpty() ? "空" : listEdits.get(0).path()));
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 5. 路径工具

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void jsonPathBasics(GameTestHelper helper) {
        JsonObject root = new JsonObject();
        // ① 中途缺失的对象自动建
        CfgJsonPath.set(root, "a.b.c", new JsonPrimitive(7));
        if (!root.has("a") || !root.getAsJsonObject("a").has("b")) {
            helper.fail("set 应自动建中途对象");
            return;
        }
        if (CfgJsonPath.getInt(root, "a.b.c", -1) != 7) {
            helper.fail("嵌套路径读取失败");
            return;
        }
        // ② 空路径 = 原地替换根（只接受对象；保持 root 引用不变，调用方手里的引用照样有效）
        JsonObject replacement = new JsonObject();
        replacement.addProperty("only", 1);
        if (!CfgJsonPath.set(root, "", replacement)) {
            helper.fail("空路径写对象应成功");
            return;
        }
        if (!root.has("only") || root.has("a")) {
            helper.fail("空路径应原地清空并灌入新对象");
            return;
        }
        // ③ 数组追加 + 删除
        JsonObject listRoot = new JsonObject();
        int index = CfgJsonPath.appendElement(listRoot, "items", true);
        if (index != 0 || CfgJsonPath.arraySize(listRoot, "items") != 1) {
            helper.fail("appendElement 应返回 0 且长度变 1，实际 " + index);
            return;
        }
        CfgJsonPath.appendElement(listRoot, "items", true);
        if (CfgJsonPath.arraySize(listRoot, "items") != 2) {
            helper.fail("第二次 append 后长度应为 2");
            return;
        }
        if (!CfgJsonPath.removeElement(listRoot, "items", 0)) {
            helper.fail("removeElement(0) 应成功");
            return;
        }
        if (CfgJsonPath.arraySize(listRoot, "items") != 1) {
            helper.fail("删除后长度应为 1");
            return;
        }
        // ④ 字典增删
        JsonObject mapRoot = new JsonObject();
        if (!CfgJsonPath.putMapKey(mapRoot, "map", "k1", new JsonPrimitive(1))) {
            helper.fail("putMapKey 应成功");
            return;
        }
        if (CfgJsonPath.putMapKey(mapRoot, "map", "k1", new JsonPrimitive(2))) {
            helper.fail("重复键不应覆盖");
            return;
        }
        if (CfgJsonPath.mapKeys(mapRoot, "map").size() != 1) {
            helper.fail("字典应有 1 个键");
            return;
        }
        if (!CfgJsonPath.removeMapKey(mapRoot, "map", "k1") || !CfgJsonPath.mapKeys(mapRoot, "map").isEmpty()) {
            helper.fail("removeMapKey 应删掉键");
            return;
        }
        // ⑤ clamp：整数夹到 min/max
        CfgField ranged = CfgField.integer("n", "n", "k.n", null, 10, 20);
        if (CfgJsonPath.getInt(new JsonObject(), "n", 0) != 0) {
            helper.fail("缺失键应回落默认值");
            return;
        }
        var clamped = CfgJsonPath.clamp(ranged, new JsonPrimitive(999));
        if (clamped.getAsInt() != 20) {
            helper.fail("clamp 上限应为 20，实际 " + clamped.getAsInt());
            return;
        }
        var clampedLow = CfgJsonPath.clamp(ranged, new JsonPrimitive(-5));
        if (clampedLow.getAsInt() != 10) {
            helper.fail("clamp 下限应为 10，实际 " + clampedLow.getAsInt());
            return;
        }
        // ⑥ 字符串形式：整数不带 .0
        if (!CfgSchemaDiff.textOf(new JsonPrimitive(3)).equals("3")) {
            helper.fail("整数转字符串应为 3");
            return;
        }
        if (!CfgSchemaDiff.textOf(new JsonPrimitive(2.5D)).equals("2.5")) {
            helper.fail("小数转字符串应为 2.5");
            return;
        }
        if (!CfgSchemaDiff.textOf(null).isEmpty()) {
            helper.fail("null 转字符串应为空串");
            return;
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 6. 世界规则页覆盖全部功能位

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldRulesPageCoversAllFeatures(GameTestHelper helper) {
        CfgSchema schema = CfgSchemas.byPage("worldrules");
        if (schema == null) {
            helper.fail("worldrules 页没有 schema");
            return;
        }
        // default 对象下必须有全部功能位（B12-A 删掉 BALLISTIC / BULLET 后是 15 位）
        CfgField defaultField = null;
        for (CfgField field : schema.fields()) {
            if ("default".equals(field.key())) {
                defaultField = field;
                break;
            }
        }
        if (defaultField == null) {
            helper.fail("worldrules 页缺少 default 字段");
            return;
        }
        if (defaultField.type() != CfgFieldType.OBJECT) {
            helper.fail("worldrules 的 default 应是对象，实际 " + defaultField.type());
            return;
        }
        if (defaultField.children().size() != WorldFeature.values().length) {
            helper.fail("worldrules 应有 " + WorldFeature.values().length + " 个开关，实际 "
                    + defaultField.children().size());
            return;
        }
        Set<String> keys = new HashSet<>();
        for (CfgField child : defaultField.children()) {
            if (child.type() != CfgFieldType.BOOL) {
                helper.fail("世界规则开关必须是布尔：" + child.key());
                return;
            }
            if (!keys.add(child.key())) {
                helper.fail("世界规则开关重复：" + child.key());
                return;
            }
        }
        for (WorldFeature feature : WorldFeature.values()) {
            if (!keys.contains(feature.id())) {
                helper.fail("世界规则页缺少开关：" + feature.id());
                return;
            }
        }
        helper.succeed();
    }

    // ---------------------------------------------------------------- 7. B10 空 fileId 语义

    /**
     * B10 回归：请求时不指定文件 = 「让服务端挑第一个」，回执里的具体文件名必须被认下来。
     *
     * <p><b>这个 bug 真实发生过</b>（用户 m04939 截图）：{@code C2SCfgRequestPacket#handle}
     * 把空 fileId 换成该页第一个文件名后回包，客户端手里还是空串，严格比对永远不相等 →
     * 多文件页（{@code raid}）界面卡在「正在读取…」并报「收到的快照不是当前页」，
     * 一个字段都不渲染；即使强行打开，保存时也会带着空 fileId 发出去被
     * {@code CfgSchemaProvider.resolve} 判成「配置文件路径不合法」。</p>
     *
     * <p>守的是三条语义：① 空 file = 只比页 id；② 非空 file 仍要精确比（防快速切页时旧回执盖新页）；
     * ③ 没收到过快照时一律 false。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void emptyFileIdMeansServerPicks(GameTestHelper helper) {
        com.deltanexus.system.client.config.ClientCfgState.clear();

        if (com.deltanexus.system.client.config.ClientCfgState.matches("raid", "")) {
            helper.fail("没收到快照时 matches 必须是 false");
            return;
        }

        // 服务端把空 fileId 解析成了 example.json
        com.deltanexus.system.client.config.ClientCfgState.set(
                "raid", "example", new JsonObject(), new JsonObject(), List.of("example"));

        if (!com.deltanexus.system.client.config.ClientCfgState.matches("raid", "")) {
            helper.fail("file 为空应只比页 id（服务端替客户端挑了 example）");
            return;
        }
        if (!com.deltanexus.system.client.config.ClientCfgState.matches("raid", "example")) {
            helper.fail("file 精确匹配必须成立");
            return;
        }
        if (com.deltanexus.system.client.config.ClientCfgState.matches("raid", "other")) {
            helper.fail("file 不匹配时必须为 false（防旧回执盖新页）");
            return;
        }
        if (com.deltanexus.system.client.config.ClientCfgState.matches("extract", "")) {
            helper.fail("页 id 不匹配时必须为 false");
            return;
        }
        if (!"example".equals(com.deltanexus.system.client.config.ClientCfgState.fileId())) {
            helper.fail("回执里的 fileId 应原样保留，供界面认下来");
            return;
        }
        com.deltanexus.system.client.config.ClientCfgState.clear();
        helper.succeed();
    }

    /**
     * 标量数组 / 字典值的路径重挂必须「父路径即最终路径」，不能再拼一层。
     *
     * <p>旧实现无条件取「最后一个点之后的叶子名」，对 {@code extract_points[0]} 这种
     * 没有点的声明路径会拼出 {@code extract_points[0].extract_points[0]}，
     * 读永远 null、写会新建幽灵键。所有标量数组的取值都因此失效。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void rebasePathHandlesScalarAndObjectElements(GameTestHelper helper) {
        // ① 对象元素下的子字段：取叶子名拼到父路径
        if (!"spawns[3].x".equals(CfgJsonPath.rebasePath("spawns[0].x", "spawns[3]"))) {
            helper.fail("对象元素子字段应拼成 spawns[3].x，实际 "
                    + CfgJsonPath.rebasePath("spawns[0].x", "spawns[3]"));
            return;
        }
        // ② 标量元素自身：父路径即最终路径
        if (!"extract_points[2]".equals(CfgJsonPath.rebasePath("extract_points[0]", "extract_points[2]"))) {
            helper.fail("标量元素不应再拼一层，实际 "
                    + CfgJsonPath.rebasePath("extract_points[0]", "extract_points[2]"));
            return;
        }
        // ③ 字典的值是标量：父路径 = 容器 + 键
        if (!"by_id.minecraft:diamond".equals(CfgJsonPath.rebasePath("by_id[]", "by_id.minecraft:diamond"))) {
            helper.fail("字典标量值不应再拼一层，实际 "
                    + CfgJsonPath.rebasePath("by_id[]", "by_id.minecraft:diamond"));
            return;
        }
        // ④ 字典的值是对象：子字段仍取叶子名
        if (!"points.example.display_name".equals(
                CfgJsonPath.rebasePath("points.<id>.display_name", "points.example"))) {
            helper.fail("字典对象值的子字段应拼成 points.example.display_name");
            return;
        }
        // ⑤ 空父路径（根下的数组）：标量元素路径就是自己
        if (!"extract_points[0]".equals(CfgJsonPath.rebasePath("extract_points[0]", ""))) {
            helper.fail("空父路径时应保留元素自身路径");
            return;
        }

        // ⑥ 端到端：重挂后的路径必须真能读到值
        JsonObject root = new JsonObject();
        JsonArray arr = new JsonArray();
        arr.add("north_gate");
        arr.add("sewer");
        root.add("extract_points", arr);
        String path = CfgJsonPath.rebasePath("extract_points[0]", "extract_points[1]");
        if (!"sewer".equals(CfgJsonPath.getString(root, path, ""))) {
            helper.fail("重挂后的路径应能读到 sewer，实际读到 "
                    + CfgJsonPath.getString(root, path, "") + "（路径 " + path + "）");
            return;
        }
        helper.succeed();
    }

    /**
     * hooks 必须是字符串数组，不能声明成 text。
     *
     * <p>声明成 text 时编辑器把数组压成一行 JSON 展示，玩家一改就把数组替换成字符串，
     * 而 {@code RaidDefinition.stringList()} 只认数组、类型不符静默返回空表，
     * 往返校验也查不出来 → 保存后钩子命令全部消失且无提示。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raidHooksAreListsNotText(GameTestHelper helper) {
        CfgSchema schema = CfgSchemas.byPage("raid");
        if (schema == null) {
            helper.fail("raid 页没有 schema");
            return;
        }
        CfgField hooks = findField(schema.fields(), "hooks");
        if (hooks == null) {
            helper.fail("raid schema 缺 hooks 分组");
            return;
        }
        for (String name : List.of("on_join", "on_start", "on_extract", "on_death", "on_end")) {
            CfgField child = findField(hooks.children(), "hooks." + name);
            if (child == null) {
                helper.fail("hooks 缺字段 " + name);
                return;
            }
            if (child.type() != CfgFieldType.LIST) {
                helper.fail("hooks." + name + " 必须是 LIST（是 " + child.type()
                        + "）；声明成 STRING 会把数组替换成字符串并静默丢掉全部命令");
                return;
            }
        }
        helper.succeed();
    }

    /**
     * 配置文件里写出的每个顶层键，schema 都必须声明，否则编辑器改不了。
     *
     * <p>{@link CfgSchemaDiff#coverage} 的分母来自 schema，所以「schema 漏字段」
     * 不会拉低覆盖率——这是覆盖率指标的结构性盲区，用这条用例补上。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void raidSchemaCoversEveryWrittenKey(GameTestHelper helper) {
        CfgSchema schema = CfgSchemas.byPage("raid");
        if (schema == null) {
            helper.fail("raid 页没有 schema");
            return;
        }
        // 用真实配置文件（run/config/deltanexus/match/raids/ 下第一份）而不是内存默认值，
        // 这样连「玩家已经写进文件、但 schema 忘了声明」的键也能抓到。
        JsonObject actual = CfgSchemaProvider.snapshot("raid", "");
        if (actual == null) {
            helper.fail("读不到 raid 配置文件");
            return;
        }
        List<String> missing = new ArrayList<>();
        for (String key : actual.keySet()) {
            if (findField(schema.fields(), key) == null) {
                missing.add(key);
            }
        }
        if (!missing.isEmpty()) {
            helper.fail("raid 配置文件里有、schema 里没有的键（编辑器改不了）：" + missing);
            return;
        }
        helper.succeed();
    }

    /** 按 key 在字段树里找字段（先比 key，再比完整路径）。 */
    private static CfgField findField(List<CfgField> fields, String key) {
        for (CfgField field : fields) {
            if (key.equals(field.key()) || key.equals(field.path())) {
                return field;
            }
            CfgField nested = findField(field.children(), key);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    // ================================================================
    // B10e（用户 m06619）：占位符路径 / 撤离点规范化 / 开局倒计时
    // ================================================================

    /**
     * B10e 缺陷 1：schema 里字典值的子字段路径是<b>模板</b>（{@code points.<id>.shape}），
     * 客户端渲染时拼的是<b>真实键名</b>（{@code points.example.shape}）。
     *
     * <p>旧 {@code findField} 要求完全相等，于是保存时找不到字段 → 整批拒绝 →
     * 玩家看到「改成 cylinder 保存后又变回 box」。这条断言就是钉住「模板能匹配真实键名」。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void placeholderPathsMatchRealKeys(GameTestHelper helper) {
        // 必须匹配：占位符段吃任意非空段
        check(helper, "points.<id>.shape 应匹配 points.example.shape",
                com.deltanexus.system.config.schema.CfgSchemaProvider
                        .pathMatches("points.<id>.shape", "points.example.shape"));
        check(helper, "tables.<id>.loot_list[0] 应匹配 tables.barrel.loot_list[0]",
                com.deltanexus.system.config.schema.CfgSchemaProvider
                        .pathMatches("tables.<id>.loot_list[0]", "tables.barrel.loot_list[0]"));
        check(helper, "by_id.<id> 应匹配 by_id.minecraft:diamond",
                com.deltanexus.system.config.schema.CfgSchemaProvider
                        .pathMatches("by_id.<id>", "by_id.minecraft:diamond"));
        check(helper, "* 占位符应匹配任意段",
                com.deltanexus.system.config.schema.CfgSchemaProvider
                        .pathMatches("<id>.w", "custom_size.w"));

        // 不能匹配：段数不同（否则子字段会被写到父对象上）
        check(helper, "段数不同不能匹配（points.<id>.shape vs points.example）",
                !com.deltanexus.system.config.schema.CfgSchemaProvider
                        .pathMatches("points.<id>.shape", "points.example"));
        check(helper, "段数不同不能匹配（points.<id> vs points.example.shape）",
                !com.deltanexus.system.config.schema.CfgSchemaProvider
                        .pathMatches("points.<id>", "points.example.shape"));

        // 不能匹配：非占位符段必须逐字相等
        check(helper, "非占位符段必须相等（points.<id>.shape vs points.example.box）",
                !com.deltanexus.system.config.schema.CfgSchemaProvider
                        .pathMatches("points.<id>.shape", "points.example.box"));
        check(helper, "占位符不能吃空段（points.<id>.shape vs points..shape）",
                !com.deltanexus.system.config.schema.CfgSchemaProvider
                        .pathMatches("points.<id>.shape", "points..shape"));

        // 没有占位符的路径行为不变（快速路径）
        check(helper, "无占位符的路径仍要完全相等",
                com.deltanexus.system.config.schema.CfgSchemaProvider
                        .pathMatches("team.min_teams", "team.min_teams"));
        check(helper, "无占位符的路径不等就不匹配",
                !com.deltanexus.system.config.schema.CfgSchemaProvider
                        .pathMatches("team.min_teams", "team.max_teams"));

        helper.succeed();
    }

    /**
     * B10e 缺陷 2：撤离点改了 {@code shape} 之后对应的几何必须补齐，否则
     * {@code ExtractPoint.fromJson} 会<b>整点跳过</b>——保存显示成功，撤离点却从内存里消失。
     *
     * <p>这条断言端到端跑一遍：坏 JSON → {@code normalizeExtractPoints} → {@code fromJson} 非 null，
     * 且几何真的能判定到点。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void extractNormalizeKeepsPointsAlive(GameTestHelper helper) {
        JsonObject root = new JsonObject();
        JsonObject points = new JsonObject();

        // 情形 1：shape=cylinder 但 cylinder 缺失（玩家把 box 改成 cy 就是这个状态）
        JsonObject cylinderPoint = new JsonObject();
        cylinderPoint.addProperty("shape", "cylinder");
        JsonObject box = new JsonObject();
        box.addProperty("min_x", 0.0D);
        box.addProperty("min_y", 64.0D);
        box.addProperty("min_z", 0.0D);
        box.addProperty("max_x", 10.0D);
        box.addProperty("max_y", 70.0D);
        box.addProperty("max_z", 10.0D);
        cylinderPoint.add("box", box);
        points.add("cyl", cylinderPoint);

        // 情形 2：全新键（「+ 新增键」的默认骨架：shape 空串、几何全无）
        JsonObject blankPoint = new JsonObject();
        blankPoint.addProperty("shape", "");
        points.add("blank", blankPoint);

        // 情形 3：shape=box 但 box 缺失、只有 cylinder
        JsonObject boxPoint = new JsonObject();
        boxPoint.addProperty("shape", "box");
        JsonObject cyl = new JsonObject();
        cyl.addProperty("x", 100.0D);
        cyl.addProperty("y", 70.0D);
        cyl.addProperty("z", 100.0D);
        cyl.addProperty("radius", 4.0D);
        cyl.addProperty("height", 8.0D);
        boxPoint.add("cylinder", cyl);
        points.add("fromCyl", boxPoint);

        root.add("points", points);

        // 补之前：三个点全会被 fromJson 丢掉（这正是不补的后果）
        for (String id : new String[] {"cyl", "blank", "fromCyl"}) {
            JsonObject raw = root.getAsJsonObject("points").getAsJsonObject(id);
            check(helper, "补之前撤离点 " + id + " 应该解析失败（证明这条断言有意义）",
                    com.deltanexus.system.extract.ExtractPoint.fromJson(id, raw) == null);
        }

        com.deltanexus.system.config.schema.CfgSchemaProvider.normalizeExtractPoints(root);

        // 补之后：三个点都必须能解析出来
        for (String id : new String[] {"cyl", "blank", "fromCyl"}) {
            JsonObject fixed = root.getAsJsonObject("points").getAsJsonObject(id);
            com.deltanexus.system.extract.ExtractPoint point =
                    com.deltanexus.system.extract.ExtractPoint.fromJson(id, fixed);
            if (point == null) {
                helper.fail("补完之后撤离点 " + id + " 仍然解析失败（会被静默丢弃）");
                return;
            }
            if (!point.enabled()) {
                // 新增键默认没写 enabled，fromJson 缺省是 false？
                // 不是——缺省按 false 处理会让人觉得「加了点却不生效」，这里只提示不失败。
                DeltaNexus.LOGGER.info("[DN] 测试提示：撤离点 {} 补完后 enabled=false", id);
            }
        }

        // 情形 1 的圆柱应该真的能判定到原 box 的中心（外接圆半径 ≥ 内切圆）
        com.deltanexus.system.extract.ExtractPoint cylPoint =
                com.deltanexus.system.extract.ExtractPoint.fromJson(
                        "cyl", root.getAsJsonObject("points").getAsJsonObject("cyl"));
        check(helper, "cylinder 点应包含原 box 的中心 (5,67,5)",
                cylPoint.contains("minecraft:overworld", 5.0D, 67.0D, 5.0D));
        check(helper, "cylinder 点应包含原 box 的角附近 (9.5,67,9.5)",
                cylPoint.contains("minecraft:overworld", 9.5D, 67.0D, 9.5D));

        // 情形 3 的 box 应该包住原圆柱
        com.deltanexus.system.extract.ExtractPoint fromCyl =
                com.deltanexus.system.extract.ExtractPoint.fromJson(
                        "fromCyl", root.getAsJsonObject("points").getAsJsonObject("fromCyl"));
        check(helper, "box 点应包含原圆柱的中心 (100,72,100)",
                fromCyl.contains("minecraft:overworld", 100.0D, 72.0D, 100.0D));

        // 情形 2 的新键必须拿到出厂默认值（overworld / stay / box 几何）
        JsonObject blank = root.getAsJsonObject("points").getAsJsonObject("blank");
        check(helper, "新增键的 shape 应补成 box",
                "box".equals(blank.get("shape").getAsString()));
        check(helper, "新增键的 dimension 应补成 minecraft:overworld",
                "minecraft:overworld".equals(blank.get("dimension").getAsString()));
        check(helper, "新增键的 settlement 应补成 stay",
                "stay".equals(blank.get("settlement").getAsString()));
        check(helper, "新增键的 display_name 应补成键名",
                "blank".equals(blank.get("display_name").getAsString()));

        helper.succeed();
    }

    /**
     * B10e 缺陷 3：开局倒计时（用户 m06619「开局倒计时要有提示」）。
     *
     * <p>断言 {@link MatchInstance#secondsToStart} 的全枚举语义 + 关键秒数不会刷屏。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void startCountdownSemantics(GameTestHelper helper) {
        long prepare = 30_000L;
        long start = 1_000_000L;

        // PREPARING：30 秒准备 → 开始时显示 30，走到一半显示 15，到点显示 0
        check(helper, "PREPARING 刚进入应显示 30 秒",
                MatchInstance.secondsToStart(MatchPhase.PREPARING, start, start, prepare) == 30);
        check(helper, "PREPARING 过 15 秒应显示 15 秒",
                MatchInstance.secondsToStart(MatchPhase.PREPARING, start + 15_000L, start, prepare) == 15);
        check(helper, "PREPARING 剩 0.2 秒应向上取整为 1（不要提前显示 0）",
                MatchInstance.secondsToStart(MatchPhase.PREPARING, start + 29_800L, start, prepare) == 1);
        check(helper, "PREPARING 到点应显示 0",
                MatchInstance.secondsToStart(MatchPhase.PREPARING, start + prepare, start, prepare) == 0);
        check(helper, "PREPARING 超时也不显示负数",
                MatchInstance.secondsToStart(MatchPhase.PREPARING, start + prepare + 99_000L, start, prepare) == 0);

        // IDLE / QUEUED：还没开始准备 → -1（调用方显示「等待玩家准备」，不是假倒计时）
        check(helper, "IDLE 应返回 -1（没有确定的开局时间）",
                MatchInstance.secondsToStart(MatchPhase.IDLE, start, start, prepare) == -1);
        check(helper, "QUEUED 应返回 -1（还没凑齐人）",
                MatchInstance.secondsToStart(MatchPhase.QUEUED, start, start, prepare) == -1);
        check(helper, "null 阶段按 IDLE 处理（-1）",
                MatchInstance.secondsToStart(null, start, start, prepare) == -1);

        // RUNNING 及之后：0（已经开局，没有「距离开局」这回事）
        check(helper, "RUNNING 应返回 0",
                MatchInstance.secondsToStart(MatchPhase.RUNNING, start, start, prepare) == 0);
        check(helper, "SETTLING 应返回 0",
                MatchInstance.secondsToStart(MatchPhase.SETTLING, start, start, prepare) == 0);
        check(helper, "ENDED 应返回 0",
                MatchInstance.secondsToStart(MatchPhase.ENDED, start, start, prepare) == 0);

        // 全枚举覆盖：除 PREPARING 外，只有 IDLE/QUEUED 是 -1
        for (MatchPhase phase : MatchPhase.values()) {
            int got = MatchInstance.secondsToStart(phase, start, start, prepare);
            int want = phase == MatchPhase.PREPARING ? 30
                    : (phase == MatchPhase.IDLE || phase == MatchPhase.QUEUED ? -1 : 0);
            check(helper, "阶段 " + phase + " 的倒计时语义应为 " + want + "，实际 " + got, got == want);
        }

        // 关键秒数（会额外发聊天框的那几个）：只认 10/5/3/2/1，避免每秒刷聊天框
        for (int s = 0; s <= 60; s++) {
            boolean want = s == 10 || s == 5 || s == 3 || s == 2 || s == 1;
            check(helper, "第 " + s + " 秒的聊天框提醒判定应为 " + want,
                    MatchEvents.isKeyCountdownSecond(s) == want);
        }

        helper.succeed();
    }

    /**
     * B10e（用户 m07160「编辑器本身是不是有问题」）：字典值里的嵌套对象必须逐层重算路径。
     *
     * <p>真实事故：`extract/points.json` 里每个撤离点的 `box` / `cylinder` / `requirement`
     * 三个对象下面十几个字段，在编辑器里全部显示空白——因为界面递归对象时直接传 child，
     * 路径停在字面的 `<id>` 上。玩家以为「没配」，填了值，于是文件里凭空长出一个
     * 键名就叫 `<id>` 的撤离点（用户机器上真有这个键）。
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void nestedObjectPathsRebaseThroughMapKeys(GameTestHelper helper) {
        // 根级对象：父路径为空，子字段声明的就是绝对路径，不能被砍成叶子名
        CfgField root = CfgField.object("__root", "", "", "", List.of(
                CfgField.bool("enabled", "enabled", ""),
                CfgField.object("time", "time", "", "", List.of(
                        CfgField.integer("open_seconds", "time.open_seconds", "")))));
        check(helper, "根级对象本身保持原样",
                CfgJsonPath.descend(root, "").path().isEmpty());
        check(helper, "根级对象的直接子字段路径不变",
                "enabled".equals(CfgJsonPath.descend(root.children().get(0), "").path()));
        check(helper, "根级对象的嵌套子字段路径不变",
                "time.open_seconds".equals(
                        CfgJsonPath.descend(root.children().get(1).children().get(0), "").path()));

        // 字典值：points.<id> 已经展开成 points.sewer，往下每一层都要跟着换
        CfgField shape = CfgField.enums("shape", "points.<id>.shape", "", "", "box", "cylinder");
        check(helper, "字典值的第一层要换成真实键名",
                "points.sewer.shape".equals(CfgJsonPath.descend(shape, "points.sewer").path()));

        CfgField boxMinX = CfgField.decimal("min_x", "points.<id>.box.min_x", "", "", null, null);
        check(helper, "字典值的嵌套对象层也要换成真实键名（这是本次事故的核心）",
                "points.sewer.box.min_x".equals(CfgJsonPath.descend(boxMinX, "points.sewer.box").path()));

        CfgField needAll = CfgField.bool("need_all", "points.<id>.requirement.levers.need_all", "");
        // descend 的 parent 是「直接父路径」——只换最后一层叶子名，不做跨层替换。
        check(helper, "父路径仍是模板时，只换叶子名",
                "points.<id>.requirement.levers.need_all".equals(
                        CfgJsonPath.descend(needAll, "points.<id>.requirement.levers").path()));
        check(helper, "真实键名逐层下钻后路径完全正确",
                "points.sewer.requirement.levers.need_all".equals(
                        CfgJsonPath.descend(needAll, "points.sewer.requirement.levers").path()));

        // 端到端：按 descend 展开后的路径真能读到值
        JsonObject root2 = new JsonObject();
        JsonObject points = new JsonObject();
        JsonObject sewer = new JsonObject();
        JsonObject box = new JsonObject();
        box.addProperty("min_x", 1.5D);
        sewer.add("box", box);
        points.add("sewer", sewer);
        root2.add("points", points);
        String resolved = CfgJsonPath.descend(boxMinX, "points.sewer.box").path();
        check(helper, "展开后的路径应读到 1.5，实际 "
                        + CfgSchemaDiff.textOf(CfgJsonPath.get(root2, resolved)),
                "1.5".equals(CfgSchemaDiff.textOf(CfgJsonPath.get(root2, resolved))));
        // 而旧行为（停在字面占位符）读不到
        check(helper, "停在字面占位符上的路径读不到值（这正是事故现象）",
                CfgJsonPath.get(root2, "points.<id>.box.min_x") == null);

        helper.succeed();
    }

    /**
     * B10e 第二批（用户 m07170「你健壮一下它」）：占位符绝不许落盘，历史坏键要被清掉。
     *
     * <p>三道闸门：① {@code applyEdits} 拒绝含字面占位符的路径；② {@code mutateMapKey}
     * 拒绝占位符键名；③ {@code normalizeExtractPoints} 删掉文件里已经存在的 {@code <id>} 键。
     * 第③道是给已经中招的存档擦屁股——用户机器上 {@code points.json} 真有这个键。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void literalPlaceholdersNeverReachDisk(GameTestHelper helper) {
        // ① 路径判定：字面占位符段必须被认出来
        check(helper, "points.<id>.shape 含字面占位符",
                CfgSchemaProvider.hasLiteralPlaceholder("points.<id>.shape"));
        check(helper, "points.<id>.box.min_x 含字面占位符",
                CfgSchemaProvider.hasLiteralPlaceholder("points.<id>.box.min_x"));
        check(helper, "extract_points[0].<id> 含字面占位符",
                CfgSchemaProvider.hasLiteralPlaceholder("extract_points[0].<id>"));
        check(helper, "裸 * 段也算占位符",
                CfgSchemaProvider.hasLiteralPlaceholder("by_id.*"));
        // 真实键名 / 普通路径一律放行
        check(helper, "points.sewer.shape 是真实路径，不该被拦",
                !CfgSchemaProvider.hasLiteralPlaceholder("points.sewer.shape"));
        check(helper, "points.sewer.box.min_x 是真实路径，不该被拦",
                !CfgSchemaProvider.hasLiteralPlaceholder("points.sewer.box.min_x"));
        check(helper, "空路径不算占位符",
                !CfgSchemaProvider.hasLiteralPlaceholder(""));
        check(helper, "null 路径不算占位符",
                !CfgSchemaProvider.hasLiteralPlaceholder(null));
        // 尖括号必须成段才算：`a<b` 这种不是占位符
        check(helper, "半截尖括号不算占位符",
                !CfgSchemaProvider.hasLiteralPlaceholder("points.a<b.shape"));

        // ② 历史坏键清理：points.json 里那个键名叫 <id> 的点要被删掉，好点不受影响
        JsonObject root = new JsonObject();
        JsonObject points = new JsonObject();
        JsonObject bad = new JsonObject();
        bad.add("time", new JsonObject());
        JsonObject good = new JsonObject();
        good.addProperty("display_name", "下水道");
        good.addProperty("shape", "box");
        good.addProperty("enabled", true);
        JsonObject box = new JsonObject();
        box.addProperty("min_x", 0.0D);
        box.addProperty("min_y", 64.0D);
        box.addProperty("min_z", 0.0D);
        box.addProperty("max_x", 10.0D);
        box.addProperty("max_y", 70.0D);
        box.addProperty("max_z", 10.0D);
        good.add("box", box);
        points.add("<id>", bad);
        points.add("sewer", good);
        root.add("points", points);

        CfgSchemaProvider.normalizeExtractPoints(root);
        JsonObject after = root.getAsJsonObject("points");
        check(helper, "键名是 <id> 的历史坏点必须被清掉（它加载时本来就会被跳过）",
                !after.has("<id>"));
        check(helper, "正常撤离点不能被误删", after.has("sewer"));
        check(helper, "正常撤离点补完后仍能解析",
                com.deltanexus.system.extract.ExtractPoint.fromJson(
                        "sewer", after.getAsJsonObject("sewer")) != null);

        helper.succeed();
    }

    /**
     * B10f（用户 m07554「能不能在编辑战局之前给个选择要编辑的战局的界面」）：
     * 多文件页在没指定文件时必须先问，不能默默替玩家挑第一个。
     *
     * <p>为什么这条值得单独立一个用例：服务端挑第一个用的是 {@code listFileIds} 的字母序，
     * {@code example} 永远排在 {@code factory} 前面。示例文件天生内容最少（1 个出生点、
     * 没有撤离点、hooks 全空），玩家一进去看到满屏空值只会以为编辑器坏了——这轮用户
     * 报的「终端里面战局的各项还是空」就是这个原因。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void fileChoiceOnlyWhenSeveralRealFiles(GameTestHelper helper) {
        // 单文件页面的约定是「只含一个空串」——空串不是文件，不该弹选择界面
        check(helper, "单文件页面（List.of(\"\")）不该弹选择界面",
                !CfgSchemaProvider.needsFileChoice(java.util.List.of("")));
        check(helper, "空清单不该弹选择界面",
                !CfgSchemaProvider.needsFileChoice(java.util.List.of()));
        check(helper, "null 不该弹选择界面",
                !CfgSchemaProvider.needsFileChoice(null));
        check(helper, "只有一个真实文件时不问，直接用",
                !CfgSchemaProvider.needsFileChoice(java.util.List.of("factory")));
        // 两个以上真实文件 → 必须问
        check(helper, "两个真实文件必须弹选择界面",
                CfgSchemaProvider.needsFileChoice(java.util.List.of("example", "factory")));
        check(helper, "三个真实文件也必须弹",
                CfgSchemaProvider.needsFileChoice(java.util.List.of("a", "b", "c")));
        // 混着空串也要按真实文件数算
        check(helper, "空串 + 一个真实文件仍然不问",
                !CfgSchemaProvider.needsFileChoice(java.util.Arrays.asList("", "factory")));
        check(helper, "空串 + 两个真实文件要问",
                CfgSchemaProvider.needsFileChoice(java.util.Arrays.asList("", "example", "factory")));

        helper.succeed();
    }

    /**
     * B10g（用户 m07844「游戏内编辑器全是空的，我用网页端填才行」）：多文件页的路径必须走子目录。
     *
     * <p>事故现场：{@code CfgSchemaProvider.resolve} 把 {@code schema.file()} 的
     * {@code "raids/"} 当成「这页是不是多文件」的标记，拼路径时却把前缀扔了 ——
     * 于是 raid 页读写的是 {@code match/factory.json}，而真文件在 {@code match/raids/factory.json}。
     * 玩家一保存，编辑器就在 {@code match/} 下造出一个只含 {@code extract_points} 的错位文件，
     * 界面从此永远满屏「（未设置）」。</p>
     *
     * <p>这条用例不读磁盘内容，只断言「页面 + 文件 → 路径」的映射本身：路径对了，
     * 才谈得上内容对不对。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void multiFilePagesResolveIntoSubdirectory(GameTestHelper helper) {
        java.nio.file.Path raid = CfgSchemaProvider.resolveForTest("raid", "factory");
        check(helper, "raid 页必须能解析出路径", raid != null);
        if (raid != null) {
            String text = raid.toString().replace('\\', '/');
            check(helper, "raid 页路径必须落在 match/raids/ 下，实际: " + text,
                    text.contains("/match/raids/"));
            check(helper, "raid 页路径必须以 factory.json 结尾，实际: " + text,
                    text.endsWith("factory.json"));
        }

        // B13-A 删爆破后 match/bomb/ 页已不存在：它必须解析不出路径
        check(helper, "bomb 页已随 B13-A 删除，必须解析不出路径",
                CfgSchemaProvider.resolveForTest("bomb", "example") == null);

        // 单文件页不受影响：file() 就是文件名本身，不该被多拼一层
        java.nio.file.Path extract = CfgSchemaProvider.resolveForTest("extract", "");
        check(helper, "extract 页必须能解析出路径", extract != null);
        if (extract != null) {
            String text = extract.toString().replace('\\', '/');
            check(helper, "extract 页路径必须以 extract/points.json 结尾，实际: " + text,
                    text.endsWith("/extract/points.json"));
        }

        // 多文件页空 fileId 的语义必须与请求侧一致：没指定 = 用第一个（目录里真有文件时），
        // 而不是直接判空。目录不存在时返回 null 是合理的，所以这里只断言「有值就必须在 raids/ 内」，
        // 免得用例依赖测试环境里恰好有几个文件。
        java.nio.file.Path auto = CfgSchemaProvider.resolveForTest("raid", "");
        if (auto != null) {
            String text = auto.toString().replace('\\', '/');
            check(helper, "空 fileId 回落出的路径也必须在 match/raids/ 内，实际: " + text,
                    text.contains("/match/raids/"));
        }
        // 非法 fileId 要被 sanitize 挡住（路径穿越）。sanitize 会把 "../evil" 变成空串，
        // 再按「空 = 第一个文件」处理，所以结果要么是 null（目录不存在），要么仍在 raids/ 里 ——
        // 断言的是「绝不逃出目录」，而不是「一定为 null」，否则用例会依赖测试环境有没有那个目录。
        java.nio.file.Path bad = CfgSchemaProvider.resolveForTest("raid", "../../evil");
        if (bad != null) {
            String text = bad.toString().replace('\\', '/');
            check(helper, "路径穿越必须被挡住，实际: " + text, !text.contains(".."));
            check(helper, "路径穿越后仍须留在 match/raids/ 内，实际: " + text,
                    text.contains("/match/raids/"));
        }

        // B10g 第二个坑：文件不存在时 defaultFor 曾经落 default 分支返回空对象 ——
        // 编辑器连一个字段骨架都没有，玩家看到的就是满屏「（未设置）」。
        // 现在 raid 页必须给出完整的骨架，且 id 与文件名一致。
        com.google.gson.JsonObject skeleton =
                CfgSchemaProvider.snapshot("raid", "definitely_not_exist_zzz");
        check(helper, "raid 页文件不存在时也必须给出骨架，不能是空对象",
                skeleton.size() > 0);
        check(helper, "raid 骨架的 id 必须与文件名一致（不是写死 example）",
                "definitely_not_exist_zzz".equals(
                        CfgJsonPath.getString(skeleton, "id", "")));
        check(helper, "raid 骨架必须带 spawns（否则界面出生点是 0 项）",
                skeleton.has("spawns"));
        check(helper, "raid 骨架必须带 team 块",
                skeleton.has("team"));
        check(helper, "raid 骨架默认不启用（避免示例文件自动开局）",
                !CfgJsonPath.getBool(skeleton, "enabled", true));

        helper.succeed();
    }

    // ---------------------------------------------------------------- 9. B11 补全候选

    /**
     * B11（用户 m12193「像这种可以有确定的内容能不能有补全」）：候选值必须能过网络往返。
     *
     * <p>守三件事：① {@link CfgField#suggest()} 编成短名 {@code "s"} 再解回来不丢；
     * ② 没有候选的字段<b>不写这个键</b>（省带宽，也避免老客户端看到一堆空数组）；
     * ③ 旧十参构造器仍能编译、默认候选为空（13 处调用点靠它不用改）。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void suggestSurvivesJsonRoundTrip(GameTestHelper helper) {
        CfgField withSuggest = CfgField.text("dimension", "dimension", "cfg.raid.dimension")
                .withSuggest(List.of("minecraft:overworld", "minecraft:the_nether"));
        JsonObject encoded = CfgSchemaJson.encodeField(withSuggest);
        check(helper, "有候选时必须写 s 键", encoded.has("s"));
        CfgField decoded = CfgSchemaJson.decodeField(encoded);
        check(helper, "候选值往返后条数一致", decoded.suggest().size() == 2);
        check(helper, "候选值往返后内容一致",
                decoded.suggest().equals(List.of("minecraft:overworld", "minecraft:the_nether")));
        check(helper, "hasSuggest 往返后仍为 true", decoded.hasSuggest());

        CfgField plain = CfgField.text("display_name", "display_name", "");
        JsonObject plainJson = CfgSchemaJson.encodeField(plain);
        check(helper, "没有候选时不写 s 键", !plainJson.has("s"));
        check(helper, "解码后候选为空表", CfgSchemaJson.decodeField(plainJson).suggest().isEmpty());

        // withSuggest(null) / 空表都要归一成「没有候选」，而不是「有候选但列表是空的」
        check(helper, "withSuggest(null) 归一成无候选", !plain.withSuggest(null).hasSuggest());
        check(helper, "withSuggest(空表) 归一成无候选", !plain.withSuggest(List.of()).hasSuggest());
        // 清空候选时应该返回自身（不必要地新建对象会让下游的 identity 判断失效）
        check(helper, "本来就没有候选时 withSuggest(空) 返回自身",
                plain.withSuggest(List.of()) == plain);

        helper.succeed();
    }

    /**
     * B11：重挂路径必须<b>保住候选值</b>。
     *
     * <p>数组 / 字典元素在渲染前要重算路径（{@code extract_points[0]} → {@code extract_points[1]}），
     * 旧代码用十参构造器重建字段，候选值会被静默丢掉 —— 表现是「第 0 项有下拉、第 1 项变回输入框」，
     * 而玩家只会觉得「补全时灵时不灵」。{@link CfgField#withPath} 就是为此存在的。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void rebaseKeepsSuggest(GameTestHelper helper) {
        CfgField element = CfgField.text(null, "extract_points[0]", "")
                .withSuggest(List.of("test1", "test2"));

        CfgField rebased = element.withPath("extract_points[3]");
        check(helper, "重挂后路径变了", "extract_points[3]".equals(rebased.path()));
        check(helper, "重挂后候选值还在", rebased.suggest().size() == 2);
        check(helper, "重挂后 hasSuggest 仍为 true", rebased.hasSuggest());

        // descend（对象下钻）与 rebasePath（数组/字典重挂）两条路都要保住
        CfgField descended = CfgJsonPath.descend(element, "points.<id>");
        check(helper, "descend 后候选值还在", descended.hasSuggest());
        check(helper, "descend 后路径已重算", !descended.path().equals("extract_points[0]"));

        // 候选挂在字段上，两个副本之间互不影响（record 的不可变性）
        CfgField cleared = rebased.withSuggest(null);
        check(helper, "清掉副本的候选不影响原件", rebased.hasSuggest());
        check(helper, "副本本身已无候选", !cleared.hasSuggest());

        helper.succeed();
    }

    /**
     * B11：{@link CfgSuggests#apply} 必须<b>不改动传入的 schema</b>。
     *
     * <p>{@code CfgSchemas} 返回的是静态单例，就地改会让「玩家 A 的请求改到玩家 B 看到的候选」，
     * 而且候选是现算的、每次可能不同，改一次就永久污染。所以 apply 一律返回新对象。</p>
     *
     * <p>这里只断言「不可变」与「候选落到对的字段上」，不断言具体候选内容——
     * 那些依赖服务端状态（维度列表、撤离点配置），GameTest 环境里是空的。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void suggestsDoNotMutateStaticSchema(GameTestHelper helper) {
        CfgSchema raid = CfgSchemas.byPage("raid");
        check(helper, "raid 页必须存在", raid != null);
        if (raid == null) {
            return;
        }
        CfgField before = findLeaf(raid.fields(), "dimension");
        check(helper, "raid 页必须有 dimension 字段", before != null);
        if (before == null) {
            return;
        }
        boolean hadSuggestBefore = before.hasSuggest();

        CfgSchema applied = CfgSuggests.apply(raid, "raid", null);
        check(helper, "apply 必须返回新对象", applied != raid);

        CfgField after = findLeaf(raid.fields(), "dimension");
        check(helper, "原 schema 的字段对象未被替换", after == before);
        check(helper, "原 schema 的候选状态未被改动",
                after.hasSuggest() == hadSuggestBefore);

        // server == null（测试环境）时维度候选为空，但仍应是一份结构完整的 schema
        CfgField appliedDimension = findLeaf(applied.fields(), "dimension");
        check(helper, "apply 后仍能找到 dimension", appliedDimension != null);
        check(helper, "server 为 null 时维度候选为空（不猜）",
                appliedDimension != null && appliedDimension.suggest().isEmpty());

        // 空 schema / null 的兜底
        check(helper, "apply(null) 返回 null", CfgSuggests.apply(null, "raid", null) == null);

        helper.succeed();
    }

    /** 在字段树里按 key 找第一个叶子（递归）。 */
    private static CfgField findLeaf(List<CfgField> fields, String key) {
        for (CfgField field : fields) {
            if (key.equals(field.key())) {
                return field;
            }
            CfgField nested = findLeaf(field.children(), key);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    /** 断言包装：失败时带可读消息（GameTest 的 fail 只接受一个字符串）。 */
    private static void check(GameTestHelper helper, String message, boolean condition) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
