package com.deltanexus.system.client.modularui;

import brachy.modularui.api.IThemeApi;
import brachy.modularui.api.drawable.IDrawable;
import brachy.modularui.drawable.Rectangle;
import brachy.modularui.drawable.Scrollbar;
import brachy.modularui.theme.ThemeBuilder;
import brachy.modularui.utils.serialization.json.JsonBuilder;
import com.deltanexus.system.client.gui.DnUiTheme;

/**
 * DeltaNexus 的 ModularUI 主题（0.6.0Beta / W17「配色统一到仓库色系」）。
 *
 * <p>目的：ModularUI 默认主题是原版灰按钮（{@code vanilla}/{@code vanilla_dark}），与本项目仓库 /
 * 背包 / 交易行那套「半透明深色战术面板 + 立体边 + 金色强调」完全不搭。这里用<b>Java 侧注册</b>
 * （{@link IThemeApi#registerTheme(String, JsonBuilder)}）而不是资源包 JSON，好处是颜色直接引用
 * {@link DnUiTheme} 的常量——单一事实源，改 {@code DnUiTheme} 时游戏内配置页自动跟着变，
 * 不用在两处各写一遍 16 个色号。</p>
 *
 * <p><b>为什么注册时机必须在资源重载之前</b>：{@code ThemeManager} 每次资源重载都会
 * {@code ThemeAPI.onReload()} 清空<b>已解析</b>主题，但<b>不清</b>
 * {@code ThemeAPI.INSTANCE.defaultThemes}（Java 侧登记表）。重载时 {@code apply} 会把
 * 「Java 登记过但没有同名 JSON 文件」的主题补进去。所以只要在第一次资源重载前登记过，
 * 之后（含 {@code /mui reload_themes}）一直有效。登记点见 {@code ClientSetup#onCommonSetup}
 * （<b>不能</b>放 {@code onClientSetup}：{@code FMLClientSetupEvent} 与 {@code ThemeManager#apply}
 * 在第一次资源重载里并发，晚一步主题就丢一次）。</p>
 *
 * <p><b>每个 widget 主题都必须同时写 {@code :hover}</b>：{@code ThemeManager.ThemeJson#parse}
 * 在「只定义了常规态、没定义 hover 态」时，会把 hover 的 {@code background} 标成
 * {@code "none"}（{@code ThemeManager.java:385}）。随后 {@code Widget#getThemeBackground}
 * （{@code Widget.java:311-320}）在悬停时看到 {@code NONE} 就<b>回退到常规态背景</b>——
 * 所以不是「方框消失」，而是<b>悬停毫无视觉反馈</b>：对一个没有子控件、只靠背景显形的
 * 开关来说，鼠标移上去像「点不到」。所以 {@code panel} / {@code toggleButton} /
 * {@code scrollbar} / {@code button} / {@code closeButton} / {@code textField} 六组都成对定义。</p>
 *
 * <p><b>W19 补的三组（用户 m03567「丑死了」）</b>：之前只覆盖 panel / toggleButton / scrollbar，
 * 于是「保存 / 刷新」两个按钮是库默认的 {@code GuiTextures.MC_BUTTON} 原版灰贴图、输入框是
 * 纯黑无边框且 hint 用库默认深灰 {@code 0xFF5F5F5F} 几乎看不见。现在：</p>
 * <ul>
 *   <li>{@code button}：{@link #BUTTON_BG} 深平面 + {@link #BUTTON_EDGE} 细边，悬停亮到
 *       {@link #BUTTON_HOVER_BG} + 金框；</li>
 *   <li>{@code closeButton}：同按钮，只是尺寸由 {@code ButtonWidget.panelCloseButton()} 决定；</li>
 *   <li>{@code textField}：{@link #TEXT_FIELD_BG} 暗槽 + 细边，{@code MARKED_COLOR} = 金、
 *       {@code HINT_COLOR} = {@link DnUiTheme#TEXT_MUTED}。</li>
 * </ul>
 *
 * <p><b>配色来源</b>（全部取自 {@link DnUiTheme}，只把面板底色抬到接近不透明，避免浮窗透出世界太花）：</p>
 * <ul>
 *   <li>面板底：{@code DnUiTheme.PANEL_BACKGROUND} 的 RGB，alpha 抬到 {@code 0xF0}；</li>
 *   <li>面板 1px 边框：{@link DnUiTheme#EDGE_LIGHT}（{@code Rectangle.hollow(1)}）；</li>
 *   <li>文字：{@link DnUiTheme#TEXT_PRIMARY} / {@link DnUiTheme#TEXT_MUTED} / {@link DnUiTheme#SECTION_TEXT}；</li>
 *   <li>开关「开」态：暗金底（{@code 0xFF3A2F14}）+ {@link DnUiTheme#HOVER_BORDER} 金色 1px 边框——
 *       <b>边框色与填充色必须不同</b>，纯金实心会让 16 个开着的开关连成一片黄（W18 用户 m02470 反馈）；</li>
 *   <li>开关「关」态：深底 + {@link #TOGGLE_OFF_EDGE} 细框。</li>
 * </ul>
 *
 * <p>本类只在 ModularUI 已安装时被类加载（{@link ModularUIRuntime#registerTheme()} 先判
 * {@code modularUILoaded()}），因此未装库不会出现 {@link NoClassDefFoundError}。</p>
 */
