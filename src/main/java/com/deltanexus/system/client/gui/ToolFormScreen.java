package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.lwjgl.glfw.GLFW;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SToolFormActionPacket;
import com.deltanexus.system.network.packet.C2SToolFormActionPacket.Pair;
import com.deltanexus.system.network.packet.S2CToolFormPacket;
import com.deltanexus.system.network.packet.S2CToolFormPacket.Field;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket.Option;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 配置棒的「单页表单」界面（33 期）。
 *
 * <p>把撤离点 / 世界规则 / 刷兵点棒的全部配置项放在一屏里：下拉选择框、文本框、开关、按钮、信息行，
 * 不做分页。字段全部由服务端 {@link S2CToolFormPacket} 下发（值已来自真实配置），
 * 本界面只负责渲染与把操作经 {@link C2SToolFormActionPacket} 回传；服务端校验写盘后重推新表单。</p>
 *
 * <p><b>样式</b>：白透玻璃（{@link DnConfigChrome}），颜色一律取 {@link DnTokens}。</p>
 */
public class ToolFormScreen extends Screen {

    private static final int PANEL_W = 460;
    private static final int PAD = 10;
    private static final int ROW_H = 20;
    private static final int CTRL_H = 16;
    private static final int LABEL_W = 118;
    private static final int HEADER_H = DnConfigChrome.HEADER_BAR_H;
    private static final int DROPDOWN_ROW_H = 16;
    private static final int DROPDOWN_MAX_ROWS = 8;

    private static final String KEY_HINT = "gui.dn.tool.form.hint";
    private static final String KEY_UNSELECTED = "gui.dn.tool.form.unselected";
    private static final String KEY_DELETE_CONFIRM = "gui.dn.tool.form.btn.delete_confirm";

    /** 语言键形状：小写段 + 至少一个点；不像语言键的按服务端下发的字面量直接显示。 */
    private static final Pattern LANG_KEY = Pattern.compile("[a-z0-9_]+(\\.[a-z0-9_]+)+");

    private final S2CToolFormPacket packet;
    private final List<Field> fields;
    private final String formId;
    private final int hand;
    private final String statusKey;
    private final String statusArg;
    /** 返回的目标界面（null = 关掉回世界；34 期：从管理员页打开详细配置时回到管理员页）。 */
    private final Screen parent;

    /** 每个字段在面板坐标系里的矩形 {x, y, w, h}。 */
    private final int[][] rects;

    /** 与 fields 对齐的文本框（非 TEXT 为 null）。 */
    private EditBox[] boxes;

    private int lineCount;
    private int panelH;

    private float uiScale = 1.0F;
    private float originX;
    private float originY;

    /** 当前展开的下拉框字段 id（null = 无）。 */
    private String openDropdown;
    private int dropdownScroll;

    /** 删除按钮是否已进入「再点一次确认」。 */
    private boolean deleteArmed;
    private long deleteArmedMs;

    public ToolFormScreen(S2CToolFormPacket packet) {
        this(packet, null);
    }

