package com.deltanexus.system.client.modularui;

import brachy.modularui.api.widget.IWidget;
import brachy.modularui.screen.CustomModularScreen;
import brachy.modularui.screen.ModularPanel;
import brachy.modularui.screen.viewport.ModularGuiContext;
import brachy.modularui.utils.Alignment;
import brachy.modularui.value.BoolValue;
import brachy.modularui.value.StringValue;
import brachy.modularui.widgets.ButtonWidget;
import brachy.modularui.widgets.TextWidget;
import brachy.modularui.widgets.ToggleButton;
import brachy.modularui.widgets.layout.Flow;
import brachy.modularui.widgets.textfield.TextFieldWidget;
import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.dfs.ClientDfsWorkbenchState;
import com.deltanexus.system.client.gui.DnUiTheme;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SSetDfsWorkbenchConfigPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/**
 * 「DFS 改枪台兑换规则」游戏内页面（0.6.0Beta）。
 *
 * <p>由 {@code /dn config dfs} 打开（{@code ClientConfigCommand} → {@link ModularUIRuntime} →
 * {@link ModularUIBridge}）。四项，对应 {@code config/deltanexus/dfs/dfs_workbench.json}：</p>
 * <ul>
 *   <li><b>总开关</b>：关掉后完全回到 DFS 原版行为（降低 1 步换 2 点、最多降 75%）；</li>
 *   <li><b>兑换比</b>：降低 1 步换多少点（DFS 原版是 2）；</li>
 *   <li><b>最多降低</b>：百分比，如 50 = 最多消耗一半；{@code -1} = 不额外限制（只受 1024 步硬上限约束）；</li>
 *   <li><b>最多提升</b>：百分比，如 50 = 最多提升一半；{@code -2} = 沿用 DFS 原版公式，{@code -1} = 不额外限制。</li>
 * </ul>
 *
 * <p><b>数据流</b>：客户端没有配置文件，打开前 {@code ClientConfigCommand} 先发
 * {@link com.deltanexus.system.network.packet.C2SDfsWorkbenchConfigRequestPacket}，
 * 收到 {@link com.deltanexus.system.network.packet.S2CDfsWorkbenchConfigPacket} 写入
 * {@link ClientDfsWorkbenchState} 再开界面；点「保存」发
 * {@link C2SSetDfsWorkbenchConfigPacket}，服务端<b>无论成败</b>都回一份新快照。</p>
 *
 * <p><b>为什么状态全是 static</b>：{@link #buildUI(ModularGuiContext)} 由父构造器调用，实例字段此时
 * 还没初始化；每次打开前由 {@link #resetDraft()} 重置（调用点 {@link ModularUIBridge#openDfsWorkbenchConfig()}）。</p>
 *
 * <p>本类只在 ModularUI 已安装时被类加载（{@link ModularUIRuntime#openDfsWorkbenchConfig()} 先判
 * {@code modularUILoaded()}），未装库不会 {@link NoClassDefFoundError}。</p>
 */
public class DfsWorkbenchConfigScreen extends CustomModularScreen {

    /** 面板宽度：够放「标签 + 输入框」。 */
    private static final int PANEL_WIDTH = 360;

    /** 面板高度：标题 / 提示 / 四行字段 / 按钮 / 状态。 */
    private static final int PANEL_HEIGHT = 200;

    /** 输入框宽度。 */
    private static final int FIELD_WIDTH = 120;

    /** 输入框高度。 */
    private static final int FIELD_HEIGHT = 16;

    /** 标签列宽度（左对齐用）。 */
    private static final int LABEL_WIDTH = 110;

    /** 开关边长（与其它配置页一致）。 */
    private static final int TOGGLE_SIZE = 14;

    /** 底部状态行。 */
    private static String statusText = "";

    /** 草稿：四项的字符串形式（保存时再解析，输入中途不打断玩家）。 */
    private static String draftGain = "";
    private static String draftSacrifice = "";
    private static String draftImprove = "";

    /** 已经渲染过快照的版本号（服务端每回一次包 +1）。 */
    private static int renderedVersion = -1;

    public DfsWorkbenchConfigScreen() {
        super(DeltaNexus.MODID);
        useTheme(DnModularTheme.THEME_ID);
    }

    /** 重置草稿（每次打开界面前调用）。 */
    public static void resetDraft() {
        statusText = "";
        draftGain = fmt(ClientDfsWorkbenchState.exchangeGain());
        draftSacrifice = fmt(ClientDfsWorkbenchState.sacrificePercent());
        draftImprove = fmt(ClientDfsWorkbenchState.improvePercent());
        renderedVersion = -1;
    }

    /**
     * 每个 client tick 检查快照版本；变了就把草稿刷新成服务端最新值。
     *
     * <p>{@code buildUI} 只跑一次，保存后服务端回的新快照靠这里落到输入框。</p>
     */
    @Override
    public void onUpdate() {
        super.onUpdate();
        if (renderedVersion == ClientDfsWorkbenchState.version()) {
            return;
        }
        renderedVersion = ClientDfsWorkbenchState.version();
        draftGain = fmt(ClientDfsWorkbenchState.exchangeGain());
        draftSacrifice = fmt(ClientDfsWorkbenchState.sacrificePercent());
        draftImprove = fmt(ClientDfsWorkbenchState.improvePercent());
    }

