package com.deltanexus.system.network.packet;

import java.util.function.Supplier;

import com.deltanexus.system.network.ServerPacketRegistry;
import com.deltanexus.system.tool.ToolSelectionService;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

/**
 * 客户端 -&gt; 服务端：回传「配置辅助物品选择界面」的选择结果（0.6.0Beta W9-B）。
 *
 * <p>由 {@code ToolSelectScreen} 在玩家点选时发出；服务端交给
 * {@link ToolSelectionService#applySelection} 校验 + 写物品 NBT。</p>
 *
 * <p>本包<b>不</b>负责「请求打开界面」：手持右键时服务端已经在 {@code Item#use} /
 * {@code Item#useOn} 里直接算好选项并下发 {@link S2CToolSelectOptionsPacket}，
 * 少一次往返，也不会出现「客户端要求、服务端拒绝」的无效请求。</p>
 *
 * <p><b>注册</b>：由 Lead 在 {@code PacketHandler#register()} 里追加一行
 * {@code c2s(C2SToolSelectPacket.class, C2SToolSelectPacket::encode,
 * C2SToolSelectPacket::decode, C2SToolSelectPacket::handle);}</p>
 */
public final class C2SToolSelectPacket {

    /** 值 / 键字符串长度上限（与服务端下发侧一致）。 */
    public static final int MAX_STRING = 256;

    public final int kind;
    public final int hand;
    public final String value;

    /**
     * @param kind  {@link S2CToolSelectOptionsPacket} 的 {@code KIND_*} 常量
     * @param hand  {@link net.minecraft.world.InteractionHand} ordinal（0 = 主手，1 = 副手）
     * @param value 选中的 id（战利品表 id / 撤离点 id / 战局 id / 刷兵器名 / 点位组名）
     */
    public C2SToolSelectPacket(int kind, int hand, String value) {
        this.kind = kind;
        this.hand = hand;
        this.value = value == null ? "" : value;
    }

    /**
     * 编码。
     *
     * @param msg 包体
     * @param buf 目标缓冲
     */
    public static void encode(C2SToolSelectPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.kind);
        buf.writeVarInt(msg.hand);
        buf.writeUtf(msg.value, MAX_STRING);
    }

    /**
     * 解码。
     *
     * @param buf 源缓冲
     * @return 包体
     */
    public static C2SToolSelectPacket decode(FriendlyByteBuf buf) {
        return new C2SToolSelectPacket(buf.readVarInt(), buf.readVarInt(), buf.readUtf(MAX_STRING));
    }

    /** @return 选择种类（{@code KIND_*}） */
    public int kind() {
        return kind;
    }

    /** @return 手持槽位 ordinal（0 = 主手，1 = 副手） */
    public int hand() {
        return hand;
    }

    /** @return 选中的 id */
    public String value() {
        return value;
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.ToolHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SToolSelectPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
