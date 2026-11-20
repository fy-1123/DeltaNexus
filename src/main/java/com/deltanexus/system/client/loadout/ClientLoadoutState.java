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
    /**
     * 回执版本号：每次 {@link #set} 都自增。
     *
     * <p>为什么要这个（用户 m13853「点击保存起装之后应该返回 dfs 开始游戏界面」）：
     * 战备界面点保存后要等服务端回执才回 DFS，可 {@code hasSnapshot} 在「存第二次」时
     * 前后都是 {@code true}——只看它就分不清「回执到了」和「本来就有快照」。
     * 版本号每次必变，界面在点击时记下当时的号，回执把它推高就算到账。</p>
     */
    private static volatile int revision = 0;

    private ClientLoadoutState() {
    }

    public static void set(boolean hasSnapshot, int restored, List<String> missing) {
        ClientLoadoutState.hasSnapshot = hasSnapshot;
        ClientLoadoutState.restored = Math.max(0, restored);
        ClientLoadoutState.missing = missing == null ? List.of() : List.copyOf(missing);
        revision++;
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

    /** @return 回执版本号（每次收到服务端状态包都自增）。 */
    public static int revision() {
        return revision;
    }

    public static void clear() {
        hasSnapshot = false;
        restored = 0;
        missing = List.of();
        revision++;
    }
}
