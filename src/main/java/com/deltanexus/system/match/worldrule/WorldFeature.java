package com.deltanexus.system.match.worldrule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 「世界功能」权威清单（W1-B 世界规则）。
 *
 * <p>枚举顺序即 {@link com.deltanexus.system.network.packet.S2CWorldRulesPacket} 位图位序，也是配置/命令/提示里的第一顺序，
 * 禁止重排已有序号（位图兼容性）。id 为服务端配置与命令使用的稳定字符串（小写），由枚举名推导，不要手写漂移。</p>
 *
 * <p>注意：这不是新的维度/功能系统，只是「某个已有功能在当前维度是否允许」的开关表；各功能自己的 Service 仍负责实际逻辑。</p>
 *
 * <p>W12 起每个功能还带一个 {@link WorldSystem} 归属（{@link #system()}），
 * {@link WorldRuleService#featuresFor(WorldSystem)} 与
 * {@link WorldRuleService#maskFor(net.minecraft.world.level.Level, WorldSystem)} 按组取值。
 * 归属<b>不参与</b>位图位序，64 位协议保持兼容。</p>
 *
 * <p>B13-A（用户 m18615）删掉 {@code BOMB} 位后共 14 位：{@code MANUFACTURE} 仍是最后一位，
 * 位图 {@code 1L << 13} = 8192，不溢出。</p>
 */
public enum WorldFeature {
    /** 全球仓库（合成/存取）。 */
    WAREHOUSE(WorldSystem.BOTH),
    /** 交易/商店。 */
    TRADE(WorldSystem.BOTH),
    /** 工作台。 */
    WORKBENCH(WorldSystem.BOTH),
    /** 特殊工作台。 */
    SPECIAL(WorldSystem.BOTH),
    /** 安全箱。 */
    SAFE_BOX(WorldSystem.BOTH),
    /** 装备/物品系统。 */
    GEAR(WorldSystem.BOTH),
    /** 世界设定（Lore）。 */
    LORE(WorldSystem.BOTH),
    /** 网格/容器界面。 */
    GRID(WorldSystem.BOTH),
    /** 突袭（搜打撤）。 */
    RAID(WorldSystem.RAID),
    /** 战利品。 */
    LOOT(WorldSystem.BOTH),
    /** 撤离（搜打撤专属）。 */
    EXTRACT(WorldSystem.RAID),
    /** 战利品逐格搜索动画（W5-B 搜索会话；关闭后不再发起搜索会话）。 */
    LOOT_SEARCH(WorldSystem.BOTH),
    /** 解谜容器（W5-C 电脑/保险箱）。 */
    CONTAINER(WorldSystem.BOTH),
    /**
     * 制造（B6 新增；B12-A 删掉 BALLISTIC / BULLET、B13-A 再删掉 BOMB 后成为第 14 位，
     * {@code 1L << 13} = 8192，不溢出）。
     *
     * <p>B6 之前制造界面借 {@code WORKBENCH} 的权限判定（{@code ManufacturingService#openManufacture}
     * 传的是 {@code DnGate.Feature.WORKBENCH}），所以管理员关掉工作台会连制造一起关、
     * 想单独关制造又关不掉。B6 起它有自己的位，可以独立开关。</p>
     *
     * <p><b>必须加在 {@link #CONTAINER} 之后</b>：前面的序号是位图契约，插入中间会让所有已存的
     * {@code world_rules.json} 位图错位。0.6.0 未发布，所以 B12-A 删中间两位时不需要迁移；
     * 一旦发布过就不能再删中间位，只能在末尾追加。</p>
     */
    MANUFACTURE(WorldSystem.BOTH);

    private static final WorldFeature[] VALUES = values();

    private final String id;
    private final WorldSystem system;

    WorldFeature(WorldSystem system) {
        this.id = name().toLowerCase(Locale.ROOT);
        this.system = system == null ? WorldSystem.BOTH : system;
    }

    /** 稳定 id（小写枚举名），供配置、命令、提示与网络位图使用。 */
    public String id() {
        return this.id;
    }

    /** 所属系统（W12 分组用；永不 {@code null}，共用功能为 {@link WorldSystem#BOTH}）。 */
    public WorldSystem system() {
        return this.system;
    }

    /**
     * 是否属于给定系统组（{@link WorldSystem#BOTH} 组包含全部功能）。
     *
     * @param group 系统组；{@code null} 视为 {@link WorldSystem#BOTH}
     */
    public boolean inSystem(WorldSystem group) {
        return (group == null ? WorldSystem.BOTH : group).includes(this.system);
    }

    /** 解析 id；大小写/首尾空白不敏感，未知 id 返回 null（调用方给明确报错，不静默回退）。 */
    public static WorldFeature byId(String id) {
        if (id == null) {
            return null;
        }
        String key = id.trim().toLowerCase(Locale.ROOT);
        for (WorldFeature feature : VALUES) {
            if (feature.id.equals(key)) {
                return feature;
            }
        }
        return null;
    }

    /** 全部 id（顺序即枚举序），用于命令补全与提示文案。 */
    public static List<String> ids() {
        List<String> ids = new ArrayList<>(VALUES.length);
        for (WorldFeature feature : VALUES) {
            ids.add(feature.id);
        }
        return Collections.unmodifiableList(ids);
    }

    /** 全部枚举（防御性复制）。 */
    public static WorldFeature[] valuesCopy() {
        return VALUES.clone();
    }
}
