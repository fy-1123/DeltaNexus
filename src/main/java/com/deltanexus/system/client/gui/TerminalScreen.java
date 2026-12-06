package com.deltanexus.system.client.gui;

import java.util.ArrayList;
import java.util.List;

import com.deltanexus.system.client.config.ClientConfigCommand;
import com.deltanexus.system.client.hud.HudEditorScreen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.controls.ControlsScreen;
import net.minecraft.network.chat.Component;

/**
 * 三角联结终端（B8 建立，B10 改版为<b>配置中心</b>，B12-C 按设计令牌重画）。
 *
 * <p><b>为什么有这个界面</b>（用户 m03783「都改成游戏内UI了，怎么入口还是要指令」）：
 * B7 把配置做成了游戏内可视化编辑器，但进入它的唯一方式是敲 {@code /dn config edit <页>}。
 * 本界面默认键 {@code P}，裸 {@code /dn} 也直接打开它——<b>指令从此是高级用户的快捷方式，不再是唯一入口</b>。
 * （B12 起打开权限由服务端判 OP 2，见 {@code server/TerminalService}。）</p>
 *
 * <p><b>B10 改版</b>（用户 m04941「终端不用留功能的入口，他的重点是配置，能否精细化终端的配置功能」）：
 * 原来三段（功能 6 / 配置 5 / 辅助 3）里，<b>功能段整段删除</b>——仓库 / 工作台 / 特勤处 / 交易行 / 大厅
 * 本来就有按键和 {@code /dn admin open}，塞进终端只是让这一屏变杂。现在终端只做一件事：
 * 把<b>全部配置页</b>按「玩家想改什么」分成三组铺开，外加三枚辅助入口。</p>
 *
 * <p><b>B12-C 重画</b>（用户 m16874）：原来这个类自带四个颜色字面量
 * （{@code BACKDROP} / {@code BTN_BG} / {@code BTN_BG_HOVER} / {@code BTN_EDGE}），
 * 与 {@link DnConfigChrome} 的画法各写一遍。现在颜色全部来自 {@link DnTokens}、
 * 绘制全部走 {@link DnConfigChrome}，与另外三个高频界面（大厅 / 队伍 / 战备）共用同一套 chrome。</p>
 *
 * <p><b>★ 同时修掉一个死按钮</b>：B12-A 砍掉子弹分级与弹甲时，{@code magazines} 页从
 * {@code CfgSchemas.pageIds()} 与 {@code ClientConfigCommand.PAGE_IDS} 一起删了，
 * 但本类的入口清单漏删——点它会被 {@code openGenericPage} 的页名校验静默拒绝，
 * 玩家看到的是「按了没反应」。重画时一并去掉。</p>
 *
 * <p><b>不做的事</b>：不缓存任何服务端数据、不发请求包——每个入口点下去就是它原本的入口
 * （本地开屏或它自己的请求包），所以权限、世界规则、战局判定全部沿用原路径，本界面不引入
 * 任何新的授权逻辑。</p>
 */
public class TerminalScreen extends Screen implements DnScreenFeedback {

    /**
     * 网格列数。
     *
     * <p>4 列 × 92px + 3 × 5px 间距 + 2 × 8px 内边距 = 399px 宽。最紧的现实情形是 GUI 缩放 2 下的
     * 854×480 窗口（虚拟分辨率 427×240），两个方向都留了余量。</p>
     */
    private static final int COLS = 4;

    /** 单个入口按钮宽。 */
    private static final int BTN_W = 92;

    /** 单个入口按钮高。 */
    private static final int BTN_H = 18;

    /** 按钮间距。 */
    private static final int GAP = 5;

    /** 面板内边距。 */
    private static final int PAD = 8;

    /** 分组之间的额外间距（分组标题行本身由 {@link DnConfigChrome#SECTION_H} 决定）。 */
    private static final int SECTION_GAP = 7;

    /** 标题带高度（与 {@link DnConfigChrome#HEADER_BAR_H} 同值，本类只读它）。 */
    private static final int HEADER_H = DnConfigChrome.HEADER_BAR_H;

    /** 底部留白。 */
    private static final int FOOTER_H = 8;

    // ---------------- 语言键 ----------------

    private static final String KEY_TITLE = "gui.dn.terminal.title";
    private static final String KEY_CAT_MATCH = "gui.dn.terminal.cat.match";
    private static final String KEY_CAT_ITEMS = "gui.dn.terminal.cat.items";
    private static final String KEY_CAT_SYSTEM = "gui.dn.terminal.cat.system";
    private static final String KEY_CAT_ASSIST = "gui.dn.terminal.cat.assist";

    /** 配置页标题键前缀（16 页全部已有，与通用编辑器共用同一套名字）。 */
    private static final String PAGE_KEY_PREFIX = "msg.dn.config.page.";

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

    // ------------------------------------------------------------------
    // 入口清单
    // ------------------------------------------------------------------

    /**
     * 一个通用配置页的入口。
     *
     * <p>fileId 传空串 = 「让服务端挑这一页的第一个文件」，服务端会在回包里带回来具体文件名，
     * 客户端在 {@code ClientCfgState.matches} 与 {@code DnConfigScreen#applySnapshot} 里认下来。</p>
     */
    private static Entry page(String pageId) {
        return new Entry(PAGE_KEY_PREFIX + pageId,
                () -> ClientConfigCommand.openGenericPage(pageId, ""));
    }

