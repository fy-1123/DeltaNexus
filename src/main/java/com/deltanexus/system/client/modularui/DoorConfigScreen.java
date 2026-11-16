package com.deltanexus.system.client.modularui;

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
import com.deltanexus.system.client.door.ClientDoorConfigState;
import com.deltanexus.system.client.gui.DnUiTheme;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SDoorEditPacket;
import com.deltanexus.system.network.packet.S2CDoorConfigPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 「门禁配置」游戏内页面（0.6.0Beta B2 收尾，用户 m08439）。
 *
 * <p>由 {@code /dn config door} 打开（{@code ClientConfigCommand} → {@link ModularUIRuntime} →
 * {@link ModularUIBridge}）。两页签：</p>
 * <ul>
 *   <li><b>受管门</b>：列出 {@code doors.json} 里的门（维度 + 坐标 + 认哪些卡 + 是否一次性），
 *       可删、可切一次性标记；顶部输入卡 id 后点「加准星所指的门」把玩家正看着的门登记进来。</li>
 *   <li><b>卡定义</b>：列出所有卡（id / 种类 / 耐久 / 外壳物品），可新建或覆盖、可删、可发一张给自己。</li>
 * </ul>
 *
 * <p><b>数据流与战利品页一致</b>：客户端没有 {@code doors.json}，全部「请求 → 收包 → 渲染」。
 * 打开前 {@code ClientConfigCommand} 先发 {@link com.deltanexus.system.network.packet.C2SDoorConfigRequestPacket}，
 * 收到 {@link S2CDoorConfigPacket} 写入 {@link ClientDoorConfigState} 再开界面；之后每次编辑都发
 * {@link C2SDoorEditPacket}，服务端处理完<b>无论成败</b>都回一份新快照，界面据
 * {@link ClientDoorConfigState#version()} 重建行。</p>
 *
 * <p><b>为什么加门不让客户端传坐标</b>：服务端用 {@code player.pick(...)} 自己射线，与客户端准星一致，
 * 也避免客户端伪造任意坐标批量登记。</p>
 *
 * <p><b>为什么状态全是 static</b>：{@link #buildUI(ModularGuiContext)} 由父构造器调用，实例字段此时
 * 还没初始化；每次打开前由 {@link #resetDraft()} 重置（调用点 {@link ModularUIBridge#openDoorConfig()}）。</p>
 *
 * <p>本类只在 ModularUI 已安装时被类加载（{@link ModularUIRuntime#openDoorConfig()} 先判
 * {@code modularUILoaded()}），未装库不会 {@link NoClassDefFoundError}。</p>
 */
public class DoorConfigScreen extends CustomModularScreen {

    /** 面板宽度：够放「标签 + 输入框 + 按钮」。 */
    private static final int PANEL_WIDTH = 400;

    /** 面板高度：标题 / 提示 / 页签 / 内容 168 / 状态。 */
    private static final int PANEL_HEIGHT = 252;

    /** 输入框与下拉宽度。 */
    private static final int FIELD_WIDTH = 150;

    /** 输入框高度。 */
    private static final int FIELD_HEIGHT = 16;

    /** 开关边长（与战利品页一致）。 */
    private static final int TOGGLE_SIZE = 14;

    /** 下拉菜单最大高度。 */
    private static final int DROPDOWN_MAX_HEIGHT = 120;

    /** 页签按钮宽高。 */
    private static final int TAB_WIDTH = 96;

    /** 页签内容区高度（两页共用，切页时面板不跳）。 */
    private static final int PAGE_HEIGHT = 168;

    /** 列表高度。 */
    private static final int LIST_HEIGHT = 108;

    /** 行高。 */
    private static final int ROW_HEIGHT = 14;

    /** 行尾小按钮宽度（删除 / 发卡）。 */
    private static final int ROW_BUTTON = 14;

    /** 当前页签（0 = 受管门，1 = 卡定义）。 */
    private static int currentPage = 0;

    /** 底部状态行。 */
    private static String statusText = "";

    /** 「加门」用的卡 id 输入（逗号或空格分隔）。 */
    private static String draftDoorCards = "";

    /** 「卡定义」页的草稿：id / 种类 / 耐久 / 外壳物品。 */
    private static String draftCardId = "";
    private static String draftCardKind = "permanent";
    private static String draftCardUses = "1";
    private static String draftCardItem = "minecraft:iron_ingot";

    /** 门列表控件引用（编辑后原地重建行）。 */
    private static DoorList doorList = null;

    /** 卡列表控件引用。 */
    private static CardList cardList = null;

    /** 已经渲染过快照的版本号（服务端每回一次包 +1）。 */
    private static int renderedVersion = -1;

    public DoorConfigScreen() {
        super(DeltaNexus.MODID);
        useTheme(DnModularTheme.THEME_ID);
    }

    /** 重置草稿（每次打开界面前调用）。 */
    public static void resetDraft() {
        statusText = "";
        draftDoorCards = "";
        draftCardId = "";
        draftCardKind = "permanent";
        draftCardUses = "1";
        draftCardItem = "minecraft:iron_ingot";
        currentPage = 0;
        doorList = null;
        cardList = null;
        renderedVersion = -1;
    }

    /**
     * 每个 client tick 检查快照版本，变了就重建两个列表的行。
     *
     * <p>{@code buildUI} 只跑一次，编辑后服务端回的新快照必须靠这里落到界面上。</p>
     */
    @Override
    public void onUpdate() {
        super.onUpdate();
        if (renderedVersion == ClientDoorConfigState.version()) {
            return;
        }
        renderedVersion = ClientDoorConfigState.version();
        rebuildDoorRows();
        rebuildCardRows();
    }

    @Override
    public ModularPanel<?> buildUI(ModularGuiContext context) {
        ModularPanel<?> panel = ModularPanel.defaultPanel("dn_door_config", PANEL_WIDTH, PANEL_HEIGHT).padding(8);
        PagedWidget.Controller tabs = new PagedWidget.Controller();
        Flow column = Flow.col()
                .widthRel(1f)
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(headerRow())
                .child(hintText())
                .child(tabRow(tabs))
                .child(new PagedWidget<>()
                        .widthRel(1f)
                        .height(PAGE_HEIGHT)
                        .controller(tabs)
                        .addPage(doorsPage())
                        .addPage(cardsPage()))
                .child(new TextWidget<>(() -> Component.literal(statusText))
                        .color(DnUiTheme.TEXT_MUTED)
                        .maxWidth(PANEL_WIDTH - 24));
        return panel.child(column).child(ButtonWidget.panelCloseButton());
    }

    /** 标题行。 */
    private static TextWidget<?> headerRow() {
        return new TextWidget<>(Component.translatable("msg.dn.config.door.title")
                .withStyle(ChatFormatting.BOLD))
                .color(DnUiTheme.SECTION_TEXT);
    }

    /** 顶部提示。 */
    private static TextWidget<?> hintText() {
        return new TextWidget<>(Component.translatable("msg.dn.config.door.hint"))
                .color(DnUiTheme.TEXT_MUTED)
                .maxWidth(PANEL_WIDTH - 24);
    }

    /**
     * 页签行。
     *
     * <p>外观显式给两套（见 {@link DnModularTheme#tabBackground(boolean)}）：库的 {@code PageButton}
     * 把「当前页」映射到常规态、「非当前页」映射到 {@code SELECTED_BACKGROUND}，靠主题会画反
     * （用户 m11649「当前的是金色的，非当前是灰的，反了」）。</p>
     */
    private static Flow tabRow(PagedWidget.Controller controller) {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(2)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(tabButton(0, controller, "msg.dn.config.door.tab.doors"))
                .child(tabButton(1, controller, "msg.dn.config.door.tab.cards"));
    }

    /** 单枚页签：当前 / 非当前两套背景各设一次。 */
    private static PageButton tabButton(int index, PagedWidget.Controller controller, String labelKey) {
        return new PageButton(index, controller)
                .width(TAB_WIDTH)
                .height(FIELD_HEIGHT)
                .background(true, DnModularTheme.tabBackground(true))
                .background(false, DnModularTheme.tabBackground(false))
                .overlay(Text.lang(labelKey));
    }

    // ------------------------------------------------------------------
    // 第一页：受管门
    // ------------------------------------------------------------------

    private static IWidget doorsPage() {
        doorList = new DoorList()
                .widthRel(1f)
                .height(LIST_HEIGHT)
                .crossAxisAlignment(Alignment.CrossAxis.START);
        rebuildDoorRows();
        return Flow.col()
                .sizeRel(1f, 1f)
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(addDoorRow())
                .child(new TextWidget<>(Component.translatable("msg.dn.config.door.doors.hint"))
                        .color(DnUiTheme.TEXT_MUTED)
                        .maxWidth(PANEL_WIDTH - 24))
                .child(doorList);
    }

    /** 「卡 id + 加准星所指的门」一行。 */
    private static Flow addDoorRow() {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(label("msg.dn.config.door.cards_label"))
                .child(new TextFieldWidget()
                        .width(FIELD_WIDTH)
                        .height(FIELD_HEIGHT)
                        .setMaxLength(128)
                        .autoUpdateOnChange(true)
                        .value(new StringValue.Dynamic(() -> draftDoorCards, v -> draftDoorCards = v)))
                .child(new ButtonWidget<>()
                        .width(88)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.door.add_looked"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            List<String> cards = splitCards(draftDoorCards);
                            if (cards.isEmpty()) {
                                statusText = Component.translatable("msg.dn.config.door.need_cards").getString();
                                return true;
                            }
                            PacketHandler.sendToServer(C2SDoorEditPacket.addLooked(cards));
                            statusText = Component.translatable("msg.dn.config.door.requesting").getString();
                            return true;
                        }));
    }

    /** 重建门列表的行。 */
    private static void rebuildDoorRows() {
        if (doorList == null) {
            return;
        }
        while (!doorList.getChildren().isEmpty()) {
            doorList.remove(0);
        }
        List<S2CDoorConfigPacket.DoorRow> doors = ClientDoorConfigState.doors();
        if (doors.isEmpty()) {
            doorList.child(new TextWidget<>(() -> Component.translatable(
                            ClientDoorConfigState.received() ? "msg.dn.config.door.doors.empty"
                                    : "msg.dn.config.door.loading"))
                    .color(DnUiTheme.TEXT_MUTED));
            return;
        }
        List<IWidget> rows = new ArrayList<>();
        for (S2CDoorConfigPacket.DoorRow row : doors) {
            rows.add(doorRow(row));
        }
        doorList.children(rows);
    }

    /** 一行门：坐标 + 卡列表 + 一次性开关 + 删除。 */
    private static IWidget doorRow(S2CDoorConfigPacket.DoorRow row) {
        String cards = row.cards().isEmpty() ? "—" : String.join(", ", row.cards());
        String text = row.x() + "," + row.y() + "," + row.z() + " → " + cards;
        Flow content = Flow.row()
                .widthRel(1f)
                .height(ROW_HEIGHT)
                .childPadding(2)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(new TextWidget<>(Component.literal(text))
                        .color(DnUiTheme.TEXT_PRIMARY)
                        .maxWidth(PANEL_WIDTH - 130))
                .child(new ToggleButton()
                        .size(TOGGLE_SIZE)
                        .background(true, DnModularTheme.toggleBackground(true))
                        .background(false, DnModularTheme.toggleBackground(false))
                        .hoverBackground(true, DnModularTheme.toggleHoverBackground(true))
                        .hoverBackground(false, DnModularTheme.toggleHoverBackground(false))
                        .value(new BoolValue.Dynamic(() -> row.onceOnly(), v -> {
                            PacketHandler.sendToServer(
                                    C2SDoorEditPacket.setOnce(row.dimension(), row.x(), row.y(), row.z(), v));
                            statusText = Component.translatable("msg.dn.config.door.requesting").getString();
                        })))
                .child(new ButtonWidget<>()
                        .width(ROW_BUTTON)
                        .height(ROW_HEIGHT)
                        .child(new TextWidget<>(Component.literal("×")).color(DnUiTheme.TEXT_MUTED))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            PacketHandler.sendToServer(
                                    C2SDoorEditPacket.remove(row.dimension(), row.x(), row.y(), row.z()));
                            statusText = Component.translatable("msg.dn.config.door.requesting").getString();
                            return true;
                        }));
        return new ButtonWidget<>()
                .widthRel(1f)
                .height(ROW_HEIGHT)
                .background(IDrawable.EMPTY)
                .hoverBackground(DnModularTheme.rowHover())
                .child(content);
    }

    // ------------------------------------------------------------------
    // 第二页：卡定义
    // ------------------------------------------------------------------

    private static IWidget cardsPage() {
        cardList = new CardList()
                .widthRel(1f)
                .height(LIST_HEIGHT)
                .crossAxisAlignment(Alignment.CrossAxis.START);
        rebuildCardRows();
        return Flow.col()
                .sizeRel(1f, 1f)
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(cardIdRow())
                .child(cardDetailRow())
                .child(cardButtonRow())
                .child(cardList);
    }

    /** 卡 id + 种类下拉。 */
    private static Flow cardIdRow() {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(label("msg.dn.config.door.card.id"))
                .child(new TextFieldWidget()
                        .width(FIELD_WIDTH)
                        .height(FIELD_HEIGHT)
                        .setMaxLength(64)
                        .autoUpdateOnChange(true)
                        .value(new StringValue.Dynamic(() -> draftCardId, v -> draftCardId = v)))
                .child(new KindDropdown()
                        .width(84)
                        .height(FIELD_HEIGHT)
                        .maxVerticalMenuSize(DROPDOWN_MAX_HEIGHT)
                        .options(List.of("permanent", "once", "durable"))
                        .value(new StringValue.Dynamic(() -> draftCardKind, v -> draftCardKind = v)));
    }

    /** 耐久 + 外壳物品。 */
    private static Flow cardDetailRow() {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(label("msg.dn.config.door.card.uses"))
                .child(new TextFieldWidget()
                        .width(48)
                        .height(FIELD_HEIGHT)
                        .setPattern(BaseTextFieldWidget.NATURAL_NUMS)
                        .autoUpdateOnChange(true)
                        .value(new StringValue.Dynamic(() -> draftCardUses, v -> draftCardUses = v)))
                .child(label("msg.dn.config.door.card.item"))
                .child(new TextFieldWidget()
                        .width(FIELD_WIDTH - 40)
                        .height(FIELD_HEIGHT)
                        .setMaxLength(128)
                        .autoUpdateOnChange(true)
                        .value(new StringValue.Dynamic(() -> draftCardItem, v -> draftCardItem = v)));
    }

    /** 保存 / 删除 / 发一张。 */
    private static Flow cardButtonRow() {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(new ButtonWidget<>()
                        .width(64)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.door.card.save"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            String id = draftCardId.trim().toLowerCase(Locale.ROOT);
                            if (id.isEmpty()) {
                                statusText = Component.translatable("msg.dn.config.door.card.need_id").getString();
                                return true;
                            }
                            PacketHandler.sendToServer(C2SDoorEditPacket.setCard(id, draftCardKind,
                                    parseUses(draftCardUses), draftCardItem));
                            statusText = Component.translatable("msg.dn.config.door.requesting").getString();
                            return true;
                        }))
                .child(new ButtonWidget<>()
                        .width(64)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.door.card.remove"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            String id = draftCardId.trim().toLowerCase(Locale.ROOT);
                            if (id.isEmpty()) {
                                statusText = Component.translatable("msg.dn.config.door.card.need_id").getString();
                                return true;
                            }
                            PacketHandler.sendToServer(C2SDoorEditPacket.removeCard(id));
                            statusText = Component.translatable("msg.dn.config.door.requesting").getString();
                            return true;
                        }))
                .child(new ButtonWidget<>()
                        .width(72)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.door.card.give"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            String id = draftCardId.trim().toLowerCase(Locale.ROOT);
                            if (id.isEmpty()) {
                                statusText = Component.translatable("msg.dn.config.door.card.need_id").getString();
                                return true;
                            }
                            PacketHandler.sendToServer(C2SDoorEditPacket.giveCard(id, 1));
                            statusText = Component.translatable("msg.dn.config.door.requesting").getString();
                            return true;
                        }));
    }

    /** 重建卡列表的行。 */
    private static void rebuildCardRows() {
        if (cardList == null) {
            return;
        }
        while (!cardList.getChildren().isEmpty()) {
            cardList.remove(0);
        }
        List<S2CDoorConfigPacket.CardRow> cards = ClientDoorConfigState.cards();
        if (cards.isEmpty()) {
            cardList.child(new TextWidget<>(() -> Component.translatable(
                            ClientDoorConfigState.received() ? "msg.dn.config.door.cards.empty"
                                    : "msg.dn.config.door.loading"))
                    .color(DnUiTheme.TEXT_MUTED));
            return;
        }
        List<IWidget> rows = new ArrayList<>();
        for (S2CDoorConfigPacket.CardRow row : cards) {
            rows.add(cardRow(row));
        }
        cardList.children(rows);
    }

    /** 一行卡：显示名 + 种类 + 耐久 + 点一下填进草稿。 */
    private static IWidget cardRow(S2CDoorConfigPacket.CardRow row) {
        String uses = "durable".equals(row.kind()) ? " ×" + Math.max(1, row.uses()) : "";
        String text = row.label() + "  [" + row.kind() + uses + "]  " + row.itemId();
        Flow content = Flow.row()
                .widthRel(1f)
                .height(ROW_HEIGHT)
                .childPadding(2)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(new TextWidget<>(Component.literal(text))
                        .color(DnUiTheme.TEXT_PRIMARY)
                        .maxWidth(PANEL_WIDTH - 40));
        return new ButtonWidget<>()
                .widthRel(1f)
                .height(ROW_HEIGHT)
                .background(IDrawable.EMPTY)
                .hoverBackground(DnModularTheme.rowHover())
                .child(content)
                .onMousePressed((context, button) -> {
                    if (button != 0) {
                        return false;
                    }
                    // 点一行 = 把该卡填进草稿，便于「改一点再保存」或直接发一张。
                    draftCardId = row.id();
                    draftCardKind = row.kind();
                    draftCardUses = Integer.toString(row.uses());
                    draftCardItem = row.itemId();
                    statusText = Component.translatable("msg.dn.config.door.card.picked", row.id()).getString();
                    return true;
                });
    }

    // ------------------------------------------------------------------
    // 小工具
    // ------------------------------------------------------------------

    /** 普通文本标签（浅灰）。 */
    private static TextWidget<?> label(String key) {
        return new TextWidget<>(Component.translatable(key)).color(DnUiTheme.TEXT_MUTED);
    }

    /** 按钮文字（主色）。 */
    private static TextWidget<?> buttonText(String key) {
        return new TextWidget<>(Component.translatable(key)).color(DnUiTheme.TEXT_PRIMARY);
    }

    /** 逗号/空格分隔的卡 id 列表。 */
    private static List<String> splitCards(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String part : raw.split("[,\\s]+")) {
            if (!part.isBlank()) {
                out.add(part.trim().toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    /** 解析耐久输入（非法回落到 1）。 */
    private static int parseUses(String raw) {
        try {
            return Math.max(1, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }

    /** 门列表（钉死两个类型参数，便于在静态方法里原地增删行）。 */
    private static class DoorList extends ListWidget<IWidget, DoorList> {
    }

    /** 卡列表。 */
    private static class CardList extends ListWidget<IWidget, CardList> {
    }

    /**
     * 卡种类下拉。
     *
     * <p>与战利品页的 {@code TableDropdown} 同一个理由：把 {@code DropdownWidget<T, W>} 的两个类型参数
     * 都钉成具体类型，{@code options(...)} / {@code value(...)} 才能继续链式调用。</p>
     */
    private static class KindDropdown extends DropdownWidget<String, KindDropdown> {

        KindDropdown() {
            super("dn_door_kind_menu", String.class);
        }
    }
}
