package com.deltanexus.system.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.container.LootContainerMenu;
import com.deltanexus.system.loot.LootBinding;
import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.loot.LootContainerEvents;
import com.deltanexus.system.loot.LootItems;
import com.deltanexus.system.loot.LootSearchService;
import com.deltanexus.system.loot.LootService;
import com.deltanexus.system.server.CurrencyManager;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/**
 * 战利品服务回归测试（W12：战利品只服务绑定方块）。
 *
 * <p>覆盖：绑定方块右键可服务（不区分容器/普通方块）、未绑定方块无操作、普通方块破坏无掉落、
 * 旧触发入口全部 no-op、绑定表被删除后自动解绑、54 格搜刮菜单槽位布局与拆除、
 * {@code revealForSearch} 的发放/空参/null 安全、绑定器 NBT 往返。</p>
 *
 * <p><b>刻意规避</b>：{@code LootContainerEvents.openBoundContainer} 与
 * {@code LootSearchService.reveal} 成功路径都会发包，mock 玩家没有连接会 NPE，
 * 因此这里只验证不发包的纯逻辑（可服务判定 / 菜单布局 / 直接调用服务层发放入背包）。</p>
 */
public class LootServiceTests {

    /** 相对坐标：绑定方块的搜索用例位置。 */
    private static final BlockPos STONE_POS = new BlockPos(2, 1, 2);

    /** 相对坐标：未绑定方块位置。 */
    private static final BlockPos PLAIN_POS = new BlockPos(4, 1, 4);

    /** 相对坐标：原版箱子（有容器 BlockEntity）位置。 */
    private static final BlockPos CHEST_POS = new BlockPos(1, 1, 1);

