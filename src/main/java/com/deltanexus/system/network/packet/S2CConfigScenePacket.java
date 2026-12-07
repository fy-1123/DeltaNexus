package com.deltanexus.system.network.packet;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;

/**
 * 服务端 -&gt; 客户端：下发「配置场景」的全部世界数据（B12-E，S2C）。
 *
 * <p><b>它解决的问题</b>：玩家在 {@code /dn config edit extract} 里看到的是一列数字，
 * 而在世界里看到的是「一块地上的框」。同一个东西，两种表示，中间没有任何桥。
 * 这个包就是那座桥——把配置里的每个<b>世界空间对象</b>解成
 * 「一个位置 + 一块几何 + 一句人话说明」，客户端据此在世界上画出来。</p>
 *
 * <p><b>为什么几何用六个 double 而不是各自的 record</b>：box 用六轴、圆柱用「圆心 + 半径 + 高度」、
 * 点用三轴——三种形状字段数不同。做成多态要么上继承（网络包里不合适）、
 * 要么每次加形状都改协议。用 {@link #shape()} 一个字节 + 六个通用分量，
 * 新增形状（比如以后加球形）只加一个 shape 常量，包结构不变。</p>
 *
 * <p><b>只带数据不带文案</b>：{@code label} 是配置 id（本身没有翻译），
 * {@code noteKey} 是说明语言键（客户端翻译，缺键时退回原键名而不是显示裸键）。
 * 与 {@link PointMarkersPacket} 保持同一套约定。</p>
 *
 * <p><b>上限</b>：{@link #MAX_OBJECTS} 个对象、{@link #MAX_FIELDS} 条字段、
 * 标签 {@link #MAX_LABEL} 字符、说明键 {@link #MAX_NOTE} 字符、场景 id {@link #MAX_SCENE} 字符。
 * 解码端全部截断——畸形包不会撑爆内存。</p>
 *
 * <p><b>注册</b>：由 Lead 在 {@code PacketHandler#register()} 追加一行
 * {@code s2c(S2CConfigScenePacket.class, S2CConfigScenePacket::encode,
 * S2CConfigScenePacket::decode, S2CConfigScenePacket::handle);}。</p>
 */
public final class S2CConfigScenePacket {

    /** 单个包最多携带的世界对象数量。 */
    public static final int MAX_OBJECTS = 256;

    /** 单个包最多携带的字段提示数量。 */
    public static final int MAX_FIELDS = 256;

    /** 标签最大字符数。 */
    public static final int MAX_LABEL = 96;

    /** 说明键最大字符数。 */
    public static final int MAX_NOTE = 96;

    /** 场景 id 最大字符数。 */
    public static final int MAX_SCENE = 64;

    /** 无形状（只有中心点，画一个标记即可）。 */
    public static final int SHAPE_POINT = 0;

    /** 长方体（{@code g0..g5} = minX / minY / minZ / maxX / maxY / maxZ）。 */
    public static final int SHAPE_BOX = 1;

    /** 圆柱（{@code g0..g4} = x / y / z / radius / height，{@code g5} 未用）。 */
    public static final int SHAPE_CYLINDER = 2;

    /** 球形（{@code g0..g3} = x / y / z / radius，{@code g4..g5} 未用）。 */
    public static final int SHAPE_SPHERE = 3;

    /** 形状常量个数（解码时越界回落 {@link #SHAPE_POINT}）。 */
    public static final int SHAPE_COUNT = 4;

