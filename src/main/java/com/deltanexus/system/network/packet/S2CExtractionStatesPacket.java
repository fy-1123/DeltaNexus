package com.deltanexus.system.network.packet;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * S2C：下发某个玩家当前可见的撤离点状态列表（0.6.0Beta W3，方案 §5.3 / §10.1）。
 *
 * <p>整体替换语义：客户端收到后直接用本列表覆盖本地缓存（空列表 = 清空），
 * 因此这里不需要增量同步协议。</p>
 *
 * <p>{@code requirementSummary} 为「语言键|参数…」内联格式，由客户端 HUD 解析渲染；
 * 具体键见 {@code ExtractService#requirementSummary} 的常量（{@code msg.dn.extract.need.*}）。</p>
 *
 * <p><b>B8-4 新增坐标（用户 m03784「HUD辅助/增强系统」）</b>：{@code centerX/Y/Z} 是撤离点
 * 范围的中心点、{@code dimension} 是它所在的维度 id。HUD 用它们算「距离」与「方向箭头」——
 * 没有坐标的话，玩家只能知道「有个点叫 example」，不知道往哪走。中心点由服务端算好再发，
 * 客户端不解析 {@code box}/{@code cylinder} 结构（形状是配置细节，不该漏到客户端）。</p>
 *
 * <p>接线由 Lead 完成（{@code PacketHandler} 内注册，协议版本 {@code dn6}）。</p>
 */
public final class S2CExtractionStatesPacket {

    /** 单个拉闸点（B12-F：Xaero 地图上画拉闸点用）。 */
    public record Lever(String key, double x, double y, double z) {
    }

    /** 单个撤离点在网络上的状态。 */
    public record Entry(String pointId,
                        String displayNameKey,
                        int phaseOrdinal,
                        String requirementSummary,
                        int secondsRemaining,
                        double centerX,
                        double centerY,
                        double centerZ,
                        String dimension,
                        String shape,
                        boolean usable,
                        double g0,
                        double g1,
                        double g2,
                        double g3,
                        double g4,
                        double g5,
                        List<Lever> levers) {

        public Entry {
            levers = levers == null ? List.of() : List.copyOf(levers);
        }

        /**
         * B12-F 之前的十七参构造（几何齐全、无拉闸点）。
         */
        public Entry(String pointId, String displayNameKey, int phaseOrdinal,
                     String requirementSummary, int secondsRemaining,
                     double centerX, double centerY, double centerZ, String dimension,
                     String shape, boolean usable,
                     double g0, double g1, double g2, double g3, double g4, double g5) {
            this(pointId, displayNameKey, phaseOrdinal, requirementSummary, secondsRemaining,
                    centerX, centerY, centerZ, dimension, shape, usable,
                    g0, g1, g2, g3, g4, g5, List.of());
        }

        /**
         * 旧九参构造（B11 之前的调用点用）。
         *
         * <p>几何缺失时 {@code shape} 为空串、{@code usable} 为 false、六个几何分量全 0——
         * 客户端据此<b>不画范围框</b>（画一个 0 体积的框没有意义，还会在原点闪一个白点）。</p>
         */
        public Entry(String pointId, String displayNameKey, int phaseOrdinal,
                     String requirementSummary, int secondsRemaining,
                     double centerX, double centerY, double centerZ, String dimension) {
            this(pointId, displayNameKey, phaseOrdinal, requirementSummary, secondsRemaining,
                    centerX, centerY, centerZ, dimension, "", false,
                    0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, List.of());
        }

        /** @return 是否是盒形范围（{@code g0..g5} = minX/minY/minZ/maxX/maxY/maxZ）。 */
        public boolean boxShape() {
            return "box".equalsIgnoreCase(shape);
        }

        /** @return 是否是圆柱范围（{@code g0..g4} = x/y/z/radius/height）。 */
        public boolean cylinderShape() {
            return "cylinder".equalsIgnoreCase(shape);
        }

        /** @return 是否带可渲染的几何（形状已知且体积为正）。 */
        public boolean hasGeometry() {
            if (boxShape()) {
                return g3 > g0 && g4 > g1 && g5 > g2;
            }
            if (cylinderShape()) {
                return g3 > 0.0D;
            }
            return false;
        }
    }

    /** 列表长度上限（防御异常数据）。 */
    public static final int MAX_ENTRIES = 64;
    /** 单个撤离点附带的拉闸点上限。 */
    public static final int MAX_LEVERS = 32;
    /** 字段长度上限。 */
    private static final int MAX_POINT_ID_LEN = 64;
    private static final int MAX_DISPLAY_KEY_LEN = 96;
    private static final int MAX_SUMMARY_LEN = 256;
    private static final int MAX_DIMENSION_LEN = 96;
    private static final int MAX_SHAPE_LEN = 16;
    private static final int MAX_LEVER_KEY_LEN = 96;

    /** 撤离点状态列表（永不 null）。 */
    public final List<Entry> entries;

    public S2CExtractionStatesPacket(List<Entry> entries) {
        if (entries == null || entries.isEmpty()) {
            this.entries = List.of();
        } else {
            List<Entry> copy = new ArrayList<>(Math.min(entries.size(), MAX_ENTRIES));
            for (Entry entry : entries) {
                if (entry == null) {
                    continue;
                }
                copy.add(normalize(entry));
                if (copy.size() >= MAX_ENTRIES) {
                    break;
                }
            }
            this.entries = List.copyOf(copy);
        }
    }

    /** 归一化字段：null → 空串、超长按协议上限截断（避免 writeUtf 抛「String too long」）。 */
    private static Entry normalize(Entry entry) {
        return new Entry(
                clamp(entry.pointId(), MAX_POINT_ID_LEN),
                clamp(entry.displayNameKey(), MAX_DISPLAY_KEY_LEN),
                entry.phaseOrdinal(),
                clamp(entry.requirementSummary(), MAX_SUMMARY_LEN),
                Math.max(0, entry.secondsRemaining()),
                safe(entry.centerX()),
                safe(entry.centerY()),
                safe(entry.centerZ()),
                clamp(entry.dimension(), MAX_DIMENSION_LEN),
                clamp(entry.shape(), MAX_SHAPE_LEN),
                entry.usable(),
                safe(entry.g0()),
                safe(entry.g1()),
                safe(entry.g2()),
                safe(entry.g3()),
                safe(entry.g4()),
                safe(entry.g5()),
                normalizeLevers(entry.levers()));
    }

    /** 拉闸点归一化：坏元素丢弃、超长截断、坐标非有限值置 0。 */
    private static List<Lever> normalizeLevers(List<Lever> levers) {
        if (levers == null || levers.isEmpty()) {
            return List.of();
        }
        List<Lever> copy = new ArrayList<>(Math.min(levers.size(), MAX_LEVERS));
        for (Lever lever : levers) {
            if (lever == null) {
                continue;
            }
            copy.add(new Lever(clamp(lever.key(), MAX_LEVER_KEY_LEN),
                    safe(lever.x()), safe(lever.y()), safe(lever.z())));
            if (copy.size() >= MAX_LEVERS) {
                break;
            }
        }
        return List.copyOf(copy);
    }

    /** NaN / 无穷大统一成 0：写进 buf 的 double 若为 NaN，客户端算距离会得到 NaN 并画出乱码箭头。 */
    private static double safe(double value) {
        return Double.isFinite(value) ? value : 0.0D;
    }

    private static String clamp(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    public static void encode(S2CExtractionStatesPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.entries.size());
        for (Entry entry : msg.entries) {
            buf.writeUtf(nullToEmpty(entry.pointId()), MAX_POINT_ID_LEN);
            buf.writeUtf(nullToEmpty(entry.displayNameKey()), MAX_DISPLAY_KEY_LEN);
            buf.writeVarInt(entry.phaseOrdinal());
            buf.writeUtf(nullToEmpty(entry.requirementSummary()), MAX_SUMMARY_LEN);
            buf.writeVarInt(Math.max(0, entry.secondsRemaining()));
            // B8-4：坐标 + 维度（HUD 算距离与方向）
            buf.writeDouble(entry.centerX());
            buf.writeDouble(entry.centerY());
            buf.writeDouble(entry.centerZ());
            buf.writeUtf(nullToEmpty(entry.dimension()), MAX_DIMENSION_LEN);
            // B11：形状 + 可用性 + 六个几何分量（HUD 画范围框；形状是 box 时 g0..g5 = min/max）
            buf.writeUtf(nullToEmpty(entry.shape()), MAX_SHAPE_LEN);
            buf.writeBoolean(entry.usable());
            buf.writeDouble(entry.g0());
            buf.writeDouble(entry.g1());
            buf.writeDouble(entry.g2());
            buf.writeDouble(entry.g3());
            buf.writeDouble(entry.g4());
            buf.writeDouble(entry.g5());
            // B12-F：拉闸点（Xaero 地图画点 / 点击标记）
            buf.writeVarInt(entry.levers().size());
            for (Lever lever : entry.levers()) {
                buf.writeUtf(nullToEmpty(lever.key()), MAX_LEVER_KEY_LEN);
                buf.writeDouble(lever.x());
                buf.writeDouble(lever.y());
                buf.writeDouble(lever.z());
            }
        }
    }

    public static S2CExtractionStatesPacket decode(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size <= 0) {
            return new S2CExtractionStatesPacket(List.of());
        }
        size = Math.min(size, MAX_ENTRIES);
        List<Entry> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            String pointId = buf.readUtf(MAX_POINT_ID_LEN);
            String displayNameKey = buf.readUtf(MAX_DISPLAY_KEY_LEN);
            int phaseOrdinal = buf.readVarInt();
            String requirementSummary = buf.readUtf(MAX_SUMMARY_LEN);
            int secondsRemaining = Math.max(0, buf.readVarInt());
            double centerX = buf.readDouble();
            double centerY = buf.readDouble();
            double centerZ = buf.readDouble();
            String dimension = buf.readUtf(MAX_DIMENSION_LEN);
            // B11：形状 + 可用性 + 六个几何分量
            String shape = buf.readUtf(MAX_SHAPE_LEN);
            boolean usable = buf.readBoolean();
            double g0 = buf.readDouble();
            double g1 = buf.readDouble();
            double g2 = buf.readDouble();
            double g3 = buf.readDouble();
            double g4 = buf.readDouble();
            double g5 = buf.readDouble();
            int leverCount = Math.min(Math.max(0, buf.readVarInt()), MAX_LEVERS);
            List<Lever> levers = new ArrayList<>(leverCount);
            for (int j = 0; j < leverCount; j++) {
                String leverKey = buf.readUtf(MAX_LEVER_KEY_LEN);
                double lx = buf.readDouble();
                double ly = buf.readDouble();
                double lz = buf.readDouble();
                levers.add(new Lever(leverKey, lx, ly, lz));
            }
            entries.add(new Entry(pointId, displayNameKey, phaseOrdinal, requirementSummary,
                    secondsRemaining, centerX, centerY, centerZ, dimension,
                    shape, usable, g0, g1, g2, g3, g4, g5, levers));
        }
        return new S2CExtractionStatesPacket(entries);
    }

    public static void handle(S2CExtractionStatesPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /** 仅客户端；服务端不会加载（{@link DnPacket#runOnClient} 包了 DistExecutor）。 */
    @net.minecraftforge.api.distmarker.OnlyIn(net.minecraftforge.api.distmarker.Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CExtractionStatesPacket msg) {
            // 服务端 Entry -> 客户端 Entry：两侧 record 组件同名同序，但类型不同，必须显式映射
            List<com.deltanexus.system.client.extract.ClientExtractState.Entry> mapped =
                    new ArrayList<>(msg.entries.size());
            for (Entry entry : msg.entries) {
                List<com.deltanexus.system.client.extract.ClientExtractState.Lever> levers =
                        new ArrayList<>(entry.levers().size());
                for (Lever lever : entry.levers()) {
                    levers.add(new com.deltanexus.system.client.extract.ClientExtractState.Lever(
                            lever.key(), lever.x(), lever.y(), lever.z()));
                }
                mapped.add(new com.deltanexus.system.client.extract.ClientExtractState.Entry(
                        entry.pointId(),
                        entry.displayNameKey(),
                        entry.phaseOrdinal(),
                        entry.requirementSummary(),
                        entry.secondsRemaining(),
                        entry.centerX(),
                        entry.centerY(),
                        entry.centerZ(),
                        entry.dimension(),
                        entry.shape(),
                        entry.usable(),
                        entry.g0(),
                        entry.g1(),
                        entry.g2(),
                        entry.g3(),
                        entry.g4(),
                        entry.g5(),
                        levers));
            }
            com.deltanexus.system.client.extract.ClientExtractState.setStates(mapped);
        }
    }
}
