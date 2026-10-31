package com.deltanexus.system.match.bomb;

import java.util.Objects;
import java.util.UUID;

/**
 * 爆破对局产生的玩法事件（0.6.0Beta W4-B，纯数据，无 Minecraft 依赖）。
 *
 * <p>职责：把状态机内部发生的事实（回合开始/结束、下包、拆包、爆炸、整场结束、击杀奖励、
 * 指令事件）以不可变记录的形式排入实例事件队列，由 W4-C 世界侧每 tick 消费
 * （{@code BombMatchInstance#drainEvents()}），用于播放音效/粒子/广播/派发指令。
 * 状态机本身<b>不</b>执行任何世界操作。</p>
 *
 * <p>字段约定：
 * <ul>
 *   <li>{@code kind} 事件种类（必填）。</li>
 *   <li>{@code player} 主玩家（击杀者 / 拆包者 / 下包者；无则 null）。</li>
 *   <li>{@code target} 目标玩家（被击杀者；无则 null）。</li>
 *   <li>{@code x/y/z} 世界坐标（下包/爆炸事件使用；其余为 0）。</li>
 *   <li>{@code value} 数值：{@link Kind#ROUND_START} = 回合号，{@link Kind#ROUND_END} /
 *       {@link Kind#MATCH_END} = 胜方序数（{@link #winnerTeam()} 解析，平局 -1），
 *       {@link Kind#KILL_REWARD} = 奖励金额。</li>
 *   <li>{@code text} 文本：{@link Kind#ROUND_END} = 原因语言键，{@link Kind#COMMAND} = 指令原文；
 *       其余为空串（不为 null）。</li>
 * </ul>
 *
 * <p>线程模型：不可变记录，任意线程可安全读取。</p>
 *
 * @param kind   事件种类（不能为 null）
 * @param player 主玩家 UUID
 * @param target 目标玩家 UUID
 * @param x      坐标 X
 * @param y      坐标 Y
 * @param z      坐标 Z
 * @param value  数值（含义随种类变化）
 * @param text   文本（原因语言键 / 指令原文，永不 null）
 */
public record BombEvent(Kind kind, UUID player, UUID target, double x, double y, double z, int value,
                        String text) {

    /** 事件种类（序数不对外承诺，客户端/世界侧按名称分支）。 */
    public enum Kind {
        /** 回合开始（value = 回合号）。 */
        ROUND_START,
        /** 回合结束（value = 胜方序数，text = 原因语言键）。 */
        ROUND_END,
        /** C4 已安装（x/y/z = 安装点）。 */
        PLANTED,
        /** C4 已被拆除（player = 拆包者）。 */
        DEFUSED,
        /** C4 已爆炸（x/y/z = 安装点）。 */
        EXPLODED,
        /** 整场结束（value = 最终胜方序数，平局 -1）。 */
        MATCH_END,
        /** 击杀奖励已发放（player = 击杀者，target = 被击杀者，value = 奖励金额）。 */
        KILL_REWARD,
        /** 指令事件（text = 待执行的指令原文）。 */
        COMMAND
    }

    /**
     * 紧凑构造器：校验种类非空、文本归一为空串（避免消费方每处判空）。
     */
    public BombEvent {
        Objects.requireNonNull(kind, "事件种类不能为空");
        if (text == null) {
            text = "";
        }
    }

    /**
     * @return 胜方阵营：{@link Kind#ROUND_END} / {@link Kind#MATCH_END} 且 value 合法时返回对应
     *         阵营；其余事件或平局（value = -1）返回 null
     */
    public BombTeam winnerTeam() {
        BombTeam[] all = BombTeam.values();
        if (value < 0 || value >= all.length) {
            return null;
        }
        return all[value];
    }

    // ------------------------------------------------------------------ 静态工厂

    /**
     * 回合开始事件。
     *
     * @param round 回合号（从 1 开始）
     * @return 事件
     */
    public static BombEvent roundStart(int round) {
        return new BombEvent(Kind.ROUND_START, null, null, 0, 0, 0, round, "");
    }

    /**
     * 回合结束事件。
     *
     * @param winner    胜方（不能为 null）
     * @param reasonKey 原因语言键（如 {@code msg.dn.bomb.round.timeout}）
     * @return 事件
     */
    public static BombEvent roundEnd(BombTeam winner, String reasonKey) {
        Objects.requireNonNull(winner, "胜方不能为空");
        return new BombEvent(Kind.ROUND_END, null, null, 0, 0, 0, winner.ordinal(), reasonKey);
    }

    /**
     * C4 安装事件。
     *
     * @param x 安装点 X
     * @param y 安装点 Y
     * @param z 安装点 Z
     * @return 事件
     */
    public static BombEvent planted(double x, double y, double z) {
        return new BombEvent(Kind.PLANTED, null, null, x, y, z, 0, "");
    }

    /**
     * C4 被拆除事件。
     *
     * @param by 拆包者 UUID
     * @return 事件
     */
    public static BombEvent defused(UUID by) {
        return new BombEvent(Kind.DEFUSED, by, null, 0, 0, 0, 0, "");
    }

    /**
     * C4 爆炸事件。
     *
     * @param x 爆炸点 X
     * @param y 爆炸点 Y
     * @param z 爆炸点 Z
     * @return 事件
     */
    public static BombEvent exploded(double x, double y, double z) {
        return new BombEvent(Kind.EXPLODED, null, null, x, y, z, 0, "");
    }

    /**
     * 整场结束事件。
     *
     * @param winner 最终胜方；平局传 null（value 记为 -1）
     * @return 事件
     */
    public static BombEvent matchEnd(BombTeam winner) {
        return new BombEvent(Kind.MATCH_END, null, null, 0, 0, 0, winner == null ? -1 : winner.ordinal(), "");
    }

    /**
     * 击杀奖励事件。
     *
     * @param killer 击杀者 UUID
     * @param victim 被击杀者 UUID
     * @param reward 已发放的奖励金额
     * @return 事件
     */
    public static BombEvent kill(UUID killer, UUID victim, int reward) {
        return new BombEvent(Kind.KILL_REWARD, killer, victim, 0, 0, 0, reward, "");
    }

    /**
     * 指令事件。
     *
     * @param cmd 指令原文（可为 null，归一为空串）
     * @return 事件
     */
    public static BombEvent command(String cmd) {
        return new BombEvent(Kind.COMMAND, null, null, 0, 0, 0, 0, cmd);
    }
}
