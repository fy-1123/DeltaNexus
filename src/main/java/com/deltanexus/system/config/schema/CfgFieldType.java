package com.deltanexus.system.config.schema;

import java.util.Locale;

/**
 * 配置字段类型（0.6.0Beta B7，schema 驱动的游戏内配置编辑器）。
 *
 * <p>这套类型只描述「怎么编辑」，不描述「怎么解析」——真正的合法性校验仍然由各模块自己的
 * {@code fromJson} / {@code toJson} 往返负责（见 {@code CfgSchemaProvider}）。理由：配置语义分散在
 * 十几个模块里，把语义也搬进 schema 等于把每个模块重写一遍，而且改一个字段要改两处。</p>
 *
 * <p>类型分两层：</p>
 * <ul>
 *   <li><b>标量</b>：{@link #BOOL} / {@link #INT} / {@link #DOUBLE} / {@link #STRING} / {@link #ENUM}
 *       —— 一个输入框或一个开关就能编辑。</li>
 *   <li><b>容器</b>：{@link #OBJECT}（键值固定的子结构）/ {@link #LIST}（数组）/ {@link #MAP}
 *       （键不固定的字典，如「物品 id → 尺寸」）—— 由客户端递归展开。</li>
 * </ul>
 */
public enum CfgFieldType {

    /** 布尔：开关。 */
    BOOL("bool"),

    /** 整数：整数输入框。 */
    INT("int"),

    /** 浮点：浮点输入框（{@code INT} 与 {@code DOUBLE} 分开是为了校验提示不同）。 */
    DOUBLE("double"),

    /** 字符串：文本输入框。 */
    STRING("string"),

    /** 枚举：从 {@link CfgField#options()} 里选一个（客户端画成循环按钮）。 */
    ENUM("enum"),

    /** 固定结构的子对象：字段表由 {@link CfgField#children()} 给出。 */
    OBJECT("object"),

    /** 数组：每个元素按 {@link CfgField#children()} 的第一项（或自身）渲染。 */
    LIST("list"),

    /** 字典：键是任意字符串（通常是资源 id），值是 {@link CfgField#children()} 的第一项。 */
    MAP("map");

    private final String id;

    CfgFieldType(String id) {
        this.id = id;
    }

    /** 线上传输用的短名（与枚举名解耦，改名不破协议）。 */
    public String id() {
        return id;
    }

    /** 是否为标量（一个控件就能编辑完，不递归）。 */
    public boolean scalar() {
        return this == BOOL || this == INT || this == DOUBLE || this == STRING || this == ENUM;
    }

    /** 是否为数字（整数或浮点）。 */
    public boolean numeric() {
        return this == INT || this == DOUBLE;
    }

    /**
     * 按短名反查。
     *
     * <p>容错：{@code null} / 空白 / 未知一律回落到 {@link #STRING}——schema 是服务端下发的，
     * 客户端宁可把不认识的字段当字符串显示（还能看见、还能改），也不要整页崩掉。</p>
     */
    public static CfgFieldType byId(String id) {
        if (id == null || id.isBlank()) {
            return STRING;
        }
        String key = id.trim().toLowerCase(Locale.ROOT);
        for (CfgFieldType type : values()) {
            if (type.id.equals(key)) {
                return type;
            }
        }
        return STRING;
    }
}
