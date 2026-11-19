package com.deltanexus.system.network.packet;

import com.deltanexus.system.server.LoadoutService;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求打开「行前战备」界面（B11c 起真正打开）。
 *
 * <p><b>为什么不是 {@link OpenScreenPacket}</b>：行前战备要能直接把装备拖进胸挂/背包，
 * 那必须是一个真正的 {@code AbstractContainerMenu}（服务端建好菜单、下发
 * {@code ClientboundOpenScreenPacket}、槽位由原版同步）。{@link OpenScreenPacket}
 * 只是客户端 {@code setScreen}，没有任何槽位通道。所以这条路只能由服务端开菜单。</p>
 *
 * <p>权限闸在 {@link LoadoutService#open} 里（{@code DnGate.Feature.GEAR}）——
 * 与装备容器同一个开关，因为战备界面能动的就是那两件装备。</p>
 */
public class C2SLoadoutOpenPacket {

    /** 无载荷。 */
    public C2SLoadoutOpenPacket() {
    }

    public static void encode(C2SLoadoutOpenPacket msg, FriendlyByteBuf buf) {
        // 无载荷
    }

    public static C2SLoadoutOpenPacket decode(FriendlyByteBuf buf) {
        return new C2SLoadoutOpenPacket();
    }

    public static void handle(C2SLoadoutOpenPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                return;
            }
            LoadoutService.open(player);
        });
    }
}
