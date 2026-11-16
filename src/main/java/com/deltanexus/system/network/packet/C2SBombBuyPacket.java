package com.deltanexus.system.network.packet;

import com.deltanexus.system.match.bomb.BombMatchInstance;
import com.deltanexus.system.match.bomb.BombShopService;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.server.DnGate;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * C2S：爆破商店购买（0.6.0Beta W4-D，方案 §3.2 / §10.1）。
 *
 * <p>服务端反查玩家所在战局，只有确实是 {@link BombMatchInstance} 时才交给
 * {@link BombShopService#buy} 处理；所有校验（阶段/金钱/限购/条目合法）都在服务端权威完成，
 * 失败对客户端静默（沿用 C2S 包「不放大攻击面、不回错误」的既有约定，文案由 W4-C 侧播报）。</p>
 *
 * <p>接线由 Lead 完成（{@code PacketHandler} 内注册，协议版本 {@code dn4}）。</p>
 */
public final class C2SBombBuyPacket {

    /** 商店条目 id 协议上限。 */
    private static final int MAX_ENTRY_ID_LEN = 64;

    /** 目标商品 id（对应配置 {@code shop.entries[].id}）。 */
    public final String entryId;

    public C2SBombBuyPacket(String entryId) {
        if (entryId == null) {
            this.entryId = "";
        } else {
            this.entryId = entryId.length() <= MAX_ENTRY_ID_LEN
                    ? entryId : entryId.substring(0, MAX_ENTRY_ID_LEN);
        }
    }

    public static void encode(C2SBombBuyPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.entryId, MAX_ENTRY_ID_LEN);
    }

    public static C2SBombBuyPacket decode(FriendlyByteBuf buf) {
        return new C2SBombBuyPacket(buf.readUtf(MAX_ENTRY_ID_LEN));
    }

    public static void handle(C2SBombBuyPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            if (!PermissionManager.canUseFeatures(player)) {
                return;
            }
            // B6（§5 第 21 条）：世界规则 BOMB 关掉的维度不处理爆破交互。
            // 静默返回：C2S 包既有约定是失败不回错误，文案由客户端侧播报。
            if (!DnGate.worldAllows(WorldFeature.BOMB, player)) {
                return;
            }
            Optional<MatchInstance> own = MatchManager.byPlayer(player.getUUID());
            if (own.isEmpty() || !(own.get() instanceof BombMatchInstance instance)) {
                return;
            }
            long now = System.currentTimeMillis();
            BombShopService.buy(player, instance, now, msg.entryId);
        });
    }
}
