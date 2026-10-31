package com.deltanexus.system.client.lock;

import net.minecraft.network.chat.Component;

import java.util.Random;

/**
 * 密码锁盘面的来源（0.6.0Beta）。
 *
 * <p>这是 0.6.0Beta 里最重要的一个<b>接缝</b>：当前只有「本地 JSON 配置」实现，
 * 将来接服务端时新增一个 {@code NetworkLockPuzzleSource}（由 S2C 同步包填充管理员设定的密码）
 * 即可整体替换，界面与判定逻辑无需改动。</p>
 */
public interface LockPuzzleSource {

    /**
     * 产出一盘锁。
     *
     * @param seed 盘面随机种子；同一 seed 必须得到同一盘面
     */
    LockPuzzle create(long seed);

    /**
     * 人读的来源描述，用于界面上标注「盘面来自哪里」。
     *
     * <p>刻意返回 {@link Component} 而不是 {@code String}：来源里含配置文件名、掩码后的密码、
     * 失败原因等动态内容，必须走翻译键才能随语言切换。{@code Component} 在专用服务端同样存在，
     * 所以不会破坏「判定逻辑可在 GameTest 里脱离渲染跑」这条约束。</p>
     */
    Component label();

    /**
     * 界面标题（0.6.0Beta 可配置）。
     *
     * <p>默认取 {@code gui.dn.lock.title} 翻译键；本地 JSON 源可以覆写成配置里写的名字，
     * 这样同一个界面既能当保险箱密码锁，也能当其它容器/门禁的密码面板。</p>
     */
    default Component title() {
        return Component.translatable("gui.dn.lock.title");
    }

    /** 给 {@link #create(long)} 用的随机种子。 */
    static long freshSeed() {
        return new Random().nextLong();
    }
}
