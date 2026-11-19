package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.LoadoutService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

/**
 * 行前战备：应用「上次起装」（B11c）。
 *
 * <p>无载荷。<b>「尝试」语义在服务端实现</b>（{@link LoadoutService#applyLast}）：
 * 仓库里有的搬回来、没有的记进缺失清单，结果通过 {@link S2CLoadoutStatePacket} 回给界面。</p>
 */
public class C2SLoadoutApplyPacket {

    public C2SLoadoutApplyPacket() {
    }

    public static void encode(C2SLoadoutApplyPacket msg, FriendlyByteBuf buf) {
        // 无载荷
    }

    public static C2SLoadoutApplyPacket decode(FriendlyByteBuf buf) {
        return new C2SLoadoutApplyPacket();
    }

    public static void handle(C2SLoadoutApplyPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!com.deltanexus.system.server.PermissionManager.canUseFeatures(player)) {
                return;
            }
            if (!com.deltanexus.system.server.DnGate.check(player, com.deltanexus.system.server.DnGate.Feature.GEAR,
                    "msg.dn.perm.denied.gear")) {
                return;
            }
            LoadoutService.Result result = LoadoutService.applyLast(player);
            if (!result.hadSnapshot()) {
                com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.apply.none");
            } else if (result.failed()) {
                com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.apply.all_missing");
            } else if (result.anyMissing()) {
                com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.apply.partial",
                        result.restored(), result.missing().size());
            } else {
                com.deltanexus.system.server.ServerFeedback.hotbar(player, "msg.dn.loadout.apply.ok",
                        result.restored());
            }
            PacketHandler.sendToPlayer(player, S2CLoadoutStatePacket.of(
                    LoadoutService.hasSnapshot(player), result.restored(), result.missing()));
        });
    }
}
