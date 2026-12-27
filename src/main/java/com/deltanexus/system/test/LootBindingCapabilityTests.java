package com.deltanexus.system.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.container.LootContainerMenu;
import com.deltanexus.system.loot.LootBinding;
import com.deltanexus.system.loot.LootBindingCapability;
import com.deltanexus.system.loot.LootBinderItem;
import com.deltanexus.system.loot.LootCollection;
import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.loot.LootContainerEvents;
import com.deltanexus.system.loot.LootEntry;
import com.deltanexus.system.loot.LootNode;
import com.deltanexus.system.loot.LootOpenMode;
import com.deltanexus.system.loot.LootSearchService;
import com.deltanexus.system.loot.LootService;
import com.deltanexus.system.loot.LootTable;
import com.deltanexus.system.loot.LootTreeEdit;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * B1 战利品绑定 capability 化回归测试（0.6.0 重建计划 §8 B1 / §5 第 3、10、18 条）。
 *
 * <p><b>本类锁定的是「绑定数据的归属」</b>：绑定必须存在被绑定方块自己的方块实体里
 * （Forge {@code AttachCapabilitiesEvent<BlockEntity>} + {@code ICapabilitySerializable}），
 * 随方块 NBT 序列化，<b>不再</b>存在世界存档级的 {@code SavedData}（旧
 * {@code deltanexus_loot_links.dat} 已废弃，不读不写）。</p>
 *
 * <p>覆盖：</p>
 * <ol>
 *     <li>绑定随方块实体 NBT 往返（{@code saveWithFullMetadata} → {@code BlockEntity.loadStatic}）；</li>
 *     <li>方块被替换/破坏后绑定消失（数据跟着方块走，没有全局表兜底）；</li>
 *     <li>只有带方块实体的方块可绑（石头/泥土/玻璃不再可绑，箱子/熔炉可以）；</li>
 *     <li>{@code open_mode} 三态（direct / lock / decrypt）默认 direct 且随 NBT 往返；</li>
 *     <li>{@code LootBinding} 门面签名不变（{@code tableAt} / {@code bind} / {@code unbind} / {@code linkCount} 仍可用）。</li>
 * </ol>
 *
 * <p><b>刻意规避</b>：{@code openBoundContainer} 与解谜链路都会发包，mock 玩家没有连接会 NPE，
 * 因此这里只验证不发包的纯数据层。</p>
 */
public class LootBindingCapabilityTests {

    /** 相对坐标：带方块实体的绑定目标（原版箱子）。 */
    private static final BlockPos CHEST_POS = new BlockPos(1, 1, 1);

    /** 相对坐标：另一个带方块实体的方块（熔炉）。 */
    private static final BlockPos FURNACE_POS = new BlockPos(3, 1, 1);

    /** 相对坐标：无方块实体的普通方块（石头）。 */
    private static final BlockPos STONE_POS = new BlockPos(2, 1, 2);

