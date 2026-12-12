package com.deltanexus.system.mixin.dfs;

import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 「无条件换角色」开关（用户 m20931，B14-A 第二个开关）：开启后 DFS 换角色不再需要浮木物品。
 *
 * <p><b>用户原话</b>：<i>「添加开关：无条件换角色，开启后dfs换角色不再需要浮木物品」</i>。</p>
 *
 * <p><b>★ 为什么只拦一个方法就够（全仓只有三处调用者，已逐一核过）</b>：
 * {@code CharacterSelectionManager.hasCharacterReselection(Player)} 的实现就是
 * {@code player.getPersistentData().getBoolean(CHARACTER_RESELECTION_TAG)}——<b>纯读，无副作用</b>。
 * 全仓调用点只有三个，而这三个正好覆盖「换角色」的全部关卡：</p>
 * <ol>
 *   <li>{@code network/C2S_OpenSelectionOrShop.handle}（第 38 行）——决定按 GTI 键时
 *       开「重选角色」界面还是开商店。返回真就发 {@code S2C_OpenCharacterSelection(true)}，
 *       玩家能进换角色界面。</li>
 *   <li>{@code network/C2S_SelectCharacter.handle}（第 78 行）——
 *       {@code boolean freeReselection = player.getAbilities().instabuild || hasCharacterReselection(player);}
 *       这是<b>服务端唯一判定要不要扣浮木</b>的地方。返回真 → {@code driftwood = ItemStack.EMPTY}
 *       → 不查背包、不扣物品。</li>
 *   <li>{@code CharacterSelectionManager} 自己换维度时把标记带到新实体上——纯搬运，无害。</li>
 * </ol>
 *
 * <p><b>为什么不在 {@code C2S_SelectCharacter} 里拦</b>：那段判定写在一个 lambda 的局部变量里
 * （{@code boolean freeReselection = ...}），Mixin 没有干净的注入点能改局部变量的值；
 * 而改它的来源方法是一行 setReturnValue 的事，语义也更准确——
 * 「这个玩家现在处于自由重选状态」本来就是我们要表达的东西。</p>
 *
 * <p><b>为什么不直接给玩家塞 {@code CHARACTER_RESELECTION_TAG}</b>：那是持久化 NBT，
 * 开关关掉之后标记还留着，玩家会一直免费换角色。走注入是<b>即时生效、即时失效</b>的。</p>
 *
 * <p><b>与「特勤处开关」的关系</b>：两个开关互相独立。特勤处开关关的是「界面能不能打开」
 * （见 {@link DfsGtiScreenMixin} 与 {@link DfsReselectMixin}），本开关关的是
 * 「打开之后要不要付浮木」。<b>两个都打开时以特勤处开关为准</b>——界面根本打不开，
 * 也就谈不上付不付钱。</p>
 *
 * <p><b>放 {@code "mixins"} 而不是 {@code "client"}</b>：{@code CharacterSelectionManager}
 * 与三个调用点里的两个（{@code C2S_*} 网络包）都在<b>双端共有</b>的代码里，
 * 服务端也必须看到这个覆盖，否则客户端能点、服务端照样扣浮木。</p>
 *
 * <p>{@code @Pseudo} + 字符串 {@code targets} + {@code require = 0} + {@code remap = false}
 * 是软依赖 Mixin 的唯一写法（DFS 未安装时静默跳过）。</p>
 */
@Pseudo
@Mixin(targets = "com.rzy.dealt_force_skills.character.CharacterSelectionManager", remap = false)
public class DfsUnlimitedReselectMixin {

    /**
     * 开关打开时，任何玩家都视为「处于自由重选状态」。
     *
     * <p>{@code setReturnValue(true)} 之后原方法体不执行——它本来也只是读一个 NBT 布尔，
     * 跳过没有任何副作用。</p>
     */
    @Inject(method = "hasCharacterReselection", at = @At("HEAD"), cancellable = true, require = 0)
    private static void dn$forceFreeReselection(Player player, CallbackInfoReturnable<Boolean> cir) {
        try {
            if (DfsLinkConfig.unlimitedReselect()) {
                cir.setReturnValue(true);
            }
        } catch (Throwable ignored) {
            // 注入点绝不抛。静默放行，DFS 原行为（读 NBT）不变。
        }
    }
}
