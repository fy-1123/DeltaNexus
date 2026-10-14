package com.deltanexus.system.client.gui;

/**
 * 「界面内反馈」契约（0.5.1Beta，修复 P2）。
 *
 * <p>HUD（含动作栏文本）在 {@code GameRenderer} 中<b>先于</b> Screen 绘制，
 * 因此面板铺满屏幕的自绘界面会把动作栏反馈盖住。实现本接口的全屏界面，
 * 会由 {@link DnFeedbackPass} 在 {@code ScreenEvent.Render.Post} 阶段
 * 把当前动作栏文本重绘到界面之上，保证「材料不够」等提示可见。</p>
 */
public interface DnScreenFeedback {
}