    /**
     * 一个世界对象。
     *
     * @param shape   形状（{@code SHAPE_*}）
     * @param g0..g5  几何分量（含义随 {@code shape}）
     * @param label   显示名（配置 id 或玩家可读名，可为空）
     * @param noteKey 说明语言键（可为空）
     * @param color   ARGB 颜色（0 = 用形状默认色）
     * @param flag    业务标记（第 0 位 = 未设置 / 第 1 位 = 有问题 / 第 2 位 = 当前选中）
     */
    public record WorldObject(int shape,
                              double g0, double g1, double g2,
                              double g3, double g4, double g5,
                              String label,
                              String noteKey,
                              int color,
                              int flag) {

        /** 未设置（配置里这一项还是骨架默认值 / 缺字段）。 */
        public static final int FLAG_UNSET = 1;

        /** 有问题（几何非法 / 半径 0 / 坐标为 NaN）。 */
        public static final int FLAG_BROKEN = 1 << 1;

        /** 当前选中（界面上点中的那一项）。 */
        public static final int FLAG_SELECTED = 1 << 2;

        /**
         * 紧凑构造器：字符串 null → 空串，形状越界 → {@link S2CConfigScenePacket#SHAPE_POINT}。
         *
         * <p><b>为什么在这里兜而不是只在 decode 里兜</b>：服务端构建时如果算出一个越界形状
         * （新加形状常量漏改某个 switch），包会带着这个值一路发到客户端，
         * 客户端的 switch 落到 {@code default} 分支把它当点画——看上去「能用」，
         * 实际是一个本该是框的东西被画成了一个十字，没有任何报错。在真源处夹住，
         * 构建期与解码期就都有同一套保证。</p>
         */
        public WorldObject {
            label = label == null ? "" : label;
            noteKey = noteKey == null ? "" : noteKey;
            if (shape < 0 || shape >= SHAPE_COUNT) {
                shape = SHAPE_POINT;
            }
        }

        /** @return 是否标了未设置 */
        public boolean unset() {
            return (flag & FLAG_UNSET) != 0;
        }

        /** @return 是否标了有问题 */
        public boolean broken() {
            return (flag & FLAG_BROKEN) != 0;
        }

        /** @return 是否当前选中 */
        public boolean selected() {
            return (flag & FLAG_SELECTED) != 0;
        }

        /** @return 几何是否可用（分量全是有限数、且不是「全 0 的占位」） */
        public boolean hasGeometry() {
            if (!finite(g0) || !finite(g1) || !finite(g2)) {
                return false;
            }
            if (shape == SHAPE_BOX) {
                return finite(g3) && finite(g4) && finite(g5)
                        && g3 > g0 && g4 > g1 && g5 > g2;
            }
            if (shape == SHAPE_CYLINDER) {
                return finite(g3) && finite(g4) && g3 > 0.0D && g4 > 0.0D;
            }
            if (shape == SHAPE_SPHERE) {
                return finite(g3) && g3 > 0.0D;
            }
            return shape == SHAPE_POINT;
        }

        private static boolean finite(double value) {
            return !Double.isNaN(value) && !Double.isInfinite(value);
        }
    }

    /**
     * 一条字段提示：把「表单里的某一行」和「世界里的某个对象」连起来。
     *
     * <p>例如 {@code raid} 页的 {@code extract_points[0]}` → 世界里第 0 个撤离点。
     * 客户端据此做「点表单行 → 世界对象高亮」与反向的「点世界对象 → 表单滚到那一行」。</p>
     *
     * @param fieldPath 表单字段路径（{@code CfgJsonPath} 形式，如 {@code extract_points[0]}.{@code radius}）
     * @param objectIndex 对应的世界对象下标（-1 = 无对应）
     * @param noteKey   该字段的说明语言键（可为空）
     */
    public record FieldHint(String fieldPath, int objectIndex, String noteKey) {
        public FieldHint {
            fieldPath = fieldPath == null ? "" : fieldPath;
            noteKey = noteKey == null ? "" : noteKey;
        }
    }

    private final String scene;
    private final List<WorldObject> objects;
    private final List<FieldHint> fields;

    /**
     * 构造。
     *
     * @param scene   场景 id（null / 空白 = 离开配置态，客户端清屏）
     * @param objects 世界对象（null 按空表；超上限丢弃）
     * @param fields  字段提示（null 按空表；超上限丢弃）
     */
    public S2CConfigScenePacket(String scene, List<WorldObject> objects, List<FieldHint> fields) {
        String trimmed = scene == null ? "" : scene.trim();
        this.scene = trimmed.length() > MAX_SCENE ? trimmed.substring(0, MAX_SCENE) : trimmed;
        this.objects = List.copyOf(cap(objects, MAX_OBJECTS));
        this.fields = List.copyOf(cap(fields, MAX_FIELDS));
    }

    /**
     * 空场景（离开配置态）。
     *
     * @return 只带场景 id 的包
     */
    public static S2CConfigScenePacket empty() {
        return new S2CConfigScenePacket("", List.of(), List.of());
    }

