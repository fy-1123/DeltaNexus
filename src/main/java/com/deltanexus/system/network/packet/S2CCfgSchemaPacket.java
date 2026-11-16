package com.deltanexus.system.network.packet;

import com.deltanexus.system.config.schema.CfgSchemaJson;
import com.deltanexus.system.config.schema.CfgSchemaProvider;
import com.google.gson.JsonObject;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 服务端 -&gt; 客户端：某页配置的 schema + 当前值（0.6.0Beta B7，通用配置编辑器）。
 *
 * <p>对应 {@link C2SCfgRequestPacket}。三段数据：</p>
 * <ul>
 *   <li><b>schema</b>：字段树（怎么编辑），见 {@link CfgSchemaJson}；</li>
 *   <li><b>values</b>：配置文件当前内容（编辑什么）；</li>
 *   <li><b>fileIds</b>：多文件页面可选的文件 id（战局 / 爆破用，界面画成下拉）。</li>
 * </ul>
 *
 * <p>schema 与 values 都用 JSON 字符串走 {@code writeUtf}——字段树是递归结构，逐字段写二进制要
 * 为「有没有子字段 / 有没有范围 / 是不是多行」各写一遍长度前缀，容易错；JSON 一份代码同时服务
 * 网络、日志与测试。</p>
 *
 * <p><b>长度上限</b>：{@code writeUtf} 的上限是字符数，战局 schema 实测约 3–5 KB，给 32767 足够，
 * 超了会抛异常（说明 schema 写爆了，应该在开发期就发现）。</p>
 */
public class S2CCfgSchemaPacket {

    /** {@code writeUtf} 的长度上限（字符）。 */
    private static final int MAX_JSON_LEN = 32_767;
    /** 单条错误文案上限。 */
    private static final int MAX_ERROR_LEN = 256;

    /** 页面 id。 */
    public final String pageId;
    /** 实际生效的文件 id（多文件页面由服务端选好回传）。 */
    public final String fileId;
    /** schema JSON（字段树）。 */
    public final JsonObject schema;
    /** 配置当前内容。 */
    public final JsonObject values;
    /** 多文件页面的可选文件 id；单文件页面为空表。 */
    public final List<String> fileIds;
    /**
     * 错误清单（空表 = 一切正常）。
     *
     * <p><b>为什么错误挂在快照包上而不是单独一个结果包</b>：保存失败时界面既要知道「哪里错了」，
     * 也要拿到「服务端现在的真实值」——分成两个包会出现「先收到成功再收到失败」这类顺序歧义。
     * 一次请求一次回执，语义只有一种。</p>
     */
    public final List<String> errors;

    public S2CCfgSchemaPacket(String pageId, String fileId, JsonObject schema, JsonObject values,
                              List<String> fileIds) {
        this(pageId, fileId, schema, values, fileIds, List.of());
    }

    public S2CCfgSchemaPacket(String pageId, String fileId, JsonObject schema, JsonObject values,
                              List<String> fileIds, List<String> errors) {
        this.pageId = pageId == null ? "" : pageId;
        this.fileId = fileId == null ? "" : fileId;
        this.schema = schema == null ? new JsonObject() : schema;
        this.values = values == null ? new JsonObject() : values;
        this.fileIds = fileIds == null ? List.of() : List.copyOf(fileIds);
        this.errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public boolean ok() {
        return this.errors.isEmpty();
    }

    public static void encode(S2CCfgSchemaPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.pageId, 64);
        buf.writeUtf(msg.fileId, 64);
        buf.writeUtf(msg.schema.toString(), MAX_JSON_LEN);
        buf.writeUtf(msg.values.toString(), MAX_JSON_LEN);
        buf.writeVarInt(msg.fileIds.size());
        for (String id : msg.fileIds) {
            buf.writeUtf(id, 64);
        }
        buf.writeVarInt(msg.errors.size());
        for (String error : msg.errors) {
            buf.writeUtf(error == null ? "" : error, MAX_ERROR_LEN);
        }
    }

    public static S2CCfgSchemaPacket decode(FriendlyByteBuf buf) {
        String pageId = buf.readUtf(64);
        String fileId = buf.readUtf(64);
        JsonObject schema = parse(buf.readUtf(MAX_JSON_LEN));
        JsonObject values = parse(buf.readUtf(MAX_JSON_LEN));
        int count = buf.readVarInt();
        List<String> fileIds = new ArrayList<>(Math.min(count, 256));
        for (int i = 0; i < count; i++) {
            fileIds.add(buf.readUtf(64));
        }
        int errorCount = buf.readVarInt();
        List<String> errors = new ArrayList<>(Math.min(errorCount, 64));
        for (int i = 0; i < errorCount; i++) {
            errors.add(buf.readUtf(MAX_ERROR_LEN));
        }
        return new S2CCfgSchemaPacket(pageId, fileId, schema, values, fileIds, errors);
    }

    private static JsonObject parse(String text) {
        try {
            var parsed = com.google.gson.JsonParser.parseString(text);
            return parsed != null && parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
        } catch (RuntimeException ignored) {
            // 解析失败：给空对象，界面会显示「读取失败」而不是崩
            return new JsonObject();
        }
    }

    public static void handle(S2CCfgSchemaPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 仅客户端；服务端不会加载（{@link DnPacket#runOnClient} 包了 DistExecutor）。 */
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CCfgSchemaPacket msg) {
            // B10e（用户 m07160「编辑器本身是不是有问题」）：这里曾经走 5 参重载，
            // 把服务端的 errors 整个丢掉 —— 权限不足、未知页面、往返校验失败
            // （「撤离点 X 解析失败，保存后会被丢弃」）全都不显示，玩家只看到一张空表单，
            // 观感就是「编辑器读不到东西」。错误必须一路传到界面。
            com.deltanexus.system.client.config.ClientCfgState.set(
                    msg.pageId, msg.fileId, msg.schema, msg.values, msg.fileIds, msg.errors);
        }
    }
}
