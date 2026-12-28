package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.deltanexus.system.client.config.ClientBasicSettingsState;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SBasicSettingsRequestPacket;
import com.deltanexus.system.network.packet.C2SBasicSettingsSavePacket;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * 「基本设置」管理员页（0.6.25，设置 → 基本设置）。
 *
 * <p>对应 {@code ModConfig} 的 12 项基础配置：货币类型（计分板 / Vault / 点券 / 模组内置 Nexus）、
 * 计分板名、价格 Lore 关键字、制造模式、时间倍率、最大队列、保存防抖、仓库行数、基础格数、
 * 保险箱宽高、UI 白名单。全部写入都走服务端包，权限口径与「管理员」分组一致（OP2 + 功能未禁用），
 * 非管理员看到的界面只读。</p>
 */
public class BasicSettingsScreen extends Screen implements DnScreenFeedback {

    private static final int PAD = 12;
    /** 顶栏高（与 DnConfigChrome.HEADER_BAR_H 一致：管理页统一 24）。 */
    private static final int HEADER_H = DnConfigChrome.HEADER_BAR_H;
    private static final int ROW_H = 24;
    private static final int FIELD_H = 16;
    private static final int LABEL_W = 132;
    private static final int COL_GAP = 12;

    private static final String[] CURRENCIES = {"scoreboard", "vault", "playerpoints", "nexus"};
    private static final String[] MODES = {"offline", "online"};

    private final Map<String, int[]> R = new HashMap<>();

    private EditBox scoreboardBox;
    private EditBox loreBox;
    private EditBox multBox;
    private EditBox queueBox;
    private EditBox debounceBox;
    private EditBox rowsBox;
    private EditBox baseSlotsBox;
    private EditBox safeWBox;
    private EditBox safeHBox;
    private EditBox whitelistBox;

    private String currency = "scoreboard";
    private String mode = "offline";
    private long renderedVersion = -1L;
    private String statusKey = "";
    private boolean statusOk = true;
    /** 字段区滚动偏移（像素；矮窗口下 6 行放不下时滚轮滚动，30 期）。 */
    private int scroll;

    public BasicSettingsScreen() {
        super(Component.translatable("gui.dn.basic.title"));
    }

    public static void open() {
        MinecraftHolder.open();
    }

    /** 延迟到打开时再发请求与读状态，避免在静态初始化期触碰客户端状态。 */
    private static final class MinecraftHolder {

        private MinecraftHolder() {
        }

