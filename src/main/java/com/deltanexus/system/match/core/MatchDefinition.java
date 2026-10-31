package com.deltanexus.system.match.core;

import com.deltanexus.system.common.JsonReads;
import com.google.gson.JsonObject;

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

    private MatchDefinition(Builder builder) {
        this(builder.id, builder.displayNameKey, builder.type, builder.enabled, builder.dimension,
                builder.minPlayers, builder.maxPlayers, builder.teamSize, builder.durationSeconds,
                builder.spawnX, builder.spawnY, builder.spawnZ, builder.spawnYaw, builder.spawnPitch);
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
     * @throws IllegalArgumentException id/type/dimension/人数/时长任一不合法时
     */
    protected MatchDefinition(String id, String displayNameKey, MatchType type, boolean enabled,
                              String dimension, int minPlayers, int maxPlayers, int teamSize,
                              long durationSeconds, double spawnX, double spawnY, double spawnZ,
                              float spawnYaw, float spawnPitch) {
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
         * @return 构造好的定义
         * @throws IllegalArgumentException id 空白、type 为 null、人数上下限矛盾或时长非正时
         */
        public MatchDefinition build() {
            validate(id, type, minPlayers, maxPlayers, durationSeconds, dimension);
            return new MatchDefinition(this);
        }
    }
}
