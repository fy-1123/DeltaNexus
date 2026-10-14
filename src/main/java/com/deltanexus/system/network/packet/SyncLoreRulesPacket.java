package com.deltanexus.system.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：lore 渲染规则快照（0.5.1Beta 虚 lore 改造）。
 *
 * <p>虚 lore：两类 lore 都不再物理写入物品 NBT，而是由服务端把「价格开关 + 全局 lore 规则」
 * 下发到客户端，客户端在绘制 tooltip（{@code ItemTooltipEvent}）时实时追加。</p>
 *
 * <ul>
 *   <li>{@link #priceEnabled} —— 交易行价格行的总开关（来自世界规则 {@code /gamerule dnPriceLore}，
 *       客户端不可见 gamerule，故随包下发）；</li>
 *   <li>{@link #rules} —— 全局 lore 规则（id / 启用 / 物品 id / 匹配模式 / NBT 模板 / 键规则 / lore 行）。</li>
 * </ul>
 *
 * <p>客户端收到后写入 {@code LoreClientState}，tooltip 渲染时读取；内容仅经
 * {@link ClientHandler} 写入，不在包内做任何匹配或渲染。</p>
 */
public class SyncLoreRulesPacket {

    /** 单条全局 lore 规则（客户端复现 {@code NbtSpec} 匹配所需的最小字段集）。 */
    public static final class RuleEntry {
        public final String id;
        public final boolean enabled;
        public final String item;
        /** 匹配模式：id / full_nbt / partial_nbt。 */
        public final String matchMode;
        /** NBT 模板（SNBT，可能为空）。 */
        public final String nbt;
        /** partial_nbt 指定键 -> 规则。 */
        public final Map<String, com.deltanexus.system.trade.ItemSpec.KeyRule> matchKeys;
        /** 追加的 lore 行（按顺序追加到既有 tooltip 末尾）。 */
        public final List<String> lore;

        public RuleEntry(String id, boolean enabled, String item, String matchMode, String nbt,
                         Map<String, com.deltanexus.system.trade.ItemSpec.KeyRule> matchKeys,
                         List<String> lore) {
            this.id = id == null ? "" : id;
            this.enabled = enabled;
            this.item = item == null ? "minecraft:air" : item;
            this.matchMode = matchMode == null ? "id" : matchMode;
            this.nbt = nbt == null ? "" : nbt;
            this.matchKeys = matchKeys == null ? Map.of() : Map.copyOf(matchKeys);
            this.lore = lore == null ? List.of() : List.copyOf(lore);
        }
    }

    /** 价格行总开关。 */
    public final boolean priceEnabled;
    /** 全局 lore 规则。 */
    public final List<RuleEntry> rules;

    public SyncLoreRulesPacket(boolean priceEnabled, List<RuleEntry> rules) {
        this.priceEnabled = priceEnabled;
        this.rules = List.copyOf(rules);
    }

    public static void encode(SyncLoreRulesPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.priceEnabled);
        buf.writeVarInt(msg.rules.size());
        for (RuleEntry r : msg.rules) {
            buf.writeUtf(r.id);
            buf.writeBoolean(r.enabled);
            buf.writeUtf(r.item);
            buf.writeUtf(r.matchMode);
            buf.writeUtf(r.nbt);
            buf.writeVarInt(r.matchKeys.size());
            for (var e : r.matchKeys.entrySet()) {
                com.deltanexus.system.trade.ItemSpec.KeyRule rule = e.getValue();
                buf.writeUtf(e.getKey());
                buf.writeUtf(rule == null || rule.op == null ? "exact" : rule.op.key);
                buf.writeUtf(rule == null || rule.value == null ? "" : rule.value);
            }
            buf.writeVarInt(r.lore.size());
            for (String line : r.lore) {
                buf.writeUtf(line == null ? "" : line);
            }
        }
    }

    public static SyncLoreRulesPacket decode(FriendlyByteBuf buf) {
        boolean priceEnabled = buf.readBoolean();
        List<RuleEntry> rules = new ArrayList<>();
        int size = buf.readVarInt();
        for (int i = 0; i < size; i++) {
            String id = buf.readUtf();
            boolean enabled = buf.readBoolean();
            String item = buf.readUtf();
            String matchMode = buf.readUtf();
            String nbt = buf.readUtf();
            int keySize = buf.readVarInt();
            Map<String, com.deltanexus.system.trade.ItemSpec.KeyRule> matchKeys = new LinkedHashMap<>();
            for (int k = 0; k < keySize; k++) {
                String key = buf.readUtf();
                String op = buf.readUtf();
                String value = buf.readUtf();
                matchKeys.put(key, new com.deltanexus.system.trade.ItemSpec.KeyRule(
                        com.deltanexus.system.trade.ItemSpec.KeyOp.parse(op), value));
            }
            int loreSize = buf.readVarInt();
            List<String> lore = new ArrayList<>();
            for (int l = 0; l < loreSize; l++) {
                lore.add(buf.readUtf());
            }
            rules.add(new RuleEntry(id, enabled, item, matchMode, nbt, matchKeys, lore));
        }
        return new SyncLoreRulesPacket(priceEnabled, rules);
    }

    public static void handle(SyncLoreRulesPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理（专用服务器不加载）。 */
    @OnlyIn(Dist.CLIENT)
    private static class ClientHandler {
        static void handle(SyncLoreRulesPacket msg) {
            com.deltanexus.system.client.LoreClientState.set(msg);
        }
    }
}