    public ToolFormScreen(S2CToolFormPacket packet, Screen parent) {
        super(Component.translatable(packet == null ? "" : packet.titleKey()));
        this.parent = parent;
        this.packet = packet;
        this.fields = packet == null ? List.of() : packet.fields();
        this.formId = packet == null ? "" : packet.formId();
        this.hand = packet == null ? 0 : packet.hand();
        this.statusKey = packet == null ? "" : packet.statusKey();
        this.statusArg = packet == null ? "" : packet.statusArg();
        this.rects = this.fields.isEmpty() ? new int[0][] : layout(this.fields);
        this.panelH = HEADER_H + 6 + this.lineCount * ROW_H + 24;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------
    // 布局
    // ------------------------------------------------------------------

    /** 按 span 贪心折行，算出每个字段的矩形。 */
    private int[][] layout(List<Field> list) {
        int[][] out = new int[list.size()][];
        int usable = PANEL_W - 2 * PAD;
        int unit = usable / S2CToolFormPacket.SPAN_FULL;
        int line = 0;
        int used = 0;
        for (int i = 0; i < list.size(); i++) {
            Field field = list.get(i);
            int span = Math.max(1, Math.min(S2CToolFormPacket.SPAN_FULL, field.span()));
            if (used > 0 && used + span > S2CToolFormPacket.SPAN_FULL) {
                line++;
                used = 0;
            }
            int x = PAD + used * unit;
            int w = span * unit - 3;
            int y = HEADER_H + 6 + line * ROW_H;
            out[i] = new int[]{x, y, w, ROW_H};
            used += span;
            if (used >= S2CToolFormPacket.SPAN_FULL) {
                line++;
                used = 0;
            }
        }
        this.lineCount = used > 0 ? line + 1 : line;
        return out;
    }

    @Override
    protected void init() {
        uiScale = Math.max(0.4F, Math.min(0.95F,
                Math.min((width - 8.0F) / PANEL_W, (height - 8.0F) / panelH)));
        originX = (width - PANEL_W * uiScale) / 2.0F;
        originY = (height - panelH * uiScale) / 2.0F;
        boxes = new EditBox[fields.size()];
        for (int i = 0; i < fields.size(); i++) {
            Field field = fields.get(i);
            boolean numeric = field.type() == S2CToolFormPacket.TYPE_TEXT;
            boolean string = field.type() == S2CToolFormPacket.TYPE_TEXT_STRING;
            if (!numeric && !string) {
                continue;
            }
            int[] r = rects[i];
            int bx = r[0] + LABEL_W;
            int bw = Math.max(24, r[2] - LABEL_W);
            EditBox box = new EditBox(font, bx, r[1] + 2, bw, CTRL_H - 2, Component.empty());
            box.setMaxLength(numeric ? 12 : 48);
            box.setBordered(false);
            box.setTextColor(DnTokens.GLASS_TEXT);
            if (numeric) {
                box.setFilter(text -> text.isEmpty() || text.chars().allMatch(c -> Character.isDigit(c)
                        || c == '-' || c == '.'));
            }
            box.setValue(field.value());
            box.setFocused(false);
            boxes[i] = box;
        }
    }

    private float toPanelX(double mouseX) {
        return (float) ((mouseX - originX) / uiScale);
    }

    private float toPanelY(double mouseY) {
        return (float) ((mouseY - originY) / uiScale);
    }

    // ------------------------------------------------------------------
    // 绘制
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        gg.fill(0, 0, width, height, DnTokens.GLASS_SCRIM);
        float mx = toPanelX(mouseX);
        float my = toPanelY(mouseY);
        gg.pose().pushPose();
        gg.pose().translate(originX, originY, 0);
        gg.pose().scale(uiScale, uiScale, 1);

        DnConfigChrome.glassPanel(gg, 0, 0, PANEL_W, panelH);
        DnConfigChrome.glassHeader(gg, 0, 0, PANEL_W, HEADER_H);
        DnConfigChrome.glassTitle(gg, font, 0, 0, PANEL_W, HEADER_H, this.title);

        for (int i = 0; i < fields.size(); i++) {
            renderField(gg, i, fields.get(i), rects[i], mx, my, partialTick);
        }

        if (openDropdown != null) {
            renderDropdown(gg, mx, my);
        }

        int statusY = HEADER_H + 6 + lineCount * ROW_H + 6;
        Component line;
        int color;
        if (!statusKey.isEmpty()) {
            line = statusArg.isEmpty()
                    ? Component.translatableWithFallback(statusKey, statusKey)
                    : Component.translatableWithFallback(statusKey, statusKey, statusArg);
            color = DnTokens.GLASS_TEXT_SECONDARY;
        } else {
            line = Component.translatableWithFallback(KEY_HINT,
                    "下拉立即生效 · 文本框回车或点保存 · Esc 关闭");
            color = DnTokens.GLASS_TEXT_FAINT;
        }
        gg.drawString(font, DnConfigChrome.ellipsize(font, line.getString(), PANEL_W - 2 * PAD),
                PAD, statusY, color, false);

        gg.pose().popPose();
    }

