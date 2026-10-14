package com.deltanexus.system.server;

import com.deltanexus.system.common.NbtSpec;
import com.deltanexus.system.config.GlobalLoreConfig;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.SyncLoreRulesPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;

import java.util.ArrayList;
import java.util.List;

/**
 * lore 渲染规则下发服务（0.5.1Beta 虚 lore 改造）。
 *
 * <p>取代原先的「物理写入物品 NBT」应用服务：把当前的价格 lore 总开关
 * （世界规则 {@code dnPriceLore}）与全局 lore 规则打包为 {@link SyncLoreRulesPacket}
 * 下发到客户端，由客户端 tooltip 渲染器实时追加，物品 NBT 不再被改动。</p>
 *
 * <p>下发时机：玩家登录、{@code /dn reload}、{@code /dn lore} 规则变更、
 * Web 编辑器 lore 规则变更。</p>
 */
public final class LoreRuleService {

    private LoreRuleService() {
    }

    /** 向单个玩家下发当前规则快照。 */
    public static void sendTo(ServerPlayer player) {
        if (player == null) {
            return;
        }
        boolean priceEnabled = DnGameRules.priceLoreEnabled(player);
        PacketHandler.sendToPlayer(player, build(priceEnabled));
    }

    /** 向所有在线玩家下发当前规则快照（规则变更后即时生效，无需重登）。 */
    public static void sendToAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        boolean priceEnabled = server.overworld().getGameRules().getBoolean(DnGameRules.PRICE_LORE);
        SyncLoreRulesPacket packet = build(priceEnabled);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PacketHandler.sendToPlayer(p, packet);
        }
    }

    /** 构建规则快照（价格开关 + 当前全局 lore 规则）。 */
    public static SyncLoreRulesPacket build(boolean priceEnabled) {
        List<SyncLoreRulesPacket.RuleEntry> entries = new ArrayList<>();
        for (GlobalLoreConfig.Rule r : GlobalLoreConfig.get().rules()) {
            entries.add(new SyncLoreRulesPacket.RuleEntry(
                    r.id, r.enabled, r.item,
                    (r.matchMode == null ? NbtSpec.MatchMode.ID : r.matchMode).key,
                    r.nbt, r.matchKeys, r.lore));
        }
        return new SyncLoreRulesPacket(priceEnabled, entries);
    }
}
