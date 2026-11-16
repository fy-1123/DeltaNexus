package com.deltanexus.system.test;

import com.deltanexus.system.config.schema.CfgField;
import com.deltanexus.system.config.schema.CfgFieldType;
import com.deltanexus.system.config.schema.CfgJsonPath;
import com.deltanexus.system.config.schema.CfgSchema;
import com.deltanexus.system.config.schema.CfgSchemaDiff;
import com.deltanexus.system.config.schema.CfgSchemaJson;
import com.deltanexus.system.config.schema.CfgSchemaProvider;
import com.deltanexus.system.config.schema.CfgSchemas;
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
 *   <li><b>18 个配置页都在</b>：{@link CfgSchemas#pageIds()} 的每一项都必须能拿到非空 schema，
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
        if (ids.size() != 18) {
            helper.fail("B7 应有 18 个配置页，实际 " + ids.size());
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
                // 默认配置是空对象（如 grid 的 sizes）时没有分母，跳过
                continue;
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

    // ---------------------------------------------------------------- 6. 世界规则页 17 位

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void worldRulesPageCoversAllSeventeen(GameTestHelper helper) {
        CfgSchema schema = CfgSchemas.byPage("worldrules");
        if (schema == null) {
            helper.fail("worldrules 页没有 schema");
            return;
        }
        // default 对象下必须有全部 17 位（B6 的第 17 位也要在）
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
     * 多文件页（{@code raid} / {@code bomb}）界面卡在「正在读取…」并报「收到的快照不是当前页」，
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
        if (com.deltanexus.system.client.config.ClientCfgState.matches("bomb", "")) {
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
}