    private void renderField(GuiGraphics gg, int index, Field field, int[] r, float mx, float my,
                             float partialTick) {
        int x = r[0];
        int y = r[1];
        int w = r[2];
        int type = field.type();
        boolean hovered = DnConfigChrome.inRect(mx, my, x, y, w, CTRL_H);

        if (type == S2CToolFormPacket.TYPE_BUTTON) {
            String key = field.id();
            Component caption;
            if ("delete".equals(key) && deleteArmed) {
                caption = Component.translatableWithFallback(KEY_DELETE_CONFIRM, "再点一次确认删除");
            } else {
                caption = Component.translatableWithFallback(field.labelKey(), field.labelKey());
            }
            if (field.style() == S2CToolFormPacket.STYLE_DANGER) {
                DnConfigChrome.glassDangerButton(gg, font, x, y, w, CTRL_H, caption, hovered);
            } else {
                DnConfigChrome.glassButton(gg, font, x, y, w, CTRL_H, caption, hovered, true);
            }
            if (field.style() == S2CToolFormPacket.STYLE_ACCENT && !hovered) {
                gg.fill(x, y + CTRL_H - 1, x + w, y + CTRL_H, DnTokens.GLASS_ACCENT);
            }
            return;
        }

        String label = displayText(field.labelKey());
        gg.drawString(font, DnConfigChrome.ellipsize(font, label, LABEL_W - 4),
                x, y + 4, DnTokens.GLASS_TEXT_SECONDARY, false);
        int cx = x + LABEL_W;
        int cw = Math.max(24, w - LABEL_W);

        if (type == S2CToolFormPacket.TYPE_SELECT) {
            boolean open = field.id().equals(openDropdown);
            gg.fill(cx, y, cx + cw, y + CTRL_H, open ? DnTokens.GLASS_BUTTON_HOVER : DnTokens.GLASS_BUTTON);
            gg.renderOutline(cx, y, cw, CTRL_H, open ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_EDGE);
            String shown = optionLabel(field, field.value());
            String arrow = " ▾";
            String text = DnConfigChrome.ellipsize(font, shown, cw - font.width(arrow) - 8);
            gg.drawString(font, text, cx + 4, y + 4,
                    shown.isEmpty() ? DnTokens.GLASS_TEXT_FAINT : DnTokens.GLASS_TEXT, false);
            gg.drawString(font, arrow.trim(), cx + cw - font.width(arrow.trim()) - 4, y + 4,
                    DnTokens.GLASS_TEXT_FAINT, false);
            return;
        }
        if (type == S2CToolFormPacket.TYPE_TEXT || type == S2CToolFormPacket.TYPE_TEXT_STRING) {
            gg.fill(cx - 2, y, cx + cw + 2, y + CTRL_H, DnTokens.GLASS_BUTTON);
            gg.renderOutline(cx - 2, y, cw + 4, CTRL_H, DnTokens.GLASS_EDGE);
            EditBox box = index < boxes.length ? boxes[index] : null;
            if (box != null) {
                box.render(gg, (int) mx, (int) my, partialTick);
            }
            return;
        }
        if (type == S2CToolFormPacket.TYPE_TOGGLE) {
            boolean on = "true".equalsIgnoreCase(field.value());
            DnConfigChrome.glassToggle(gg, cx, y + 2, CTRL_H - 4, on, hovered);
            Component state = on
                    ? Component.translatableWithFallback("gui.dn.tool.enabled.on", "启用")
                    : Component.translatableWithFallback("gui.dn.tool.enabled.off", "停用");
            gg.drawString(font, state.getString(), cx + CTRL_H + 2, y + 4,
                    on ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT_FAINT, false);
            return;
        }
        // INFO
        String value = displayText(field.value());
        int infoLabelW = Math.min(LABEL_W, font.width(label) + 8);
        int infoW = Math.max(20, w - infoLabelW);
        String shownValue = DnConfigChrome.ellipsize(font, value, infoW);
        gg.drawString(font, shownValue, x + infoLabelW, y + 4, DnTokens.GLASS_TEXT, false);
    }

    private void renderDropdown(GuiGraphics gg, float mx, float my) {
        int index = fieldIndex(openDropdown);
        if (index < 0) {
            openDropdown = null;
            return;
        }
        Field field = fields.get(index);
        int[] popup = dropdownGeometry(index, field);
        int px = popup[0];
        int py = popup[1];
        int pw = popup[2];
        int visible = popup[3];
        int ph = visible * DROPDOWN_ROW_H + 4;
        DnConfigChrome.glassPanel(gg, px, py, pw, ph);
        List<Option> options = field.options();
        int first = Math.max(0, Math.min(dropdownScroll, Math.max(0, options.size() - visible)));
        for (int row = 0; row < visible; row++) {
            int optIndex = first + row;
            if (optIndex >= options.size()) {
                break;
            }
            Option option = options.get(optIndex);
            int ry = py + 2 + row * DROPDOWN_ROW_H;
            boolean hover = DnConfigChrome.inRect(mx, my, px, ry, pw, DROPDOWN_ROW_H - 1);
            boolean current = option.id().equals(field.value());
            if (hover) {
                gg.fill(px + 1, ry, px + pw - 1, ry + DROPDOWN_ROW_H - 1, DnTokens.GLASS_CARD_HOVER);
            }
            String text = optionText(option);
            gg.drawString(font, DnConfigChrome.ellipsize(font, text, pw - 10), px + 5, ry + 4,
                    current ? DnTokens.GLASS_ACCENT : (hover ? DnTokens.GLASS_TEXT : DnTokens.GLASS_TEXT_SECONDARY),
                    false);
        }
    }

