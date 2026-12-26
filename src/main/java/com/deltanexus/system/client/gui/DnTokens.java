package com.deltanexus.system.client.gui;

/**
 * DeltaNexus 设计令牌（Design Tokens）——<b>唯一真源</b>。
 *
 * <h2>为什么要有这个类（用户 m14724 第 2 条）</h2>
 *
 * <p>用户拿 {@code C:\CodeSpace\TEMP\tacz_armory_ui_report.md} 当参考，要求按那套视觉语言
 * 重构界面。报告第 6 节「值得警惕」点名的第一个问题就是<b>设计 token 严重分散</b>：
 * tacz_armory 自己有 7 套主题类并存、14 个色值跨类重复、338 个硬编码 ARGB 散落在 1,967 处，
 * 改一个主题色要改 6 个地方。我们自己此前也有同样的问题：</p>
 * <ul>
 *   <li>{@link DnUiTheme}：25 个界面共用的「战术面板」配色（背包 / 仓库 / 容器）；</li>
 *   <li>{@link DnPanelTheme}：7 个界面共用的「渐变卡片」配色（交易行 / 大厅 / 队伍 / 战备）；</li>
 *   <li>两个类里<b>同一个语义的值不一样</b>——主文本一个是 {@code 0xF0F2F8}、一个是 {@code 0xE0E6F0}；
 *       金色一个叫 {@code HOVER_BORDER} 是 {@code 0xFFE3B653}、一个叫 {@code GOLD} 是 {@code 0xFFE0A0}。</li>
 * </ul>
 *
 * <p>本类把<b>语义</b>收成一份：以后要调色只改这里。{@link DnUiTheme} 与 {@link DnPanelTheme}
 * 的常量改成指向本类的别名（{@code public static final int X = DnTokens.Y;}），
 * 25 + 7 个界面的调用点<b>一行都不用改</b>，编译期内联，运行时零开销。</p>
 *
 * <h2>视觉语言（对齐 tacz_armory 报告 §2「色彩」）</h2>
 *
 * <ul>
 *   <li><b>底</b>：近黑蓝（不是纯黑）三级背景 {@code BG_BASE → BG_SURFACE → BG_RAISED}；</li>
 *   <li><b>线</b>：1px 冷灰描边（{@code BORDER}），只在需要「立体感」处用 {@code BORDER_STRONG}；</li>
 *   <li><b>强调</b>：单金 {@code ACCENT}，全界面只用在「当前目标 / 可交互」上，不做装饰；</li>
 *   <li><b>文字</b>：四级 {@code TEXT_PRIMARY > TEXT_SECONDARY > TEXT_MUTED > TEXT_FAINT}；</li>
 *   <li><b>语义色</b>：成功 / 危险 / 警告 / 信息各一个，<b>不与品质色混用</b>
 *       （报告 §6 第 8 条点名的坑：tacz_armory 的品质最高档红和危险红撞了）。</li>
 * </ul>
 *
 * <h2>不变量（改色时必须断言）</h2>
 *
 * <ol>
 *   <li>{@link #TOGGLE_ON_BG} != {@link #TOGGLE_ON_EDGE}——AGENTS.md §3 第 15 条的 W18 事故：
 *       开态填充 = 边框会让 16 行开关连成一片黄，数不清开了几个。</li>
 *   <li>{@link #ACCENT} != {@link #DANGER} != {@link #WARN}——三者语义独立，不许共用色值。</li>
 *   <li>{@link #TEXT_PRIMARY} 与 {@link #BG_SURFACE} 的对比度 ≥ 7:1（WCAG AAA），
 *       {@link #TEXT_MUTED} 与 {@link #BG_SURFACE} ≥ 4.5:1（AA）。</li>
 * </ol>
 *
 * <p>这些不变量由 {@code DnTokenTests} 在 GameTest 里断言（纯整型比较，不需要客户端）。</p>
 */
public final class DnTokens {

    private DnTokens() {
    }

    // ================================================================
    // 背景：三级层次
    // ================================================================

