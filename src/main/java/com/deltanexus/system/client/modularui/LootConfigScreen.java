package com.deltanexus.system.client.modularui;

import brachy.modularui.api.IPanelHandler;
import brachy.modularui.api.drawable.IDrawable;
import brachy.modularui.api.drawable.Text;
import brachy.modularui.api.widget.IWidget;
import brachy.modularui.screen.CustomModularScreen;
import brachy.modularui.screen.ModularPanel;
import brachy.modularui.screen.viewport.ModularGuiContext;
import brachy.modularui.utils.Alignment;
import brachy.modularui.value.BoolValue;
import brachy.modularui.value.StringValue;
import brachy.modularui.widgets.ButtonWidget;
import brachy.modularui.widgets.Dialog;
import brachy.modularui.widgets.ListWidget;
import brachy.modularui.widgets.PageButton;
import brachy.modularui.widgets.PagedWidget;
import brachy.modularui.widgets.TextWidget;
import brachy.modularui.widgets.ToggleButton;
import brachy.modularui.widgets.layout.Flow;
import brachy.modularui.widgets.menu.DropdownWidget;
import brachy.modularui.widgets.textfield.BaseTextFieldWidget;
import brachy.modularui.widgets.textfield.TextFieldWidget;
import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.gui.DnUiTheme;
import com.deltanexus.system.client.loot.ClientLootConfigState;
import com.deltanexus.system.loot.LootCollection;
import com.deltanexus.system.loot.LootEntry;
import com.deltanexus.system.loot.LootNode;
import com.deltanexus.system.loot.LootTable;
import com.deltanexus.system.loot.LootTreeEdit;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SLootConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SLootTableDetailRequestPacket;
import com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket;
import com.deltanexus.system.network.packet.C2SSetLootTableLootListPacket;
import com.deltanexus.system.network.packet.S2CLootTablesPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * 「战利品表配置」游戏内页面（0.6.0Beta / W19，用户 m03567 二次重做）。
 *
 * <p>由 {@code /dn config loot} 打开（{@code ClientConfigCommand} → {@link ModularUIRuntime} →
 * {@link ModularUIBridge}）。本页有两页签：</p>
 * <ul>
 *   <li><b>表级字段</b>：{@code display_name}（容器标题）、{@code reset_seconds}（搜空冷却秒数，上限
 *       {@link LootTable#MAX_RESET_SECONDS}）、{@code global}（全服共享）；</li>
 *   <li><b>掉落条目</b>：整棵 {@code loot_list} 的树状浏览 + 选中行编辑 / 新增 / 删除。</li>
 * </ul>
 *
 * <p><b>数据流</b>：客户端没有 {@code tables.json}（配置权威在服务端），所以全部是「请求 → 收包 → 再渲染」：</p>
 * <ol>
 *   <li>表清单：{@link C2SLootConfigRequestPacket} 上发 → {@code S2CLootTablesPacket} →
 *       {@link ClientLootConfigState#rows()}；</li>
 *   <li>条目树：{@link C2SLootTableDetailRequestPacket} 上发 → {@code S2CLootTableDetailPacket} →
 *       {@link ClientLootConfigState#detail(String)}，本页用 {@link LootTreeEdit#parse(String)} 解析成
 *       {@code List<LootNode>} 草稿；</li>
 *   <li>写回：表级字段发 {@link C2SSetLootTableFieldsPacket}，条目树整棵发
 *       {@link C2SSetLootTableLootListPacket}；服务端校验 OP2 后写 {@code tables.json} 并回读校验。</li>
 * </ol>
 *
 * <p><b>为什么条目编辑是「整棵写回」而不是逐条增删改</b>：条目的父节点会随增删变化，逐条协议要维护
 * 「旧路径 → 新路径」映射；整棵写回只表达「这张表现在长这样」，与服务端
 * {@link LootCollection#parseChild} 的输入形状一致，校验点也只有一个。界面侧的所有树变换都走
 * {@link LootTreeEdit}（replace / remove / addChild），它同时也是 GameTest 的断言对象。</p>
 *
 * <p><b>为什么状态全是 static</b>：{@link #buildUI(ModularGuiContext)} 由 {@code CustomModularScreen}
 * 的父构造器调用，实例字段此时还没初始化，所以草稿只能放静态字段；每次打开前由
 * {@link #resetDraft(String)} 重置（调用点 {@link ModularUIBridge#openLootConfig(String)}）。</p>
 *
 * <p><b>条目树为什么在 {@link #onUpdate()} 里落地</b>：{@code buildUI} 只跑一次，等不到服务端回包；
 * 每个 client tick 检查一次「当前表的条目树是否已到、是否还没解析过」，到了才重建行。这与
 * {@code ClientConfigCommand.tick()} 的「先请求后开界面」是同一套思路，只是粒度从「打开」细化到「换表」。</p>
 *
 * <p>本类只在 ModularUI 已安装时被类加载（{@link ModularUIRuntime#openLootConfig(String)} 先判
 * {@code modularUILoaded()}），因此未装库不会出现 {@link NoClassDefFoundError}。</p>
 */
public class LootConfigScreen extends CustomModularScreen {

    /** 面板宽度：够放「标签 + 170px 输入框 + 按钮」。 */
    private static final int PANEL_WIDTH = 400;

    /** 面板高度：标题 / 提示 / 选表 / 页签 / 内容 150 / 状态，按实测行高收紧，不留大片空白。 */
    private static final int PANEL_HEIGHT = 248;

    /** 输入框与下拉的宽度。 */
    private static final int FIELD_WIDTH = 170;

    /** 输入框高度。 */
    private static final int FIELD_HEIGHT = 16;

    /** 开关边长（比旧版 12px 放大，避免「小灰块」看不清）。 */
    private static final int TOGGLE_SIZE = 14;

    /** 下拉菜单最大高度（表很多时滚动，别撑爆屏幕）。 */
    private static final int DROPDOWN_MAX_HEIGHT = 120;

    /** 页签按钮宽高。 */
    private static final int TAB_WIDTH = 96;

    /** 页签内容区高度（两页共用，保证切页时面板不跳）。 */
    private static final int PAGE_HEIGHT = 150;

    /** 条目列表高度。 */
    private static final int LIST_HEIGHT = 118;

    /** 条目行高度。 */
    private static final int ROW_HEIGHT = 14;

    /** 每层缩进的像素数（条目树按层级缩进，用空 DrawableWidget 当占位）。 */
    private static final int INDENT_STEP = 8;

    /** 当前选中的表 id（空串 = 没有表可选）。 */
    private static String selectedTable = "";

    /** 草稿：容器标题（空串 = 未配置）。 */
    private static String draftDisplayName = "";

    /** 草稿：冷却秒数。 */
    private static long draftResetSeconds = 0L;

    /** 草稿：是否全服共享。 */
    private static boolean draftGlobal = false;

    /** 草稿：整棵条目树（服务端下发后解析，本地增删改都在这份上做）。 */
    private static List<LootNode> draftRoots = List.of();

    /** 已经解析过的条目树属于哪张表（防止每 tick 重复解析；换表时清空）。 */
    private static String detailLoadedFor = "";

    /** 条目页当前选中的节点路径（空列表 = 未选中）。 */
    private static List<Integer> selectedPath = List.of();

    /** 底部状态行文字（保存回执 / 错误提示）。 */
    private static String statusText = "";

    /** 条目页的列表控件引用（换表或改动后需要原地重建行）。 */
    private static EntryList entryList = null;

    /** 二级编辑面板的 handler（同一个实例复用，靠 {@code deleteCachedPanel()} 强制重建内容）。 */
    private static IPanelHandler editHandler = null;

    /** 二级面板要编辑的节点路径（每次打开前写）。 */
    private static List<Integer> editingPath = List.of();

    public LootConfigScreen() {
        super(DeltaNexus.MODID);
        useTheme(DnModularTheme.THEME_ID);
    }

    /**
     * 重置草稿（每次打开界面前调用）。
     *
     * <p>{@code preferredTableId} 非空且清单里有这张表时优先选中它（绑定器物品潜行右键带过来的表 id），
     * 否则退回清单第一行；清单为空时草稿全空，界面显示「没有可配置的表」而不是崩掉。</p>
     *
     * <p>选中的表非空时会立刻上发条目树请求——界面构造时拿不到回包，由 {@link #onUpdate()} 收尾。</p>
     *
     * @param preferredTableId 优先选中的表 id（空串 = 取第一张）
     */
    public static void resetDraft(String preferredTableId) {
        statusText = "";
        draftRoots = List.of();
        detailLoadedFor = "";
        selectedPath = List.of();
        entryList = null;
        editHandler = null;
        List<S2CLootTablesPacket.Row> rows = ClientLootConfigState.rows();
        if (rows.isEmpty()) {
            selectedTable = "";
            draftDisplayName = "";
            draftResetSeconds = 0L;
            draftGlobal = false;
            return;
        }
        String wanted = preferredTableId == null ? "" : preferredTableId.trim();
        if (!wanted.isEmpty()) {
            S2CLootTablesPacket.Row row = ClientLootConfigState.find(wanted);
            if (row != null) {
                applyRow(row);
                requestDetail();
                return;
            }
        }
        applyRow(rows.get(0));
        requestDetail();
    }

    /** @return 同上，取清单第一张表 */
    public static void resetDraft() {
        resetDraft("");
    }

    /** 把一行服务端摘要灌进草稿（切表时也用）。 */
    private static void applyRow(S2CLootTablesPacket.Row row) {
        selectedTable = row.tableId();
        draftDisplayName = row.displayName();
        draftResetSeconds = row.resetSeconds();
        draftGlobal = row.global();
    }

    /** 请求当前表的条目树（服务端回包后由 {@link #onUpdate()} 解析）。 */
    private static void requestDetail() {
        if (selectedTable.isEmpty()) {
            return;
        }
        PacketHandler.sendToServer(new C2SLootTableDetailRequestPacket(selectedTable));
    }

    /** 切换表：换草稿、丢旧条目树、重新请求。 */
    private static void selectTable(String tableId) {
        if (tableId == null || tableId.equals(selectedTable)) {
            return;
        }
        S2CLootTablesPacket.Row row = ClientLootConfigState.find(tableId);
        if (row == null) {
            return;
        }
        applyRow(row);
        draftRoots = List.of();
        detailLoadedFor = "";
        selectedPath = List.of();
        statusText = "";
        rebuildEntryRows();
        requestDetail();
    }

    /**
     * 每个 client tick 收一次条目树。
     *
     * <p>只做一件事：当前表的条目树到了、且还没解析过，就解析成草稿并重建行。换表时
     * {@code detailLoadedFor} 被清空，所以同一张表重新请求后会再解析一次（服务端改了内容也能刷到）。</p>
     */
    @Override
    public void onUpdate() {
        super.onUpdate();
        if (selectedTable.isEmpty() || detailLoadedFor.equals(selectedTable)) {
            return;
        }
        if (!ClientLootConfigState.hasDetail(selectedTable)) {
            return;
        }
        draftRoots = LootTreeEdit.parse(ClientLootConfigState.detail(selectedTable));
        detailLoadedFor = selectedTable;
        selectedPath = List.of();
        rebuildEntryRows();
    }

    @Override
    public ModularPanel<?> buildUI(ModularGuiContext context) {
        ModularPanel<?> panel = ModularPanel.defaultPanel("dn_loot_config", PANEL_WIDTH, PANEL_HEIGHT).padding(8);
        // 二级编辑面板必须先拿到主面板实例才能登记（IPanelHandler.simple 的第一个参数是父面板）。
        editHandler = IPanelHandler.simple(panel, (parentPanel, player) -> buildEntryDialog(parentPanel), true);
        PagedWidget.Controller tabs = new PagedWidget.Controller();
        Flow column = Flow.col()
                .widthRel(1f)
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(headerRow())
                .child(hintText())
                .child(tableRow())
                .child(tabRow(tabs))
                .child(new PagedWidget<>()
                        .widthRel(1f)
                        .height(PAGE_HEIGHT)
                        .controller(tabs)
                        .addPage(fieldsPage())
                        .addPage(entriesPage()))
                .child(new TextWidget<>(() -> Component.literal(statusText))
                        .color(DnUiTheme.TEXT_MUTED)
                        .maxWidth(PANEL_WIDTH - 24));
        return panel.child(column).child(ButtonWidget.panelCloseButton());
    }

    /** 标题行（右上角关闭按钮由 {@link ButtonWidget#panelCloseButton()} 绝对定位挂在面板上）。 */
    private static TextWidget<?> headerRow() {
        return new TextWidget<>(Component.translatable("msg.dn.config.loot.title")
                .withStyle(ChatFormatting.BOLD))
                .color(DnUiTheme.SECTION_TEXT);
    }

    /** 顶部提示（一句话，不再占两行）。 */
    private static TextWidget<?> hintText() {
        return new TextWidget<>(Component.translatable("msg.dn.config.loot.hint"))
                .color(DnUiTheme.TEXT_MUTED)
                .maxWidth(PANEL_WIDTH - 24);
    }

    /**
     * 选表行：标签 + 下拉 + 刷新。
     *
     * <p>下拉的选项来自 {@link ClientLootConfigState}，没收到清单时只有一个空项——此时点保存会被服务端拒
     * （表 id 不存在），界面也会在状态行提示。</p>
     */
    private static Flow tableRow() {
        List<String> options = new ArrayList<>();
        for (S2CLootTablesPacket.Row row : ClientLootConfigState.rows()) {
            options.add(row.tableId());
        }
        if (options.isEmpty()) {
            options.add("");
        }
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(label("msg.dn.config.loot.table"))
                .child(new TableDropdown()
                        .width(FIELD_WIDTH)
                        .height(FIELD_HEIGHT)
                        .maxVerticalMenuSize(DROPDOWN_MAX_HEIGHT)
                        .options(options)
                        .value(new StringValue.Dynamic(() -> selectedTable, LootConfigScreen::selectTable)))
                .child(new ButtonWidget<>()
                        .width(44)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.loot.refresh"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            statusText = Component.translatable("msg.dn.config.loot.refreshing").getString();
                            PacketHandler.sendToServer(new C2SLootConfigRequestPacket());
                            detailLoadedFor = "";
                            requestDetail();
                            return true;
                        }));
    }

    /**
     * 页签行：两枚 {@link PageButton}。
     *
     * <p>外观<b>不能</b>交给 {@code toggleButton} 主题：库的 {@code PageButton} 把「当前页」映射到常规态、
     * 把「非当前页」映射到 {@code SELECTED_BACKGROUND}，而我们的主题常规态是「关」、selected 才是「开」，
     * 画出来正好反了（用户 m11649）。所以这里用 {@link PageButton#background(boolean, IDrawable...)}
     * 显式给两套外观，见 {@link DnModularTheme#tabBackground(boolean)}。</p>
     */
    private static Flow tabRow(PagedWidget.Controller controller) {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(2)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(tabButton(0, controller, "msg.dn.config.loot.tab.fields"))
                .child(tabButton(1, controller, "msg.dn.config.loot.tab.entries"));
    }

    /** 单枚页签：当前 / 非当前两套背景各设一次（{@code active=true} 走 {@code getBackground()}，false 走 inactiveTexture）。 */
    private static PageButton tabButton(int index, PagedWidget.Controller controller, String labelKey) {
        return new PageButton(index, controller)
                .width(TAB_WIDTH)
                .height(FIELD_HEIGHT)
                .background(true, DnModularTheme.tabBackground(true))
                .background(false, DnModularTheme.tabBackground(false))
                .overlay(Text.lang(labelKey));
    }

    /** 第一页：表级字段 + 保存。 */
    private static IWidget fieldsPage() {
        return Flow.col()
                .sizeRel(1f, 1f)
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(fieldRow("msg.dn.config.loot.display_name", displayNameField()))
                .child(fieldRow("msg.dn.config.loot.reset_seconds", resetSecondsField()))
                .child(globalRow())
                .child(entryCountRow())
                .child(new ButtonWidget<>()
                        .width(80)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.loot.save"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            save();
                            return true;
                        }));
    }

    /**
     * 第二页：条目树列表 + 工具栏。
     *
     * <p>列表行是 {@link ButtonWidget}（{@code IDrawable.EMPTY} 背景，只保留悬停高亮），点一下选中该节点；
     * 工具栏三个按钮作用于选中节点：新增集合 / 新增条目 / 删除。</p>
     */
    private static IWidget entriesPage() {
        entryList = new EntryList()
                .widthRel(1f)
                .height(LIST_HEIGHT)
                .crossAxisAlignment(Alignment.CrossAxis.START);
        rebuildEntryRows();
        return Flow.col()
                .sizeRel(1f, 1f)
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(new TextWidget<>(Component.translatable("msg.dn.config.loot.select_hint"))
                        .color(DnUiTheme.TEXT_MUTED)
                        .maxWidth(PANEL_WIDTH - 24))
                .child(entryList)
                .child(toolbarRow());
    }

    /** 条目页工具栏。 */
    private static Flow toolbarRow() {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(new ButtonWidget<>()
                        .width(72)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.loot.add_collection"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            addNode(true);
                            return true;
                        }))
                .child(new ButtonWidget<>()
                        .width(72)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.loot.add_entry"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            addNode(false);
                            return true;
                        }))
                .child(new ButtonWidget<>()
                        .width(72)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.loot.remove_selected"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            removeSelected();
                            return true;
                        }))
                .child(new ButtonWidget<>()
                        .width(80)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.loot.save_entries"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            saveEntries();
                            return true;
                        }));
    }

    /**
     * 原地重建条目行（换表、增删改、选中变化后都调它）。
     *
     * <p>列表控件可能还没建（界面未构造完）或已经随界面销毁，所以先判空。</p>
     */
    private static void rebuildEntryRows() {
        if (entryList == null) {
            return;
        }
        while (!entryList.getChildren().isEmpty()) {
            entryList.remove(0);
        }
        if (draftRoots.isEmpty()) {
            entryList.child(new TextWidget<>(() -> Component.translatable(
                            detailLoadedFor.isEmpty() ? "msg.dn.config.loot.entries.loading"
                                    : "msg.dn.config.loot.entries.empty"))
                    .color(DnUiTheme.TEXT_MUTED));
            return;
        }
        List<IWidget> rows = new ArrayList<>();
        for (LootTreeEdit.FlatNode flat : LootTreeEdit.flatten(draftRoots)) {
            rows.add(entryRow(flat));
        }
        entryList.children(rows);
    }

    /** 一行条目：缩进 + 摘要文本，点击选中。 */
    private static IWidget entryRow(LootTreeEdit.FlatNode flat) {
        boolean selected = flat.path().equals(selectedPath);
        Flow content = Flow.row()
                .widthRel(1f)
                .height(ROW_HEIGHT)
                .childPadding(2)
                .crossAxisAlignment(Alignment.CrossAxis.START);
        if (flat.depth() > 0) {
            content.child(new IDrawable.DrawableWidget(IDrawable.EMPTY)
                    .width(flat.depth() * INDENT_STEP)
                    .height(ROW_HEIGHT));
        }
        content.child(new TextWidget<>(Component.literal(summaryOf(flat.node())))
                .color(selected ? DnUiTheme.SECTION_TEXT : DnUiTheme.TEXT_PRIMARY)
                .maxWidth(PANEL_WIDTH - 40 - flat.depth() * INDENT_STEP));
        ButtonWidget<?> row = new ButtonWidget<>()
                .widthRel(1f)
                .height(ROW_HEIGHT)
                .background(IDrawable.EMPTY)
                .hoverBackground(DnModularTheme.rowHover())
                .child(content)
                .onMousePressed((context, button) -> {
                    if (button != 0) {
                        return false;
                    }
                    selectedPath = flat.path();
                    rebuildEntryRows();
                    openEditor(flat.path());
                    return true;
                });
        if (selected) {
            row.background(DnModularTheme.rowHover());
        }
        return row;
    }

    /** 节点摘要：{@code [类型] 主体 · 概率}，集合额外带子项数量。 */
    private static String summaryOf(LootNode node) {
        if (node instanceof LootCollection collection) {
            return Component.translatable("msg.dn.config.loot.kind.collection").getString()
                    + " " + collection.name()
                    + " · " + trimPercent(collection.probability()) + "%"
                    + " · " + collection.lowerNumberOfLoots() + "-" + collection.upperNumberOfLoots()
                    + " 项 · " + collection.lootList().size() + " 子";
        }
        if (node instanceof LootEntry entry) {
            String head;
            String body;
            switch (entry.kind()) {
                case CURRENCY -> {
                    head = Component.translatable("msg.dn.config.loot.kind.currency").getString();
                    body = entry.amountMin() + "-" + entry.amountMax();
                }
                case COMMAND -> {
                    head = Component.translatable("msg.dn.config.loot.kind.command").getString();
                    body = entry.command() == null ? "" : entry.command();
                }
                default -> {
                    head = Component.translatable("msg.dn.config.loot.kind.item").getString();
                    body = (entry.itemId() == null ? "" : entry.itemId())
                            + " ×" + entry.countMin() + "-" + entry.countMax();
                }
            }
            return head + " " + body + " · " + trimPercent(entry.probability()) + "%";
        }
        return node.displayName();
    }

    /** 概率去掉多余的小数（100.0 → 100，12.5 → 12.5）。 */
    private static String trimPercent(double value) {
        if (value == Math.floor(value)) {
            return Long.toString((long) value);
        }
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }

    /** 工具栏「新增」：选中集合则加进它，否则加进根层。 */
    private static void addNode(boolean collection) {
        if (selectedTable.isEmpty() || detailLoadedFor.isEmpty()) {
            statusText = Component.translatable("msg.dn.config.loot.entries.loading").getString();
            return;
        }
        List<Integer> parentPath = parentCollectionPath();
        LootNode child = collection
                ? new LootCollection("collection", 100.0D, 1, 1, false, List.of())
                : LootEntry.item("minecraft:bread", 1, 1, 100.0D);
        draftRoots = LootTreeEdit.addChild(draftRoots, parentPath, child);
        statusText = Component.translatable("msg.dn.config.loot.entries.dirty").getString();
        rebuildEntryRows();
    }

    /**
     * 算出「新节点该挂在哪」。
     *
     * <p>选中集合 → 挂进它；选中条目或未选中 → 挂到根层（{@code List.of()}）。</p>
     */
    private static List<Integer> parentCollectionPath() {
        if (selectedPath.isEmpty()) {
            return List.of();
        }
        LootNode node = nodeAt(selectedPath);
        return node instanceof LootCollection ? selectedPath : List.of();
    }

    /** 工具栏「删除选中」。 */
    private static void removeSelected() {
        if (selectedPath.isEmpty()) {
            statusText = Component.translatable("msg.dn.config.loot.select_hint").getString();
            return;
        }
        draftRoots = LootTreeEdit.remove(draftRoots, selectedPath);
        selectedPath = List.of();
        statusText = Component.translatable("msg.dn.config.loot.entries.dirty").getString();
        rebuildEntryRows();
    }

    /** 把整棵草稿发回服务端。 */
    private static void saveEntries() {
        if (selectedTable.isEmpty()) {
            statusText = Component.translatable("msg.dn.config.loot.no_table").getString();
            return;
        }
        if (detailLoadedFor.isEmpty()) {
            statusText = Component.translatable("msg.dn.config.loot.entries.loading").getString();
            return;
        }
        PacketHandler.sendToServer(new C2SSetLootTableLootListPacket(selectedTable,
                LootTreeEdit.toJson(draftRoots).toString()));
        statusText = Component.translatable("msg.dn.config.loot.entries.saved", selectedTable).getString();
    }

    /** 按路径取节点（找不到返回 null）。 */
    private static LootNode nodeAt(List<Integer> path) {
        List<LootNode> level = draftRoots;
        LootNode current = null;
        for (Integer index : path) {
            if (level == null || index == null || index < 0 || index >= level.size()) {
                return null;
            }
            current = level.get(index);
            level = current instanceof LootCollection collection ? collection.lootList() : null;
        }
        return current;
    }

    /** 条目数只读行（随选中表变化）。 */
    private static TextWidget<?> entryCountRow() {
        return new TextWidget<>(() -> {
            S2CLootTablesPacket.Row row = ClientLootConfigState.find(selectedTable);
            if (row == null) {
                return Component.translatable("msg.dn.config.loot.no_table");
            }
            return Component.translatable("msg.dn.config.loot.entries", row.entryCount());
        }).color(DnUiTheme.TEXT_MUTED);
    }

    /**
     * 容器标题输入框。
     *
     * <p><b>写回时机</b>：{@code TextFieldWidget} 默认只在<b>失焦</b>时把文本写进
     * {@link StringValue}（{@code onRemoveFocus}），点「保存」按钮会先让输入框失焦
     * （{@code ModularScreen.mousePressed} 的焦点丢失发生在控件点击处理之前），所以这里
     * {@code autoUpdateOnChange} 保持默认 {@code false}——每敲一个字就改草稿没有必要，
     * 也会让 {@link #statusText} 的「已提交」提示过早失效。</p>
     */
    private static TextFieldWidget displayNameField() {
        return new TextFieldWidget()
                .width(FIELD_WIDTH)
                .height(FIELD_HEIGHT)
                .setMaxLength(64)
                .hintText(Component.translatable("msg.dn.config.loot.display_name.hint"))
                .value(new StringValue.Dynamic(() -> draftDisplayName, value -> draftDisplayName = value));
    }

    /**
     * 冷却秒数输入框。
     *
     * <p>只允许自然数（{@link BaseTextFieldWidget#NATURAL_NUMS} 连算式都不让敲），再叠一层
     * {@code setNumbersLong} 把范围钉在 {@code 0..}{@link LootTable#MAX_RESET_SECONDS}；
     * 解析失败（空串）回落到 0，与服务端 {@code clamp} 一致。</p>
     */
    private static TextFieldWidget resetSecondsField() {
        return new TextFieldWidget()
                .width(FIELD_WIDTH)
                .height(FIELD_HEIGHT)
                .setPattern(BaseTextFieldWidget.NATURAL_NUMS)
                .setNumbersLong(() -> 0L, () -> LootTable.MAX_RESET_SECONDS)
                .hintText(Component.translatable("msg.dn.config.loot.reset_seconds.hint"))
                .value(new StringValue.Dynamic(
                        () -> Long.toString(draftResetSeconds),
                        value -> {
                            try {
                                draftResetSeconds = Long.parseLong(value.trim());
                            } catch (NumberFormatException ignored) {
                                draftResetSeconds = 0L;
                            }
                        }));
    }

    /**
     * 「全服共享」开关行。
     *
     * <p>开关外观必须由界面显式传 {@code background(true/false, ...)}：{@code AbstractCycleButtonWidget}
     * 的 {@code getCurrentBackground()} 优先返回 state 背景，主题里的 {@code toggleButton} 背景永远画不出来
     * （W17 踩过，见 {@code AGENTS.md} §3 第 15 条）。</p>
     */
    private static Flow globalRow() {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(new ToggleButton()
                        .size(TOGGLE_SIZE)
                        .background(true, DnModularTheme.toggleBackground(true))
                        .background(false, DnModularTheme.toggleBackground(false))
                        .hoverBackground(true, DnModularTheme.toggleHoverBackground(true))
                        .hoverBackground(false, DnModularTheme.toggleHoverBackground(false))
                        .value(new BoolValue.Dynamic(() -> draftGlobal, value -> draftGlobal = value)))
                .child(label("msg.dn.config.loot.global"));
    }

    /** 提交表级字段（服务端校验 OP2 + 范围，写盘失败会回滚）。 */
    private static void save() {
        if (selectedTable.isEmpty()) {
            statusText = Component.translatable("msg.dn.config.loot.no_table").getString();
            return;
        }
        PacketHandler.sendToServer(
                new C2SSetLootTableFieldsPacket(selectedTable, draftDisplayName, draftResetSeconds, draftGlobal));
        statusText = Component.translatable("msg.dn.config.loot.saved", selectedTable).getString();
    }

    /** 普通文本标签（浅灰）。 */
    private static TextWidget<?> label(String key) {
        return new TextWidget<>(Component.translatable(key)).color(DnUiTheme.TEXT_MUTED);
    }

    /** 按钮上的文字（主色，不带阴影）。 */
    private static TextWidget<?> buttonText(String key) {
        return new TextWidget<>(Component.translatable(key)).color(DnUiTheme.TEXT_PRIMARY);
    }

    /** 「标签 + 控件」一行；{@code START} 对齐，避免标签被竖直居中后与输入框错位。 */
    private static Flow fieldRow(String labelKey, IWidget field) {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(label(labelKey))
                .child(field);
    }

    // ------------------------------------------------------------------
    // 二级编辑面板
    // ------------------------------------------------------------------

    /**
     * 打开某个节点的编辑面板。
     *
     * <p>{@code IPanelHandler} 的 provider 是懒执行且只建一次，所以换节点编辑必须先
     * {@link IPanelHandler#deleteCachedPanel()} 丢掉旧面板，否则会一直编辑第一个点开的节点。</p>
     */
    private static void openEditor(List<Integer> path) {
        if (editHandler == null) {
            return;
        }
        editingPath = path;
        editHandler.deleteCachedPanel();
        editHandler.openPanel();
    }

    /**
     * 构造编辑面板（由 {@link IPanelHandler} 的 provider 调用）。
     *
     * <p>节点类型决定字段集：集合改「名字 / 概率 / 数量区间 / 逐项掷骰」，物品条目改
     * 「物品 id / 数量区间 / 概率」，货币条目改「数量区间 / 概率」，指令条目改「指令 / 概率」。
     * 未出现的字段一律沿用原值，避免「没显示 = 被清空」。</p>
     *
     * @param parentPanel 主面板（用于定位，不参与内容）
     */
    private static ModularPanel<?> buildEntryDialog(ModularPanel<?> parentPanel) {
        LootNode node = nodeAt(editingPath);
        EntryDialog dialog = new EntryDialog("dn_loot_entry_edit");
        if (node == null) {
            return dialog
                    .width(200)
                    .coverChildrenHeight()
                    .padding(8)
                    .child(new TextWidget<>(Component.translatable("msg.dn.config.loot.edit.missing"))
                            .color(DnUiTheme.TEXT_WARNING))
                    .child(new ButtonWidget<>()
                            .width(80)
                            .height(FIELD_HEIGHT)
                            .marginTop(6)
                            .child(buttonText("msg.dn.config.loot.edit.cancel"))
                            .onMousePressed((context, button) -> {
                                dialog.closeIfOpen();
                                return true;
                            }));
        }
        EditDraft draft = new EditDraft(node);
        Flow body = Flow.col()
                .widthRel(1f)
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(new TextWidget<>(Component.translatable("msg.dn.config.loot.edit.title")
                        .withStyle(ChatFormatting.BOLD))
                        .color(DnUiTheme.SECTION_TEXT));
        if (node instanceof LootCollection) {
            body.child(fieldRow("msg.dn.config.loot.edit.name", editorField(draft::name, draft::name)));
            body.child(fieldRow("msg.dn.config.loot.edit.lower", editorNumber(draft::lower, draft::lower, false)));
            body.child(fieldRow("msg.dn.config.loot.edit.upper", editorNumber(draft::upper, draft::upper, false)));
            body.child(flagRow("msg.dn.config.loot.edit.roll_for_each", draft::rollForEach, draft::rollForEach));
        } else if (node instanceof LootEntry entry) {
            switch (entry.kind()) {
                case CURRENCY -> {
                    body.child(fieldRow("msg.dn.config.loot.edit.amount_min",
                            editorLong(draft::amountMin, draft::amountMin)));
                    body.child(fieldRow("msg.dn.config.loot.edit.amount_max",
                            editorLong(draft::amountMax, draft::amountMax)));
                }
                case COMMAND -> body.child(fieldRow("msg.dn.config.loot.edit.command",
                        editorField(draft::command, draft::command)));
                default -> {
                    body.child(fieldRow("msg.dn.config.loot.edit.item_id",
                            editorField(draft::itemId, draft::itemId)));
                    body.child(fieldRow("msg.dn.config.loot.edit.count_min",
                            editorNumber(draft::countMin, draft::countMin, false)));
                    body.child(fieldRow("msg.dn.config.loot.edit.count_max",
                            editorNumber(draft::countMax, draft::countMax, false)));
                }
            }
        }
        body.child(fieldRow("msg.dn.config.loot.edit.probability",
                editorDecimal(draft::probability, draft::probability)));
        body.child(Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(new ButtonWidget<>()
                        .width(72)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.loot.edit.confirm"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            applyDraft(draft);
                            dialog.closeWith(null);
                            return true;
                        }))
                .child(new ButtonWidget<>()
                        .width(72)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.loot.edit.cancel"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            dialog.closeIfOpen();
                            return true;
                        })));
        return dialog
                .width(240)
                .coverChildrenHeight()
                .padding(8)
                .child(body);
    }

    /**
     * 把面板草稿写回条目树。
     *
     * <p>集合重建时保留原 {@code lootList}（面板不编辑子项，只编辑自身字段）；
     * 条目重建时保留原 {@code nbt} / {@code name} / {@code lore} / 分级开关等本页未暴露的字段。</p>
     */
    private static void applyDraft(EditDraft draft) {
        LootNode original = draft.original;
        LootNode replacement;
        if (original instanceof LootCollection collection) {
            replacement = new LootCollection(draft.name(), draft.probability(),
                    draft.lower(), draft.upper(), draft.rollForEach(), collection.lootList());
        } else if (original instanceof LootEntry entry) {
            replacement = new LootEntry(entry.id(), entry.kind(), draft.probability(),
                    draft.itemId(), draft.countMin(), draft.countMax(), draft.command(),
                    draft.amountMin(), draft.amountMax(), entry.nbt(), entry.name(), entry.lore(),
                    entry.tiered(), entry.autoEnchant(), entry.generateName());
        } else {
            return;
        }
        draftRoots = LootTreeEdit.replace(draftRoots, editingPath, replacement);
        statusText = Component.translatable("msg.dn.config.loot.entries.dirty").getString();
        rebuildEntryRows();
    }

    /** 文本编辑框（值用 {@code Supplier}/{@code Consumer} 对，便于直接写草稿字段）。 */
    private static TextFieldWidget editorField(Supplier<String> getter, Consumer<String> setter) {
        return new TextFieldWidget()
                .width(FIELD_WIDTH)
                .height(FIELD_HEIGHT)
                .setMaxLength(128)
                .autoUpdateOnChange(true)
                .value(new StringValue.Dynamic(() -> getter.get() == null ? "" : getter.get(), setter));
    }

    /** 整数编辑框（自然数，含 0）。 */
    private static TextFieldWidget editorNumber(Supplier<Integer> getter,
                                                Consumer<Integer> setter,
                                                boolean allowNegative) {
        Pattern pattern = allowNegative ? BaseTextFieldWidget.WHOLE_NUMS : BaseTextFieldWidget.NATURAL_NUMS;
        return new TextFieldWidget()
                .width(FIELD_WIDTH)
                .height(FIELD_HEIGHT)
                .setPattern(pattern)
                .autoUpdateOnChange(true)
                .value(new StringValue.Dynamic(
                        () -> Integer.toString(getter.get()),
                        value -> {
                            try {
                                setter.accept(Integer.parseInt(value.trim()));
                            } catch (NumberFormatException ignored) {
                                setter.accept(0);
                            }
                        }));
    }

    /** 长整数编辑框（自然数，含 0）。 */
    private static TextFieldWidget editorLong(Supplier<Long> getter, Consumer<Long> setter) {
        return new TextFieldWidget()
                .width(FIELD_WIDTH)
                .height(FIELD_HEIGHT)
                .setPattern(BaseTextFieldWidget.NATURAL_NUMS)
                .autoUpdateOnChange(true)
                .value(new StringValue.Dynamic(
                        () -> Long.toString(getter.get()),
                        value -> {
                            try {
                                setter.accept(Long.parseLong(value.trim()));
                            } catch (NumberFormatException ignored) {
                                setter.accept(0L);
                            }
                        }));
    }

    /** 小数编辑框（概率 0..100，超出由 record 紧凑构造器 clamp）。 */
    private static TextFieldWidget editorDecimal(Supplier<Double> getter, Consumer<Double> setter) {
        return new TextFieldWidget()
                .width(FIELD_WIDTH)
                .height(FIELD_HEIGHT)
                .setPattern(BaseTextFieldWidget.DECIMALS)
                .autoUpdateOnChange(true)
                .value(new StringValue.Dynamic(
                        () -> Double.toString(getter.get()),
                        value -> {
                            try {
                                setter.accept(Double.parseDouble(value.trim()));
                            } catch (NumberFormatException ignored) {
                                setter.accept(0.0D);
                            }
                        }));
    }

    /** 布尔开关行（与主面板的 {@code globalRow()} 同一套背景）。 */
    private static Flow flagRow(String labelKey, Supplier<Boolean> getter, Consumer<Boolean> setter) {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(new ToggleButton()
                        .size(TOGGLE_SIZE)
                        .background(true, DnModularTheme.toggleBackground(true))
                        .background(false, DnModularTheme.toggleBackground(false))
                        .hoverBackground(true, DnModularTheme.toggleHoverBackground(true))
                        .hoverBackground(false, DnModularTheme.toggleHoverBackground(false))
                        .value(new BoolValue.Dynamic(() -> Boolean.TRUE.equals(getter.get()), setter::accept)))
                .child(label(labelKey));
    }

    /**
     * 编辑面板的字段草稿。
     *
     * <p>用可变对象承载面板里的中间值，因为 {@code TextFieldWidget} 的值是
     * {@code StringValue.Dynamic(getter, setter)}，getter/setter 必须捕获一个稳定引用；
     * 面板 build 出来的局部变量在 lambda 里不能赋值。</p>
     */
    private static final class EditDraft {

        final LootNode original;
        private String itemId;
        private String command;
        private String name;
        private int countMin;
        private int countMax;
        private long amountMin;
        private long amountMax;
        private int lower;
        private int upper;
        private double probability;
        private boolean rollForEach;

        EditDraft(LootNode original) {
            this.original = original;
            if (original instanceof LootCollection collection) {
                this.name = collection.name();
                this.lower = collection.lowerNumberOfLoots();
                this.upper = collection.upperNumberOfLoots();
                this.rollForEach = collection.rollForEach();
                this.probability = collection.probability();
            } else if (original instanceof LootEntry entry) {
                this.itemId = entry.itemId() == null ? "" : entry.itemId();
                this.command = entry.command() == null ? "" : entry.command();
                this.countMin = entry.countMin();
                this.countMax = entry.countMax();
                this.amountMin = entry.amountMin();
                this.amountMax = entry.amountMax();
                this.probability = entry.probability();
            }
        }

        String itemId() { return this.itemId; }
        void itemId(String value) { this.itemId = value; }
        String command() { return this.command; }
        void command(String value) { this.command = value; }
        String name() { return this.name; }
        void name(String value) { this.name = value; }
        int countMin() { return this.countMin; }
        void countMin(int value) { this.countMin = value; }
        int countMax() { return this.countMax; }
        void countMax(int value) { this.countMax = value; }
        long amountMin() { return this.amountMin; }
        void amountMin(long value) { this.amountMin = value; }
        long amountMax() { return this.amountMax; }
        void amountMax(long value) { this.amountMax = value; }
        int lower() { return this.lower; }
        void lower(int value) { this.lower = value; }
        int upper() { return this.upper; }
        void upper(int value) { this.upper = value; }
        double probability() { return this.probability; }
        void probability(double value) { this.probability = value; }
        boolean rollForEach() { return this.rollForEach; }
        void rollForEach(boolean value) { this.rollForEach = value; }
    }

    /**
     * 表 id 下拉。
     *
     * <p>单独一个子类只是为了把 {@code DropdownWidget<T, W>} 的两个类型参数都钉成具体类型，
     * 让 {@code options(...)} / {@code value(...)} 这类返回 {@code W} 的链式方法能继续链下去；
     * 直接写 {@code new DropdownWidget<String, ?>} 会因为 {@code W} 是通配符而无法链式调用。</p>
     */
    private static class TableDropdown extends DropdownWidget<String, TableDropdown> {

        TableDropdown() {
            super("dn_loot_table_menu", String.class);
        }
    }

    /** 条目树列表（钉死两个类型参数，便于在静态方法里原地增删行）。 */
    private static class EntryList extends ListWidget<IWidget, EntryList> {
    }

    /** 编辑面板（{@link Dialog} 需要把两个类型参数钉死，否则 {@code closeWith} 无法调用）。 */
    private static class EntryDialog extends Dialog<Void, EntryDialog> {

        EntryDialog(String name) {
            super(name);
        }
    }
}
