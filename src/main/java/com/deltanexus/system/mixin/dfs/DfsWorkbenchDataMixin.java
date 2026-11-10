package com.deltanexus.system.mixin.dfs;

import com.deltanexus.system.compat.dfs.DfsWorkbenchCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 改写 DFS 改枪台的<b>兑换比</b>。
 *
 * <p>目标方法 {@code com.rzy.dealt_force_skills.workbench.WorkbenchData.balance(int[])}
 * 原本硬编码「降低 1 步换 2 点、提升 1 步扣 1 点」：</p>
 * <pre>{@code
 * if(allocation==null||allocation.length!=WorkbenchStat.values().length)return Integer.MIN_VALUE;
 * long balance=0;for(int value:allocation){if(value < -1024||value>1024)return Integer.MIN_VALUE;
 *     balance+=value<0?-2L*value:-value;}
 * return (int)balance;
 * }</pre>
 *
 * <p>注入方式：{@code HEAD} + {@code cancellable}，配置未接管时直接返回不干预
 * （不调用 {@code cir.setReturnValue}，DFS 原逻辑照常执行）。</p>
 *
 * <p><b>为什么用字符串 {@code targets}</b>：DFS 在 {@code mods.toml} 里是
 * {@code mandatory=false} 的软依赖，编译期不能 import 它的类型，否则未装 DFS 的玩家
 * 加载本模组时会 {@code NoClassDefFoundError}。</p>
 *
 * <p><b>为什么 {@code remap = false}</b>：{@code balance} 是 DFS 自己的业务方法，
 * 不属于 Minecraft 类成员，生产环境不会被 reobf 改名，refmap 里也没有它；
 * 若走默认 {@code remap = true}，Mixin 会去 refmap 找一条不存在的映射而注入失败。</p>
 *
 * <p><b>为什么 {@code @Pseudo}</b>：{@code @Pseudo} 明确告诉 Mixin「目标类可能不存在，
 * 不存在时静默跳过而不是抛 {@code InvalidMixinException}」。没有 DFS 的玩家启动时
 * 这条注入只会被跳过，不会崩。</p>
 */
@Pseudo
@Mixin(targets = "com.rzy.dealt_force_skills.workbench.WorkbenchData", remap = false)
public class DfsWorkbenchDataMixin {

    /**
     * 兑换比接管点。
     *
     * @param allocation 每个属性一项的有符号步进（DFS 原参数）
     * @param cir        DFS 的返回值容器
     */
    @Inject(method = "balance", at = @At("HEAD"), cancellable = true, require = 0)
    private static void dn$balance(int[] allocation, CallbackInfoReturnable<Integer> cir) {
        if (!DfsWorkbenchCompat.overrideBalance()) {
            return;
        }
        cir.setReturnValue(DfsWorkbenchCompat.balance(allocation));
    }
}
