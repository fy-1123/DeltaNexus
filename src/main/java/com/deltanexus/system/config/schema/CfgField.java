package com.deltanexus.system.config.schema;

import java.util.List;

/**
 * 一个配置字段的描述（0.6.0Beta B7，schema 驱动的游戏内配置编辑器）。
 *
 * <p>这是<b>纯数据</b>：不引用任何 Minecraft / ModularUI 类型，服务端构造、客户端渲染，
 * 也能在专用服务端的 GameTest 里直接构造断言。</p>
 *
 * <p><b>路径约定</b>：{@link #path()} 是相对配置文件根的 JSON 点路径，数组下标用 {@code [n]}，
 * 例如 {@code "settings.multiplier"} / {@code "spawns[0].x"} / {@code "tiers[2].level"}。
 * 客户端改动某个字段时把 {@code (path, 新值)} 发回服务端，服务端按同一套路径写回
 * {@code JsonObject}，所以两侧的路径算法必须完全一致——实现在 {@link CfgJsonPath}。</p>
 *
 * <p><b>为什么用 record</b>：schema 一旦下发就不该再变（客户端按它建控件树，中途变结构会错位）；
 * 每次刷新都是整份重发。record 的不可变性正好对上。</p>
 *
 * @param key       JSON 键名（{@link CfgFieldType#LIST} 的元素用空串）
 * @param path      相对根的路径（见类注释）
 * @param type      编辑类型
 * @param labelKey  标签的 lang 键；空串 = 没有翻译，客户端显示 {@link #key()}
 * @param hintKey   说明的 lang 键；空串 = 没有
 * @param options   {@link CfgFieldType#ENUM} 的可选值（其它类型忽略）
 * @param children  子字段：{@code OBJECT} 的全部字段、{@code LIST} / {@code MAP} 的元素字段（至多一项）
 * @param min       数值下限（{@code null} = 不限）
 * @param max       数值上限（{@code null} = 不限）
 * @param multiline 字符串是否多行（多行输入框更高；仅 {@link CfgFieldType#STRING} 有效）
 * @param suggest   候选值（B11 补全，用户 m12193「像这种可以有确定的内容能不能有补全」）：
 *                  非空时客户端把这个 {@code STRING} 字段画成下拉，而不是自由输入框。
 *                  值域<b>随配置内容变化</b>（撤离点 id 会增删），所以它不写死在 schema 里，
 *                  由 {@code CfgSuggests.forPage} 在每次请求时现算，见 {@link CfgSchemaJson#encode}
 */