    private static <T> List<T> cap(List<T> source, int max) {
        List<T> copy = new ArrayList<>();
        if (source != null) {
            for (T item : source) {
                if (item == null) {
                    continue;
                }
                if (copy.size() >= max) {
                    break;
                }
                copy.add(item);
            }
        }
        return copy;
    }

    /**
     * 编码。
     *
     * @param msg 包体
     * @param buf 目标缓冲
     */
    public static void encode(S2CConfigScenePacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.scene, MAX_SCENE);
        buf.writeVarInt(msg.objects.size());
        for (WorldObject object : msg.objects) {
            buf.writeVarInt(object.shape());
            buf.writeDouble(object.g0());
            buf.writeDouble(object.g1());
            buf.writeDouble(object.g2());
            buf.writeDouble(object.g3());
            buf.writeDouble(object.g4());
            buf.writeDouble(object.g5());
            buf.writeUtf(object.label(), MAX_LABEL);
            buf.writeUtf(object.noteKey(), MAX_NOTE);
            buf.writeInt(object.color());
            buf.writeVarInt(object.flag());
        }
        buf.writeVarInt(msg.fields.size());
        for (FieldHint hint : msg.fields) {
            buf.writeUtf(hint.fieldPath(), MAX_NOTE);
            buf.writeVarInt(hint.objectIndex() + 1);
            buf.writeUtf(hint.noteKey(), MAX_NOTE);
        }
    }

    /**
     * 解码（数量/长度/枚举全部有上限与回落）。
     *
     * @param buf 源缓冲
     * @return 包体
     */
    public static S2CConfigScenePacket decode(FriendlyByteBuf buf) {
        String scene = buf.readUtf(MAX_SCENE);
        int objectCount = clamp(buf.readVarInt(), MAX_OBJECTS);
        List<WorldObject> objects = new ArrayList<>(objectCount);
        for (int i = 0; i < objectCount; i++) {
            int shape = buf.readVarInt();
            double g0 = buf.readDouble();
            double g1 = buf.readDouble();
            double g2 = buf.readDouble();
            double g3 = buf.readDouble();
            double g4 = buf.readDouble();
            double g5 = buf.readDouble();
            String label = buf.readUtf(MAX_LABEL);
            String noteKey = buf.readUtf(MAX_NOTE);
            int color = buf.readInt();
            int flag = buf.readVarInt();
            objects.add(new WorldObject(validShape(shape), g0, g1, g2, g3, g4, g5,
                    label, noteKey, color, flag));
        }
        int fieldCount = clamp(buf.readVarInt(), MAX_FIELDS);
        List<FieldHint> fields = new ArrayList<>(fieldCount);
        for (int i = 0; i < fieldCount; i++) {
            String path = buf.readUtf(MAX_NOTE);
            int index = buf.readVarInt() - 1;
            String noteKey = buf.readUtf(MAX_NOTE);
            fields.add(new FieldHint(path, index, noteKey));
        }
        return new S2CConfigScenePacket(scene, objects, fields);
    }

    private static int clamp(int raw, int max) {
        return Math.max(0, Math.min(raw, max));
    }

    private static int validShape(int raw) {
        return raw >= 0 && raw < SHAPE_COUNT ? raw : SHAPE_POINT;
    }

    /**
     * 处理：切到客户端主线程后写入客户端场景缓存（叠加层下一帧就画）。
     *
     * @param msg 包体
     * @param ctx 网络上下文
     */
    public static void handle(S2CConfigScenePacket msg, Supplier<NetworkEvent.Context> ctx) {
        DnPacket.runOnClient(ctx, () -> ClientHandler.handle(msg));
    }

    /** @return 场景 id（空串 = 无场景） */
    public String scene() {
        return scene;
    }

    /** @return 世界对象（不可变） */
    public List<WorldObject> objects() {
        return objects;
    }

    /** @return 字段提示（不可变） */
    public List<FieldHint> fields() {
        return fields;
    }

    /** @return 是否空场景 */
    public boolean isEmpty() {
        return scene.isEmpty();
    }

    /** 客户端处理（专用服务器不加载本类：不 import 任何客户端类型，只在方法体里用全限定名）。 */
    @OnlyIn(Dist.CLIENT)
    private static class ClientHandler {
        static void handle(S2CConfigScenePacket msg) {
            com.deltanexus.system.client.scene.ClientConfigScene.accept(msg);
        }
    }
}
