package com.deltanexus.system.network.packet;

import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求打开「行前战备」界面（B11b 先接按钮，B11c 落地界面本体）。
 *
 * <p><b>为什么不是 {@link OpenScreenPacket}</b>：行前战备要能直接把装备拖进胸挂/背包，
 * 那必须是一个真正的 {@code AbstractContainerMenu}（服务端建好菜单、下发
 * {@code ClientboundOpenScreenPacket}、槽位由原版同步）。{@link OpenScreenPacket}
 * 只是客户端 {@code setScreen}，没有任何槽位通道。所以这条路只能由服务端开菜单。</p>
 *
 * <p><b>B11b 时点的行为</b>：权限通过后回一条聊天提示「行前战备还没开放」。
 * 不做静默丢弃——大厅里点了个按钮什么都不发生，玩家只会以为界面坏了。</p>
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
            // B11c 会在这里改成 player.openMenu(new LoadoutMenu(...))。
            player.displayClientMessage(
                    Component.translatable("msg.dn.match.loadout.soon"), true);
        });
    }
}
