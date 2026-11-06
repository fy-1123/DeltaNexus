package com.deltanexus.system.loot;

/**
 * 绑定容器的打开方式（0.6.0 重建计划 §5 第 10 条）。
 *
 * <p>三种取值：</p>
 * <ul>
 *   <li>{@link #DIRECT}：右键直接打开 54 格战利品容器（0.5.x 的旧行为，默认值）；</li>
 *   <li>{@link #LOCK}：先出一道保险箱转盘锁（复用 {@code client/lock}），解对才开容器；</li>
 *   <li>{@link #DECRYPT}：先出一道电脑解密题（复用 {@code client/decrypt}），解对才开容器。</li>
 * </ul>
 *
 * <p>取值存在方块实体的 capability 里（见 {@link LootBindingCapability}），随方块 NBT 走，
 * 因此克隆方块 / 搬世界 / 复制粘贴都会带上它。</p>
 */
public enum LootOpenMode {

    /** 右键直接打开容器（默认）。 */
    DIRECT("direct"),

    /** 先解保险箱转盘锁。 */
    LOCK("lock"),

    /** 先解电脑密码。 */
    DECRYPT("decrypt");

    private final String id;

    LootOpenMode(String id) {
        this.id = id;
    }

    /**
     * @return 小写字符串 id（写 JSON / NBT / 指令用）
     */
    public String id() {
        return id;
    }

    /**
     * 宽容解析：大小写与首尾空白无关，未知值/null 一律回退 {@link #DIRECT}。
     *
     * @param raw 原始字符串
     * @return 解析结果；无法识别返回 {@link #DIRECT}
     */
    public static LootOpenMode byId(String raw) {
        if (raw == null) {
            return DIRECT;
        }
        String value = raw.trim().toLowerCase(java.util.Locale.ROOT);
        for (LootOpenMode mode : values()) {
            if (mode.id.equals(value)) {
                return mode;
            }
        }
        return DIRECT;
    }
}
