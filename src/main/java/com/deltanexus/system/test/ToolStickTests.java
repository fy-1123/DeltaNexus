package com.deltanexus.system.test;

import java.util.List;

import com.deltanexus.system.match.bomb.BombDefinition;
import com.deltanexus.system.tool.ToolStickItem;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 配置辅助物品（标记棒）的纯逻辑 / 配置测试（0.6.0Beta W12）。
 *
 * <p>覆盖：矩形区域点位网格、NBT 设定项的默认值与往返、点位组去重追加、
 * {@link BombDefinition} 的 {@code defuse_points} 往返（缺省空、追加不重复、写回保留）、
 * 9 个工具模式的 id 与「是否需要目标」。</p>
 *
 * <p><b>纪律</b>：不 {@code new Item(...)} / {@code new Block(...)}（Forge 1.20.1 会在
 * GameTest 期撞上「Registry is already frozen」），物品一律用注册表里已有的
 * {@link Items#STICK} 造 {@link ItemStack}；不写真实 config 目录。</p>
 */
public final class ToolStickTests {

    /** 注册到 GameTest 框架（由 {@code DeltaNexus} 构造器统一调用）。 */
    public static void register() {
        GameTestRegistry.register(ToolStickTests.class);
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    // ------------------------------------------------------------------
    // 矩形区域网格
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void areaGridSinglePoint(GameTestHelper helper) {
        try {
            List<double[]> grid = ToolStickItem.areaGrid(new int[]{0, 64, 0}, new BlockPos(0, 64, 0), 2);
            check(helper, grid.size() == 1, "1x1 区域应只生成 1 个点位，实际 " + grid.size());
            check(helper, grid.get(0)[0] == 0.5D && grid.get(0)[1] == 0.5D,
                    "点位应落在方块中心 (0.5, 0.5)，实际 " + grid.get(0)[0] + "," + grid.get(0)[1]);
            helper.succeed();
        } catch (Exception e) {
            helper.fail("areaGridSinglePoint: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void areaGridStepSpacing(GameTestHelper helper) {
        try {
            List<double[]> step1 = ToolStickItem.areaGrid(new int[]{0, 64, 0}, new BlockPos(2, 64, 2), 1);
            check(helper, step1.size() == 9, "3x3 步长 1 应生成 9 个点位，实际 " + step1.size());

            List<double[]> step2 = ToolStickItem.areaGrid(new int[]{0, 64, 0}, new BlockPos(4, 64, 4), 2);
            check(helper, step2.size() == 9, "5x5（0..4）步长 2 应生成 9 个点位，实际 " + step2.size());
            check(helper, step2.get(0)[0] == 0.5D, "首点 x 应为 0.5");
            check(helper, step2.get(2)[0] == 4.5D, "第三点 x 应为 4.5（步长 2）");

            // 角点写反（A 在 B 的右下方）必须先排序再铺，不能返回空
            List<double[]> reversed = ToolStickItem.areaGrid(new int[]{4, 64, 4}, new BlockPos(0, 64, 0), 2);
            check(helper, reversed.size() == 9, "角点顺序颠倒也应生成 9 个点位，实际 " + reversed.size());

            check(helper, ToolStickItem.areaGrid(new int[]{0, 64, 0}, new BlockPos(0, 64, 0), 0).size() == 1,
                    "步长 0 应按 1 处理");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("areaGridStepSpacing: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void areaGridRejectsHugeArea(GameTestHelper helper) {
        try {
            List<double[]> huge = ToolStickItem.areaGrid(new int[]{0, 64, 0}, new BlockPos(200, 64, 200), 1);
            check(helper, huge.isEmpty(), "超上限区域应返回空表（避免一次写几千个点），实际 " + huge.size());
            check(helper, ToolStickItem.areaGrid(null, new BlockPos(0, 64, 0), 1).isEmpty(),
                    "角点 A 为 null 应返回空表");
            check(helper, ToolStickItem.areaGrid(new int[]{0, 64}, new BlockPos(0, 64, 0), 1).isEmpty(),
                    "角点 A 长度不足 3 应返回空表");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("areaGridRejectsHugeArea: " + e);
        }
    }

    // ------------------------------------------------------------------
    // NBT 设定项：默认值 + 往返
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void tagDefaults(GameTestHelper helper) {
        try {
            ItemStack stack = new ItemStack(Items.STICK);
            check(helper, "box".equals(ToolStickItem.shapeOf(stack)),
                    "未设置 shape 应默认 box，实际 " + ToolStickItem.shapeOf(stack));
            check(helper, ToolStickItem.enabledOf(stack), "未设置 enabled 应默认 true");
            check(helper, "none".equals(ToolStickItem.requirementOf(stack)),
                    "未设置 requirement 应默认 none");
            check(helper, !ToolStickItem.areaOf(stack), "未设置 area 应默认 false（单点）");
            check(helper, ToolStickItem.areaStepOf(stack) == ToolStickItem.DEFAULT_AREA_STEP,
                    "未设置 step 应默认 " + ToolStickItem.DEFAULT_AREA_STEP);
            int[] time = ToolStickItem.timeOf(stack);
            check(helper, time.length == 3, "timeOf 应返回 3 个秒数");
            check(helper, time[1] > 0, "默认 open_seconds 应大于 0");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("tagDefaults: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void tagRoundTrip(GameTestHelper helper) {
        try {
            ItemStack stack = new ItemStack(Items.STICK);
            CompoundTag tag = stack.getOrCreateTag();
            tag.putString(ToolStickItem.TAG_SHAPE, "cylinder");
            tag.putBoolean(ToolStickItem.TAG_ENABLED, false);
            tag.putString(ToolStickItem.TAG_REQUIREMENT, "lever");
            tag.putBoolean(ToolStickItem.TAG_AREA, true);
            tag.putInt(ToolStickItem.TAG_STEP, 8);
            tag.putIntArray(ToolStickItem.TAG_TIME, new int[]{15, 90, 4});

            check(helper, "cylinder".equals(ToolStickItem.shapeOf(stack)), "shape 往返失败");
            check(helper, !ToolStickItem.enabledOf(stack), "enabled 往返失败");
            check(helper, "lever".equals(ToolStickItem.requirementOf(stack)), "requirement 往返失败");
            check(helper, ToolStickItem.areaOf(stack), "area 往返失败");
            check(helper, ToolStickItem.areaStepOf(stack) == 8, "step 往返失败");
            int[] time = ToolStickItem.timeOf(stack);
            check(helper, time[0] == 15 && time[1] == 90 && time[2] == 4, "time 往返失败");

            // 步长越界要夹紧，不能让配置里的 0/999 传下去铺出天量点位
            tag.putInt(ToolStickItem.TAG_STEP, 0);
            check(helper, ToolStickItem.areaStepOf(stack) == 1, "步长 0 应夹到 1");
            tag.putInt(ToolStickItem.TAG_STEP, 999);
            check(helper, ToolStickItem.areaStepOf(stack) == 32, "步长 999 应夹到 32");

            // 目标 / 点位组 / 传送点 / 世界规则也走同一套 NBT 读写
            tag.putString(ToolStickItem.TAG_TARGET, "bomb_a");
            tag.putString(ToolStickItem.TAG_GROUP, "site_a");
            tag.putString(ToolStickItem.TAG_RULE_DIM, "minecraft:overworld");
            tag.putString(ToolStickItem.TAG_RULE_FEATURE, "bomb");
            tag.putString(ToolStickItem.TAG_TELEPORT, "minecraft:overworld|1.0|2.0|3.0|site_a");
            check(helper, "bomb_a".equals(ToolStickItem.tagString(stack, ToolStickItem.TAG_TARGET)),
                    "target 往返失败");
            check(helper, "site_a".equals(ToolStickItem.tagString(stack, ToolStickItem.TAG_GROUP)),
                    "group 往返失败");
            check(helper, "bomb".equals(ToolStickItem.tagString(stack, ToolStickItem.TAG_RULE_FEATURE)),
                    "rule feature 往返失败");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("tagRoundTrip: " + e);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void modeIdsAndTargets(GameTestHelper helper) {
        try {
            ToolStickItem.Mode[] modes = ToolStickItem.Mode.values();
            check(helper, modes.length == 9, "应有 9 个工具模式，实际 " + modes.length);
            java.util.Set<String> ids = new java.util.HashSet<>();
            for (ToolStickItem.Mode mode : modes) {
                check(helper, mode.id() != null && !mode.id().isBlank(), mode + ".id() 不应为空");
                check(helper, ids.add(mode.id()), "模式 id 重复：" + mode.id());
            }
            check(helper, ToolStickItem.Mode.EXTRACT.id().equals("extract_stick"),
                    "撤离点棒 id 应为 extract_stick");
            check(helper, ToolStickItem.Mode.BOMB_DEFUSE.id().equals("bomb_defuse_stick"),
                    "拆包点棒 id 应为 bomb_defuse_stick");
            check(helper, ToolStickItem.Mode.LOOT_ROLL.id().equals("loot_roll_stick"),
                    "试抽棒 id 应为 loot_roll_stick");
            check(helper, ToolStickItem.Mode.VALUE.id().equals("value_stick"),
                    "价值棒 id 应为 value_stick");
            check(helper, ToolStickItem.Mode.WORLD_RULE.id().equals("world_rule_stick"),
                    "世界规则棒 id 应为 world_rule_stick");
            check(helper, ToolStickItem.Mode.TELEPORT.id().equals("teleport_stick"),
                    "传送棒 id 应为 teleport_stick");
            // 价值棒右键即读，不需要目标；世界规则棒要选维度+功能、传送棒要选点位，都需要目标
            check(helper, !ToolStickItem.Mode.VALUE.needsTarget(), "价值棒不需要目标");
            check(helper, ToolStickItem.Mode.WORLD_RULE.needsTarget(), "世界规则棒需要目标（维度+功能）");
            check(helper, ToolStickItem.Mode.TELEPORT.needsTarget(), "传送棒需要目标点位");
            check(helper, ToolStickItem.Mode.EXTRACT.needsTarget(), "撤离点棒需要目标");
            check(helper, ToolStickItem.Mode.BOMB_PLANT.needsTarget(), "安放点棒需要目标");
            check(helper, ToolStickItem.Mode.BOMB_DEFUSE.needsTarget(), "拆包点棒需要目标");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("modeIdsAndTargets: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 点位组：去重追加
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void withGroupAppendsOnce(GameTestHelper helper) {
        try {
            JsonObject json = new JsonObject();
            ToolStickItem.withGroup(json, "plant_points", " site_a ");
            JsonArray array = json.getAsJsonArray("plant_points");
            check(helper, array != null && array.size() == 1, "首次追加应建数组并写入 1 项");
            check(helper, "site_a".equals(array.get(0).getAsString()), "组名应去掉首尾空白");

            ToolStickItem.withGroup(json, "plant_points", "site_a");
            check(helper, json.getAsJsonArray("plant_points").size() == 1, "重复组名不应重复追加");

            ToolStickItem.withGroup(json, "plant_points", "site_b");
            check(helper, json.getAsJsonArray("plant_points").size() == 2, "第二个组名应追加成 2 项");

            ToolStickItem.withGroup(json, "plant_points", "  ");
            check(helper, json.getAsJsonArray("plant_points").size() == 2, "空白组名应被忽略");

            // 字段存在但不是数组时要覆盖成数组，不能抛异常
            JsonObject broken = new JsonObject();
            broken.addProperty("defuse_points", "oops");
            ToolStickItem.withGroup(broken, "defuse_points", "site_c");
            check(helper, broken.getAsJsonArray("defuse_points").size() == 1,
                    "非数组字段应被覆盖成数组");
            helper.succeed();
        } catch (Exception e) {
            helper.fail("withGroupAppendsOnce: " + e);
        }
    }

    // ------------------------------------------------------------------
    // BombDefinition.defuse_points 往返
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bombDefusePointsRoundTrip(GameTestHelper helper) {
        try {
            JsonObject json = BombDefinition.defaultJson("w12_defuse_test", true);
            check(helper, json.has("defuse_points"), "默认 JSON 应含 defuse_points 空数组");
            check(helper, json.getAsJsonArray("defuse_points").isEmpty(), "默认 defuse_points 应为空");

            BombDefinition definition = BombDefinition.fromJson(json, "w12_defuse_test");
            check(helper, definition != null, "默认 JSON 应能解析成 BombDefinition");
            if (definition == null) {
                return;
            }
            check(helper, definition.defusePointGroups().isEmpty(), "未配置时拆包点组应为空表");
            check(helper, definition.plantPointGroups().isEmpty(), "未配置时下包点组应为空表");

            ToolStickItem.withGroup(json, "defuse_points", "defuse_site");
            BombDefinition rebuilt = BombDefinition.fromJson(json, "w12_defuse_test");
            check(helper, rebuilt != null, "追加拆包组后应仍能解析");
            if (rebuilt == null) {
                return;
            }
            check(helper, rebuilt.defusePointGroups().size() == 1, "应读到 1 个拆包点组");
            check(helper, "defuse_site".equals(rebuilt.defusePointGroups().get(0)),
                    "拆包点组名应为 defuse_site，实际 " + rebuilt.defusePointGroups());

            JsonObject written = rebuilt.toJson();
            check(helper, written.has("defuse_points"), "toJson 应写出 defuse_points");
            check(helper, written.getAsJsonArray("defuse_points").size() == 1,
                    "toJson 的 defuse_points 应有 1 项");
            check(helper, written.has("plant_points"), "toJson 仍应写出 plant_points（不缺省）");

            // 兼容老配置：完全没有 defuse_points 字段 → 空表，不抛异常
            JsonObject legacy = BombDefinition.defaultJson("w12_legacy_test", true);
            legacy.remove("defuse_points");
            BombDefinition old = BombDefinition.fromJson(legacy, "w12_legacy_test");
            check(helper, old != null, "缺 defuse_points 的老配置应仍能解析");
            if (old != null) {
                check(helper, old.defusePointGroups().isEmpty(), "缺字段时拆包点组应为空表");
            }
            helper.succeed();
        } catch (Exception e) {
            helper.fail("bombDefusePointsRoundTrip: " + e);
        }
    }
}
