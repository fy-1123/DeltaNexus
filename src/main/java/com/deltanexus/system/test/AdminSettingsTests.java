package com.deltanexus.system.test;

import com.deltanexus.system.config.ModConfig;
import com.deltanexus.system.network.packet.C2SBasicSettingsSavePacket;
import com.deltanexus.system.network.packet.C2STradeAdminActionPacket;
import com.deltanexus.system.network.packet.S2CBasicSettingsPacket;
import com.deltanexus.system.network.packet.S2CTradeAdminStatePacket;
import com.deltanexus.system.server.BasicSettingsService;
import com.deltanexus.system.server.TradeAdminService;
import com.deltanexus.system.trade.TradeConfig;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;

import java.util.List;

/**
 * 0.6.25 期「管理员编辑页」服务端快照测试：
 * {@link BasicSettingsService#snapshot} 反映 {@link ModConfig} 当前值，
 * {@link TradeAdminService#snapshot} 反映 {@link TradeConfig} 设置 / 分类 / 商品数与实时库存，
 * 且无权限 / 空输入一律拒绝。
 */
public final class AdminSettingsTests {

    public AdminSettingsTests() {
    }

    public static void register() {
        GameTestRegistry.register(AdminSettingsTests.class);
    }

    private static void check(GameTestHelper helper, boolean cond, String msg) {
        if (!cond) {
            helper.fail(msg);
        }
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void basicSnapshotReflectsConfig(GameTestHelper helper) {
        S2CBasicSettingsPacket on = BasicSettingsService.snapshot(true);
        check(helper, on.editable, "editable=true 的请求应回 editable=true");
        check(helper, ModConfig.currencyType().equals(on.currencyType),
                "快照 currencyType 应与 ModConfig 一致");
        check(helper, ModConfig.currencyScoreboard().equals(on.currencyScoreboard),
                "快照 currencyScoreboard 应与 ModConfig 一致");
        check(helper, ModConfig.priceLoreKeyword().equals(on.priceLoreKeyword),
                "快照 priceLoreKeyword 应与 ModConfig 一致");
        check(helper, (ModConfig.onlineMode() ? "online" : "offline").equals(on.manufactureMode),
                "快照 manufactureMode 应与 ModConfig 一致");
        check(helper, ModConfig.timeMultiplier() == on.timeMultiplier, "快照 timeMultiplier 不一致");
        check(helper, ModConfig.maxQueueSize() == on.maxQueueSize, "快照 maxQueueSize 不一致");
        check(helper, ModConfig.saveDebounceMs() == on.saveDebounceMs, "快照 saveDebounceMs 不一致");
        check(helper, ModConfig.warehouseRows() == on.warehouseRows, "快照 warehouseRows 不一致");
        check(helper, ModConfig.baseSlots() == on.baseSlots, "快照 baseSlots 不一致");
        check(helper, ModConfig.safeBoxWidth() == on.safeBoxWidth, "快照 safeBoxWidth 不一致");
        check(helper, ModConfig.safeBoxHeight() == on.safeBoxHeight, "快照 safeBoxHeight 不一致");
        check(helper, ModConfig.serverUiWhitelist().equals(on.uiWhitelist), "快照白名单应与 ModConfig 一致");

        S2CBasicSettingsPacket off = BasicSettingsService.snapshot(false);
        check(helper, !off.editable, "editable=false 的请求应回只读");
        check(helper, !BasicSettingsService.canEdit(null), "null 玩家不能编辑基本设置");

        boolean applied = BasicSettingsService.apply(null, new C2SBasicSettingsSavePacket(
                "scoreboard", "dummy", "¥", "offline", 1.0D, 1, 0, 1, 0, 1, 1, List.of()));
        check(helper, !applied, "null 玩家提交基本设置必须被拒绝");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 200)
    public void tradeSnapshotReflectsConfig(GameTestHelper helper) {
        TradeConfig cfg = TradeConfig.get();
        TradeConfig.Settings s = cfg.settings();
        S2CTradeAdminStatePacket on = TradeAdminService.snapshot(true);
        check(helper, on.editable, "snapshot(true) 应 editable=true");
        check(helper, !TradeAdminService.snapshot(false).editable, "snapshot(false) 应 editable=false");
        check(helper, on.multiplier == s.multiplier, "快照 multiplier 不一致");
        check(helper, on.feedRefreshIntervalS == s.feedRefreshIntervalS, "快照 feedRefreshIntervalS 不一致");
        check(helper, on.evalTimeoutMs == s.evalTimeoutMs, "快照 evalTimeoutMs 不一致");
        check(helper, on.sellEnabled == s.sellEnabled, "快照 sellEnabled 不一致");
        check(helper, on.refillAmount == s.refillAmount, "快照 refillAmount 不一致");
        check(helper, on.emptyRefillEnabled == s.emptyRefillEnabled, "快照 emptyRefillEnabled 不一致");
        check(helper, on.emptyRefillAmount == s.emptyRefillAmount, "快照 emptyRefillAmount 不一致");
        check(helper, on.timerRefillEnabled == s.timerRefillEnabled, "快照 timerRefillEnabled 不一致");
        check(helper, on.timerRefillAmount == s.timerRefillAmount, "快照 timerRefillAmount 不一致");
        check(helper, on.timerRefillIntervalS == s.timerRefillIntervalS, "快照 timerRefillIntervalS 不一致");
        check(helper, on.categories.size() == cfg.categoriesSnapshot().size(),
                "快照分类数应与 TradeConfig 一致");
        check(helper, on.goods.size() == cfg.goodsSnapshot().size(), "快照商品数应与 TradeConfig 一致");
        for (S2CTradeAdminStatePacket.Good g : on.goods) {
            if (!cfg.hasGood(g.id())) {
                helper.fail("快照里的商品不在配置中：" + g.id());
                return;
            }
            check(helper, cfg.good(g.id()).spec != null && cfg.good(g.id()).spec.item.equals(g.itemId()),
                    "快照商品 " + g.id() + " 的 itemId 不一致");
        }

        check(helper, !TradeAdminService.canEdit(null), "null 玩家不能编辑交易行");
        check(helper, !TradeAdminService.applyAction(null, new C2STradeAdminActionPacket(
                "", "", "", 0, 0.0D, false)), "空动作应返回 false");
        check(helper, !TradeAdminService.applyAction(null, new C2STradeAdminActionPacket(
                "stock_add", "", "", 0, 0.0D, false)), "stock_add 增量为 0 应返回 false");
        check(helper, !TradeAdminService.applyAction(null, new C2STradeAdminActionPacket(
                "good_remove", "__not_exist__", "", 0, 0.0D, false)), "移除不存在的商品应返回 false");
        helper.succeed();
    }
}
