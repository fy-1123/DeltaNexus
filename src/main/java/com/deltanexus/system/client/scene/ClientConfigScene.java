package com.deltanexus.system.client.scene;

import java.util.ArrayList;
import java.util.List;

import com.deltanexus.system.network.packet.S2CConfigScenePacket;
import com.deltanexus.system.network.packet.S2CConfigScenePacket.FieldHint;
import com.deltanexus.system.network.packet.S2CConfigScenePacket.WorldObject;

/**
 * 客户端配置场景缓存（B12-E）。
 *
 * <p>只做三件事：存住服务端下发的场景、按维度过滤、把「表单字段路径」和
 * 「世界对象下标」互相查。所有渲染逻辑在 {@code ConfigSceneRenderer}。</p>
 *
 * <p><b>为什么单独一层而不是直接塞进渲染器</b>：渲染器每帧都跑，
 * 它需要的是「已经筛好的、当前维度的那几个对象」；而界面需要的是
 * 「这个字段对应哪个对象」。两种访问模式不一样，混在一起会让渲染器每次
 * 都重新过滤一遍全表。</p>
 */
public final class ClientConfigScene {

    /** 当前场景 id（空串 = 没有场景）。 */
    private static volatile String scene = "";

    /** 全部对象（未按维度过滤）。 */
    private static volatile List<WorldObject> objects = List.of();

    /** 字段提示（表单路径 → 对象下标）。 */
    private static volatile List<FieldHint> fields = List.of();

    /** 客户端当前选中的对象下标（-1 = 无）；界面点行时设，渲染器高亮用。 */
    private static volatile int selected = -1;

    private ClientConfigScene() {
    }

    /**
     * 收包。
     *
     * @param packet 包体（null → 清空）
     */
    public static void accept(S2CConfigScenePacket packet) {
        if (packet == null || packet.isEmpty()) {
            clear();
            return;
        }
        scene = packet.scene();
        objects = packet.objects();
        fields = packet.fields();
        selected = -1;
    }

    /** 清空（离开配置态 / 掉线）。 */
    public static void clear() {
        scene = "";
        objects = List.of();
        fields = List.of();
        selected = -1;
    }

    /** @return 当前场景 id（空串 = 无） */
    public static String scene() {
        return scene;
    }

    /** @return 是否有活动场景 */
    public static boolean active() {
        return !scene.isEmpty();
    }

    /** @return 全部对象（不可变，未过滤） */
    public static List<WorldObject> objects() {
        return objects;
    }

    /** @return 字段提示（不可变） */
    public static List<FieldHint> fields() {
        return fields;
    }

    /** @return 当前选中下标（-1 = 无） */
    public static int selected() {
        return selected;
    }

    /**
     * 设置选中对象（界面点行时调用）。
     *
     * @param index 下标（越界 → 清空选中）
     */
    public static void select(int index) {
        selected = index >= 0 && index < objects.size() ? index : -1;
    }

    /**
     * 按表单字段路径找对应的世界对象下标。
     *
     * @param fieldPath 字段路径（{@code CfgJsonPath} 形式）
     * @return 对象下标；无对应返回 -1
     */
    public static int objectOf(String fieldPath) {
        if (fieldPath == null || fieldPath.isEmpty()) {
            return -1;
        }
        for (FieldHint hint : fields) {
            if (fieldPath.equals(hint.fieldPath())) {
                return hint.objectIndex();
            }
        }
        // 精确没命中就试前缀：表单里 `extract_points[0].radius` 应该命中
        // `extract_points[0]` 那条提示，否则「点半径那一行，世界里不亮」会让人困惑
        for (FieldHint hint : fields) {
            String path = hint.fieldPath();
            if (!path.isEmpty() && fieldPath.startsWith(path + ".")) {
                return hint.objectIndex();
            }
        }
        return -1;
    }

    /**
     * 按世界对象下标反查表单字段路径。
     *
     * @param index 对象下标
     * @return 字段路径；无对应返回空串
     */
    public static String fieldOf(int index) {
        if (index < 0) {
            return "";
        }
        for (FieldHint hint : fields) {
            if (hint.objectIndex() == index) {
                return hint.fieldPath();
            }
        }
        return "";
    }

    /**
     * 取当前维度可画的对象。
     *
     * <p><b>为什么按维度筛</b>：几何是绝对坐标，别的维度的框画出来会飘在
     * 当前世界半空中，看起来像 bug。这与 {@code ExtractRangeRenderer} 同一判据。</p>
     *
     * @param dimension 当前维度 id
     * @return 过滤后的对象列表（保持原始下标顺序）
     */
    public static List<Indexed> visible(String dimension) {
        List<Indexed> result = new ArrayList<>();
        List<WorldObject> source = objects;
        for (int i = 0; i < source.size(); i++) {
            WorldObject object = source.get(i);
            if (object == null || !object.hasGeometry()) {
                continue;
            }
            result.add(new Indexed(i, object));
        }
        // 维度过滤留给渲染器：包里没有每个对象自己的维度字段（场景本身属于
        // 某个维度，跨维度的对象由服务端决定要不要下发）。这里保留参数以便
        // 将来按对象维度细分时不改调用方。
        if (dimension == null) {
            result.clear();
        }
        return result;
    }

    /**
     * 带原始下标的对象（过滤后仍要知道它在全表里排第几，否则选中态对不上）。
     *
     * @param index  原始下标
     * @param object 对象
     */
    public record Indexed(int index, WorldObject object) {
    }
}
