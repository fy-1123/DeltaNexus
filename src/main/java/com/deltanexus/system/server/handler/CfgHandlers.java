package com.deltanexus.system.server.handler;

import com.deltanexus.system.config.schema.CfgSchemaJson;
import com.deltanexus.system.config.schema.CfgSchemaProvider;
import com.deltanexus.system.config.schema.CfgSchemas;
import com.deltanexus.system.config.schema.CfgSuggests;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SCfgArrayPacket;
import com.deltanexus.system.network.packet.C2SCfgEditPacket;
import com.deltanexus.system.network.packet.C2SCfgRequestPacket;
import com.deltanexus.system.network.packet.C2SConfigScenePacket;
import com.deltanexus.system.network.packet.S2CCfgSchemaPacket;
import com.deltanexus.system.server.PermissionManager;
import com.google.gson.JsonObject;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** 31期 P2：CfgHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class CfgHandlers {

    private CfgHandlers() {
    }

    public static void handleCfgArray(C2SCfgArrayPacket msg, ServerPlayer player) {
        if (!PermissionManager.canUseFeatures(player) || !player.hasPermissions(2)) {
            PacketHandler.sendToPlayer(player, new S2CCfgSchemaPacket(msg.pageId, msg.fileId,
                    new com.google.gson.JsonObject(), new com.google.gson.JsonObject(),
                    List.of(), List.of("需要管理员权限")));
            return;
        }
        CfgSchemaProvider.Result result;
        if (msg.key.isBlank()) {
            result = CfgSchemaProvider.mutateArray(msg.pageId, msg.fileId, msg.arrayPath, msg.index);
        } else {
            result = CfgSchemaProvider.mutateMapKey(msg.pageId, msg.fileId, msg.arrayPath, msg.key);
        }
        if (result.ok()) {
            player.sendSystemMessage(Component.translatable("msg.dn.config.saved"));
        }
        PacketHandler.sendToPlayer(player,
                CfgHandlers.snapshot(msg.pageId, msg.fileId, result, player.getServer()));
    }

/** 供 GameTest 直调的落盘入口（不走网络）。 */

    public static CfgSchemaProvider.Result applyDirect(ServerPlayer player, C2SCfgArrayPacket msg) {
        if (player == null || msg == null
                || !PermissionManager.canUseFeatures(player) || !player.hasPermissions(2)) {
            return new CfgSchemaProvider.Result(false, List.of("需要管理员权限"), null);
        }
        if (msg.key.isBlank()) {
            return CfgSchemaProvider.mutateArray(msg.pageId, msg.fileId, msg.arrayPath, msg.index);
        }
        return CfgSchemaProvider.mutateMapKey(msg.pageId, msg.fileId, msg.arrayPath, msg.key);
    
    }

    public static void handleCfgEdit(C2SCfgEditPacket msg, ServerPlayer player) {
        if (!PermissionManager.canUseFeatures(player) || !player.hasPermissions(2)) {
            PacketHandler.sendToPlayer(player, new S2CCfgSchemaPacket(msg.pageId, msg.fileId,
                    new com.google.gson.JsonObject(), new com.google.gson.JsonObject(),
                    List.of(), List.of("需要管理员权限")));
            return;
        }
        CfgSchemaProvider.Result result = CfgSchemaProvider.applyEdits(
                msg.pageId, msg.fileId, msg.edits);
        if (result.ok()) {
            player.sendSystemMessage(Component.translatable("msg.dn.config.saved"));
        }
        PacketHandler.sendToPlayer(player, snapshot(msg.pageId, msg.fileId, result, player.getServer()));
    }

/**
     * 组一份回执快照（保存成功与失败共用）。
     *
     * <p>成功时用**回读的文件内容**而不是提交上来的值：文件可能被 clamp 过，回读才是真值。</p>
     */

    public static S2CCfgSchemaPacket snapshot(String pageId, String fileId, CfgSchemaProvider.Result result) {
        return snapshot(pageId, fileId, result, null);
    
    }

/**
     * 组一份回执快照，带服务端用于现算补全候选（B11）。
     *
     * <p>保存后的回执也必须带候选值：客户端拿到它会把整张表单重建一次，
     * 没有候选的 schema 会让刚出现的下拉又变回输入框。</p>
     */

    public static S2CCfgSchemaPacket snapshot(String pageId, String fileId, CfgSchemaProvider.Result result, net.minecraft.server.MinecraftServer server) {
        var schema = com.deltanexus.system.config.schema.CfgSchemas.byPage(pageId);
        com.google.gson.JsonObject schemaJson = schema == null
                ? new com.google.gson.JsonObject()
                : com.deltanexus.system.config.schema.CfgSchemaJson.encode(
                        com.deltanexus.system.config.schema.CfgSuggests.apply(schema, pageId, server));
        // B10g：回执必须带「真正读写的那份文件」的 id，不能原样透传客户端传来的空串。
        // 否则 ClientCfgState.fileId 被写成空串 → 标题丢了 [文件名]、下一次保存又变回「没指定」，
        // 玩家每次都要重新选文件，观感就是「保存没生效」。
        String realFileId = CfgSchemaProvider.effectiveFileId(pageId, fileId);
        com.google.gson.JsonObject values = result.json() == null
                ? CfgSchemaProvider.snapshot(pageId, realFileId)
                : result.json();
        return new S2CCfgSchemaPacket(pageId, realFileId, schemaJson, values,
                CfgSchemaProvider.listFileIds(pageId), result.errors());
    
    }

/** 供 GameTest 直调的落盘入口（不走网络）。 */

    public static CfgSchemaProvider.Result applyDirect(ServerPlayer player, C2SCfgEditPacket msg) {
        if (player == null || msg == null
                || !PermissionManager.canUseFeatures(player) || !player.hasPermissions(2)) {
            return new CfgSchemaProvider.Result(false, List.of("需要管理员权限"), null);
        }
        return CfgSchemaProvider.applyEdits(msg.pageId, msg.fileId, msg.edits);
    
    }

    public static void handleCfgRequest(C2SCfgRequestPacket msg, ServerPlayer player) {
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
    }

/**
     * 处理：切到服务端主线程后交给配置场景服务。
     *
     * @param msg 包体
     * @param ctx 网络上下文
     */

    public static void handleConfigScene(C2SConfigScenePacket msg, ServerPlayer player) {
        com.deltanexus.system.config.scene.ConfigSceneService.enter(player, msg.scene);
    }
}
