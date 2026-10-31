package com.deltanexus.system.match.bomb;

/**
 * 爆破商店购买校验（0.6.0Beta / W4-C，纯逻辑，可 GameTest）。
 *
 * <p>职责：把「能不能买」从 {@link BombShopService} 的<b>副作用</b>（扣钱、给物品、发指令）里
 * 拆出来，做成无状态的判定函数，保证：</p>
 *
 * <ul>
 *   <li>同一套拒绝原因在服务端与测试里完全一致；</li>
 *   <li>拒绝原因直接是<b>语言键</b>，协议包 {@code S2CBombShopPacket} / 客户端提示无需二次映射；</li>
 *   <li>六个分支互斥且顺序固定：商店关闭 → 条目不存在/空 → 不在购买阶段 → 钱不够 → 达限购 →
 *       （全部通过）可购买。顺序固定是为了让「商店关闭」优先于其它原因，避免给玩家错误提示。</li>
 * </ul>
 *
 * <p>线程模型：无状态静态工具，任意线程可调用。</p>
 */
public final class BombPurchaseGuard {

    /** 可购买。 */
    public static final String REASON_OK = "msg.dn.bomb.buy.ok";
    /** 商店整体关闭（{@code shop.enabled=false} 或商店为 null）。 */
    public static final String REASON_SHOP_DISABLED = "msg.dn.bomb.buy.shop_disabled";
    /** 请求的条目 id 为空 / 被配置禁用。 */
    public static final String REASON_DISABLED_ENTRY = "msg.dn.bomb.buy.disabled_entry";
    /** 当前不在购买阶段（只有 {@link BombRoundPhase#PREP} 可购买）。 */
    public static final String REASON_PHASE = "msg.dn.bomb.buy.phase";
    /** 余额不足。 */
    public static final String REASON_NO_MONEY = "msg.dn.bomb.buy.no_money";
    /** 达到每人每回合限购。 */
    public static final String REASON_LIMIT = "msg.dn.bomb.buy.limit";
    /** 条目不存在 / 其它未知原因。 */
    public static final String REASON_UNKNOWN = "msg.dn.bomb.buy.unknown";

    private BombPurchaseGuard() {
    }

    /**
     * 校验结果（不可变）。
     *
     * @param ok        是否可购买
     * @param reasonKey 语言键：{@code ok=true} 时为 {@link #REASON_OK}，否则为具体拒绝原因
     */
    public record Decision(boolean ok, String reasonKey) {

        /** 紧凑构造器：reasonKey null 归一为 {@link #REASON_UNKNOWN}。 */
        public Decision {
            reasonKey = reasonKey == null ? REASON_UNKNOWN : reasonKey;
        }

        /** @return 是否被拒绝。 */
        public boolean denied() {
            return !ok;
        }
    }

    /**
     * 校验一次购买请求（六类拒绝原因，顺序固定）。
     *
     * @param shop            商店配置（可为 null）
     * @param entryId         请求购买的条目 id（可为 null/空白）
     * @param phase           当前回合阶段（可为 null）
     * @param money           玩家当前余额（负数按 0）
     * @param boughtThisRound 本回合该条目已购数量（负数按 0）
     * @return 校验结果，永不返回 null
     */
    public static Decision check(BombDefinition.Shop shop, String entryId, BombRoundPhase phase,
                                 int money, int boughtThisRound) {
        if (shop == null || !shop.enabled()) {
            return new Decision(false, REASON_SHOP_DISABLED);
        }
        String id = entryId == null ? "" : entryId.trim();
        if (id.isEmpty()) {
            return new Decision(false, REASON_DISABLED_ENTRY);
        }
        BombDefinition.ShopEntry entry = findEntry(shop, id);
        if (entry == null) {
            return new Decision(false, REASON_UNKNOWN);
        }
        if (phase != BombRoundPhase.PREP) {
            return new Decision(false, REASON_PHASE);
        }
        if (entry.price() > 0 && Math.max(0, money) < entry.price()) {
            return new Decision(false, REASON_NO_MONEY);
        }
        if (entry.limitPerRound() > 0 && Math.max(0, boughtThisRound) >= entry.limitPerRound()) {
            return new Decision(false, REASON_LIMIT);
        }
        return new Decision(true, REASON_OK);
    }

    /**
     * 在商店里按 id 找条目。
     *
     * @param shop    商店配置（可为 null）
     * @param entryId 条目 id（可为 null）
     * @return 匹配的条目（精确匹配、大小写敏感）；找不到返回 null
     */
    public static BombDefinition.ShopEntry findEntry(BombDefinition.Shop shop, String entryId) {
        if (shop == null || entryId == null || entryId.isBlank()) {
            return null;
        }
        String id = entryId.trim();
        for (BombDefinition.ShopEntry entry : shop.entries()) {
            if (entry != null && entry.id().equals(id)) {
                return entry;
            }
        }
        return null;
    }

    /**
     * @param phase 回合阶段
     * @return 是否处于可购买阶段（仅 {@link BombRoundPhase#PREP}）
     */
    public static boolean isBuyPhase(BombRoundPhase phase) {
        return phase == BombRoundPhase.PREP;
    }
}
