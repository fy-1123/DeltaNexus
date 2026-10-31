package com.deltanexus.system.client.loot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.world.item.ItemStack;

/**
 * 客户端战利品搜索状态（0.6.0Beta / W5）。
 *
 * <p>由搜索协议包填充：{@code S2CSearchProgressPacket} 写入当前正在搜索的槽位与进度，
 * {@code S2CLootRevealPacket} 写入某个槽位揭示后的真实物品。</p>
 *
 * <p><b>本类是 Lead 预建的并行开发契约骨架</b>：W5-B（服务端搜索服务）与 W5-D（客户端搜索 UI）
 * 都依赖这里的公开签名，签名不可修改；如需额外能力只能新增方法。</p>
 *
 * <p>线程模型：协议包 handler 在主线程执行，界面渲染也在主线程读取，因此无需额外同步。</p>
 */
public final class ClientLootSearchState {

    /** 当前没有进行中的搜索会话时的槽位取值。 */
    public static final int NO_SLOT = -1;

    /** 正在搜索的槽位；-1 表示没有搜索会话。 */
    private static int slotIndex = NO_SLOT;
    /** 正在搜索的槽位进度（0..1）。 */
    private static float progress;
    /** 已揭示的槽位 → 物品快照。 */
    private static final Map<Integer, List<ItemStack>> REVEALED = new HashMap<>();

    private ClientLootSearchState() {
    }

    /** 协议包入口：写入进行中搜索的槽位与进度。 */
    public static void setProgress(int slot, float value) {
        slotIndex = slot;
        progress = clamp01(value);
    }

    /** 协议包入口：写入某槽位揭示后的物品列表（副本，防止被渲染层改动）。 */
    public static void setReveal(int slot, List<ItemStack> stacks) {
        List<ItemStack> copy = new ArrayList<>();
        if (stacks != null) {
            for (ItemStack stack : stacks) {
                if (stack != null && !stack.isEmpty()) {
                    copy.add(stack.copy());
                }
            }
        }
        REVEALED.put(slot, Collections.unmodifiableList(copy));
        if (slotIndex == slot) {
            progress = 1.0F;
        }
    }

    /** 清空全部搜索状态（断线、关闭容器、战局结束时调用）。 */
    public static void clear() {
        slotIndex = NO_SLOT;
        progress = 0.0F;
        REVEALED.clear();
    }

    /** 正在搜索的槽位；-1 表示没有搜索会话。 */
    public static int slotIndex() {
        return slotIndex;
    }

    /** 正在搜索的槽位进度（0..1）。 */
    public static float progress() {
        return progress;
    }

    /** 指定槽位是否已揭示。 */
    public static boolean isRevealed(int slot) {
        return REVEALED.containsKey(slot);
    }

    /** 指定槽位已揭示的物品（只读；未揭示返回空列表，绝不返回 null）。 */
    public static List<ItemStack> revealed(int slot) {
        List<ItemStack> stacks = REVEALED.get(slot);
        return stacks == null ? Collections.emptyList() : stacks;
    }

    /** 是否存在任何搜索/揭示状态（界面据此决定是否绘制搜索覆盖层）。 */
    public static boolean hasAny() {
        return slotIndex != NO_SLOT || !REVEALED.isEmpty();
    }

    /**
     * 指定槽位的搜索进度（0..1），供搜索覆盖层画进度条。
     *
     * <p>语义：已揭示恒为 1；当前正在搜索的槽位取实时进度；其余槽位为 0。
     * 这样调用方不需要自己判断「是不是当前槽位」。</p>
     */
    public static float progressOf(int slot) {
        if (isRevealed(slot)) {
            return 1.0F;
        }
        return slotIndex == slot ? progress : 0.0F;
    }

    private static float clamp01(float value) {
        if (Float.isNaN(value)) {
            return 0.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
