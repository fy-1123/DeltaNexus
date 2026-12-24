package com.deltanexus.system.test;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.value.ItemValueService;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

import java.util.List;

/**
 * 物品价值 Lore 解析回归测试（0.6.0Beta / W7，需求 ⑰）。
 *
 * <p>覆盖 {@link ItemValueService#parseLoreValue(List, String)} 的纯逻辑分支，以及
 * {@link ItemValueService#loreUnitValue(ItemStack)} 对真实物品 NBT 的读取：</p>
 * <ul>
 *   <li>标准写法「关键字: 1,234」、全角冒号、{@code =} 分隔、{@code $}/{@code ¥} 前缀；</li>
 *   <li>{@code §} 颜色码与 {@code &} 伪码；关键字大小写不敏感、可自定义；</li>
 *   <li>负数 / 0 / NaN / 无分隔符 / 关键字嵌在句中 → 一律无效（返回 -1，交给下一道兜底）；</li>
 *   <li>物品 {@code display.Lore}（JSON 文本组件）→ {@link ItemValueService#loreUnitValue} 的端到端读取。</li>
 * </ul>
 *
 * <p><b>注册说明</b>：本类不依赖 {@code DeltaNexus} 构造器里手工加一行，而是自带
 * {@code @EventBusSubscriber} 在 {@link FMLCommonSetupEvent} 时自注册；
 * 若 Lead 更希望统一风格，可改为在 {@code DeltaNexus.java} 里加
 * {@code com.deltanexus.system.test.ItemValueLoreTests.register();} 并删掉本类的 EventBusSubscriber。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public class ItemValueLoreTests {

    /** 手工注册入口（与其它测试类保持同一风格；普通服务器注册无害，仅 GameTestServer 执行）。 */
    public static void register() {
        GameTestRegistry.register(ItemValueLoreTests.class);
    }

    /** 自注册：避免修改 {@code DeltaNexus.java}（该文件不在 W7-Web 的写入范围）。 */
    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        register();
    }

    // ==================================================================
    // 纯逻辑：parseLoreValue
    // ==================================================================

    /** A1) 标准写法 / 千分位 / 半角与全角冒号 / '=' 分隔 / 货币前缀。 */
    private void run_loreValueBasic(GameTestHelper helper) {
        check(helper, ItemValueService.parseLoreValue(List.of("价格: 1,234"), "价格") == 1234L,
                "「价格: 1,234」应解析为 1234");
        check(helper, ItemValueService.parseLoreValue(List.of("价格：1234"), "价格") == 1234L,
                "全角冒号应解析为 1234");
        check(helper, ItemValueService.parseLoreValue(List.of("价格 = 42"), "价格") == 42L,
                "'=' 分隔应解析为 42");
        check(helper, ItemValueService.parseLoreValue(List.of("价格: $ 5,000"), "价格") == 5000L,
                "'$' 前缀 + 空格应解析为 5000");
        check(helper, ItemValueService.parseLoreValue(List.of("价格: ¥7"), "价格") == 7L,
                "'¥' 前缀应解析为 7");
    }

    /** A2) 颜色码、&伪码、关键字大小写不敏感、自定义关键字、取第一条命中行。 */
    private void run_loreValueColorAndKeyword(GameTestHelper helper) {
        check(helper, ItemValueService.parseLoreValue(List.of("§6价格§r: §e2,500"), "价格") == 2500L,
                "§ 颜色码应被剥离后解析为 2500");
        check(helper, ItemValueService.parseLoreValue(List.of("&a价格&7: &f88"), "价格") == 88L,
                "& 伪颜色码应被剥离后解析为 88");
        check(helper, ItemValueService.parseLoreValue(List.of("价值: 9000"), "价值") == 9000L,
                "自定义关键字「价值」应解析为 9000");
        check(helper, ItemValueService.parseLoreValue(List.of("PRICE: 15"), "price") == 15L,
                "关键字大小写不敏感应解析为 15");
        check(helper, ItemValueService.parseLoreValue(
                        List.of("价格: 10", "价格: 20"), "价格") == 10L,
                "应取第一条命中行（10）");
    }

    /** A3) 无效行：负数、0、NaN、无分隔符、关键字嵌在句中、空输入。 */
    private void run_loreValueInvalid(GameTestHelper helper) {
        check(helper, ItemValueService.parseLoreValue(List.of("价格: -50"), "价格") == -1L,
                "负数应视为无效");
        check(helper, ItemValueService.parseLoreValue(List.of("价格: 0"), "价格") == -1L,
                "0 应视为无效");
        check(helper, ItemValueService.parseLoreValue(List.of("价格: NaN"), "价格") == -1L,
                "NaN 应视为无效");
        check(helper, ItemValueService.parseLoreValue(List.of("价格 1234"), "价格") == -1L,
                "缺少分隔符应视为无效");
        check(helper, ItemValueService.parseLoreValue(List.of("参考价格: 99"), "价格") == -1L,
                "关键字不在行首应视为无效");
        check(helper, ItemValueService.parseLoreValue(List.of("价格: 100"), null) == 100L,
                "keyword=null 应回退默认「价格」");
        check(helper, ItemValueService.parseLoreValue(List.of(), "价格") == -1L,
                "空 lore 应返回 -1");
        check(helper, ItemValueService.parseLoreValue(null, "价格") == -1L,
                "null lore 应返回 -1");
        check(helper, ItemValueService.parseLoreValue(java.util.Arrays.asList((String) null), "价格") == -1L,
                "null 行应跳过");
    }

    /** A4) 小数取整（截断）与下划线分隔符。 */
    private void run_loreValueDecimal(GameTestHelper helper) {
        check(helper, ItemValueService.parseLoreValue(List.of("价格: 1,234.75"), "价格") == 1234L,
                "小数应截断为 1234");
        check(helper, ItemValueService.parseLoreValue(List.of("价格: 1_000"), "价格") == 1000L,
                "下划线分隔应解析为 1000");
    }

    // ==================================================================
    // 端到端：物品 display.Lore → loreUnitValue
    // ==================================================================

    /** B1) 物品 NBT 的 display.Lore（JSON 文本组件）应被读取为价值。 */
    private void run_loreFromItemNbt(GameTestHelper helper) {
        ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(new ResourceLocation("minecraft:stone")));
        CompoundTag display = new CompoundTag();
        ListTag lore = new ListTag();
        lore.add(StringTag.valueOf("{\"text\":\"价格: 1,234\"}"));
        lore.add(StringTag.valueOf("{\"text\":\"随便一行说明\"}"));
        display.put("Lore", lore);
        stack.addTagElement("display", display);

        check(helper, ItemValueService.collectLoreLines(stack).size() == 2,
                "应收集到 2 行 lore，实际 " + ItemValueService.collectLoreLines(stack).size());
        check(helper, ItemValueService.loreUnitValue(stack) == 1234L,
                "物品 lore 应解析为 1234，实际 " + ItemValueService.loreUnitValue(stack));
    }

    /** B2) 无 lore / 空栈 / 无价格行 → -1（表示未命中，继续走交易行价与 default 兜底）。 */
    private void run_loreMissFallback(GameTestHelper helper) {
        ItemStack plain = new ItemStack(BuiltInRegistries.ITEM.get(new ResourceLocation("minecraft:dirt")));
        check(helper, ItemValueService.loreUnitValue(plain) == -1L,
                "无 lore 物品应返回 -1（未命中）");
        check(helper, ItemValueService.loreUnitValue(ItemStack.EMPTY) == -1L,
                "空栈应返回 -1");
        check(helper, ItemValueService.loreUnitValue(null) == -1L,
                "null 栈应返回 -1");
    }

    // ==================================================================
    // 工具
    // ==================================================================

    /** 断言：不满足即 fail（GameTest 会把消息写进报告）。 */
    private static void check(GameTestHelper helper, boolean ok, String message) {
        if (!ok) {
            helper.fail(message);
        }
    }

    // ---------------- 合并后的用例（精简 @GameTest 数量） ----------------

    /** 合并用例：loreValueBasic / loreValueColorAndKeyword / loreValueInvalid / loreValueDecimal（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void loreParseRules(GameTestHelper helper) {
        run_loreValueBasic(helper);
        run_loreValueColorAndKeyword(helper);
        run_loreValueInvalid(helper);
        run_loreValueDecimal(helper);
        helper.succeed();
    }

    /** 合并用例：loreFromItemNbt / loreMissFallback（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void loreFromNbtAndFallback(GameTestHelper helper) {
        run_loreFromItemNbt(helper);
        run_loreMissFallback(helper);
        helper.succeed();
    }
}
