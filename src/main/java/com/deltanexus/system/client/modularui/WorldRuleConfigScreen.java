package com.deltanexus.system.client.modularui;

import brachy.modularui.api.drawable.IDrawable;
import brachy.modularui.api.widget.IWidget;
import brachy.modularui.screen.CustomModularScreen;
import brachy.modularui.screen.ModularPanel;
import brachy.modularui.screen.viewport.ModularGuiContext;
import brachy.modularui.value.BoolValue;
import brachy.modularui.widgets.ListWidget;
import brachy.modularui.widgets.TextWidget;
import brachy.modularui.widgets.ToggleButton;
import brachy.modularui.widgets.layout.Flow;
import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.gui.DnUiTheme;
import com.deltanexus.system.client.worldrule.ClientWorldRuleState;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldSystem;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SSetWorldRulePacket;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 「世界规则 16 个开关」游戏内配置页（0.6.0Beta / W16，ModularUI 首个示范界面）。
 *
 * <p>由 {@code /dn config world} 打开（{@code ClientConfigCommand} → {@link ModularUIRuntime}
 * → {@link ModularUIBridge}）。纯客户端界面：没有容器、没有服务端菜单，所有数据都来自</p>
 * <ul>
 *   <li>只读：{@link ClientWorldRuleState} 的 64 位功能位图（由 {@code S2CWorldRulesPacket} 同步）；</li>
 *   <li>写入：{@link C2SSetWorldRulePacket} 回写服务端（配置权威在服务端 {@code world_rules.json}）。</li>
 * </ul>
 *
 * <p>本类只在 ModularUI 已安装时被类加载（{@link ModularUIRuntime#openWorldRuleConfig()} 先判
 * {@code modularUILoaded()}），因此未装库不会出现 {@link NoClassDefFoundError}。</p>
 *
 * <p>为什么不用 {@code ModularPanel.defaultPanel(name)} 的默认尺寸：默认 176×166 放不下 16 行，
 * 这里显式给 260×240，并把 16 行交给 {@link ListWidget} 滚动。</p>
 */
public class WorldRuleConfigScreen extends CustomModularScreen {

    /** 面板宽度（像素）：够放「开关 + 功能名」。 */
    private static final int PANEL_WIDTH = 260;

    /** 面板高度（像素）：标题/维度/提示三行 + 可滚动的 16 行。 */
    private static final int PANEL_HEIGHT = 240;

    /** 列表区高度 = 面板高 - 上下 padding(12) - 头部四行(约 52) - 余量。 */
    private static final int LIST_HEIGHT = 174;

    /** 开关边长。 */
    private static final int TOGGLE_SIZE = 12;

    public WorldRuleConfigScreen() {
        super(DeltaNexus.MODID);
        // 用本模组自己的主题（DnModularTheme，配色来自 DnUiTheme），否则是库默认的原版灰面板
        useTheme(DnModularTheme.THEME_ID);
    }

    /**
     * 构建界面（由 {@code CustomModularScreen} 构造期调用，只能依赖静态状态）。
     *
     * <p>布局：一列 {@link Flow}（标题 → 当前维度 → 操作提示 → 可滚动功能列表）。</p>
     */
    @Override
    public ModularPanel<?> buildUI(ModularGuiContext context) {
        Flow column = Flow.col()
                .widthRel(1f)
                .childPadding(3)
                .child(new TextWidget<>(Component.translatable("msg.dn.config.world.title")
                        .withStyle(ChatFormatting.BOLD))
                        .color(DnUiTheme.SECTION_TEXT))
                .child(new TextWidget<>(Component.translatable("msg.dn.config.world.dimension",
                        currentDimensionId()))
                        .color(DnUiTheme.TEXT_PRIMARY))
                .child(new TextWidget<>(Component.translatable("msg.dn.config.world.hint"))
                        .color(DnUiTheme.TEXT_MUTED))
                .child(new TextWidget<>(Component.translatable("msg.dn.config.world.toggle_hint"))
                        .color(DnUiTheme.TEXT_MUTED))
                .child(buildFeatureList());
        return ModularPanel.defaultPanel("dn_world_rules", PANEL_WIDTH, PANEL_HEIGHT)
                .padding(6)
                .child(column);
    }

    /**
     * 16 个开关的滚动列表。
     *
     * <p>按 {@link WorldFeature#system()} 分「通用 / 搜打撤 / 爆破」三组展示（与 Web 编辑器世界规则页三栏一致），
     * 组内顺序仍是 {@link WorldFeature} 枚举序——枚举序 = 位图位序，<b>禁止重排</b>；
     * 分组只影响展示，{@link #setFeature} 始终按 {@code feature.ordinal()} 定位位。</p>
     */
    private static ListWidget<?, ?> buildFeatureList() {
        List<IWidget> rows = new ArrayList<>();
        for (WorldSystem system : new WorldSystem[]{WorldSystem.BOTH, WorldSystem.RAID, WorldSystem.BOMB}) {
            List<WorldFeature> group = new ArrayList<>();
            for (WorldFeature feature : WorldFeature.valuesCopy()) {
                if (feature.system() == system) {
                    group.add(feature);
                }
            }
            if (group.isEmpty()) {
                continue;
            }
            if (!rows.isEmpty()) {
                // 组间留白 + 一条与主题同色的分隔线，避免三组连成一片看不清分界
                rows.add(new IDrawable.DrawableWidget(DnModularTheme.divider())
                        .height(1)
                        .widthRel(1f)
                        .marginTop(3));
            }
            rows.add(new TextWidget<>(Component.translatable("msg.dn.world.system." + system.id())
                    .withStyle(ChatFormatting.BOLD))
                    .color(DnUiTheme.SECTION_TEXT));
            for (WorldFeature feature : group) {
                rows.add(featureRow(feature));
            }
        }
        return new ListWidget<>()
                .widthRel(1f)
                .height(LIST_HEIGHT)
                .children(rows);
    }

    /**
     * 单行：左开关、右功能名（功能名复用工具选择器的既有翻译键 {@code gui.dn.tool.feature.<id>}）。
     *
     * <p>开关外观由 {@link DnModularTheme#toggleBackground(boolean)} /
     * {@link DnModularTheme#toggleHoverBackground(boolean)} 提供——{@code ToggleButton} 的 state 背景
     * 优先级高于主题背景，必须显式传，否则会退回库自带的原版勾选框贴图（与仓库配色不搭）。</p>
     */
    private static Flow featureRow(WorldFeature feature) {
        return Flow.row()
                .coverChildrenHeight()
                .childPadding(4)
                .child(new ToggleButton()
                        .size(TOGGLE_SIZE)
                        .background(true, DnModularTheme.toggleBackground(true))
                        .background(false, DnModularTheme.toggleBackground(false))
                        .hoverBackground(true, DnModularTheme.toggleHoverBackground(true))
                        .hoverBackground(false, DnModularTheme.toggleHoverBackground(false))
                        .value(new BoolValue.Dynamic(
                                () -> ClientWorldRuleState.isEnabled(feature),
                                value -> setFeature(feature, value))))
                .child(new TextWidget<>(Component.translatable("gui.dn.tool.feature." + feature.id()))
                        .color(DnUiTheme.TEXT_PRIMARY));
    }

    /**
     * 改一条开关：先本地翻转位图（界面立刻响应），再回写服务端。
     *
     * <p>服务端收到 {@link C2SSetWorldRulePacket} 后会走
     * {@code setDimension → save → invalidate → sendToAll}，随后的 S2C 同步包会把权威位图推回来，
     * 覆盖这里的乐观值。若玩家没有权限（非 OP2），服务端直接丢弃，下一次同步会把界面纠正回去。</p>
     */
    private static void setFeature(WorldFeature feature, boolean enabled) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        String dimensionId = minecraft.level.dimension().location().toString();
        long bit = 1L << feature.ordinal();
        long mask = ClientWorldRuleState.mask();
        ClientWorldRuleState.set(enabled ? (mask | bit) : (mask & ~bit));
        PacketHandler.sendToServer(new C2SSetWorldRulePacket(dimensionId, feature.id(), enabled));
    }

    /** 当前维度 id（拿不到世界时回退成占位符，界面仍可打开）。 */
    private static String currentDimensionId() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return "?";
        }
        return minecraft.level.dimension().location().toString();
    }
}
