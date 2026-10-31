package com.deltanexus.system.client.hud;

import java.util.Locale;

/**
 * W7 模块二（HUD 集合整合）：统一 HUD 中可单独开关的元素。
 *
 * <p>历史包袱：0.6.0Beta 之前战局信息、撤离点状态、子弹等级分别由
 * {@code MatchHudOverlay} / {@code ExtractHudOverlay} / {@code BulletLevelHudOverlay}
 * 三个独立 overlay 各自绘制，版面互相推算 y 坐标，无法统一开关或换锚点。</p>
 *
 * <p><b>W15 布局</b>：{@link #RAID_INFO} 仍由 {@link DnHudOverlay} 统一面板绘制；
 * {@link #EXTRACT_POINTS} 改由 {@code ExtractHudOverlay} 在屏幕右侧画纯文字列表，
 * {@link #BULLET_TIER} 改由 {@code BulletLevelHudOverlay} 在屏幕左中画等级数字小框——
 * 两个旧 overlay 不再依赖 {@link DnHudOverlay#claims(HudElement)}，本枚举项就是它们的开关。</p>
 *
 * <p>元素 id 同时是配置文件 {@code config/deltanexus/core/hud.json} 的键名（小写蛇形），
 * 供 {@code /dn hud toggle <id>} 与编辑器屏幕使用。</p>
 */
public enum HudElement {

    /** 战局头：战局 id、阶段、剩余时间、队伍。 */
    RAID_INFO("raid_info"),

    /** 撤离点：右侧纯文字列表（点位名/状态/倒计时，可自动分页）。 */
    EXTRACT_POINTS("extract_points"),

    /** 子弹：左中侧的等级数字小框，仅安装 TACZ 且手持枪械时出现。 */
    BULLET_TIER("bullet_tier");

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
