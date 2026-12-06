package com.deltanexus.system.client.gui;

import com.deltanexus.system.client.extract.ClientExtractState;
import com.deltanexus.system.client.match.ClientMatchState;
import com.deltanexus.system.extract.ExtractNames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 撤离点列表与标记界面（B11，用户 m08885 第 6 条；交互形态由 m09194 拍板「按 V 打开列表再点」）。
 *
 * <p><b>为什么不做成「按住某键 + 鼠标点击世界里的框」</b>：那需要在 {@code RenderLevelStageEvent}
 * 里做屏幕坐标 → 射线求交，命中判定会跟视角、遮挡、缩放全纠缠在一起；而玩家真正要的只是
 * 「从我的几个撤离点里挑一个」。列表界面一次点击就完事，也顺便能显示每个点的条件与倒计时。</p>
 *
 * <p><b>绿/白</b>（用户 m09194 定的判据）：绿 = 该撤离点的条件（拉闸 / 物品 / 货币）当前已满足，
 * 与服务端 {@code S2CExtractionStatesPacket.Entry.usable} 同源；白 = 还不能撤。
 * 这和玩家站在哪里无关——站在一个白点里也不会开始倒计时。</p>
 *
 * <p><b>标记的唯一效果</b>：{@link ClientExtractState#mark(String)}。之后
 * {@link ExtractMarkerOverlay} 会在屏幕上画那一个点的图标与距离。再点一次同一个点 = 取消标记。</p>
 *
 * <p>纯客户端界面：数据全部来自 {@link ClientExtractState}，不发包、不改服务端状态。</p>
 */
public final class ExtractListScreen extends Screen {

    private static final int COLS = 1;
    private static final int BTN_W = 300;
    private static final int BTN_H = 20;
    private static final int GAP = 4;
    private static final int PAD = 6;
    private static final int HEADER_H = 26;
    private static final int HINT_H = 14;
    private static final int FOOTER_H = 6;
    // ★ B12-D：四个色值改成 DnTokens 别名。BTN_BG_MARKED 原来是深绿 0xFF2E4A2E，
    // 与队伍界面那个「选中 = 深绿」是同一处历史遗留——全模组唯一的绿在这里和队伍界面各写一遍，
    // 现在统一成暗金底（强调色系），与其他界面的「选中」保持同一语义。
    private static final int BACKDROP = DnTokens.SCRIM;
    private static final int BTN_BG = DnTokens.BG_RAISED;
    private static final int BTN_BG_HOVER = DnTokens.BG_RAISED_HOVER;
    private static final int BTN_BG_MARKED = DnTokens.ACCENT_DIM;
    private static final int BTN_EDGE = DnTokens.BORDER;

    private static final String KEY_TITLE = "gui.dn.extract.list.title";
    private static final String KEY_HINT = "gui.dn.extract.list.hint";
    private static final String KEY_EMPTY = "gui.dn.extract.list.empty";
    private static final String KEY_READY = "gui.dn.extract.list.ready";
    private static final String KEY_BLOCKED = "gui.dn.extract.list.blocked";

    private final List<ClientExtractState.Entry> entries;
    private int hovered = -1;

    private ExtractListScreen(List<ClientExtractState.Entry> entries) {
        super(Component.translatable(KEY_TITLE));
        this.entries = entries;
    }

    /** 打开界面（在主线程排队，避免从 tick 里直接 setScreen）。 */
    public static void open() {
        Minecraft minecraft = Minecraft.getInstance();
        // 按 pointId 升序：与撤离点 HUD 同一套排序，玩家在两个界面上看到的顺序一致
        List<ClientExtractState.Entry> sorted = new ArrayList<>(ClientExtractState.states());
        sorted.sort(Comparator.comparing(ClientExtractState.Entry::pointId));
        minecraft.execute(() -> minecraft.setScreen(new ExtractListScreen(List.copyOf(sorted))));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int rows() {
        return Math.max(1, (entries.size() + COLS - 1) / COLS);
    }

    private int panelWidth() {
        return PAD * 2 + COLS * BTN_W + (COLS - 1) * GAP;
    }

    private int panelHeight() {
        int body = entries.isEmpty()
                ? HINT_H * 2
                : HINT_H + rows() * BTN_H + (rows() - 1) * GAP;
        return HEADER_H + PAD + body + FOOTER_H;
    }

    private int panelX() {
        return (width - panelWidth()) / 2;
    }

    private int panelY() {
        return Math.max(2, (height - panelHeight()) / 2);
    }

    private int buttonX(int index) {
        int col = index % COLS;
        return panelX() + PAD + col * (BTN_W + GAP);
    }

    private int buttonY(int index) {
        int row = index / COLS;
        return panelY() + HEADER_H + PAD + HINT_H + row * (BTN_H + GAP);
    }

    /** @return 命中的条目下标；未命中返回 -1 */
    private int entryAt(double mouseX, double mouseY) {
        if (entries.isEmpty()) {
            return -1;
        }
        int left = panelX() + PAD;
        int right = left + BTN_W;
        int top = panelY() + HEADER_H + PAD + HINT_H;
        int bottom = top + rows() * BTN_H + (rows() - 1) * GAP;
        if (mouseX < left || mouseX > right || mouseY < top || mouseY > bottom) {
            return -1;
        }
        int row = (int) ((mouseY - top) / (BTN_H + GAP));
        if (row < 0 || row >= rows()) {
            return -1;
        }
        // 行内落在 GAP 空隙里的不算命中，避免「点缝里也能选中」的错觉
        if ((mouseY - top) - row * (BTN_H + GAP) > BTN_H) {
            return -1;
        }
        int index = row * COLS;
        return index < entries.size() ? index : -1;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, BACKDROP);
        int x = panelX();
        int y = panelY();
        DnUiTheme.drawPanel(graphics, font, x, y, panelWidth(), panelHeight(),
                Component.translatable(KEY_TITLE));

        String hint = Component.translatable(KEY_HINT).getString();
        DnUiTheme.drawStringWithShadow(graphics, font,
                DnUiTheme.truncatePx(font, hint, BTN_W),
                x + PAD, y + HEADER_H + PAD, DnUiTheme.TEXT_MUTED);

        if (entries.isEmpty()) {
            DnUiTheme.drawStringWithShadow(graphics, font,
                    Component.translatable(KEY_EMPTY).getString(),
                    x + PAD, y + HEADER_H + PAD + HINT_H, DnUiTheme.TEXT_WARNING);
            return;
        }

        hovered = entryAt(mouseX, mouseY);
        String markedId = ClientExtractState.markedPointId();
        for (int i = 0; i < entries.size(); i++) {
            ClientExtractState.Entry entry = entries.get(i);
            boolean marked = entry.pointId().equals(markedId);
            int bx = buttonX(i);
            int by = buttonY(i);
            int background = marked ? BTN_BG_MARKED : (i == hovered ? BTN_BG_HOVER : BTN_BG);
            graphics.fill(bx, by, bx + BTN_W, by + BTN_H, background);
            graphics.renderOutline(bx, by, BTN_W, BTN_H,
                    i == hovered ? DnUiTheme.HOVER_BORDER : BTN_EDGE);

            // 条件满足 = 绿（能撤），否则白（不能撤或还缺条件）——用户 m09194 定的判据
            int dotColor = entry.usable() ? DnTokens.SUCCESS : DnTokens.TEXT_FAINT;
            graphics.fill(bx + 4, by + BTN_H / 2 - 3, bx + 10, by + BTN_H / 2 + 3, dotColor);

            String name = ExtractNames.resolve(entry.displayNameKey(), entry.pointId());
            String prefix = marked ? "★ " : "";
            String label = prefix + name;
            int labelX = bx + 14;
            int labelY = by + 3;
            DnUiTheme.drawStringWithShadow(graphics, font,
                    DnUiTheme.truncatePx(font, label, BTN_W - 110),
                    labelX, labelY, marked ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_PRIMARY);

            String status = statusText(entry);
            int statusWidth = font.width(status);
            DnUiTheme.drawStringWithShadow(graphics, font, status,
                    bx + BTN_W - 6 - statusWidth, labelY,
                    entry.usable() ? DnUiTheme.SECTION_TEXT : DnUiTheme.TEXT_MUTED);
        }
    }

    /** 右侧状态列：条件满足显示倒计时/可撤离，不满足显示原因。 */
    private static String statusText(ClientExtractState.Entry entry) {
        if (!entry.usable()) {
            String summary = entry.requirementSummary();
            return summary == null || summary.isBlank()
                    ? Component.translatable(KEY_BLOCKED).getString()
                    : summary;
        }
        if (entry.secondsRemaining() > 0) {
            return entry.secondsRemaining() + "s";
        }
        return Component.translatable(KEY_READY).getString();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int index = entryAt(mouseX, mouseY);
        if (index < 0) {
            // 点面板外关闭（与 TerminalScreen / CfgFilePickerScreen 一致）
            if (mouseX < panelX() || mouseX > panelX() + panelWidth()
                    || mouseY < panelY() || mouseY > panelY() + panelHeight()) {
                onClose();
                return true;
            }
            return false;
        }
        String pointId = entries.get(index).pointId();
        // 再点一次同一个点 = 取消标记（否则玩家没法「我不想去了」）
        ClientExtractState.mark(pointId.equals(ClientExtractState.markedPointId()) ? "" : pointId);
        return true;
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            minecraft.setScreen(null);
        }
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "ExtractListScreen[%d entries]", entries.size());
    }
}
