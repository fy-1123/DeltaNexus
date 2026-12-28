package com.deltanexus.system.network.packet;

import com.deltanexus.system.network.ServerPacketRegistry;
import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.loot.LootTable;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端 -&gt; 服务端：在游戏内战利品配置页改一张表的<b>表级字段</b>（0.6.0Beta / W19）。
 *
 * <p>改的是三个字段（{@link LootTable}）：</p>
 * <ul>
 *   <li>{@code display_name}：绑定容器标题栏文字（空白 = 回落默认标题）；</li>
 *   <li>{@code reset_seconds}：搜空后冷却秒数（{@code 0} = 不冷却）；</li>
 *   <li>{@code global}：冷却与已搜格是否全服共享。</li>
 * </ul>
 *
 * <p><b>为什么单独一个包而不复用 {@code C2SSetWorldRulePacket}</b>：那个包的字段语义是
 * 「维度 + 功能位 + 布尔」，与本包（表 id + 字符串 + 长整 + 布尔）完全不同；硬塞进一个包会让
 * 解码分支和权限校验都变成猜谜。新增包只是追加注册项，协议字符串不变（0.6.0 未发布，
 * 见 {@code docs/0.6.0REBUILD-PLAN.md} §5 第 23 条）。</p>
 *
 * <p>服务端处理：玩家功能开关 + OP2 双重门 → 字段合法性校验（表必须已存在、
 * {@code reset_seconds} 落在 {@code 0..}{@link LootTable#MAX_RESET_SECONDS}）→
 * {@link LootConfig#updateTableFields}（内部走 {@code writeRootLocked}：保留未识别顶层键、
 * 只写非默认值、写后回读校验）。</p>
 */
public class C2SSetLootTableFieldsPacket {

    /** 目标表 id（必须已在 {@code tables.json} 里存在）。 */
    public final String tableId;

    /** 容器标题（空白 = 清除自定义标题）。 */
    public final String displayName;

    /** 时间冷却模式下的重置秒数（0 = 不冷却）。 */
    public final long resetSeconds;

    /** 刷新方式：time / match / never。 */
    public final String resetMode;

    /** 是否全服 / 全队共享。 */
    public final boolean global;

    /** 自动绑定目标文本（逗号 / 换行分隔的方块 id 或 {@code #}方块标签）；{@code null} = 本包不改动该字段。 */
    public final String autoBind;

    /** 自动绑定文本长度上限（防呆 / 防畸形包）。 */
    public static final int MAX_AUTO_BIND_TEXT = 4096;

    public C2SSetLootTableFieldsPacket(String tableId, String displayName, long resetSeconds,
                                       String resetMode, boolean global) {
        this(tableId, displayName, resetSeconds, resetMode, global, null);
    }

    public C2SSetLootTableFieldsPacket(String tableId, String displayName, long resetSeconds,
                                       String resetMode, boolean global, String autoBind) {
        this.tableId = tableId == null ? "" : tableId;
        this.displayName = displayName == null ? "" : displayName;
        this.resetSeconds = resetSeconds;
        this.resetMode = resetMode == null ? "" : resetMode.trim();
        this.global = global;
        this.autoBind = autoBind;
    }

    public static void encode(C2SSetLootTableFieldsPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.tableId);
        buf.writeUtf(msg.displayName, 128);
        buf.writeLong(msg.resetSeconds);
        buf.writeUtf(msg.resetMode, 16);
        buf.writeBoolean(msg.global);
        boolean hasAutoBind = msg.autoBind != null;
        buf.writeBoolean(hasAutoBind);
        if (hasAutoBind) {
            buf.writeUtf(msg.autoBind, MAX_AUTO_BIND_TEXT);
        }
    }

    public static C2SSetLootTableFieldsPacket decode(FriendlyByteBuf buf) {
        String tableId = buf.readUtf();
        String displayName = buf.readUtf(128);
        long resetSeconds = buf.readLong();
        String resetMode = buf.readUtf(16);
        boolean global = buf.readBoolean();
        String autoBind = buf.readBoolean() ? buf.readUtf(MAX_AUTO_BIND_TEXT) : null;
        return new C2SSetLootTableFieldsPacket(tableId, displayName, resetSeconds, resetMode, global, autoBind);
    }

    /** 31期 P2：业务逻辑在 {@link com.deltanexus.system.server.handler.LootHandlers}，这里只负责编解码与转发。 */
    public static void handle(C2SSetLootTableFieldsPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnServer(ctx, player -> ServerPacketRegistry.dispatch(msg, player));
    }
}
