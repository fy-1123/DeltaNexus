package com.deltanexus.system.match.worldrule;

import net.minecraft.world.level.GameRules;

/**
 * 世界规则相关的 {@link GameRules} 注册（W1-B）。
 *
 * <p>只新增一条布尔 gamerule {@code dnWorldRules}（默认 true）：</p>
 * <ul>
 *   <li>{@code true}：按 {@code world_rules.json} 的维度覆盖表生效（本系统主路径）；</li>
 *   <li>{@code false}：整个维度忽略 by_dimension 覆盖、全部按 default 表（应急关闭）。</li>
 * </ul>
 *
 * <p>必须在 any level 创建之前注册；供 {@link WorldRuleConfig#defaultPath()} 等使用该表的逻辑之前完成。
 * 接线方式（由 Lead 在 {@code DeltaNexus#commonSetup} 调用）：</p>
 * <pre>{@code
 * // src/main/java/com/deltanexus/system/DeltaNexus.java:88-90
 * com.deltanexus.system.match.worldrule.DnWorldRules.init();
 * com.deltanexus.system.match.worldrule.WorldRuleConfig.get().writeDefaultIfMissing();
 * }</pre>
 *
 * <p>注意：本类只依赖 {@code GameRules} 的公共 API，禁止引用客户端类（GameTest/专用服务器会加载）。</p>
 */
public final class DnWorldRules {

    /** 世界规则总开关：false 时该维度全部按默认表（不读 by_dimension 覆盖）。 */
    public static final GameRules.Key<GameRules.BooleanValue> WORLD_RULES = GameRules.register(
            "dnWorldRules",
            GameRules.Category.MISC,
            GameRules.BooleanValue.create(true));

    private DnWorldRules() {
    }

    /** 注册并自检；重复调用无副作用（类初始化幂等）。 */
    public static void init() {
        if (WORLD_RULES == null) {
            throw new IllegalStateException("dnWorldRules gamerule 注册失败");
        }
    }
}
