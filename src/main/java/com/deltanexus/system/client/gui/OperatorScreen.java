package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.client.compat.DfsOperatorBridge;
import com.deltanexus.system.client.compat.DfsOperatorBridge.OperatorInfo;
import com.deltanexus.system.client.compat.DfsOperatorBridge.SkillInfo;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 「干员」页（16期）：本模组自己的干员选择界面，保留共享顶栏，不再整屏跳进 DFS。
 *
 * <p>左栏按职业分组列出 DFS 干员（贴图 {@code deltaforce:textures/gui/operator/<path>.png}）；
 * 右栏显示预览图 / 技能 / 当前选择状态与「设为当前干员」按钮。换干员需要浮木时本页自行弹确认框，
 * 选择请求走 {@link DfsOperatorBridge#select(String)}（DFS 客户端校验后发 C2S_SelectCharacter，
 * 浮木由 DFS 服务端扣）。</p>
 */
public class OperatorScreen extends Screen implements DnScreenFeedback {

    private static final String[] ROLE_ORDER = {"assault", "support", "engineer", "recon", "boss", "special", "valorant"};

    private final List<RoleGroup> groups = new ArrayList<>();
    private final Map<String, OperatorInfo> opById = new LinkedHashMap<>();
    private final Map<String, ResourceLocation> iconTex = new LinkedHashMap<>();
    private final Map<String, ResourceLocation> previewTex = new LinkedHashMap<>();

    private int listX;
    private int listY;
    private int listW;
    private int listH;
    private int rightX;
    private int rightY;
    private int rightW;
    private int rightH;

    private int cellW = 60;
    private int cellH = 58;
    private int cols = 5;
    private int gap = 6;

    private int contentH;
    private int scroll;

    private final List<int[]> cellRects = new ArrayList<>();
    private final List<OperatorInfo> cellOps = new ArrayList<>();

    private String confirmId;
    private String feedback = "";
    private boolean feedbackError;
    private long feedbackUntil;

    private record RoleGroup(String roleKey, String label, List<OperatorInfo> ops) {
    }

    public OperatorScreen() {
        super(Component.translatable("gui.dn.operator.title"));
    }

    public static void open() {
        // 20期反馈：战局内禁用干员页
        if (DnShellNav.operatorLocked()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            minecraft.setScreen(new OperatorScreen());
        }
    }

    @Override
    protected void init() {
        groups.clear();
        opById.clear();
        iconTex.clear();
        previewTex.clear();

        Map<String, List<OperatorInfo>> byRole = new LinkedHashMap<>();
        for (OperatorInfo op : DfsOperatorBridge.catalog()) {
            opById.put(op.id(), op);
            String role = roleOf(op);
            byRole.computeIfAbsent(role, k -> new ArrayList<>()).add(op);
        }
        for (String role : ROLE_ORDER) {
            List<OperatorInfo> list = byRole.remove(role);
            if (list != null && !list.isEmpty()) {
                groups.add(new RoleGroup(role, roleLabel(role), list));
            }
        }
        for (Map.Entry<String, List<OperatorInfo>> entry : byRole.entrySet()) {
            groups.add(new RoleGroup(entry.getKey(), roleLabel(entry.getKey()), entry.getValue()));
        }

        Minecraft minecraft = Minecraft.getInstance();
        for (OperatorInfo op : opById.values()) {
            ResourceLocation icon = ResourceLocation.tryParse("deltaforce:textures/gui/operator/" + op.path() + ".png");
            if (icon != null && resourceExists(minecraft, icon)) {
                iconTex.put(op.id(), icon);
            }
            ResourceLocation preview = ResourceLocation.tryParse("deltaforce:textures/gui/operator_preview/" + op.path() + ".png");
            if (preview != null && resourceExists(minecraft, preview)) {
                previewTex.put(op.id(), preview);
            }
        }

        listX = 8;
        listY = DnShellNav.barHeight() + 8;
        listH = Math.max(80, height - listY - 8);
        // 30 期：固定 5 列在窄窗口会把右栏挤出屏幕（原 rightW = max(160, width-rightX-8) 直接溢出）。
        // 先按可用宽度减列数（最少 2 列），仍放不下再收列宽（44..60），最后 listW / rightW 都落在窗口内。
        cellW = 60;
        cellH = 58;
        gap = 6;
        cols = 5;
        int minRight = 200;
        int availForList = Math.max(180, width - 8 - 10 - minRight - 8);
        int desiredListW = 16 + cols * cellW + (cols - 1) * gap + 8;
        if (desiredListW > availForList) {
            while (cols > 2 && (16 + cols * cellW + (cols - 1) * gap + 8) > availForList) {
                cols--;
            }
            int fit = (availForList - 16 - (cols - 1) * gap - 8) / cols;
            cellW = Math.max(44, Math.min(60, fit));
        }
        listW = 16 + cols * cellW + (cols - 1) * gap + 8;
        contentH = measureContent();

        rightX = listX + listW + 10;
        rightY = listY;
        rightW = Math.max(120, width - rightX - 8);
        rightH = listH;

        scroll = clampScroll(scroll);
        confirmId = null;
    }

    /** 贴图真实尺寸缓存（整图缩画必须用 11 参 blit，把 uv 采样区设成整张图）。 */
    private static final Map<ResourceLocation, int[]> TEX_SIZES = new LinkedHashMap<>();

    private static int[] textureSize(Minecraft minecraft, ResourceLocation loc) {
        if (minecraft == null || loc == null) {
            return null;
        }
        int[] cached = TEX_SIZES.get(loc);
        if (cached != null) {
            return cached;
        }
        try {
            var res = minecraft.getResourceManager().getResource(loc);
            if (res.isEmpty()) {
                return null;
            }
            try (InputStream in = res.get().open(); NativeImage img = NativeImage.read(in)) {
                int[] size = new int[]{img.getWidth(), img.getHeight()};
                TEX_SIZES.put(loc, size);
                return size;
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean resourceExists(Minecraft minecraft, ResourceLocation loc) {
        if (minecraft == null) {
            return false;
        }
        try {
            return minecraft.getResourceManager().getResource(loc).isPresent();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String roleOf(OperatorInfo op) {
        String path = op.path();
        int slash = path.indexOf('/');
        return slash > 0 ? path.substring(0, slash) : "";
    }

    private static String roleLabel(String role) {
        Component translated = Component.translatable("dealt_force_skills.role." + role);
        String s = translated.getString();
        if (s != null && !s.isEmpty() && !s.equals("dealt_force_skills.role." + role)) {
            return s;
        }
        // 30 期：兜底职业名不再写死中文，走 gui.dn.operator.role.<role> + fallback（缺译时显示原 role 键）。
        if (role.isEmpty()) {
            return text("gui.dn.operator.role.other", "Other");
        }
        return text("gui.dn.operator.role." + role, role);
    }

    private static String slotLabel(String slot) {
        return switch (slot) {
            case "PASSIVE" -> text("gui.dn.operator.skill.passive", "被动");
            case "ACTIVE_1" -> text("gui.dn.operator.skill.active1", "主动1");
            case "ACTIVE_2" -> text("gui.dn.operator.skill.active2", "主动2");
            case "CORE" -> text("gui.dn.operator.skill.core", "核心");
            default -> slot == null ? "" : slot;
        };
    }

    private static String text(String key, String fallback) {
        Component c = Component.translatableWithFallback(key, fallback);
        return c.getString();
    }

    private int viewHeight() {
        return Math.max(1, listH - 12);
    }

    private int maxScroll() {
        return Math.max(0, contentH - viewHeight());
    }

    private int clampScroll(int value) {
        return Math.max(0, Math.min(maxScroll(), value));
    }

    private int measureContent() {
        int total = 0;
        for (int gi = 0; gi < groups.size(); gi++) {
            RoleGroup group = groups.get(gi);
            int rows = (group.ops().size() + cols - 1) / cols;
            total += 16 + rows * (cellH + gap);
        }
        return Math.max(0, total - gap);
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        renderBackground(gg);

        int navH = DnShellNav.barHeight();
        boolean mouseInList = mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH;
        int max = maxScroll();
        if (scroll > max) {
            scroll = max;
        }

        // 左：干员目录
        DnConfigChrome.glassPanel(gg, listX, listY, listW, listH);
        cellRects.clear();
        cellOps.clear();
        if (groups.isEmpty()) {
            DnUiTheme.drawString(gg, font, text("gui.dn.operator.empty", "没有可显示的干员"), listX + 12, listY + 12,
                    DnTokens.TEXT_MUTED);
        } else {
            int contentX = listX + 10;
            int contentY = listY + 6;
            gg.enableScissor(contentX, contentY, contentX + cols * cellW + (cols - 1) * gap, contentY + viewHeight());
            String selectedId = DfsOperatorBridge.selectedId();
            int y = contentY - scroll;
            for (RoleGroup group : groups) {
                DnConfigChrome.glassSectionHeader(gg, font, contentX, y, cols * cellW + (cols - 1) * gap,
                        Component.literal(group.label()));
                y += 16;
                List<OperatorInfo> ops = group.ops();
                for (int i = 0; i < ops.size(); i++) {
                    int col = i % cols;
                    int row = i / cols;
                    int x = contentX + col * (cellW + gap);
                    int cy = y + row * (cellH + gap);
                    OperatorInfo op = ops.get(i);
                    if (cy + cellH >= contentY && cy <= contentY + viewHeight()) {
                        boolean selected = selectedId != null && selectedId.equals(op.id());
                        boolean hovered = mouseInList && mouseX >= x && mouseX < x + cellW && mouseY >= cy && mouseY < cy + cellH;
                        renderCell(gg, op, x, cy, selected, hovered);
                        cellRects.add(new int[]{x, cy, cellW, cellH});
                        cellOps.add(op);
                    }
                }
                y += ((ops.size() + cols - 1) / cols) * (cellH + gap);
            }
            gg.disableScissor();
            DnConfigChrome.glassScrollbar(gg, listX + listW - 8, contentY, viewHeight(), contentH, scroll, false);
        }

        // 右：详情
        renderDetail(gg, mouseX, mouseY);

        if (navH > 0 && mouseInList && scroll < max) {
            // 滚动提示仅在列表区域消费
        }

        DnShellNav.render(gg, font, width, this, DnShellNav.OPERATOR, mouseX, mouseY);

        if (confirmId != null) {
            renderConfirm(gg, mouseX, mouseY);
        }
    }

    private void renderCell(GuiGraphics gg, OperatorInfo op, int x, int y, boolean selected, boolean hovered) {
        int bg = selected ? DnTokens.GLASS_CARD_SELECTED : hovered ? DnTokens.GLASS_CARD_HOVER : DnTokens.GLASS_CARD;
        gg.fill(x, y, x + cellW, y + cellH, bg);
        if (selected || hovered) {
            int edge = selected ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_EDGE;
            gg.fill(x, y, x + cellW, y + 1, edge);
            gg.fill(x, y + cellH - 1, x + cellW, y + cellH, edge);
            gg.fill(x, y, x + 1, y + cellH, edge);
            gg.fill(x + cellW - 1, y, x + cellW, y + cellH, edge);
        }
        int iconW = 28;
        int iconH = 37;
        int ix = x + (cellW - iconW) / 2;
        int iy = y + 4;
        ResourceLocation tex = iconTex.get(op.id());
        int[] iconSize = textureSize(Minecraft.getInstance(), tex);
        if (tex != null && iconSize != null) {
            gg.blit(tex, ix, iy, iconW, iconH, 0f, 0f, iconSize[0], iconSize[1], iconSize[0], iconSize[1]);
        } else {
            gg.fill(ix, iy, ix + iconW, iy + iconH, DnTokens.BG_RAISED);
        }
        String name = DnConfigChrome.ellipsize(font, op.name(), cellW - 4);
        DnUiTheme.drawCenteredString(gg, font, name, x + cellW / 2, y + 44,
                op.selectable() ? DnTokens.TEXT_PRIMARY : DnTokens.TEXT_FAINT);
    }

    private void renderDetail(GuiGraphics gg, int mouseX, int mouseY) {
        DnConfigChrome.glassPanel(gg, rightX, rightY, rightW, rightH);
        String selectedId = DfsOperatorBridge.selectedId();
        OperatorInfo selected = selectedId == null ? null : opById.get(selectedId);
        OperatorInfo shown = shownOperator(selectedId, selected);

        int pad = 12;
        int tx = rightX + pad;
        int tw = rightW - pad * 2;
        int ty = rightY + 10;

        String currentLine = selected == null
                ? text("gui.dn.operator.current", "当前干员：%s").replace("%s", text("gui.dn.operator.none", "未选择"))
                : Component.translatable("gui.dn.operator.current", selected.name()).getString();
        DnUiTheme.drawString(gg, font, currentLine, tx, ty, DnTokens.TEXT_MUTED);
        ty += 14;

        int btnY = rightY + rightH - 30;
        if (shown == null) {
            DnUiTheme.drawString(gg, font, text("gui.dn.operator.empty", "没有可显示的干员"), tx, ty, DnTokens.TEXT_FAINT);
            return;
        }
        DnUiTheme.drawString(gg, font, roleLabel(roleOf(shown)), tx, ty, DnTokens.GLASS_ACCENT);
        ty += 14;
        DnUiTheme.drawString(gg, font, shown.name(), tx, ty, DnTokens.TEXT_PRIMARY);
        ty += 14;

        // 预览图（按贴图真实尺寸等比缩放，整张画出来）
        ResourceLocation preview = previewTex.get(shown.id());
        int[] psz = textureSize(Minecraft.getInstance(), preview);
        int pw = Math.min(tw, Math.max(160, rightH / 2));
        int ph = psz == null ? Math.round(pw * 288f / 538f) : Math.round(pw * (float) psz[1] / psz[0]);
        int maxPh = Math.max(90, rightH / 3 + 30);
        if (ph > maxPh) {
            ph = maxPh;
            pw = psz == null ? pw : Math.round(ph * (float) psz[0] / psz[1]);
        }
        int px = rightX + (rightW - pw) / 2;
        int py = ty;
        if (preview != null && psz != null) {
            gg.blit(preview, px, py, pw, ph, 0f, 0f, psz[0], psz[1], psz[0], psz[1]);
        } else {
            gg.fill(px, py, px + pw, py + ph, DnTokens.BG_RAISED);
        }
        ty += ph + 8;

        // 技能（裁剪到按钮上方）
        int skillBottom = btnY - 16;
        if (ty < skillBottom) {
            gg.enableScissor(tx, ty, tx + tw, skillBottom);
            for (SkillInfo skill : shown.skills()) {
                if (ty >= skillBottom) {
                    break;
                }
                String head = Component.translatable("gui.dn.operator.skill.head",
                        slotLabel(skill.slot()), skill.name()).getString();
                DnUiTheme.drawString(gg, font, DnConfigChrome.ellipsize(font, head, tw), tx, ty, DnTokens.GLASS_ACCENT);
                ty += 12;
                if (skill.description() != null && !skill.description().isEmpty()) {
                    for (FormattedCharSequence seq : font.split(Component.literal(skill.description()), tw)) {
                        if (ty >= skillBottom) {
                            break;
                        }
                        gg.drawString(font, seq, tx, ty, DnTokens.TEXT_SECONDARY, false);
                        ty += font.lineHeight + 1;
                    }
                }
                ty += 3;
            }
            gg.disableScissor();
        }

        // 底部提示 + 按钮
        String hint;
        int hintColor;
        boolean enabled = true;
        boolean isCurrent = selectedId != null && selectedId.equals(shown.id());
        if (!shown.selectable()) {
            hint = shown.blocked().isEmpty() ? text("gui.dn.operator.blocked", "该干员当前不可选") : shown.blocked();
            hintColor = DnTokens.DANGER;
            enabled = false;
        } else if (isCurrent) {
            hint = text("gui.dn.operator.selected", "当前已选中");
            hintColor = DnTokens.SUCCESS;
            enabled = false;
        } else if (DfsOperatorBridge.needsDriftwood()) {
            boolean has = DfsOperatorBridge.hasDriftwood();
            hint = has ? text("gui.dn.operator.need_driftwood", "更换干员需要背包里有 1 个浮木")
                    : text("gui.dn.operator.missing_driftwood", "背包中没有浮木，无法切换干员");
            hintColor = has ? DnTokens.WARN : DnTokens.DANGER;
            enabled = has;
        } else {
            hint = "";
            hintColor = DnTokens.TEXT_MUTED;
        }
        if (!hint.isEmpty()) {
            DnUiTheme.drawString(gg, font, DnConfigChrome.ellipsize(font, hint, tw), tx, btnY - 13, hintColor);
        }
        if (!feedback.isEmpty() && System.currentTimeMillis() < feedbackUntil) {
            DnUiTheme.drawString(gg, font, DnConfigChrome.ellipsize(font, feedback, tw), tx, btnY - 24,
                    feedbackError ? DnTokens.DANGER : DnTokens.SUCCESS);
        }

        int bw = Math.min(200, tw);
        int bx = rightX + (rightW - bw) / 2;
        boolean hovered = mouseX >= bx && mouseX < bx + bw && mouseY >= btnY && mouseY < btnY + 22;
        DnConfigChrome.glassButton(gg, font, bx, btnY, bw, 22,
                Component.translatable("gui.dn.operator.select"), hovered, enabled);
    }

    private OperatorInfo shownOperator(String selectedId, OperatorInfo selected) {
        if (confirmId != null) {
            OperatorInfo pending = opById.get(confirmId);
            if (pending != null) {
                return pending;
            }
        }
        return selected != null ? selected : (opById.isEmpty() ? null : opById.values().iterator().next());
    }

    private void renderConfirm(GuiGraphics gg, int mouseX, int mouseY) {
        gg.fill(0, 0, width, height, DnTokens.GLASS_SCRIM);
        int pw = Math.min(320, width - 40);
        int ph = 124;
        int px = (width - pw) / 2;
        int py = (height - ph) / 2;
        DnConfigChrome.glassPanel(gg, px, py, pw, ph);
        DnUiTheme.drawCenteredString(gg, font, text("gui.dn.operator.confirm.title", "更换干员"),
                px + pw / 2, py + 10, DnTokens.GLASS_ACCENT);
        int ty = py + 28;
        for (FormattedCharSequence seq : font.split(
                Component.translatable("gui.dn.operator.confirm", 1), pw - 24)) {
            gg.drawString(font, seq, px + 12, ty, DnTokens.TEXT_PRIMARY, false);
            ty += font.lineHeight + 2;
        }
        int bw = (pw - 36) / 2;
        int by = py + ph - 30;
        boolean noHover = mouseX >= px + 12 && mouseX < px + 12 + bw && mouseY >= by && mouseY < by + 22;
        boolean yesHover = mouseX >= px + 24 + bw && mouseX < px + 24 + bw + bw && mouseY >= by && mouseY < by + 22;
        DnConfigChrome.glassButton(gg, font, px + 12, by, bw, 22,
                Component.translatable("gui.dn.operator.confirm_no"), noHover, true);
        DnConfigChrome.glassButton(gg, font, px + 24 + bw, by, bw, 22,
                Component.translatable("gui.dn.operator.confirm_yes"), yesHover, true);
    }

    private OperatorInfo opAt(double mouseX, double mouseY) {
        for (int i = 0; i < cellRects.size(); i++) {
            int[] r = cellRects.get(i);
            if (mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3]) {
                return cellOps.get(i);
            }
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (confirmId != null) {
            int pw = Math.min(320, width - 40);
            int ph = 124;
            int px = (width - pw) / 2;
            int py = (height - ph) / 2;
            int bw = (pw - 36) / 2;
            int by = py + ph - 30;
            if (button == 0 && mouseX >= px + 12 && mouseX < px + 12 + bw && mouseY >= by && mouseY < by + 22) {
                confirmId = null;
                return true;
            }
            if (button == 0 && mouseX >= px + 24 + bw && mouseX < px + 24 + bw + bw && mouseY >= by && mouseY < by + 22) {
                String id = confirmId;
                confirmId = null;
                if (id != null) {
                    DfsOperatorBridge.select(id);
                    setFeedback(text("gui.dn.operator.sent", "已发送换干员请求"), false);
                }
                return true;
            }
            return true;
        }
        if (DnShellNav.mouseClicked(this, DnShellNav.OPERATOR, mouseX, mouseY, button)) {
            return true;
        }
        if (button == 0 && mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH) {
            OperatorInfo op = opAt(mouseX, mouseY);
            if (op != null) {
                requestSelect(op);
                return true;
            }
            return false;
        }
        if (button == 0 && mouseX >= rightX && mouseX < rightX + rightW && mouseY >= rightY && mouseY < rightY + rightH) {
            String selectedId = DfsOperatorBridge.selectedId();
            OperatorInfo selected = selectedId == null ? null : opById.get(selectedId);
            OperatorInfo shown = shownOperator(selectedId, selected);
            if (shown != null) {
                int pad = 12;
                int tw = rightW - pad * 2;
                int btnY = rightY + rightH - 30;
                int bw = Math.min(200, tw);
                int bx = rightX + (rightW - bw) / 2;
                if (mouseX >= bx && mouseX < bx + bw && mouseY >= btnY && mouseY < btnY + 22) {
                    requestSelect(shown);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void requestSelect(OperatorInfo op) {
        String sel = DfsOperatorBridge.selectedId();
        if (sel != null && sel.equals(op.id())) {
            setFeedback(text("gui.dn.operator.already", "已经是当前干员"), false);
            return;
        }
        if (!op.selectable()) {
            setFeedback(op.blocked().isEmpty() ? text("gui.dn.operator.blocked", "该干员当前不可选") : op.blocked(), true);
            return;
        }
        if (DfsOperatorBridge.isSpectator()) {
            setFeedback(text("gui.dn.operator.spectator", "观察者模式下不能换干员"), true);
            return;
        }
        if (DfsOperatorBridge.needsDriftwood()) {
            if (!DfsOperatorBridge.hasDriftwood()) {
                setFeedback(text("gui.dn.operator.missing_driftwood", "背包中没有浮木，无法切换干员"), true);
                return;
            }
            confirmId = op.id();
            return;
        }
        DfsOperatorBridge.select(op.id());
        setFeedback(text("gui.dn.operator.sent", "已发送换干员请求"), false);
    }

    private void setFeedback(String message, boolean error) {
        this.feedback = message == null ? "" : message;
        this.feedbackError = error;
        this.feedbackUntil = System.currentTimeMillis() + 3000L;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listY && mouseY < listY + listH) {
            scroll = clampScroll(scroll - (int) Math.round(delta * 24));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (confirmId != null) {
                confirmId = null;
                return true;
            }
            DnShellNav.openTab(DnShellNav.MATCH, this);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
