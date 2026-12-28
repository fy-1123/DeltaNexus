package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.deltanexus.system.client.config.ClientCfgState;
import com.deltanexus.system.config.schema.CfgField;
import com.deltanexus.system.config.schema.CfgFieldType;
import com.deltanexus.system.config.schema.CfgJsonPath;
import com.deltanexus.system.config.schema.CfgSchema;
import com.deltanexus.system.config.schema.CfgSchemaDiff;
import com.deltanexus.system.config.schema.CfgSchemaJson;
import com.deltanexus.system.config.schema.CfgSchemaProvider;
import com.deltanexus.system.config.scene.ConfigSceneService;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SCfgArrayPacket;
import com.deltanexus.system.network.packet.C2SCfgEditPacket;
import com.deltanexus.system.network.packet.C2SCfgRequestPacket;
import com.deltanexus.system.network.packet.C2SConfigScenePacket;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * 游戏内通用配置编辑器（B12-B，用户 m14724 第 3 条：移除 ModularUI，自己写 schema 渲染器）。
 *
 * <p><b>它是什么</b>：把服务端下发的 {@link CfgSchema}（一棵字段树）渲染成「标签 + 控件」的行列表，
 * 玩家改完点保存，只把改过的叶子打包成 {@link CfgSchemaProvider.Edit} 发给服务端。
 * 覆盖 {@code CfgSchemas.pageIds()} 的全部页面（raid / matchglobal / extract / loot /
 * worldrules / value / puzzle / trade / gridclass / upgrade / lore / safebox / dfs / sizes / workbenches）。</p>
 *
 * <p><b>为什么不再用 ModularUI</b>：库只支持 1.7.10 / 1.12.2 / 1.20.1 三个版本、没有 1.21.x 与
 * NeoForge 构建，而它是 {@code mandatory=true} 的必需前置——升 MC 大版本时这 16 页会一起卡住。
 * schema 层（{@code config/schema/} 3,660 行）本来就不依赖库，库只负责「把字段画成控件」，
 * 那部分自己写 700 行即可，换来「玩家少装一个 mod」与「配色只有一套 token」。</p>
 *
 * <p><b>数据流</b>（与旧版逐条一致）：{@code ClientConfigCommand} 先发 {@link C2SCfgRequestPacket}
 * → 服务端回 {@code S2CCfgSchemaPacket} 写 {@link ClientCfgState} → 本界面 {@link #tick()} 比对
 * {@code version()} 后重建草稿与控件。保存发 {@link C2SCfgEditPacket}，数组增删发
 * {@link C2SCfgArrayPacket}；服务端<b>无论成败</b>都回一份新快照，所以界面永远显示磁盘真值，
 * 不做本地乐观更新。</p>
 *
 * <p><b>为什么状态全是静态的</b>：沿用 B7 起的约定（{@code ClientCfgState} 的 javadoc 有解释）——
 * 服务端快照先于界面存在，静态状态让「请求 → 回包 → 开界面」的时序与界面实例解耦，
 * 也让断线清理只有 {@link #resetDraft()} 一个入口。</p>
 */
public class DnConfigScreen extends Screen implements DnScreenFeedback {

    // ================================================================ 几何

    /** 面板宽（够放 130 标签 + 140 控件 + 最深 6 级缩进 48）。 */
    private static final int PANEL_W = 400;

    /** 面板高（标题 18 + 头部 16 + 工具行 18 + 列表 214 + 状态 16 + 内边距）。 */
    private static final int PANEL_H = 300;

    /** 面板内边距。 */
    private static final int PAD = 8;

    /** 标签列宽。 */
    private static final int LABEL_W = 130;

    /** 控件列宽。 */
    private static final int FIELD_W = 140;

    /** 控件高（开关 / 枚举按钮 / 输入框外壳）。 */
    private static final int FIELD_H = 14;

    /** 开关边长。 */
    private static final int TOGGLE_SIZE = 12;

    /** 每级缩进。 */
    private static final int INDENT = 8;

    /** 普通行高。 */
    private static final int ROW_H = 16;

    /** 提示行高。 */
    private static final int HINT_H = 14;

    /** 工具按钮高。 */
    private static final int BTN_H = 14;

    /** 列表区顶（相对面板）。 */
    private static final int LIST_TOP = 58;

    /** 状态行高。 */
    private static final int STATUS_H = 16;

    /** 单行文本上限（与旧版一致）。 */
    private static final int MAX_TEXT = 256;

    /** 多行文本上限（与旧版一致）。 */
    private static final int MAX_MULTILINE = 4096;

    /** 默认页（与 {@code CfgSchemas} 的第一项一致）。 */
    private static final String DEFAULT_PAGE = "raid";

    /** 数字输入框的允许字符（负号、小数点各一个，不做完整语法校验——真正的范围夹取在服务端）。 */
    private static final Pattern NUMBER_PATTERN = Pattern.compile("-?[0-9]*\\.?[0-9]*");

    // ================================================================ 行类型

    private static final int K_GROUP = 0;
    private static final int K_LEAF = 1;
    private static final int K_LIST_HEADER = 2;
    private static final int K_EMPTY = 3;
    private static final int K_ELEMENT_HEADER = 4;
    private static final int K_ADD = 5;
    private static final int K_MAP_KEY_HEADER = 6;
    private static final int K_MAP_ADD = 7;

    // ================================================================ 静态草稿模型

    /** 当前页 id。 */
    private static String pageId = DEFAULT_PAGE;

    /** 当前文件 id（单文件页为空串）。 */
    private static String fileId = "";

    /** 服务端下发的字段树；{@code null} = 还没收到。 */
    private static CfgSchema schema;

    /** 草稿（玩家正在编辑的值）。 */
    private static JsonObject draft = new JsonObject();

    /** 基线（收到快照时的值，用于算 diff）。 */
    private static JsonObject baseline = new JsonObject();

    /** 同页可选的其它文件（多文件页才有）。 */
    private static List<String> fileIds = List.of();
    /** 状态行文字（纯文本；颜色由 {@link #statusColor} 用 DnTokens 给）。 */
    private static String statusText = "";

    /** 状态行颜色（DnTokens 令牌；不再把 § 色码拼进文案串）。 */
    private static int statusColor = DnTokens.GLASS_TEXT_SECONDARY;

    /** 写状态行（文案 + 颜色分开给，不再拼 § 色码）。 */
    private static void setStatus(String text, int color) {
        statusText = text;
        statusColor = color;
    }

    /** 是否在等回包。 */
    private static boolean waiting = false;

    /** 已渲染到的快照版本（{@code -1} = 还没渲染过）。 */
    private static int renderedVersion = -1;

    // ================================================================ 实例状态

    /** 行列表（每次重建草稿或改尺寸时重算）。 */
    private final List<Row> rows = new ArrayList<>();

    /** 叶子行的输入框（路径 → 控件）。 */
    private final Map<String, EditBox> boxes = new LinkedHashMap<>();

    /** 列表滚动偏移（像素）。 */
    private int scroll;

    /** 内容总高（像素）。 */
    private int contentH;

    /** 正在拖滚动条。 */
    private boolean draggingBar;

    /** 滚动条拖动起点与起始偏移。 */
    private int dragStartY;
    private int dragStartScroll;

    /** 鼠标位置（渲染时记下，供悬停判断）。 */
    private int lastMouseX;
    private int lastMouseY;

    private int panelX;
    private int panelY;

    public DnConfigScreen() {
        this(DEFAULT_PAGE, "");
    }

    public DnConfigScreen(String page, String file) {
        super(Component.translatable("msg.dn.config.edit.title"));
        pageId = page == null || page.isBlank() ? DEFAULT_PAGE : page.trim().toLowerCase(Locale.ROOT);
        fileId = file == null ? "" : file.trim();
    }

    // ================================================================ 静态入口

    /** 清空草稿（切页 / 断线时调用）。 */
    public static void resetDraft() {
        schema = null;
        draft = new JsonObject();
        baseline = new JsonObject();
        fileIds = List.of();
        statusText = "";
        waiting = true;
        renderedVersion = -1;
    }

    /** 换文件：重置草稿并重新请求。 */
    public static void switchFile(String page, String file) {
        pageId = page == null || page.isBlank() ? DEFAULT_PAGE : page.trim().toLowerCase(Locale.ROOT);
        fileId = file == null ? "" : file.trim();
        resetDraft();
        request();
    }

    /** 发一次快照请求。 */
    public static void request() {
        waiting = true;
        statusText = "";
        PacketHandler.sendToServer(new C2SCfgRequestPacket(pageId, fileId));
    }

    /**
     * 打开界面。
     *
     * <p>不判「有没有收到快照」——没收到时界面显示「正在读取…」，比什么都不开好：
     * 玩家能看到自己在等什么，而不是点了没反应。</p>
     */
    public static void open(String page, String file) {
        pageId = page == null || page.isBlank() ? DEFAULT_PAGE : page.trim().toLowerCase(Locale.ROOT);
        fileId = file == null ? "" : file.trim();
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        mc.setScreen(new DnConfigScreen(pageId, fileId));
    }

    // ================================================================ 生命周期

    @Override
    protected void init() {
        super.init();
        panelX = (this.width - PANEL_W) / 2;
        panelY = (this.height - PANEL_H) / 2;
        rebuild();
        syncScene();
    }

    /**
     * 让世界里的高亮跟着「当前在编辑哪一页」走（B12-E）。
     *
     * <p><b>为什么由编辑器来发</b>：场景 id 的两个分量（页 id、文件名）只有编辑器知道。
     * 让服务端去猜「你正在改哪个战局」是猜不准的——多文件页（raid）里文件名是玩家选的。</p>
     *
     * <p>只有两个页有世界空间含义：{@code extract}（全部撤离点）、
     * {@code raid:<id>}（某个战局的出生点与撤离点）。
     * 其余页发空串 = 清屏，避免「在改战利品表，屏幕上还飘着上一个战局的点」。</p>
     */
    private void syncScene() {
        PacketHandler.sendToServer(new C2SConfigScenePacket(sceneId()));
    }

    /** 当前页对应的场景 id（空串 = 无）。 */
    private String sceneId() {
        if ("extract".equals(pageId)) {
            return ConfigSceneService.SCENE_EXTRACT;
        }
        if ("raid".equals(pageId) && !fileId.isBlank()) {
            return ConfigSceneService.SCENE_RAID_PREFIX + fileId;
        }
        return "";
    }

    @Override
    public void tick() {
        super.tick();
        // 快照到了（请求回执 / 保存回执 / 数组增删回执）：重建草稿与控件。
        if (ClientCfgState.received() && ClientCfgState.version() != renderedVersion) {
            applySnapshot();
        }
    }

    /** 把 {@link ClientCfgState} 的快照接到草稿上。 */
    private void applySnapshot() {
        renderedVersion = ClientCfgState.version();
        waiting = false;
        // 请求时 fileId 为空 = 「让服务端挑第一个」。多文件页（raid）里服务端挑的是字母序
        // 第一个，客户端手里还是空串；不认下来，之后保存 / 切文件 / 数组增删都会带空 fileId 发出去，
        // 服务端按「路径不合法」拒绝（B10 踩过：症状是保存永远失败且提示莫名其妙）。
        if (fileId.isEmpty() && !ClientCfgState.fileId().isEmpty()) {
            fileId = ClientCfgState.fileId();
        }
        schema = CfgSchemaJson.decode(ClientCfgState.schema());
        baseline = ClientCfgState.values().deepCopy();
        draft = ClientCfgState.values().deepCopy();
        fileIds = ClientCfgState.fileIds();
        List<String> errors = ClientCfgState.errors();
        if (!errors.isEmpty()) {
            setStatus(String.join(tr("gui.dn.cfg.sep", "\uff1b"), errors), DnTokens.GLASS_DANGER);
        } else {
            setStatus(schema == null
                    ? tr("gui.dn.cfg.status.no_fields", "\u65e0\u5b57\u6bb5")
                    : tr("gui.dn.cfg.status.loaded",
                            "%s \u7ec4\u5b57\u6bb5 \u00b7 \u6539\u5b8c\u70b9\u300c\u4fdd\u5b58\u300d", schema.fields().size()),
                    DnTokens.GLASS_TEXT_SECONDARY);
        }
        rebuild();
        // 文件认下来了：场景 id 才完整（raid:<id> 带文件名）。
        // 第一次 init 时 fileId 还是空串，那时发出去的是「无场景」，这里补一次。
        syncScene();
    }

    /** 重建行列表与输入框。 */
    private void rebuild() {
        this.clearWidgets();
        boxes.clear();
        rows.clear();
        scroll = 0;

        if (schema == null || schema.fields().isEmpty()) {
            rows.add(new Row(K_EMPTY, 0, null, Component.literal(waiting
                    ? tr("gui.dn.raidcfg.reading", "\u6b63\u5728\u8bfb\u53d6\u2026")
                    : tr("gui.dn.cfg.status.no_editable", "\u8fd9\u4e2a\u9875\u9762\u6ca1\u6709\u53ef\u7f16\u8f91\u5b57\u6bb5")), -1, ""));
            layout();
            return;
        }
        for (CfgField field : schema.fields()) {
            appendField(field, 0);
        }
        layout();
    }

    /** 递归铺一个字段。 */
    private void appendField(CfgField field, int depth) {
        switch (field.type()) {
            case OBJECT -> {
                if (field.children().isEmpty()) {
                    addLeaf(field, depth);
                } else {
                    rows.add(new Row(K_GROUP, depth, null, Component.literal(labelOf(field)), -1, ""));
                    for (CfgField child : field.children()) {
                        // ★ 必须用 descend 重算路径：子字段声明的路径带 `<id>` 这类占位符，
                        // 不重算就会永远停在字面量上——读不到值，写进去还会长出键名是 `<id>` 的条目（B10e 踩过）。
                        appendField(CfgJsonPath.descend(child, field.path()), depth + 1);
                    }
                }
            }
            case LIST -> appendList(field, depth);
            case MAP -> appendMap(field, depth);
            default -> addLeaf(field, depth);
        }
    }

    /** 标量叶子行。 */
    private void addLeaf(CfgField field, int depth) {
        rows.add(new Row(K_LEAF, depth, field, null, -1, ""));
    }

    /** 数组。 */
    private void appendList(CfgField field, int depth) {
        int count = CfgJsonPath.arraySize(draft, field.path());
        rows.add(new Row(K_LIST_HEADER, depth, field,
                Component.literal(tr("gui.dn.cfg.list_header", "%s  (%s \u9879)", labelOf(field), count)), -1, ""));
        if (count == 0) {
            // 撤离点为空不是「暂时没数据」而是「一个点都不追踪、站哪儿都撤不出去」，
            // 所以这里给一条专门的提示，别让玩家以为是加载中（B10e 加的）。
            String key = isRaidExtractPoints(field) ? "gui.dn.cfg.empty.extract_points" : "gui.dn.cfg.empty.list";
            rows.add(new Row(K_EMPTY, depth + 1, null,
                    Component.literal(Component.translatable(key).getString()), -1, ""));
        }
        CfgField element = field.element();
        for (int i = 0; i < count; i++) {
            CfgField rebased = CfgJsonPath.descend(element, field.path() + "[" + i + "]");
            if (element.type() == CfgFieldType.OBJECT && !element.children().isEmpty()) {
                rows.add(new Row(K_ELEMENT_HEADER, depth, field, null, i, ""));
                for (CfgField child : element.children()) {
                    appendField(CfgJsonPath.descend(child, rebased.path()), depth + 2);
                }
            } else {
                rows.add(new Row(K_LEAF, depth + 1, rebased, null, i, ""));
            }
        }
        rows.add(new Row(K_ADD, depth, field, Component.literal(tr("gui.dn.raidcfg.additem", "+ \u65b0\u589e\u4e00\u9879")), -1, ""));
    }

    /** 字典。 */
    private void appendMap(CfgField field, int depth) {
        List<String> keys = CfgJsonPath.mapKeys(draft, field.path());
        rows.add(new Row(K_LIST_HEADER, depth, field,
                Component.literal(tr("gui.dn.cfg.list_header", "%s  (%s \u9879)", labelOf(field), keys.size())), -1, ""));
        if (keys.isEmpty()) {
            rows.add(new Row(K_EMPTY, depth + 1, null,
                    Component.literal(Component.translatable("gui.dn.cfg.empty.map").getString()), -1, ""));
        }
        CfgField value = field.element();
        for (String key : keys) {
            String childPath = field.path().isEmpty() ? key : field.path() + "." + key;
            if (value.type() == CfgFieldType.OBJECT) {
                rows.add(new Row(K_MAP_KEY_HEADER, depth, field,
                        Component.literal(key), -1, key));
                for (CfgField child : value.children()) {
                    appendField(CfgJsonPath.descend(child, childPath), depth + 1);
                }
            } else if (value.type() == CfgFieldType.LIST || value.type() == CfgFieldType.MAP) {
                rows.add(new Row(K_MAP_KEY_HEADER, depth, field,
                        Component.literal(key), -1, key));
                appendField(CfgJsonPath.descend(value, childPath), depth + 1);
            } else {
                CfgField rebased = CfgJsonPath.descend(value, childPath);
                rows.add(new Row(K_LEAF, depth, field, null, -1, key));
                // 用 key 作为「这一行属于哪个字典键」的标记，控件路径仍走 rebased。
                rows.get(rows.size() - 1).pathOverride = rebased.path();
                rows.get(rows.size() - 1).fieldOverride = rebased;
            }
        }
        rows.add(new Row(K_MAP_ADD, depth, field, Component.literal(tr("gui.dn.raidcfg.addkey", "+ \u65b0\u589e\u952e")), -1, ""));
    }

    // ================================================================ 布局

    /** 按行类型累加 y，并把输入框摆到对应位置、按视口决定显隐。 */
    private void layout() {
        int y = 0;
        for (Row row : rows) {
            row.y = y;
            row.h = switch (row.kind) {
                case K_EMPTY -> HINT_H;
                case K_ADD, K_MAP_ADD -> ROW_H + 2;
                case K_GROUP, K_LIST_HEADER, K_MAP_KEY_HEADER -> ROW_H;
                case K_ELEMENT_HEADER -> ROW_H;
                default -> ROW_H;
            };
            y += row.h;
        }
        contentH = y;

        int viewTop = panelY + LIST_TOP;
        int viewH = listHeight();
        int maxScroll = Math.max(0, contentH - viewH);
        scroll = Math.max(0, Math.min(scroll, maxScroll));

        // 输入框：只对叶子行的文本类控件建，一次建好，之后靠位置 + 显隐复用。
        for (Row row : rows) {
            if (row.kind != K_LEAF) {
                continue;
            }
            CfgField field = row.fieldOverride != null ? row.fieldOverride : row.field;
            if (field == null || !needsBox(field)) {
                continue;
            }
            String path = row.pathOverride != null ? row.pathOverride : field.path();
            EditBox box = boxes.get(path);
            if (box == null) {
                box = createBox(field, path);
                boxes.put(path, box);
                addRenderableWidget(box);
            }
            int boxX = panelX + PAD + row.depth * INDENT + LABEL_W + (field.hasSuggest() ? 0 : 0);
            int boxY = viewTop + row.y - scroll + 1;
            box.setX(boxX);
            box.setY(boxY);
            box.setWidth(FIELD_W - (field.hasSuggest() ? 16 : 0));
            box.setHeight(FIELD_H - 2);
            boolean visible = row.y - scroll >= 0 && row.y - scroll + row.h <= viewH + 1;
            box.setVisible(visible);
            box.setEditable(visible);
        }
        // 不在本轮行列表里的输入框（例如删掉的数组项）要摘掉，否则残留在界面上。
        boxes.entrySet().removeIf(entry -> {
            boolean keep = false;
            for (Row row : rows) {
                if (row.kind == K_LEAF) {
                    String path = row.pathOverride != null ? row.pathOverride
                            : (row.field == null ? "" : row.field.path());
                    if (entry.getKey().equals(path)) {
                        keep = true;
                        break;
                    }
                }
            }
            if (!keep) {
                this.removeWidget(entry.getValue());
            }
            return !keep;
        });
    }

    /** 列表区高度。 */
    private int listHeight() {
        return PANEL_H - LIST_TOP - STATUS_H - PAD;
    }

    /** 这个字段要不要建输入框（数字 / 文本 / 带候选的文本）。 */
    private boolean needsBox(CfgField field) {
        return switch (field.type()) {
            case INT, DOUBLE, STRING -> true;
            default -> false;
        };
    }

    /** 建一个输入框。 */
    private EditBox createBox(CfgField field, String path) {
        boolean wide = field.multiline();
        EditBox box = new EditBox(this.font, 0, 0, FIELD_W, FIELD_H - 2, Component.literal(labelOf(field)));
        box.setBordered(false);
        box.setTextColor(DnTokens.GLASS_TEXT);
        box.setMaxLength(wide ? MAX_MULTILINE : MAX_TEXT);
        if (field.type() == CfgFieldType.INT || field.type() == CfgFieldType.DOUBLE) {
            box.setFilter(s -> NUMBER_PATTERN.matcher(s).matches());
        }
        box.setValue(CfgSchemaDiff.textOf(CfgJsonPath.get(draft, path)));
        box.setResponder(text -> {
            // 半截输入（空串 / "-" / "." / "-."）不写进草稿：写进去再夹范围会把 -5 变成 0，
            // 玩家接着打字时看到的是被改过的数（旧版踩过）。
            if (text.isEmpty() || "-".equals(text) || ".".equals(text) || "-.".equals(text)) {
                return;
            }
            setValue(field, path, text);
            setStatus(tr("gui.dn.raidcfg.changed", "\u5df2\u6539\uff1a%s = %s", labelOf(field), text),
                    DnTokens.GLASS_TEXT_SECONDARY);
        });
        return box;
    }

    // ================================================================ 渲染

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        this.lastMouseX = mouseX;
        this.lastMouseY = mouseY;

        // 全屏遮罩：世界透出来会让半透明面板糊成一片（用户 m13850 的截图就是这个症状）。
        gg.fill(0, 0, this.width, this.height, DnTokens.GLASS_SCRIM);
        DnConfigChrome.glassPanel(gg, panelX, panelY, PANEL_W, PANEL_H);
        DnConfigChrome.glassHeader(gg, panelX, panelY, PANEL_W, DnConfigChrome.HEADER_BAR_H);

        renderHeader(gg);
        renderToolbar(gg, mouseX, mouseY);
        renderRows(gg, mouseX, mouseY);
        renderStatus(gg);
        renderScrollbar(gg);

        // 输入框最后画（它们要压在自己的底色之上）。
        super.render(gg, mouseX, mouseY, partialTick);
    }

    /** 头部：页标题 + 文件名。 */
    private void renderHeader(GuiGraphics gg) {
        int right = DnConfigChrome.glassTitle(gg, this.font, panelX + 4, panelY,
                PANEL_W - 8, DnConfigChrome.HEADER_BAR_H, Component.literal(pageTitle()));
        if (fileId.isBlank()) {
            return;
        }
        String tag = "[" + fileId + "]";
        int ty = panelY + (DnConfigChrome.HEADER_BAR_H - this.font.lineHeight) / 2 + 1;
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, tag,
                Math.max(24, panelX + PANEL_W - 10 - right)), right + 6, ty,
                DnTokens.GLASS_TEXT_SECONDARY, false);
    }

    /** 工具行：选文件（多文件页才有）/ 重新加载 / 保存。 */
    private void renderToolbar(GuiGraphics gg, int mouseX, int mouseY) {
        int y = panelY + 36;
        int x = panelX + PAD;
        if (CfgSchemaProvider.needsFileChoice(fileIds)) {
            drawButton(gg, x, y, 110, BTN_H, tr("gui.dn.cfg.select_file", "\u9009\u6587\u4ef6"),
                    DnConfigChrome.inRect(mouseX, mouseY, x, y, 110, BTN_H), true);
            x += 114;
        }
        drawButton(gg, x, y, 60, BTN_H, tr("gui.dn.raidcfg.reload", "\u91cd\u65b0\u52a0\u8f7d"),
                DnConfigChrome.inRect(mouseX, mouseY, x, y, 60, BTN_H), true);
        x += 64;
        drawButton(gg, x, y, 60, BTN_H, tr("gui.dn.raidcfg.save", "\u4fdd\u5b58"),
                DnConfigChrome.inRect(mouseX, mouseY, x, y, 60, BTN_H), schema != null);
    }

    /** 行列表（带裁剪与滚动）。 */
    private void renderRows(GuiGraphics gg, int mouseX, int mouseY) {
        int viewTop = panelY + LIST_TOP;
        int viewH = listHeight();
        gg.enableScissor(panelX + 2, viewTop, panelX + PANEL_W - 2, viewTop + viewH);
        try {
            for (Row row : rows) {
                int ry = viewTop + row.y - scroll;
                if (ry + row.h < viewTop || ry > viewTop + viewH) {
                    continue;
                }
                int rx = panelX + PAD + row.depth * INDENT;
                // 这一行对应世界里的一个对象、且它正被选中：铺一条浅金底 + 左侧金条。
                // 没有这条反馈，玩家点了行之后世界里高亮的那一堆框跟表单对不上号（B12-E）。
                if (isSceneSelected(row)) {
                    gg.fill(panelX + 2, ry, panelX + PANEL_W - 6, ry + row.h, DnTokens.GLASS_CARD_SELECTED);
                    gg.fill(panelX + 2, ry, panelX + 4, ry + row.h, DnTokens.GLASS_ACCENT);
                }
                switch (row.kind) {
                    case K_GROUP -> drawRowText(gg, row.text, rx, ry + 4, DnTokens.GLASS_ACCENT);
                    case K_LIST_HEADER -> drawRowText(gg, row.text, rx, ry + 4, DnTokens.GLASS_ACCENT);
                    case K_EMPTY -> drawRowText(gg, row.text, rx, ry + 3, DnTokens.GLASS_TEXT_FAINT);
                    case K_ELEMENT_HEADER -> {
                        drawRowText(gg, Component.literal("#" + (row.index + 1)), rx, ry + 4,
                                DnTokens.GLASS_TEXT_SECONDARY);
                        drawRemove(gg, rx + 24, ry, row.field, row.index, mouseX, mouseY);
                    }
                    case K_MAP_KEY_HEADER -> {
                        drawRowText(gg, row.text, rx, ry + 4, DnTokens.GLASS_TEXT);
                        drawRemove(gg, rx + this.font.width(plain(row.text.getString())) + 6, ry,
                                row.field, -1, mouseX, mouseY, row.key);
                    }
                    case K_ADD -> drawButton(gg, rx, ry, 72, BTN_H,
                            row.text.getString(),
                            DnConfigChrome.inRect(mouseX, mouseY, rx, ry, 72, BTN_H), true);
                    case K_MAP_ADD -> drawButton(gg, rx, ry, 72, BTN_H,
                            row.text.getString(),
                            DnConfigChrome.inRect(mouseX, mouseY, rx, ry, 72, BTN_H), true);
                    case K_LEAF -> renderLeaf(gg, row, rx, ry, mouseX, mouseY);
                    default -> { }
                }
            }
        } finally {
            gg.disableScissor();
        }
    }

    /** 叶子行：标签 + 控件。 */
    private void renderLeaf(GuiGraphics gg, Row row, int rx, int ry, int mouseX, int mouseY) {
        CfgField field = row.fieldOverride != null ? row.fieldOverride : row.field;
        if (field == null) {
            return;
        }
        // 字典里的标量：左边显示键名，右边是值控件。
        String label = row.pathOverride != null ? row.key : labelOf(field);
        int labelX = rx;
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, label, LABEL_W - 6),
                labelX, ry + 4, DnTokens.GLASS_TEXT_SECONDARY, false);

        int cx = rx + LABEL_W;
        int cy = ry + 1;
        switch (field.type()) {
            case BOOL -> {
                boolean value = CfgJsonPath.getBool(draft,
                        row.pathOverride != null ? row.pathOverride : field.path(), false);
                boolean hover = DnConfigChrome.inRect(mouseX, mouseY, cx, cy, TOGGLE_SIZE, TOGGLE_SIZE);
                // ★ 填充色与边框色必须不同：旧版两者同色时，一排开关打开就连成一片黄，
                // 数不清开了几个（W18 事故，用户 m02470）。不变量由 DnTokenTests 守着。
                DnConfigChrome.glassToggle(gg, cx, cy, TOGGLE_SIZE, value, hover);
                gg.drawString(this.font, value ? tr("gui.dn.cfg.on", "\u5f00") : tr("gui.dn.cfg.off", "\u5173"),
                        cx + TOGGLE_SIZE + 6, ry + 4,
                        value ? DnTokens.GLASS_SUCCESS : DnTokens.GLASS_TEXT_FAINT, false);
            }
            case ENUM -> {
                List<String> options = field.options();
                String current = CfgJsonPath.getString(draft,
                        row.pathOverride != null ? row.pathOverride : field.path(), "");
                boolean hover = DnConfigChrome.inRect(mouseX, mouseY, cx, cy, FIELD_W, FIELD_H);
                drawButton(gg, cx, cy, FIELD_W, FIELD_H,
                        enumLabel(current), hover, !options.isEmpty());
            }
            case INT, DOUBLE, STRING -> {
                // 输入框自绘底色（EditBox 已关掉自带边框）。
                gg.fill(cx, cy, cx + FIELD_W, cy + FIELD_H, DnTokens.GLASS_CARD);
                gg.fill(cx, cy, cx + FIELD_W, cy + 1, DnTokens.GLASS_EDGE_FAINT);
                gg.fill(cx, cy + FIELD_H - 1, cx + FIELD_W, cy + FIELD_H, DnTokens.GLASS_EDGE_FAINT);
                if (field.hasSuggest()) {
                    int ax = cx + FIELD_W - 14;
                    boolean hover = DnConfigChrome.inRect(mouseX, mouseY, ax, cy, 14, FIELD_H);
                    drawButton(gg, ax, cy, 14, FIELD_H, "\u25be", hover, true);
                }
            }
            default -> gg.drawString(this.font, "?", cx, ry + 4,
                    DnTokens.GLASS_TEXT_FAINT, false);
        }

        // 「未设置」标记：草稿里没有这个键 = 走程序默认值。不把默认值填进输入框，
        // 否则分不清「玩家配过」与「程序兜底」——缺失的 stay_seconds 填 0 看起来像
        // 玩家设成 0 秒，实际语义是「没配，用 5」。
        String path = row.pathOverride != null ? row.pathOverride : field.path();
        if (CfgJsonPath.get(baseline, path) == null) {
            int lw = this.font.width(DnConfigChrome.ellipsize(this.font, label, LABEL_W - 6));
            gg.drawString(this.font, "*", labelX + lw + 2, ry + 4, DnTokens.GLASS_TEXT_FAINT, false);
        }
    }

    /**
     * 这一行是否对应「世界里正被选中的那个对象」。
     *
     * <p>用路径前缀判：行是叶子级（{@code extract_points[0].radius}），
     * 对象是元素级（{@code extract_points[0]}），所以只判「行路径以对象路径开头」。</p>
     *
     * @param row 行
     * @return 选中返回 true
     */
    private boolean isSceneSelected(Row row) {
        int selected = com.deltanexus.system.client.scene.ClientConfigScene.selected();
        if (selected < 0) {
            return false;
        }
        String base = com.deltanexus.system.client.scene.ClientConfigScene.fieldOf(selected);
        if (base == null || base.isEmpty()) {
            return false;
        }
        String path = row.pathOverride;
        if (path == null && row.field != null) {
            path = row.field.path();
        }
        if (path == null) {
            return false;
        }
        return path.equals(base) || path.startsWith(base + ".");
    }

    /**
     * 剥掉字符串里的 {@code §x} 颜色码。
     *
     * <p>行文本是历史遗留的带色串（{@code "§6名字"}），玻璃底上颜色由调用方显式给，
     * 串里的旧码会把字重新染成深色版 token 的颜色，在浅底上直接糊掉。</p>
     *
     * @param text 原始文本
     * @return 去色后的文本
     */
    private static String plain(String text) {
        if (text == null || text.indexOf('\u00a7') < 0) {
            return text == null ? "" : text;
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u00a7' && i + 1 < text.length()) {
                i++;
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /** 画一行列表文字（去色 + 截断到面板宽）。 */
    private void drawRowText(GuiGraphics gg, Component text, int x, int y, int color) {
        String label = DnConfigChrome.ellipsize(this.font, plain(text.getString()),
                Math.max(24, panelX + PANEL_W - PAD - x));
        gg.drawString(this.font, label, x, y, color, false);
    }

    /** 状态行。 */
    private void renderStatus(GuiGraphics gg) {
        if (statusText.isEmpty()) {
            return;
        }
        int y = panelY + PANEL_H - STATUS_H + 2;
        gg.drawString(this.font,
                DnConfigChrome.ellipsize(this.font, plain(statusText), PANEL_W - PAD * 2),
                panelX + PAD, y, statusColor, false);
    }

    /** 滚动条。 */
    private void renderScrollbar(GuiGraphics gg) {
        int viewH = listHeight();
        if (contentH <= viewH) {
            return;
        }
        int barX = panelX + PANEL_W - 6;
        int top = panelY + LIST_TOP;
        DnConfigChrome.glassScrollbar(gg, barX, top, viewH, contentH, scroll, draggingBar);
    }

    /** 一枚自绘按钮（玻璃风，与其它配置页同款）。 */
    private void drawButton(GuiGraphics gg, int x, int y, int w, int h, String label,
                            boolean hover, boolean active) {
        DnConfigChrome.glassButton(gg, this.font, x, y, w, h,
                Component.literal(plain(label)), hover, active);
    }

    /** 删除按钮（数组项 / 字典键）。 */
    private void drawRemove(GuiGraphics gg, int x, int y, CfgField container, int index,
                            int mouseX, int mouseY) {
        drawRemove(gg, x, y, container, index, mouseX, mouseY, "");
    }

    private void drawRemove(GuiGraphics gg, int x, int y, CfgField container, int index,
                            int mouseX, int mouseY, String key) {
        boolean hover = DnConfigChrome.inRect(mouseX, mouseY, x, y + 1, 14, FIELD_H);
        gg.fill(x, y + 1, x + 14, y + 1 + FIELD_H,
                hover ? DnTokens.GLASS_DANGER : DnTokens.GLASS_CARD);
        gg.renderOutline(x, y + 1, 14, FIELD_H, hover ? DnTokens.GLASS_DANGER : DnTokens.GLASS_EDGE);
        gg.drawString(this.font, "\u2715", x + 4, y + 4,
                hover ? DnTokens.GLASS_BUTTON_HOVER_TEXT : DnTokens.GLASS_TEXT_SECONDARY, false);
    }

    // ================================================================ 输入

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int mx = (int) mouseX;
        int my = (int) mouseY;

        // 滚动条
        if (contentH > listHeight()) {
            int barX = panelX + PANEL_W - 6;
            int top = panelY + LIST_TOP;
            int viewH = listHeight();
            int thumbH = DnConfigChrome.thumbHeight(viewH, contentH, 12);
            int thumbY = DnConfigChrome.thumbY(top, viewH, thumbH, scroll, contentH - viewH);
            if (DnConfigChrome.inRect(mouseX, mouseY, barX, thumbY, 5, thumbH)) {
                draggingBar = true;
                dragStartY = my;
                dragStartScroll = scroll;
                return true;
            }
        }

        // 工具行
        if (handleToolbar(mx, my)) {
            return true;
        }

        // 列表区内的行
        int viewTop = panelY + LIST_TOP;
        if (my >= viewTop && my < viewTop + listHeight()) {
            for (Row row : rows) {
                int ry = viewTop + row.y - scroll;
                if (my < ry || my >= ry + row.h) {
                    continue;
                }
                if (handleRowClick(row, mx, my, ry)) {
                    return true;
                }
            }
        }
        // 交给输入框（点进去聚焦、点别处失焦）。
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** 工具行命中。 */
    private boolean handleToolbar(int mx, int my) {
        int y = panelY + 36;
        int x = panelX + PAD;
        if (CfgSchemaProvider.needsFileChoice(fileIds)) {
            if (DnConfigChrome.inRect(mx, my, x, y, 110, BTN_H)) {
                CfgFilePickerScreen.open(pageId, fileIds, picked -> switchFile(pageId, picked));
                return true;
            }
            x += 114;
        }
        if (DnConfigChrome.inRect(mx, my, x, y, 60, BTN_H)) {
            request();
            return true;
        }
        x += 64;
        if (DnConfigChrome.inRect(mx, my, x, y, 60, BTN_H)) {
            save();
            return true;
        }
        return false;
    }

    /**
     * 把「点中的这一行」映射到世界里的一个对象（B12-E）。
     *
     * <p><b>为什么要按路径前缀匹配</b>：表单里的行路径是叶子级的
     * （{@code extract_points[0].radius}），而世界对象是元素级的（{@code extract_points[0]}）。
     * 服务端下发的 {@link com.deltanexus.system.client.scene.ClientConfigScene#objectOf(String)}
     * 会先精确匹配、再按 {@code path + "."} 前缀回退，所以这里直接把行路径交出去即可。</p>
     *
     * @param row 被点中的行
     */
    private void selectSceneObject(Row row) {
        String path = row.pathOverride;
        if (path == null && row.field != null) {
            path = row.field.path();
        }
        if (path == null || path.isEmpty()) {
            return;
        }
        com.deltanexus.system.client.scene.ClientConfigScene.select(
                com.deltanexus.system.client.scene.ClientConfigScene.objectOf(path));
    }

    /** 单行命中。 */
    private boolean handleRowClick(Row row, int mx, int my, int ry) {
        int rx = panelX + PAD + row.depth * INDENT;
        // 点行 = 在世界里高亮它对应的那个东西（B12-E）。放在所有分支之前：
        // 「选中」和「按到按钮」是两件事，点空白处也该能选中，否则密集场景里选不中想要的点。
        selectSceneObject(row);
        switch (row.kind) {
            case K_ADD -> {
                if (DnConfigChrome.inRect(mx, my, rx, ry, 72, BTN_H)) {
                    PacketHandler.sendToServer(new C2SCfgArrayPacket(pageId, fileId, row.field.path(), -1, ""));
                    waiting = true;
                    setStatus(tr("gui.dn.cfg.status.adding_item", "\u6b63\u5728\u65b0\u589e\u2026"),
                            DnTokens.GLASS_TEXT_SECONDARY);
                    return true;
                }
            }
            case K_MAP_ADD -> {
                if (DnConfigChrome.inRect(mx, my, rx, ry, 72, BTN_H)) {
                    PacketHandler.sendToServer(new C2SCfgArrayPacket(pageId, fileId,
                            row.field.path(), -1, nextPlaceholderKey(row.field)));
                    waiting = true;
                    setStatus(tr("gui.dn.cfg.status.adding_key", "\u6b63\u5728\u65b0\u589e\u952e\u2026"),
                            DnTokens.GLASS_TEXT_SECONDARY);
                    return true;
                }
            }
            case K_ELEMENT_HEADER -> {
                if (DnConfigChrome.inRect(mx, my, rx + 24, ry + 1, 14, FIELD_H)) {
                    PacketHandler.sendToServer(new C2SCfgArrayPacket(pageId, fileId,
                            row.field.path(), row.index, ""));
                    waiting = true;
                    setStatus(tr("gui.dn.cfg.status.deleting_item", "\u6b63\u5728\u5220\u9664\u7b2c %s \u9879\u2026",
                            row.index + 1), DnTokens.GLASS_TEXT_SECONDARY);
                    return true;
                }
            }
            case K_MAP_KEY_HEADER -> {
                int keyW = this.font.width(row.key);
                if (DnConfigChrome.inRect(mx, my, rx + keyW + 6, ry + 1, 14, FIELD_H)) {
                    PacketHandler.sendToServer(new C2SCfgArrayPacket(pageId, fileId,
                            row.field.path(), -1, row.key));
                    waiting = true;
                    setStatus(tr("gui.dn.cfg.status.deleting_key", "\u6b63\u5728\u5220\u9664\u952e %s\u2026", row.key),
                            DnTokens.GLASS_TEXT_SECONDARY);
                    return true;
                }
            }
            case K_LEAF -> {
                return handleLeafClick(row, mx, my, rx, ry);
            }
            default -> {
                return false;
            }
        }
        return false;
    }

    /** 叶子控件命中（开关 / 枚举 / 候选箭头）。 */
    private boolean handleLeafClick(Row row, int mx, int my, int rx, int ry) {
        CfgField field = row.fieldOverride != null ? row.fieldOverride : row.field;
        if (field == null) {
            return false;
        }
        String path = row.pathOverride != null ? row.pathOverride : field.path();
        int cx = rx + LABEL_W;
        int cy = ry + 1;
        if (field.type() == CfgFieldType.BOOL) {
            if (DnConfigChrome.inRect(mx, my, cx, cy, TOGGLE_SIZE + 24, TOGGLE_SIZE)) {
                boolean now = CfgJsonPath.getBool(draft, path, false);
                CfgJsonPath.set(draft, path, new com.google.gson.JsonPrimitive(!now));
                setStatus(tr("gui.dn.raidcfg.changed", "\u5df2\u6539\uff1a%s = %s", labelOf(field), !now),
                        DnTokens.GLASS_TEXT_SECONDARY);
                return true;
            }
            return false;
        }
        if (field.type() == CfgFieldType.ENUM) {
            if (DnConfigChrome.inRect(mx, my, cx, cy, FIELD_W, FIELD_H)) {
                cycleEnum(field, path);
                return true;
            }
            return false;
        }
        if (field.hasSuggest() && DnConfigChrome.inRect(mx, my, cx + FIELD_W - 14, cy, 14, FIELD_H)) {
            cycleSuggest(field, path);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (draggingBar) {
            draggingBar = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingBar) {
            int viewH = listHeight();
            int max = Math.max(1, contentH - viewH);
            int thumbH = DnConfigChrome.thumbHeight(viewH, contentH, 12);
            int travel = Math.max(1, viewH - thumbH);
            int delta = (int) mouseY - dragStartY;
            scroll = Math.max(0, Math.min(max, dragStartScroll + delta * max / travel));
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int viewTop = panelY + LIST_TOP;
        if (contentH > listHeight()
                && DnConfigChrome.inRect(mouseX, mouseY, panelX, viewTop, PANEL_W, listHeight())) {
            int max = contentH - listHeight();
            scroll = (int) Math.max(0, Math.min(max, scroll - delta * ROW_H * 2));
            layout();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            // 15期：ESC 退回上一层「设置」；关界面 = 离开配置态，先清世界里的高亮。
            PacketHandler.sendToServer(new C2SConfigScenePacket(""));
            DnHubScreen.open();
            return true;
        }
        for (EditBox box : boxes.values()) {
            if (box.isFocused() && box.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        for (EditBox box : boxes.values()) {
            if (box.isFocused() && box.charTyped(codePoint, modifiers)) {
                return true;
            }
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public void onClose() {
        // 关界面 = 离开配置态，世界里的高亮一并清掉；不清的话玩家关掉表单还会看到
        // 一堆飘着的框，却没有任何东西能说明它们从哪儿来（B12-E）。
        PacketHandler.sendToServer(new C2SConfigScenePacket(""));
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ================================================================ 值操作

    /** 保存：只发改过的叶子。 */
    private void save() {
        if (schema == null) {
            setStatus(tr("gui.dn.raidcfg.noschema", "\u8fd8\u6ca1\u8bfb\u5230\u914d\u7f6e\uff0c\u65e0\u6cd5\u4fdd\u5b58"),
                    DnTokens.GLASS_DANGER);
            return;
        }
        List<CfgSchemaProvider.Edit> edits = CfgSchemaDiff.diff(schema.fields(), baseline, draft);
        if (edits.isEmpty()) {
            setStatus(tr("gui.dn.raidcfg.nochange", "\u6ca1\u6709\u6539\u52a8"), DnTokens.GLASS_TEXT_SECONDARY);
            return;
        }
        setStatus(tr("gui.dn.raidcfg.saving", "\u6b63\u5728\u4fdd\u5b58 %s \u9879\u2026", edits.size()),
                DnTokens.GLASS_TEXT_SECONDARY);
        waiting = true;
        PacketHandler.sendToServer(new C2SCfgEditPacket(pageId, fileId, edits));
    }

    /** 写一个叶子值（带范围夹取）。 */
    private void setValue(CfgField field, String path, String text) {
        JsonElement value = CfgJsonPath.valueOf(field.type(), text);
        if (value == null) {
            return;
        }
        CfgJsonPath.set(draft, path, CfgJsonPath.clamp(field, value));
    }

    /** 枚举循环到下一项。 */
    private void cycleEnum(CfgField field, String path) {
        List<String> options = field.options();
        if (options.isEmpty()) {
            return;
        }
        String current = CfgJsonPath.getString(draft, path, "");
        int index = options.indexOf(current);
        String next = options.get((index + 1) % options.size());
        CfgJsonPath.set(draft, path, new com.google.gson.JsonPrimitive(next));
        if (index < 0 && !current.isEmpty()) {
            // 当前值不在候选里（配置被手改过 / 版本升级后选项变了）：照实说明，
            // 不假装「已改成 X」——玩家得知道自己原来那个值被顶掉了。
            setStatus(tr("gui.dn.cfg.status.enum_stale",
                    "\u5f53\u524d\u503c %s \u4e0d\u5728\u53ef\u9009\u9879\u91cc\uff0c\u70b9\u4e00\u4e0b\u6539\u6210 %s", current, next),
                    DnTokens.GLASS_ACCENT);
        } else {
            setStatus(tr("gui.dn.raidcfg.changed", "\u5df2\u6539\uff1a%s = %s", labelOf(field), next),
                    DnTokens.GLASS_TEXT_SECONDARY);
        }
    }

    /** 候选值循环（带候选的文本字段用箭头切）。 */
    private void cycleSuggest(CfgField field, String path) {
        List<String> options = field.suggest();
        if (options.isEmpty()) {
            return;
        }
        String current = CfgJsonPath.getString(draft, path, "");
        int index = options.indexOf(current);
        String next = options.get((index + 1) % options.size());
        CfgJsonPath.set(draft, path, new com.google.gson.JsonPrimitive(next));
        EditBox box = boxes.get(path);
        if (box != null) {
            box.setValue(next);
        }
        setStatus(tr("gui.dn.raidcfg.changed", "\u5df2\u6539\uff1a%s = %s", labelOf(field), next),
                DnTokens.GLASS_TEXT_SECONDARY);
    }

    /** 字典新增键时的占位键名。 */
    private String nextPlaceholderKey(CfgField field) {
        if (CfgJsonPath.get(draft, field.path() + ".new_key") == null) {
            return "new_key";
        }
        for (int i = 2; i < 1000; i++) {
            if (CfgJsonPath.get(draft, field.path() + ".new_key_" + i) == null) {
                return "new_key_" + i;
            }
        }
        return "new_key_" + System.currentTimeMillis();
    }

    // ================================================================ 文案

    /** 取一条界面文案：优先语言键，缺键时用兜底中文。 */
    private static String tr(String key, String fallback, Object... args) {
        String pattern = DnConfigChrome.text(key, fallback);
        return args.length == 0 ? pattern : String.format(pattern, args);
    }

    /** 页标题：有翻译用翻译，否则用 schema id。 */
    private String pageTitle() {
        if (schema == null) {
            return pageId;
        }
        String translated = Component.translatable(schema.titleKey()).getString();
        return translated.equals(schema.titleKey()) ? schema.id() : translated;
    }

    /**
     * 字段标签。
     *
     * <p>三级回退：字段自己的 labelKey → {@code cfg.field.<key>} 通用键 → 原键名。
     * 中间那一级是 B7 加的：314 个标签键里 204 个就是字段名本身，按字段名回退
     * 省掉逐条补 lang 的活（只补真正需要改叫法的）。</p>
     */
    private String labelOf(CfgField field) {
        if (field.hasLabel()) {
            String translated = Component.translatable(field.labelKey()).getString();
            if (!translated.equals(field.labelKey())) {
                return translated;
            }
        }
        String genericKey = "cfg.field." + field.key();
        String translated = Component.translatable(genericKey).getString();
        if (!translated.equals(genericKey)) {
            return translated;
        }
        return field.key() == null || field.key().isEmpty() ? tr("gui.dn.cfg.root", "\uff08\u6839\uff09") : field.key();
    }

    /** 枚举值文案：{@code cfg.enum.<值>}，没有就用原值。 */
    private String enumLabel(String current) {
        if (current == null || current.isEmpty()) {
            return tr("gui.dn.cfg.enum_empty", "\uff08\u7a7a\uff09");
        }
        String key = "cfg.enum." + current;
        String translated = Component.translatable(key).getString();
        return translated.equals(key) ? current : translated;
    }

    /** 撤离点数组（raid 页专属的提示语）。 */
    private boolean isRaidExtractPoints(CfgField field) {
        return "raid".equals(pageId) && "extract_points".equals(field.key());
    }

    // ================================================================ 内部类型

    /** 一行。 */
    private static final class Row {
        final int kind;
        final int depth;
        final CfgField field;
        final Component text;
        final int index;
        final String key;

        /** 字典里标量行的实际路径与字段（与 {@link #field} 不同时用）。 */
        String pathOverride;
        CfgField fieldOverride;

        int y;
        int h;

        Row(int kind, int depth, CfgField field, Component text, int index, String key) {
            this.kind = kind;
            this.depth = depth;
            this.field = field;
            this.text = text;
            this.index = index;
            this.key = key;
        }
    }
}
