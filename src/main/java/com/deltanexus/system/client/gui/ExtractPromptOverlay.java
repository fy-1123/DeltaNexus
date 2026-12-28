package com.deltanexus.system.client.gui;

import com.deltanexus.system.common.DnTokens;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.extract.ClientExtractState;
import com.deltanexus.system.client.hud.DnHudConfig;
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
 * 撤离点内提示（0.6.21，用户 m20462「我想要在撤离点内有这种提示」）。
 *
 * <p><b>触发</b>：玩家站在任意一个自己可用的撤离点范围内（同维度、在 box / cylinder 几何内）
 * 就显示，不需要先标记该点；离开范围、被移出可撤离列表或结算完成后立即消失。</p>
 *
 * <p><b>显示</b>：默认屏幕上方居中，约 200×112 GUI 像素的深绿框（0.6.23 起位置偏移
 * 与缩放百分比可在 HUD 编辑器里拖动 / 步进调整，存进 {@code hud.json}），标题「即将撤离」，
 * 虚线下方是绿色七段数码管倒计时（{@code mm:ss}）：</p>
 * <ul>
 *   <li>{@code WAITING_WARMUP}（0）：显示暖机剩余秒数；</li>
 *   <li>{@code WAITING_REQUIREMENT}（1）：显示「等待中…」，不显示数字；</li>
 *   <li>{@code COUNTING}（2）：显示连续停留剩余秒数；</li>
 *   <li>{@code DONE}（3）：不显示（已被结算/移出）。</li>
 * </ul>
 *
 * <p><b>数据</b>：直接用 {@link ClientExtractState} 里服务端每 0.5 秒推来的
 * {@code phaseOrdinal} 与 {@code secondsRemaining}，不做本地外推——计时仍在服务端。</p>
 *
 * <p><b>颜色</b>：全部来自 {@link DnTokens}（{@code client/gui} 下零颜色字面量，
 * 由 {@code build/check-ui-tokens.py} 守卫）；文字走无阴影的 6 参 {@code drawString}。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ExtractPromptOverlay {

    /** 覆盖层 id（全局唯一）。 */
    private static final String OVERLAY_ID = "extract_prompt";

    private static final String KEY_TITLE = "gui.dn.extract.prompt.title";
    private static final String KEY_WAITING = "gui.dn.extract.waiting";

    /** 框体尺寸（GUI 像素）。 */
    private static final int BOX_W = 200;
    private static final int BOX_H = 112;
    /** 外框线宽。 */
    private static final int EDGE = 2;
    /** 顶部标题条高度（从框顶算起）。 */
    private static final int HEADER_H = 34;
    /** 标题条下方虚线的 y 偏移（相对框顶）。 */
    private static final int DASH_Y = 40;
    /** 内容区上下边界（相对框顶）。 */
    private static final int CONTENT_TOP = 46;
    private static final int CONTENT_BOTTOM = 106;

    /** 七段数码管尺寸。 */
    private static final int DIGIT_W = 18;
    private static final int DIGIT_H = 32;
    private static final int SEG = 4;
    private static final int COLON_W = 6;
    private static final int GAP = 4;

    /** 七段掩码：a 上、b 右上、c 右下、d 下、e 左下、f 左上、g 中。 */
    private static final int SEG_A = 0x01;
    private static final int SEG_B = 0x02;
    private static final int SEG_C = 0x04;
    private static final int SEG_D = 0x08;
    private static final int SEG_E = 0x10;
    private static final int SEG_F = 0x20;
    private static final int SEG_G = 0x40;

    private static final int[] DIGIT_MASKS = {
            0x3F, // 0: A B C D E F
            0x06, // 1: B C
            0x5B, // 2: A B D E G
            0x4F, // 3: A B C D G
            0x66, // 4: B C F G
            0x6D, // 5: A C D F G
            0x7D, // 6: A C D E F G
            0x07, // 7: A B C
            0x7F, // 8: 全部
            0x6F, // 9: A B C D F G
    };

    private ExtractPromptOverlay() {
    }

    @SubscribeEvent
    public static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll(OVERLAY_ID,
                (gui, graphics, partialTick, screenWidth, screenHeight) ->
                        render(graphics, screenWidth, screenHeight));
    }

    /** HUD 层入口：只看客户端缓存的状态，不发包、不改任何游戏逻辑。 */
    private static void render(GuiGraphics graphics, int screenWidth, int screenHeight) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.options.hideGui) {
            return;
        }
        if (!DnHudConfig.get().extractShowPrompt()) {
            return;
        }
        if (!ClientMatchState.hasSelf()) {
            return;
        }
        ClientExtractState.Entry inside = pointInside(minecraft);
        if (inside == null) {
            return;
        }
        draw(graphics, minecraft, screenWidth, screenHeight, inside);
    }

    /**
     * 找玩家当前站着的撤离点。
     *
     * <p>判定与服务端 {@code ExtractPoint.contains} 一致：box 闭区间 / cylinder 水平圆 + y 区间；
     * 维度必须相同。{@code DONE} 的条目直接跳过。</p>
     */
    private static ClientExtractState.Entry pointInside(Minecraft minecraft) {
        String dimension = minecraft.level.dimension().location().toString();
        double x = minecraft.player.getX();
        double y = minecraft.player.getY();
        double z = minecraft.player.getZ();
        for (ClientExtractState.Entry entry : ClientExtractState.states()) {
            if (entry.phaseOrdinal() == ClientExtractState.PHASE_DONE) {
                continue;
            }
            if (entry.dimension() == null || !entry.dimension().trim().equals(dimension)) {
                continue;
            }
            if (!entry.hasGeometry()) {
                continue;
            }
            if (contains(entry, x, y, z)) {
                return entry;
            }
        }
        return null;
    }

    private static boolean contains(ClientExtractState.Entry e, double x, double y, double z) {
        if (Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(z)) {
            return false;
        }
        if (e.boxShape()) {
            return x >= e.g0() && x <= e.g3()
                    && y >= e.g1() && y <= e.g4()
                    && z >= e.g2() && z <= e.g5();
        }
        if (e.cylinderShape()) {
            double dx = x - e.g0();
            double dz = z - e.g2();
            double radius = e.g3();
            return dx * dx + dz * dz <= radius * radius
                    && y >= e.g1() && y <= e.g1() + e.g4();
        }
        return false;
    }

    /** 0.6.23：提示框在屏幕上的缩放后宽度（GUI 像素）。 */
    public static int boxWidth(DnHudConfig config) {
        return Math.max(1, Math.round(BOX_W * scaleOf(config)));
    }

    /** 0.6.23：提示框在屏幕上的缩放后高度（GUI 像素）。 */
    public static int boxHeight(DnHudConfig config) {
        return Math.max(1, Math.round(BOX_H * scaleOf(config)));
    }

    private static float scaleOf(DnHudConfig config) {
        return config.extractPromptScalePercent() / 100F;
    }

    private static int baseLeft(int screenWidth, DnHudConfig config) {
        return Math.round((screenWidth - boxWidth(config)) / 2F);
    }

    private static int baseTop(int screenHeight) {
        return Math.round(screenHeight * 0.15F);
    }

    /** 0.6.23：提示框实际左上角 x（默认居中 + 偏移，再夹到屏幕内）。 */
    public static int leftOf(int screenWidth, DnHudConfig config) {
        int left = baseLeft(screenWidth, config) + config.extractPromptOffsetX();
        return Math.max(0, Math.min(left, Math.max(0, screenWidth - boxWidth(config))));
    }

    /** 0.6.23：提示框实际左上角 y（默认 15% 高度 + 偏移，再夹到屏幕内）。 */
    public static int topOf(int screenHeight, DnHudConfig config) {
        int top = baseTop(screenHeight) + config.extractPromptOffsetY();
        return Math.max(0, Math.min(top, Math.max(0, screenHeight - boxHeight(config))));
    }

    /** 0.6.23：鼠标是否落在提示框上（HUD 编辑器拖拽用）。 */
    public static boolean hitTest(double mouseX, double mouseY,
                                  int screenWidth, int screenHeight, DnHudConfig config) {
        int left = leftOf(screenWidth, config);
        int top = topOf(screenHeight, config);
        return mouseX >= left && mouseX < left + boxWidth(config)
                && mouseY >= top && mouseY < top + boxHeight(config);
    }

    /** 0.6.23：把提示框拖到指定左上角，换算成配置偏移并写回配置。 */
    public static void moveBoxTo(DnHudConfig config, int screenWidth, int screenHeight,
                                 double boxLeft, double boxTop) {
        int left = (int) Math.round(boxLeft);
        int top = (int) Math.round(boxTop);
        left = Math.max(0, Math.min(left, Math.max(0, screenWidth - boxWidth(config))));
        top = Math.max(0, Math.min(top, Math.max(0, screenHeight - boxHeight(config))));
        config.setExtractPromptOffset(left - baseLeft(screenWidth, config), top - baseTop(screenHeight));
    }

    /** 0.6.23：HUD 编辑器里的提示框预览。 */
    public static void renderPreview(GuiGraphics graphics, int screenWidth, int screenHeight,
                                     DnHudConfig config, int secondsRemaining) {
        drawBox(graphics, Minecraft.getInstance().font, screenWidth, screenHeight, config,
                ClientExtractState.PHASE_COUNTING, secondsRemaining);
    }

    private static void draw(GuiGraphics graphics, Minecraft minecraft,
                             int screenWidth, int screenHeight, ClientExtractState.Entry entry) {
        drawBox(graphics, minecraft.font, screenWidth, screenHeight, DnHudConfig.get(),
                entry.phaseOrdinal(), entry.secondsRemaining());
    }

    private static void drawBox(GuiGraphics graphics, net.minecraft.client.gui.Font font,
                                int screenWidth, int screenHeight, DnHudConfig config,
                                int phase, int secondsRemaining) {
        float scale = scaleOf(config);
        int left = leftOf(screenWidth, config);
        int top = topOf(screenHeight, config);
        graphics.pose().pushPose();
        graphics.pose().translate(left, top, 0F);
        graphics.pose().scale(scale, scale, 1F);

        // 外框 + 底色
        graphics.fill(0, 0, BOX_W, BOX_H, DnTokens.PROMPT_EDGE);
        graphics.fill(EDGE, EDGE, BOX_W - EDGE, BOX_H - EDGE, DnTokens.PROMPT_BACKGROUND);
        // 标题条（深绿）
        graphics.fill(EDGE, EDGE, BOX_W - EDGE, HEADER_H, DnTokens.PROMPT_HEADER);

        // 标题：居中
        Component title = Component.translatable(KEY_TITLE);
        int titleX = (BOX_W - font.width(title)) / 2;
        int titleY = (HEADER_H - 8) / 2;
        graphics.drawString(font, title, titleX, titleY, DnTokens.PROMPT_TITLE, false);

        // 虚线分隔
        int dashLeft = 12;
        int dashRight = BOX_W - 12;
        for (int dx = dashLeft; dx < dashRight; dx += 10) {
            int dashEnd = Math.min(dx + 6, dashRight);
            graphics.fill(dx, DASH_Y, dashEnd, DASH_Y + 2, DnTokens.PROMPT_DASH);
        }

        int contentCenter = (CONTENT_TOP + CONTENT_BOTTOM) / 2;
        if (phase == ClientExtractState.PHASE_WAITING_REQUIREMENT) {
            Component waiting = Component.translatable(KEY_WAITING);
            int wx = (BOX_W - font.width(waiting)) / 2;
            int wy = contentCenter - 4;
            graphics.drawString(font, waiting, wx, wy, DnTokens.PROMPT_WAITING, false);
        } else if (phase == ClientExtractState.PHASE_WAITING_WARMUP
                || phase == ClientExtractState.PHASE_COUNTING) {
            drawCountdown(graphics, contentCenter, secondsRemaining);
        }
        graphics.pose().popPose();
    }

    /** 画大号七段数码管倒计时 {@code mm:ss}（坐标系：提示框本地坐标）。 */
    private static void drawCountdown(GuiGraphics graphics, int contentCenter, int secondsRemaining) {
        int seconds = Math.max(0, secondsRemaining);
        String text = String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
        int totalWidth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            totalWidth += c == ':' ? COLON_W : DIGIT_W;
            if (i < text.length() - 1) {
                totalWidth += GAP;
            }
        }
        int x = (BOX_W - totalWidth) / 2;
        int y = contentCenter - DIGIT_H / 2;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ':') {
                drawColon(graphics, x, y);
                x += COLON_W;
            } else if (c >= '0' && c <= '9') {
                drawDigit(graphics, x, y, DIGIT_MASKS[c - '0']);
                x += DIGIT_W;
            }
            if (i < text.length() - 1) {
                x += GAP;
            }
        }
    }

    private static void drawColon(GuiGraphics graphics, int x, int y) {
        int cx = x + (COLON_W - SEG) / 2;
        int mid = y + DIGIT_H / 2;
        graphics.fill(cx, mid - 7, cx + SEG, mid - 3, DnTokens.PROMPT_DIGIT);
        graphics.fill(cx, mid + 3, cx + SEG, mid + 7, DnTokens.PROMPT_DIGIT);
    }

    /** 画单个七段数字：{@code x/y} 为数码管左上角。 */
    private static void drawDigit(GuiGraphics graphics, int x, int y, int mask) {
        int right = x + DIGIT_W;
        int bottom = y + DIGIT_H;
        int mid = y + DIGIT_H / 2;
        int color = DnTokens.PROMPT_DIGIT;
        // a 上横
        if ((mask & SEG_A) != 0) {
            graphics.fill(x + SEG, y, right - SEG, y + SEG, color);
        }
        // b 右上竖
        if ((mask & SEG_B) != 0) {
            graphics.fill(right - SEG, y + SEG, right, mid, color);
        }
        // c 右下竖
        if ((mask & SEG_C) != 0) {
            graphics.fill(right - SEG, mid, right, bottom - SEG, color);
        }
        // d 下横
        if ((mask & SEG_D) != 0) {
            graphics.fill(x + SEG, bottom - SEG, right - SEG, bottom, color);
        }
        // e 左下竖
        if ((mask & SEG_E) != 0) {
            graphics.fill(x, mid, x + SEG, bottom - SEG, color);
        }
        // f 左上竖
        if ((mask & SEG_F) != 0) {
            graphics.fill(x, y + SEG, x + SEG, mid, color);
        }
        // g 中横
        if ((mask & SEG_G) != 0) {
            graphics.fill(x + SEG, mid - SEG / 2, right - SEG, mid + SEG / 2, color);
        }
    }
}
