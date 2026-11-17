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
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 撤离点 HUD（0.6.0Beta / W15 D1 起；B8-4 增强方向与距离）。
 *
 * <p>W15 起不再塞进右上角的统一 HUD，而是在<b>屏幕右侧、竖直居中</b>独立画一块面板
 * （形态参考 {@code mtkv_evachud} 的文字布局与配色观感，未拷贝其字体/贴图资源）：
 * 第一行标题「撤离点」（页数 &gt; 1 时附 {@code 当前/总数}），下面每行一个撤离点——
 * <b>方向箭头</b> + 点位名 + <b>距离</b> + 状态（等待 / 撤离中 N 秒 / 已完成）右对齐。</p>
 *
 * <p><b>B8-4 增强（用户 m03784「HUD辅助/增强系统」）</b>：此前这块只显示「有个点叫 example」，
 * 玩家不知道该往哪走。现在服务端把撤离点范围的中心坐标与维度一起下发
 * （{@code S2CExtractionStatesPacket.Entry} 的 {@code centerX/Y/Z} + {@code dimension}），
 * HUD 就能算出：</p>
 * <ul>
 *   <li><b>方向箭头</b>：以玩家朝向为「上」把方位角转成 8 个方向字符（↑ ↗ → ↘ ↓ ↙ ← ↖），
 *       所以箭头读作「在我视野的右前方」而不是「东南西北」；</li>
 *   <li><b>距离</b>：水平距离（撤离点判定本身就是水平范围 + y 区间，垂直差无意义），
 *       {@code <1} 显示「就在这」，{@code >=1000} 折成「1.2k」省宽度；</li>
 *   <li><b>跨维度</b>：维度不符时不显示距离与箭头（显示「其他维度」），避免给一个永远走不到的指引。</li>
 * </ul>
 *
 * <p>数据全部来自 {@link ClientExtractState}（服务端状态包写入，本类只读），点位来源与排序
 * 只有这一套：按 {@code pointId} 升序，再按 {@link DnHudConfig#extractPageSize()} /
 * {@link DnHudConfig#extractPageIntervalSeconds()} 自动分页，避免点位多时撑出屏幕。</p>
 *
 * <p>显示条件：{@link HudElement#EXTRACT_POINTS} 开关打开、本地玩家处于战局中
 * （{@link ClientMatchState#hasSelf()}）、且存在可见撤离点；否则整块不画。</p>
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
    /** 箭头列宽（8 个方向字符里最宽的也就 6px，留 10 给间距）。 */
    private static final int ARROW_W = 10;
    /** 距离列宽上限（「1.2k」这种最多 4 个字符）。 */
    private static final int DIST_W = 34;

    private static final String KEY_TITLE = "gui.dn.extract.title";
    private static final String KEY_WAITING = "gui.dn.extract.waiting";
    private static final String KEY_COUNTING = "gui.dn.extract.counting";
    private static final String KEY_DONE = "gui.dn.extract.done";
    private static final String KEY_HERE = "gui.dn.extract.here";
    private static final String KEY_OTHER_DIM = "gui.dn.extract.other_dimension";
    private static final String KEY_RESULT_EXTRACT = "gui.dn.extract.result.extract";
    private static final String KEY_RESULT_DEATH = "gui.dn.extract.result.death";
    private static final String KEY_RESULT_TIMEOUT = "gui.dn.extract.result.timeout";
    private static final String KEY_RESULT_END = "gui.dn.extract.result.end";

    /**
     * 八方向箭头，索引 = {@code ((round(bearingRelativeToPlayer / 45) % 8) + 8) % 8}。
     *
     * <p>顺序按「以玩家朝向为上方」排：0 = 正前，1 = 右前，2 = 正右 …… 逆时针回绕。</p>
     */
    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

    /** 已展示过的最近一次结算结果；只在客户端渲染线程访问。 */
    private static ClientExtractState.Result shownResult;
    /** 最近一次结算结果开始展示的时间戳（毫秒）。 */
    private static long shownResultAt;

    /**
     * 上一帧画出来的可点击行（B11，用户 m08885 第 6 条「玩家可以点击右侧的撤离点来标记」）。
     *
     * <p>GUI 覆盖层不是 {@code Screen}，收不到 {@code mouseClicked}，所以渲染时把每行的
     * 屏幕矩形记下来，由 {@link ExtractHudClickHandler} 在鼠标按下时反查。只保存上一帧的
     * 结果：面板隐藏或换页时旧矩形立刻失效，不会点到已经不在屏幕上的行。</p>
     */
    private static final List<HitRow> LAST_ROWS = new ArrayList<>();

    /** 一行撤离点在屏幕上的矩形（左上角 + 宽高）与它对应的点位 id。 */
    record HitRow(int x, int y, int w, int h, String pointId) {
    }

    /**
     * 返回上一帧画出的行矩形快照（供点击处理使用）。
     *
     * @return 不可变副本；面板没画时为**空表**（不是 null，调用方不必判空）
     */
    static List<HitRow> lastRows() {
        return List.copyOf(LAST_ROWS);
    }

    private ExtractHudOverlay() {
    }

    @SubscribeEvent
    public static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll(OVERLAY_ID, (gui, graphics, partialTick, screenWidth, screenHeight) ->
                render(graphics, screenWidth, screenHeight));
    }

    private static void render(GuiGraphics graphics, int screenWidth, int screenHeight) {
        // B11：每帧重建可点击行快照。任何早退（面板隐藏 / 不在战局 / 没有点位）都会让它保持空表，
        // 这样点击处理永远不会命中一个已经不在屏幕上的旧矩形。
        LAST_ROWS.clear();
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
        Player player = minecraft.player;
        String dimensionId = player.level().dimension().location().toString();
        // B8-4：玩家朝向（yaw 度）。方位角也按同一约定算，两者相减得到「相对视野」的角度。
        float playerYaw = player.getYRot();
        // B8-4：两列都可单独关掉（HUD 编辑器里改），关掉后按 0 宽排版，不影响其余列。
        boolean showArrow = DnHudConfig.get().extractShowArrow();
        boolean showDistance = DnHudConfig.get().extractShowDistance();
        int arrowColumn = showArrow ? ARROW_W : 0;

        int statusWidth = 0;
        int distanceWidth = 0;
        for (ClientExtractState.Entry entry : shown) {
            statusWidth = Math.max(statusWidth, font.width(statusText(entry).getString()));
            if (showDistance) {
                distanceWidth = Math.max(distanceWidth, font.width(distanceText(entry, dimensionId, player)));
            }
        }
        int nameWidth = 0;
        for (ClientExtractState.Entry entry : shown) {
            nameWidth = Math.max(nameWidth, font.width(displayName(entry)));
        }
        distanceWidth = Math.min(distanceWidth, DIST_W);
        int maxByScreen = Math.max(1, screenWidth - 2 * MARGIN);
        int panelWidth = clamp(2 * PAD + arrowColumn + nameWidth + 8 + distanceWidth
                        + (showDistance ? 6 : 0) + statusWidth,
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
            // B11：把这一行登记成可点击区域（整行宽，高度取行高 LINE_H）。
            // 玩家点它就是「标记这个点」，再点一次取消——交互形态由用户 m09194 拍板
            // （在「按住释放鼠标点世界里的框」与「列表里点」之间选了后者）。
            LAST_ROWS.add(new HitRow(x + 2, textY - 1, panelWidth - 4, LINE_H + 2, entry.pointId()));
            // 1) 方向箭头（以玩家朝向为上方）
            if (showArrow) {
                String arrow = arrowFor(entry, dimensionId, player, playerYaw);
                if (!arrow.isEmpty()) {
                    DnUiTheme.drawStringWithShadow(graphics, font, arrow,
                            x + PAD, textY, statusColor(entry));
                }
            }
            // 2) 点位名（B11：被标记的那一个加 ★ 前缀并换成高亮色，和屏幕图标对应得上）
            String status = statusText(entry).getString();
            String distance = showDistance ? distanceText(entry, dimensionId, player) : "";
            int nameRoom = panelWidth - 2 * PAD - arrowColumn - 6 - font.width(status)
                    - font.width(distance) - (showDistance ? 10 : 6);
            boolean marked = ClientExtractState.isMarked(entry.pointId());
            String rawName = marked ? "★ " + displayName(entry) : displayName(entry);
            String name = DnUiTheme.truncatePx(font, rawName, Math.max(1, nameRoom));
            DnUiTheme.drawStringWithShadow(graphics, font, name,
                    x + PAD + arrowColumn, textY,
                    marked ? DnUiTheme.HOVER_BORDER : DnUiTheme.TEXT_PRIMARY);
            // 3) 距离（右对齐，紧贴状态左边）
            int statusX = x + panelWidth - PAD - font.width(status);
            if (!distance.isEmpty()) {
                DnUiTheme.drawStringWithShadow(graphics, font, distance,
                        statusX - 6 - font.width(distance), textY, DnUiTheme.TEXT_MUTED);
            }
            // 4) 状态
            DnUiTheme.drawStringWithShadow(graphics, font, status, statusX, textY, statusColor(entry));
            textY += LINE_H;
        }
        if (result != null) {
            String text = DnUiTheme.truncatePx(font, resultText(result).getString(), panelWidth - 2 * PAD);
            DnUiTheme.drawStringWithShadow(graphics, font, text, x + PAD, textY, resultColor(result));
        }
    }

    /**
     * 方向箭头：把「从玩家指向撤离点的方位角」减去「玩家朝向」，转成以视野为上的八方向。
     *
     * <p>Minecraft 的 yaw：0 = 朝 +Z（南），90 = 朝 -X（西），顺时针增大。
     * {@link ClientExtractState.Entry#bearingFrom} 用的是同一约定，所以直接相减即可。
     * 取模用 {@code ((a % 8) + 8) % 8}，避免 Java 负数取模。</p>
     *
     * @return 箭头字符；维度不符时返回空串（不指引一个走不到的方向）
     */
    private static String arrowFor(ClientExtractState.Entry entry, String dimensionId,
                                   Player player, float playerYaw) {
        double bearing = entry.bearingFrom(dimensionId, player.getX(), player.getZ());
        if (bearing == 0.0D && !dimensionId.equals(entry.dimension())) {
            return "";
        }
        double relative = bearing - playerYaw;
        int index = (int) Math.round(relative / 45.0D);
        index = ((index % 8) + 8) % 8;
        return ARROWS[index];
    }

    /**
     * 距离文本：{@code <1} 显示「就在这」，{@code >=1000} 折成 {@code 1.2k}，其余取整。
     *
     * <p>维度不符时显示「其他维度」——比显示一个虚假的距离诚实。</p>
     */
    private static String distanceText(ClientExtractState.Entry entry, String dimensionId, Player player) {
        double distance = entry.horizontalDistanceTo(dimensionId, player.getX(), player.getZ());
        if (distance < 0) {
            return Component.translatable(KEY_OTHER_DIM).getString();
        }
        if (distance < 1.0D) {
            return Component.translatable(KEY_HERE).getString();
        }
        if (distance >= 1000.0D) {
            return String.format(Locale.ROOT, "%.1fk", distance / 1000.0D);
        }
        return String.valueOf(Math.round(distance));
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