    // ------------------------------------------------------------------
    // 1. 绑定随方块实体 NBT 往返（这是 capability 方案的核心承诺）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void binding_survives_block_entity_nbt_roundtrip(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Path base = tempBase("nbt");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            helper.setBlock(CHEST_POS, Blocks.CHEST);
            BlockPos pos = helper.absolutePos(CHEST_POS);
            BlockEntity be = level.getBlockEntity(pos);
            if (be == null) {
                helper.fail("原版箱子应当有方块实体");
                return;
            }
            if (!LootBinding.bind(level, pos, "search")) {
                helper.fail("带方块实体的方块应可绑定");
                return;
            }
            if (!"search".equals(LootBinding.tableAt(level, pos))) {
                helper.fail("绑定后 tableAt 应为 search，实际 " + LootBinding.tableAt(level, pos));
                return;
            }
            // 把方块实体序列化成 NBT，再用同一份 NBT 造一个新实体：绑定必须跟着 NBT 走。
            CompoundTag tag = be.saveWithFullMetadata();
            BlockEntity restored = BlockEntity.loadStatic(pos, level.getBlockState(pos), tag);
            if (restored == null) {
                helper.fail("loadStatic 应能从 NBT 还原方块实体");
                return;
            }
            var data = LootBindingCapability.of(restored);
            if (data == null) {
                helper.fail("还原后的方块实体应带战利品绑定 capability");
                return;
            }
            if (!"search".equals(data.tableId())) {
                helper.fail("NBT 往返后表 id 应仍为 search，实际 " + data.tableId());
                return;
            }
            if (data.openMode() != LootOpenMode.DIRECT) {
                helper.fail("未显式设置时 open_mode 应为 direct，实际 " + data.openMode());
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 2. 数据跟着方块走：方块被替换后绑定消失（没有全局表兜底）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void binding_disappears_with_block(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Path base = tempBase("replace");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            helper.setBlock(CHEST_POS, Blocks.CHEST);
            BlockPos pos = helper.absolutePos(CHEST_POS);
            if (!LootBinding.bind(level, pos, "search")) {
                helper.fail("绑定应成功");
                return;
            }
            // 拆掉方块：方块实体连同 capability 一起消失，绑定不应在世界里残留。
            helper.setBlock(CHEST_POS, Blocks.AIR);
            if (LootBinding.tableAt(level, pos) != null) {
                helper.fail("方块被拆掉后不应还有绑定，实际 " + LootBinding.tableAt(level, pos));
                return;
            }
            // 换成另一个带方块实体的方块：新方块实体是全新的，不该继承旧绑定。
            helper.setBlock(CHEST_POS, Blocks.FURNACE);
            if (LootBinding.tableAt(level, pos) != null) {
                helper.fail("换成新方块后不应继承旧绑定，实际 " + LootBinding.tableAt(level, pos));
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 3. 只有带方块实体的方块可绑（石头不再可绑）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void only_block_entities_are_bindable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Path base = tempBase("be-only");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            helper.setBlock(STONE_POS, Blocks.STONE);
            helper.setBlock(FURNACE_POS, Blocks.FURNACE);
            BlockPos stone = helper.absolutePos(STONE_POS);
            BlockPos furnace = helper.absolutePos(FURNACE_POS);
            if (LootBinderItem.isBindable(level.getBlockState(stone))) {
                helper.fail("石头没有方块实体，不应可绑");
                return;
            }
            if (LootContainerEvents.isServableBlock(level.getBlockState(stone))) {
                helper.fail("石头没有方块实体，不应可服务");
                return;
            }
            if (!LootBinderItem.isBindable(level.getBlockState(furnace))) {
                helper.fail("熔炉有方块实体，应可绑");
                return;
            }
            if (!LootContainerEvents.isServableBlock(level.getBlockState(furnace))) {
                helper.fail("熔炉有方块实体，应可服务");
                return;
            }
            if (LootBinding.bind(level, stone, "search")) {
                helper.fail("对无方块实体的方块 bind 应返回 false");
                return;
            }
            if (!LootBinding.bind(level, furnace, "search")) {
                helper.fail("对带方块实体的方块 bind 应返回 true");
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 4. open_mode 三态：默认 direct、可切换、随 NBT 往返
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void open_mode_defaults_and_roundtrips(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Path base = tempBase("openmode");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            helper.setBlock(CHEST_POS, Blocks.CHEST);
            BlockPos pos = helper.absolutePos(CHEST_POS);
            if (!LootBinding.bind(level, pos, "search")) {
                helper.fail("绑定应成功");
                return;
            }
            if (LootBinding.openModeAt(level, pos) != LootOpenMode.DIRECT) {
                helper.fail("绑定后 open_mode 应默认 direct，实际 " + LootBinding.openModeAt(level, pos));
                return;
            }
            if (!LootBinding.setOpenMode(level, pos, LootOpenMode.LOCK)) {
                helper.fail("对已绑定方块设置 open_mode 应成功");
                return;
            }
            if (LootBinding.openModeAt(level, pos) != LootOpenMode.LOCK) {
                helper.fail("设置后 open_mode 应为 lock，实际 " + LootBinding.openModeAt(level, pos));
                return;
            }
            BlockEntity be = level.getBlockEntity(pos);
            if (be == null) {
                helper.fail("箱子方块实体不应为 null");
                return;
            }
            CompoundTag tag = be.saveWithFullMetadata();
            BlockEntity restored = BlockEntity.loadStatic(pos, level.getBlockState(pos), tag);
            var data = restored == null ? null : LootBindingCapability.of(restored);
            if (data == null) {
                helper.fail("还原后的方块实体应带 capability");
                return;
            }
            if (data.openMode() != LootOpenMode.LOCK) {
                helper.fail("NBT 往返后 open_mode 应仍为 lock，实际 " + data.openMode());
                return;
            }
            if (LootOpenMode.byId("decrypt") != LootOpenMode.DECRYPT
                    || LootOpenMode.byId("LOCK") != LootOpenMode.LOCK
                    || LootOpenMode.byId("nonsense") != LootOpenMode.DIRECT
                    || LootOpenMode.byId(null) != LootOpenMode.DIRECT) {
                helper.fail("LootOpenMode.byId 的宽容解析不正确");
                return;
            }
            if (!"lock".equals(LootOpenMode.LOCK.id())) {
                helper.fail("LootOpenMode.id 应为小写字符串");
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 5. 门面签名不变：tableAt / unbind / linkCount 仍按坐标工作
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void facade_signatures_still_work(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = makeTestPlayer(helper);
        Path base = tempBase("facade");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            helper.setBlock(CHEST_POS, Blocks.CHEST);
            BlockPos pos = helper.absolutePos(CHEST_POS);
            if (LootBinding.tableAt(level, pos) != null) {
                helper.fail("新放置的箱子不应自带绑定");
                return;
            }
            if (!LootBinding.bind(level, pos, "search")) {
                helper.fail("绑定应成功");
                return;
            }
            if (!LootContainerEvents.serves(player, pos)) {
                helper.fail("已绑定的箱子应可服务");
                return;
            }
            if (!LootBinding.unbind(level, pos)) {
                helper.fail("解绑应成功");
                return;
            }
            if (LootBinding.tableAt(level, pos) != null) {
                helper.fail("解绑后不应还有绑定");
                return;
            }
            if (LootBinding.openModeAt(level, pos) != LootOpenMode.DIRECT) {
                helper.fail("解绑后 open_mode 应复位为 direct，实际 " + LootBinding.openModeAt(level, pos));
                return;
            }
            if (!LootBinding.bind(level, pos, "no_such_table")) {
                helper.fail("bind 只校验方块形态，不校验表是否存在（表校验在调用方）");
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 6. 开箱整表掷一次 → 到点自动换真物品 → 真物品留在槽里（W21 / 用户 m05417）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void begin_loot_fills_placeholder_then_reveals_into_slots(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = makeTestPlayer(helper);
        Path base = tempBase("reveal");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            // 距离校验：玩家必须在容器 6 格内（GameTest 假玩家没有连接，只能 setPos）
            player.setPos(0.5D, 1.5D, 0.5D);
            BlockPos pos = helper.absolutePos(CHEST_POS);
            long now = System.currentTimeMillis();
            LootContainerMenu menu = new LootContainerMenu(2, player.getInventory(),
                    new SimpleContainer(LootContainerMenu.SLOTS), pos, "search");
            // beginLoot 以 player.containerMenu 为键反查容器 UUID，测试里直接把菜单挂上去
            player.containerMenu = menu;
            if (!LootSearchService.beginLoot(player, pos, "search", now)) {
                helper.fail("beginLoot 应成功（容器在 6 格内且未搜过）");
                return;
            }
            if (LootSearchService.sessionOf(player) == null) {
                helper.fail("beginLoot 之后应存在搜刮会话");
                return;
            }
            // 关键 1：未揭开的格子必须是占位物品（拿不走、玩家看不到真实内容）
            // W22（用户 m06308）：战利品随机铺格，不能再假定内容在第 0 格 —— 先扫出占位格
            int lootSlot = -1;
            int placeholderCount = 0;
            for (int i = 0; i < LootContainerMenu.SLOTS; i++) {
                if (LootContainerMenu.LootSlot.isPlaceholder(menu.container().getItem(i))) {
                    placeholderCount++;
                    if (lootSlot < 0) {
                        lootSlot = i;
                    }
                }
            }
            if (lootSlot < 0) {
                helper.fail("刚开箱时应有搜刮占位格，实际一格都没有");
                return;
            }
            if (placeholderCount != 1) {
                helper.fail("测试配置只有 1 堆战利品，占位格应恰好 1 个，实际 " + placeholderCount);
                return;
            }
            if (menu.slots.get(lootSlot).mayPickup(player)) {
                helper.fail("未揭开的占位格不允许拿取（对应插件「搜刮中禁止拿取」）");
                return;
            }
            // 关键 2：到点由 tick 自动换成真物品，且真物品留在槽里（不是直接塞背包）
            LootSearchService.tick(now + 2000L);
            ItemStack revealed = menu.container().getItem(lootSlot);
            if (revealed.isEmpty() || LootContainerMenu.LootSlot.isPlaceholder(revealed)) {
                helper.fail("到点后第 " + lootSlot + " 格应换成真物品，实际 " + revealed);
                return;
            }
            if (!menu.slots.get(lootSlot).mayPickup(player)) {
                helper.fail("揭开之后该格必须允许拿取");
                return;
            }
            if (!LootSearchService.isSearched(
                    LootSearchService.containerIdOf(player, pos), player.getUUID(), lootSlot)) {
                helper.fail("揭开后该格应记为已搜");
                return;
            }
            // 关键 3：物品没有直接进背包（与旧「搜到即入包」的手感不同）
            if (!player.getInventory().isEmpty()) {
                helper.fail("真物品应留在容器槽里，不该直接进玩家背包");
                return;
            }
            LootSearchService.cancel(player);
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 7. /dn loot 的 id 参数有自动补全（m00976「指令没有自动补全」）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_command_arguments_have_table_id_suggestions(GameTestHelper helper) {
        Path base = tempBase("suggest");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
            var source = helper.getLevel().getServer().createCommandSourceStack();
            // 三个带表 id 参数的节点都必须能补出 search
            String[] prefixes = {"dn loot bind ", "dn loot binder ", "dn loot table info "};
            for (String prefix : prefixes) {
                var parse = dispatcher.parse(prefix, source);
                var suggestions = dispatcher.getCompletionSuggestions(parse).join();
                boolean found = false;
                for (var suggestion : suggestions.getList()) {
                    if ("search".equals(suggestion.getText())) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    helper.fail("「" + prefix + "」应补全出表 id search，实际 " + suggestions.getList());
                    return;
                }
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 8. 表级三字段（容器标题 / 搜空冷却 / 全服共享）读写往返
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void table_level_fields_roundtrip(GameTestHelper helper) {
        Path base = tempBase("fields");
        try {
            LootConfig.load(writeConfig(base, FIELDS_CONFIG_JSON));
            var table = LootConfig.table("search");
            if (table == null) {
                helper.fail("search 表应被加载");
                return;
            }
            if (!table.hasDisplayName() || !"示例补给箱".equals(table.displayName())) {
                helper.fail("display_name 应被读入，实际 " + table.displayName());
                return;
            }
            if (!table.resets() || table.resetSeconds() != 600L) {
                helper.fail("reset_seconds 应为 600，实际 " + table.resetSeconds());
                return;
            }
            if (table.resetMode() != LootTable.ResetMode.TIME) {
                helper.fail("只配 reset_seconds 应推导成 time 模式，实际 " + table.resetMode());
                return;
            }
            if (table.global()) {
                helper.fail("未配 global 时应默认 false");
                return;
            }
            // match 模式：给多少秒都归一成 0，写盘带 reset_mode 不带 reset_seconds，读回还是 match
            var matchTable = new LootTable("m", List.of(), "局内箱", 900L, false, LootTable.ResetMode.MATCH);
            if (matchTable.resetSeconds() != 0L || !matchTable.matchOnce() || matchTable.resets()) {
                helper.fail("match 模式应归一成 0 秒且不进时间冷却，实际 " + matchTable);
                return;
            }
            var matchJson = matchTable.toJson();
            if (!"match".equals(matchJson.get("reset_mode").getAsString()) || matchJson.has("reset_seconds")) {
                helper.fail("match 表的 JSON 应只写 reset_mode=match，实际 " + matchJson);
                return;
            }
            var matchBack = LootTable.fromJson(matchJson, "m");
            if (matchBack.resetMode() != LootTable.ResetMode.MATCH || !matchBack.matchOnce()) {
                helper.fail("match 表应能读回 match 模式，实际 " + matchBack);
                return;
            }
            // 默认值不写盘：没配名字/冷却/刷新方式的表 toJson 里不应出现这些键
            var plain = LootConfig.table("plain");
            if (plain == null) {
                helper.fail("plain 表应被加载");
                return;
            }
            if (plain.resetMode() != LootTable.ResetMode.NEVER) {
                helper.fail("plain 未配刷新方式时应为 never，实际 " + plain.resetMode());
                return;
            }
            var plainJson = plain.toJson();
            if (plainJson.has("display_name") || plainJson.has("reset_seconds")
                    || plainJson.has("reset_mode") || plainJson.has("global")) {
                helper.fail("默认值不应写进 JSON，实际 " + plainJson);
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 9. 容器标题：表配了 display_name 就用它，没配回落翻译键（不显示裸 id）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void container_title_uses_display_name(GameTestHelper helper) {
        Path base = tempBase("title");
        try {
            LootConfig.load(writeConfig(base, FIELDS_CONFIG_JSON));
            String titled = com.deltanexus.system.container.LootContainerMenu.titleFor("search")
                    .getString();
            if (!"示例补给箱".equals(titled)) {
                helper.fail("配了 display_name 的表标题应为字面量，实际「" + titled + "」");
                return;
            }
            // 没配名字 / 表不存在：必须回落翻译键，绝不能把裸 id 显示给玩家
            String fallback = com.deltanexus.system.container.LootContainerMenu.titleFor("plain")
                    .getString();
            if ("plain".equals(fallback) || fallback.isBlank()) {
                helper.fail("未配 display_name 时应回落翻译键，实际「" + fallback + "」");
                return;
            }
            String missing = com.deltanexus.system.container.LootContainerMenu.titleFor("nope")
                    .getString();
            if ("nope".equals(missing) || missing.isBlank()) {
                helper.fail("表不存在时应回落翻译键，实际「" + missing + "」");
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 10. 搜空后进入冷却：冷却中拒绝搜索、到点自动清进度（用户 m01413 第 5 条）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void exhausted_container_enters_cooldown(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = makeTestPlayer(helper);
        Path base = tempBase("cooldown");
        try {
            LootConfig.load(writeConfig(base, FIELDS_CONFIG_JSON));
            player.setPos(0.5D, 1.5D, 0.5D);
            BlockPos pos = helper.absolutePos(CHEST_POS);
            long now = System.currentTimeMillis();
            LootContainerMenu menu = new LootContainerMenu(2, player.getInventory(),
                    new SimpleContainer(LootContainerMenu.SLOTS), pos, "search");
            player.containerMenu = menu;
            if (!LootSearchService.beginLoot(player, pos, "search", now)) {
                helper.fail("beginLoot 应成功（容器在 6 格内且未搜过）");
                return;
            }
            UUID containerId = LootSearchService.containerIdOf(player, pos);
            UUID playerId = player.getUUID();
            if (containerId == null) {
                helper.fail("开箱后应登记容器 UUID");
                return;
            }
            // 表里只有 1 个条目 → 只有 1 格有战利品，tick 一次就全部揭完并进入冷却
            LootSearchService.tick(now + 2000L);
            long cooling = LootSearchService.cooldownRemainingMs(containerId, playerId,
                    "search", now + 2000L);
            if (cooling <= 0L) {
                helper.fail("搜空后应进入冷却，实际剩余 " + cooling + "ms");
                return;
            }
            // 冷却中仍有剩货：容器照常可以打开取货（W22 用户 m07096）
            if (!LootSearchService.beginLoot(player, pos, "search", now + 2000L)) {
                helper.fail("冷却中仍有没拿走的战利品，容器应能打开取货");
                return;
            }
            // 把剩下的全拿走 → 容器真空了
            for (int slot = 0; slot < LootContainerMenu.SLOTS; slot++) {
                menu.container().setItem(slot, ItemStack.EMPTY);
            }
            LootSearchService.pause(player);
            if (LootSearchService.beginLoot(player, pos, "search", now + 2000L)) {
                helper.fail("冷却中且已拿空，不该重新掷表");
                return;
            }
            // 用户 m07644「搜空了也要可以打开」：界面照样能开（openBoundContainer 不再拦人），
            // 只是里面没有可搜的东西——绝不能往空容器里塞占位物。
            for (int slot = 0; slot < LootContainerMenu.SLOTS; slot++) {
                if (LootContainerMenu.LootSlot.isPlaceholder(menu.container().getItem(slot))) {
                    helper.fail("冷却中已拿空时不该铺占位物，第 " + slot + " 格却是占位物");
                    return;
                }
            }
            // 冷却到点：进度自动清空，同一容器可以再搜一遍
            long after = now + 2000L + 601_000L;
            if (LootSearchService.cooldownRemainingMs(containerId, playerId, "search", after) != 0L) {
                helper.fail("冷却到点后剩余应为 0");
                return;
            }
            if (LootSearchService.isSearched(containerId, playerId, 0)) {
                helper.fail("冷却到点后已搜格应被清空（容器重新装满）");
                return;
            }
            if (!LootSearchService.beginLoot(player, pos, "search", after)) {
                helper.fail("冷却结束后应能再次开箱揭格");
                return;
            }
            LootSearchService.cancel(player);
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 11. 没配 reset_seconds 的表永无冷却（PhatLoots「0 = 可反复搜刮」语义）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void no_reset_seconds_means_no_cooldown(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = makeTestPlayer(helper);
        Path base = tempBase("nocooldown");
        try {
            LootConfig.load(writeConfig(base, FIELDS_CONFIG_JSON));
            player.setPos(0.5D, 1.5D, 0.5D);
            BlockPos pos = helper.absolutePos(CHEST_POS);
            long now = System.currentTimeMillis();
            LootContainerMenu menu = new LootContainerMenu(2, player.getInventory(),
                    new SimpleContainer(LootContainerMenu.SLOTS), pos, "plain");
            player.containerMenu = menu;
            if (!LootSearchService.beginLoot(player, pos, "plain", now)) {
                helper.fail("beginLoot 应成功");
                return;
            }
            UUID containerId = LootSearchService.containerIdOf(player, pos);
            UUID playerId = player.getUUID();
            if (containerId == null) {
                helper.fail("开箱后应登记容器 UUID");
                return;
            }
            LootSearchService.tick(now + 2000L);
            if (LootSearchService.cooldownRemainingMs(containerId, playerId, "plain",
                    now + 2000L) != 0L) {
                helper.fail("未配 reset_seconds 的表不应有冷却");
                return;
            }
            LootSearchService.cancel(player);
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 11a. reset_mode=match：一局只能开一次，清记录后（开局 / 终局触发）可重开
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void match_mode_locks_container_until_reset(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = makeTestPlayer(helper);
        Path base = tempBase("matchmode");
        try {
            LootConfig.load(writeConfig(base, MATCH_CONFIG_JSON));
            player.setPos(0.5D, 1.5D, 0.5D);
            BlockPos pos = helper.absolutePos(CHEST_POS);
            long now = System.currentTimeMillis();
            LootContainerMenu menu = new LootContainerMenu(2, player.getInventory(),
                    new SimpleContainer(LootContainerMenu.SLOTS), pos, "once");
            player.containerMenu = menu;
            if (!LootSearchService.beginLoot(player, pos, "once", now)) {
                helper.fail("match 表第一次开箱应成功");
                return;
            }
            UUID containerId = LootSearchService.containerIdOf(player, pos);
            if (containerId == null) {
                helper.fail("开箱后应登记容器 UUID");
                return;
            }
            // 时间推进到全部揭开 → finish → 锁本局
            long later = now + 600_000L;
            LootSearchService.tick(later);
            if (LootSearchService.cooldownRemainingMs(containerId, player.getUUID(), "once", later) != 0L) {
                helper.fail("match 表不应进时间冷却");
                return;
            }
            // 模拟玩家把东西全拿走：清空容器并丢弃剩货快照（cancel 不动本局锁）
            for (int i = 0; i < menu.container().getContainerSize(); i++) {
                menu.container().setItem(i, ItemStack.EMPTY);
            }
            LootSearchService.cancel(player);
            if (LootSearchService.beginLoot(player, pos, "once", later)) {
                helper.fail("match 表本局内搜空后不应能再开");
                return;
            }
            // 战局清空（MatchEvents 开局 / 终局调的就是这两步）：清掉容器记录后可重开
            LootSearchService.ResetReport report =
                    LootSearchService.resetContainersIn(level, pos, pos);
            if (report.removed() <= 0) {
                helper.fail("清理应至少清掉一条本局锁 / 已搜记录，实际 " + report);
                return;
            }
            if (!LootSearchService.beginLoot(player, pos, "once", later)) {
                helper.fail("清掉本局记录后应能重新开箱");
                return;
            }
            LootSearchService.cancel(player);
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void match_mode_shared_locks_for_all_players(GameTestHelper helper) {
        ServerPlayer first = makeTestPlayer(helper);
        ServerPlayer second = makeTestPlayer(helper);
        Path base = tempBase("matchshared");
        try {
            LootConfig.load(writeConfig(base, MATCH_SHARED_CONFIG_JSON));
            BlockPos pos = helper.absolutePos(CHEST_POS);
            long now = System.currentTimeMillis();
            LootContainerMenu firstMenu = new LootContainerMenu(2, first.getInventory(),
                    new SimpleContainer(LootContainerMenu.SLOTS), pos, "shared");
            first.containerMenu = firstMenu;
            if (!LootSearchService.beginLoot(first, pos, "shared", now)) {
                helper.fail("共享 match 表第一次开箱应成功");
                return;
            }
            UUID sharedId = LootSearchService.containerIdOf(first, pos);
            LootContainerMenu secondMenu = new LootContainerMenu(3, second.getInventory(),
                    new SimpleContainer(LootContainerMenu.SLOTS), pos, "shared");
            second.containerMenu = secondMenu;
            if (sharedId == null || !sharedId.equals(LootSearchService.containerIdOf(second, pos))) {
                helper.fail("同一坐标的容器应共用同一个 UUID");
                return;
            }
            long later = now + 600_000L;
            LootSearchService.tick(later);
            // 收走全部物品后再关箱：剩货快照为空，本局机会已经用掉
            for (int i = 0; i < firstMenu.container().getContainerSize(); i++) {
                firstMenu.container().setItem(i, ItemStack.EMPTY);
            }
            LootSearchService.pause(first);
            if (LootSearchService.beginLoot(second, pos, "shared", later)) {
                helper.fail("global=true 时第二个玩家也应被本局锁挡住");
                return;
            }
            LootSearchService.cancel(first);
            LootSearchService.cancel(second);
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    /**
     * 12 堆战利品铺进 54 格：旧实现从第 0 格顺序铺，全部会落在 0..11；
     * W22 改成 Fisher-Yates 洗牌后铺格，必须至少有一堆落在 12 号格之后。
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_spreads_drops_across_slots(GameTestHelper helper) {
        ServerPlayer player = makeTestPlayer(helper);
        Path base = tempBase("spread");
        try {
            LootConfig.load(writeConfig(base, SPREAD_CONFIG_JSON));
            player.setPos(0.5D, 1.5D, 0.5D);
            LootService.PreparedLoot prepared = LootService.prepareForContainer(player, "spread",
                    LootContainerMenu.SLOTS);
            List<Integer> filled = new ArrayList<>();
            for (int i = 0; i < prepared.contents().size(); i++) {
                if (!prepared.contents().get(i).isEmpty()) {
                    filled.add(i);
                }
            }
            if (filled.size() != 12) {
                helper.fail("应铺 12 堆战利品，实际 " + filled.size() + " 堆：" + filled);
                return;
            }
            int maxSlot = filled.get(filled.size() - 1);
            if (maxSlot < 12) {
                helper.fail("战利品应随机分布（不应全部挤在前 12 格），实际占位 " + filled);
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 11c. 搜完的容器仍可打开，看到「自己没拿走的东西」（W22 / 用户 m06308）
    // ------------------------------------------------------------------

    /**
     * 打开 → 揭完 → 拿走一件 → 关箱子 → 重开。
     *
     * <p>旧实现在 {@code SEARCHED} 非空时直接 {@code return false}，玩家重开只看到空箱子；
     * W22 改成摆回「关箱时剩下的真实物品」：拿走的不会长回来，没拿走的还在原位，
     * 且<b>不重新掷表</b>（不出现任何占位格）。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void searched_container_reopens_with_leftovers(GameTestHelper helper) {
        ServerPlayer player = makeTestPlayer(helper);
        Path base = tempBase("leftovers");
        try {
            LootConfig.load(writeConfig(base, TEST_CONFIG_JSON));
            player.setPos(0.5D, 1.5D, 0.5D);
            BlockPos pos = helper.absolutePos(CHEST_POS);
            long now = System.currentTimeMillis();
            LootContainerMenu first = new LootContainerMenu(2, player.getInventory(),
                    new SimpleContainer(LootContainerMenu.SLOTS), pos, "search");
            player.containerMenu = first;
            if (!LootSearchService.beginLoot(player, pos, "search", now)) {
                helper.fail("beginLoot 应成功");
                return;
            }
            LootSearchService.tick(now + 2000L);
            int lootSlot = -1;
            for (int i = 0; i < LootContainerMenu.SLOTS; i++) {
                ItemStack stack = first.container().getItem(i);
                if (!stack.isEmpty() && !LootContainerMenu.LootSlot.isPlaceholder(stack)) {
                    lootSlot = i;
                    break;
                }
            }
            if (lootSlot < 0) {
                helper.fail("揭开后应有一格真物品");
                return;
            }
            // 模拟玩家把那件拿走
            first.container().setItem(lootSlot, ItemStack.EMPTY);
            // 关箱子 → 暂停 + 快照（对应插件 pauseAnimation）
            first.removed(player);
            // 重开：新菜单、新空容器（POSITION_IDS 保证同一方块复用同一容器 UUID）
            LootContainerMenu second = new LootContainerMenu(2, player.getInventory(),
                    new SimpleContainer(LootContainerMenu.SLOTS), pos, "search");
            player.containerMenu = second;
            if (!LootSearchService.beginLoot(player, pos, "search", now + 1000L)) {
                helper.fail("搜完的容器应该仍然可以打开（旧实现在 SEARCHED 非空时返回 false）");
                return;
            }
            if (!second.container().getItem(lootSlot).isEmpty()) {
                helper.fail("玩家已经拿走的物品不应在重开时凭空长回来，实际 "
                        + second.container().getItem(lootSlot));
                return;
            }
            int placeholders = 0;
            for (int i = 0; i < LootContainerMenu.SLOTS; i++) {
                if (LootContainerMenu.LootSlot.isPlaceholder(second.container().getItem(i))) {
                    placeholders++;
                }
            }
            if (placeholders != 0) {
                helper.fail("重开搜过的容器不应重新开始搜刮，实际占位格 " + placeholders);
                return;
            }
            UUID containerId = LootSearchService.containerIdOf(player, pos);
            if (containerId == null || !LootSearchService.isSearched(containerId, player.getUUID(), lootSlot)) {
                helper.fail("重开后「已搜过哪些格」的记录必须保留");
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 11d. 类时长没配也不能「秒搜」；兜底时长恒 > 0（W22 / 用户 m06309）
    // ------------------------------------------------------------------

    /**
     * 只读断言（不调 setter，避免写盘污染真实 {@code grid_classes.json}）。
     *
     * <p>用户原话「类时长可以不配置，不能因为没有配置就秒搜」——没配类的物品、没配时长的类，
     * 都必须回落到 {@code searchDefaultSeconds()}（且该兜底值本身 &gt; 0）。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void class_search_seconds_fall_back_to_default(GameTestHelper helper) {
        double fallback = com.deltanexus.system.grid.GridClassConfig.searchDefaultSeconds();
        if (fallback < com.deltanexus.system.grid.GridClassConfig.MIN_SEARCH_SECONDS) {
            helper.fail("兜底单格时长必须 > 0，实际 " + fallback);
            return;
        }
        ItemStack unclassed = new ItemStack(Items.CARROT);
        double seconds = com.deltanexus.system.grid.GridClassConfig.searchSecondsOf(unclassed);
        if (seconds < com.deltanexus.system.grid.GridClassConfig.MIN_SEARCH_SECONDS) {
            helper.fail("没配类的物品必须回落到兜底时长，不能秒搜，实际 " + seconds);
            return;
        }
        double missing = com.deltanexus.system.grid.GridClassConfig
                .searchSecondsOfClass("no_such_class_w22");
        if (missing < com.deltanexus.system.grid.GridClassConfig.MIN_SEARCH_SECONDS) {
            helper.fail("没配时长的类必须回落兜底，不能秒搜，实际 " + missing);
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 12. /dn loot openmode 与 reset 在指令树里可见且有补全（m01413 第 4 条）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_command_exposes_openmode_and_reset(GameTestHelper helper) {
        Path base = tempBase("cmd");
        try {
            LootConfig.load(writeConfig(base, FIELDS_CONFIG_JSON));
            var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
            var source = helper.getLevel().getServer().createCommandSourceStack();
            // openmode 三种模式必须能补全出来（用户抱怨「tab 补全没有它」）
            var openParse = dispatcher.parse("dn loot openmode ", source);
            var openSuggestions = dispatcher.getCompletionSuggestions(openParse).join();
            boolean direct = false;
            boolean lock = false;
            boolean decrypt = false;
            for (var suggestion : openSuggestions.getList()) {
                String text = suggestion.getText();
                direct |= "direct".equals(text);
                lock |= "lock".equals(text);
                decrypt |= "decrypt".equals(text);
            }
            if (!direct || !lock || !decrypt) {
                helper.fail("openmode 应补全 direct / lock / decrypt，实际 "
                        + openSuggestions.getList());
                return;
            }
            // reset 子树必须存在（冷却中也能让管理员立刻恢复容器）
            var dn = dispatcher.getRoot().getChild("dn");
            if (dn == null) {
                helper.fail("dn 根节点应存在");
                return;
            }
            var loot = dn.getChild("loot");
            if (loot == null || loot.getChild("reset") == null) {
                helper.fail("/dn loot reset 子树应存在");
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 13. 游戏内配置页的数据通道（m01413 第 2 条）：改表级字段 + 拉清单
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_config_screen_updates_table_fields(GameTestHelper helper) {
        Path base = tempBase("cfgwrite");
        try {
            Path file = writeConfig(base, FIELDS_CONFIG_JSON);
            LootConfig.load(file);
            ServerPlayer player = makeTestPlayer(helper);
            // 改 search：标题换掉、冷却改 30 秒、刷新方式 time、开全服共享
            if (!com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket.apply(
                    player, "search", "前线补给箱", 30L, "time", true)) {
                helper.fail("改表级字段应成功");
                return;
            }
            var search = LootConfig.table("search");
            if (search == null || !"前线补给箱".equals(search.displayName())
                    || search.resetSeconds() != 30L || !search.global()
                    || search.resetMode() != LootTable.ResetMode.TIME) {
                helper.fail("内存里 search 的四字段应已更新，实际 " + search);
                return;
            }
            // 写盘必须真的落到文件：重新从磁盘读一遍
            LootConfig.load(file);
            var reloaded = LootConfig.table("search");
            if (reloaded == null || !"前线补给箱".equals(reloaded.displayName())
                    || reloaded.resetSeconds() != 30L || !reloaded.global()
                    || reloaded.resetMode() != LootTable.ResetMode.TIME) {
                helper.fail("重新读盘后四字段应保持，实际 " + reloaded);
                return;
            }
            // 另一张表不受影响（改的是单表，不是整份配置）
            var plain = LootConfig.table("plain");
            if (plain == null || plain.hasDisplayName() || plain.resets() || plain.global()) {
                helper.fail("改 search 不应动到 plain，实际 " + plain);
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_config_screen_rejects_bad_input(GameTestHelper helper) {
        Path base = tempBase("cfgdeny");
        try {
            LootConfig.load(writeConfig(base, FIELDS_CONFIG_JSON));
            ServerPlayer player = makeTestPlayer(helper);
            // 不存在的表 id
            if (com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket.apply(
                    player, "nope", "x", 0L, "never", false)) {
                helper.fail("不存在的表 id 应被拒");
                return;
            }
            // 空 id
            if (com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket.apply(
                    player, "", "x", 0L, "never", false)) {
                helper.fail("空表 id 应被拒");
                return;
            }
            // 冷却越界：上限之上
            if (com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket.apply(
                    player, "search", "x", LootTable.MAX_RESET_SECONDS + 1L, "time", false)) {
                helper.fail("超过上限的 reset_seconds 应被拒");
                return;
            }
            // 冷却越界：负数
            if (com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket.apply(
                    player, "search", "x", -1L, "time", false)) {
                helper.fail("负的 reset_seconds 应被拒");
                return;
            }
            // 未知刷新方式
            if (com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket.apply(
                    player, "search", "x", 600L, "bogus", false)) {
                helper.fail("未知的 reset_mode 应被拒");
                return;
            }
            // 全部被拒之后，原配置不应被改动
            var search = LootConfig.table("search");
            if (search == null || !"示例补给箱".equals(search.displayName()) || search.resetSeconds() != 600L
                    || search.resetMode() != LootTable.ResetMode.TIME) {
                helper.fail("被拒的请求不应改动配置，实际 " + search);
                return;
            }
            // match 模式：给的秒数被归一成 0，且不再进时间冷却
            if (!com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket.apply(
                    player, "search", "示例补给箱", 600L, "match", false)) {
                helper.fail("改成 match 模式应成功");
                return;
            }
            var matched = LootConfig.table("search");
            if (matched == null || matched.resetMode() != LootTable.ResetMode.MATCH
                    || matched.resetSeconds() != 0L || matched.resets() || !matched.matchOnce()) {
                helper.fail("match 模式应归一成 0 秒 / 不冷却 / 每局一次，实际 " + matched);
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_config_request_lists_tables(GameTestHelper helper) {
        Path base = tempBase("cfglist");
        try {
            LootConfig.load(writeConfig(base, FIELDS_CONFIG_JSON));
            var rows = com.deltanexus.system.network.packet.C2SLootConfigRequestPacket.rows();
            // 字典序：plain 在 search 之前（tableIds 已排序）
            if (rows.size() != 2) {
                helper.fail("应下发 2 张表，实际 " + rows.size());
                return;
            }
            if (!"plain".equals(rows.get(0).tableId()) || !"search".equals(rows.get(1).tableId())) {
                helper.fail("表清单应按 id 字典序，实际 " + rows);
                return;
            }
            var searchRow = rows.get(1);
            if (!"示例补给箱".equals(searchRow.displayName())
                    || searchRow.resetSeconds() != 600L
                    || !"time".equals(searchRow.resetMode())
                    || searchRow.global()
                    || searchRow.entryCount() != 1) {
                helper.fail("search 行应带标题/600 秒/time/非全服/1 条目，实际 " + searchRow);
                return;
            }
            var plainRow = rows.get(0);
            if (!plainRow.displayName().isEmpty() || plainRow.resetSeconds() != 0L
                    || !"never".equals(plainRow.resetMode())
                    || plainRow.global() || plainRow.entryCount() != 1) {
                helper.fail("plain 行应是空标题/0 秒/never/非全服/1 条目，实际 " + plainRow);
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 16. 表级字段的指令侧入口（m03289：指令也能配表）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_command_sets_table_fields(GameTestHelper helper) {
        Path base = tempBase("cmdfields");
        try {
            Path file = writeConfig(base, FIELDS_CONFIG_JSON);
            LootConfig.load(file);
            var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
            var source = helper.getLevel().getServer().createCommandSourceStack();
            var dn = dispatcher.getRoot().getChild("dn");
            var loot = dn == null ? null : dn.getChild("loot");
            var table = loot == null ? null : loot.getChild("table");
            if (table == null) {
                helper.fail("/dn loot table 子树应存在");
                return;
            }
            for (String child : new String[]{"name", "clear-name", "reset-seconds", "reset-mode", "global"}) {
                if (table.getChild(child) == null) {
                    helper.fail("/dn loot table " + child + " 应存在");
                    return;
                }
            }
            // 表 id 必须能补全（否则管理员只能手打 id）
            var bindParse = dispatcher.parse("dn loot table name ", source);
            var suggestions = dispatcher.getCompletionSuggestions(bindParse).join();
            boolean search = false;
            for (var suggestion : suggestions.getList()) {
                search |= "search".equals(suggestion.getText());
            }
            if (!search) {
                helper.fail("/dn loot table name 应补全表 id，实际 " + suggestions.getList());
                return;
            }
            // 真跑四条指令：标题 → 冷却 → 全服共享 → 清标题
            if (runCommand(dispatcher, "dn loot table name search 前线补给箱", source) != 1) {
                helper.fail("/dn loot table name 应成功");
                return;
            }
            if (!"前线补给箱".equals(LootConfig.table("search").displayName())) {
                helper.fail("指令应改掉标题，实际 " + LootConfig.table("search"));
                return;
            }
            if (runCommand(dispatcher, "dn loot table reset-seconds search 30", source) != 1) {
                helper.fail("/dn loot table reset-seconds 应成功");
                return;
            }
            if (LootConfig.table("search").resetSeconds() != 30L) {
                helper.fail("指令应改掉冷却秒数，实际 " + LootConfig.table("search"));
                return;
            }
            if (LootConfig.table("search").resetMode() != LootTable.ResetMode.TIME) {
                helper.fail("reset-seconds 正数应切到 time 模式，实际 " + LootConfig.table("search"));
                return;
            }
            // reset-mode 三档：match 归一成 0 秒；再 reset-seconds 30 回到 time
            if (runCommand(dispatcher, "dn loot table reset-mode search match", source) != 1) {
                helper.fail("/dn loot table reset-mode search match 应成功");
                return;
            }
            if (LootConfig.table("search").resetMode() != LootTable.ResetMode.MATCH
                    || LootConfig.table("search").resetSeconds() != 0L) {
                helper.fail("reset-mode match 应切到每局一次且秒数归零，实际 " + LootConfig.table("search"));
                return;
            }
            if (runCommand(dispatcher, "dn loot table reset-mode search bogus", source) != 0) {
                helper.fail("未知刷新方式应返回 0");
                return;
            }
            if (LootConfig.table("search").resetMode() != LootTable.ResetMode.MATCH) {
                helper.fail("未知刷新方式不应改配置，实际 " + LootConfig.table("search"));
                return;
            }
            if (runCommand(dispatcher, "dn loot table reset-seconds search 30", source) != 1) {
                helper.fail("/dn loot table reset-seconds 应成功");
                return;
            }
            if (LootConfig.table("search").resetMode() != LootTable.ResetMode.TIME
                    || LootConfig.table("search").resetSeconds() != 30L) {
                helper.fail("reset-seconds 正数应切回 time，实际 " + LootConfig.table("search"));
                return;
            }
            // plain 之前是 never：切到 time 时秒数应给默认 600
            if (runCommand(dispatcher, "dn loot table reset-mode plain time", source) != 1) {
                helper.fail("/dn loot table reset-mode plain time 应成功");
                return;
            }
            if (LootConfig.table("plain").resetMode() != LootTable.ResetMode.TIME
                    || LootConfig.table("plain").resetSeconds() != 600L) {
                helper.fail("never→time 应默认 600 秒，实际 " + LootConfig.table("plain"));
                return;
            }
            if (runCommand(dispatcher, "dn loot table reset-mode plain never", source) != 1) {
                helper.fail("/dn loot table reset-mode plain never 应成功");
                return;
            }
            if (LootConfig.table("plain").resetMode() != LootTable.ResetMode.NEVER
                    || LootConfig.table("plain").resetSeconds() != 0L) {
                helper.fail("time/never 切换后秒数应归零，实际 " + LootConfig.table("plain"));
                return;
            }
            if (runCommand(dispatcher, "dn loot table global search true", source) != 1) {
                helper.fail("/dn loot table global 应成功");
                return;
            }
            if (!LootConfig.table("search").global()) {
                helper.fail("指令应打开全服共享，实际 " + LootConfig.table("search"));
                return;
            }
            if (runCommand(dispatcher, "dn loot table clear-name search", source) != 1) {
                helper.fail("/dn loot table clear-name 应成功");
                return;
            }
            if (LootConfig.table("search").hasDisplayName()) {
                helper.fail("clear-name 应清掉标题，实际 " + LootConfig.table("search"));
                return;
            }
            // 写盘必须真的落盘：重读一遍，且只改了 search 一张表
            LootConfig.load(file);
            var reloaded = LootConfig.table("search");
            if (reloaded == null || reloaded.hasDisplayName() || reloaded.resetSeconds() != 30L
                    || !reloaded.global() || reloaded.resetMode() != LootTable.ResetMode.TIME) {
                helper.fail("重读后 search 应是「无标题 / 30 秒 / time / 全服共享」，实际 " + reloaded);
                return;
            }
            var plain = LootConfig.table("plain");
            if (plain == null || plain.hasDisplayName() || plain.resets() || plain.global()) {
                helper.fail("改 search 不应动到 plain，实际 " + plain);
                return;
            }
            // 不存在的表 id：四条指令都必须失败且不改配置
            if (runCommand(dispatcher, "dn loot table name nope x", source) != 0) {
                helper.fail("不存在的表 id 应返回 0");
                return;
            }
            if (runCommand(dispatcher, "dn loot table reset-mode nope match", source) != 0) {
                helper.fail("reset-mode 不存在的表 id 应返回 0");
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 17. 条目树的就地编辑（m03567「编辑表项也加上」）
    // ------------------------------------------------------------------

    /**
     * {@link LootTreeEdit} 的路径语义：压平顺序、按路径替换/删除、往集合里加子项。
     *
     * <p>这是游戏内条目编辑的<b>全部</b>树变换实现（界面只收集输入），所以必须在这里钉死：
     * 路径是「从根往下的下标序列」，替换/删除靠逐层重建父集合，加子项要能落进任意深度的集合。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_tree_edit_rebuilds_nested_paths(GameTestHelper helper) {
        LootEntry inner = LootEntry.item("minecraft:iron_ingot", 1, 2, 50.0D);
        LootEntry sibling = LootEntry.command("say hi", 10.0D);
        LootCollection child = new LootCollection("child", 100.0D, 1, 1, false, List.of(inner, sibling));
        LootCollection root = new LootCollection("main", 100.0D, 1, 2, false, List.of(child));
        LootEntry loose = LootEntry.currency(5L, 20L, 100.0D);
        List<LootNode> roots = List.of(root, loose);

        // 压平：先序 = main(0) → child(0,0) → iron(0,0,0) → command(0,0,1) → currency(1)
        List<LootTreeEdit.FlatNode> flat = LootTreeEdit.flatten(roots);
        if (flat.size() != 5) {
            helper.fail("压平后应有 5 个节点，实际 " + flat.size());
            return;
        }
        if (flat.get(0).depth() != 0 || flat.get(1).depth() != 1 || flat.get(2).depth() != 2
                || flat.get(3).depth() != 2 || flat.get(4).depth() != 0) {
            helper.fail("层级应是 0/1/2/2/0，实际 " + flat.stream().map(LootTreeEdit.FlatNode::depth).toList());
            return;
        }
        if (!flat.get(2).path().equals(List.of(0, 0, 0)) || !flat.get(4).path().equals(List.of(1))) {
            helper.fail("路径应是 [0,0,0] 与 [1]，实际 " + flat.get(2).path() + " / " + flat.get(4).path());
            return;
        }
        if (!flat.get(0).isCollection() || flat.get(2).isCollection()) {
            helper.fail("集合/条目的 isCollection 判定错了");
            return;
        }

        // 替换深层叶子：父集合必须逐层重建，兄弟节点不受影响
        LootEntry replacement = LootEntry.item("minecraft:diamond", 1, 1, 100.0D);
        List<LootNode> replaced = LootTreeEdit.replace(roots, List.of(0, 0, 0), replacement);
        if (!(replaced.get(0) instanceof LootCollection mainAfter)
                || !(mainAfter.lootList().get(0) instanceof LootCollection childAfter)
                || !(childAfter.lootList().get(0) instanceof LootEntry leafAfter)) {
            helper.fail("替换后集合结构应保持不变");
            return;
        }
        if (!"minecraft:diamond".equals(leafAfter.itemId()) || childAfter.lootList().size() != 2) {
            helper.fail("替换后叶子应是 diamond 且兄弟仍在，实际 " + leafAfter);
            return;
        }
        if (mainAfter.lootList().size() != 1 || !(replaced.get(1) instanceof LootEntry)) {
            helper.fail("替换不应影响根层兄弟节点");
            return;
        }

        // 删除深层叶子
        List<LootNode> removed = LootTreeEdit.remove(roots, List.of(0, 0, 1));
        if (removed.get(0) instanceof LootCollection mainRemoved
                && mainRemoved.lootList().get(0) instanceof LootCollection childRemoved
                && childRemoved.lootList().size() != 1) {
            helper.fail("删掉一个子项后应只剩 1 个，实际 " + childRemoved.lootList().size());
            return;
        }

        // 无效路径一律原样返回（界面点错行不能把树搞坏）
        if (LootTreeEdit.replace(roots, List.of(9), replacement) != roots
                || LootTreeEdit.remove(roots, List.of()) != roots
                || LootTreeEdit.replace(roots, List.of(1, 0), replacement) != roots) {
            helper.fail("无效路径应原样返回同一列表");
            return;
        }

        // 加子项：进集合 / 加根层 / 目标不是集合则不动
        LootEntry added = LootEntry.item("minecraft:apple", 1, 1, 100.0D);
        List<LootNode> withChild = LootTreeEdit.addChild(roots, List.of(0, 0), added);
        if (withChild.get(0) instanceof LootCollection mainAdded
                && mainAdded.lootList().get(0) instanceof LootCollection childAdded
                && childAdded.lootList().size() != 3) {
            helper.fail("加进 child 集合后应有 3 个子项，实际 " + childAdded.lootList().size());
            return;
        }
        List<LootNode> atRoot = LootTreeEdit.addChild(roots, List.of(), added);
        if (atRoot.size() != 3 || !(atRoot.get(2) instanceof LootEntry)) {
            helper.fail("空父路径应加到根层，实际 " + atRoot.size());
            return;
        }
        if (LootTreeEdit.addChild(roots, List.of(1), added) != roots) {
            helper.fail("目标是条目（不是集合）时应原样返回");
            return;
        }

        // JSON 往返：toJson → parse 回来，结构必须一致
        var json = LootTreeEdit.toJson(roots);
        List<LootNode> parsed = LootTreeEdit.parse(json.toString());
        if (parsed.size() != 2 || !(parsed.get(0) instanceof LootCollection parsedMain)
                || parsedMain.lootList().size() != 1) {
            helper.fail("JSON 往返后结构应一致，实际 " + parsed.size());
            return;
        }
        // 空白与非法 JSON 都回落空列表（界面显示「还没有条目」而不是崩）
        if (!LootTreeEdit.parse("").isEmpty() || !LootTreeEdit.parse("{").isEmpty()
                || !LootTreeEdit.parse("{\"a\":1}").isEmpty()) {
            helper.fail("空白/非法 JSON/非数组 JSON 应回落空列表");
            return;
        }
        helper.succeed();
    }

    /**
     * 条目树整棵写回：{@code C2SSetLootTableLootListPacket#apply} 解析 → 落内存 → 落盘。
     *
     * <p>只改 search 一张表，plain 必须不受影响；非法 JSON / 不存在的表 / 空 id 一律拒绝且不改配置。</p>
     */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_config_screen_updates_loot_list(GameTestHelper helper) {
        Path base = tempBase("cfgtree");
        try {
            Path file = writeConfig(base, FIELDS_CONFIG_JSON);
            LootConfig.load(file);
            ServerPlayer player = makeTestPlayer(helper);
            // 一棵两层树：main 集合里放 2 个条目（一个是货币）
            String tree = """
                    [
                      { "type": "collection", "name": "main", "probability": 100.0,
                        "lower_number_of_loots": 1, "upper_number_of_loots": 2,
                        "roll_for_each": false,
                        "loot_list": [
                          { "type": "item", "probability": 50.0,
                            "item": { "id": "minecraft:diamond", "count_min": 1, "count_max": 2 } },
                          { "type": "currency", "probability": 100.0,
                            "amount_min": 10, "amount_max": 20 }
                        ] }
                    ]
                    """;
            if (!com.deltanexus.system.network.packet.C2SSetLootTableLootListPacket.apply(
                    player, "search", tree)) {
                helper.fail("写回条目树应成功");
                return;
            }
            var search = LootConfig.table("search");
            if (search == null || search.rootNodeCount() != 1 || search.collectionCount() != 1
                    || search.entryCount() != 2) {
                helper.fail("search 应是 1 顶层集合 / 2 叶子条目，实际 " + search);
                return;
            }
            // 表级字段必须原样保留（条目写回不能把标题/冷却冲掉）
            if (!"示例补给箱".equals(search.displayName()) || search.resetSeconds() != 600L) {
                helper.fail("条目写回不应改动表级字段，实际 " + search);
                return;
            }
            // 落盘校验：重读后结构不变
            LootConfig.load(file);
            var reloaded = LootConfig.table("search");
            if (reloaded == null || reloaded.rootNodeCount() != 1 || reloaded.entryCount() != 2) {
                helper.fail("重读后条目树应保持 1 顶层 / 2 叶子，实际 " + reloaded);
                return;
            }
            var plain = LootConfig.table("plain");
            if (plain == null || plain.entryCount() != 1) {
                helper.fail("改 search 不应动到 plain，实际 " + plain);
                return;
            }
            // 拒绝路径：非法 JSON / 空 id / 不存在的表
            if (com.deltanexus.system.network.packet.C2SSetLootTableLootListPacket.apply(
                    player, "search", "{")) {
                helper.fail("非法 JSON 应被拒");
                return;
            }
            if (com.deltanexus.system.network.packet.C2SSetLootTableLootListPacket.apply(
                    player, "", "[]")) {
                helper.fail("空表 id 应被拒");
                return;
            }
            if (com.deltanexus.system.network.packet.C2SSetLootTableLootListPacket.apply(
                    player, "nope", "[]")) {
                helper.fail("不存在的表 id 应被拒");
                return;
            }
            // 被拒之后树仍是刚才那份
            if (LootConfig.table("search").entryCount() != 2) {
                helper.fail("被拒的请求不应改动条目树，实际 " + LootConfig.table("search"));
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /**
     * 执行一条指令并吞掉 {@code CommandSyntaxException}（GameTest 方法体不声明 throws）。
     *
     * <p>语法错误 / 参数类型不匹配时返回 {@code -1}，让用例的断言自然失败并打印实际值。</p>
     */
    private static int runCommand(com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher,
                                  String command, net.minecraft.commands.CommandSourceStack source) {
        try {
            return dispatcher.execute(command, source);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    private static ServerPlayer makeTestPlayer(GameTestHelper helper) {        ServerLevel level = helper.getLevel();
        return new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), "test-loot-cap-player"));
    }

    private static void clearAll() {
        LootConfig.clearForTests();
        LootService.clearForTests();
        LootContainerEvents.clearForTests();
        LootSearchService.clearForTests();
    }

    private static Path tempBase(String name) {
        try {
            Path base = Path.of("build").resolve("tmp-b1-lootcap-" + name + "-" + System.nanoTime());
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

    /** 测试配置（v4）：一个 search 表，条目无所谓（本类不验证发放）。 */
    private static final String TEST_CONFIG_JSON = """
            {
              "version": 4,
              "tables": {
                "search": {
                  "loot_list": [
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:iron_ingot", "count_min": 1,
                                "count_max": 1 } }
                  ]
                }
              }
            }
            """;

    /** 测试配置（v4，reset_mode=match）：once 表每局一次。 */
    private static final String MATCH_CONFIG_JSON = """
            {
              "version": 4,
              "tables": {
                "once": {
                  "reset_mode": "match",
                  "loot_list": [
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:iron_ingot", "count_min": 1,
                                "count_max": 1 } }
                  ]
                }
              }
            }
            """;

    /** 测试配置（v4，reset_mode=match + global=true）：shared 表全服共享一次机会。 */
    private static final String MATCH_SHARED_CONFIG_JSON = """
            {
              "version": 4,
              "tables": {
                "shared": {
                  "reset_mode": "match",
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

    /** 测试配置（v4，W19 三字段）：search 配了标题 + 600 秒冷却；plain 什么都没配。 */
    private static final String FIELDS_CONFIG_JSON = """
            {
              "version": 4,
              "tables": {
                "search": {
                  "display_name": "示例补给箱",
                  "reset_seconds": 600,
                  "loot_list": [
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:iron_ingot", "count_min": 1,
                                "count_max": 1 } }
                  ]
                },
                "plain": {
                  "loot_list": [
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:stick", "count_min": 1,
                                "count_max": 1 } }
                  ]
                }
              }
            }
            """;

    /**
     * 测试配置（v4，W22 随机铺格用）：spread 表 12 条 100% 各 1 个的条目。
     *
     * <p>旧实现从第 0 格顺序铺 → 12 堆全落在 0..11；W22 洗牌后铺格 → 至少有一堆在 12 号格之后。
     * 每条 {@code count_min == count_max == 1}，所以 12 条 = 12 个独立堆，不会被合并。</p>
     */
    private static final String SPREAD_CONFIG_JSON = """
            {
              "version": 4,
              "tables": {
                "spread": {
                  "loot_list": [
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:iron_ingot", "count_min": 1, "count_max": 1 } },
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:gold_ingot", "count_min": 1, "count_max": 1 } },
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:copper_ingot", "count_min": 1, "count_max": 1 } },
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:coal", "count_min": 1, "count_max": 1 } },
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:redstone", "count_min": 1, "count_max": 1 } },
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:lapis_lazuli", "count_min": 1, "count_max": 1 } },
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:diamond", "count_min": 1, "count_max": 1 } },
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:emerald", "count_min": 1, "count_max": 1 } },
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:quartz", "count_min": 1, "count_max": 1 } },
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:string", "count_min": 1, "count_max": 1 } },
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:leather", "count_min": 1, "count_max": 1 } },
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:paper", "count_min": 1, "count_max": 1 } }
                  ]
                }
              }
            }
            """;

    // ------------------------------------------------------------------
    // 29期：战利品表 auto_bind 自动绑定
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 600)
    public void loot_table_auto_bind_by_block_id(GameTestHelper helper) {
        Path base = tempBase("autobind");
        try {
            Path file = writeConfig(base, AUTO_BIND_CONFIG_JSON);
            LootConfig.load(file);
            var search = LootConfig.table("search");
            if (search == null || search.autoBindBlocks().size() != 1
                    || !"minecraft:chest".equals(search.autoBindBlocks().get(0))) {
                helper.fail("search 应从 auto_bind 读出 minecraft:chest，实际 "
                        + (search == null ? "null" : search.autoBindBlocks()));
                return;
            }
            if (!"search".equals(LootConfig.autoBindTableFor(Blocks.CHEST.defaultBlockState()))) {
                helper.fail("箱子方块应命中 search 表");
                return;
            }
            if (!LootConfig.autoBindTableFor(Blocks.STONE.defaultBlockState()).isEmpty()) {
                helper.fail("石头不应命中任何表");
                return;
            }
            // 写盘往返：toJson → fromJson 保留 auto_bind
            LootConfig.load(file);
            var back = LootConfig.table("search");
            if (back == null || back.autoBindBlocks().size() != 1
                    || !"minecraft:chest".equals(back.autoBindBlocks().get(0))) {
                helper.fail("重新读盘后 search 的 auto_bind 应保留，实际 "
                        + (back == null ? "null" : back.autoBindBlocks()));
                return;
            }
            // 网络侧：改 plain 的 auto_bind，成功后清单里也带上
            ServerPlayer player = makeTestPlayer(helper);
            if (!com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket.apply(
                    player, "plain", "", 0L, "never", false, "minecraft:furnace, minecraft:chest")) {
                helper.fail("给 plain 设置 auto_bind 应成功");
                return;
            }
            var plain = LootConfig.table("plain");
            if (plain == null || plain.autoBindBlocks().size() != 2
                    || !"minecraft:furnace".equals(plain.autoBindBlocks().get(0))
                    || !"minecraft:chest".equals(plain.autoBindBlocks().get(1))) {
                helper.fail("plain 的 auto_bind 应为 furnace,chest，实际 "
                        + (plain == null ? "null" : plain.autoBindBlocks()));
                return;
            }
            if (!"plain".equals(LootConfig.autoBindTableFor(Blocks.FURNACE.defaultBlockState()))) {
                helper.fail("熔炉方块应命中 plain 表");
                return;
            }
            var rows = com.deltanexus.system.network.packet.C2SLootConfigRequestPacket.rows();
            var plainRow = rows.stream().filter(r -> "plain".equals(r.tableId())).findFirst().orElse(null);
            if (plainRow == null || !"minecraft:furnace, minecraft:chest".equals(plainRow.autoBind())) {
                helper.fail("下发清单的 plain.autoBind 应带自动绑定列表，实际 "
                        + (plainRow == null ? "null" : plainRow.autoBind()));
                return;
            }
            // 非法方块 id：整包拒绝，原 auto_bind 不变
            if (com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket.apply(
                    player, "plain", "", 0L, "never", false, "minecraft:furnace, not a block")) {
                helper.fail("含非法方块 id 的 auto_bind 应被拒");
                return;
            }
            var still = LootConfig.table("plain");
            if (still == null || still.autoBindBlocks().size() != 2) {
                helper.fail("被拒后 plain.auto_bind 应保持 2 项，实际 "
                        + (still == null ? "null" : still.autoBindBlocks()));
                return;
            }
            // 自动绑定只用于未绑定的方块；手动绑定后不覆盖
            helper.setBlock(CHEST_POS, Blocks.CHEST);
            BlockPos pos = helper.absolutePos(CHEST_POS);
            if (!LootBinding.bind(helper.getLevel(), pos, "search")) {
                helper.fail("箱子应可手动绑定");
                return;
            }
            if (!"search".equals(LootBinding.tableAt(helper.getLevel(), pos))) {
                helper.fail("手动绑定后应保持 search，实际 "
                        + LootBinding.tableAt(helper.getLevel(), pos));
                return;
            }
            helper.succeed();
        } finally {
            clearAll();
            deleteTree(base);
        }
    }

    /** 测试配置（v4，auto_bind）：search 表自动绑定 minecraft:chest。 */
    private static final String AUTO_BIND_CONFIG_JSON = """
            {
              "version": 4,
              "tables": {
                "search": {
                  "auto_bind": ["minecraft:chest"],
                  "loot_list": [
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:iron_ingot", "count_min": 1,
                                "count_max": 1 } }
                  ]
                },
                "plain": {
                  "loot_list": [
                    { "type": "item", "probability": 100.0,
                      "item": { "id": "minecraft:stick", "count_min": 1,
                                "count_max": 1 } }
                  ]
                }
              }
            }
            """;

    public static void register() {
        GameTestRegistry.register(LootBindingCapabilityTests.class);
    }
}
