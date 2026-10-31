package com.deltanexus.system.tool;

/**
 * 选择界面的「kind」常量表（W12 扩展）。
 *
 * <p>W11 的 kind 0..5 定义在 {@code S2CToolSelectOptionsPacket}
 * （{@code KIND_LOOT_TABLE}/{@code KIND_EXTRACT}/{@code KIND_RAID}/{@code KIND_SPAWNER}/
 * {@code KIND_BOMB_SPAWNER}/{@code KIND_BOMB_GROUP}，<b>编码格式不能变</b>），本类只新增 6 以上，
 * 这样既能复用现有包，又不用碰禁改的 {@code PacketHandler}。</p>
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

    /** 炸弹安放点棒：选爆破战局（第一跳）。 */
    public static final int KIND_BOMB_DEF_PLANT = 11;

    /** 炸弹拆包点棒：选爆破战局（第一跳）。 */
    public static final int KIND_BOMB_DEF_DEFUSE = 12;

    /** 世界规则棒：选维度（第一跳）。 */
    public static final int KIND_RULE_DIM = 13;

    /** 世界规则棒：选功能开关（第二跳）。 */
    public static final int KIND_RULE_FEATURE = 14;

    /** 传送棒：选点位（维度内所有可用点位）。 */
    public static final int KIND_TELEPORT = 15;

    /** 战利品试抽棒：选战利品表。 */
    public static final int KIND_LOOT_ROLL = 16;

    private ToolSelectKinds() {
    }

    /** @return 本类新增的 kind 数量（自检/测试用） */
    public static int count() {
        return 11;
    }

    /**
     * 该 kind 是否是「还有下一跳」的中间步骤。
     *
     * <p>中间步骤点选后服务端会立刻推一批新选项（同一只手、同一个物品），
     * 客户端据此让界面继续停留而不是先关再开。与
     * {@code S2CToolSelectOptionsPacket#isIntermediate()}（只认 W11 的
     * {@code KIND_BOMB_SPAWNER}）互补：那个方法所在的包由主分支维护，本轮不改。</p>
     *
     * @param kind kind 值
     * @return 有后续步骤返回 true
     */
    public static boolean isIntermediate(int kind) {
        return switch (kind) {
            case KIND_EXTRACT_EDIT, KIND_EXTRACT_SHAPE, KIND_EXTRACT_REQUIREMENT, KIND_EXTRACT_TIME,
                 KIND_RULE_DIM, KIND_BOMB_DEF_PLANT, KIND_BOMB_DEF_DEFUSE -> true;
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
