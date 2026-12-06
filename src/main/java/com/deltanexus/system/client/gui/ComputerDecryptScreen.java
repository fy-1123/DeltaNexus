package com.deltanexus.system.client.gui;

import com.deltanexus.system.client.decrypt.DecryptBoard;
import com.deltanexus.system.client.decrypt.DecryptPuzzle;
import com.deltanexus.system.client.decrypt.DecryptPuzzleSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.Util;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;

/**
 * 电脑 · 解密界面（0.6.0Beta）。
 *
 * <p>由 FlowGUI 导出稿 {@code XIAOB-export} 落地，配色统一到模组的战术面板
 * （{@link DnUiTheme}，与仓库界面同一套色板）。玩法见 {@link DecryptPuzzle}：</p>
 * <ul>
 *   <li>左侧面板：顶部显示<b>加密数据</b>（真密码的摩斯串），下面是 0-9 的<b>摩斯对照表</b>；</li>
 *   <li>右侧面板：输入格 + 0-9 数字键盘；</li>
 *   <li>底部：与手动输入并行的<b>自动破解</b>进度条（秒数可在配置文件里调）；</li>
 *   <li>按错 → 已输入的位清零重来（唯一的惩罚）；{@code max_misses > 0} 时误按到上限终端锁死。</li>
 * </ul>
 */
public class ComputerDecryptScreen extends Screen {

    // 版面：导出稿设计分辨率 640x360，主面板 330x220，左 200x180 / 右 100x180 / 底部进度条 291x10。
    private static final int PANEL_W = 330;
    private static final int PANEL_H = 220;
    private static final int LEFT_W = 200;
    private static final int LEFT_H = 180;
    private static final int RIGHT_W = 100;
    private static final int RIGHT_H = 180;

    private static final int KEY_W = 26;
    private static final int KEY_H = 22;
    private static final int KEY_GAP = 4;

    /** 数字键盘布局：4 行 × 3 列，0 在最后一排中间；-1 是空位。 */
    private static final int[][] KEYPAD = {
            {7, 8, 9},
            {4, 5, 6},
            {1, 2, 3},
            {-1, 0, -1}
    };

    /** 「当前目标」底色（强调金，半透明）。★ B12-D：由字面量改为从 {@link DnTokens#ACCENT} 派生。 */
    private static final int TARGET_TINT = DnTokens.withAlpha(DnTokens.ACCENT, 0x40);

    private final DecryptPuzzleSource source;
    private DecryptBoard board;

    private int panelX;
    private int panelY;
    private int leftX;
    private int leftY;
    private int rightX;
    private int rightY;
    private int barX;
    private int barY;
    private int barW;
    private int barH;
    private int keypadX;
    private int keypadY;
    private int inputX;
    private int inputY;
    private int cellW;
    private int cellGap;

    private long lastTickMs;
    private double flashMs;
    private boolean lastWrong;

    public ComputerDecryptScreen(DecryptPuzzleSource source) {
        super(source.title());
        this.source = source;
        this.board = new DecryptBoard(source.create(DecryptPuzzleSource.freshSeed()));
    }

    public static void open(DecryptPuzzleSource source) {
        Minecraft.getInstance().setScreen(new ComputerDecryptScreen(source));
    }

    public DecryptBoard board() {
        return board;
    }

    @Override
    protected void init() {
        super.init();
        panelX = (width - PANEL_W) / 2;
        panelY = (height - PANEL_H) / 2;
        leftX = panelX + 10;
        leftY = panelY + 20;
        rightX = panelX + 220;
        rightY = panelY + 20;
        // 与保险箱密码锁不同：导出稿这里是 291x10 的细长条，压在面板最底部。
        barX = panelX + 19;
        barY = panelY + 209;
        barW = 291;
        barH = 10;
        keypadX = rightX + (RIGHT_W - (KEY_W * 3 + KEY_GAP * 2)) / 2;
        keypadY = rightY + 62;
        layoutInputCells(board.puzzle().length());
        lastTickMs = 0L;
        flashMs = 0.0;
        lastWrong = false;
    }

    /** 输入格按密码位数自适应宽度，保证不会撑出右侧面板。 */
    private void layoutInputCells(int digits) {
        int n = Math.max(1, digits);
        cellGap = n > 8 ? 1 : 2;
        int available = RIGHT_W - 16;
        cellW = Math.min(16, Math.max(6, (available - cellGap * (n - 1)) / n));
        int total = cellW * n + cellGap * (n - 1);
        inputX = rightX + (RIGHT_W - total) / 2;
        inputY = rightY + 30;
    }

