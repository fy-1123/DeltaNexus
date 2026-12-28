package com.deltanexus.system.tool;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonObject;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.door.DoorCardDef;
import com.deltanexus.system.door.DoorManager;
import com.deltanexus.system.door.DoorWorldStore;
import com.deltanexus.system.extract.ExtractConfig;
import com.deltanexus.system.extract.ExtractNames;
import com.deltanexus.system.extract.ExtractPoint;
import com.deltanexus.system.extract.ExtractRequirement;
import com.deltanexus.system.extract.ExtractSettlementMode;
import com.deltanexus.system.extract.ExtractShape;
import com.deltanexus.system.extract.ExtractTime;
import com.deltanexus.system.loot.LootBinderItem;
import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldRuleConfig;
import com.deltanexus.system.match.worldrule.WorldRuleService;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.PointMarkersTypes;
import com.deltanexus.system.network.packet.PointMarkersTypes.MarkerPoint;
import com.deltanexus.system.network.packet.S2CToolPanelPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket.Option;
import com.deltanexus.system.spawner.SpawnerManager;
import com.deltanexus.system.spawner.SpawnerWorldStore;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * 配置辅助物品的选择界面服务端逻辑（0.6.0Beta W9-B，用户反馈 + #10）。
 *
 * <p>用户反馈：绑定器与四根标记棒过去只能靠 {@code /dn loot binder <id>}、{@code /dn tool ...}
 * 指令把目标写进物品 NBT，配置起来很别扭。现在改成「手持右键 → 弹选择界面 → 点选即写 NBT」，
 * 指令保留为管理员兜底。</p>
 *
 * <p>本类只跑在服务端：</p>
 * <ul>
 *   <li>{@link #openFor}：看玩家手上拿的是哪个辅助物品，按模式算好选项，
 *       用 {@link S2CToolSelectOptionsPacket} 推给客户端；</li>
 *   <li>{@link #applySelection}：处理客户端回传的 {@link com.deltanexus.system.network.packet.C2SToolSelectPacket}，
 *       逐项校验（物品对不对、id 在配置里存不存在）后才写 NBT，写完全量广播手持槽位让客户端立刻看到新 tooltip。</li>
 * </ul>
 *
 * <p><b>写入的 NBT 键</b>（与指令路径完全一致，{@code useOn} 逻辑因此不用改）：</p>
 * <ul>
 *   <li>绑定器 → {@code dn.loot_table}（{@link com.deltanexus.system.loot.LootBinding#ITEM_TABLE_KEY}）；</li>
 *   <li>撤离点 / 战局 / 刷兵器 → {@link ToolStickItem#TAG_TARGET}；</li>
 *   <li>炸弹安放点点位组 → {@link ToolStickItem#TAG_GROUP}。</li>
 * </ul>
 *
 * <p><b>网络包未注册时的降级</b>：{@code PacketHandler} 由主分支统一维护，注册行要等 Lead 追加。
 * 若运行时尚未注册，发包会抛异常——这里捕获并只 WARN 一次，玩家收到一条可读提示，
 * 而不是让右键直接崩客户端/服务端。</p>
 */
public final class ToolSelectionService {

    // ------------------------------------------------------------------
    // 语言键（zh_cn / en_us 需补；见 build/w9b-tool-report.md）
    // ------------------------------------------------------------------

    /** 绑定器选择界面标题。 */
    public static final String KEY_TITLE_LOOT = "gui.dn.tool.select.loot";

    /** 战局选择界面标题。 */
    public static final String KEY_TITLE_RAID = "gui.dn.tool.select.raid";

    /** 选择成功（参数 = 选中的 id）。 */
    public static final String KEY_SELECTED = "msg.dn.tool.select.applied";

    /** 选择无效（参数 = 回传的 id）。 */
    public static final String KEY_INVALID = "msg.dn.tool.select.invalid";

    /** 手持物品不是辅助物品（或模式与回传 kind 不匹配）。 */
    public static final String KEY_ITEM_MISSING = "msg.dn.tool.select.item.missing";

    /** 网络包未注册的降级提示。 */
    public static final String KEY_NET_MISSING = "msg.dn.tool.select.net.missing";

    // ---- 32 期：带标签页的面板（撤离点 / 世界规则 / 刷兵点） ----

    /** 撤离点棒面板标题。 */
    public static final String KEY_PANEL_EXTRACT = "gui.dn.tool.panel.extract";

    /** 世界规则快捷棒面板标题。 */
    public static final String KEY_PANEL_RULE = "gui.dn.tool.panel.rule";

    /** 刷兵点标记棒面板标题。 */
    public static final String KEY_PANEL_SPAWNER = "gui.dn.tool.panel.spawner";

    /** 标签页 id：撤离点棒。 */
    public static final String TAB_POINT = "point";
    public static final String TAB_RAID = "raid";
    public static final String TAB_SHAPE = "shape";
    public static final String TAB_REQUIREMENT = "requirement";
    public static final String TAB_TIME = "time";
    public static final String TAB_SETTLEMENT = "settlement";
    public static final String TAB_PROBABILITY = "probability";
    public static final String TAB_MAX_OPENS = "maxopens";
    public static final String TAB_ENABLED = "enabled";

    /** 标签页 id：世界规则棒。 */
    public static final String TAB_DIM = "dim";
    public static final String TAB_FEATURE = "feature";

    /** 标签页 id：刷兵点棒。 */
    public static final String TAB_SPAWNER = "spawner";
    public static final String TAB_MODE = "mode";

    /** 标签页标题语言键。 */
    public static final String KEY_TAB_POINT = "gui.dn.tool.tab.point";
    public static final String KEY_TAB_RAID = "gui.dn.tool.tab.raid";
    public static final String KEY_TAB_SHAPE = "gui.dn.tool.tab.shape";
    public static final String KEY_TAB_REQUIREMENT = "gui.dn.tool.tab.requirement";
    public static final String KEY_TAB_TIME = "gui.dn.tool.tab.time";
    public static final String KEY_TAB_SETTLEMENT = "gui.dn.tool.tab.settlement";
    public static final String KEY_TAB_PROBABILITY = "gui.dn.tool.tab.probability";
    public static final String KEY_TAB_MAX_OPENS = "gui.dn.tool.tab.maxopens";
    public static final String KEY_TAB_ENABLED = "gui.dn.tool.tab.enabled";
    public static final String KEY_TAB_DIM = "gui.dn.tool.tab.dim";
    public static final String KEY_TAB_FEATURE = "gui.dn.tool.tab.feature";
    public static final String KEY_TAB_SPAWNER = "gui.dn.tool.tab.spawner";
    public static final String KEY_TAB_MODE = "gui.dn.tool.tab.mode";

    /** 启用 / 停用选项 id（撤离点 启用 页）。 */
    public static final String ENABLED_ON = "on";
    public static final String ENABLED_OFF = "off";

    /** 传送/观察点棒：选点位。 */
    public static final String KEY_TITLE_TELEPORT = "gui.dn.tool.select.teleport";

    /** 战利品试抽棒：选战利品表。 */
    public static final String KEY_TITLE_LOOT_ROLL = "gui.dn.tool.select.loot.roll";

    /** 「新建」选项的保留 id（撤离点：自动命名后立刻进编辑菜单）。 */
    public static final String OPTION_NEW = "@new";

    /** 数值输入选项的 id 前缀：{@code num:<field>:<current>:<min>:<max>}（客户端据此弹输入框）。 */
    public static final String OPTION_NUMBER_PREFIX = "num:";

    /** 时间字段上限（秒，与 CfgSchemas 的 0..86400 一致）。 */
    public static final int TIME_MAX_SECONDS = 86_400;

    /** 每局最多次数上限（与 CfgSchemas 的 max_opens 0..99 一致）。 */
    public static final int MAX_OPENS_LIMIT = 99;

    /** 选择界面新增文案用的语言键（都走 {@link ToolText} 的回退，缺键也显示中文）。 */
    public static final String KEY_EXTRACT_CREATED = "msg.dn.tool.select.extract.created";

    /** 形状/需求/时间/启用已更新（参数 = 字段=值）。 */
    public static final String KEY_SETTING_UPDATED = "msg.dn.tool.select.setting.updated";

    /** 刷兵点录入模式已更新（参数 = 模式）。 */
    public static final String KEY_SPAWNER_MODE_SET = "msg.dn.tool.select.spawner.mode.set";

    /** 世界规则已切换（参数 = 维度 / 功能 / 状态）。 */
    public static final String KEY_RULE_SET = "msg.dn.tool.select.rule.set";

    /** 传送点已设置（参数 = 标签）。 */
    public static final String KEY_TELEPORT_SET = "msg.dn.tool.select.teleport.set";

    /** 没有可选项（复用选择界面已有的空列表提示）。 */
    public static final String KEY_NO_OPTIONS = "gui.dn.tool.select.empty";

    /** 门卡绑定棒：选要绑定的卡定义。 */
    public static final String KEY_TITLE_DOOR_CARD = "gui.dn.tool.select.door_card";

    /** 价值棒不需要选目标时的提示。 */
    public static final String KEY_VALUE_HINT = "msg.dn.tool.value.hint";

    /** 只有第一次发不出包时打 WARN，避免刷屏。 */
    private static volatile boolean networkWarned;

    private ToolSelectionService() {
    }

    // ------------------------------------------------------------------
    // 打开：按手持物品分发
    // ------------------------------------------------------------------

    /**
     * 按玩家手持物品打开对应的选择界面（服务端调用）。
     *
     * @param player 目标玩家
     * @param hand   手持槽位（{@code null} 视作主手）
     */
    public static void openFor(ServerPlayer player, InteractionHand hand) {
        if (player == null) {
            return;
        }
        InteractionHand effective = hand == null ? InteractionHand.MAIN_HAND : hand;
        ItemStack stack = player.getItemInHand(effective);
        if (stack == null || stack.isEmpty()) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        if (stack.getItem() instanceof LootBinderItem) {
            openLootTables(player, effective, stack);
            return;
        }
        if (stack.getItem() instanceof ToolStickItem stick) {
            switch (stick.mode()) {
                case EXTRACT -> openExtractPanel(player, effective, stack, "");
                case RAID_SPAWN -> openRaid(player, effective, stack);
                case SPAWNER_POINT -> openSpawnerPanel(player, effective, stack, "");
                case LOOT_ROLL -> openLootRoll(player, effective, stack);
                case VALUE -> player.displayClientMessage(ToolText.info(KEY_VALUE_HINT,
                        "价值棒：对着物品/方块/掉落物右键查看价值。"), true);
                case WORLD_RULE -> openRulePanel(player, effective, stack, "");
                case TELEPORT -> openTeleport(player, effective, stack);
                case DOOR_CARD -> openDoorCard(player, effective, stack);
            }
            return;
        }
        present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
    }

    /** 选择战利品表：id 列表来自 {@code LootConfig.tableIds()}（按字典序）。 */
    private static void openLootTables(ServerPlayer player, InteractionHand hand, ItemStack stack) {
        List<Option> options = new ArrayList<>();
        for (String id : lootTableIds()) {
            // v3 的 LootTable 没有 name 字段：显示名就是 id，labelKey 留空让客户端直接显示 id
            options.add(new Option(id, ""));
        }
        String current = LootBinderItem.tableIdOf(stack);
        send(player, S2CToolSelectOptionsPacket.KIND_LOOT_TABLE, hand.ordinal(),
                KEY_TITLE_LOOT, current, options);
    }

    // ------------------------------------------------------------------
    // 32 期：标签页式面板（撤离点 / 世界规则 / 刷兵点）
    // ------------------------------------------------------------------

    /** 撤离点棒：点列表（该局 extract_points + 其它全局点 + 「＋ 新建」）。 */
    private static List<Option> extractPointOptions(ItemStack stack) {
        String raidId = ToolStickItem.raidOf(stack);
        RaidDefinition raid = raidId.isEmpty() ? null : MatchRegistry.byId(raidId).orElse(null);
        List<String> ids = new ArrayList<>();
        if (raid != null) {
            ids.addAll(raid.extractPoints());
        }
        for (String id : sorted(ExtractConfig.points().keySet())) {
            if (!ids.contains(id)) {
                ids.add(id);
            }
        }
        List<Option> options = new ArrayList<>(ids.size() + 1);
        for (String id : ids) {
            ExtractPoint point = ExtractConfig.points().get(id);
            options.add(new Option(id, ExtractNames.readable(point == null ? null : point.displayNameKey(), id)));
        }
        options.add(new Option(OPTION_NEW, "gui.dn.tool.option.new_extract"));
        return options;
    }

    /** 撤离点棒：所属战局（{@code MatchRegistry.all}，按 id 字典序）。 */
    private static List<Option> extractRaidOptions() {
        List<String> ids = sorted(MatchRegistry.all().keySet());
        List<Option> options = new ArrayList<>(ids.size());
        for (String id : ids) {
            RaidDefinition raid = MatchRegistry.all().get(id);
            options.add(new Option(id, raid == null ? "" : raid.displayNameKey()));
        }
        return options;
    }

    /** 撤离点棒：形状。 */
    private static List<Option> extractShapeOptions() {
        List<Option> options = new ArrayList<>(ExtractShape.values().length);
        for (ExtractShape shape : ExtractShape.values()) {
            options.add(new Option(shape.id(), "gui.dn.tool.shape." + shape.id()));
        }
        return options;
    }

    /** 撤离点棒：需求模式。 */
    private static List<Option> extractRequirementOptions() {
        List<Option> options = new ArrayList<>(ExtractRequirement.Mode.values().length);
        for (ExtractRequirement.Mode mode : ExtractRequirement.Mode.values()) {
            options.add(new Option(mode.id(), "gui.dn.tool.req." + mode.id()));
        }
        return options;
    }

    /** 撤离点棒：时间（点开弹输入框填任意秒数），reset 回默认。 */
    private static List<Option> extractTimeOptions(int[] time) {
        List<Option> options = new ArrayList<>(5);
        options.add(new Option(numberOption("warmup", time[0], 0, TIME_MAX_SECONDS), "gui.dn.tool.time.warmup"));
        options.add(new Option(numberOption("open", time[1], 1, TIME_MAX_SECONDS), "gui.dn.tool.time.open"));
        options.add(new Option(numberOption("stay", time[2], 1, TIME_MAX_SECONDS), "gui.dn.tool.time.stay"));
        options.add(new Option(numberOption("round", time[3], 0, TIME_MAX_SECONDS), "gui.dn.tool.time.round"));
        options.add(new Option("reset", "gui.dn.tool.time.reset"));
        return options;
    }

    /** 撤离点棒：结算方式。 */
    private static List<Option> extractSettlementOptions() {
        List<Option> options = new ArrayList<>(ExtractSettlementMode.values().length);
        for (ExtractSettlementMode mode : ExtractSettlementMode.values()) {
            options.add(new Option(mode.id(), "gui.dn.tool.settlement." + mode.id()));
        }
        return options;
    }

    /** 撤离点棒：出现概率（5 个快捷档位 + 自定义百分比输入）。 */
    private static List<Option> extractProbabilityOptions(ItemStack stack) {
        double[] choices = {1.0D, 0.75D, 0.5D, 0.25D, 0.1D};
        List<Option> options = new ArrayList<>(choices.length + 1);
        for (double p : choices) {
            options.add(new Option(String.valueOf(p), "gui.dn.tool.prob." + Math.round(p * 100)));
        }
        int percent = (int) Math.round(ToolStickItem.probabilityOf(stack) * 100.0D);
        options.add(new Option(numberOption("probability", percent, 0, 100), "gui.dn.tool.prob.custom"));
        return options;
    }

    /** 概率页的当前值：命中快捷档位用档位 id，否则 "NN%"。 */
    private static String probabilityCurrent(ItemStack stack) {
        double[] choices = {1.0D, 0.75D, 0.5D, 0.25D, 0.1D};
        int percent = (int) Math.round(ToolStickItem.probabilityOf(stack) * 100.0D);
        for (double p : choices) {
            if (Math.round(p * 100.0D) == percent) {
                return String.valueOf(p);
            }
        }
        return percent + "%";
    }

    /** 撤离点棒：每局最多开启次数（1/2/3/不限 + 自定义）。 */
    private static List<Option> extractMaxOpensOptions(ItemStack stack) {
        int maxOpens = ToolStickItem.maxOpensOf(stack);
        List<Option> options = new ArrayList<>(5);
        options.add(new Option("1", "gui.dn.tool.maxopens.1"));
        options.add(new Option("2", "gui.dn.tool.maxopens.2"));
        options.add(new Option("3", "gui.dn.tool.maxopens.3"));
        options.add(new Option("0", "gui.dn.tool.maxopens.unlimited"));
        options.add(new Option(numberOption("maxopens", maxOpens, 0, MAX_OPENS_LIMIT),
                "gui.dn.tool.maxopens.custom"));
        return options;
    }

    /** 次数页的当前值：0..3 用数字，其余用可读摘要。 */
    private static String maxOpensCurrent(ItemStack stack) {
        int maxOpens = ToolStickItem.maxOpensOf(stack);
        return (maxOpens == 0 || (maxOpens >= 1 && maxOpens <= 3))
                ? String.valueOf(maxOpens) : maxOpensSummary(maxOpens);
    }

    /** 撤离点棒：启用 / 停用选项。 */
    private static List<Option> extractEnabledOptions() {
        List<Option> options = new ArrayList<>(2);
        options.add(new Option(ENABLED_ON, "gui.dn.tool.enabled.on"));
        options.add(new Option(ENABLED_OFF, "gui.dn.tool.enabled.off"));
        return options;
    }

    /** 撤离点棒：打开 9 页标签面板，停在 {@code requestedTab}（空则按默认页）。 */
    private static void openExtractPanel(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                         String requestedTab) {
        int[] time = ToolStickItem.timeOf(stack);
        String raid = ToolStickItem.raidOf(stack);
        List<S2CToolPanelPacket.Tab> tabs = new ArrayList<>(9);
        tabs.add(new S2CToolPanelPacket.Tab(TAB_POINT, KEY_TAB_POINT,
                S2CToolSelectOptionsPacket.KIND_EXTRACT, targetOf(stack), extractPointOptions(stack)));
        tabs.add(new S2CToolPanelPacket.Tab(TAB_RAID, KEY_TAB_RAID,
                ToolSelectKinds.KIND_EXTRACT_RAID, raid, extractRaidOptions()));
        tabs.add(new S2CToolPanelPacket.Tab(TAB_SHAPE, KEY_TAB_SHAPE,
                ToolSelectKinds.KIND_EXTRACT_SHAPE, ToolStickItem.shapeOf(stack), extractShapeOptions()));
        tabs.add(new S2CToolPanelPacket.Tab(TAB_REQUIREMENT, KEY_TAB_REQUIREMENT,
                ToolSelectKinds.KIND_EXTRACT_REQUIREMENT, ToolStickItem.requirementOf(stack),
                extractRequirementOptions()));
        tabs.add(new S2CToolPanelPacket.Tab(TAB_TIME, KEY_TAB_TIME,
                ToolSelectKinds.KIND_EXTRACT_TIME, timeSummary(time), extractTimeOptions(time)));
        tabs.add(new S2CToolPanelPacket.Tab(TAB_SETTLEMENT, KEY_TAB_SETTLEMENT,
                ToolSelectKinds.KIND_EXTRACT_SETTLEMENT, ToolStickItem.settlementOf(stack),
                extractSettlementOptions()));
        tabs.add(new S2CToolPanelPacket.Tab(TAB_PROBABILITY, KEY_TAB_PROBABILITY,
                ToolSelectKinds.KIND_EXTRACT_PROBABILITY, probabilityCurrent(stack),
                extractProbabilityOptions(stack)));
        tabs.add(new S2CToolPanelPacket.Tab(TAB_MAX_OPENS, KEY_TAB_MAX_OPENS,
                ToolSelectKinds.KIND_EXTRACT_MAX_OPENS, maxOpensCurrent(stack),
                extractMaxOpensOptions(stack)));
        tabs.add(new S2CToolPanelPacket.Tab(TAB_ENABLED, KEY_TAB_ENABLED,
                ToolSelectKinds.KIND_EXTRACT_ENABLED,
                ToolStickItem.enabledOf(stack) ? ENABLED_ON : ENABLED_OFF, extractEnabledOptions()));
        String fallback = raid.isEmpty() ? TAB_RAID : TAB_POINT;
        sendPanel(player, hand.ordinal(), KEY_PANEL_EXTRACT, extractSummary(stack),
                resolveTab(requestedTab, tabs, fallback), tabs);
    }

    /** 世界规则棒：维度页选项（服务端当前已加载的所有维度）。 */
    private static List<Option> ruleDimensionOptions(ServerPlayer player) {
        List<String> ids = new ArrayList<>();
        if (player.getServer() != null) {
            for (var level : player.getServer().getAllLevels()) {
                String id = PointMarkerService.dimensionId(level);
                if (!id.isEmpty()) {
                    ids.add(id);
                }
            }
        }
        return idOptions(ids, "");
    }

    /** 世界规则棒：摘要「维度 / 功能」。 */
    private static String ruleSummary(ItemStack stack) {
        String dim = ToolStickItem.tagString(stack, ToolStickItem.TAG_RULE_DIM);
        String feature = ToolStickItem.tagString(stack, ToolStickItem.TAG_RULE_FEATURE);
        return (dim.isEmpty() ? "未选择维度" : dim) + " / "
                + (feature.isEmpty() ? "未选择功能" : feature);
    }

    /** 世界规则棒：打开 2 页标签面板（维度 / 功能）。 */
    private static void openRulePanel(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                      String requestedTab) {
        List<S2CToolPanelPacket.Tab> tabs = List.of(
                new S2CToolPanelPacket.Tab(TAB_DIM, KEY_TAB_DIM, ToolSelectKinds.KIND_RULE_DIM,
                        ToolStickItem.tagString(stack, ToolStickItem.TAG_RULE_DIM), ruleDimensionOptions(player)),
                new S2CToolPanelPacket.Tab(TAB_FEATURE, KEY_TAB_FEATURE, ToolSelectKinds.KIND_RULE_FEATURE,
                        ToolStickItem.tagString(stack, ToolStickItem.TAG_RULE_FEATURE),
                        idOptions(WorldFeature.ids(), "gui.dn.tool.feature.")));
        sendPanel(player, hand.ordinal(), KEY_PANEL_RULE, ruleSummary(stack),
                resolveTab(requestedTab, tabs, TAB_DIM), tabs);
    }

    /** 刷兵点棒：录入模式选项。 */
    private static List<Option> spawnerModeOptions() {
        List<Option> options = new ArrayList<>(2);
        options.add(new Option("single", "gui.dn.tool.option.single"));
        options.add(new Option("area", "gui.dn.tool.option.area"));
        return options;
    }

    /** 刷兵点棒：打开 2 页标签面板（刷兵器 / 录入模式）。 */
    private static void openSpawnerPanel(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                         String requestedTab) {
        SpawnerWorldStore store = storeOf(player);
        boolean area = ToolStickItem.areaOf(stack);
        String target = targetOf(stack);
        List<S2CToolPanelPacket.Tab> tabs = List.of(
                new S2CToolPanelPacket.Tab(TAB_SPAWNER, KEY_TAB_SPAWNER,
                        S2CToolSelectOptionsPacket.KIND_SPAWNER, target, spawnerOptions(store)),
                new S2CToolPanelPacket.Tab(TAB_MODE, KEY_TAB_MODE,
                        ToolSelectKinds.KIND_SPAWNER_MODE, area ? "area" : "single", spawnerModeOptions()));
        String summary = (target.isEmpty() ? "未选择刷兵器" : target) + " · " + (area ? "矩形区域" : "单点");
        sendPanel(player, hand.ordinal(), KEY_PANEL_SPAWNER, summary,
                resolveTab(requestedTab, tabs, TAB_SPAWNER), tabs);
    }

    /** 选标签页：请求的 id 存在就用它，否则退回默认页，再否则第一页。 */
    private static String resolveTab(String requested, List<S2CToolPanelPacket.Tab> tabs, String fallback) {
        if (requested != null && !requested.isEmpty()) {
            for (S2CToolPanelPacket.Tab tab : tabs) {
                if (tab.id().equals(requested)) {
                    return requested;
                }
            }
        }
        if (fallback != null) {
            for (S2CToolPanelPacket.Tab tab : tabs) {
                if (tab.id().equals(fallback)) {
                    return fallback;
                }
            }
        }
        return tabs.isEmpty() ? "" : tabs.get(0).id();
    }

    /** 发标签页面板；网络包未注册时降级为可读提示（只 WARN 一次）。 */
    private static void sendPanel(ServerPlayer player, int hand, String titleKey, String summary,
                                  String activeTab, List<S2CToolPanelPacket.Tab> tabs) {
        if (player == null) {
            return;
        }
        try {
            PacketHandler.sendToPlayer(player, new S2CToolPanelPacket(hand, titleKey,
                    summary == null ? "" : summary, activeTab == null ? "" : activeTab, tabs));
        } catch (RuntimeException e) {
            warnNetwork(e);
            present(player, KEY_NET_MISSING, null, ChatFormatting.RED);
        }
    }

    /** 传送/观察点：列出当前维度的所有点位（值里编好维度与坐标）。 */
    private static void openTeleport(ServerPlayer player, InteractionHand hand, ItemStack stack) {
        List<MarkerPoint> points = PointMarkerService.collectFor(player);
        String dimension = PointMarkerService.dimensionId(player.serverLevel());
        List<Option> options = new ArrayList<>(points.size());
        for (MarkerPoint point : points) {
            String name = point.label().isEmpty()
                    ? String.format("%.1f, %.1f, %.1f", point.x(), point.y(), point.z())
                    : String.format("%s（%.1f, %.1f, %.1f）", point.label(), point.x(), point.y(), point.z());
            options.add(new Option(PointMarkerService.encodeOption(dimension, point), name));
        }
        send(player, ToolSelectKinds.KIND_TELEPORT, hand.ordinal(), KEY_TITLE_TELEPORT,
                ToolStickItem.tagString(stack, ToolStickItem.TAG_TELEPORT), options);
    }

    /** 战利品试抽：列出所有战利品表 id。 */
    private static void openLootRoll(ServerPlayer player, InteractionHand hand, ItemStack stack) {
        List<Option> options = new ArrayList<>();
        for (String id : lootTableIds()) {
            options.add(new Option(id, ""));
        }
        if (options.isEmpty()) {
            player.displayClientMessage(ToolText.info(KEY_NO_OPTIONS, "没有可选的战利品表。"), true);
        }
        send(player, ToolSelectKinds.KIND_LOOT_ROLL, hand.ordinal(), KEY_TITLE_LOOT_ROLL,
                targetOf(stack), options);
    }

    /** 撤离点 NBT 状态摘要（做编辑菜单的「当前」行，全部用可读中文）。 */
    private static String extractSummary(ItemStack stack) {
        int[] time = ToolStickItem.timeOf(stack);
        String raid = ToolStickItem.raidOf(stack);
        return shapeLabel(ToolStickItem.shapeOf(stack))
                + " · " + (ToolStickItem.enabledOf(stack) ? "启用" : "停用")
                + " · " + requirementLabel(ToolStickItem.requirementOf(stack))
                + " · " + timeSummary(time)
                + " · " + settlementLabel(ToolStickItem.settlementOf(stack))
                + " · " + maxOpensSummary(ToolStickItem.maxOpensOf(stack))
                + " · " + Math.round(ToolStickItem.probabilityOf(stack) * 100.0D) + "%"
                + " · " + (raid.isEmpty() ? "未绑定" : raid);
    }

    /** @return 形状可读名（服务端侧中文兜底，与客户端语言键文案一致） */
    private static String shapeLabel(String shapeId) {
        return ExtractShape.CYLINDER.id().equals(shapeId) ? "圆柱区域" : "方形区域";
    }

    /** @return 需求模式可读名 */
    private static String requirementLabel(String modeId) {
        return switch (modeId == null ? "" : modeId) {
            case "lever" -> "拉杆";
            case "item" -> "物品";
            case "currency" -> "货币";
            default -> "无条件";
        };
    }

    /** @return 结算方式可读名 */
    private static String settlementLabel(String settlementId) {
        return ExtractSettlementMode.ROUND_END.id().equals(settlementId)
                ? "拉闸后倒计时全员撤离" : "待满即撤";
    }

    /** @return 四段时间的可读摘要 */
    private static String timeSummary(int[] time) {
        return "等待 " + time[0] + " 秒 / 开启 " + time[1] + " 秒 / 停留 " + time[2] + " 秒 / 倒计时 " + time[3] + " 秒";
    }

    /** @return 每局次数的可读摘要（0 = 不限） */
    private static String maxOpensSummary(int maxOpens) {
        return maxOpens <= 0 ? "不限次数" : maxOpens + " 次";
    }

    /**
     * 数值输入选项的 id：{@code num:<field>:<current>:<min>:<max>}。
     *
     * @param field   字段名（warmup / open / stay / round / probability / maxopens）
     * @param current 当前值
     * @param min     允许最小值
     * @param max     允许最大值
     * @return 选项 id
     */
    public static String numberOption(String field, int current, int min, int max) {
        return OPTION_NUMBER_PREFIX + field + ":" + current + ":" + min + ":" + max;
    }

    /** @return 该选项 id 是否需要弹数值输入框 */
    public static boolean isNumberOption(String optionId) {
        return optionId != null && optionId.startsWith(OPTION_NUMBER_PREFIX);
    }

    /** 战局：id + {@link RaidDefinition#displayNameKey()}。 */
    private static void openRaid(ServerPlayer player, InteractionHand hand, ItemStack stack) {
        List<String> ids = sorted(MatchRegistry.all().keySet());
        List<Option> options = new ArrayList<>(ids.size());
        for (String id : ids) {
            RaidDefinition raid = MatchRegistry.all().get(id);
            options.add(new Option(id, raid == null ? "" : raid.displayNameKey()));
        }
        send(player, S2CToolSelectOptionsPacket.KIND_RAID, hand.ordinal(), KEY_TITLE_RAID,
                targetOf(stack), options);
    }

    /** 门卡绑定棒：本世界全部门的卡定义 id（按字典序；没有卡也可打开空列表）。 */
    private static void openDoorCard(ServerPlayer player, InteractionHand hand, ItemStack stack) {
        DoorWorldStore store = doorStoreOf(player);
        List<String> ids = new ArrayList<>();
        if (store != null) {
            for (DoorCardDef def : store.allCards()) {
                ids.add(def.id);
            }
        }
        List<String> sortedIds = sorted(ids);
        List<Option> options = new ArrayList<>(sortedIds.size());
        for (String id : sortedIds) {
            DoorCardDef def = store == null ? null : store.card(id);
            String label = def == null || def.label() == null ? "" : def.label().trim();
            options.add(new Option(id, label.isEmpty() ? id : label));
        }
        send(player, ToolSelectKinds.KIND_DOOR_CARD, hand.ordinal(), KEY_TITLE_DOOR_CARD,
                targetOf(stack), options);
    }

    private static List<Option> spawnerOptions(SpawnerWorldStore store) {
        if (store == null) {
            return List.of();
        }
        List<String> names = sorted(store.spawnersMutable().keySet());
        List<Option> options = new ArrayList<>(names.size());
        for (String name : names) {
            options.add(new Option(name, ""));
        }
        return options;
    }

    // ------------------------------------------------------------------
    // 应用：校验 + 写物品 NBT
    // ------------------------------------------------------------------

    /**
     * 应用客户端回传的选择（服务端调用，主线程）。
     *
     * @param player     玩家
     * @param kind       {@link S2CToolSelectOptionsPacket} 的 {@code KIND_*}
     * @param handOrdinal 手持槽位 ordinal（0 = 主手，1 = 副手；越界视作主手）
     * @param value      选中的 id
     */
    public static void applySelection(ServerPlayer player, int kind, int handOrdinal, String value) {
        if (player == null) {
            return;
        }
        String selected = value == null ? "" : value.trim();
        InteractionHand hand = handOf(handOrdinal);
        ItemStack stack = player.getItemInHand(hand);
        if (selected.isEmpty() || stack == null || stack.isEmpty()) {
            present(player, KEY_INVALID, selected, ChatFormatting.RED);
            return;
        }
        switch (kind) {
            case S2CToolSelectOptionsPacket.KIND_LOOT_TABLE -> applyLootTable(player, stack, selected);
            case S2CToolSelectOptionsPacket.KIND_EXTRACT -> applyExtract(player, hand, stack, selected);
            case S2CToolSelectOptionsPacket.KIND_RAID -> applyRaid(player, stack, selected);
            case S2CToolSelectOptionsPacket.KIND_SPAWNER -> applySpawner(player, hand, stack, selected);
            case ToolSelectKinds.KIND_EXTRACT_SHAPE -> applyExtractShape(player, hand, stack, selected);
            case ToolSelectKinds.KIND_EXTRACT_REQUIREMENT -> applyExtractRequirement(player, hand, stack, selected);
            case ToolSelectKinds.KIND_EXTRACT_TIME -> applyExtractTime(player, hand, stack, selected);
            case ToolSelectKinds.KIND_EXTRACT_RAID -> applyExtractRaid(player, hand, stack, selected);
            case ToolSelectKinds.KIND_EXTRACT_SETTLEMENT -> applyExtractSettlement(player, hand, stack, selected);
            case ToolSelectKinds.KIND_EXTRACT_PROBABILITY -> applyExtractProbability(player, hand, stack, selected);
            case ToolSelectKinds.KIND_EXTRACT_MAX_OPENS -> applyExtractMaxOpens(player, hand, stack, selected);
            case ToolSelectKinds.KIND_EXTRACT_ENABLED -> applyExtractEnabled(player, hand, stack, selected);
            case ToolSelectKinds.KIND_SPAWNER_MODE -> applySpawnerMode(player, hand, stack, selected);
            case ToolSelectKinds.KIND_RULE_DIM -> applyRuleDimension(player, hand, stack, selected);
            case ToolSelectKinds.KIND_RULE_FEATURE -> applyRuleFeature(player, hand, stack, selected);
            case ToolSelectKinds.KIND_TELEPORT -> applyTeleport(player, stack, selected);
            case ToolSelectKinds.KIND_LOOT_ROLL -> applyLootRoll(player, stack, selected);
            case ToolSelectKinds.KIND_DOOR_CARD -> applyDoorCard(player, stack, selected);
            default -> present(player, KEY_INVALID, selected, ChatFormatting.RED);
        }
    }

    private static void applyLootTable(ServerPlayer player, ItemStack stack, String tableId) {
        if (!(stack.getItem() instanceof LootBinderItem)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        if (LootConfig.table(tableId) == null) {
            present(player, KEY_INVALID, tableId, ChatFormatting.RED);
            return;
        }
        LootBinderItem.withTable(stack, tableId);
        syncHand(player);
        present(player, KEY_SELECTED, tableId, ChatFormatting.GREEN);
    }

    /** 撤离点：选已有 id，或 {@link #OPTION_NEW} 自动新建；选完一律进编辑菜单。 */
    private static void applyExtract(ServerPlayer player, InteractionHand hand, ItemStack stack, String pointId) {
        if (!isMode(stack, ToolStickItem.Mode.EXTRACT)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        if (OPTION_NEW.equals(pointId)) {
            String created = createExtractPoint();
            if (created == null) {
                present(player, KEY_INVALID, pointId, ChatFormatting.RED);
                return;
            }
            stack.getOrCreateTag().putString(ToolStickItem.TAG_TARGET, created);
            syncHand(player);
            ExtractPoint createdPoint = ExtractConfig.points().get(created);
            String createdLabel = ExtractNames.readable(
                    createdPoint == null ? null : createdPoint.displayNameKey(), created);
            player.displayClientMessage(ToolText.ok(KEY_EXTRACT_CREATED,
                    "已新建撤离点 %s，接着设形状/需求/时间，然后右键两个角点圈区域。", createdLabel), true);
            openExtractPanel(player, hand, stack, TAB_POINT);
            return;
        }
        if (!ExtractConfig.points().containsKey(pointId)) {
            present(player, KEY_INVALID, pointId, ChatFormatting.RED);
            return;
        }
        stack.getOrCreateTag().putString(ToolStickItem.TAG_TARGET, pointId);
        syncHand(player);
        ExtractPoint selectedPoint = ExtractConfig.points().get(pointId);
        present(player, KEY_SELECTED,
                ExtractNames.readable(selectedPoint == null ? null : selectedPoint.displayNameKey(), pointId),
                ChatFormatting.GREEN);
        openExtractPanel(player, hand, stack, TAB_POINT);
    }

    private static void applyExtractShape(ServerPlayer player, InteractionHand hand, ItemStack stack, String shape) {
        if (!isMode(stack, ToolStickItem.Mode.EXTRACT) || ExtractShape.byId(shape) == null) {
            present(player, KEY_INVALID, shape, ChatFormatting.RED);
            return;
        }
        stack.getOrCreateTag().putString(ToolStickItem.TAG_SHAPE, shape);
        syncHand(player);
        player.displayClientMessage(ToolText.ok(KEY_SETTING_UPDATED, "已设置 %s",
                "形状：" + shapeLabel(shape)), true);
        openExtractPanel(player, hand, stack, TAB_SHAPE);
    }

    private static void applyExtractRequirement(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                                String mode) {
        if (!isMode(stack, ToolStickItem.Mode.EXTRACT) || ExtractRequirement.Mode.byId(mode) == null) {
            present(player, KEY_INVALID, mode, ChatFormatting.RED);
            return;
        }
        stack.getOrCreateTag().putString(ToolStickItem.TAG_REQUIREMENT, mode);
        syncHand(player);
        player.displayClientMessage(ToolText.ok(KEY_SETTING_UPDATED, "已设置 %s",
                "需求：" + requirementLabel(mode)), true);
        openExtractPanel(player, hand, stack, TAB_REQUIREMENT);
    }

    /**
     * 时间：支持输入框直填（{@code warmup=600} / {@code open=120} / {@code stay=5} / {@code round=60}），
     * 也兼容旧的步进 id（warmup/open/stay/round 各加一档、reset 回默认）。
     */
    private static void applyExtractTime(ServerPlayer player, InteractionHand hand, ItemStack stack, String field) {
        if (!isMode(stack, ToolStickItem.Mode.EXTRACT)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        int[] time = ToolStickItem.timeOf(stack);
        int equals = field.indexOf('=');
        if (equals > 0) {
            String name = field.substring(0, equals).trim();
            Integer value = parseInt(field.substring(equals + 1).trim(), 0, TIME_MAX_SECONDS);
            if (value == null) {
                present(player, KEY_INVALID, field, ChatFormatting.RED);
                return;
            }
            switch (name) {
                case "warmup" -> time[0] = value;
                case "open" -> time[1] = Math.max(1, value);
                case "stay" -> time[2] = Math.max(1, value);
                case "round" -> time[3] = value;
                default -> {
                    present(player, KEY_INVALID, field, ChatFormatting.RED);
                    return;
                }
            }
        } else {
            switch (field) {
                case "warmup" -> time[0] = Math.min(TIME_MAX_SECONDS, time[0] + 30);
                case "open" -> time[1] = Math.min(TIME_MAX_SECONDS, time[1] + 30);
                case "stay" -> time[2] = Math.min(TIME_MAX_SECONDS, time[2] + 5);
                case "round" -> time[3] = Math.min(TIME_MAX_SECONDS, time[3] + 10);
                case "reset" -> {
                    ExtractTime defaults = ExtractTime.defaults();
                    time = new int[]{defaults.warmupSeconds(), defaults.openSeconds(), defaults.staySeconds(),
                            defaults.roundSeconds()};
                }
                default -> {
                    present(player, KEY_INVALID, field, ChatFormatting.RED);
                    return;
                }
            }
        }
        stack.getOrCreateTag().putIntArray(ToolStickItem.TAG_TIME, time);
        syncHand(player);
        player.displayClientMessage(ToolText.ok(KEY_SETTING_UPDATED, "已设置 %s",
                "时间：" + timeSummary(time)), true);
        openExtractPanel(player, hand, stack, TAB_TIME);
    }

    /** 撤离点棒：选所属战局后进入撤离点列表（战局绑定式第一跳的落点）。 */
    private static void applyExtractRaid(ServerPlayer player, InteractionHand hand, ItemStack stack, String raidId) {
        if (!isMode(stack, ToolStickItem.Mode.EXTRACT)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        if (MatchRegistry.byId(raidId).isEmpty()) {
            present(player, KEY_INVALID, raidId, ChatFormatting.RED);
            return;
        }
        stack.getOrCreateTag().putString(ToolStickItem.TAG_RAID, raidId);
        syncHand(player);
        // 选完战局立刻把该战局设为全息预览，马上能看到它已有的出生点 / 撤离点
        ToolStickItem.pushMapSnapshot(player, raidId);
        RaidDefinition selectedRaid = MatchRegistry.byId(raidId).orElse(null);
        present(player, KEY_SELECTED, selectedRaid == null ? raidId : selectedRaid.displayNameKey(),
                ChatFormatting.GREEN);
        openExtractPanel(player, hand, stack, TAB_RAID);
    }

    private static void applyExtractSettlement(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                               String settlement) {
        if (!isMode(stack, ToolStickItem.Mode.EXTRACT)
                || ExtractSettlementMode.byId(settlement) == null) {
            present(player, KEY_INVALID, settlement, ChatFormatting.RED);
            return;
        }
        stack.getOrCreateTag().putString(ToolStickItem.TAG_SETTLEMENT, settlement);
        syncHand(player);
        player.displayClientMessage(ToolText.ok(KEY_SETTING_UPDATED, "已设置 %s",
                "结算方式：" + settlementLabel(settlement)), true);
        openExtractPanel(player, hand, stack, TAB_SETTLEMENT);
    }

    private static void applyExtractProbability(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                                String value) {
        if (!isMode(stack, ToolStickItem.Mode.EXTRACT)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        Double parsed = parseProbabilityValue(value);
        if (parsed == null) {
            present(player, KEY_INVALID, value, ChatFormatting.RED);
            return;
        }
        stack.getOrCreateTag().putDouble(ToolStickItem.TAG_PROBABILITY, parsed);
        syncHand(player);
        player.displayClientMessage(ToolText.ok(KEY_SETTING_UPDATED, "已设置 %s",
                "出现概率：" + Math.round(parsed * 100.0D) + "%"), true);
        openExtractPanel(player, hand, stack, TAB_PROBABILITY);
    }

    private static void applyExtractMaxOpens(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                             String value) {
        if (!isMode(stack, ToolStickItem.Mode.EXTRACT)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        Integer parsed = parseMaxOpensValue(value);
        if (parsed == null) {
            present(player, KEY_INVALID, value, ChatFormatting.RED);
            return;
        }
        stack.getOrCreateTag().putInt(ToolStickItem.TAG_MAX_OPENS, parsed);
        syncHand(player);
        player.displayClientMessage(ToolText.ok(KEY_SETTING_UPDATED, "已设置 %s",
                "每局次数：" + maxOpensSummary(parsed)), true);
        openExtractPanel(player, hand, stack, TAB_MAX_OPENS);
    }

    /** 撤离点启用 / 停用。 */
    private static void applyExtractEnabled(ServerPlayer player, InteractionHand hand, ItemStack stack,
                                            String value) {
        if (!isMode(stack, ToolStickItem.Mode.EXTRACT)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        boolean next;
        if (ENABLED_ON.equals(value) || "true".equalsIgnoreCase(value)) {
            next = true;
        } else if (ENABLED_OFF.equals(value) || "false".equalsIgnoreCase(value)) {
            next = false;
        } else {
            present(player, KEY_INVALID, value, ChatFormatting.RED);
            return;
        }
        stack.getOrCreateTag().putBoolean(ToolStickItem.TAG_ENABLED, next);
        syncHand(player);
        player.displayClientMessage(ToolText.ok(KEY_SETTING_UPDATED, "已设置 %s",
                "启用状态：" + (next ? "启用" : "停用")), true);
        openExtractPanel(player, hand, stack, TAB_ENABLED);
    }

    private static void applyRaid(ServerPlayer player, ItemStack stack, String raidId) {
        if (!isMode(stack, ToolStickItem.Mode.RAID_SPAWN)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        if (MatchRegistry.byId(raidId).isEmpty()) {
            present(player, KEY_INVALID, raidId, ChatFormatting.RED);
            return;
        }
        writeTag(player, stack, ToolStickItem.TAG_TARGET, raidId);
    }

    /** 刷兵点棒：选刷兵器 → 写 target → 立刻进「单点/矩形区域」模式菜单。 */
    private static void applySpawner(ServerPlayer player, InteractionHand hand, ItemStack stack, String spawnerName) {
        if (!isMode(stack, ToolStickItem.Mode.SPAWNER_POINT)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        SpawnerWorldStore store = storeOf(player);
        if (store == null || store.get(spawnerName) == null) {
            present(player, KEY_INVALID, spawnerName, ChatFormatting.RED);
            return;
        }
        stack.getOrCreateTag().putString(ToolStickItem.TAG_TARGET, spawnerName);
        syncHand(player);
        present(player, KEY_SELECTED, spawnerName, ChatFormatting.GREEN);
        openSpawnerPanel(player, hand, stack, TAB_SPAWNER);
    }

    /** 刷兵点录入模式：单点 / 矩形区域（矩形先右键 A 再右键 B，按步长铺网格）。 */
    private static void applySpawnerMode(ServerPlayer player, InteractionHand hand, ItemStack stack, String mode) {
        if (!isMode(stack, ToolStickItem.Mode.SPAWNER_POINT)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        boolean area;
        if ("area".equals(mode)) {
            area = true;
        } else if ("single".equals(mode)) {
            area = false;
        } else {
            present(player, KEY_INVALID, mode, ChatFormatting.RED);
            return;
        }
        stack.getOrCreateTag().putBoolean(ToolStickItem.TAG_AREA, area);
        syncHand(player);
        player.displayClientMessage(ToolText.ok(KEY_SPAWNER_MODE_SET,
                area ? "录入模式：矩形区域（右键 A 再右键 B）" : "录入模式：单点（每右键一次加一个点）"), true);
        openSpawnerPanel(player, hand, stack, TAB_MODE);
    }

    /** 世界规则第一步：写维度，然后推功能列表。 */
    private static void applyRuleDimension(ServerPlayer player, InteractionHand hand, ItemStack stack, String dimension) {
        if (!isMode(stack, ToolStickItem.Mode.WORLD_RULE)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        String normalized = PointMarkerService.normalizeDimension(dimension);
        boolean known = false;
        if (player.getServer() != null) {
            for (var level : player.getServer().getAllLevels()) {
                if (normalized.equals(PointMarkerService.dimensionId(level))) {
                    known = true;
                    break;
                }
            }
        }
        if (!known && !normalized.equals(PointMarkerService.dimensionId(player.serverLevel()))) {
            present(player, KEY_INVALID, dimension, ChatFormatting.RED);
            return;
        }
        stack.getOrCreateTag().putString(ToolStickItem.TAG_RULE_DIM, normalized);
        syncHand(player);
        present(player, KEY_SELECTED, normalized, ChatFormatting.GREEN);
        openRulePanel(player, hand, stack, TAB_DIM);
    }

    private static void applyRuleFeature(ServerPlayer player, InteractionHand hand, ItemStack stack, String featureId) {
        if (!isMode(stack, ToolStickItem.Mode.WORLD_RULE)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        WorldFeature feature = WorldFeature.byId(featureId);
        if (feature == null) {
            present(player, KEY_INVALID, featureId, ChatFormatting.RED);
            return;
        }
        stack.getOrCreateTag().putString(ToolStickItem.TAG_RULE_FEATURE, feature.id());
        syncHand(player);
        player.displayClientMessage(ToolText.ok(KEY_RULE_SET,
                "已选 %s / %s：现在对着任意方块右键切换开/关。",
                ToolStickItem.tagString(stack, ToolStickItem.TAG_RULE_DIM), feature.id()), true);
        openRulePanel(player, hand, stack, TAB_FEATURE);
    }

    /** 传送/观察点：把 {@code dim|x|y|z|label} 写进 NBT。 */
    private static void applyTeleport(ServerPlayer player, ItemStack stack, String value) {
        if (!isMode(stack, ToolStickItem.Mode.TELEPORT)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        PointMarkerService.TeleportTarget target = PointMarkerService.decodeOption(value);
        if (target == null) {
            present(player, KEY_INVALID, value, ChatFormatting.RED);
            return;
        }
        stack.getOrCreateTag().putString(ToolStickItem.TAG_TELEPORT, value);
        syncHand(player);
        player.displayClientMessage(ToolText.ok(KEY_TELEPORT_SET,
                "传送点已设为 %s（%s, %s, %s）：手持右键传送，Shift+右键旁观。",
                target.label().isEmpty() ? target.dimension() : target.label(),
                String.format("%.1f", target.x()), String.format("%.1f", target.y()),
                String.format("%.1f", target.z())), true);
    }

    /** 战利品试抽：选表 id（只写目标，右键时才 roll）。 */
    private static void applyLootRoll(ServerPlayer player, ItemStack stack, String tableId) {
        if (!isMode(stack, ToolStickItem.Mode.LOOT_ROLL)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        if (LootConfig.table(tableId) == null) {
            present(player, KEY_INVALID, tableId, ChatFormatting.RED);
            return;
        }
        writeTag(player, stack, ToolStickItem.TAG_TARGET, tableId);
    }

    private static void applyDoorCard(ServerPlayer player, ItemStack stack, String cardId) {
        if (!isMode(stack, ToolStickItem.Mode.DOOR_CARD)) {
            present(player, KEY_ITEM_MISSING, null, ChatFormatting.RED);
            return;
        }
        DoorWorldStore store = doorStoreOf(player);
        if (store == null || store.card(cardId) == null) {
            present(player, KEY_INVALID, cardId, ChatFormatting.RED);
            return;
        }
        writeTag(player, stack, ToolStickItem.TAG_TARGET, cardId);
    }

    // ------------------------------------------------------------------
    // 新建撤离点（选择界面里的「＋ 新建」）
    // ------------------------------------------------------------------

    /**
     * 新建一个撤离点并写回 {@code extract/points.json}。
     *
     * <p>为什么需要它：撤离点棒原来只能选<b>已存在</b>的点位 id（点位本身得先用管理命令建），
     * 而「手持右键圈区域」才是主要用法。这里自动命名 {@code extract_N}、写一份
     * {@link ExtractPoint#defaultJson} 兜底（{@code enabled=false}，画完区域再生效），
     * 用户选完直接进编辑菜单——不必先敲一条管理命令。</p>
     *
     * @return 新点位 id；写盘失败返回 null
     */
    static String createExtractPoint() {
        try {
            Path file = ExtractConfig.standardPath();
            JsonObject root = JsonConfigWriter.readJson(file);
            if (root == null) {
                root = new JsonObject();
                root.addProperty("version", ExtractConfig.DEFAULT_VERSION);
            }
            JsonObject points = root.has("points") && root.get("points").isJsonObject()
                    ? root.getAsJsonObject("points") : new JsonObject();
            String id = uniquePointId(new ArrayList<>(points.keySet()), "extract_");
            JsonObject pointJson = ExtractPoint.defaultJson(id);
            pointJson.addProperty("display_name", ExtractNames.readable(null, id));
            points.add(id, pointJson);
            root.add("points", points);
            JsonConfigWriter.writeJsonNow(file, root);
            if (!Files.exists(file) || JsonConfigWriter.readJson(file) == null) {
                DeltaNexus.LOGGER.warn("[DN] 新建撤离点写盘失败：{}", file);
                return null;
            }
            ExtractConfig.reload();
            return ExtractConfig.points().containsKey(id) ? id : null;
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 新建撤离点失败：{}", e.toString());
            return null;
        }
    }

    /**
     * 生成一个在给定集合里不重复的 id（纯逻辑，测试直接覆盖）。
     *
     * @param existing 已有 id（null 视为空表）
     * @param prefix   前缀（空白按 {@code "extract_"}）
     * @return 第一个可用的 {@code prefix + n}（n 从 1 起）
     */
    public static String uniquePointId(java.util.Collection<String> existing, String prefix) {
        Set<String> taken = new java.util.HashSet<>();
        if (existing != null) {
            for (String id : existing) {
                if (id != null) {
                    taken.add(id);
                }
            }
        }
        String safePrefix = prefix == null || prefix.isBlank() ? "extract_" : prefix.trim();
        int index = 1;
        while (taken.contains(safePrefix + index)) {
            index++;
        }
        return safePrefix + index;
    }

    // ------------------------------------------------------------------
    // 小工具
    // ------------------------------------------------------------------

    /** 写 NBT + 同步手持槽位 + 成功提示。 */
    private static void writeTag(ServerPlayer player, ItemStack stack, String key, String value) {
        stack.getOrCreateTag().putString(key, value);
        syncHand(player);
        present(player, KEY_SELECTED, value, ChatFormatting.GREEN);
    }

    /**
     * 物品 NBT 只在服务端被改过，客户端那份还是旧的（tooltip 会显示「未指定」）。
     * 广播容器变更 → 客户端收到更新后的槽位内容。
     */
    private static void syncHand(ServerPlayer player) {
        try {
            player.containerMenu.broadcastChanges();
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 辅助物品 NBT 同步失败：{}", e.toString());
        }
    }

    /** 解析范围 [min, max] 内的整数；非法或越界返回 null。 */
    private static Integer parseInt(String raw, int min, int max) {
        try {
            int value = Integer.parseInt(raw);
            return value >= min && value <= max ? value : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 解析概率输入：{@code probability=35} 按百分比，其它按 0..1 小数（兼容旧快捷项的 id）。
     *
     * @param value 输入值
     * @return 0..1 概率；非法返回 null
     */
    public static Double parseProbabilityValue(String value) {
        if (value == null) {
            return null;
        }
        String raw = value.trim();
        if (raw.startsWith("probability=")) {
            Integer percent = parseInt(raw.substring("probability=".length()).trim(), 0, 100);
            return percent == null ? null : percent / 100.0D;
        }
        try {
            double parsed = Double.parseDouble(raw);
            return Double.isNaN(parsed) || parsed < 0.0D || parsed > 1.0D ? null : parsed;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 解析每局次数输入：{@code maxopens=5} 或纯整数；0 = 不限，上限 {@link #MAX_OPENS_LIMIT}。
     *
     * @param value 输入值
     * @return 0..{@link #MAX_OPENS_LIMIT}；非法返回 null
     */
    public static Integer parseMaxOpensValue(String value) {
        if (value == null) {
            return null;
        }
        String raw = value.trim();
        if (raw.startsWith("maxopens=")) {
            raw = raw.substring("maxopens=".length()).trim();
        }
        return parseInt(raw, 0, MAX_OPENS_LIMIT);
    }

    private static boolean isMode(ItemStack stack, ToolStickItem.Mode mode) {
        return stack.getItem() instanceof ToolStickItem stick && stick.mode() == mode;
    }

    private static InteractionHand handOf(int ordinal) {
        InteractionHand[] values = InteractionHand.values();
        if (ordinal < 0 || ordinal >= values.length) {
            return InteractionHand.MAIN_HAND;
        }
        return values[ordinal];
    }

    private static SpawnerWorldStore storeOf(ServerPlayer player) {
        if (player == null) {
            return null;
        }
        ServerLevel level = player.serverLevel();
        return level == null ? null : SpawnerManager.world(level);
    }

    private static DoorWorldStore doorStoreOf(ServerPlayer player) {
        if (player == null || player.serverLevel() == null) {
            return null;
        }
        var server = player.serverLevel().getServer();
        return server == null ? null : DoorManager.world(server);
    }

    private static String targetOf(ItemStack stack) {
        if (stack == null || stack.getTag() == null) {
            return "";
        }
        return stack.getTag().getString(ToolStickItem.TAG_TARGET);
    }

    private static String groupOf(ItemStack stack) {
        if (stack == null || stack.getTag() == null) {
            return "";
        }
        return stack.getTag().getString(ToolStickItem.TAG_GROUP);
    }

    /** @return 战利品表 id 列表（按字典序；{@code LootConfig} 未加载时为空表） */
    private static List<String> lootTableIds() {
        try {
            return LootConfig.tableIds();
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 读取战利品表列表失败：{}", e.toString());
            return List.of();
        }
    }

    /**
     * 把一批 id 转成选择界面的选项列表（按 id 字典序、labelKey = 前缀 + id）。
     *
     * <p>纯逻辑、无 IO，测试直接断言「排序 + 前缀拼接 + 空表」。</p>
     *
     * @param ids         id 集合（null 视为空表）
     * @param labelPrefix labelKey 前缀（null/空 = 不设 labelKey，客户端显示 id）
     * @return 选项列表（不可变）
     */
    public static List<Option> idOptions(java.util.Collection<String> ids, String labelPrefix) {
        List<String> sortedIds = sorted(ids);
        List<Option> options = new ArrayList<>(sortedIds.size());
        String prefix = labelPrefix == null ? "" : labelPrefix;
        for (String id : sortedIds) {
            if (id == null || id.isBlank()) {
                continue;
            }
            options.add(new Option(id, prefix.isEmpty() ? "" : prefix + id));
        }
        return List.copyOf(options);
    }

    private static List<String> sorted(java.util.Collection<String> keys) {
        List<String> out = new ArrayList<>(keys == null ? List.of() : keys);
        Collections.sort(out);
        return out;
    }

    /** 发包；未注册时降级为可读提示（只 WARN 一次）。 */
    private static void send(ServerPlayer player, int kind, int hand, String titleKey,
                             String current, List<Option> options) {
        if (player == null) {
            return;
        }
        try {
            PacketHandler.sendToPlayer(player, new S2CToolSelectOptionsPacket(kind, hand, titleKey,
                    current == null ? "" : current, options));
        } catch (RuntimeException e) {
            warnNetwork(e);
            present(player, KEY_NET_MISSING, null, ChatFormatting.RED);
        }
    }

    /** 网络包未注册时只 WARN 一次，避免每次右键都刷日志。 */
    private static void warnNetwork(RuntimeException e) {
        if (!networkWarned) {
            networkWarned = true;
            DeltaNexus.LOGGER.warn("[DN] 辅助物品配置界面的网络包未注册"
                    + "（S2CToolSelectOptionsPacket / S2CToolPanelPacket / C2SToolSelectPacket），"
                    + "请在 ToolPackets#register() 追加注册行：{}", e.toString());
        }
    }

    /** 发一条玩家提示（{@code args == null} 时按无参翻译处理）。 */
    private static void present(ServerPlayer player, String key, String arg, ChatFormatting color) {
        if (player == null) {
            return;
        }
        Component message = arg == null
                ? Component.translatable(key).withStyle(color)
                : Component.translatable(key, arg).withStyle(color);
        player.displayClientMessage(message, true);
    }
}
