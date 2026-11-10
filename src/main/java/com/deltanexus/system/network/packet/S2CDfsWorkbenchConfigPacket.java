package com.deltanexus.system.network.packet;

import com.deltanexus.system.compat.dfs.DfsWorkbenchCompat;
import com.deltanexus.system.compat.dfs.DfsWorkbenchConfig;
import com.deltanexus.system.network.packet.DnPacket;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：DFS 改枪台兑换规则快照（0.6.0Beta）。
 *
 * <p>四个字段与 {@link DfsWorkbenchConfig.Rules} 一一对应，另外带两个只读诊断位：</p>
 * <ul>
 *   <li>{@code editable}——请求者是否有 OP2；{@code false} 时界面控件全部只读；</li>
 *   <li>{@code dfsLoaded}——DFS 是否在场；{@code false} 时界面顶部提示「未安装 DFS，配置暂不生效」。</li>
 * </ul>
 */
public class S2CDfsWorkbenchConfigPacket {

    /** 总开关。 */
    public final boolean enabled;

    /** 降低 1 步换多少点。 */
    public final double exchangeGain;

    /** 最多降低 baseline 的百分比；{@code -1} = 不额外限制。 */
    public final double sacrificePercent;

    /** 最多提升 baseline 的百分比；{@code -2} = 沿用 DFS 原版公式，{@code -1} = 不额外限制。 */
    public final double improvePercent;

    /** 请求者是否有 OP2。 */
    public final boolean editable;

    /** DFS 是否在场。 */
    public final boolean dfsLoaded;

    public S2CDfsWorkbenchConfigPacket(boolean enabled, double exchangeGain, double sacrificePercent,
                                       double improvePercent, boolean editable, boolean dfsLoaded) {
        this.enabled = enabled;
        this.exchangeGain = exchangeGain;
        this.sacrificePercent = sacrificePercent;
        this.improvePercent = improvePercent;
        this.editable = editable;
        this.dfsLoaded = dfsLoaded;
    }

    /**
     * 用服务端当前生效值构造快照。
     *
     * @param editable 请求者是否有 OP2
     */
    public static S2CDfsWorkbenchConfigPacket ofCurrent(boolean editable) {
        DfsWorkbenchConfig.Rules r = DfsWorkbenchConfig.get();
        return new S2CDfsWorkbenchConfigPacket(r.enabled(), r.exchangeGain(), r.sacrificePercent(),
                r.improvePercent(), editable, DfsWorkbenchCompat.dfsLoaded());
    }

    public static void encode(S2CDfsWorkbenchConfigPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.enabled);
        buf.writeDouble(msg.exchangeGain);
        buf.writeDouble(msg.sacrificePercent);
        buf.writeDouble(msg.improvePercent);
        buf.writeBoolean(msg.editable);
        buf.writeBoolean(msg.dfsLoaded);
    }

    public static S2CDfsWorkbenchConfigPacket decode(FriendlyByteBuf buf) {
        return new S2CDfsWorkbenchConfigPacket(buf.readBoolean(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readBoolean(), buf.readBoolean());
    }

    public static void handle(S2CDfsWorkbenchConfigPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理（类隔离，专用服务端不会加载）。 */
    @OnlyIn(Dist.CLIENT)
    private static final class ClientHandler {

        private ClientHandler() {
        }

        static void handle(S2CDfsWorkbenchConfigPacket msg) {
            com.deltanexus.system.client.dfs.ClientDfsWorkbenchState.set(msg);
        }
    }
}
