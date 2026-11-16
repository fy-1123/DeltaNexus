package com.deltanexus.system.client.gui;

import java.util.ArrayList;
import java.util.List;

import com.deltanexus.system.client.config.ClientConfigCommand;
import com.deltanexus.system.client.hud.HudEditorScreen;
import com.deltanexus.system.match.core.MatchType;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SOpenWarehousePacket;
import com.deltanexus.system.network.packet.C2STradeOpenPacket;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.controls.ControlsScreen;
import net.minecraft.network.chat.Component;

/**
 * 三角联结终端（B8，客户端）——<b>玩家的主入口</b>。
 *
 * <p><b>为什么有这个界面</b>（用户 m03783「都改成游戏内UI了，怎么入口还是要指令」）：
 * B7 把配置做成了游戏内可视化编辑器，但进入它的唯一方式是敲 {@code /dn config edit <页>}，
 * 仓库 / 工作台 / 特勤处 / 交易行 / 大厅的按键又全部默认未绑定（{@code InputConstants.UNKNOWN}），
 * 结果就是「功能都在，但玩家找不到门」。本界面把所有入口收进一屏网格，默认键 {@code P}，
 * 裸 {@code /dn} 也直接打开它——<b>指令从此是高级用户的快捷方式，不再是唯一入口</b>。</p>
 *
 * <p><b>布局</b>：标题栏 + 三段分组（功能 / 配置 / 辅助），每段是一个 3 列网格。
 * 网格按钮走 {@link DnPanelTheme#drawButton} 的三态（常态 / 悬停 / 禁用），
 * 面板与标题走 {@link DnUiTheme#drawPanel}，与仓库 / 工作台 / 工具选择界面同一套配色。</p>
 *
 * <p><b>不做的事</b>：不缓存任何服务端数据、不发请求包——每个入口点下去就是它原本的入口
 * （开屏或发它自己的请求包），所以权限、世界规则、战局判定全部沿用原路径，本界面不引入
 * 任何新的授权逻辑。</p>
 */
public class TerminalScreen extends Screen implements DnScreenFeedback {

    /** 网格列数。 */
    private static final int COLS = 3;

    /** 单个入口按钮宽。 */
    private static final int BTN_W = 116;

    /** 单个入口按钮高。 */
    private static final int BTN_H = 22;

    /** 按钮间距。 */
    private static final int GAP = 6;

    /** 面板内边距。 */
    private static final int PAD = 10;

    /** 分组标题占高（标题条 + 下间距）。 */
    private static final int SECTION_H = 18;

    /** 标题栏高度（与 {@link DnUiTheme#drawPanel} 的标题条一致）。 */
    private static final int HEADER_H = 28;

    /** 底栏高度。 */
    private static final int FOOTER_H = 22;

    /** 面板外遮罩。 */
    private static final int BACKDROP = 0x99101014;

    /** 入口按钮底色（常态）。 */
    private static final int BTN_BG = 0xFF1B222B;

    /** 入口按钮底色（悬停）。 */
    private static final int BTN_BG_HOVER = 0xFF2A3644;

    /** 入口按钮描边。 */
    private static final int BTN_EDGE = 0xFF3C4A57;

    // ---------------- 语言键 ----------------

    private static final String KEY_TITLE = "gui.dn.terminal.title";
    private static final String KEY_HINT = "gui.dn.terminal.hint";
    private static final String KEY_CAT_FUNCTION = "gui.dn.terminal.cat.function";
    private static final String KEY_CAT_CONFIG = "gui.dn.terminal.cat.config";
    private static final String KEY_CAT_ASSIST = "gui.dn.terminal.cat.assist";

    /** 一个入口：显示名 + 点下去做什么。 */
    private record Entry(String labelKey, Runnable action) {
    }

    /** 一个分组：标题 + 若干入口。 */
    private record Section(String titleKey, List<Entry> entries) {
    }

    private final List<Section> sections;

