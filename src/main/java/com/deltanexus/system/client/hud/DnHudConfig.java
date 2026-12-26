package com.deltanexus.system.client.hud;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.deltanexus.system.config.JsonConfigWriter;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * W7 模块二：统一 HUD 的本地配置（{@code config/deltanexus/core/hud.json}）。
 *
 * <p>只影响客户端绘制，不参与服务端逻辑，因此不做网络同步；文件缺失时使用内置默认值，
 * 并在首次加载后写回一份展开格式的默认文件，便于玩家手工编辑。</p>
 *
 * <p>字段：</p>
 * <ul>
 *   <li>{@code unified}：是否启用统一 HUD（只控制右上角战局面板；撤离点/子弹等级已拆成独立面板，不受它影响）；</li>
 *   <li>{@code anchor}：战局面板的锚点（{@code top_left/top_right/bottom_left/bottom_right}）；</li>
 *   <li>{@code offset_x}/{@code offset_y}：相对锚点的像素偏移（子弹等级小框也用它做微调）；</li>
 *   <li>{@code panel_width}：面板宽度（120~320 夹取）；</li>
 *   <li>{@code elements}：元素开关（当前只剩战局信息 {@code raid_info}）；</li>
 *   <li>{@code extract_show_range}/{@code extract_show_marker}：世界里是否画撤离点范围 / 已标记点图标；</li>
 *   <li>{@code extract_show_prompt}：站进撤离点范围时是否显示「即将撤离」提示框；</li>
 *   <li>{@code extract_prompt_offset_x}/{@code extract_prompt_offset_y}/{@code extract_prompt_scale}：
 *       提示框相对默认位置（屏幕上方居中）的像素偏移与缩放百分比（50%~200%）。</li>
 * </ul>
 */
public final class DnHudConfig {

    /** 配置文件相对模组配置根的路径。 */
    private static final String FILE_NAME = "hud.json";

    /** 面板宽度合法区间。 */
    public static final int MIN_PANEL_WIDTH = 120;
    public static final int MAX_PANEL_WIDTH = 320;

    /** 撤离点警告框位置偏移合法区间（GUI 像素）。 */
    public static final int MIN_PROMPT_OFFSET = -2000;
    public static final int MAX_PROMPT_OFFSET = 2000;

    /** 撤离点警告框缩放百分比合法区间。 */
    public static final int MIN_PROMPT_SCALE = 50;
    public static final int MAX_PROMPT_SCALE = 200;
    public static final int DEFAULT_PROMPT_SCALE = 100;

    private static volatile DnHudConfig instance;

    /** 面板锚点。 */
    public enum Anchor {
        TOP_LEFT("top_left"),
        TOP_RIGHT("top_right"),
        BOTTOM_LEFT("bottom_left"),
        BOTTOM_RIGHT("bottom_right");

        private final String id;

        Anchor(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static Anchor byId(String id) {
            if (id != null) {
                String key = id.trim().toLowerCase(Locale.ROOT);
                for (Anchor anchor : values()) {
                    if (anchor.id.equals(key)) {
                        return anchor;
                    }
                }
            }
            return TOP_RIGHT;
        }

        /** 下一个锚点（编辑器按钮循环用）。 */
        public Anchor next() {
            Anchor[] all = values();
            return all[(ordinal() + 1) % all.length];
        }
    }

    private boolean unified = true;
    private Anchor anchor = Anchor.TOP_RIGHT;
    private int offsetX = 0;
    private int offsetY = 0;
    private int panelWidth = 176;
    /** B11：是否在世界里画撤离点范围（box 边框 / cylinder 地面圆）。 */
    private boolean extractShowRange = true;
    /** B11：是否在屏幕上画已标记撤离点的图标与距离。 */
    private boolean extractShowMarker = true;
    /** 0.6.21：站在撤离点范围内时，屏幕上方是否显示「即将撤离」倒计时提示框。 */
    private boolean extractShowPrompt = true;
    /** 0.6.23：提示框相对默认位置（屏幕上方居中）的像素偏移。 */
    private int extractPromptOffsetX = 0;
    private int extractPromptOffsetY = 0;
    /** 0.6.23：提示框缩放百分比（100 = 原始 200x112）。 */
    private int extractPromptScalePercent = DEFAULT_PROMPT_SCALE;
    private final Map<HudElement, Boolean> elements = new EnumMap<>(HudElement.class);

