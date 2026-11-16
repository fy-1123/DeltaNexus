package com.deltanexus.system.config.schema;

import java.util.List;

/**
 * 一份配置文件的完整编辑描述（0.6.0Beta B7，schema 驱动的游戏内配置编辑器）。
 *
 * <p>一个 {@code CfgSchema} 对应<b>一个游戏内配置页</b>，通常对应一个（或一组）配置文件。
 * 服务端按它构造快照并下发，客户端按它递归建控件树。</p>
 *
 * <p><b>三件事分开</b>：</p>
 * <ul>
 *   <li>{@link #module()} / {@link #file()} —— <b>去哪读写</b>（走 {@code ConfigPaths} 白名单）；</li>
 *   <li>{@link #fields()} —— <b>怎么编辑</b>（字段树）；</li>
 *   <li>{@link #reloadHint()} —— <b>保存后怎么生效</b>（哪些配置类要 reload）。</li>
 * </ul>
 * 校验（值合不合法）<b>不在</b>这里：保存时服务端会拿各模块自己的 {@code fromJson} 跑一遍往返，
 * 失败就拒绝写盘并把错误回给客户端。理由见 {@link CfgFieldType} 的类注释。
 *
 * @param id         页面 id（与 {@code ClientConfigCommand} 的子命令同名，如 {@code "raid"}）
 * @param titleKey   标题 lang 键
 * @param descKey    副标题 lang 键（一句话说明这页管什么）
 * @param module     {@code ConfigPaths.Module} 的名字（如 {@code "MATCH"}）；空串 = 该页不落盘
 * @param file       相对模块目录的文件名（如 {@code "raids/example.json"}）
 * @param fields     顶层字段树
 * @param reloadHint 保存后需要重载的配置名（仅用于提示文案，实际重载由服务端做）
 * @param readonly   是否只读（如门禁卡定义这类暂不支持增删改的页）
 */
public record CfgSchema(String id,
                        String titleKey,
                        String descKey,
                        String module,
                        String file,
                        List<CfgField> fields,
                        List<String> reloadHint,
                        boolean readonly) {

    public CfgSchema {
        id = id == null ? "" : id;
        titleKey = titleKey == null ? "" : titleKey;
        descKey = descKey == null ? "" : descKey;
        module = module == null ? "" : module;
        file = file == null ? "" : file;
        fields = fields == null ? List.of() : List.copyOf(fields);
        reloadHint = reloadHint == null ? List.of() : List.copyOf(reloadHint);
    }

    /** 简化构造：不可变、无重载提示。 */
    public static CfgSchema of(String id, String titleKey, String descKey,
                               String module, String file, List<CfgField> fields) {
        return new CfgSchema(id, titleKey, descKey, module, file, fields, null, false);
    }

    /** 这份 schema 是否对应一个真实文件（{@code false} = 纯界面，如权限页）。 */
    public boolean hasFile() {
        return !module.isBlank() && !file.isBlank();
    }

    /** 递归统计字段总数（含子字段），用于自检「覆盖率」与测试断言。 */
    public int fieldCount() {
        return count(fields);
    }

    private static int count(List<CfgField> list) {
        int n = 0;
        for (CfgField f : list) {
            n += 1 + count(f.children());
        }
        return n;
    }
}
