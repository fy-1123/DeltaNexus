package com.deltanexus.system.client.gui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.deltanexus.system.client.AdminItemClientState;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SAdminItemActionPacket;
import com.deltanexus.system.network.packet.C2SAdminItemQueryPacket;
import com.deltanexus.system.network.packet.S2CAdminItemStatePacket;
import com.deltanexus.system.network.packet.S2CAdminItemStatePacket.Good;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * 管理员物品属性后台（0.6.14，2 期反馈 ③）。
 *
 * <p><b>它是什么</b>：从功能大厅「管理员」页签进入的全屏玻璃界面，用来按物品快速配置
 * 「占格尺寸 / 胸挂背包容器 / 直接上架交易行」三件事。左边是搜索框 + 物品图标网格
 * （仿创造模式物品栏），右边是选中物品的三段属性表单；所有写入都走服务端包，
 * 服务端权限口径与功能大厅的「管理员」页签一致（OP2 + 功能未禁用）。</p>
 *
 * <p><b>数据流</b>：点物品 → 发 {@link C2SAdminItemQueryPacket}；任何修改 →
 * 发 {@link C2SAdminItemActionPacket}。服务端处理完都会回一份
 * {@link S2CAdminItemStatePacket} 全量快照，{@code tick()} 比对版本号后套入本地字段。</p>
 *
 * <p><b>视觉</b>：颜色一律来自 {@link DnTokens}，控件沿用 {@link DnConfigChrome} 的玻璃组件，
 * 满足 {@code build/check-ui-tokens.py} 的零颜色字面量要求。</p>
 */
public class AdminItemScreen extends Screen {

    // ================================================================ 几何常量

    private static final int PAD = 12;
    private static final int HEADER_H = 28;
    private static final int CELL = 26;
    private static final int FIELD_H = 16;
    private static final int BTN_H = 16;
    private static final int FOOTER_H = 22;
    private static final int MAX_ID = 128;
    private static final int MAX_NAME = 64;

    private static final String ACT_SIZE_SET = "size_set";
    private static final String ACT_SIZE_CLEAR = "size_clear";
    private static final String ACT_GEAR_SET = "gear_set";
    private static final String ACT_GEAR_CLEAR = "gear_clear";
    private static final String ACT_TRADE_ADD = "trade_add";

    // ================================================================ 布局缓存

    /** 上一帧算出的矩形（输入处理与渲染共用同一份坐标，避免两处各算一遍对不上）。 */
    private final Map<String, int[]> R = new HashMap<>();
    private int cellCols = 1;

    // ================================================================ 控件 / 状态

    private EditBox searchBox;
    private EditBox goodIdBox;
    private EditBox displayBox;
    private EditBox priceBox;

    private String searchText = "";
    private boolean searchDirty = true;
    private List<ItemStack> filtered = List.of();
    private int scroll;

    /** 当前选中的物品 id（点击格子时立即写入，不等服务端回包）。 */
    private String selectedId = "";
    /** 上一次把服务端快照字段套进来的物品 id（用于判断「换物品了」→ 重置交易行表单）。 */
    private String appliedItemId = "";
    private long appliedVersion = -1L;
    private boolean selectedValid;

    private int sizeW = 1;
    private int sizeH = 1;
    private boolean sizeCustom;
    /** 0 = 无，1 = 胸挂（rig），2 = 背包（backpack）。 */
    private int gearKindIdx;
    private int gearW = 4;
    private int gearH = 3;
    private int catIndex;
    private String goodIdText = "";
    private String displayText = "";
    private String priceText = "";

    private String statusText = "";
    private boolean statusOk = true;
    private ItemStack hoveredStack;

    public AdminItemScreen() {
        super(Component.translatable("gui.dn.itemadmin.title"));
    }

