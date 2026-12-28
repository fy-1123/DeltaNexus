package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.puzzle.LockBoard;
import com.deltanexus.system.puzzle.LockPuzzle;
import com.deltanexus.system.puzzle.LockPuzzleSource;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * 保险箱密码锁界面（0.6.0Beta）。
 *
 * <p>由 FlowGUI 可视化编辑器导出的 {@code JYH-export} 示例落地实现。原始导出是一份
 * 「静态 5 列 × 6 行文字墙 + 进度条 + 选定按钮」的版面描述，本类在其几何基础上补齐了
 * 真正的滚动与判定：每列文字带自上而下循环滚动，玩家在当前列的正确文字压到锁定线时
 * 按下按钮固定，随后游标右移到下一列；五列全部固定即开锁。</p>
 *
 * <p>版面沿用导出稿的几何（宽 330 × 高 211 居中），<b>配色改用仓库界面的战术主题</b>
 * {@link DnUiTheme}：导出稿里的 {@code 0x99202D34} 是编辑器默认色板，与模组其它界面不一致。
 * 唯一的例外是「锁定」大按钮的渐变面，直接用 {@link DnPanelTheme#drawButton}——它与
 * {@code WarehouseScreen} 自己的按钮（见其 {@code drawSellButton}）是同一组颜色。</p>
 *
 * <p>盘面来自 {@link LockPuzzleSource}（默认是本地 JSON 配置，标题也可在 JSON 里改）。判定逻辑在
 * {@link LockBoard}，与本界面完全解耦，因此可以在 GameTest 里脱离渲染重放。</p>
 */
public class SafeLockScreen extends Screen {

    // ---------------- 版面常量（对应导出稿的 330x211 画布） ----------------
    private static final int PANEL_W = 330;
    private static final int PANEL_H = 211;
    /** 左侧文字带区域宽 × 高（导出稿里的 200x150 底板）；5 列时每列 38px + 2px 间隔。 */
    private static final int GRID_W = 200;
    private static final int GRID_H = 150;
    private static final int COL_GAP = 2;
    /** 右侧状态面板（导出稿里的 90x150 底板，中间嵌着 50x50 大按钮）。 */
    private static final int INFO_W = 90;
    private static final int INFO_H = 150;
    /** 「锁定」大按钮边长。 */
    private static final int BUTTON_SIZE = 50;

    private static final int LINE_H = 10;

    // ---------------- 文字带配色（全部取自仓库系战术主题，不再自带色板） ----------------
    /** 未聚焦列底：仓库槽位底色。 */
    private static final int COLUMN_BG = DnTokens.GLASS_CARD;
    /** 聚焦 / 已固定列底：与仓库分区标题条同色，比底槽亮一档。 */
    private static final int COLUMN_BG_ACTIVE = DnTokens.GLASS_CARD_SELECTED;
    /** 锁定线所在行的高亮底。 */
    private static final int BAND_BG = DnTokens.GLASS_CARD_HOVER;

    private LockPuzzleSource source;
    private LockBoard board;

    // ---------------- 版面（init 时计算） ----------------
    private int panelX, panelY;
    private int gridX, gridY;
    private int colW, rowH;
    private int infoX, infoY;
    private int buttonX, buttonY;
    private int barX, barY, barW, barH;

    /** 30 期：窄 / 矮窗口下整块面板等比缩小（1.0 = 原尺寸），避免 330×211 面板溢出。 */
    private float uiScale = 1.0F;
    private float originX;
    private float originY;
    /** 30 期：锁定按钮悬停提示延后到缩放还原之后再画（字不跟着缩小）。 */
    private boolean hoverButtonTip;
    private long lastTickMs;
    /** 上次按键的反馈剩余时长（毫秒）：红闪 / 金闪。 */
    private double flashMs;
    /** 最近一次渲染的插值因子，供鼠标点击时按「玩家看到的位置」判定。 */
    private double lastPartialTick;

    public SafeLockScreen(LockPuzzleSource source) {
        super(source.title());
        this.source = source;
        this.board = new LockBoard(source.create(LockPuzzleSource.freshSeed()));
    }

    /** 打开保险箱密码锁（{@code /dnlock} 与快捷键都走这里）。 */
    public static void open(LockPuzzleSource source) {
        Minecraft.getInstance().setScreen(new SafeLockScreen(source));
    }

    /** 当前盘面，供命令/调试读取。 */
    public LockBoard board() {
        return board;
    }

    /** 换一个盘面源并重开（{@code /dnlock reload} 用）。 */
    public void setSource(LockPuzzleSource newSource) {
        this.source = newSource;
        restart();
    }

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    @Override
    protected void init() {
        super.init();
        LockPuzzle puzzle = board.puzzle();
        int n = puzzle.columnCount();

        // 30 期：屏幕比 330×211 小时整体缩小（下限 0.35），否则原样居中。
        uiScale = Math.max(0.35F, Math.min(1.0F,
                Math.min((width - 8.0F) / PANEL_W, (height - 8.0F) / PANEL_H)));
        originX = (width - Math.round(width / uiScale) * uiScale) / 2.0F;
        originY = (height - Math.round(height / uiScale) * uiScale) / 2.0F;
        int vw = Math.round(width / uiScale);
        int vh = Math.round(height / uiScale);
        panelX = (vw - PANEL_W) / 2;
        panelY = (vh - PANEL_H) / 2;

        colW = Math.max(12, (GRID_W - COL_GAP * (n - 1)) / n);
        rowH = Math.max(6, GRID_H / puzzle.rows());
        // 导出稿：文字底板 (166,108,200,150)、状态底板 (380,108,90,150)、按钮 (…,50x50)、
        // 进度条 (…,324,5)。减去主面板原点 (width/2-165, height/2-106) 得到下面的相对偏移。
        int totalW = colW * n + COL_GAP * (n - 1);
        gridX = panelX + 11 + Math.max(0, (GRID_W - totalW) / 2);
        // 玻璃标题带 24px 压在面板顶上，网格与状态面板要从它下面开始。
        gridY = panelY + DnConfigChrome.HEADER_BAR_H + 16;

        infoX = panelX + 225;
        infoY = gridY;

        buttonX = panelX + 245;
        // 状态面板整体下移了 6px（让开玻璃标题带），按钮跟着下移，仍是「四行状态之后」的位置。
        buttonY = panelY + 92;

        barX = panelX + 4;
        barY = panelY + 205;
        barW = PANEL_W - 6;
        barH = 5;

        lastPartialTick = 0.0;
    }

    @Override
    public void tick() {
        super.tick();
        long now = Util.getMillis();
        if (lastTickMs == 0L) {
            lastTickMs = now;
            return;
        }
        // 卡顿/断点调试后 dt 可能很大，夹一下避免文字带瞬移过锁定线。
        double dt = Math.min(250.0, (double) (now - lastTickMs));
        lastTickMs = now;
        board.advance(dt);
        if (flashMs > 0.0) {
            flashMs = Math.max(0.0, flashMs - dt);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        this.lastPartialTick = partialTick;
        // 玻璃面板直接压在世界上（不调 renderBackground：那层模糊/泥土底会把世界盖住）。
        gg.fill(0, 0, this.width, this.height, DnTokens.GLASS_SCRIM);

        LockPuzzle puzzle = board.puzzle();
        int n = puzzle.columnCount();
        int mx = (int) Math.floor((mouseX - originX) / uiScale);
        int my = (int) Math.floor((mouseY - originY) / uiScale);
        hoverButtonTip = false;
        gg.pose().pushPose();
        gg.pose().translate(originX, originY, 0);
        gg.pose().scale(uiScale, uiScale, 1.0F);
        DnConfigChrome.glassPanel(gg, panelX, panelY, PANEL_W, PANEL_H);
        DnConfigChrome.glassHeader(gg, panelX, panelY, PANEL_W, DnConfigChrome.HEADER_BAR_H);
        DnConfigChrome.glassTitle(gg, font, panelX, panelY, PANEL_W - 60,
                DnConfigChrome.HEADER_BAR_H, source.title());

        renderColumnHeaders(gg, puzzle);
        for (int i = 0; i < n; i++) {
            renderColumn(gg, puzzle, i, partialTick);
        }
        renderInfoPanel(gg, puzzle);
        renderProgress(gg);
        renderActionButton(gg, mx, my);
        renderResultBanner(gg);
        gg.pose().popPose();
        if (hoverButtonTip) {
            gg.renderTooltip(font, List.of(Component.translatable("gui.dn.lock.tip")),
                    java.util.Optional.empty(), mouseX, mouseY);
        }
        super.render(gg, mouseX, mouseY, partialTick);
    }

    /**
     * 每列上方的目标文字（受 {@link LockPuzzle#hint()} 控制）。
     *
     * <p>不做提示的列**不画占位符**：早先画「?」看起来像界面上多了一排问号，
     * 关掉提示时应该什么都不显示。</p>
     */
    private void renderColumnHeaders(GuiGraphics gg, LockPuzzle puzzle) {
        for (int i = 0; i < puzzle.columnCount(); i++) {
            if (!puzzle.showsHintFor(i, board.activeColumn())) {
                continue;
            }
            String text = DnConfigChrome.ellipsize(font, puzzle.requiredText(i), colW);
            int x = columnX(i) + (colW - font.width(text)) / 2;
            boolean locked = board.isLocked(i);
            int color = locked ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT;
            gg.drawString(font, text, x, panelY + DnConfigChrome.HEADER_BAR_H + 4, color, false);
        }
    }

    /**
     * 画一列环形文字带。
     *
     * <p>环上第 {@code i} 条候选画在 {@code wrap(i + scroll)} 行；同一时刻再补画一份
     * {@code wrap(i + scroll) - rows} 行的副本，让滚出下沿的文字从顶端无缝接回。</p>
     */
    private void renderColumn(GuiGraphics gg, LockPuzzle puzzle, int index, float partialTick) {
        int rows = puzzle.rows();
        int x = columnX(index);
        int y = gridY;
        int w = colW;
        int h = rowH * rows;

        boolean locked = board.isLocked(index);
        boolean focused = board.phase() == LockBoard.Phase.RUNNING && board.activeColumn() == index;
        boolean flashing = flashMs > 0.0 && index == board.focusedColumn() && board.msSinceLastHit() < 250;

        // 列底：槽位色；聚焦 / 已固定那列亮一档。
        gg.fill(x, y, x + w, y + h, (focused || locked) ? COLUMN_BG_ACTIVE : COLUMN_BG);

        // 锁定线所在行的高亮底
        int bandTop = y + puzzle.targetRow() * rowH;
        gg.fill(x, bandTop, x + w, bandTop + rowH, BAND_BG);

        // 文字带（裁到列框内）；scissor 是屏幕坐标，不受 pose 缩放影响，要按 uiScale 换算。
        gg.enableScissor(toScreenX(x + 1), toScreenY(y + 1), toScreenX(x + w - 1), toScreenY(y + h - 1));
        double scroll = board.renderScroll(index, partialTick);
        for (int i = 0; i < rows; i++) {
            String text = puzzle.columns().get(index).candidates().get(i);
            int color = rowColor(puzzle, index, i, locked, focused);
            double rp = LockBoard.wrap(i + scroll, rows);
            int ty = y + (int) Math.round(rp * rowH) + Math.max(0, (rowH - 9) / 2);
            drawRow(gg, text, x, w, ty, color);
            drawRow(gg, text, x, w, ty - rowH * rows, color);
        }
        gg.disableScissor();

        // 列框 + 锁定线（画在文字之上，位置在行内空白处，不遮字）
        int frame = locked ? DnTokens.GLASS_ACCENT
                : flashing ? (board.lastHit() == LockBoard.Hit.WRONG
                        ? DnTokens.GLASS_DANGER : DnTokens.GLASS_ACCENT)
                : focused ? DnTokens.GLASS_TEXT : DnTokens.GLASS_EDGE;
        gg.renderOutline(x, y, w, h, frame);
        gg.fill(x, bandTop, x + w, bandTop + 2, DnTokens.GLASS_ACCENT);
        gg.fill(x, bandTop + rowH - 2, x + w, bandTop + rowH, DnTokens.GLASS_ACCENT);
    }

    /** 居中画一行候选文字（超宽按像素截断）。 */
    private void drawRow(GuiGraphics gg, String text, int x, int w, int ty, int color) {
        String clipped = DnConfigChrome.ellipsize(font, text, w - 4);
        gg.drawString(font, clipped, x + (w - font.width(clipped)) / 2, ty, color, false);
    }

    /** 候选文字颜色：正确文字在允许提示时用金色，已固定列为高亮白，其余压暗。 */
    private int rowColor(LockPuzzle puzzle, int column, int candidateIndex, boolean locked, boolean focused) {
        boolean correct = candidateIndex == puzzle.columns().get(column).correctIndex();
        if (locked) {
            return correct ? DnTokens.GLASS_TEXT : DnTokens.GLASS_TEXT_FAINT;
        }
        if (correct && puzzle.showsHintFor(column, board.activeColumn())) {
            return DnTokens.GLASS_ACCENT;
        }
        return focused ? DnTokens.GLASS_TEXT : DnTokens.GLASS_TEXT_FAINT;
    }

    /** 右侧状态面板：固定 / 失误 / 用时 / 自动解锁倒计时；下半留给「锁定」大按钮。 */
    private void renderInfoPanel(GuiGraphics gg, LockPuzzle puzzle) {
        DnConfigChrome.glassPanel(gg, infoX, infoY, INFO_W, INFO_H);
        int tx = infoX + 5;
        int ty = infoY + 6;

        drawStat(gg, tx, ty, "gui.dn.lock.stat.locked",
                board.lockedCount() + "/" + puzzle.columnCount(), DnTokens.GLASS_TEXT);
        ty += LINE_H;
        drawStat(gg, tx, ty, "gui.dn.lock.stat.miss",
                String.valueOf(board.missCount()),
                board.missCount() > 0 ? DnTokens.GLASS_DANGER : DnTokens.GLASS_TEXT_FAINT);
        ty += LINE_H;
        drawStat(gg, tx, ty, "gui.dn.lock.stat.time",
                String.format(java.util.Locale.ROOT, "%.1fs", board.elapsedMs() / 1000.0),
                DnTokens.GLASS_TEXT_FAINT);
        if (puzzle.autoUnlockEnabled()) {
            ty += LINE_H;
            drawStat(gg, tx, ty, "gui.dn.lock.stat.auto",
                    String.format(java.util.Locale.ROOT, "%.1fs", board.autoUnlockRemainingMs() / 1000.0),
                    board.isAutoUnlocked() ? DnTokens.GLASS_SUCCESS : DnTokens.GLASS_TEXT_FAINT);
        }
    }

    /** 提示模式的本地化名：{@code /dnlock} 命令输出用这批 {@code gui.dn.lock.hint.*} 翻译键。 */
    public static Component hintName(LockPuzzle.HintMode hint) {
        return Component.translatable("gui.dn.lock.hint." + hint.name().toLowerCase(java.util.Locale.ROOT));
    }

    private void drawStat(GuiGraphics gg, int x, int y, String key, String value, int valueColor) {
        gg.drawString(font, Component.translatable(key).getString(), x, y,
                DnTokens.GLASS_TEXT_FAINT, false);
        gg.drawString(font, value, x + 34, y, valueColor, false);
    }

    /** 底部进度条：与手动开锁<b>并行</b>的自动解锁计时，随时间增长，满格即自动开锁。 */
    private void renderProgress(GuiGraphics gg) {
        // 底槽用仓库槽位色，填满时用主题金（与锁定线同色）。
        gg.fill(barX, barY, barX + barW, barY + barH, COLUMN_BG);
        int filled = (int) Math.round(barW * board.autoUnlockProgress());
        int color = switch (board.phase()) {
            case OPENED -> DnTokens.GLASS_SUCCESS;
            case FAILED -> DnTokens.GLASS_DANGER;
            case RUNNING -> DnTokens.GLASS_ACCENT;
        };
        if (filled > 0) {
            gg.fill(barX, barY, barX + filled, barY + barH, color);
        }
        gg.renderOutline(barX, barY, barW, barH, DnTokens.GLASS_EDGE);
    }

    /**
     * 正方「锁定」大按钮；一盘结束后变成「再来一次」，按错冷却期间变灰并显示剩余秒数。
     *
     * <p>按钮面与其它玻璃界面同款（{@link DnConfigChrome#glassButton}）。</p>
     */
    private void renderActionButton(GuiGraphics gg, int mouseX, int mouseY) {
        boolean done = board.phase() != LockBoard.Phase.RUNNING;
        boolean cooling = board.isCoolingDown();
        String label = cooling
                ? String.format(java.util.Locale.ROOT, "%.1fs", board.cooldownRemainingMs() / 1000.0)
                : Component.translatable(done ? "gui.dn.lock.retry" : "gui.dn.lock.lock").getString();
        DnConfigChrome.glassButton(gg, font, buttonX, buttonY, BUTTON_SIZE, BUTTON_SIZE,
                Component.literal(label), !cooling && DnConfigChrome.inRect(mouseX, mouseY,
                        buttonX, buttonY, BUTTON_SIZE, BUTTON_SIZE), !cooling);

        if (!cooling && DnConfigChrome.inRect(mouseX, mouseY, buttonX, buttonY, BUTTON_SIZE, BUTTON_SIZE)) {
            hoverButtonTip = true;
        }
    }

    /**
     * 开锁 / 失败横幅；自动解锁到点开锁时用另一条文案。
     *
     * <p>底图与文字<b>共用同一个矩形</b>：底图居中于左侧文字带（右侧留给「重来」按钮，
     * 横幅不遮按钮），文字居中于底图。早先底图按文字带居中、文字按整个主面板居中，
     * 两者相差半个右栏宽，看起来就是「底色偏了」。</p>
     */
    private void renderResultBanner(GuiGraphics gg) {
        LockBoard.Phase phase = board.phase();
        if (phase == LockBoard.Phase.RUNNING) {
            return;
        }
        boolean opened = phase == LockBoard.Phase.OPENED;
        String key = opened
                ? (board.isAutoUnlocked() ? "gui.dn.lock.auto_opened" : "gui.dn.lock.opened")
                : "gui.dn.lock.failed";
        String msg = Component.translatable(key).getString();
        int color = opened ? DnTokens.GLASS_SUCCESS : DnTokens.GLASS_DANGER;
        int bh = 24;
        int bw = Math.min(GRID_W, font.width(msg) + 24);
        int bx = gridX + (GRID_W - bw) / 2;
        int by = panelY + 100;
        // 玻璃外壳，状态色只用在描边与文字上。
        DnConfigChrome.glassPanel(gg, bx, by, bw, bh);
        gg.renderOutline(bx, by, bw, bh, color);
        DnUiTheme.drawCenteredString(gg, font, msg, bx + bw / 2, by + (bh - 8) / 2, color);
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double lx = (mouseX - originX) / uiScale;
        double ly = (mouseY - originY) / uiScale;
        if (button == 0 && DnConfigChrome.inRect(lx, ly, buttonX, buttonY,
                BUTTON_SIZE, BUTTON_SIZE)) {
            pressLock();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_SPACE || keyCode == GLFW.GLFW_KEY_ENTER
                || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            pressLock();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_R) {
            restart();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** 按「玩家看到的位置」判定（用本帧插值），避免高速列看着正中却判成 GOOD。 */
    private void pressLock() {
        if (board.phase() != LockBoard.Phase.RUNNING) {
            restart();
            return;
        }
        LockBoard.Hit hit = board.press(lastPartialTick);
        if (hit == null) {
            // 只剩「按错冷却中」一种情况（phase 已在上面挡掉）：按钮本身会显示剩余秒数并变灰，
            // 这里不额外闪帧，避免玩家把冷却和判错混为一谈。
            return;
        }
        flashMs = hit == LockBoard.Hit.WRONG ? 320.0 : 220.0;
    }

    /** 用新的初始相位重开（密码不变，位置重排）。 */
    private void restart() {
        board = board.replay(LockPuzzleSource.freshSeed());
        lastTickMs = 0L;
        flashMs = 0.0;
    }

    // ------------------------------------------------------------------
    // 坐标
    // ------------------------------------------------------------------

    private int toScreenX(double localX) {
        return (int) Math.floor(originX + localX * uiScale);
    }

    private int toScreenY(double localY) {
        return (int) Math.floor(originY + localY * uiScale);
    }

    /** 第 {@code index} 列的左边界。 */
    private int columnX(int index) {
        return gridX + index * (colW + COL_GAP);
    }
}
