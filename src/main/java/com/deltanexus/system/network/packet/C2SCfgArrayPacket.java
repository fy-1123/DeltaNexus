package com.deltanexus.system.network.packet;

import com.deltanexus.system.config.schema.CfgSchemaProvider;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.server.PermissionManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：数组 / 字典增删一项（0.6.0Beta B7，通用配置编辑器）。
 *
 * <p>为什么单独一个包：{@link C2SCfgEditPacket} 只能「按路径改值」，而数组的增删是**结构变化**
 * （长度会变），用同一套路径值表达要么得整表重传（几百个元素时包很大），要么得先算好新下标
 * （客户端与服务端可能不同步）。这里只传「改哪个数组 + 第几项」：</p>
 * <ul>
 *   <li>{@code index < 0} → 追加到末尾（元素内容由服务端按 schema 的默认值生成）；</li>
 *   <li>{@code index >= 0} → 删掉该项。</li>
 * </ul>
 *
 * <p>字典（MAP）的增删也用这个包：{@code key} 非空时按 key 增删，{@code index} 忽略。</p>
 */
public class C2SCfgArrayPacket {

    /** 单条路径 / key 长度上限。 */
    private static final int MAX_PATH_LEN = 256;

    public final String pageId;
    public final String fileId;
    /** 数组或字典的路径（相对根的 JSON 点路径）。 */
    public final String arrayPath;
    /**
     * 数组下标：{@code < 0} = 追加，{@code >= 0} = 删除。
     * 字典操作用 {@link #key}，这个字段被忽略。
     */
    public final int index;
    /**
     * 字典键（数组操作为空串）。
     *
     * <p>字典「追加」用空 key 表示「新增一项、键名由客户端另发一个 edit 指定」——
     * 实际上界面里新增字典项会先发一个空 key 的追加（服务端生成占位键 {@code new_key}），
     * 再发一条 edit 把键名改成用户输入的名字。这样避免一个包塞两种语义。</p>
     */
    public final String key;

    public C2SCfgArrayPacket(String pageId, String fileId, String arrayPath, int index, String key) {
        this.pageId = pageId == null ? "" : pageId;
        this.fileId = fileId == null ? "" : fileId;
        this.arrayPath = arrayPath == null ? "" : arrayPath;
        this.index = index;
        this.key = key == null ? "" : key;
    }

    public static void encode(C2SCfgArrayPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.pageId, 64);
        buf.writeUtf(msg.fileId, 64);
        buf.writeUtf(msg.arrayPath, MAX_PATH_LEN);
        buf.writeVarInt(msg.index);
        buf.writeUtf(msg.key, MAX_PATH_LEN);
    }

    public static C2SCfgArrayPacket decode(FriendlyByteBuf buf) {
        return new C2SCfgArrayPacket(buf.readUtf(64), buf.readUtf(64), buf.readUtf(MAX_PATH_LEN),
                buf.readVarInt(), buf.readUtf(MAX_PATH_LEN));
    }

    public static void handle(C2SCfgArrayPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> {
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
                    C2SCfgEditPacket.snapshot(msg.pageId, msg.fileId, result, player.getServer()));
        });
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
}