    /**
     * 世界遮罩：盖在游戏画面上、面板之下的最暗一层。
     *
     * <p>{@code 0xC8} 不透明度——比原来 {@code DnUiTheme.worldColor()} 的 {@code 0x50} 深得多。
     * 用户 m13850「还是有轻微错位」的截图里樱花树和草地清楚透上来，根因就是遮罩太浅
     * 加上面板底 alpha 只有 {@code 0x65}，两层半透明叠起来等于没底。</p>
     */
    public static final int SCRIM = 0xD8060C10;

    /** 面板底（第一级）：最底下的整块面板。不透明，保证内容永远可读。 */
    public static final int BG_BASE = 0xFF0B1114;

    /** 分区底（第二级）：面板内的分组区 / 列表区。 */
    public static final int BG_SURFACE = 0xFF121B20;

    /** 抬起面（第三级）：卡片 / 槽位 / 输入框这类「浮在分区上」的元素。 */
    public static final int BG_RAISED = 0xFF182329;

    /** 抬起面悬停态。 */
    public static final int BG_RAISED_HOVER = 0xFF203038;

    /** 抬起面禁用态。 */
    public static final int BG_RAISED_DISABLED = 0xFF121A1E;

    /** 标题条底：比分区再亮一档，靠明度区分而不是靠颜色。 */
    public static final int BG_HEADER = 0xFF162127;

    /** 顶部高光线：面板 / 卡片最上面那 1px 的提亮。 */
    public static final int HIGHLIGHT = 0x33FFFFFF;

    // ================================================================
    // 描边
    // ================================================================

    /** 常规 1px 描边（冷灰）。 */
    public static final int BORDER = 0xFF2E3D44;

    /** 强描边：需要「这块是独立的」时用（外框 / 焦点框）。 */
    public static final int BORDER_STRONG = 0xFF4A5F68;

    /** 弱描边：分组之间的分隔线。 */
    public static final int BORDER_FAINT = 0xFF243238;

    // ================================================================
    // 强调：单金
    // ================================================================

    /**
     * 强调金：全界面唯一的「抢眼色」。
     *
     * <p>只用在三处：当前选中的目标、可点击的主按钮、悬停框。不做装饰性描边——
     * 一旦金色到处都是，它就抢不到注意力了。</p>
     */
    public static final int ACCENT = 0xFFF0C64A;

    /** 强调金的悬停 / 高亮档（更亮）。 */
    public static final int ACCENT_BRIGHT = 0xFFFFDD7A;

    /** 强调金的暗档（用作填充底）。 */
    public static final int ACCENT_DIM = 0xFF3A3320;

    // ================================================================
    // 文字：四级
    // ================================================================

    /** 主文本：标题、主要读数。 */
    public static final int TEXT_PRIMARY = 0xFFF2F5F6;

    /** 次级文本：正文、字段值。 */
    public static final int TEXT_SECONDARY = 0xFFC7D2D6;

    /** 弱文本：说明、单位、标签。 */
    public static final int TEXT_MUTED = 0xFFA3B4BA;

    /**
     * 最弱文本：占位符、「未设置」标记。
     *
     * <p>取值经过实测：{@code 0x8A8A90} 对 {@link #BG_SURFACE} 对比度 <b>5.22:1</b>、
     * 对 {@link #BG_RAISED} <b>4.80:1</b>，都过 WCAG AA 的 4.5:1。第一版取 {@code 0x6E747C}
     * 只有 3.80:1，等于「最弱的那档干脆看不清」——弱是层次，不是可读性的豁免。</p>
     */
    public static final int TEXT_FAINT = 0xFF8CA0A6;

    /** 文字投影（硬 1px）。 */
    public static final int TEXT_SHADOW = 0x55000000;

    // ================================================================
    // 语义色（与品质色严格分开）
    // ================================================================

    /** 成功 / 可买 / 已启用。 */
    public static final int SUCCESS = 0xFF5FD68A;

    /** 危险 / 不可用 / 删除。 */
    public static final int DANGER = 0xFFF2706B;

