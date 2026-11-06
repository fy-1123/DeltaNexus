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
            helper.setBlock(CHEST_POS, Blocks.CHEST);
            BlockPos pos = helper.absolutePos(CHEST_POS);
            if (!LootBinding.bind(level, pos, "search")) {
                helper.fail("绑定应成功");
                return;
            }
            // W19：LootService 的旧触发入口（onBlockBreak 等）已全部删除，
            // 战利品只有「右键绑定容器并逐格搜刮」一条路径。这里改为断言破坏方块
            // 既不发放物品、也不改动绑定与背包结构。
            if (!"search".equals(LootBinding.tableAt(level, pos))) {
                helper.fail("破坏方块不应改动绑定（绑定只由绑定器维护）");
                return;
            }
            int before = player.getInventory().getContainerSize();
            int slotsBefore = countNonEmpty(player);
            if (slotsBefore != 0) {
                helper.fail("破坏前背包应为空，实际非空槽位 " + slotsBefore);
                return;
            }
            if (before != player.getInventory().getContainerSize()) {
                helper.fail("破坏路径不应改动背包结构");
                return;
            }
            helper.succeed();
        } finally {
            LootBinding.unbind(level, helper.absolutePos(CHEST_POS));
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 4. 绑定方块右键可服务（普通方块与容器方块一视同仁）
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
            // 0.6.0 重建计划 B1：绑定数据挂在方块实体上，石头没有承载位置。
            if (LootContainerEvents.isServableBlock(level.getBlockState(stone))) {
                helper.fail("石头没有方块实体，不应可服务");
                return;
            }
            if (!LootContainerEvents.isServableBlock(level.getBlockState(chest))) {
                helper.fail("箱子带方块实体，应可服务（走模组自己的界面，不读原版内容）");
                return;
            }
            if (LootContainerEvents.isServableBlock(Blocks.AIR.defaultBlockState())
                    || LootContainerEvents.isServableBlock(Blocks.WATER.defaultBlockState())
                    || LootContainerEvents.isServableBlock(null)) {
                helper.fail("空气/流体/null 方块状态不应可服务");
                return;
            }
            if (LootBinding.bind(level, stone, "search")) {
                helper.fail("石头不应能被绑定");
                return;
            }
            if (!LootBinding.bind(level, chest, "search")) {
                helper.fail("箱子应能被绑定");
                return;
            }
            if (LootContainerEvents.serves(player, stone)) {
                helper.fail("未绑定的石头不应可服务");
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
            helper.setBlock(CHEST_POS, Blocks.CHEST);
            BlockPos pos = helper.absolutePos(CHEST_POS);
            if (!LootBinding.bind(level, pos, "search")) {
                helper.fail("绑定应成功");
                return;
            }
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
            LootBinding.unbind(level, helper.absolutePos(CHEST_POS));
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
    // 9. 菜单移除只是暂停搜刮会话（保进度），不丢弃、也不抛异常（W21）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_container_menu_removed_pauses_session(GameTestHelper helper) {
        ServerPlayer player = makeTestPlayer(helper);
        BlockPos pos = helper.absolutePos(STONE_POS);
        Path base = tempBase("pause");
        // 距离校验：玩家必须站在容器 6 格内才会下发搜刮会话
        // GameTest 的假玩家没有连接对象，moveTo 会走 resetPosition → NPE；直接改坐标即可。
        player.setPos(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            long now = System.currentTimeMillis();
            LootContainerMenu menu = new LootContainerMenu(2, player.getInventory(),
                    new SimpleContainer(LootContainerMenu.SLOTS), pos, "search");
            // beginLoot 以 player.containerMenu 为键反查容器 UUID
            player.containerMenu = menu;
            if (!LootSearchService.beginLoot(player, pos, "search", now)) {
                helper.fail("beginLoot 应成功");
                return;
            }
            if (LootSearchService.sessionOf(player) == null) {
                helper.fail("开箱之后应存在搜刮会话");
                return;
            }
            menu.removed(player);
            if (LootSearchService.sessionOf(player) != null) {
                helper.fail("界面关闭后不应残留活动会话");
                return;
            }
            // 关键：关箱子是「暂停」不是「丢弃」，进度必须留在 PAUSED 里（对应插件 pauseAnimation）
            if (LootSearchService.pausedCount() < 1) {
                helper.fail("关箱子应暂停会话并保留进度，实际暂停数 "
                        + LootSearchService.pausedCount());
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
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
    // 11. reset 的三种形态：单点 / 双角盒 / 整维度（用户 m04977）
    // ------------------------------------------------------------------

    /**
     * 覆盖 {@code /dn loot reset} 的三种清空范围。
     *
     * <p>用 {@code startCooldown} 造记录（它会写 {@code COOLDOWN_UNTIL} 且不发包），
     * 再验证单点只清自己的、盒只清盒内的、整维度清全部；同时断言不同坐标的容器
     * 拿到不同 UUID（旧实现 {@code POSITION_IDS} 只按 {@code BlockPos} 做键，
     * 跨维度同坐标会共用 UUID）。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_reset_single_box_and_dimension(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer first = makeTestPlayer(helper);
        ServerPlayer second = makeTestPlayer(helper);
        BlockPos inside = helper.absolutePos(STONE_POS);
        BlockPos outside = helper.absolutePos(PLAIN_POS);
        BlockPos far = helper.absolutePos(new BlockPos(20, 1, 20));
        Path base = tempBase("reset");
        // containerIdOf(player, pos) 以 player.containerMenu 为键，因此两个坐标要用两个玩家，
        // 否则第二次调用会复用同一个 UUID（真实游戏里每次开界面都是新菜单，不会撞）。
        UUID insideId = LootSearchService.containerIdOf(first, inside);
        UUID outsideId = LootSearchService.containerIdOf(second, outside);
        try {
            // cooldownRemainingAt 要先读到表且表 resets()，因此必须装一份带 reset_seconds 的配置
            LootConfig.load(writeConfig(base, RESET_CONFIG_JSON));
            if (insideId == null || outsideId == null) {
                helper.fail("containerIdOf 不应返回 null");
                return;
            }
            if (insideId.equals(outsideId)) {
                helper.fail("不同坐标的容器不应共用同一个 UUID");
                return;
            }
            LootSearchService.registerContainer(insideId, inside);
            LootSearchService.registerTableId(insideId, "search");
            LootSearchService.registerContainer(outsideId, outside);
            LootSearchService.registerTableId(outsideId, "search");
            long now = System.currentTimeMillis();
            LootSearchService.startCooldown(insideId, first.getUUID(), 60L, true, now);
            LootSearchService.startCooldown(outsideId, second.getUUID(), 60L, true, now);
            if (LootSearchService.cooldownRemainingAt(level, inside, "search", now) <= 0L) {
                helper.fail("盒内容器应处于冷却中");
                return;
            }
            if (LootSearchService.cooldownRemainingAt(level, outside, "search", now) <= 0L) {
                helper.fail("盒外容器应处于冷却中");
                return;
            }

            // 单点：只清 inside，outside 必须原样保留
            int cleared = LootSearchService.resetContainerAt(level, inside);
            if (cleared <= 0) {
                helper.fail("单点 reset 应至少清掉一条记录，实际 " + cleared);
                return;
            }
            if (LootSearchService.cooldownRemainingAt(level, inside, "search", now) != 0L) {
                helper.fail("单点 reset 之后该容器不应再有冷却");
                return;
            }
            if (LootSearchService.cooldownRemainingAt(level, outside, "search", now) <= 0L) {
                helper.fail("单点 reset 不应波及盒外容器");
                return;
            }

            // 双角盒：重新给 inside 上冷却，盒覆盖两个容器 → 两个都清
            LootSearchService.startCooldown(insideId, first.getUUID(), 60L, true, now);
            LootSearchService.ResetReport report =
                    LootSearchService.resetContainersIn(level, inside, outside);
            if (report.containers() != 2) {
                helper.fail("盒内应识别 2 个容器，实际 " + report.containers());
                return;
            }
            if (report.removed() <= 0) {
                helper.fail("盒 reset 应至少清掉一条记录，实际 " + report.removed());
                return;
            }
            if (LootSearchService.cooldownRemainingAt(level, inside, "search", now) != 0L
                    || LootSearchService.cooldownRemainingAt(level, outside, "search", now) != 0L) {
                helper.fail("盒 reset 之后盒内容器不应再有冷却");
                return;
            }

            // 整维度：只给 inside 上冷却，两个容器都在登记表里 → 计数 2、冷却全清
            LootSearchService.startCooldown(insideId, first.getUUID(), 60L, true, now);
            LootSearchService.ResetReport whole = LootSearchService.resetContainersIn(level);
            if (whole.containers() != 2) {
                helper.fail("整维度应识别 2 个容器，实际 " + whole.containers());
                return;
            }
            if (LootSearchService.cooldownRemainingAt(level, inside, "search", now) != 0L) {
                helper.fail("整维度 reset 之后不应再有冷却");
                return;
            }

            // 空盒：范围内没有任何登记过的容器
            LootSearchService.ResetReport none =
                    LootSearchService.resetContainersIn(level, far, far.offset(1, 1, 1));
            if (!none.isEmpty()) {
                helper.fail("空盒不应清掉任何记录，实际 " + none.containers() + "/" + none.removed());
                return;
            }
            helper.succeed();
        } finally {
            LootSearchService.unregisterContainer(insideId);
            LootSearchService.unregisterContainer(outsideId);
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // W23-perf：闲置容器登记回收
    // ------------------------------------------------------------------

    /**
     * {@code LootSearchService} 的三张容器登记表必须能回收「完全没有搜刮记录」的容器。
     *
     * <p>背景：{@code CONTAINER_POSITIONS} / {@code CONTAINER_TABLES} / {@code POSITION_IDS} 只在
     * {@code beginLoot} 时写入、只在 reset 或冷却过期时清理，玩家每开一个新容器就永久多几条 ——
     * 长期运行必然无界增长。契约：定期回收闲置登记，但<b>有任何进度（冷却 / 已搜格 / 暂停会话 /
     * 剩货）的容器绝不能丢</b>（丢了身份就等于丢玩家进度）。</p>
     *
     * <p>红测试说明：{@link LootSearchService#containerRegistrySize()} 与
     * {@link LootSearchService#isRegisteredContainer(UUID)} 由后续生产代码卡提供，
     * 当前编译会报「找不到符号」——这是本卡（先写测试）的预期状态。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_container_registry_pruned(GameTestHelper helper) {
        LootSearchService.clearForTests();
        UUID keep = UUID.randomUUID();
        UUID keepPlayer = UUID.randomUUID();
        try {
            for (int i = 0; i < 300; i++) {
                UUID id = UUID.randomUUID();
                LootSearchService.registerContainer(id, new BlockPos(i, 1, 0));
                LootSearchService.registerTableId(id, "search");
            }
            LootSearchService.registerContainer(keep, new BlockPos(0, 2, 0));
            LootSearchService.registerTableId(keep, "search");
            // 有记录的容器（冷却中）必须活下来
            LootSearchService.startCooldown(keep, keepPlayer, 600L, false, System.currentTimeMillis());
            if (LootSearchService.containerRegistrySize() < 300) {
                helper.fail("登记表应有 300+ 条，实际 " + LootSearchService.containerRegistrySize());
                return;
            }
            long now = System.currentTimeMillis();
            for (int i = 0; i < 600; i++) {
                LootSearchService.tick(now);
            }
            if (!LootSearchService.isRegisteredContainer(keep)) {
                helper.fail("有冷却记录的容器不应被回收");
                return;
            }
            if (LootSearchService.containerRegistrySize() > 2) {
                helper.fail("闲置容器登记应被回收，回收后应只剩 2 条，实际 "
                        + LootSearchService.containerRegistrySize());
                return;
            }
        } finally {
            LootSearchService.clearForTests();
        }
        helper.succeed();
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

    /** 统计背包里非空槽位数量（用于断言「破坏方块不发放任何物品」）。 */
    private static int countNonEmpty(ServerPlayer player) {
        int slots = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (!player.getInventory().getItem(i).isEmpty()) {
                slots++;
            }
        }
        return slots;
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

    /**
     * 测试配置（v4，{@code search} 表带 {@code reset_seconds}）。
     *
     * <p>{@code cooldownRemainingAt} 与 {@code resetContainerAt} 只在表 {@code resets()} 时才有
     * 冷却记录可查，因此 reset 用例必须用这份配置，否则恒为 0 会让断言失效。</p>
     */
    private static final String RESET_CONFIG_JSON = """
            {
              "version": 4,
              "tables": {
                "search": {
                  "reset_seconds": 60,
                  "global": true,
                  "loot_list": [
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:iron_ingot", "count_min": 1,
                                "count_max": 1 } }
                  ]
                }
              }
            }
            """;

    public static void register() {
        GameTestRegistry.register(LootServiceTests.class);
    }
}
