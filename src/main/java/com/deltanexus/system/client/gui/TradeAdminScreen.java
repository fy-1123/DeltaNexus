package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.deltanexus.system.client.config.ClientTradeAdminState;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2STradeAdminActionPacket;
import com.deltanexus.system.network.packet.C2STradeAdminRequestPacket;
import com.deltanexus.system.network.packet.C2STradeAdminSettingsPacket;
import com.deltanexus.system.network.packet.S2CTradeAdminStatePacket;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * 「交易行管理」管理员页（0.6.25，设置 → 交易行管理）。
 *
 * <p>三页签：全局设置（{@code TradeConfig.Settings} 12 项）、商品（列表 + 详情编辑 + 主手上架 + 补货）、
 * 分类（新建 / 改名 / 删除）。所有写入都走服务端包，权限口径与服务端 {@code TradeAdminService} 一致。</p>
 */
public class TradeAdminScreen extends Screen implements DnScreenFeedback {

    private static final int PAD = 12;
    /** 顶栏高（与 DnConfigChrome.HEADER_BAR_H 一致：管理页统一 24）。 */
    private static final int HEADER_H = DnConfigChrome.HEADER_BAR_H;
    private static final int ROW_H = 24;
    private static final int FIELD_H = 16;
    private static final int LABEL_W = 132;
    private static final int COL_GAP = 12;
    private static final int TAB_H = 18;
    private static final int LIST_ROW_H = 20;

    private static final String[] TAB_KEYS = {
            "gui.dn.tradeadmin.tab.settings", "gui.dn.tradeadmin.tab.goods", "gui.dn.tradeadmin.tab.cats"
    };
    private static final String[] GUARDS = {"warn", "block", "off"};

    private final Map<String, int[]> R = new HashMap<>();
    private final Map<EditBox, String> boxKeys = new HashMap<>();

    private int tab;
    private String selectedGood = "";
    private String selectedCat = "";
    private int guardIdx;
    private boolean sellEnabled;
    private boolean emptyRefillEnabled;
    private boolean timerRefillEnabled;
    private int goodsScroll;
    private int catsScroll;
    private long appliedVersion = -1L;
    private String statusKey = "";
    private boolean statusOk = true;
    // 删除类动作二次确认（30 期）：第一次点只进入确认态（按钮文案 + 底部提示），
    // 同一个目标 4 秒内再点一次才真正发包，误点一次不再直接删商品/分类。
    private static final long CONFIRM_WINDOW_MS = 4000L;
    private String pendingDelete = "";
    private long pendingDeleteAt = 0L;

    // 全局设置
    private EditBox multBox;
    private EditBox feedBox;
    private EditBox evalBox;
    private EditBox refillBox;
    private EditBox emptyAmtBox;
    private EditBox emptyIntBox;
    private EditBox timerAmtBox;
    private EditBox timerIntBox;

    // 商品页
    private EditBox stockBox;
    private EditBox newGoodIdBox;
    private EditBox goodsSearchBox;

    // 分类页
    private EditBox catsSearchBox;

    // 分类页
    private EditBox newCatIdBox;
    private EditBox catNameBox;

    public TradeAdminScreen() {
        super(Component.translatable("gui.dn.tradeadmin.title"));
    }

