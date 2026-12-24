package com.deltanexus.system.match.core;

import com.deltanexus.system.common.JsonReads;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.Objects;

/**
 * 单个战局定义的不可变配置。
 *
 * <p>来源：{@code config/deltanexus/matches.json} 的一条记录（W2 负责读写配置，W1 只提供
 * {@link #fromJson(JsonObject)} 解析）。所有字段在构造后不可变；{@code spawnX/Y/Z/Yaw/Pitch}
 * 供 {@link FixedMatchWorldProvider} 传送使用。</p>
 *
 * <p>线程模型：不可变对象，可被任意线程读取。</p>
 *
 * <p>扩展性：本类刻意不加 {@code final}，W2 的玩法子类（如爆破/突袭专属字段）可以
 * {@code extends MatchDefinition} 并调用 {@link #MatchDefinition(String, String, MatchType, boolean,
 * String, int, int, int, long, double, double, double, float, float)} 全参构造器；W1 只解析公共字段。</p>
 */
public class MatchDefinition {

    private final String id;
    private final String displayNameKey;
    private final MatchType type;
    private final boolean enabled;
    private final String dimension;
    private final int minPlayers;
    private final int maxPlayers;
    private final int teamSize;
    private final long durationSeconds;
    private final double spawnX;
    private final double spawnY;
    private final double spawnZ;
    private final float spawnYaw;
    private final float spawnPitch;

    /** 战局物理范围（B13-C）；null = 没配。 */
    @Nullable
    private final Bounds bounds;

    /**
     * 战局的物理地图范围（B13-C，用户 m18615「管理员还需要配置战局的范围」+ m18653
     * 「不是，战局的物理地图范围，长方体对角坐标」）。
     *
     * <p>语义：<b>源世界里那块已经建好的地</b>——管理员在世界里搭好一张图，然后用两个对角坐标
     * 圈住它。多实例开启时，这个长方体被整块复制到模组自建的空维度里，每局占一格，
     * 格子边界之间至少留 {@code match/global.json → world.min_spacing}（默认 1024）格。</p>
     *
     * <p>坐标在构造时<b>规范化成 min/max 顺序</b>（管理员把两个对角填反了不应该导致复制出空区域），
     * 并把 {@code minY} 夹到 {@link #MIN_Y} 以上、{@code maxY} 夹到 {@link #MAX_Y} 以下——
     * 世界高度之外没有方块，复制过去也只是浪费 tick 预算。</p>
     *
     * <p>{@code null} 表示「这个战局没有配范围」——此时多实例无法复制，只能留在源世界跑
     * （{@link FixedMatchWorldProvider}）。</p>
     *
     * @param minX 长方体 X 最小角（含）
     * @param minY 长方体 Y 最小角（含）
     * @param minZ 长方体 Z 最小角（含）
     * @param maxX 长方体 X 最大角（含）
     * @param maxY 长方体 Y 最大角（含）
     * @param maxZ 长方体 Z 最大角（含）
     */
    public record Bounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

        /** 复制范围允许的最低 Y（世界底部）。 */
        public static final int MIN_Y = -64;

        /** 复制范围允许的最高 Y（世界顶部下方一格）。 */
        public static final int MAX_Y = 319;

        /** 单个战局复制范围的体积上限（方块数）——防止管理员手滑圈住整个世界把服务器拖死。 */
        public static final long MAX_VOLUME = 8_000_000L;

        /** 紧凑构造器：规范化 min/max 顺序并夹 Y 范围。 */
        public Bounds {
            int x1 = Math.min(minX, maxX);
            int x2 = Math.max(minX, maxX);
            int y1 = Math.min(minY, maxY);
            int y2 = Math.max(minY, maxY);
            int z1 = Math.min(minZ, maxZ);
            int z2 = Math.max(minZ, maxZ);
            minX = x1;
            maxX = x2;
            minY = Math.max(MIN_Y, y1);
            maxY = Math.min(MAX_Y, y2);
            minZ = z1;
            maxZ = z2;
        }

        /** @return X 方向跨度（方块数，含两端）。 */
        public int sizeX() {
            return maxX - minX + 1;
        }

        /** @return Y 方向跨度（方块数，含两端）。 */
        public int sizeY() {
            return maxY - minY + 1;
        }

