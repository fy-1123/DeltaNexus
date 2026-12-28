package com.deltanexus.system.test;

import java.util.List;

import com.deltanexus.system.network.packet.S2CToolPanelPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket.Option;
import com.deltanexus.system.extract.ExtractNames;
import com.deltanexus.system.tool.ToolSelectKinds;
import com.deltanexus.system.tool.ToolSelectionService;

import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.network.FriendlyByteBuf;

/**
 * 工具选择界面的「选项列表构造」与 kind 表测试（0.6.0Beta W12）。
 *
 * <p>覆盖：{@link ToolSelectKinds} 的取值区间/唯一性/中间步骤判定、
 * 自动点位 id 生成（{@link ToolSelectionService#uniquePointId}）、
 * 选项列表构造（{@link ToolSelectionService#idOptions}：排序 + 前缀 + 跳过空白），
 * 以及「新增 kind 能原样穿过 {@link S2CToolSelectOptionsPacket} 编解码」——
 * 这条最要紧：kind 一旦被旧包夹断，服务端推了界面但客户端拿不到，整条交互就哑了。</p>
 *
 * <p><b>纪律</b>：不 {@code new Item(...)} / {@code new Block(...)}，不写盘。</p>
 */
public final class ToolSelectTests {

    /** 注册到 GameTest 框架（由 {@code DeltaNexus} 构造器统一调用）。 */
    public static void register() {
        GameTestRegistry.register(ToolSelectTests.class);
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    // ------------------------------------------------------------------
    // kind 表
    // ------------------------------------------------------------------

    private void run_kindValuesAreDistinctAndExtended(GameTestHelper helper) {
        try {
            int[] kinds = {
                    ToolSelectKinds.KIND_EXTRACT_EDIT,
                    ToolSelectKinds.KIND_EXTRACT_SHAPE,
                    ToolSelectKinds.KIND_EXTRACT_REQUIREMENT,
                    ToolSelectKinds.KIND_EXTRACT_TIME,
                    ToolSelectKinds.KIND_SPAWNER_MODE,
                    ToolSelectKinds.KIND_RULE_DIM,
                    ToolSelectKinds.KIND_RULE_FEATURE,
                    ToolSelectKinds.KIND_TELEPORT,
                    ToolSelectKinds.KIND_LOOT_ROLL,
                    ToolSelectKinds.KIND_DOOR_CARD,
                    ToolSelectKinds.KIND_EXTRACT_RAID,
                    ToolSelectKinds.KIND_EXTRACT_SETTLEMENT,
                    ToolSelectKinds.KIND_EXTRACT_PROBABILITY,
                    ToolSelectKinds.KIND_EXTRACT_MAX_OPENS,
                    ToolSelectKinds.KIND_EXTRACT_ENABLED,
            };
            check(helper, kinds.length == ToolSelectKinds.count(),
                    "count() 应等于新增 kind 数量 " + kinds.length);
            java.util.Set<Integer> seen = new java.util.HashSet<>();
            for (int kind : kinds) {
                check(helper, kind > S2CToolSelectOptionsPacket.KIND_RESERVED_5,
                        "新 kind 必须大于 W11 的 5 号空洞（避免与旧 kind 撞车）：" + kind);
                check(helper, ToolSelectKinds.isExtended(kind), "kind " + kind + " 应被识别为扩展 kind");
                check(helper, seen.add(kind), "kind 重复：" + kind);
            }
            check(helper, !ToolSelectKinds.isExtended(S2CToolSelectOptionsPacket.KIND_LOOT_TABLE),
                    "W11 的 KIND_LOOT_TABLE 不应被当成扩展 kind");
            check(helper, !ToolSelectKinds.isExtended(S2CToolSelectOptionsPacket.KIND_RESERVED_5),
                    "W11 的 5 号空洞不应被当成扩展 kind");
        } catch (Exception e) {
            helper.fail("kindValuesAreDistinctAndExtended: " + e);
        }
    }

    private void run_intermediateKinds(GameTestHelper helper) {
        try {
            check(helper, ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_EXTRACT_EDIT),
                    "撤离点编辑菜单选中后应还能继续（形状/需求/时间）");
            check(helper, ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_EXTRACT_SHAPE),
                    "形状选完应回到编辑菜单");
            check(helper, ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_EXTRACT_REQUIREMENT),
                    "需求选完应回到编辑菜单");
            check(helper, ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_EXTRACT_TIME),
                    "时间选完应回到编辑菜单");
            check(helper, ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_RULE_DIM),
                    "世界规则棒选完维度还要选功能");
            check(helper, ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_EXTRACT_RAID),
                    "选完所属战局应继续选撤离点");
            check(helper, ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_EXTRACT_SETTLEMENT),
                    "结算方式选完应回到编辑菜单");
            check(helper, ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_EXTRACT_PROBABILITY),
                    "概率选完应回到编辑菜单");
            check(helper, ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_EXTRACT_MAX_OPENS),
                    "开启次数选完应回到编辑菜单");
            check(helper, ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_EXTRACT_ENABLED),
                    "启用开关选完应留在标签页面板");

            check(helper, !ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_SPAWNER_MODE),
                    "刷兵录入模式选完就结束（不需要再推列表）");
            check(helper, !ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_RULE_FEATURE),
                    "功能选完切换并结束");
            check(helper, !ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_TELEPORT),
                    "传送点选完就传送并结束");
            check(helper, !ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_LOOT_ROLL),
                    "战利品表选完就试抽并结束");
            check(helper, !ToolSelectKinds.isIntermediate(S2CToolSelectOptionsPacket.KIND_EXTRACT),
                    "W11 的 KIND_EXTRACT 不是中间步骤");
        } catch (Exception e) {
            helper.fail("intermediateKinds: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 自动 id
    // ------------------------------------------------------------------

    private void run_uniquePointId(GameTestHelper helper) {
        try {
            check(helper, "extract_1".equals(ToolSelectionService.uniquePointId(List.of(), "extract_")),
                    "空集合应生成 extract_1");
            check(helper, "extract_1".equals(ToolSelectionService.uniquePointId(null, "extract_")),
                    "null 集合应按空处理");
            check(helper, "extract_3".equals(
                            ToolSelectionService.uniquePointId(List.of("extract_1", "extract_2"), "extract_")),
                    "已有 1、2 应生成 extract_3");
            check(helper, "extract_2".equals(
                            ToolSelectionService.uniquePointId(List.of("extract_1", "extract_3"), "extract_")),
                    "缺口应补 extract_2（从 1 起第一个空位）");
            check(helper, "extract_3".equals(
                            ToolSelectionService.uniquePointId(List.of("extract_1", "extract_2", "other"), "extract_")),
                    "无关 id 不应影响编号（1、2 已占用 → 3）");
            check(helper, "extract_1".equals(ToolSelectionService.uniquePointId(List.of(), null)),
                    "null 前缀应回退到 extract_");
            check(helper, "extract_1".equals(ToolSelectionService.uniquePointId(List.of(), "   ")),
                    "空白前缀应回退到 extract_");
            check(helper, "site_b_1".equals(
                            ToolSelectionService.uniquePointId(List.of("site_a"), " site_b_ ")),
                    "前缀首尾空白应去掉");
        } catch (Exception e) {
            helper.fail("uniquePointId: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 选项列表构造
    // ------------------------------------------------------------------

    private void run_optionListConstruction(GameTestHelper helper) {
        try {
            List<Option> options = ToolSelectionService.idOptions(
                    List.of("warehouse", "trade", "gear"), "gui.dn.tool.feature.");
            check(helper, options.size() == 3, "应生成 3 个选项");
            check(helper, "gear".equals(options.get(0).id()), "选项应按 id 字典序排序，首项应为 gear");
            check(helper, "trade".equals(options.get(1).id()), "第二项应为 trade");
            check(helper, "warehouse".equals(options.get(2).id()), "第三项应为 warehouse");
            check(helper, "gui.dn.tool.feature.gear".equals(options.get(0).labelKey()),
                    "labelKey 应为 前缀 + id");

            List<Option> noPrefix = ToolSelectionService.idOptions(List.of("b", "a"), null);
            check(helper, noPrefix.size() == 2, "无前缀也应生成选项");
            check(helper, "".equals(noPrefix.get(0).labelKey()), "无前缀时 labelKey 应为空（客户端显示 id）");

            List<Option> blank = ToolSelectionService.idOptions(List.of("ok", "  ", ""), "p.");
            check(helper, blank.size() == 1, "空白 id 应被跳过，实际 " + blank.size());
            check(helper, ToolSelectionService.idOptions(null, "p.").isEmpty(), "null 集合应返回空表");
            check(helper, ToolSelectionService.idOptions(List.of(), "p.").isEmpty(), "空集合应返回空表");

            // 28期反馈：数值输入选项 / 概率 / 次数解析
            String num = ToolSelectionService.numberOption("warmup", 0, 0, 86400);
            check(helper, "num:warmup:0:0:86400".equals(num), "numberOption 格式不对：" + num);
            check(helper, ToolSelectionService.isNumberOption(num), "num: 前缀应被识别为数值选项");
            check(helper, !ToolSelectionService.isNumberOption("warmup"), "普通选项不应被当成数值选项");
            check(helper, !ToolSelectionService.isNumberOption(null), "null 不应被当成数值选项");

            Double p35 = ToolSelectionService.parseProbabilityValue("probability=35");
            check(helper, p35 != null && Math.abs(p35 - 0.35D) < 1e-9, "probability=35 应解析为 0.35，实际 " + p35);
            Double p0 = ToolSelectionService.parseProbabilityValue("probability=0");
            check(helper, p0 != null && p0 == 0.0D, "probability=0 应解析为 0");
            Double pLegacy = ToolSelectionService.parseProbabilityValue("0.75");
            check(helper, pLegacy != null && Math.abs(pLegacy - 0.75D) < 1e-9, "旧小数 0.75 应继续被接受");
            check(helper, ToolSelectionService.parseProbabilityValue("probability=101") == null,
                    "probability=101 越界应拒绝");
            check(helper, ToolSelectionService.parseProbabilityValue("abc") == null, "非数字概率应拒绝");
            check(helper, ToolSelectionService.parseProbabilityValue("1.5") == null, "大于 1 的小数应拒绝");
            check(helper, ToolSelectionService.parseProbabilityValue("-1") == null, "负概率应拒绝");

            check(helper, ToolSelectionService.parseMaxOpensValue("maxopens=5") == 5,
                    "maxopens=5 应解析为 5");
            Integer m0 = ToolSelectionService.parseMaxOpensValue("0");
            check(helper, m0 != null && m0 == 0, "0 应解析为不限次数");
            check(helper, ToolSelectionService.parseMaxOpensValue("maxopens=100") == null,
                    "超过上限应拒绝");
            check(helper, ToolSelectionService.parseMaxOpensValue("-1") == null, "负数次数应拒绝");
            check(helper, ToolSelectionService.parseMaxOpensValue("abc") == null, "非数字次数应拒绝");

            // 28期反馈：撤离点可读名（display_name 等于 id 时按「撤离点 N」兜底）
            check(helper, "撤离点 1".equals(ExtractNames.readable(null, "extract_1")),
                    "缺省名应兜底为「撤离点 1」，实际 " + ExtractNames.readable(null, "extract_1"));
            check(helper, "撤离点 1".equals(ExtractNames.readable("extract_1", "extract_1")),
                    "display_name 与 id 相同时应兜底为「撤离点 1」");
            check(helper, "下水道".equals(ExtractNames.readable("下水道", "gate_a")),
                    "配置了中文名应原样显示");
            check(helper, "撤离点 east_gate".equals(ExtractNames.readable("", "east_gate")),
                    "非 extract_ 前缀 id 也应带「撤离点」");
            check(helper, "".equals(ExtractNames.readable(null, "")), "空 id 应返回空串");
        } catch (Exception e) {
            helper.fail("optionListConstruction: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 新 kind 穿过旧包的编解码
    // ------------------------------------------------------------------

    private void run_extendedKindSurvivesPacket(GameTestHelper helper) {
        try {
            List<Option> options = List.of(
                    new Option("shape", "gui.dn.tool.option.shape"),
                    new Option("done", "gui.dn.tool.option.done"));
            S2CToolSelectOptionsPacket packet = new S2CToolSelectOptionsPacket(
                    ToolSelectKinds.KIND_EXTRACT_EDIT, 0, "gui.dn.tool.select.extract.edit",
                    "extract_1", options);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            S2CToolSelectOptionsPacket.encode(packet, buf);
            S2CToolSelectOptionsPacket decoded = S2CToolSelectOptionsPacket.decode(buf);
            check(helper, decoded.kind() == ToolSelectKinds.KIND_EXTRACT_EDIT,
                    "扩展 kind 应原样往返，实际 " + decoded.kind());
            check(helper, decoded.hand() == 0, "hand 应原样往返");
            check(helper, "extract_1".equals(decoded.current()), "current 应原样往返");
            check(helper, decoded.options().size() == 2, "选项数量应往返");
            check(helper, "shape".equals(decoded.options().get(0).id()), "选项 id 应往返");
            check(helper, "gui.dn.tool.option.shape".equals(decoded.options().get(0).labelKey()),
                    "选项 labelKey 应往返");
            // B13-A 后 W11 那侧不再有中间步骤，全部由 ToolSelectKinds 兜住
            check(helper, !decoded.isIntermediate(), "旧包的 isIntermediate 不应误判扩展 kind");
            check(helper, ToolSelectKinds.isIntermediate(decoded.kind()),
                    "ToolSelectKinds 应把扩展 kind 认成中间步骤");
            buf.release();
        } catch (Exception e) {
            helper.fail("extendedKindSurvivesPacket: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 32期：标签页面板包编解码
    // ------------------------------------------------------------------

    private void run_panelPacketRoundTrip(GameTestHelper helper) {
        try {
            List<S2CToolPanelPacket.Tab> tabs = List.of(
                    new S2CToolPanelPacket.Tab("point", "gui.dn.tool.tab.point",
                            S2CToolSelectOptionsPacket.KIND_EXTRACT, "extract_1", List.of(
                                    new Option("extract_1", "extract_1", ""),
                                    new Option("new", "gui.dn.tool.option.new_extract", ""))),
                    new S2CToolPanelPacket.Tab("enabled", "gui.dn.tool.tab.enabled",
                            ToolSelectKinds.KIND_EXTRACT_ENABLED, "on", List.of(
                                    new Option("on", "gui.dn.tool.enabled.on", "gui.dn.tool.enabled.on"),
                                    new Option("off", "gui.dn.tool.enabled.off", "gui.dn.tool.enabled.off"))));
            S2CToolPanelPacket packet = new S2CToolPanelPacket(1, "gui.dn.tool.panel.extract",
                    "extract_1 · 矩形 · 10s", "enabled", tabs);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            S2CToolPanelPacket.encode(packet, buf);
            S2CToolPanelPacket decoded = S2CToolPanelPacket.decode(buf);
            check(helper, decoded.hand() == 1, "hand 应原样往返，实际 " + decoded.hand());
            check(helper, "gui.dn.tool.panel.extract".equals(decoded.titleKey()), "titleKey 应原样往返");
            check(helper, "extract_1 · 矩形 · 10s".equals(decoded.summary()), "summary 应原样往返");
            check(helper, "enabled".equals(decoded.activeTab()), "activeTab 应原样往返");
            check(helper, decoded.tabCount() == 2, "标签页数量应往返，实际 " + decoded.tabCount());
            S2CToolPanelPacket.Tab first = decoded.tabs().get(0);
            check(helper, "point".equals(first.id()), "第一页 id 应往返");
            check(helper, S2CToolSelectOptionsPacket.KIND_EXTRACT == first.kind(), "第一页 kind 应往返");
            check(helper, "extract_1".equals(first.current()), "第一页 current 应往返");
            check(helper, first.options().size() == 2, "第一页选项数量应往返");
            check(helper, "new".equals(first.options().get(1).id()), "选项 id 应往返");
            check(helper, "gui.dn.tool.option.new_extract".equals(first.options().get(1).labelKey()),
                    "选项 labelKey 应往返");
            S2CToolPanelPacket.Tab second = decoded.tab("enabled");
            check(helper, second != null, "按 id 应能找到 enabled 页");
            check(helper, second != null && ToolSelectKinds.KIND_EXTRACT_ENABLED == second.kind(),
                    "第二页 kind 应往返");
            check(helper, second != null && "gui.dn.tool.enabled.on".equals(second.options().get(0).value()),
                    "选项 value 应往返");
            // 防御：超长/空/找不到的 id 不炸
            check(helper, decoded.tab(null) == null && decoded.tab("nope") == null,
                    "找不到的标签页应返回 null");
            S2CToolPanelPacket empty = new S2CToolPanelPacket(0, null, null, null, null);
            check(helper, empty.tabCount() == 0 && "".equals(empty.titleKey())
                    && "".equals(empty.summary()) && "".equals(empty.activeTab()),
                    "null 字段应归一化为空");
            buf.release();
        } catch (Exception e) {
            helper.fail("panelPacketRoundTrip: " + e);
        }
    }

    // ---------------- 合并后的用例（精简 @GameTest 数量） ----------------

    /** 合并用例：kindValuesAreDistinctAndExtended / intermediateKinds（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void toolKinds(GameTestHelper helper) {
        run_kindValuesAreDistinctAndExtended(helper);
        run_intermediateKinds(helper);
        helper.succeed();
    }

    /** 合并用例：uniquePointId / optionListConstruction / extendedKindSurvivesPacket（断言原样保留，只是少开几次测试）。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void toolOptionsAndPackets(GameTestHelper helper) {
        run_uniquePointId(helper);
        run_optionListConstruction(helper);
        run_extendedKindSurvivesPacket(helper);
        run_panelPacketRoundTrip(helper);
        helper.succeed();
    }
}
