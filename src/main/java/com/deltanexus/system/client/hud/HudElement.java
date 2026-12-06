package com.deltanexus.system.client.hud;

import java.util.Locale;

/**
 * W7 模块二（HUD 集合整合）：统一 HUD 中可单独开关的元素。
 *
 * <p>历史包袱：0.6.0Beta 之前战局信息、撤离点状态分别由
 * {@code MatchHudOverlay} / {@code ExtractHudOverlay} 两个独立 overlay 各自绘制，
 * 版面互相推算 y 坐标，无法统一开关或换锚点。</p>
 *
 * <p><b>W15 布局</b>：{@link #RAID_INFO} 仍由 {@link DnHudOverlay} 统一面板绘制；
 * {@link #EXTRACT_POINTS} 改由 {@code ExtractHudOverlay} 在屏幕右侧画纯文字列表——
 * 旧 overlay 不再依赖 {@link DnHudOverlay#claims(HudElement)}，本枚举项就是它的开关。</p>
 *
 * <p><b>B12-A（用户 m14724）</b>：{@code BULLET_TIER} 已随子弹分级系统一起删除
 * （「砍掉子弹分级与弹甲系统，我们不需要了，别人实现的更好」）。</p>
 *
 * <p>元素 id 同时是配置文件 {@code config/deltanexus/core/hud.json} 的键名（小写蛇形），
 * 供 {@code /dn hud toggle <id>} 与编辑器屏幕使用。</p>
 */
public enum HudElement {

    /** 战局头：战局 id、阶段、剩余时间、队伍。 */
    RAID_INFO("raid_info"),

    /** 撤离点：右侧纯文字列表（点位名/状态/倒计时，可自动分页）。 */
    EXTRACT_POINTS("extract_points");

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