        /** @return Z 方向跨度（方块数，含两端）。 */
        public int sizeZ() {
            return maxZ - minZ + 1;
        }

        /** @return 总体积（方块数）；{@link #MAX_VOLUME} 之外的配置在解析期就会被拒。 */
        public long volume() {
            return (long) sizeX() * sizeY() * sizeZ();
        }

        /**
         * @return 是否只是单点选区（只有一个方块）。
         *
         * <p>面板「改坐标」在还没有边界时只先记一个角，不再把 1×1×1 的退化边界落盘；
         * 但老配置与手改 JSON 里仍可能留着这种值——拿来铺空维度战局会把玩家送进虚空
         * （2026-12-20 反馈 2 期第 1 条），所以选择提供者与复制时都要再拦一次。</p>
         */
        public boolean isSingleBlock() {
            return sizeX() == 1 && sizeY() == 1 && sizeZ() == 1;
        }

        /**
         * 把源世界里的坐标映射到本实例格子内的坐标。
         *
         * @param x 源世界 X
         * @param y 源世界 Y
         * @param z 源世界 Z
         * @param originX 本实例格子原点 X
         * @param originZ 本实例格子原点 Z
         * @return 目标坐标 {@code {x', y', z'}}（Y 不变，因为空维度的 Y 范围与源世界一致）
         */
        public int[] mapTo(int x, int y, int z, int originX, int originZ) {
            return new int[]{originX + (x - minX), y, originZ + (z - minZ)};
        }