    /** @return {x, y, w, visibleRows} */
    private int[] dropdownGeometry(int index, Field field) {
        int[] r = rects[index];
        int px = r[0] + LABEL_W;
        int pw = Math.max(60, r[2] - LABEL_W);
        int py = r[1] + CTRL_H + 2;
        int size = field.options().size();
        int visible = Math.max(1, Math.min(size, DROPDOWN_MAX_ROWS));
        if (visible > 0) {
            visible = Math.min(visible, size);
        }
        return new int[]{px, py, pw, visible};
    }

    // ------------------------------------------------------------------
    // 文本解析 / 显示
    // ------------------------------------------------------------------

    /** 语言键就翻译（缺失回退原文），不像语言键的字面量原样显示。 */
    private String displayText(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String trimmed = raw.trim();
        if (!LANG_KEY.matcher(trimmed).matches()) {
            return trimmed;
        }
        String translated = Component.translatable(trimmed).getString();
        if (translated == null || translated.isBlank() || translated.equals(trimmed)) {
            return trimmed;
        }
        return translated;
    }

    private String optionText(Option option) {
        if (option == null) {
            return "";
        }
        String key = option.labelKey();
        if (key == null || key.isBlank()) {
            return option.id();
        }
        String text = displayText(key);
        return text.isEmpty() ? option.id() : text;
    }

    private String optionLabel(Field field, String id) {
        if (id != null) {
            for (Option option : field.options()) {
                if (id.equals(option.id())) {
                    return optionText(option);
                }
            }
        }
        return Component.translatableWithFallback(KEY_UNSELECTED, "未选择").getString();
    }

    private int fieldIndex(String id) {
        if (id == null) {
            return -1;
        }
        for (int i = 0; i < fields.size(); i++) {
            if (id.equals(fields.get(i).id())) {
                return i;
            }
        }
        return -1;
    }

