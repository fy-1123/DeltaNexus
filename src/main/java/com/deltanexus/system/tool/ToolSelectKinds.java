package com.deltanexus.system.tool;

/**
 * 单列表选择界面的「kind」常量表（W12 扩展，36 期收口）。
 *
 * <p>36 期删除战利品组与世界组后，单列表选择界面只剩「门卡绑定棒」一个 kind
 * （战局出生点棒走 {@link ToolFormService} 的单页表单）。<b>数值编号不能改</b>：
 * kind 是线上编码，旧客户端按号识别。</p>
 */
public final class ToolSelectKinds {

    /** 门卡绑定棒：选要绑定的卡定义。 */
    public static final int KIND_DOOR_CARD = 17;

    private ToolSelectKinds() {
    }

    /** @return 本类仍在用的 kind 数量（自检/测试用） */
    public static int count() {
        return 1;
    }

    /**
     * 该 kind 是否是「还有下一跳」的中间步骤。
     *
     * <p>单列表界面全部是终态选择（选完即写 NBT 并关界面），恒返回 false；
     * 保留方法供客户端统一判定。</p>
     *
     * @param kind kind 值
     * @return 恒 false
     */
    public static boolean isIntermediate(int kind) {
        return false;
    }

    /**
     * 该 kind 是否由本类定义（&ge; {@link #KIND_DOOR_CARD}）。
     *
     * @param kind kind 值
     * @return 本类定义返回 true
     */
    public static boolean isExtended(int kind) {
        return kind >= KIND_DOOR_CARD;
    }
}
