package com.deltanexus.system.config;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.common.JsonReads;
import com.deltanexus.system.common.NbtSpec;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 全局 lore 系统配置（{@code config/deltanexus/core/global_lore.json}，热加载，0.5.1Beta / P8）。
 *
 * <p>路径统一由 {@link ConfigPaths} 提供（0.6.0Beta 起按模块分目录，旧 {@code config/deltanexus/global_lore.json}
 * 首次启动自动迁移并备份为 {@code .legacy.bak}）。</p>
 *
 * <p>为满足条件的物品追加自定义 lore（追加到既有 lore 末尾，支持多行 + 颜色代码）。
 * 匹配口径与交易行一致：{@code id / full_nbt / partial_nbt} + {@code match_keys}（继承 {@link NbtSpec}）。</p>
 *
 * <pre>{@code
 * {
 *   "version": 1,
 *   "rules": [
 *     {
 *       "id": "legendary",
 *       "enabled": true,
 *       "item": "minecraft:diamond_sword",
 *       "match_mode": "partial_nbt",
 *       "nbt": "{Damage:0}",
 *       "match_keys": { "display": { "op": "specified", "value": "{\"Name\":\"\\\"屠龙\\\"\"}" } },
 *       "lore": ["§6传说武器", "§7右键释放剑气"]
 *     }
 *   ]
 * }
 * }</pre>
 */
public final class GlobalLoreConfig {

    /** 单条全局 lore 规则：匹配规格（id/full_nbt/partial_nbt）+ 追加的 lore 行。 */
    public static final class Rule extends NbtSpec {
        /** 规则 id（可空，仅用于日志/管理）。 */
        public String id = "";
        /** 是否启用。 */
        public boolean enabled = true;
        /** 物品注册 id。 */
        public String item = "minecraft:air";
        /** 追加的 lore 行（按顺序追加到既有 lore 末尾；支持 § 颜色与多行）。 */
        public final List<String> lore = new ArrayList<>();

        /** 物品是否命中本规则。 */
        public boolean matches(ItemStack stack) {
            if (!enabled || !matchesItem(item, stack)) {
                return false;
            }
            return matchesNbt(stack.getTag());
        }

        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            if (id != null && !id.isBlank()) {
                o.addProperty("id", id);
            }
            o.addProperty("enabled", enabled);
            o.addProperty("item", item);
            writeNbtJson(o);
            JsonArray arr = new JsonArray();
            for (String l : lore) {
                arr.add(l == null ? "" : l);
            }
            o.add("lore", arr);
            return o;
        }

        public static Rule fromJson(JsonObject o) {
            Rule r = new Rule();
            if (o == null) {
                return r;
            }
            r.id = JsonReads.rawStr(o, "id", "");
            r.enabled = JsonReads.boolDefaultTrue(o, "enabled");
            r.item = JsonReads.rawStr(o, "item", "minecraft:air");
            r.readNbtJson(o);
            if (o.has("lore") && o.get("lore").isJsonArray()) {
                for (JsonElement e : o.getAsJsonArray("lore")) {
                    r.lore.add(e.isJsonNull() ? "" : e.getAsString());
                }
            }
            return r;
        }
    }

    private static volatile GlobalLoreConfig INSTANCE;

    private final Path path;
    private final List<Rule> rules = new ArrayList<>();

    private GlobalLoreConfig(Path path) {
        this.path = path;
    }

    public static GlobalLoreConfig get() {
        GlobalLoreConfig c = INSTANCE;
        if (c == null) {
            synchronized (GlobalLoreConfig.class) {
                c = INSTANCE;
                if (c == null) {
                    c = new GlobalLoreConfig(
                            ConfigPaths.standard().resolve(ConfigPaths.Module.CORE, "global_lore.json"));
                    INSTANCE = c;
                }
            }
        }
        return c;
    }

    public Path path() {
        return path;
    }

    /** 只读规则快照（登录应用时遍历）。 */
    public List<Rule> rules() {
        return new ArrayList<>(rules);
    }

    // ------------------------------------------------------------------
    // 管理端增删改查（/dn lore、Web 编辑器）
    // ------------------------------------------------------------------

    /** 按 id 查找规则（id 为空则返回 null）。 */
    public synchronized Rule byId(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        for (Rule r : rules) {
            if (id.equals(r.id)) {
                return r;
            }
        }
        return null;
    }

    /** id 是否已被占用。 */
    public synchronized boolean idTaken(String id) {
        return byId(id) != null;
    }

    /** 新增规则（id 重复则失败）。 */
    public synchronized boolean add(Rule rule) {
        if (rule == null || rule.id == null || rule.id.isBlank() || idTaken(rule.id)) {
            return false;
        }
        rules.add(rule);
        return true;
    }

    /** 按 id 删除规则。 */
    public synchronized boolean remove(String id) {
        Rule r = byId(id);
        if (r == null) {
            return false;
        }
        rules.remove(r);
        return true;
    }

    /** 整体替换规则表（Web 编辑器保存整页时使用）。 */
    public synchronized void replaceAll(List<Rule> newRules) {
        rules.clear();
        if (newRules != null) {
            for (Rule r : newRules) {
                if (r != null && r.id != null && !r.id.isBlank()) {
                    rules.add(r);
                }
            }
        }
    }

    /** 保存到磁盘（防反跳写，不阻塞调用线程）。 */
    public synchronized void save() {
        JsonConfigWriter.saveJsonDebounced(path, toJson());
    }

    /** 热加载（/dn reload）。 */
    public synchronized void reload() {
        rules.clear();
        JsonObject root = JsonConfigWriter.readJson(path);
        if (root == null) {
            return;
        }
        if (root.has("rules") && root.get("rules").isJsonArray()) {
            rules.addAll(JsonReads.objectList(root, "rules", Rule::fromJson));
        }
        DeltaNexus.LOGGER.info("[DN] 全局 lore 配置热加载完成：{} 条规则", rules.size());
    }

    public JsonObject toJson() {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        JsonArray arr = new JsonArray();
        for (Rule r : rules) {
            arr.add(r.toJson());
        }
        root.add("rules", arr);
        return root;
    }

    /** 首次启动：文件不存在则写出空规则表。 */
    public void writeDefaultIfMissing() {
        if (Files.exists(path)) {
            reload();
            return;
        }
        try {
            Files.createDirectories(path.getParent());
        } catch (Exception e) {
            DeltaNexus.LOGGER.error("[DN] 创建全局 lore 配置目录失败: {}", e.getMessage());
            return;
        }
        JsonConfigWriter.writeJsonNow(path, toJson());
        DeltaNexus.LOGGER.info("[DN] 已生成默认全局 lore 配置 {}", path);
    }
}
