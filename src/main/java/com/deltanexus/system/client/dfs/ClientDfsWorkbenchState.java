package com.deltanexus.system.client.dfs;

import com.deltanexus.system.network.packet.S2CDfsWorkbenchConfigPacket;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * 客户端侧 DFS 改枪台配置缓存（0.6.0Beta）。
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
        version++;
    }
}
