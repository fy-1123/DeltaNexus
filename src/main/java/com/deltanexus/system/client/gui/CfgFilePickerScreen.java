package com.deltanexus.system.client.gui;

import java.util.List;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 配置文件选择界面（B10f，用户 m07554「能不能在编辑战局之前给个选择要编辑的战局的界面」）。
 *
 * <p><b>为什么需要它</b>：{@code raid} / {@code bomb} 两页的文件是「一个目录下多份 json」。
 * 之前从终端点进去时 {@code fileId} 传空串，服务端按 {@code listFileIds} 的<b>字母序</b>取第一个
 * ——于是永远打开 {@code example.json}（示例文件：1 个出生点、没有撤离点、hooks 全空），
 * 玩家看到满屏空值，以为「编辑器读不到」。真正的战局文件（如 {@code factory.json}）根本进不去。</p>
 *
 * <p><b>它拿到文件名的方式</b>：客户端不加载服务端 schema 类，也不知道目录里有什么。
 * 所以流程是「先按空 fileId 发一次 {@code C2SCfgRequestPacket}」——服务端回包里带
 * {@code fileIds}（见 {@code S2CCfgSchemaPacket}），客户端拿这份清单画本界面，玩家点哪个就用哪个
 * 重新发一次请求。多花一个来回，换来「客户端不需要硬编码文件清单」。</p>
 *
 * <p><b>为什么自绘</b>：本界面出现在「编辑器之前」——要先选文件才能知道编辑哪个，所以它不能
 * 依赖编辑器里的任何状态。（B12-B 起编辑器也是自绘的 {@code DnConfigScreen}，这条理由从
 * 「避免库依赖」变成了「保持职责单一」。）
 * 如果缺库，玩家连「有哪些文件」都看不到——自绘（与 {@link TerminalScreen} 同一套
 * {@link DnUiTheme} 画法）保证这一屏永远能开。</p>
 */
public class CfgFilePickerScreen extends Screen implements DnScreenFeedback {

    /** 每行放几个文件按钮（文件名一般不长，两列够用且不会太宽）。 */
    private static final int COLS = 2;

    /** 文件按钮宽。 */
    private static final int BTN_W = 150;

    /** 文件按钮高。 */
    private static final int BTN_H = 16;

    /** 按钮间距。 */
    private static final int GAP = 4;

    /** 面板内边距。 */
    private static final int PAD = 6;

    /** 标题栏高度（与 {@link DnUiTheme#drawPanel} 的标题条一致）。 */
    private static final int HEADER_H = 26;

    /** 提示行高度。 */
    private static final int HINT_H = 14;

    /** 底部留白。 */
    private static final int FOOTER_H = 6;

    // ★ B12-D：四个色值改成 DnTokens 别名。

    /** 面板外遮罩。 */
    private static final int BACKDROP = DnTokens.SCRIM;

    /** 按钮底色（常态）。 */
    private static final int BTN_BG = DnTokens.BG_RAISED;

    /** 按钮底色（悬停）。 */
    private static final int BTN_BG_HOVER = DnTokens.BG_RAISED_HOVER;

    /** 按钮描边。 */
    private static final int BTN_EDGE = DnTokens.BORDER;

    private static final String KEY_TITLE = "gui.dn.cfg.picker.title";
    private static final String KEY_HINT = "gui.dn.cfg.picker.hint";
    private static final String KEY_EMPTY = "gui.dn.cfg.picker.empty";

    /** 页面 id（只用于标题，不参与逻辑）。 */
    private final String pageId;

    /** 可选文件名（来自服务端回包，已按字母序）。 */
    private final List<String> files;

    /** 选中后回调（参数是文件名，不含 {@code .json}）。 */
    private final Consumer<String> onPick;

    /** 鼠标命中的按钮下标，未命中为 -1。 */
    private int hovered = -1;

    private CfgFilePickerScreen(String pageId, List<String> files, Consumer<String> onPick) {
        super(Component.translatable(KEY_TITLE));
        this.pageId = pageId == null ? "" : pageId;
        this.files = files == null ? List.of() : List.copyOf(files);
        this.onPick = onPick;
    }

