package com.deltanexus.system.client.gui;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.extract.ClientExtractState;
import com.deltanexus.system.client.hud.DnHudConfig;
import com.deltanexus.system.client.hud.HudElement;
import com.deltanexus.system.client.match.ClientMatchState;
import com.deltanexus.system.extract.ExtractNames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 撤离点 HUD（0.6.0Beta / W15 D1：右侧纯文字列表）。
 *
 * <p>W15 起不再塞进右上角的统一 HUD，而是在<b>屏幕右侧、竖直居中</b>独立画一块纯文字面板
 * （形态参考 {@code mtkv_evachud} 的文字布局与配色观感，未拷贝其字体/贴图资源）：第一行标题
 * 「撤离点」（页数 &gt; 1 时附 {@code 当前/总数}），下面每行一个撤离点——点位名（服务端下发的
 * 字面量）、状态（等待 / 撤离中 N 秒 / 已完成）右对齐。无图标、无天气、无维度。</p>
 *
 * <p>数据全部来自 {@link ClientExtractState}（服务端状态包写入，本类只读），点位来源与排序
 * 只有这一套：按 {@code pointId} 升序，再按 {@link DnHudConfig#extractPageSize()} /
 * {@link DnHudConfig#extractPageIntervalSeconds()} 自动分页，避免点位多时撑出屏幕。</p>
 *
 * <p>显示条件：{@link HudElement#EXTRACT_POINTS} 开关打开、本地玩家处于战局中
 * （{@link ClientMatchState#hasSelf()}）、且存在可见撤离点或 8 秒内的结算结果；否则整块不画。</p>
 *
 * <p>本类通过 {@code RegisterGuiOverlaysEvent} 在 mod 事件总线上自注册，无需在
 * {@code ClientEvents} 中额外接线（保留注册也保证旧存档/配置不会因缺少 overlay 而异常）。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ExtractHudOverlay {

    /** 注册到 Forge 的覆盖层 id（全局唯一，重复注册会抛 IllegalArgumentException）。 */
    private static final String OVERLAY_ID = "extract_hud";

    private static final int LINE_H = 10;
    private static final int PAD = 5;
    private static final int MARGIN = 6;
    /** {@link DnUiTheme#drawPanel} 的标题条底边：正文从 {@code y + 28} 起画。 */
    private static final int HEADER_H = 28;
    /** 面板宽度范围（点位名过长时按剩余宽度截断）。 */
    private static final int MIN_W = 150;
    private static final int MAX_W = 260;
    /** 结算结果行的展示时长（毫秒）。 */
    private static final long RESULT_SHOW_MS = 8000L;

    private static final String KEY_TITLE = "gui.dn.extract.title";
    private static final String KEY_WAITING = "gui.dn.extract.waiting";
    private static final String KEY_COUNTING = "gui.dn.extract.counting";
    private static final String KEY_DONE = "gui.dn.extract.done";
    private static final String KEY_RESULT_EXTRACT = "gui.dn.extract.result.extract";
    private static final String KEY_RESULT_DEATH = "gui.dn.extract.result.death";
    private static final String KEY_RESULT_TIMEOUT = "gui.dn.extract.result.timeout";
    private static final String KEY_RESULT_END = "gui.dn.extract.result.end";

    /** 已展示过的最近一次结算结果；只在客户端渲染线程访问。 */
    private static ClientExtractState.Result shownResult;
    /** 最近一次结算结果开始展示的时间戳（毫秒）。 */
    private static long shownResultAt;

    private ExtractHudOverlay() {
    }

    @SubscribeEvent
    public static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll(OVERLAY_ID, (gui, graphics, partialTick, screenWidth, screenHeight) ->
                render(graphics, screenWidth, screenHeight));
    }

    private static void render(GuiGraphics graphics, int screenWidth, int screenHeight) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui) {
            return;
        }
        // W15：本面板就是撤离点元素的唯一渲染者，开关直接读配置（不再让位给统一 HUD）。
        if (!DnHudConfig.get().enabled(HudElement.EXTRACT_POINTS)) {
            return;
        }
        // 先推进结算结果的过期逻辑（即使玩家已不在战局内，也要让缓存按时清掉）
        ClientExtractState.Result result = currentResult();
        if (!ClientMatchState.hasSelf()) {
            return;
        }

        List<ClientExtractState.Entry> states = new ArrayList<>(ClientExtractState.states());
        states.removeIf(entry -> entry == null || entry.pointId() == null);
        states.sort(Comparator.comparing(ClientExtractState.Entry::pointId));
        // W15 D1：没有可见撤离点时整块不显示（结算结果不单独占一块面板）。
        if (states.isEmpty()) {
            return;
        }

        int pageSize = DnHudConfig.get().extractPageSize();
        int pages = Math.max(1, (states.size() + pageSize - 1) / pageSize);
        long intervalMs = Math.max(1, DnHudConfig.get().extractPageIntervalSeconds()) * 1000L;
        int page = pages <= 1 ? 0 : (int) ((System.currentTimeMillis() / intervalMs) % pages);
        int from = Math.min(page * pageSize, Math.max(0, states.size()));
        int to = Math.min(from + pageSize, states.size());
        List<ClientExtractState.Entry> shown = states.subList(from, to);

        var font = minecraft.font;
        int statusWidth = 0;
        for (ClientExtractState.Entry entry : shown) {
            statusWidth = Math.max(statusWidth, font.width(statusText(entry).getString()));
        }
        int nameWidth = 0;
        for (ClientExtractState.Entry entry : shown) {
            nameWidth = Math.max(nameWidth, font.width(displayName(entry)));
        }
        int maxByScreen = Math.max(1, screenWidth - 2 * MARGIN);
        int panelWidth = clamp(2 * PAD + nameWidth + 8 + statusWidth,
                Math.min(MIN_W, maxByScreen), Math.min(MAX_W, maxByScreen));

        int rows = shown.size();
        int panelHeight = HEADER_H + rows * LINE_H + (result != null ? LINE_H : 0) + PAD;
        int x = Math.max(MARGIN, screenWidth - panelWidth - MARGIN);
        int y = clamp((screenHeight - panelHeight) / 2, MARGIN,
                Math.max(MARGIN, screenHeight - panelHeight - MARGIN));

        Component title = Component.literal(Component.translatable(KEY_TITLE).getString()
                + (pages > 1 ? "  " + (page + 1) + "/" + pages : ""));
        DnUiTheme.drawPanel(graphics, font, x, y, panelWidth, panelHeight, title);

        int textY = y + HEADER_H;
        for (ClientExtractState.Entry entry : shown) {
            String status = DnUiTheme.truncatePx(font, statusText(entry).getString(),
                    Math.max(1, panelWidth - 2 * PAD));
            String name = DnUiTheme.truncatePx(font, displayName(entry),
                    Math.max(1, panelWidth - 2 * PAD - font.width(status) - 6));
            DnUiTheme.drawStringWithShadow(graphics, font, name, x + PAD, textY, DnUiTheme.TEXT_PRIMARY);
            DnUiTheme.drawStringWithShadow(graphics, font, status,
                    x + panelWidth - PAD - font.width(status), textY, statusColor(entry));
            textY += LINE_H;
        }
        if (result != null) {
            String text = DnUiTheme.truncatePx(font, resultText(result).getString(), panelWidth - 2 * PAD);
            DnUiTheme.drawStringWithShadow(graphics, font, text, x + PAD, textY, resultColor(result));
        }
    }

    /**
     * 点位显示名：{@code displayNameKey} 现约定为配置里的字面量 {@code display_name}；
     * 旧翻译键（{@code match.extract.*} / {@code *.name}）与缺失值统一由
     * {@link ExtractNames#resolve} 回退成 pointId，与大厅/服务端消息保持同一套解析。
     */
    private static String displayName(ClientExtractState.Entry entry) {
        return ExtractNames.resolve(entry.displayNameKey(), entry.pointId());
    }

    private static Component statusText(ClientExtractState.Entry entry) {
        return switch (entry.phaseOrdinal()) {
            case ClientExtractState.PHASE_COUNTING ->
                    Component.translatable(KEY_COUNTING, Math.max(0, entry.secondsRemaining()));
            case ClientExtractState.PHASE_DONE -> Component.translatable(KEY_DONE);
            default -> Component.translatable(KEY_WAITING);
        };
    }

    /** 状态色：撤离中高亮、已完成压暗、等待中性（与 mtkv_evachud 的观感一致）。 */
    private static int statusColor(ClientExtractState.Entry entry) {
        return switch (entry.phaseOrdinal()) {
            case ClientExtractState.PHASE_COUNTING -> DnUiTheme.HOVER_BORDER;
            case ClientExtractState.PHASE_DONE -> DnUiTheme.TEXT_MUTED;
            default -> DnUiTheme.TEXT_PRIMARY;
        };
    }

    /** 把结算结果映射成一行（成功撤离显示战利品价值，其余按原因显示提示色）。 */
    private static Component resultText(ClientExtractState.Result result) {
        String reason = result.reason() == null ? "" : result.reason().toLowerCase(Locale.ROOT);
        if (reason.contains("extract")) {
            return Component.translatable(KEY_RESULT_EXTRACT, formatValue(result.lootValue()));
        }
        if (reason.contains("death") || reason.contains("kill")) {
            return Component.translatable(KEY_RESULT_DEATH);
        }
        if (reason.contains("timeout")) {
            return Component.translatable(KEY_RESULT_TIMEOUT);
        }
        return Component.translatable(KEY_RESULT_END);
    }

    private static int resultColor(ClientExtractState.Result result) {
        String reason = result.reason() == null ? "" : result.reason().toLowerCase(Locale.ROOT);
        if (reason.contains("extract")) {
            return DnUiTheme.HOVER_BORDER;
        }
        if (reason.contains("death") || reason.contains("kill") || reason.contains("timeout")) {
            return DnUiTheme.TEXT_WARNING;
        }
        return DnUiTheme.TEXT_MUTED;
    }

    /**
     * 取当前需要展示的结算结果，并维护 8 秒展示窗口。
     *
     * <p>结果对象来自服务端回执；本方法在窗口到期后调用 {@link ClientExtractState#clearResult()}
     * 清掉缓存，避免结果行一直挂在 HUD 上。</p>
     */
    private static ClientExtractState.Result currentResult() {
        ClientExtractState.Result result = ClientExtractState.result();
        if (result == null) {
            shownResult = null;
            return null;
        }
        long now = System.currentTimeMillis();
        if (result != shownResult) {
            shownResult = result;
            shownResultAt = now;
            return result;
        }
        if (now - shownResultAt >= RESULT_SHOW_MS) {
            ClientExtractState.clearResult();
            shownResult = null;
            return null;
        }
        return result;
    }

    /** 战利品价值统一用千分位格式，与大厅/方案中的「12,400」风格一致。 */
    private static String formatValue(long value) {
        return String.format(Locale.ROOT, "%,d", Math.max(0L, value));
    }

    private static int clamp(int value, int min, int max) {
        if (value < min) {
            return min;
        }
        return Math.min(value, max);
    }
}
