package com.deltanexus.system.network.packet;

import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import com.deltanexus.system.compat.dfs.DfsWorkbenchCompat;
import com.deltanexus.system.compat.dfs.DfsWorkbenchConfig;
import com.deltanexus.system.network.packet.DnPacket;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：DFS 联动快照（0.6.0Beta 起是改枪台兑换规则，0.6.23 起并入「三角联结」四个开关）。
 *
 * <p>前四个字段与 {@link DfsWorkbenchConfig.Rules} 一一对应，后四个布尔与
 * {@link DfsLinkConfig.Rules} 一一对应；另外带两个只读诊断位：</p>
 * <ul>
 *   <li>{@code editable}——请求者是否有 OP2；{@code false} 时界面控件全部只读；</li>
 *   <li>{@code dfsLoaded}——DFS 是否在场；{@code false} 时界面顶部提示「未安装 DFS，配置暂不生效」。</li>
 * </ul>
 */
public class S2CDfsWorkbenchConfigPacket {

    /** 总开关（改枪台兑换规则）。 */
    public final boolean enabled;

    /** 降低 1 步换多少点。 */
    public final double exchangeGain;

    /** 最多降低 baseline 的百分比；{@code -1} = 不额外限制。 */
    public final double sacrificePercent;

    /** 最多提升 baseline 的百分比；{@code -2} = 沿用 DFS 原版公式，{@code -1} = 不额外限制。 */
    public final double improvePercent;

    /** 搜打撤战局开关（dfs_link.json → raid_enabled）。 */
    public final boolean raidEnabled;

    /** 是否把「可进入地区」接管成战局大厅（dfs_link.json → home_takeover）。 */
    public final boolean homeTakeover;

    /** 是否禁用 DFS 的 GTI 特勤处界面与换角色界面（dfs_link.json → special_ops_disabled）。 */
    public final boolean specialOpsDisabled;

    /** 换角色是否不再需要浮木物品（dfs_link.json → unlimited_reselect）。 */
    public final boolean unlimitedReselect;

    /** 请求者是否有 OP2。 */
    public final boolean editable;

    /** DFS 是否在场。 */
    public final boolean dfsLoaded;

    public S2CDfsWorkbenchConfigPacket(boolean enabled, double exchangeGain, double sacrificePercent,
                                       double improvePercent, boolean raidEnabled, boolean homeTakeover,
                                       boolean specialOpsDisabled, boolean unlimitedReselect,
                                       boolean editable, boolean dfsLoaded) {
        this.enabled = enabled;
        this.exchangeGain = exchangeGain;
        this.sacrificePercent = sacrificePercent;
        this.improvePercent = improvePercent;
        this.raidEnabled = raidEnabled;
        this.homeTakeover = homeTakeover;
        this.specialOpsDisabled = specialOpsDisabled;
        this.unlimitedReselect = unlimitedReselect;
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
        DfsLinkConfig.Rules l = DfsLinkConfig.get();
        return new S2CDfsWorkbenchConfigPacket(r.enabled(), r.exchangeGain(), r.sacrificePercent(),
                r.improvePercent(), l.raidEnabled(), l.homeTakeover(), l.specialOpsDisabled(),
                l.unlimitedReselect(), editable, DfsWorkbenchCompat.dfsLoaded());
    }

    public static void encode(S2CDfsWorkbenchConfigPacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.enabled);
        buf.writeDouble(msg.exchangeGain);
        buf.writeDouble(msg.sacrificePercent);
        buf.writeDouble(msg.improvePercent);
        buf.writeBoolean(msg.raidEnabled);
        buf.writeBoolean(msg.homeTakeover);
        buf.writeBoolean(msg.specialOpsDisabled);
        buf.writeBoolean(msg.unlimitedReselect);
        buf.writeBoolean(msg.editable);
        buf.writeBoolean(msg.dfsLoaded);
    }

    public static S2CDfsWorkbenchConfigPacket decode(FriendlyByteBuf buf) {
        return new S2CDfsWorkbenchConfigPacket(buf.readBoolean(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
                buf.readBoolean(), buf.readBoolean(), buf.readBoolean());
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