public final class DnModularTheme {

    /** 主题 id：{@code WorldRuleConfigScreen} 构造器里 {@code useTheme(THEME_ID)} 用它。 */
    public static final String THEME_ID = "dn";

    /** 父主题：{@code DEFAULT} = 库的绝对兜底主题（不是 {@code vanilla}，不带原版贴图）。 */
    private static final String PARENT = "DEFAULT";

    /** 面板底：{@code DnUiTheme.PANEL_BACKGROUND}（{@code 0x65101920}）的 RGB + 不透明度抬到 0xF0。 */
    private static final int PANEL_BG = 0xF0101920;

    /** 分组分隔线 / 标题条底：{@code DnUiTheme.HEADER_BACKGROUND}（{@code 0x7030383A}）的 RGB，改为不透明。 */
    private static final int HEADER_BG = 0xFF30383A;

    /** 开关「关」态的填充底（比面板底再暗一档，读作凹陷）。 */
    private static final int TOGGLE_OFF_BG = 0xFF14181D;

    /** 开关「关」态的 1px 边框。 */
    private static final int TOGGLE_OFF_EDGE = 0xFF4F5D61;

    /**
     * 开关「开」态的填充底：暗金褐（{@link DnUiTheme#HOVER_BORDER} 压到 ~22% 亮度）。
     *
     * <p><b>为什么不是纯金色实心</b>：W18 用户 m02470 反馈「勾选框的边框颜色要和勾选颜色不同，
     * 不然 config world 的界面连着一片黄色方块」——旧实现「开」态直接 {@code fill(HOVER_BORDER)}，
     * 12px 方块整块纯金、且 16 行里开着的连成一列，视觉上糊成一片黄。现在开态 = 暗金底 +
     * 金色 1px 边框，边框与填充**必须不同色**，既保留「金色 = 开」的语义，又能一眼数清有几个开。</p>
     */
    private static final int TOGGLE_ON_BG = 0xFF3A2F14;

    /** 开关「开」态的 1px 边框 = 强调金（与填充 {@link #TOGGLE_ON_BG} 明确不同）。 */
    private static final int TOGGLE_ON_EDGE = DnUiTheme.HOVER_BORDER;

    /** 开关「开」态的悬停填充：比常规再亮一档，仍远暗于边框金。 */
    private static final int TOGGLE_ON_HOVER_BG = 0xFF4E3F1B;

    /** 滚动条轨道色（{@code Scrollbar} 会把它与内置三色相乘，得到偏冷的灰）。 */
    private static final int SCROLLBAR_TINT = 0xFF7A828C;

    /**
     * 按钮常规态填充：比面板底亮一档，读作「可点的平面」。
     *
     * <p><b>为什么必须定义按钮主题</b>：库默认 {@code BUTTON} 是 {@code GuiTextures.MC_BUTTON}
     * ——原版灰色九宫格贴图。W19 用户 m03567 截图里「保存 / 刷新」两个灰方块就是这么来的
     * （{@code DnModularTheme} 之前只覆盖了 panel / toggleButton / scrollbar 三组）。</p>
     */
    private static final int BUTTON_BG = 0xFF262E34;

    /** 按钮常规态 1px 边框（与填充不同色，才有「立体边」而不是一块纯色）。 */
    private static final int BUTTON_EDGE = 0xFF4F5D61;

