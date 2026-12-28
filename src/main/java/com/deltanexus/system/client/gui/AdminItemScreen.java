package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.deltanexus.system.client.AdminItemClientState;
import com.deltanexus.system.client.compat.TaczVariants;
import com.deltanexus.system.common.NbtSpec;
import com.deltanexus.system.grid.GearKind;
import com.deltanexus.system.grid.ItemVariants;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SAdminItemActionPacket;
import com.deltanexus.system.network.packet.C2SAdminItemQueryPacket;
import com.deltanexus.system.network.packet.S2CAdminItemStatePacket;
import com.deltanexus.system.network.packet.S2CAdminItemStatePacket.Good;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * 管理员物品属性后台（0.6.14，2 期反馈 ③；0.6.17 加 NBT 变体，16 期反馈 ③）。
 *
 * <p><b>它是什么</b>：从功能大厅「设置」页进入的全屏玻璃界面，用来按物品（或按 NBT 区分的
 * 物品变体，如 TACZ 的枪 / 子弹 / 配件）快速配置「占格尺寸 / 胸挂背包容器 / 直接上架交易行」。
 * 左边是搜索框 + 物品图标网格（TACZ 变体排在原版物品前），右边是选中物品的属性表单；
 * 所有写入都走服务端包，权限口径与功能大厅的「管理员」分组一致（OP2 + 功能未禁用）。</p>
 *
 * <p><b>选中口径</b>：选中项 = {@code itemId + 规范化 NBT 模板}（空模板 = 物品级）。
 * 点格子、点「从主手导入」或改 NBT 框后点「应用」都会切换选中并重新查询服务端。</p>
 *
 * <p><b>视觉</b>：颜色一律来自 {@link DnTokens}，控件沿用 {@link DnConfigChrome} 的玻璃组件，
 * 满足 {@code build/check-ui-tokens.py} 的零颜色字面量要求。</p>
 */
public class AdminItemScreen extends Screen {

    // ================================================================ 几何常量

    private static final int PAD = 12;
    /** 顶栏高（与 DnConfigChrome.HEADER_BAR_H 一致：管理页统一 24）。 */
    private static final int HEADER_H = DnConfigChrome.HEADER_BAR_H;
    private static final int CELL = 26;
    private static final int FIELD_H = 16;
    private static final int BTN_H = 16;
    private static final int FOOTER_H = 22;
    private static final int MAX_ID = 128;
    private static final int MAX_NAME = 64;
    private static final int MAX_NBT = 8192;
    private static final int LABEL_W = 38;

    private static final String ACT_SIZE_SET = "size_set";
    private static final String ACT_SIZE_CLEAR = "size_clear";
    private static final String ACT_GEAR_SET = "gear_set";
    private static final String ACT_GEAR_CLEAR = "gear_clear";
    private static final String ACT_TRADE_ADD = "trade_add";

    private static final String[] MODES = {
            NbtSpec.MatchMode.ID.key, NbtSpec.MatchMode.FULL_NBT.key, NbtSpec.MatchMode.PARTIAL_NBT.key
    };
    private static final String[] MODE_SHORT_KEYS = {
            "gui.dn.itemadmin.mode.id_short", "gui.dn.itemadmin.mode.full_nbt_short",
            "gui.dn.itemadmin.mode.partial_nbt_short"
    };

    // ================================================================ 布局缓存

    /** 上一帧算出的矩形（输入处理与渲染共用同一份坐标，避免两处各算一遍对不上）。 */
    private final Map<String, int[]> R = new HashMap<>();
    private int cellCols = 1;

    // ================================================================ 控件 / 状态

    private EditBox searchBox;
    private EditBox nbtBox;
    private EditBox goodIdBox;
    private EditBox displayBox;
    private EditBox priceBox;

    private record Entry(ItemStack stack, String id, String nbt) {
    }

    private String searchText = "";
    private boolean searchDirty = true;
    private List<Entry> filtered = List.of();
    private int scroll;

