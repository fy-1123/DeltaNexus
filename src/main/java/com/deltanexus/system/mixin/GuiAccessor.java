package com.deltanexus.system.mixin;

import net.minecraft.client.gui.Gui;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * {@link Gui} 动作栏（actionbar）文本访问器（0.5.1Beta，修复 P2）。
 *
 * <p>{@code GameRenderer} 先画 HUD 再画 Screen，因此全屏自绘界面（特勤处 / 工作台等）
 * 会把动作栏反馈整片盖住。这里暴露当前动作栏文本与剩余时间，
 * 由 {@code DnFeedbackPass} 在界面之上重绘。</p>
 */
@Mixin(Gui.class)
public interface GuiAccessor {

    @Accessor("overlayMessageString")
    Component dn$overlayMessage();

    @Accessor("overlayMessageTime")
    int dn$overlayMessageTime();
}