    /** 面板坐标命中哪个字段下标（只看控件行高内）；未命中返回 -1。 */
    private int fieldAt(float mx, float my) {
        for (int i = 0; i < fields.size(); i++) {
            int[] r = rects[i];
            if (DnConfigChrome.inRect(mx, my, r[0], r[1], r[2], CTRL_H)) {
                return i;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        float mx = toPanelX(mouseX);
        float my = toPanelY(mouseY);

        if (openDropdown != null) {
            // 再次点击当前展开的字段（整行，含标签）→ 收起
            int openIndex = fieldIndex(openDropdown);
            if (openIndex >= 0) {
                int[] r = rects[openIndex];
                if (DnConfigChrome.inRect(mx, my, r[0], r[1], r[2], CTRL_H)) {
                    openDropdown = null;
                    return true;
                }
            }
            if (handleDropdownClick(mx, my)) {
                return true;
            }
            openDropdown = null;
        }
        if (button != 0) {
            return true;
        }
        if (!DnConfigChrome.inRect(mx, my, 0, 0, PANEL_W, panelH)) {
            onClose();
            return true;
        }
        int index = fieldAt(mx, my);
        if (index < 0) {
            blurAll();
            return true;
        }
        Field field = fields.get(index);
        switch (field.type()) {
            case S2CToolFormPacket.TYPE_SELECT -> {
                blurAll();
                dropdownScroll = 0;
                openDropdown = field.id();
            }
            case S2CToolFormPacket.TYPE_TEXT, S2CToolFormPacket.TYPE_TEXT_STRING ->
                    focusBox(index, mx, my, button);
            case S2CToolFormPacket.TYPE_TOGGLE -> {
                blurAll();
                boolean on = "true".equalsIgnoreCase(field.value());
                sendAction(C2SToolFormActionPacket.ACTION_TOGGLE, field.id(), on ? "false" : "true", List.of());
            }
            case S2CToolFormPacket.TYPE_BUTTON -> {
                blurAll();
                pressButton(field);
            }
            default -> blurAll();
        }
        return true;
    }

    private boolean handleDropdownClick(float mx, float my) {
        int index = fieldIndex(openDropdown);
        if (index < 0) {
            return false;
        }
        Field field = fields.get(index);
        int[] popup = dropdownGeometry(index, field);
        int px = popup[0];
        int py = popup[1];
        int pw = popup[2];
        int visible = popup[3];
        int ph = visible * DROPDOWN_ROW_H + 4;
        if (!DnConfigChrome.inRect(mx, my, px, py, pw, ph)) {
            return false;
        }
        int row = (int) ((my - py - 2) / DROPDOWN_ROW_H);
        if (row < 0 || row >= visible) {
            return true;
        }
        int optIndex = dropdownScroll + row;
        List<Option> options = field.options();
        if (optIndex < 0 || optIndex >= options.size()) {
            return true;
        }
        Option option = options.get(optIndex);
        openDropdown = null;
        sendAction(C2SToolFormActionPacket.ACTION_SET, field.id(), option.id(), List.of());
        return true;
    }

    private void pressButton(Field field) {
        String id = field.id();
        if ("delete".equals(id)) {
            long now = System.currentTimeMillis();
            if (!deleteArmed) {
                deleteArmed = true;
                deleteArmedMs = now;
                return;
            }
            if (now - deleteArmedMs < 350L) {
                return;
            }
            deleteArmed = false;
            sendAction(C2SToolFormActionPacket.ACTION_BUTTON, id, "", List.of());
            return;
        }
        deleteArmed = false;
        if ("save".equals(id)) {
            sendSave();
            return;
        }
        if ("circle".equals(id)) {
            sendAction(C2SToolFormActionPacket.ACTION_BUTTON, id, "", List.of());
            onClose();
            return;
        }
        if ("open_detail".equals(id)) {
            String raidId = fieldValue("raid");
            String pointId = fieldValue("point");
            if (!raidId.isEmpty() && !pointId.isEmpty()) {
                MapConfigScreen.openExtractDetail(raidId, pointId);
            }
            return;
        }
        if ("back".equals(id)) {
            onClose();
            return;
        }
        sendAction(C2SToolFormActionPacket.ACTION_BUTTON, id, "", List.of());
    }

    private String fieldValue(String fieldId) {
        for (Field field : fields) {
            if (fieldId.equals(field.id())) {
                return field.value() == null ? "" : field.value();
            }
        }
        return "";
    }

    private void focusBox(int index, float mx, float my, int button) {
        EditBox target = index < boxes.length ? boxes[index] : null;
        if (target == null) {
            return;
        }
        for (int i = 0; i < boxes.length; i++) {
            if (boxes[i] != null && i != index) {
                boxes[i].setFocused(false);
            }
        }
        target.setFocused(true);
        target.mouseClicked(mx, my, button);
    }

    private void blurAll() {
        if (boxes == null) {
            return;
        }
        for (EditBox box : boxes) {
            if (box != null) {
                box.setFocused(false);
            }
        }
    }

    private EditBox focusedBox() {
        if (boxes == null) {
            return null;
        }
        for (EditBox box : boxes) {
            if (box != null && box.isFocused()) {
                return box;
            }
        }
        return null;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        float mx = toPanelX(mouseX);
        float my = toPanelY(mouseY);
        if (boxes != null) {
            for (EditBox box : boxes) {
                if (box != null) {
                    box.mouseReleased(mx, my, button);
                }
            }
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (openDropdown != null) {
            int index = fieldIndex(openDropdown);
            if (index >= 0) {
                Field field = fields.get(index);
                int visible = Math.min(field.options().size(), DROPDOWN_MAX_ROWS);
                int max = Math.max(0, field.options().size() - visible);
                int next = dropdownScroll - (delta > 0 ? 1 : -1);
                dropdownScroll = Math.max(0, Math.min(max, next));
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        EditBox box = focusedBox();
        if (box != null && box.charTyped(codePoint, modifiers)) {
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (openDropdown != null && keyCode == GLFW.GLFW_KEY_ESCAPE) {
            openDropdown = null;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            if (focusedBox() != null) {
                sendSave();
                return true;
            }
        }
        EditBox box = focusedBox();
        if (box != null && box.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    // ------------------------------------------------------------------
    // 发包
    // ------------------------------------------------------------------

    private List<Pair> collectTextValues() {
        List<Pair> values = new ArrayList<>();
        if (boxes == null) {
            return values;
        }
        for (int i = 0; i < boxes.length; i++) {
            if (boxes[i] != null) {
                values.add(new Pair(fields.get(i).id(), boxes[i].getValue()));
            }
        }
        return values;
    }

    private void sendSave() {
        sendAction(C2SToolFormActionPacket.ACTION_SAVE, "", "", collectTextValues());
    }

    private void sendAction(String action, String field, String value, List<Pair> values) {
        PacketHandler.sendToServer(new C2SToolFormActionPacket(hand, formId, action, field, value, values));
    }

    /** @return 关闭后返回的界面（null = 回世界）；刷新表单时客户端据此保留父界面。 */
    public Screen returnScreen() {
        return parent;
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(parent);
        }
    }
}
