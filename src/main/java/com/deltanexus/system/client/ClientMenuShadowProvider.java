package com.deltanexus.system.client;

import com.deltanexus.system.client.gui.DnShellNav;
import com.deltanexus.system.client.gui.SafeBoxOverlay;
import com.deltanexus.system.client.gui.WarehouseScreen;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.grid.StoreContainer;
import com.deltanexus.system.menu.MenuClientShadow;
import com.deltanexus.system.network.packet.SyncSafeBoxPacket;
import com.deltanexus.system.network.packet.SyncWarehousePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

/**
 * {@link MenuClientShadow.Provider} 的客户端实现（31 期 P1）：把 client 包里的影子状态
 * 桥给 menu 包，打开「menu → client」这条反向依赖。由 {@code ClientSetup} 在客户端启动时安装。
 */
public final class ClientMenuShadowProvider implements MenuClientShadow.Provider {

    @Override
    public GearKind lastGearKind() {
        return GearClientState.lastKind();
    }

    @Override
    public StoreContainer gearContainer(GearKind kind) {
        return GearClientState.container(kind);
    }

    @Override
    public ItemStack equipped(GearKind kind) {
        return GearClientState.equipped(kind);
    }

    @Override
    public SyncWarehousePacket warehouseSync() {
        return WarehouseScreen.lastSync;
    }

    @Override
    public SyncSafeBoxPacket safeBoxState() {
        return SafeBoxOverlay.lastState();
    }

    @Override
    public int guiWidth() {
        return Minecraft.getInstance().getWindow().getGuiScaledWidth();
    }

    @Override
    public int guiHeight() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight();
    }

    @Override
    public int shellBarHeight() {
        return DnShellNav.barHeight();
    }
}
