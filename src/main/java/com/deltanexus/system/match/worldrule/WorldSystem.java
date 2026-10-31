package com.deltanexus.system.match.worldrule;

import java.util.Locale;

/**
 * 世界功能所属系统（W12：搜打撤 / 爆破拆分）。
 *
 * <p>用途：Web 编辑器的「世界规则」页按系统分两组展示，{@link WorldRuleService} 也提供
 * 按系统取位图的 API。位图位序仍由 {@link WorldFeature} 枚举序决定，本枚举<b>不参与</b>
 * 位图布局，因此 64 位协议完全兼容（{@code S2CWorldRulesPacket} 未改动）。</p>
 *
 * <p>{@link #BOTH} 表示两个系统共用的一般功能：在 RAID 组和 BOMB 组里都会被列出。</p>
 */
public enum WorldSystem {

    /** 搜打撤（raid）系统专属。 */
    RAID("raid"),

    /** 爆破（bomb）系统专属。 */
    BOMB("bomb"),

    /** 两个系统共用的一般功能。 */
    BOTH("both");

    private final String id;

    WorldSystem(String id) {
        this.id = id;
    }

    /** 稳定 id（
     * 小写），供 Web 表单/文档/命令使用。 */
    public String id() {
        return id;
    }

    /** 解析 id（大小写/首尾空白不敏感），未知返回 null。 */
    public static WorldSystem byId(String id) {
        if (id == null) {
            return null;
        }
        String key = id.trim().toLowerCase(Locale.ROOT);
        for (WorldSystem system : values()) {
            if (system.id.equals(key)) {
                return system;
            }
        }
        return null;
    }

    /**
     * 该功能是否属于本系统组。
     *
     * <p>{@code BOTH} 组的查询包含全部功能；功能自身为 {@code BOTH} 时在两个专属组里都成立。</p>
     *
     * @param owner 功能自身的归属（{@code null} 视为 {@link #BOTH}）
     * @return 是否属于本组
     */
    public boolean includes(WorldSystem owner) {
        WorldSystem actual = owner == null ? BOTH : owner;
        if (this == BOTH || actual == BOTH) {
            return true;
        }
        return this == actual;
    }
}
