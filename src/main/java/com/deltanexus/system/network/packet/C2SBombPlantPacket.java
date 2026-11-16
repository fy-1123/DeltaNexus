package com.deltanexus.system.network.packet;

import com.deltanexus.system.match.bomb.BombService;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.server.DnGate;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * C2S：请求开始下包（0.6.0Beta W4-D，方案 §3.3 / §10.1）。
 *
 * <p>无载荷：真正的「按住/位置/手持 C4/阶段/点位组」校验全部在服务端
 * {@link BombService#requestPlant} 内完成，本包只表达「按下交互键」这一意图。
 * 中断下包由服务端按移动/丢失 C4 自动判定，不需要额外的取消包。</p>
 *
 * <p>接线由 Lead 完成（{@code PacketHandler} 内注册，协议版本 {@code dn4}）。</p>
 */
public final class C2SBombPlantPacket {

    public C2SBombPlantPacket() {
    }

    public static void encode(C2SBombPlantPacket msg, FriendlyByteBuf buf) {
        // 无载荷
    }

    public static C2SBombPlantPacket decode(FriendlyByteBuf buf) {
        return new C2SBombPlantPacket();
    }

    public static void handle(C2SBombPlantPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                return;
            }
            // B6（§5 第 21 条）：世界规则 BOMB 关掉的维度不处理爆破交互。
            // 静默返回：C2S 包既有约定是失败不回错误，文案由客户端侧播报。
            if (!DnGate.worldAllows(WorldFeature.BOMB, player)) {
                return;
            }
            BombService.requestPlant(player);
        });
    }
}
