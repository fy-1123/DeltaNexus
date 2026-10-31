package com.deltanexus.system.test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.loot.LootCollection;
import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.loot.LootEntry;
import com.deltanexus.system.loot.LootLinkData;
import com.deltanexus.system.loot.LootNode;
import com.deltanexus.system.loot.LootRoll;
import com.deltanexus.system.loot.LootTable;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;

/**
 * 战利品定义层回归测试（W12：v4 只有 {@code loot_list}，触发语义整体删除）。
 *
 * <p>覆盖：默认配置生成（version=4、无 {@code by_trigger}）、示例表结构、
 * <b>v3 旧配置迁移后触发字段被忽略且不再写回</b>、v2/v1 结构迁移、损坏文件备份重建、
 * 坏表隔离、条目扩展字段往返、集合上下界钳制、加权抽取、{@link LootLinkData} NBT 往返。</p>
 *
 * <p>所有文件都写在 {@code build/tmp-w12-loot-*} 下并在用例结束时删除，绝不触碰真实配置目录。
 * 测试只做纯逻辑运算，不创建 {@code Item}/{@code Block}（运行期注册表已冻结）。</p>
 */
public class LootTests {

    /** 相对坐标：世界存档往返用例坐标。 */
    private static final BlockPos LINK_POS = new BlockPos(3, 2, 3);

