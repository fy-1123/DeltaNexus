package com.deltanexus.system.client.gui;

import com.deltanexus.system.client.config.TutorialState;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 新手引导（B8-3，客户端）——分步教程，覆盖配置编辑器的全部使用路径。
 *
 * <p><b>为什么是一个独立界面而不是编辑器里的浮层</b>（用户 m03784 的答复：「首次打开游戏内的
 * 可视化UI编辑器，分布引导，可跳过+可重来+覆盖广」）：</p>
 * <ul>
 *   <li>编辑器自己会在「收到服务端快照后」重建整张表单——浮层挂在里面
 *       必须跟着重建，容易在切页 / 切文件时错位或丢失；</li>
 *   <li>教程要在<b>任何环境</b>里都能打开（包括没连服务端时），独立界面不依赖任何数据；</li>
 *   <li>教程讲的是「怎么用这个编辑器」，先看完再进去，比进去被浮层挡住更顺。</li>
 * </ul>
 *
 * <p><b>流程</b>：{@link #open(Runnable)} 传入「看完之后要做什么」，走完 / 跳过都会执行它。
 * 首次打开编辑器时自动播（{@link TutorialState#shouldAutoStart()}），终端里有「新手引导」入口
 * 可随时重播（{@link TutorialState#requestReplay()}）。</p>
 *
 * <p><b>覆盖范围</b>（7 步）：主入口在哪 → 编辑器是什么 → 18 个配置页怎么选 → 多文件怎么切 →
 * 四类控件怎么改 → 数组与字典怎么增删 → 保存与热重载、以及四条入口并存。</p>
 */
public class TutorialScreen extends Screen implements DnScreenFeedback {

    /** 面板宽。 */
    private static final int PANEL_W = 400;

    /** 面板高（正文 5 行 + 步骤点 + 按钮）。 */
    private static final int PANEL_H = 210;

    /** 内边距。 */
    private static final int PAD = 12;

    /** 标题栏高度（与 {@code DnUiTheme#drawPanel} 一致）。 */
    private static final int HEADER_H = 28;

    /** 按钮高。 */
    private static final int BTN_H = 18;

    /** 按钮间距。 */
    private static final int BTN_GAP = 6;

    /** 正文行高。 */
    private static final int LINE_H = 11;

    /** 正文最大行数（超出按像素截断，不做滚动——教程文案按 5 行写）。 */
    private static final int MAX_LINES = 6;

    // ★ B12-D：五个色值改成 DnTokens 别名（遮罩 / 按钮底 / 悬停底 / 描边 / 步骤点）。
    // DOT_DONE 原来硬编码 0xFFE3B653，那是强调金的旧值，与 DnTokens.ACCENT 不同，
    // 所以教程页的步骤点与其它界面的强调色一直有细微色差。

    /** 面板外遮罩。 */
    private static final int BACKDROP = DnTokens.withAlpha(DnTokens.BG_BASE, 0xCC);

    /** 按钮底色（常态）。 */
    private static final int BTN_BG = DnTokens.BG_RAISED;

    /** 按钮底色（悬停）。 */
    private static final int BTN_BG_HOVER = DnTokens.BG_RAISED_HOVER;

    /** 按钮描边。 */
    private static final int BTN_EDGE = DnTokens.BORDER;

    /** 步骤点（未到）。 */
    private static final int DOT_IDLE = DnTokens.BORDER;

    /** 步骤点（已到）。 */
    private static final int DOT_DONE = DnTokens.ACCENT;

    /** 步骤点的直径。 */
    private static final int DOT_SIZE = 6;

    private static final String KEY_TITLE = "gui.dn.tutorial.title";
    private static final String KEY_HINT = "gui.dn.tutorial.hint";
    private static final String KEY_PREV = "gui.dn.tutorial.prev";
    private static final String KEY_NEXT = "gui.dn.tutorial.next";
    private static final String KEY_DONE = "gui.dn.tutorial.done";
    private static final String KEY_SKIP = "gui.dn.tutorial.skip";
    private static final String KEY_STEP = "gui.dn.tutorial.step";

    /** 每步：标题键 + 正文键（正文用 {@code \n} 分行）。 */
    private static final String[][] STEPS = {
            {"gui.dn.tutorial.s0.title", "gui.dn.tutorial.s0.body"},
            {"gui.dn.tutorial.s1.title", "gui.dn.tutorial.s1.body"},
            {"gui.dn.tutorial.s2.title", "gui.dn.tutorial.s2.body"},
            {"gui.dn.tutorial.s3.title", "gui.dn.tutorial.s3.body"},
            {"gui.dn.tutorial.s4.title", "gui.dn.tutorial.s4.body"},
            {"gui.dn.tutorial.s5.title", "gui.dn.tutorial.s5.body"},
            {"gui.dn.tutorial.s6.title", "gui.dn.tutorial.s6.body"},
    };

    /** 看完（或跳过）之后要做的事；可为 null。 */
    private final Runnable onFinish;

    /** 鼠标命中的按钮下标：0 = 上一步，1 = 下一步 / 完成，2 = 跳过；-1 = 无。 */
    private int hovered = -1;

    public TutorialScreen(Runnable onFinish) {
        super(Component.translatable(KEY_TITLE));
        this.onFinish = onFinish;
    }

    /**
     * 打开教程（切客户端线程再 {@code setScreen}）。
     *
     * @param onFinish 走完 / 跳过之后执行的动作（通常是「打开配置编辑器」）；可为 null
     */
    public static void open(Runnable onFinish) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.setScreen(new TutorialScreen(onFinish)));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------
    // 几何
    // ------------------------------------------------------------------

    private int panelX() {
        return (this.width - PANEL_W) / 2;
    }

    private int panelY() {
        return (this.height - PANEL_H) / 2;
    }

    /** 按钮矩形：{@code index} 0 = 上一步（左），1 = 下一步 / 完成（中），2 = 跳过（右）。 */
    private int[] buttonRect(int index) {
        int gap = BTN_GAP;
        int w1 = 52;
        int w2 = 76;
        int w3 = 52;
        int total = w1 + w2 + w3 + gap * 2;
        int x = panelX() + (PANEL_W - total) / 2;
        int y = panelY() + PANEL_H - PAD - BTN_H;
        if (index == 0) {
            return new int[]{x, y, w1, BTN_H};
        }
        if (index == 1) {
            return new int[]{x + w1 + gap, y, w2, BTN_H};
        }
        return new int[]{x + w1 + gap + w2 + gap, y, w3, BTN_H};
    }

    private int buttonAt(double mouseX, double mouseY) {
        for (int i = 0; i < 3; i++) {
            int[] r = buttonRect(i);
            if (DnUiTheme.inRect(mouseX, mouseY, r[0], r[1], r[2], r[3])) {
                return i;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        int x = panelX();
        int y = panelY();

        gg.fill(0, 0, this.width, this.height, BACKDROP);
        DnUiTheme.drawPanel(gg, this.font, x, y, PANEL_W, PANEL_H, this.title);

        int step = Math.max(0, Math.min(TutorialState.step(), STEPS.length - 1));
        String[] pair = STEPS[step];

        // 步骤序号（右上角）
        Component counter = Component.translatable(KEY_STEP, step + 1, STEPS.length);
        DnUiTheme.drawStringWithShadow(gg, this.font, counter,
                x + PANEL_W - 11 - this.font.width(counter), y + 8, DnUiTheme.TEXT_MUTED);

        // 步骤标题
        int cursorY = y + HEADER_H + PAD;
        DnUiTheme.drawSectionLabel(gg, this.font, Component.translatable(pair[0]),
                x + PAD, cursorY + 4, PANEL_W - PAD * 2, DnUiTheme.SECTION_TEXT);
        cursorY += 22;

        // 正文：按 \n 拆行，逐行按像素截断
        String body = Component.translatable(pair[1]).getString();
        String[] lines = body.split("\n");
        int lineW = PANEL_W - PAD * 2 - 4;
        for (int i = 0; i < lines.length && i < MAX_LINES; i++) {
            DnUiTheme.drawStringWithShadow(gg, this.font,
                    DnUiTheme.truncatePx(this.font, lines[i], lineW),
                    x + PAD + 2, cursorY + i * LINE_H, DnUiTheme.TEXT_PRIMARY);
        }

        // 步骤点：居中排列
        int dotsY = panelY() + PANEL_H - PAD - BTN_H - 16;
        int dotsW = STEPS.length * (DOT_SIZE + 4) - 4;
        int dotX = x + (PANEL_W - dotsW) / 2;
        for (int i = 0; i < STEPS.length; i++) {
            int color = i <= step ? DOT_DONE : DOT_IDLE;
            gg.fill(dotX, dotsY, dotX + DOT_SIZE, dotsY + DOT_SIZE, color);
            dotX += DOT_SIZE + 4;
        }

        // 按钮
        this.hovered = buttonAt(mouseX, mouseY);
        drawButton(gg, 0, Component.translatable(KEY_PREV).getString(), step > 0);
        boolean last = step >= STEPS.length - 1;
        drawButton(gg, 1, Component.translatable(last ? KEY_DONE : KEY_NEXT).getString(), true);
        drawButton(gg, 2, Component.translatable(KEY_SKIP).getString(), true);

        // 底注
        Component hint = Component.translatable(KEY_HINT);
        DnUiTheme.drawStringWithShadow(gg, this.font,
                DnUiTheme.truncatePx(this.font, hint.getString(), PANEL_W - PAD * 2),
                x + (PANEL_W - this.font.width(hint)) / 2, panelY() + PANEL_H - PAD - BTN_H - 30,
                DnUiTheme.TEXT_MUTED);
    }

    /** 画一个教程按钮（{@code enabled == false} 时压暗且不响应）。 */
    private void drawButton(GuiGraphics gg, int index, String label, boolean enabled) {
        int[] r = buttonRect(index);
        boolean hot = enabled && index == this.hovered;
        gg.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], hot ? BTN_BG_HOVER : BTN_BG);
        gg.renderOutline(r[0], r[1], r[2], r[3], hot ? DnUiTheme.HOVER_BORDER : BTN_EDGE);
        int color = !enabled ? DnUiTheme.TEXT_MUTED
                : (hot ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_PRIMARY);
        DnUiTheme.drawStringWithShadow(gg, this.font,
                DnUiTheme.truncatePx(this.font, label, r[2] - 8),
                r[0] + (r[2] - this.font.width(label)) / 2, r[1] + (r[3] - 8) / 2, color);
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int hit = buttonAt(mouseX, mouseY);
        if (hit == 0) {
            if (TutorialState.step() > 0) {
                TutorialState.prev();
            }
            return true;
        }
        if (hit == 1) {
            advance();
            return true;
        }
        if (hit == 2) {
            // 跳过 = 记为已看过（否则每次打开编辑器都弹），然后照常进入编辑器
            TutorialState.skipAll();
            closeAndRun();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** 下一步；最后一步时收尾。 */
    private void advance() {
        if (TutorialState.step() >= STEPS.length - 1) {
            TutorialState.finish();
            closeAndRun();
            return;
        }
        TutorialState.next();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // 右方向键 / 回车 = 下一步，左方向键 = 上一步（键盘用户不必点按钮）
        if (keyCode == 262 || keyCode == 257 || keyCode == 32) {
            advance();
            return true;
        }
        if (keyCode == 263) {
            if (TutorialState.step() > 0) {
                TutorialState.prev();
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** Esc 等同跳过：教程不该把玩家困住。 */
    @Override
    public void onClose() {
        TutorialState.skipAll();
        closeAndRun();
    }

    /** 关掉教程并执行收尾动作（动作里通常会再 setScreen）。 */
    private void closeAndRun() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(null);
        }
        if (onFinish != null) {
            onFinish.run();
        }
    }
}
