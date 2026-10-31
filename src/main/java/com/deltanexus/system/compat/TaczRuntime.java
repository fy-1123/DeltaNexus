package com.deltanexus.system.compat;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.compat.tacz.TaczBulletEvents;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * TACZ 软依赖探测（W7 模块二 / 模块四）。
 *
 * <p>本类<b>不引用任何 TACZ 类型</b>，因此未安装 TACZ 时也能安全加载与调用；
 * TACZ 专属的桥接代码全部放在 {@code com.deltanexus.system.compat.tacz} 包，
 * 只有 {@link #taczLoaded()} 为 {@code true} 时才会被类加载（JVM 惰性解析，
 * 未安装 TACZ 不会触发 {@link NoClassDefFoundError}）。</p>
 *
 * <p>弹夹/分级/伤害接管全部依赖 TACZ 的枪械与弹药；未安装时：</p>
 * <ul>
 *   <li>不注册任何 TACZ 事件（{@link #register()} 直接返回并记录一条 info）；</li>
 *   <li>W6-A 的通用弹甲结算 {@code BallisticService.onLivingHurt} 照常工作（降级路径）；</li>
 *   <li>本模组其他功能完全不受影响。</li>
 * </ul>
 */
public final class TaczRuntime {

    private static final Logger LOGGER = LoggerFactory.getLogger("DeltaNexus/Tacz");

    /** 模组 ID。 */
    public static final String MOD_ID = "tacz";

    /** 探测结果缓存（首次读取后固定；模组加载完成后不会变化）。 */
    private static volatile Boolean loaded;

    private TaczRuntime() {
    }

    /**
     * TACZ 是否已安装。
     *
     * @return 已安装 {@code true}
     */
    public static boolean taczLoaded() {
        Boolean cached = loaded;
        if (cached == null) {
            try {
                cached = ModList.get() != null && ModList.get().isLoaded(MOD_ID);
            } catch (Throwable ignored) {
                cached = false;
            }
            loaded = cached;
        }
        return cached;
    }

    /**
     * 当弹夹/分级系统接管伤害时，W6-A 的通用叠乘应当让位，避免二次结算。
     *
     * @return TACZ 已加载，{@code BallisticService.onLivingHurt} 应跳过
     */
    public static boolean bulletTakesOverDamage() {
        return taczLoaded();
    }

    /**
     * 接线 TACZ 兼容层（只在 TACZ 已安装时执行）。
     *
     * <p>失败时仅记录错误并降级，不影响模组启动。</p>
     */
    public static void register() {
        if (!taczLoaded()) {
            LOGGER.info("未检测到 TACZ，弹夹/子弹分级系统已禁用（降级为 W6-A 通用弹甲结算）");
            return;
        }
        try {
            TaczBulletEvents.register();
            LOGGER.info("已接入 TACZ 弹夹/子弹分级系统（逐发等级、混合弹匣、伤害接管）");
        } catch (Throwable t) {
            LOGGER.error("TACZ 兼容层初始化失败，弹夹系统降级（不影响其他功能）", t);
        }
    }

    /**
     * 服务端 tick 驱动（换弹完成检测）。未安装 TACZ 时是空操作。
     *
     * @param server 当前服务端（可为 {@code null}）
     */
    public static void tick(net.minecraft.server.MinecraftServer server) {
        if (!taczLoaded() || server == null) {
            return;
        }
        try {
            TaczBulletEvents.tick(server);
        } catch (Throwable ignored) {
            // 兼容层 tick 失败不影响主循环
        }
    }

    /** 模组 ID（供日志/命令显示）。 */
    public static String modId() {
        return DeltaNexus.MODID;
    }
}
