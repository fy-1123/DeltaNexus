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
 *   <li>{@code elements}：三个元素各自的开关（战局信息/撤离点/子弹等级）；</li>
 *   <li>{@code extract_page_size}/{@code extract_page_interval_seconds}：右侧撤离点列表的分页大小与自动翻页间隔；</li>
 *   <li>{@code extract_show_arrow}/{@code extract_show_distance}：撤离点行里是否画方向箭头 / 距离（B8-4）。</li>
 * </ul>
 */
public final class DnHudConfig {

    /** 配置文件相对模组配置根的路径。 */
    private static final String FILE_NAME = "hud.json";

    /** 面板宽度合法区间。 */
    public static final int MIN_PANEL_WIDTH = 120;
    public static final int MAX_PANEL_WIDTH = 320;

    /** 撤离点每页点位数量合法区间。 */
    public static final int MIN_PAGE_SIZE = 1;
    public static final int MAX_PAGE_SIZE = 8;

    /** 自动翻页间隔合法区间（秒）。 */
    public static final int MIN_PAGE_INTERVAL = 2;
    public static final int MAX_PAGE_INTERVAL = 60;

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
    private int extractPageSize = 3;
    private int extractPageIntervalSeconds = 5;
    /** B8-4：撤离点行是否画方向箭头（以玩家朝向为上方）。 */
    private boolean extractShowArrow = true;
    /** B8-4：撤离点行是否画水平距离。 */
    private boolean extractShowDistance = true;
    /** B11：是否在世界里画撤离点范围（box 边框 / cylinder 地面圆）。 */
    private boolean extractShowRange = true;
    /** B11：是否在屏幕上画已标记撤离点的图标与距离。 */
    private boolean extractShowMarker = true;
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
        extractPageSize = clampInt(intOr(json, "extract_page_size", extractPageSize),
                MIN_PAGE_SIZE, MAX_PAGE_SIZE);
        extractPageIntervalSeconds = clampInt(intOr(json, "extract_page_interval_seconds",
                extractPageIntervalSeconds), MIN_PAGE_INTERVAL, MAX_PAGE_INTERVAL);
        extractShowArrow = boolOr(json, "extract_show_arrow", extractShowArrow);
        extractShowDistance = boolOr(json, "extract_show_distance", extractShowDistance);
        extractShowRange = boolOr(json, "extract_show_range", extractShowRange);
        extractShowMarker = boolOr(json, "extract_show_marker", extractShowMarker);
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
        json.addProperty("extract_page_size", extractPageSize);
        json.addProperty("extract_page_interval_seconds", extractPageIntervalSeconds);
        json.addProperty("extract_show_arrow", extractShowArrow);
        json.addProperty("extract_show_distance", extractShowDistance);
        json.addProperty("extract_show_range", extractShowRange);
        json.addProperty("extract_show_marker", extractShowMarker);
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

    public int extractPageSize() {
        return extractPageSize;
    }

    public void setExtractPageSize(int size) {
        this.extractPageSize = clampInt(size, MIN_PAGE_SIZE, MAX_PAGE_SIZE);
    }

    public int extractPageIntervalSeconds() {
        return extractPageIntervalSeconds;
    }

    public void setExtractPageIntervalSeconds(int seconds) {
        this.extractPageIntervalSeconds = clampInt(seconds, MIN_PAGE_INTERVAL, MAX_PAGE_INTERVAL);
    }

    /** B8-4：撤离点行是否画方向箭头。 */
    public boolean extractShowArrow() {
        return extractShowArrow;
    }

    public void setExtractShowArrow(boolean value) {
        this.extractShowArrow = value;
    }

    /** B8-4：撤离点行是否画水平距离。 */
    public boolean extractShowDistance() {
        return extractShowDistance;
    }

    public void setExtractShowDistance(boolean value) {
        this.extractShowDistance = value;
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