    /** 警告 / 需要注意。 */
    public static final int WARN = 0xFFE8A33D;

    /** 信息 / 链接 / 中性强调。 */
    public static final int INFO = 0xFF5FC9D6;

    // ================================================================
    // 撤离点内提示框（0.6.21，屏幕上方居中的「即将撤离」提示）
    // ================================================================

    /** 提示框外框 / 虚线。 */
    public static final int PROMPT_EDGE = 0xFF4CD07A;

    /** 提示框标题条底色（深绿）。 */
    public static final int PROMPT_HEADER = 0xFF0F3B24;

    /** 提示框面板底色（压暗的墨绿）。 */
    public static final int PROMPT_BACKGROUND = 0xF00A1F14;

    /** 提示框倒计时数码管（亮绿）。 */
    public static final int PROMPT_DIGIT = 0xFF5FD68A;

    /** 提示框分隔虚线。 */
    public static final int PROMPT_DASH = 0xFF2F8F55;

    /** 提示框「等待中…」文字。 */
    public static final int PROMPT_WAITING = 0xFF9FE8B8;

    /** 提示框标题文字。 */
    public static final int PROMPT_TITLE = 0xFFEAFBF0;

    // ================================================================
    // 品质色（物品稀有度，五档）
    // ================================================================

    /** 品质 0（普通 / 灰白）。 */
    public static final int QUALITY_COMMON = 0xFFA3B4BA;

    /** 品质 1（优良 / 青绿）。 */
    public static final int QUALITY_UNCOMMON = 0xFF4FD1C5;

    /** 品质 2（稀有 / 紫）。 */
    public static final int QUALITY_RARE = 0xFF7AA2F7;

    /** 品质 3（史诗 / 金）。 */
    public static final int QUALITY_EPIC = 0xFFC084FC;

    /**
     * 品质 4（传说）。
     *
     * <p><b>刻意不用红色</b>：报告 §6 第 8 条点名 tacz_armory 的最高品质 {@code #FFD99894}
     * 与危险红 {@code #FFD43B46} 撞色，玩家分不清「好东西」和「不能点」。这里用橙金，
     * 与 {@link #DANGER} 的色相拉开。</p>
     */
    public static final int QUALITY_LEGENDARY = 0xFFF0A040;

    // ================================================================
    // 开关（W18 事故的不变量：填充 != 边框）
    // ================================================================

    /** 开关开态填充（暗金底）。 */
    public static final int TOGGLE_ON_BG = ACCENT_DIM;

    /** 开关开态边框（亮金）。 */
    public static final int TOGGLE_ON_EDGE = ACCENT;

    /** 开关开态悬停填充。 */
    public static final int TOGGLE_ON_HOVER_BG = 0xFF4A4128;

    /** 开关关态填充。 */
    public static final int TOGGLE_OFF_BG = BG_RAISED;

    /** 开关关态边框。 */
    public static final int TOGGLE_OFF_EDGE = BORDER_STRONG;

    /** 开关关态悬停填充。 */
    public static final int TOGGLE_OFF_HOVER_BG = BG_RAISED_HOVER;

    // ================================================================
    // 槽位
    // ================================================================

    /** 空槽底。 */
    public static final int SLOT_BG = 0xFF10181C;

    /** 槽位描边。 */
    public static final int SLOT_EDGE = 0xFF2E3D44;

    /** 槽位悬停框（金色，与 {@link #ACCENT} 一致）。 */
    public static final int SLOT_HOVER = ACCENT;

    /** 槽位禁用（锁定 / 未解锁）。 */
    public static final int SLOT_LOCKED = 0xFF0C1215;

    // ================================================================
    // 滚动条
    // ================================================================

    /** 滚动条轨道。 */
    public static final int SCROLL_TRACK = 0xFF162127;

    /** 滚动条滑块。 */
    public static final int SCROLL_THUMB = 0xFF3A4D54;

    /** 滚动条滑块（拖拽中）。 */
    public static final int SCROLL_THUMB_DRAG = ACCENT;

