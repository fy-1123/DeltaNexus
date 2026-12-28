package com.deltanexus.system.tool;

/**
 * 选择界面的「kind」常量表（W12 扩展）。
 *
 * <p>W11 的 kind 0..3 定义在 {@code S2CToolSelectOptionsPacket}
 * （{@code KIND_LOOT_TABLE}/{@code KIND_EXTRACT}/{@code KIND_RAID}/{@code KIND_SPAWNER}，
 * <b>编码格式不能变</b>），本类只新增 6 以上，这样既能复用现有包，又不用碰禁改的
 * {@code PacketHandler}。★ B13-A 删爆破后 4 与 5 号空洞保留不补（kind 是线上编码，
 * 挪号会让旧客户端把「选点位组」当成「选刷兵器」）。</p>
 *
 * <p>取值即「服务端推了哪个选择界面」；{@code ToolSelectionService.applySelection} 用它决定
 * 选中后的动作。</p>
 */
public final class ToolSelectKinds {

    /** 撤离点编辑菜单（形状 / 需求 / 时间 / 启用）。 */
    public static final int KIND_EXTRACT_EDIT = 6;

    /** 撤离点形状（box / cylinder）。 */
    public static final int KIND_EXTRACT_SHAPE = 7;

    /** 撤离点需求模式（none / lever / item / currency）。 */
    public static final int KIND_EXTRACT_REQUIREMENT = 8;

    /** 撤离点时间（预热 / 开放 / 停留）。 */
    public static final int KIND_EXTRACT_TIME = 9;

    /** 刷兵点的录入模式（单点 / 矩形区域）。 */
    public static final int KIND_SPAWNER_MODE = 10;

    /** 世界规则棒：选维度（第一跳）。 */
    public static final int KIND_RULE_DIM = 13;

    /** 世界规则棒：选功能开关（第二跳）。 */
    public static final int KIND_RULE_FEATURE = 14;

    /** 传送棒：选点位（维度内所有可用点位）。 */
    public static final int KIND_TELEPORT = 15;

    /** 战利品试抽棒：选战利品表。 */
    public static final int KIND_LOOT_ROLL = 16;

    /** 门卡绑定棒：选要绑定的卡定义。 */
    public static final int KIND_DOOR_CARD = 17;

    /** 撤离点棒：选所属战局（战局绑定式第一跳）。 */
    public static final int KIND_EXTRACT_RAID = 18;

    /** 撤离点结算方式（stay / round_end）。 */
    public static final int KIND_EXTRACT_SETTLEMENT = 19;

    /** 撤离点出现概率（100/75/50/25/10%）。 */
    public static final int KIND_EXTRACT_PROBABILITY = 20;

    /** 撤离点每局最多开启次数（1/2/3/不限）。 */
    public static final int KIND_EXTRACT_MAX_OPENS = 21;

    /** 撤离点启用 / 停用（32 期标签页：启用 页）。 */
    public static final int KIND_EXTRACT_ENABLED = 22;

    private ToolSelectKinds() {
    }

    /** @return 本类新增的 kind 数量（自检/测试用） */
    public static int count() {
        return 15;
    }

    /**
     * 该 kind 是否是「还有下一跳」的中间步骤。
     *
     * <p>中间步骤点选后服务端会立刻推一批新选项（同一只手、同一个物品），
     * 客户端据此让界面继续停留而不是先关再开。B13-A 删爆破后 W11 那侧不再有中间步骤，
     * 全部门槛都在本类判定。</p>
     *
     * @param kind kind 值
     * @return 有后续步骤返回 true
     */
    public static boolean isIntermediate(int kind) {
        return switch (kind) {
            case KIND_EXTRACT_EDIT, KIND_EXTRACT_SHAPE, KIND_EXTRACT_REQUIREMENT, KIND_EXTRACT_TIME,
                 KIND_EXTRACT_RAID, KIND_EXTRACT_SETTLEMENT, KIND_EXTRACT_PROBABILITY,
                 KIND_EXTRACT_MAX_OPENS, KIND_EXTRACT_ENABLED, KIND_RULE_DIM -> true;
            default -> false;
        };
    }

    /**
     * 该 kind 是否由本类定义（&ge; {@link #KIND_EXTRACT_EDIT}）。
     *
     * @param kind kind 值
     * @return 本类定义返回 true
     */
    public static boolean isExtended(int kind) {
        return kind >= KIND_EXTRACT_EDIT;
    }
}
