package com.deltanexus.system.match.bomb;

import com.deltanexus.system.match.core.MatchEvents;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.S2CBombShopPacket;
import com.deltanexus.system.network.packet.S2CBombStatePacket;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * 爆破商店服务（0.6.0Beta / W4-C，仅服务端）。
 *
 * <p>职责：把一次购买请求做成「校验 → 扣钱 → 记录限购 → 发放 payload → 回包 → 写日志」的完整事务。
 * 校验的纯逻辑在 {@link BombPurchaseGuard}；本类负责副作用与回包。</p>
 *
 * <p><b>限购归属</b>：方案 §3.2 的「每人每回合限购」由本类的 {@link #BOUGHT} 维护
 * （{@code Map<UUID, Map<entryId, count>>}），与 {@link BombEconomy} 的余额/击杀奖励解耦：
 * {@link BombEconomy#resetRound()} 只负责回合底薪与击杀数，限购计数由
 * {@link #onRoundStart(BombMatchInstance)} 与 {@link #resetRound(UUID)} 清零。这样 W4-B 的
 * 回合状态机不依赖商店实现，双方只通过 {@link BombMatchInstance#economy()} 交换余额。</p>
 *
 * <p>发放规则（对应方案 §3.2 商店配置）：</p>
 *
 * <ul>
 *   <li>{@link BombDefinition.ShopEntry.Kind#ITEM}：{@link BombPayloadParser} 解析 payload 的
 *       「id[count]{snbt}」三元组，{@code inventory.add} 优先，放不下就 {@code player.drop}
 *       ——<b>绝不静默丢弃</b>；物品 id 不存在 / payload 非法视为发放失败并退款。</li>
 *   <li>{@link BombDefinition.ShopEntry.Kind#COMMAND}：把 payload 的 {@code %player%} 换成玩家名，
 *       交给 {@link MatchEvents#dispatchCommands}（控制台身份、输出抑制）执行；指令为空/服务器不可用视为失败并退款。</li>
 * </ul>
 *
 * <p>任何失败路径都会：退款（{@link BombEconomy#add}）、撤销限购计数、重发商店包刷新余额、
 * 写一行 {@code logs/deltanexus/match/bomb-<date>.log}。</p>
 *
 * <p>线程模型：{@link BOUGHT} 是不可变值 + 并发 Map（每个玩家的内层 Map 用
 * {@code synchronized} 保护）；购买链路由服务端主线程（{@code DnPacket.runOnServer}）串行调用。</p>
 */
public final class BombShopService {

    /** 每人每回合的购买计数：UUID → (条目 id → 已购数量)。 */
    private static final Map<UUID, Map<String, Integer>> BOUGHT = new ConcurrentHashMap<>();

    private BombShopService() {
    }

    /**
     * 购买结果（不可变）。
     *
     * @param ok         是否购买成功
     * @param reasonKey  语言键（成功为 {@link BombPurchaseGuard#REASON_OK}）
     * @param newBalance 处理后的余额（失败时为当前余额）
     */
    public record Result(boolean ok, String reasonKey, int newBalance) {

        /** 紧凑构造器：reasonKey null 归一为 unknown。 */
        public Result {
            reasonKey = reasonKey == null ? BombPurchaseGuard.REASON_UNKNOWN : reasonKey;
        }
    }

    /**
     * 处理一次购买请求（服务端权威）。
     *
     * @param player   购买玩家（可为 null，null 直接失败）
     * @param instance 玩家所在爆破对局（可为 null）
     * @param nowMs    当前时间戳（毫秒，由调用方/tick 传入）
     * @param entryId  请求的商店条目 id
     * @return 购买结果，永不返回 null
     */
    public static Result buy(ServerPlayer player, BombMatchInstance instance, long nowMs, String entryId) {
        if (player == null || instance == null) {
            return new Result(false, BombPurchaseGuard.REASON_UNKNOWN, 0);
        }
        UUID uuid = player.getUUID();
        BombEconomy economy = instance.economy();
        BombDefinition definition = instance.bomb();
        if (economy == null || definition == null) {
            BombService.logMatch("购买失败：对局经济/定义缺失 player={} match={}", nameOf(player), instance.id());
            return new Result(false, BombPurchaseGuard.REASON_UNKNOWN, 0);
        }
        BombDefinition.Shop shop = definition.shop();
        int money = economy.money(uuid);
        int bought = boughtCount(uuid, entryId);
        BombPurchaseGuard.Decision decision =
                BombPurchaseGuard.check(shop, entryId, instance.roundPhase(), money, bought);
        if (decision.denied()) {
            BombService.logMatch("购买被拒 player={} match={} entry={} reason={} money={} bought={}",
                    nameOf(player), instance.id(), entryId, decision.reasonKey(), money, bought);
            sendShop(player, instance);
            return new Result(false, decision.reasonKey(), money);
        }
        BombDefinition.ShopEntry entry = BombPurchaseGuard.findEntry(shop, entryId);
        if (entry == null) {
            // check 已保证存在；到这里只可能是并发下商店被热重载，保守按未知失败处理。
            sendShop(player, instance);
            return new Result(false, BombPurchaseGuard.REASON_UNKNOWN, money);
        }
        if (!economy.spend(uuid, entry.price())) {
            // 并发兜底：校验通过但扣钱失败（余额被其它购买花掉）。
            int after = economy.money(uuid);
            BombService.logMatch("购买扣钱失败 player={} match={} entry={} money={}",
                    nameOf(player), instance.id(), entry.id(), after);
            sendShop(player, instance);
            return new Result(false, BombPurchaseGuard.REASON_NO_MONEY, after);
        }
        int balance = economy.money(uuid);
        increment(uuid, entry.id());
        boolean granted = grant(player, entry);
        if (!granted) {
            economy.add(uuid, entry.price());
            decrement(uuid, entry.id());
            balance = economy.money(uuid);
            BombService.logMatch("发放失败已退款 player={} match={} entry={} kind={} payload={}",
                    nameOf(player), instance.id(), entry.id(), entry.kind().id(), entry.payload());
            sendShop(player, instance);
            return new Result(false, BombPurchaseGuard.REASON_UNKNOWN, balance);
        }
        BombService.logMatch("购买成功 player={} match={} entry={} kind={} price={} balance={}",
                nameOf(player), instance.id(), entry.id(), entry.kind().id(), entry.price(), balance);
        sendShop(player, instance);
        PacketHandler.sendToPlayer(player, S2CBombStatePacket.of(instance, uuid, nowMs));
        return new Result(true, BombPurchaseGuard.REASON_OK, balance);
    }

    // ------------------------------------------------------------------ 限购计数（纯逻辑接缝）

    /**
     * @param playerId 玩家 UUID（可为 null）
     * @param entryId  商店条目 id（可为 null）
     * @return 本回合该条目已购数量（无记录返回 0）
     */
    public static int boughtCount(UUID playerId, String entryId) {
        if (playerId == null || entryId == null || entryId.isBlank()) {
            return 0;
        }
        Map<String, Integer> perPlayer = BOUGHT.get(playerId);
        if (perPlayer == null) {
            return 0;
        }
        synchronized (perPlayer) {
            Integer count = perPlayer.get(entryId.trim());
            return count == null ? 0 : count;
        }
    }

    /**
     * 清零某玩家本回合的全部限购计数（回合开始 / 玩家离开战局）。
     *
     * @param playerId 玩家 UUID（可为 null，无操作）
     */
    public static void resetRound(UUID playerId) {
        if (playerId != null) {
            BOUGHT.remove(playerId);
        }
    }

    /** 清零所有玩家的限购计数（整场开始 / 测试）。 */
    public static void resetRound() {
        BOUGHT.clear();
    }

    /**
     * 回合开始：清零全部限购计数并写一行日志。
     *
     * @param instance 回合开始的对局（可为 null，无操作）
     */
    public static void onRoundStart(BombMatchInstance instance) {
        if (instance == null) {
            return;
        }
        resetRound();
        BombService.logMatch("商店回合重置 match={} round={}", instance.id(), instance.roundNumber());
    }

    /** 清空全部限购计数（测试专用）。 */
    public static void clearForTests() {
        BOUGHT.clear();
    }

    /**
     * 构造发给某玩家的商店列表（<b>纯逻辑</b>，不读世界/网络，便于 GameTest）。
     *
     * @param shop     商店配置（可为 null）
     * @param playerId 玩家 UUID（可为 null）
     * @return 协议条目列表，永不返回 null
     */
    public static List<S2CBombShopPacket.Entry> entriesFor(BombDefinition.Shop shop, UUID playerId) {
        List<S2CBombShopPacket.Entry> result = new ArrayList<>();
        if (shop == null || !shop.enabled()) {
            return result;
        }
        for (BombDefinition.ShopEntry entry : shop.entries()) {
            if (entry == null || entry.id().isEmpty()) {
                continue;
            }
            result.add(new S2CBombShopPacket.Entry(
                    entry.id(),
                    entry.iconItem(),
                    entry.kind().id(),
                    entry.price(),
                    remainingFor(entry, playerId)));
        }
        return result;
    }

    /**
     * @param entry    商店条目（可为 null）
     * @param playerId 玩家 UUID
     * @return 本回合剩余可购买次数；{@code -1} 表示不限
     */
    public static int remainingFor(BombDefinition.ShopEntry entry, UUID playerId) {
        if (entry == null || entry.limitPerRound() <= 0) {
            return -1;
        }
        return Math.max(0, entry.limitPerRound() - boughtCount(playerId, entry.id()));
    }

    /**
     * 给玩家发一份当前商店快照。
     *
     * @param player   接收玩家（null 时无操作）
     * @param instance 所在对局（null 时无操作）
     */
    public static void sendShop(ServerPlayer player, BombMatchInstance instance) {
        if (player == null || instance == null) {
            return;
        }
        BombDefinition definition = instance.bomb();
        BombDefinition.Shop shop = definition == null ? null : definition.shop();
        List<S2CBombShopPacket.Entry> entries = entriesFor(shop, player.getUUID());
        PacketHandler.sendToPlayer(player, new S2CBombShopPacket(instance.id(), entries));
    }

    // ------------------------------------------------------------------ 内部

    /** 计数 +1（每个玩家的内层 Map 用 synchronized 保护）。 */
    private static void increment(UUID playerId, String entryId) {
        if (playerId == null || entryId == null || entryId.isBlank()) {
            return;
        }
        Map<String, Integer> perPlayer =
                BOUGHT.computeIfAbsent(playerId, id -> new LinkedHashMap<>());
        synchronized (perPlayer) {
            perPlayer.merge(entryId.trim(), 1, Integer::sum);
        }
    }

    /** 计数 -1（退款时撤销；不会低于 0，空 Map 顺手移除）。 */
    private static void decrement(UUID playerId, String entryId) {
        if (playerId == null || entryId == null || entryId.isBlank()) {
            return;
        }
        Map<String, Integer> perPlayer = BOUGHT.get(playerId);
        if (perPlayer == null) {
            return;
        }
        synchronized (perPlayer) {
            String id = entryId.trim();
            Integer count = perPlayer.get(id);
            if (count == null || count <= 1) {
                perPlayer.remove(id);
            } else {
                perPlayer.put(id, count - 1);
            }
            if (perPlayer.isEmpty()) {
                BOUGHT.remove(playerId, perPlayer);
            }
        }
    }

    /** 以玩家身份发放条目 payload。 */
    private static boolean grant(ServerPlayer player, BombDefinition.ShopEntry entry) {
        if (entry.kind() == BombDefinition.ShopEntry.Kind.COMMAND) {
            return grantCommand(player, entry.payload());
        }
        return grantItem(player, entry.payload());
    }

    /** 发放物品：解析三元组 → 优先背包 → 放不下掉落（绝不静默丢弃）。 */
    private static boolean grantItem(ServerPlayer player, String payload) {
        BombPayloadParser.Payload parsed = BombPayloadParser.parse(payload);
        ItemStack stack = BombPayloadParser.toStack(parsed);
        if (stack.isEmpty()) {
            BombService.logMatch("物品 payload 无法解析 player={} payload={}", nameOf(player), payload);
            return false;
        }
        if (!player.getInventory().add(stack.copy())) {
            player.drop(stack.copy(), false);
            BombService.logMatch("背包已满，已掉落到脚下 player={} item={} count={}",
                    nameOf(player), stack.getItem(), stack.getCount());
        }
        return true;
    }

    /** 以玩家身份执行指令（payload 内 {@code %player%} 替换为玩家名）。 */
    private static boolean grantCommand(ServerPlayer player, String payload) {
        String template = payload == null ? "" : payload.trim();
        if (template.isEmpty()) {
            return false;
        }
        String command = template.replace("%player%", nameOf(player));
        MinecraftServer server = player.getServer();
        if (server == null) {
            return false;
        }
        MatchEvents.dispatchCommands(server, List.of(command));
        return true;
    }

    /** @return 玩家名（用于日志/指令占位符，null 安全）。 */
    private static String nameOf(ServerPlayer player) {
        return player == null ? "" : player.getGameProfile().getName();
    }
}
