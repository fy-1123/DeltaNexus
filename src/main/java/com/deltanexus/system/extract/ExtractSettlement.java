package com.deltanexus.system.extract;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchEvents;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidInventoryService;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.S2CMatchResultPacket;
import com.deltanexus.system.server.CurrencyManager;
import com.deltanexus.system.value.ItemValueService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 撤离结算（0.6.0Beta W3-B，方案 §5）。
 *
 * <p>一次成功撤离按固定顺序执行（顺序本身是设计的一部分）：</p>
 * <ol>
 *   <li>扣除撤离需求成本（{@code requirement} 的 {@code items.consume} / {@code currency.consume}）；</li>
 *   <li>计算战利品增量（当前背包 − 进局快照）；</li>
 *   <li>按战局 {@code inventory.loot_to_warehouse} 决定入库（{@link RaidInventoryService#depositToWarehouse}）
 *       还是留在背包（按价值汇总）；</li>
 *   <li>清掉背包快照；</li>
 *   <li>把玩家移出战局（{@code leave}）并触发 {@link MatchEvents#afterLeave}（传送离开 + 清客户端状态）；</li>
 *   <li>执行战局 {@code hooks.on_extract} 指令（占位符已由 {@code RaidMatchInstance} 渲染）；</li>
 *   <li>下发 {@link S2CMatchResultPacket}（reason = {@link S2CMatchResultPacket#REASON_EXTRACT}）。</li>
 * </ol>
 *
 * <p>线程模型：仅服务端主线程调用。失败路径返回 {@link Result} 而不抛异常，由调用方写日志。</p>
 */
public final class ExtractSettlement {

    /** 撤离成功（客户端结果提示）。 */
    public static final String LANG_SUCCESS = "msg.dn.extract.success";
    /** 玩家不在该战局中。 */
    public static final String LANG_FAIL_NOT_IN_MATCH = "msg.dn.extract.fail.not_in_match";
    /** 玩家不在撤离点范围内。 */
    public static final String LANG_FAIL_NOT_IN_REGION = "msg.dn.extract.fail.not_in_region";
    /** 前置需求未满足 / 支付失败。 */
    public static final String LANG_FAIL_REQUIREMENT = "msg.dn.extract.fail.requirement";
    /** 30 期：战局不在进行中，不能结算。 */
    public static final String LANG_FAIL_PHASE = "msg.dn.extract.fail.phase";
    /** 30 期：撤离点被禁用，或不属于该玩家队伍可用集合。 */
    public static final String LANG_FAIL_POINT = "msg.dn.extract.fail.point";
    /** 货币不足。 */
    public static final String LANG_FAIL_CURRENCY = "msg.dn.extract.fail.currency";
    /** 移出战局失败。 */
    public static final String LANG_FAIL_LEAVE = "msg.dn.extract.fail.leave";

    /** 结算结果。 */
    public record Result(boolean success, String reasonKey, long lootValue) {

        /** 成功结果。 */
        public static Result success(long lootValue) {
            return new Result(true, LANG_SUCCESS, Math.max(0L, lootValue));
        }

        /** 失败结果（{@code lootValue} 恒为 0）。 */
        public static Result fail(String reasonKey) {
            return new Result(false, reasonKey == null ? LANG_FAIL_REQUIREMENT : reasonKey, 0L);
        }
    }

    private ExtractSettlement() {
    }

    /**
     * 执行一次撤离结算。
     *
     * <p>调用前调用方应已校验：玩家在战局中、阶段为 {@code RUNNING}、位于撤离点范围内、需求满足且
     * 计时已待满。本方法仍做防御性复检（结算开销大，宁可失败也不重复发放）。</p>
     *
     * @param server   服务端实例（执行钩子指令 / 发日志用）
     * @param player   撤离玩家
     * @param instance 所在战局
     * @param point    撤离点定义
     * @return 结算结果（永不 null）
     */
    public static Result settle(MinecraftServer server,
                                ServerPlayer player,
                                RaidMatchInstance instance,
                                ExtractPoint point) {
        if (server == null || player == null || instance == null || point == null) {
            return Result.fail(LANG_FAIL_NOT_IN_MATCH);
        }
        var playerId = player.getUUID();
        if (!instance.playersView().containsKey(playerId)) {
            return Result.fail(LANG_FAIL_NOT_IN_MATCH);
        }
        // 30 期：补上注释一直声称的防御性复检。round_end 批量撤离、拉闸被关、队伍可用点变化
        // 都可能让调用方上一 tick 的结论过期；扣费与入库不可逆，宁可失败也不重复发放。
        if (instance.phase() != MatchPhase.RUNNING) {
            return Result.fail(LANG_FAIL_PHASE);
        }
        if (!point.enabled()
                || !instance.allowedExtractsFor(instance.teamIdOf(playerId)).contains(point.id())) {
            return Result.fail(LANG_FAIL_POINT);
        }
        String dimensionId = player.level().dimension().location().toString();
        if (!point.contains(dimensionId, player.getX(), player.getY(), player.getZ())) {
            return Result.fail(LANG_FAIL_NOT_IN_REGION);
        }
        if (!ExtractService.requirementMet(player, instance, point)) {
            return Result.fail(LANG_FAIL_REQUIREMENT);
        }
        // 30 期：顺序改为「先离场成功 → 再扣费 → 再入库」，避免先扣费后 leave 失败白扣物品，
        // 以及先入库后 leave 失败让同一份战利品变成两份（复制）。快照在 leave 后仍保留，
        // 战利品增量仍在扣费之后计算（刚交出去的成本不算带出战利品）。
        if (!instance.leave(playerId)) {
            return Result.fail(LANG_FAIL_LEAVE);
        }
        // 1) 扣撤离成本
        if (!consumeRequirement(player, point)) {
            // 已离场但支付失败：补完离场收尾并告知原因（玩家已不在战局，不存在复制风险）
            RaidInventoryService.clear(playerId);
            MatchEvents.afterLeave(player);
            return Result.fail(LANG_FAIL_REQUIREMENT);
        }
        // 2) 战利品增量
        List<ItemStack> loot = RaidInventoryService.lootDelta(player);
        RaidDefinition definition = instance.raid();
        // 3) 入库 / 留包
        RaidDefinition.InventoryRules rules = definition == null ? null : definition.inventory();
        boolean lootToWarehouse = rules != null && rules.lootToWarehouse();
        long lootValue;
        if (lootToWarehouse) {
            lootValue = RaidInventoryService.depositToWarehouse(player, loot);
        } else {
            lootValue = ItemValueService.sumValues(loot.stream().map(ItemValueService::valueOf).toList());
        }
        // 4) 清快照
        RaidInventoryService.clear(playerId);
        // 5) 客户端离场状态
        MatchEvents.afterLeave(player);
        // 6) 撤离钩子
        String playerName = player.getGameProfile().getName();
        MatchEvents.dispatchCommands(server, instance.hookCommandsOnExtract(playerId, playerName, lootValue));
        // 7) 结果包
        PacketHandler.sendToPlayer(player,
                S2CMatchResultPacket.of(S2CMatchResultPacket.REASON_EXTRACT, lootValue, LANG_SUCCESS));
        DeltaNexus.LOGGER.info("[DN] 战局 {}：玩家 {} 从撤离点 {} 成功撤离，战利品价值 {}",
                instance.id(), playerName, point.id(), lootValue);
        return Result.success(lootValue);
    }

    /**
     * 扣除撤离需求成本（只处理 {@code consume=true} 的 item / currency；lever/none 不需要支付）。
     *
     * @return 支付是否成功（无需支付恒 true）
     */
    private static boolean consumeRequirement(ServerPlayer player, ExtractPoint point) {
        ExtractRequirement requirement = point.requirement();
        if (requirement == null) {
            return true;
        }
        switch (requirement.mode()) {
            case NONE, LEVER -> {
                return true;
            }
            case ITEM -> {
                ExtractRequirement.Items items = requirement.items();
                if (items == null || !items.consume()) {
                    return true;
                }
                return RaidInventoryService.consumeItems(player, items.entries());
            }
            case CURRENCY -> {
                ExtractRequirement.Currency currency = requirement.currency();
                if (currency == null || !currency.consume() || currency.amount() <= 0L) {
                    return true;
                }
                if (!CurrencyManager.canAfford(player, currency.amount())) {
                    return false;
                }
                return CurrencyManager.spend(player, currency.amount());
            }
            default -> {
                return true;
            }
        }
    }
}
