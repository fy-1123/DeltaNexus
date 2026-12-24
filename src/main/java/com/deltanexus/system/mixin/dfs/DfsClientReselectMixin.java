package com.deltanexus.system.mixin.dfs;

import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 「无条件换角色」的<b>客户端那一半</b>（用户 m13190 反馈 1 期第 6 条）。
 *
 * <p><b>用户原话</b>：<i>「开了无条件怎么换角色还是要浮木」</i>。</p>
 *
 * <p><b>★ 为什么 {@link DfsUnlimitedReselectMixin} 不够（真根因，javap 取证）</b>：
 * DFS 换角色的判定在<b>客户端和服务端各有一份</b>。服务端那份是
 * {@code CharacterSelectionManager.hasCharacterReselection(Player)}（已由
 * {@code DfsUnlimitedReselectMixin} 覆盖），但客户端在真正发包之前会先自己拦一道：</p>
 * <pre>
 * // mccfk.DeltaForce.java.client.screen.Operator.confirmSelection(String) 字节码顺序
 * if (player.getAbilities().instabuild)                 goto send;
 * if (ClientCharacterSelectionState.hasFreeReselection()) goto send;
 * if (!ClientCharacterSelectionState.hasSelectedCharacter()) goto send;
 * if (hasDriftwood(player)) OperatorSwitchConfirmScreen.open(id);   // 「要消耗浮木」确认框
 * else                      OperatorSwitchConfirmScreen.openMissing(); // 「浮木不足」
 * </pre>
 * <p>也就是说，只要客户端那个静态布尔 {@code freeReselection} 是 {@code false}，
 * 玩家根本发不出 {@code C2S_SelectCharacter}，服务端那份覆盖永远轮不到执行——
 * 界面先弹「浮木不足」，看起来就像开关没生效。</p>
 *
 * <p><b>那个布尔从哪来</b>：{@code ClientCharacterSelectionState.hasFreeReselection()}
 * 的字节码只有 {@code getstatic freeReselection; ireturn}，纯读。它只在
 * {@code syncSelectedCharacter(String, boolean)} 里由服务端回包
 * （{@code S2C_OpenCharacterSelection} 的 free 标志）写入，玩家本地没有任何办法改。</p>
 *
 * <p><b>为什么拦 {@code hasFreeReselection()} 而不是写那个字段</b>：字段是 {@code private static}，
 * 写它要反射 + 找写入时机（服务端回包随时会覆盖回去），而且开关关掉之后残留的
 * {@code true} 会让玩家继续免费换角色。拦读取方法是<b>即时生效、即时失效</b>的，
 * 与 {@code DfsUnlimitedReselectMixin} 的做法完全对称。</p>
 *
 * <p><b>为什么放 {@code "client"} 数组</b>：{@code ClientCharacterSelectionState} 是纯客户端类，
 * 专用服务端不该加载本 Mixin。</p>
 *
 * <p><b>{@code @Pseudo} + 字符串 {@code targets} + {@code require = 0} + {@code remap = false}</b>
 * 是软依赖 Mixin 的唯一写法（DFS 未安装 / 版本不同时静默跳过，不让客户端启动失败）。</p>
 */
@Pseudo
@Mixin(targets = "com.rzy.dealt_force_skills.client.character.ClientCharacterSelectionState", remap = false)
public class DfsClientReselectMixin {

    /**
     * 开关打开时，客户端也认为「处于自由重选状态」。
     *
     * <p>静态方法，所以注入方法也必须是 {@code static}；无参数，只收
     * {@link CallbackInfoReturnable}。</p>
     */
    @Inject(method = "hasFreeReselection", at = @At("HEAD"), cancellable = true, require = 0)
    private static void dn$forceClientFreeReselection(CallbackInfoReturnable<Boolean> cir) {
        try {
            if (DfsLinkConfig.unlimitedReselect()) {
                cir.setReturnValue(true);
            }
        } catch (Throwable ignored) {
            // 注入点绝不抛。静默放行，DFS 原行为（读本地布尔）不变。
        }
    }
}
