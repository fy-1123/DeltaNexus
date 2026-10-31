package com.deltanexus.system.network.packet;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

/**
 * 服务端 → 客户端：某一格搜索完成，揭示获得的物品（0.6.0Beta / W5-B，方案 §四 4.2）。
 *
 * <p>{@code stacks} 为本次实际发放的物品堆（已入背包/掉落），客户端据此在搜过的格子上
 * 显示获得内容；列表中最多 {@value #MAX_STACKS} 项，超出由服务端截断。</p>
 */
public class S2CLootRevealPacket {

    /** 单包最多携带的物品堆数（防超大包）。 */
    public static final int MAX_STACKS = 64;

    /** 目标槽位下标。 */
    public final int slotIndex;

    /** 揭示的物品堆（不可变快照）。 */
    public final List<ItemStack> stacks;

    /**
     * 构造（过滤空堆、上限截断、逐堆深拷贝）。
     *
     * @param slotIndex 槽位下标
     * @param stacks    物品堆列表（null 视为空）
     */
    public S2CLootRevealPacket(int slotIndex, List<ItemStack> stacks) {
        this.slotIndex = slotIndex;
        List<ItemStack> filtered = new ArrayList<>();
        if (stacks != null) {
            for (ItemStack stack : stacks) {
                if (filtered.size() >= MAX_STACKS) {
                    break;
                }
                if (stack != null && !stack.isEmpty()) {
                    filtered.add(stack.copy());
                }
            }
        }
        this.stacks = List.copyOf(filtered);
    }

    /**
     * 编码。
     *
     * @param msg 包
     * @param buf 缓冲
     */
    public static void encode(S2CLootRevealPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.slotIndex);
        buf.writeVarInt(msg.stacks.size());
        for (ItemStack stack : msg.stacks) {
            buf.writeItem(stack);
        }
    }

    /**
     * 解码（负数/超长防御）。
     *
     * @param buf 缓冲
     * @return 包
     */
    public static S2CLootRevealPacket decode(FriendlyByteBuf buf) {
        int slot = buf.readVarInt();
        int size = buf.readVarInt();
        if (size < 0) {
            size = 0;
        }
        size = Math.min(size, MAX_STACKS);
        List<ItemStack> stacks = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            stacks.add(buf.readItem());
        }
        return new S2CLootRevealPacket(slot, stacks);
    }

    /**
     * 客户端处理。
     *
     * @param msg 包
     * @param ctx 网络上下文
     */
    public static void handle(S2CLootRevealPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理（专用服务器不加载）。 */
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CLootRevealPacket msg) {
            com.deltanexus.system.client.loot.ClientLootSearchState.setReveal(msg.slotIndex,
                    msg.stacks);
        }
    }

    /** @return 调试文本 */
    @Override
    public String toString() {
        return "S2CLootRevealPacket[slot=" + slotIndex + ",stacks=" + stacks.size() + ']';
    }
}
