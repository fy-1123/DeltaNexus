package com.deltanexus.system.client;

import com.deltanexus.system.client.match.ClientRaidCommand;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

/**
 * 客户端指令统一并入 {@code /dn} 指令树（W7 第①项，W12 拆系统改造）。
 *
 * <p>旧的顶层指令 {@code /dnmatch}、{@code /dnextract} 早已迁入 {@code /dn}。
 * B13-A 删爆破后客户端只剩搜打撤一支：</p>
 *
 * <pre>
 * /dn raid     [list|refresh|join &lt;id&gt;|ready [bool]|leave]   搜打撤（无参 = 打开搜打撤大厅）
 * /dn config   [world]                                        游戏内配置页（W16；B12-B 起自绘，无前置库）
 * </pre>
 *
 * <p><b>W12 删除</b>：{@code /dn match} 与 {@code /dn extract} 两个根（服务端的指令镜像
 * {@code /dn admin} 仍由 {@code CommandDN#attachAdminMirror} 注册并 redirect 到各管理子节点）。
 * 撤离点管理移到 {@code /dn raid extract ...}；客户端不再需要独立的撤离点调试指令，因此
 * {@code ClientExtractCommand} / {@code ClientMatchCommand} 两个类随之删除，由
 * {@link ClientRaidCommand} 取代。</p>
 *
 * <p>实现依赖 Brigadier 的节点合并语义：{@code CommandDispatcher.register(Commands.literal("dn")...)}
 * 在 {@code /dn} 根已存在时会复用该根并递归合并子节点（见 {@code CommandNode#addChild}），
 * 因此客户端无需感知服务端是否已注册 {@code /dn}，也不会出现两个 {@code /dn} 根。</p>
 *
 * <p>子命令均为客户端本地执行，不需要 OP。P 键终端与 Web 编辑器已废除，配置入口保留为
 * <b>指令</b>（{@code /dn config ...}）；裸 {@code /dn} 不再挂 {@code executes}，
 * 因此回落到服务端注册的 {@code /dn help}。</p>
 */
public final class DnClientCommands {

    private DnClientCommands() {
    }

    /** 在 {@code RegisterClientCommandsEvent} 中调用。 */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("dn")
                .then(ClientRaidCommand.node())
                .then(com.deltanexus.system.client.hud.ClientHudCommand.node())
                // W16：游戏内配置页（B12-B 起界面全自绘，不再有前置库；服务端环境下只回一条提示）
                .then(com.deltanexus.system.client.config.ClientConfigCommand.node()));
    }
}