    public static void open() {
        if (net.minecraft.client.Minecraft.getInstance() != null) {
            net.minecraft.client.Minecraft.getInstance().setScreen(new TradeAdminScreen());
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
        this.multBox = this.makeBox("s_mult", 16);
        this.feedBox = this.makeBox("s_feed", 8);
        this.evalBox = this.makeBox("s_eval", 8);
        this.refillBox = this.makeBox("s_refill", 8);
        this.emptyAmtBox = this.makeBox("s_emptyAmt", 8);
        this.emptyIntBox = this.makeBox("s_emptyInt", 8);
        this.timerAmtBox = this.makeBox("s_timerAmt", 8);
        this.timerIntBox = this.makeBox("s_timerInt", 8);
        this.stockBox = this.makeBox("g_stock", 8);
        this.newGoodIdBox = this.makeBox("g_newId", 64);
        this.newCatIdBox = this.makeBox("c_newId", 64);
        this.catNameBox = this.makeBox("c_name", 64);
        this.goodsSearchBox = this.makeBox("g_search", 64);
        this.goodsSearchBox.setResponder(s -> this.goodsScroll = 0);
        this.catsSearchBox = this.makeBox("c_search", 64);
        this.catsSearchBox.setResponder(s -> this.catsScroll = 0);
        this.applyBoxValues();
        this.updateBoxVisibility();
        PacketHandler.sendToServer(new C2STradeAdminRequestPacket());
    }

    @Override
    public void tick() {
        super.tick();
        long v = ClientTradeAdminState.version();
        if (v != this.appliedVersion) {
            this.appliedVersion = v;
            if (ClientTradeAdminState.received()) {
                this.syncFromState();
                this.applyBoxValues();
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
        int tx = PAD;
        for (int i = 0; i < TAB_KEYS.length; i++) {
            this.put("tab" + i, tx, contentTop, 96, TAB_H);
            tx += 100;
        }
        int bodyTop = contentTop + TAB_H + 8;
        int innerW = this.width - PAD * 2;
        if (this.tab == 0) {
            this.layoutGlobal(bodyTop, innerW);
        } else if (this.tab == 1) {
            this.layoutGoods(bodyTop, innerW);
        } else {
            this.layoutCats(bodyTop, innerW);
        }
        this.put("status", PAD, this.height - 20, this.width - PAD * 2, 12);
        this.placeBoxes();
    }

    /** 把已创建的 EditBox 对齐到当前页签的布局矩形（页签切换 / 窗口缩放后都要调）。 */
    private void placeBoxes() {
        for (Map.Entry<EditBox, String> e : this.boxKeys.entrySet()) {
            int[] rect = this.r(e.getValue());
            EditBox box = e.getKey();
            box.setX(rect[0] + 3);
            box.setY(rect[1] + 3);
            box.setWidth(Math.max(10, rect[2] - 6));
            box.setHeight(Math.max(9, rect[3] - 6));
        }
    }

    private void layoutGlobal(int bodyTop, int innerW) {
        int colW = Math.max(160, (innerW - COL_GAP) / 2);
        int fieldW = Math.max(40, colW - LABEL_W - 6);
        int leftX = PAD;
        int rightX = PAD + colW + COL_GAP;
        String[] left = {"s_mult", "s_feed", "s_eval", "s_sell", "s_guard", "s_refill"};
        String[] right = {"s_emptyOn", "s_emptyAmt", "s_emptyInt", "s_timerOn", "s_timerAmt", "s_timerInt"};
        for (int i = 0; i < left.length; i++) {
            this.put(left[i], leftX + LABEL_W, bodyTop + i * ROW_H + 2, fieldW, FIELD_H);
        }
        for (int i = 0; i < right.length; i++) {
            this.put(right[i], rightX + LABEL_W, bodyTop + i * ROW_H + 2, fieldW, FIELD_H);
        }
        this.put("saveSettings", this.width - PAD - 96, bodyTop + 6 * ROW_H + 4, 96, 20);
    }

    private void layoutGoods(int bodyTop, int innerW) {
        int lw = Math.max(180, (int) ((innerW - COL_GAP) * 0.42));
        this.put("g_search", PAD, bodyTop, lw, FIELD_H);
        int listTop = bodyTop + FIELD_H + 4;
        int listH = Math.max(60, this.height - 22 - 24 - listTop);
        this.put("goodsList", PAD, listTop, lw, listH);
        int rx = PAD + lw + COL_GAP;
        int rw = Math.max(120, innerW - lw - COL_GAP);
        int y = bodyTop + 4;
        this.put("g_sec", rx, y, rw, DnConfigChrome.SECTION_H);
        y += DnConfigChrome.SECTION_H + 4;
        this.put("g_enable", rx, y, rw, 16);
        y += 20;
        this.put("g_buyable", rx, y, rw, 16);
        y += 24;
        this.put("g_stock", rx + 44, y, 64, FIELD_H);
        this.put("gAdd", rx + 112, y, 40, 16);
        this.put("gSet", rx + 156, y, 44, 16);
        this.put("gRemove", rx + rw - 88, y, 88, 16);
        y += 26;
        this.put("gDetail", rx, y, rw, Math.max(20, listTop + listH - y));
        int barY = this.height - 40;
        this.put("g_newId", PAD, barY, Math.min(140, lw - 180), FIELD_H);
        this.put("g_newCat", PAD + Math.min(140, lw - 180) + 4, barY, 96, FIELD_H);
        this.put("gAddHand", PAD + lw - 96, barY, 96, 16);
        this.put("refillAll", this.width - PAD - 96, barY, 96, 16);
    }

    private void layoutCats(int bodyTop, int innerW) {
        int lw = Math.max(180, (int) ((innerW - COL_GAP) * 0.42));
        this.put("c_search", PAD, bodyTop, lw, FIELD_H);
        int listTop = bodyTop + FIELD_H + 4;
        int listH = Math.max(60, this.height - 22 - 24 - listTop);
        this.put("catsList", PAD, listTop, lw, listH);
        int rx = PAD + lw + COL_GAP;
        int rw = Math.max(120, innerW - lw - COL_GAP);
        int y = bodyTop + 4;
        this.put("c_sec", rx, y, rw, DnConfigChrome.SECTION_H);
        y += DnConfigChrome.SECTION_H + 6;
        this.put("c_newId", rx + 60, y, Math.max(60, rw - 60), FIELD_H);
        y += 24;
        this.put("c_name", rx + 60, y, Math.max(60, rw - 60), FIELD_H);
        y += 24;
        this.put("cAdd", rx, y, 76, 16);
        this.put("cRename", rx + 80, y, 76, 16);
        this.put("cRemove", rx + rw - 76, y, 76, 16);
    }

    private EditBox makeBox(String key, int maxLen) {
        int[] rect = this.r(key);
        EditBox box = new EditBox(this.font, rect[0] + 3, rect[1] + 3,
                Math.max(10, rect[2] - 6), Math.max(9, rect[3] - 6), Component.empty());
        box.setMaxLength(maxLen);
        box.setBordered(false);
        box.setTextColor(DnTokens.GLASS_TEXT);
        box.setTextColorUneditable(DnTokens.GLASS_TEXT_FAINT);
        this.boxKeys.put(box, key);
        this.addRenderableWidget(box);
        return box;
    }

    private void updateBoxVisibility() {
        boolean global = this.tab == 0;
        boolean goods = this.tab == 1;
        boolean cats = this.tab == 2;
        this.visible(this.multBox, global);
        this.visible(this.feedBox, global);
        this.visible(this.evalBox, global);
        this.visible(this.refillBox, global);
        this.visible(this.emptyAmtBox, global);
        this.visible(this.emptyIntBox, global);
        this.visible(this.timerAmtBox, global);
        this.visible(this.timerIntBox, global);
        this.visible(this.stockBox, goods);
        this.visible(this.newGoodIdBox, goods);
        this.visible(this.newCatIdBox, cats);
        this.visible(this.catNameBox, cats);
        this.visible(this.goodsSearchBox, goods);
        this.visible(this.catsSearchBox, cats);
    }

    private void visible(EditBox box, boolean show) {
        if (box != null) {
            box.setVisible(show);
            box.setEditable(show && ClientTradeAdminState.editable());
        }
    }

    // ================================================================ 数据同步

    private void syncFromState() {
        S2CTradeAdminStatePacket s = ClientTradeAdminState.current();
        if (s == null) {
            return;
        }
        this.sellEnabled = s.sellEnabled;
        this.emptyRefillEnabled = s.emptyRefillEnabled;
        this.timerRefillEnabled = s.timerRefillEnabled;
        this.guardIdx = 0;
        for (int i = 0; i < GUARDS.length; i++) {
            if (GUARDS[i].equals(s.sellSpreadGuard)) {
                this.guardIdx = i;
                break;
            }
        }
        if (s.goods.stream().noneMatch(g -> g.id().equals(this.selectedGood))) {
            this.selectedGood = s.goods.isEmpty() ? "" : s.goods.get(0).id();
        }
        if (s.categories.stream().noneMatch(c -> c.id().equals(this.selectedCat))) {
            this.selectedCat = s.categories.isEmpty() ? "" : s.categories.get(0).id();
        }
    }

    private void applyBoxValues() {
        S2CTradeAdminStatePacket s = ClientTradeAdminState.current();
        if (s == null) {
            return;
        }
        if (this.multBox != null) {
            this.multBox.setValue(formatDouble(s.multiplier));
            this.feedBox.setValue(Integer.toString(s.feedRefreshIntervalS));
            this.evalBox.setValue(Integer.toString(s.evalTimeoutMs));
            this.refillBox.setValue(Integer.toString(s.refillAmount));
            this.emptyAmtBox.setValue(Integer.toString(s.emptyRefillAmount));
            this.emptyIntBox.setValue(Integer.toString(s.emptyRefillIntervalS));
            this.timerAmtBox.setValue(Integer.toString(s.timerRefillAmount));
            this.timerIntBox.setValue(Integer.toString(s.timerRefillIntervalS));
        }
        if (this.stockBox != null) {
            this.stockBox.setValue(Integer.toString(this.selectedStock()));
        }
        if (this.catNameBox != null) {
            String name = "";
            for (S2CTradeAdminStatePacket.Cat c : ClientTradeAdminState.categories()) {
                if (c.id().equals(this.selectedCat)) {
                    name = c.name();
                    break;
                }
            }
            this.catNameBox.setValue(name);
        }
    }

    private int selectedStock() {
        for (S2CTradeAdminStatePacket.Good g : ClientTradeAdminState.goods()) {
            if (g.id().equals(this.selectedGood)) {
                return g.stock();
            }
        }
        return 0;
    }

    private S2CTradeAdminStatePacket.Good selectedGood() {
        for (S2CTradeAdminStatePacket.Good g : ClientTradeAdminState.goods()) {
            if (g.id().equals(this.selectedGood)) {
                return g;
            }
        }
        return null;
    }

    private static String formatDouble(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            return Long.toString((long) v);
        }
        return Double.toString(v);
    }

    private void selectCat(String id) {
        this.selectedCat = id;
        if (this.catNameBox != null) {
            for (S2CTradeAdminStatePacket.Cat c : ClientTradeAdminState.categories()) {
                if (c.id().equals(id)) {
                    this.catNameBox.setValue(c.name());
                    break;
                }
            }
        }
    }

    // ================================================================ 删除确认

    private boolean isArmed(String token) {
        return token.equals(this.pendingDelete) && System.currentTimeMillis() - this.pendingDeleteAt <= CONFIRM_WINDOW_MS;
    }

    /** 删除按钮文案：待确认态显示「再点一次确认」，否则用原语言键。 */
    private Component deleteLabel(String token, String labelKey) {
        return Component.literal(tr(this.isArmed(token) ? "gui.dn.tradeadmin.delete_confirm_label" : labelKey));
    }

    /** 第一次点只进入确认态并在底部提示；同一个目标 4 秒内再点一次才执行 action。 */
    private void confirmDelete(String token, Runnable action) {
        if (this.isArmed(token)) {
            this.pendingDelete = "";
            this.statusKey = "";
            this.statusOk = true;
            action.run();
            return;
        }
        this.pendingDelete = token;
        this.pendingDeleteAt = System.currentTimeMillis();
        this.statusKey = "gui.dn.tradeadmin.delete_confirm_hint";
        this.statusOk = false;
    }

    // ================================================================ 动作

    private void act(String action, String id, String text, int intValue, boolean boolValue) {
        if (!ClientTradeAdminState.editable()) {
            this.statusKey = "gui.dn.tradeadmin.readonly";
            this.statusOk = false;
            return;
        }
        PacketHandler.sendToServer(new C2STradeAdminActionPacket(action, id, text, intValue, 0.0D, boolValue));
    }

    private void saveSettings() {
        if (!ClientTradeAdminState.editable()) {
            this.statusKey = "gui.dn.tradeadmin.readonly";
            this.statusOk = false;
            return;
        }
        double mult;
        int feed;
        int eval;
        int refill;
        int emptyAmt;
        int emptyInt;
        int timerAmt;
        int timerInt;
        try {
            mult = Double.parseDouble(this.multBox.getValue().trim());
            feed = Integer.parseInt(this.feedBox.getValue().trim());
            eval = Integer.parseInt(this.evalBox.getValue().trim());
            refill = Integer.parseInt(this.refillBox.getValue().trim());
            emptyAmt = Integer.parseInt(this.emptyAmtBox.getValue().trim());
            emptyInt = Integer.parseInt(this.emptyIntBox.getValue().trim());
            timerAmt = Integer.parseInt(this.timerAmtBox.getValue().trim());
            timerInt = Integer.parseInt(this.timerIntBox.getValue().trim());
        } catch (NumberFormatException ex) {
            this.statusKey = "gui.dn.basic.bad_number";
            this.statusOk = false;
            return;
        }
        PacketHandler.sendToServer(new C2STradeAdminSettingsPacket(mult, feed, eval, this.sellEnabled,
                GUARDS[this.guardIdx], refill, this.emptyRefillEnabled, emptyAmt, emptyInt,
                this.timerRefillEnabled, timerAmt, timerInt));
        this.statusKey = "";
        this.statusOk = true;
    }

    // ================================================================ 输入

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (this.hit("back", mouseX, mouseY)) {
            DnHubScreen.open();
            return true;
        }
        for (int i = 0; i < TAB_KEYS.length; i++) {
            if (this.hit("tab" + i, mouseX, mouseY)) {
                if (this.tab != i) {
                    this.tab = i;
                    this.computeLayout();
                    this.updateBoxVisibility();
                }
                return true;
            }
        }
        if (this.tab == 0) {
            return this.clickGlobal(mouseX, mouseY) || super.mouseClicked(mouseX, mouseY, button);
        }
        if (this.tab == 1) {
            return this.clickGoods(mouseX, mouseY) || super.mouseClicked(mouseX, mouseY, button);
        }
        return this.clickCats(mouseX, mouseY) || super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean clickGlobal(double mx, double my) {
        if (this.hit("saveSettings", mx, my)) {
            this.saveSettings();
            return true;
        }
        if (!ClientTradeAdminState.editable()) {
            return false;
        }
        if (this.hit("s_sell", mx, my)) {
            this.sellEnabled = !this.sellEnabled;
            return true;
        }
        if (this.hit("s_guard", mx, my)) {
            this.guardIdx = (this.guardIdx + 1) % GUARDS.length;
            return true;
        }
        if (this.hit("s_emptyOn", mx, my)) {
            this.emptyRefillEnabled = !this.emptyRefillEnabled;
            return true;
        }
        if (this.hit("s_timerOn", mx, my)) {
            this.timerRefillEnabled = !this.timerRefillEnabled;
            return true;
        }
        return false;
    }

    private List<S2CTradeAdminStatePacket.Good> filteredGoods() {
        List<S2CTradeAdminStatePacket.Good> all = ClientTradeAdminState.goods();
        String q = this.goodsSearchBox == null ? "" : this.goodsSearchBox.getValue().trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            return all;
        }
        List<S2CTradeAdminStatePacket.Good> out = new ArrayList<>();
        for (S2CTradeAdminStatePacket.Good g : all) {
            if (g.id().toLowerCase(Locale.ROOT).contains(q)
                    || g.displayName().toLowerCase(Locale.ROOT).contains(q)
                    || g.itemId().toLowerCase(Locale.ROOT).contains(q)
                    || g.categoryId().toLowerCase(Locale.ROOT).contains(q)) {
                out.add(g);
            }
        }
        return out;
    }

    private List<S2CTradeAdminStatePacket.Cat> filteredCats() {
        List<S2CTradeAdminStatePacket.Cat> all = ClientTradeAdminState.categories();
        String q = this.catsSearchBox == null ? "" : this.catsSearchBox.getValue().trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            return all;
        }
        List<S2CTradeAdminStatePacket.Cat> out = new ArrayList<>();
        for (S2CTradeAdminStatePacket.Cat c : all) {
            if (c.id().toLowerCase(Locale.ROOT).contains(q)
                    || c.name().toLowerCase(Locale.ROOT).contains(q)) {
                out.add(c);
            }
        }
        return out;
    }

