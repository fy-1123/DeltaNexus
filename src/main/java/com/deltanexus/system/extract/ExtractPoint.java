package com.deltanexus.system.extract;

import com.deltanexus.system.DeltaNexus;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * 单个撤离点定义（0.6.0Beta W3-A，对应方案 §5.1 {@code points.<id>}）。
 *
 * <p>不可变。数据来源是 {@code config/deltanexus/extract/points.json} 的
 * {@code points} 映射，键即撤离点 id。</p>
 *
 * <p>范围判定（{@link #contains(String, double, double, double)}）：</p>
 * <ul>
 *   <li>{@link ExtractShape#BOX} —— 闭区间 AABB，X/Y/Z 都必须在范围内（含 y 轴）；</li>
 *   <li>{@link ExtractShape#CYLINDER} —— 水平距离平方 ≤ {@code radius²}，且
 *       {@code y ∈ [y, y + height]}。</li>
 * </ul>
 */
public final class ExtractPoint {

    /** 缺省维度。 */
    public static final String DEFAULT_DIMENSION = "minecraft:overworld";

    /** 缺省语言键前缀（方案 §10.4：{@code match.extract.<id>}）。 */
    public static final String DISPLAY_KEY_PREFIX = "match.extract.";

    /** 长方形 AABB（闭区间；构造时自动把 min/max 排序，允许 JSON 里写反）。 */
    public record Box(double minX, double minY, double minZ,
                      double maxX, double maxY, double maxZ) {

        public Box {
            double x1 = Math.min(minX, maxX);
            double x2 = Math.max(minX, maxX);
            double y1 = Math.min(minY, maxY);
            double y2 = Math.max(minY, maxY);
            double z1 = Math.min(minZ, maxZ);
            double z2 = Math.max(minZ, maxZ);
            minX = x1;
            maxX = x2;
            minY = y1;
            maxY = y2;
            minZ = z1;
            maxZ = z2;
            // 0.6.10：J 面板记录 A/B 时两点都在脚下，y 会相同 → 盒体高度 0，
            // 既画不出边框也几乎不可能站进去。这里统一补到至少 3 格高，
            // 旧配置无需手工改文件即可恢复。
            if (maxY - minY < 3.0D) {
                maxY = minY + 3.0D;
            }
        }

        /** @return 点是否落在闭区间 AABB 内（含边界与 y 轴）。 */
        public boolean contains(double x, double y, double z) {
            return x >= minX && x <= maxX
                    && y >= minY && y <= maxY
                    && z >= minZ && z <= maxZ;
        }

        /** @return §5.1 形状的 {@code box} JSON。 */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("min_x", minX);
            json.addProperty("min_y", minY);
            json.addProperty("min_z", minZ);
            json.addProperty("max_x", maxX);
            json.addProperty("max_y", maxY);
            json.addProperty("max_z", maxZ);
            return json;
        }

        /**
         * 从 JSON 解析 AABB；六个字段缺一不可。
         *
         * @param json {@code box} 对象（可为 null）
         * @return 解析结果；缺字段 / 坏值时返回 {@code null}
         */
        public static Box fromJson(JsonObject json) {
            if (json == null) {
                return null;
            }
            try {
                Double minX = optionalDouble(json, "min_x");
                Double minY = optionalDouble(json, "min_y");
                Double minZ = optionalDouble(json, "min_z");
                Double maxX = optionalDouble(json, "max_x");
                Double maxY = optionalDouble(json, "max_y");
                Double maxZ = optionalDouble(json, "max_z");
                if (minX == null || minY == null || minZ == null
                        || maxX == null || maxY == null || maxZ == null) {
                    return null;
                }
                return new Box(minX, minY, minZ, maxX, maxY, maxZ);
            } catch (RuntimeException e) {
                return null;
            }
        }
    }

    /** 竖直圆柱：水平圆 + y 高度区间。 */
    public record Cylinder(double x, double y, double z, double radius, double height) {

        public Cylinder {
            // 0.6.10：高度为 0 时范围不可见、也不能站进去；默认补成 16 格。
            radius = Math.max(0.0D, radius);
            height = height <= 0.0D ? 16.0D : Math.max(1.0D, height);
        }

        /** @return 点是否在圆柱内（水平距离平方 ≤ radius²，且 y ∈ [y, y+height]）。 */
        public boolean contains(double px, double py, double pz) {
            double dx = px - x;
            double dz = pz - z;
            return dx * dx + dz * dz <= radius * radius
                    && py >= y && py <= y + height;
        }

        /** @return §5.1 形状的 {@code cylinder} JSON。 */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("x", x);
            json.addProperty("y", y);
            json.addProperty("z", z);
            json.addProperty("radius", radius);
            json.addProperty("height", height);
            return json;
        }

        /**
         * 从 JSON 解析圆柱；五个字段缺一不可。
         *
         * @param json {@code cylinder} 对象（可为 null）
         * @return 解析结果；缺字段 / 坏值时返回 {@code null}
         */
        public static Cylinder fromJson(JsonObject json) {
            if (json == null) {
                return null;
            }
            try {
                Double x = optionalDouble(json, "x");
                Double y = optionalDouble(json, "y");
                Double z = optionalDouble(json, "z");
                Double radius = optionalDouble(json, "radius");
                Double height = optionalDouble(json, "height");
                if (x == null || y == null || z == null || radius == null || height == null) {
                    return null;
                }
                return new Cylinder(x, y, z, radius, height);
            } catch (RuntimeException e) {
                return null;
            }
        }
    }

    private final String id;
    private final String displayNameKey;
    private final String dimension;
    private final ExtractShape shape;
    private final Box box;
    private final Cylinder cylinder;
    private final boolean enabled;
    private final ExtractRequirement requirement;
    private final ExtractTime time;
    private final ExtractSettlementMode settlement;
    private final int maxOpens;

    private ExtractPoint(String id,
                         String displayNameKey,
                         String dimension,
                         ExtractShape shape,
                         Box box,
                         Cylinder cylinder,
                         boolean enabled,
                         ExtractRequirement requirement,
                         ExtractTime time,
                         ExtractSettlementMode settlement,
                         int maxOpens) {
        this.id = id;
        // W14：display_name 一律按字面量保存；旧翻译键（match.extract.* / *.name）在此回退为 id。
        this.displayNameKey = ExtractNames.resolve(displayNameKey, id);
        this.dimension = dimension == null || dimension.trim().isEmpty()
                ? DEFAULT_DIMENSION : dimension.trim();
        this.shape = shape == null ? ExtractShape.BOX : shape;
        this.box = box;
        this.cylinder = cylinder;
        this.enabled = enabled;
        this.requirement = requirement == null ? ExtractRequirement.none() : requirement;
        this.time = time == null ? ExtractTime.defaults() : time;
        this.settlement = settlement == null ? ExtractSettlementMode.STAY : settlement;
        this.maxOpens = Math.max(0, maxOpens);
    }

    /** @return 撤离点 id（即 {@code points} 映射的键）。 */
    public String id() {
        return id;
    }

    /**
     * @return 显示名（W14 起为字面量；旧配置里的 {@code match.extract.*} 键在构造时已回退为 id，可直接显示）
     */
    public String displayNameKey() {
        return displayNameKey;
    }

    /** @return 显示名（同 {@link #displayNameKey()}，语义更直观的别名）。 */
    public String displayName() {
        return displayNameKey;
    }

    /** @return 维度 id（缺省 {@code minecraft:overworld}）。 */
    public String dimension() {
        return dimension;
    }

    /** @return 范围形状。 */
    public ExtractShape shape() {
        return shape;
    }

    /** @return 长方形范围（shape=box 时必非 null）。 */
    public Box box() {
        return box;
    }

    /** @return 圆柱范围（shape=cylinder 时必非 null）。 */
    public Cylinder cylinder() {
        return cylinder;
    }

    /** @return 是否启用。 */
    public boolean enabled() {
        return enabled;
    }

    /** @return 前置需求（永不 null）。 */
    public ExtractRequirement requirement() {
        return requirement;
    }

    /** @return 时间规则（永不 null）。 */
    public ExtractTime time() {
        return time;
    }

    /** @return 结算模式（永不 null）。 */
    public ExtractSettlementMode settlement() {
        return settlement;
    }

    /** @return 本局最多开启次数（{@code <=0} 视为不限）。 */
    public int maxOpens() {
        return maxOpens;
    }

    /**
     * 判定坐标是否落在本撤离点范围内。
     *
     * @param dimensionId 坐标所在维度 id（如 {@code minecraft:overworld}）
     * @param x           坐标 X
     * @param y           坐标 Y
     * @param z           坐标 Z
     * @return 维度一致且在范围内返回 true
     */
    public boolean contains(String dimensionId, double x, double y, double z) {
        if (dimensionId == null) {
            return false;
        }
        if (!dimension.equals(dimensionId.trim())) {
            return false;
        }
        if (Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(z)) {
            return false;
        }
        if (shape == ExtractShape.BOX) {
            return box != null && box.contains(x, y, z);
        }
        if (shape == ExtractShape.CYLINDER) {
            return cylinder != null && cylinder.contains(x, y, z);
        }
        return false;
    }

    /**
     * 便捷重载：直接传 {@link ResourceKey}（维度 id 取 {@code key.location().toString()}）。
     *
     * @param dimensionKey 维度 key（可为 null）
     * @param x            坐标 X
     * @param y            坐标 Y
     * @param z            坐标 Z
     * @return 维度一致且在范围内返回 true
     */
    public boolean contains(ResourceKey<Level> dimensionKey, double x, double y, double z) {
        return dimensionKey != null && contains(dimensionKey.location().toString(), x, y, z);
    }

    /**
     * 从 JSON 解析撤离点（容错，不抛异常）。
     *
     * <p>声明了 {@code shape=box} 却缺少合法 {@code box}（或 {@code cylinder} 同理）时视为
     * 解析失败返回 {@code null}，由上层跳过并 warn。</p>
     *
     * @param id   点位 id（{@code points} 映射的键；可为 null 时尝试读 JSON {@code id}）
     * @param json 点位 JSON（可为 null）
     * @return 解析结果；无法构造时返回 {@code null}
     */
    public static ExtractPoint fromJson(String id, JsonObject json) {
        if (json == null) {
            return null;
        }
        try {
            String pointId = id != null ? id.trim() : "";
            if (pointId.isEmpty()) {
                pointId = strOr(json, "id", "");
            }
            if (pointId.isEmpty()) {
                DeltaNexus.LOGGER.warn("[DN] 撤离点缺少 id，已跳过");
                return null;
            }

            String rawShape = strOr(json, "shape", null);
            ExtractShape shape = rawShape == null ? ExtractShape.BOX : ExtractShape.byId(rawShape);
            if (shape == null) {
                DeltaNexus.LOGGER.warn("[DN] 撤离点 {} 的 shape={} 非法，已跳过", pointId, rawShape);
                return null;
            }

            Box box = Box.fromJson(objOr(json, "box"));
            Cylinder cylinder = Cylinder.fromJson(objOr(json, "cylinder"));
            if (shape == ExtractShape.BOX && box == null) {
                DeltaNexus.LOGGER.warn("[DN] 撤离点 {} 声明 shape=box 但 box 缺失或非法，已跳过", pointId);
                return null;
            }
            if (shape == ExtractShape.CYLINDER && cylinder == null) {
                DeltaNexus.LOGGER.warn("[DN] 撤离点 {} 声明 shape=cylinder 但 cylinder 缺失或非法，已跳过", pointId);
                return null;
            }

            String rawSettlement = strOr(json, "settlement", null);
            ExtractSettlementMode settlement = rawSettlement == null
                    ? ExtractSettlementMode.STAY : ExtractSettlementMode.byId(rawSettlement);
            if (settlement == null) {
                DeltaNexus.LOGGER.warn("[DN] 撤离点 {} 的 settlement={} 非法，已跳过", pointId, rawSettlement);
                return null;
            }

            return new ExtractPoint(
                    pointId,
                    strOr(json, "display_name", null),
                    strOr(json, "dimension", DEFAULT_DIMENSION),
                    shape,
                    box,
                    cylinder,
                    boolOr(json, "enabled", true),
                    ExtractRequirement.fromJson(objOr(json, "requirement")),
                    ExtractTime.fromJson(json),
                    settlement,
                    intOr(json, "max_opens", 1));
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 撤离点 {} 解析失败，已跳过：{}", id, e.toString());
            return null;
        }
    }

    /**
     * 生成一份「出厂默认」撤离点 JSON（管理命令 {@code create} 用；测试也用它造最小合法点）。
     *
     * @param id 撤离点 id
     * @return §5.1 形状的默认点位 JSON
     */
    public static JsonObject defaultJson(String id) {
        String safeId = id == null ? "" : id.trim();
        JsonObject json = new JsonObject();
        json.addProperty("display_name", ExtractNames.defaultName(safeId));
        json.addProperty("dimension", DEFAULT_DIMENSION);
        json.addProperty("shape", ExtractShape.BOX.id());
        JsonObject box = new JsonObject();
        box.addProperty("min_x", 0.0D);
        box.addProperty("min_y", 64.0D);
        box.addProperty("min_z", 0.0D);
        box.addProperty("max_x", 10.0D);
        box.addProperty("max_y", 70.0D);
        box.addProperty("max_z", 10.0D);
        json.add("box", box);
        json.addProperty("enabled", true);
        json.add("requirement", ExtractRequirement.none().toJson());
        json.add("time", ExtractTime.defaults().toJson());
        json.addProperty("settlement", ExtractSettlementMode.STAY.id());
        json.addProperty("max_opens", 1);
        return json;
    }

    /**
     * @param id 撤离点 id
     * @return 出厂默认点位的解析结果（id 非法时为 null）
     */
    public static ExtractPoint factoryDefault(String id) {
        return fromJson(id, defaultJson(id));
    }

    /**
     * @return §5.1 形状的点位 JSON（{@code points.<id>} 的值，不含 id 字段）
     */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("display_name", displayNameKey);
        json.addProperty("dimension", dimension);
        json.addProperty("shape", shape.id());
        if (box != null) {
            json.add("box", box.toJson());
        }
        if (cylinder != null) {
            json.add("cylinder", cylinder.toJson());
        }
        json.addProperty("enabled", enabled);
        json.add("requirement", requirement.toJson());
        json.add("time", time.toJson());
        json.addProperty("settlement", settlement.id());
        json.addProperty("max_opens", maxOpens);
        return json;
    }

    @Override
    public String toString() {
        return "ExtractPoint{id=" + id + ", dimension=" + dimension + ", shape=" + shape.id()
                + ", enabled=" + enabled + ", mode=" + requirement.mode().id()
                + ", settlement=" + settlement.id() + '}';
    }

    // ------------------------------------------------------------------
    // JSON 容错工具
    // ------------------------------------------------------------------

    private static Double optionalDouble(JsonObject json, String key) {
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()
                    && element.getAsJsonPrimitive().isNumber()) {
                return element.getAsDouble();
            }
        } catch (RuntimeException ignored) {
            // 容错：坏值按缺失处理
        }
        return null;
    }

    private static JsonObject objOr(JsonObject json, String key) {
        if (json == null) {
            return null;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonObject()) {
                return element.getAsJsonObject();
            }
        } catch (RuntimeException ignored) {
            // 容错：坏类型按缺失处理
        }
        return null;
    }

    private static String strOr(JsonObject json, String key, String fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()
                    && element.getAsJsonPrimitive().isString()) {
                String value = element.getAsString().trim();
                if (!value.isEmpty()) {
                    return value;
                }
            }
        } catch (RuntimeException ignored) {
            // 容错：坏值返回 fallback
        }
        return fallback;
    }

    private static int intOr(JsonObject json, String key, int fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()
                    && element.getAsJsonPrimitive().isNumber()) {
                return element.getAsInt();
            }
        } catch (RuntimeException ignored) {
            // 容错：坏值返回 fallback
        }
        return fallback;
    }

    private static boolean boolOr(JsonObject json, String key, boolean fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            JsonElement element = json.get(key);
            if (element != null && element.isJsonPrimitive()
                    && element.getAsJsonPrimitive().isBoolean()) {
                return element.getAsBoolean();
            }
        } catch (RuntimeException ignored) {
            // 容错：坏值返回 fallback
        }
        return fallback;
    }
}
