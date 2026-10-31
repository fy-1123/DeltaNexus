package com.deltanexus.system.test;

import com.deltanexus.system.match.bomb.BombDefinition;
import com.deltanexus.system.match.bomb.BombItems;
import com.deltanexus.system.match.bomb.BombMatchInstance;
import com.deltanexus.system.match.bomb.BombPayloadParser;
import com.deltanexus.system.match.bomb.BombPlantPoints;
import com.deltanexus.system.match.bomb.BombPurchaseGuard;
import com.deltanexus.system.match.bomb.BombRoundPhase;
import com.deltanexus.system.match.bomb.BombService;
import com.deltanexus.system.match.bomb.BombShopService;
import com.deltanexus.system.network.packet.S2CBombShopPacket;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/**
 * 爆破世界侧服务 GameTest（0.6.0Beta W4-C）：验证 {@link BombPayloadParser} 的 payload
 * 三写法解析、{@link BombPurchaseGuard} 的六类拒绝原因、{@link BombShopService} 的限购纯逻辑、
 * {@link BombService} 的坐标/半径夹取与点位半径判定，以及 {@link BombItems} 的堆叠数约定。
 *
 * <p><b>为什么这些用例不启动战局</b>：W4-C 的世界效果（爆炸、传送、tick 进度）依赖真实玩家、
 * 维度与网络连接，GameTest 的假世界里无法稳定复现；因此本类只覆盖 W4-C 里<b>可纯逻辑验证</b>的
 * 接缝（解析/校验/夹取/限购/点位），需要真实玩家的路径（{@code tick/afterJoin/afterLeave/
 * requestPlant/setDefusing}）由 W4-B 状态机测试与人工联调覆盖——这也是任务描述里
 * 「纯逻辑 GameTest，不依赖真实世界」的既定口径。</p>
 *
 * <p>所有用例都不写真实 {@code config/}；{@link BombShopService} 的静态限购计数在每个用例
 * 结束前用 {@link BombShopService#clearForTests()} 清理，避免串味。</p>
 */
public final class BombServiceTests {

    public static void register() {
        GameTestRegistry.register(BombServiceTests.class);
    }

