package com.deltanexus.system.mixin.dfs;

import com.deltanexus.system.compat.dfs.DfsWorkbenchCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 改写 DFS 改枪台的<b>兑换上下限</b>。
 *
 * <p>目标类 {@code com.rzy.dealt_force_skills.workbench.WorkbenchStat} 是一个枚举，
 * 每个常量自带 {@code title} / {@code step} / {@code relative} / {@code inverse} / {@code group}，
 * 两个限值方法原本把阈值写死在字节码里：</p>
 *
 * <pre>{@code
 * public int sacrificeLimit(double baseline) {
 *     if(!Double.isFinite(baseline)||baseline<=0)return 0;
 *     return Math.min(1024,(int)Math.floor((relative?.75:baseline*.75)/step+1.0e-8));   // 最多降 75%
 * }
 * public int improvementLimit(double baseline) {
 *     if(this==PIERCING)return Math.max(0,127-(int)baseline);   // 物理硬上限，不接管
 *     if(this==MULTISHOT)return 16;                             // 物理硬上限，不接管
 *     if(this==KNOCKBACK)return Math.max(0,(int)Math.floor((1-baseline)/step+1.0e-8));
 *     if(this==GUN_ARMOR)return baseline>0?Math.max(0,(int)Math.floor((1/baseline-1)/step+1.0e-8)):0;
 *     if(this==GUN_RPM)return baseline>0?Math.max(0,Math.min(1024,(int)Math.floor((6000/baseline-1)/step+1.0e-8))):0;
 *     if(!inverse)return 1024;                                  // 非逆向属性 1024 步封顶
 *     return Math.max(0,Math.min(1024,(int)Math.floor((relative?.95:Math.max(0,baseline-.05))/step+1.0e-8)));
 * }
 * }</pre>
 *
 * <p>PIERCING / MULTISHOT / KNOCKBACK / GUN_ARMOR / GUN_RPM 五个分支是物理硬上限
 * （穿透上限 127、多重射击 16、击退抗性 1.0、护甲穿透 1.0、射速 6000 RPM），
 * 在 {@link com.deltanexus.system.compat.dfs.DfsWorkbenchConfig#improvementLimit} 里
 * 原样保留、不受配置影响 —— 放开它们会把枪械改坏。</p>
 *
 * <p>{@code remap = false}：这两个方法属于 DFS 自己的业务方法，不参与 Minecraft 的 reobf
 * 重映射，refmap 里也没有对应条目。</p>
 *
 * <p>{@code @Pseudo}：目标类可能不存在（DFS 是软依赖），不存在时静默跳过。</p>
 */
@Pseudo
@Mixin(targets = "com.rzy.dealt_force_skills.workbench.WorkbenchStat", remap = false)
public class DfsWorkbenchStatMixin {

    /**
     * 降低上限接管点。
     *
     * @param baseline 该属性的原始值（DFS 原参数）
     * @param cir      DFS 的返回值容器
     */
    @Inject(method = "sacrificeLimit", at = @At("HEAD"), cancellable = true, require = 0)
    private void dn$sacrificeLimit(double baseline, CallbackInfoReturnable<Integer> cir) {
        if (!DfsWorkbenchCompat.overrideSacrifice()) {
            return;
        }
        cir.setReturnValue(DfsWorkbenchCompat.sacrificeLimit(this, baseline));
    }

    /**
     * 提升上限接管点。
     *
     * @param baseline 该属性的原始值（DFS 原参数）
     * @param cir      DFS 的返回值容器
     */
    @Inject(method = "improvementLimit", at = @At("HEAD"), cancellable = true, require = 0)
    private void dn$improvementLimit(double baseline, CallbackInfoReturnable<Integer> cir) {
        if (!DfsWorkbenchCompat.overrideImprove()) {
            return;
        }
        cir.setReturnValue(DfsWorkbenchCompat.improvementLimit(this, baseline));
    }
}
