package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ClientPacketRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 服务端 -> 客户端：指示客户端打开制造相关 GUI。
 * <ul>
 *   <li>{@link #SCREEN_MANUFACTURE} —— 单个工作台制造界面（旧路径，保留兼容）；</li>
 *   <li>{@link #SCREEN_WORKBENCH}   —— 工作台总览（G 键同款全屏 UI）；</li>
 *   <li>{@link #SCREEN_SPECIAL}     —— 特勤处（2.0.4Alpha：/dn open special 指令路径）；</li>
 * </ul>
 *
 * <p>31 期 P1：客户端处理已移入 {@code client.ClientPacketHandlers}（经
 * {@code ClientPacketRegistry} 登记），本类只负责数据与转发 —— 专用服务器加载本类时
 * 不会解析客户端类型（原先客户端处理在包内静态内类，仍随本类分发）。</p>
 */
public class OpenScreenPacket {

    public static final int SCREEN_MANUFACTURE = 0;
    public static final int SCREEN_WORKBENCH = 1;
    /** 特勤处（2.0.4Alpha）。 */
    public static final int SCREEN_SPECIAL = 2;
    /** 交易行（0.2.0Beta；目录经 SyncTradeCatalogPacket 先行下发）。 */
    public static final int SCREEN_TRADE = 3;

    public final int screenType;
    public final String workbenchId;
    public final String workbenchDisplay;
    public final boolean isAdmin;

    public OpenScreenPacket(int screenType, String workbenchId, String workbenchDisplay, boolean isAdmin) {
        this.screenType = screenType;
        this.workbenchId = workbenchId;
        this.workbenchDisplay = workbenchDisplay;
        this.isAdmin = isAdmin;
    }

    public static void encode(OpenScreenPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.screenType);
        buf.writeUtf(msg.workbenchId == null ? "" : msg.workbenchId);
        buf.writeUtf(msg.workbenchDisplay == null ? "" : msg.workbenchDisplay);
        buf.writeBoolean(msg.isAdmin);
    }

    public static OpenScreenPacket decode(FriendlyByteBuf buf) {
        return new OpenScreenPacket(buf.readVarInt(), buf.readUtf(), buf.readUtf(), buf.readBoolean());
    }

    public static void handle(OpenScreenPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientPacketRegistry.dispatch(msg));
    }
}
