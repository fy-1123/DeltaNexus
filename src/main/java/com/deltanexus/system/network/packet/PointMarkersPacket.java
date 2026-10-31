package com.deltanexus.system.network.packet;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import com.deltanexus.system.network.packet.PointMarkersTypes.MarkerPoint;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

/**
 * 服务端 -&gt; 客户端：下发「世界点位标记」列表（0.6.0Beta W12 点位显示系统，S2C）。
 *
 * <p>服务端只在两个条件同时满足时才发：玩家<b>权限等级 &ge; 2（OP2）</b>、
 * 且该玩家的点位显示<b>开关是开的</b>（{@link PointMarkersTogglePacket} 切换）。
 * 内容是该玩家<b>当前维度</b>里已配置的点位：出生点、撤离点、C4 下包点、拆包点、
 * 购买区、刷兵点。包体自带维度 id，客户端只在「本地维度 == 包维度」时渲染，
 * 因此切维度后旧包不会被画到新维度里去。</p>
 *
 * <p><b>只带数据不带文案</b>：{@code label} 是配置 id / 点位组名（本身没有翻译），
 * 类型文案由客户端用 {@link PointMarkersTypes#labelKeyOf(int)} 翻译，缺键时退回
 * {@link PointMarkersTypes#shortLabelOf(int)} 的 ASCII 缩写。</p>
 *
 * <p><b>上限</b>：{@link #MAX_MARKERS} 条、标签 {@link PointMarkersTypes#MAX_LABEL} 字符、
 * 维度 id 256 字符；解码端全部做截断，畸形包不会撑爆内存或画出失控的标记海。</p>
 *
 * <p><b>注册</b>：由 Lead 在 {@code PacketHandler#register()} 追加一行
 * {@code s2c(PointMarkersPacket.class, PointMarkersPacket::encode, PointMarkersPacket::decode,
 * PointMarkersPacket::handle);}（以及 C2S 方向的 {@link PointMarkersTogglePacket}）。
 * 本类不能自行注册，{@code PacketHandler} 由主分支统一维护。</p>
 */
public final class PointMarkersPacket {

    /** 单个包最多携带的点位数量。 */
    public static final int MAX_MARKERS = 512;

    /** 维度 id 最大字符数。 */
    public static final int MAX_DIMENSION = 256;

    private final String dimension;
    private final List<MarkerPoint> points;

    /**
     * 构造。
     *
     * @param dimension 维度 id（{@code level.dimension().location().toString()}；null 按空串）
     * @param points    点位列表（null 按空表；超出 {@link #MAX_MARKERS} 的部分丢弃）
     */
    public PointMarkersPacket(String dimension, List<MarkerPoint> points) {
        this.dimension = dimension == null ? "" : dimension;
        List<MarkerPoint> copy = new ArrayList<>();
        if (points != null) {
            for (MarkerPoint point : points) {
                if (point == null) {
                    continue;
                }
                if (copy.size() >= MAX_MARKERS) {
                    break;
                }
                copy.add(point);
            }
        }
        this.points = List.copyOf(copy);
    }

    /**
     * 编码。
     *
     * @param msg 包体
     * @param buf 目标缓冲
     */
    public static void encode(PointMarkersPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.dimension, MAX_DIMENSION);
        buf.writeVarInt(msg.points.size());
        for (MarkerPoint point : msg.points) {
            buf.writeVarInt(point.type());
            buf.writeDouble(point.x());
            buf.writeDouble(point.y());
            buf.writeDouble(point.z());
            buf.writeUtf(point.label(), PointMarkersTypes.MAX_LABEL);
            buf.writeInt(point.color());
        }
    }

    /**
     * 解码（数量/长度全部有上限）。
     *
     * @param buf 源缓冲
     * @return 包体
     */
    public static PointMarkersPacket decode(FriendlyByteBuf buf) {
        String dimension = buf.readUtf(MAX_DIMENSION);
        int size = buf.readVarInt();
        int count = Math.max(0, Math.min(size, MAX_MARKERS));
        List<MarkerPoint> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int type = buf.readVarInt();
            double x = buf.readDouble();
            double y = buf.readDouble();
            double z = buf.readDouble();
            String label = buf.readUtf(PointMarkersTypes.MAX_LABEL);
            int color = buf.readInt();
            points.add(new MarkerPoint(PointMarkersTypes.validType(type) ? type : PointMarkersTypes.TYPE_SPAWN,
                    x, y, z, label, color));
        }
        return new PointMarkersPacket(dimension, points);
    }

    /**
     * 处理：切到客户端主线程后写入客户端点位缓存（叠加层下一帧就画）。
     *
     * @param msg 包体
     * @param ctx 网络上下文
     */
    public static void handle(PointMarkersPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** @return 维度 id（空串 = 未知） */
    public String dimension() {
        return dimension;
    }

    /** @return 点位列表（不可变） */
    public List<MarkerPoint> points() {
        return points;
    }

    /** @return 点位数量 */
    public int count() {
        return points.size();
    }

    /** 客户端处理（专用服务器不加载本类：不 import 任何客户端类型，只在方法体里用全限定名）。 */
    @OnlyIn(Dist.CLIENT)
    private static class ClientHandler {
        static void handle(PointMarkersPacket msg) {
            com.deltanexus.system.client.points.ClientPointMarkers.accept(msg.dimension, msg.points);
        }
    }
}
