package com.deltanexus.system.match.raid;

import java.util.Locale;

/**
 * 出生点分配策略（0.6.0Beta B4，{@code docs/0.6.0REBUILD-PLAN.md} §5 第 13/24 条，纯逻辑，无 Minecraft 依赖）。
 *
 * <p>三条策略对应管理员的三种诉求：</p>
 * <ol>
 *   <li>{@link #SEQUENTIAL} <b>顺序</b> —— 第 n 个进局的玩家拿 {@code spawns[n % size]}。
 *       适合"按入口编号分线"的地图，管理员把出生点排好序就能控制谁从哪出。</li>
 *   <li>{@link #RANDOM} <b>随机</b> —— 按 {@link RaidDefinition.SpawnPoint#weight()} 加权随机。
 *       这是 0.6.0Beta W2-B 以来的旧行为，<b>也是缺省值</b>：老配置文件没有
 *       {@code spawn_strategy} 键，升级后语义必须与升级前一致。</li>
 *   <li>{@link #TEAM} <b>同队共用一处</b> —— 同一支队伍整队从同一个点出，不同队伍尽量错开。
 *       26 期起按本局种子随机分配槽位（每局换出生点、同局内同队恒定）；配合 {@code team} 配置做"分队开局"。</li>
 * </ol>
 *
 * <p><b>为什么 {@code RANDOM} 是缺省而不是 {@code SEQUENTIAL}</b>：缺省值决定"什么都不配"时的行为。
 * 若缺省改成顺序，所有既有战局会在升级那一刻悄悄换掉出生点分布——玩家会以为地图变了。
 * 想换策略必须显式写 {@code spawn_strategy}。</p>
 *
 * <p>线程模型：枚举常量不可变，可被任意线程读取。</p>
 */
public enum SpawnStrategy {

    /** 顺序：按 {@code spawns} 列表顺序依次投放（越界回绕）。 */
    SEQUENTIAL("sequential"),
    /** 随机：按权重随机投放（旧行为 / 缺省）。 */
    RANDOM("random"),
    /** 队伍分组：同队共用同一出生点（按本局种子随机分到某一处）。 */
    TEAM("team");

    /** 缺省策略（老配置没有该键时用它）。 */
    public static final SpawnStrategy DEFAULT = RANDOM;

    private final String id;

    SpawnStrategy(String id) {
        this.id = id;
    }

    /** @return 稳定的配置 id（全小写，永不为 null）。 */
    public String id() {
        return id;
    }

    /**
     * 按配置 id 查找策略（大小写不敏感，会 trim，容忍常见别名）。
     *
     * <p>别名：{@code order}/{@code in_order} → 顺序；{@code weighted}/{@code rand} → 随机；
     * {@code group}/{@code team_group}/{@code shared} → 同队共用一处。</p>
     *
     * @param id 配置里的 {@code spawn_strategy} 值
     * @return 匹配的策略；null / 空白 / 未知值返回 null（调用方决定回退，通常回 {@link #DEFAULT}）
     */
    public static SpawnStrategy byId(String id) {
        if (id == null) {
            return null;
        }
        String key = id.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) {
            return null;
        }
        return switch (key) {
            case "sequential", "order", "in_order" -> SEQUENTIAL;
            case "random", "weighted", "rand" -> RANDOM;
            case "team", "group", "team_group", "shared" -> TEAM;
            default -> null;
        };
    }

    /**
     * 按配置 id 查找策略，未知值回落 {@link #DEFAULT}。
     *
     * @param id 配置值（可为 null）
     * @return 永远不为 null 的策略
     */
    public static SpawnStrategy byIdOrDflt(String id) {
        SpawnStrategy strategy = byId(id);
        return strategy == null ? DEFAULT : strategy;
    }
}
