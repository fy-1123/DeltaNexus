package com.deltanexus.system.client.lock;

import net.minecraft.network.chat.Component;

/**
 * 固定盘面来源（0.6.0Beta）：测试、命令与 {@code /dnlock <password>} 用。
 *
 * <p>{@code title} 是界面标题，命令覆盖密码 / 提示模式时把本地配置里的标题带过来，
 * 免得 {@code /dnlock password …} 一按标题就跳回默认值。二参构造器保留给「不需要标题」的调用点。</p>
 */
public record StaticLockPuzzleSource(LockPuzzle puzzle, Component label, Component title)
        implements LockPuzzleSource {

    /** 标题缺省：走 {@code gui.dn.lock.title} 翻译键。 */
    public StaticLockPuzzleSource(LockPuzzle puzzle, Component label) {
        this(puzzle, label, Component.translatable("gui.dn.lock.title"));
    }

    @Override
    public LockPuzzle create(long seed) {
        return puzzle;
    }
}