    private boolean clickGoods(double mx, double my) {
        int[] list = this.r("goodsList");
        if (DnConfigChrome.inRect(mx, my, list[0], list[1], list[2], list[3])) {
            int idx = ((int) my - list[1] - 4 + this.goodsScroll) / LIST_ROW_H;
            List<S2CTradeAdminStatePacket.Good> goods = this.filteredGoods();
            if (idx >= 0 && idx < goods.size()) {
                this.selectedGood = goods.get(idx).id();
                this.stockBox.setValue(Integer.toString(goods.get(idx).stock()));
            }
            return true;
        }
        S2CTradeAdminStatePacket.Good g = this.selectedGood();
        if (g != null) {
            if (this.hit("g_enable", mx, my)) {
                this.act("good_enable", g.id(), "", 0, !g.enabled());
                return true;
            }
            if (this.hit("g_buyable", mx, my)) {
                this.act("good_buyable", g.id(), "", 0, !g.buyable());
                return true;
            }
            if (this.hit("gAdd", mx, my)) {
                int v = parseInt(this.stockBox.getValue());
                this.act("stock_add", g.id(), "", v, false);
                return true;
            }
            if (this.hit("gSet", mx, my)) {
                int v = parseInt(this.stockBox.getValue());
                this.act("stock_set", g.id(), "", v, false);
                return true;
            }
            if (this.hit("gRemove", mx, my)) {
                String goodId = g.id();
                this.confirmDelete("good:" + goodId, () -> this.act("good_remove", goodId, "", 0, false));
                return true;
            }
        }
        if (this.hit("gAddHand", mx, my)) {
            String cat = this.firstCategory();
            this.act("good_add_hand", this.newGoodIdBox.getValue().trim(), cat, 0, false);
            return true;
        }
        if (this.hit("refillAll", mx, my)) {
            int v = parseInt(this.refillBox == null ? "1" : this.refillBox.getValue());
            this.act("refill_all", "", "", Math.max(1, v), false);
            return true;
        }
        return false;
    }

