package com.deltanexus.system.grid;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.ConfigPaths;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 格式背包「类」配置（2.0.3Alpha）：每个物品可归属一个「类」，每个类有独立的背景颜色，
 * 网格中跨格物品的背景墙按所属类着色（未配置类的物品使用默认灰色）。
 *
 * <p>配置文件：{@code config/deltanexus/grid/grid_classes.json}
 * （路径由 {@link ConfigPaths} 提供，旧扁平位置首次启动自动迁移并备份）。</p>
 * <pre>{@code
 * {
 *   "classes": { "common": [92,96,104], "rare": [52,110,190], "epic": [150,86,210,180] },
 *   "items": { "minecraft:diamond": "rare" },
 *   "search_seconds": { "common": 0.4, "rare": 0.8, "epic": 1.2, "legendary": 1.8 }
 * }
 * }</pre>
 *
 * <p>颜色为 {@code [R,G,B]} 或 {@code [R,G,B,A]}（2.0.4Alpha 新增透明度，缺省 A=255 不透明）；
 * 也支持 {@code "#RRGGBB"} / {@code "#RRGGBBAA"}。</p>
 *
 * <p>W21：{@code search_seconds} 是「类 → 战利品单格揭示秒数」（用户 m05417 要求「按物品稀有度，
 * 可以支持格式背包 grid 的物品类 class 里面加个对应属性」）。它<b>单独一个键</b>，不塞进
 * {@code classes} 的数组里——后者是 {@code [R,G,B,A]} 颜色语义，混进数字会破坏现有颜色解析。
 * 空表不写盘，保持旧文件字节等价。</p>
 *
 * <p>2.0.3Alpha：指令（/dn grid class/setclass）与通用配置编辑器管理；修改后随
 * {@code SyncGridSizesPacket} 同步客户端（运行时覆盖，渲染一致）。</p>
 *
 * <p>2.0.7Alpha 重构：配置文件为空/损坏时自动重建默认类（旧实现会静默留下空表，
 * 导致「类必须存在」校验失败、类背景不生效）；新增 {@link #isClassed(ItemStack)}
 * 显式判定物品是否命中类配置，渲染侧不再依赖 {@code bgOf(...) != DEFAULT_BG}
 * 的数组引用比较。</p>
 */
public class GridClassConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH =
            ConfigPaths.standard().resolve(ConfigPaths.Module.GRID, "grid_classes.json");

    /** 缺省透明度（不透明）。 */
    private static final int DEFAULT_ALPHA = 255;

    /** 类名 -> RGB 或 RGBA。 */
    private static final Map<String, int[]> CLASSES = new LinkedHashMap<>();
    /** 物品 -> 类名。 */
    private static final Map<String, String> ITEM_CLASS = new LinkedHashMap<>();
    /** 类名 -> 战利品单格揭示时长（秒）。 */
    private static final Map<String, Double> SEARCH_SECONDS = new LinkedHashMap<>();
    /** 是否启用「按类时长」（W22，用户 m06309）：false = 全部走兜底时长。 */
    private static boolean searchClassSecondsEnabled = true;
    /** 兜底单格时长（秒，W22 可配置）：类没配时长 / 未启用类时长 / 物品没配类时用它。 */
    private static double searchDefaultSeconds = 0.5D;
    /** 客户端运行时覆盖（来自服务端同步包）。 */
    private static final Map<String, int[]> RUNTIME_CLASSES = new LinkedHashMap<>();
    private static final Map<String, String> RUNTIME_ITEM_CLASS = new LinkedHashMap<>();

    /** 默认背景（未配置类的物品）。 */
    public static final int[] DEFAULT_BG = {0xFFB0B0B0, 0xFFC6C6C6, 0xFF373737};

    /** 未配置类 / 类没配时长时，战利品单格揭示的兜底秒数。 */
    public static final double DEFAULT_SEARCH_SECONDS = 0.5D;

    /** 单格时长下限（秒）：低于该值按该值算，避免瞬间刷完看不出过程。 */
    public static final double MIN_SEARCH_SECONDS = 0.05D;

    /** 单格时长上限（秒）：防呆，填 999 等于整箱永远揭不完。 */
    public static final double MAX_SEARCH_SECONDS = 30.0D;

    private GridClassConfig() {
    }

    public static void load() {
        if (Files.exists(PATH)) {
            try {
                String raw = Files.readString(PATH);
                // 2.0.7Alpha：空文件/纯空白视为未初始化 -> 重建默认类（旧实现留下空表）
                if (raw == null || raw.isBlank()) {
                    generateDefaults();
                    save();
                    return;
                }
                readInto(CLASSES, ITEM_CLASS);
            } catch (Exception e) {
                DeltaNexus.LOGGER.warn("[DN] 格式背包类配置读取失败，重建默认: {}", e.getMessage());
                generateDefaults();
                save();
            }
        } else {
            generateDefaults();
            save();
        }
    }

    private static void readInto(Map<String, int[]> classes, Map<String, String> itemClass) {
        try {
            // 2.0.7Alpha：先解析到临时表，成功后再整体替换，避免解析失败清空已有配置
            JsonObject root = com.google.gson.JsonParser.parseString(Files.readString(PATH)).getAsJsonObject();
            Map<String, int[]> parsedClasses = new LinkedHashMap<>();
            Map<String, String> parsedItems = new LinkedHashMap<>();
            Map<String, Double> parsedSeconds = new LinkedHashMap<>();
            if (root.has("classes") && root.get("classes").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("classes").entrySet()) {
                    int[] rgb = parseColor(e.getValue());
                    if (rgb != null) {
                        parsedClasses.put(e.getKey(), rgb);
                    }
                }
            }
            if (root.has("items") && root.get("items").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("items").entrySet()) {
                    parsedItems.put(e.getKey(), e.getValue().getAsString());
                }
            }
            // 战利品单格时长：独立键，不污染 classes 的 [R,G,B,A] 语义
            if (root.has("search_seconds") && root.getAsJsonObject("search_seconds").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("search_seconds").entrySet()) {
                    try {
                        double seconds = e.getValue().getAsDouble();
                        parsedSeconds.put(e.getKey(), clampSeconds(seconds));
                    } catch (Exception ignored) {
                    }
                }
            }
            // W22（用户 m06309）：类时长开关 + 兜底时长。缺省视为「启用 + 0.5 秒」。
            boolean parsedEnabled = true;
            double parsedDefault = DEFAULT_SEARCH_SECONDS;
            if (root.has("search_enabled")) {
                try {
                    parsedEnabled = root.get("search_enabled").getAsBoolean();
                } catch (Exception ignored) {
                }
            }
            if (root.has("search_default_seconds")) {
                try {
                    parsedDefault = clampSeconds(root.get("search_default_seconds").getAsDouble());
                } catch (Exception ignored) {
                }
            }
            classes.clear();
            itemClass.clear();
            classes.putAll(parsedClasses);
            itemClass.putAll(parsedItems);
            synchronized (SEARCH_SECONDS) {
                SEARCH_SECONDS.clear();
                SEARCH_SECONDS.putAll(parsedSeconds);
                searchClassSecondsEnabled = parsedEnabled;
                searchDefaultSeconds = parsedDefault;
            }
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 格式背包类配置解析失败: {}", e.getMessage());
        }
    }

    /** 夹取单格时长到 [{@link #MIN_SEARCH_SECONDS}, {@link #MAX_SEARCH_SECONDS}]。 */
    private static double clampSeconds(double seconds) {
        if (Double.isNaN(seconds)) {
            return DEFAULT_SEARCH_SECONDS;
        }
        return Math.max(MIN_SEARCH_SECONDS, Math.min(MAX_SEARCH_SECONDS, seconds));
    }

    private static int[] parseColor(JsonElement el) {
        try {
            if (el.isJsonArray() && el.getAsJsonArray().size() >= 3) {
                JsonArray a = el.getAsJsonArray();
                int r = clamp(a.get(0).getAsInt());
                int g = clamp(a.get(1).getAsInt());
                int b = clamp(a.get(2).getAsInt());
                if (a.size() >= 4) {
                    return new int[]{r, g, b, clamp(a.get(3).getAsInt())};
                }
                return new int[]{r, g, b};
            }
            if (el.isJsonPrimitive() && el.getAsString().startsWith("#")) {
                String hex = el.getAsString().substring(1);
                if (hex.length() == 8) {
                    long v = Long.parseLong(hex, 16);
                    return new int[]{(int) ((v >> 24) & 0xFF), (int) ((v >> 16) & 0xFF),
                            (int) ((v >> 8) & 0xFF), (int) (v & 0xFF)};
                }
                int rgb = Integer.parseInt(hex, 16);
                return new int[]{(rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF};
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    /** 当前内存配置的 JSON 形态（配置页默认骨架用）。 */
    public static synchronized JsonObject toJson() {
        try {
            JsonElement parsed = GSON.fromJson(toJsonString(), JsonElement.class);
            if (parsed != null && parsed.isJsonObject()) {
                return parsed.getAsJsonObject();
            }
        } catch (Exception ignored) {
            // 回落到空对象：调用方只是要一份骨架
        }
        return new JsonObject();
    }

    public static void save() {
        try {
            Files.createDirectories(PATH.getParent());
            Files.writeString(PATH, toJsonString());
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN] 格式背包类配置写入失败: {}", e.getMessage());
        }
    }

    private static String toJsonString() {
        JsonObject root = new JsonObject();
        JsonObject classes = new JsonObject();
        for (Map.Entry<String, int[]> e : CLASSES.entrySet()) {
            int[] v = e.getValue();
            JsonArray c = new JsonArray();
            c.add(v[0]);
            c.add(v[1]);
            c.add(v[2]);
            if (v.length >= 4) {
                c.add(v[3]);
            }
            classes.add(e.getKey(), c);
        }
        root.add("classes", classes);
        JsonObject items = new JsonObject();
        for (Map.Entry<String, String> e : ITEM_CLASS.entrySet()) {
            items.addProperty(e.getKey(), e.getValue());
        }
        root.add("items", items);
        // 战利品单格时长（类 → 秒）。空表不写，保持旧文件字节等价。
        synchronized (SEARCH_SECONDS) {
            if (!SEARCH_SECONDS.isEmpty()) {
                JsonObject seconds = new JsonObject();
                for (Map.Entry<String, Double> e : SEARCH_SECONDS.entrySet()) {
                    seconds.addProperty(e.getKey(), e.getValue());
                }
                root.add("search_seconds", seconds);
            }
            // W22（用户 m06309）：开关与兜底时长只在非默认值时才写，保持旧文件字节等价
            if (!searchClassSecondsEnabled) {
                root.addProperty("search_enabled", false);
            }
            if (Math.abs(searchDefaultSeconds - DEFAULT_SEARCH_SECONDS) > 1.0E-6D) {
                root.addProperty("search_default_seconds", searchDefaultSeconds);
            }
        }
        return GSON.toJson(root);
    }

    private static void generateDefaults() {
        CLASSES.put("common", new int[]{92, 96, 104});
        CLASSES.put("rare", new int[]{52, 110, 190});
        CLASSES.put("epic", new int[]{150, 86, 210});
        CLASSES.put("legendary", new int[]{214, 158, 60});
        // 战利品单格揭示时长：越稀有摸得越久（PhatLoots 的 quality_speeds 手感）。
        synchronized (SEARCH_SECONDS) {
            SEARCH_SECONDS.clear();
            SEARCH_SECONDS.put("common", 0.4D);
            SEARCH_SECONDS.put("rare", 0.8D);
            SEARCH_SECONDS.put("epic", 1.2D);
            SEARCH_SECONDS.put("legendary", 1.8D);
            searchClassSecondsEnabled = true;
            searchDefaultSeconds = DEFAULT_SEARCH_SECONDS;
        }
    }

    // ------------------------------------------------------------------
    // 查询（渲染用；运行时覆盖优先）
    // ------------------------------------------------------------------

    /** 物品是否命中类配置（已归属类且类颜色可解析）。渲染侧以此判定是否绘制类色墙。 */
    public static boolean isClassed(ItemStack stack) {
        String cls = itemClassOf(stack);
        if (cls == null) {
            return false;
        }
        return RUNTIME_CLASSES.containsKey(cls) || CLASSES.containsKey(cls);
    }

    /** 物品背景色 {底暗, 底亮, 边框}（按所属类；未配置类用默认灰）。含透明度（缺省不透明）。 */
    public static int[] bgOf(ItemStack stack) {
        String cls = itemClassOf(stack);
        int[] rgb = cls != null ? (RUNTIME_CLASSES.containsKey(cls) ? RUNTIME_CLASSES.get(cls)
                : CLASSES.get(cls)) : null;
        if (rgb == null) {
            return DEFAULT_BG;
        }
        int alpha = rgb.length >= 4 ? clamp(rgb[3]) : DEFAULT_ALPHA;
        int light = (alpha << 24) | (rgb[0] << 16) | (rgb[1] << 8) | rgb[2];
        // 底暗/边框由亮色微调（保持立体感）
        int dark = (alpha << 24) | ((rgb[0] * 3 / 4) << 16) | ((rgb[1] * 3 / 4) << 8) | (rgb[2] * 3 / 4);
        int border = (alpha << 24) | ((rgb[0] / 2) << 16) | ((rgb[1] / 2) << 8) | (rgb[2] / 2);
        return new int[]{dark, light, border};
    }

    /** 物品所属类名（未配置返回 null）。 */
    public static String itemClassOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (key == null) {
            return null;
        }
        String cls = RUNTIME_ITEM_CLASS.get(key.toString());
        if (cls == null) {
            cls = ITEM_CLASS.get(key.toString());
        }
        return cls;
    }

    // ------------------------------------------------------------------
    // 战利品单格揭示时长（按物品所属类；未配类回落默认值）
    // ------------------------------------------------------------------

    /**
     * 该物品在战利品容器里被揭示时占用的单格时长（秒）。
     *
     * <p>用户 m05417：「按物品稀有度然后可以支持格式背包 grid 的物品类 class 里面加个对应属性」——
     * 因此时长挂在 {@code grid_classes.json} 的 {@code search_seconds} 上，按物品所属类取值。</p>
     *
     * <p><b>W22（用户 m06309）</b>：优先级可调 ——</p>
     * <ul>
     *   <li>{@code search_enabled}（默认 {@code true}）<b>启用</b>：先取物品所属类的
     *       {@code search_seconds}；<b>类没配时长不秒搜</b>，回落到 {@link #searchDefaultSeconds()}；</li>
     *   <li>{@code search_enabled = false}：不看类，全部走 {@link #searchDefaultSeconds()}。</li>
     * </ul>
     *
     * @param stack 物品堆（null / 空 → 兜底值）
     * @return 单格秒数（已夹到 [{@link #MIN_SEARCH_SECONDS}, {@link #MAX_SEARCH_SECONDS}]）
     */
    public static double searchSecondsOf(ItemStack stack) {
        if (!searchClassSecondsEnabled) {
            return searchDefaultSeconds();
        }
        String cls = itemClassOf(stack);
        if (cls == null) {
            return searchDefaultSeconds();
        }
        synchronized (SEARCH_SECONDS) {
            Double seconds = SEARCH_SECONDS.get(cls);
            return seconds == null ? searchDefaultSeconds() : clampSeconds(seconds);
        }
    }

    /**
     * 类名对应的单格时长（秒）。
     *
     * @param className 类名（null / 空白 → 兜底值）
     * @return 单格秒数（已夹取；未启用类时长时恒为兜底值）
     */
    public static double searchSecondsOfClass(String className) {
        if (!searchClassSecondsEnabled || className == null || className.isBlank()) {
            return searchDefaultSeconds();
        }
        synchronized (SEARCH_SECONDS) {
            Double seconds = SEARCH_SECONDS.get(className.trim());
            return seconds == null ? searchDefaultSeconds() : clampSeconds(seconds);
        }
    }

    /** @return 兜底单格时长（秒，已夹取）；W22 可配置，见 {@link #setSearchDefaultSeconds} */
    public static double searchDefaultSeconds() {
        synchronized (SEARCH_SECONDS) {
            return clampSeconds(searchDefaultSeconds);
        }
    }

    /** @return 是否启用「按类时长」 */
    public static boolean searchClassSecondsEnabled() {
        synchronized (SEARCH_SECONDS) {
            return searchClassSecondsEnabled;
        }
    }

    /**
     * 设置是否启用「按类时长」（W22，用户 m06309）。
     *
     * @param enabled true = 先类后兜底；false = 全部走兜底
     * @return 是否真的发生了变化（同值返回 false 不写盘）
     */
    public static synchronized boolean setSearchClassSecondsEnabled(boolean enabled) {
        synchronized (SEARCH_SECONDS) {
            if (searchClassSecondsEnabled == enabled) {
                return false;
            }
            searchClassSecondsEnabled = enabled;
        }
        save();
        return true;
    }

    /**
     * 设置兜底单格时长（秒，W22 可配置）。
     *
     * @param seconds 秒数（已夹取）
     * @return 是否真的发生了变化（同值返回 false 不写盘）
     */
    public static synchronized boolean setSearchDefaultSeconds(double seconds) {
        double clamped = clampSeconds(seconds);
        synchronized (SEARCH_SECONDS) {
            if (Math.abs(searchDefaultSeconds - clamped) <= 1.0E-6D) {
                return false;
            }
            searchDefaultSeconds = clamped;
        }
        save();
        return true;
    }

    /**
     * 设置类的单格时长（类必须已存在）。
     *
     * @param className 类名
     * @param seconds   秒数（已夹取；{@code <= 0} 视为删除该类的时长配置）
     * @return 是否写入
     */
    public static synchronized boolean setSearchSeconds(String className, double seconds) {
        if (className == null || className.isBlank() || !CLASSES.containsKey(className.trim())) {
            return false;
        }
        synchronized (SEARCH_SECONDS) {
            if (seconds <= 0.0D) {
                if (SEARCH_SECONDS.remove(className.trim()) == null) {
                    return false;
                }
            } else {
                SEARCH_SECONDS.put(className.trim(), clampSeconds(seconds));
            }
        }
        save();
        return true;
    }

    /** 全部类的单格时长（类名 -> 秒）。 */
    public static LinkedHashMap<String, Double> allSearchSeconds() {
        synchronized (SEARCH_SECONDS) {
            return new LinkedHashMap<>(SEARCH_SECONDS);
        }
    }

    // ------------------------------------------------------------------
    // 管理（服务端：指令 / Web）
    // ------------------------------------------------------------------

    /** 设置类颜色（不存在则创建，不透明）。 */
    public static synchronized boolean setClass(String name, int r, int g, int b) {
        return setClass(name, r, g, b, DEFAULT_ALPHA);
    }

    /** 设置类颜色（不存在则创建）。{@code a < 255} 时写入 4 分量 RGBA，否则写 3 分量 RGB。 */
    public static synchronized boolean setClass(String name, int r, int g, int b, int a) {
        if (name == null || name.isBlank()) {
            return false;
        }
        int alpha = clamp(a);
        CLASSES.put(name.trim(), alpha >= DEFAULT_ALPHA
                ? new int[]{clamp(r), clamp(g), clamp(b)}
                : new int[]{clamp(r), clamp(g), clamp(b), alpha});
        save();
        return true;
    }

    /** 删除类（物品归属与单格时长一并清除）。 */
    public static synchronized boolean removeClass(String name) {
        if (name == null || name.isBlank() || CLASSES.remove(name.trim()) == null) {
            return false;
        }
        ITEM_CLASS.entrySet().removeIf(e -> e.getValue().equals(name.trim()));
        synchronized (SEARCH_SECONDS) {
            SEARCH_SECONDS.remove(name.trim());
        }
        save();
        return true;
    }

    /** 设置物品所属类（类必须存在）。 */
    public static synchronized boolean setItemClass(String itemId, String className) {
        if (itemId == null || itemId.isBlank() || className == null || className.isBlank()
                || !CLASSES.containsKey(className.trim())
                || ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(itemId.trim())) == null) {
            return false;
        }
        ITEM_CLASS.put(itemId.trim(), className.trim());
        save();
        return true;
    }

    /** 移除物品所属类。 */
    public static synchronized boolean unsetItemClass(String itemId) {
        if (itemId == null || itemId.isBlank() || ITEM_CLASS.remove(itemId.trim()) == null) {
            return false;
        }
        save();
        return true;
    }

    /** 全部类（名称 -> RGB）。 */
    public static synchronized LinkedHashMap<String, int[]> allClasses() {
        return new LinkedHashMap<>(CLASSES);
    }

    /** 全部物品归属（物品 -> 类名）。 */
    public static synchronized LinkedHashMap<String, String> allItemClasses() {
        return new LinkedHashMap<>(ITEM_CLASS);
    }

    /** 2.0.3Alpha：应用客户端运行时覆盖（服务端同步包）。 */
    public static synchronized void applyRuntime(Map<String, int[]> classes, Map<String, String> itemClass) {
        RUNTIME_CLASSES.clear();
        RUNTIME_ITEM_CLASS.clear();
        if (classes != null) {
            RUNTIME_CLASSES.putAll(classes);
        }
        if (itemClass != null) {
            RUNTIME_ITEM_CLASS.putAll(itemClass);
        }
    }
}
