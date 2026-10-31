package com.deltanexus.system.network.packet;

import com.deltanexus.system.extract.ExtractService;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * C2S：玩家与某个撤离点交互（0.6.0Beta W3，方案 §10.1）。
 *
 * <p>服务端校验顺序：权限 → 在战局中且阶段为 {@code RUNNING} → 点位存在/启用且被本局引用
 * → 玩家在撤离点范围内 → 前置需求满足 → 计时已待满才结算。任一不满足都静默忽略并写日志，
 * 不向客户端回错误（避免放大攻击面）。</p>
 *
 * <p>接线由 Lead 完成（{@code PacketHandler} 内注册，协议版本 {@code dn4}）。</p>
 */
public final class C2SExtractInteractPacket {

    /** 点位 id 协议上限。 */
    private static final int MAX_POINT_ID_LEN = 64;

    /** 目标撤离点 id（语言键前缀 + 点位 id）。 */
    public final String pointId;

    public C2SExtractInteractPacket(String pointId) {
        this.pointId = pointId == null
                ? ""
                : (pointId.length() <= MAX_POINT_ID_LEN ? pointId : pointId.substring(0, MAX_POINT_ID_LEN));
    }

    public static void encode(C2SExtractInteractPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.pointId, MAX_POINT_ID_LEN);
    }

    public static C2SExtractInteractPacket decode(FriendlyByteBuf buf) {
        return new C2SExtractInteractPacket(buf.readUtf(MAX_POINT_ID_LEN));
    }

    public static void handle(C2SExtractInteractPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                return;
            }
            ExtractService.interact(player, msg.pointId);
        });
    }
}
