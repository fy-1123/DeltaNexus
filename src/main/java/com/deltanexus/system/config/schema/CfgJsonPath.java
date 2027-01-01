package com.deltanexus.system.config.schema;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;

/**
 * JSON 点路径读写（0.6.0Beta B7，schema 驱动的游戏内配置编辑器）。
 *
 * <p>路径语法：</p>
 * <ul>
 *   <li>{@code "settings.multiplier"} —— 逐层下钻子对象；</li>
 *   <li>{@code "spawns[0].x"} —— {@code [n]} 是数组下标，可与子对象任意穿插；</li>
 *   <li>{@code "spawns[0]"} —— 直接指向数组元素本身；</li>
 *   <li>空串 / {@code null} —— 指向根。</li>
 * </ul>
 *
 * <p><b>为什么两侧都要用同一套</b>：客户端按 schema 里的 {@link CfgField#path()} 建控件，
 * 改动后把 {@code (path, 值)} 发回服务端；服务端拿同一个 path 写回 {@code JsonObject}。
 * 只要有一侧的实现不同，写入就会落到错误的节点上（而且通常不会报错，只是「改了没效果」），
 * 所以这里是<b>唯一的</b>路径实现，服务端与客户端都调它。</p>
 *
 * <p><b>写入语义</b>：</p>
 * <ul>
 *   <li>中途缺失的对象会被创建；</li>
 *   <li>数组下标越界<b>不</b>扩容——数组长度由 {@code LIST} 的增删操作单独管理
 *       （见 {@link #appendElement} / {@link #removeElement}），写值只改已存在的元素；</li>
 *   <li>写入 {@code null} 会移除该键（对象）或把元素置为 {@link JsonNull}（数组）。</li>
 * </ul>
 *
 * <p>本类是纯逻辑，无 Minecraft 依赖，可在专用服务端的 GameTest 里直接断言。</p>
 */
public final class CfgJsonPath {

    private CfgJsonPath() {
    }

    // ---------------------------------------------------------------- 解析

    /** 路径的一段：要么是对象键，要么是数组下标。 */
    private record Segment(String key, int index, boolean isIndex) {
        static Segment key(String key) {
            return new Segment(key, -1, false);
        }

        static Segment index(int index) {
            return new Segment(null, index, true);
        }
    }

    /**
     * 把路径拆成段。
     *
     * <p>容错：{@code null} / 空白返回空表（= 根）；连续的点、空段被跳过；
     * 不闭合的 {@code [} 当作普通字符处理（宁可读不到也不抛异常）。</p>
     */
    private static List<Segment> parse(String path) {
        List<Segment> out = new ArrayList<>();
        if (path == null || path.isBlank()) {
            return out;
        }
        int i = 0;
        int n = path.length();
        StringBuilder key = new StringBuilder();
        while (i < n) {
            char c = path.charAt(i);
            if (c == '.') {
                if (key.length() > 0) {
                    out.add(Segment.key(key.toString()));
                    key.setLength(0);
                }
                i++;
            } else if (c == '[') {
                if (key.length() > 0) {
                    out.add(Segment.key(key.toString()));
                    key.setLength(0);
                }
                int close = path.indexOf(']', i + 1);
                if (close < 0) {
                    // 不闭合：把剩余部分当键名，避免死循环
                    key.append(path, i, n);
                    break;
                }
                String num = path.substring(i + 1, close).trim();
                int idx = -1;
                try {
                    idx = Integer.parseInt(num);
                } catch (NumberFormatException ignored) {
                    // 非数字下标：当作 -1，读取时自然落空
                }
                out.add(Segment.index(idx));
                i = close + 1;
            } else {
                key.append(c);
                i++;
            }
        }
        if (key.length() > 0) {
            out.add(Segment.key(key.toString()));
        }
        return out;
    }

    // ---------------------------------------------------------------- 读

