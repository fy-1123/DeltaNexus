package com.deltanexus.system.client.hud;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.gui.DnUiTheme;
import com.deltanexus.system.client.gui.MatchLobbyScreen;
import com.deltanexus.system.client.match.ClientMatchState;
import com.deltanexus.system.match.core.MatchLobbyEntry;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.core.MatchType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * W7 模块二：统一 HUD（战局信息面板）。
 *
 * <p>0.6.0Beta 之前战局/撤离点/子弹三块信息由三个独立 overlay 分别绘制，各自推算位置、
 * 各自决定显示条件。0.6.0Beta（W7）起合并为一块面板，按配置开关与锚点绘制。</p>
 *
 * <p><b>W15 拆分（D2/D3）</b>：本面板只保留 {@link HudElement#RAID_INFO} 一项——战局展示名
 * （配置 {@code display_name}，找不到回退 id）、阶段、剩余时间、队伍；世界状态（维度/昼夜/天气）
 * 整块移除，撤离点改由 {@code ExtractHudOverlay} 在屏幕右侧画纯文字列表、子弹等级改由
 * {@code BulletLevelHudOverlay} 在屏幕左中画数字小框（两者由各自的 {@link HudElement} 开关控制）。</p>
 *
 * <p><b>显示条件</b>：本地玩家确实在战局中（{@link ClientMatchState#hasSelf()}）且阶段为
 * {@link MatchPhase#RUNNING}。</p>
 *
 * <p>旧 overlay 通过 {@link #claims(HudElement)} 判断是否让位：统一 HUD 启用且该元素开启时，
 * {@code MatchHudOverlay} 直接早退，因此不会重复显示战局头；把 {@code unified} 关掉即可回退到
 * 0.6 的独立战局 HUD。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class DnHudOverlay {

    /** 注册到 Forge 的覆盖层 id。 */
    private static final String OVERLAY_ID = "dn_hud";

    private static final int LINE_H = 10;
    private static final int PAD_X = 5;
    private static final int PAD_Y = 4;
    private static final int MARGIN = 6;
    /** 头部（战局行）与正文之间的分隔高度。 */
    private static final int HEADER_GAP = 2;

    private static final String KEY_HEADER = "gui.dn.hud.header";
    /** 未分队时队伍槽位的占位文案（W14 体验统一：不再只画一个「-」）。 */
    private static final String KEY_TEAM_NONE = "gui.dn.hud.team_none";

    private DnHudOverlay() {
    }

    /**
     * 在 mod 事件总线上注册覆盖层；id 与旧 overlay 都不同，可共存（旧的在
     * {@link #claims(HudElement)} 为真时自行早退）。
     */
    @SubscribeEvent
    public static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll(OVERLAY_ID, (gui, graphics, partialTick, screenWidth, screenHeight) ->
                render(graphics, screenWidth, screenHeight));
    }

    /**
     * 旧 overlay 是否应让位给统一 HUD。
     *
     * @param element 该旧 overlay 负责的元素
     * @return {@code true} 表示统一 HUD 已启用并开启该元素，旧 overlay 必须早退
     */
    public static boolean claims(HudElement element) {
        DnHudConfig config = DnHudConfig.get();
        return config.unified() && config.enabled(element);
    }

    /** 一行文本及其颜色。 */
    private record Line(Component text, int color) {
    }

    private static void render(GuiGraphics graphics, int screenWidth, int screenHeight) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui) {
            return;
        }
        DnHudConfig config = DnHudConfig.get();
        if (!config.unified()) {
            return;
        }
        boolean raidActive = ClientMatchState.hasSelf()
                && ClientMatchState.selfPhaseOrdinal() == MatchPhase.RUNNING.ordinal();
        List<Line> lines = buildLines(config, raidActive);
        if (lines.isEmpty()) {
            return;
        }
        int panelWidth = config.panelWidth();
        int panelHeight = PAD_Y + lines.size() * LINE_H + 3;
        int[] pos = anchorPosition(config, screenWidth, screenHeight, panelWidth, panelHeight);
        int x = pos[0];
        int y = pos[1];
        DnUiTheme.drawPanelShell(graphics, x, y, panelWidth, panelHeight);
        int textY = y + PAD_Y;
        boolean headerDrawn = false;
        for (Line line : lines) {
            String text = DnUiTheme.truncatePx(minecraft.font, line.text().getString(), panelWidth - 2 * PAD_X);
            DnUiTheme.drawStringWithShadow(graphics, minecraft.font, text, x + PAD_X, textY, line.color());
            textY += LINE_H;
            if (!headerDrawn) {
                // 头部下方一条细分隔线，视觉上把战局信息与正文分开。
                graphics.fill(x + PAD_X, textY - 1, x + panelWidth - PAD_X, textY,
                        DnUiTheme.EDGE_DARK);
                textY += HEADER_GAP;
                headerDrawn = true;
            }
        }
    }

    /** 按锚点 + 偏移计算面板左上角，并夹在屏幕内。 */
    private static int[] anchorPosition(DnHudConfig config, int screenWidth, int screenHeight,
                                        int panelWidth, int panelHeight) {
        int left = MARGIN + config.offsetX();
        int right = screenWidth - panelWidth - MARGIN + config.offsetX();
        int top = MARGIN + config.offsetY();
        int bottom = screenHeight - panelHeight - MARGIN + config.offsetY();
        int x = switch (config.anchor()) {
            case TOP_LEFT, BOTTOM_LEFT -> left;
            case TOP_RIGHT, BOTTOM_RIGHT -> right;
        };
        int y = switch (config.anchor()) {
            case TOP_LEFT, TOP_RIGHT -> top;
            case BOTTOM_LEFT, BOTTOM_RIGHT -> bottom;
        };
        x = clamp(x, MARGIN, Math.max(MARGIN, screenWidth - panelWidth - MARGIN));
        y = clamp(y, MARGIN, Math.max(MARGIN, screenHeight - panelHeight - MARGIN));
        return new int[]{x, y};
    }

    private static List<Line> buildLines(DnHudConfig config, boolean raidActive) {
        List<Line> lines = new ArrayList<>(1);
        if (raidActive && config.enabled(HudElement.RAID_INFO)) {
            lines.add(new Line(headerLine(), DnUiTheme.SECTION_TEXT));
        }
        return lines;
    }

    private static Component headerLine() {
        int seconds = ClientMatchState.selfSecondsLeftLive();
        String team = ClientMatchState.selfTeamId();
        return Component.translatable(KEY_HEADER,
                selfMatchDisplayName(),
                MatchLobbyScreen.phaseLabel(ClientMatchState.selfPhaseOrdinal()),
                seconds >= 0 ? formatClock(seconds) : "--:--",
                team == null || team.isEmpty() ? Component.translatable(KEY_TEAM_NONE) : team);
    }

    /**
     * 自己所在战局的展示名（W14 体验统一）：优先用大厅列表里同一 id 的
     * {@link MatchLobbyEntry#displayName()}（配置 {@code display_name} 字面量），
     * 列表还没下发 / 找不到该条目时回退成内部 id，保证任何情况下都有可读文本。
     */
    private static String selfMatchDisplayName() {
        String id = ClientMatchState.selfMatchId();
        if (id.isEmpty()) {
            return id;
        }
        for (MatchType type : MatchType.values()) {
            for (MatchLobbyEntry entry : ClientMatchState.entries(type)) {
                if (entry != null && id.equals(entry.id())) {
                    String name = entry.displayName();
                    if (name != null && !name.isBlank()) {
                        return name;
                    }
                }
            }
        }
        return id;
    }

    /** 秒 → {@code mm:ss}（超过 1 小时按 60 分钟进位，HUD 空间有限）。 */
    private static String formatClock(int totalSeconds) {
        int seconds = Math.max(0, totalSeconds);
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private static int clamp(int value, int min, int max) {
        if (value < min) {
            return min;
        }
        return Math.min(value, max);
    }
}
