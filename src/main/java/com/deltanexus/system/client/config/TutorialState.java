package com.deltanexus.system.client.config;

/**
 * 引导教程的客户端状态（B8-3）。
 *
 * <p><b>为什么单独一个类</b>：教程的「播不播、播到第几步、跳过没有」这三个问题与配置编辑器本身的
 * 草稿状态无关——编辑器每次 {@code resetDraft()} 都会重建，而教程进度必须跨界面开关保留
 * （玩家关掉编辑器再打开，不该从第一步重来）。所以进度放在这里，编辑器只读。</p>
 *
 * <p><b>触发条件</b>（用户 m03784 的答复：「首次打开游戏内的可视化UI编辑器，分布引导，
 * 可跳过+可重来+覆盖广」）：</p>
 * <ul>
 *   <li><b>首次自动播</b>：{@link #shouldAutoStart()} 为真时，编辑器打开后自动进入第 0 步；</li>
 *   <li><b>可跳过</b>：{@link #skipAll()} 记为「已看过」，之后再打开不再自动播；</li>
 *   <li><b>可重来</b>：{@link #requestReplay()} 把「已看过」清掉并立即重播（终端里有入口）。</li>
 * </ul>
 *
 * <p>状态只存内存不写盘：教程是「这一局新玩家」的体验，重启客户端再看一遍并不是坏事，
 * 而且写盘会引入「配置文件损坏导致教程卡死」这类与功能无关的故障面。</p>
 */
public final class TutorialState {

    /** 教程总步数（与 {@code ConfigTutorialOverlay.STEPS} 的长度一致）。 */
    public static final int STEP_COUNT = 7;

    /** 是否已经看过（跳过或走完都算）。 */
    private static boolean seen;

    /** 是否要求立即重播（一次性，消费后清掉）。 */
    private static boolean replayRequested;

    private TutorialState() {
    }

    /** 编辑器打开时该不该自动进教程。 */
    public static boolean shouldAutoStart() {
        return !seen || replayRequested;
    }

    /** 当前是否在教程里（{@code -1} = 不在）。 */
    private static int step = -1;

    /** 当前步号；{@code -1} 表示不在教程中。 */
    public static int step() {
        return step;
    }

    /** 是否正在教程中。 */
    public static boolean active() {
        return step >= 0;
    }

    /** 进入教程（从第 0 步或重播入口调）。 */
    public static void start() {
        step = 0;
        replayRequested = false;
    }

    /** 下一步；已是最后一步时视为走完。 */
    public static void next() {
        if (step < 0) {
            return;
        }
        if (step + 1 >= STEP_COUNT) {
            finish();
            return;
        }
        step++;
    }

    /** 上一步（第 0 步时不动）。 */
    public static void prev() {
        if (step > 0) {
            step--;
        }
    }

    /** 走完教程：记为已看过并退出。 */
    public static void finish() {
        step = -1;
        seen = true;
        replayRequested = false;
    }

    /** 跳过教程：与走完同样记为已看过（否则每次打开都弹）。 */
    public static void skipAll() {
        step = -1;
        seen = true;
        replayRequested = false;
    }

    /** 请求重播：下次编辑器打开（或立刻）重新从第 0 步开始。 */
    public static void requestReplay() {
        replayRequested = true;
        step = 0;
    }

    /** 断线 / 切服时复位（跨存档不该共用「已看过」）。 */
    public static void reset() {
        seen = false;
        replayRequested = false;
        step = -1;
    }
}
