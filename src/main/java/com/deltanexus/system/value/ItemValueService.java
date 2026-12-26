package com.deltanexus.system.value;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.GlobalLoreConfig;
import com.deltanexus.system.config.ModConfig;
import com.deltanexus.system.grid.GridSize;
import com.deltanexus.system.grid.ItemSizeConfig;
import com.deltanexus.system.network.packet.SyncTradeCatalogPacket;
import com.deltanexus.system.server.TradeService;
import com.deltanexus.system.trade.TradeConfig;
import com.deltanexus.system.trade.TradeGood;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 准入价值计算（0.6.0Beta / W2-C 最小可用版，D5「摸金准入」）。
 *
 * <p>口径（方案文档 §6.2）：</p>
 * <ul>
 *   <li><b>总价值</b>由 {@link ValueCalculator#total(ServerPlayer)} 统一计算（背包 + 快捷栏 + 护甲 +
 *       副手 + 光标 + 已装备胸挂/背包的递归内容；安全箱不计入），{@link #carriedValue} 只是它的
 *       兼容入口（W3-C 起委托，签名保持不变）；</li>
 *   <li>逐格价值 = <b>单件价值</b>（{@link #unitValue}）× 数量，再全部求和（饱和加法防溢出）；</li>
 *   <li>准入判定：{@code min <= 总值 <= max}，{@code max == Long.MAX_VALUE} 表示不限。</li>
 * </ul>
 *
 * <p><b>单件价值查表链（W7 起）</b>：
 * {@code by_id > by_tag > by_size(w*h)}（{@link ItemValueConfig#findValue}）→
 * <b>Lore 价格行</b>（{@link #loreUnitValue}，解析物品自身 {@code display.Lore} 与命中的全局 lore 规则行）→
 * {@code from_trade_price}（{@link #tradeUnitValue}：匹配交易行商品，按 {@link ItemValueConfig#tradePriceRatio()}
 * 折算成交价/市场价）→ {@code default}。交易行价索引懒加载并缓存，{@link #invalidateTradeCache()}
 * 或 {@link ValueCalculator#invalidate()} 使其在下一次查询时重建。</p>
 *
 * <p><b>为什么 Lore 行排在交易行价之前（W7 需求 ⑰）</b>：</p>
 * <ol>
 *   <li>物品 lore 是玩家<b>能直接看到</b>的价格展示（客户端 {@code LoreTooltipHandler} 用同一个关键字
 *       {@link ModConfig#priceLoreKeyword()} 渲染「关键字: 价格」），管理员在全局 lore 规则里写死价格
 *       就是希望「看到多少就值多少」，因此它必须压过按比例折算出来的交易行价；</li>
 *   <li>但 lore 又必须排在 {@code by_id/by_tag/by_size} 之后：静态价值表是管理员的显式定价，
 *       优先级最高，lore 只是「没有显式表项时的兜底」；</li>
 *   <li>交易行价仍保留为最后一道动态兜底：既没有表项、也没有价格 lore 的物品（绝大多数普通物品）
 *       才会走交易行折算，行为与 W3-C 完全一致。</li>
 * </ol>
 *
 * <p>Lore 行来源（与服务端下发、客户端渲染的口径一致）：</p>
 * <ul>
 *   <li>物品自身 NBT 的 {@code display.Lore}（其他模组/管理员直接写进物品的 lore）；</li>
 *   <li>{@link GlobalLoreConfig} 中 {@code matches(stack)} 命中且 {@code enabled} 的规则行
 *       （即客户端 tooltip 追加的「全局物品 lore」）。</li>
 * </ul>
 * <p>「交易行价格 lore」本身由工具提示动态生成，其数值等于下一步的 from_trade_price，
 * 故不重复解析（否则会与交易行价互相覆盖、且引入无意义的自引用）。</p>
 *
 * <p>本类依赖 {@code ItemStack} / {@code ServerPlayer}，因此只在有注册表的端可用；
 * 纯逻辑求和已抽成 {@link #sumValues(Iterable)}、Lore 解析已抽成
 * {@link #parseLoreValue(List, String)}（只吃字符串，GameTest 可直接覆盖）。</p>
 */
public final class ItemValueService {

    /** 交易行价索引缓存（key = 商品 id，value = 单品成交价/市场价）；{@code null} = 尚未构建/已失效。 */
    private static volatile Map<String, Long> tradePriceById;
    private static final Object TRADE_LOCK = new Object();

    private ItemValueService() {
    }

    /**
     * 单个物品堆的总价值 = 单件价值 × 数量（数量按 1 计的下界，溢出饱和到 {@code Long.MAX_VALUE}）。
     *
     * @param stack 物品堆，可为 {@code null}/{@code empty}
     * @return 总价值（≥0）
     */
    public static long valueOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0L;
        }
        return saturatedMultiply(unitValue(stack), Math.max(1, stack.getCount()));
    }

    /**
     * 单个物品堆里“一件”的价值（不含数量）。
     *
     * @param stack 物品堆，可为 {@code null}/{@code empty}
     * @return 单件价值（≥0）
     */
    public static long unitValue(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0L;
        }
        Item item = stack.getItem();
        ItemValueConfig cfg = ItemValueConfig.get();

        ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
        String itemId = key == null ? "" : key.toString();

        // ItemSizeConfig.sizeOf 永不返回 null（未配置 = 1x1）。
        GridSize size = ItemSizeConfig.sizeOf(stack);

        Set<String> tags = new HashSet<>();
        stack.getTags().forEach(tag -> tags.add("#" + tag.location()));

        // W3-C：优先级 by_id > by_tag > by_size（findValue），未命中再走交易行价，最后 default。
        Long direct = cfg.findValue(itemId, size.w(), size.h(), tags);
        if (direct != null) {
            return Math.max(0L, direct);
        }
        // W7（需求 ⑰）：显式价值表未命中时，先看物品 lore 里的价格行（全局/交易行 lore 同源）。
        long lore = loreUnitValue(stack);
        if (lore >= 0L) {
            return lore;
        }
        if (cfg.useTradePrice()) {
            long trade = tradeUnitValue(stack, cfg);
            if (trade >= 0L) {
                return trade;
            }
        }
        return Math.max(0L, cfg.defaultValue());
    }

    /**
     * 从物品 Lore 价格行取单件价值（W7 需求 ⑰）。
     *
     * <p>数据来源见类注释：物品自身 {@code display.Lore} + 命中的 {@link GlobalLoreConfig} 规则行；
     * 关键字取 {@link ModConfig#priceLoreKeyword()}（默认「价格」，与客户端 tooltip 一致）。</p>
     *
     * @param stack 物品堆，可为 {@code null}/{@code empty}
     * @return 单件价值（&gt;0）；没有可用价格行时返回 {@code -1}（表示「未命中、继续走下一道兜底」）
     */
    public static long loreUnitValue(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return -1L;
        }
        return parseLoreValue(collectLoreLines(stack), ModConfig.priceLoreKeyword());
    }

    /**
     * 收集物品的「有效 Lore 行」（纯数据，不依赖 tooltip）：自身 {@code display.Lore} +
     * 命中的全局 lore 规则行。
     *
     * <p>任何读取异常都按「没有这一行」处理，绝不让价值计算抛异常（价值计算在准入判定主路径上）。</p>
     *
     * @param stack 物品堆，可为 {@code null}
     * @return 按 tooltip 顺序排列的纯文本行（永不为 {@code null}）
     */
    public static List<String> collectLoreLines(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        // 1) 物品自身 NBT：display.Lore（JSON 文本组件数组，可能是字符串也可能是 compound）
        try {
            CompoundTag display = stack.getTagElement("display");
            if (display != null && display.contains("Lore", Tag.TAG_LIST)) {
                ListTag lore = display.getList("Lore", Tag.TAG_STRING);
                for (int i = 0; i < lore.size(); i++) {
                    lines.add(plainLoreText(lore.getString(i)));
                }
            }
        } catch (RuntimeException ignored) {
            // 坏 NBT：视为没有物理 lore
        }
        // 2) 全局 lore 规则（与 LoreRuleService 下发、客户端 LoreTooltipHandler 渲染同源）
        try {
            for (GlobalLoreConfig.Rule rule : GlobalLoreConfig.get().rules()) {
                if (rule == null || !rule.enabled || rule.lore.isEmpty()) {
                    continue;
                }
                if (!rule.matches(stack)) {
                    continue;
                }
                for (String line : rule.lore) {
                    if (line != null && !line.isEmpty()) {
                        lines.add(line);
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // 全局 lore 配置不可用：只按物理 lore 解析
        }
        return lines;
    }

    /**
     * 解析 Lore 里的价格行（<b>纯逻辑，可 GameTest</b>）。
     *
     * <p>识别形如以下的文本行（关键字大小写不敏感，先去 {@code §} 颜色码）：</p>
     * <pre>{@code
     * 价格: 1,234
     * 价格：¥ 1234
     * §6价格§r: §e$5,000
     * }</pre>
     *
     * <p>规则：</p>
     * <ul>
     *   <li>行必须以关键字开头，其后允许空白，然后必须是 {@code :} / {@code ：} / {@code =} 之一；</li>
     *   <li>数值允许 {@code $} / {@code ¥} / {@code ￥} 前缀、千分位逗号、下划线分隔；小数点后直接截断；</li>
     *   <li><b>负数视为无效</b>（含 {@code -} 的行不会解析出数字，落到下一行）；{@code NaN}/{@code Infinity}
     *       之类非数字文本一律无效；</li>
     *   <li>数值 {@code <= 0} 视为无效（价格 0 没有意义，避免一个手滑的 lore 把物品价值归零）；</li>
     *   <li><b>取第一条命中行</b>（与 tooltip 从上到下的展示顺序一致）。</li>
     * </ul>
     *
     * @param lore    Lore 纯文本行（可为 {@code null}/空）
     * @param keyword 价格关键字（{@code null}/空白 → 用「价格」兜底）
     * @return 命中的价格（&gt;0）；未命中返回 {@code -1}
     */
    public static long parseLoreValue(List<String> lore, String keyword) {
        if (lore == null || lore.isEmpty()) {
            return -1L;
        }
        String key = stripColor(keyword).trim();
        if (key.isEmpty()) {
            key = "价格";
        }
        for (String raw : lore) {
            if (raw == null) {
                continue;
            }
            String line = stripColor(raw).trim();
            if (line.length() <= key.length() || !line.regionMatches(true, 0, key, 0, key.length())) {
                continue;
            }
            int i = key.length();
            while (i < line.length() && Character.isWhitespace(line.charAt(i))) {
                i++;
            }
            if (i >= line.length()) {
                continue;
            }
            char sep = line.charAt(i);
            if (sep != ':' && sep != '：' && sep != '=') {
                continue;
            }
            i++;
            while (i < line.length() && Character.isWhitespace(line.charAt(i))) {
                i++;
            }
            if (i < line.length() && (line.charAt(i) == '$' || line.charAt(i) == '¥' || line.charAt(i) == '￥')) {
                i++;
            }
            while (i < line.length() && Character.isWhitespace(line.charAt(i))) {
                i++;
            }
            StringBuilder digits = new StringBuilder();
            boolean negative = false;
            if (i < line.length() && (line.charAt(i) == '-' || line.charAt(i) == '−')) {
                negative = true;
            }
            while (i < line.length()) {
                char c = line.charAt(i);
                if (Character.isDigit(c)) {
                    digits.append(c);
                } else if (c == '.' || c == '。') {
                    // 小数部分直接截断（价值是整数）
                    break;
                } else if (c != ',' && c != '_' && !Character.isWhitespace(c)) {
                    // 出现数字之外的字符即结束数值段
                    break;
                }
                i++;
            }
            if (negative || digits.length() == 0) {
                continue;
            }
            try {
                long value = Long.parseLong(digits.toString());
                if (value > 0L) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
                // 位数超长（恶意 lore）：按无效处理
            }
        }
        return -1L;
    }

    /**
     * 玩家当前携带的准入价值（<b>兼容入口</b>，W3-C 起委托 {@link ValueCalculator#total(ServerPlayer)}）。
     *
     * <p>口径与 W2 的差异：总价值现在包含“已装备胸挂/背包的递归内容”，安全箱仍不计入。
     * 签名保持不变，W2 的测试与 {@code C2SMatchJoinPacket} 的准入判定无需改动。</p>
     *
     * @param player 服务端玩家，可为 {@code null}
     * @return 总价值（≥0）
     */
    public static long carriedValue(ServerPlayer player) {
        return ValueCalculator.total(player);
    }

    /**
     * 求和（纯逻辑，可测）：跳过 {@code null} 与负值，饱和加法防溢出。
     *
     * @param values 逐格价值，可为 {@code null}
     * @return 总和（≥0）
     */
    public static long sumValues(Iterable<Long> values) {
        if (values == null) {
            return 0L;
        }
        long sum = 0L;
        for (Long value : values) {
            if (value == null || value <= 0L) {
                continue;
            }
            sum = saturatedAdd(sum, value);
        }
        return sum;
    }

    /**
     * 准入判定：{@code min <= carriedValue <= max}。
     *
     * <p>{@code max == Long.MAX_VALUE} 表示不限上限（{@code RaidDefinition} 缺省即此值）。
     * 若业务上需要“不设上限”，请调用方显式传 {@code Long.MAX_VALUE}。</p>
     *
     * @param carriedValue 已携带价值
     * @param min          下限（含）
     * @param max          上限（含）；{@code Long.MAX_VALUE} = 不限
     * @return 是否满足准入
     */
    public static boolean meetsAccess(long carriedValue, long min, long max) {
        if (carriedValue < min) {
            return false;
        }
        if (max == Long.MAX_VALUE) {
            return true;
        }
        return carriedValue <= max;
    }

    /** 配置热重载：使价值表缓存失效并从磁盘重新加载，同时丢弃交易行价缓存。 */
    public static void reload() {
        ItemValueConfig.reload();
        invalidateTradeCache();
    }

    // ------------------------------------------------------------------
    // 交易行价兜底（W3-C：from_trade_price）
    // ------------------------------------------------------------------

    /**
     * 交易行价兜底单件价值：匹配交易行商品后，按比例折算其市场价（优先）/收购价。
     *
     * <p>纯逻辑接缝，供 GameTest 直接验证折算公式，不依赖交易行运行时状态。</p>
     *
     * @param unitPrice 交易行该商品的单价（&gt;0 才有意义）
     * @param ratio     折算比例（配置 {@code from_trade_price.ratio}，夹在 [0,1]）
     * @return 折算后单件价值（≥1）；入参非法或折算结果非正时返回 {@code -1}
     */
    public static long tradeValueFromPrice(long unitPrice, double ratio) {
        if (unitPrice <= 0L || ratio <= 0.0D || Double.isNaN(ratio)) {
            return -1L;
        }
        double scaled = unitPrice * Math.min(1.0D, ratio);
        long value = (long) Math.floor(scaled);
        return value <= 0L ? -1L : value;
    }

    /**
     * 查询一个物品栈的交易行价兜底单件价值。
     *
     * @param stack 物品堆，可为 {@code null}/{@code empty}
     * @return 兜底单件价值（≥1）；未匹配商品、商品无价、交易行不可用或配置关闭时返回 {@code -1}
     */
    public static long tradeUnitValue(ItemStack stack) {
        return tradeUnitValue(stack, ItemValueConfig.get());
    }

    /** 使交易行价缓存失效（下一次查询时重建）。 */
    public static void invalidateTradeCache() {
        synchronized (TRADE_LOCK) {
            tradePriceById = null;
        }
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 内部重载：复用已取得的配置快照，避免一次查询两次读缓存。 */
    private static long tradeUnitValue(ItemStack stack, ItemValueConfig cfg) {
        if (stack == null || stack.isEmpty() || cfg == null || !cfg.useTradePrice()) {
            return -1L;
        }
        String goodId = matchingGoodId(stack);
        if (goodId == null) {
            return -1L;
        }
        Long price = tradePriceIndex().get(goodId);
        if (price == null || price <= 0L) {
            return -1L;
        }
        return tradeValueFromPrice(price, cfg.tradePriceRatio());
    }

    /** 找到第一个“启用且物品匹配”的交易行商品 id（按商品列表顺序，确定性）。 */
    private static String matchingGoodId(ItemStack stack) {
        try {
            List<TradeGood> goods = TradeConfig.get().goodsSnapshot();
            if (goods == null || goods.isEmpty()) {
                return null;
            }
            for (TradeGood good : goods) {
                if (good == null || good.spec == null || !good.enabled) {
                    continue;
                }
                if (good.spec.matches(stack)) {
                    return good.id;
                }
            }
        } catch (RuntimeException e) {
            // 交易行配置不可用：视为“没有交易行价”，回退默认值，绝不让价值计算抛异常。
        }
        return null;
    }

    /** 交易行价索引（key = 商品 id，value = 单价）；懒加载并缓存，失败不缓存以便下次重试。 */
    private static Map<String, Long> tradePriceIndex() {
        Map<String, Long> index = tradePriceById;
        if (index != null) {
            return index;
        }
        synchronized (TRADE_LOCK) {
            index = tradePriceById;
            if (index == null) {
                Map<String, Long> built = buildTradePriceIndex();
                if (built == null) {
                    return Map.of();
                }
                tradePriceById = built;
                index = built;
            }
            return index;
        }
    }

    /**
     * 构建价格索引：优先市场价（{@code marketCode == 0}），其次收购价（{@code sellCode == 0}）。
     *
     * <p>市场价更接近物品的公平交易价值，收购价只是 NPC 回收价，故作为次选。</p>
     *
     * @return 索引；交易行不可用时返回 {@code null}（表示“本次失败、不缓存”）
     */
    private static Map<String, Long> buildTradePriceIndex() {
        try {
            SyncTradeCatalogPacket catalog = TradeService.buildCatalog();
            if (catalog == null || catalog.goods == null || catalog.goods.isEmpty()) {
                return Map.of();
            }
            Map<String, Long> index = new HashMap<>();
            for (SyncTradeCatalogPacket.Good good : catalog.goods) {
                if (good == null || good.id == null || good.id.isEmpty()) {
                    continue;
                }
                long price = -1L;
                if (good.marketCode == 0 && good.marketPrice > 0L) {
                    price = good.marketPrice;
                } else if (good.sellCode == 0 && good.sellPrice > 0L) {
                    price = good.sellPrice;
                }
                if (price > 0L) {
                    index.put(good.id, price);
                }
            }
            return Map.copyOf(index);
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 交易行价采集失败，from_trade_price 本次回退默认值: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 把 {@code display.Lore} 里的一行 JSON 文本组件转成纯文本。
     *
     * <p>优先用 {@link Component.Serializer#fromJson(String)} 解析（能得到 {@code translate}/{@code extra}
     * 的展开文本）；解析失败（例如旧版本写入的裸字符串）直接返回原文。</p>
     *
     * @param raw 单行原始字符串，可为 {@code null}
     * @return 纯文本（永不为 {@code null}）
     */
    private static String plainLoreText(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        try {
            Component component = Component.Serializer.fromJson(raw);
            if (component != null) {
                return component.getString();
            }
        } catch (RuntimeException ignored) {
            // 非 JSON 文本：按纯文本处理
        }
        return raw;
    }

    /**
     * 去掉 {@code §} 颜色/格式码（{@code §6}、{@code §l} 等两字符序列）。
     *
     * @param text 原始文本，可为 {@code null}
     * @return 去码后的文本（永不为 {@code null}）
     */
    private static String stripColor(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c == '§' || c == '&') && i + 1 < text.length()) {
                i++;
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }

    private static long saturatedAdd(long a, long b) {
        long r = a + b;
        // 同号相加却变号 → 溢出；只有正数相加会进来，因此变负即溢出。
        if (r < 0L) {
            return Long.MAX_VALUE;
        }
        return r;
    }

    private static long saturatedMultiply(long a, long b) {
        if (a <= 0L || b <= 0L) {
            return 0L;
        }
        if (a > Long.MAX_VALUE / b) {
            return Long.MAX_VALUE;
        }
        return a * b;
    }
}