    /**
     * 按路径取元素。
     *
     * @param root 根对象（{@code null} 返回 {@code null}）
     * @param path 点路径
     * @return 命中的元素；任何一段落空都返回 {@code null}（不抛异常）
     */
    public static JsonElement get(JsonObject root, String path) {
        if (root == null) {
            return null;
        }
        JsonElement current = root;
        for (Segment seg : parse(path)) {
            current = step(current, seg);
            if (current == null || current.isJsonNull()) {
                return null;
            }
        }
        return current;
    }

    private static JsonElement step(JsonElement current, Segment seg) {
        if (current == null) {
            return null;
        }
        if (seg.isIndex()) {
            if (!current.isJsonArray() || seg.index() < 0) {
                return null;
            }
            JsonArray array = current.getAsJsonArray();
            return seg.index() < array.size() ? array.get(seg.index()) : null;
        }
        if (!current.isJsonObject()) {
            return null;
        }
        JsonObject obj = current.getAsJsonObject();
        return obj.has(seg.key()) ? obj.get(seg.key()) : null;
    }

    /** 取字符串值；缺失或不是原始类型返回 {@code fallback}。 */
    public static String getString(JsonObject root, String path, String fallback) {
        JsonElement e = get(root, path);
        if (e == null || !e.isJsonPrimitive()) {
            return fallback;
        }
        return e.getAsString();
    }

