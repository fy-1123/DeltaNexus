package com.deltanexus.system.client.decrypt;

import net.minecraft.network.chat.Component;

/**
 * 固定盘面的解密来源（0.6.0Beta，命令调试用）。
 *
 * <p>{@code /dndecrypt password <数字>} 用它把「指定密码」直接塞进界面，不改配置文件。</p>
 */
public record StaticDecryptPuzzleSource(DecryptPuzzle puzzle, Component label, Component title)
        implements DecryptPuzzleSource {

    @Override
    public DecryptPuzzle create(long seed) {
        return puzzle;
    }

    @Override
    public Component title() {
        return title == null ? DecryptPuzzleSource.super.title() : title;
    }
}