    /** 当前选中的物品 id（点击格子时立即写入，不等服务端回包）。 */
    private String selectedId = "";
    /** 当前选中的 NBT 模板（空串 = 物品级）。 */
    private String selectedNbt = "";
    /** 上一次把服务端快照字段套进来的「选中键」（id|nbt，用于判断换物品了 → 重置交易行表单）。 */
    private String appliedKey = "";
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
    /** 0 = id，1 = full_nbt，2 = partial_nbt。 */
    private int tradeModeIdx;
    private String goodIdText = "";
    private String displayText = "";
    private String priceText = "";
    private String nbtText = "";

    private String statusText = "";
    private boolean statusOk = true;
    private ItemStack hoveredStack;

    public AdminItemScreen() {
        super(Component.translatable("gui.dn.itemadmin.title"));
    }

    /** 打开本界面（唯一入口：功能大厅「设置」页）。 */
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
        TaczVariants.invalidate();
        this.computeLayout();
        this.searchBox = this.makeBox(this.r("search"), 64);
        this.searchBox.setValue(this.searchText);
        this.searchBox.setResponder(s -> {
            this.searchText = s;
            this.searchDirty = true;
        });
        this.nbtBox = this.makeBox(this.r("nbt"), MAX_NBT);
        this.nbtBox.setValue(this.nbtText);
        this.nbtBox.setResponder(s -> this.nbtText = s);
        this.goodIdBox = this.makeBox(this.r("goodId"), MAX_NAME);
        this.displayBox = this.makeBox(this.r("dispName"), MAX_NAME);
        this.priceBox = this.makeBox(this.r("price"), 16);
        this.syncBoxValues();
        this.syncNbtBox();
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
        int contentTop = HEADER_H + 6;
        int contentBottom = this.height - FOOTER_H;
        int innerW = this.width - PAD * 2;
        int leftW = Math.max(200, Math.min(380, (int) (innerW * 0.40)));
        int leftX = PAD;
        int gridTop = contentTop + FIELD_H + 4;
        put("back", this.width - PAD - 84, (HEADER_H - 18) / 2, 84, 18);
        put("search", leftX, contentTop, leftW, FIELD_H);
        this.cellCols = Math.max(1, (leftW - 6) / CELL);
        put("grid", leftX, gridTop, leftW, Math.max(CELL, contentBottom - gridTop));

        int rx = PAD + leftW + PAD;
        int rw = Math.max(180, this.width - PAD - rx);
        int y = contentTop;
        put("itemHead", rx, y, rw, 26);
        y += 28;

        // ---- NBT 模板
        put("secNbt", rx, y, rw, DnConfigChrome.SECTION_H);
        y += DnConfigChrome.SECTION_H + 2;
        put("nbt", rx, y, Math.max(60, rw - 100), FIELD_H);
        put("nbtImport", rx + rw - 96, y, 46, BTN_H);
        put("nbtApply", rx + rw - 46, y, 46, BTN_H);
        y += FIELD_H + 4;

        // ---- 占格尺寸
        put("secSize", rx, y, rw, DnConfigChrome.SECTION_H);
        y += DnConfigChrome.SECTION_H + 2;
        int sx = rx + 40;
        put("sizeWMinus", sx, y, 16, BTN_H);
        put("sizeWVal", sx + 17, y, 20, BTN_H);
        put("sizeWPlus", sx + 38, y, 16, BTN_H);
        int shx = sx + 58;
        put("sizeHMinus", shx, y, 16, BTN_H);
        put("sizeHVal", shx + 17, y, 20, BTN_H);
        put("sizeHPlus", shx + 38, y, 16, BTN_H);
        put("sizeTag", shx + 58, y + 3, Math.max(20, rw - 260), 10);
        put("sizeApply", rx + rw - 100, y, 46, BTN_H);
        put("sizeReset", rx + rw - 52, y, 52, BTN_H);
        y += BTN_H + 4;

