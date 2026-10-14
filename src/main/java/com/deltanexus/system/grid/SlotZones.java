package com.deltanexus.system.grid;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * 玩家容器分区（0.3.0Beta）：快捷栏 / 口袋区这两段「同一格子系统里的相邻区段」的唯一来源。
 *
 * <p>此前这几条边界在 {@link GridSizes} 与 {@link InventoryGridHandler#ensurePocketGuards}
 * 各写了一遍——尤其口袋区的 {@code 9..13} 是字面量硬编码，改一处忘一处就会出现
 * 「守卫槽位与准入判定不一致」的诡异 bug。现在边界只有这里一份。</p>
 *
 * <p>边界口径（与玩家背包视图一致）：快捷栏 = 主背包视图末行 9 格（containerSlot 0..8），
 * 口袋 = 主背包前 5 格（containerSlot 9..13）。注意物品栏容量为 36，两段互不重叠。</p>
 */
public final class SlotZones {

    /** 快捷栏格数（containerSlot 0..8）。 */
    public static final int HOTBAR_SLOTS = 9;

    /** 口袋区起始 containerSlot。 */
    public static final int POCKET_START = 9;

    /** 口袋区格数（containerSlot 9..13）。 */
    public static final int POCKET_COUNT = 5;

    private SlotZones() {
    }

    /** 口袋区末位 containerSlot（含）。 */
    public static int pocketEnd() {
        return POCKET_START + POCKET_COUNT - 1;
    }

    /** 是否属于玩家快捷栏（containerSlot 0..8）。 */
    public static boolean isHotbarSlot(Slot slot) {
        return slot != null && slot.container instanceof Inventory
                && slot.getContainerSlot() >= 0 && slot.getContainerSlot() < HOTBAR_SLOTS;
    }

    /** 是否属于口袋区（containerSlot {@value #POCKET_START}..{@link #pocketEnd()}）。 */
    public static boolean isPocketSlot(Slot slot) {
        return slot != null && slot.container instanceof Inventory
                && slot.getContainerSlot() >= POCKET_START && slot.getContainerSlot() <= pocketEnd();
    }
}
