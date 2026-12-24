package com.deltanexus.system.client.compat.xaero;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.client.extract.ClientExtractState;
import com.deltanexus.system.client.gui.DnTokens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;

import java.lang.reflect.Field;

/**
 * Xaero 世界地图上的撤离点 / 拉闸点标记（B12-F）。
 *
 * <p>本类<b>不 import 任何 Xaero 类</b>：Xaero 是本模组的软依赖，没装时这些类不能出现在
 * 客户端常量池里（否则类加载就炸）。所有交互都通过 {@code GuiMap} 的字符串类名 + 反射字段完成。</p>
 *
 * <p>绘制入口是 {@code GuiMap#renderPreDropdown} 的 HEAD（mixin 注入），用
 * {@code guiWidth/2 + (worldX-cameraX) * scale/guiScale} 把方块坐标投到地图屏幕坐标；
 * 点击入口是 {@code GuiMap#mapClicked} 的 HEAD，只处理左键，命中标记时取消原方法。</p>
 *
 * <p>为什么不用 Xaero 的 {@code ElementRenderer}：那套 API 需要编译期引用 Xaero 类，
 * 与本模组「零界面前置 + 软依赖」的约定冲突；自绘 + 反射是 TACZ-CS 已经验证可行的路。</p>
 */
public final class XaeroMapOverlay {

    private static final String GUI_MAP_CLASS = "xaero.map.gui.GuiMap";
    private static final ResourceLocation ICON_EXTRACT =
            ResourceLocation.fromNamespaceAndPath(DeltaNexus.MODID, "textures/gui/extract_marker.png");
    private static final ResourceLocation ICON_LEVER =
            ResourceLocation.fromNamespaceAndPath(DeltaNexus.MODID, "textures/gui/lever_marker.png");

    private static final int ICON_SIZE = 20;
    private static final int LABEL_GAP = 2;
    private static final int HIT_RADIUS_PX = 12;

    private static volatile boolean resolved;
    private static volatile boolean failed;
    private static Field cameraX;
    private static Field cameraZ;
    private static Field scale;
    private static Field lastViewedDimensionId;
    private static Field mouseBlockPosX;
    private static Field mouseBlockPosZ;
    private static Field leftMouseButton;
    private static Field pressDown;
    private static Field pressX;
    private static Field pressY;

    private XaeroMapOverlay() {
    }

    /** 当前屏幕是否是 Xaero 世界地图（按类名判断，避免加载 Xaero 类）。 */
    public static boolean isXaeroMap(Screen screen) {
        return screen != null && GUI_MAP_CLASS.equals(screen.getClass().getName());
    }