    /**
     * 入口清单（B10：只做配置；B12-C 对齐 16 页）。
     *
     * <p>三个专用页用各自写好的界面（世界规则 15 个开关 / 战利品表 / DFS 兑换规则），
     * 它们比通用表单更好用；其余 13 页进通用编辑器。两套入口最终都落到同一份配置上。</p>
     */
    private static List<Section> buildSections() {
        List<Entry> match = new ArrayList<>();
        match.add(page("raid"));
        match.add(page("bomb"));
        match.add(page("matchglobal"));
        match.add(page("extract"));

        List<Entry> items = new ArrayList<>();
        items.add(page("loot"));
        items.add(page("value"));
        items.add(page("puzzle"));
        items.add(page("trade"));
        items.add(page("gridclass"));
        items.add(page("upgrade"));
        items.add(page("sizes"));

        List<Entry> system = new ArrayList<>();
        system.add(new Entry(PAGE_KEY_PREFIX + "worldrules", ClientConfigCommand::openWorldPage));
        system.add(new Entry(PAGE_KEY_PREFIX + "lore", () -> ClientConfigCommand.openGenericPage("lore", "")));
        system.add(new Entry(PAGE_KEY_PREFIX + "safebox", () -> ClientConfigCommand.openGenericPage("safebox", "")));
        system.add(new Entry(PAGE_KEY_PREFIX + "dfs", ClientConfigCommand::openDfsPage));
        system.add(new Entry(PAGE_KEY_PREFIX + "workbenches", () -> ClientConfigCommand.openGenericPage("workbenches", "")));
        // 门禁是独立界面（doors.json 在存档目录、不在 config/deltanexus，走它自己的包），
        // 但它对玩家就是「一页配置」，所以和其余页并排放在这里。
        system.add(new Entry("msg.dn.config.door.title", ClientConfigCommand::openDoorPage));

        List<Entry> assist = new ArrayList<>();
        assist.add(new Entry("gui.dn.terminal.entry.hud",
                () -> Minecraft.getInstance().setScreen(new HudEditorScreen())));
        assist.add(new Entry("gui.dn.terminal.entry.tutorial", ClientConfigCommand::openTutorial));
        assist.add(new Entry("gui.dn.terminal.entry.keys", () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.setScreen(new ControlsScreen(mc.screen, mc.options));
        }));

        return List.of(
                new Section(KEY_CAT_MATCH, List.copyOf(match)),
                new Section(KEY_CAT_ITEMS, List.copyOf(items)),
                new Section(KEY_CAT_SYSTEM, List.copyOf(system)),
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
            body += DnConfigChrome.SECTION_H + rowsOf(section) * BTN_H + (rowsOf(section) - 1) * GAP;
        }
        body += SECTION_GAP * (sections.size() - 1);
        return HEADER_H + PAD + body + FOOTER_H;
    }

    private int panelX() {
        return (this.width - panelWidth()) / 2;
    }

    /** 居中；窗口过小时贴顶留 2px，避免面板被裁掉上半截。 */
    private int panelY() {
        return Math.max(2, (this.height - panelHeight()) / 2);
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
            y += DnConfigChrome.SECTION_H;
            int rows = rowsOf(section);
            for (int row = 0; row < rows; row++) {
                for (int col = 0; col < COLS; col++) {
                    int index = row * COLS + col;
                    if (index >= section.entries().size()) {
                        break;
                    }
                    int bx = x0 + col * (BTN_W + GAP);
                    int by = y + row * (BTN_H + GAP);
                    if (DnConfigChrome.inRect(mouseX, mouseY, bx, by, BTN_W, BTN_H)) {
                        return flat;
                    }
                    flat++;
                }
            }
            y += rows * BTN_H + (rows - 1) * GAP + SECTION_GAP;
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
        gg.fill(0, 0, this.width, this.height, DnTokens.SCRIM);
        DnConfigChrome.panel(gg, x, y, w, h);
        DnConfigChrome.headerBar(gg, x, y, w, HEADER_H);
        DnConfigChrome.titleInBar(gg, this.font, x, y, w, HEADER_H, this.title);

        this.hovered = buttonAt(mouseX, mouseY);

        int x0 = x + PAD;
        int cursorY = y + HEADER_H + PAD;
        int flat = 0;
        for (Section section : sections) {
            DnConfigChrome.sectionHeader(gg, this.font, x0, cursorY, w - PAD * 2,
                    Component.translatable(section.titleKey()));
            cursorY += DnConfigChrome.SECTION_H;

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
                    DnConfigChrome.button(gg, this.font, bx, by, BTN_W, BTN_H,
                            Component.translatable(entry.labelKey()), hot, true);
                    flat++;
                }
            }
            cursorY += rows * BTN_H + (rows - 1) * GAP + SECTION_GAP;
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
        int flat = buttonAt(mouseX, mouseY);
        if (flat < 0) {
            // 点面板外 = 关闭（与 ToolSelectScreen 一致）
            if (!DnConfigChrome.inRect(mouseX, mouseY, panelX(), panelY(), panelWidth(), panelHeight())) {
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
