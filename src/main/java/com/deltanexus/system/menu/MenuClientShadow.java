package com.deltanexus.system.menu;

import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.grid.StoreContainer;
import com.deltanexus.system.network.packet.SyncSafeBoxPacket;
import com.deltanexus.system.network.packet.SyncWarehousePacket;
import net.minecraft.world.item.ItemStack;

/**
 * 菜单层读取「客户端影子状态」的桥（31 期 P1，依赖分层）。
 *
 * <p>菜单类在服务端与客户端都会被构造：服务端用真实容器，客户端用服务端先前下发的
 * 影子（装备几何、仓库/安全箱同步包、窗口尺寸）。这些影子状态活在 client 包里，
 * 而 menu 不允许反向依赖 client——于是把「读影子」收拢成这里的 {@link Provider}，
 * 由客户端启动时（{@code ClientSetup}）安装实现；服务端路径永远不会调用这些方法。</p>
 *
 * <p>返回包的访问器（{@link #warehouseSync()} / {@link #safeBoxState()}）在未安装或尚未
 * 收到同步时返回 {@code null}，调用方按各自既有逻辑回退；其余访问器必须已安装，
 * 未安装会抛 {@link IllegalStateException}（只可能是客户端启动流程出了错）。</p>
 */
public final class MenuClientShadow {

    /** 客户端影子状态提供者（实现位于 client 包，由 ClientSetup 安装）。 */
    public interface Provider {
        /** 最近一次同步的装备种类（菜单构造用）。 */
        GearKind lastGearKind();

        /** 指定种类的影子容器（不存在时按默认尺寸建空容器）。 */
        StoreContainer gearContainer(GearKind kind);

        /** 已装备的指定种类装备（未装备 = 空栈）。 */
        ItemStack equipped(GearKind kind);

        /** 最近一次仓库同步包；从未收到时为 null。 */
        SyncWarehousePacket warehouseSync();

        /** 最近一次安全箱同步包；从未收到时为 null。 */
        SyncSafeBoxPacket safeBoxState();

        /** 当前窗口的 GUI 逻辑宽度。 */
        int guiWidth();

        /** 当前窗口的 GUI 逻辑高度。 */
        int guiHeight();

        /** 壳层常驻顶栏高度。 */
        int shellBarHeight();
    }

    private static volatile Provider provider;

    private MenuClientShadow() {
    }

    public static void install(Provider p) {
        provider = p;
    }

    public static void clear() {
        provider = null;
    }

    public static boolean installed() {
        return provider != null;
    }

    public static Provider require() {
        Provider p = provider;
        if (p == null) {
            throw new IllegalStateException("MenuClientShadow 未安装：客户端启动时未登记客户端影子提供者");
        }
        return p;
    }

    public static GearKind lastGearKind() {
        return require().lastGearKind();
    }

    public static StoreContainer container(GearKind kind) {
        return require().gearContainer(kind);
    }

    public static ItemStack equipped(GearKind kind) {
        return require().equipped(kind);
    }

    /** 最近一次仓库同步包；未安装或未收到时为 null。 */
    public static SyncWarehousePacket warehouseSync() {
        Provider p = provider;
        return p == null ? null : p.warehouseSync();
    }

    /** 最近一次安全箱同步包；未安装或未收到时为 null。 */
    public static SyncSafeBoxPacket safeBoxState() {
        Provider p = provider;
        return p == null ? null : p.safeBoxState();
    }

    public static int guiWidth() {
        return require().guiWidth();
    }

    public static int guiHeight() {
        return require().guiHeight();
    }

    public static int shellBarHeight() {
        return require().shellBarHeight();
    }
}
