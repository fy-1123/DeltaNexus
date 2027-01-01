package com.deltanexus.system.config.schema;

import com.deltanexus.system.extract.ExtractConfig;
import com.deltanexus.system.extract.ExtractPoint;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.raid.RaidDefinition;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 配置编辑器的「补全候选」现算（0.6.0Beta B11，用户 m12193
 * 「像这种可以有确定的内容能不能有补全」）。
 *
 * <h2>为什么不在 schema 里写死候选</h2>
 * <p>schema 是<b>静态</b>的（{@code CfgSchemas} 里 600+ 行字面量，构建一次就不再变），
 * 而这里的候选值全是<b>运行期才确定</b>的东西：撤离点 id 随 {@code /dn raid extract create}
 * 增删、战局 id 随配置文件增删、维度 id 取决于装了哪些 mod。写进 schema 就会过期，
 * 而且改一次候选要重启才能生效。</p>
 *
 * <p>所以分工是：schema 只声明「这个字段的值域是受控的」这个<b>意图</b>（
 * {@link CfgField#hasSuggest()} 靠服务端填），真正的内容在每次
 * {@code C2SCfgRequestPacket} 时由本类现算，挂到字段副本上再下发。</p>
 *
 * <h2>怎么挂</h2>
 * <p>{@link #apply(CfgSchema, String, MinecraftServer)} 返回<b>新的</b> schema——原对象是
 * 静态单例，就地改会让下一次请求看到上一次的候选（而且玩家 A 的请求会改到玩家 B 看到的）。
 * 递归重建整棵树看起来浪费，但一份 schema 只有几十个字段、一次请求一次，可忽略。</p>
 *
 * <p>本类依赖 Minecraft（要拿维度列表），但只在服务端跑，客户端只读下发后的 JSON。</p>
 */
public final class CfgSuggests {

    /** 候选值上限：太多了下拉会滚到天上去，而且真到这一步说明该改用下拉搜索。 */
    private static final int MAX_SUGGEST = 64;

    private CfgSuggests() {
    }

    /**
     * 给整份 schema 填上候选值。
     *
     * @param schema  静态 schema（不会被修改）
     * @param pageId  页面 id（决定填哪些字段）
     * @param server  当前服务端；{@code null}（测试 / 早期启动）时只填不依赖世界的候选
     * @return 填好候选的副本；{@code schema} 为 null 时返回 null
     */
    public static CfgSchema apply(CfgSchema schema, String pageId, MinecraftServer server) {
        if (schema == null) {
            return null;
        }
        List<CfgField> fields = applyFields(schema.fields(), pageId, server);
        return new CfgSchema(schema.id(), schema.titleKey(), schema.descKey(), schema.module(),
                schema.file(), fields, schema.reloadHint(), schema.readonly());
    }

    private static List<CfgField> applyFields(List<CfgField> fields, String pageId,
                                             MinecraftServer server) {
        if (fields == null || fields.isEmpty()) {
            return List.of();
        }
        List<CfgField> out = new ArrayList<>(fields.size());
        for (CfgField field : fields) {
            out.add(applyField(field, pageId, server));
        }
        return out;
    }

    private static CfgField applyField(CfgField field, String pageId, MinecraftServer server) {
        if (field == null) {
            return null;
        }
        List<CfgField> children = field.children().isEmpty()
                ? field.children()
                : applyFields(field.children(), pageId, server);
        List<String> suggest = suggestFor(field, pageId, server);
        CfgField rebuilt = new CfgField(field.key(), field.path(), field.type(), field.labelKey(),
                field.hintKey(), field.options(), children, field.min(), field.max(),
                field.multiline(), suggest);
        return rebuilt;
    }

    /**
     * 某个字段的候选值；空表 = 这个字段不给候选（客户端画普通输入框）。
     *
     * <p>判据用 {@code key} 而不是完整路径：字典 / 数组元素的路径带占位符或下标
     * （{@code points.<id>.dimension} / {@code extract_points[0]}），按路径硬编码会漏。</p>
     */
    private static List<String> suggestFor(CfgField field, String pageId, MinecraftServer server) {
        if (field.type() != CfgFieldType.STRING) {
            return List.of();
        }
        String key = field.key() == null ? "" : field.key();
        return switch (key) {
            // 维度 id：所有已注册维度（含 mod 加的）。这是最典型的「有确定内容」字段。
            case "dimension" -> dimensions(server);
            // 战局的撤离点列表 / 队伍专属撤离点：候选就是 ExtractConfig 里现存的点 id。
            case "extract_points", "spawns.extract_points" -> extractPointIds();
            // 刷兵世界：与 dimension 同源（刷兵也是往某个维度刷）。
            case "spawner_world" -> dimensions(server);
            // 战局 id（进战局 id 相关的字段，比如 raid 页里的引用）。
            case "raid", "raid_id", "match", "match_id" -> raidIds();
            default -> List.of();
        };
    }

    /** 已注册维度 id（{@code minecraft:overworld} / {@code deltanexus:match_factory} …）。 */
    private static List<String> dimensions(MinecraftServer server) {
        if (server == null) {
            return List.of();
        }
        Set<String> ids = new LinkedHashSet<>();
        // 先放原版三件套：它们一定存在，且是绝大多数配置要填的。
        ids.add(Level.OVERWORLD.location().toString());
        ids.add(Level.NETHER.location().toString());
        ids.add(Level.END.location().toString());
        try {
            for (ResourceKey<Level> key : server.levelKeys()) {
                ResourceLocation id = key.location();
                if (id != null) {
                    ids.add(id.toString());
                }
            }
        } catch (Throwable ignored) {
            // 拿不到就只给原版三个，不影响编辑器可用性
        }
        return trim(ids);
    }

    /** 现存撤离点 id（字典序，与 ExtractConfig 的 Map 顺序一致）。 */
    private static List<String> extractPointIds() {
        Set<String> ids = new LinkedHashSet<>();
        try {
            for (Map.Entry<String, ExtractPoint> entry : ExtractConfig.points().entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank()) {
                    ids.add(entry.getKey());
                }
            }
        } catch (Throwable ignored) {
            // 配置还没加载：给空表，玩家可以手打
        }
        return trim(ids);
    }

    /** 已定义的战局 id（搜打撤 + 爆破）。{@code MatchRegistry.all()} 返回的是 id → 定义的表。 */
    private static List<String> raidIds() {
        Set<String> ids = new LinkedHashSet<>();
        try {
            for (Map.Entry<String, RaidDefinition> entry : MatchRegistry.all().entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank()) {
                    ids.add(entry.getKey());
                }
            }
        } catch (Throwable ignored) {
            // 同上
        }
        return trim(ids);
    }

    /** 截断到上限并排序（排序让下拉的次序稳定，不随哈希序跳动）。 */
    private static List<String> trim(Set<String> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        List<String> sorted = new ArrayList<>(ids);
        sorted.sort(String.CASE_INSENSITIVE_ORDER);
        if (sorted.size() > MAX_SUGGEST) {
            return List.copyOf(sorted.subList(0, MAX_SUGGEST));
        }
        return List.copyOf(sorted);
    }
}