    /** 取布尔值；缺失或不是布尔返回 {@code fallback}。 */
    public static boolean getBool(JsonObject root, String path, boolean fallback) {
        JsonElement e = get(root, path);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) {
            return fallback;
        }
        return e.getAsBoolean();
    }

    /** 取 double；缺失或不是数字返回 {@code fallback}。 */
    public static double getDouble(JsonObject root, String path, double fallback) {
        JsonElement e = get(root, path);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        return e.getAsDouble();
    }

    /** 取 int；缺失或不是数字返回 {@code fallback}。 */
    public static int getInt(JsonObject root, String path, int fallback) {
        return (int) Math.round(getDouble(root, path, fallback));
    }

    // ---------------------------------------------------------------- 写

    /**
     * 按路径写值，中途缺失的对象自动创建。
     *
     * <p>数组下标越界时不扩容（见类注释）；{@code value == null} 等价于「删掉这个键」。</p>
     *
     * @param root  根对象（{@code null} 直接返回，不做任何事）
     * @param path  点路径；空路径表示「替换整个根」，此时只支持对象值
     * @param value 新值（{@code null} = 删除）
     * @return 是否真的写入了（路径不可达 / 下标越界时返回 {@code false}）
     */
    public static boolean set(JsonObject root, String path, JsonElement value) {
        if (root == null) {
            return false;
        }
        List<Segment> segments = parse(path);
        if (segments.isEmpty()) {
            if (value != null && value.isJsonObject()) {
                JsonObject replacement = value.getAsJsonObject();
                // 原地清空再灌入，保持 root 引用不变（调用方可能已经把它交给别人）
                List<String> keys = new ArrayList<>(root.keySet());
                for (String k : keys) {
                    root.remove(k);
                }
                for (String k : replacement.keySet()) {
                    root.add(k, replacement.get(k));
                }
                return true;
            }
            return false;
        }
        JsonElement current = root;
        for (int i = 0; i < segments.size() - 1; i++) {
            Segment seg = segments.get(i);
            Segment next = segments.get(i + 1);
            current = descend(current, seg, next);
            if (current == null) {
                return false;
            }
        }
        Segment last = segments.get(segments.size() - 1);
        return applyLast(current, last, value);
    }

    /**
     * 走到下一层；缺失时按「下一段是不是下标」决定创建对象还是数组。
     *
     * @return 下一层的容器；无法创建返回 {@code null}
     */
    private static JsonElement descend(JsonElement current, Segment seg, Segment next) {
        if (current == null) {
            return null;
        }
        if (seg.isIndex()) {
            if (!current.isJsonArray() || seg.index() < 0) {
                return null;
            }
            JsonArray array = current.getAsJsonArray();
            if (seg.index() >= array.size()) {
                return null;
            }
            JsonElement child = array.get(seg.index());
            if (child == null || child.isJsonNull()) {
                // 数组元素缺失：按下一段的类型建一个空容器填进去
                JsonElement fresh = next.isIndex() ? new JsonArray() : new JsonObject();
                array.set(seg.index(), fresh);
                return fresh;
            }
            return child;
        }
        if (!current.isJsonObject()) {
            return null;
        }
        JsonObject obj = current.getAsJsonObject();
        JsonElement child = obj.get(seg.key());
        if (child == null || child.isJsonNull() || !(child.isJsonObject() || child.isJsonArray())) {
            // 缺失或类型不对：按下一段重建（配置里写错类型时以 schema 为准）
            JsonElement fresh = next.isIndex() ? new JsonArray() : new JsonObject();
            obj.add(seg.key(), fresh);
            return fresh;
        }
        return child;
    }

    /** 写入最后一段。 */
    private static boolean applyLast(JsonElement current, Segment last, JsonElement value) {
        if (current == null) {
            return false;
        }
        if (last.isIndex()) {
            if (!current.isJsonArray() || last.index() < 0) {
                return false;
            }
            JsonArray array = current.getAsJsonArray();
            if (last.index() >= array.size()) {
                return false;
            }
            array.set(last.index(), value == null ? JsonNull.INSTANCE : value);
            return true;
        }
        if (!current.isJsonObject()) {
            return false;
        }
        JsonObject obj = current.getAsJsonObject();
        if (value == null) {
            obj.remove(last.key());
        } else {
            obj.add(last.key(), value);
        }
        return true;
    }

    // ---------------------------------------------------------------- 数组操作

    /**
     * 在数组末尾追加一个空元素（对象或标量），返回新元素的下标。
     *
     * <p>数组不存在时按 {@code elementIsObject} 创建。用于 {@code LIST} 的「+ 新增一项」。</p>
     *
     * @param root           根对象
     * @param arrayPath      数组本身的路径
     * @param elementIsObject 新元素是否应为空对象（否则为 {@link JsonNull}）
     * @return 新元素下标；失败返回 {@code -1}
     */
    public static int appendElement(JsonObject root, String arrayPath, boolean elementIsObject) {
        if (root == null) {
            return -1;
        }
        JsonArray array = ensureArray(root, arrayPath);
        if (array == null) {
            return -1;
        }
        array.add(elementIsObject ? new JsonObject() : JsonNull.INSTANCE);
        return array.size() - 1;
    }

    /**
     * 删除数组的某个元素，返回是否成功。
     *
     * <p>Gson 2.10 的 {@link JsonArray} 没有 {@code clear()}，但 {@code remove(int)} 是有的；
     * 删单个元素直接用下标即可。</p>
     */
    public static boolean removeElement(JsonObject root, String arrayPath, int index) {
        if (root == null) {
            return false;
        }
        JsonElement e = get(root, arrayPath);
        if (e == null || !e.isJsonArray()) {
            return false;
        }
        JsonArray array = e.getAsJsonArray();
        if (index < 0 || index >= array.size()) {
            return false;
        }
        array.remove(index);
        return true;
    }

    /** 数组长度；不是数组返回 0。 */
    public static int arraySize(JsonObject root, String arrayPath) {
        JsonElement e = get(root, arrayPath);
        return e != null && e.isJsonArray() ? e.getAsJsonArray().size() : 0;
    }

    /**
     * 字典（{@code MAP}）里新增一个键，返回是否成功。
     *
     * <p>键已存在时不动它（避免覆盖别人的配置），由调用方先检查。</p>
     */
    public static boolean putMapKey(JsonObject root, String mapPath, String key, JsonElement initialValue) {
        if (root == null || key == null || key.isBlank()) {
            return false;
        }
        JsonObject map = ensureObject(root, mapPath);
        if (map == null || map.has(key)) {
            return false;
        }
        map.add(key, initialValue == null ? new JsonObject() : initialValue);
        return true;
    }

    /** 字典里删掉一个键，返回是否成功。 */
    public static boolean removeMapKey(JsonObject root, String mapPath, String key) {
        if (root == null || key == null || key.isBlank()) {
            return false;
        }
        JsonElement e = get(root, mapPath);
        if (e == null || !e.isJsonObject()) {
            return false;
        }
        JsonObject map = e.getAsJsonObject();
        if (!map.has(key)) {
            return false;
        }
        map.remove(key);
        return true;
    }

    /** 字典的键集合（保持插入序）；不是对象返回空表。 */
    public static List<String> mapKeys(JsonObject root, String mapPath) {
        JsonElement e = get(root, mapPath);
        if (e == null || !e.isJsonObject()) {
            return List.of();
        }
        return List.copyOf(e.getAsJsonObject().keySet());
    }

    /** 取（必要时创建）指定路径上的数组。 */
    private static JsonArray ensureArray(JsonObject root, String arrayPath) {
        JsonElement e = get(root, arrayPath);
        if (e != null && e.isJsonArray()) {
            return e.getAsJsonArray();
        }
        JsonArray fresh = new JsonArray();
        return set(root, arrayPath, fresh) ? fresh : null;
    }

    /** 取（必要时创建）指定路径上的对象。 */
    private static JsonObject ensureObject(JsonObject root, String mapPath) {
        JsonElement e = get(root, mapPath);
        if (e != null && e.isJsonObject()) {
            return e.getAsJsonObject();
        }
        JsonObject fresh = new JsonObject();
        return set(root, mapPath, fresh) ? fresh : null;
    }

    // ---------------------------------------------------------------- 值构造

    /**
     * 把客户端发来的字符串按字段类型转成 JSON 值。
     *
     * <p>客户端只发字符串（{@code TextFieldWidget} 给的本来就是字符串），类型转换集中在这里，
     * 服务端与客户端共用一套规则，避免「界面显示 true、写进文件是 "true"」这类错位。</p>
     *
     * @param type 字段类型
     * @param raw  原始输入
     * @return 对应的 JSON 值；{@code null} 表示输入非法（调用方应拒绝这次修改）
     */
    public static JsonElement valueOf(CfgFieldType type, String raw) {
        if (type == null) {
            return null;
        }
        String text = raw == null ? "" : raw.trim();
        switch (type) {
            case BOOL:
                if ("true".equalsIgnoreCase(text)) {
                    return new JsonPrimitive(true);
                }
                if ("false".equalsIgnoreCase(text)) {
                    return new JsonPrimitive(false);
                }
                return null;
            case INT:
                try {
                    return new JsonPrimitive(Long.parseLong(text));
                } catch (NumberFormatException ignored) {
                    return null;
                }
            case DOUBLE:
                try {
                    double v = Double.parseDouble(text);
                    return Double.isFinite(v) ? new JsonPrimitive(v) : null;
                } catch (NumberFormatException ignored) {
                    return null;
                }
            case ENUM:
            case STRING:
            default:
                return new JsonPrimitive(raw == null ? "" : raw);
        }
    }

    /**
     * 把 JSON 值渲染成客户端输入框里的字符串。
     *
     * <p>数字去掉无意义的小数部分（{@code 2.0} → {@code "2"}），与其它配置页的
     * {@code fmt(double)} 行为一致；对象/数组返回空串（它们不该进输入框）。</p>
     */
    public static String stringOf(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return "";
        }
        if (!element.isJsonPrimitive()) {
            return "";
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (primitive.isBoolean()) {
            return primitive.getAsBoolean() ? "true" : "false";
        }
        if (primitive.isNumber()) {
            // 整数字面量直接原文返回：走 double 会让 >2^53 的 long 丢精度（18.2）。
            String raw = primitive.getAsNumber().toString();
            if (raw.indexOf('.') < 0 && raw.indexOf('e') < 0 && raw.indexOf('E') < 0) {
                return raw;
            }
            double v = primitive.getAsDouble();
            if (Math.abs(v - Math.rint(v)) < 1.0e-9D) {
                return Long.toString((long) Math.rint(v));
            }
            return Double.toString(v);
        }
        return primitive.getAsString();
    }

    /**
     * 把「声明路径」重挂到「实际父路径」下（数组元素 / 字典值用）。
     *
     * <p><b>两种声明形态必须分开处理</b>：</p>
     * <ul>
     *   <li><b>对象元素下的子字段</b>：声明路径带点（{@code spawns[0].x}、
     *       {@code points.<id>.display_name}），取最后一段叶子名拼到父路径后面 →
     *       {@code spawns[3].x}、{@code points.example.display_name}。</li>
     *   <li><b>标量元素 / 字典值本身</b>：声明路径<b>没有点</b>（{@code extract_points[0]}、
     *       {@code by_id[]}、{@code spawns[0].extract_points[]}），它自己就是「容器路径 + 占位符」，
     *       父路径就是它的最终路径，<b>不能再拼一层</b>。</li>
     * </ul>
     *
     * <p>曾经无条件取「最后一个点之后的叶子名」，对第二种形态拼出
     * {@code extract_points[0].extract_points[0]} 这种不存在的路径 → 读永远 null、
     * 写会新建幽灵键。所有标量数组（{@code extract_points}、{@code spawner_groups}、
     * {@code by_id}、{@code by_tag}…）的取值都因此失效。</p>
     *
     * @param declaredPath 子字段在 schema 里声明的路径（相对根，可为 null）
     * @param parent       实际父路径（已展开下标 / 键名）
     * @return 重挂后的实际路径
     */
    public static String rebasePath(String declaredPath, String parent) {
        String tail = declaredPath == null ? "" : declaredPath;
        String safeParent = parent == null ? "" : parent;
        int dot = tail.lastIndexOf('.');
        if (dot < 0) {
            // 标量元素 / 字典值自身：父路径即最终路径。
            // 父路径为空说明调用方没给上下文（正常流程不会出现，appendList / appendMap
            // 总会传「容器路径 + 下标/键」）——这时保留声明路径，绝不能返回空串，
            // 空串会被 CfgJsonPath.set 当成「原地替换根」，一次误写就把整份配置抹掉。
            return safeParent.isEmpty() ? tail : safeParent;
        }
        String leaf = tail.substring(dot + 1);
        return safeParent.isEmpty() ? leaf : safeParent + "." + leaf;
    }

    /**
     * 递归下钻一层对象时用的重挂：父路径为空表示这是根级对象，子字段声明的就是绝对路径，
     * 此时原样返回（不能走 {@link #rebasePath}，它会砍掉中间段只剩叶子名）。
     *
     * <p>B10e（用户 m07160「编辑器本身是不是有问题」）：界面与 diff 各自递归时都必须走这一条，
     * 否则字典值里的嵌套对象（{@code points.<id>.box.min_x}）会停在字面占位符上 —— 读到空，
     * 写进去还会在文件里凭空长出键名叫 {@code <id>} 的条目。
     */
    public static CfgField descend(CfgField child, String parent) {
        if (child == null) {
            return null;
        }
        String safeParent = parent == null ? "" : parent;
        if (safeParent.isEmpty()) {
            return child;
        }
        String path = rebasePath(child.path(), safeParent);
        // 用 withPath 而不是十参构造器：候选值（suggest）挂在字段上，重建时丢掉会让
        // 「数组第 0 项有下拉、第 1 项变回输入框」。
        return child.withPath(path);
    }

    /** 按 {@link CfgField#min()} / {@link CfgField#max()} 夹取数值；非数字原样返回。 */
    public static JsonElement clamp(CfgField field, JsonElement value) {
        if (field == null || value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return value;
        }
        if (field.type() == CfgFieldType.INT) {
            long lv;
            try {
                lv = Long.parseLong(value.getAsNumber().toString());
            } catch (RuntimeException e) {
                lv = Math.round(value.getAsDouble());
            }
            if (field.min() != null && lv < field.min()) {
                lv = (long) Math.ceil(field.min());
            }
            if (field.max() != null && lv > field.max()) {
                lv = (long) Math.floor(field.max());
            }
            return new JsonPrimitive(lv);
        }
        double v = value.getAsDouble();
        Double min = field.min();
        Double max = field.max();
        if (min != null && v < min) {
            v = min;
        }
        if (max != null && v > max) {
            v = max;
        }
        return new JsonPrimitive(v);
    }
}
