package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;
import com.deltanexus.system.menu.WarehouseMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：进入 / 退出仓库界面的「出售模式」（0.3.0Beta，协议 dn3）。
 *
 * <p>0.2.x 的出售模式只是客户端状态：服务端完全不知道玩家正在出售，物品移动的门闸形同虚设。
 * 本包把出售模式提升为<b>服务端权威状态</b>（由 {@link WarehouseMenu} 持有）：</p>
 * <ul>
 *   <li>服务端在出售模式下冻结一切物品移动（{@code GridAwareMenu.clicked} / {@code quickMoveStack} 直接返回），
 *       覆盖左/右键取放、Shift 快捷移动、数字键换位、Q 丢弃、拖拽；</li>
 *   <li>跨格拾取 {@code C2SPickupGridStackPacket} 与旋转 {@code RotationPacket} 同样读取该门闸；</li>
 *   <li>成交仍走 {@link C2STradeSellPacket}（不是点击，不受门闸影响），服务端逐项重新校验来源槽位。</li>
 * </ul>
 *
 * <p>校验：玩家功能开关 + 交易行权限 + 当前菜单必须是仓库菜单。菜单关闭时状态随菜单销毁，
 * 另在 {@code GridService.onMenuClosed} 兜底清除。</p>
 */
public class C2SSellModePacket {

    /** true = 进入出售模式；false = 退出。 */
    public final boolean active;

    public C2SSellModePacket(boolean active) {
        this.active = active;
    }

    public static void encode(C2SSellModePacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.active);
    }

    public static C2SSellModePacket decode(FriendlyByteBuf buf) {
        return new C2SSellModePacket(buf.readBoolean());
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.TradeHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SSellModePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
