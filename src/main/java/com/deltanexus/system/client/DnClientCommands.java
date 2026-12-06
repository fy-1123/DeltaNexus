package com.deltanexus.system.client;

import com.deltanexus.system.client.bomb.ClientBombCommand;
import com.deltanexus.system.client.match.ClientRaidCommand;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

/**
 * 客户端指令统一并入 {@code /dn} 指令树（W7 第①项，W12 拆系统改造）。
 *
 * <p>旧的顶层指令 {@code /dnmatch}、{@code /dnextract}、{@code /dnbomb} 早已迁入 {@code /dn}；
 * W12 起 raid 与 bomb 是两个独立系统，客户端指令同样分开：</p>
 *
 * <pre>
 * /dn raid     [list|refresh|join &lt;id&gt;|ready [bool]|leave]   搜打撤（无参 = 打开搜打撤大厅）
 * /dn bomb     [info|shop|buy &lt;id&gt;|plant|defuse|stopdefuse]   爆破（无参 = 打开爆破大厅）
 * /dn config   [world]                                        游戏内配置页（W16，需安装 ModularUI）
 * </pre>
 *
 * <p><b>W12 删除</b>：{@code /dn match} 与 {@code /dn extract} 两个根（服务端对应的
 * {@code /dn admin} 节点也一起删掉）。撤离点管理移到 {@code /dn raid extract ...}；
 * 客户端不再需要独立的撤离点调试指令，因此 {@code ClientExtractCommand} /
 * {@code ClientMatchCommand} 两个类随之删除，由 {@link ClientRaidCommand} 取代。</p>
 *
 * <p>实现依赖 Brigadier 的节点合并语义：{@code CommandDispatcher.register(Commands.literal("dn")...)}
 * 在 {@code /dn} 根已存在时会复用该根并递归合并子节点（见 {@code CommandNode#addChild}），
 * 因此客户端无需感知服务端是否已注册 {@code /dn}，也不会出现两个 {@code /dn} 根。</p>
 *
 * <p>注册顺序有意义：先注册 {@code /dn raid}（含全部玩家子命令）与 {@code ClientBombCommand}
 * 的 {@code /dn bomb} 局内子命令，最后再注册 {@code /dn bomb} 的<b>无参大厅入口</b>。
 * Brigadier 的 {@code CommandNode#addChild} 在合并同名 literal 时「后注册的 command 覆盖先注册的」，
 * 因此把大厅入口放在最后，{@code /dn bomb} 无参才会开大厅，而 {@code /dn bomb shop} 等子命令
 * 依旧由 {@code ClientBombCommand} 提供。子命令均为客户端本地执行，不需要 OP；
 * <b>唯一例外是裸 {@code /dn} 与 P 键</b>：它们打开的是配置终端面板，打开权限由服务端判 OP 2
 * （用户 m00004），客户端只发 {@code C2STerminalOpenPacket}。</p>
 *
 * <p><b>B8 主入口（用户 m03783）</b>：{@code /dn} 裸指令改为<b>打开终端界面</b>，不再打印一大段帮助。
 * 这靠的正是上面那条合并语义——客户端给 {@code /dn} 挂的 {@code executes} 会覆盖服务端
 * {@code CommandDN} 注册的 {@code executes(help)}（{@code ClientCommandHandler.mergeServerCommands}
 * 把客户端节点合进服务端副本，{@code addChild} 见同名节点时用后到的 command 覆盖）。
 * 帮助文案没丢：终端界面里每个入口都写清了它对应的旧指令，{@code /dn help} 也照旧可用。</p>
 */
public final class DnClientCommands {

    private DnClientCommands() {
    }

    /** 在 {@code RegisterClientCommandsEvent} 中调用。 */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("dn")
                // B8：裸 /dn 打开终端界面（覆盖服务端的 executes(help)，见类 javadoc）。
                // 用户 m00004：面板打开权限在服务端判 OP 2（与 P 键同一条链路），客户端只发请求。
                .executes(context -> {
                    com.deltanexus.system.network.PacketHandler.sendToServer(
                            new com.deltanexus.system.network.packet.C2STerminalOpenPacket());
                    return 1;
                })
                .then(ClientRaidCommand.node())
                .then(ClientBombCommand.node())
                // 放在 ClientBombCommand 之后：合并同名 literal 时后注册的 executes 生效 → 无参 /dn bomb 开大厅
                .then(ClientRaidCommand.bombNode())
                .then(com.deltanexus.system.client.hud.ClientHudCommand.node())
                // W16：游戏内配置页（W18 起 ModularUI 为必需前置；服务端/缺库环境只回一条提示）
                .then(com.deltanexus.system.client.config.ClientConfigCommand.node()));
    }
}
