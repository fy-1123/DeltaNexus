package com.deltanexus.system.match.core;

import java.util.Locale;

/**
 * 战局玩法类型。
 *
 * <p>W1 只定义类型本身与 id 映射：raid=撤离/搜打撤。具体规则由 {@code MatchInstance}
 * 子类实现，本类不承载任何玩法逻辑。</p>
 *
 * <p>B13-A（用户 m18615「爆破也删了」）起只剩 {@link #RAID}：爆破系统整块删除，
 * 位图/配置/指令/界面里所有 bomb 引用一并清掉。</p>
 *
 * <p>线程模型：枚举常量不可变，可被任意线程读取。</p>
 */
public enum MatchType {
    /** 撤离/搜打撤。 */
    RAID("raid");

    private final String id;

    MatchType(String id) {
        this.id = id;
    }

    /** @return 稳定的配置/协议 id（全小写，永不为 null）。 */
    public String id() {
        return id;
    }

    /**
     * 按配置 id 查找类型（大小写不敏感，会 trim）。
     *
     * @param id 配置里的 type 字段
     * @return 匹配的类型；null / 未知值返回 null（调用方决定回退策略）
     */
    public static MatchType byId(String id) {
        if (id == null) {
            return null;
        }
        String key = id.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) {
            return null;
        }
        for (MatchType type : values()) {
            if (type.id.equals(key)) {
                return type;
            }
        }
        return null;
    }
}
