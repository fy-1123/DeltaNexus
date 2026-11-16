package com.deltanexus.system.server;

import com.deltanexus.system.common.NbtSpec;
import com.deltanexus.system.config.GlobalLoreConfig;
import com.deltanexus.system.match.worldrule.WorldFeature;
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
 *
 * <p><b>B6 接线</b>：世界规则位 {@link WorldFeature#LORE} 关掉的维度不下发任何规则
 * （价格开关强制 false + 空规则表），客户端 tooltip 就只剩原版内容。
 * lore 全部经本类下发，拦在这里一处就够。</p>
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
        PacketHandler.sendToPlayer(player, buildFor(player, priceEnabled));
    }

    /** 向所有在线玩家下发当前规则快照（规则变更后即时生效，无需重登）。 */
    public static void sendToAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        boolean priceEnabled = server.overworld().getGameRules().getBoolean(DnGameRules.PRICE_LORE);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            // B6：按各自所在维度判定——不同维度的世界规则可以不一样，不能共用一份快照
            PacketHandler.sendToPlayer(p, buildFor(p, priceEnabled));
        }
    }

    /**
     * 按玩家所在维度的世界规则裁剪快照（B6）。
     *
     * <p>{@link WorldFeature#LORE} 关闭时返回「价格关 + 空规则」，客户端一行都不会追加。</p>
     */
    public static SyncLoreRulesPacket buildFor(ServerPlayer player, boolean priceEnabled) {
        if (!DnGate.worldAllows(WorldFeature.LORE, player)) {
            return new SyncLoreRulesPacket(false, List.of());
        }
        return build(priceEnabled);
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
