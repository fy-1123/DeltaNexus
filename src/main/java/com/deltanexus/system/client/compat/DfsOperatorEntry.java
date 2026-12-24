package com.deltanexus.system.client.compat;

import com.deltanexus.system.compat.DfsCompat;
import com.deltanexus.system.compat.dfs.DfsLinkConfig;

import java.lang.reflect.Method;

/**
 * 「干员」页签的入口（15期，用户 m17592：干员当装了 DFS 才有，可以换 DFS 干员）。
 *
 * <p>DFS 的换角色界面是 {@code mccfk.DeltaForce.java.client.screen.DFGUI_MAIN.openToOperator()}
 * （static 无参，切到 OPERATOR_TAB_INDEX 页签再 new DFGUI_MAIN 设屏）。这里只做反射调用，
 * 全部包在 try/catch 里：DFS 未安装 / 版本不匹配时静默失败，顶栏不显示该页签。</p>
 *
 * <p>显隐条件：装了 DFS，且 {@code dfs_link.json} 的 {@code special_ops_disabled} 没开——
 * 后者打开时 {@code DfsReselectMixin} 会吞掉 {@code openToOperator}，点进去也是原地不动，
 * 不如直接隐藏页签。</p>
 */
public final class DfsOperatorEntry {

    private static final String MAIN_CLASS = "mccfk.DeltaForce.java.client.screen.DFGUI_MAIN";
    private static final String OPEN_METHOD = "openToOperator";

    private static boolean resolved;
    private static Method openMethod;

    private DfsOperatorEntry() {
    }

    /** 是否显示「干员」页签：装了 DFS 且没禁用 DFS 特勤处/换角色界面。 */
    public static boolean available() {
        try {
            return DfsCompat.isLoaded() && !DfsLinkConfig.specialOpsDisabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 打开 DFS 的「特战干员」页签；失败静默（玩家停在原界面）。 */
    public static void open() {
        if (!available()) {
            return;
        }
        try {
            if (!resolved) {
                resolved = true;
                Class<?> cls = Class.forName(MAIN_CLASS);
                openMethod = cls.getMethod(OPEN_METHOD);
            }
            if (openMethod != null) {
                openMethod.invoke(null);
            }
        } catch (Throwable ignored) {
            // DFS 版本不匹配时静默
        }
    }
}
