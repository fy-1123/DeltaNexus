package com.deltanexus.system.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -> 客户端：打开「战利品表级配置」页，并指定默认选中的表（0.6.0Beta / W19）。
 *
 * <p><b>为什么需要这个包</b>：战利品绑定器物品的「潜行 + 手持右键」要能直接打开配置页
 * （用户 m03289：入口要么是指令、要么是一个物品）。物品逻辑在<b>服务端</b>执行，而
 * ModularUI 的 {@code ClientGUI.open(...)} 只能在客户端线程调用——服务端不能直接开界面，
 * 只能发这个包让客户端自己开。</p>
 *
 * <p>与 {@code C2SLootConfigRequestPacket} 的分工：本包只表达「打开 + 默认选中哪张表」，
 * 真正的表清单仍由客户端收包后自己再发 {@code C2SLootConfigRequestPacket} 拉取
 * （界面在构造期就要建下拉，必须先有清单）。因此本包不携带任何表数据。</p>
 *
 * <p><b>安全</b>：本包不写任何配置，只是「打开一个客户端界面」；能不能真正保存由
 * {@code C2SSetLootTableFieldsPacket} 在服务端校验（玩家功能开关 + OP2）。因此服务端
 * 发送前<b>不</b>再做权限校验——非管理员打开界面看到数字也没关系，点保存会被丢弃。</p>
 */
public class S2COpenLootConfigPacket {

    /** 默认选中的表 id（空串 = 由客户端自己取清单第一张）。 */
    public final String tableId;

    public S2COpenLootConfigPacket(String tableId) {
        this.tableId = tableId == null ? "" : tableId;
    }

    public static void encode(S2COpenLootConfigPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.tableId, 128);
    }

    public static S2COpenLootConfigPacket decode(FriendlyByteBuf buf) {
        return new S2COpenLootConfigPacket(buf.readUtf(128));
    }

    public static void handle(S2COpenLootConfigPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理（专用服务器不加载）。 */
    @OnlyIn(Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2COpenLootConfigPacket msg) {
            com.deltanexus.system.client.config.ClientConfigCommand.openLootFor(msg.tableId);
        }
    }
}
