package com.deltanexus.system.client.gui;

import com.deltanexus.system.client.GearClientState;
import com.deltanexus.system.grid.GearConfig;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.grid.GridEntry;
import com.deltanexus.system.grid.GridStore;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SOpenGearWindowPacket;
import com.deltanexus.system.network.packet.C2SOverlayClickPacket;

/**
 * 装备网格（胸挂 / 背包）的覆盖层点击处理。
 *
 * <p>0.5.1Beta：{@link DnInventoryScreen} 与 {@link WarehouseScreen} 各抄了一份逐字相同的实现，
 * 统一收敛到这里。逻辑只有两条出口：</p>
 * <ol>
 *   <li>右键点中“可打开的装备”（{@link GearConfig#isGear}）→ 请求打开装备窗口，定位到该主格；</li>
 *   <li>其它情况 → 把<b>重定向到主格后</b>的格号交给服务端处理。</li>
 * </ol>
 *
 * <p>所谓「重定向到主格」：跨格物品只有主格（anchor）才是权威格号，
 * 点击其占位格时必须换成 {@code store.anchorAt(cell)}，否则服务端会当成空格。</p>
 */
public final class GearOverlayClick {

    private GearOverlayClick() {
    }

    /**
     * 处理一次装备网格点击。
     *
     * @param target {@link C2SOverlayClickPacket#TARGET_RIG} 或 {@link C2SOverlayClickPacket#TARGET_BACKPACK}
     * @param cell   被点中的格号（可能是跨格物品的占位格）
     * @param button 鼠标键（1 = 右键）
     * @param shift  是否按住 Shift
     */
    /** 30 期性能：点击节流（120ms 内重复下发忽略，避免连点把服务端刷爆）。 */
    private static long lastClickMs;

    public static void clickGear(int target, int cell, int button, boolean shift) {
        long now = System.currentTimeMillis();
        if (now - lastClickMs < 120L) {
            return;
        }
        lastClickMs = now;
        GearKind kind = target == C2SOverlayClickPacket.TARGET_RIG ? GearKind.RIG : GearKind.BACKPACK;
        GridStore store = GearClientState.container(kind).store();
        int anchor = store.anchorAt(cell);
        int at = anchor >= 0 ? anchor : cell;
        GridEntry entry = store.entryAt(at);
        if (button == 1 && !shift && entry != null && !entry.isEmpty() && GearConfig.isGear(entry.stack())) {
            PacketHandler.sendToServer(new C2SOpenGearWindowPacket(
                    C2SOpenGearWindowPacket.ROOT_EQUIPPED, kind.ordinal(), new int[]{at}));
            return;
        }
        PacketHandler.sendToServer(new C2SOverlayClickPacket(target, at, button, shift));
    }
}