    /** 在 {@code GuiMap#renderPreDropdown} HEAD 调用：画当前维度的撤离点 + 拉闸点。 */
    public static void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen == null || !isXaeroMap(minecraft.screen)) {
            return;
        }
        if (minecraft.player == null || minecraft.level == null || minecraft.options.hideGui) {
            return;
        }
        if (!resolve(minecraft.screen.getClass())) {
            return;
        }
        try {
            String dimension = currentDimension(minecraft);
            double cameraXValue = getDouble(minecraft.screen, cameraX);
            double cameraZValue = getDouble(minecraft.screen, cameraZ);
            double scaleValue = getDouble(minecraft.screen, scale);
            double guiScale = Math.max(1.0D, minecraft.getWindow().getGuiScale());
            double pxPerBlock = scaleValue / guiScale;
            if (!Double.isFinite(pxPerBlock) || pxPerBlock <= 1.0E-6D) {
                return;
            }
            int width = graphics.guiWidth();
            int height = graphics.guiHeight();

            // 先画未标记（拉闸点在底层、撤离点在上层），再画已标记，保证标记不会被普通点压住
            drawAll(graphics, minecraft, dimension, cameraXValue, cameraZValue, pxPerBlock,
                    width, height, false);
            drawAll(graphics, minecraft, dimension, cameraXValue, cameraZValue, pxPerBlock,
                    width, height, true);
        } catch (Throwable ignored) {
            // 软依赖：任何反射/渲染异常都不该把客户端打崩，下一次渲染再试
        }
    }

    /**
     * 在 {@code GuiMap#mapClicked} HEAD 调用。
     *
     * @return true = 命中标记并已切换，调用方应取消原方法（避免 Xaero 自己处理左键）
     */
    public static boolean onClick(int button, int mouseX, int mouseY) {
        if (button != 0) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen == null || !isXaeroMap(minecraft.screen) || minecraft.level == null) {
            return false;
        }
        if (!resolve(minecraft.screen.getClass())) {
            return false;
        }
        try {
            String dimension = currentDimension(minecraft);
            double cameraXValue = getDouble(minecraft.screen, cameraX);
            double cameraZValue = getDouble(minecraft.screen, cameraZ);
            double scaleValue = getDouble(minecraft.screen, scale);
            double guiScale = Math.max(1.0D, minecraft.getWindow().getGuiScale());
            double pxPerBlock = scaleValue / guiScale;
            if (!Double.isFinite(pxPerBlock) || pxPerBlock <= 1.0E-6D) {
                return false;
            }

            int width = minecraft.getWindow().getGuiScaledWidth();
            int height = minecraft.getWindow().getGuiScaledHeight();

            ClickTarget target = findTarget(dimension, mouseX, mouseY, width, height,
                    cameraXValue, cameraZValue, pxPerBlock);
            if (target == null) {
                target = findTargetByBlockPos(dimension, pxPerBlock);
            }
            if (target == null) {
                return false;
            }
            // 再点同一个点 = 取消标记；点另一个点 = 切换过去（mark 直接覆盖旧标记）。
            if (target.lever) {
                if (ClientExtractState.isLeverMarked(target.pointId, target.key)) {
                    ClientExtractState.clearLeverMark();
                } else {
                    ClientExtractState.markLever(target.pointId, target.key);
                }
            } else {
                if (ClientExtractState.isMarked(target.pointId)) {
                    ClientExtractState.mark("");
                } else {
                    ClientExtractState.mark(target.pointId);
                }
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 左键松开时从 {@code GuiMap#m_6348_}（mouseReleased）调用。
     *
     * <p>用户 m01058 反馈「Xaero 地图里的撤离点彻底点不了」。不依赖 {@code mapClicked(0,...)}
     * 注入（Xaero 对左键的 mapClicked 本身是空实现，某些版本/环境里注入点不可靠），
     * 直接读 {@code leftMouseButton} 的按下状态与按下坐标，走和 {@code m_6348_} 一样的
     * 5px 点击判定，再复用 {@link #onClick(int, int, int)}。</p>
     */
    public static boolean onRelease(int button, int mouseX, int mouseY) {
        if (button != 0) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen == null || !isXaeroMap(minecraft.screen)) {
            return false;
        }
        if (!resolve(minecraft.screen.getClass())) {
            return false;
        }
        try {
            if (leftMouseButton == null || pressDown == null || pressX == null || pressY == null) {
                return false;
            }
            Object press = leftMouseButton.get(minecraft.screen);
            if (press == null || !pressDown.getBoolean(press)) {
                return false;
            }
            int px = pressX.getInt(press);
            int py = pressY.getInt(press);
            if (px < 0 || py < 0 || Math.abs(px - mouseX) >= 5 || Math.abs(py - mouseY) >= 5) {
                return false;
            }
            return onClick(0, px, py);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 一个点击候选：撤离点或拉闸点。 */
    private record ClickTarget(String pointId, String key, boolean lever, double distanceSq) {
    }

    /**
     * 命中检测按「画出来的图标屏幕位置」算，而不是按 Xaero 的 mouseBlockPos：
     * 图标和判定用同一个投影公式，缩放/平移/窗口 GUI 缩放下都不会出现「看着点中了却没反应」。
     * 同一位置同时有撤离点与拉闸点时，取屏幕距离最近的；并列时优先撤离点。
     */
    private static ClickTarget findTarget(String dimension, int mouseX, int mouseY,
                                          int width, int height,
                                          double cameraXValue, double cameraZValue,
                                          double pxPerBlock) {
        double radiusSq = HIT_RADIUS_PX * HIT_RADIUS_PX;
        ClickTarget best = null;
        for (ClientExtractState.Entry entry : ClientExtractState.states()) {
            if (entry == null || entry.dimension() == null || !entry.dimension().equals(dimension)) {
                continue;
            }
            double x = width / 2.0D + (entry.centerX() - cameraXValue) * pxPerBlock;
            double y = height / 2.0D + (entry.centerZ() - cameraZValue) * pxPerBlock;
            double d = distanceSq(x, y, mouseX, mouseY);
            if (d <= radiusSq && (best == null || d < best.distanceSq())) {
                best = new ClickTarget(entry.pointId(), "", false, d);
            }
            for (ClientExtractState.Lever lever : entry.levers()) {
                double lx = width / 2.0D + (lever.x() - cameraXValue) * pxPerBlock;
                double ly = height / 2.0D + (lever.z() - cameraZValue) * pxPerBlock;
                double ld = distanceSq(lx, ly, mouseX, mouseY);
                if (ld <= radiusSq && (best == null || ld < best.distanceSq())) {
                    best = new ClickTarget(entry.pointId(), lever.key(), true, ld);
                }
            }
        }
        return best;
    }

    /**
     * 备用命中：直接读 Xaero 的 {@code mouseBlockPosX/Z}（当前鼠标指向的方块坐标），
     * 按方块距离命中。屏幕投影若因 GUI 缩放/相机字段差异偏了，这一层仍能点中。
     */
    private static ClickTarget findTargetByBlockPos(String dimension, double pxPerBlock) {
        if (mouseBlockPosX == null || mouseBlockPosZ == null || pxPerBlock <= 1.0E-6D) {
            return null;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen == null) {
            return null;
        }
        try {
            int bx = mouseBlockPosX.getInt(minecraft.screen);
            int bz = mouseBlockPosZ.getInt(minecraft.screen);
            double radius = HIT_RADIUS_PX / pxPerBlock;
            double radiusSq = radius * radius;
            ClickTarget best = null;
            for (ClientExtractState.Entry entry : ClientExtractState.states()) {
                if (entry == null || entry.dimension() == null || !entry.dimension().equals(dimension)) {
                    continue;
                }
                double d = distanceSq(entry.centerX(), entry.centerZ(), bx, bz);
                if (d <= radiusSq && (best == null || d < best.distanceSq())) {
                    best = new ClickTarget(entry.pointId(), "", false, d);
                }
                for (ClientExtractState.Lever lever : entry.levers()) {
                    double ld = distanceSq(lever.x(), lever.z(), bx, bz);
                    if (ld <= radiusSq && (best == null || ld < best.distanceSq())) {
                        best = new ClickTarget(entry.pointId(), lever.key(), true, ld);
                    }
                }
            }
            return best;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void drawAll(GuiGraphics graphics, Minecraft minecraft, String dimension,
                                double cameraXValue, double cameraZValue, double pxPerBlock,
                                int width, int height, boolean markedOnly) {
        for (ClientExtractState.Entry entry : ClientExtractState.states()) {
            if (entry == null || entry.dimension() == null || !entry.dimension().equals(dimension)) {
                continue;
            }
            boolean marked = ClientExtractState.isMarked(entry.pointId());
            if (marked != markedOnly) {
                continue;
            }
            int x = (int) Math.round(width / 2.0D + (entry.centerX() - cameraXValue) * pxPerBlock);
            int y = (int) Math.round(height / 2.0D + (entry.centerZ() - cameraZValue) * pxPerBlock);
            if (offscreen(x, y, width, height)) {
                continue;
            }
            drawMarker(graphics, minecraft, x, y, ICON_EXTRACT, marked,
                    DnTokens.SUCCESS, pointName(entry), width);
        }
        for (ClientExtractState.Entry entry : ClientExtractState.states()) {
            if (entry == null || entry.dimension() == null || !entry.dimension().equals(dimension)) {
                continue;
            }
            for (ClientExtractState.Lever lever : entry.levers()) {
                boolean marked = ClientExtractState.isLeverMarked(entry.pointId(), lever.key());
                if (marked != markedOnly) {
                    continue;
                }
                int x = (int) Math.round(width / 2.0D + (lever.x() - cameraXValue) * pxPerBlock);
                int y = (int) Math.round(height / 2.0D + (lever.z() - cameraZValue) * pxPerBlock);
                if (offscreen(x, y, width, height)) {
                    continue;
                }
                drawMarker(graphics, minecraft, x, y, ICON_LEVER, marked,
                        DnTokens.WARN, leverName(lever.key()), width);
            }
        }
    }

    private static void drawMarker(GuiGraphics graphics, Minecraft minecraft, int x, int y,
                                   ResourceLocation icon, boolean marked, int ringColor,
                                   String label, int screenWidth) {
        int half = ICON_SIZE / 2;
        graphics.blit(icon, x - half, y - half, 0, 0, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE);
        if (marked) {
            // 1px 外圈：四边 fill，避免为了 renderOutline 再引一个可能版本不符的 API
            int left = x - half - 2;
            int top = y - half - 2;
            int right = x + half + 2;
            int bottom = y + half + 2;
            graphics.fill(left, top, right, top + 1, ringColor);
            graphics.fill(left, bottom - 1, right, bottom, ringColor);
            graphics.fill(left, top + 1, left + 1, bottom - 1, ringColor);
            graphics.fill(right - 1, top + 1, right, bottom - 1, ringColor);
        }
        String text = trimLabel(minecraft, label);
        if (text.isEmpty()) {
            return;
        }
        int textWidth = minecraft.font.width(text);
        int textX = x - textWidth / 2;
        int textY = y + half + LABEL_GAP;
        if (textX < 2 || textX + textWidth > screenWidth - 2) {
            textX = Math.max(2, Math.min(textX, screenWidth - textWidth - 2));
        }
        graphics.fill(textX - 2, textY - 1, textX + textWidth + 2, textY + 9,
                DnTokens.withAlpha(DnTokens.BG_BASE, 0x90));
        graphics.drawString(minecraft.font, text, textX, textY,
                marked ? DnTokens.TEXT_PRIMARY : DnTokens.TEXT_SECONDARY, true);
    }

    private static boolean offscreen(int x, int y, int width, int height) {
        return x < -40 || x > width + 40 || y < -40 || y > height + 40;
    }

    private static double distanceSq(double ax, double az, double bx, double bz) {
        double dx = ax - bx;
        double dz = az - bz;
        return dx * dx + dz * dz;
    }

    /** 撤离点显示名：先按翻译键取，取不到就原样（W14 起 display_name 允许直接写字面量）。 */
    private static String pointName(ClientExtractState.Entry entry) {
        String key = entry.displayNameKey();
        if (key == null || key.isEmpty()) {
            return entry.pointId();
        }
        return Component.translatable(key).getString();
    }

    /** 拉闸点名：回落组是 {@code 刷兵器/点名}，只显示最后一段。 */
    private static String leverName(String key) {
        if (key == null || key.isEmpty()) {
            return "";
        }
        int slash = key.lastIndexOf('/');
        return slash >= 0 && slash + 1 < key.length() ? key.substring(slash + 1) : key;
    }

    private static String trimLabel(Minecraft minecraft, String label) {
        if (label == null || label.isEmpty()) {
            return "";
        }
        String text = label;
        if (minecraft.font.width(text) > 96) {
            text = minecraft.font.plainSubstrByWidth(text, 90) + "…";
        }
        return text;
    }

    private static String currentDimension(Minecraft minecraft) {
        if (minecraft.screen == null) {
            return "";
        }
        try {
            Object value = lastViewedDimensionId.get(minecraft.screen);
            if (value instanceof ResourceKey<?> key) {
                return key.location().toString();
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return minecraft.level == null ? "" : minecraft.level.dimension().location().toString();
    }

    private static double getDouble(Screen screen, Field field) throws IllegalAccessException {
        return field.getDouble(screen);
    }

    private static synchronized boolean resolve(Class<?> guiMapClass) {
        if (resolved) {
            return !failed;
        }
        resolved = true;
        try {
            cameraX = field(guiMapClass, "cameraX");
            cameraZ = field(guiMapClass, "cameraZ");
            scale = field(guiMapClass, "scale");
            lastViewedDimensionId = field(guiMapClass, "lastViewedDimensionId");
            mouseBlockPosX = optionalField(guiMapClass, "mouseBlockPosX");
            mouseBlockPosZ = optionalField(guiMapClass, "mouseBlockPosZ");
            leftMouseButton = optionalField(guiMapClass, "leftMouseButton");
            if (leftMouseButton != null) {
                Class<?> pressType = leftMouseButton.getType();
                pressDown = optionalField(pressType, "isDown");
                pressX = optionalField(pressType, "pressedAtX");
                pressY = optionalField(pressType, "pressedAtY");
            }
            return true;
        } catch (Throwable ignored) {
            failed = true;
            return false;
        }
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Field optionalField(Class<?> type, String name) {
        try {
            return field(type, name);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