    /**
     * 打开选择界面。
     *
     * @param pageId 配置页 id（用于标题展示）
     * @param files  服务端回包里的文件名清单（不含扩展名）
     * @param onPick 玩家选中后调用，参数是文件名
     */
    public static void open(String pageId, List<String> files, Consumer<String> onPick) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.setScreen(new CfgFilePickerScreen(pageId, files, onPick)));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------
    // 几何
    // ------------------------------------------------------------------

    private int rows() {
        return Math.max(1, (files.size() + COLS - 1) / COLS);
    }

    private int panelWidth() {
        return PAD * 2 + COLS * BTN_W + (COLS - 1) * GAP;
    }

    private int panelHeight() {
        int body = HINT_H + rows() * BTN_H + (rows() - 1) * GAP;
        if (files.isEmpty()) {
            body = HINT_H + HINT_H;
        }
        return HEADER_H + PAD + body + FOOTER_H;
    }

    private int panelX() {
        return (this.width - panelWidth()) / 2;
    }

    /** 居中；窗口过小时贴顶留 2px，避免面板被裁掉上半截。 */
    private int panelY() {
        return Math.max(2, (this.height - panelHeight()) / 2);
    }

    /** 命中测试：返回文件下标，未命中 -1。 */
    private int buttonAt(double mouseX, double mouseY) {
        if (files.isEmpty()) {
            return -1;
        }
        int x0 = panelX() + PAD;
        int y0 = panelY() + HEADER_H + PAD + HINT_H;
        for (int index = 0; index < files.size(); index++) {
            int col = index % COLS;
            int row = index / COLS;
            int bx = x0 + col * (BTN_W + GAP);
            int by = y0 + row * (BTN_H + GAP);
            if (DnUiTheme.inRect(mouseX, mouseY, bx, by, BTN_W, BTN_H)) {
                return index;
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
        int w = panelWidth();
        int h = panelHeight();

        gg.fill(0, 0, this.width, this.height, BACKDROP);
        DnUiTheme.drawPanel(gg, this.font, x, y, w, h, this.title);

        this.hovered = buttonAt(mouseX, mouseY);

        int x0 = x + PAD;
        int cursorY = y + HEADER_H + PAD;

        // 提示行：说清「这里在选什么」，否则玩家不知道 example / factory 的区别
        DnUiTheme.drawStringWithShadow(gg, this.font,
                DnUiTheme.truncatePx(this.font,
                        Component.translatable(KEY_HINT).getString(), w - PAD * 2),
                x0, cursorY + 3, DnUiTheme.TEXT_MUTED);
        cursorY += HINT_H;

        if (files.isEmpty()) {
            DnUiTheme.drawStringWithShadow(gg, this.font,
                    Component.translatable(KEY_EMPTY).getString(),
                    x0, cursorY + 3, DnUiTheme.TEXT_WARNING);
            return;
        }

        for (int index = 0; index < files.size(); index++) {
            int col = index % COLS;
            int row = index / COLS;
            int bx = x0 + col * (BTN_W + GAP);
            int by = cursorY + row * (BTN_H + GAP);
            boolean hot = index == this.hovered;
            gg.fill(bx, by, bx + BTN_W, by + BTN_H, hot ? BTN_BG_HOVER : BTN_BG);
            gg.renderOutline(bx, by, BTN_W, BTN_H, hot ? DnUiTheme.HOVER_BORDER : BTN_EDGE);
            String label = files.get(index);
            DnUiTheme.drawStringWithShadow(gg, this.font,
                    DnUiTheme.truncatePx(this.font, label, BTN_W - 10),
                    bx + 5, by + (BTN_H - 8) / 2,
                    hot ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_PRIMARY);
        }
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int index = buttonAt(mouseX, mouseY);
        if (index < 0) {
            // 点面板外 = 关闭（与 TerminalScreen 一致）
            if (!DnUiTheme.inRect(mouseX, mouseY, panelX(), panelY(), panelWidth(), panelHeight())) {
                onClose();
                return true;
            }
            return false;
        }
        String picked = files.get(index);
        Consumer<String> callback = this.onPick;
        // 先关本界面再回调：回调会再发请求并可能开编辑器，留着本界面会互相覆盖
        onClose();
        if (callback != null) {
            callback.accept(picked);
        }
        return true;
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(null);
        }
    }

    /** 页面 id（排障用；也是 {@link #toString} 的一部分）。 */
    @Override
    public String toString() {
        return "CfgFilePickerScreen[" + pageId + ", " + files.size() + " files]";
    }
}
