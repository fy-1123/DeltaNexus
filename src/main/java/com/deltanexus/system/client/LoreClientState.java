package com.deltanexus.system.client;

import com.deltanexus.system.network.packet.SyncLoreRulesPacket;

import java.util.List;

/**
 * 客户端 lore 渲染状态暂存（客户端专用，0.5.1Beta 虚 lore 改造）。
 *
 * <p>服务端在登录与规则变更后下发 {@link SyncLoreRulesPacket}，本类持有最近一份快照；
 * 客户端 tooltip 渲染器（{@code LoreTooltipHandler}）在绘制时读取，
 * 实时追加价格行与全局 lore 行——物品 NBT 中不再写入任何 lore。</p>
 */
public final class LoreClientState {

    private static volatile boolean priceEnabled = false;
    private static volatile List<SyncLoreRulesPacket.RuleEntry> rules = List.of();

    private LoreClientState() {
    }

    public static void set(SyncLoreRulesPacket msg) {
        priceEnabled = msg.priceEnabled;
        rules = msg.rules;
    }

    /** 交易行价格行总开关（服务端世界规则 dnPriceLore 的快照）。 */
    public static boolean priceEnabled() {
        return priceEnabled;
    }

    /** 全局 lore 规则（未收到时为空列表）。 */
    public static List<SyncLoreRulesPacket.RuleEntry> rules() {
        return rules;
    }
}