        /**
         * @return 是否包含给定坐标
         */
        public boolean contains(int x, int y, int z) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }

        /**
         * 从 JSON 解析范围。支持两种写法：
         * <ul>
         *   <li>{@code "bounds": {"min": [x,y,z], "max": [x,y,z]}}（推荐，与选区工具一致）</li>
         *   <li>{@code "bounds": {"min_x": 0, "min_y": 0, ..., "max_z": 100}}（扁平，便于手改）</li>
         * </ul>
         *
         * @param json 战局定义 JSON（可为 null）
         * @return 解析出的范围；字段缺失、体积超限或体积为 0 时返回 null（不抛异常）
         */
        @Nullable
        public static Bounds fromJson(@Nullable JsonObject json) {
            if (json == null || !json.has("bounds") || !json.get("bounds").isJsonObject()) {
                return null;
            }
            JsonObject bounds = json.getAsJsonObject("bounds");
            int[] min = readTriple(bounds, "min");
            int[] max = readTriple(bounds, "max");
            if (min == null || max == null) {
                // 回退扁平写法
                if (!bounds.has("min_x") && !bounds.has("max_x")) {
                    return null;
                }
                min = new int[]{JsonReads.intOr(bounds, "min_x", 0),
                        JsonReads.intOr(bounds, "min_y", 0),
                        JsonReads.intOr(bounds, "min_z", 0)};
                max = new int[]{JsonReads.intOr(bounds, "max_x", 0),
                        JsonReads.intOr(bounds, "max_y", 0),
                        JsonReads.intOr(bounds, "max_z", 0)};
            }
            Bounds result = new Bounds(min[0], min[1], min[2], max[0], max[1], max[2]);
            if (result.volume() <= 0L || result.volume() > MAX_VOLUME) {
                return null;
            }
            return result;
        }

        /** @return {@code [x,y,z]}；字段缺失或长度不足时返回 null。 */
        @Nullable
        private static int[] readTriple(JsonObject parent, String key) {
            if (!parent.has(key) || !parent.get(key).isJsonArray()) {
                return null;
            }
            var array = parent.getAsJsonArray(key);
            if (array.size() < 3) {
                return null;
            }
            try {
                return new int[]{array.get(0).getAsInt(), array.get(1).getAsInt(), array.get(2).getAsInt()};
            } catch (RuntimeException e) {
                return null;
            }
        }

        /**
         * @return 写回 JSON 用的对象。
         *
         * <p>★ 用六个扁平整数（{@code min_x} … {@code max_z}）而不是 {@code min}/{@code max}
         * 两个数组：配置编辑器（{@code CfgSchemas.raid()} 的 {@code bounds} 组）按扁平键声明字段，
         * 写出形状与 schema 不一致的话，编辑器里改一格就整批保存被拒。</p>
         */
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
    }

    private MatchDefinition(Builder builder) {
        this(builder.id, builder.displayNameKey, builder.type, builder.enabled, builder.dimension,
                builder.minPlayers, builder.maxPlayers, builder.teamSize, builder.durationSeconds,
                builder.spawnX, builder.spawnY, builder.spawnZ, builder.spawnYaw, builder.spawnPitch,
                builder.bounds);
    }

    /**
     * 全参构造器，供 {@link Builder#build()} 与 W2 玩法子类复用（子类在自己的构造器里
     * {@code super(...)} 后追加字段）。
     *
     * @param id              定义 id（trim 后不能为空）
     * @param displayNameKey  展示名（<b>W13 起写用户可读字面量</b>；null/空白回退为 id）
     * @param type            玩法类型（不能为 null）
     * @param enabled         是否允许加入
     * @param dimension       传送目标维度（不能为 null/空白）
     * @param minPlayers      最少人数（>= 1）
     * @param maxPlayers      人数上限（>= minPlayers）
     * @param teamSize        每队人数（< 1 按 1 处理）
     * @param durationSeconds 一局时长秒（<= 0 抛异常）
     * @param spawnX          出生点 X
     * @param spawnY          出生点 Y
     * @param spawnZ          出生点 Z
     * @param spawnYaw        出生点 yaw
     * @param spawnPitch      出生点 pitch
     * @param bounds          战局物理范围（可为 null，表示没有配范围、只能留在源世界）
     * @throws IllegalArgumentException id/type/dimension/人数/时长任一不合法时
     */
    protected MatchDefinition(String id, String displayNameKey, MatchType type, boolean enabled,
                              String dimension, int minPlayers, int maxPlayers, int teamSize,
                              long durationSeconds, double spawnX, double spawnY, double spawnZ,
                              float spawnYaw, float spawnPitch, @Nullable Bounds bounds) {
        validate(id, type, minPlayers, maxPlayers, durationSeconds, dimension);
        this.id = id.trim();
        String key = displayNameKey == null ? null : displayNameKey.trim();
        this.displayNameKey = (key == null || key.isEmpty()) ? this.id : key;
        this.type = type;
        this.enabled = enabled;
        this.dimension = dimension.trim();
        this.minPlayers = minPlayers;
        this.maxPlayers = maxPlayers;
        this.teamSize = Math.max(1, teamSize);
        this.durationSeconds = durationSeconds;
        this.spawnX = spawnX;
        this.spawnY = spawnY;
        this.spawnZ = spawnZ;
        this.spawnYaw = spawnYaw;
        this.spawnPitch = spawnPitch;
        this.bounds = bounds;
    }

    /**
     * 兼容重载：不带范围的老签名（B13-C 之前的子类调用点）。
     *
     * @param id              定义 id
     * @param displayNameKey  展示名
     * @param type            玩法类型
     * @param enabled         是否允许加入
     * @param dimension       传送目标维度
     * @param minPlayers      最少人数
     * @param maxPlayers      人数上限
     * @param teamSize        每队人数
     * @param durationSeconds 一局时长秒
     * @param spawnX          出生点 X
     * @param spawnY          出生点 Y
     * @param spawnZ          出生点 Z
     * @param spawnYaw        出生点 yaw
     * @param spawnPitch      出生点 pitch
     */
    protected MatchDefinition(String id, String displayNameKey, MatchType type, boolean enabled,
                              String dimension, int minPlayers, int maxPlayers, int teamSize,
                              long durationSeconds, double spawnX, double spawnY, double spawnZ,
                              float spawnYaw, float spawnPitch) {
        this(id, displayNameKey, type, enabled, dimension, minPlayers, maxPlayers, teamSize,
                durationSeconds, spawnX, spawnY, spawnZ, spawnYaw, spawnPitch, null);
    }

    /** 参数校验（Builder.build() 与全参构造器共用，错误文案保持一致）。 */
    private static void validate(String id, MatchType type, int minPlayers, int maxPlayers,
                                 long durationSeconds, String dimension) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("战局定义 id 不能为空");
        }
        if (type == null) {
            throw new IllegalArgumentException("战局定义 " + id.trim() + " 的 type 不能为 null");
        }
        if (minPlayers < 1) {
            throw new IllegalArgumentException("战局定义 " + id.trim() + " 的 minPlayers 必须大于 0");
        }
        if (maxPlayers < minPlayers) {
            throw new IllegalArgumentException("战局定义 " + id.trim() + " 的 maxPlayers("
                    + maxPlayers + ") 小于 minPlayers(" + minPlayers + ")");
        }
        if (durationSeconds <= 0L) {
            throw new IllegalArgumentException("战局定义 " + id.trim() + " 的 durationSeconds 必须大于 0");
        }
        if (dimension == null || dimension.trim().isEmpty()) {
            throw new IllegalArgumentException("战局定义 " + id.trim() + " 的 dimension 不能为空");
        }
    }

    /** @return 战局定义 id（配置唯一键）。 */
    public String id() {
        return id;
    }

    /** @return 展示名（字面量；W13 起不再用翻译键）；配置未填时回退为 id。 */
    public String displayNameKey() {
        return displayNameKey;
    }

    /** @return 玩法类型。 */
    public MatchType type() {
        return type;
    }

    /** @return 是否允许玩家加入（false 表示列表里可见但不可进）。 */
    public boolean enabled() {
        return enabled;
    }

    /** @return 传送目标维度 id（如 {@code minecraft:overworld}）。 */
    public String dimension() {
        return dimension;
    }

    /** @return 开局最少人数。 */
    public int minPlayers() {
        return minPlayers;
    }

    /** @return 人数上限。 */
    public int maxPlayers() {
        return maxPlayers;
    }

    /** @return 每队人数（1 = 不看队伍，只看人数）。 */
    public int teamSize() {
        return teamSize;
    }

    /** @return 一局时长（秒）。 */
    public long durationSeconds() {
        return durationSeconds;
    }

    /** @return 出生点 X。 */
    public double spawnX() {
        return spawnX;
    }

    /** @return 出生点 Y。 */
    public double spawnY() {
        return spawnY;
    }

    /** @return 出生点 Z。 */
    public double spawnZ() {
        return spawnZ;
    }

    /** @return 出生点朝向 yaw。 */
    public float spawnYaw() {
        return spawnYaw;
    }

    /** @return 出生点俯仰 pitch。 */
    public float spawnPitch() {
        return spawnPitch;
    }

    /**
     * @return 战局物理范围（B13-C）；{@code null} 表示这个战局没配范围，多实例无法复制它
     */
    @Nullable
    public Bounds bounds() {
        return bounds;
    }

    /**
     * 从 JSON 解析一条战局定义。
     *
     * <p>必填：{@code id}、{@code type}；其余字段有默认值（见下方注释）。{@code maxPlayers}
     * 小于 {@code minPlayers} 时抛异常，避免出现"最少 4 人但最多 2 人"的死配置。</p>
     *
     * @param json 配置对象
     * @return 解析后的定义
     * @throws IllegalArgumentException json 为 null、缺必填字段、type 未知或人数上下限矛盾时
     */
    public static MatchDefinition fromJson(JsonObject json) {
        if (json == null) {
            throw new IllegalArgumentException("战局定义不能为空");
        }
        String id = JsonReads.str(json, "id", "");
        if (id.isEmpty()) {
            throw new IllegalArgumentException("战局定义缺少 id");
        }
        MatchType type = MatchType.byId(JsonReads.str(json, "type", ""));
        if (type == null) {
            throw new IllegalArgumentException("战局定义 " + id + " 的 type 非法："
                    + JsonReads.str(json, "type", ""));
        }

        String displayNameKey = JsonReads.str(json, "displayNameKey", id);
        boolean enabled = JsonReads.boolDefaultTrue(json, "enabled");
        String dimension = JsonReads.str(json, "dimension", "minecraft:overworld");
        int minPlayers = JsonReads.intClamped(json, "minPlayers", 2, 1, 1024);
        // 上限缺省取 max(8, minPlayers)，避免"只配了 minPlayers=16、没配 maxPlayers"被误判为矛盾配置。
        int maxPlayers = JsonReads.intClamped(json, "maxPlayers", Math.max(8, minPlayers), 1, 1024);
        if (maxPlayers < minPlayers) {
            throw new IllegalArgumentException("战局定义 " + id + " 的 maxPlayers("
                    + maxPlayers + ") 小于 minPlayers(" + minPlayers + ")");
        }
        int teamSize = JsonReads.intClamped(json, "teamSize", 1, 1, 64);
        long durationSeconds = Math.max(1L, JsonReads.longOr(json, "durationSeconds", 600L));

        double spawnX = JsonReads.doubleOr(json, "spawnX", 0.5D);
        double spawnY = JsonReads.doubleOr(json, "spawnY", 64.0D);
        double spawnZ = JsonReads.doubleOr(json, "spawnZ", 0.5D);
        float spawnYaw = (float) JsonReads.doubleOr(json, "spawnYaw", 0.0D);
        float spawnPitch = (float) JsonReads.doubleOr(json, "spawnPitch", 0.0D);

        return builder(id)
                .displayNameKey(displayNameKey)
                .type(type)
                .enabled(enabled)
                .dimension(dimension)
                .minPlayers(minPlayers)
                .maxPlayers(maxPlayers)
                .teamSize(teamSize)
                .durationSeconds(durationSeconds)
                .spawn(spawnX, spawnY, spawnZ, spawnYaw, spawnPitch)
                .bounds(Bounds.fromJson(json))
                .build();
    }

    /**
     * 开始构造一条定义（id 必填，其余字段有默认值：type=RAID、enabled=true、
     * dimension=minecraft:overworld、minPlayers=2、maxPlayers=8、teamSize=1、
     * durationSeconds=600、出生点 (0.5, 64, 0.5) 朝向 0/0）。
     *
     * @param id 定义 id
     * @return builder
     */
    public static Builder builder(String id) {
        return new Builder(id);
    }

    /** 定义构造器，主要给配置加载与 W2 程序化建局使用。 */
    public static final class Builder {

        private final String id;
        private String displayNameKey;
        private MatchType type = MatchType.RAID;
        private boolean enabled = true;
        private String dimension = "minecraft:overworld";
        private int minPlayers = 2;
        private int maxPlayers = 8;
        private int teamSize = 1;
        private long durationSeconds = 600L;
        private double spawnX = 0.5D;
        private double spawnY = 64.0D;
        private double spawnZ = 0.5D;
        private float spawnYaw = 0.0F;
        private float spawnPitch = 0.0F;

        /** 战局物理范围（B13-C）；null = 没配。 */
        @Nullable
        private Bounds bounds;

        private Builder(String id) {
            this.id = Objects.requireNonNull(id, "战局定义 id 不能为 null");
            this.displayNameKey = id;
        }

        public Builder displayNameKey(String value) {
            this.displayNameKey = value;
            return this;
        }

        public Builder type(MatchType value) {
            this.type = Objects.requireNonNull(value, "type 不能为 null");
            return this;
        }

        public Builder enabled(boolean value) {
            this.enabled = value;
            return this;
        }

        public Builder dimension(String value) {
            this.dimension = value;
            return this;
        }

        public Builder minPlayers(int value) {
            this.minPlayers = value;
            return this;
        }

        public Builder maxPlayers(int value) {
            this.maxPlayers = value;
            return this;
        }

        public Builder teamSize(int value) {
            this.teamSize = value;
            return this;
        }

        public Builder durationSeconds(long value) {
            this.durationSeconds = value;
            return this;
        }

        /** 一次设置完整出生点。 */
        public Builder spawn(double x, double y, double z, float yaw, float pitch) {
            this.spawnX = x;
            this.spawnY = y;
            this.spawnZ = z;
            this.spawnYaw = yaw;
            this.spawnPitch = pitch;
            return this;
        }

        /**
         * 设置战局物理范围（B13-C）。
         *
         * @param value 长方体范围；{@code null} 表示这个战局没配范围
         * @return this
         */
        public Builder bounds(@Nullable Bounds value) {
            this.bounds = value;
            return this;
        }

        /**
         * @return 构造好的定义
         * @throws IllegalArgumentException id 空白、type 为 null、人数上下限矛盾或时长非正时
         */
        public MatchDefinition build() {
            validate(id, type, minPlayers, maxPlayers, durationSeconds, dimension);
            return new MatchDefinition(this);
        }
    }
}
