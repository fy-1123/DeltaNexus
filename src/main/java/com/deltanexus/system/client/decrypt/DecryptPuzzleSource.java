package com.deltanexus.system.client.decrypt;

import net.minecraft.network.chat.Component;

import java.util.Random;

/**
 * 电脑解密盘面的来源（0.6.0Beta）。
 *
 * <p>与密码锁的 {@code LockPuzzleSource} 同样的<b>接缝</b>：当前只有「本地 JSON 配置」实现，
 * 将来接服务端时换成一个由 S2C 包填充的实现即可，界面与判定逻辑不动。</p>
 */
public interface DecryptPuzzleSource {

    /**
     * 产出一盘解密。
     *
     * <p>密码默认<b>每次打开随机生成</b>；同一 {@code seed} 必须得到同一盘面（便于测试与复现）。</p>
     */
    DecryptPuzzle create(long seed);

    /** 人读的来源描述（界面/命令输出用）。 */
    Component label();

    /** 界面标题；默认取 {@code gui.dn.decrypt.title}，本地源可覆写成配置里的名字。 */
    default Component title() {
        return Component.translatable("gui.dn.decrypt.title");
    }

    /** 给 {@link #create(long)} 用的随机种子。 */
    static long freshSeed() {
        return new Random().nextLong();
    }
}
