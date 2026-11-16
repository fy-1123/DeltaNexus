package com.deltanexus.system.network.packet;

import com.deltanexus.system.match.bomb.BombService;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.server.DnGate;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * C2S：开始 / 取消拆包（0.6.0Beta W4-D，方案 §3.3 / §10.1）。
 *
 * <p>{@code active=true} 表示「按住拆包键」，{@code false} 表示松开/中断；
 * 进度由服务端 {@link BombService#setDefusing} 权威累计，客户端不上报任何进度数据。</p>
 *
 * <p>接线由 Lead 完成（{@code PacketHandler} 内注册，协议版本 {@code dn4}）。</p>
 */
public final class C2SBombDefusePacket {

    /** 是否处于「拆包中」。 */
    public final boolean active;

    public C2SBombDefusePacket(boolean active) {
        this.active = active;
    }

    public static void encode(C2SBombDefusePacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.active);
    }

    public static C2SBombDefusePacket decode(FriendlyByteBuf buf) {
        return new C2SBombDefusePacket(buf.readBoolean());
    }

    public static void handle(C2SBombDefusePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                return;
            }
            // B6（§5 第 21 条）：世界规则 BOMB 关掉的维度不处理爆破交互。
            // 静默返回：C2S 包既有约定是失败不回错误，文案由客户端侧播报。
            if (!DnGate.worldAllows(WorldFeature.BOMB, player)) {
                return;
            }
            BombService.setDefusing(player, msg.active);
        });
    }
}
