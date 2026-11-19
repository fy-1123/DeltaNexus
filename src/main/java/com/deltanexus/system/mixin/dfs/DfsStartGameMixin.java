package com.deltanexus.system.mixin.dfs;

import com.deltanexus.system.compat.dfs.DfsLinkConfig;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SLoadoutOpenPacket;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 把 DFS 开始游戏页右下角的「行前战备」按钮接到本模组的行前战备界面（B11 第 5 条）。
 *
 * <p><b>DFS 那边的现状</b>：{@code mccfk.DeltaForce.java.client.screen.StartGameScreen}
 * 无条件把按钮画出来（{@code pre_battle_rep.png}，496×57 缩到 0.4 → 显示 198×22），
 * 并在 {@code DFGUI_MAIN.m_6375_(double, double, int)}（= {@code mouseClicked}）里调
 * {@code StartGameScreen.isPreBattleRepClicked(localX, localY, refW, refH)}；
 * <b>但 DFS 拿到 {@code true} 之后只做一件事：{@code return true;} —— 吞掉点击，什么都不开。</b>
 * 那个静态方法在全 jar 里零外部调用者，是留给别的模组接的钩子。</p>
 *
 * <p><b>为什么注入点选在 {@code INVOKE ... shift = AFTER} 而不是 HEAD</b>：
 * {@code m_6375_} 开头要先把屏幕像素坐标换算成画布坐标
 * （{@code localX = (int)((mouseX - offsetX) / uiScale)}），{@code offsetX} / {@code offsetY} /
 * {@code uiScale} / {@code refW} / {@code refH} 都是 {@code DFGUI_MAIN} 的私有字段，
 * 在 HEAD 里拿不到（软依赖下不能用 {@code @Shadow} 声明，只能反射，而反射在每帧的点击路径上
 * 既慢又脆）。挂在 DFS 自己算完命中之后，我们直接读它的返回值即可，零坐标换算。</p>
 *
 * <p><b>{@code require = 0} + {@code @Pseudo} 的理由</b>（与 {@code DfsWorkbenchDataMixin} 一致）：
 * DFS 是软依赖，版本不同方法体可能变。目标类或注入点缺失时静默跳过，
 * 而不是让整个客户端启动失败。</p>
 *
 * <p><b>{@code remap = false} 的理由</b>：{@code m_6375_} 虽然形如 SRG 名，但这里是
 * <b>DFS 自己的方法名</b>（DFS 编译时按 MC 映射把自己的 {@code mouseClicked} 也改成了 {@code m_6375_}），
 * 它不在本模组的 refmap 里，走 remap 会被改错。</p>
 *
 * <p><b>放 {@code "client"} 数组而不是 {@code "mixins"}</b>：本 Mixin 引用
 * {@code net.minecraft.client.Minecraft} 与客户端网络包，专用服务端不该加载它。</p>
 */
@Pseudo
@Mixin(targets = "mccfk.DeltaForce.java.client.screen.DFGUI_MAIN", remap = false)
public class DfsStartGameMixin {

    /**
     * 在 DFS 判完「行前战备按钮是否被点」之后接管。
     *
     * <p>只有三件事都成立才打开界面：① 点击确实落在按钮上（DFS 返回 {@code true}）；
     * ② 联动开关 {@code raidEnabled} 为真；③ 玩家对象存在。
     * 任一不成立就原样放行——DFS 自己那句 {@code return true} 继续吞掉点击，行为与装本模组前完全一致。</p>
     */
    @Inject(method = "m_6375_",
            at = @At(value = "INVOKE",
                    target = "Lmccfk/DeltaForce/java/client/screen/StartGameScreen;"
                            + "isPreBattleRepClicked(IIII)Z",
                    shift = At.Shift.AFTER),
            cancellable = true, require = 0)
    private void dn$openLoadout(double mouseX, double mouseY, int button,
                                CallbackInfoReturnable<Boolean> cir) {
        try {
            if (!Boolean.TRUE.equals(cir.getReturnValue())) {
                return;
            }
            if (!DfsLinkConfig.raidEnabled()) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft == null || minecraft.player == null) {
                return;
            }
            // 战备界面是真容器菜单（LoadoutMenu），必须由服务端 openMenu 建起来，
            // 客户端只能发请求包。这与大厅「战备」按钮走的是同一条路。
            PacketHandler.sendToServer(new C2SLoadoutOpenPacket());
            cir.setReturnValue(true);
        } catch (Throwable ignored) {
            // 注入点绝不抛：抛了就是把 DFS 的开始游戏页打崩。静默放行，DFS 原行为不变。
        }
    }
}
