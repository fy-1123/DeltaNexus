package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.deltanexus.system.client.config.ClientCfgState;
import com.deltanexus.system.client.scene.ClientConfigScene;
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

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * 战局「详细配置」页（B15-A，用户 m03549）。
 *
 * <p><b>它和 J 面板的分工</b>：J 面板（{@link MapConfigScreen}）已经覆盖了「看得见摸得着」的那一半——
 * 边界 A/B、出生点增删传送、撤离点增删传送/形状/中心/半径、启用停用删除、队伍数上限、每队人数上限。
 * 这一页<b>只放 J 面板没有的项</b>：时长、无敌时间、出生策略、刷兵六键、人机填充、
 * 中途加入、死亡重返、准入价值、队伍下限与排队、多开、背包规则、钩子命令、队伍专属撤离点。
 *
 * <p>用户 m03549 的原话是「如果那一套就可以满足，那我为什么要改呢」——
 * 所以这里<b>刻意不重复</b> J 面板已经能改的字段（{@link #SKIP_FIELDS} /
 * {@link #SKIP_TEAM_CHILDREN}），而不是把整份 {@code CfgSchemas.raid()} 再渲染一遍。</p>
 *
 * <p><b>为什么不用 {@link DnConfigScreen}</b>：那是暗色主题 + 固定 400×300 的通用渲染器，
 * 直接套过来就又是「P 键那一套」。这一页按 TACZ-CS 的白透玻璃自绘
 * （{@link DnConfigChrome#glassPanel} / {@link DnConfigChrome#glassButton}），
 * 与 J 面板是同一套视觉。</p>
 *
 * <p><b>数据流</b>：与通用编辑器一致——{@link ClientConfigCommand} 发
 * {@link C2SCfgRequestPacket} → 服务端回快照写 {@link ClientCfgState} → 本页 {@link #tick()}
 * 比对 {@code version()} 后重建草稿。保存发 {@link C2SCfgEditPacket}，数组/字典增删发
 * {@link C2SCfgArrayPacket}；服务端无论成败都回新快照，界面永远显示磁盘真值。</p>
 */
public class RaidDetailConfigScreen extends Screen {

    // ================================================================ 几何

    /** 面板宽（够放 168 标签 + 190 控件 + 缩进）。 */
    private static final int PANEL_W = 580;

    /** 面板高。 */
    private static final int PANEL_H = 350;

    /** 内边距。 */
    private static final int PAD = 10;

    /** 标题带高（与 J 面板同一节奏）。 */
    private static final int HEADER_H = DnConfigChrome.HEADER_BAR_H;

    /** 工具行顶（相对面板）。 */
    private static final int TOOL_TOP = 30;

    /** 列表区顶（相对面板）。 */
    private static final int LIST_TOP = 52;

    /** 状态行高。 */
    private static final int STATUS_H = 18;

    /** 标签列宽。 */
    private static final int LABEL_W = 168;

    /** 控件列宽。 */
    private static final int FIELD_W = 190;

    /** 控件高。 */
    private static final int FIELD_H = 14;

    /** 开关边长。 */
    private static final int TOGGLE_SIZE = 12;

    /** 每级缩进。 */
    private static final int INDENT = 8;

    /** 普通行高。 */
    private static final int ROW_H = 17;

    /** 空提示行高。 */
    private static final int HINT_H = 15;

    /** 按钮高。 */
    private static final int BTN_H = 16;

    /** 单行文本上限。 */
    private static final int MAX_TEXT = 256;

    /** 数字输入框允许字符（真正的范围夹取在服务端）。 */
    private static final Pattern NUMBER_PATTERN = Pattern.compile("-?[0-9]*\\.?[0-9]*");

    /**
     * J 面板已经能改、这一页<b>不再重复</b>的顶层字段。
     *
     * <p>漏一个就是把用户刚嫌弃过的重复界面又抄一遍（m03549），所以这份名单与
     * {@link MapConfigScreen} 的按钮行一一对应：{@code set_enabled} → enabled、
     * {@code corner_a/b} → bounds、出生点列 → spawns、撤离点列 → extract_points。</p>
     *
     * <p><b>{@code hooks} 为什么也在这里</b>（用户 m13190 反馈 1 期第 4 条，原话
     * <i>「整个全部不要了，回合钩子」</i>）：{@code hooks} 是「回合钩子」那一组
     * （开局 / 结束 / 中途加入等时机脚本），用户明确表示这一页不要它。
     * 加进 {@code SKIP_FIELDS} 之后整组连标题一起从行列表里消失，
     * 而不是灰掉或只隐藏叶子——灰掉还是会占版面，用户要的是「整个全部不要了」。</p>
     */
    private static final Set<String> SKIP_FIELDS =
            Set.of("enabled", "bounds", "spawns", "extract_points", "hooks");

    /** {@code team} 对象里 J 面板用 ± 按钮改的两项（其余下限 / 排队留在这一页）。 */
    private static final Set<String> SKIP_TEAM_CHILDREN = Set.of("max_teams", "max_size");

    // ================================================================ 行类型

    private static final int K_GROUP = 0;
    private static final int K_LEAF = 1;
    private static final int K_LIST_HEADER = 2;
    private static final int K_EMPTY = 3;
    private static final int K_ELEMENT_HEADER = 4;
    private static final int K_ADD = 5;
    private static final int K_MAP_KEY_HEADER = 6;
    private static final int K_MAP_ADD = 7;

    // ================================================================ 实例状态

    /** 当前战局 id（文件名）。 */
    private final String fileId;

    /** 已渲染到的快照版本（{@code -1} = 还没渲染过）。 */
    private int renderedVersion = -1;

    /** 行列表。 */
    private final List<Row> rows = new ArrayList<>();

    /** 叶子行的输入框（路径 → 控件）。 */
    private final Map<String, EditBox> boxes = new LinkedHashMap<>();

    /** 完整 schema（diff 用）。 */
    private CfgSchema schema;

    /** 过滤后的字段树（只含这一页要显示的）。 */
    private List<CfgField> shown = List.of();

    /** 草稿。 */
    private JsonObject draft = new JsonObject();

    /** 基线（用于算 diff）。 */
    private JsonObject baseline = new JsonObject();

    /** 状态行文字。 */
    private String statusText = "";

    /** 是否在等回包。 */
    private boolean waiting = true;

    /** 列表滚动偏移。 */
    private int scroll;

    /** 内容总高。 */
    private int contentH;

    /** 正在拖滚动条。 */
    private boolean draggingBar;
    private int dragStartY;
    private int dragStartScroll;

    private int panelX;
    private int panelY;

    public RaidDetailConfigScreen(String fileId) {
        super(Component.translatableWithFallback("gui.dn.raidcfg.title", "战局详细配置"));
        this.fileId = fileId == null ? "" : fileId.trim();
    }

    // ================================================================ 静态入口

    /** 打开某个战局的详细配置页。 */
    public static void open(String fileId) {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new RaidDetailConfigScreen(fileId));
    }

    /** 请求一份快照（进页面时 / 点「重新加载」时）。 */
    private void request() {
        waiting = true;
        statusText = "";
        PacketHandler.sendToServer(new C2SCfgRequestPacket("raid", fileId));
    }

    // ================================================================ 生命周期

    @Override
    protected void init() {
        super.init();
        panelX = (this.width - PANEL_W) / 2;
        panelY = (this.height - PANEL_H) / 2;
        rebuild();
        request();
        syncScene();
    }

    /**
     * 让世界里的高亮跟着这个战局走。
     *
     * <p>与 {@link DnConfigScreen} 同一条链路：场景 id 是 {@code raid:<id>}，
     * 服务端会把该战局的出生点与撤离点框出来，玩家一边改时长一边能看见改的是哪张图。</p>
     */
    private void syncScene() {
        PacketHandler.sendToServer(new C2SConfigScenePacket(
                fileId.isBlank() ? "" : ConfigSceneService.SCENE_RAID_PREFIX + fileId));
    }

    @Override
    public void tick() {
        super.tick();
        if (ClientCfgState.received() && ClientCfgState.version() != renderedVersion) {
            applySnapshot();
        }
    }

    /** 把快照接到草稿上。 */
    private void applySnapshot() {
        renderedVersion = ClientCfgState.version();
        waiting = false;
        schema = CfgSchemaJson.decode(ClientCfgState.schema());
        baseline = ClientCfgState.values().deepCopy();
        draft = ClientCfgState.values().deepCopy();
        shown = schema == null ? List.of() : visibleFields(schema.fields());
        List<String> errors = ClientCfgState.errors();
        if (!errors.isEmpty()) {
            statusText = "\u00a7c" + String.join("\uff1b", errors);
        } else {
            statusText = "\u00a77" + DnConfigChrome.text("gui.dn.raidcfg.hint",
                    "只放地图面板没覆盖的项 · 改完点「保存」");
        }
        rebuild();
    }

    /**
     * 过滤出这一页该显示的字段。
     *
     * <p>按<b>路径</b>而不是按 key 过滤：{@code team} 下的 {@code max_teams} 与顶层的
     * 其它字段可能有同名 key，路径是唯一的。</p>
     */
    private static List<CfgField> visibleFields(List<CfgField> all) {
        List<CfgField> out = new ArrayList<>();
        for (CfgField field : all) {
            if (SKIP_FIELDS.contains(field.path())) {
                continue;
            }
            if ("team".equals(field.path()) && field.type() == CfgFieldType.OBJECT) {
                List<CfgField> kids = new ArrayList<>();
                for (CfgField child : field.children()) {
                    if (!SKIP_TEAM_CHILDREN.contains(child.key())) {
                        kids.add(child);
                    }
                }
                out.add(CfgField.object(field.key(), field.path(), field.labelKey(),
                        field.hintKey(), kids));
                continue;
            }
            out.add(field);
        }
        return out;
    }

    // ================================================================ 建行

    /** 重建行列表与输入框。 */
    private void rebuild() {
        this.clearWidgets();
        boxes.clear();
        rows.clear();
        scroll = 0;

        if (shown.isEmpty()) {
            rows.add(new Row(K_EMPTY, 0, null,
                    Component.translatableWithFallback(waiting ? "gui.dn.raidcfg.reading"
                            : "gui.dn.raidcfg.nodata",
                            waiting ? "正在读取…" : "这个战局没有可编辑字段"), -1, ""));
            layout();
            return;
        }
        for (CfgField field : shown) {
            appendField(field, 0);
        }
        layout();
    }

    /** 递归铺一个字段。 */
    private void appendField(CfgField field, int depth) {
        switch (field.type()) {
            case OBJECT -> {
                if (field.children().isEmpty()) {
                    rows.add(new Row(K_LEAF, depth, field, null, -1, ""));
                } else {
                    rows.add(new Row(K_GROUP, depth, null, Component.literal(labelOf(field)), -1, ""));
                    for (CfgField child : field.children()) {
                        // ★ 必须 descend 重算路径：子字段声明路径带 `<id>` 这类占位符。
                        appendField(CfgJsonPath.descend(child, field.path()), depth + 1);
                    }
                }
            }
            case LIST -> appendList(field, depth);
            case MAP -> appendMap(field, depth);
            default -> rows.add(new Row(K_LEAF, depth, field, null, -1, ""));
        }
    }

    /** 数组（只有 commandList 走这里：spawner_groups / bot_pool / hooks.*）。 */
    private void appendList(CfgField field, int depth) {
        int count = CfgJsonPath.arraySize(draft, field.path());
        rows.add(new Row(K_LIST_HEADER, depth, field,
                Component.literal(labelOf(field) + "  (" + count + ")"), -1, ""));
        if (count == 0) {
            rows.add(new Row(K_EMPTY, depth + 1, null,
                    Component.translatableWithFallback("gui.dn.cfg.empty.list", "（空）"), -1, ""));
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
        rows.add(new Row(K_ADD, depth, field,
                Component.translatableWithFallback("gui.dn.raidcfg.additem", "+ 新增一项"), -1, ""));
    }

    /** 字典（team_extract_points：键 → 撤离点 id 数组）。 */
    private void appendMap(CfgField field, int depth) {
        List<String> keys = CfgJsonPath.mapKeys(draft, field.path());
        rows.add(new Row(K_LIST_HEADER, depth, field,
                Component.literal(labelOf(field) + "  (" + keys.size() + ")"), -1, ""));
        if (keys.isEmpty()) {
            rows.add(new Row(K_EMPTY, depth + 1, null,
                    Component.translatableWithFallback("gui.dn.cfg.empty.map", "（空）"), -1, ""));
        }
        CfgField value = field.element();
        for (String key : keys) {
            String childPath = field.path().isEmpty() ? key : field.path() + "." + key;
            rows.add(new Row(K_MAP_KEY_HEADER, depth, field, Component.literal(key), -1, key));
            if (value.type() == CfgFieldType.OBJECT && !value.children().isEmpty()) {
                for (CfgField child : value.children()) {
                    appendField(CfgJsonPath.descend(child, childPath), depth + 1);
                }
            } else if (value.type() == CfgFieldType.LIST || value.type() == CfgFieldType.MAP) {
                appendField(CfgJsonPath.descend(value, childPath), depth + 1);
            } else {
                CfgField rebased = CfgJsonPath.descend(value, childPath);
                Row row = new Row(K_LEAF, depth, field, null, -1, key);
                row.pathOverride = rebased.path();
                row.fieldOverride = rebased;
                rows.add(row);
            }
        }
        rows.add(new Row(K_MAP_ADD, depth, field,
                Component.translatableWithFallback("gui.dn.raidcfg.addkey", "+ 新增键"), -1, ""));
    }

    // ================================================================ 布局

    /** 按行类型累加 y，并摆输入框、按视口显隐。 */
    private void layout() {
        int y = 0;
        for (Row row : rows) {
            row.y = y;
            row.h = row.kind == K_EMPTY ? HINT_H
                    : (row.kind == K_ADD || row.kind == K_MAP_ADD) ? ROW_H + 2
                    : ROW_H;
            y += row.h;
        }
        contentH = y;

        int viewTop = panelY + LIST_TOP;
        int viewH = listHeight();
        int maxScroll = Math.max(0, contentH - viewH);
        scroll = Math.max(0, Math.min(scroll, maxScroll));

        for (Row row : rows) {
            if (row.kind != K_LEAF) {
                continue;
            }
            CfgField field = fieldOf(row);
            if (field == null || !needsBox(field)) {
                continue;
            }
            String path = pathOf(row);
            EditBox box = boxes.get(path);
            if (box == null) {
                box = createBox(field, path);
                boxes.put(path, box);
                addRenderableWidget(box);
            }
            int boxX = panelX + PAD + row.depth * INDENT + LABEL_W;
            int boxY = viewTop + row.y - scroll + 1;
            box.setX(boxX);
            box.setY(boxY);
            box.setWidth(FIELD_W - 2);
            box.setHeight(FIELD_H - 2);
            boolean visible = row.y - scroll >= 0 && row.y - scroll + row.h <= viewH + 1;
            box.setVisible(visible);
            box.setEditable(visible);
        }
        // 不在本轮行表里的输入框（删掉的数组项）要摘掉，否则残留在界面上。
        Set<String> live = new LinkedHashSet<>();
        for (Row row : rows) {
            if (row.kind == K_LEAF) {
                live.add(pathOf(row));
            }
        }
        boxes.entrySet().removeIf(entry -> {
            boolean keep = live.contains(entry.getKey());
            if (!keep) {
                this.removeWidget(entry.getValue());
            }
            return !keep;
        });
    }

    /** 列表区高度。 */
    private int listHeight() {
        return PANEL_H - LIST_TOP - STATUS_H;
    }

    /** 这一行要不要建输入框。 */
    private boolean needsBox(CfgField field) {
        return field.type() == CfgFieldType.INT
                || field.type() == CfgFieldType.DOUBLE
                || field.type() == CfgFieldType.STRING;
    }

    /** 建一个输入框。 */
    private EditBox createBox(CfgField field, String path) {
        EditBox box = new EditBox(this.font, 0, 0, FIELD_W - 2, FIELD_H - 2,
                Component.literal(labelOf(field)));
        box.setBordered(false);
        box.setTextColor(DnTokens.GLASS_TEXT);
        box.setTextColorUneditable(DnTokens.GLASS_TEXT_FAINT);
        box.setMaxLength(MAX_TEXT);
        if (field.type() == CfgFieldType.INT || field.type() == CfgFieldType.DOUBLE) {
            box.setFilter(s -> NUMBER_PATTERN.matcher(s).matches());
        }
        box.setValue(CfgSchemaDiff.textOf(CfgJsonPath.get(draft, path)));
        box.setResponder(text -> {
            // 半截输入不写进草稿：写进去再夹范围会把 -5 变成 0（旧编辑器踩过）。
            if (text.isEmpty() || "-".equals(text) || ".".equals(text) || "-.".equals(text)) {
                return;
            }
            setValue(field, path, text);
            statusText = "\u00a77" + DnConfigChrome.text("gui.dn.raidcfg.changed", "已改：%s = %s")
                    .formatted(labelOf(field), text);
        });
        return box;
    }

    // ================================================================ 渲染

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        renderBackground(gg);
        // 玻璃面板是浅色，再压一层暗幕，大白天/雪原上才不刺眼（与 J 面板同一处理）。
        gg.fill(0, 0, this.width, this.height, DnTokens.GLASS_SCRIM);

        DnConfigChrome.glassPanel(gg, panelX, panelY, PANEL_W, PANEL_H);
        DnConfigChrome.glassHeader(gg, panelX, panelY, PANEL_W, HEADER_H);
        DnConfigChrome.glassTitle(gg, this.font, panelX, panelY, PANEL_W, HEADER_H,
                Component.literal(DnConfigChrome.text("gui.dn.raidcfg.title", "战局详细配置")
                        + (fileId.isBlank() ? "" : "  ·  " + fileId)));

        renderBackButton(gg, mouseX, mouseY);
        renderToolbar(gg, mouseX, mouseY);
        renderRows(gg, mouseX, mouseY);
        renderStatus(gg);
        renderScrollbar(gg);

        // 输入框最后画（压在自绘底色之上）。
        super.render(gg, mouseX, mouseY, partialTick);
    }

    /** 标题带右侧的返回按钮。 */
    private void renderBackButton(GuiGraphics gg, int mouseX, int mouseY) {
        int w = 52;
        int x = panelX + PANEL_W - w - PAD;
        int y = panelY + (HEADER_H - BTN_H) / 2;
        DnConfigChrome.glassButton(gg, this.font, x, y, w, BTN_H,
                Component.translatableWithFallback("gui.dn.raidcfg.back", "返回"),
                DnConfigChrome.inRect(mouseX, mouseY, x, y, w, BTN_H), true);
    }

    /** 工具行：重新加载 / 保存。 */
    private void renderToolbar(GuiGraphics gg, int mouseX, int mouseY) {
        int y = panelY + TOOL_TOP;
        int x = panelX + PAD;
        DnConfigChrome.glassButton(gg, this.font, x, y, 76, BTN_H,
                Component.translatableWithFallback("gui.dn.raidcfg.reload", "重新加载"),
                DnConfigChrome.inRect(mouseX, mouseY, x, y, 76, BTN_H), true);
        x += 80;
        DnConfigChrome.glassButton(gg, this.font, x, y, 76, BTN_H,
                Component.translatableWithFallback("gui.dn.raidcfg.save", "保存"),
                DnConfigChrome.inRect(mouseX, mouseY, x, y, 76, BTN_H), !shown.isEmpty());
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
                if (isSceneSelected(row)) {
                    gg.fill(panelX + 2, ry, panelX + PANEL_W - 8, ry + row.h, DnTokens.GLASS_CARD_SELECTED);
                }
                switch (row.kind) {
                    case K_GROUP -> drawGroup(gg, row, rx, ry);
                    case K_LIST_HEADER -> {
                        gg.fill(rx, ry + 3, rx + 2, ry + ROW_H - 4, DnTokens.GLASS_ACCENT);
                        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font,
                                row.text.getString(), PANEL_W - PAD * 2 - 8),
                                rx + 7, ry + 4, DnTokens.GLASS_ACCENT, false);
                    }
                    case K_EMPTY -> gg.drawString(this.font,
                            DnConfigChrome.ellipsize(this.font, row.text.getString(), PANEL_W - 40),
                            rx, ry + 3, DnTokens.GLASS_TEXT_FAINT, false);
                    case K_ELEMENT_HEADER -> {
                        gg.drawString(this.font, "#" + (row.index + 1), rx, ry + 4,
                                DnTokens.GLASS_TEXT_SECONDARY, false);
                        drawRemove(gg, rx + 22, ry, mouseX, mouseY);
                    }
                    case K_MAP_KEY_HEADER -> {
                        String key = row.key == null ? "" : row.key;
                        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, key, LABEL_W),
                                rx, ry + 4, DnTokens.GLASS_TEXT_SECONDARY, false);
                        drawRemove(gg, rx + this.font.width(key) + 8, ry, mouseX, mouseY);
                    }
                    case K_ADD, K_MAP_ADD -> DnConfigChrome.glassButton(gg, this.font, rx, ry, 84, BTN_H,
                            row.text, DnConfigChrome.inRect(mouseX, mouseY, rx, ry, 84, BTN_H), true);
                    case K_LEAF -> renderLeaf(gg, row, rx, ry, mouseX, mouseY);
                    default -> { }
                }
            }
        } finally {
            gg.disableScissor();
        }
    }

    /** 分组标题（左侧金条 + 次级字 + 右侧发丝线）。 */
    private void drawGroup(GuiGraphics gg, Row row, int rx, int ry) {
        gg.fill(rx, ry + 3, rx + 2, ry + ROW_H - 4, DnTokens.GLASS_ACCENT);
        String label = DnConfigChrome.ellipsize(this.font, row.text.getString(), PANEL_W - 60);
        int tx = rx + 7;
        gg.drawString(this.font, label, tx, ry + 4, DnTokens.GLASS_TEXT_SECONDARY, false);
        int lineX = tx + this.font.width(label) + 6;
        int lineY = ry + 4 + this.font.lineHeight / 2;
        if (lineX < panelX + PANEL_W - PAD) {
            gg.fill(lineX, lineY, panelX + PANEL_W - PAD, lineY + 1, DnTokens.GLASS_EDGE_FAINT);
        }
    }

    /** 叶子行：标签 + 控件。 */
    private void renderLeaf(GuiGraphics gg, Row row, int rx, int ry, int mouseX, int mouseY) {
        CfgField field = fieldOf(row);
        if (field == null) {
            return;
        }
        String path = pathOf(row);
        String label = row.pathOverride != null && row.key != null ? row.key : labelOf(field);
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, label, LABEL_W - 8),
                rx, ry + 4, DnTokens.GLASS_TEXT, false);

        int cx = rx + LABEL_W;
        int cy = ry + 1;
        switch (field.type()) {
            case BOOL -> {
                boolean value = CfgJsonPath.getBool(draft, path, false);
                boolean hover = DnConfigChrome.inRect(mouseX, mouseY, cx, cy, TOGGLE_SIZE, TOGGLE_SIZE);
                DnConfigChrome.toggle(gg, cx, cy, TOGGLE_SIZE, value, hover);
                gg.drawString(this.font,
                        Component.translatableWithFallback(value ? "gui.dn.raidcfg.on" : "gui.dn.raidcfg.off",
                                value ? "开" : "关").getString(),
                        cx + TOGGLE_SIZE + 6, ry + 4, DnTokens.GLASS_TEXT_SECONDARY, false);
            }
            case ENUM -> {
                String current = CfgJsonPath.getString(draft, path, "");
                boolean hover = DnConfigChrome.inRect(mouseX, mouseY, cx, cy, FIELD_W, FIELD_H);
                DnConfigChrome.glassButton(gg, this.font, cx, cy, FIELD_W, FIELD_H,
                        Component.literal(enumLabel(current)), hover, !field.options().isEmpty());
            }
            case INT, DOUBLE, STRING -> {
                // 输入框自绘底色（EditBox 已关掉自带边框）。
                gg.fill(cx, cy, cx + FIELD_W, cy + FIELD_H, DnTokens.GLASS_BUTTON);
                gg.renderOutline(cx, cy, FIELD_W, FIELD_H, DnTokens.GLASS_EDGE);
            }
            default -> gg.drawString(this.font, "?", cx, ry + 4, DnTokens.GLASS_TEXT_FAINT, false);
        }

        // 基线里没有这个键 = 走程序默认值，标一个 * 区分「玩家配过」与「程序兜底」。
        if (CfgJsonPath.get(baseline, path) == null) {
            int lw = this.font.width(DnConfigChrome.ellipsize(this.font, label, LABEL_W - 8));
            gg.drawString(this.font, "*", rx + lw + 2, ry + 4, DnTokens.GLASS_TEXT_FAINT, false);
        }
    }

    /** 删除按钮（数组项 / 字典键）。 */
    private void drawRemove(GuiGraphics gg, int x, int y, int mouseX, int mouseY) {
        boolean hover = DnConfigChrome.inRect(mouseX, mouseY, x, y + 1, 14, FIELD_H);
        gg.fill(x, y + 1, x + 14, y + 1 + FIELD_H,
                hover ? DnTokens.GLASS_DANGER : DnTokens.GLASS_BUTTON);
        gg.drawString(this.font, "x", x + 4, y + 4,
                hover ? DnTokens.GLASS_TEXT : DnTokens.GLASS_TEXT_FAINT, false);
    }

    /** 状态行。 */
    private void renderStatus(GuiGraphics gg) {
        if (statusText.isEmpty()) {
            return;
        }
        gg.drawString(this.font,
                DnConfigChrome.ellipsize(this.font, statusText, PANEL_W - PAD * 2),
                panelX + PAD, panelY + PANEL_H - STATUS_H + 5, DnTokens.GLASS_TEXT_SECONDARY, false);
    }

    /** 滚动条。 */
    private void renderScrollbar(GuiGraphics gg) {
        int viewH = listHeight();
        if (contentH <= viewH) {
            return;
        }
        DnConfigChrome.scrollbar(gg, panelX + PANEL_W - 7, panelY + LIST_TOP, viewH,
                contentH, scroll, draggingBar);
    }

    // ================================================================ 输入

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int mx = (int) mouseX;
        int my = (int) mouseY;

        // 返回
        int backW = 52;
        int backX = panelX + PANEL_W - backW - PAD;
        int backY = panelY + (HEADER_H - BTN_H) / 2;
        if (DnConfigChrome.inRect(mouseX, mouseY, backX, backY, backW, BTN_H)) {
            this.onClose();
            return true;
        }

        // 滚动条
        int viewH = listHeight();
        if (contentH > viewH) {
            int barX = panelX + PANEL_W - 7;
            int top = panelY + LIST_TOP;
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
        int ty = panelY + TOOL_TOP;
        int tx = panelX + PAD;
        if (DnConfigChrome.inRect(mouseX, mouseY, tx, ty, 76, BTN_H)) {
            request();
            return true;
        }
        if (DnConfigChrome.inRect(mouseX, mouseY, tx + 80, ty, 76, BTN_H) && !shown.isEmpty()) {
            save();
            return true;
        }

        // 列表区
        int viewTop = panelY + LIST_TOP;
        if (my >= viewTop && my < viewTop + viewH) {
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
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** 单行命中。 */
    private boolean handleRowClick(Row row, int mx, int my, int ry) {
        int rx = panelX + PAD + row.depth * INDENT;
        // 点行 = 在世界里高亮它对应的对象（与通用编辑器同一约定）。
        selectSceneObject(row);
        switch (row.kind) {
            case K_ADD -> {
                if (DnConfigChrome.inRect(mx, my, rx, ry, 84, BTN_H)) {
                    PacketHandler.sendToServer(new C2SCfgArrayPacket("raid", fileId,
                            row.field.path(), -1, ""));
                    waiting = true;
                    statusText = "\u00a77...";
                    return true;
                }
            }
            case K_MAP_ADD -> {
                if (DnConfigChrome.inRect(mx, my, rx, ry, 84, BTN_H)) {
                    PacketHandler.sendToServer(new C2SCfgArrayPacket("raid", fileId,
                            row.field.path(), -1, nextPlaceholderKey(row.field)));
                    waiting = true;
                    statusText = "\u00a77...";
                    return true;
                }
            }
            case K_ELEMENT_HEADER -> {
                if (DnConfigChrome.inRect(mx, my, rx + 22, ry + 1, 14, FIELD_H)) {
                    PacketHandler.sendToServer(new C2SCfgArrayPacket("raid", fileId,
                            row.field.path(), row.index, ""));
                    waiting = true;
                    statusText = "\u00a77...";
                    return true;
                }
            }
            case K_MAP_KEY_HEADER -> {
                int keyW = this.font.width(row.key == null ? "" : row.key);
                if (DnConfigChrome.inRect(mx, my, rx + keyW + 8, ry + 1, 14, FIELD_H)) {
                    PacketHandler.sendToServer(new C2SCfgArrayPacket("raid", fileId,
                            row.field.path(), -1, row.key));
                    waiting = true;
                    statusText = "\u00a77...";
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

    /** 叶子控件命中（开关 / 枚举）。 */
    private boolean handleLeafClick(Row row, int mx, int my, int rx, int ry) {
        CfgField field = fieldOf(row);
        if (field == null) {
            return false;
        }
        String path = pathOf(row);
        int cx = rx + LABEL_W;
        int cy = ry + 1;
        if (field.type() == CfgFieldType.BOOL) {
            if (DnConfigChrome.inRect(mx, my, cx, cy, TOGGLE_SIZE + 24, TOGGLE_SIZE)) {
                boolean now = CfgJsonPath.getBool(draft, path, false);
                CfgJsonPath.set(draft, path, new JsonPrimitive(!now));
                statusText = "\u00a77" + DnConfigChrome.text("gui.dn.raidcfg.changed", "已改：%s = %s")
                        .formatted(labelOf(field), String.valueOf(!now));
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
            this.onClose();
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
        // 关界面 = 离开配置态，世界高亮一并清掉；然后回到 J 面板（玩家是从那儿点进来的）。
        PacketHandler.sendToServer(new C2SConfigScenePacket(""));
        Minecraft mc = Minecraft.getInstance();
        MapConfigScreen back = new MapConfigScreen();
        if (!fileId.isBlank()) {
            back.selectAfterCreate(fileId);
        }
        mc.setScreen(back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ================================================================ 值操作

    /** 保存：只发改过的叶子。 */
    private void save() {
        if (schema == null) {
            statusText = "\u00a7c" + DnConfigChrome.text("gui.dn.raidcfg.noschema", "还没读到配置，无法保存");
            return;
        }
        List<CfgSchemaProvider.Edit> edits = CfgSchemaDiff.diff(shown, baseline, draft);
        if (edits.isEmpty()) {
            statusText = "\u00a77" + DnConfigChrome.text("gui.dn.raidcfg.nochange", "没有改动");
            return;
        }
        statusText = "\u00a77" + DnConfigChrome.text("gui.dn.raidcfg.saving", "正在保存 %s 项…")
                .formatted(edits.size());
        waiting = true;
        PacketHandler.sendToServer(new C2SCfgEditPacket("raid", fileId, edits));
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
        CfgJsonPath.set(draft, path, new JsonPrimitive(next));
        statusText = "\u00a77" + DnConfigChrome.text("gui.dn.raidcfg.changed", "已改：%s = %s")
                .formatted(labelOf(field), enumLabel(next));
    }

    /** 字典新增键时的占位键名（team-1 / team-2 …）。 */
    private String nextPlaceholderKey(CfgField field) {
        for (int i = 1; i < 1000; i++) {
            String key = "team-" + i;
            if (CfgJsonPath.get(draft, field.path() + "." + key) == null) {
                return key;
            }
        }
        return "team-" + System.currentTimeMillis();
    }

    /** 点行 = 在世界里高亮它对应的对象。 */
    private void selectSceneObject(Row row) {
        String path = pathOf(row);
        if (path == null || path.isEmpty()) {
            return;
        }
        ClientConfigScene.select(ClientConfigScene.objectOf(path));
    }

    /** 这一行是否对应世界里正被选中的对象（按路径前缀判）。 */
    private boolean isSceneSelected(Row row) {
        int selected = ClientConfigScene.selected();
        if (selected < 0) {
            return false;
        }
        String base = ClientConfigScene.fieldOf(selected);
        if (base == null || base.isEmpty()) {
            return false;
        }
        String path = pathOf(row);
        return path != null && (path.equals(base) || path.startsWith(base + "."));
    }

    // ================================================================ 取值工具

    /** 行的实际字段（字典标量行用 override）。 */
    private static CfgField fieldOf(Row row) {
        return row.fieldOverride != null ? row.fieldOverride : row.field;
    }

    /** 行的实际路径。 */
    private static String pathOf(Row row) {
        if (row.pathOverride != null) {
            return row.pathOverride;
        }
        return row.field == null ? "" : row.field.path();
    }

    // ================================================================ 文案

    /** 字段标签：labelKey → cfg.field.<key> → 原键名。 */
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
        return field.key() == null || field.key().isEmpty() ? "\uff08\u6839\uff09" : field.key();
    }

    /** 枚举值文案：{@code cfg.enum.<值>}，没有就用原值。 */
    private String enumLabel(String current) {
        if (current == null || current.isEmpty()) {
            return "\uff08\u7a7a\uff09";
        }
        String key = "cfg.enum." + current;
        String translated = Component.translatable(key).getString();
        return translated.equals(key) ? current : translated;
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

        /** 字典里标量行的实际路径与字段。 */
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