    @Override
    public ModularPanel<?> buildUI(ModularGuiContext context) {
        ModularPanel<?> panel = ModularPanel.defaultPanel("dn_dfs_workbench", PANEL_WIDTH, PANEL_HEIGHT).padding(8);
        Flow column = Flow.col()
                .widthRel(1f)
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(headerRow())
                .child(hintText())
                .child(enabledRow())
                .child(numberRow("msg.dn.config.dfs.gain", () -> draftGain, v -> draftGain = v))
                .child(numberRow("msg.dn.config.dfs.sacrifice", () -> draftSacrifice, v -> draftSacrifice = v))
                .child(numberRow("msg.dn.config.dfs.improve", () -> draftImprove, v -> draftImprove = v))
                .child(buttonRow())
                .child(new TextWidget<>(() -> Component.literal(statusText))
                        .color(DnUiTheme.TEXT_MUTED)
                        .maxWidth(PANEL_WIDTH - 24));
        return panel.child(column).child(ButtonWidget.panelCloseButton());
    }

    /** 标题行。 */
    private static TextWidget<?> headerRow() {
        return new TextWidget<>(Component.translatable("msg.dn.config.dfs.title")
                .withStyle(ChatFormatting.BOLD))
                .color(DnUiTheme.SECTION_TEXT);
    }

    /** 顶部提示（含「未装 DFS」提示）。 */
    private static IWidget hintText() {
        return new TextWidget<>(() -> Component.translatable(ClientDfsWorkbenchState.dfsLoaded()
                ? "msg.dn.config.dfs.hint"
                : "msg.dn.config.dfs.dfs_missing"))
                .color(DnUiTheme.TEXT_MUTED)
                .maxWidth(PANEL_WIDTH - 24);
    }

    /** 总开关一行。 */
    private static Flow enabledRow() {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(label("msg.dn.config.dfs.enabled"))
                .child(new ToggleButton()
                        .size(TOGGLE_SIZE)
                        .background(true, DnModularTheme.toggleBackground(true))
                        .background(false, DnModularTheme.toggleBackground(false))
                        .hoverBackground(true, DnModularTheme.toggleHoverBackground(true))
                        .hoverBackground(false, DnModularTheme.toggleHoverBackground(false))
                        .value(new BoolValue.Dynamic(ClientDfsWorkbenchState::enabled, v -> {
                            // 开关改动立即提交（与其它页一致：开关不做草稿，避免「开了但没保存」的错觉）。
                            send(v, draftGain, draftSacrifice, draftImprove);
                        })));
    }

    /** 一个数值输入行。 */
    private static Flow numberRow(String labelKey, java.util.function.Supplier<String> getter,
                                  java.util.function.Consumer<String> setter) {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(label(labelKey))
                .child(new TextFieldWidget()
                        .width(FIELD_WIDTH)
                        .height(FIELD_HEIGHT)
                        .setMaxLength(16)
                        .autoUpdateOnChange(true)
                        .value(new StringValue.Dynamic(getter, setter)));
    }

    /** 保存 / 恢复默认 一行。 */
    private static Flow buttonRow() {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .crossAxisAlignment(Alignment.CrossAxis.START)
                .child(new ButtonWidget<>()
                        .width(72)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.dfs.save"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            send(ClientDfsWorkbenchState.enabled(), draftGain, draftSacrifice, draftImprove);
                            return true;
                        }))
                .child(new ButtonWidget<>()
                        .width(96)
                        .height(FIELD_HEIGHT)
                        .child(buttonText("msg.dn.config.dfs.vanilla"))
                        .onMousePressed((context, button) -> {
                            if (button != 0) {
                                return false;
                            }
                            // DFS 原版：降低 1 步换 2 点、最多降 75%、提升沿用原公式。
                            draftGain = "2";
                            draftSacrifice = "75";
                            draftImprove = "-2";
                            send(false, draftGain, draftSacrifice, draftImprove);
                            return true;
                        }));
    }

    /** 发一次全量保存。 */
    private static void send(boolean enabled, String gain, String sacrifice, String improve) {
        if (!ClientDfsWorkbenchState.editable()) {
            statusText = Component.translatable("msg.dn.dfs.workbench.no_permission").getString();
            return;
        }
        PacketHandler.sendToServer(new C2SSetDfsWorkbenchConfigPacket(enabled,
                parse(gain, 2.0D), parse(sacrifice, 75.0D), parse(improve, -2.0D)));
        statusText = Component.translatable("msg.dn.config.dfs.requesting").getString();
    }

    /** 普通文本标签（浅灰）。 */
    private static TextWidget<?> label(String key) {
        return new TextWidget<>(Component.translatable(key))
                .color(DnUiTheme.TEXT_MUTED)
                .width(LABEL_WIDTH);
    }

    /** 按钮文字（主色）。 */
    private static TextWidget<?> buttonText(String key) {
        return new TextWidget<>(Component.translatable(key)).color(DnUiTheme.TEXT_PRIMARY);
    }

    /** 数字转短字符串（去掉无意义的 .0）。 */
    private static String fmt(double value) {
        if (Math.abs(value - Math.rint(value)) < 1.0e-9D) {
            return Long.toString((long) Math.rint(value));
        }
        return Double.toString(value);
    }

    /** 解析数值输入（非法回落到默认值）。 */
    private static double parse(String raw, double fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            double v = Double.parseDouble(raw.trim());
            return Double.isFinite(v) ? v : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
