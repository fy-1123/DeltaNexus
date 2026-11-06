package com.deltanexus.system.loot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/**
 * 战利品条目树的「就地编辑」工具（0.6.0Beta / W19）。
 *
 * <p>{@link LootNode} / {@link LootCollection} / {@link LootEntry} 全是不可变 record，
 * 改一个嵌套节点必须逐层重建父集合。本类把这套重建逻辑收在一处，界面只负责收集用户输入。</p>
 *
 * <p><b>为什么放在服务端包而不是客户端</b>：它只是纯数据结构变换，不碰任何客户端类，
 * 因此 GameTest（专用服务端）能直接对它写断言；界面与测试共用同一份实现，避免「界面能改、
 * 测试改不了」的双实现漂移。</p>
 *
 * <p><b>路径约定</b>：{@code List<Integer>} 表示从根往下的下标序列；空列表代表「根层」本身
 * （只对 {@link #addChild} 有意义，{@link #replace} / {@link #remove} 传空列表视为无效操作）。</p>
 */
public final class LootTreeEdit {

    private LootTreeEdit() {
    }

    /**
     * 树里一个节点的扁平化视图。
     *
     * @param path  从根到该节点的下标序列（不可变）
     * @param node  节点本身
     * @param depth 缩进层级（根层 = 0）
     */
    public record FlatNode(List<Integer> path, LootNode node, int depth) {

        /** @return 该节点是否为集合（可继续往里加子项） */
        public boolean isCollection() {
            return node instanceof LootCollection;
        }
    }

    /**
     * 把整棵树压平成「按先序遍历顺序」的列表，供界面逐行渲染。
     *
     * @param roots 根层节点
     * @return 扁平节点列表（{@code roots} 为 null 时返回空列表）
     */
    public static List<FlatNode> flatten(List<LootNode> roots) {
        List<FlatNode> out = new ArrayList<>();
        if (roots == null) {
            return out;
        }
        for (int i = 0; i < roots.size(); i++) {
            collect(roots.get(i), List.of(i), 0, out);
        }
        return out;
    }

    private static void collect(LootNode node, List<Integer> path, int depth, List<FlatNode> out) {
        if (node == null) {
            return;
        }
        out.add(new FlatNode(path, node, depth));
        if (node instanceof LootCollection collection) {
            List<LootNode> children = collection.lootList();
            for (int i = 0; i < children.size(); i++) {
                List<Integer> childPath = new ArrayList<>(path);
                childPath.add(i);
                collect(children.get(i), List.copyOf(childPath), depth + 1, out);
            }
        }
    }

    /**
     * 用新节点替换指定位置的节点（父集合逐层重建）。
     *
     * @param roots       根层节点
     * @param path        目标路径
     * @param replacement 新节点
     * @return 新根层；路径无效时原样返回 {@code roots}
     */
    public static List<LootNode> replace(List<LootNode> roots, List<Integer> path, LootNode replacement) {
        if (roots == null || path == null || path.isEmpty() || replacement == null) {
            return roots;
        }
        int index = path.get(0);
        if (index < 0 || index >= roots.size()) {
            return roots;
        }
        List<LootNode> out = new ArrayList<>(roots);
        if (path.size() == 1) {
            out.set(index, replacement);
            return out;
        }
        LootNode target = roots.get(index);
        if (!(target instanceof LootCollection collection)) {
            // 中途撞到条目（不是集合）→ 这条路径根本到不了叶子，原样返回。
            return roots;
        }
        List<LootNode> children = replace(collection.lootList(), path.subList(1, path.size()), replacement);
        if (children == collection.lootList()) {
            // 递归里没改成任何东西（越界 / 撞条目）→ 不要凭空复制一份父集合。
            return roots;
        }
        out.set(index, new LootCollection(collection.name(), collection.probability(),
                collection.lowerNumberOfLoots(), collection.upperNumberOfLoots(),
                collection.rollForEach(), children));
        return out;
    }

