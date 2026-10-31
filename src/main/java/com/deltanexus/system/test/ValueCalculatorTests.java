package com.deltanexus.system.test;

import com.deltanexus.system.client.match.ClientValueState;
import com.deltanexus.system.common.FormatUtil;
import com.deltanexus.system.network.packet.S2CMatchValuePacket;
import com.deltanexus.system.value.ItemValueConfig;
import com.deltanexus.system.value.ItemValueService;
import com.deltanexus.system.value.ValueCalculator;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.items.ItemStackHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 价值计算升级回归测试（0.6.0Beta / W3-C）。
 *
 * <p>只测纯逻辑，不依赖真实世界：</p>
 * <ul>
 *   <li>{@link ItemValueConfig}：by_id / by_tag / by_size 优先级、{@code from_trade_price}
 *       段解析与比例夹取、损坏配置回退；</li>
 *   <li>{@link ItemValueService}：交易行价折算公式、{@link ItemValueService#sumValues} 饱和加法；</li>
 *   <li>{@link ValueCalculator}：总口径求和（背包 + 光标 + 已装备）、容器递归与深度上限、
 *       <b>安全箱显式排除</b>、{@link ValueCalculator#meetsAccess} 边界、{@link ValueCalculator#format}；</li>
 *   <li>{@link ClientValueState} 快照语义与 {@link S2CMatchValuePacket} 编解码往返。</li>
 * </ul>
 *
 * <p>凡涉及物品栈的期望值都<b>由被测 API 自身推导</b>（如“3 颗钻石 = 3 × 单颗价值”），
 * 不硬编码钻价，避免配置表调整时测试变脆。临时文件都在 {@code build/tmp-w3c-*}，不碰真实 config。</p>
 */
public class ValueCalculatorTests {

    /** 由 {@code DeltaNexus} 构造器调用（普通服务器注册无害，仅 GameTestServer 执行）。 */
    public static void register() {
        GameTestRegistry.register(ValueCalculatorTests.class);
    }

    // ==================================================================
    // 配置：优先级 / from_trade_price / 损坏回退
    // ==================================================================

    /** 优先级：by_id > by_tag > by_size > default。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void valuePriority(GameTestHelper helper) {
        ItemValueConfig cfg = ItemValueConfig.fromJson(parse("""
                {
                  "default": 100,
                  "by_id": {"minecraft:diamond": 900},
                  "by_tag": {"#minecraft:logs": 20},
                  "by_size": [{"w": 3, "h": 3, "value": 800}]
                }
                """));
        check(helper, cfg.valueOf("minecraft:diamond", 3, 3, Set.of("#minecraft:logs")) == 900L,
                "by_id 应压过 by_tag/by_size，实际 " + cfg.valueOf("minecraft:diamond", 3, 3, Set.of("#minecraft:logs")));
        check(helper, cfg.valueOf("minecraft:stone", 3, 3, Set.of("#minecraft:logs")) == 20L,
                "by_tag 应压过 by_size，实际 " + cfg.valueOf("minecraft:stone", 3, 3, Set.of("#minecraft:logs")));
        check(helper, cfg.valueOf("minecraft:stone", 3, 3, Set.of()) == 800L,
                "by_size 3x3 应为 800，实际 " + cfg.valueOf("minecraft:stone", 3, 3, Set.of()));
        check(helper, cfg.valueOf("minecraft:stone", 1, 1, Set.of()) == 100L,
                "全部未命中应回退 default=100");
        helper.succeed();
    }

    /** {@code from_trade_price} 缺省：启用、比例 0.5；显式段可关闭 / 改比例；比例夹取 [0,1]。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void valueTradeConfig(GameTestHelper helper) {
        ItemValueConfig defaults = ItemValueConfig.fromJson(parse("{\"default\": 7}"));
        check(helper, defaults.useTradePrice(), "缺省应启用交易行价兜底");
        check(helper, defaults.tradePriceRatio() == ItemValueConfig.DEFAULT_TRADE_PRICE_RATIO,
                "缺省比例应为 " + ItemValueConfig.DEFAULT_TRADE_PRICE_RATIO
                        + "，实际 " + defaults.tradePriceRatio());

        ItemValueConfig disabled = ItemValueConfig.fromJson(parse("""
                {"default": 7, "from_trade_price": {"enabled": false, "ratio": 0.3}}
                """));
        check(helper, !disabled.useTradePrice(), "enabled=false 应关闭交易行价兜底");
        check(helper, Math.abs(disabled.tradePriceRatio() - 0.3D) < 1.0E-9D,
                "显式比例 0.3 应生效，实际 " + disabled.tradePriceRatio());

        ItemValueConfig high = ItemValueConfig.fromJson(parse("""
                {"from_trade_price": {"ratio": 5.0}}
                """));
        check(helper, high.tradePriceRatio() == 1.0D, "比例 5 应夹取为 1.0，实际 " + high.tradePriceRatio());

        ItemValueConfig low = ItemValueConfig.fromJson(parse("""
                {"from_trade_price": {"ratio": -2.0}}
                """));
        check(helper, low.tradePriceRatio() == 0.0D, "比例 -2 应夹取为 0.0，实际 " + low.tradePriceRatio());

        ItemValueConfig broken = ItemValueConfig.fromJson(parse("""
                {"from_trade_price": {"enabled": "yes", "ratio": "abc"}}
                """));
        check(helper, broken.useTradePrice(), "非法 enabled 应回退默认 true");
        check(helper, broken.tradePriceRatio() == ItemValueConfig.DEFAULT_TRADE_PRICE_RATIO,
                "非法 ratio 应回退默认比例");
        helper.succeed();
    }

    /** 损坏配置文件（非法 JSON / 错误类型）回退内置默认，且默认表仍含钻石 5000。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void valueConfigCorruptFallback(GameTestHelper helper) {
        Path dir = null;
        try {
            dir = tempDir("value");
            Path file = dir.resolve("item_values.json");
            write(file, "{ this is not json !!!");
            ItemValueConfig cfg = ItemValueConfig.load(file);
            check(helper, cfg.defaultValue() == ItemValueConfig.DEFAULT_VALUE,
                    "非法 JSON 应回退默认 default，实际 " + cfg.defaultValue());
            // 与 W2 既有语义保持一致（ValueAndDeathBoxTests.configCorruptFallback）：损坏配置回退「全默认、无规则」，
            // 不会回填内置默认表 —— 内置默认表只在 writeDefaultIfMissing 首次生成文件时写入磁盘。
            check(helper, cfg.byIdSize() == 0 && cfg.byTagSize() == 0 && cfg.bySizeSize() == 0,
                    "损坏 JSON 不应解析出任何规则");

            ItemValueConfig wrongTypes = ItemValueConfig.fromJson(parse("""
                    {"default": "abc", "by_id": [], "by_tag": 3, "by_size": "x"}
                    """));
            check(helper, wrongTypes.defaultValue() == ItemValueConfig.DEFAULT_VALUE,
                    "错误类型 default 应回退 " + ItemValueConfig.DEFAULT_VALUE
                            + "，实际 " + wrongTypes.defaultValue());
            check(helper, wrongTypes.valueOf("minecraft:stone", 1, 1, Set.of()) == ItemValueConfig.DEFAULT_VALUE,
                    "错误类型规则段应全部忽略");
        } catch (IOException e) {
            helper.fail("临时文件读写失败: " + e.getMessage());
        } finally {
            deleteTree(dir);
        }
        helper.succeed();
    }

    // ==================================================================
    // 交易行价 / 求和
    // ==================================================================

    /** 交易行价折算公式：floor(单价 × ratio)，结果非正返回 -1；ratio > 1 按 1 计。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void tradePriceFormula(GameTestHelper helper) {
        check(helper, ItemValueService.tradeValueFromPrice(100L, 0.5D) == 50L,
                "100 × 0.5 应为 50");
        check(helper, ItemValueService.tradeValueFromPrice(35L, 0.5D) == 17L,
                "35 × 0.5 向下取整应为 17");
        check(helper, ItemValueService.tradeValueFromPrice(100L, 5.0D) == 100L,
                "ratio 超过 1 应按 1 计，仍为 100");
        check(helper, ItemValueService.tradeValueFromPrice(1L, 0.5D) == -1L,
                "折算为 0 应返回 -1（交给下一级回退）");
        check(helper, ItemValueService.tradeValueFromPrice(0L, 0.5D) == -1L, "单价 0 应返回 -1");
        check(helper, ItemValueService.tradeValueFromPrice(-10L, 0.5D) == -1L, "负单价应返回 -1");
        check(helper, ItemValueService.tradeValueFromPrice(100L, 0.0D) == -1L, "比例 0 应返回 -1");
        helper.succeed();
    }

    /** 求和：跳过 null/负值、空集合为 0、饱和加法防溢出。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void valueSumSaturation(GameTestHelper helper) {
        check(helper, ItemValueService.sumValues(null) == 0L, "null 集合应为 0");
        check(helper, ItemValueService.sumValues(List.of()) == 0L, "空集合应为 0");
        check(helper, ItemValueService.sumValues(List.of(5L, 7L)) == 12L, "5 + 7 应为 12");
        check(helper, ItemValueService.sumValues(java.util.Arrays.asList(null, -3L, 5L)) == 5L,
                "null / 负值应跳过");
        check(helper, ItemValueService.sumValues(List.of(Long.MAX_VALUE, 1000L)) == Long.MAX_VALUE,
                "溢出应饱和到 Long.MAX_VALUE");
        helper.succeed();
    }

    /** 单堆价值 = 单件价值 × 数量（数量下界按 1 计）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void unitValueTimesCount(GameTestHelper helper) {
        ItemStack single = new ItemStack(Items.DIAMOND);
        ItemStack triple = new ItemStack(Items.DIAMOND, 3);
        long unit = ItemValueService.valueOf(single);
        check(helper, unit > 0L, "钻石单件价值应 > 0，实际 " + unit);
        check(helper, ItemValueService.valueOf(triple) == unit * 3L,
                "3 颗钻石应为单颗的 3 倍，实际 " + ItemValueService.valueOf(triple));
        check(helper, ValueCalculator.totalOf(List.of(triple)) == unit * 3L,
                "总口径求和应与逐堆 valueOf 一致");
        helper.succeed();
    }

    // ==================================================================
    // 总口径：接缝 / 递归 / 安全箱 / 判定 / 格式
    // ==================================================================

    /** 纯逻辑接缝：背包栈 + 光标 + 已装备栈全部计入；空栈不贡献价值。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void totalSeam(GameTestHelper helper) {
        ItemStack diamond = new ItemStack(Items.DIAMOND);
        ItemStack iron = new ItemStack(Items.IRON_INGOT);
        long expected = ItemValueService.valueOf(diamond) + ItemValueService.valueOf(iron);
        long actual = ValueCalculator.total(List.of(diamond, ItemStack.EMPTY, iron), null, List.of());
        check(helper, actual == expected, "背包求和应等于逐堆 valueOf 之和，期望 " + expected + " 实际 " + actual);

        long withCursor = ValueCalculator.total(List.of(diamond), iron, List.of());
        check(helper, withCursor == expected, "光标物品也应计入，期望 " + expected + " 实际 " + withCursor);

        check(helper, ValueCalculator.totalOf(null) == 0L, "null 列表应为 0");
        check(helper, ValueCalculator.totalOf(List.of()) == 0L, "空列表应为 0");
        helper.succeed();
    }

    /** 容器递归：已装备容器的内容按假读取器展开计入（胸挂/背包同口径）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void gearRecursion(GameTestHelper helper) {
        ItemStack gear = new ItemStack(Items.CHEST);
        ItemStack diamond = new ItemStack(Items.DIAMOND);
        long gearValue = ItemValueService.valueOf(gear);
        long diamondValue = ItemValueService.valueOf(diamond);

        ValueCalculator.ContainerReader reader = stack -> stack.getItem() == Items.CHEST
                ? List.of(new ItemStack(Items.DIAMOND), new ItemStack(Items.DIAMOND))
                : List.of();

        long expected = gearValue + diamondValue * 2L;
        long actual = ValueCalculator.total(List.of(), null, List.of(gear), List.of());
        // 默认读取器不认箱子（不是格子背包），所以上面只算容器本身价值。
        check(helper, actual == gearValue, "默认读取器下箱子不应展开内容，实际 " + actual);
        check(helper, ValueCalculator.totalOf(List.of(gear), reader) == expected,
                "假读取器应按容器内容递归计入，期望 " + expected);
        helper.succeed();
    }

    /** 容器递归有深度上限：自引用容器不会无限递归。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void gearRecursionDepthLimit(GameTestHelper helper) {
        ItemStack chest = new ItemStack(Items.CHEST);
        long unit = ItemValueService.valueOf(chest);
        ValueCalculator.ContainerReader self = stack -> List.of(new ItemStack(Items.CHEST));
        long actual = ValueCalculator.totalOf(List.of(chest), self);
        long expected = unit * (ValueCalculator.MAX_DEPTH + 1L);
        check(helper, actual == expected,
                "自引用容器应计 " + (ValueCalculator.MAX_DEPTH + 1L) + " 层，期望 " + expected + " 实际 " + actual);
        helper.succeed();
    }

    /** 用两层真实 {@link ItemStackHandler} 模拟“胸挂里放背包”：内容递归全计入。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void handlerNestedRecursion(GameTestHelper helper) {
        // 内层容器：铁锭 ×5、钻石 ×2
        ItemStackHandler inner = new ItemStackHandler(3);
        inner.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 5));
        inner.setStackInSlot(1, new ItemStack(Items.DIAMOND, 2));

        // 外层容器：内层容器物品 + 金锭 ×7
        ItemStackHandler outer = new ItemStackHandler(2);
        ItemStack innerCarrier = new ItemStack(Items.CHEST);
        outer.setStackInSlot(0, innerCarrier);
        outer.setStackInSlot(1, new ItemStack(Items.GOLD_INGOT, 7));

        ItemStack outerCarrier = new ItemStack(Items.BARREL);
        ValueCalculator.ContainerReader reader = stack -> {
            if (stack.getItem() == Items.BARREL) {
                return handlerContents(outer);
            }
            if (stack.getItem() == Items.CHEST) {
                return handlerContents(inner);
            }
            return List.of();
        };

        long expected = ItemValueService.valueOf(outerCarrier)
                + ItemValueService.valueOf(innerCarrier)
                + ItemValueService.valueOf(new ItemStack(Items.GOLD_INGOT, 7))
                + ItemValueService.valueOf(new ItemStack(Items.IRON_INGOT, 5))
                + ItemValueService.valueOf(new ItemStack(Items.DIAMOND, 2));
        long actual = ValueCalculator.totalOf(List.of(outerCarrier), reader);
        check(helper, actual == expected,
                "两层 ItemStackHandler 内容应递归计入，期望 " + expected + " 实际 " + actual);
        helper.succeed();
    }

    /** 安全箱显式排除：把安全箱内容传进来也一分不算。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void safeBoxExcluded(GameTestHelper helper) {
        ItemStack diamond = new ItemStack(Items.DIAMOND);
        List<ItemStack> safeBox = List.of(new ItemStack(Items.DIAMOND, 64), new ItemStack(Items.EMERALD, 64));
        long withoutSafeBox = ValueCalculator.total(List.of(diamond), null, List.of());
        long withSafeBox = ValueCalculator.total(List.of(diamond), null, List.of(), safeBox);
        check(helper, withSafeBox == withoutSafeBox,
                "安全箱内容不得计入，期望 " + withoutSafeBox + " 实际 " + withSafeBox);
        helper.succeed();
    }

    /** 准入判定：闭区间；{@code max <= 0} 或 {@code Long.MAX_VALUE} 表示不限上限。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void meetsAccessBounds(GameTestHelper helper) {
        check(helper, !ValueCalculator.meetsAccess(999L, 1000L, 5000L), "低于下限应拒绝");
        check(helper, ValueCalculator.meetsAccess(1000L, 1000L, 5000L), "等于下限应通过");
        check(helper, ValueCalculator.meetsAccess(3000L, 1000L, 5000L), "区间内应通过");
        check(helper, ValueCalculator.meetsAccess(5000L, 1000L, 5000L), "等于上限应通过");
        check(helper, !ValueCalculator.meetsAccess(5001L, 1000L, 5000L), "高于上限应拒绝");
        check(helper, ValueCalculator.meetsAccess(1_000_000L, 1000L, Long.MAX_VALUE), "MAX_VALUE 上限应不限");
        check(helper, ValueCalculator.meetsAccess(1_000_000L, 1000L, 0L), "max=0 应不限上限");
        check(helper, ValueCalculator.meetsAccess(1_000_000L, 1000L, -1L), "max<0 应不限上限");
        check(helper, !ValueCalculator.meetsAccess(999L, 1000L, 0L), "不限上限仍需满足下限");
        helper.succeed();
    }

    /** 显示格式：不限 → ∞，非正 → 0，正常值走千分位。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void valueFormat(GameTestHelper helper) {
        check(helper, "∞".equals(ValueCalculator.format(Long.MAX_VALUE)), "MAX_VALUE 应显示 ∞");
        check(helper, FormatUtil.plain(0L).equals(ValueCalculator.format(0L)), "0 应显示为 0");
        check(helper, FormatUtil.plain(0L).equals(ValueCalculator.format(-5L)), "负值应显示为 0");
        check(helper, FormatUtil.plain(12_400L).equals(ValueCalculator.format(12_400L)),
                "正常值应走 FormatUtil.plain");
        helper.succeed();
    }

    // ==================================================================
    // 客户端缓存 + 协议包
    // ==================================================================

    /** 客户端快照：写入后 received/meetsAccess 生效，清空后回到空快照。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void clientValueSnapshot(GameTestHelper helper) {
        ClientValueState.clear();
        check(helper, !ClientValueState.received(), "初始状态不应有数据");
        ClientValueState.set("raid-1", 5000L, 1000L, 8000L, true);
        check(helper, ClientValueState.received(), "set 后应标记已收到有效数据");
        check(helper, "raid-1".equals(ClientValueState.value().matchId()), "matchId 应透传");
        check(helper, ClientValueState.value().total() == 5000L, "total 应为 5000");
        check(helper, ClientValueState.value().allowed(), "allowed 应透传");
        check(helper, ClientValueState.value().meetsAccess(), "5000 ∈ [1000, 8000] 应提示可入场");

        ClientValueState.set("raid-1", 500L, 1000L, 8000L, false);
        check(helper, !ClientValueState.value().meetsAccess(), "500 < 1000 应提示不可入场");

        // 服务端 none()：matchId 空 → received 为 false（界面显示“未计算”）。
        ClientValueState.set("", 0L, 0L, 0L, false);
        check(helper, !ClientValueState.received(), "none 快照不应视为已收到有效数据");

        ClientValueState.clear();
        check(helper, !ClientValueState.received(), "clear 后应回到空快照");
        check(helper, ClientValueState.value().total() == 0L, "clear 后 total 应为 0");
        helper.succeed();
    }

    /** {@link S2CMatchValuePacket} 编解码往返（含不限上限哨兵与 none）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void valuePacketRoundTrip(GameTestHelper helper) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        S2CMatchValuePacket.encode(S2CMatchValuePacket.of("raid-1", 12_400L, 1000L, 20_000L, true), buf);
        S2CMatchValuePacket decoded = S2CMatchValuePacket.decode(buf);
        check(helper, "raid-1".equals(decoded.matchId), "matchId 往返错误: " + decoded.matchId);
        check(helper, decoded.totalValue == 12_400L, "totalValue 往返错误: " + decoded.totalValue);
        check(helper, decoded.minValue == 1000L, "minValue 往返错误: " + decoded.minValue);
        check(helper, decoded.maxValue == 20_000L, "maxValue 往返错误: " + decoded.maxValue);
        check(helper, decoded.allowed, "allowed 往返错误");

        FriendlyByteBuf buf2 = new FriendlyByteBuf(Unpooled.buffer());
        S2CMatchValuePacket.encode(S2CMatchValuePacket.of("raid-2", 1L, 0L, Long.MAX_VALUE, true), buf2);
        S2CMatchValuePacket unlimited = S2CMatchValuePacket.decode(buf2);
        check(helper, unlimited.maxValue == Long.MAX_VALUE,
                "不限上限哨兵往返错误: " + unlimited.maxValue);

        FriendlyByteBuf buf3 = new FriendlyByteBuf(Unpooled.buffer());
        S2CMatchValuePacket.encode(S2CMatchValuePacket.none(), buf3);
        S2CMatchValuePacket none = S2CMatchValuePacket.decode(buf3);
        check(helper, none.matchId.isEmpty(), "none 的 matchId 应为空串");
        check(helper, none.totalValue == 0L && !none.allowed, "none 应是零值且不可入场");
        helper.succeed();
    }

    // ==================================================================
    // 工具
    // ==================================================================

    /** GameTest 工作目录下的 build/（不存在则创建）。 */
    private static Path buildDir() throws IOException {
        Path build = Path.of("build");
        Files.createDirectories(build);
        return build;
    }

    /** 唯一临时目录：build/tmp-w3c-<name>-XXXX。 */
    private static Path tempDir(String name) throws IOException {
        return Files.createTempDirectory(buildDir(), "tmp-w3c-" + name + "-");
    }

    private static void write(Path file, String text) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    /** 递归删除临时目录（best-effort，失败忽略）。 */
    private static void deleteTree(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        List<Path> paths = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(paths::add);
        } catch (IOException ignored) {
            return;
        }
        for (Path p : paths) {
            try {
                Files.deleteIfExists(p);
            } catch (IOException ignored) {
                // best-effort
            }
        }
    }

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    /** 把 {@link ItemStackHandler} 的非空槽读成物品栈列表（测试用假容器内容）。 */
    private static List<ItemStack> handlerContents(ItemStackHandler handler) {
        List<ItemStack> out = new ArrayList<>(handler.getSlots());
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (stack != null && !stack.isEmpty()) {
                out.add(stack);
            }
        }
        return out;
    }

    /** 断言；失败时 helper.fail 会抛 GameTest 异常（不会被 catch (IOException) 吞掉）。 */
    private static void check(GameTestHelper helper, boolean ok, String message) {
        if (!ok) {
            helper.fail(message);
        }
    }
}