    /** 按钮悬停填充：再亮一档，配合金框提示可点。 */
    private static final int BUTTON_HOVER_BG = 0xFF33404A;

    /** 输入框填充：比面板更暗，读作「凹陷的槽」。 */
    private static final int TEXT_FIELD_BG = 0xFF0E1216;

    /** 是否已登记（重复登记会在 {@code defaultThemes} 里叠加同一份 JSON，没必要）。 */
    private static boolean registered;

    private DnModularTheme() {
    }

    /**
     * 登记 {@code dn} 主题（幂等）。
     *
     * <p>只应在客户端初始化阶段调用一次；重复调用被 {@link #registered} 挡住。</p>
     */
    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        IThemeApi.get().registerTheme(THEME_ID, build());
    }

    /**
     * 主题 JSON。
     *
     * <p>根层字段是<b>兜底（FALLBACK）</b>主题：{@code color}/{@code textColor}/{@code textShadow}
     * 直接写在根上（{@code ThemeJson#deserialize} 就是这么读的），{@code panel} /
     * {@code toggleButton} / {@code scrollbar} 是各自独立的 widget 主题，{@code xxx:hover} 是悬停态。</p>
     */
    private static JsonBuilder build() {
        JsonBuilder theme = new JsonBuilder();
        theme.add(IThemeApi.PARENT, PARENT);

        // 兜底：所有没单独定义的控件（含 TextWidget）都用这套文字色 + 投影
        theme.add(IThemeApi.COLOR, ThemeBuilder.colorJson(0xFFFFFFFF));
        theme.add(IThemeApi.TEXT_COLOR, ThemeBuilder.colorJson(DnUiTheme.TEXT_PRIMARY));
        theme.add(IThemeApi.TEXT_SHADOW, true);

        // 面板：深底 + 1px 亮边（两层叠加：先填底，再描边）
        JsonBuilder panel = widgetTheme(
                IDrawable.toJsonOrThrow(IDrawable.of(fill(PANEL_BG), frame(DnUiTheme.EDGE_LIGHT))),
                null,
                DnUiTheme.TEXT_PRIMARY,
                0);
        theme.mergeAdd(IThemeApi.PANEL.getFullName(), panel);
        theme.mergeAdd(IThemeApi.PANEL.getFullName() + IThemeApi.HOVER_SUFFIX, panel);

        // 开关：关 = 深底 + 细框；开 = 暗金底 + 金色边框（边框色必须与填充色不同，见 TOGGLE_ON_BG）
        JsonBuilder toggle = widgetTheme(
                IDrawable.toJsonOrThrow(IDrawable.of(fill(TOGGLE_OFF_BG), frame(TOGGLE_OFF_EDGE))),
                IDrawable.toJsonOrThrow(IDrawable.of(fill(TOGGLE_ON_BG), frame(TOGGLE_ON_EDGE))),
                DnUiTheme.TEXT_PRIMARY,
                DnUiTheme.TEXT_PRIMARY);
        theme.mergeAdd(IThemeApi.TOGGLE_BUTTON.getFullName(), toggle);
        theme.mergeAdd(IThemeApi.TOGGLE_BUTTON.getFullName() + IThemeApi.HOVER_SUFFIX, toggle);

        // 滚动条：非条纹，用偏冷灰的轨道色
        JsonBuilder scrollbar = new JsonBuilder();
        scrollbar.add(IThemeApi.BACKGROUND, IDrawable.toJsonOrThrow(Scrollbar.DEFAULT));
        scrollbar.add(IThemeApi.COLOR, ThemeBuilder.colorJson(SCROLLBAR_TINT));
        scrollbar.add(IThemeApi.TEXT_COLOR, ThemeBuilder.colorJson(DnUiTheme.TEXT_MUTED));
        theme.mergeAdd(IThemeApi.SCROLLBAR.getFullName(), scrollbar);
        theme.mergeAdd(IThemeApi.SCROLLBAR.getFullName() + IThemeApi.HOVER_SUFFIX, scrollbar);

        // 按钮：深平面 + 细边；悬停亮一档 + 金框（W19：替代原版 MC_BUTTON 灰贴图）
        JsonBuilder button = widgetTheme(
                IDrawable.toJsonOrThrow(IDrawable.of(fill(BUTTON_BG), frame(BUTTON_EDGE))),
                null,
                DnUiTheme.TEXT_PRIMARY,
                0);
        JsonBuilder buttonHover = widgetTheme(
                IDrawable.toJsonOrThrow(IDrawable.of(fill(BUTTON_HOVER_BG), frame(DnUiTheme.HOVER_BORDER))),
                null,
                DnUiTheme.TEXT_PRIMARY,
                0);
        theme.mergeAdd(IThemeApi.BUTTON.getFullName(), button);
        theme.mergeAdd(IThemeApi.BUTTON.getFullName() + IThemeApi.HOVER_SUFFIX, buttonHover);

        // 关闭按钮：同样去掉原版贴图，只留一个暗底 + 细边（图标由 ButtonWidget.panelCloseButton 自己画）
        JsonBuilder closeButton = widgetTheme(
                IDrawable.toJsonOrThrow(IDrawable.of(fill(BUTTON_BG), frame(BUTTON_EDGE))),
                null,
                DnUiTheme.TEXT_PRIMARY,
                0);
        JsonBuilder closeButtonHover = widgetTheme(
                IDrawable.toJsonOrThrow(IDrawable.of(fill(BUTTON_HOVER_BG), frame(DnUiTheme.HOVER_BORDER))),
                null,
                DnUiTheme.TEXT_PRIMARY,
                0);
        theme.mergeAdd(IThemeApi.CLOSE_BUTTON.getFullName(), closeButton);
        theme.mergeAdd(IThemeApi.CLOSE_BUTTON.getFullName() + IThemeApi.HOVER_SUFFIX, closeButtonHover);

        // 输入框：暗槽 + 细边；hint 用 muted 色（库默认 0xFF5F5F5F 在纯黑上看不清）
        JsonBuilder textField = widgetTheme(
                IDrawable.toJsonOrThrow(IDrawable.of(fill(TEXT_FIELD_BG), frame(BUTTON_EDGE))),
                null,
                DnUiTheme.TEXT_PRIMARY,
                0);
        textField.add(IThemeApi.MARKED_COLOR, ThemeBuilder.colorJson(DnUiTheme.HOVER_BORDER));
        textField.add(IThemeApi.HINT_COLOR, ThemeBuilder.colorJson(DnUiTheme.TEXT_MUTED));
        theme.mergeAdd(IThemeApi.TEXT_FIELD.getFullName(), textField);
        theme.mergeAdd(IThemeApi.TEXT_FIELD.getFullName() + IThemeApi.HOVER_SUFFIX, textField);

        return theme;
    }

    /**
     * 一个 widget 主题的 JSON。
     *
     * @param background         常规态背景（可为 {@code null} = 继承父主题）
     * @param selectedBackground 可选中控件的「选中」态背景（{@code null} = 不写该字段）
     * @param textColor          文字色
     * @param selectedTextColor  选中态文字色（{@code 0} = 不写该字段）
     */
    private static JsonBuilder widgetTheme(com.google.gson.JsonElement background,
                                          com.google.gson.JsonElement selectedBackground,
                                          int textColor, int selectedTextColor) {
        JsonBuilder builder = new JsonBuilder();
        if (background != null) {
            builder.add(IThemeApi.BACKGROUND, background);
        }
        if (selectedBackground != null) {
            builder.add(IThemeApi.SELECTED_BACKGROUND, selectedBackground);
        }
        // color 是控件背景的着色乘数（Rectangle 只有 canApplyTheme=true 才吃它，这里写白=不变色）
        builder.add(IThemeApi.COLOR, ThemeBuilder.colorJson(0xFFFFFFFF));
        builder.add(IThemeApi.TEXT_COLOR, ThemeBuilder.colorJson(textColor));
        if (selectedTextColor != 0) {
            builder.add(IThemeApi.SELECTED_TEXT_COLOR, ThemeBuilder.colorJson(selectedTextColor));
        }
        return builder;
    }

    /** 实心矩形。 */
    private static IDrawable fill(int argb) {
        return new Rectangle().color(argb);
    }

    /** 1px 空心边框（{@code Rectangle.hollow} 与 {@code cornerRadius} 互斥，这里不设圆角）。 */
    private static IDrawable frame(int argb) {
        return new Rectangle().color(argb).hollow(1f);
    }

    /** 分组分隔线用的 1px 矩形（公开给界面复用，保证与主题同色）。 */
    public static IDrawable divider() {
        return new Rectangle().color(HEADER_BG);
    }

    /** 表头 / 卡片底（比面板底亮一档），给条目行、页签条之类的小块复用。 */
    public static IDrawable headerFill() {
        return new Rectangle().color(HEADER_BG);
    }

    /** 行悬停高亮底（条目行 hover 用，半透明金，不抢文字）。 */
    public static IDrawable rowHover() {
        return new Rectangle().color(0x33E3B653);
    }

    /**
     * 开关的常规态背景，直接交给 {@code ToggleButton.background(selected, drawable)}。
     *
     * <p><b>为什么界面必须自己传这两个方法、而不是靠主题</b>：{@code ToggleButton.background(boolean, IDrawable)}
     * 内部会调用 {@code disableThemeBackground(true)} 并写 <b>state</b> 背景，而
     * {@code AbstractCycleButtonWidget#getCurrentBackground} 优先返回 state 背景——主题里的
     * {@code toggleButton} 背景因此永远不会被画出来。所以「开关长什么样」必须由界面显式给出；
     * 主题只负责面板底、文字色、滚动条。颜色仍全部取自 {@link DnUiTheme}，保持单一事实源。</p>
     *
     * @param on {@code true} = 开启态（暗金底 + 金色边框），{@code false} = 关闭态（深底 + 灰细边）
     */
    public static IDrawable toggleBackground(boolean on) {
        return on
                ? IDrawable.of(fill(TOGGLE_ON_BG), frame(TOGGLE_ON_EDGE))
                : IDrawable.of(fill(TOGGLE_OFF_BG), frame(TOGGLE_OFF_EDGE));
    }

    /**
     * 开关的悬停态背景：两种状态都补一圈金色细框，提示「这里可以点」。
     *
     * <p>注意不能只写常规态——库的 {@code ThemeManager.ThemeJson#parse} 在「有常规态、
     * 无悬停态」时把悬停背景标成 {@code "none"}，{@code Widget#getThemeBackground} 随即
     * 回退到常规态背景，悬停就没有任何视觉反馈（开关只靠背景显形，看起来像「点不到」）。
     * 这里显式给悬停态，杜绝该行为。</p>
     *
     * <p><b>填充与边框永远不同色</b>（W18 事故：旧实现开态 {@code fill(HOVER_BORDER)} +
     * {@code frame(HOVER_BORDER)} 是整块纯金，16 行开着就连成一片黄）。悬停只把填充提亮一档，
     * 边框保持金色，二者始终可分辨。</p>
     */
    public static IDrawable toggleHoverBackground(boolean on) {
        return IDrawable.of(on ? fill(TOGGLE_ON_HOVER_BG) : fill(TOGGLE_OFF_BG),
                frame(DnUiTheme.HOVER_BORDER));
    }

    /**
     * 页签背景（B6，用户 m11649「游戏内的 UI 标签页，当前的是金色的，非当前是灰的，反了」）。
     *
     * <p><b>为什么必须由界面显式传、不能靠主题</b>：库的 {@code PageButton} 把「当前页」
     * 映射到<b>常规态</b>（{@code PageButton.java:35-38}：{@code isActive() ^ invertSelected() ? 常规 : selected}），
     * 而我们的 {@code toggleButton} 主题里常规态是「关」（深灰）、{@code SELECTED_BACKGROUND} 才是「开」（暗金）。
     * 于是画出来正好相反——当前页灰、其它页金。改主题会把 {@code ToggleButton} 的开关语义一起翻掉
     * （{@code AGENTS.md} §3 第 15 条要求开态填充与边框不同色，是回归断言点），所以改成在
     * {@code tabRow} 里用 {@link brachy.modularui.widgets.PageButton#background(boolean, IDrawable...)}
     * 分别给「当前 / 非当前」两套外观。</p>
     *
     * @param active {@code true} = 当前页（暗金底 + 金框，视觉上最亮），
     *               {@code false} = 非当前页（深底 + 灰细边，退到背景里）
     */
    public static IDrawable tabBackground(boolean active) {
        return active
                ? IDrawable.of(fill(TOGGLE_ON_BG), frame(DnUiTheme.HOVER_BORDER))
                : IDrawable.of(fill(TOGGLE_OFF_BG), frame(TOGGLE_OFF_EDGE));
    }
}