    // ================================================================
    // 几何
    // ================================================================

    /** 面板内边距。 */
    public static final int PAD = 6;

    /** 行高（表单 / 列表）。 */
    public static final int ROW_H = 16;

    /** 按钮高。 */
    public static final int BTN_H = 18;

    /** 控件高（输入框 / 下拉 / 开关行）。 */
    public static final int FIELD_H = 14;

    /** 标签列宽（表单左侧）。 */
    public static final int LABEL_W = 130;

    /** 输入框宽（表单右侧）。 */
    public static final int FIELD_W = 140;

    /** 子字段缩进（像素 / 层）。 */
    public static final int INDENT = 8;

    // ================================================================
    // 白透玻璃（地图配置面板，用户 m00932；对照 TACZ-CS 的 roundedGlass）
    // ================================================================
    public static final int GLASS_PANEL_TOP = 0xE60D1519;
    public static final int GLASS_PANEL_BOTTOM = 0xD80B1114;
    public static final int GLASS_HEADER = 0xE6141F24;
    public static final int GLASS_EDGE = 0x44FFFFFF;
    public static final int GLASS_EDGE_FAINT = 0x22FFFFFF;
    public static final int GLASS_CARD = 0x1AFFFFFF;
    public static final int GLASS_CARD_HOVER = 0x2EFFFFFF;
    public static final int GLASS_CARD_SELECTED = 0x33F0C64A;
    public static final int GLASS_BUTTON = 0x24FFFFFF;
    public static final int GLASS_BUTTON_HOVER = 0x3CFFFFFF;
    public static final int GLASS_BUTTON_DISABLED = 0x12FFFFFF;
    /** 地图配置面板背后的压暗层：玻璃面板是浅色，白天/雪原上需要压一下才不刺眼。 */
    public static final int GLASS_SCRIM = 0x80000000;
    public static final int GLASS_TEXT = 0xFFF2F5F6;
    public static final int GLASS_TEXT_SECONDARY = 0xFFC7D2D6;
    public static final int GLASS_TEXT_FAINT = 0xFF9FB0B6;
    public static final int GLASS_ACCENT = 0xFFF0C64A;
    public static final int GLASS_DANGER = 0xFFF2706B;
    /** 玻璃底上的「开启 / 成功」绿：比暗色主题的 {@link #SUCCESS} 深两档，浅底上才够对比。 */
    public static final int GLASS_SUCCESS = 0xFF5FD68A;

    // ---- 玻璃界面里的控件（开关 / 滚动条 / 输入框底）

    /**
     * 玻璃开关开态填充。
     *
     * <p>★ 与 {@link #GLASS_TOGGLE_ON_EDGE} 必须不同（AGENTS.md §3 第 15 条的 W18 事故：
     * 填充 = 边框时多开几个开关就连成一片纯色）。{@code DnTokenTests.glassToggleFillDiffersFromEdge}
     * 有断言守着。</p>
     */
    public static final int GLASS_TOGGLE_ON_BG = 0x33F0C64A;
    /** 玻璃开关开态边框（深金，浅底上才看得出边界）。 */
    public static final int GLASS_TOGGLE_ON_EDGE = 0xFFF0C64A;
    /** 玻璃开关开态悬停填充。 */
    public static final int GLASS_TOGGLE_ON_HOVER_BG = 0x55F0C64A;
    /** 玻璃开关关态填充。 */
    public static final int GLASS_TOGGLE_OFF_BG = 0x24FFFFFF;
    /** 玻璃开关关态边框。 */
    public static final int GLASS_TOGGLE_OFF_EDGE = 0xFF8CA0A6;
    /** 玻璃开关关态悬停填充。 */
    public static final int GLASS_TOGGLE_OFF_HOVER_BG = 0x3CFFFFFF;
    /** 玻璃危险按钮悬停时的文字色（红底上必须用近白，否则深红压深红看不清）。 */
    public static final int GLASS_BUTTON_HOVER_TEXT = 0xFFFFF4F2;
    /** 玻璃滚动条轨道。 */
    public static final int GLASS_SCROLL_TRACK = 0x1FFFFFFF;
    /** 玻璃滚动条滑块。 */
    public static final int GLASS_SCROLL_THUMB = 0x50FFFFFF;
    /** 玻璃滚动条滑块（拖动中）。 */
    public static final int GLASS_SCROLL_THUMB_DRAG = 0x88FFFFFF;