    private boolean clickCats(double mx, double my) {
        int[] list = this.r("catsList");
        if (DnConfigChrome.inRect(mx, my, list[0], list[1], list[2], list[3])) {
            int idx = ((int) my - list[1] - 4 + this.catsScroll) / LIST_ROW_H;
            List<S2CTradeAdminStatePacket.Cat> cats = this.filteredCats();
            if (idx >= 0 && idx < cats.size()) {
                this.selectCat(cats.get(idx).id());
            }
            return true;
        }
        if (this.hit("cAdd", mx, my)) {
            this.act("cat_add", this.newCatIdBox.getValue().trim(), this.catNameBox.getValue().trim(), 0, false);
            return true;
        }
        if (this.hit("cRename", mx, my)) {
            this.act("cat_rename", this.selectedCat, this.catNameBox.getValue().trim(), 0, false);
            return true;
        }
        if (this.hit("cRemove", mx, my)) {
            String catId = this.selectedCat;
            this.confirmDelete("cat:" + catId, () -> this.act("cat_remove", catId, "", 0, false));
            return true;
        }
        return false;
    }

    private String firstCategory() {
        for (S2CTradeAdminStatePacket.Cat c : ClientTradeAdminState.categories()) {
            if (c.id().equals(this.selectedCat)) {
                return c.id();
            }
        }
        List<S2CTradeAdminStatePacket.Cat> cats = ClientTradeAdminState.categories();
        return cats.isEmpty() ? "" : cats.get(0).id();
    }