    /** 鼠标命中的按钮下标（跨分组扁平编号），未命中为 -1。 */
    private int hovered = -1;

    public TerminalScreen() {
        super(Component.translatable(KEY_TITLE));
        this.sections = buildSections();
    }

    /** 打开终端（切到客户端线程再 {@code setScreen}，与 {@code MatchLobbyScreen#open} 一致）。 */
    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.setScreen(new TerminalScreen()));
    }

    /**
     * 入口清单。
     *
     * <p>每一项都是「原本那个入口」本身——这里只做转发，不复制任何判定。
     * 仓库 / 交易行 / 特勤处必须走服务端包（界面数据在服务端），其余是本地开屏。</p>
     */
    private static List<Section> buildSections() {
        List<Entry> function = new ArrayList<>();
        function.add(new Entry("gui.dn.terminal.entry.warehouse",
                () -> PacketHandler.sendToServer(new C2SOpenWarehousePacket())));
        function.add(new Entry("gui.dn.terminal.entry.workbench", WorkbenchScreen::open));
        function.add(new Entry("gui.dn.terminal.entry.special", SpecialOpsScreen::open));
        function.add(new Entry("gui.dn.terminal.entry.trade",
                () -> PacketHandler.sendToServer(new C2STradeOpenPacket())));
        function.add(new Entry("gui.dn.terminal.entry.raid",
                () -> MatchLobbyScreen.open(MatchType.RAID)));
        function.add(new Entry("gui.dn.terminal.entry.bomb",
                () -> MatchLobbyScreen.open(MatchType.BOMB)));

        List<Entry> config = new ArrayList<>();
        config.add(new Entry("gui.dn.terminal.entry.world", ClientConfigCommand::openWorldPage));
        config.add(new Entry("gui.dn.terminal.entry.loot", ClientConfigCommand::openLootPage));
        config.add(new Entry("gui.dn.terminal.entry.door", ClientConfigCommand::openDoorPage));
        config.add(new Entry("gui.dn.terminal.entry.dfs", ClientConfigCommand::openDfsPage));
        config.add(new Entry("gui.dn.terminal.entry.generic", ClientConfigCommand::openDefaultPage));

        List<Entry> assist = new ArrayList<>();
        assist.add(new Entry("gui.dn.terminal.entry.hud",
                () -> Minecraft.getInstance().setScreen(new HudEditorScreen())));
        assist.add(new Entry("gui.dn.terminal.entry.tutorial", ClientConfigCommand::openTutorial));
        assist.add(new Entry("gui.dn.terminal.entry.keys", () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.setScreen(new ControlsScreen(mc.screen, mc.options));
        }));

        return List.of(
                new Section(KEY_CAT_FUNCTION, List.copyOf(function)),
                new Section(KEY_CAT_CONFIG, List.copyOf(config)),
                new Section(KEY_CAT_ASSIST, List.copyOf(assist)));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------
    // 几何
    // ------------------------------------------------------------------

    private int panelWidth() {
        return PAD * 2 + COLS * BTN_W + (COLS - 1) * GAP;
    }

    /** 某个分组占几行。 */
    private static int rowsOf(Section section) {
        return (section.entries().size() + COLS - 1) / COLS;
    }

    private int panelHeight() {
        int body = 0;
        for (Section section : sections) {
            body += SECTION_H + rowsOf(section) * BTN_H + (rowsOf(section) - 1) * GAP;
        }
        body += GAP * (sections.size() - 1);
        return HEADER_H + PAD + body + FOOTER_H;
    }

    private int panelX() {
        return (this.width - panelWidth()) / 2;
    }

    private int panelY() {
        return (this.height - panelHeight()) / 2;
    }

    /**
     * 命中测试：遍历所有分组的按钮矩形，返回扁平下标（与 {@link #actionAt} 一致）。
     *
     * <p>扁平编号按「分组顺序 + 组内顺序」连续排，{@link #hovered} 与绘制循环共用同一套编号，
     * 不依赖鼠标坐标反算。</p>
     */
    private int buttonAt(double mouseX, double mouseY) {
        int x0 = panelX() + PAD;
        int y = panelY() + HEADER_H + PAD;
        int flat = 0;
        for (Section section : sections) {
            y += SECTION_H;
            int rows = rowsOf(section);
            for (int row = 0; row < rows; row++) {
                for (int col = 0; col < COLS; col++) {
                    int index = row * COLS + col;
                    if (index >= section.entries().size()) {
                        break;
                    }
                    int bx = x0 + col * (BTN_W + GAP);
                    int by = y + row * (BTN_H + GAP);
                    if (DnUiTheme.inRect(mouseX, mouseY, bx, by, BTN_W, BTN_H)) {
                        return flat;
                    }
                    flat++;
                }
            }
            y += rows * BTN_H + (rows - 1) * GAP + GAP;
        }
        return -1;
    }

    /** 扁平下标 → 要执行的动作。 */
    private Runnable actionAt(int flat) {
        int cursor = 0;
        for (Section section : sections) {
            for (Entry entry : section.entries()) {
                if (cursor == flat) {
                    return entry.action();
                }
                cursor++;
            }
        }
        return null;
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

        // 压暗世界：本界面没有原版控件，全自绘（与 ToolSelectScreen 一致）
        gg.fill(0, 0, this.width, this.height, BACKDROP);
        DnUiTheme.drawPanel(gg, this.font, x, y, w, h, this.title);

        this.hovered = buttonAt(mouseX, mouseY);

        int x0 = x + PAD;
        int cursorY = y + HEADER_H + PAD;
        int flat = 0;
        for (Section section : sections) {
            DnUiTheme.drawSectionLabel(gg, this.font, Component.translatable(section.titleKey()),
                    x0, cursorY + 4, w - PAD * 2, DnUiTheme.SECTION_TEXT);
            cursorY += SECTION_H;

            int rows = rowsOf(section);
            for (int row = 0; row < rows; row++) {
                for (int col = 0; col < COLS; col++) {
                    int index = row * COLS + col;
                    if (index >= section.entries().size()) {
                        break;
                    }
                    Entry entry = section.entries().get(index);
                    int bx = x0 + col * (BTN_W + GAP);
                    int by = cursorY + row * (BTN_H + GAP);
                    boolean hot = flat == this.hovered;
                    gg.fill(bx, by, bx + BTN_W, by + BTN_H, hot ? BTN_BG_HOVER : BTN_BG);
                    gg.renderOutline(bx, by, BTN_W, BTN_H,
                            hot ? DnUiTheme.HOVER_BORDER : BTN_EDGE);
                    String label = Component.translatable(entry.labelKey()).getString();
                    DnUiTheme.drawStringWithShadow(gg, this.font,
                            DnUiTheme.truncatePx(this.font, label, BTN_W - 12),
                            bx + 6, by + (BTN_H - 8) / 2,
                            hot ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_PRIMARY);
                    flat++;
                }
            }
            cursorY += rows * BTN_H + (rows - 1) * GAP + GAP;
        }

        Component hint = Component.translatable(KEY_HINT);
        DnUiTheme.drawStringWithShadow(gg, this.font, hint,
                x + (w - this.font.width(hint)) / 2, y + h - FOOTER_H + 4, DnUiTheme.TEXT_MUTED);
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int flat = buttonAt(mouseX, mouseY);
        if (flat < 0) {
            // 点面板外 = 关闭（与 ToolSelectScreen 一致）
            if (!DnUiTheme.inRect(mouseX, mouseY, panelX(), panelY(), panelWidth(), panelHeight())) {
                onClose();
                return true;
            }
            return false;
        }
        Runnable action = actionAt(flat);
        if (action == null) {
            return false;
        }
        // 先关终端再执行：多数入口会 setScreen，留着本界面会与之互相覆盖
        onClose();
        action.run();
        return true;
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(null);
        }
    }
}