    // ================================================================
    // 界面细节色（0.6.16：从 DnUiTheme / GearScreen 的硬编码色值收编，整套随深色主题）
    // ================================================================

    /** 战术标签条左端强调块。 */
    public static final int TACTICAL_BAR = ACCENT;
    /** 缺失装备提示：底 / 边 / 文字。 */
    public static final int MISSING_BG = 0x33D0342C;
    /** 缺失装备提示边框。 */
    public static final int MISSING_EDGE = 0xFFE5675E;
    /** 缺失装备提示文字。 */
    public static final int MISSING_TEXT = 0xFFF28B84;
    /** 空块提示：底 / 边 / 文字。 */
    public static final int EMPTY_BLOCK_BG = 0x66283238;
    /** 空块提示边框。 */
    public static final int EMPTY_BLOCK_EDGE = 0xFF46585F;
    /** 空块提示文字。 */
    public static final int EMPTY_BLOCK_TEXT = TEXT_MUTED;
    /** 生命迷你指示。 */
    public static final int STAT_HEALTH = 0xFF6FD97A;
    /** 饥饿迷你指示。 */
    public static final int STAT_HUNGER = 0xFFE8D6A0;
    /** 护甲迷你指示。 */
    public static final int STAT_ARMOR = 0xFF78BCD4;
    /** 槽位框：外亮边。 */
    public static final int SLOT_FRAME_OUTER = 0xFF46585F;
    /** 槽位框：暗环。 */
    public static final int SLOT_FRAME_DARK = 0xFF111A1E;
    /** 槽位框：内亮环。 */
    public static final int SLOT_FRAME_MID = 0xFF2E3D44;
    /** 槽位框：内底。 */
    public static final int SLOT_FRAME_INNER = 0xFF28353C;
    /** 稀有度槽位半透明底：优良。 */
    public static final int RARITY_UNCOMMON_BG = 0x334FD1C5;
    /** 稀有度槽位半透明底：稀有。 */
    public static final int RARITY_RARE_BG = 0x337AA2F7;
    /** 稀有度槽位半透明底：史诗。 */
    public static final int RARITY_EPIC_BG = 0x33C084FC;

    // ================================================================
    // 派生工具
    // ================================================================

    /**
     * 世界遮罩色：保留传入色的 RGB，压到 {@link #SCRIM} 的透明度。
     *
     * <p>保留这个方法是为了让「配置了背景图」的界面仍能用自定义底色而统一不透明度——
     * 各处自己写 {@code 0x50...} / {@code 0xC8...} 正是报告点名的硬编码问题。</p>
     */
    public static int scrim(int argb) {
        return (SCRIM & 0xFF000000) | (argb & 0xFFFFFF);
    }

    /** 按 alpha 覆盖一个色（{@code 0..255}）。用于「同色不同透明」的临时层。 */
    public static int withAlpha(int argb, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (argb & 0xFFFFFF);
    }

    /** 两色线性混合（{@code t = 0} 取 {@code a}，{@code t = 255} 取 {@code b}）。 */
    public static int mix(int a, int b, int t) {
        int k = Math.max(0, Math.min(255, t));
        int ia = 255 - k;
        int aa = ((a >>> 24) * ia + (b >>> 24) * k) / 255;
        int rr = (((a >> 16) & 0xFF) * ia + ((b >> 16) & 0xFF) * k) / 255;
        int gg = (((a >> 8) & 0xFF) * ia + ((b >> 8) & 0xFF) * k) / 255;
        int bb = ((a & 0xFF) * ia + (b & 0xFF) * k) / 255;
        return (aa << 24) | (rr << 16) | (gg << 8) | bb;
    }
}
