package com.deltanexus.system.client.loadout;

import java.util.List;

/**
 * 客户端行前战备状态（B11c）——只存服务端下发的真相。
 *
 * <p>两个字段：有没有存过「上次起装」、上一次「应用」的结果（搬回几件 / 缺了什么）。
 * 界面据此决定按钮亮灰与提示文案，<b>不做本地乐观更新</b>：
 * 保存/应用都要落仓库、要算缺失，客户端猜不准，猜错再被服务端驳回会让按钮闪一下。</p>
 */
public final class ClientLoadoutState {

    private static volatile boolean hasSnapshot = false;
    private static volatile int restored = 0;
    private static volatile List<String> missing = List.of();

    private ClientLoadoutState() {
    }

    public static void set(boolean hasSnapshot, int restored, List<String> missing) {
        ClientLoadoutState.hasSnapshot = hasSnapshot;
        ClientLoadoutState.restored = Math.max(0, restored);
        ClientLoadoutState.missing = missing == null ? List.of() : List.copyOf(missing);
    }

    public static boolean hasSnapshot() {
        return hasSnapshot;
    }

    public static int restored() {
        return restored;
    }

    public static List<String> missing() {
        return missing;
    }

    public static void clear() {
        hasSnapshot = false;
        restored = 0;
        missing = List.of();
    }
}