    private DnHudConfig() {
        for (HudElement element : HudElement.values()) {
            elements.put(element, Boolean.TRUE);
        }
    }

    /**
     * 取当前配置；首次调用时从磁盘加载（文件不存在则写默认）。
     *
     * @return 全局唯一配置实例
     */
    public static DnHudConfig get() {
        DnHudConfig local = instance;
        if (local == null) {
            synchronized (DnHudConfig.class) {
                local = instance;
                if (local == null) {
                    local = new DnHudConfig();
                    local.load();
                    instance = local;
                }
            }
        }
        return local;
    }

    /** 配置文件路径。 */
    public static Path path() {
        return ConfigPaths.standard().dir(ConfigPaths.Module.CORE).resolve(FILE_NAME);
    }

    /** 重新从磁盘加载（失败时保留当前内存值）。 */
    public void load() {
        Path file = path();
        if (!Files.exists(file)) {
            writeDefault();
            return;
        }
        try {
            String text = Files.readString(file);
            JsonObject json = JsonParser.parseString(text).getAsJsonObject();
            applyJson(json);
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[HUD] 读取 {} 失败，沿用默认值：{}", file, e.getMessage());
        }
    }

    /** 写回配置（展开格式、原子落盘）。 */
    public void save() {
        try {
            JsonConfigWriter.writeJsonNow(path(), toJson());
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[HUD] 保存 {} 失败：{}", path(), e.getMessage());
        }
    }

    private void writeDefault() {
        try {
            JsonConfigWriter.writeJsonNow(path(), toJson());
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[HUD] 写入默认 {} 失败：{}", path(), e.getMessage());
        }
    }

    private void applyJson(JsonObject json) {
        if (json.has("unified")) {
            unified = json.get("unified").getAsBoolean();
        }
        anchor = Anchor.byId(strOr(json, "anchor", anchor.id()));
        offsetX = clampInt(intOr(json, "offset_x", offsetX), -64, 64);
        offsetY = clampInt(intOr(json, "offset_y", offsetY), -64, 64);
        panelWidth = clampInt(intOr(json, "panel_width", panelWidth), MIN_PANEL_WIDTH, MAX_PANEL_WIDTH);
        extractShowRange = boolOr(json, "extract_show_range", extractShowRange);
        extractShowMarker = boolOr(json, "extract_show_marker", extractShowMarker);
        extractShowPrompt = boolOr(json, "extract_show_prompt", extractShowPrompt);
        extractPromptOffsetX = clampInt(intOr(json, "extract_prompt_offset_x", extractPromptOffsetX),
                MIN_PROMPT_OFFSET, MAX_PROMPT_OFFSET);
        extractPromptOffsetY = clampInt(intOr(json, "extract_prompt_offset_y", extractPromptOffsetY),
                MIN_PROMPT_OFFSET, MAX_PROMPT_OFFSET);
        extractPromptScalePercent = clampInt(intOr(json, "extract_prompt_scale", extractPromptScalePercent),
                MIN_PROMPT_SCALE, MAX_PROMPT_SCALE);
        if (json.has("elements") && json.get("elements").isJsonObject()) {
            JsonObject enabled = json.getAsJsonObject("elements");
            for (HudElement element : HudElement.values()) {
                if (enabled.has(element.id())) {
                    elements.put(element, enabled.get(element.id()).getAsBoolean());
                }
            }
        }
    }

    /** 当前配置的展开 JSON。 */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("unified", unified);
        json.addProperty("anchor", anchor.id());
        json.addProperty("offset_x", offsetX);
        json.addProperty("offset_y", offsetY);
        json.addProperty("panel_width", panelWidth);
        json.addProperty("extract_show_range", extractShowRange);
        json.addProperty("extract_show_marker", extractShowMarker);
        json.addProperty("extract_show_prompt", extractShowPrompt);
        json.addProperty("extract_prompt_offset_x", extractPromptOffsetX);
        json.addProperty("extract_prompt_offset_y", extractPromptOffsetY);
        json.addProperty("extract_prompt_scale", extractPromptScalePercent);
        JsonObject enabled = new JsonObject();
        for (HudElement element : HudElement.values()) {
            enabled.addProperty(element.id(), enabled(element));
        }
        json.add("elements", enabled);
        return json;
    }

