package com.deltanexus.system.door;

/**
 * 门禁卡的<b>定义</b>（0.6.0Beta B2，{@code docs/0.6.0REBUILD-PLAN.md} §6-5）。
 *
 * <p>卡本身是物品实例（NBT 记 {@code deltanexus.keycard.id} 与剩余次数），这里只描述
 * 「这类卡叫什么、能刷几次、用哪种物品当外壳」。定义存在
 * {@code saves/<世界>/deltanexus/doors.json} 的 {@code cards} 段。</p>
 *
 * <p>三种卡的区别（§5 第 8 条的 6 级查找顺序就建立在这个 {@code kind} 上）：</p>
 * <ul>
 *   <li>{@link Kind#PERMANENT}——无限次，不消耗；</li>
 *   <li>{@link Kind#ONCE}——一次性，刷一次整组只消耗 1 个；</li>
 *   <li>{@link Kind#DURABLE}——耐久，每刷一次扣 1 点，扣完变废卡。</li>
 * </ul>
 */
public final class DoorCardDef {

    /** 卡的种类（决定查找优先级与消耗规则）。 */
    public enum Kind {
        /** 永久卡：无限次。 */
        PERMANENT,
        /** 一次性卡：整组只消耗 1 个。 */
        ONCE,
        /** 耐久卡：每刷一次扣 1 点。 */
        DURABLE;

        /** @return 配置里的字面量（{@code permanent} / {@code once} / {@code durable}） */
        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        /**
         * 解析字面量。
         *
         * @param text 文本（大小写不敏感，可空）
         * @return 对应种类；无法识别返回 {@code null}
         */
        public static Kind parse(String text) {
            if (text == null || text.isBlank()) {
                return null;
            }
            String t = text.trim().toLowerCase(java.util.Locale.ROOT);
            for (Kind kind : values()) {
                if (kind.id().equals(t)) {
                    return kind;
                }
            }
            return null;
        }
    }

    /** 卡 id（{@code door 卡 give <id>} 与门的 {@code cards} 列表都引用它）。 */
    public final String id;

    /** 显示名（写字面量，见 {@code AGENTS.md} §3.7；空则回落到卡 id）。 */
    public final String displayName;

    /** 种类。 */
    public final Kind kind;

    /** 耐久卡的总次数（{@code Kind.DURABLE} 才用；其它种类忽略）。 */
    public final int uses;

    /**
     * 外壳物品 id（{@code minecraft:iron_ingot} 等）。
     *
     * <p>卡是<b>普通物品 + NBT</b>，不是独立注册物品——这样服主可以随便换外壳
     * （绿宝石当门卡、纸当通行证），不必改代码也不必重启。</p>
     */
    public final String itemId;

    public DoorCardDef(String id, String displayName, Kind kind, int uses, String itemId) {
        this.id = id == null ? "" : id.trim();
        this.displayName = displayName == null ? "" : displayName.trim();
        this.kind = kind == null ? Kind.PERMANENT : kind;
        this.uses = Math.max(0, uses);
        this.itemId = itemId == null || itemId.isBlank() ? "minecraft:iron_ingot" : itemId.trim();
    }

    /** @return 界面/提示里用的名字（显示名优先，空则回落 id） */
    public String label() {
        return displayName.isEmpty() ? id : displayName;
    }

    /** @return 耐久卡满耐久值（非耐久卡恒 1，便于统一写 NBT） */
    public int maxUses() {
        return kind == Kind.DURABLE ? Math.max(1, uses) : 1;
    }
}