    private static int parseInt(String raw) {
        try {
            return Integer.parseInt(raw == null ? "" : raw.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (this.tab == 1) {
            int[] list = this.r("goodsList");
            if (DnConfigChrome.inRect(mouseX, mouseY, list[0], list[1], list[2], list[3])) {
                this.goodsScroll = this.clampScroll(this.goodsScroll - (int) (delta * 16),
                        this.filteredGoods().size(), list[3]);
                return true;
            }
        } else if (this.tab == 2) {
            int[] list = this.r("catsList");
            if (DnConfigChrome.inRect(mouseX, mouseY, list[0], list[1], list[2], list[3])) {
                this.catsScroll = this.clampScroll(this.catsScroll - (int) (delta * 16),
                        this.filteredCats().size(), list[3]);
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    private static int clampScroll(int scroll, int count, int viewH) {
        int max = Math.max(0, count * LIST_ROW_H + 8 - viewH);
        return Math.max(0, Math.min(max, scroll));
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
                Component.translatable("gui.dn.tradeadmin.title"));
        int[] back = this.r("back");
        DnConfigChrome.glassButton(gg, this.font, back[0], back[1], back[2], back[3],
                Component.translatable("gui.dn.tradeadmin.back"),
                DnConfigChrome.inRect(mouseX, mouseY, back[0], back[1], back[2], back[3]), true);

        for (int i = 0; i < TAB_KEYS.length; i++) {
            int[] tr = this.r("tab" + i);
            boolean selected = this.tab == i;
            boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, tr[0], tr[1], tr[2], tr[3]);
            gg.fill(tr[0], tr[1], tr[0] + tr[2], tr[1] + tr[3],
                    selected ? DnTokens.ACCENT_DIM : (hovered ? DnTokens.BG_RAISED_HOVER : DnTokens.GLASS_CARD));
            gg.renderOutline(tr[0], tr[1], tr[2], tr[3], selected ? DnTokens.ACCENT : DnTokens.GLASS_EDGE);
            String label = tr(TAB_KEYS[i]);
            gg.drawString(this.font, label, tr[0] + (tr[2] - this.font.width(label)) / 2,
                    tr[1] + (tr[3] - this.font.lineHeight) / 2 + 1,
                    selected ? DnTokens.ACCENT_BRIGHT : DnTokens.GLASS_TEXT, false);
        }
        if (this.tab == 0) {
            this.renderGlobal(gg, mouseX, mouseY);
        } else if (this.tab == 1) {
            this.renderGoods(gg, mouseX, mouseY);
        } else {
            this.renderCats(gg, mouseX, mouseY);
        }
        if (!this.statusKey.isEmpty()) {
            int[] st = this.r("status");
            String text = tr(this.statusKey);
            gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, text, st[2]),
                    st[0], st[1], this.statusOk ? DnTokens.GLASS_TEXT_SECONDARY : DnTokens.GLASS_DANGER, false);
        }
        super.render(gg, mouseX, mouseY, partialTick);
    }

    private void renderGlobal(GuiGraphics gg, int mouseX, int mouseY) {
        int rowsTop = HEADER_H + 8 + TAB_H + 8;
        int innerW = this.width - PAD * 2;
        int colW = Math.max(160, (innerW - COL_GAP) / 2);
        int fieldW = Math.max(40, colW - LABEL_W - 6);
        int leftX = PAD;
        int rightX = PAD + colW + COL_GAP;
        String[] left = {"s_mult", "s_feed", "s_eval", "s_sell", "s_guard", "s_refill"};
        String[] right = {"s_emptyOn", "s_emptyAmt", "s_emptyInt", "s_timerOn", "s_timerAmt", "s_timerInt"};
        this.renderGlobalColumn(gg, mouseX, mouseY, left, leftX, rowsTop, colW, fieldW);
        this.renderGlobalColumn(gg, mouseX, mouseY, right, rightX, rowsTop, colW, fieldW);
        int[] save = this.r("saveSettings");
        DnConfigChrome.glassButton(gg, this.font, save[0], save[1], save[2], save[3],
                Component.translatable("gui.dn.tradeadmin.save"),
                DnConfigChrome.inRect(mouseX, mouseY, save[0], save[1], save[2], save[3]),
                ClientTradeAdminState.editable());
    }

    private void renderGlobalColumn(GuiGraphics gg, int mouseX, int mouseY, String[] ids, int x, int rowsTop,
                                    int colW, int fieldW) {
        for (int i = 0; i < ids.length; i++) {
            String id = ids[i];
            int y = rowsTop + i * ROW_H;
            String labelKey = switch (id) {
                case "s_mult" -> "gui.dn.tradeadmin.field.multiplier";
                case "s_feed" -> "gui.dn.tradeadmin.field.feed_interval";
                case "s_eval" -> "gui.dn.tradeadmin.field.eval_timeout";
                case "s_sell" -> "gui.dn.tradeadmin.field.sell_enabled";
                case "s_guard" -> "gui.dn.tradeadmin.field.spread_guard";
                case "s_refill" -> "gui.dn.tradeadmin.field.refill_amount";
                case "s_emptyOn" -> "gui.dn.tradeadmin.field.empty_refill";
                case "s_emptyAmt" -> "gui.dn.tradeadmin.field.empty_amount";
                case "s_emptyInt" -> "gui.dn.tradeadmin.field.empty_interval";
                case "s_timerOn" -> "gui.dn.tradeadmin.field.timer_refill";
                case "s_timerAmt" -> "gui.dn.tradeadmin.field.timer_amount";
                case "s_timerInt" -> "gui.dn.tradeadmin.field.timer_interval";
                default -> id;
            };
            gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, tr(labelKey), LABEL_W - 2),
                    x, y + 6, DnTokens.GLASS_TEXT_SECONDARY, false);
            int fx = x + LABEL_W;
            int fy = y + 2;
            boolean toggle = id.startsWith("s_sell") || id.equals("s_guard") || id.equals("s_emptyOn")
                    || id.equals("s_timerOn");
            gg.fill(fx, fy, fx + fieldW, fy + FIELD_H, DnTokens.GLASS_CARD);
            if (toggle) {
                boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, fx, fy, fieldW, FIELD_H);
                gg.renderOutline(fx, fy, fieldW, FIELD_H, hovered ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_EDGE);
                String text;
                if ("s_guard".equals(id)) {
                    text = tr("gui.dn.tradeadmin.guard." + GUARDS[this.guardIdx]) + " ▸";
                } else {
                    boolean on = "s_sell".equals(id) ? this.sellEnabled
                            : "s_emptyOn".equals(id) ? this.emptyRefillEnabled : this.timerRefillEnabled;
                    text = tr(on ? "gui.dn.tradeadmin.on" : "gui.dn.tradeadmin.off") + " ▸";
                }
                gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, text, fieldW - 8),
                        fx + 4, fy + 4, DnTokens.GLASS_TEXT, false);
            } else {
                gg.renderOutline(fx, fy, fieldW, FIELD_H, DnTokens.GLASS_EDGE);
            }
        }
    }

    private void renderGoods(GuiGraphics gg, int mouseX, int mouseY) {
        List<S2CTradeAdminStatePacket.Good> goods = this.filteredGoods();
        int[] search = this.r("g_search");
        this.drawFieldBack(gg, search);
        if (this.goodsSearchBox != null && this.goodsSearchBox.getValue().isEmpty() && !this.goodsSearchBox.isFocused()) {
            gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, tr("gui.dn.tradeadmin.search_hint"), search[2] - 8),
                    search[0] + 4, search[1] + 4, DnTokens.GLASS_TEXT_FAINT, false);
        }
        int[] list = this.r("goodsList");
        DnConfigChrome.glassPanel(gg, list[0], list[1], list[2], list[3]);
        if (goods.isEmpty()) {
            String msgKey = !this.filteredGoods().isEmpty() || (this.goodsSearchBox != null && !this.goodsSearchBox.getValue().trim().isEmpty())
                    ? "gui.dn.tradeadmin.search_none" : "gui.dn.tradeadmin.empty_goods";
            gg.drawString(this.font, tr(msgKey), list[0] + 6, list[1] + 6,
                    DnTokens.GLASS_TEXT_FAINT, false);
        }
        gg.enableScissor(list[0], list[1], list[0] + list[2], list[1] + list[3]);
        try {
            for (int i = 0; i < goods.size(); i++) {
                S2CTradeAdminStatePacket.Good g = goods.get(i);
                int y = list[1] + 4 + i * LIST_ROW_H - this.goodsScroll;
                if (y + LIST_ROW_H < list[1] || y > list[1] + list[3]) {
                    continue;
                }
                boolean selected = g.id().equals(this.selectedGood);
                boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, list[0] + 2, y, list[2] - 4, LIST_ROW_H - 2);
                gg.fill(list[0] + 2, y, list[0] + list[2] - 2, y + LIST_ROW_H - 2,
                        selected ? DnTokens.GLASS_CARD_SELECTED : (hovered ? DnTokens.GLASS_CARD_HOVER : DnTokens.GLASS_CARD));
                gg.renderOutline(list[0] + 2, y, list[2] - 4, LIST_ROW_H - 2,
                        selected ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_EDGE_FAINT);
                String name = g.displayName().isBlank() ? g.id() : g.displayName();
                gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, name, list[2] - 78),
                        list[0] + 6, y + 6, selected ? DnTokens.GLASS_TEXT : DnTokens.GLASS_TEXT_SECONDARY, false);
                String stockText = Integer.toString(g.stock());
                gg.drawString(this.font, stockText, list[0] + list[2] - 10 - this.font.width(stockText),
                        y + 6, g.enabled() ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_TEXT_FAINT, false);
            }
        } finally {
            gg.disableScissor();
        }
        this.drawScrollbar(gg, list, goods.size(), this.goodsScroll);

        S2CTradeAdminStatePacket.Good g = this.selectedGood();
        int[] sec = this.r("g_sec");
        String secText = g == null ? "" : g.displayName().isBlank() ? g.id() : g.displayName();
        DnConfigChrome.glassSectionHeader(gg, this.font, sec[0], sec[1], sec[2], Component.literal(secText));

        if (g == null) {
            return;
        }
        int[] en = this.r("g_enable");
        boolean enHover = DnConfigChrome.inRect(mouseX, mouseY, en[0], en[1], en[2], en[3]);
        gg.drawString(this.font, tr("gui.dn.tradeadmin.enable") + "：" + tr(g.enabled() ? "gui.dn.tradeadmin.on" : "gui.dn.tradeadmin.off"),
                en[0], en[1] + 3, enHover ? DnTokens.ACCENT_BRIGHT : DnTokens.GLASS_TEXT_SECONDARY, false);
        int[] bu = this.r("g_buyable");
        boolean buHover = DnConfigChrome.inRect(mouseX, mouseY, bu[0], bu[1], bu[2], bu[3]);
        gg.drawString(this.font, tr("gui.dn.tradeadmin.buyable") + "：" + tr(g.buyable() ? "gui.dn.tradeadmin.on" : "gui.dn.tradeadmin.off"),
                bu[0], bu[1] + 3, buHover ? DnTokens.ACCENT_BRIGHT : DnTokens.GLASS_TEXT_SECONDARY, false);

        int[] stk = this.r("g_stock");
        gg.drawString(this.font, tr("gui.dn.tradeadmin.stock"), stk[0] - 44, stk[1] + 4,
                DnTokens.GLASS_TEXT_SECONDARY, false);
        this.drawFieldBack(gg, stk);
        for (String btn : new String[]{"gAdd", "gSet"}) {
            int[] b = this.r(btn);
            DnConfigChrome.glassButton(gg, this.font, b[0], b[1], b[2], b[3],
                    Component.translatable("gui.dn.tradeadmin." + ("gAdd".equals(btn) ? "stock_add" : "stock_set")),
                    DnConfigChrome.inRect(mouseX, mouseY, b[0], b[1], b[2], b[3]), ClientTradeAdminState.editable());
        }
        int[] rm = this.r("gRemove");
        DnConfigChrome.glassDangerButton(gg, this.font, rm[0], rm[1], rm[2], rm[3],
                this.deleteLabel("good:" + g.id(), "gui.dn.tradeadmin.good_remove"),
                DnConfigChrome.inRect(mouseX, mouseY, rm[0], rm[1], rm[2], rm[3]));

        int[] det = this.r("gDetail");
        DnConfigChrome.glassPanel(gg, det[0], det[1], det[2], det[3]);
        int dy = det[1] + 6;
        List<String> lines = new ArrayList<>();
        lines.add(tr("gui.dn.tradeadmin.detail") + "：" + g.id());
        lines.add(g.categoryId());
        lines.add(g.itemId() + " ×" + g.unitCount() + "  [" + g.matchMode() + "]");
        lines.add(tr("gui.dn.tradeadmin.buy") + "：" + blank(g.buyPrice()));
        lines.add(tr("gui.dn.tradeadmin.sell") + "：" + blank(g.sellPrice()));
        lines.add(tr("gui.dn.tradeadmin.market") + "：" + blank(g.marketPrice()));
        lines.add(tr("gui.dn.tradeadmin.stock") + "：" + g.stock() + " (" + g.stockMin() + ".." + g.stockMax() + ")");
        for (String line : lines) {
            gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, line, det[2] - 10),
                    det[0] + 6, dy, DnTokens.GLASS_TEXT_SECONDARY, false);
            dy += 11;
            if (dy > det[1] + det[3] - 8) {
                break;
            }
        }

        int[] ni = this.r("g_newId");
        this.drawFieldBack(gg, ni);
        if (this.newGoodIdBox != null && this.newGoodIdBox.getValue().isEmpty() && !this.newGoodIdBox.isFocused()) {
            gg.drawString(this.font, tr("gui.dn.tradeadmin.field.new_id"), ni[0] + 4, ni[1] + 4,
                    DnTokens.GLASS_TEXT_FAINT, false);
        }
        int[] nc = this.r("g_newCat");
        gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, this.firstCategory(), nc[2] - 4),
                nc[0], nc[1] + 4, DnTokens.GLASS_TEXT_SECONDARY, false);
        int[] ah = this.r("gAddHand");
        DnConfigChrome.glassButton(gg, this.font, ah[0], ah[1], ah[2], ah[3],
                Component.translatable("gui.dn.tradeadmin.add"),
                DnConfigChrome.inRect(mouseX, mouseY, ah[0], ah[1], ah[2], ah[3]), ClientTradeAdminState.editable());
        int[] ra = this.r("refillAll");
        DnConfigChrome.glassButton(gg, this.font, ra[0], ra[1], ra[2], ra[3],
                Component.translatable("gui.dn.tradeadmin.refill_all"),
                DnConfigChrome.inRect(mouseX, mouseY, ra[0], ra[1], ra[2], ra[3]), ClientTradeAdminState.editable());
    }

    private void renderCats(GuiGraphics gg, int mouseX, int mouseY) {
        List<S2CTradeAdminStatePacket.Cat> cats = this.filteredCats();
        int[] search = this.r("c_search");
        this.drawFieldBack(gg, search);
        if (this.catsSearchBox != null && this.catsSearchBox.getValue().isEmpty() && !this.catsSearchBox.isFocused()) {
            gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, tr("gui.dn.tradeadmin.search_hint"), search[2] - 8),
                    search[0] + 4, search[1] + 4, DnTokens.GLASS_TEXT_FAINT, false);
        }
        int[] list = this.r("catsList");
        DnConfigChrome.glassPanel(gg, list[0], list[1], list[2], list[3]);
        if (cats.isEmpty()) {
            String msgKey = (this.catsSearchBox != null && !this.catsSearchBox.getValue().trim().isEmpty())
                    ? "gui.dn.tradeadmin.search_none" : "gui.dn.tradeadmin.empty_cats";
            gg.drawString(this.font, tr(msgKey), list[0] + 6, list[1] + 6,
                    DnTokens.GLASS_TEXT_FAINT, false);
        }
        gg.enableScissor(list[0], list[1], list[0] + list[2], list[1] + list[3]);
        try {
            for (int i = 0; i < cats.size(); i++) {
                S2CTradeAdminStatePacket.Cat c = cats.get(i);
                int y = list[1] + 4 + i * LIST_ROW_H - this.catsScroll;
                if (y + LIST_ROW_H < list[1] || y > list[1] + list[3]) {
                    continue;
                }
                boolean selected = c.id().equals(this.selectedCat);
                boolean hovered = DnConfigChrome.inRect(mouseX, mouseY, list[0] + 2, y, list[2] - 4, LIST_ROW_H - 2);
                gg.fill(list[0] + 2, y, list[0] + list[2] - 2, y + LIST_ROW_H - 2,
                        selected ? DnTokens.GLASS_CARD_SELECTED : (hovered ? DnTokens.GLASS_CARD_HOVER : DnTokens.GLASS_CARD));
                gg.renderOutline(list[0] + 2, y, list[2] - 4, LIST_ROW_H - 2,
                        selected ? DnTokens.GLASS_ACCENT : DnTokens.GLASS_EDGE_FAINT);
                String name = c.name().isBlank() ? c.id() : c.name();
                gg.drawString(this.font, DnConfigChrome.ellipsize(this.font, name, list[2] - 12),
                        list[0] + 6, y + 6, selected ? DnTokens.GLASS_TEXT : DnTokens.GLASS_TEXT_SECONDARY, false);
            }
        } finally {
            gg.disableScissor();
        }
        this.drawScrollbar(gg, list, cats.size(), this.catsScroll);

        int[] sec = this.r("c_sec");
        DnConfigChrome.glassSectionHeader(gg, this.font, sec[0], sec[1], sec[2],
                Component.translatable("gui.dn.tradeadmin.tab.cats"));
        int[] ni = this.r("c_newId");
        gg.drawString(this.font, tr("gui.dn.tradeadmin.field.new_id"), ni[0] - 40, ni[1] + 4,
                DnTokens.GLASS_TEXT_SECONDARY, false);
        this.drawFieldBack(gg, ni);
        int[] nm = this.r("c_name");
        gg.drawString(this.font, tr("gui.dn.tradeadmin.field.new_name"), nm[0] - 40, nm[1] + 4,
                DnTokens.GLASS_TEXT_SECONDARY, false);
        this.drawFieldBack(gg, nm);
        for (String btn : new String[]{"cAdd", "cRename"}) {
            int[] b = this.r(btn);
            DnConfigChrome.glassButton(gg, this.font, b[0], b[1], b[2], b[3],
                    Component.translatable("gui.dn.tradeadmin." + ("cAdd".equals(btn) ? "cat_add" : "cat_rename")),
                    DnConfigChrome.inRect(mouseX, mouseY, b[0], b[1], b[2], b[3]), ClientTradeAdminState.editable());
        }
        int[] cr = this.r("cRemove");
        DnConfigChrome.glassDangerButton(gg, this.font, cr[0], cr[1], cr[2], cr[3],
                this.deleteLabel("cat:" + this.selectedCat, "gui.dn.tradeadmin.cat_remove"),
                DnConfigChrome.inRect(mouseX, mouseY, cr[0], cr[1], cr[2], cr[3]));
    }

    private void drawFieldBack(GuiGraphics gg, int[] rect) {
        gg.fill(rect[0], rect[1], rect[0] + rect[2], rect[1] + rect[3], DnTokens.GLASS_CARD);
        gg.renderOutline(rect[0], rect[1], rect[2], rect[3], DnTokens.GLASS_EDGE);
    }

    private void drawScrollbar(GuiGraphics gg, int[] list, int count, int scroll) {
        if (count * LIST_ROW_H + 8 <= list[3]) {
            return;
        }
        int viewH = list[3] - 8;
        int contentH = count * LIST_ROW_H;
        int sbX = list[0] + list[2] - 4;
        DnConfigChrome.glassScrollbar(gg, sbX, list[1] + 4, viewH, contentH + 8, scroll, false);
    }

    private static String blank(String s) {
        if (s == null || s.isBlank()) {
            return "—";
        }
        return s;
    }

    private String tr(String key) {
        return Component.translatable(key).getString();
    }
}
