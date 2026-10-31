package com.deltanexus.system.loot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.server.CurrencyManager;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * 战利品发放服务（0.6.0Beta W12：「只服务绑定方块」，v4）。
 *
 * <p>职责：把 {@link LootRoll.LootDrop} 落地为玩家实际收益——</p>
 * <ul>
 *   <li>{@code ITEM}：按 itemId 构造 {@link ItemStack}，套用 SNBT / 名称 / 描述 / 自动附魔，
 *       先塞背包，塞不下就掉落（绝不吞物品）；</li>
 *   <li>{@code COMMAND}：以玩家身份执行服务端指令，支持 {@code %player%} 占位符，单条失败只告警；</li>
 *   <li>{@code CURRENCY}：走 {@link CurrencyManager#pay} 加钱（模组统一货币）。</li>
 * </ul>
 *
 * <p><b>唯一入口</b>：{@link #revealForSearch(ServerPlayer, String)} —— 绑定方块右键打开
 * 54 格战利品容器后，玩家按住左键逐格搜刮，每揭示一格就滚一次绑定表并结算。</p>
 *
 * <p><b>W12 起触发点全部失效</b>：容器打开 / 方块破坏 / 实体击杀 / 撤离结算四个旧入口
 * 保留签名但变成 no-op（{@code @Deprecated}），它们只等 Lead 删除调用点
 * （{@code CapabilityAttacher}、{@code ExtractSettlement}、{@code InventoryGridHandler}、
 * {@code PuzzleSessionService}）。打掉普通方块不再产生任何战利品。</p>
 *
 * <p>日志仍写 {@code logs/deltanexus/loot-<date>.log}；全部方法在主线程调用。</p>
 */
public final class LootService {

    /** 战利品日志目录（相对游戏目录，约定 {@code logs/deltanexus/loot-<date>.log}）。 */
    public static final String LOG_DIR = "logs/deltanexus";

    /** 单个条目展开的最大物品堆数（防御异常 count，避免一次发几万格）。 */
    private static final int MAX_STACKS_PER_DROP = 64;

    /** 单次结算的物品堆上限（防御恶意表）。 */
    private static final int MAX_STACKS_PER_GRANT = 256;

    /** 自动生成名称用的随机形容词（仅在 generate_name 且无自定义名称时使用）。 */
    private static final String[] GENERATED_NAME_ADJECTIVES = {
            "破旧的", "闪光的", "神秘的", "古老的", "精致的", "粗糙的", "黯淡的", "华丽的"
    };

    private LootService() {
    }

    // ------------------------------------------------------------------ 唯一入口：逐格搜刮

    /**
     * 搜刮一格：滚一次绑定表并结算（物品进背包 / 指令执行 / 货币入账）。
     *
     * <p>由 {@link LootSearchService#reveal} 在客户端「长按左键 0.1 秒」判定通过后调用，
     * 一格的物品总量由表本身决定；同一方块同一格只会结算一次
     * （{@link LootSearchService#isSearched} 负责去重）。</p>
     *
     * @param player  玩家（null / 功能关闭 → 空列表）
     * @param tableId 绑定表 id（空 / 表不存在 → 空列表）
     * @return 本次实际发放的物品堆（COMMAND / CURRENCY 不出现在返回值里）
     */
    public static List<ItemStack> revealForSearch(ServerPlayer player, String tableId) {
        if (player == null || !lootEnabled(player)) {
            return Collections.emptyList();
        }
        LootTable table = LootConfig.table(tableId);
        if (table == null || table.isEmpty()) {
            return Collections.emptyList();
        }
        List<LootRoll.LootDrop> drops = LootRoll.roll(table, player.getRandom());
        return settle(player, drops, "search:" + table.id());
    }

    // ------------------------------------------------------------------ 旧触发入口（已失效）

    /**
     * 容器打开触发 —— <b>W12 起失效</b>，永远不产生战利品。
     *
     * @param player  玩家
     * @param tableId 表 id（忽略）
     * @return 空列表
     * @deprecated 战利品只服务绑定方块，右键由 {@link LootContainerEvents} 打开本模组容器；
     *             调用点由 Lead 删除
     */
    @Deprecated(forRemoval = false)
    public static List<ItemStack> onContainerOpen(ServerPlayer player, String tableId) {
        return Collections.emptyList();
    }

    /**
     * 方块破坏触发 —— <b>W12 起失效</b>，打掉任何方块（含绑定方块）都不再产生战利品。
     *
     * @param player 玩家
     * @param pos    方块坐标（忽略）
     * @param state  方块状态（忽略）
     * @return 空列表
     * @deprecated 调用点（{@code CapabilityAttacher}）由 Lead 删除
     */
    @Deprecated(forRemoval = false)
    public static List<ItemStack> onBlockBreak(ServerPlayer player, BlockPos pos, BlockState state) {
        return Collections.emptyList();
    }

    /**
     * 实体击杀触发 —— <b>W12 起失效</b>。
     *
     * @param killer 击杀者
     * @param victim 被击杀实体
     * @return 空列表
     * @deprecated 调用点（{@code CapabilityAttacher}）由 Lead 删除
     */
    @Deprecated(forRemoval = false)
    public static List<ItemStack> onEntityKill(ServerPlayer killer, LivingEntity victim) {
        return Collections.emptyList();
    }

    /**
     * 战局成功撤离触发 —— <b>W12 起失效</b>。
     *
     * @param player 撤离玩家
     * @param raidId 战局 id
     * @return 空列表
     * @deprecated 调用点（{@code ExtractSettlement}）由 Lead 删除
     */
    @Deprecated(forRemoval = false)
    public static List<ItemStack> onMatchExtract(ServerPlayer player, String raidId) {
        return Collections.emptyList();
    }

    // ------------------------------------------------------------------ 结算

    /**
     * 结算一批抽取结果（物品进背包 / 指令 / 货币），并写日志。
     *
     * @param player      玩家
     * @param drops       抽取结果（null / 空 → 空列表）
     * @param sourceTable 来源说明（写日志用，可空）
     * @return 实际发放的物品堆
     */
    private static List<ItemStack> settle(ServerPlayer player, List<LootRoll.LootDrop> drops,
                                          String sourceTable) {
        if (player == null || drops == null || drops.isEmpty()) {
            return Collections.emptyList();
        }
        List<ItemStack> granted = new ArrayList<>();
        for (LootRoll.LootDrop drop : drops) {
            if (drop == null || drop.kind() == null) {
                continue;
            }
            switch (drop.kind()) {
                case ITEM -> grantItem(player, drop, granted);
                case COMMAND -> runCommand(player, drop.command());
                case CURRENCY -> payCurrency(player, drop.amount());
            }
        }
        if (!granted.isEmpty()) {
            writeLog(player, sourceTable == null ? "" : sourceTable, granted);
        }
        return granted;
    }

    /**
     * 把一条 item 掉落展开成若干 {@link ItemStack}（按最大堆叠拆，套用 SNBT / 名称 / 描述 / 附魔）。
     *
     * @param drop   item 掉落
     * @param random 随机源（自动附魔 / 生成名称用；可空）
     * @return 物品堆列表（非法物品返回空列表）
     */
    private static List<ItemStack> buildStacks(LootRoll.LootDrop drop, RandomSource random) {
        if (drop.itemId() == null || drop.itemId().isBlank()) {
            DeltaNexus.LOGGER.warn("[DN][战利品] 物品条目缺少 itemId，已跳过");
            return List.of();
        }
        ResourceLocation id = ResourceLocation.tryParse(drop.itemId().trim());
        Item item = id == null ? null : BuiltInRegistries.ITEM.get(id);
        if (item == null) {
            DeltaNexus.LOGGER.warn("[DN][战利品] 未知物品 {}，已跳过", drop.itemId());
            return List.of();
        }
        CompoundTag tag = parseNbt(drop.nbt());
        int remaining = Math.max(0, drop.count());
        int maxStack = Math.max(1, item.getMaxStackSize());
        List<ItemStack> stacks = new ArrayList<>();
        int count = 0;
        while (remaining > 0 && count < MAX_STACKS_PER_DROP) {
            int size = Math.min(remaining, maxStack);
            ItemStack stack = new ItemStack(item, size);
            if (tag != null) {
                stack.setTag(tag.copy());
            }
            applyItemExtras(stack, drop, random);
            stacks.add(stack);
            remaining -= size;
            count++;
        }
        return stacks;
    }

    /**
     * 套用条目附加属性：自定义名称、描述（Lore）、自动附魔、自动生成名称。
     *
     * <p>{@code tiered} 目前只做字段保留（战利品等级系统未接入），不影响本次发放。</p>
     */
    private static void applyItemExtras(ItemStack stack, LootRoll.LootDrop drop, RandomSource random) {
        String name = drop.name();
        if (name != null && !name.isBlank()) {
            stack.setHoverName(nameComponent(name.trim()));
        } else if (drop.generateName()) {
            String adjective = GENERATED_NAME_ADJECTIVES[
                    Math.floorMod(stack.getDescriptionId().hashCode(), GENERATED_NAME_ADJECTIVES.length)];
            stack.setHoverName(Component.literal(adjective)
                    .append(Component.translatable(stack.getDescriptionId())));
        }
        List<String> lore = drop.lore();
        if (lore != null && !lore.isEmpty()) {
            ListTag loreTag = new ListTag();
            for (String line : lore) {
                if (line == null || line.isBlank()) {
                    continue;
                }
                CompoundTag lineTag = new CompoundTag();
                lineTag.putString("text", line);
                lineTag.putString("color", "gray");
                lineTag.putBoolean("italic", false);
                loreTag.add(lineTag);
            }
            if (!loreTag.isEmpty()) {
                stack.getOrCreateTagElement("display").put("Lore", loreTag);
            }
        }
        if (drop.autoEnchant()) {
            RandomSource source = random == null ? RandomSource.create() : random;
            try {
                EnchantmentHelper.enchantItem(source, stack, 30, false);
            } catch (RuntimeException e) {
                DeltaNexus.LOGGER.warn("[DN][战利品] 自动附魔失败（{}）：{}",
                        stack.getDescriptionId(), e.toString());
            }
        }
    }

    /** 名称字段：像翻译键（含点且无空白）用 translatable，否则按字面文本。 */
    private static Component nameComponent(String name) {
        boolean translatableKey = name.indexOf('.') > 0 && name.indexOf(' ') < 0;
        return translatableKey ? Component.translatable(name) : Component.literal(name);
    }

    /** SNBT → CompoundTag；非法 / 空返回 null（只告警）。 */
    private static CompoundTag parseNbt(String snbt) {
        if (snbt == null || snbt.isBlank() || !snbt.trim().startsWith("{")) {
            return null;
        }
        try {
            return TagParser.parseTag(snbt.trim());
        } catch (Exception e) {
            DeltaNexus.LOGGER.warn("[DN][战利品] 物品 NBT 解析失败（{}）：{}", snbt, e.getMessage());
            return null;
        }
    }

    /** ITEM：构造物品堆并塞背包（塞不下掉落）。 */
    private static void grantItem(ServerPlayer player, LootRoll.LootDrop drop,
                                  List<ItemStack> granted) {
        for (ItemStack stack : buildStacks(drop, player.getRandom())) {
            if (granted.size() >= MAX_STACKS_PER_GRANT) {
                DeltaNexus.LOGGER.warn("[DN][战利品] 单次发放物品堆超过 {}，已截断",
                        MAX_STACKS_PER_GRANT);
                return;
            }
            giveOrDrop(player, stack);
            granted.add(stack);
        }
    }

    /** 命令：以玩家身份执行，支持 {@code %player%} 占位符。 */
    private static void runCommand(ServerPlayer player, String commandTemplate) {
        if (commandTemplate == null || commandTemplate.isBlank() || player.server == null) {
            return;
        }
        String command = commandTemplate.replace("%player%", player.getGameProfile().getName());
        try {
            player.server.getCommands().performPrefixedCommand(player.createCommandSourceStack(),
                    command);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN][战利品] 指令执行失败（{}）：{}", command, e.getMessage());
        }
    }

    /** 货币：走模组统一货币入账，失败只告警。 */
    private static void payCurrency(ServerPlayer player, long amount) {
        if (amount <= 0) {
            return;
        }
        try {
            if (!CurrencyManager.pay(player, amount)) {
                DeltaNexus.LOGGER.warn("[DN][战利品] 货币入账失败（{}），玩家 {}",
                        amount, player.getGameProfile().getName());
            }
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN][战利品] 货币入账异常（{}）：{}", amount, e.getMessage());
        }
    }

    /** 先塞背包，塞不下掉落在脚下（绝不吞物品）。 */
    private static void giveOrDrop(ServerPlayer player, ItemStack stack) {
        ItemStack copy = stack.copy();
        if (!player.getInventory().add(copy)) {
            player.drop(copy, false);
        }
    }

    /**
     * 战利品功能是否在该玩家所在世界开启（{@code world_rules.json} 的 {@code loot} 开关）。
     *
     * @param player 玩家（null → false）
     * @return 是否启用
     */
    public static boolean lootEnabled(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        try {
            return com.deltanexus.system.match.worldrule.WorldRuleService.enabled(player.serverLevel(),
                    com.deltanexus.system.match.worldrule.WorldFeature.LOOT);
        } catch (RuntimeException e) {
            return true;
        }
    }

    // ------------------------------------------------------------------ 日志

    /**
     * 写一行战利品日志到 {@code logs/deltanexus/loot-<date>.log}（失败只告警）。
     *
     * @param player 玩家
     * @param source 来源（表 id / 触发说明，可空）
     * @param stacks 本次发放的物品堆
     */
    public static void writeLog(ServerPlayer player, String source, List<ItemStack> stacks) {
        if (player == null) {
            return;
        }
        StringBuilder builder = new StringBuilder();
        builder.append("player=").append(player.getGameProfile().getName())
                .append(" source=").append(source == null ? "" : source)
                .append(" items=[");
        if (stacks != null) {
            boolean first = true;
            for (ItemStack stack : stacks) {
                if (stack == null || stack.isEmpty()) {
                    continue;
                }
                if (!first) {
                    builder.append(',');
                }
                first = false;
                builder.append(BuiltInRegistries.ITEM.getKey(stack.getItem()))
                        .append('x').append(stack.getCount());
            }
        }
        builder.append(']');
        appendLogLine(player.getUUID(), builder.toString());
    }

    /**
     * 写一行战利品日志（按抽取结果原文记录，含 COMMAND / CURRENCY 条目）。
     *
     * @param player 玩家
     * @param source 来源（表 id / 触发说明，可空）
     * @param drops  抽取结果（可为 null）
     */
    public static void log(ServerPlayer player, String source, List<LootRoll.LootDrop> drops) {
        if (player == null) {
            return;
        }
        StringBuilder builder = new StringBuilder();
        builder.append("player=").append(player.getGameProfile().getName())
                .append(" source=").append(source == null ? "" : source)
                .append(" drops=[");
        if (drops != null) {
            boolean first = true;
            for (LootRoll.LootDrop drop : drops) {
                if (drop == null) {
                    continue;
                }
                if (!first) {
                    builder.append(',');
                }
                first = false;
                builder.append(drop.describe());
            }
        }
        builder.append(']');
        appendLogLine(player.getUUID(), builder.toString());
    }

    /**
     * 写一行战利品日志到同目录（供其它系统复用同一日志文件）。
     *
     * @param playerId 玩家 UUID
     * @param text     日志正文
     */
    public static void appendLogLine(UUID playerId, String text) {
        try {
            Path file = FMLPaths.GAMEDIR.get().resolve(LOG_DIR)
                    .resolve("loot-" + LocalDate.now() + ".log");
            Files.createDirectories(file.getParent());
            Files.writeString(file, "[" + LocalTime.now() + "] " + (playerId == null ? "" : playerId)
                            + ' ' + text + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            DeltaNexus.LOGGER.warn("[DN][战利品] 日志写入失败：{}", e.getMessage());
        }
    }

    /** @return 当日日志文件路径（测试用；不创建文件）。 */
    public static Path logFile() {
        return FMLPaths.GAMEDIR.get().resolve(LOG_DIR).resolve("loot-" + LocalDate.now() + ".log");
    }

    /**
     * 测试专用：清理服务端静态状态（待登记绑定等）。
     */
    public static void clearForTests() {
        LootContainerEvents.clearForTests();
        DeltaNexus.LOGGER.debug("[DN][战利品] 测试清理完成");
    }
}