    /**
     * 删除指定位置的节点（父集合逐层重建）。
     *
     * @param roots 根层节点
     * @param path  目标路径
     * @return 新根层；路径无效时原样返回 {@code roots}
     */
    public static List<LootNode> remove(List<LootNode> roots, List<Integer> path) {
        if (roots == null || path == null || path.isEmpty()) {
            return roots;
        }
        int index = path.get(0);
        if (index < 0 || index >= roots.size()) {
            return roots;
        }
        List<LootNode> out = new ArrayList<>(roots);
        if (path.size() == 1) {
            out.remove(index);
            return out;
        }
        LootNode target = roots.get(index);
        if (!(target instanceof LootCollection collection)) {
            // 中途撞到条目（不是集合）→ 到不了叶子，原样返回。
            return roots;
        }
        List<LootNode> children = remove(collection.lootList(), path.subList(1, path.size()));
        if (children == collection.lootList()) {
            // 递归里什么都没删掉（越界 / 撞条目）→ 原样返回，别凭空复制父集合。
            return roots;
        }
        out.set(index, new LootCollection(collection.name(), collection.probability(),
                collection.lowerNumberOfLoots(), collection.upperNumberOfLoots(),
                collection.rollForEach(), children));
        return out;
    }

    /**
     * 往指定集合末尾追加一个子项。
     *
     * @param roots      根层节点
     * @param parentPath 目标集合的路径；空列表代表「加到根层」
     * @param child      新子项
     * @return 新根层；目标不是集合（或路径无效）时原样返回 {@code roots}
     */
    public static List<LootNode> addChild(List<LootNode> roots, List<Integer> parentPath, LootNode child) {
        List<LootNode> safeRoots = roots == null ? List.of() : roots;
        if (child == null) {
            return safeRoots;
        }
        if (parentPath == null || parentPath.isEmpty()) {
            List<LootNode> out = new ArrayList<>(safeRoots);
            out.add(child);
            return out;
        }
        int index = parentPath.get(0);
        if (index < 0 || index >= safeRoots.size()) {
            return safeRoots;
        }
        LootNode target = safeRoots.get(index);
        if (!(target instanceof LootCollection collection)) {
            // 目标不是集合（是条目）→ 没地方挂子项，原样返回。
            return safeRoots;
        }
        List<LootNode> children = addChild(collection.lootList(), parentPath.subList(1, parentPath.size()), child);
        if (children == collection.lootList()) {
            // 递归里没挂上（越界 / 中途撞条目）→ 原样返回。
            return safeRoots;
        }
        List<LootNode> out = new ArrayList<>(safeRoots);
        out.set(index, new LootCollection(collection.name(), collection.probability(),
                collection.lowerNumberOfLoots(), collection.upperNumberOfLoots(),
                collection.rollForEach(), children));
        return out;
    }

    /**
     * 把 {@code loot_list} 的 JSON 数组解析成根层节点（跳过非法子项，与服务端装载容错策略一致）。
     *
     * @param array JSON 数组
     * @return 根层节点（{@code array} 为 null 时返回空列表）
     */
    public static List<LootNode> parse(JsonArray array) {
        List<LootNode> out = new ArrayList<>();
        if (array == null) {
            return out;
        }
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                continue;
            }
            LootNode node = LootCollection.parseChild(element.getAsJsonObject(), 0);
            if (node != null) {
                out.add(node);
            }
        }
        return out;
    }

    /**
     * 把 {@code loot_list} 的 JSON 文本解析成根层节点。
     *
     * @param lootJson JSON 数组文本（空串 / {@code null} / 非数组 → 空列表）
     * @return 根层节点
     */
    public static List<LootNode> parse(String lootJson) {
        if (lootJson == null || lootJson.isBlank()) {
            return new ArrayList<>();
        }
        try {
            JsonElement parsed = JsonParser.parseString(lootJson);
            return parsed.isJsonArray() ? parse(parsed.getAsJsonArray()) : new ArrayList<>();
        } catch (RuntimeException ignored) {
            return new ArrayList<>();
        }
    }

    /**
     * 序列化成 {@code loot_list} 的 JSON 数组。
     *
     * @param roots 根层节点
     * @return JSON 数组（{@code roots} 为 null → 空数组）
     */
    public static JsonArray toJson(List<LootNode> roots) {
        JsonArray array = new JsonArray();
        if (roots == null) {
            return array;
        }
        for (LootNode node : roots) {
            if (node != null) {
                array.add(node.toJson());
            }
        }
        return array;
    }
}
