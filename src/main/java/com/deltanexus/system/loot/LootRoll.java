package com.deltanexus.system.loot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.util.RandomSource;

/**
 * 战利品抽取（0.6.0Beta W12，v4：PhatLoots 语义，无触发上下文）。
 *
 * <p>核心规则：</p>
 * <ul>
 *   <li>概率一律 0–100（double）：{@code rand(0,100) < min(100, probability)}；</li>
 *   <li>集合 {@code roll_for_each=false}（默认）：先随机 {@code lower..upper} 次，每次以子项
 *       {@code probability} 为权重加权选一个（允许重复）；</li>
 *   <li>集合 {@code roll_for_each=true}：每个子项按各自概率独立判定；</li>
 *   <li>嵌套上限 {@link LootCollection#MAX_DEPTH}；一次抽取最多 {@link #MAX_DROPS} 个掉落、
 *       {@link #MAX_TOTAL_UNITS} 件物品，超出截断并 warn。</li>
 * </ul>
 */
public final class LootRoll {

    /** 一次抽取最多产生的掉落数量。 */
    public static final int MAX_DROPS = 256;

    /** 一次抽取最多产生的物品 / 货币「件数」总和（防刷）。 */
    public static final int MAX_TOTAL_UNITS = 4096;

    private LootRoll() {
    }

    /**
     * 一次掉落（已解析出具体数量，交给 {@link LootService} 结算）。
     *
     * @param kind         类型
     * @param itemId       物品 id（物品）
     * @param count        数量（物品）
     * @param command      指令（指令）
     * @param amount       金额（货币）
     * @param nbt          物品 NBT 字符串（物品，可 null）
     * @param name         自定义名称（物品，可 null）
     * @param lore         描述行（物品，可空）
     * @param autoEnchant  是否自动附魔
     * @param generateName 是否自动生成名称
     * @param tiered       是否分级（v3 预留：暂无 tiers 配置，运行时忽略）
     */
    public record LootDrop(LootEntry.Kind kind, String itemId, int count, String command,
                           long amount, String nbt, String name, List<String> lore,
                           boolean autoEnchant, boolean generateName, boolean tiered) {

        public LootDrop {
            kind = kind == null ? LootEntry.Kind.ITEM : kind;
            itemId = itemId == null || itemId.isBlank() ? null : itemId.trim();
            count = LootJson.clamp(count, 0, LootEntry.MAX_COUNT);
            command = command == null || command.isBlank() ? null : command.trim();
            amount = LootJson.clamp(amount, 0L, LootEntry.MAX_AMOUNT);
            nbt = nbt == null || nbt.isBlank() ? null : nbt.trim();
            name = name == null || name.isBlank() ? null : name.trim();
            lore = lore == null ? List.of() : List.copyOf(lore);
        }

        /**
         * 兼容旧 5/6 参构造（kind, itemId, count, command, amount, nbt）。
         */
        public LootDrop(LootEntry.Kind kind, String itemId, int count, String command, long amount,
                        String nbt) {
            this(kind, itemId, count, command, amount, nbt, null, List.of(), false, false, false);
        }

        /**
         * @return 是否物品
         */
        public boolean isItem() {
            return kind == LootEntry.Kind.ITEM;
        }

        /**
         * @return 是否货币
         */
        public boolean isCurrency() {
            return kind == LootEntry.Kind.CURRENCY;
        }

        /**
         * @return 是否指令
         */
        public boolean isCommand() {
            return kind == LootEntry.Kind.COMMAND;
        }

        /**
         * @return 日志 / 诊断用文本
         */
        public String describe() {
            return switch (kind) {
                case ITEM -> "item " + itemId + " x" + count;
                case CURRENCY -> "currency " + amount;
                case COMMAND -> "command " + command;
            };
        }
    }

    /**
     * 抽一张表（v4 语义：无触发上下文，表必须由调用方显式给出）。
     *
     * @param table  表（null / 空 → 空列表）
     * @param random 随机源（null 走确定性下界）
     * @return 掉落列表（不可变）
     */
    public static List<LootDrop> roll(LootTable table, RandomSource random) {
        if (table == null || table.lootList().isEmpty()) {
            return List.of();
        }
        RollContext context = new RollContext();
        for (LootNode node : table.lootList()) {
            if (context.isFull()) {
                break;
            }
            if (node instanceof LootEntry entry) {
                if (entry.passes(random)) {
                    context.add(toDrop(entry, random));
                }
            } else if (node instanceof LootCollection collection) {
                if (collection.passes(random)) {
                    rollCollection(collection, random, 1, context);
                }
            }
        }
        return context.drops();
    }