    /** 打开本界面（唯一入口：功能大厅「管理员」页签）。 */
    public static void open() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            minecraft.setScreen(new AdminItemScreen());
        }
    }

    // ================================================================ 生命周期

    @Override
    protected void init() {
        super.init();
        this.computeLayout();
        this.searchBox = this.makeBox(this.r("search"), 64);
        this.searchBox.setValue(this.searchText);
        this.searchBox.setResponder(s -> {
            this.searchText = s;
            this.searchDirty = true;
        });
        this.goodIdBox = this.makeBox(this.r("goodId"), MAX_NAME);
        this.displayBox = this.makeBox(this.r("dispName"), MAX_NAME);
        this.priceBox = this.makeBox(this.r("price"), 16);
        this.syncBoxValues();
        this.updateBoxVisibility();
        this.searchDirty = true;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.searchDirty) {
            this.rebuildFiltered();
        }
        long v = AdminItemClientState.version();
        if (v != this.appliedVersion) {
            S2CAdminItemStatePacket s = AdminItemClientState.get();
            if (s != null) {
                this.applyState(s);
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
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
        int contentBottom = this.height - FOOTER_H;
        int innerW = this.width - PAD * 2;
        int leftW = Math.max(200, Math.min(380, (int) (innerW * 0.40)));
        int leftX = PAD;
        int gridTop = contentTop + 24;
        put("back", this.width - PAD - 84, (HEADER_H - 18) / 2, 84, 18);
        put("search", leftX, contentTop, leftW, FIELD_H);
        this.cellCols = Math.max(1, (leftW - 6) / CELL);
        put("grid", leftX, gridTop, leftW, Math.max(CELL, contentBottom - gridTop));

        int rx = PAD + leftW + PAD;
        int rw = Math.max(180, this.width - PAD - rx);
        int y = contentTop;
        put("itemHead", rx, y, rw, 34);
        y += 38;

        // ---- 占格尺寸
        put("secSize", rx, y, rw, DnConfigChrome.SECTION_H);
        y += DnConfigChrome.SECTION_H + 4;
        int sx = rx + 44;
        put("sizeWMinus", sx, y, 16, BTN_H);
        put("sizeWVal", sx + 18, y, 22, BTN_H);
        put("sizeWPlus", sx + 42, y, 16, BTN_H);
        int shx = sx + 68;
        put("sizeHMinus", shx, y, 16, BTN_H);
        put("sizeHVal", shx + 18, y, 22, BTN_H);
        put("sizeHPlus", shx + 42, y, 16, BTN_H);
        put("sizeTag", shx + 62, y + 3, Math.max(40, rw - 44 - 62 - 6), 10);
        y += 22;
        put("sizeApply", rx, y, 56, BTN_H);
        put("sizeReset", rx + 60, y, 76, BTN_H);
        y += 24;

        // ---- 装备容器
        put("secGear", rx, y, rw, DnConfigChrome.SECTION_H);
        y += DnConfigChrome.SECTION_H + 4;
        put("kind0", rx, y, 52, BTN_H);
        put("kind1", rx + 56, y, 52, BTN_H);
        put("kind2", rx + 112, y, 52, BTN_H);
        y += 22;
        int gsx = rx + 44;
        put("gearWMinus", gsx, y, 16, BTN_H);
        put("gearWVal", gsx + 18, y, 22, BTN_H);
        put("gearWPlus", gsx + 42, y, 16, BTN_H);
        int gshx = gsx + 68;
        put("gearHMinus", gshx, y, 16, BTN_H);
        put("gearHVal", gshx + 18, y, 22, BTN_H);
        put("gearHPlus", gshx + 42, y, 16, BTN_H);
        y += 22;
        put("gearApply", rx, y, 56, BTN_H);
        put("gearClear", rx + 60, y, 76, BTN_H);
        y += 24;

        // ---- 上架交易行
        put("secTrade", rx, y, rw, DnConfigChrome.SECTION_H);
        y += DnConfigChrome.SECTION_H + 4;
        put("catPrev", rx + 44, y, 18, BTN_H);
        int catW = Math.max(60, Math.min(200, rw - 44 - 40));
        put("catVal", rx + 64, y, catW, BTN_H);
        put("catNext", rx + 64 + catW + 2, y, 18, BTN_H);
        y += 22;
        int fieldW = Math.max(80, rw - 64);
        put("goodId", rx + 64, y, fieldW, FIELD_H);
        y += 22;
        put("dispName", rx + 64, y, fieldW, FIELD_H);
        y += 22;
        put("price", rx + 64, y, Math.min(90, fieldW), FIELD_H);
        y += 22;
        put("upload", rx, y, 90, BTN_H);
        y += 24;
        put("secListed", rx, y, rw, DnConfigChrome.SECTION_H);
        y += DnConfigChrome.SECTION_H + 4;
        put("listed", rx, y, rw, Math.max(0, contentBottom - y));
        put("status", PAD, this.height - 20, this.width - PAD * 2, 14);
    }

    private EditBox makeBox(int[] rect, int maxLen) {
        EditBox box = new EditBox(this.font, rect[0] + 3, rect[1] + 3,
                Math.max(10, rect[2] - 6), Math.max(9, rect[3] - 6), Component.empty());
        box.setMaxLength(maxLen);
        box.setBordered(false);
        box.setTextColor(DnTokens.GLASS_TEXT);
        box.setTextColorUneditable(DnTokens.GLASS_TEXT_FAINT);
        this.addRenderableWidget(box);
        return box;
    }

    // ================================================================ 数据

    private void rebuildFiltered() {
        String q = this.searchBox == null ? "" : this.searchBox.getValue().trim().toLowerCase(Locale.ROOT);
        String[] terms = q.isEmpty() ? new String[0] : q.split("\\s+");
        List<ItemStack> out = new ArrayList<>();
        for (Item item : ForgeRegistries.ITEMS.getValues()) {
            if (item == Items.AIR) {
                continue;
            }
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(item);
            if (key == null) {
                continue;
            }
            String id = key.toString().toLowerCase(Locale.ROOT);
            String name = null;
            boolean match = true;
            for (String term : terms) {
                if (name == null) {
                    name = new ItemStack(item).getHoverName().getString().toLowerCase(Locale.ROOT);
                }
                if (!id.contains(term) && !name.contains(term)) {
                    match = false;
                    break;
                }
            }
            if (match) {
                out.add(new ItemStack(item));
            }
        }
        this.filtered = out;
        this.scroll = 0;
        this.searchDirty = false;
    }

    private boolean hasItem() {
        S2CAdminItemStatePacket s = AdminItemClientState.get();
        return s != null && s.itemValid && !this.selectedId.isEmpty() && this.selectedId.equals(s.itemId);
    }

    private void applyState(S2CAdminItemStatePacket s) {
        this.appliedVersion = AdminItemClientState.version();
        if (!s.messageKey().isEmpty()) {
            this.statusText = tr(s.messageKey(), s.messageArg());
            this.statusOk = s.ok();
        }
        // 无权限回包不改表单（否则会拿默认值覆盖玩家刚选中的物品）
        if ("msg.dn.itemadmin.no_perm".equals(s.messageKey())) {
            this.updateBoxVisibility();
            return;
        }
        if (s.itemValid && s.itemId().equals(this.selectedId)) {
            this.selectedValid = true;
            this.sizeW = s.sizeW();
            this.sizeH = s.sizeH();
            this.sizeCustom = s.sizeCustom();
            this.gearKindIdx = kindIdx(s.gearKind());
            this.gearW = s.gearW() >= 1 ? s.gearW() : defaultDim(this.gearKindIdx, true);
            this.gearH = s.gearH() >= 1 ? s.gearH() : defaultDim(this.gearKindIdx, false);
            if (s.categories().size() > 0) {
                this.catIndex = Math.max(0, Math.min(this.catIndex, s.categories().size() - 1));
            } else {
                this.catIndex = 0;
            }
            if (!s.itemId().equals(this.appliedItemId)) {
                this.appliedItemId = s.itemId();
                this.resetTradeFields(s);
            }
        } else if (!s.itemId().isEmpty() && s.itemId().equals(this.selectedId)) {
            this.selectedValid = false;
        }
        this.updateBoxVisibility();
    }

    private void resetTradeFields(S2CAdminItemStatePacket s) {
        String path = s.itemId();
        int colon = path.indexOf(':');
        if (colon >= 0) {
            path = path.substring(colon + 1);
        }
        this.goodIdText = path.replaceAll("[^A-Za-z0-9_.\\-]", "_");
        Item item = itemOf(s.itemId());
        this.displayText = item == null ? path : new ItemStack(item).getHoverName().getString();
        this.priceText = String.valueOf(Math.max(1L, s.suggestedPrice()));
        this.syncBoxValues();
    }

    private void syncBoxValues() {
        if (this.goodIdBox != null) {
            if (!this.goodIdText.equals(this.goodIdBox.getValue())) {
                this.goodIdBox.setValue(this.goodIdText);
            }
        }
        if (this.displayBox != null) {
            if (!this.displayText.equals(this.displayBox.getValue())) {
                this.displayBox.setValue(this.displayText);
            }
        }
        if (this.priceBox != null) {
            if (!this.priceText.equals(this.priceBox.getValue())) {
                this.priceBox.setValue(this.priceText);
            }
        }
    }

    private void updateBoxVisibility() {
        boolean show = this.hasItem();
        if (this.goodIdBox != null) {
            this.goodIdBox.setVisible(show);
        }
        if (this.displayBox != null) {
            this.displayBox.setVisible(show);
        }
        if (this.priceBox != null) {
            this.priceBox.setVisible(show);
        }
    }

    private void selectItem(ItemStack stack) {
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (key == null) {
            return;
        }
        String id = key.toString();
        if (id.equals(this.selectedId)) {
            return;
        }
        this.selectedId = id;
        this.selectedValid = false;
        this.appliedItemId = "";
        this.sizeW = 1;
        this.sizeH = 1;
        this.sizeCustom = false;
        this.gearKindIdx = 0;
        this.gearW = 4;
        this.gearH = 3;
        this.goodIdText = key.getPath().replaceAll("[^A-Za-z0-9_.\\-]", "_");
        this.displayText = stack.getHoverName().getString();
        this.priceText = "1";
        this.syncBoxValues();
        this.updateBoxVisibility();
        this.statusText = tr("msg.dn.itemadmin.loading", "");
        this.statusOk = true;
        PacketHandler.sendToServer(new C2SAdminItemQueryPacket(id));
    }

    private void blurFields() {
        this.setFocused(null);
    }

    private void sendAction(String action, String kind, String catId, String goodId,
                            String display, double price, int w, int h) {
        PacketHandler.sendToServer(new C2SAdminItemActionPacket(
                action, this.selectedId, kind, catId, goodId, display, price, w, h));
        this.statusText = tr("msg.dn.itemadmin.requesting", "");
        this.statusOk = true;
    }

    // ================================================================ 小工具

    private static String tr(String key, String arg) {
        try {
            return arg == null || arg.isEmpty()
                    ? Component.translatable(key).getString()
                    : Component.translatable(key, arg).getString();
        } catch (Exception e) {
            return key;
        }
    }

    private static int clampDim(int v) {
        return Math.max(1, Math.min(9, v));
    }

    private static int kindIdx(String kindId) {
        GearKind kind = GearKind.byId(kindId);
        if (kind == GearKind.RIG) {
            return 1;
        }
        if (kind == GearKind.BACKPACK) {
            return 2;
        }
        return 0;
    }

    private static GearKind kindOf(int idx) {
        if (idx == 1) {
            return GearKind.RIG;
        }
        if (idx == 2) {
            return GearKind.BACKPACK;
        }
        return null;
    }

    private static int defaultDim(int idx, boolean width) {
        GearKind kind = kindOf(idx);
        if (kind == null) {
            return width ? 4 : 3;
        }
        return width ? kind.defaultSize().w() : kind.defaultSize().h();
    }

    private static Item itemOf(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id == null ? "" : id);
        if (key == null) {
            return null;
        }
        Item item = ForgeRegistries.ITEMS.getValue(key);
        return item == null || item == Items.AIR ? null : item;
    }

    private static String idOf(ItemStack stack) {
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
        return key == null ? "" : key.toString();
    }

    // ================================================================ 渲染

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        this.computeLayout();
        this.hoveredStack = null;
        gg.fill(0, 0, this.width, this.height, DnTokens.GLASS_SCRIM);
        DnConfigChrome.glassPanel(gg, 0, 0, this.width, this.height);
        DnConfigChrome.glassHeader(gg, 0, 0, this.width, HEADER_H);
        DnConfigChrome.glassTitle(gg, this.font, PAD, 0, 260, HEADER_H,
                Component.translatable("gui.dn.itemadmin.title"));
        int[] back = this.r("back");
        DnConfigChrome.glassButton(gg, this.font, back[0], back[1], back[2], back[3],
                Component.translatable("gui.dn.itemadmin.back"),
                DnConfigChrome.inRect(mouseX, mouseY, back[0], back[1], back[2], back[3]), true);

        this.drawFieldBack(gg, this.r("search"));
        if (this.searchText.isEmpty() && (this.searchBox == null || !this.searchBox.isFocused())) {
            int[] sr = this.r("search");
            gg.drawString(this.font, tr("gui.dn.itemadmin.search", ""),
                    sr[0] + 5, sr[1] + 5, DnTokens.GLASS_TEXT_FAINT, false);
        }
        this.renderGrid(gg, mouseX, mouseY);
        this.renderRight(gg, mouseX, mouseY);
        if (!this.statusText.isEmpty()) {
            int[] st = this.r("status");
            gg.drawString(this.font,
                    DnConfigChrome.ellipsize(this.font, this.statusText, st[2]),
                    st[0], st[1], this.statusOk ? DnTokens.GLASS_TEXT_SECONDARY : DnTokens.GLASS_DANGER,
                    false);
        }
        super.render(gg, mouseX, mouseY, partialTick);
        if (this.hoveredStack != null) {
            gg.renderTooltip(this.font, this.hoveredStack, mouseX, mouseY);
        }
    }

    private void drawFieldBack(GuiGraphics gg, int[] rect) {
        gg.fill(rect[0], rect[1], rect[0] + rect[2], rect[1] + rect[3], DnTokens.GLASS_CARD);
        gg.renderOutline(rect[0], rect[1], rect[2], rect[3], DnTokens.GLASS_EDGE);
    }

    private void renderGrid(GuiGraphics gg, int mouseX, int mouseY) {
        int[] g = this.r("grid");
        int gx = g[0];
        int gy = g[1];
        int gw = g[2];
        int gh = g[3];
        gg.fill(gx, gy, gx + gw, gy + gh, DnTokens.GLASS_CARD);
        gg.renderOutline(gx, gy, gw, gh, DnTokens.GLASS_EDGE);
        if (this.filtered.isEmpty()) {
            gg.drawString(this.font, tr("gui.dn.itemadmin.empty", ""), gx + 4, gy + 4,
                    DnTokens.GLASS_TEXT_FAINT, false);
            return;
        }
        int totalRows = (this.filtered.size() + this.cellCols - 1) / this.cellCols;
        int maxScroll = Math.max(0, totalRows * CELL - gh);
        this.scroll = Math.max(0, Math.min(this.scroll, maxScroll));
        boolean inGrid = DnConfigChrome.inRect(mouseX, mouseY, gx, gy, gw, gh);
        gg.enableScissor(gx, gy, gx + gw, gy + gh);
        try {
            for (int i = 0; i < this.filtered.size(); i++) {
                int col = i % this.cellCols;
                int row = i / this.cellCols;
                int x = gx + col * CELL;
                int y = gy + row * CELL - this.scroll;
                if (y + CELL < gy || y > gy + gh) {
                    continue;
                }
                ItemStack stack = this.filtered.get(i);
                boolean selected = idOf(stack).equals(this.selectedId);
                int cx = x + 1;
                int cy = y + 1;
                int cw = CELL - 2;
                boolean hover = inGrid && DnConfigChrome.inRect(mouseX, mouseY, cx, cy, cw, cw);
                if (selected) {
                    gg.fill(cx, cy, cx + cw, cy + cw, DnTokens.GLASS_CARD_SELECTED);
                } else if (hover) {
                    gg.fill(cx, cy, cx + cw, cy + cw, DnTokens.GLASS_CARD_HOVER);
                }
                if (selected) {
                    gg.renderOutline(cx, cy, cw, cw, DnTokens.GLASS_TOGGLE_ON_EDGE);
                }
                gg.renderItem(stack, x + (CELL - 16) / 2, y + (CELL - 16) / 2);
                if (hover) {
                    this.hoveredStack = stack;
                }
            }
        } finally {
            gg.disableScissor();
        }
        if (inGrid) {
            DnConfigChrome.glassScrollbar(gg, gx + gw - 4, gy, gh, totalRows * CELL, this.scroll, false);
        }
    }

    private void renderRight(GuiGraphics gg, int mouseX, int mouseY) {
        int[] head = this.r("itemHead");
        int rx = head[0];
        int rw = head[2];
        if (!this.selectedId.isEmpty()) {
            ItemStack stack = new ItemStack(itemOf(this.selectedId));
            if (!stack.isEmpty()) {
                gg.renderItem(stack, rx, head[1] + 4);
                String name = stack.getHoverName().getString();
                gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, name, rw - 26),
                        rx + 24, head[1] + 5, DnTokens.GLASS_TEXT, false);
                gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, this.selectedId, rw - 26),
                        rx + 24, head[1] + 17, DnTokens.GLASS_TEXT_FAINT, false);
            }
        }
        if (!this.hasItem()) {
            gg.drawString(this.font,
                    DnConfigChrome.ellipsize(this.font,
                            tr(this.selectedId.isEmpty() ? "gui.dn.itemadmin.pick" : "msg.dn.itemadmin.loading", ""),
                            rw),
                    rx, head[1] + 44, DnTokens.GLASS_TEXT_FAINT, false);
            return;
        }
        // ---- 占格尺寸
        int[] secSize = this.r("secSize");
        DnConfigChrome.glassSectionHeader(gg, this.font, secSize[0], secSize[1], secSize[2],
                Component.translatable("gui.dn.itemadmin.sec.size"));
        int[] swm = this.r("sizeWMinus");
        this.drawLabel(gg, "gui.dn.itemadmin.size", rx, swm[1]);
        this.renderStepper(gg, "sizeW", this.sizeW, mouseX, mouseY);
        this.renderStepper(gg, "sizeH", this.sizeH, mouseX, mouseY);
        int[] stg = this.r("sizeTag");
        gg.drawString(this.font, tr(this.sizeCustom ? "gui.dn.itemadmin.size_custom"
                        : "gui.dn.itemadmin.size_default", ""),
                stg[0], stg[1], this.sizeCustom ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT_FAINT, false);
        this.renderButton(gg, "sizeApply", "gui.dn.itemadmin.apply", mouseX, mouseY);
        this.renderButton(gg, "sizeReset", "gui.dn.itemadmin.reset", mouseX, mouseY);

        // ---- 装备容器
        int[] secGear = this.r("secGear");
        DnConfigChrome.glassSectionHeader(gg, this.font, secGear[0], secGear[1], secGear[2],
                Component.translatable("gui.dn.itemadmin.sec.gear"));
        this.renderKind(gg, 0, "gui.dn.itemadmin.kind.none", mouseX, mouseY);
        this.renderKind(gg, 1, "gui.dn.itemadmin.kind.rig", mouseX, mouseY);
        this.renderKind(gg, 2, "gui.dn.itemadmin.kind.backpack", mouseX, mouseY);
        int[] gwm = this.r("gearWMinus");
        this.drawLabel(gg, "gui.dn.itemadmin.capacity", rx, gwm[1]);
        this.renderStepper(gg, "gearW", this.gearW, mouseX, mouseY);
        this.renderStepper(gg, "gearH", this.gearH, mouseX, mouseY);
        this.renderButton(gg, "gearApply", "gui.dn.itemadmin.apply", mouseX, mouseY);
        this.renderButton(gg, "gearClear", "gui.dn.itemadmin.clear", mouseX, mouseY);

        // ---- 上架交易行
        int[] secTrade = this.r("secTrade");
        DnConfigChrome.glassSectionHeader(gg, this.font, secTrade[0], secTrade[1], secTrade[2],
                Component.translatable("gui.dn.itemadmin.sec.trade"));
        int[] cp = this.r("catPrev");
        int[] cv = this.r("catVal");
        int[] cn = this.r("catNext");
        this.drawLabel(gg, "gui.dn.itemadmin.category", rx, cp[1]);
        DnConfigChrome.glassButton(gg, this.font, cp[0], cp[1], cp[2], cp[3],
                Component.literal("<"), this.hit("catPrev", mouseX, mouseY), true);
        this.drawFieldBack(gg, cv);
        S2CAdminItemStatePacket s = AdminItemClientState.get();
        String catName = "";
        if (s != null && s.categories().size() > 0 && this.catIndex >= 0 && this.catIndex < s.categories().size()) {
            catName = s.categories().get(this.catIndex).name();
        } else {
            catName = tr("gui.dn.itemadmin.no_category", "");
        }
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, catName, cv[2] - 6),
                cv[0] + 4, cv[1] + 4, DnTokens.GLASS_TEXT, false);
        DnConfigChrome.glassButton(gg, this.font, cn[0], cn[1], cn[2], cn[3],
                Component.literal(">"), this.hit("catNext", mouseX, mouseY), true);

        int[] gid = this.r("goodId");
        int[] disp = this.r("dispName");
        int[] price = this.r("price");
        this.drawLabel(gg, "gui.dn.itemadmin.good_id", rx, gid[1]);
        this.drawFieldBack(gg, gid);
        this.drawLabel(gg, "gui.dn.itemadmin.display_name", rx, disp[1]);
        this.drawFieldBack(gg, disp);
        this.drawLabel(gg, "gui.dn.itemadmin.price", rx, price[1]);
        this.drawFieldBack(gg, price);
        this.renderButton(gg, "upload", "gui.dn.itemadmin.upload", mouseX, mouseY);

        // ---- 已上架商品
        int[] secListed = this.r("secListed");
        DnConfigChrome.glassSectionHeader(gg, this.font, secListed[0], secListed[1], secListed[2],
                Component.translatable("gui.dn.itemadmin.sec.listed"));
        int[] lr = this.r("listed");
        List<Good> goods = s == null ? List.of() : s.goods();
        if (goods.isEmpty()) {
            gg.drawString(this.font, tr("gui.dn.itemadmin.no_goods", ""), lr[0], lr[1],
                    DnTokens.GLASS_TEXT_FAINT, false);
        } else {
            int ly = lr[1];
            for (Good g : goods) {
                if (ly + 12 > lr[1] + lr[3]) {
                    break;
                }
                String text = g.id() + "  ·  " + g.displayName()
                        + (g.enabled() ? "" : "  [" + tr("gui.dn.itemadmin.disabled", "") + "]");
                gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, text, lr[2] - 4),
                        lr[0] + 2, ly, DnTokens.GLASS_TEXT, false);
                ly += 12;
            }
        }
    }

    private void drawLabel(GuiGraphics gg, String key, int x, int y) {
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, tr(key, ""), 44),
                x, y + 4, DnTokens.GLASS_TEXT_SECONDARY, false);
    }

    private void renderStepper(GuiGraphics gg, String prefix, int value, int mouseX, int mouseY) {
        int[] minus = this.r(prefix + "Minus");
        int[] val = this.r(prefix + "Val");
        int[] plus = this.r(prefix + "Plus");
        DnConfigChrome.glassButton(gg, this.font, minus[0], minus[1], minus[2], minus[3],
                Component.literal("-"), this.hit(prefix + "Minus", mouseX, mouseY), true);
        gg.fill(val[0], val[1], val[0] + val[2], val[1] + val[3], DnTokens.GLASS_CARD_HOVER);
        gg.renderOutline(val[0], val[1], val[2], val[3], DnTokens.GLASS_EDGE);
        String text = String.valueOf(value);
        gg.drawString(this.font, text, val[0] + (val[2] - this.font.width(text)) / 2,
                val[1] + (val[3] - this.font.lineHeight) / 2 + 1, DnTokens.GLASS_TEXT, false);
        DnConfigChrome.glassButton(gg, this.font, plus[0], plus[1], plus[2], plus[3],
                Component.literal("+"), this.hit(prefix + "Plus", mouseX, mouseY), true);
        if (!prefix.startsWith("gear")) {
            int gx = plus[0] + plus[2] + 2;
            gg.drawString(this.font, "×", gx, val[1] + 4, DnTokens.GLASS_TEXT_FAINT, false);
        }
    }

    private void renderButton(GuiGraphics gg, String key, String labelKey, int mouseX, int mouseY) {
        int[] rect = this.r(key);
        DnConfigChrome.glassButton(gg, this.font, rect[0], rect[1], rect[2], rect[3],
                Component.translatable(labelKey), this.hit(key, mouseX, mouseY), true);
    }

    private void renderKind(GuiGraphics gg, int idx, String labelKey, int mouseX, int mouseY) {
        String key = "kind" + idx;
        int[] rect = this.r(key);
        boolean selected = this.gearKindIdx == idx;
        boolean hover = this.hit(key, mouseX, mouseY);
        int bg = selected ? DnTokens.GLASS_CARD_SELECTED
                : hover ? DnTokens.GLASS_BUTTON_HOVER : DnTokens.GLASS_BUTTON;
        int edge = selected ? DnTokens.GLASS_TOGGLE_ON_EDGE : DnTokens.GLASS_EDGE;
        gg.fill(rect[0], rect[1], rect[0] + rect[2], rect[1] + rect[3], bg);
        gg.renderOutline(rect[0], rect[1], rect[2], rect[3], edge);
        if (selected) {
            gg.fill(rect[0], rect[1] + rect[3] - 2, rect[0] + rect[2], rect[1] + rect[3],
                    DnTokens.GLASS_TOGGLE_ON_EDGE);
        }
        String label = tr(labelKey, "");
        gg.drawString(this.font, label,
                rect[0] + (rect[2] - this.font.width(label)) / 2,
                rect[1] + (rect[3] - this.font.lineHeight) / 2 + 1,
                selected ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT, false);
    }

    // ================================================================ 输入

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        this.computeLayout();
        if (this.hit("back", mouseX, mouseY)) {
            this.blurFields();
            DnHubScreen.open();
            return true;
        }
        int[] g = this.r("grid");
        if (DnConfigChrome.inRect(mouseX, mouseY, g[0], g[1], g[2], g[3])) {
            this.blurFields();
            int col = (int) ((mouseX - g[0]) / CELL);
            int row = (int) ((mouseY - g[1] + this.scroll) / CELL);
            if (col >= 0 && col < this.cellCols) {
                int idx = row * this.cellCols + col;
                if (idx >= 0 && idx < this.filtered.size()) {
                    this.selectItem(this.filtered.get(idx));
                }
            }
            return true;
        }
        if (this.hasItem() && this.clickRight(mouseX, mouseY)) {
            this.blurFields();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean clickRight(double mouseX, double mouseY) {
        if (this.hit("sizeWMinus", mouseX, mouseY)) {
            this.sizeW = clampDim(this.sizeW - 1);
            return true;
        }
        if (this.hit("sizeWPlus", mouseX, mouseY)) {
            this.sizeW = clampDim(this.sizeW + 1);
            return true;
        }
        if (this.hit("sizeHMinus", mouseX, mouseY)) {
            this.sizeH = clampDim(this.sizeH - 1);
            return true;
        }
        if (this.hit("sizeHPlus", mouseX, mouseY)) {
            this.sizeH = clampDim(this.sizeH + 1);
            return true;
        }
        if (this.hit("sizeApply", mouseX, mouseY)) {
            this.sendAction(ACT_SIZE_SET, "", "", "", "", 0D, this.sizeW, this.sizeH);
            return true;
        }
        if (this.hit("sizeReset", mouseX, mouseY)) {
            this.sendAction(ACT_SIZE_CLEAR, "", "", "", "", 0D, 0, 0);
            return true;
        }
        if (this.hit("kind0", mouseX, mouseY)) {
            this.gearKindIdx = 0;
            return true;
        }
        for (int i = 1; i <= 2; i++) {
            if (this.hit("kind" + i, mouseX, mouseY)) {
                this.gearKindIdx = i;
                this.gearW = defaultDim(i, true);
                this.gearH = defaultDim(i, false);
                return true;
            }
        }
        if (this.hit("gearWMinus", mouseX, mouseY)) {
            if (this.gearKindIdx != 0) {
                this.gearW = clampDim(this.gearW - 1);
            }
            return true;
        }
        if (this.hit("gearWPlus", mouseX, mouseY)) {
            if (this.gearKindIdx != 0) {
                this.gearW = clampDim(this.gearW + 1);
            }
            return true;
        }
        if (this.hit("gearHMinus", mouseX, mouseY)) {
            if (this.gearKindIdx != 0) {
                this.gearH = clampDim(this.gearH - 1);
            }
            return true;
        }
        if (this.hit("gearHPlus", mouseX, mouseY)) {
            if (this.gearKindIdx != 0) {
                this.gearH = clampDim(this.gearH + 1);
            }
            return true;
        }
        if (this.hit("gearApply", mouseX, mouseY)) {
            GearKind kind = kindOf(this.gearKindIdx);
            if (kind == null) {
                this.statusText = tr("msg.dn.itemadmin.gear_kind_invalid", "");
                this.statusOk = false;
            } else {
                this.sendAction(ACT_GEAR_SET, kind.id(), "", "", "", 0D, this.gearW, this.gearH);
            }
            return true;
        }
        if (this.hit("gearClear", mouseX, mouseY)) {
            this.sendAction(ACT_GEAR_CLEAR, "", "", "", "", 0D, 0, 0);
            return true;
        }
        if (this.hit("catPrev", mouseX, mouseY)) {
            S2CAdminItemStatePacket s = AdminItemClientState.get();
            int n = s == null ? 0 : s.categories().size();
            if (n > 0) {
                this.catIndex = (this.catIndex - 1 + n) % n;
            }
            return true;
        }
        if (this.hit("catNext", mouseX, mouseY)) {
            S2CAdminItemStatePacket s = AdminItemClientState.get();
            int n = s == null ? 0 : s.categories().size();
            if (n > 0) {
                this.catIndex = (this.catIndex + 1) % n;
            }
            return true;
        }
        if (this.hit("upload", mouseX, mouseY)) {
            this.upload();
            return true;
        }
        return false;
    }

    private void upload() {
        S2CAdminItemStatePacket s = AdminItemClientState.get();
        String catId = "";
        if (s != null && s.categories().size() > 0 && this.catIndex >= 0 && this.catIndex < s.categories().size()) {
            catId = s.categories().get(this.catIndex).id();
        }
        String goodId = this.goodIdBox == null ? "" : this.goodIdBox.getValue().trim();
        String display = this.displayBox == null ? "" : this.displayBox.getValue().trim();
        double price;
        try {
            price = Double.parseDouble(this.priceBox == null ? "" : this.priceBox.getValue().trim());
        } catch (Exception e) {
            this.statusText = tr("msg.dn.itemadmin.trade_price_invalid", "");
            this.statusOk = false;
            return;
        }
        if (!Double.isFinite(price) || price < 1D) {
            this.statusText = tr("msg.dn.itemadmin.trade_price_invalid", "");
            this.statusOk = false;
            return;
        }
        this.sendAction(ACT_TRADE_ADD, "", catId, goodId, display, price, 0, 0);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int[] g = this.r("grid");
        if (DnConfigChrome.inRect(mouseX, mouseY, g[0], g[1], g[2], g[3])) {
            int totalRows = (this.filtered.size() + this.cellCols - 1) / Math.max(1, this.cellCols);
            int maxScroll = Math.max(0, totalRows * CELL - g[3]);
            this.scroll = Math.max(0, Math.min(maxScroll,
                    this.scroll - (int) Math.round(delta * CELL * 2)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            DnHubScreen.open();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