        static void open() {
            if (net.minecraft.client.Minecraft.getInstance() != null) {
                net.minecraft.client.Minecraft.getInstance().setScreen(new BasicSettingsScreen());
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void init() {
        this.computeLayout();
        this.syncFromState();
        this.scoreboardBox = this.makeBox("scoreboard", 128);
        this.loreBox = this.makeBox("lore", 64);
        this.multBox = this.makeBox("mult", 16);
        this.queueBox = this.makeBox("queue", 8);
        this.debounceBox = this.makeBox("debounce", 8);
        this.rowsBox = this.makeBox("rows", 8);
        this.baseSlotsBox = this.makeBox("baseSlots", 8);
        this.safeWBox = this.makeBox("safeW", 4);
        this.safeHBox = this.makeBox("safeH", 4);
        this.whitelistBox = this.makeBox("whitelist", 1024);
        PacketHandler.sendToServer(new C2SBasicSettingsRequestPacket());
    }

    @Override
    public void tick() {
        super.tick();
        long v = ClientBasicSettingsState.version();
        if (v != this.renderedVersion) {
            this.renderedVersion = v;
            if (ClientBasicSettingsState.received()) {
                this.syncFromState();
                if ("gui.dn.basic.sending".equals(this.statusKey)) {
                    this.statusKey = "";
                }
            }
        }
    }

    // ================================================================ 布局

    private void put(String key, int x, int y, int w, int h) {
        this.R.put(key, new int[]{x, y, w, h});
    }

    private int[] r(String key) {
        int[] rect = this.R.get(key);
        return rect == null ? new int[]{0, 0, 0, 0} : rect;
    }

    private boolean hit(String key, double mx, double my) {
        int[] rect = this.r(key);
        return DnConfigChrome.inRect(mx, my, rect[0], rect[1], rect[2], rect[3]);
    }

    private void computeLayout() {
        this.R.clear();
        int contentTop = HEADER_H + 8;
        this.put("back", this.width - PAD - 84, (HEADER_H - 18) / 2, 84, 18);
        this.put("hint", PAD, contentTop, this.width - PAD * 2, 12);
        int rowsTop = contentTop + 16;
        int innerW = this.width - PAD * 2;
        int colW = Math.max(160, (innerW - COL_GAP) / 2);
        int fieldW = Math.max(40, colW - LABEL_W - 6);
        int leftX = PAD;
        int rightX = PAD + colW + COL_GAP;
        // 保存按钮：正常窗口贴在字段区下方（与原布局一致），矮窗口改钉在状态行上方。
        int saveY = Math.min(rowsTop + 6 * ROW_H + 2, Math.max(rowsTop, this.height - 20 - 24));
        this.put("save", this.width - PAD - 96, saveY, 96, 20);
        this.put("status", PAD, this.height - 20, this.width - PAD * 2, 12);
        int viewH = Math.max(1, saveY - 2 - rowsTop);
        int maxScroll = Math.max(0, 6 * ROW_H - viewH);
        this.scroll = Math.max(0, Math.min(maxScroll, this.scroll));
        String[] left = {"currency", "scoreboard", "lore", "mode", "mult", "queue"};
        String[] right = {"debounce", "rows", "baseSlots", "safeW", "safeH", "whitelist"};
        this.putRow(left, leftX, rowsTop - this.scroll, colW, fieldW, 0);
        this.putRow(right, rightX, rowsTop - this.scroll, colW, fieldW, 0);
    }

    private void putRow(String[] ids, int x, int rowsTop, int colW, int fieldW, int from) {
        for (int i = from; i < ids.length; i++) {
            int y = rowsTop + i * ROW_H;
            this.put(ids[i], x + LABEL_W, y + 2, fieldW, FIELD_H);
        }
    }

    /** 滚动后同步 EditBox 的位置与可见性（EditBox 由 super.render 绘制，不随 scissor 裁剪，只能自己藏）。 */
    private void syncBoxes() {
        int rowsTop = this.r("hint")[1] + 16;
        int viewH = Math.max(1, this.r("save")[1] - 2 - rowsTop);
        String[] ids = {"scoreboard", "lore", "mult", "queue", "debounce", "rows",
                "baseSlots", "safeW", "safeH", "whitelist"};
        for (String id : ids) {
            EditBox b = this.box(id);
            int[] rect = this.r(id);
            if (b == null || rect[2] <= 0) {
                continue;
            }
            b.setVisible(rect[1] >= rowsTop && rect[1] + rect[3] <= rowsTop + viewH);
            b.setX(rect[0] + 3);
            b.setY(rect[1] + 3);
        }
    }

    private EditBox makeBox(String key, int maxLen) {
        int[] rect = this.r(key);
        EditBox box = new EditBox(this.font, rect[0] + 3, rect[1] + 3,
                Math.max(10, rect[2] - 6), Math.max(9, rect[3] - 6), Component.empty());
        box.setMaxLength(maxLen);
        box.setBordered(false);
        box.setTextColor(DnTokens.GLASS_TEXT);
        box.setTextColorUneditable(DnTokens.GLASS_TEXT_FAINT);
        this.addRenderableWidget(box);
        return box;
    }

    private EditBox box(String key) {
        return switch (key) {
            case "scoreboard" -> this.scoreboardBox;
            case "lore" -> this.loreBox;
            case "mult" -> this.multBox;
            case "queue" -> this.queueBox;
            case "debounce" -> this.debounceBox;
            case "rows" -> this.rowsBox;
            case "baseSlots" -> this.baseSlotsBox;
            case "safeW" -> this.safeWBox;
            case "safeH" -> this.safeHBox;
            case "whitelist" -> this.whitelistBox;
            default -> null;
        };
    }

    // ================================================================ 数据同步

    private void syncFromState() {
        this.currency = ClientBasicSettingsState.currencyType();
        this.mode = ClientBasicSettingsState.manufactureMode();
        if (this.box("scoreboard") != null) {
            this.scoreboardBox.setValue(ClientBasicSettingsState.currencyScoreboard());
            this.loreBox.setValue(ClientBasicSettingsState.priceLoreKeyword());
            this.multBox.setValue(formatDouble(ClientBasicSettingsState.timeMultiplier()));
            this.queueBox.setValue(Integer.toString(ClientBasicSettingsState.maxQueueSize()));
            this.debounceBox.setValue(Integer.toString(ClientBasicSettingsState.saveDebounceMs()));
            this.rowsBox.setValue(Integer.toString(ClientBasicSettingsState.warehouseRows()));
            this.baseSlotsBox.setValue(Integer.toString(ClientBasicSettingsState.baseSlots()));
            this.safeWBox.setValue(Integer.toString(ClientBasicSettingsState.safeBoxWidth()));
            this.safeHBox.setValue(Integer.toString(ClientBasicSettingsState.safeBoxHeight()));
            this.whitelistBox.setValue(String.join(", ", ClientBasicSettingsState.uiWhitelist()));
        }
    }

    private static String formatDouble(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            return Long.toString((long) v);
        }
        return Double.toString(v);
    }

    private boolean currencyAvailable(String type) {
        return switch (type) {
            case "vault" -> ClientBasicSettingsState.vaultAvailable();
            case "playerpoints" -> ClientBasicSettingsState.playerPointsAvailable();
            default -> true;
        };
    }

    private void cycleCurrency() {
        int start = 0;
        for (int i = 0; i < CURRENCIES.length; i++) {
            if (CURRENCIES[i].equals(this.currency)) {
                start = i;
                break;
            }
        }
        for (int step = 1; step <= CURRENCIES.length; step++) {
            String cand = CURRENCIES[(start + step) % CURRENCIES.length];
            if (this.currencyAvailable(cand)) {
                this.currency = cand;
                return;
            }
        }
    }

    private void cycleMode() {
        this.mode = MODES[0].equals(this.mode) ? MODES[1] : MODES[0];
    }

    private boolean save() {
        if (!ClientBasicSettingsState.editable()) {
            this.statusKey = "gui.dn.basic.readonly";
            this.statusOk = false;
            return false;
        }
        double mult;
        int queue;
        int debounce;
        int rows;
        int baseSlots;
        int safeW;
        int safeH;
        try {
            mult = Double.parseDouble(this.multBox.getValue().trim());
            queue = Integer.parseInt(this.queueBox.getValue().trim());
            debounce = Integer.parseInt(this.debounceBox.getValue().trim());
            rows = Integer.parseInt(this.rowsBox.getValue().trim());
            baseSlots = Integer.parseInt(this.baseSlotsBox.getValue().trim());
            safeW = Integer.parseInt(this.safeWBox.getValue().trim());
            safeH = Integer.parseInt(this.safeHBox.getValue().trim());
        } catch (NumberFormatException ex) {
            this.statusKey = "gui.dn.basic.bad_number";
            this.statusOk = false;
            return false;
        }
        List<String> whitelist = new ArrayList<>();
        for (String part : this.whitelistBox.getValue().split("[,，;；\\s]+")) {
            String s = part.trim();
            if (!s.isEmpty() && !whitelist.contains(s)) {
                whitelist.add(s);
            }
        }
        PacketHandler.sendToServer(new C2SBasicSettingsSavePacket(
                this.currency,
                this.scoreboardBox.getValue().trim(),
                this.loreBox.getValue().trim(),
                this.mode,
                mult, queue, debounce, rows, baseSlots, safeW, safeH, whitelist));
        this.statusKey = "gui.dn.basic.sending";
        this.statusOk = true;
        return true;
    }

    // ================================================================ 输入

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (this.hit("back", mouseX, mouseY)) {
                DnHubScreen.open();
                return true;
            }
            if (this.hit("save", mouseX, mouseY)) {
                this.save();
                return true;
            }
            if (ClientBasicSettingsState.editable()) {
                if (this.hit("currency", mouseX, mouseY)) {
                    this.cycleCurrency();
                    return true;
                }
                if (this.hit("mode", mouseX, mouseY)) {
                    this.cycleMode();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        this.computeLayout();
        int rowsTop = this.r("hint")[1] + 16;
        int viewH = Math.max(1, this.r("save")[1] - 2 - rowsTop);
        int maxScroll = Math.max(0, 6 * ROW_H - viewH);
        if (maxScroll > 0) {
            this.scroll = Math.max(0, Math.min(maxScroll, this.scroll - (int) Math.round(delta * ROW_H)));
            this.computeLayout();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            DnHubScreen.open();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    // ================================================================ 渲染

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        this.computeLayout();
        gg.fill(0, 0, this.width, this.height, DnTokens.GLASS_SCRIM);
        DnConfigChrome.glassPanel(gg, 0, 0, this.width, this.height);
        DnConfigChrome.glassHeader(gg, 0, 0, this.width, HEADER_H);
        DnConfigChrome.glassTitle(gg, this.font, PAD, 0, 320, HEADER_H,
                Component.translatable("gui.dn.basic.title"));
        int[] back = this.r("back");
        DnConfigChrome.glassButton(gg, this.font, back[0], back[1], back[2], back[3],
                Component.translatable("gui.dn.basic.back"),
                DnConfigChrome.inRect(mouseX, mouseY, back[0], back[1], back[2], back[3]), true);

        int[] hint = this.r("hint");
        String hintText = tr(ClientBasicSettingsState.editable() ? "gui.dn.basic.hint" : "gui.dn.basic.readonly");
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, hintText, hint[2]),
                hint[0], hint[1], DnTokens.GLASS_TEXT_FAINT, false);

        int rowsTop = hint[1] + 16;
        int innerW = this.width - PAD * 2;
        int colW = Math.max(160, (innerW - COL_GAP) / 2);
        int fieldW = Math.max(40, colW - LABEL_W - 6);
        int leftX = PAD;
        int rightX = PAD + colW + COL_GAP;
        String[] left = {"currency", "scoreboard", "lore", "mode", "mult", "queue"};
        String[] right = {"debounce", "rows", "baseSlots", "safeW", "safeH", "whitelist"};
        int viewH = Math.max(1, this.r("save")[1] - 2 - rowsTop);
        boolean clipped = 6 * ROW_H > viewH;
        if (clipped) {
            gg.enableScissor(0, rowsTop - 1, this.width, rowsTop + viewH + 1);
        }
        try {
            this.renderColumn(gg, mouseX, mouseY, left, leftX, rowsTop - this.scroll, colW, fieldW);
            this.renderColumn(gg, mouseX, mouseY, right, rightX, rowsTop - this.scroll, colW, fieldW);
        } finally {
            if (clipped) {
                gg.disableScissor();
            }
        }
        if (clipped) {
            DnConfigChrome.glassScrollbar(gg, this.width - PAD + 4, rowsTop, viewH, 6 * ROW_H,
                    this.scroll, false);
        }
        this.syncBoxes();

        int[] save = this.r("save");
        DnConfigChrome.glassButton(gg, this.font, save[0], save[1], save[2], save[3],
                Component.translatable("gui.dn.basic.save"),
                DnConfigChrome.inRect(mouseX, mouseY, save[0], save[1], save[2], save[3]),
                ClientBasicSettingsState.editable());

        if (!this.statusKey.isEmpty()) {
            int[] st = this.r("status");
            String text = tr(this.statusKey);
            gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, text, st[2]),
                    st[0], st[1], this.statusOk ? DnTokens.GLASS_TEXT_SECONDARY : DnTokens.GLASS_DANGER, false);
        }
        super.render(gg, mouseX, mouseY, partialTick);
    }