    @Override
    public void tick() {
        super.tick();
        long now = Util.getMillis();
        if (lastTickMs == 0L) {
            lastTickMs = now;
            return;
        }
        // 卡顿/断点调试后 dt 可能很大，夹一下避免自动破解条瞬间走满。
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
        renderBackground(gg);
        DecryptPuzzle puzzle = board.puzzle();

        DnUiTheme.drawPanelShell(gg, panelX, panelY, PANEL_W, PANEL_H);
        DnUiTheme.drawTacticalLabel(gg, font, source.title(), panelX + 9, panelY + 7, PANEL_W - 90);

        renderDataPanel(gg, puzzle, mouseX, mouseY);
        renderLegend(gg, puzzle);
        renderInputPanel(gg, puzzle, mouseX, mouseY);
        renderAutoCrack(gg, puzzle);
        renderResultBanner(gg);

        super.render(gg, mouseX, mouseY, partialTick);
    }

    /** 左侧：加密数据（摩斯串）+ 摩斯对照表。 */
    private void renderDataPanel(GuiGraphics gg, DecryptPuzzle puzzle, int mouseX, int mouseY) {
        DnUiTheme.drawPanelShell(gg, leftX, leftY, LEFT_W, LEFT_H);
        DnUiTheme.drawSectionLabel(gg, font, Component.translatable("gui.dn.decrypt.section.data"),
                leftX + 8, leftY + 12, LEFT_W - 20, DnUiTheme.SECTION_TEXT);

        int bx = leftX + 8;
        int by = leftY + 30;
        int bw = LEFT_W - 16;
        int bh = 28;
        gg.fill(bx, by, bx + bw, by + bh, DnUiTheme.SLOT_BACKGROUND);
        gg.fill(bx, by, bx + bw, by + 1, DnUiTheme.EDGE_DARK);
        gg.fill(bx, by + bh - 1, bx + bw, by + bh, DnUiTheme.EDGE_DARK);
        // 判断错了的瞬间把「加密数据」框描红，提示这串数据才是要看的。
        int border = flashMs > 0.0 && lastWrong ? DnUiTheme.TEXT_WARNING : DnUiTheme.EDGE_DARK;
        gg.renderOutline(bx, by, bw, bh, border);

        List<FormattedCharSequence> lines = font.split(Component.literal(puzzle.morse()), bw - 8);
        int ty = by + (bh - lines.size() * 10) / 2 + 1;
        for (FormattedCharSequence line : lines) {
            int lx = bx + (bw - font.width(line)) / 2;
            gg.drawString(font, line, lx, ty, DnUiTheme.HOVER_BORDER, false);
            ty += 10;
        }

        if (DnUiTheme.inRect(mouseX, mouseY, bx, by, bw, bh)) {
            gg.renderTooltip(font, List.of(Component.translatable("gui.dn.decrypt.data_tip")),
                    java.util.Optional.empty(), mouseX, mouseY);
        }
    }

    /** 0-9 的摩斯对照表：两列 × 五行；下一位待解的数字高亮成金色。 */
    private void renderLegend(GuiGraphics gg, DecryptPuzzle puzzle) {
        DnUiTheme.drawSectionLabel(gg, font, Component.translatable("gui.dn.decrypt.section.legend"),
                leftX + 8, leftY + 72, LEFT_W - 20, DnUiTheme.SECTION_TEXT);

        int colW = (LEFT_W - 22) / 2;
        int focused = board.focusedDigit();
        for (int digit = 0; digit < 10; digit++) {
            int col = digit / 5;
            int row = digit % 5;
            int x = leftX + 8 + col * colW;
            int y = leftY + 92 + row * 17;
            boolean target = digit == focused;
            if (target) {
                gg.fill(x, y, x + colW - 4, y + 15, TARGET_TINT);
            } else {
                gg.fill(x, y, x + colW - 4, y + 15, DnUiTheme.SLOT_BACKGROUND);
            }
            String text = DecryptPuzzle.morseOfDigit(digit) + "  " + digit;
            DnUiTheme.drawStringWithShadow(gg, font, text, x + 5, y + 4,
                    target ? DnUiTheme.HOVER_BORDER : DnUiTheme.TACTICAL_TEXT);
        }
    }

