package com.deltanexus.system.test;

import java.util.ArrayList;
import java.util.List;

import com.deltanexus.system.extract.ExtractNames;
import com.deltanexus.system.network.packet.C2SToolFormActionPacket;
import com.deltanexus.system.network.packet.C2SToolFormActionPacket.Pair;
import com.deltanexus.system.network.packet.S2CToolFormPacket;
import com.deltanexus.system.network.packet.S2CToolFormPacket.Field;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket.Option;
import com.deltanexus.system.tool.ToolFormService;
import com.deltanexus.system.tool.ToolSelectKinds;
import com.deltanexus.system.tool.ToolSelectionService;

import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.network.FriendlyByteBuf;

/**
 * 配置辅助物品界面的「选项 / 表单 / 网络包」测试（W12 起，33 期改为单页表单）。
 *
 * <p>覆盖：{@link ToolSelectKinds} 取值与中间步骤判定、自动点位 id 生成
 * （{@link ToolSelectionService#uniquePointId}）、选项列表构造（{@link ToolSelectionService#idOptions}）、
 * 33 期单页表单数据包 {@link S2CToolFormPacket} 与动作包 {@link C2SToolFormActionPacket} 的
 * 编解码往返、以及表单数值解析（{@link ToolFormService#parseInt} / {@link ToolFormService#parseBool}）。</p>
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
                    ToolSelectKinds.KIND_DOOR_CARD,
            };
            check(helper, kinds.length == ToolSelectKinds.count(),
                    "count() 应等于仍在用的 kind 数量 " + kinds.length);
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
            check(helper, !ToolSelectKinds.isIntermediate(ToolSelectKinds.KIND_DOOR_CARD),
                    "门卡选完直接写目标并结束");
            check(helper, !ToolSelectKinds.isIntermediate(S2CToolSelectOptionsPacket.KIND_RAID),
                    "W11 的 KIND_RAID 不是中间步骤");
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
    // 选项列表构造 + 表单解析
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

            // 33期：表单数值 / 开关解析
            check(helper, Integer.valueOf(30).equals(ToolFormService.parseInt("30", 0, 100)),
                    "30 应在 0..100 内");
            check(helper, ToolFormService.parseInt("100", 0, 100) == 100, "边界 100 应接受");
            check(helper, ToolFormService.parseInt("101", 0, 100) == null, "101 应越界拒绝");
            check(helper, ToolFormService.parseInt("-1", 0, 100) == null, "负数应拒绝");
            check(helper, ToolFormService.parseInt("abc", 0, 100) == null, "非数字应拒绝");
            check(helper, ToolFormService.parseInt("  5 ", 0, 10) == 5, "首尾空白应去掉");
            check(helper, ToolFormService.parseInt("", 0, 10) == null, "空串应拒绝");
            check(helper, ToolFormService.parseInt(null, 0, 10) == null, "null 应拒绝");
            check(helper, Boolean.TRUE.equals(ToolFormService.parseBool("true")), "true 应解析为开");
            check(helper, Boolean.FALSE.equals(ToolFormService.parseBool("FALSE")), "FALSE 应解析为关");
            check(helper, Boolean.TRUE.equals(ToolFormService.parseBool("on")), "on 应解析为开");
            check(helper, ToolFormService.parseBool("maybe") == null, "无法识别的开关文本应拒绝");
        } catch (Exception e) {
            helper.fail("optionListConstruction: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 扩展 kind 穿过选项包编解码
    // ------------------------------------------------------------------

    private void run_extendedKindSurvivesPacket(GameTestHelper helper) {
        try {
            List<Option> options = List.of(
                    new Option("a", "gui.dn.tool.option.shape"),
                    new Option("b", "gui.dn.tool.option.done"));
            S2CToolSelectOptionsPacket packet = new S2CToolSelectOptionsPacket(
                    ToolSelectKinds.KIND_DOOR_CARD, 0, "gui.dn.tool.select.door_card",
                    "card_1", options);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            S2CToolSelectOptionsPacket.encode(packet, buf);
            S2CToolSelectOptionsPacket decoded = S2CToolSelectOptionsPacket.decode(buf);
            check(helper, decoded.kind() == ToolSelectKinds.KIND_DOOR_CARD,
                    "扩展 kind 应原样往返，实际 " + decoded.kind());
            check(helper, decoded.hand() == 0, "hand 应原样往返");
            check(helper, "card_1".equals(decoded.current()), "current 应原样往返");
            check(helper, decoded.options().size() == 2, "选项数量应往返");
            check(helper, "a".equals(decoded.options().get(0).id()), "选项 id 应往返");
            check(helper, "gui.dn.tool.option.shape".equals(decoded.options().get(0).labelKey()),
                    "选项 labelKey 应往返");
            check(helper, !decoded.isIntermediate(), "旧包的 isIntermediate 不应误判扩展 kind");
            check(helper, !ToolSelectKinds.isIntermediate(decoded.kind()), "单列表选择不再是中间步骤");
            buf.release();
        } catch (Exception e) {
            helper.fail("extendedKindSurvivesPacket: " + e);
        }
    }

    // ------------------------------------------------------------------
    // 33期：单页表单包编解码
    // ------------------------------------------------------------------

    private void run_formPacketRoundTrip(GameTestHelper helper) {
        try {
            List<Field> fields = List.of(
                    Field.select("point", 4, "gui.dn.tool.form.field.point", "extract_1", List.of(
                            new Option("extract_1", "撤离点 1", ""),
                            new Option("@new", "gui.dn.tool.option.new_extract", ""))),
                    Field.text("maxopens", 4, "gui.dn.tool.form.field.maxopens", "3"),
                    Field.toggle("enabled", 4, "gui.dn.tool.form.field.enabled", true),
                    Field.button("save", 2, "gui.dn.tool.form.btn.save", S2CToolFormPacket.STYLE_ACCENT),
                    Field.info("region", 2, "gui.dn.tool.form.field.region", "方形 0,64,0 → 10,67,10"));
            S2CToolFormPacket packet = new S2CToolFormPacket(1, ToolFormService.FORM_EXTRACT,
                    "gui.dn.tool.panel.extract", "msg.dn.tool.form.saved", "", fields);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            S2CToolFormPacket.encode(packet, buf);
            S2CToolFormPacket decoded = S2CToolFormPacket.decode(buf);
            check(helper, decoded.hand() == 1, "hand 应原样往返");
            check(helper, ToolFormService.FORM_EXTRACT.equals(decoded.formId()), "formId 应原样往返");
            check(helper, "gui.dn.tool.panel.extract".equals(decoded.titleKey()), "titleKey 应原样往返");
            check(helper, "msg.dn.tool.form.saved".equals(decoded.statusKey()), "statusKey 应原样往返");
            check(helper, decoded.fieldCount() == 5, "字段数量应往返，实际 " + decoded.fieldCount());
            Field point = decoded.field("point");
            check(helper, point != null && point.type() == S2CToolFormPacket.TYPE_SELECT,
                    "point 应还原为下拉框");
            check(helper, point != null && point.options().size() == 2, "下拉选项应往返");
            check(helper, point != null && "extract_1".equals(point.value()), "下拉当前值应往返");
            Field enabled = decoded.field("enabled");
            check(helper, enabled != null && "true".equals(enabled.value()), "开关值应往返");
            Field save = decoded.field("save");
            check(helper, save != null && save.style() == S2CToolFormPacket.STYLE_ACCENT
                    && save.span() == 2, "按钮样式与跨度应往返");
            check(helper, decoded.field(null) == null && decoded.field("nope") == null,
                    "找不到的字段应返回 null");
            S2CToolFormPacket empty = new S2CToolFormPacket(0, null, null, null, null, null);
            check(helper, empty.fieldCount() == 0 && "".equals(empty.formId())
                    && "".equals(empty.titleKey()) && "".equals(empty.statusKey()),
                    "null 字段应归一化为空");
            buf.release();
        } catch (Exception e) {
            helper.fail("formPacketRoundTrip: " + e);
        }
    }

    private void run_formActionPacketRoundTrip(GameTestHelper helper) {
        try {
            List<Pair> values = new ArrayList<>();
            values.add(new Pair("warmup", "0"));
            values.add(new Pair("probability", "35"));
            C2SToolFormActionPacket packet = new C2SToolFormActionPacket(1, ToolFormService.FORM_EXTRACT,
                    C2SToolFormActionPacket.ACTION_SAVE, "", "", values);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            C2SToolFormActionPacket.encode(packet, buf);
            C2SToolFormActionPacket decoded = C2SToolFormActionPacket.decode(buf);
            check(helper, decoded.hand == 1, "hand 应往返");
            check(helper, ToolFormService.FORM_EXTRACT.equals(decoded.formId), "formId 应往返");
            check(helper, C2SToolFormActionPacket.ACTION_SAVE.equals(decoded.action), "action 应往返");
            check(helper, decoded.values.size() == 2, "文本键值对应往返");
            check(helper, "35".equals(decoded.valueOf("probability")), "valueOf 应取到输入值");
            check(helper, decoded.valueOf("nope") == null, "不存在的键应返回 null");

            C2SToolFormActionPacket set = new C2SToolFormActionPacket(0, ToolFormService.FORM_SPAWNER,
                    C2SToolFormActionPacket.ACTION_SET, "mode", "area");
            FriendlyByteBuf buf2 = new FriendlyByteBuf(Unpooled.buffer());
            C2SToolFormActionPacket.encode(set, buf2);
            C2SToolFormActionPacket decodedSet = C2SToolFormActionPacket.decode(buf2);
            check(helper, "mode".equals(decodedSet.field)
                    && "area".equals(decodedSet.value), "set 动作的字段与值应往返");
            check(helper, decodedSet.values.isEmpty(), "无文本键值对应为空表");
            buf.release();
            buf2.release();
        } catch (Exception e) {
            helper.fail("formActionPacketRoundTrip: " + e);
        }
    }

    // ---------------- 合并后的用例（精简 @GameTest 数量） ----------------

    /** 合并用例：kindValuesAreDistinctAndExtended / intermediateKinds。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void toolKinds(GameTestHelper helper) {
        run_kindValuesAreDistinctAndExtended(helper);
        run_intermediateKinds(helper);
        helper.succeed();
    }

    /** 合并用例：uniquePointId / optionListConstruction / extendedKindSurvivesPacket / 表单包往返。 */
    @GameTest(template = "empty", templateNamespace = "deltanexus", timeoutTicks = 1200)
    public void toolOptionsAndPackets(GameTestHelper helper) {
        run_uniquePointId(helper);
        run_optionListConstruction(helper);
        run_extendedKindSurvivesPacket(helper);
        run_formPacketRoundTrip(helper);
        run_formActionPacketRoundTrip(helper);
        helper.succeed();
    }
}