    /**
     * 掷一个区间内的整数（容错：min/max 顺序颠倒会自动纠正）。
     *
     * @param random 随机源（null → min）
     * @param min    下界
     * @param max    上界
     * @return 区间内随机整数
     */
    public static int rollCount(RandomSource random, int min, int max) {
        int low = Math.max(0, Math.min(min, max));
        int high = Math.max(low, Math.max(min, max));
        if (random == null || high == low) {
            return low;
        }
        return low + random.nextInt(high - low + 1);
    }

    /**
     * 掷一个区间内的长整数（容错：min/max 顺序颠倒会自动纠正）。
     *
     * @param random 随机源（null → min）
     * @param min    下界
     * @param max    上界
     * @return 区间内随机长整数
     */
    public static long rollAmount(RandomSource random, long min, long max) {
        long low = Math.max(0L, Math.min(min, max));
        long high = Math.max(low, Math.max(min, max));
        if (random == null || high == low) {
            return low;
        }
        long span = high - low;
        if (span <= 0L || span == Long.MAX_VALUE) {
            return low;
        }
        return low + (long) (random.nextDouble() * (span + 1.0D));
    }

    private static void rollCollection(LootCollection collection, RandomSource random, int depth,
                                       RollContext context) {
        if (depth > LootCollection.MAX_DEPTH || context.isFull()) {
            return;
        }
        List<LootNode> children = collection.lootList();
        if (children.isEmpty()) {
            return;
        }
        if (collection.rollForEach()) {
            for (LootNode child : children) {
                if (context.isFull()) {
                    return;
                }
                if (!child.passes(random)) {
                    continue;
                }
                addChild(child, random, depth, context);
            }
            return;
        }
        int loops = rollCount(random, collection.lowerNumberOfLoots(),
                collection.upperNumberOfLoots());
        for (int i = 0; i < loops && !context.isFull(); i++) {
            LootNode child = pickWeighted(children, random);
            if (child != null) {
                addChild(child, random, depth, context);
            }
        }
    }

    private static void addChild(LootNode child, RandomSource random, int depth,
                                 RollContext context) {
        if (child instanceof LootEntry entry) {
            context.add(toDrop(entry, random));
        } else if (child instanceof LootCollection nested) {
            rollCollection(nested, random, depth + 1, context);
        }
    }

    /**
     * 按概率权重从子项里挑一个（概率全为 0 时退化为等概率）。
     */
    private static LootNode pickWeighted(List<LootNode> children, RandomSource random) {
        double total = 0.0D;
        for (LootNode child : children) {
            total += Math.max(0.0D, child.probability());
        }
        if (total <= 0.0D || random == null) {
            return children.get(random == null ? 0 : random.nextInt(children.size()));
        }
        double roll = random.nextDouble() * total;
        double acc = 0.0D;
        for (LootNode child : children) {
            acc += Math.max(0.0D, child.probability());
            if (roll < acc) {
                return child;
            }
        }
        return children.get(children.size() - 1);
    }

    private static LootDrop toDrop(LootEntry entry, RandomSource random) {
        return switch (entry.kind()) {
            case ITEM -> new LootDrop(LootEntry.Kind.ITEM, entry.itemId(),
                    rollCount(random, entry.countMin(), entry.countMax()), null, 0L, entry.nbt(),
                    entry.name(), entry.lore(), entry.autoEnchant(), entry.generateName(),
                    entry.tiered());
            case CURRENCY -> new LootDrop(LootEntry.Kind.CURRENCY, null, 0, null,
                    rollAmount(random, entry.amountMin(), entry.amountMax()), null);
            case COMMAND -> new LootDrop(LootEntry.Kind.COMMAND, null, 0, entry.command(), 0L, null);
        };
    }

    /** 一次抽取的预算与结果收集。 */
    private static final class RollContext {

        private final List<LootDrop> drops = new ArrayList<>();
        private int units;
        private boolean truncated;

        boolean isFull() {
            return drops.size() >= MAX_DROPS || units >= MAX_TOTAL_UNITS;
        }

        void add(LootDrop drop) {
            if (drop == null) {
                return;
            }
            if (drops.size() >= MAX_DROPS) {
                warnTruncated();
                return;
            }
            int cost = switch (drop.kind()) {
                case ITEM -> Math.max(0, drop.count());
                case CURRENCY -> 1;
                case COMMAND -> 1;
            };
            if (units + cost > MAX_TOTAL_UNITS) {
                warnTruncated();
                return;
            }
            units += cost;
            drops.add(drop);
        }

        List<LootDrop> drops() {
            return List.copyOf(drops);
        }

        private void warnTruncated() {
            if (!truncated) {
                truncated = true;
                com.deltanexus.system.DeltaNexus.LOGGER.warn(
                        "[DN] 战利品抽取结果超过上限（{} 掉落 / {} 件），已截断",
                        MAX_DROPS, MAX_TOTAL_UNITS);
            }
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "RollContext[drops=%d, units=%d]", drops.size(), units);
        }
    }
}
