package com.deltanexus.system.network.packet;

import com.deltanexus.system.config.schema.CfgSchemaJson;
import com.deltanexus.system.config.schema.CfgSchemaProvider;
import com.deltanexus.system.config.schema.CfgSchemas;
import com.deltanexus.system.config.schema.CfgSuggests;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import com.google.gson.JsonObject;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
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

    public static void handle(C2SCfgRequestPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
            boolean allowed = PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
            if (!allowed) {
                // 空 schema + 空内容：客户端会显示「需要管理员权限」而不是一片空白
                PacketHandler.sendToPlayer(player, new S2CCfgSchemaPacket(msg.pageId, msg.fileId,
                        new JsonObject(), new JsonObject(), List.of()));
                return;
            }
            var schema = CfgSchemas.byPage(msg.pageId);
            if (schema == null) {
                PacketHandler.sendToPlayer(player, new S2CCfgSchemaPacket(msg.pageId, msg.fileId,
                        new JsonObject(), new JsonObject(), List.of("未知配置页: " + msg.pageId)));
                return;
            }
            List<String> fileIds = CfgSchemaProvider.listFileIds(msg.pageId);
            // 多文件页面没指定文件时用第一个（通常是唯一的那个示例文件）。
            // B10g：这段语义收进 CfgSchemaProvider.effectiveFileId，与 resolve() 共用一份，
            // 避免「请求侧替换了、保存/回执侧没替换」这种两套规则各走一边的事故。
            String fileId = CfgSchemaProvider.effectiveFileId(msg.pageId, msg.fileId);
            // B11 补全：候选值（维度 id / 撤离点 id / 战局 id）是运行期才确定的，
            // 静态 schema 里写不了，所以每次请求现算一份挂上去。
            JsonObject schemaJson = CfgSchemaJson.encode(
                    CfgSuggests.apply(schema, msg.pageId, player.getServer()));
            JsonObject values = CfgSchemaProvider.snapshot(msg.pageId, fileId);
            PacketHandler.sendToPlayer(player, new S2CCfgSchemaPacket(
                    msg.pageId, fileId, schemaJson, values, fileIds));
        });
    }
}
