package com.deltanexus.system.tool;

import java.util.List;
import java.util.Locale;

/**
 * 标记棒的<b>场景分组</b>（0.6.0Beta B6，{@code docs/0.6.0REBUILD-PLAN.md} §6-6 决策）。
 *
 * <p><b>为什么只分组、不改 id</b>：九根棒的 item id 是存档契约——旧存档里的棒靠
 * {@code deltanexus:extract_stick} 这类注册名识别，改 id 会让它们全部变成「未知物品」。
 * 所以分组只做三件事：创造页按组排序、tooltip 多一行组名、语言文件给组一个可读名字。</p>
 *
 * <p><b>分组依据是「在哪种配置场景里用」</b>，不是「技术上写哪个文件」：</p>
 * <ul>
 *   <li>{@link #RAID}——布置一场搜打撤：撤离点、出生点、刷兵点；</li>
 *   <li>{@link #LOOT}——调战利品：试抽看掉落、查物品价值；</li>
 *   <li>{@link #BOMB}——布置一场爆破：安放点、拆包点；</li>
 *   <li>{@link #WORLD}——调世界本身：维度功能开关、传送/旁观看现场。</li>
 * </ul>
 *
 * <p>纯逻辑、零 Minecraft 依赖，可在专用服务端 GameTest 里直接断言。</p>
 */
public enum ToolGroup {

    /** 搜打撤组：撤离点 / 战局出生点 / 刷兵点。 */
    RAID("raid"),

    /** 战利品组：试抽 / 价值查询。 */
    LOOT("loot"),

    /** 爆破组：炸弹安放点 / 拆包点。 */
    BOMB("bomb"),

    /** 世界组：世界规则开关 / 传送观察。 */
    WORLD("world");

    /** 创造页里组的排列顺序（也是 tooltip 分组行的语义顺序）。 */
    public static final List<ToolGroup> DISPLAY_ORDER = List.of(RAID, LOOT, BOMB, WORLD);

    private final String id;

    ToolGroup(String id) {
        this.id = id;
    }

    /** @return 配置/语言键里用的字面量（{@code raid} / {@code loot} / {@code bomb} / {@code world}） */
    public String id() {
        return id;
    }

    /** @return 组名语言键（{@code gui.dn.tool.group.<id>}） */
    public String langKey() {
        return "gui.dn.tool.group." + id;
    }

    /**
     * 解析字面量。
     *
     * @param text 文本（大小写不敏感，可空）
     * @return 对应分组；无法识别返回 {@code null}
     */
    public static ToolGroup byId(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String t = text.trim().toLowerCase(Locale.ROOT);
        for (ToolGroup group : values()) {
            if (group.id.equals(t)) {
                return group;
            }
        }
        return null;
    }
}
