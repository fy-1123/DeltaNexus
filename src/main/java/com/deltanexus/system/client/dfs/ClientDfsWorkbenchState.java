package com.deltanexus.system.client.dfs;

import com.deltanexus.system.network.packet.S2CDfsWorkbenchConfigPacket;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * 客户端侧 DFS 联动配置缓存（0.6.0Beta 起是改枪台兑换规则，0.6.23 起并入 dfs_link 四个开关）。
 *
 * <p>与 {@link com.deltanexus.system.client.door.ClientDoorConfigState} 同一个模式：
 * 网络包到达时整体替换，界面读这里。<b>{@code received} 用显式布尔而不是「列表非空」</b>
 * ——这里的等价坑是「配置全是默认值时看起来像没收到」。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class ClientDfsWorkbenchState {

    private static volatile boolean received;

    private static volatile boolean enabled = true;

    private static volatile double exchangeGain = 2.0D;

    private static volatile double sacrificePercent = 75.0D;

    private static volatile double improvePercent = -2.0D;

    /** dfs_link.json 四个开关（默认值与 DfsLinkConfig.Rules.DEFAULT 一致）。 */
    private static volatile boolean raidEnabled = true;

    private static volatile boolean homeTakeover = true;

    private static volatile boolean specialOpsDisabled = false;

    private static volatile boolean unlimitedReselect = false;

    private static volatile boolean editable;

    private static volatile boolean dfsLoaded;

    /** 每次收到新快照自增，界面据此决定是否重建行。 */
    private static volatile int version;

    private ClientDfsWorkbenchState() {
    }

    /** 服务端快照到达。 */
    public static void set(S2CDfsWorkbenchConfigPacket msg) {
        if (msg == null) {
            return;
        }
        enabled = msg.enabled;
        exchangeGain = msg.exchangeGain;
        sacrificePercent = msg.sacrificePercent;
        improvePercent = msg.improvePercent;
        raidEnabled = msg.raidEnabled;
        homeTakeover = msg.homeTakeover;
        specialOpsDisabled = msg.specialOpsDisabled;
        unlimitedReselect = msg.unlimitedReselect;
        editable = msg.editable;
        dfsLoaded = msg.dfsLoaded;
        received = true;
        version++;
    }

    public static boolean received() {
        return received;
    }

    public static int version() {
        return version;
    }

    public static boolean enabled() {
        return enabled;
    }

    public static double exchangeGain() {
        return exchangeGain;
    }

    public static double sacrificePercent() {
        return sacrificePercent;
    }

    public static double improvePercent() {
        return improvePercent;
    }

    /** dfs_link.json：搜打撤战局开关。 */
    public static boolean raidEnabled() {
        return raidEnabled;
    }

    /** dfs_link.json：接管「可进入地区」。 */
    public static boolean homeTakeover() {
        return homeTakeover;
    }

    /** dfs_link.json：禁用 DFS 的 GTI 特勤处界面与换角色界面。 */
    public static boolean specialOpsDisabled() {
        return specialOpsDisabled;
    }

    /** dfs_link.json：换角色不再需要浮木物品。 */
    public static boolean unlimitedReselect() {
        return unlimitedReselect;
    }

    /** 当前玩家是否有 OP2（无权限时界面只读）。 */
    public static boolean editable() {
        return editable;
    }

    /** DFS 是否在场（不在场时界面顶部给提示）。 */
    public static boolean dfsLoaded() {
        return dfsLoaded;
    }

    /** 断线/重连时清空。 */
    public static void clear() {
        received = false;
        editable = false;
        dfsLoaded = false;
        enabled = true;
        exchangeGain = 2.0D;
        sacrificePercent = 75.0D;
        improvePercent = -2.0D;
        raidEnabled = true;
        homeTakeover = true;
        specialOpsDisabled = false;
        unlimitedReselect = false;
        version++;
    }
}