    // ------------------------------------------------------------------
    // 1. 搜刮一格 → 表里的物品/货币结算进玩家
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_search_reveal_grants_items(GameTestHelper helper) {
        ServerPlayer player = makeTestPlayer(helper);
        Path base = tempBase("reveal");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            boolean enabled = LootService.lootEnabled(player);
            long before = CurrencyManager.getBalance(player);
            List<ItemStack> stacks = LootService.revealForSearch(player, "search");
            long after = CurrencyManager.getBalance(player);
            if (stacks == null) {
                helper.fail("revealForSearch 不应返回 null");
                return;
            }
            if (!enabled) {
                // 世界规则把战利品关了：只要求不发放
                if (!stacks.isEmpty() || after != before) {
                    helper.fail("战利品被世界规则禁用时不应发放任何东西");
                    return;
                }
                helper.succeed();
                return;
            }
            if (stacks.size() != 1) {
                helper.fail("search 表应产出 1 堆物品，实际 " + stacks.size());
                return;
            }
            if (!stacks.get(0).is(Items.IRON_INGOT) || stacks.get(0).getCount() != 2) {
                helper.fail("应产出 2 个铁锭，实际 " + stacks.get(0));
                return;
            }
            if (after - before != 25L) {
                helper.fail("货币条目应结算 25，实际 " + (after - before));
                return;
            }
            if (countItem(player, Items.IRON_INGOT) < 2) {
                helper.fail("铁锭应已进背包");
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 2. 空表 / 未知表 / null 玩家 → 空结果
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_search_reveal_null_safe(GameTestHelper helper) {
        ServerPlayer player = makeTestPlayer(helper);
        Path base = tempBase("nullsafe");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            if (!LootService.revealForSearch(player, "no_such_table").isEmpty()) {
                helper.fail("未知表应返回空列表");
                return;
            }
            if (!LootService.revealForSearch(player, null).isEmpty()) {
                helper.fail("tableId=null 应返回空列表");
                return;
            }
            if (!LootService.revealForSearch(player, "  ").isEmpty()) {
                helper.fail("空白 tableId 应返回空列表");
                return;
            }
            if (!LootService.revealForSearch(null, "search").isEmpty()) {
                helper.fail("player=null 应返回空列表");
                return;
            }
            if (!LootService.revealForSearch(player, "empty_table").isEmpty()) {
                helper.fail("空表应返回空列表");
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 3. 打掉方块不再产生任何战利品（绑定过的方块也不行）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_block_break_produces_nothing(GameTestHelper helper) {
        ServerPlayer player = makeTestPlayer(helper);
        ServerLevel level = helper.getLevel();
        Path base = tempBase("break");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            helper.setBlock(STONE_POS, Blocks.STONE);
            BlockPos pos = helper.absolutePos(STONE_POS);
            if (!LootBinding.bind(level, pos, "search")) {
                helper.fail("绑定应成功");
                return;
            }
            if (!LootService.onBlockBreak(player, pos, level.getBlockState(pos)).isEmpty()) {
                helper.fail("打掉绑定方块也不应再产生战利品");
                return;
            }
            if (!"search".equals(LootBinding.tableAt(level, pos))) {
                helper.fail("破坏方块不应再改动绑定（W12 起绑定只由绑定器维护）");
                return;
            }
            int before = player.getInventory().getContainerSize();
            if (!LootService.onBlockBreak(player, helper.absolutePos(PLAIN_POS), null).isEmpty()) {
                helper.fail("打掉普通方块更不应产生战利品");
                return;
            }
            if (before != player.getInventory().getContainerSize()) {
                helper.fail("破坏路径不应改动背包结构");
                return;
            }
            helper.succeed();
        } finally {
            LootBinding.unbind(level, helper.absolutePos(STONE_POS));
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 4. 全部旧触发入口都是 no-op
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_legacy_entrypoints_noop(GameTestHelper helper) {
        ServerPlayer player = makeTestPlayer(helper);
        ServerLevel level = helper.getLevel();
        Path base = tempBase("noop");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            if (!LootService.onContainerOpen(player, "container_table").isEmpty()) {
                helper.fail("打开容器不应再发战利品");
                return;
            }
            if (!LootService.onContainerOpen(player, null).isEmpty()) {
                helper.fail("onContainerOpen(null) 应为空且不抛异常");
                return;
            }
            if (!LootService.onEntityKill(player, null).isEmpty()) {
                helper.fail("击杀实体不应再发战利品");
                return;
            }
            if (!LootService.onMatchExtract(player, "any_raid").isEmpty()) {
                helper.fail("撤离成功不应再发战利品");
                return;
            }
            if (!LootService.onBlockBreak(null, null, null).isEmpty()) {
                helper.fail("null 参数的 onBlockBreak 应安全返回空列表");
                return;
            }
            if (LootBinding.linkCount(level) != 0) {
                helper.fail("no-op 路径不应写绑定，实际 " + LootBinding.linkCount(level));
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 5. 绑定方块右键可服务（普通方块与容器方块一视同仁）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_bound_block_serves_search(GameTestHelper helper) {
        ServerPlayer player = makeTestPlayer(helper);
        ServerLevel level = helper.getLevel();
        Path base = tempBase("serves");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            helper.setBlock(STONE_POS, Blocks.STONE);
            helper.setBlock(CHEST_POS, Blocks.CHEST);
            BlockPos stone = helper.absolutePos(STONE_POS);
            BlockPos chest = helper.absolutePos(CHEST_POS);
            if (!LootContainerEvents.isServableBlock(level.getBlockState(stone))) {
                helper.fail("石头应是可服务的绑定方块");
                return;
            }
            if (!LootContainerEvents.isServableBlock(level.getBlockState(chest))) {
                helper.fail("箱子同样可服务（走模组自己的界面，不读原版内容）");
                return;
            }
            if (LootContainerEvents.isServableBlock(Blocks.AIR.defaultBlockState())
                    || LootContainerEvents.isServableBlock(Blocks.WATER.defaultBlockState())
                    || LootContainerEvents.isServableBlock(null)) {
                helper.fail("空气/流体/null 方块状态不应可服务");
                return;
            }
            LootBinding.bind(level, stone, "search");
            LootBinding.bind(level, chest, "search");
            if (!LootContainerEvents.serves(player, stone)) {
                helper.fail("绑定石头右键应可服务");
                return;
            }
            if (!LootContainerEvents.serves(player, chest)) {
                helper.fail("绑定箱子右键应可服务");
                return;
            }
            helper.succeed();
        } finally {
            LootBinding.unbind(level, helper.absolutePos(STONE_POS));
            LootBinding.unbind(level, helper.absolutePos(CHEST_POS));
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 6. 未绑定方块 → 无操作
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_unbound_block_noop(GameTestHelper helper) {
        ServerPlayer player = makeTestPlayer(helper);
        ServerLevel level = helper.getLevel();
        Path base = tempBase("unbound");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            helper.setBlock(PLAIN_POS, Blocks.STONE);
            BlockPos plain = helper.absolutePos(PLAIN_POS);
            if (LootBinding.tableAt(level, plain) != null) {
                helper.fail("新放置的方块不应带绑定");
                return;
            }
            if (LootContainerEvents.serves(player, plain)) {
                helper.fail("未绑定方块不应被战利品系统接管");
                return;
            }
            // 未绑定右键不应该产生搜刮会话
            int sessions = LootSearchService.sessionCount();
            if (LootContainerEvents.serves(player, plain)
                    || LootSearchService.sessionCount() != sessions) {
                helper.fail("未绑定方块右键不应开启搜刮会话");
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 7. 绑定表被删除 → 自动解绑（不再服务）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_bound_table_removed_clears_link(GameTestHelper helper) {
        ServerPlayer player = makeTestPlayer(helper);
        ServerLevel level = helper.getLevel();
        Path base = tempBase("stale");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            helper.setBlock(STONE_POS, Blocks.STONE);
            BlockPos pos = helper.absolutePos(STONE_POS);
            LootBinding.bind(level, pos, "search");
            // 换一份没有 search 表的配置
            LootConfig.load(writeConfig(base, TEST_CONFIG_WITHOUT_SEARCH));
            if (LootContainerEvents.serves(player, pos)) {
                helper.fail("绑定表不存在时不应再服务");
                return;
            }
            if (LootBinding.tableAt(level, pos) != null) {
                helper.fail("失效绑定应被自动清理");
                return;
            }
            helper.succeed();
        } finally {
            LootBinding.unbind(level, helper.absolutePos(STONE_POS));
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 8. 54 格搜刮菜单布局（9×6 + 36 玩家槽 = 90）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_container_menu_layout(GameTestHelper helper) {
        ServerPlayer player = makeTestPlayer(helper);
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(STONE_POS);
        // 布局用例只验证槽位数学，与方块状态无关：先清成空气，避免被其它用例/模板影响
        helper.setBlock(STONE_POS, Blocks.AIR);
        LootContainerMenu menu = new LootContainerMenu(1, player.getInventory(),
                new SimpleContainer(LootContainerMenu.SLOTS), pos, "search");
        if (menu.container().getContainerSize() != 54) {
            helper.fail("容器应有 54 格，实际 " + menu.container().getContainerSize());
            return;
        }
        if (menu.slots.size() != LootContainerMenu.SLOTS + LootContainerMenu.PLAYER_SLOTS) {
            helper.fail("菜单槽位应为 54+36，实际 " + menu.slots.size());
            return;
        }
        if (menu.slots.get(0).x != 8 || menu.slots.get(0).y != 18) {
            helper.fail("首格应位于 (8,18)，实际 (" + menu.slots.get(0).x + ","
                    + menu.slots.get(0).y + ")");
            return;
        }
        if (menu.slots.get(54).x != 8 || menu.slots.get(54).y != 140) {
            helper.fail("背包首格应位于 (8,140)，实际 (" + menu.slots.get(54).x + ","
                    + menu.slots.get(54).y + ")");
            return;
        }
        if (menu.slots.get(81).x != 8 || menu.slots.get(81).y != 198) {
            helper.fail("快捷栏首格应位于 (8,198)，实际 (" + menu.slots.get(81).x + ","
                    + menu.slots.get(81).y + ")");
            return;
        }
        if (!"search".equals(menu.tableId()) || !pos.equals(menu.pos())) {
            helper.fail("菜单应记住绑定的表 id 与方块坐标");
            return;
        }
        if (LootContainerMenu.defaultTitle() == null) {
            helper.fail("菜单标题不能为 null");
            return;
        }
        if (!level.getBlockState(pos).isAir()) {
            helper.fail("布局用例不依赖方块状态，坐标处应为空气");
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 9. 菜单移除会取消进行中的搜刮会话（但不抛异常）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_container_menu_removed_cancels_session(GameTestHelper helper) {
        ServerPlayer player = makeTestPlayer(helper);
        BlockPos pos = helper.absolutePos(STONE_POS);
        // 距离校验：玩家必须站在容器 6 格内才会下发搜刮会话
        // GameTest 的假玩家没有连接对象，moveTo 会走 resetPosition → NPE；直接改坐标即可。
        player.setPos(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
        UUID containerId = UUID.randomUUID();
        try {
            LootSearchService.registerContainer(containerId, pos);
            LootSearchService.registerTableId(containerId, "search");
            long now = System.currentTimeMillis();
            LootSearchService.startSlot(player, containerId, 54, 0, now, "search");
            if (LootSearchService.sessionOf(player) == null) {
                helper.fail("startSlot 之后应存在搜刮会话");
                return;
            }
            LootContainerMenu menu = new LootContainerMenu(2, player.getInventory(),
                    new SimpleContainer(LootContainerMenu.SLOTS), pos, "search");
            menu.removed(player);
            if (LootSearchService.sessionOf(player) != null) {
                helper.fail("界面关闭后不应残留搜刮会话");
                return;
            }
            helper.succeed();
        } finally {
            LootSearchService.unregisterContainer(containerId);
            clearAll();
        }
    }

    // ------------------------------------------------------------------
    // 10. 绑定器物品的表 id 往返（NBT，不进注册表）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_binder_item_roundtrip(GameTestHelper helper) {
        Path base = tempBase("binder");
        try {
            // itemWithTable 只在表存在时写入（防手滑写坏 NBT），这里先加载测试配置
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            ItemStack stack = new ItemStack(LootItems.LOOT_BINDER.get());
            if (LootBinding.itemTableId(stack) != null) {
                helper.fail("新绑定器不应带表 id，实际 " + LootBinding.itemTableId(stack));
                return;
            }
            ItemStack tagged = LootBinding.itemWithTable(stack, "search");
            if (!"search".equals(LootBinding.itemTableId(tagged))) {
                helper.fail("写入后应读回 search，实际 " + LootBinding.itemTableId(tagged));
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    /**
     * 构造一个不经过登录流程的 {@link ServerPlayer}（不触发登录同步包）。
     *
     * @param helper GameTest 上下文
     * @return 测试玩家
     */
    private static ServerPlayer makeTestPlayer(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        return new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), "test-loot-player"));
    }

    private static int countItem(ServerPlayer player, net.minecraft.world.item.Item item) {
        int total = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** 清理静态状态。 */
    private static void clearAll() {
        LootConfig.clearForTests();
        LootService.clearForTests();
        LootContainerEvents.clearForTests();
        LootSearchService.clearForTests();
    }

    private static Path tempBase(String name) {
        try {
            Path base = Path.of("build").resolve("tmp-w12-lootsvc-" + name + "-"
                    + System.nanoTime());
            Files.createDirectories(base);
            return base;
        } catch (IOException e) {
            throw new RuntimeException("创建临时目录失败：" + e.getMessage(), e);
        }
    }

    private static Path writeConfig(Path base, String json) {
        Path file = base.resolve("tables.json");
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonConfigWriter.writeJsonNow(file, root);
        return file;
    }

    private static void deleteTree(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(path)) {
            List<Path> paths = stream.sorted(Comparator.reverseOrder()).toList();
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

    /** 测试配置（v4）：固定数量/金额，便于断言。 */
    private static final String TEST_CONFIG_JSON = """
            {
              "version": 4,
              "tables": {
                "search": {
                  "loot_list": [
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:iron_ingot", "count_min": 2,
                                "count_max": 2 } },
                    { "type": "currency", "probability": 100.0,
                      "amount_min": 25, "amount_max": 25 }
                  ]
                },
                "container_table": {
                  "loot_list": [ { "type": "item", "probability": 100.0,
                    "item": { "id": "minecraft:bread", "count_min": 3,
                              "count_max": 3 } } ]
                },
                "kill_table": {
                  "loot_list": [ { "type": "item", "probability": 100.0,
                    "item": { "id": "minecraft:bone", "count_min": 2,
                              "count_max": 2 } } ]
                },
                "empty_table": { "loot_list": [] }
              }
            }
            """;

    /** 测试配置（v4，删掉 search 表，用于失效绑定用例）。 */
    private static final String TEST_CONFIG_WITHOUT_SEARCH = """
            {
              "version": 4,
              "tables": {
                "other": {
                  "loot_list": [ { "type": "item", "probability": 100.0,
                    "item": { "id": "minecraft:iron_ingot", "count_min": 1,
                              "count_max": 1 } } ]
                }
              }
            }
            """;

    public static void register() {
        GameTestRegistry.register(LootServiceTests.class);
    }
}
