package com.deltanexus.system.client.gui;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.match.ClientMatchState;
import com.deltanexus.system.match.core.MatchPhase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Locale;

/**
 * 战局内 HUD（0.6.0Beta W2-D 模块一·二）：屏幕右上角的半透明小面板。
 *
 * <p>只在「自己确实在战局里」且阶段为 {@link MatchPhase#PREPARING} / {@link MatchPhase#RUNNING}
 * 时画，显示剩余时间 / 阶段 / 队伍 / 准入价值（加入成功回执里带着服务端算好的携带价值与区间）。
 * 数据全部只读 {@link ClientMatchState}，HUD 自己不做任何网络请求、也不缓存副本。</p>
 *
 * <p><b>注册方式</b>：用 {@code @Mod.EventBusSubscriber(..., bus = Bus.MOD)} 自注册到
 * {@link RegisterGuiOverlaysEvent}（项目已有的自注册先例是 {@code ClientSetup} 的键位注册），
 * 因此不需要改动共享文件 {@code ClientEvents}。overlay id 用 {@code match_hud}，命名空间由
 * Forge 按当前 modid 补全。</p>
 *
 * <p><b>风格</b>：面板沿用 {@link DnUiTheme}（{@code drawPanelShell} + 标题条 + 硬投影文字），
 * 与大厅界面同一套颜色，本类<b>不自带任何颜色字面量</b>。</p>
 *
 * <p><b>已知缺口</b>：W2-B 的无敌剩余秒数（{@code invulnerable_seconds}）目前没有对应的下发字段，
 * 所以 {@link #KEY_INVULN} 只作为预留键存在，暂不画那一行；等协议补字段后在这里加一行即可。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class MatchHudOverlay {

    /** overlay 注册 id（Forge 会拼成 {@code deltanexus:match_hud}）。 */
    private static final String OVERLAY_ID = "match_hud";

    // ---------------- 版面常量（右上角，固定宽、高度随行数） ----------------
    private static final int PANEL_W = 126;
    private static final int HEADER_H = 14;
    private static final int LINE_H = 10;
    private static final int PAD = 5;
    private static final int BOTTOM_PAD = 2;
    private static final int MARGIN = 6;
    /** 剩余时间进入警告色的阈值（秒）。 */
    private static final int WARN_SECONDS = 10;

    // ---------------- 文案键（中英都要在 lang 里补，本类不改 lang） ----------------
    private static final String KEY_TITLE = "gui.dn.match.hud.title";
    private static final String KEY_TIME = "gui.dn.match.hud.time";
    private static final String KEY_PHASE = "gui.dn.match.hud.phase";
    private static final String KEY_TEAM = "gui.dn.match.hud.team";
    private static final String KEY_NO_TEAM = "gui.dn.match.hud.no_team";
    private static final String KEY_VALUE = "gui.dn.match.hud.value";
    /** 预留：无敌剩余秒数（协议暂无字段，见类注释）。 */
    private static final String KEY_INVULN = "gui.dn.match.hud.invuln";

    private MatchHudOverlay() {
    }

    /** 自注册：MOD 事件总线、仅逻辑客户端；overlay 画在全部原版 HUD 之上。 */
    @SubscribeEvent
    public static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        // IGuiOverlay 是函数式接口 (ForgeGui, GuiGraphics, partialTick, screenWidth, screenHeight)，
        // 这里不需要 ForgeGui，lambda 形参照样要占位。
        event.registerAboveAll(OVERLAY_ID, (gui, graphics, partialTick, screenWidth, screenHeight) ->
                render(graphics, screenWidth));
    }

    private static void render(GuiGraphics gg, int screenWidth) {
        // W7 模块二：统一 HUD 接管战局信息时让位，避免重复绘制（关掉 hud.json 的 unified 即回退）。
        if (com.deltanexus.system.client.hud.DnHudOverlay.claims(
                com.deltanexus.system.client.hud.HudElement.RAID_INFO)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || !ClientMatchState.hasSelf()) {
            return;
        }
        MatchPhase phase = MatchPhase.byOrdinal(ClientMatchState.selfPhaseOrdinal());
        if (phase != MatchPhase.PREPARING && phase != MatchPhase.RUNNING) {
            return;
        }

        int seconds = ClientMatchState.selfSecondsLeftLive();
        ClientMatchState.JoinResult join = ClientMatchState.joinResult();
        boolean showValue = join != null && join.success()
                && ClientMatchState.selfMatchId().equals(join.matchId());

        int lines = showValue ? 4 : 3;
        int panelH = HEADER_H + LINE_H * lines + BOTTOM_PAD + 3;
        // 30 期：窄窗口夹回屏幕内（原来 x 可能为负，面板画到屏幕外）。
        int x = Math.max(0, screenWidth - PANEL_W - MARGIN);
        int y = MARGIN;

        DnUiTheme.drawPanelShell(gg, x, y, PANEL_W, panelH);
        // 标题条 + 与正文的分隔暗线（与大厅界面同一套画法）。
        gg.fill(x + 1, y + 1, x + PANEL_W - 1, y + HEADER_H, DnUiTheme.HEADER_BACKGROUND);
        gg.fill(x + 1, y + HEADER_H, x + PANEL_W - 1, y + HEADER_H + 1, DnUiTheme.EDGE_DARK);

        String title = cached(KEY_TITLE, () -> Component.translatable(KEY_TITLE).getString());
        DnUiTheme.drawStringWithShadow(gg, mc.font,
                DnUiTheme.truncatePx(mc.font, title, PANEL_W - PAD * 2),
                x + PAD, y + 3, DnUiTheme.TEXT_PRIMARY);

        int textX = x + PAD;
        int maxPx = PANEL_W - PAD * 2;
        int rowY = y + HEADER_H + 3;

        int timeColor = seconds > 0 && seconds <= WARN_SECONDS
                ? DnUiTheme.TEXT_WARNING : DnUiTheme.TEXT_PRIMARY;
        rowY = drawLine(gg, mc, Component.translatable(KEY_TIME, countdown(seconds)),
                textX, rowY, maxPx, timeColor);

        rowY = drawLine(gg, mc,
                Component.translatable(KEY_PHASE, MatchLobbyScreen.phaseLabel(phase)),
                textX, rowY, maxPx, DnUiTheme.TEXT_PRIMARY);

        String teamId = ClientMatchState.selfTeamId();
        Component teamArg = teamId.isEmpty()
                ? Component.translatable(KEY_NO_TEAM) : Component.literal(teamId);
        rowY = drawLine(gg, mc, Component.translatable(KEY_TEAM, teamArg),
                textX, rowY, maxPx, DnUiTheme.TEXT_PRIMARY);

        if (showValue) {
            drawLine(gg, mc, Component.translatable(KEY_VALUE,
                            MatchLobbyScreen.valueText(join.carriedValue()),
                            MatchLobbyScreen.valueText(join.maxValue())),
                    textX, rowY, maxPx, DnUiTheme.TEXT_PRIMARY);
        }
    }

    // 30 期：每帧重复的翻译 / 格式化结果按 key 缓存一两项即可（HUD 只有这几行字）。
    private static String cachedTitleKey;
    private static String cachedTitleValue;
    private static String cachedTimeKey;
    private static String cachedTimeValue;

    private static String cached(String key, java.util.function.Supplier<String> supplier) {
        if ("time_none".equals(key) || key.startsWith("time:")) {
            if (key.equals(cachedTimeKey) && cachedTimeValue != null) {
                return cachedTimeValue;
            }
            cachedTimeKey = key;
            cachedTimeValue = supplier.get();
            return cachedTimeValue;
        }
        if (key.equals(cachedTitleKey) && cachedTitleValue != null) {
            return cachedTitleValue;
        }
        cachedTitleKey = key;
        cachedTitleValue = supplier.get();
        return cachedTitleValue;
    }

    /** 画一行正文，返回下一行的 y（文字统一截断到面板内宽，硬投影走 DnUiTheme）。 */
    private static int drawLine(GuiGraphics gg, Minecraft mc, Component text,
                                int x, int y, int maxPx, int color) {
        String label = DnUiTheme.truncatePx(mc.font, text.getString(), maxPx);
        DnUiTheme.drawStringWithShadow(gg, mc.font, label, x, y, color);
        return y + LINE_H;
    }

    /** 倒计时文本：{@code 1:23}；没有倒计时时用翻译键占位（与大厅界面一致）。 */
    private static String countdown(int secondsLeft) {
        if (secondsLeft <= 0) {
            return cached("time_none", () -> Component.translatable("gui.dn.match.time_none").getString());
        }
        // 30 期：同一秒内每帧格式化的结果一样，按秒缓存，避免每帧 String.format。
        return cached("time:" + secondsLeft,
                () -> String.format(Locale.ROOT, "%d:%02d", secondsLeft / 60, secondsLeft % 60));
    }
}