    // ------------------------------------------------------------------
    // BombPayloadParser：id / id[count] / id[count]{snbt}
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void payloadForms(GameTestHelper helper) {
        BombPayloadParser.Payload plain = BombPayloadParser.parse("minecraft:iron_sword");
        check(helper, plain != null, "纯 id 应解析成功");
        check(helper, "minecraft:iron_sword".equals(plain.itemId()), "itemId 不对：" + plain.itemId());
        check(helper, plain.count() == BombPayloadParser.MIN_COUNT, "缺省数量应为 1");
        check(helper, !plain.hasSnbt(), "纯 id 不应带 snbt");

        BombPayloadParser.Payload counted = BombPayloadParser.parse("minecraft:iron_sword[3]");
        check(helper, counted != null, "id[count] 应解析成功");
        check(helper, counted.count() == 3, "数量解析不对：" + counted.count());
        check(helper, !counted.hasSnbt(), "id[count] 不应带 snbt");

        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void payloadAllThreeForms(GameTestHelper helper) {
        BombPayloadParser.Payload payload = BombPayloadParser.parse("minecraft:iron_sword[2]{CustomModelData:7}");
        check(helper, payload != null, "三写法应解析成功");
        check(helper, "minecraft:iron_sword".equals(payload.itemId()), "itemId 不对：" + payload.itemId());
        check(helper, payload.count() == 2, "数量不对：" + payload.count());
        check(helper, payload.hasSnbt(), "应带 snbt");
        check(helper, "CustomModelData:7".equals(payload.snbt()), "snbt 不对：" + payload.snbt());

        BombPayloadParser.Payload emptySnbt = BombPayloadParser.parse("minecraft:paper{}");
        check(helper, emptySnbt != null && !emptySnbt.hasSnbt(), "空 snbt 应视为无 snbt");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void payloadInvalid(GameTestHelper helper) {
        check(helper, BombPayloadParser.parse(null) == null, "null 应返回 null");
        check(helper, BombPayloadParser.parse("") == null, "空串应返回 null");
        check(helper, BombPayloadParser.parse("   ") == null, "纯空白应返回 null");
        check(helper, BombPayloadParser.parse("bad id!") == null, "非法 id 应返回 null");
        check(helper, BombPayloadParser.parse("[5]") == null, "缺少物品 id 应返回 null");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void payloadCountClampAndToStack(GameTestHelper helper) {
        check(helper, BombPayloadParser.clampCount(0) == 1, "0 应夹到 1");
        check(helper, BombPayloadParser.clampCount(-5) == 1, "负数应夹到 1");
        check(helper, BombPayloadParser.clampCount(16) == 16, "16 不应变化");
        check(helper, BombPayloadParser.clampCount(99) == BombPayloadParser.MAX_COUNT, "超上限应夹到 64");

        ItemStack stack = BombPayloadParser.toStack(BombPayloadParser.parse("minecraft:iron_sword[3]"));
        check(helper, stack != null && !stack.isEmpty(), "原版物品应生成非空物品堆");
        check(helper, stack.getItem() == Items.IRON_SWORD, "物品类型不对：" + stack.getItem());
        // 剑的最大堆叠是 1，toStack 会按物品最大堆叠数二次夹取，因此这里应被夹到 1。
        check(helper, stack.getCount() == 1, "数量应按最大堆叠夹到 1：" + stack.getCount());

        ItemStack torches = BombPayloadParser.toStack(BombPayloadParser.parse("minecraft:torch[16]"));
        check(helper, torches != null && torches.getCount() == 16, "可堆叠物品数量应保留 16");

        check(helper, BombPayloadParser.toStack(null).isEmpty(), "null payload 应返回空堆");
        check(helper, BombPayloadParser.toStack(BombPayloadParser.parse("deltanexus:not_a_real_item")).isEmpty(),
                "不存在的物品应返回空堆");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // BombPurchaseGuard：六类拒绝原因
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void guardShopDisabledAndEntryLookup(GameTestHelper helper) {
        BombPurchaseGuard.Decision nullShop = BombPurchaseGuard.check(null, "ak", BombRoundPhase.PREP, 1000, 0);
        check(helper, nullShop.denied(), "null 商店应拒绝");
        check(helper, BombPurchaseGuard.REASON_SHOP_DISABLED.equals(nullShop.reasonKey()),
                "拒绝原因应为 shop_disabled：" + nullShop.reasonKey());

        BombDefinition.Shop disabledShop = shop(false, entry("ak", 300, 1));
        check(helper, BombPurchaseGuard.REASON_SHOP_DISABLED
                        .equals(BombPurchaseGuard.check(disabledShop, "ak", BombRoundPhase.PREP, 1000, 0).reasonKey()),
                "enabled=false 应为 shop_disabled");

        BombDefinition.Shop shop = shop(true, entry("ak", 300, 1));
        check(helper, BombPurchaseGuard.REASON_DISABLED_ENTRY
                        .equals(BombPurchaseGuard.check(shop, "  ", BombRoundPhase.PREP, 1000, 0).reasonKey()),
                "空白 id 应为 disabled_entry");
        check(helper, BombPurchaseGuard.REASON_UNKNOWN
                        .equals(BombPurchaseGuard.check(shop, "nope", BombRoundPhase.PREP, 1000, 0).reasonKey()),
                "未知条目应为 unknown");

        check(helper, BombPurchaseGuard.findEntry(shop, "ak") != null, "精确 id 应能找到条目");
        check(helper, BombPurchaseGuard.findEntry(shop, "AK") == null, "id 匹配应大小写敏感");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void guardPhase(GameTestHelper helper) {
        BombDefinition.Shop shop = shop(true, entry("ak", 300, 1));
        check(helper, BombPurchaseGuard.isBuyPhase(BombRoundPhase.PREP), "PREP 应为可购买阶段");
        check(helper, !BombPurchaseGuard.isBuyPhase(BombRoundPhase.ROUND), "ROUND 不应可购买");
        check(helper, !BombPurchaseGuard.isBuyPhase(BombRoundPhase.BOMB_PLANTED), "BOMB_PLANTED 不应可购买");

        check(helper, BombPurchaseGuard.REASON_PHASE
                        .equals(BombPurchaseGuard.check(shop, "ak", BombRoundPhase.ROUND, 1000, 0).reasonKey()),
                "非购买阶段应为 phase");
        check(helper, BombPurchaseGuard.REASON_PHASE
                        .equals(BombPurchaseGuard.check(shop, "ak", null, 1000, 0).reasonKey()),
                "null 阶段应为 phase");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void guardNoMoney(GameTestHelper helper) {
        BombDefinition.Shop shop = shop(true, entry("ak", 300, 1));
        check(helper, BombPurchaseGuard.REASON_NO_MONEY
                        .equals(BombPurchaseGuard.check(shop, "ak", BombRoundPhase.PREP, 299, 0).reasonKey()),
                "钱不足应为 no_money");
        check(helper, BombPurchaseGuard.REASON_NO_MONEY
                        .equals(BombPurchaseGuard.check(shop, "ak", BombRoundPhase.PREP, -50, 0).reasonKey()),
                "负余额应为 no_money");
        check(helper, BombPurchaseGuard.check(shop, "ak", BombRoundPhase.PREP, 300, 0).ok(),
                "钱刚好够应通过");

        BombDefinition.Shop free = shop(true, entry("flash", 0, 1));
        check(helper, BombPurchaseGuard.check(free, "flash", BombRoundPhase.PREP, 0, 0).ok(),
                "免费条目应通过");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void guardLimitAndUnlimited(GameTestHelper helper) {
        BombDefinition.Shop limited = shop(true, entry("smoke", 300, 2));
        check(helper, BombPurchaseGuard.REASON_LIMIT
                        .equals(BombPurchaseGuard.check(limited, "smoke", BombRoundPhase.PREP, 9999, 2).reasonKey()),
                "达到限购应为 limit");
        check(helper, BombPurchaseGuard.check(limited, "smoke", BombRoundPhase.PREP, 9999, 1).ok(),
                "未达限购应通过");

        BombDefinition.Shop unlimited = shop(true, entry("smoke", 300, 0));
        check(helper, BombPurchaseGuard.check(unlimited, "smoke", BombRoundPhase.PREP, 9999, 999).ok(),
                "limitPerRound=0 表示不限购");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void guardOk(GameTestHelper helper) {
        BombDefinition.Shop shop = shop(true, entry("ak", 300, 2));
        BombPurchaseGuard.Decision ok = BombPurchaseGuard.check(shop, "ak", BombRoundPhase.PREP, 5000, 1);
        check(helper, ok.ok(), "满足全部条件应通过");
        check(helper, BombPurchaseGuard.REASON_OK.equals(ok.reasonKey()), "通过原因应为 ok：" + ok.reasonKey());
        check(helper, !ok.denied(), "ok=true 时 denied 应为 false");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // BombShopService：限购纯逻辑
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void shopEntriesAndRemaining(GameTestHelper helper) {
        UUID playerId = UUID.randomUUID();
        BombDefinition.ShopEntry limited = entry("smoke", 300, 2);
        BombDefinition.ShopEntry unlimited = entry("ak", 2700, 0);
        BombDefinition.Shop disabledShop = shop(false, limited);

        check(helper, BombShopService.entriesFor(null, playerId).isEmpty(), "null 商店应返回空列表");
        check(helper, BombShopService.entriesFor(disabledShop, playerId).isEmpty(), "禁用商店应返回空列表");

        BombDefinition.Shop shop = shop(true, limited, unlimited);
        List<S2CBombShopPacket.Entry> entries = BombShopService.entriesFor(shop, playerId);
        check(helper, entries.size() == 2, "应返回 2 个条目，实际 " + entries.size());
        check(helper, "smoke".equals(entries.get(0).id()), "条目顺序应保持配置顺序");
        check(helper, entries.get(0).remaining() == 2, "限购 2 初始剩余应为 2");
        check(helper, entries.get(1).remaining() == -1, "不限购剩余应为 -1");

        check(helper, BombShopService.remainingFor(limited, playerId) == 2, "remainingFor 限购初始应为 2");
        check(helper, BombShopService.remainingFor(unlimited, playerId) == -1, "remainingFor 不限应为 -1");
        check(helper, BombShopService.remainingFor(null, playerId) == -1, "null 条目应为 -1");
        check(helper, BombShopService.boughtCount(playerId, "smoke") == 0, "未购买时计数应为 0");
        check(helper, BombShopService.boughtCount(null, "smoke") == 0, "null 玩家计数应为 0");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void shopRoundReset(GameTestHelper helper) {
        UUID playerId = UUID.randomUUID();
        BombShopService.resetRound();
        BombShopService.resetRound(playerId);
        check(helper, BombShopService.boughtCount(playerId, "smoke") == 0, "重置后计数应为 0");

        BombDefinition definition = BombDefinition.factoryDefault("site_w4c_test", true);
        BombMatchInstance instance = new BombMatchInstance(definition, 1_000L);
        BombShopService.onRoundStart(instance);
        check(helper, BombShopService.boughtCount(playerId, "smoke") == 0, "回合开始后计数应为 0");
        BombShopService.clearForTests();
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // BombItems：堆叠数约定（c4 16 / pliers 1）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void bombItemsStackSizes(GameTestHelper helper) {
        check(helper, BombItems.C4.isPresent(), "C4 物品未注册（Lead 需在 DeltaNexus 构造器调用 BombItems.register）");
        check(helper, BombItems.PLIERS.isPresent(), "拆弹钳物品未注册");
        if (!BombItems.C4.isPresent() || !BombItems.PLIERS.isPresent()) {
            helper.succeed();
            return;
        }
        check(helper, new ItemStack(BombItems.C4.get()).getMaxStackSize() == 16, "C4 最大堆叠应为 16");
        check(helper, new ItemStack(BombItems.PLIERS.get()).getMaxStackSize() == 1, "拆弹钳最大堆叠应为 1");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // BombService：坐标/半径夹取与点位判定（纯逻辑）
    // ------------------------------------------------------------------

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void explosionClamps(GameTestHelper helper) {
        check(helper, close(BombService.clampExplosionRadius(Float.NaN), BombService.DEFAULT_EXPLOSION_RADIUS),
                "NaN 半径应回退默认值");
        check(helper, close(BombService.clampExplosionRadius(Float.POSITIVE_INFINITY),
                        BombService.DEFAULT_EXPLOSION_RADIUS),
                "Infinity 半径应回退默认值");
        check(helper, close(BombService.clampExplosionRadius(0.0F), BombService.MIN_EXPLOSION_RADIUS),
                "0 半径应夹到下限");
        check(helper, close(BombService.clampExplosionRadius(99.0F), BombService.MAX_EXPLOSION_RADIUS),
                "超大半径应夹到上限");
        check(helper, close(BombService.clampExplosionRadius(4.0F), 4.0F), "正常半径不应变化");

        check(helper, close(BombService.clampExplosionCoordinate(Double.NaN), 0.0D), "NaN 坐标应为 0");
        check(helper, close(BombService.clampExplosionCoordinate(1.0E9D), BombService.MAX_COORDINATE),
                "超大坐标应夹到 +3e7");
        check(helper, close(BombService.clampExplosionCoordinate(-1.0E9D), -BombService.MAX_COORDINATE),
                "超小坐标应夹到 -3e7");
        check(helper, close(BombService.clampExplosionCoordinate(12.5D), 12.5D), "正常坐标不应变化");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void plantZoneRadius(GameTestHelper helper) {
        check(helper, BombService.withinPlantZone(0, 64, 0, null, 5.0D), "未配置点位组应不限制");
        check(helper, BombService.withinPlantZone(0, 64, 0, List.of(), 5.0D), "空点位组应不限制");

        List<Vec3> points = List.of(new Vec3(0.5D, 64.0D, 0.5D));
        check(helper, BombService.withinPlantZone(0.5D, 64.0D, 0.5D, points, 5.0D), "点位内应通过");
        check(helper, BombService.withinPlantZone(3.5D, 64.0D, 0.5D, points, 5.0D), "半径内应通过");
        check(helper, !BombService.withinPlantZone(10.0D, 64.0D, 0.5D, points, 5.0D), "半径外应拒绝");
        check(helper, !BombService.withinPlantZone(0.5D, 70.0D, 0.5D, points, 5.0D), "纵向超出应拒绝");
        check(helper, BombService.withinPlantZone(0.5D, 64.0D, 0.5D, points, 0.0D),
                "radius<=0 应按 0.1 处理，同点应通过");
        check(helper, !BombService.withinPlantZone(0.5D, 64.0D, 0.75D, points, 0.0D),
                "radius<=0 时离开 0.25 格应拒绝");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static BombDefinition.Shop shop(boolean enabled, BombDefinition.ShopEntry... entries) {
        return new BombDefinition.Shop(enabled, List.of(entries));
    }

    private static BombDefinition.ShopEntry entry(String id, int price, int limitPerRound) {
        return new BombDefinition.ShopEntry(id, "minecraft:paper",
                BombDefinition.ShopEntry.Kind.ITEM, "minecraft:paper", price, limitPerRound);
    }

    private static boolean close(double actual, double expected) {
        return Math.abs(actual - expected) < 0.0001D;
    }

    private static void check(GameTestHelper helper, boolean ok, String message) {
        if (!ok) {
            helper.fail(message);
        }
    }
}