    /** 右侧：输入格 + 数字键盘 + 已输入位数。 */
    private void renderInputPanel(GuiGraphics gg, DecryptPuzzle puzzle, int mouseX, int mouseY) {
        DnUiTheme.drawPanelShell(gg, rightX, rightY, RIGHT_W, RIGHT_H);
        DnUiTheme.drawSectionLabel(gg, font, Component.translatable("gui.dn.decrypt.section.input"),
                rightX + 8, rightY + 12, RIGHT_W - 20, DnUiTheme.SECTION_TEXT);

        boolean running = board.phase() == DecryptBoard.Phase.RUNNING;
        boolean wrongFlash = flashMs > 0.0 && lastWrong;
        for (int i = 0; i < puzzle.length(); i++) {
            int x = inputX + i * (cellW + cellGap);
            boolean filled = i < board.typedCount();
            boolean current = running && i == board.typedCount();
            gg.fill(x, inputY, x + cellW, inputY + 16, DnUiTheme.SLOT_BACKGROUND);
            int outline = wrongFlash ? DnUiTheme.TEXT_WARNING
                    : current ? DnUiTheme.HOVER_BORDER : DnUiTheme.EDGE_DARK;
            gg.renderOutline(x, inputY, cellW, 16, outline);
            String text = filled ? String.valueOf(puzzle.digitAt(i)) : "_";
            int color = filled ? DnUiTheme.TEXT_PRIMARY : DnUiTheme.TEXT_MUTED;
            DnUiTheme.drawStringWithShadow(gg, font, text,
                    x + (cellW - font.width(text)) / 2, inputY + 4, color);
        }

        for (int row = 0; row < KEYPAD.length; row++) {
            for (int col = 0; col < KEYPAD[row].length; col++) {
                int digit = KEYPAD[row][col];
                if (digit < 0) {
                    continue;
                }
                int x = keypadX + col * (KEY_W + KEY_GAP);
                int y = keypadY + row * (KEY_H + KEY_GAP);
                boolean hovered = running && DnUiTheme.inRect(mouseX, mouseY, x, y, KEY_W, KEY_H);
                drawKey(gg, x, y, digit, hovered, running);
            }
        }

        String typed = Component.translatable("gui.dn.decrypt.typed",
                board.typedCount(), puzzle.length()).getString();
        DnUiTheme.drawStringWithShadow(gg, font, typed,
                rightX + (RIGHT_W - font.width(typed)) / 2, rightY + 168, DnUiTheme.TEXT_MUTED);
    }

    /** 单个数字键：仓库按钮同款底色，悬停描金。 */
    private void drawKey(GuiGraphics gg, int x, int y, int digit, boolean hovered, boolean enabled) {
        gg.fill(x, y, x + KEY_W, y + KEY_H, hovered ? DnUiTheme.HEADER_BACKGROUND : DnUiTheme.SLOT_BACKGROUND);
        gg.fill(x, y, x + KEY_W, y + 1, DnUiTheme.EDGE_LIGHT);
        gg.renderOutline(x, y, KEY_W, KEY_H, hovered ? DnUiTheme.HOVER_BORDER : DnUiTheme.EDGE_DARK);
        String label = String.valueOf(digit);
        int color = !enabled ? DnUiTheme.TEXT_MUTED : hovered ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_PRIMARY;
        DnUiTheme.drawStringWithShadow(gg, font, label,
                x + (KEY_W - font.width(label)) / 2, y + (KEY_H - 8) / 2, color);
    }

    /**
     * 底部：自动破解进度条（与手动输入并行计时），上方一行状态文字。
     *
     * <p>与保险箱密码锁一致：底槽用槽位色，填充用主题金，结束后按结果换色。</p>
     */
    private void renderAutoCrack(GuiGraphics gg, DecryptPuzzle puzzle) {
        gg.fill(barX, barY, barX + barW, barY + barH, DnUiTheme.SLOT_BACKGROUND);
        gg.fill(barX, barY, barX + barW, barY + 1, DnUiTheme.EDGE_DARK);
        gg.fill(barX, barY + barH - 1, barX + barW, barY + barH, DnUiTheme.EDGE_DARK);
        int filled = (int) Math.round(barW * board.autoCrackProgress());
        int color = switch (board.phase()) {
            case RUNNING, AUTO_CRACKED -> DnUiTheme.HOVER_BORDER;
            case CRACKED -> DnUiTheme.TACTICAL_TEXT;
            case FAILED -> DnUiTheme.TEXT_WARNING;
        };
        if (filled > 0) {
            gg.fill(barX, barY, barX + filled, barY + barH, color);
        }
        gg.renderOutline(barX, barY, barW, barH, DnUiTheme.EDGE_DARK);

        // 状态行压在进度条上方 9px（左右两块面板到底为止，正好留出这一行）。
        String left = Component.translatable("gui.dn.decrypt.auto_crack").getString();
        DnUiTheme.drawStringWithShadow(gg, font, left, barX, barY - 9, DnUiTheme.TEXT_MUTED);
        String right;
        if (!puzzle.autoCrackEnabled()) {
            right = Component.translatable("gui.dn.decrypt.off").getString();
        } else if (board.isAutoCracked()) {
            right = Component.translatable("gui.dn.decrypt.auto_crack_done").getString();
        } else {
            right = String.format(Locale.ROOT, "%.1fs", board.autoCrackRemainingMs() / 1000.0);
        }
        DnUiTheme.drawStringWithShadow(gg, font, right,
                barX + barW - font.width(right), barY - 9,
                board.isAutoCracked() ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_MUTED);
    }

