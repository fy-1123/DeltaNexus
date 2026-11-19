package com.deltanexus.system.network.packet;

import com.deltanexus.system.config.schema.CfgSchemaProvider;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：提交一批配置字段改动（0.6.0Beta B7，通用配置编辑器）。
 *
 * <p><b>为什么是「一批路径 + 值」而不是整份 JSON 覆盖</b>：</p>
 * <ul>
 *   <li><b>安全</b>：客户端只能改 schema 里声明过的路径，改不到 schema 之外的键——整份覆盖等于
 *       把写文件权限交给客户端，篡改一个包就能塞任意字段。</li>
 *   <li><b>并发</b>：两个管理员同时开页时，各改各的字段不会互相覆盖（整份覆盖会丢掉对方刚改的）。</li>
 *   <li><b>审计</b>：服务端日志里能直接看到「谁把哪个字段从什么改成了什么」。</li>
 * </ul>
 *
 * <p>值的传输形式是**字符串**（{@code value}），由服务端按 schema 里的字段类型解释。
 * 这样包只需要一种编码，布尔 / 数字 / 枚举全走 {@code writeUtf}，也不用为每种类型各加一个字段。</p>
 *
 * <p>回执：无论成败都回一份 {@link S2CCfgSchemaPacket}（带 errors），界面据此刷新。</p>
 */
public class C2SCfgEditPacket {

    /** 一次最多提交多少条改动（防滥用；正常保存一页也就几十条）。 */
    private static final int MAX_EDITS = 512;
    /** 单条路径长度上限。 */
    private static final int MAX_PATH_LEN = 256;
    /** 单条值长度上限。 */
    private static final int MAX_VALUE_LEN = 4096;

    public final String pageId;
    public final String fileId;
    /** 改动清单：路径（相对根的 JSON 点路径）→ 新值（字符串形式，{@code null} 表示删键）。 */
    public final List<CfgSchemaProvider.Edit> edits;

    public C2SCfgEditPacket(String pageId, String fileId, List<CfgSchemaProvider.Edit> edits) {
        this.pageId = pageId == null ? "" : pageId;
        this.fileId = fileId == null ? "" : fileId;
        this.edits = edits == null ? List.of() : List.copyOf(edits);
    }

    public static void encode(C2SCfgEditPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.pageId, 64);
        buf.writeUtf(msg.fileId, 64);
        int count = Math.min(msg.edits.size(), MAX_EDITS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            CfgSchemaProvider.Edit edit = msg.edits.get(i);
            buf.writeUtf(edit.path() == null ? "" : edit.path(), MAX_PATH_LEN);
            buf.writeBoolean(edit.value() != null);
            if (edit.value() != null) {
                buf.writeUtf(edit.value(), MAX_VALUE_LEN);
            }
        }
    }

    public static C2SCfgEditPacket decode(FriendlyByteBuf buf) {
        String pageId = buf.readUtf(64);
        String fileId = buf.readUtf(64);
        int count = buf.readVarInt();
        List<CfgSchemaProvider.Edit> edits = new ArrayList<>(Math.min(count, MAX_EDITS));
        for (int i = 0; i < count; i++) {
            String path = buf.readUtf(MAX_PATH_LEN);
            String value = buf.readBoolean() ? buf.readUtf(MAX_VALUE_LEN) : null;
            edits.add(new CfgSchemaProvider.Edit(path, value));
        }
        return new C2SCfgEditPacket(pageId, fileId, edits);
    }

    public static void handle(C2SCfgEditPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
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
        });
    }

    /**
     * 组一份回执快照（保存成功与失败共用）。
     *
     * <p>成功时用**回读的文件内容**而不是提交上来的值：文件可能被 clamp 过，回读才是真值。</p>
     */
    static S2CCfgSchemaPacket snapshot(String pageId, String fileId, CfgSchemaProvider.Result result) {
        return snapshot(pageId, fileId, result, null);
    }

    /**
     * 组一份回执快照，带服务端用于现算补全候选（B11）。
     *
     * <p>保存后的回执也必须带候选值：客户端拿到它会把整张表单重建一次，
     * 没有候选的 schema 会让刚出现的下拉又变回输入框。</p>
     */
    static S2CCfgSchemaPacket snapshot(String pageId, String fileId, CfgSchemaProvider.Result result,
                                       net.minecraft.server.MinecraftServer server) {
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
}
