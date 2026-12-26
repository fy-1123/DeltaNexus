package com.deltanexus.system.network.packet;

import com.deltanexus.system.grid.GridConfig;
import com.deltanexus.system.grid.ItemSizeConfig;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 服务端 -> 客户端：格式背包配置同步（2.0.2Alpha / 2.0.3Alpha）。
 *
 * <p>携带全部自定义物品尺寸、快捷栏规则，以及物品「类」配置（类颜色 + 物品归属），
 * 客户端以运行时覆盖应用（不写客户端配置文件），保证服务端指令/Web 修改后
 * 客户端渲染与服务端求解一致。玩家登录时发送一次，配置修改后向全体在线玩家广播。</p>
 */
public class SyncGridSizesPacket {

    /** item_id -> {w, h}。 */
    public final Map<String, int[]> sizes;
    /** 变体尺寸：{@code itemId|nbtTemplate} -> {w, h}（按 NBT 区分的物品，变体优先于物品级）。 */
    public final Map<String, int[]> variantSizes;
    /** 快捷栏规则（可能为 null，客户端回退本地配置）。 */
    public final List<String> hotbarRules;
    /** 类名 -> RGB（2.0.3Alpha）。 */
    public final Map<String, int[]> classes;
    /** 物品 -> 类名（2.0.3Alpha）。 */
    public final Map<String, String> itemClass;

    public SyncGridSizesPacket(Map<String, int[]> sizes, Map<String, int[]> variantSizes, List<String> hotbarRules,
                               Map<String, int[]> classes, Map<String, String> itemClass) {
        this.sizes = sizes;
        this.variantSizes = variantSizes;
        this.hotbarRules = hotbarRules;
        this.classes = classes;
        this.itemClass = itemClass;
    }

    public SyncGridSizesPacket(Map<String, int[]> sizes, List<String> hotbarRules,
                               Map<String, int[]> classes, Map<String, String> itemClass) {
        this(sizes, null, hotbarRules, classes, itemClass);
    }

    public static void encode(SyncGridSizesPacket msg, FriendlyByteBuf buf) {
        writeIntArrayMap(buf, msg.sizes, 2, 0);
        writeIntArrayMap(buf, msg.variantSizes == null ? new LinkedHashMap<>() : msg.variantSizes, 2, 0);
        writeStringListOrNull(buf, msg.hotbarRules);
        // 2.0.3Alpha：类配置（2.0.4Alpha：增加透明度，固定 4 分量 RGBA）
        writeIntArrayMap(buf, msg.classes, 4, 255);
        writeStringMap(buf, msg.itemClass);
    }

    public static SyncGridSizesPacket decode(FriendlyByteBuf buf) {
        Map<String, int[]> sizes = readIntArrayMap(buf, 2);
        Map<String, int[]> variantSizes = readIntArrayMap(buf, 2);
        List<String> rules = readStringListOrNull(buf);
        Map<String, int[]> classes = readIntArrayMap(buf, 4);
        Map<String, String> itemClass = readStringMap(buf);
        return new SyncGridSizesPacket(sizes, variantSizes, rules, classes, itemClass);
    }

    // ------------------------------------------------------------------
    // 线格式帮助方法（协议 dn3，字节序列与原内联循环逐字等价）
    // ------------------------------------------------------------------

    /**
     * 写 {@code String -> int[]} 映射：先写条目数，再逐条写 key + 固定 {@code len} 个 VarInt 分量。
     *
     * <p>分量不足 {@code len} 时用 {@code pad} 补齐：类配置的 RGBA 第 4 分量在旧数据里可能缺省，
     * 原实现写 {@code c.length >= 4 ? c[3] : 255}，这里由 {@code pad=255} 复现。</p>
     */
    private static void writeIntArrayMap(FriendlyByteBuf buf, Map<String, int[]> m, int len, int pad) {
        buf.writeVarInt(m.size());
        for (Map.Entry<String, int[]> e : m.entrySet()) {
            int[] v = e.getValue();
            buf.writeUtf(e.getKey());
            for (int i = 0; i < len; i++) {
                buf.writeVarInt(i < v.length ? v[i] : pad);
            }
        }
    }

    /** 读 {@link #writeIntArrayMap} 写出的映射（每条固定 {@code len} 个 VarInt 分量）。 */
    private static Map<String, int[]> readIntArrayMap(FriendlyByteBuf buf, int len) {
        int n = buf.readVarInt();
        Map<String, int[]> m = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            String key = buf.readUtf();
            int[] v = new int[len];
            for (int j = 0; j < len; j++) {
                v[j] = buf.readVarInt();
            }
            m.put(key, v);
        }
        return m;
    }

    /** 写可空字符串列表：null 写 false，否则写 true + 条目数 + 逐条字符串。 */
    private static void writeStringListOrNull(FriendlyByteBuf buf, List<String> list) {
        if (list == null) {
            buf.writeBoolean(false);
            return;
        }
        buf.writeBoolean(true);
        buf.writeVarInt(list.size());
        for (String r : list) {
            buf.writeUtf(r);
        }
    }

    /** 读 {@link #writeStringListOrNull} 写出的列表（false 时返回 null）。 */
    private static List<String> readStringListOrNull(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) {
            return null;
        }
        int n = buf.readVarInt();
        List<String> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            list.add(buf.readUtf());
        }
        return list;
    }

    /** 写 {@code String -> String} 映射：先写条目数，再逐条写 key/value。 */
    private static void writeStringMap(FriendlyByteBuf buf, Map<String, String> m) {
        buf.writeVarInt(m.size());
        for (Map.Entry<String, String> e : m.entrySet()) {
            buf.writeUtf(e.getKey());
            buf.writeUtf(e.getValue());
        }
    }

    /** 读 {@link #writeStringMap} 写出的映射。 */
    private static Map<String, String> readStringMap(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            m.put(buf.readUtf(), buf.readUtf());
        }
        return m;
    }

    public static void handle(SyncGridSizesPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** 客户端处理（2.0.7Alpha 拆分：专用服务器不加载本类）。 */
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    private static class ClientHandler {
        static void handle(SyncGridSizesPacket msg) {
            ItemSizeConfig.applyRuntime(msg.sizes, msg.variantSizes);
            GridConfig.applyRuntime(msg.hotbarRules);
            com.deltanexus.system.grid.GridClassConfig.applyRuntime(msg.classes, msg.itemClass);
        }
    }
}
