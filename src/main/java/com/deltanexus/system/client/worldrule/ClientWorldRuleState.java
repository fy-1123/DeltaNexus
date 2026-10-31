package com.deltanexus.system.client.worldrule;

import com.deltanexus.system.match.worldrule.WorldFeature;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * 客户端世界功能开关状态（W1-B 世界规则）。
 *
 * <p>由 {@link com.deltanexus.system.network.packet.S2CWorldRulesPacket} 在收到同步包时写入，GUI 用来隐藏/置灰被禁用的入口。
 * 未收到过同步包（单机/刚进服/连接失败）时按「全开」处理，避免误藏 UI；真正拦截永远在服务端。</p>
 *
 * <p>仅客户端使用：只被 S2C 包的 {@code @OnlyIn(Dist.CLIENT)} 内部类引用，服务端类加载期不会触达。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class ClientWorldRuleState {

    private static final long DEFAULT_MASK = -1L;

    private static volatile boolean received = false;

    private static volatile long mask = DEFAULT_MASK;

    private ClientWorldRuleState() {
    }

    /** 收到服务端同步包后写入（{@code mask} 位序见 {@link WorldFeature}）。 */
    public static void set(long newMask) {
        mask = newMask;
        received = true;
    }

    /** 当前维度某功能是否开启；未同步 → true（全开）。 */
    public static boolean isEnabled(WorldFeature feature) {
        return feature == null || (mask & (1L << feature.ordinal())) != 0L;
    }

    /** 最近一次同步的位图（未同步 → 全开位图）。 */
    public static long mask() {
        return mask;
    }

    /** 是否收到过同步包。 */
    public static boolean received() {
        return received;
    }

    /** 断线/切服时重置为「未同步 = 全开」。 */
    public static void clear() {
        mask = DEFAULT_MASK;
        received = false;
    }
}
