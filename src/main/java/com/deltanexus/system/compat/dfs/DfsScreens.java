package com.deltanexus.system.compat.dfs;

import com.deltanexus.system.DeltaNexus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import javax.annotation.Nullable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 把 DFS 的开始游戏页（{@code DFGUI_MAIN}）「叫回来」（B11-5e，用户 m13853）。
 *
 * <p><b>为什么需要它</b>：用户 m13853 原话「点击保存起装之后应该返回 dfs 开始游戏界面」。
 * 战备界面是从 DFS 的开始游戏页点「行前战备」进去的，保存完就该回到那个页面，
 * 而不是把玩家丢回世界、让他自己再按一次键。</p>
 *
 * <p><b>为什么全反射</b>：DFS 是软依赖（{@code mods.toml} 里 {@code mandatory=false}），
 * 本类<b>禁止</b>编译期 import 任何 {@code mccfk.DeltaForce.*} 类型。这里只
 * {@link Class#forName(String)} + {@link Field} / {@link Constructor} / {@link Method} 反射，
 * 与 {@link com.deltanexus.system.compat.DfsCompat} 的约定一致。</p>
 *
 * <h2>★ 为什么不直接调 {@code openToOperator()} / {@code openToLogistics()}（踩过的坑）</h2>
 *
 * <p>DFS 给外部留了两个 public static 入口，看起来正好能复用：</p>
 * <pre>
 * openToOperator()   : iconst_2 → putstatic lastSelectedTab → closeOverlayPanels() → new DFGUI_MAIN → setScreen
 * openToLogistics()  : iconst_5 → putstatic lastSelectedTab → closeOverlayPanels() → clearPendingGtiAccess()
 *                      → new DFGUI_MAIN → setScreen → 再向服务端发一个物流页请求包
 * </pre>
 *
 * <p><b>两个都不是「开始游戏页」</b>。{@code DFGUI_MAIN} 的 {@code TAB_LANG_KEYS} 顺序
 * （javap 实测 {@code static {}} 逐条）是：</p>
 * <pre>
 * [0] tab.deltaforce.start_game    ← 开始游戏页（我们要的就是这一页）
 * [1] tab.deltaforce.warehouse
 * [2] tab.deltaforce.operator      ← openToOperator 选中的
 * [3] tab.deltaforce.department
 * [4] tab.deltaforce.exchange
 * [5] tab.deltaforce.logistics     ← openToLogistics 选中的
 * [6] tab.deltaforce.gunsmith
 * </pre>
 *
 * <p>所以只能自己来：<b>先把静态字段 {@code lastSelectedTab} 写成 0</b>，
 * 再 {@code new DFGUI_MAIN()} + {@code Minecraft.setScreen(...)}。
 * 顺带也省掉了 {@code openToLogistics} 那个多余的网络包。</p>
 *
 * <p><b>顺带调 {@code closeOverlayPanels()}</b>：两个官方入口都调了它，说明
 * {@code StartGameScreen} 里有一组「覆盖层面板」的静态状态需要复位（玩家可能正是在
 * 某个面板开着的时候进的战备界面）。不调的话回到开始页可能看到上次的面板还浮着。
 * 它是 {@code public static void}，反射调用即可，失败也不影响主流程。</p>
 *
 * <p><b>契约</b>：未装 DFS、版本不含这些成员、反射失败 —— 全部安静返回 {@code false}，
 * 由调用方决定兜底（战备界面会退回 {@code onClose()} 的结果）。
 * <b>任何情况下都不抛异常</b>。</p>
 */
public final class DfsScreens {

    /** DFS 的开始游戏页（含「行前战备」入口的那一屏）。 */
    private static final String CLASS_DFGUI_MAIN = "mccfk.DeltaForce.java.client.screen.DFGUI_MAIN";

    /** 同一个 jar 里的 {@code StartGameScreen}（提供 {@code closeOverlayPanels()}）。 */
    private static final String CLASS_START_GAME =
            "mccfk.DeltaForce.java.client.screen.StartGameScreen";

    /** 「开始游戏页」在 {@code TAB_LANG_KEYS} 里的下标（javap 实测为 0）。 */
    private static final int TAB_START_GAME = 0;

    /** 只 warn 一次：软依赖缺失是正常状态，反射失败才值得记一条。 */
    private static final AtomicBoolean WARNED = new AtomicBoolean(false);

    /** {@code DFGUI_MAIN} 的无参构造器缓存。 */
    private static volatile Constructor<?> screenCtor;

    /** {@code DFGUI_MAIN.lastSelectedTab} 静态字段缓存。 */
    private static volatile Field lastSelectedTab;

    /** {@code StartGameScreen.closeOverlayPanels()} 缓存；缺失合法（老版本可能没有）。 */
    private static volatile Method closeOverlayPanels;

    /** 解析已确认失败（本进程不再重试）。 */
    private static volatile boolean resolveFailed;

    private DfsScreens() {
    }

    /**
     * 重新打开 DFS 的开始游戏页（不是干员页、不是后勤页）。
     *
     * <p>只能在客户端主线程调用（{@code setScreen} 本身要求主线程；调用方是界面回调，
     * 天然满足）。</p>
     *
     * @return 真的打开了返回 {@code true}；未装 DFS / 解析失败 / 调用抛异常返回 {@code false}
     */
    public static boolean openStartGameScreen() {
        Constructor<?> ctor = resolve();
        if (ctor == null) {
            return false;
        }
        try {
            // ① 先复位覆盖层面板（官方两个入口都这么做，见类 javadoc）。
            Method close = closeOverlayPanels;
            if (close != null) {
                try {
                    close.invoke(null);
                } catch (Throwable ignored) {
                    // 老版本没有 / 签名变了 —— 不影响回到开始页这件事本身。
                }
            }
            // ② 选中「开始游戏」页签，再 new 出来。
            Field tab = lastSelectedTab;
            if (tab != null) {
                tab.setInt(null, TAB_START_GAME);
            }
            Screen screen = (Screen) ctor.newInstance();
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft == null) {
                return false;
            }
            minecraft.setScreen(screen);
            return true;
        } catch (Throwable t) {
            warnOnce("打开 DFS 开始游戏页失败", t);
            return false;
        }
    }

    /** @return DFS 是否提供了「回开始游戏页」所需的成员（不实际打开界面）。 */
    public static boolean available() {
        return resolve() != null;
    }

    @Nullable
    private static Constructor<?> resolve() {
        Constructor<?> cached = screenCtor;
        if (cached != null || resolveFailed) {
            return cached;
        }
        synchronized (DfsScreens.class) {
            if (screenCtor != null || resolveFailed) {
                return screenCtor;
            }
            try {
                ClassLoader loader = DfsScreens.class.getClassLoader();
                Class<?> screen = Class.forName(CLASS_DFGUI_MAIN, false, loader);
                Constructor<?> ctor = screen.getConstructor();
                Field tab = screen.getDeclaredField("lastSelectedTab");
                tab.setAccessible(true);
                screenCtor = ctor;
                lastSelectedTab = tab;
                // closeOverlayPanels 是可选件：拿不到不影响回到开始页，所以单独 try。
                try {
                    Class<?> startGame = Class.forName(CLASS_START_GAME, false, loader);
                    closeOverlayPanels = startGame.getMethod("closeOverlayPanels");
                } catch (Throwable ignored) {
                    closeOverlayPanels = null;
                }
                return ctor;
            } catch (Throwable t) {
                // 未装 DFS 是正常状态（软依赖），不刷日志；真装了但签名变了才值得记。
                if (com.deltanexus.system.compat.DfsCompat.isLoaded()) {
                    warnOnce("解析 DFS 开始游戏页入口失败", t);
                }
                resolveFailed = true;
                return null;
            }
        }
    }

    /** 只记录一次反射失败日志（附首个 Throwable 摘要）。 */
    private static void warnOnce(String message, Throwable cause) {
        if (!WARNED.compareAndSet(false, true)) {
            return;
        }
        DeltaNexus.LOGGER.warn("[DN][DFS兼容] " + message + " (" + cause + ")");
    }
}
