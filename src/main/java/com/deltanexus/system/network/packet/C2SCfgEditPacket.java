package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;
import com.deltanexus.system.config.schema.CfgSchemaProvider;
import net.minecraft.network.FriendlyByteBuf;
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
    public static final int MAX_EDITS = 512;
    /** 单条路径长度上限。 */
    public static final int MAX_PATH_LEN = 256;
    /** 单条值长度上限。 */
    public static final int MAX_VALUE_LEN = 4096;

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

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.CfgHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SCfgEditPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
