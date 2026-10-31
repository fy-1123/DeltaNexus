package com.deltanexus.system.match.bomb;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 爆破对局内的独立经济系统（0.6.0Beta W4-B，纯逻辑）。
 *
 * <p>关键约束（方案 §零 D5，已确认）：本经济是<b>对局内独立金钱 {@code match_money}</b>，
 * 与模组货币 {@code CurrencyManager} <b>完全无关</b>——不读不写模组账户，战局结束即销毁。
 * 因此本类刻意不 import 任何货币/玩家类，可脱离服务端单测。</p>
 *
 * <p>规则：
 * <ul>
 *   <li>初始金钱：{@link BombDefinition.Economy#startMoney()}（玩家首次被登记时生效）。</li>
 *   <li>每回合开始：{@link #resetRound()} 给所有已登记玩家发 {@code round_base} 底薪，
 *       并清零「每人每回合」的击杀计数与商店限购计数。</li>
 *   <li>击杀奖励：{@link BombMatchInstance#recordKill(UUID, UUID)} 跨队击杀时调用
 *       {@link #add(UUID, int)} 与 {@link #addKill(UUID)}。</li>
 *   <li>商店：{@link #purchase(UUID, String, int, int)} 原子完成「校验限购 → 扣钱 → 计数」，</li>
 * </ul>
 *
 * <p>数值防御：所有金额钳制在 {@code [0, Integer.MAX_VALUE]}；非法入参（null / 负额）按无操作
 * 处理，不抛异常。</p>
 *
 * <p>线程模型：方法均为 synchronized（与 {@link BombMatchInstance#tick} 主线程约定一致；
 * 做成同步是为了 GameTest 与未来跨线程查询安全）。</p>
 */
public final class BombEconomy {

    /** 配置缺失时的兜底经济参数（与方案 §3.2 默认值一致）。 */
    private static final BombDefinition.Economy DEFAULT =
            new BombDefinition.Economy(800, 1900, 300, 300, 200, 1000);

    /** 经济配置（永不为 null）。 */
    private final BombDefinition.Economy cfg;
    /** 玩家余额；缺省值由 {@link #startMoney()} 提供（不在表里 = 未登记）。 */
    private final Map<UUID, Integer> money = new ConcurrentHashMap<>();
    /** 本回合击杀计数（回合切换清零）。 */
    private final Map<UUID, Integer> kills = new ConcurrentHashMap<>();
    /** 本回合商店购买计数：玩家 → (条目 id → 已购数量)。 */
    private final Map<UUID, Map<String, Integer>> purchases = new ConcurrentHashMap<>();

    /**
     * @param cfg 经济配置（可为 null，回落到方案默认值）
     */
    public BombEconomy(BombDefinition.Economy cfg) {
        this.cfg = cfg != null ? cfg : DEFAULT;
    }

    // ------------------------------------------------------------------ 配置读取

    /** @return 生效的经济配置（永不为 null）。 */
    public BombDefinition.Economy config() {
        return cfg;
    }

    /** @return 初始金钱（{@code start_money}）。 */
    public int startMoney() {
        return Math.max(0, cfg.startMoney());
    }

    /** @return 每回合底薪（{@code round_base}）。 */
    public int roundBase() {
        return Math.max(0, cfg.roundBase());
    }

    /** @return 下包奖励（{@code plant_reward}）。 */
    public int plantReward() {
        return Math.max(0, cfg.plantReward());
    }

    /** @return 拆包奖励（{@code defuse_reward}）。 */
    public int defuseReward() {
        return Math.max(0, cfg.defuseReward());
    }

    /** @return 击杀奖励（{@code kill_reward}）。 */
    public int killReward() {
        return Math.max(0, cfg.killReward());
    }

    /** @return 全灭奖励（{@code team_wipe_reward}）。 */
    public int teamWipeReward() {
        return Math.max(0, cfg.teamWipeReward());
    }

    // ------------------------------------------------------------------ 余额

    /**
     * 登记玩家：首次登记时把余额设为 {@code start_money}；已登记则不动。
     *
     * @param player 玩家 UUID（null 无操作）
     */
    public synchronized void registerPlayer(UUID player) {
        if (player == null) {
            return;
        }
        money.putIfAbsent(player, startMoney());
    }

    /**
     * 批量登记玩家（开局/回合开始时调用）。
     *
     * @param players 玩家集合（null 无操作）
     */
    public synchronized void registerPlayers(Collection<UUID> players) {
        if (players == null) {
            return;
        }
        for (UUID player : players) {
            registerPlayer(player);
        }
    }

    /**
     * 查询余额：未登记玩家按 {@link #startMoney()} 返回（不写入表）。
     *
     * @param player 玩家 UUID
     * @return 余额；player 为 null 返回 0
     */
    public synchronized int money(UUID player) {
        if (player == null) {
            return 0;
        }
        Integer value = money.get(player);
        return value == null ? startMoney() : value;
    }

    /**
     * 加钱（饱和到 {@link Integer#MAX_VALUE}）。
     *
     * @param player 玩家 UUID
     * @param amount 金额（负数无操作）
     * @return 加钱后的余额
     */
    public synchronized int add(UUID player, int amount) {
        if (player == null || amount <= 0) {
            return money(player);
        }
        int current = money(player);
        int next = (int) Math.min(Integer.MAX_VALUE, (long) current + amount);
        money.put(player, next);
        return next;
    }

    /**
     * 直接设置余额（负值按 0）。
     *
     * @param player 玩家 UUID（null 无操作）
     * @param value  新余额
     * @return 实际设置后的余额
     */
    public synchronized int set(UUID player, int value) {
        int next = Math.max(0, value);
        if (player != null) {
            money.put(player, next);
        }
        return next;
    }

    /**
     * 扣钱：余额不足时不动。
     *
     * @param player 玩家 UUID
     * @param amount 金额（负数非法，返回 false）
     * @return 是否扣款成功
     */
    public synchronized boolean spend(UUID player, int amount) {
        if (player == null || amount < 0) {
            return false;
        }
        if (amount == 0) {
            return true;
        }
        int current = money(player);
        if (current < amount) {
            return false;
        }
        money.put(player, current - amount);
        return true;
    }

    /**
     * @return 余额快照（不可变；只含已登记玩家）
     */
    public synchronized Map<UUID, Integer> snapshot() {
        return Map.copyOf(money);
    }

    // ------------------------------------------------------------------ 回合制计数

    /**
     * @param player 玩家 UUID
     * @return 本回合该玩家击杀计数（未击杀返回 0）
     */
    public synchronized int killsThisRound(UUID player) {
        Integer value = player == null ? null : kills.get(player);
        return value == null ? 0 : value;
    }

    /**
     * 累加一次本回合击杀计数。
     *
     * @param player 玩家 UUID（null 无操作）
     * @return 累加后的计数
     */
    public synchronized int addKill(UUID player) {
        if (player == null) {
            return 0;
        }
        int next = killsThisRound(player) + 1;
        kills.put(player, next);
        return next;
    }

    /**
     * @param player  玩家 UUID
     * @param entryId 商店条目 id
     * @return 本回合该条目已购数量（未购返回 0）
     */
    public synchronized int purchaseCount(UUID player, String entryId) {
        if (player == null || entryId == null) {
            return 0;
        }
        Map<String, Integer> perPlayer = purchases.get(player);
        if (perPlayer == null) {
            return 0;
        }
        Integer count = perPlayer.get(entryId);
        return count == null ? 0 : count;
    }

    /**
     * 购买（原子）：校验每人每回合限购 → 扣钱 → 计数 +1。
     *
     * @param player       玩家 UUID
     * @param entryId      商店条目 id（不能为 null）
     * @param price        价格（负数按 0）
     * @param limitPerRound 每回合限购数；{@code <= 0} 表示不限
     * @return 是否购买成功（余额不足 / 达限购 / 非法入参均为 false）
     */
    public synchronized boolean purchase(UUID player, String entryId, int price, int limitPerRound) {
        if (player == null || entryId == null || entryId.isBlank()) {
            return false;
        }
        if (limitPerRound > 0 && purchaseCount(player, entryId) >= limitPerRound) {
            return false;
        }
        if (!spend(player, Math.max(0, price))) {
            return false;
        }
        purchases.computeIfAbsent(player, id -> new LinkedHashMap<>())
                .merge(entryId, 1, Integer::sum);
        return true;
    }

    /**
     * 回合开始：给所有已登记玩家发 {@code round_base} 底薪，并清零击杀/限购计数。
     */
    public synchronized void resetRound() {
        int base = roundBase();
        if (base > 0) {
            for (UUID player : money.keySet()) {
                add(player, base);
            }
        }
        kills.clear();
        purchases.clear();
    }

    /**
     * 清空全部状态（测试 / 战局销毁用）。
     */
    public synchronized void clear() {
        money.clear();
        kills.clear();
        purchases.clear();
    }

    @Override
    public String toString() {
        return "BombEconomy{players=" + money.size() + ", base=" + roundBase() + '}';
    }
}
