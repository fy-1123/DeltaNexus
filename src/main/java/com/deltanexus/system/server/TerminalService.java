package com.deltanexus.system.server;

import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.OpenScreenPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * P 键终端面板（{@code TerminalScreen}）的服务端准入。
 *
 * <p>面板里全是配置页（战局 / 战利品 / 弹道 / 世界规则……），每个配置包在服务端本来就会再判一次
 * OP 2（见 {@code C2SCfgRequestPacket} 等）。但「能不能打开这扇门」不该由客户端自行决定——
 * 客户端 {@code LocalPlayer} 的权限等级只在单机局域网开放时被同步，联机服务器上恒为 0，
 * 因此按键与 {@code /dn} 裸指令都改成向服务端请求，由这里判定后再回包开界面。</p>
 *
 * <p>门槛与配置包保持一致：{@code hasPermissions(2)}。</p>
 */
public final class TerminalService {

    /** 打开终端面板所需的最低权限等级（与配置编辑包一致）。 */
    public static final int REQUIRED_PERMISSION = 2;

    private TerminalService() {
    }

    /** 纯逻辑门槛：权限等级达到 {@link #REQUIRED_PERMISSION} 即放行。 */
    public static boolean allowed(int permissionLevel) {
        return permissionLevel >= REQUIRED_PERMISSION;
    }

    /**
     * 处理一次「请求打开终端面板」。
     *
     * @return {@code true} 已放行并发出开界面包；{@code false} 权限不足（已给玩家一条提示）
     */
    public static boolean requestOpen(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        if (!player.hasPermissions(REQUIRED_PERMISSION)) {
            player.sendSystemMessage(Component.translatable(
                    "msg.dn.terminal.no_permission", REQUIRED_PERMISSION));
            return false;
        }
        PacketHandler.sendToPlayer(player,
                new OpenScreenPacket(OpenScreenPacket.SCREEN_TERMINAL, "", "", true));
        return true;
    }
}
