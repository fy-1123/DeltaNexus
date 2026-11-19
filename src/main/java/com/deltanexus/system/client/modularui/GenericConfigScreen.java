package com.deltanexus.system.client.modularui;

import brachy.modularui.api.drawable.IDrawable;
import brachy.modularui.api.widget.IWidget;
import brachy.modularui.screen.CustomModularScreen;
import brachy.modularui.screen.ModularPanel;
import brachy.modularui.screen.viewport.ModularGuiContext;
import brachy.modularui.value.BoolValue;
import brachy.modularui.value.StringValue;
import brachy.modularui.widgets.ButtonWidget;
import brachy.modularui.widgets.CycleButtonWidget;
import brachy.modularui.widgets.ListWidget;
import brachy.modularui.widgets.TextWidget;
import brachy.modularui.widgets.ToggleButton;
import brachy.modularui.utils.Alignment;
import brachy.modularui.widgets.layout.Flow;
import brachy.modularui.widgets.menu.DropdownWidget;
import brachy.modularui.widgets.textfield.TextFieldWidget;
import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.config.ClientCfgState;
import com.deltanexus.system.client.gui.DnUiTheme;
import com.deltanexus.system.config.schema.CfgField;
import com.deltanexus.system.config.schema.CfgFieldType;
import com.deltanexus.system.config.schema.CfgJsonPath;
import com.deltanexus.system.config.schema.CfgSchema;
import com.deltanexus.system.config.schema.CfgSchemaDiff;
import com.deltanexus.system.config.schema.CfgSchemaJson;
import com.deltanexus.system.config.schema.CfgSchemaProvider;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SCfgArrayPacket;
import com.deltanexus.system.network.packet.C2SCfgEditPacket;
import com.deltanexus.system.network.packet.C2SCfgRequestPacket;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 通用配置编辑器（0.6.0Beta B7）。
 *
 * <p><b>一个界面服务全部 18 个配置页</b>：服务端下发 {@link CfgSchema}（字段树）+ 文件当前内容，
 * 这里把字段树渲染成表单。加配置页 = 加一份 schema，<b>不用再写界面</b>——这是「覆盖 95% 以上配置」
 * 唯一可持续的做法（手写 18 个界面，每个几百行，改一个字段要改两处）。</p>
 *
 * <h2>字段类型 → 控件</h2>
 * <ul>
 *   <li>{@code BOOL} → {@link ToggleButton}（填充≠边框，见 AGENTS §3 第 15 条）</li>
 *   <li>{@code INT} / {@code DOUBLE} → {@link TextFieldWidget}（数字模式 + 范围夹取）</li>
 *   <li>{@code STRING} → {@link TextFieldWidget}；{@code multiline} 给更宽的行与更长的上限</li>
 *   <li>{@code ENUM} → {@link CycleButtonWidget}（点一下循环，选项来自 schema）</li>
 *   <li>{@code OBJECT} → 标题行 + 缩进子字段</li>
 *   <li>{@code LIST} → 每项一行（对象元素展开成子行）+ 行尾「✕」删除 + 组尾「+ 新增」</li>
 *   <li>{@code MAP} → 每个键一行（键名只读显示）+ 「✕」删除 + 「+ 新增键」</li>
 * </ul>
 *
 * <h2>草稿模型</h2>
 * <p>所有编辑都写进 {@link #draft}（{@link JsonObject} 的深拷贝），点「保存」时用
 * {@link CfgSchemaDiff#diff} 算出改动清单再提交。好处：</p>
 * <ul>
 *   <li>取消 / 关界面不落盘，误改不会写进文件；</li>
 *   <li>只提交真正变了的字段，两个管理员同时改不同字段不会互相覆盖；</li>
 *   <li>数组增删可以立即反映在界面上（重新渲染草稿），不用等服务端往返。</li>
 * </ul>
 *
 * <h2>数据流</h2>
 * <p>{@code ClientConfigCommand} 先发 {@link C2SCfgRequestPacket} → 收到
 * {@code S2CCfgSchemaPacket} 写 {@link ClientCfgState} → 2 秒内等到包再打开本界面。
 * 保存发 {@link C2SCfgEditPacket}，服务端无论成败都回新快照，{@code onUpdate} 比对 version 后刷新草稿。</p>
 *
 * <p>本类只在 ModularUI 已安装时被类加载（{@link ModularUIRuntime} 先判 {@code modularUILoaded()}），
 * 未装库不会出现 {@link NoClassDefFoundError}。</p>
 */
public class GenericConfigScreen extends CustomModularScreen {

    /** 面板宽度：够放「标签 130 + 控件 150 + 按钮」。 */
    private static final int PANEL_WIDTH = 400;
    /** 面板高度。 */
    private static final int PANEL_HEIGHT = 280;
    /** 表单滚动区高度。 */
    private static final int LIST_HEIGHT = 214;
    /** 标签列宽。 */
    private static final int LABEL_WIDTH = 130;
    /** 输入框宽 / 高。 */
    private static final int FIELD_WIDTH = 140;
    private static final int FIELD_HEIGHT = 14;
    /** 开关边长。 */
    private static final int TOGGLE_SIZE = 12;
    /** 枚举按钮宽。 */
    private static final int ENUM_WIDTH = 140;
    /** 子字段缩进（像素 / 层）。 */
    private static final int INDENT = 8;
    /** 行高（含 childPadding 后的视觉高度）。 */
    private static final int ROW_HEIGHT = 16;
    /** 单个字符串字段的最大长度。 */
    private static final int MAX_TEXT = 256;
    /** 多行字段的最大长度。 */
    private static final int MAX_MULTILINE = 4096;
    /** 打开本界面的页面 id。 */
    private static final String DEFAULT_PAGE = "raid";

    // ================================================================ 静态草稿
    //
    // buildUI 由 CustomModularScreen 的父构造器调用，那时实例字段还没初始化，
    // 所以草稿与控件引用都必须是静态（与现有四个配置页一致）。

    /** 当前页面 id。 */
    private static String pageId = DEFAULT_PAGE;
    /** 当前文件 id（多文件页面用）。 */
    private static String fileId = "";
    /** 字段树。 */
    private static CfgSchema schema = null;
    /** 编辑中的草稿（服务端值的深拷贝）。 */
    private static JsonObject draft = new JsonObject();
    /** 服务端下发时的原始值（用于算 diff）。 */
    private static JsonObject baseline = new JsonObject();
    /** 多文件页面的可选文件 id。 */
    private static List<String> fileIds = List.of();
    /** 表单容器（重建时清空它）。 */
    private static FormList formList = null;
    /** 状态行文本。 */
    private static String statusText = "";
    /** 上次渲染时的状态版本号（判断要不要重建表单）。 */
    private static int renderedVersion = -1;
    /** 是否正在等待服务端回包。 */
    private static boolean waiting = false;

    public GenericConfigScreen() {
        this(DEFAULT_PAGE, "");
    }

    public GenericConfigScreen(String page, String file) {
        super(DeltaNexus.MODID);
        useTheme(DnModularTheme.THEME_ID);
        pageId = page == null ? DEFAULT_PAGE : page;
        fileId = file == null ? "" : file;
    }

    /**
     * 打开前的重置（由 {@link ModularUIBridge#openGenericConfig} 调用）。
     *
     * <p>必须清草稿：上一页的数据留在静态字段里会让新页面先闪一下旧内容。</p>
     */
    public static void resetDraft() {
        schema = null;
        draft = new JsonObject();
        baseline = new JsonObject();
        fileIds = List.of();
        formList = null;
        statusText = "";
        renderedVersion = -1;
        waiting = true;
    }

    /** 切到另一个文件（多文件页面用），会重新请求。 */
    public static void switchFile(String page, String file) {
        pageId = page == null ? DEFAULT_PAGE : page;
        fileId = file == null ? "" : file;
        resetDraft();
        PacketHandler.sendToServer(new C2SCfgRequestPacket(pageId, fileId));
    }

    /** 请求当前页（切文件或刷新时调）。 */
    public static void request() {
        waiting = true;
        statusText = "";
        PacketHandler.sendToServer(new C2SCfgRequestPacket(pageId, fileId));
    }

    @Override
    public ModularPanel<?> buildUI(ModularGuiContext context) {
        ModularPanel<?> panel = ModularPanel.defaultPanel("dn_cfg_generic", PANEL_WIDTH, PANEL_HEIGHT)
                .padding(8);
        formList = new FormList()
                .widthRel(1f)
                .height(LIST_HEIGHT)
                .crossAxisAlignment(Alignment.CrossAxis.START);
        Flow column = Flow.col()
                .widthRel(1f)
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(headerRow())
                .child(toolbarRow())
                .child(formList)
                .child(new TextWidget<>(() -> Component.literal(statusText))
                        .color(DnUiTheme.TEXT_MUTED)
                        .maxWidth(PANEL_WIDTH - 24));
        rebuildForm();
        return panel.child(column).child(ButtonWidget.panelCloseButton());
    }

    /**
     * 每 tick 检查服务端是否回了新快照。
     *
     * <p>{@code buildUI} 只跑一次，所以「保存成功 → 显示服务端真值」只能靠这里刷新。</p>
     */
    @Override
    public void onUpdate() {
        super.onUpdate();
        if (!ClientCfgState.matches(pageId, fileId)) {
            // 还没收到本页的快照：可能是刚打开、也可能是切了文件
            if (waiting && ClientCfgState.received()) {
                statusText = "§7等待 " + pageId + " 的快照…";
            }
            return;
        }
        // B10：请求时 fileId 可能是空串（= 让服务端挑第一个文件），回包里带的是具体文件名。
        // 这里把服务端挑的那个文件认下来，否则保存 / 切文件 / 数组增删都会带着空 fileId 发出去，
        // 多文件页（raid / bomb）会被 CfgSchemaProvider.resolve 判成「配置文件路径不合法」。
        if (fileId.isEmpty() && !ClientCfgState.fileId().isEmpty()) {
            fileId = ClientCfgState.fileId();
        }
        if (ClientCfgState.version() == renderedVersion) {
            return;
        }
        renderedVersion = ClientCfgState.version();
        waiting = false;
        applySnapshot();
    }

    /** 把 {@link ClientCfgState} 的快照灌进草稿并重建表单。 */
    private static void applySnapshot() {
        schema = CfgSchemaJson.decode(ClientCfgState.schema());
        baseline = ClientCfgState.values().deepCopy();
        draft = ClientCfgState.values().deepCopy();
        fileIds = ClientCfgState.fileIds();
        List<String> errors = ClientCfgState.errors();
        if (!errors.isEmpty()) {
            statusText = "§c" + String.join("；", errors);
        } else {
            statusText = "§7" + (schema == null ? "无字段" : schema.fields().size() + " 组字段")
                    + " · 改完点「保存」";
        }
        rebuildForm();
    }

    // ================================================================ 顶部

    /** 标题行：页面名 + 文件名 + 字段数。 */
    private static IWidget headerRow() {
        return new TextWidget<>(() -> {
            String title = schema == null ? pageId : pageTitle(schema);
            String suffix = fileId.isBlank() ? "" : "  §7[" + fileId + "]";
            return Component.literal("§e" + title + suffix);
        }).color(DnUiTheme.SECTION_TEXT);
    }

    /** 页面标题：优先用 lang 键，缺键回落 id。 */
    private static String pageTitle(CfgSchema s) {
        if (s.titleKey() != null && !s.titleKey().isBlank()) {
            String translated = Component.translatable(s.titleKey()).getString();
            if (!translated.equals(s.titleKey())) {
                return translated;
            }
        }
        return s.id();
    }

    /** 工具栏：文件下拉（多文件）+ 重新加载 + 保存。 */
    private static IWidget toolbarRow() {
        Flow row = Flow.row().coverChildrenHeight().childPadding(4);
        if (CfgSchemaProvider.needsFileChoice(fileIds)) {
            // B10f（用户 m07554）：原来点一下循环到下一个文件——选项一多就找不着，而且
            // 玩家根本不知道这个按钮是干什么的。改成弹出文件选择界面（列表 + 悬停高亮），
            // 与「进编辑器之前先选文件」共用同一块界面。
            row.child(new ButtonWidget<>()
                    .width(110)
                    .height(FIELD_HEIGHT)
                    .child(new TextWidget<>(() -> Component.literal("§b" + (fileId.isBlank() ? "选文件" : fileId))))
                    .onMouseTapped((context, button) -> {
                        com.deltanexus.system.client.gui.CfgFilePickerScreen.open(
                                pageId, fileIds, picked -> switchFile(pageId, picked));
                        return true;
                    }));
        }
        row.child(new ButtonWidget<>()
                .width(60)
                .height(FIELD_HEIGHT)
                .child(new TextWidget<>(() -> Component.literal("§7重新加载")))
                .onMouseTapped((context, button) -> {
                    request();
                    return true;
                }));
        row.child(new ButtonWidget<>()
                .width(60)
                .height(FIELD_HEIGHT)
                .child(new TextWidget<>(() -> Component.literal("§a保存")))
                .onMouseTapped((context, button) -> {
                    save();
                    return true;
                }));
        return row;
    }

    /** 保存：算 diff → 提交。没有改动就不发包。 */
    private static void save() {
        if (schema == null) {
            statusText = "§c还没读到配置，无法保存";
            return;
        }
        List<CfgSchemaProvider.Edit> edits = CfgSchemaDiff.diff(schema.fields(), baseline, draft);
        if (edits.isEmpty()) {
            statusText = "§7没有改动";
            return;
        }
        statusText = "§7正在保存 " + edits.size() + " 项…";
        waiting = true;
        PacketHandler.sendToServer(new C2SCfgEditPacket(pageId, fileId, edits));
    }

    // ================================================================ 表单

    /** 重建整张表单（首次渲染、收到新快照、数组增删后都调）。 */
    private static void rebuildForm() {
        if (formList == null) {
            return;
        }
        while (!formList.getChildren().isEmpty()) {
            formList.remove(0);
        }
        if (schema == null || schema.fields().isEmpty()) {
            formList.child(new TextWidget<>(() -> Component.literal(
                    waiting ? "§7正在读取…" : "§7这个页面没有可编辑字段")).color(DnUiTheme.TEXT_MUTED));
            return;
        }
        List<IWidget> rows = new ArrayList<>();
        for (CfgField field : schema.fields()) {
            appendField(rows, field, 0);
        }
        formList.children(rows);
    }

    /** 递归追加一个字段（含其子字段）。 */
    private static void appendField(List<IWidget> rows, CfgField field, int depth) {
        if (field == null) {
            return;
        }
        switch (field.type()) {
            case OBJECT -> {
                if (field.children().isEmpty()) {
                    rows.add(leafRow(field, depth));
                } else {
                    rows.add(groupHeader(field, depth));
                    // B10e（用户 m07160「编辑器本身是不是有问题」）：对象层递归必须重算路径。
                    // schema 里字典值的子字段是模板路径（points.<id>.box.min_x），进入字典时
                    // appendMap 只把第一层（points.<id>.box）换成了真实键名，再往下的对象层
                    // 如果原样递归，路径就永久停在字面的 <id> 上 —— 读到空、写进去还会在
                    // 文件里凭空长出一个键名叫 <id> 的撤离点。数组分支（appendList）一直是
                    // 重算的，只有这里漏了。
                    for (CfgField child : field.children()) {
                        appendField(rows, CfgJsonPath.descend(child, field.path()), depth + 1);
                    }
                }
            }
            case LIST -> appendList(rows, field, depth);
            case MAP -> appendMap(rows, field, depth);
            default -> rows.add(leafRow(field, depth));
        }
    }

    /**
     * 这个数组是不是「战局的可撤离点列表」（B10e）。
     *
     * <p>用 key + 页 id 判定而不是硬编码路径：{@code raid} 页的 {@code extract_points}
     * 与 {@code spawner_groups} 都是 LIST，只有前者为空会让战局撤不出去。</p>
     */
    private static boolean isRaidExtractPoints(CfgField field) {
        return "raid".equals(pageId)
                && field != null
                && "extract_points".equals(field.key());
    }

    /** 对象分组的标题行（不可编辑，只做视觉分隔）。 */
    private static IWidget groupHeader(CfgField field, int depth) {
        return new TextWidget<>(() -> Component.literal(
                "§6" + label(field)))
                .color(DnUiTheme.SECTION_TEXT)
                .left(depth * INDENT);
    }

    /** 标量字段一行：标签 + 控件。 */
    private static IWidget leafRow(CfgField field, int depth) {
        Flow row = Flow.row().coverChildrenHeight().childPadding(4).left(depth * INDENT);
        row.child(labelWidget(field));
        row.child(leafControl(field));
        return row;
    }

    /** 标签控件（有 hint 时挂 tooltip）。 */
    private static IWidget labelWidget(CfgField field) {
        TextWidget<?> label = new TextWidget<>(() -> labelComponent(field))
                .width(LABEL_WIDTH - 4)
                .color(DnUiTheme.TEXT_MUTED);
        if (field.hasHint()) {
            label.tooltip(t -> t.add(Component.translatable(field.hintKey())));
        }
        return label;
    }

    /**
     * 标签内容：名字 +（文件里没有这个键时）一个「未设置」标记（B10e，用户 m06619
     * 「默认的数据在编辑器是不显示还是没有」）。
     *
     * <p><b>为什么不把默认值填进输入框</b>：填进去就分不清「文件里写的是 box」和
     * 「文件里没写、程序按 box 兜底」——前者是玩家配过的，后者改代码里的默认值就会变。
     * 更糟的是数字字段：缺失的 {@code stay_seconds} 填成 {@code 0} 看起来像「玩家设成 0 秒」，
     * 实际语义是「没配，用 5」。所以这里只标「文件里没有」，值留给玩家自己填，
     * 真正的业务默认值由服务端在保存时补齐（见 {@code CfgSchemaProvider#normalizeExtractPoints}）。</p>
     *
     * <p>只对<b>声明了路径</b>的字段生效；容器标题行（LIST / MAP / OBJECT）不经过这里。</p>
     */
    private static Component labelComponent(CfgField field) {
        Component base = Component.literal(label(field));
        String path = field.path();
        if (path == null || path.isEmpty()) {
            return base;
        }
        if (CfgJsonPath.get(baseline, path) != null) {
            return base;
        }
        return base.copy()
                .append(Component.literal(" "))
                .append(Component.translatable("gui.dn.cfg.unset").withStyle(ChatFormatting.DARK_GRAY));
    }

    /** 字段标签：完整 lang 键 → {@code cfg.field.<字段名>} 通用键 → 原始键名。 */
    private static String label(CfgField field) {
        if (field.hasLabel()) {
            String translated = Component.translatable(field.labelKey()).getString();
            if (!translated.equals(field.labelKey())) {
                return translated;
            }
        }
        // B7：314 个标签键里有 204 个字段名是重复的（x/y/z、enabled、display_name…）。
        // 逐条写完整键既啰嗦又容易漏，所以回退到「按字段名」的通用标签——
        // 新加字段只要名字见过一次就自动有中文名，不用再补 lang。
        String key = field.key() == null ? "?" : field.key();
        if (!key.isEmpty()) {
            String genericKey = "cfg.field." + key;
            String translated = Component.translatable(genericKey).getString();
            if (!translated.equals(genericKey)) {
                return translated;
            }
        }
        return key.isEmpty() ? "（根）" : key;
    }

    /** 标量控件。 */
    private static IWidget leafControl(CfgField field) {
        return switch (field.type()) {
            case BOOL -> new ToggleButton()
                    .size(TOGGLE_SIZE)
                    .background(true, DnModularTheme.toggleBackground(true))
                    .background(false, DnModularTheme.toggleBackground(false))
                    .hoverBackground(true, DnModularTheme.toggleHoverBackground(true))
                    .hoverBackground(false, DnModularTheme.toggleHoverBackground(false))
                    .value(new BoolValue.Dynamic(
                            () -> CfgJsonPath.getBool(draft, field.path(),
                                    CfgJsonPath.getBool(baseline, field.path(), false)),
                            value -> {
                                setValue(field, value ? "true" : "false");
                                statusText = "§7已改：" + label(field) + " = " + value;
                            }));
            case INT, DOUBLE -> numberField(field);
            case ENUM -> enumButton(field);
            case STRING -> field.hasSuggest() ? suggestField(field) : textField(field);
            default -> new TextWidget<>(() -> Component.literal("§7?"))
                    .color(DnUiTheme.TEXT_MUTED);
        };
    }

    /** 数字输入框：只接受数字（含负号小数点），失焦时按 schema 的 min/max 夹取。 */
    private static IWidget numberField(CfgField field) {
        TextFieldWidget widget = new TextFieldWidget()
                .width(FIELD_WIDTH)
                .height(FIELD_HEIGHT)
                .setMaxLength(24)
                .setPattern(java.util.regex.Pattern.compile("-?[0-9]*\\.?[0-9]*"))
                .autoUpdateOnChange(true)
                .value(new StringValue.Dynamic(
                        () -> CfgSchemaDiff.textOf(CfgJsonPath.get(draft, field.path())),
                        text -> {
                            if (text == null || text.isBlank() || text.equals("-") || text.equals(".")) {
                                return;
                            }
                            setValue(field, text);
                            statusText = "§7已改：" + label(field) + " = " + text;
                        }));
        if (field.hasHint()) {
            widget.tooltip(t -> t.add(Component.translatable(field.hintKey())));
        }
        return widget;
    }

    /** 文本输入框（多行字段给更长的上限与更宽的框）。 */
    private static IWidget textField(CfgField field) {
        boolean wide = field.multiline();
        TextFieldWidget widget = new TextFieldWidget()
                .width(wide ? FIELD_WIDTH + 40 : FIELD_WIDTH)
                .height(FIELD_HEIGHT)
                .setMaxLength(wide ? MAX_MULTILINE : MAX_TEXT)
                .autoUpdateOnChange(true)
                .value(new StringValue.Dynamic(
                        () -> CfgSchemaDiff.textOf(CfgJsonPath.get(draft, field.path())),
                        text -> {
                            setValue(field, text == null ? "" : text);
                            statusText = "§7已改：" + label(field);
                        }));
        if (field.hasHint()) {
            widget.tooltip(t -> t.add(Component.translatable(field.hintKey())));
        }
        return widget;
    }

    /**
     * 带候选值的字符串字段 → 下拉框（B11，用户 m12193「像这种可以有确定的内容能不能有补全」）。
     *
     * <p><b>为什么不干脆把 STRING 都换成输入框 + 补全提示</b>：ModularUI 的
     * {@link TextFieldWidget} 没有自动完成（{@code api-index.tsv} 里 {@code suggest} /
     * {@code autocomplet} 零命中），要做就得自己拦键盘事件、算前缀、浮一层控件——比下拉复杂得多，
     * 而且这几个字段的值域本来就是<b>有限集合</b>（维度 id、撤离点 id），下拉才是它们的形状。</p>
     *
     * <p><b>三个必须照做的细节</b>（都来自 ModularUI 源码，见
     * {@code docs/04-控件-插槽文本菜单布局.md} §4.5 与「易错点」第 8/9 条）：</p>
     * <ol>
     *   <li>{@code DropdownWidget.onInit} 第一句就是 {@code this.value.getValue()}，
     *       <b>源码没有空值保护</b>——必须先 {@code value(...)} 再让它初始化，否则空指针；</li>
     *   <li>选项是<b>构建时的快照</b>，菜单建好后再加选项不会反映（这里每行都是新建控件，
     *       不存在这个问题，但改代码时要知道）；</li>
     *   <li>{@code panelName} 在同级里必须唯一，否则两个下拉会抢同一个弹出面板
     *       （「点 A 弹出 B 的列表」）——所以用字段路径做名字。</li>
     * </ol>
     *
     * <p>当前值不在候选里时（手改过配置 / 候选是按现存对象算的而那个对象已被删），
     * 按钮上仍显示原值、不擅自改成候选的第一项——静默改值比显示一个「不认识的值」危险得多。</p>
     */
    private static IWidget suggestField(CfgField field) {
        List<String> options = field.suggest();
        // panelName 用路径保证唯一：同一页里可能有多个带候选的字段（dimension + extract_points）。
        String panelName = "cfg_suggest_" + (field.path().isEmpty() ? field.key() : field.path())
                .replace('.', '_').replace('[', '_').replace(']', '_').replace('<', '_')
                .replace('>', '_').replace('*', '_');
        DropdownWidget<String, ?> dropdown = new DropdownWidget<>(panelName, String.class)
                .width(FIELD_WIDTH)
                .height(FIELD_HEIGHT)
                // 顺序不能反：value(...) 必须在控件初始化之前
                .value(new StringValue.Dynamic(
                        () -> CfgSchemaDiff.textOf(CfgJsonPath.get(draft, field.path())),
                        text -> {
                            setValue(field, text == null ? "" : text);
                            statusText = "§7已改：" + label(field) + " = " + text;
                        }))
                .options(options)
                .maxVerticalMenuSize(120)
                .optionToWidget((option, forSelectedDisplay) -> new TextWidget<>(
                        () -> Component.literal("§b" + option)));
        if (field.hasHint()) {
            dropdown.tooltip(t -> t.add(Component.translatable(field.hintKey())));
        }
        return dropdown;
    }

    /** 枚举按钮：点一下循环到下一个选项。 */
    private static IWidget enumButton(CfgField field) {
        List<String> options = field.options();
        ButtonWidget<?> cycle = new ButtonWidget<>()
                .width(ENUM_WIDTH)
                .height(FIELD_HEIGHT)
                .child(new TextWidget<>(() -> Component.literal(
                        "§b" + enumLabel(field))))
                .onMouseTapped((context, mouseButton) -> {
                    if (options.isEmpty()) {
                        return true;
                    }
                    String current = CfgSchemaDiff.textOf(CfgJsonPath.get(draft, field.path()));
                    int index = options.indexOf(current);
                    if (index < 0 && !current.isEmpty()) {
                        // 文件里是个 schema 不认识的枚举值（手改过 / 旧版本残留）。
                        // 直接跳到 options[0] 会把它悄悄改掉，所以先把话说清楚。
                        statusText = "§e当前值 " + current + " 不在可选项里，点一下会改成 "
                                + options.get(0);
                    }
                    String next = options.get((index + 1) % options.size());
                    setValue(field, next);
                    if (index >= 0 || current.isEmpty()) {
                        statusText = "§7已改：" + label(field) + " = " + next;
                    }
                    // 枚举值可能决定别的字段是否可见（目前 schema 没有条件字段，先只刷新本行文本）
                    return true;
                });
        if (field.hasHint()) {
            cycle.tooltip(t -> t.add(Component.translatable(field.hintKey())));
        }
        return cycle;
    }

    /** 枚举当前值的显示名：`cfg.enum.<值>` 有翻译就用，否则原样。 */
    private static String enumLabel(CfgField field) {
        String current = CfgSchemaDiff.textOf(CfgJsonPath.get(draft, field.path()));
        if (current.isEmpty()) {
            return "（空）";
        }
        String key = "cfg.enum." + current;
        String translated = Component.translatable(key).getString();
        return translated.equals(key) ? current : translated;
    }

    // ================================================================ 数组 / 字典

    /** 数组字段：每个元素一组行 + 行尾删除 + 组尾新增。 */
    private static void appendList(List<IWidget> rows, CfgField field, int depth) {
        int count = CfgJsonPath.arraySize(draft, field.path());
        rows.add(listHeader(field, depth, count));
        if (count == 0) {
            // 撤离点为空不是「还没配」这种中性状态：ExtractService.tick 里
            // `if (pointRefs.isEmpty()) continue;` 会让这个战局一个点都不追踪，
            // 玩家进局后无论站哪儿都撤不出去。必须把后果写出来。
            String key = isRaidExtractPoints(field)
                    ? "gui.dn.cfg.empty.extract_points"
                    : "gui.dn.cfg.empty.list";
            rows.add(emptyHint(Component.translatable(key).getString(), depth));
        }
        CfgField element = field.element();
        for (int i = 0; i < count; i++) {
            final int index = i;
            if (element != null && element.type() == CfgFieldType.OBJECT
                    && !element.children().isEmpty()) {
                rows.add(elementHeader(field, element, depth, index, count));
                for (CfgField child : element.children()) {
                    CfgField at = rebased(child, field.path() + "[" + index + "]");
                    appendField(rows, at, depth + 2);
                }
            } else if (element != null) {
                rows.add(elementLeafRow(field, rebased(element, field.path() + "[" + index + "]"),
                        depth, index, count));
            }
        }
        rows.add(addButton(field, depth));
    }

    /** 数组标题行：名称 + 元素个数。 */
    private static IWidget listHeader(CfgField field, int depth, int count) {
        return new TextWidget<>(() -> Component.literal(
                "§6" + label(field) + "  §7(" + CfgJsonPath.arraySize(draft, field.path()) + " 项)"))
                .color(DnUiTheme.SECTION_TEXT)
                .left(depth * INDENT);
    }

    /**
     * 空集合的说明行（B10e，用户 m07170「你健壮一下它」）。
     *
     * <p>空数组 / 空字典原来只画一个标题 + 「+ 新增一项」，和「读取失败」「这里本来就没配」
     * 长得一模一样——玩家分不清是自己没配还是编辑器没读到。给一句明确的话，
     * 顺便说清后果（比如撤离点为空 = 撤不出去）。</p>
     */
    private static IWidget emptyHint(String text, int depth) {
        return new TextWidget<>(() -> Component.literal("§8" + text))
                .color(DnUiTheme.TEXT_MUTED)
                .left((depth + 1) * INDENT);
    }

    /** 对象元素的小标题 + 删除按钮。 */
    private static IWidget elementHeader(CfgField field, CfgField element, int depth, int index,
                                         int count) {
        Flow row = Flow.row().coverChildrenHeight().childPadding(4).left((depth + 1) * INDENT);
        row.child(new TextWidget<>(() -> Component.literal("§7#" + (index + 1)))
                .width(24)
                .color(DnUiTheme.TEXT_MUTED));
        row.child(removeButton(field, index));
        return row;
    }

    /** 标量元素一行：`#n` + 输入框 + 删除。 */
    private static IWidget elementLeafRow(CfgField container, CfgField element, int depth, int index,
                                          int count) {
        Flow row = Flow.row().coverChildrenHeight().childPadding(4).left((depth + 1) * INDENT);
        row.child(new TextWidget<>(() -> Component.literal("§7#" + (index + 1)))
                .width(24)
                .color(DnUiTheme.TEXT_MUTED));
        row.child(leafControl(element));
        row.child(removeButton(container, index));
        return row;
    }

    /** 删除按钮：删掉数组的第 index 项。 */
    private static IWidget removeButton(CfgField container, int index) {
        return new ButtonWidget<>()
                .width(14)
                .height(FIELD_HEIGHT)
                .child(new TextWidget<>(() -> Component.literal("§c✕")))
                .onMouseTapped((context, button) -> {
                    PacketHandler.sendToServer(new C2SCfgArrayPacket(
                            pageId, fileId, container.path(), index, ""));
                    statusText = "§7正在删除第 " + (index + 1) + " 项…";
                    waiting = true;
                    return true;
                });
    }

    /** 新增按钮：往数组末尾追加一项。 */
    private static IWidget addButton(CfgField field, int depth) {
        return new ButtonWidget<>()
                .width(72)
                .height(FIELD_HEIGHT)
                .left((depth + 1) * INDENT)
                .child(new TextWidget<>(() -> Component.literal("§a+ 新增一项")))
                .onMouseTapped((context, button) -> {
                    PacketHandler.sendToServer(new C2SCfgArrayPacket(
                            pageId, fileId, field.path(), -1, ""));
                    statusText = "§7正在新增…";
                    waiting = true;
                    return true;
                });
    }

    /** 字典字段：每个键一行（键名只读）+ 删除 + 新增键。 */
    private static void appendMap(List<IWidget> rows, CfgField field, int depth) {
        List<String> keys = CfgJsonPath.mapKeys(draft, field.path());
        rows.add(new TextWidget<>(() -> Component.literal(
                "§6" + label(field) + "  §7(" + CfgJsonPath.mapKeys(draft, field.path()).size() + " 项)"))
                .color(DnUiTheme.SECTION_TEXT)
                .left(depth * INDENT));
        CfgField value = field.element();
        if (keys.isEmpty()) {
            rows.add(emptyHint(Component.translatable("gui.dn.cfg.empty.map").getString(), depth));
        }
        for (String key : keys) {
            String childPath = field.path().isEmpty() ? key : field.path() + "." + key;
            if (value == null) {
                continue;
            }
            if (value.type() == CfgFieldType.OBJECT && !value.children().isEmpty()) {
                Flow row = Flow.row().coverChildrenHeight().childPadding(4).left((depth + 1) * INDENT);
                row.child(new TextWidget<>(() -> Component.literal("§b" + key))
                        .width(LABEL_WIDTH - 4)
                        .color(DnUiTheme.TEXT_MUTED));
                row.child(mapRemoveButton(field, key));
                rows.add(row);
                for (CfgField child : value.children()) {
                    appendField(rows, rebased(child, childPath), depth + 2);
                }
            } else if (value.type() == CfgFieldType.LIST || value.type() == CfgFieldType.MAP) {
                // 字典的值本身是数组/字典（如 team_extract_points 的值是撤离点 id 数组）：
                // 键名行带删除按钮，值交给 appendField 递归展开。
                Flow row = Flow.row().coverChildrenHeight().childPadding(4).left((depth + 1) * INDENT);
                row.child(new TextWidget<>(() -> Component.literal("§b" + key))
                        .width(LABEL_WIDTH - 4)
                        .color(DnUiTheme.TEXT_MUTED));
                row.child(mapRemoveButton(field, key));
                rows.add(row);
                appendField(rows, rebased(value, childPath), depth + 2);
            } else {
                Flow row = Flow.row().coverChildrenHeight().childPadding(4).left((depth + 1) * INDENT);
                row.child(new TextWidget<>(() -> Component.literal("§b" + key))
                        .width(LABEL_WIDTH - 4)
                        .color(DnUiTheme.TEXT_MUTED));
                row.child(leafControl(rebased(value, childPath)));
                row.child(mapRemoveButton(field, key));
                rows.add(row);
            }
        }
        rows.add(new ButtonWidget<>()
                .width(72)
                .height(FIELD_HEIGHT)
                .left((depth + 1) * INDENT)
                .child(new TextWidget<>(() -> Component.literal("§a+ 新增键")))
                .onMouseTapped((context, button) -> {
                    // 键名由玩家在聊天里输？不——这里直接生成一个占位键，玩家改不了键名时至少能加
                    String placeholder = nextPlaceholderKey(field);
                    PacketHandler.sendToServer(new C2SCfgArrayPacket(
                            pageId, fileId, field.path(), -1, placeholder));
                    statusText = "§7正在新增键 " + placeholder + "…";
                    waiting = true;
                    return true;
                }));
    }

    /** 字典删除按钮。 */
    private static IWidget mapRemoveButton(CfgField field, String key) {
        return new ButtonWidget<>()
                .width(14)
                .height(FIELD_HEIGHT)
                .child(new TextWidget<>(() -> Component.literal("§c✕")))
                .onMouseTapped((context, button) -> {
                    PacketHandler.sendToServer(new C2SCfgArrayPacket(
                            pageId, fileId, field.path(), -1, key));
                    statusText = "§7正在删除键 " + key + "…";
                    waiting = true;
                    return true;
                });
    }

    /** 生成一个当前字典里不存在的占位键（`new_key` / `new_key_2` / …）。 */
    private static String nextPlaceholderKey(CfgField field) {
        List<String> keys = CfgJsonPath.mapKeys(draft, field.path());
        String base = "new_key";
        if (!keys.contains(base)) {
            return base;
        }
        for (int i = 2; i < 1000; i++) {
            String candidate = base + "_" + i;
            if (!keys.contains(candidate)) {
                return candidate;
            }
        }
        return base + "_" + System.currentTimeMillis();
    }

    // ================================================================ 工具

    /**
     * 把值写进草稿。
     *
     * <p>统一走 {@link CfgJsonPath#valueOf} + {@code clamp}：界面上输错类型（比如在整数框里输了
     * {@code 1.5}）会被夹到合法值，而不是把一个坏值提交给服务端。</p>
     */
    private static void setValue(CfgField field, String text) {
        var value = CfgJsonPath.valueOf(field.type(), text);
        value = CfgJsonPath.clamp(field, value);
        CfgJsonPath.set(draft, field.path(), value);
    }

    /**
     * 把子字段的相对路径重挂到新的父路径下（数组元素 / 字典值用）。
     *
     * <p>规则见 {@link CfgJsonPath#rebasePath(String, String)}——抽到那边是为了能被
     * GameTest 直接断言（界面类带 {@code brachy.*} 依赖，专用服务端跑不了）。</p>
     */
    private static CfgField rebased(CfgField child, String parent) {
        String path = CfgJsonPath.rebasePath(child.path(), parent);
        // 用 withPath 而不是十参构造器：候选值（suggest）挂在字段上，重建时丢掉会让
        // 「数组第 0 项有下拉、第 1 项变回输入框」。
        return child.withPath(path);
    }

    /** 表单容器（钉死两个类型参数，便于在静态方法里原地增删行）。 */
    private static class FormList extends ListWidget<IWidget, FormList> {
    }
}
