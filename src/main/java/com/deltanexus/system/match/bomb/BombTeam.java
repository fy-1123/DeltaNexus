package com.deltanexus.system.match.bomb;

import java.util.Locale;

/**
 * 爆破对局的两大阵营（0.6.0Beta W4-B）。
 *
 * <p>语义：{@link #ATTACKER} = C 方（下包方），{@link #DEFENDER} = CT 方（拆包方）。
 * id 与配置/协议里的字符串保持一致，供 JSON 解析、指令钩子 {@code %team%} 占位符与
 * S2CBombState 同步使用。</p>
 *
 * <p>线程模型：枚举常量不可变，任意线程可安全读取。</p>
 */
public enum BombTeam {

    /** C 方：负责带包、下包、守包。 */
    ATTACKER("attacker"),
    /** CT 方：负责阻止下包 / 拆包。 */
    DEFENDER("defender");

    private final String id;

    BombTeam(String id) {
        this.id = id;
    }

    /** @return 稳定的配置/协议 id（全小写，永不为 null）。 */
    public String id() {
        return id;
    }

    /**
     * 按配置 id 查找阵营（大小写不敏感，会 trim）。
     *
     * @param id 配置里的队伍字段
     * @return 匹配的阵营；null / 空串 / 未知值返回 null（调用方决定回退策略）
     */
    public static BombTeam byId(String id) {
        if (id == null) {
            return null;
        }
        String key = id.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) {
            return null;
        }
        for (BombTeam team : values()) {
            if (team.id.equals(key)) {
                return team;
            }
        }
        return null;
    }

    /**
     * @return 对方阵营（{@link #ATTACKER} 与 {@link #DEFENDER} 互为对手）；永不为 null。
     */
    public BombTeam opponent() {
        return this == ATTACKER ? DEFENDER : ATTACKER;
    }
}