        // ---- 装备容器
        put("secGear", rx, y, rw, DnConfigChrome.SECTION_H);
        y += DnConfigChrome.SECTION_H + 2;
        put("kind0", rx, y, 44, BTN_H);
        put("kind1", rx + 46, y, 52, BTN_H);
        put("kind2", rx + 100, y, 52, BTN_H);
        put("gearClear", rx + rw - 52, y, 52, BTN_H);
        y += BTN_H + 4;
        int gsx = rx + 40;
        put("gearWMinus", gsx, y, 16, BTN_H);
        put("gearWVal", gsx + 17, y, 20, BTN_H);
        put("gearWPlus", gsx + 38, y, 16, BTN_H);
        int gshx = gsx + 58;
        put("gearHMinus", gshx, y, 16, BTN_H);
        put("gearHVal", gshx + 17, y, 20, BTN_H);
        put("gearHPlus", gshx + 38, y, 16, BTN_H);
        put("gearApply", rx + rw - 46, y, 46, BTN_H);
        y += BTN_H + 4;

        // ---- 上架交易行
        put("secTrade", rx, y, rw, DnConfigChrome.SECTION_H);
        y += DnConfigChrome.SECTION_H + 2;
        int modeW = 40;
        int modeX = rx + rw - (modeW * 3 + 4);
        put("catPrev", rx + 40, y, 16, BTN_H);
        int catW = Math.max(40, modeX - 4 - (rx + 58) - 18);
        put("catVal", rx + 58, y, catW, BTN_H);
        put("catNext", rx + 58 + catW + 2, y, 16, BTN_H);
        for (int i = 0; i < 3; i++) {
            put("mode" + i, modeX + i * (modeW + 2), y, modeW, BTN_H);
        }
        y += BTN_H + 4;
        int fieldX = rx + 64;
        int fieldW = Math.max(80, rw - 64);
        put("goodId", fieldX, y, fieldW, FIELD_H);
        y += FIELD_H + 4;
        put("dispName", fieldX, y, fieldW, FIELD_H);
        y += FIELD_H + 4;
        put("price", fieldX, y, 70, FIELD_H);
        put("upload", rx + rw - 76, y, 76, BTN_H);
        y += BTN_H + 4;
        put("secListed", rx, y, rw, DnConfigChrome.SECTION_H);
        y += DnConfigChrome.SECTION_H + 2;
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
        List<Entry> out = new ArrayList<>();
        for (TaczVariants.Variant v : TaczVariants.all()) {
            if (termsMatch(terms, v.itemId(), null, v.nbt(), v.stack())) {
                out.add(new Entry(v.stack(), v.itemId(), v.nbt()));
            }
        }
        for (Item item : ForgeRegistries.ITEMS.getValues()) {
            if (item == Items.AIR) {
                continue;
            }
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(item);
            if (key == null) {
                continue;
            }
            ItemStack probe = new ItemStack(item);
            if (termsMatch(terms, key.toString(), null, "", probe)) {
                out.add(new Entry(probe, key.toString(), ""));
            }
        }
        this.filtered = out;
        this.scroll = 0;
        this.searchDirty = false;
    }

    private static boolean termsMatch(String[] terms, String id, String name, String nbt, ItemStack stack) {
        if (terms.length == 0) {
            return true;
        }
        String lowerId = id.toLowerCase(Locale.ROOT);
        String lowerNbt = nbt == null ? "" : nbt.toLowerCase(Locale.ROOT);
        String lowerName = (name == null ? stack.getHoverName().getString() : name).toLowerCase(Locale.ROOT);
        for (String term : terms) {
            if (!lowerId.contains(term) && !lowerNbt.contains(term) && !lowerName.contains(term)) {
                return false;
            }
        }
        return true;
    }

    private boolean hasItem() {
        S2CAdminItemStatePacket s = AdminItemClientState.get();
        return s != null && s.itemValid && !this.selectedId.isEmpty()
                && this.selectedId.equals(s.itemId()) && this.selectedNbt.equals(s.nbt());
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
        String key = this.selectedId + ItemVariants.SEP + this.selectedNbt;
        if (s.itemValid && s.itemId().equals(this.selectedId) && s.nbt().equals(this.selectedNbt)) {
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
            if (!key.equals(this.appliedKey)) {
                this.appliedKey = key;
                this.tradeModeIdx = this.selectedNbt.isEmpty() ? 0 : 2;
                this.resetTradeFields(s);
            }
        } else if (s.itemId().equals(this.selectedId) && s.nbt().equals(this.selectedNbt)) {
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
        ItemStack probe = probeStack(s.itemId(), s.nbt());
        this.displayText = probe.isEmpty() ? path : probe.getHoverName().getString();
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

    private void syncNbtBox() {
        if (this.nbtBox != null && !this.nbtText.equals(this.nbtBox.getValue())) {
            this.nbtBox.setValue(this.nbtText);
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
        if (this.nbtBox != null) {
            this.nbtBox.setVisible(!this.selectedId.isEmpty());
        }
    }

    private void selectEntry(Entry e) {
        if (e.id.equals(this.selectedId) && e.nbt.equals(this.selectedNbt)) {
            return;
        }
        this.beginSelection(e.id, e.nbt, e.stack);
    }

    private void beginSelection(String id, String nbt, ItemStack display) {
        this.selectedId = id;
        this.selectedNbt = nbt == null ? "" : nbt;
        this.nbtText = this.selectedNbt;
        this.syncNbtBox();
        this.selectedValid = false;
        this.appliedKey = "";
        this.sizeW = 1;
        this.sizeH = 1;
        this.sizeCustom = false;
        this.gearKindIdx = 0;
        this.gearW = 4;
        this.gearH = 3;
        String path = id;
        int colon = path.indexOf(':');
        if (colon >= 0) {
            path = path.substring(colon + 1);
        }
        this.goodIdText = path.replaceAll("[^A-Za-z0-9_.\\-]", "_");
        this.displayText = display == null || display.isEmpty() ? path : display.getHoverName().getString();
        this.priceText = "1";
        this.tradeModeIdx = this.selectedNbt.isEmpty() ? 0 : 2;
        this.syncBoxValues();
        this.updateBoxVisibility();
        this.statusText = tr("msg.dn.itemadmin.loading", "");
        this.statusOk = true;
        this.sendQuery();
    }

    private void sendQuery() {
        PacketHandler.sendToServer(new C2SAdminItemQueryPacket(this.selectedId, this.selectedNbt));
    }

    private void importHand() {
        ItemStack hand = this.minecraft == null || this.minecraft.player == null
                ? ItemStack.EMPTY : this.minecraft.player.getMainHandItem();
        if (hand.isEmpty()) {
            this.statusText = tr("msg.dn.itemadmin.no_hand_item", "");
            this.statusOk = false;
            return;
        }
        String id = idOf(hand);
        if (id.isEmpty()) {
            return;
        }
        this.beginSelection(id, ItemVariants.fromStack(hand), hand);
    }

    private void applyNbt() {
        if (this.selectedId.isEmpty()) {
            return;
        }
        String raw = this.nbtBox == null ? "" : this.nbtBox.getValue();
        String norm = ItemVariants.normalize(raw);
        if (norm == null) {
            this.statusText = tr("msg.dn.itemadmin.nbt_invalid", "");
            this.statusOk = false;
            return;
        }
        this.nbtText = norm;
        if (this.nbtBox != null && !norm.equals(this.nbtBox.getValue())) {
            this.nbtBox.setValue(norm);
        }
        this.selectedNbt = norm;
        this.appliedKey = "";
        this.selectedValid = false;
        this.tradeModeIdx = norm.isEmpty() ? 0 : 2;
        this.statusText = tr("msg.dn.itemadmin.loading", "");
        this.statusOk = true;
        this.sendQuery();
    }

    private void blurFields() {
        this.setFocused(null);
    }

    private void sendAction(String action, String kind, String catId, String goodId,
                            String display, double price, int w, int h) {
        PacketHandler.sendToServer(new C2SAdminItemActionPacket(
                action, this.selectedId, this.selectedNbt, MODES[this.tradeModeIdx], kind, catId,
                goodId, display, price, w, h));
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

    private static ItemStack probeStack(String id, String nbt) {
        Item item = itemOf(id);
        if (item == null) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(item);
        if (nbt != null && !nbt.isEmpty()) {
            CompoundTag tpl = ItemVariants.parseTemplate(nbt);
            if (tpl != null) {
                stack.setTag(tpl);
            }
        }
        return stack;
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
                Entry entry = this.filtered.get(i);
                boolean selected = entry.id.equals(this.selectedId) && entry.nbt.equals(this.selectedNbt);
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
                gg.renderItem(entry.stack, x + (CELL - 16) / 2, y + (CELL - 16) / 2);
                if (hover) {
                    this.hoveredStack = entry.stack;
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
        if (this.selectedId.isEmpty()) {
            gg.drawString(this.font,
                    DnConfigChrome.ellipsize(this.font, tr("gui.dn.itemadmin.pick", ""), rw),
                    rx, head[1] + 8, DnTokens.GLASS_TEXT_FAINT, false);
            return;
        }
        ItemStack stack = probeStack(this.selectedId, this.selectedNbt);
        if (!stack.isEmpty()) {
            gg.renderItem(stack, rx, head[1] + 4);
            String name = stack.getHoverName().getString();
            gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, name, rw - 24),
                    rx + 20, head[1] + 3, DnTokens.GLASS_TEXT, false);
            String sub = this.selectedId + (this.selectedNbt.isEmpty() ? "" : "  ·  " + this.selectedNbt);
            gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, sub, rw - 24),
                    rx + 20, head[1] + 15, DnTokens.GLASS_TEXT_FAINT, false);
        }

        // ---- NBT 模板（选中后始终可编辑：「应用」/「从主手导入」）
        int[] secNbt = this.r("secNbt");
        DnConfigChrome.glassSectionHeader(gg, this.font, secNbt[0], secNbt[1], secNbt[2],
                Component.translatable("gui.dn.itemadmin.sec.nbt"));
        int[] nb = this.r("nbt");
        this.drawFieldBack(gg, nb);
        if (this.nbtText.isEmpty() && (this.nbtBox == null || !this.nbtBox.isFocused())) {
            gg.drawString(this.font, tr("gui.dn.itemadmin.nbt_hint", ""), nb[0] + 4, nb[1] + 4,
                    DnTokens.GLASS_TEXT_FAINT, false);
        }
        this.renderButton(gg, "nbtImport", "gui.dn.itemadmin.nbt_import", mouseX, mouseY, true);
        this.renderButton(gg, "nbtApply", "gui.dn.itemadmin.nbt_apply", mouseX, mouseY,
                !this.selectedId.isEmpty());

        if (!this.hasItem()) {
            gg.drawString(this.font, DnConfigChrome.ellipsize(this.font,
                            tr("msg.dn.itemadmin.loading", ""), rw),
                    rx, this.r("secSize")[1] + 6, DnTokens.GLASS_TEXT_FAINT, false);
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
        this.renderButton(gg, "sizeApply", "gui.dn.itemadmin.apply", mouseX, mouseY, true);
        this.renderButton(gg, "sizeReset", "gui.dn.itemadmin.reset", mouseX, mouseY, true);

        // ---- 装备容器
        int[] secGear = this.r("secGear");
        DnConfigChrome.glassSectionHeader(gg, this.font, secGear[0], secGear[1], secGear[2],
                Component.translatable("gui.dn.itemadmin.sec.gear"));
        this.renderKind(gg, 0, "gui.dn.itemadmin.kind.none", mouseX, mouseY);
        this.renderKind(gg, 1, "gui.dn.itemadmin.kind.rig", mouseX, mouseY);
        this.renderKind(gg, 2, "gui.dn.itemadmin.kind.backpack", mouseX, mouseY);
        this.renderButton(gg, "gearClear", "gui.dn.itemadmin.clear", mouseX, mouseY, true);
        int[] gwm = this.r("gearWMinus");
        this.drawLabel(gg, "gui.dn.itemadmin.capacity", rx, gwm[1]);
        this.renderStepper(gg, "gearW", this.gearW, mouseX, mouseY);
        this.renderStepper(gg, "gearH", this.gearH, mouseX, mouseY);
        this.renderButton(gg, "gearApply", "gui.dn.itemadmin.apply", mouseX, mouseY, true);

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
        String catName;
        if (s != null && s.categories().size() > 0 && this.catIndex >= 0 && this.catIndex < s.categories().size()) {
            catName = s.categories().get(this.catIndex).name();
        } else {
            catName = tr("gui.dn.itemadmin.no_category", "");
        }
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, catName, cv[2] - 6),
                cv[0] + 4, cv[1] + 4, DnTokens.GLASS_TEXT, false);
        DnConfigChrome.glassButton(gg, this.font, cn[0], cn[1], cn[2], cn[3],
                Component.literal(">"), this.hit("catNext", mouseX, mouseY), true);
        for (int i = 0; i < 3; i++) {
            this.renderMode(gg, i, mouseX, mouseY);
        }

        int[] gid = this.r("goodId");
        int[] disp = this.r("dispName");
        int[] price = this.r("price");
        this.drawLabel(gg, "gui.dn.itemadmin.good_id", rx, gid[1]);
        this.drawFieldBack(gg, gid);
        this.drawLabel(gg, "gui.dn.itemadmin.display_name", rx, disp[1]);
        this.drawFieldBack(gg, disp);
        this.drawLabel(gg, "gui.dn.itemadmin.price", rx, price[1]);
        this.drawFieldBack(gg, price);
        this.renderButton(gg, "upload", "gui.dn.itemadmin.upload", mouseX, mouseY, true);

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
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, tr(key, ""), LABEL_W),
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

    private void renderButton(GuiGraphics gg, String key, String labelKey, int mouseX, int mouseY, boolean enabled) {
        int[] rect = this.r(key);
        DnConfigChrome.glassButton(gg, this.font, rect[0], rect[1], rect[2], rect[3],
                Component.translatable(labelKey),
                enabled && this.hit(key, mouseX, mouseY), enabled);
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

    /** 匹配方式按钮（id / full_nbt / partial_nbt）；NBT 为空时只能 id，非空时 id 禁用。 */
    private boolean modeDisabled(int idx) {
        return (idx == 0) == !this.selectedNbt.isEmpty();
    }

    private void renderMode(GuiGraphics gg, int idx, int mouseX, int mouseY) {
        String key = "mode" + idx;
        int[] rect = this.r(key);
        boolean selected = this.tradeModeIdx == idx && !modeDisabled(idx);
        boolean disabled = modeDisabled(idx);
        boolean hover = !disabled && this.hit(key, mouseX, mouseY);
        int bg = disabled ? DnTokens.GLASS_BUTTON_DISABLED
                : selected ? DnTokens.GLASS_CARD_SELECTED
                : hover ? DnTokens.GLASS_BUTTON_HOVER : DnTokens.GLASS_BUTTON;
        int edge = selected ? DnTokens.GLASS_TOGGLE_ON_EDGE : DnTokens.GLASS_EDGE;
        gg.fill(rect[0], rect[1], rect[0] + rect[2], rect[1] + rect[3], bg);
        gg.renderOutline(rect[0], rect[1], rect[2], rect[3], edge);
        if (selected) {
            gg.fill(rect[0], rect[1] + rect[3] - 2, rect[0] + rect[2], rect[1] + rect[3],
                    DnTokens.GLASS_TOGGLE_ON_EDGE);
        }
        String label = tr(MODE_SHORT_KEYS[idx], "");
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, label, rect[2] - 4),
                rect[0] + (rect[2] - this.font.width(label)) / 2,
                rect[1] + (rect[3] - this.font.lineHeight) / 2 + 1,
                disabled ? DnTokens.GLASS_TEXT_FAINT : selected ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT,
                false);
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
        if (this.hit("nbtImport", mouseX, mouseY)) {
            this.blurFields();
            this.importHand();
            return true;
        }
        if (this.hit("nbtApply", mouseX, mouseY)) {
            this.blurFields();
            this.applyNbt();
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
                    this.selectEntry(this.filtered.get(idx));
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
        for (int i = 0; i < 3; i++) {
            if (this.hit("mode" + i, mouseX, mouseY)) {
                if (this.modeDisabled(i)) {
                    if (this.selectedNbt.isEmpty()) {
                        this.statusText = tr("msg.dn.itemadmin.nbt_required", "");
                    } else {
                        this.statusText = tr("msg.dn.itemadmin.nbt_clear_for_id", "");
                    }
                    this.statusOk = false;
                } else {
                    this.tradeModeIdx = i;
                }
                return true;
            }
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
        if (this.nbtBox != null && this.nbtBox.isFocused()
                && (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER
                || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER)) {
            this.blurFields();
            this.applyNbt();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
