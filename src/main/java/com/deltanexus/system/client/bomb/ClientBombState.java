package com.deltanexus.system.client.bomb;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 爆破客户端状态缓存（0.6.0Beta / 模块四 · W4-D 客户端）。
 *
 * <p>由 {@code S2CBombStatePacket} / {@code S2CBombShopPacket} 的客户端处理器填充，
 * 由 {@code BombHudOverlay} 与 {@code ClientBombCommand} 只读消费。本类只保存数据，
 * 不涉及任何渲染逻辑，也不引用任何服务端类（阶段用 int 序数与 {@code BombRoundPhase} 对齐）。</p>
 *
 * <p><b>契约</b>：W4-D 的包处理器会调用 {@link #setState(State)} / {@link #setShop(String, List)} /
 * {@link #setLastAction(String)}；HUD 与命令读取 {@link #state()} / {@link #shop()} /
 * {@link #lastAction()}。修改这些签名前必须同步两侧实现与 {@code PacketHandler} 注册顺序。</p>
 */
public final class ClientBombState {

    /**
     * 一份完整的爆破回合状态（字段与 {@code S2CBombStatePacket} 一一对应）。
     *
     * @param matchId          战局 id（非空；空 id 的包会被包处理器解释为「清空」）
     * @param phase            回合阶段序数，取值见 {@code PHASE_*} 常量
     * @param round           回合号（从 1 开始）
     * @param attackerScore    C 方比分
     * @param defenderScore    CT 方比分
     * @param secondsLeft      当前阶段剩余秒数
     * @param money            该玩家当前战局金钱（对局内独立经济）
     * @param planted          C4 是否已安装
     * @param plantX           C4 安装点 x（服务端暂无坐标 accessor 时为 0）
     * @param plantY           C4 安装点 y
     * @param plantZ           C4 安装点 z
     * @param fuseSecondsLeft  C4 剩余引爆秒数（未安装为 0）
     * @param buyable          当前阶段是否允许购买
     * @param attackersAlive   C 方存活人数
     * @param defendersAlive   CT 方存活人数
     */
    public record State(String matchId,
                        int phase,
                        int round,
                        int attackerScore,
                        int defenderScore,
                        int secondsLeft,
                        int money,
                        boolean planted,
                        double plantX,
                        double plantY,
                        double plantZ,
                        int fuseSecondsLeft,
                        boolean buyable,
                        int attackersAlive,
                        int defendersAlive) {
    }

    /**
     * 商店条目（含「每人每回合」限购剩余次数）。
     *
     * @param remaining 剩余可购买次数；{@code < 0} 表示本回合不限购
     */
    public record ShopEntry(String id, String iconItem, String kind, int price, int remaining) {

        /** @return 本回合是否不限购（对应配置 {@code limit_per_round = 0}）。 */
        public boolean unlimited() {
            return remaining < 0;
        }
    }

    // 阶段序数：与 BombRoundPhase.ordinal() 严格对齐（禁止改序，只能追加并同步两端）。
    public static final int PHASE_WAITING = 0;
    public static final int PHASE_PREP = 1;
    public static final int PHASE_ROUND = 2;
    public static final int PHASE_BOMB_PLANTED = 3;
    public static final int PHASE_ROUND_END = 4;
    public static final int PHASE_MATCH_END = 5;
    /** 未知阶段（协议越界时使用，不代表服务端枚举值）。 */
    public static final int PHASE_UNKNOWN = -1;

    private static volatile State state;
    private static volatile List<ShopEntry> shop = List.of();
    private static volatile String shopMatchId = "";
    private static volatile String lastAction = "";
    private static volatile long lastActionAt = 0L;

    private ClientBombState() {
    }

    /** 收到状态推送时整体替换；{@code null} 等价于清空。 */
    public static void setState(State value) {
        if (value == null) {
            state = null;
        } else {
            state = normalize(value);
        }
    }

    /** 当前爆破状态；不在爆破对局中时为 {@code null}。 */
    public static State state() {
        return state;
    }

    /** 是否已收到有效状态（HUD 的显示前提）。 */
    public static boolean hasState() {
        return state != null;
    }

    /** 离开战局 / 收到空 id 状态包 / 断线时整体清空。 */
    public static void clear() {
        state = null;
        shop = List.of();
        shopMatchId = "";
        lastAction = "";
        lastActionAt = 0L;
    }

    /** 收到商店目录时整体替换（空列表 = 清空但不改变所属战局 id 语义）。 */
    public static void setShop(String matchId, List<ShopEntry> entries) {
        shopMatchId = matchId == null ? "" : matchId;
        if (entries == null || entries.isEmpty()) {
            shop = List.of();
            return;
        }
        List<ShopEntry> copy = new ArrayList<>(entries.size());
        for (ShopEntry entry : entries) {
            if (entry != null) {
                copy.add(entry);
            }
        }
        shop = Collections.unmodifiableList(copy);
    }

    /** 当前商店目录（只读，永不 null）。 */
    public static List<ShopEntry> shop() {
        return shop;
    }

    /** 是否已收到商店目录。 */
    public static boolean hasShop() {
        return !shop.isEmpty();
    }

    /** 商店目录所属战局 id（诊断用，正常情况下与 {@link #state()} 的 matchId 相同）。 */
    public static String shopMatchId() {
        return shopMatchId;
    }

    /** 清空商店缓存（离开战局 / 收到空 id 商店包）。 */
    public static void clearShop() {
        shop = List.of();
        shopMatchId = "";
    }

    /** 最近一条客户端操作提示（购买/下包/拆包请求或被拒绝的原因），空串表示无。 */
    public static String lastAction() {
        return lastAction;
    }

    /** 是否有待展示的操作提示。 */
    public static boolean hasLastAction() {
        return !lastAction.isEmpty();
    }

    /** 记录一条操作提示并打上时间戳（HUD 只在数秒内展示）。 */
    public static void setLastAction(String action) {
        lastAction = action == null ? "" : action.trim();
        lastActionAt = System.currentTimeMillis();
    }

    /** 最近一条操作提示的时间戳（毫秒，0 表示没有）。 */
    public static long lastActionAt() {
        return lastActionAt;
    }

    /** 清除操作提示（商店刷新成功 / HUD 展示超时）。 */
    public static void clearLastAction() {
        lastAction = "";
        lastActionAt = 0L;
    }

    /** 归一化：null 字符串 → 空串、负值 → 0、非有限坐标 → 0、未知阶段 → {@link #PHASE_UNKNOWN}。 */
    private static State normalize(State value) {
        return new State(
                value.matchId() == null ? "" : value.matchId(),
                value.phase() < PHASE_WAITING || value.phase() > PHASE_MATCH_END ? PHASE_UNKNOWN : value.phase(),
                Math.max(0, value.round()),
                Math.max(0, value.attackerScore()),
                Math.max(0, value.defenderScore()),
                Math.max(0, value.secondsLeft()),
                Math.max(0, value.money()),
                value.planted(),
                finite(value.plantX()),
                finite(value.plantY()),
                finite(value.plantZ()),
                Math.max(0, value.fuseSecondsLeft()),
                value.buyable(),
                Math.max(0, value.attackersAlive()),
                Math.max(0, value.defendersAlive()));
    }

    private static double finite(double value) {
        return Double.isFinite(value) ? value : 0.0D;
    }
}