public record CfgField(String key,
                       String path,
                       CfgFieldType type,
                       String labelKey,
                       String hintKey,
                       List<String> options,
                       List<CfgField> children,
                       Double min,
                       Double max,
                       boolean multiline,
                       List<String> suggest) {

    /** 紧凑构造器：把 null 容器补成空表，保证客户端不用到处判空。 */
    public CfgField {
        key = key == null ? "" : key;
        path = path == null ? "" : path;
        type = type == null ? CfgFieldType.STRING : type;
        labelKey = labelKey == null ? "" : labelKey;
        hintKey = hintKey == null ? "" : hintKey;
        options = options == null ? List.of() : List.copyOf(options);
        children = children == null ? List.of() : List.copyOf(children);
        suggest = suggest == null ? List.of() : List.copyOf(suggest);
    }

    /**
     * 旧十参构造器（B11 之前的所有调用点用这个签名）。
     *
     * <p>保留它而不是让 13 处调用点全部补一个 {@code null}：{@code CfgSchemas} 里 600+ 行
     * 字段定义每行都加尾巴会把 diff 炸开，而「没有候选」本来就是绝大多数字段的正常状态。</p>
     */
    public CfgField(String key, String path, CfgFieldType type, String labelKey, String hintKey,
                    List<String> options, List<CfgField> children, Double min, Double max,
                    boolean multiline) {
        this(key, path, type, labelKey, hintKey, options, children, min, max, multiline, null);
    }

    /**
     * 换一个路径（其它字段原样保留，<b>包括候选值</b>）。
     *
     * <p>数组/字典元素重挂路径时必须走这个而不是十参构造器：候选值挂在字段上，
     * 用旧构造器重建会把它悄悄丢掉，表现为「第 0 项有下拉、第 1 项变回输入框」。</p>
     */
    public CfgField withPath(String newPath) {
        return new CfgField(key, newPath, type, labelKey, hintKey, options, children, min, max,
                multiline, suggest);
    }

    /** 换一个候选值清单（其它字段原样保留）。 */
    public CfgField withSuggest(List<String> newSuggest) {
        if (newSuggest == null || newSuggest.isEmpty()) {
            return this.suggest.isEmpty() ? this : new CfgField(key, path, type, labelKey, hintKey,
                    options, children, min, max, multiline, null);
        }
        return new CfgField(key, path, type, labelKey, hintKey, options, children, min, max,
                multiline, newSuggest);
    }

    /** 是否有候选值（客户端据此决定画下拉还是输入框）。 */
    public boolean hasSuggest() {
        return !suggest.isEmpty();
    }

    // ---------------------------------------------------------------- 工厂

    /** 布尔开关。 */
    public static CfgField bool(String key, String path, String labelKey, String hintKey) {
        return new CfgField(key, path, CfgFieldType.BOOL, labelKey, hintKey, null, null, null, null, false);
    }

    /** 布尔开关（无说明）。 */
    public static CfgField bool(String key, String path, String labelKey) {
        return bool(key, path, labelKey, "");
    }

    /** 整数，带范围。 */
    public static CfgField integer(String key, String path, String labelKey, String hintKey,
                                   Integer min, Integer max) {
        return new CfgField(key, path, CfgFieldType.INT, labelKey, hintKey, null, null,
                min == null ? null : min.doubleValue(), max == null ? null : max.doubleValue(), false);
    }

    /** 整数（不限范围）。 */
    public static CfgField integer(String key, String path, String labelKey) {
        return integer(key, path, labelKey, "", null, null);
    }

    /** 浮点，带范围。 */
    public static CfgField decimal(String key, String path, String labelKey, String hintKey,
                                   Double min, Double max) {
        return new CfgField(key, path, CfgFieldType.DOUBLE, labelKey, hintKey, null, null, min, max, false);
    }

    /** 浮点（不限范围）。 */
    public static CfgField decimal(String key, String path, String labelKey) {
        return decimal(key, path, labelKey, "", null, null);
    }

    /** 单行字符串。 */
    public static CfgField text(String key, String path, String labelKey, String hintKey) {
        return new CfgField(key, path, CfgFieldType.STRING, labelKey, hintKey, null, null, null, null, false);
    }

    /** 单行字符串（无说明）。 */
    public static CfgField text(String key, String path, String labelKey) {
        return text(key, path, labelKey, "");
    }

    /** 多行字符串（如命令列表里的单条长文本）。 */
    public static CfgField multiline(String key, String path, String labelKey, String hintKey) {
        return new CfgField(key, path, CfgFieldType.STRING, labelKey, hintKey, null, null, null, null, true);
    }

    /** 枚举。 */
    public static CfgField enums(String key, String path, String labelKey, String hintKey,
                                 List<String> options) {
        return new CfgField(key, path, CfgFieldType.ENUM, labelKey, hintKey, options, null, null, null, false);
    }

    /** 枚举（可变参数）。 */
    public static CfgField enums(String key, String path, String labelKey, String... options) {
        return enums(key, path, labelKey, "", List.of(options));
    }

    /** 固定结构的子对象。 */
    public static CfgField object(String key, String path, String labelKey, String hintKey,
                                  List<CfgField> children) {
        return new CfgField(key, path, CfgFieldType.OBJECT, labelKey, hintKey, null, children, null, null, false);
    }

    /** 数组：元素结构由 {@code element} 决定。 */
    public static CfgField list(String key, String path, String labelKey, String hintKey, CfgField element) {
        return new CfgField(key, path, CfgFieldType.LIST, labelKey, hintKey, null,
                element == null ? null : List.of(element), null, null, false);
    }

    /** 字典：值是 {@code value} 的结构。 */
    public static CfgField map(String key, String path, String labelKey, String hintKey, CfgField value) {
        return new CfgField(key, path, CfgFieldType.MAP, labelKey, hintKey, null,
                value == null ? null : List.of(value), null, null, false);
    }

    // ---------------------------------------------------------------- 便利

    /** 数组/字典的元素字段；没有子字段时返回 {@code null}。 */
    public CfgField element() {
        return children.isEmpty() ? null : children.get(0);
    }

    /** 是否有翻译标签。 */
    public boolean hasLabel() {
        return !labelKey.isBlank();
    }

    /** 是否有说明。 */
    public boolean hasHint() {
        return !hintKey.isBlank();
    }
}