    /** 结束横幅：底图与文字共用同一个矩形（居中于左侧数据面板，不压右侧键盘）。 */
    private void renderResultBanner(GuiGraphics gg) {
        DecryptBoard.Phase phase = board.phase();
        if (phase == DecryptBoard.Phase.RUNNING) {
            return;
        }
        String key = switch (phase) {
            case CRACKED -> "gui.dn.decrypt.cracked";
            case AUTO_CRACKED -> "gui.dn.decrypt.auto_cracked";
            case FAILED -> "gui.dn.decrypt.failed";
            case RUNNING -> "gui.dn.decrypt.cracked";
        };
        boolean ok = phase != DecryptBoard.Phase.FAILED;
        String msg = Component.translatable(key).getString();
        int color = ok ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_WARNING;
        int bh = 26;
        int bw = Math.min(LEFT_W - 8, font.width(msg) + 24);
        int bx = leftX + (LEFT_W - bw) / 2;
        int by = leftY + 70;
        DnUiTheme.drawPanelShell(gg, bx, by, bw, bh);
        gg.fill(bx + 1, by + 1, bx + bw - 1, by + bh - 1, DnUiTheme.HEADER_BACKGROUND);
        gg.renderOutline(bx, by, bw, bh, color);
        gg.drawCenteredString(font, msg, bx + bw / 2, by + (bh - 8) / 2, color);

        String hint = Component.translatable("gui.dn.decrypt.retry_hint").getString();
        DnUiTheme.drawStringWithShadow(gg, font, hint,
                leftX + (LEFT_W - font.width(hint)) / 2, by + bh + 4, DnUiTheme.TEXT_MUTED);
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (board.phase() != DecryptBoard.Phase.RUNNING) {
                if (DnUiTheme.inRect(mouseX, mouseY, panelX, panelY, PANEL_W, PANEL_H)) {
                    restart();
                    return true;
                }
                return super.mouseClicked(mouseX, mouseY, button);
            }
            for (int row = 0; row < KEYPAD.length; row++) {
                for (int col = 0; col < KEYPAD[row].length; col++) {
                    int digit = KEYPAD[row][col];
                    if (digit < 0) {
                        continue;
                    }
                    int x = keypadX + col * (KEY_W + KEY_GAP);
                    int y = keypadY + row * (KEY_H + KEY_GAP);
                    if (DnUiTheme.inRect(mouseX, mouseY, x, y, KEY_W, KEY_H)) {
                        pressDigit(digit);
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_R) {
            restart();
            return true;
        }
        int digit = digitForKey(keyCode);
        if (digit >= 0) {
            pressDigit(digit);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** 主键盘 0-9 与小键盘 0-9 都映射到同一个数字；其它键返回 -1。 */
    private static int digitForKey(int keyCode) {
        if (keyCode >= GLFW.GLFW_KEY_0 && keyCode <= GLFW.GLFW_KEY_9) {
            return keyCode - GLFW.GLFW_KEY_0;
        }
        if (keyCode >= GLFW.GLFW_KEY_KP_0 && keyCode <= GLFW.GLFW_KEY_KP_9) {
            return keyCode - GLFW.GLFW_KEY_KP_0;
        }
        return -1;
    }

    private void pressDigit(int digit) {
        DecryptBoard.Event event = board.press((char) ('0' + digit));
        if (event == DecryptBoard.Event.WRONG) {
            flashMs = 320.0;
            lastWrong = true;
        } else if (event != null) {
            flashMs = 0.0;
            lastWrong = false;
        }
    }

    /** 换一个新的随机密码重开（自动破解计时也重置）。 */
    private void restart() {
        board = new DecryptBoard(source.create(DecryptPuzzleSource.freshSeed()));
        lastTickMs = 0L;
        flashMs = 0.0;
        lastWrong = false;
        layoutInputCells(board.puzzle().length());
    }
}