    // ------------------------------------------------------------------
    // 1. 缺失文件 → 写默认配置（v4，无触发字段）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_config_writes_default_file(GameTestHelper helper) {
        Path base = tempBase("default");
        Path file = base.resolve("tables.json");
        try {
            LootConfig.clearForTests();
            LootConfig.load(file);
            if (!Files.exists(file)) {
                helper.fail("缺失配置时应写出默认 tables.json");
                return;
            }
            JsonObject written = readJson(file);
            if (written == null || !written.has("version")
                    || written.get("version").getAsInt() != LootConfig.VERSION) {
                helper.fail("默认配置 version 应为 " + LootConfig.VERSION
                        + "，实际 " + (written == null ? "null" : written.get("version")));
                return;
            }
            if (written.has("by_trigger")) {
                helper.fail("v4 默认配置不应再写 by_trigger");
                return;
            }
            if (LootConfig.legacyTriggerMappings() != 0 || LootConfig.loadedVersion() != 4) {
                helper.fail("干净启动不应有遗留触发映射，version=" + LootConfig.loadedVersion());
                return;
            }
            if (LootConfig.tables().size() != 1 || LootConfig.table("example") == null) {
                helper.fail("默认配置应只含 example 表，实际 " + LootConfig.tables().keySet());
                return;
            }
            helper.succeed();
        } catch (RuntimeException e) {
            helper.fail("默认配置用例异常：" + e);
        } finally {
            LootConfig.clearForTests();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 2. 默认示例表结构（集合嵌套仍在，且不含任何触发字段）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_default_example_structure(GameTestHelper helper) {
        Path base = tempBase("example");
        Path file = base.resolve("tables.json");
        try {
            LootConfig.clearForTests();
            LootConfig.load(file);
            LootTable example = LootConfig.table("example");
            if (example == null) {
                helper.fail("默认配置应含 example 表");
                return;
            }
            if (example.rootNodeCount() != 2) {
                helper.fail("example 应有 main + treasure 两个根节点，实际 " + example.rootNodeCount());
                return;
            }
            if (example.collectionCount() != 2 || example.entryCount() != 5) {
                helper.fail("example 应为 2 个集合 / 5 个叶子，实际 "
                        + example.collectionCount() + " / " + example.entryCount());
                return;
            }
            JsonObject tableJson = example.toJson();
            for (String legacy : List.of("auto_loot", "break_and_respawn", "global",
                    "loot_conditions", "triggers_default")) {
                if (tableJson.has(legacy)) {
                    helper.fail("v4 表 JSON 不应再含旧字段 " + legacy);
                    return;
                }
            }
            if (!tableJson.has("loot_list")) {
                helper.fail("v4 表 JSON 必须保留 loot_list");
                return;
            }
            helper.succeed();
        } catch (RuntimeException e) {
            helper.fail("示例表用例异常：" + e);
        } finally {
            LootConfig.clearForTests();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 3. 旧配置迁移：by_trigger 与表级触发字段全部忽略且不再写回
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_legacy_triggers_ignored_after_migration(GameTestHelper helper) {
        Path base = tempBase("legacy");
        Path file = writeJson(base.resolve("tables.json"), V3_CONFIG);
        try {
            LootConfig.clearForTests();
            LootConfig.load(file);
            if (LootConfig.legacyTriggerMappings() != 2) {
                helper.fail("v3 的 by_trigger 应先被统计为 2 条遗留映射，实际 "
                        + LootConfig.legacyTriggerMappings());
                return;
            }
            LootTable migrated = LootConfig.table("legacy");
            if (migrated == null || migrated.entryCount() != 2) {
                helper.fail("旧配置的表内容必须完整加载，实际 " + (migrated == null ? "null"
                        : String.valueOf(migrated.entryCount())));
                return;
            }
            if (LootConfig.table("globalish") == null) {
                helper.fail("global 字段所在的表也必须照常加载");
                return;
            }
            JsonObject rewritten = readJson(file);
            if (rewritten == null || rewritten.get("version").getAsInt() != 4) {
                helper.fail("迁移后配置文件应升到 version 4");
                return;
            }
            if (rewritten.has("by_trigger")) {
                helper.fail("迁移后不应再写 by_trigger");
                return;
            }
            JsonObject legacyTable = rewritten.getAsJsonObject("tables")
                    .getAsJsonObject("legacy");
            for (String legacy : List.of("auto_loot", "break_and_respawn", "global",
                    "loot_conditions", "triggers_default")) {
                if (legacyTable.has(legacy)) {
                    helper.fail("迁移后表里不应再写旧字段 " + legacy);
                    return;
                }
            }
            if (!legacyTable.has("loot_list")) {
                helper.fail("迁移后必须保留 loot_list");
                return;
            }
            // 二次加载：纯 v4 文件，不应再有遗留映射
            LootConfig.load(file);
            if (LootConfig.legacyTriggerMappings() != 0) {
                helper.fail("v4 文件不应再有遗留触发映射");
                return;
            }
            if (LootConfig.table("legacy") == null) {
                helper.fail("二次加载应仍能读到 legacy 表");
                return;
            }
            helper.succeed();
        } catch (RuntimeException e) {
            helper.fail("旧配置迁移用例异常：" + e);
        } finally {
            LootConfig.clearForTests();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 4. v2 / v1 结构迁移
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_migrate_v2_and_v1(GameTestHelper helper) {
        Path v2Base = tempBase("v2");
        Path v1Base = tempBase("v1");
        Path v2File = writeJson(v2Base.resolve("tables.json"), V2_CONFIG);
        Path v1File = writeJson(v1Base.resolve("tables.json"), V1_CONFIG);
        try {
            LootConfig.clearForTests();
            LootConfig.load(v2File);
            LootTable v2 = LootConfig.table("example");
            if (v2 == null || v2.entryCount() != 2) {
                helper.fail("v2 的 collections 应迁移为 2 个叶子，实际 " + (v2 == null ? "null"
                        : String.valueOf(v2.entryCount())));
                return;
            }
            if (v2.collectionCount() != 1) {
                helper.fail("v2 的 collections 应保留为 1 个集合节点，实际 " + v2.collectionCount());
                return;
            }
            JsonObject v2Extra = readJson(v2File);
            if (v2Extra == null || !v2Extra.has("custom_root")) {
                helper.fail("未知顶层字段 custom_root 必须保留");
                return;
            }
            if (v2Extra.has("by_trigger")) {
                helper.fail("v2 迁移后不应再写 by_trigger");
                return;
            }

            LootConfig.load(v1File);
            LootTable v1 = LootConfig.table("legacy");
            if (v1 == null || v1.entryCount() != 2) {
                helper.fail("v1 的 entries[] 应迁移为 2 个叶子，实际 " + (v1 == null ? "null"
                        : String.valueOf(v1.entryCount())));
                return;
            }
            if (v1.collectionCount() != 1) {
                helper.fail("v1 的 rolls 区间应迁移为 1 个集合，实际 " + v1.collectionCount());
                return;
            }
            helper.succeed();
        } catch (RuntimeException e) {
            helper.fail("v1/v2 迁移用例异常：" + e);
        } finally {
            LootConfig.clearForTests();
            deleteTree(v2Base);
            deleteTree(v1Base);
        }
    }

    // ------------------------------------------------------------------
    // 5. 损坏文件 → 备份后重建默认配置
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_broken_file_backed_up(GameTestHelper helper) {
        Path base = tempBase("broken");
        Path file = base.resolve("tables.json");
        try {
            Files.writeString(file, "{ this is not json", StandardCharsets.UTF_8);
            LootConfig.clearForTests();
            LootConfig.load(file);
            if (countBroken(base) < 1) {
                helper.fail("损坏配置应备份为 *" + LootConfig.BROKEN_SUFFIX + "*");
                return;
            }
            JsonObject rewritten = readJson(file);
            if (rewritten == null || rewritten.get("version").getAsInt() != LootConfig.VERSION) {
                helper.fail("损坏配置应被重建为 version " + LootConfig.VERSION);
                return;
            }
            if (LootConfig.table("example") == null) {
                helper.fail("损坏配置重建后应含 example 表");
                return;
            }
            helper.succeed();
        } catch (IOException | RuntimeException e) {
            helper.fail("损坏配置用例异常：" + e);
        } finally {
            LootConfig.clearForTests();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 6. 坏表隔离（非法物品 id 的表被跳过，其它表照常加载）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_bad_table_isolated(GameTestHelper helper) {
        Path base = tempBase("badtables");
        Path file = writeJson(base.resolve("tables.json"), BAD_TABLE_CONFIG);
        try {
            LootConfig.clearForTests();
            LootConfig.load(file);
            LootTable good = LootConfig.table("good");
            if (good == null || good.entryCount() != 1) {
                helper.fail("合法表 good 应照常加载，实际 " + (good == null ? "null"
                        : String.valueOf(good.entryCount())));
                return;
            }
            LootTable bad = LootConfig.table("bad");
            if (bad != null && bad.entryCount() != 0) {
                helper.fail("非法物品 id 的条目必须被丢弃，实际 " + bad.entryCount());
                return;
            }
            helper.succeed();
        } catch (RuntimeException e) {
            helper.fail("坏表隔离用例异常：" + e);
        } finally {
            LootConfig.clearForTests();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 7. 条目扩展字段往返（tiered / auto_enchant / generate_name / name / lore / nbt）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_entry_extras_roundtrip(GameTestHelper helper) {
        JsonObject tableJson = JsonParser.parseString(EXTRAS_TABLE).getAsJsonObject();
        LootTable table = LootTable.fromJson(tableJson, "extras");
        if (table == null || table.entryCount() != 1) {
            helper.fail("扩展字段表应解析出 1 个叶子");
            return;
        }
        String rendered = new Gson().toJson(table.toJson());
        for (String key : List.of("\"tiered\":true", "\"auto_enchant\":true",
                "\"generate_name\":true", "宝剑", "\"lore\"", "\"nbt\"")) {
            if (!rendered.contains(key)) {
                helper.fail("toJson 丢失扩展字段 " + key + "：" + rendered);
                return;
            }
        }
        LootEntry entry = table.entries().get(0);
        if (entry.kind() != LootEntry.Kind.ITEM || entry.probability() != 100.0D) {
            helper.fail("条目类型/概率解析错误：" + entry.kind() + "/" + entry.probability());
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 8. 集合上下界钳制与 roll_for_each
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_collection_bounds(GameTestHelper helper) {
        JsonObject tableJson = JsonParser.parseString(BOUNDS_TABLE).getAsJsonObject();
        LootTable table = LootTable.fromJson(tableJson, "bounds");
        if (table == null || table.rootNodeCount() != 1) {
            helper.fail("应解析出 1 个集合根节点");
            return;
        }
        LootNode node = table.lootList().get(0);
        if (!(node instanceof LootCollection collection)) {
            helper.fail("根节点应为集合，实际 " + node.getClass().getSimpleName());
            return;
        }
        if (collection.minLoots() != 2 || collection.maxLoots() != 5) {
            helper.fail("min_loots=5 / max_loots=2 应被钳制为 2..5，实际 "
                    + collection.minLoots() + ".." + collection.maxLoots());
            return;
        }
        if (!collection.rollForEach()) {
            helper.fail("roll_for_each=true 应被解析");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 9. 加权抽取与数量边界
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_roll_bounded(GameTestHelper helper) {
        JsonObject tableJson = JsonParser.parseString(BOUNDS_TABLE).getAsJsonObject();
        LootTable table = LootTable.fromJson(tableJson, "bounds");
        if (table == null) {
            helper.fail("表解析失败");
            return;
        }
        List<LootRoll.LootDrop> drops = LootRoll.roll(table, RandomSource.create(20240202L));
        if (drops.isEmpty() || drops.size() > 5) {
            helper.fail("抽取次数应落在 2..5（或按 roll_for_each 逐子项），实际 " + drops.size());
            return;
        }
        long total = 0L;
        for (LootRoll.LootDrop drop : drops) {
            if (drop.kind() != LootEntry.Kind.ITEM
                    || !"minecraft:iron_ingot".equals(drop.itemId())) {
                helper.fail("抽到的条目应为 iron_ingot，实际 " + drop.itemId());
                return;
            }
            if (drop.count() < 1 || drop.count() > 2) {
                helper.fail("数量应落在 1..2，实际 " + drop.count());
                return;
            }
            total += drop.count();
        }
        if (total <= 0L || total > LootRoll.MAX_TOTAL_UNITS) {
            helper.fail("总数量越界：" + total);
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 10. 世界存档绑定（SavedData）NBT 往返
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_linkdata_roundtrip(GameTestHelper helper) {
        LootLinkData data = new LootLinkData();
        if (!data.putLink(LINK_POS, "example")) {
            helper.fail("首次绑定应成功");
            return;
        }
        data.markGenerated(LINK_POS);
        CompoundTag tag = data.save(new CompoundTag());
        LootLinkData restored = LootLinkData.load(tag);
        if (restored == null) {
            helper.fail("SavedData 应能从 NBT 还原");
            return;
        }
        if (!"example".equals(restored.tableAt(LINK_POS))) {
            helper.fail("还原后绑定应仍为 example，实际 " + restored.tableAt(LINK_POS));
            return;
        }
        if (!restored.isGenerated(LINK_POS) || restored.linkCount() != 1) {
            helper.fail("还原后应为 1 条绑定且标记为已生成，实际 " + restored.linkCount());
            return;
        }
        if (!restored.removeLink(LINK_POS) || restored.linkCount() != 0) {
            helper.fail("解绑后应为 0 条绑定");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 11. 绑定是单方块行为：不存在连锁绑定（用户反馈 #6）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_bind_is_single_position_no_chain(GameTestHelper helper) {
        LootLinkData data = new LootLinkData();
        BlockPos pos = new BlockPos(1, 2, 3);
        if (!data.putLink(pos, "example")) {
            helper.fail("首次绑定应成功");
            return;
        }
        if (data.linkCount() != 1) {
            helper.fail("一次绑定只应产生 1 条记录，实际 " + data.linkCount());
            return;
        }
        BlockPos[] neighbors = {
                pos.above(), pos.below(), pos.north(), pos.south(), pos.east(), pos.west()
        };
        for (BlockPos neighbor : neighbors) {
            if (data.tableAt(neighbor) != null) {
                helper.fail("相邻方块不应被连锁绑定：" + neighbor);
                return;
            }
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    private static Path tempBase(String name) {
        try {
            Path base = Path.of("build").resolve("tmp-w12-loot-" + name + "-"
                    + UUID.randomUUID());
            Files.createDirectories(base);
            return base;
        } catch (IOException e) {
            throw new RuntimeException("创建临时目录失败：" + e.getMessage(), e);
        }
    }

    /** 用 JsonConfigWriter 写 JSON（与线上写盘路径一致）。 */
    private static Path writeJson(Path file, String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonConfigWriter.writeJsonNow(file, root);
        return file;
    }

    private static JsonObject readJson(Path file) {
        if (!Files.exists(file)) {
            return null;
        }
        try {
            return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (RuntimeException | IOException e) {
            return null;
        }
    }

    private static int countBroken(Path base) {
        if (!Files.isDirectory(base)) {
            return 0;
        }
        try (Stream<Path> stream = Files.list(base)) {
            return (int) stream.filter(path -> path.getFileName().toString()
                    .contains(LootConfig.BROKEN_SUFFIX)).count();
        } catch (IOException e) {
            return 0;
        }
    }

    private static void deleteTree(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(path)) {
            List<Path> paths = new ArrayList<>(stream.sorted(Comparator.reverseOrder()).toList());
            for (Path item : paths) {
                try {
                    Files.deleteIfExists(item);
                } catch (IOException ignored) {
                    // 尽力清理
                }
            }
        } catch (IOException ignored) {
            // 同上
        }
    }

    /** v3 结构：by_trigger + 表级触发字段（迁移后应全部丢弃）。 */
    private static final String V3_CONFIG = """
            {
              "version": 3,
              "by_trigger": { "block_break": ["legacy"], "entity_kill": ["legacy"] },
              "tables": {
                "legacy": {
                  "auto_loot": true,
                  "break_and_respawn": true,
                  "global": true,
                  "loot_conditions": ["world_rule.loot"],
                  "triggers_default": ["block_break"],
                  "loot_list": [
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:iron_ingot", "count_min": 2,
                                "count_max": 2 } },
                    { "type": "currency", "probability": 100.0,
                      "amount_min": 25, "amount_max": 25 }
                  ]
                },
                "globalish": {
                  "global": true,
                  "loot_list": [
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:bread", "count_min": 1,
                                "count_max": 1 } }
                  ]
                }
              }
            }
            """;

    /** v2 结构（collections + by_trigger 单字符串），带未知顶层字段。 */
    private static final String V2_CONFIG = """
            {
              "version": 2,
              "custom_root": { "keep": 1 },
              "by_trigger": { "block_break": "example" },
              "tables": {
                "example": {
                  "rolls": { "min": 1, "max": 1 },
                  "collections": [ { "name": "示例", "probability": 100.0,
                    "min_loots": 1, "max_loots": 1, "entries": [
                      { "kind": "item", "item": "minecraft:iron_ingot",
                        "min_count": 2, "max_count": 2, "probability": 100.0 },
                      { "kind": "currency", "min": 25, "max": 25, "probability": 100.0 }
                    ] } ]
                }
              }
            }
            """;

    /** v1 结构（表根 entries[] + rolls 区间）。 */
    private static final String V1_CONFIG = """
            {
              "version": 1,
              "tables": {
                "legacy": {
                  "rolls": { "min": 2, "max": 3 },
                  "entries": [
                    { "kind": "item", "item": "minecraft:iron_ingot",
                      "min_count": 1, "max_count": 1, "probability": 100.0 },
                    { "kind": "currency", "min": 5, "max": 5, "probability": 100.0 }
                  ]
                }
              }
            }
            """;

    /** 一张好表 + 一张含非法物品条目的坏表。 */
    private static final String BAD_TABLE_CONFIG = """
            {
              "version": 4,
              "tables": {
                "good": {
                  "loot_list": [ { "type": "item", "probability": 100.0,
                    "item": { "id": "minecraft:iron_ingot", "count_min": 1,
                              "count_max": 1 } } ]
                },
                "bad": {
                  "loot_list": [ { "type": "item", "probability": 100.0,
                    "item": { "id": "%%% not a resource location %%%", "count_min": 1,
                              "count_max": 1 } } ]
                }
              }
            }
            """;

    /** 条目扩展字段。 */
    private static final String EXTRAS_TABLE = """
            {
              "loot_list": [ { "type": "item", "probability": 100.0,
                "tiered": true, "auto_enchant": true, "generate_name": true,
                "item": { "id": "minecraft:diamond_sword", "count_min": 1,
                          "count_max": 1, "name": "宝剑", "lore": ["第一行", "第二行"],
                          "nbt": "{Damage:0}" } } ]
            }
            """;

    /** 集合上下界（故意反着写，验证钳制）与 roll_for_each。 */
    private static final String BOUNDS_TABLE = """
            {
              "loot_list": [ { "type": "collection", "name": "main",
                "probability": 100.0, "min_loots": 5, "max_loots": 2,
                "roll_for_each": true,
                "loot_list": [ { "type": "item", "probability": 100.0,
                  "item": { "id": "minecraft:iron_ingot", "count_min": 1,
                            "count_max": 2 } } ] } ]
            }
            """;

    public static void register() {
        GameTestRegistry.register(LootTests.class);
    }
}
