package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;
import com.deltanexus.system.config.schema.CfgSchemas;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：请求某页配置的 schema + 当前值（0.6.0Beta B7，通用配置编辑器）。
 *
 * <p><b>一个包服务全部配置页</b>：请求里带页面 id（{@code "raid"} / {@code "loot"} / …）与可选的文件 id
 * （战局、爆破这类一页多文件的页面），服务端回 {@link S2CCfgSchemaPacket}。</p>
 *
 * <p><b>为什么不做成「一页一个包」</b>：19 个配置页各写一对包就是 38 个类 + 38 处注册，而且以后加页
 * 还要再改注册表。schema 驱动的意义就在于「加页只加一份 {@code CfgSchema}」，包必须跟着通用化。</p>
 *
 * <p>权限：功能总开关 + OP2（与其它管理包一致）。无权限也回包（空 schema + 空内容），
 * 否则界面会永远卡在「正在读取…」。</p>
 */
public class C2SCfgRequestPacket {

    /** 页面 id（见 {@link CfgSchemas#pageIds()}）。 */
    public final String pageId;
    /** 文件 id（单文件页面传空串）。 */
    public final String fileId;

    public C2SCfgRequestPacket(String pageId, String fileId) {
        this.pageId = pageId == null ? "" : pageId;
        this.fileId = fileId == null ? "" : fileId;
    }

    public static void encode(C2SCfgRequestPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.pageId, 64);
        buf.writeUtf(msg.fileId, 64);
    }

    public static C2SCfgRequestPacket decode(FriendlyByteBuf buf) {
        return new C2SCfgRequestPacket(buf.readUtf(64), buf.readUtf(64));
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.CfgHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SCfgRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
