package com.deltanexus.system.config.schema;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 把「草稿」与「原始值」对比出一份改动清单（0.6.0Beta B7，通用配置编辑器）。
 *
 * <p><b>为什么按 schema 走而不是直接比对整份 JSON</b>：schema 之外的键客户端根本没显示过，
 * 也不该被客户端改写；按 schema 遍历天然只产出「界面上能看见的字段」，顺带满足服务端的白名单校验
 * （{@link CfgSchemaProvider#applyEdits} 会再拒一次未知路径，两道保险）。</p>
 *
 * <p><b>数组的比对</b>：数组长度变化（增删项）不走这里——那是 {@code C2SCfgArrayPacket} 的活。
 * 这里只比同下标下的叶子值，所以增删完再保存也不会把数组写回旧长度。</p>
 *
 * <p>纯逻辑，零 Minecraft 依赖，可在专用服务端 GameTest 直跑。</p>
 */
public final class CfgSchemaDiff {

    /** 值的字符串形式长度上限（与 {@code C2SCfgEditPacket.MAX_VALUE_LEN} 对齐）。 */
    public static final int MAX_VALUE_LEN = 4096;

    private CfgSchemaDiff() {
    }

    /**
     * 算出改动清单。
     *
     * @param fields   schema 字段树
     * @param original 文件原始内容
     * @param draft    界面上编辑后的内容
     * @return 改动清单（空表 = 没有任何变化）
     */
    public static List<CfgSchemaProvider.Edit> diff(List<CfgField> fields, JsonObject original,
                                                    JsonObject draft) {
        List<CfgSchemaProvider.Edit> edits = new ArrayList<>();
        if (fields == null) {
            return edits;
        }
        for (CfgField field : fields) {
            collect(field, original, draft, edits);
        }
        return edits;
    }

    /** 递归收集单个字段下的改动。 */
    private static void collect(CfgField field, JsonObject original, JsonObject draft,
                                List<CfgSchemaProvider.Edit> out) {
        if (field == null) {
            return;
        }
        String path = field.path() == null ? "" : field.path();
        switch (field.type()) {
            case OBJECT -> {
                if (field.children().isEmpty()) {
                    // 没有子字段声明的对象（自由结构）：整块比对，值超长就跳过
                    emit(path, original, draft, out);
                } else {
                    // B10e（用户 m07160）：与界面侧同一个坑——对象层递归必须重算路径，
                    // 否则字典值里的嵌套对象（points.<id>.box.min_x）会停在字面占位符上，
                    // 读空、写进去就在文件里凭空长出键名为 <id> 的条目。
                    for (CfgField child : field.children()) {
                        collect(CfgJsonPath.descend(child, path), original, draft, out);
                    }
                }
            }
            case LIST -> {
                CfgField element = field.element();
                int count = CfgJsonPath.arraySize(draft, path);
                int originalCount = CfgJsonPath.arraySize(original, path);
                if (element == null) {
                    return;
                }
                for (int i = 0; i < count; i++) {
                    if (element.type() == CfgFieldType.OBJECT && !element.children().isEmpty()) {
                        for (CfgField child : element.children()) {
                            collect(at(child, path, i), original, draft, out);
                        }
                    } else {
                        // 标量元素：只比对两边都存在的下标，避免把「新追加的项」当成值改动
                        if (i < originalCount) {
                            emit(path + "[" + i + "]", original, draft, out);
                        }
                    }
                }
            }
            case MAP -> {
                CfgField value = field.element();
                if (value == null) {
                    return;
                }
                for (String key : CfgJsonPath.mapKeys(draft, path)) {
                    String childPath = path.isEmpty() ? key : path + "." + key;
                    if (value.type() == CfgFieldType.OBJECT && !value.children().isEmpty()) {
                        for (CfgField child : value.children()) {
                            collect(rebased(child, childPath), original, draft, out);
                        }
                    } else {
                        emit(childPath, original, draft, out);
                    }
                }
            }
            default -> emit(path, original, draft, out);
        }
    }

    /** 把数组元素的子字段路径重定位成 {@code arrayPath[i].child}。 */
    private static CfgField at(CfgField child, String arrayPath, int index) {
        return rebased(child, arrayPath + "[" + index + "]");
    }

    /**
     * 把子字段的相对路径重挂到新的父路径下。
     *
     * <p><b>B10e：这里曾经是第二份独立实现</b>（自己取「最后一个点之后的叶子名」），与
     * {@code GenericConfigScreen.rebased} 各写一份、各自出错。B10 只修了界面那一份，
     * 于是「界面能读到值、保存时 diff 拼出别的路径」两半不一致。现在统一委托
     * {@link CfgJsonPath#rebasePath(String, String)}——占位符 {@code <id>} 与真实键名的
     * 差异也由它一处收口。</p>
     */
    private static CfgField rebased(CfgField child, String parent) {
        String path = CfgJsonPath.rebasePath(child.path(), parent);
        return new CfgField(child.key(), path, child.type(), child.labelKey(), child.hintKey(),
                child.options(), child.children(), child.min(), child.max(), child.multiline());
    }

    /** 比对一个叶子值，不同就加进清单。 */
    private static void emit(String path, JsonObject original, JsonObject draft,
                             List<CfgSchemaProvider.Edit> out) {
        if (path == null || path.isEmpty()) {
            return;
        }
        String before = textOf(CfgJsonPath.get(original, path));
        String after = textOf(CfgJsonPath.get(draft, path));
        if (before.equals(after)) {
            return;
        }
        if (after.length() > MAX_VALUE_LEN) {
            // 超长不提交：宁可少存一项，也不要让整次保存因为一个字段失败
            return;
        }
        out.add(new CfgSchemaProvider.Edit(path, after));
    }

    /** 把 JSON 值转成「字符串形式」；{@code null}（键不存在）返回空串。 */
    public static String textOf(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return "";
        }
        if (element.isJsonPrimitive()) {
            return element.getAsString();
        }
        // 对象 / 数组：紧凑 JSON（多行文本字段用得到）
        return element.toString();
    }

    /**
     * 统计「界面上真的能编辑到」的叶子字段数（粗略参考值）。
     *
     * <p><b>不要用它算覆盖率</b>——它与 {@link #actualLeafCount} 的展开方式不对称
     * （数组这里只算一组、那边按下标全展开），比出来的比例没有意义。
     * 覆盖率请用 {@link #coverage(List, JsonObject)}，它按「键路径」做 glob 匹配。</p>
     */
    public static int editableLeafCount(List<CfgField> fields) {
        int total = 0;
        if (fields == null) {
            return 0;
        }
        for (CfgField field : fields) {
            switch (field.type()) {
                case OBJECT -> {
                    if (field.children().isEmpty()) {
                        total++;
                    } else {
                        total += editableLeafCount(field.children());
                    }
                }
                case LIST, MAP -> {
                    CfgField element = field.element();
                    if (element != null && element.type() == CfgFieldType.OBJECT
                            && !element.children().isEmpty()) {
                        total += editableLeafCount(element.children());
                    } else {
                        total++;
                    }
                }
                default -> total++;
            }
        }
        return total;
    }

    /**
     * 统计配置文件里实际出现的叶子键数（粗略参考值，展开方式与
     * {@link #editableLeafCount} 不对称，别用来算覆盖率）。
     */
    public static int actualLeafCount(JsonObject json) {
        return countLeaves(json);
    }

    private static int countLeaves(JsonElement element) {
        if (element == null || element.isJsonNull() || element.isJsonPrimitive()) {
            return 1;
        }
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            // 注意：Minecraft 自带的 gson 里 JsonArray/JsonObject 没有 isEmpty()，
            // 用 check-javac 的独立 gson 能编过、真跑 gradle 就炸（这一轮踩过），一律 size() == 0。
            if (array.size() == 0) {
                return 1;
            }
            int total = 0;
            for (JsonElement item : array) {
                total += countLeaves(item);
            }
            return total;
        }
        JsonObject obj = element.getAsJsonObject();
        if (obj.size() == 0) {
            return 1;
        }
        int total = 0;
        for (String key : obj.keySet()) {
            total += countLeaves(obj.get(key));
        }
        return total;
    }

    // ---------------------------------------------------------------- 覆盖率

    /**
     * 覆盖率报告（{@code 0.6.0Beta B7}）。
     *
     * @param covered   能被 schema 编辑到的实际键路径数
     * @param total     实际键路径总数
     * @param uncovered 没被覆盖的路径（最多列 {@value #MAX_REPORT} 条，便于一次性定位）
     */
    public record Coverage(int covered, int total, List<String> uncovered) {

        /** @return 覆盖率（{@code total == 0} 时返回 1.0，空配置视为已覆盖）。 */
        public double ratio() {
            return total <= 0 ? 1.0D : (double) covered / total;
        }
    }

    /** 报告里最多列出的未覆盖路径条数（够定位问题，又不至于把日志刷爆）。 */
    public static final int MAX_REPORT = 24;

    /**
     * 算一页配置的覆盖率：<b>实际 JSON 里的每一条键路径，能否被 schema 编辑到</b>。
     *
     * <p>为什么不数叶子：{@code bullets.json} 的 6 个等级 × 7 个字段 + 36 格矩阵 = 191 个叶子，
     * 而界面上它只是「等级列表 / 矩阵列表」两个可增删的块——按叶子算会得出 8% 这种
     * 毫无意义、也永远修不到 95% 的数字。</p>
     *
     * <p>所以两侧都归一到<b>键路径</b>再比：数组下标写成 {@code []}、字典键写成 {@code *}，
     * 只看「这个键在界面上有没有对应的控件」。以 {@code _} 开头的键（{@code _comment}）
     * 是给人看的注释，不计入分母。</p>
     *
     * @param fields schema 字段树
     * @param json   实际配置内容
     * @return 覆盖率报告（永不为 null）
     */
    public static Coverage coverage(List<CfgField> fields, JsonObject json) {
        List<String> globs = new ArrayList<>();
        collectGlobs(fields, globs);
        List<String> actual = new ArrayList<>();
        collectPaths(json, "", actual);
        int covered = 0;
        List<String> uncovered = new ArrayList<>();
        for (String path : actual) {
            if (isCovered(path, globs)) {
                covered++;
            } else if (uncovered.size() < MAX_REPORT) {
                uncovered.add(path);
            }
        }
        return new Coverage(covered, actual.size(), uncovered);
    }

    /** 把 schema 字段树展开成一组 glob（数组 {@code []}、字典 {@code *}、自由对象 {@code .**}）。 */
    private static void collectGlobs(List<CfgField> fields, List<String> out) {
        if (fields == null) {
            return;
        }
        for (CfgField field : fields) {
            if (field == null) {
                continue;
            }
            String path = normalizeSchemaPath(field.path());
            switch (field.type()) {
                case OBJECT -> {
                    if (field.children().isEmpty()) {
                        // 自由对象：整块当成一段 JSON 文本编辑，覆盖它下面的一切
                        out.add(path.isEmpty() ? "**" : path + ".**");
                    } else {
                        collectGlobs(field.children(), out);
                    }
                }
                case LIST -> {
                    CfgField element = field.element();
                    if (element == null) {
                        out.add(path + "[]");
                    } else if (element.type() == CfgFieldType.OBJECT && !element.children().isEmpty()) {
                        collectGlobs(element.children(), out);
                    } else if (element.type() == CfgFieldType.OBJECT) {
                        out.add(path + "[]" + ".**");
                    } else {
                        out.add(path + "[]");
                    }
                }
                case MAP -> {
                    CfgField value = field.element();
                    if (value == null) {
                        out.add(path + ".**");
                    } else if (value.type() == CfgFieldType.OBJECT && !value.children().isEmpty()) {
                        collectGlobs(value.children(), out);
                    } else if (value.type() == CfgFieldType.OBJECT) {
                        out.add(path + ".*" + ".**");
                    } else {
                        out.add(path + ".*");
                    }
                }
                default -> out.add(path);
            }
        }
    }

    /** 把 schema 路径里的占位符归一到 glob 语法：{@code <id>} → {@code *}、{@code [0]} → {@code []}。 */
    private static String normalizeSchemaPath(String path) {
        if (path == null || path.isEmpty()) {
            return "";
        }
        String out = path.replaceAll("\\[[0-9]+]", "[]");
        // 形如 tables.<id>.loot_list[] 的占位段
        out = out.replaceAll("<[^>]+>", "*");
        return out;
    }

    /** 递归收集实际 JSON 的键路径（数组 {@code []}、跳过 {@code _} 开头的注释键）。 */
    private static void collectPaths(JsonElement element, String path, List<String> out) {
        if (element == null || element.isJsonNull() || element.isJsonPrimitive()) {
            if (!path.isEmpty()) {
                out.add(path);
            }
            return;
        }
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            String arrayPath = path + "[]";
            if (array.size() == 0) {
                out.add(arrayPath);
                return;
            }
            // 同构数组：各元素形状相同，取并集后天然去重（这里直接全收集，Set 语义靠 isCovered 消解）
            for (JsonElement item : array) {
                collectPaths(item, arrayPath, out);
            }
            return;
        }
        JsonObject obj = element.getAsJsonObject();
        boolean any = false;
        for (String key : obj.keySet()) {
            if (key.startsWith("_")) {
                // _comment 之类是给人看的注释，不是可调参数
                continue;
            }
            any = true;
            String child = path.isEmpty() ? key : path + "." + key;
            collectPaths(obj.get(key), child, out);
        }
        if (!any && !path.isEmpty()) {
            // 空对象：它本身就是一个「可编辑单位」（如 by_dimension 还没配维度）
            out.add(path);
        }
    }

    /** 判断一条实际路径是否被某条 glob 覆盖。 */
    private static boolean isCovered(String path, List<String> globs) {
        for (String glob : globs) {
            if (globMatches(glob, path)) {
                return true;
            }
        }
        return false;
    }

    /**
     * glob 与路径按<b>段</b>比较（{@code 0.6.0Beta B7}）。
     *
     * <p>为什么不用正则拼：第一版把 glob 转成一条正则，踩了两个系统性错——
     * ① {@code loot_list.**} 里的 {@code **} 只能吞「点号之后」的内容，吞不掉 {@code loot_list[]} 这种带方括号的段；
     * ② 空数组（{@code entries: []}）只有 {@code entries[]} 一段，比 schema 里的
     * {@code entries[].item} 短，整条路径就判成未覆盖，可它明明是「schema 知道这个键，只是现在还没填」。
     * 按段比较两个问题一起消失。</p>
     *
     * <p>规则：{@code *} 匹配任意一段；{@code **} 匹配剩下的一切（含零段）；
     * 段尾的 {@code []} 在比较时忽略（{@code loot_list} 与 {@code loot_list[]} 视为同一段）；
     * <b>路径先走完而 glob 还有剩余段时算覆盖</b>（空容器的情形）。</p>
     *
     * @param glob schema 侧的路径模式
     * @param path 实际配置里的键路径
     * @return 是否覆盖
     */
    private static boolean globMatches(String glob, String path) {
        if (glob == null || glob.isEmpty()) {
            return path == null || path.isEmpty();
        }
        return matchSegments(glob.split("\\."), 0, path == null ? new String[0] : path.split("\\."), 0);
    }

    private static boolean matchSegments(String[] glob, int gi, String[] path, int pi) {
        if (gi >= glob.length) {
            return pi >= path.length;
        }
        if ("**".equals(glob[gi])) {
            // ** 吞掉后面一切，包括零段
            return true;
        }
        if (pi >= path.length) {
            // 路径走完了 glob 还有剩：空容器，schema 知道往下配什么
            return true;
        }
        if (!segmentMatches(glob[gi], path[pi])) {
            return false;
        }
        return matchSegments(glob, gi + 1, path, pi + 1);
    }

    private static boolean segmentMatches(String globSegment, String pathSegment) {
        if ("*".equals(globSegment)) {
            return true;
        }
        return stripArray(globSegment).equals(stripArray(pathSegment));
    }

    /** 去掉段尾的 {@code []}（数组段与它的元素字段在覆盖语义上是同一个键）。 */
    private static String stripArray(String segment) {
        return segment.endsWith("[]") ? segment.substring(0, segment.length() - 2) : segment;
    }
}
