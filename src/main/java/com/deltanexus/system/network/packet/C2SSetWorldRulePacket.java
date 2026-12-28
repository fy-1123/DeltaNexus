package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldRuleService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：在游戏内界面里改一条世界规则开关（0.6.0Beta / W16，协议 dn6）。
 *
 * <p>W16 引入 ModularUI 后，{@code /dn config world} 页把 {@link WorldFeature} 的 16 个开关做成可点击的
 * 游戏内界面。界面本身只在客户端，因此改开关必须回写服务端——配置是服务端权威的（{@code world_rules.json}
 * 只存在于服务端侧），客户端只有 {@code ClientWorldRuleState} 的只读位图缓存。</p>
 *
 * <p>服务端处理顺序<b>完全照抄</b> {@code WorldRuleCommand#set}：</p>
 * <pre>
 * config.setDimension(维度, 功能, 值) → config.save() → WorldRuleService.invalidate()
 *                                    → WorldRuleService.sendToAll(server)
 * </pre>
 * <p>缺任何一步都会导致「界面改了但别的玩家/自己 HUD 不刷新」或「内存态与磁盘不一致」。</p>
 *
 * <p>校验：玩家功能开关 + OP2；功能 id 必须能解析（{@link WorldFeature#byId} 返回 null 直接丢弃）；
 * 维度 id 必须非空（服务端据此写覆盖，不校验维度是否真实存在——与指令口径一致，
 * 允许给尚未加载的维度预置规则）。</p>
 */
public class C2SSetWorldRulePacket {

    /** 目标维度 id（如 {@code minecraft:overworld}）。 */
    public final String dimensionId;

    /** 目标功能 id（{@link WorldFeature#id()}，小写）。 */
    public final String featureId;

    /** 目标状态：true = 开启，false = 关闭。 */
    public final boolean enabled;

    public C2SSetWorldRulePacket(String dimensionId, String featureId, boolean enabled) {
        this.dimensionId = dimensionId == null ? "" : dimensionId;
        this.featureId = featureId == null ? "" : featureId;
        this.enabled = enabled;
    }

    public static void encode(C2SSetWorldRulePacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.dimensionId);
        buf.writeUtf(msg.featureId);
        buf.writeBoolean(msg.enabled);
    }

    public static C2SSetWorldRulePacket decode(FriendlyByteBuf buf) {
        return new C2SSetWorldRulePacket(buf.readUtf(), buf.readUtf(), buf.readBoolean());
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.WorldRuleHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SSetWorldRulePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
