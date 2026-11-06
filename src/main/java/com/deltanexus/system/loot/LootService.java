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
 * <p><b>唯一入口</b>：{@link #prepareForContainer(ServerPlayer, String, int)} —— 绑定方块右键
 * 打开 54 格战利品容器时整表掷一次，结果切成「每格一份」交给
 * {@code LootSearchService} 逐格揭开（W21 起，用户 m05417「要和插件的效果一样」）。</p>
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

    // ------------------------------------------------------------------ 唯一入口：开箱掷一次

    /**
     * 开箱掷一次表，把结果切成「每格一份」的物品清单（W21：PhatLoots 式手感）。
     *
     * <p>用户 m05417「搜刮我不是要这种，要和插件的效果一样」——插件是<b>开箱时整表掷一次</b>、
     * 结果留在容器槽里慢慢揭开；旧实现是「每格现掷一次、搜到即入包」，两套语义完全不同。
     * 本方法负责前半段：掷一次 → 展开成 {@link ItemStack} 堆 → 按槽位顺序铺进清单。</p>
     *
     * <p><b>货币与指令仍即时结算</b>：它们没有物品形态，留在槽里既看不见也拿不走。</p>
     *
     * @param player    玩家（null / 功能关闭 → 空清单）
     * @param tableId   绑定表 id（空 / 表不存在 → 空清单）
     * @param slotCount 容器槽位数（超出部分截断）
     * @return 每格一份的物品清单（长度 = slotCount；空格为 {@link ItemStack#EMPTY}）
     */
    public static PreparedLoot prepareForContainer(ServerPlayer player, String tableId,
                                                   int slotCount) {
        int slots = Math.max(0, slotCount);
        if (player == null || slots <= 0 || !lootEnabled(player)) {
            return new PreparedLoot(tableId, emptyContents(slots), List.of());
        }
        LootTable table = LootConfig.table(tableId);
        if (table == null || table.isEmpty()) {
            return new PreparedLoot(tableId, emptyContents(slots), List.of());
        }
        List<LootRoll.LootDrop> drops = LootRoll.roll(table, player.getRandom());
        return prepare(player, drops, tableId, slots);
    }

    /**
     * 把一批抽取结果铺成「每格一份」的物品清单，并即时结算货币 / 指令。
     *
     * @param player    玩家
     * @param drops     抽取结果（null / 空 → 全空清单）
     * @param tableId   来源表 id（写日志 / 诊断用，可空）
     * @param slotCount 容器槽位数
     * @return 每格一份的物品清单 + 原始掉落
     */
    public static PreparedLoot prepare(ServerPlayer player, List<LootRoll.LootDrop> drops,
                                       String tableId, int slotCount) {
        int slots = Math.max(0, slotCount);
        List<ItemStack> contents = emptyContents(slots);
        if (player == null || drops == null || drops.isEmpty() || slots <= 0) {
            return new PreparedLoot(tableId, contents, List.of());
        }
        List<ItemStack> stacks = new ArrayList<>();
        List<LootRoll.LootDrop> kept = new ArrayList<>();
        for (LootRoll.LootDrop drop : drops) {
            if (drop == null || drop.kind() == null) {
                continue;
            }
            switch (drop.kind()) {
                case ITEM -> {
                    for (ItemStack stack : buildStacks(drop, player.getRandom())) {
                        if (stacks.size() >= MAX_STACKS_PER_GRANT) {
                            DeltaNexus.LOGGER.warn("[DN][战利品] 单次发放物品堆超过 {}，已截断",
                                    MAX_STACKS_PER_GRANT);
                            break;
                        }
                        stacks.add(stack);
                    }
                    kept.add(drop);
                }
                // 货币与指令没有物品形态，留在槽里既看不见也拿不走 → 开箱即时结算
                case COMMAND -> runCommand(player, drop.command());
                case CURRENCY -> payCurrency(player, drop.amount());
            }
        }
        // W22（用户 m06308）：位置随机分布，不要从第 0 格开始排在一起。
        // 先把 0..slots-1 洗牌，再按洗好的顺序逐堆落位（Fisher-Yates，用玩家的随机源保证可复现）。
        int[] order = shuffledSlots(slots, player.getRandom());
        for (int i = 0; i < stacks.size() && i < slots; i++) {
            contents.set(order[i], stacks.get(i));
        }
        if (stacks.size() > slots) {
            DeltaNexus.LOGGER.warn("[DN][战利品] 表 {} 掉落 {} 堆超过容器 {} 格，尾部 {} 堆已丢弃",
                    tableId, stacks.size(), slots, stacks.size() - slots);
        }
        if (!stacks.isEmpty()) {
            writeLog(player, tableId == null ? "" : tableId, stacks);
        }
        return new PreparedLoot(tableId, contents, List.copyOf(kept));
    }

    /**
     * 把 {@code 0..count-1} 洗成一个随机顺序（Fisher-Yates）。
     *
     * <p>W22 用户 m06308「物品的位置要随机分布，不要排在一起」：旧实现从第 0 格顺序铺，
     * 一个只掉 3 件的箱子永远是左上角三格，一眼就能看出「有没有东西、有几件」。</p>
     *
     * @param count  槽位数
     * @param random 随机源（null → 用新建的 {@link net.minecraft.util.RandomSource}）
     * @return 长度为 count 的下标排列
     */
    private static int[] shuffledSlots(int count, net.minecraft.util.RandomSource random) {
        int[] order = new int[Math.max(0, count)];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        net.minecraft.util.RandomSource source =
                random == null ? net.minecraft.util.RandomSource.create() : random;
        for (int i = order.length - 1; i > 0; i--) {
            int j = source.nextInt(i + 1);
            int tmp = order[i];
            order[i] = order[j];
            order[j] = tmp;
        }
        return order;
    }

    private static List<ItemStack> emptyContents(int slots) {
        List<ItemStack> out = new ArrayList<>(slots);
        for (int i = 0; i < slots; i++) {
            out.add(ItemStack.EMPTY);
        }
        return out;
    }

    /**
     * 一次开箱的掷表结果（每格一份，物品留在容器里等玩家揭开）。
     *
     * @param tableId  来源表 id（可 null）
     * @param contents 每格一份的物品清单（长度 = 容器槽位数；空格为 {@link ItemStack#EMPTY}）
     * @param drops    原始掉落（诊断 / 日志用；只含 ITEM 类）
     */
    public record PreparedLoot(String tableId, List<ItemStack> contents,
                               List<LootRoll.LootDrop> drops) {

        public PreparedLoot {
            contents = contents == null ? List.of() : List.copyOf(contents);
            drops = drops == null ? List.of() : List.copyOf(drops);
        }

        /** @return 有战利品的格数（不含空格） */
        public int lootSlots() {
            int count = 0;
            for (ItemStack stack : contents) {
                if (stack != null && !stack.isEmpty()) {
                    count++;
                }
            }
            return count;
        }

        /** @return 是否什么都没抽到 */
        public boolean isEmpty() {
            return lootSlots() <= 0;
        }
    }

    // ------------------------------------------------------------------ 旧入口：逐格搜刮

    /**
     * 搜刮一格：滚一次绑定表并结算（物品进背包 / 指令执行 / 货币入账）。
     *
     * <p><b>W21 起这是旧路径</b>：生产链路已改为「开箱整表掷一次、物品留槽里」
     * （{@link #prepareForContainer}），本方法只为兼容旧调用点与单测保留。</p>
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