    /** 该元素是否启用。 */
    public boolean enabled(HudElement element) {
        return element != null && elements.getOrDefault(element, Boolean.TRUE);
    }

    /** 设置元素开关；返回设置后的值。 */
    public boolean setEnabled(HudElement element, boolean value) {
        if (element == null) {
            return false;
        }
        elements.put(element, value);
        return value;
    }

    /** 翻转元素开关；返回翻转后的值。 */
    public boolean toggle(HudElement element) {
        return setEnabled(element, !enabled(element));
    }

    public boolean unified() {
        return unified;
    }

    public void setUnified(boolean value) {
        this.unified = value;
    }

    public Anchor anchor() {
        return anchor;
    }

    public void setAnchor(Anchor anchor) {
        this.anchor = anchor == null ? Anchor.TOP_RIGHT : anchor;
    }

    public int offsetX() {
        return offsetX;
    }

    public int offsetY() {
        return offsetY;
    }

    /** 平移偏移量（各轴 -64~64 像素）。 */
    public void setOffset(int x, int y) {
        this.offsetX = clampInt(x, -64, 64);
        this.offsetY = clampInt(y, -64, 64);
    }

    public int panelWidth() {
        return panelWidth;
    }

    public void setPanelWidth(int width) {
        this.panelWidth = clampInt(width, MIN_PANEL_WIDTH, MAX_PANEL_WIDTH);
    }

    /** 0.6.23：提示框水平偏移（相对屏幕上方居中的默认位置）。 */
    public int extractPromptOffsetX() {
        return extractPromptOffsetX;
    }

    /** 0.6.23：提示框垂直偏移。 */
    public int extractPromptOffsetY() {
        return extractPromptOffsetY;
    }

    /** 0.6.23：设置提示框偏移（各轴 -320~320）。 */
    public void setExtractPromptOffset(int x, int y) {
        this.extractPromptOffsetX = clampInt(x, MIN_PROMPT_OFFSET, MAX_PROMPT_OFFSET);
        this.extractPromptOffsetY = clampInt(y, MIN_PROMPT_OFFSET, MAX_PROMPT_OFFSET);
    }

    /** 0.6.23：提示框缩放百分比（100 = 原始尺寸）。 */
    public int extractPromptScalePercent() {
        return extractPromptScalePercent;
    }

    public void setExtractPromptScalePercent(int percent) {
        this.extractPromptScalePercent = clampInt(percent, MIN_PROMPT_SCALE, MAX_PROMPT_SCALE);
    }

    /** B11：是否在世界里画撤离点范围。 */
    public boolean extractShowRange() {
        return extractShowRange;
    }

    public void setExtractShowRange(boolean value) {
        this.extractShowRange = value;
    }

    /** B11：是否在屏幕上画已标记撤离点的图标与距离。 */
    public boolean extractShowMarker() {
        return extractShowMarker;
    }

    public void setExtractShowMarker(boolean value) {
        this.extractShowMarker = value;
    }

    /** 0.6.21：站在撤离点范围内时是否显示「即将撤离」倒计时提示框。 */
    public boolean extractShowPrompt() {
        return extractShowPrompt;
    }

    public void setExtractShowPrompt(boolean value) {
        this.extractShowPrompt = value;
    }

    /** 测试用：丢弃缓存实例。 */
    public static void clearForTests() {
        instance = null;
    }

    private static int clampInt(int value, int min, int max) {
        if (value < min) {
            return min;
        }
        return Math.min(value, max);
    }

    private static String strOr(JsonObject json, String key, String fallback) {
        return json.has(key) && json.get(key).isJsonPrimitive() ? json.get(key).getAsString() : fallback;
    }

    private static int intOr(JsonObject json, String key, int fallback) {
        if (!json.has(key) || !json.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            return json.get(key).getAsInt();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static boolean boolOr(JsonObject json, String key, boolean fallback) {
        if (!json.has(key) || !json.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            return json.get(key).getAsBoolean();
        } catch (RuntimeException e) {
            return fallback;
        }
    }
}
