package com.deltanexus.system.mixin;

import com.deltanexus.system.client.compat.xaero.XaeroMapOverlay;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Xaero 世界地图软依赖注入（B12-F）。
 *
 * <p>{@code @Pseudo} + 字符串 {@code targets} + {@code require = 0}：Xaero 没装时整个注入静默跳过，
 * 不会让客户端启动失败。绘制/点击逻辑全部在 {@link XaeroMapOverlay}，本类只负责挂载。</p>
 *
 * <p>为什么挂在 {@code renderPreDropdown}：它在 Xaero 画完地图、画下拉菜单之前执行，
 * 此时地图的相机/缩放字段已就绪，且我们的标记不会被 Xaero 自己的菜单覆盖。</p>
 */
@org.spongepowered.asm.mixin.Pseudo
@Mixin(targets = "xaero.map.gui.GuiMap", remap = false)
public abstract class XaeroMapMixin {

    /** 在地图绘制阶段叠加标记。 */
    @Inject(method = "renderPreDropdown", at = @At("HEAD"), require = 0)
    private void dn$renderMarkers(GuiGraphics graphics, int mouseX, int mouseY,
                                  float partialTick, CallbackInfo ci) {
        try {
            XaeroMapOverlay.render(graphics);
        } catch (Throwable ignored) {
            // 软依赖：渲染异常不升级成崩溃
        }
    }

    /**
     * 左键松开：Xaero 对左键的 {@code mapClicked(0,...)} 本身是空实现，改从
     * {@code m_6348_}（mouseReleased）读按下状态与坐标，命中标记时直接切换。
     */
    @Inject(method = "m_6348_", at = @At("HEAD"), require = 0)
    private void dn$mouseReleased(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        try {
            XaeroMapOverlay.onRelease(button, (int) mouseX, (int) mouseY);
        } catch (Throwable ignored) {
            // 软依赖：点击异常不升级成崩溃
        }
    }
}
