package com.deltanexus.system.loot;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * <b>遗留触发枚举（W12 已无运行时语义）。</b>
 *
 * <p>0.6.0Beta W12 把战利品改成「只服务绑定方块」：{@code by_trigger} / {@code global} /
 * {@code auto_loot} / {@code break_and_respawn} / {@code loot_conditions} 的触发语义全部删除，
 * {@link LootConfig} 不再读取也不再写回这些字段，{@link LootService} 的四个触发入口都是 no-op。</p>
 *
 * <p>本枚举<b>只剩一个用途</b>：{@code WebEditorServer.configValidateLoot} 仍在校验旧配置里的
 * {@code by_trigger} 键（该类不在本轮改动范围内），删掉枚举会让整棵树编译不过。等 Lead 把
 * Web 编辑器的触发编辑/校验一起删掉后，本文件可以整份删除。</p>
 *
 * @deprecated 触发语义已删除，只用于 Web 编辑器旧字段校验；不要在新代码里引用
 */
@Deprecated(forRemoval = true)
public enum LootTrigger {

    /** 打开容器。 */
    CONTAINER_OPEN("container_open"),
    /** 打掉方块。 */
    BLOCK_BREAK("block_break"),
    /** 击杀实体。 */
    ENTITY_KILL("entity_kill"),
    /** 战局成功撤离。 */
    MATCH_EXTRACT("match_extract");

    private final String id;

    LootTrigger(String id) {
        this.id = id;
    }

    /**
     * @return 配置里的字符串 id
     */
    public String id() {
        return id;
    }

    /**
     * 按 id 反查（大小写不敏感）。
     *
     * @param id 字符串 id（可空）
     * @return 枚举值；未知返回 {@code null}
     */
    public static LootTrigger byId(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        String key = id.trim().toUpperCase(Locale.ROOT);
        for (LootTrigger trigger : values()) {
            if (trigger.name().equals(key) || trigger.id.equalsIgnoreCase(key)) {
                return trigger;
            }
        }
        return null;
    }

    /**
     * @return 全部触发（不可变）
     */
    public static Set<LootTrigger> all() {
        return Collections.unmodifiableSet(EnumSet.allOf(LootTrigger.class));
    }
}
