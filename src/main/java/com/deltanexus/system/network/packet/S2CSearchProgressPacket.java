package com.deltanexus.system.network.packet;

import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

/**
 * 服务端 → 客户端：搜索进度同步（0.6.0Beta / W5-B，方案 §四 4.2）。
 *
 * <p>每 {@value com.deltanexus.system.loot.LootSearchService#PROGRESS_INTERVAL_TICKS} tick 发一次；
 * {@code slotIndex} 为 {@code -1} 表示当前没有进行中的搜索（客户端应清空进度条）。</p>
 */
public class S2CSearchProgressPacket {

    /** 目标槽位下标（-1 表示无会话）。 */
    public final int slotIndex;

    /** 进度 0..1。 */
    public final float progress;

    /**
     * 构造（进度夹到 0..1，NaN → 0）。
     *
     * @param slotIndex 槽位下标
     * @param progress  进度
     */
    public S2CSearchProgressPacket(int slotIndex, float progress) {
        this.slotIndex = slotIndex;
        this.progress = Float.isNaN(progress) ? 0.0F : Math.max(0.0F, Math.min(1.0F, progress));
    }

    /**
     * 编码。
     *
     * @param msg 包
     * @param buf 缓冲
     */
    public static void encode(S2CSearchProgressPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.slotIndex);
        buf.writeFloat(msg.progress);
    }

    /**
     * 解码（进度越界夹到 0..1）。
     *
     * @param buf 缓冲
     * @return 包
     */
    public static S2CSearchProgressPacket decode(FriendlyByteBuf buf) {
        int slot = buf.readVarInt();
        float value = buf.readFloat();
        return new S2CSearchProgressPacket(slot, value);
    }

    /**
     * 客户端处理。
     *
     * @param msg 包
     * @param ctx 网络上下文
     */
    public static void handle(S2CSearchProgressPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理（专用服务器不加载）。 */
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CSearchProgressPacket msg) {
            com.deltanexus.system.client.loot.ClientLootSearchState.setProgress(msg.slotIndex,
                    msg.progress);
        }
    }

    /** @return 调试文本 */
    @Override
    public String toString() {
        return "S2CSearchProgressPacket[slot=" + slotIndex + ",progress=" + progress + ']';
    }
}
