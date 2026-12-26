package com.deltanexus.system.client.hud;

import java.util.Locale;

/**
 * W7 模块二（HUD 集合整合）：统一 HUD 中可单独开关的元素。
 *
 * <p>历史上战局信息、撤离点状态分别由 {@code MatchHudOverlay} / {@code ExtractHudOverlay}
 * 两个独立 overlay 绘制；W15 布局起统一到 {@link DnHudOverlay} 面板。</p>
 *
 * <p><b>0.6.23（反馈 21）</b>：{@code extract_points} 随旧撤离点列表一起删除（撤离点信息已由
 * 世界内范围框 / 提示框与地图呈现，这个开关早已没有渲染器读取）；
 * {@code bullet_tier} 在 B12-A 随子弹分级系统一起删除。现在只剩 {@link #RAID_INFO}。</p>
 *
 * <p>元素 id 同时是配置文件 {@code config/deltanexus/core/hud.json} 的键名（小写蛇形），
 * 供 {@code /dn hud toggle <id>} 与编辑器屏幕使用。</p>
 */
public enum HudElement {

    /** 战局头：战局 id、阶段、剩余时间、队伍。 */
    RAID_INFO("raid_info");

    /** 语言键前缀：{@code hud.dn.element.<id>}。 */
    private static final String LANG_PREFIX = "hud.dn.element.";

    private final String id;

    HudElement(String id) {
        this.id = id;
    }

    /** 配置文件键名 / 命令参数。 */
    public String id() {
        return id;
    }

    /** 元素显示名的语言键。 */
    public String langKey() {
        return LANG_PREFIX + id;
    }

    /**
     * 按 id 查元素（大小写、前后空白容错）。
     *
     * @param id 配置或命令里的原始字符串
     * @return 命中的元素；无法识别时返回 {@code null}
     */
    public static HudElement byId(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        String key = id.trim().toLowerCase(Locale.ROOT);
        for (HudElement element : values()) {
            if (element.id.equals(key)) {
                return element;
            }
        }
        return null;
    }
}