    private void renderColumn(GuiGraphics gg, int mouseX, int mouseY, String[] ids, int x, int rowsTop,
                              int colW, int fieldW) {
        for (int i = 0; i < ids.length; i++) {
            String id = ids[i];
            int y = rowsTop + i * ROW_H;
            String label = tr("gui.dn.basic.label." + id);
            gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, label, LABEL_W - 2),
                    x, y + 6, DnTokens.GLASS_TEXT_SECONDARY, false);
            int fx = x + LABEL_W;
            int fy = y + 2;
            boolean toggle = "currency".equals(id) || "mode".equals(id);
            gg.fill(fx, fy, fx + fieldW, fy + FIELD_H, DnTokens.GLASS_CARD);
            if (toggle) {
                boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, fx, fy, fieldW, FIELD_H);
                gg.renderOutline(fx, fy, fieldW, FIELD_H, hovered ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_EDGE);
                String valueKey = "currency".equals(id)
                        ? "gui.dn.basic.currency." + this.currency
                        : "gui.dn.basic.mode." + this.mode;
                String valueText = tr(valueKey) + " ▸";
                gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, valueText, fieldW - 8),
                        fx + 4, fy + 4, DnTokens.GLASS_TEXT, false);
            } else {
                gg.renderOutline(fx, fy, fieldW, FIELD_H, DnTokens.GLASS_EDGE);
            }
        }
    }

    private String tr(String key) {
        return Component.translatable(key).getString();
    }
}
