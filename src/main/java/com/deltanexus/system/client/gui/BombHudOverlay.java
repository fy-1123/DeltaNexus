package com.deltanexus.system.client.gui;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.bomb.ClientBombState;
import com.deltanexus.system.client.match.ClientMatchState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Locale;

/**
 * 爆破对局 HUD（0.6.0Beta / 模块四 · W4-D 客户端）。
 *
 * <p>在屏幕<b>顶部居中的剩余横向空位</b>渲染一块紧凑面板，展示回合号、攻/守比分、阶段
 * （准备 / 进行 / 已下包 C4 倒计时 / 回合结束 / 对局结束）、剩余秒数、战局金钱、双方存活数，
 * 以及最近一条客户端操作提示（购买/下包/拆包的请求或失败原因，数秒后自动消失）。</p>
 *
 * <p><b>版面避让</b>：{@link MatchHudOverlay} 固定占屏幕右上角（宽 126），
 * {@link ExtractHudOverlay} 紧贴其下沿。本面板据此把可用宽度限制为
 * {@code screenWidth - MatchHud 宽 - 两侧边距}，并在该区间内水平居中，因此窄屏下也不会与右侧
 * 两块 HUD 重叠；爆破与摸金是互斥对局类型，撤离面板不会同时出现。</p>
 *
 * <p>数据全部只读 {@link ClientBombState}（由服务端 {@code S2CBombStatePacket} 填充），本类不做
 * 任何网络请求、也不引用服务端类；显示条件是「自己在战局中」且「已收到爆破状态」。</p>
 *
 * <p>本类通过 {@code RegisterGuiOverlaysEvent} 在 mod 事件总线上自注册，无需在
 * {@code ClientEvents} 中额外接线。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class BombHudOverlay {

    /** 注册到 Forge 的覆盖层 id（全局唯一，重复注册会抛 IllegalArgumentException）。 */
    private static final String OVERLAY_ID = "bomb_hud";

    private static final int PANEL_W = 210;
    /** 窄屏时允许压缩到的最小宽度（低于这个值就没法读了，宁可截断）。 */
    private static final int MIN_PANEL_W = 120;
    private static final int HEADER_H = 14;
    private static final int LINE_H = 10;
    private static final int PAD = 5;
    private static final int BOTTOM_PAD = 2;
    private static final int MARGIN = 6;
    /** 剩余秒数进入警告色的阈值（秒）。 */
    private static final int WARN_SECONDS = 10;
    /** 命令行操作提示的展示时长（毫秒）。 */
    private static final long ACTION_SHOW_MS = 5000L;

    // MatchHudOverlay 的版面常量镜像（对方为私有常量）：右上角面板宽 126 + 右边距 6，
    // 本面板据此计算可用横向空间，避免在窄屏上与战局面板重叠。
    private static final int MATCH_HUD_W = 126;

    // ---------------- 文案键（中英都要在 lang 里补，本类不改 lang） ----------------
    private static final String KEY_TITLE = "gui.dn.bomb.hud.title";
    private static final String KEY_ROUND = "gui.dn.bomb.hud.round";
    private static final String KEY_SCORE = "gui.dn.bomb.hud.score";
    private static final String KEY_SECONDS = "gui.dn.bomb.hud.seconds";
    private static final String KEY_MONEY = "gui.dn.bomb.hud.money";
    private static final String KEY_ALIVE = "gui.dn.bomb.hud.alive";
    private static final String KEY_PHASE_WAITING = "gui.dn.bomb.hud.phase.waiting";
    private static final String KEY_PHASE_PREP = "gui.dn.bomb.hud.phase.prep";
    private static final String KEY_PHASE_ROUND = "gui.dn.bomb.hud.phase.round";
    private static final String KEY_PHASE_PLANTED = "gui.dn.bomb.hud.phase.planted";
    private static final String KEY_PHASE_ROUND_END = "gui.dn.bomb.hud.phase.round_end";
    private static final String KEY_PHASE_MATCH_END = "gui.dn.bomb.hud.phase.match_end";
    private static final String KEY_PHASE_UNKNOWN = "gui.dn.bomb.hud.phase.unknown";

    private BombHudOverlay() {
    }

    /** 自注册：MOD 事件总线、仅逻辑客户端；overlay 画在全部原版 HUD 之上。 */
    @SubscribeEvent
    public static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        // IGuiOverlay 是函数式接口 (ForgeGui, GuiGraphics, partialTick, screenWidth, screenHeight)，
        // 这里不需要 ForgeGui，lambda 形参照样占位。
        event.registerAboveAll(OVERLAY_ID, (gui, graphics, partialTick, screenWidth, screenHeight) ->
                render(graphics, screenWidth));
    }

    private static void render(GuiGraphics gg, int screenWidth) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        if (!ClientMatchState.hasSelf() || !ClientBombState.hasState()) {
            return;
        }
        ClientBombState.State state = ClientBombState.state();
        if (state == null) {
            return;
        }

        boolean hasAction = hasActionLine();
        int lines = hasAction ? 4 : 3;
        int panelH = HEADER_H + LINE_H * lines + BOTTOM_PAD + 3;

        // 可用横向区间 = 左边距 ~ 右上角战局面板左沿，面板在其中居中；窄屏自动压缩宽度。
        int available = screenWidth - MATCH_HUD_W - MARGIN * 2;
        int panelW = Math.max(MIN_PANEL_W, Math.min(PANEL_W, available));
        int x = MARGIN + Math.max(0, (available - panelW) / 2);
        int y = MARGIN;

        DnUiTheme.drawPanelShell(gg, x, y, panelW, panelH);
        // 标题条 + 与正文的分隔暗线（与 MatchHudOverlay / 大厅同一套画法）。
        gg.fill(x + 1, y + 1, x + panelW - 1, y + HEADER_H, DnUiTheme.HEADER_BACKGROUND);
        gg.fill(x + 1, y + HEADER_H, x + panelW - 1, y + HEADER_H + 1, DnUiTheme.EDGE_DARK);

        String title = Component.translatable(KEY_TITLE).getString();
        DnUiTheme.drawStringWithShadow(gg, mc.font,
                DnUiTheme.truncatePx(mc.font, title, panelW - PAD * 2),
                x + PAD, y + 3, DnUiTheme.TEXT_PRIMARY);

        int textX = x + PAD;
        int maxPx = panelW - PAD * 2;
        int rowY = y + HEADER_H + 3;

        // 第 1 行：回合号 + 攻/守比分
        drawRow(gg, mc, textX, rowY, maxPx, DnUiTheme.TEXT_PRIMARY,
                Component.translatable(KEY_ROUND, state.round()),
                Component.translatable(KEY_SCORE, state.attackerScore(), state.defenderScore()));
        rowY += LINE_H;

        // 第 2 行：阶段 + 剩余秒数（已下包时显示 C4 倒计时，进入警告色）
        int seconds = state.planted() ? state.fuseSecondsLeft() : state.secondsLeft();
        int secondsColor = seconds > 0 && seconds <= WARN_SECONDS
                ? DnUiTheme.TEXT_WARNING : DnUiTheme.TEXT_PRIMARY;
        drawRow(gg, mc, textX, rowY, maxPx, secondsColor,
                phaseLabel(state.phase()),
                Component.translatable(KEY_SECONDS, countdownText(seconds)));
        rowY += LINE_H;

        // 第 3 行：金钱 + 双方存活
        drawRow(gg, mc, textX, rowY, maxPx, DnUiTheme.TEXT_PRIMARY,
                Component.translatable(KEY_MONEY, formatValue(state.money())),
                Component.translatable(KEY_ALIVE, state.attackersAlive(), state.defendersAlive()));
        rowY += LINE_H;

        // 第 4 行（可选）：最近一条操作提示
        if (hasAction) {
            String action = ClientBombState.lastAction();
            String label = DnUiTheme.truncatePx(mc.font, action, maxPx);
            DnUiTheme.drawStringWithShadow(gg, mc.font, label, textX, rowY, DnUiTheme.TEXT_WARNING);
        }
    }

    /** 画一行由多个 {@link Component} 拼成的正文，返回是否画了内容（文字统一截断到面板内宽）。 */
    private static void drawRow(GuiGraphics gg, Minecraft mc, int x, int y, int maxPx, int color,
                                Component... parts) {
        StringBuilder builder = new StringBuilder();
        for (Component part : parts) {
            if (part == null) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append("  ");
            }
            builder.append(part.getString());
        }
        String label = DnUiTheme.truncatePx(mc.font, builder.toString(), maxPx);
        DnUiTheme.drawStringWithShadow(gg, mc.font, label, x, y, color);
    }

    /**
     * 阶段序数 → 文案。客户端不 import 服务端枚举，序数与 {@code BombRoundPhase} 对齐
     * （客户端常量见 {@link ClientBombState#PHASE_WAITING} 等）。
     */
    public static Component phaseLabel(int phase) {
        return switch (phase) {
            case ClientBombState.PHASE_WAITING -> Component.translatable(KEY_PHASE_WAITING);
            case ClientBombState.PHASE_PREP -> Component.translatable(KEY_PHASE_PREP);
            case ClientBombState.PHASE_ROUND -> Component.translatable(KEY_PHASE_ROUND);
            case ClientBombState.PHASE_BOMB_PLANTED -> Component.translatable(KEY_PHASE_PLANTED);
            case ClientBombState.PHASE_ROUND_END -> Component.translatable(KEY_PHASE_ROUND_END);
            case ClientBombState.PHASE_MATCH_END -> Component.translatable(KEY_PHASE_MATCH_END);
            default -> Component.translatable(KEY_PHASE_UNKNOWN);
        };
    }

    /** 倒计时文本：{@code 1:23}；没有倒计时时复用大厅的 {@code --} 占位键。 */
    public static String countdownText(int secondsLeft) {
        if (secondsLeft <= 0) {
            return Component.translatable("gui.dn.match.time_none").getString();
        }
        return String.format(Locale.ROOT, "%d:%02d", secondsLeft / 60, secondsLeft % 60);
    }

    /** 战局金钱统一用千分位格式，与大厅/结算的「12,400」风格一致。 */
    private static String formatValue(long value) {
        return String.format(Locale.ROOT, "%,d", Math.max(0L, value));
    }

    /**
     * 是否有待展示的操作提示，并维护展示窗口：超时后调用
     * {@link ClientBombState#clearLastAction()} 清掉缓存，避免提示一直挂在 HUD 上。
     */
    private static boolean hasActionLine() {
        if (!ClientBombState.hasLastAction()) {
            return false;
        }
        if (System.currentTimeMillis() - ClientBombState.lastActionAt() > ACTION_SHOW_MS) {
            ClientBombState.clearLastAction();
            return false;
        }
        return true;
    }
}
