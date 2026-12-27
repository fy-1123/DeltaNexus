package com.deltanexus.system.tool;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.config.JsonConfigWriter;
import com.deltanexus.system.door.DoorEntry;
import com.deltanexus.system.door.DoorManager;
import com.deltanexus.system.door.DoorStateService;
import com.deltanexus.system.door.DoorWorldStore;
import com.deltanexus.system.extract.ExtractConfig;
import com.deltanexus.system.extract.ExtractNames;
import com.deltanexus.system.extract.ExtractPoint;
import com.deltanexus.system.extract.ExtractSettlementMode;
import com.deltanexus.system.extract.ExtractShape;
import com.deltanexus.system.extract.ExtractTime;
import com.deltanexus.system.loot.LootBinding;
import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.loot.LootRoll;
import com.deltanexus.system.loot.LootTable;
import com.deltanexus.system.match.core.MapConfigService;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldRuleConfig;
import com.deltanexus.system.match.worldrule.WorldRuleService;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SMapConfigActionPacket;
import com.deltanexus.system.network.packet.S2CMapConfigPacket;
import com.deltanexus.system.spawner.Spawner;
import com.deltanexus.system.spawner.SpawnerManager;
import com.deltanexus.system.spawner.SpawnerWorldStore;
import com.deltanexus.system.value.ItemValueService;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 配置辅助物品（W7 起，W12 扩充到九种标记棒）。
 *
 * <p>所有棒共用本类，用 {@link Mode} 区分行为。统一交互（用户 W11/W12 反馈）：</p>
 * <ol>
 *   <li><b>手持右键（不点方块）</b> → 服务端推选择界面（{@link ToolSelectionService}，
 *       包 {@code S2CToolSelectOptionsPacket}）；</li>
 *   <li><b>对目标方块右键</b> → 按 NBT 里的目标真正写配置（{@link #useOn}）。</li>
 * </ol>
 *
 * <p>目标信息写在物品 NBT（见 {@code TAG_*} 常量），既可由选择界面写、也可由
 * {@code /dn tool ...} 指令写，{@link #useOn} 只认 NBT，两条路径完全一致。</p>
 *
 * <table border="1">
 *   <caption>模式一览</caption>
 *   <tr><th>模式</th><th>选择界面</th><th>右键写盘</th></tr>
 *   <tr><td>{@link Mode#EXTRACT}</td><td>撤离点 + 编辑菜单（形状/需求/时间/启用）</td>
 *       <td>{@code extract/points.json}</td></tr>
 *   <tr><td>{@link Mode#RAID_SPAWN}</td><td>战局</td><td>{@code match/raids/<id>.json} 的 {@code spawns}</td></tr>
 *   <tr><td>{@link Mode#SPAWNER_POINT}</td><td>刷兵器 + 录入模式</td>
 *       <td>{@code spawners.json} 的 {@code points}（支持矩形区域批量）</td></tr>
 *   <tr><td>{@link Mode#LOOT_ROLL}</td><td>战利品表</td><td><b>只 roll 不发放</b>，聊天回显</td></tr>
 *   <tr><td>{@link Mode#VALUE}</td><td>无（右键即读）</td><td>无（回显价值）</td></tr>
 *   <tr><td>{@link Mode#WORLD_RULE}</td><td>维度 + 功能</td><td>{@code world_rules.json} 开关</td></tr>
 *   <tr><td>{@link Mode#TELEPORT}</td><td>点位</td><td>传送（OP2）/ 旁观视角</td></tr>
 * </table>
 *
 * <p><b>服务端语义</b>：写盘只在服务端做，客户端只回成功以播放挥手动画；写盘后一律回读校验
 * （{@link JsonConfigWriter#writeJsonNow} 吞 IOException），失败给红字消息，绝不静默丢数据。</p>
 */
public class ToolStickItem extends Item {

    /**
     * 行为模式；{@code id} 即物品注册名后缀（也是语言键 {@code item.deltanexus.<id>} 的后缀）。
     *
     * <p><b>枚举顺序是存档契约</b>：{@code Mode} 与 {@link ToolItems} 的注册顺序一一对应，
     * 不要为了「按组排列」重排——B6 只加 {@link #group()} 字段，排序交给
     * {@link ToolGroup#DISPLAY_ORDER} 在展示层做。</p>
     */
    public enum Mode {
        /** 撤离点棒（搜打撤组）。 */
        EXTRACT("extract_stick", ToolGroup.RAID),
        /** 战局出生点棒（搜打撤组）。 */
        RAID_SPAWN("raid_spawn_stick", ToolGroup.RAID),
        /** 刷兵点棒（搜打撤组）。 */
        SPAWNER_POINT("spawner_point_stick", ToolGroup.RAID),
        /** 战利品试抽棒（战利品组）。 */
        LOOT_ROLL("loot_roll_stick", ToolGroup.LOOT),
        /** 价值棒（战利品组）。 */
        VALUE("value_stick", ToolGroup.LOOT),
        /** 世界规则快捷棒（世界组）。 */
        WORLD_RULE("world_rule_stick", ToolGroup.WORLD),
        /** 传送/观察点棒（世界组）。 */
        TELEPORT("teleport_stick", ToolGroup.WORLD),
        /** 门卡绑定棒（搜打撤组，26期）：选卡后对门右键登记并绑定，潜行右键解除登记。 */
        DOOR_CARD("door_card_stick", ToolGroup.RAID);

        private final String id;
        private final ToolGroup group;

        Mode(String id, ToolGroup group) {
            this.id = id;
            this.group = group;
        }

        /** @return 注册名（物品 id 后缀 / 语言键后缀） */
        public String id() {
            return id;
        }

        /** @return 场景分组（B6，§6-6；只影响展示顺序与 tooltip，不影响 id） */
        public ToolGroup group() {
            return group;
        }

        /** @return 该模式右键时是否必须先有 NBT 目标 */
        public boolean needsTarget() {
            return this == EXTRACT || this == RAID_SPAWN || this == SPAWNER_POINT
                    || this == WORLD_RULE || this == TELEPORT || this == DOOR_CARD;
        }
    }

    /** NBT：目标 id（撤离点 id / 战局 id / 刷兵器名 / 爆破战局 id / 战利品表 id）。 */
    public static final String TAG_TARGET = "dn.tool.target";

    /** NBT：点位组名（炸弹安放/拆包点棒）。 */
    public static final String TAG_GROUP = "dn.tool.group";

    /** NBT：第一个角点（撤离点棒 / 刷兵矩形区域）。 */
    public static final String TAG_P1 = "dn.tool.p1";

    /** NBT：第一个角点所在维度。 */
    public static final String TAG_DIM = "dn.tool.dim";

    /** NBT：撤离点形状（{@code box} / {@code cylinder}）。 */
    public static final String TAG_SHAPE = "dn.tool.shape";

    /** NBT：撤离点是否启用（默认 true）。 */
    public static final String TAG_ENABLED = "dn.tool.enabled";

    /** NBT：撤离点需求模式（{@code none}/{@code lever}/{@code item}/{@code currency}）。 */
    public static final String TAG_REQUIREMENT = "dn.tool.requirement";

    /** NBT：撤离点时间（{@code int[]{warmup, open, stay, round}}）。 */
    public static final String TAG_TIME = "dn.tool.time";

    /** NBT：撤离点棒绑定的战局 id（27 期战局绑定式）。 */
    public static final String TAG_RAID = "dn.tool.raid";

    /** NBT：撤离点在该战局里的出现概率（0..1，默认 1.0 = 必出）。 */
    public static final String TAG_PROBABILITY = "dn.tool.probability";

    /** NBT：撤离点每局最多开启次数（默认 1；0 = 不限）。 */
    public static final String TAG_MAX_OPENS = "dn.tool.max_opens";

    /** NBT：撤离点结算方式（{@code stay} / {@code round_end}）。 */
    public static final String TAG_SETTLEMENT = "dn.tool.settlement";

    /** NBT：刷兵点棒录入模式（true = 矩形区域）。 */
    public static final String TAG_AREA = "dn.tool.area";

    /** NBT：矩形区域步长（格）。 */
    public static final String TAG_STEP = "dn.tool.step";

    /** NBT：世界规则棒的维度 id。 */
    public static final String TAG_RULE_DIM = "dn.tool.rule.dim";

    /** NBT：世界规则棒的功能 id。 */
    public static final String TAG_RULE_FEATURE = "dn.tool.rule.feature";

    /** NBT：传送棒的目标点位（{@code dim|x|y|z|label}）。 */
    public static final String TAG_TELEPORT = "dn.tool.teleport";

    /** NBT：旁观前保存的游戏模式（{@code GameType.name()}）。 */
    public static final String TAG_PREV_GAMEMODE = "dn.tool.prev.gamemode";

    /** 矩形区域批量录入的最大点数（防止手滑画 200x200 卡死服务端）。 */
    public static final int MAX_AREA_POINTS = 128;

    /** 矩形区域默认步长（格）。 */
    public static final int DEFAULT_AREA_STEP = 2;

    /** 圆柱模式默认高度（格）。 */
    public static final double CYLINDER_HEIGHT = 4.0D;

    // ---- 语言键（W12 新增，需 Lead 补 zh_cn/en_us） ----
    private static final String KEY_TOOLTIP_TARGET = "tooltip.dn.tool.target";
    private static final String KEY_TOOLTIP_GROUP = "tooltip.dn.tool.group";
    private static final String KEY_TOOLTIP_SELECT = "tooltip.dn.tool.select";
    private static final String KEY_TOOLTIP_STATE = "tooltip.dn.tool.state";
    /** 第一行「用途」语言键前缀（W14）：{@code tooltip.dn.tool.usage.<mode 小写>}。 */
    private static final String KEY_TOOLTIP_USAGE_PREFIX = "tooltip.dn.tool.usage.";
    private static final String KEY_STATE_EXTRACT = "tooltip.dn.tool.state.extract";
    private static final String KEY_STATE_ENABLED = "tooltip.dn.tool.state.enabled";
    private static final String KEY_STATE_DISABLED = "tooltip.dn.tool.state.disabled";
    private static final String KEY_STATE_SPAWNER_AREA = "tooltip.dn.tool.state.spawner_area";
    private static final String KEY_STATE_SPAWNER_SINGLE = "tooltip.dn.tool.state.spawner_single";
    private static final String KEY_STATE_WORLD_RULE = "tooltip.dn.tool.state.world_rule";
    private static final String KEY_STATE_TELEPORT = "tooltip.dn.tool.state.teleport";
    private static final String KEY_EXTRACT_POS1 = "msg.dn.tool.extract.pos1";
    private static final String KEY_EXTRACT_CENTER = "msg.dn.tool.extract.center";
    private static final String KEY_EXTRACT_RADIUS = "msg.dn.tool.extract.radius";
    private static final String KEY_EXTRACT_DONE = "msg.dn.tool.extract.done";
    private static final String KEY_RAID_MISSING = "msg.dn.tool.raid.missing";
    private static final String KEY_DOOR_CARD_REGISTERED = "msg.dn.tool.doorcard.registered";
    private static final String KEY_DOOR_CARD_BOUND = "msg.dn.tool.doorcard.bound";
    private static final String KEY_DOOR_CARD_ALREADY = "msg.dn.tool.doorcard.already";
    private static final String KEY_DOOR_CARD_REMOVED = "msg.dn.tool.doorcard.removed";
    private static final String KEY_DOOR_CARD_NOT_DOOR = "msg.dn.tool.doorcard.not_a_door";
    private static final String KEY_DOOR_CARD_NOT_MANAGED = "msg.dn.tool.doorcard.not_managed";
    private static final String KEY_RAID_ADDED = "msg.dn.tool.raid.added";
    private static final String KEY_SPAWNER_MISSING = "msg.dn.tool.spawner.missing";
    private static final String KEY_POINT_ADDED = "msg.dn.tool.point.added";
    private static final String KEY_POINT_AREA = "msg.dn.tool.point.area";
    private static final String KEY_LOOT_MISSING = "msg.dn.tool.loot.missing";
    private static final String KEY_LOOT_DRY_RUN = "msg.dn.tool.loot.dry.run";
    private static final String KEY_LOOT_EMPTY = "msg.dn.tool.loot.empty";
    private static final String KEY_VALUE_ITEM = "msg.dn.tool.value.item";
    private static final String KEY_VALUE_BLOCK = "msg.dn.tool.value.block";
    private static final String KEY_VALUE_NONE = "msg.dn.tool.value.none";
    private static final String KEY_RULE_MISSING = "msg.dn.tool.rule.missing";
    private static final String KEY_RULE_TOGGLED = "msg.dn.tool.rule.toggled";
    private static final String KEY_TELEPORT_NO_POINT = "msg.dn.tool.teleport.none";
    private static final String KEY_TELEPORT_DENIED = "msg.dn.tool.teleport.denied";
    private static final String KEY_TELEPORT_DONE = "msg.dn.tool.teleport.done";
    private static final String KEY_TELEPORT_SPECTATE = "msg.dn.tool.teleport.spectate";
    private static final String KEY_TELEPORT_RESTORE = "msg.dn.tool.teleport.restore";
    private static final String KEY_WRITE_FAILED = "msg.dn.tool.write.failed";
    /** 没有可写入的刷兵器（无 %s，与 {@link #KEY_SPAWNER_MISSING} 分开避免占位符错位）。 */
    private static final String KEY_SPAWNER_NONE = "msg.dn.tool.spawner.none";
    /** 区域录入完成（4 参数，与失败提示 {@link #KEY_POINT_AREA} 分开）。 */
    private static final String KEY_POINT_AREA_DONE = "msg.dn.tool.point.area.done";
    /** 战利品表不存在（1 参数，与 {@link #KEY_LOOT_MISSING} 分开）。 */
    private static final String KEY_LOOT_TABLE_MISSING = "msg.dn.tool.loot.table.missing";
    /** 手上没有可估值物品（无参数，与 {@link #KEY_VALUE_NONE} 分开）。 */
    private static final String KEY_VALUE_NONE_HAND = "msg.dn.tool.value.none.hand";

    private final Mode mode;

    /**
     * @param properties 物品属性
     * @param mode       行为模式（null 按 {@link Mode#EXTRACT}）
     */
    public ToolStickItem(Item.Properties properties, Mode mode) {
        super(properties);
        this.mode = mode == null ? Mode.EXTRACT : mode;
    }

    /** @return 行为模式 */
    public Mode mode() {
        return mode;
    }

    // ------------------------------------------------------------------
    // 右键入口
    // ------------------------------------------------------------------

    /**
     * 手持右键（不点方块）。
     *
     * <p>{@link Mode#TELEPORT} 有目标点位时直接传送；{@link Mode#VALUE} 回显手持物品价值；
     * 其余模式一律打开选择界面。</p>
     */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level == null || level.isClientSide) {
            return InteractionResultHolder.sidedSuccess(stack, level != null && level.isClientSide);
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.pass(stack);
        }
        try {
            switch (mode) {
                case TELEPORT -> {
                    if (tagString(stack, TAG_TELEPORT).isEmpty()) {
                        ToolSelectionService.openFor(serverPlayer, hand);
                    } else if (serverPlayer.isShiftKeyDown()) {
                        toggleSpectate(serverPlayer, stack);
                    } else {
                        teleportToPoint(serverPlayer, stack);
                    }
                }
                case VALUE -> showValue(serverPlayer, stack, null);
                default -> ToolSelectionService.openFor(serverPlayer, hand);
            }
        } catch (RuntimeException e) {
            warnFailure(serverPlayer, stack, e);
        }
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        if (level == null) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            // 客户端只回成功（挥手/音效），真正写盘在服务端
            return InteractionResult.SUCCESS;
        }
        if (!(context.getPlayer() instanceof ServerPlayer player)
                || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        ItemStack stack = context.getItemInHand();
        BlockPos pos = context.getClickedPos();
        String target = tagString(stack, TAG_TARGET);
        try {
            if (mode == Mode.EXTRACT && (target.isEmpty() || raidOf(stack).isEmpty())) {
                // 战局绑定式：先选战局再选撤离点，任一未选都直接弹选择界面
                ToolSelectionService.openFor(player, context.getHand());
                return InteractionResult.SUCCESS;
            }
            if (mode.needsTarget() && target.isEmpty()) {
                // 还没选目标：直接弹选择界面（用户反馈：不再让人去敲 /dn tool ...）
                ToolSelectionService.openFor(player, context.getHand());
                return InteractionResult.SUCCESS;
            }
            return switch (mode) {
                case EXTRACT -> useExtract(player, stack, pos, target, serverLevel);
                case RAID_SPAWN -> useRaidSpawn(player, serverLevel, pos, target);
                case DOOR_CARD -> useDoorCard(player, stack, pos, target, serverLevel);
                case SPAWNER_POINT -> useSpawnerPoint(player, stack, serverLevel, pos, target);
                case LOOT_ROLL -> useLootRoll(player, stack, serverLevel, pos, target);
                case VALUE -> showValue(player, stack, pos);
                case WORLD_RULE -> useWorldRule(player, stack);
                case TELEPORT -> {
                    if (player.isShiftKeyDown()) {
                        toggleSpectate(player, stack);
                    } else {
                        teleportToPoint(player, stack);
                    }
                    yield InteractionResult.CONSUME;
                }
            };
        } catch (RuntimeException e) {
            warnFailure(player, stack, e);
            return InteractionResult.FAIL;
        }
    }

    // ------------------------------------------------------------------
    // NBT 读取工具（选择界面/测试共用）
    // ------------------------------------------------------------------

    /**
     * 读字符串 NBT。
     *
     * @param stack 物品（null → ""）
     * @param key   NBT 键
     * @return 去空白后的值（缺失返回 ""）
     */
    public static String tagString(ItemStack stack, String key) {
        if (stack == null || key == null || !stack.hasTag()) {
            return "";
        }
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(key)) {
            return "";
        }
        String value = tag.getString(key);
        return value == null ? "" : value.trim();
    }

    /** @return 布尔 NBT（缺失返回 {@code fallback}） */
    public static boolean tagBool(ItemStack stack, String key, boolean fallback) {
        if (stack == null || key == null || !stack.hasTag()) {
            return fallback;
        }
        CompoundTag tag = stack.getTag();
        return tag != null && tag.contains(key) ? tag.getBoolean(key) : fallback;
    }

    /** @return 整数 NBT（缺失返回 {@code fallback}） */
    public static int tagInt(ItemStack stack, String key, int fallback) {
        if (stack == null || key == null || !stack.hasTag()) {
            return fallback;
        }
        CompoundTag tag = stack.getTag();
        return tag != null && tag.contains(key) ? tag.getInt(key) : fallback;
    }

    /** @return 撤离点形状 id（默认 {@code box}） */
    public static String shapeOf(ItemStack stack) {
        String raw = tagString(stack, TAG_SHAPE);
        ExtractShape shape = ExtractShape.byId(raw);
        return shape == null ? ExtractShape.BOX.id() : shape.id();
    }

    /** @return 撤离点是否启用（默认 true） */
    public static boolean enabledOf(ItemStack stack) {
        return tagBool(stack, TAG_ENABLED, true);
    }

    /** @return 撤离点需求模式 id（默认 {@code none}） */
    public static String requirementOf(ItemStack stack) {
        String raw = tagString(stack, TAG_REQUIREMENT);
        return raw.isEmpty() ? "none" : raw;
    }

    /**
     * @param stack 撤离点棒
     * @return {@code int[]{warmup, open, stay, round}}；未设置时用 {@link ExtractTime} 默认值
     */
    public static int[] timeOf(ItemStack stack) {
        if (stack != null && stack.hasTag()) {
            CompoundTag tag = stack.getTag();
            if (tag != null && tag.contains(TAG_TIME)) {
                int[] raw = tag.getIntArray(TAG_TIME);
                if (raw.length == 3 || raw.length == 4) {
                    int round = raw.length == 4 ? Math.max(0, raw[3]) : ExtractTime.defaults().roundSeconds();
                    return new int[]{Math.max(0, raw[0]), Math.max(1, raw[1]), Math.max(1, raw[2]), round};
                }
            }
        }
        ExtractTime defaults = ExtractTime.defaults();
        return new int[]{defaults.warmupSeconds(), defaults.openSeconds(), defaults.staySeconds(),
                defaults.roundSeconds()};
    }

    /** @return 撤离点棒绑定的战局 id（未绑定返回 ""） */
    public static String raidOf(ItemStack stack) {
        return tagString(stack, TAG_RAID);
    }

    /** @return 该撤离点在战局里的出现概率（0..1，默认 1.0 = 必出） */
    public static double probabilityOf(ItemStack stack) {
        if (stack != null && stack.hasTag()) {
            CompoundTag tag = stack.getTag();
            if (tag != null && tag.contains(TAG_PROBABILITY)) {
                return Math.max(0.0D, Math.min(1.0D, tag.getDouble(TAG_PROBABILITY)));
            }
        }
        return 1.0D;
    }

    /** @return 每局最多开启次数（默认 1；0 = 不限） */
    public static int maxOpensOf(ItemStack stack) {
        return Math.max(0, tagInt(stack, TAG_MAX_OPENS, 1));
    }

    /** @return 结算方式 id（默认 stay） */
    public static String settlementOf(ItemStack stack) {
        ExtractSettlementMode mode = ExtractSettlementMode.byId(tagString(stack, TAG_SETTLEMENT));
        return mode == null ? ExtractSettlementMode.STAY.id() : mode.id();
    }

    /** @return 刷兵点棒是否矩形区域模式 */
    public static boolean areaOf(ItemStack stack) {
        return tagBool(stack, TAG_AREA, false);
    }

    /** @return 矩形区域步长（1..32） */
    public static int areaStepOf(ItemStack stack) {
        int step = tagInt(stack, TAG_STEP, DEFAULT_AREA_STEP);
        return Math.max(1, Math.min(32, step));
    }

    // ------------------------------------------------------------------
    // 撤离点：两点圈 AABB / 中心+半径 → points.json
    // ------------------------------------------------------------------

    private InteractionResult useExtract(ServerPlayer player, ItemStack stack, BlockPos pos,
                                         String pointId, ServerLevel level) {
        CompoundTag tag = stack.getOrCreateTag();
        String dimension = level.dimension().location().toString();
        boolean cylinder = ExtractShape.CYLINDER.id().equals(shapeOf(stack));
        int[] first = tag.contains(TAG_P1) ? tag.getIntArray(TAG_P1) : new int[0];
        boolean sameDim = dimension.equals(tag.getString(TAG_DIM));
        if (first.length != 3 || !sameDim) {
            tag.putIntArray(TAG_P1, new int[]{pos.getX(), pos.getY(), pos.getZ()});
            tag.putString(TAG_DIM, dimension);
            player.displayClientMessage(cylinder
                    ? ToolText.step(KEY_EXTRACT_CENTER, "已记录圆柱中心（%s）。再右键一次设置半径。", pointId)
                    : ToolText.step(KEY_EXTRACT_POS1, "已记录角点 A（%s）。再右键一次点 B 圈出区域。", pointId), false);
            return InteractionResult.CONSUME;
        }

        Path file = ExtractConfig.standardPath();
        JsonObject root = JsonConfigWriter.readJson(file);
        if (root == null) {
            root = new JsonObject();
            root.addProperty("version", ExtractConfig.DEFAULT_VERSION);
        }
        JsonObject points = root.has("points") && root.get("points").isJsonObject()
                ? root.getAsJsonObject("points") : new JsonObject();
        // 保底：文件里已有同 id 点位时保留它的需求/时间等字段，只覆盖几何信息
        JsonObject point = points.has(pointId) && points.get(pointId).isJsonObject()
                ? points.getAsJsonObject(pointId).deepCopy()
                : ExtractPoint.defaultJson(pointId);
        point.addProperty("dimension", dimension);
        point.addProperty("enabled", enabledOf(stack));
        applyTagSettings(point, stack);

        String summary;
        if (cylinder) {
            double cx = first[0] + 0.5D;
            double cy = first[1];
            double cz = first[2] + 0.5D;
            double dx = (pos.getX() + 0.5D) - cx;
            double dz = (pos.getZ() + 0.5D) - cz;
            double radius = Math.max(0.5D, Math.sqrt(dx * dx + dz * dz));
            point.addProperty("shape", ExtractShape.CYLINDER.id());
            JsonObject cyl = new JsonObject();
            cyl.addProperty("x", cx);
            cyl.addProperty("y", cy);
            cyl.addProperty("z", cz);
            cyl.addProperty("radius", radius);
            cyl.addProperty("height", CYLINDER_HEIGHT);
            point.add("cylinder", cyl);
            point.remove("box");
            summary = String.format("中心 %.1f,%.0f,%.1f 半径 %.1f", cx, cy, cz, radius);
            points.add(pointId, point);
            root.add("points", points);
            if (!writeVerified(player, file, root)) {
                return InteractionResult.FAIL;
            }
            ExtractConfig.reload();
            tag.remove(TAG_P1);
            tag.remove(TAG_DIM);
            return finishExtractWrite(player, stack, pointId, summary);
        }

        double minX = Math.min(first[0], pos.getX());
        double minY = Math.min(first[1], pos.getY());
        double minZ = Math.min(first[2], pos.getZ());
        // 方块坐标 → 方块边界（最大角 +1），保证圈住的方块整块在区域内
        double maxX = Math.max(first[0], pos.getX()) + 1.0D;
        double maxY = Math.max(first[1], pos.getY()) + 1.0D;
        double maxZ = Math.max(first[2], pos.getZ()) + 1.0D;
        point.addProperty("shape", ExtractShape.BOX.id());
        JsonObject box = new JsonObject();
        box.addProperty("min_x", minX);
        box.addProperty("min_y", minY);
        box.addProperty("min_z", minZ);
        box.addProperty("max_x", maxX);
        box.addProperty("max_y", maxY);
        box.addProperty("max_z", maxZ);
        point.add("box", box);
        point.remove("cylinder");
        points.add(pointId, point);
        root.add("points", points);
        if (!writeVerified(player, file, root)) {
            return InteractionResult.FAIL;
        }
        ExtractConfig.reload();
        tag.remove(TAG_P1);
        tag.remove(TAG_DIM);
        return finishExtractWrite(player, stack, pointId,
                String.format("%.1f,%.1f,%.1f → %.1f,%.1f,%.1f", minX, minY, minZ, maxX, maxY, maxZ));
    }

    /**
     * 几何写盘后的收尾：按 NBT 上绑定的战局把点挂进 {@code raids/<id>.json} 的
     * {@code extract_points}，并按 NBT 概率写 {@code extract_probabilities}
     * （≥0.999 视为必出，去掉该键）。
     *
     * @param summary 几何摘要（写成功消息用）
     * @return 成功 CONSUME；战局文件缺失或写盘校验失败返回 FAIL
     */
    private InteractionResult finishExtractWrite(ServerPlayer player, ItemStack stack, String pointId,
                                                 String summary) {
        String raidId = raidOf(stack);
        if (!raidId.isEmpty()) {
            Path raidFile = MatchRegistry.raidsDir().resolve(raidId + ".json");
            JsonObject raidRoot = Files.exists(raidFile) ? JsonConfigWriter.readJson(raidFile) : null;
            if (raidRoot == null) {
                player.displayClientMessage(ToolText.fail(KEY_RAID_MISSING,
                        "找不到战局 %s 的定义文件。", raidId), false);
                return InteractionResult.FAIL;
            }
            JsonArray extracts = raidRoot.has("extract_points") && raidRoot.get("extract_points").isJsonArray()
                    ? raidRoot.getAsJsonArray("extract_points") : new JsonArray();
            boolean present = false;
            for (JsonElement element : extracts) {
                if (element != null && element.isJsonPrimitive()
                        && element.getAsJsonPrimitive().isString()
                        && pointId.equals(element.getAsString())) {
                    present = true;
                    break;
                }
            }
            if (!present) {
                extracts.add(pointId);
            }
            raidRoot.add("extract_points", extracts);
            double probability = probabilityOf(stack);
            JsonObject probabilities = raidRoot.has("extract_probabilities")
                    && raidRoot.get("extract_probabilities").isJsonObject()
                    ? raidRoot.getAsJsonObject("extract_probabilities") : new JsonObject();
            if (probability >= 0.999D) {
                probabilities.remove(pointId);
            } else {
                probabilities.addProperty(pointId, probability);
            }
            if (probabilities.size() == 0) {
                raidRoot.remove("extract_probabilities");
            } else {
                raidRoot.add("extract_probabilities", probabilities);
            }
            if (!writeVerified(player, raidFile, raidRoot)) {
                return InteractionResult.FAIL;
            }
            MatchRegistry.reload();
            // 28期反馈：写盘后立刻把最新地图配置快照推给该玩家并把这张地图设为全息预览，
            // 否则新建/改过的撤离点要等重开面板或下次登录才画出全息。
            pushMapSnapshot(player, raidId);
        }
        player.displayClientMessage(ToolText.ok(KEY_EXTRACT_DONE, "撤离点 %s 已写入：%s", pointId, summary), false);
        return InteractionResult.CONSUME;
    }

    /**
     * 把 NBT 上的需求/时间/启用写进撤离点 JSON（选择界面编辑的字段）。
     *
     * @param point 撤离点 JSON（就地修改）
     * @param stack 撤离点棒
     */
    private static void applyTagSettings(JsonObject point, ItemStack stack) {
        point.addProperty("enabled", enabledOf(stack));
        String requirement = requirementOf(stack);
        JsonObject req = point.has("requirement") && point.get("requirement").isJsonObject()
                ? point.getAsJsonObject("requirement") : new JsonObject();
        req.addProperty("mode", requirement);
        point.add("requirement", req);
        int[] time = timeOf(stack);
        JsonObject timeJson = point.has("time") && point.get("time").isJsonObject()
                ? point.getAsJsonObject("time") : ExtractTime.defaults().toJson();
        timeJson.addProperty("warmup_seconds", time[0]);
        timeJson.addProperty("open_seconds", time[1]);
        timeJson.addProperty("stay_seconds", time[2]);
        timeJson.addProperty("round_seconds", time[3]);
        point.add("time", timeJson);
        point.addProperty("settlement", settlementOf(stack));
        point.addProperty("max_opens", maxOpensOf(stack));
    }

    /**
     * 把最新地图配置快照推给玩家，并把指定战局设为全息预览（28期反馈：全息要即时刷新）。
     *
     * @param player 玩家
     * @param raidId 战局 id（空值不推）
     */
    public static void pushMapSnapshot(ServerPlayer player, String raidId) {
        if (player == null || raidId == null || raidId.isBlank()) {
            return;
        }
        PacketHandler.sendToPlayer(player, new S2CMapConfigPacket(
                true, "", raidId, C2SMapConfigActionPacket.map(MapConfigService.list()), raidId));
    }

    // ------------------------------------------------------------------
    // 战局出生点：raids/<id>.json 的 spawns 追加
    // ------------------------------------------------------------------

    private InteractionResult useRaidSpawn(ServerPlayer player, ServerLevel level,
                                           BlockPos pos, String raidId) {
        Path file = MatchRegistry.raidsDir().resolve(raidId + ".json");
        JsonObject root = Files.exists(file) ? JsonConfigWriter.readJson(file) : null;
        if (root == null) {
            player.displayClientMessage(ToolText.fail(KEY_RAID_MISSING,
                    "找不到战局 %s 的定义文件。", raidId), false);
            return InteractionResult.FAIL;
        }
        JsonArray spawns = root.has("spawns") && root.get("spawns").isJsonArray()
                ? root.getAsJsonArray("spawns") : new JsonArray();
        JsonObject spawn = new JsonObject();
        spawn.addProperty("x", pos.getX() + 0.5D);
        spawn.addProperty("y", pos.getY() + 1.0D);
        spawn.addProperty("z", pos.getZ() + 0.5D);
        spawn.addProperty("yaw", player.getYRot());
        spawn.addProperty("pitch", 0.0F);
        spawn.addProperty("weight", 1);
        spawns.add(spawn);
        root.add("spawns", spawns);
        if (!writeVerified(player, file, root)) {
            return InteractionResult.FAIL;
        }
        MatchRegistry.reload();
        // M1①：加完点立刻把最新地图配置快照推给该玩家，并把这张地图设为全息预览
        pushMapSnapshot(player, raidId);
        player.displayClientMessage(ToolText.ok(KEY_RAID_ADDED, "战局 %s 已添加出生点 %s", raidId,
                String.format("%.1f, %.1f, %.1f", pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D)), false);
        return InteractionResult.CONSUME;
    }

    // ------------------------------------------------------------------
    // 门卡绑定棒：doors.json 的受管门登记与认卡列表
    // ------------------------------------------------------------------

    private InteractionResult useDoorCard(ServerPlayer player, ItemStack stack, BlockPos pos,
                                          String cardId, ServerLevel level) {
        MinecraftServer server = level == null ? null : level.getServer();
        DoorWorldStore store = server == null ? null : DoorManager.world(server);
        if (store == null) {
            player.displayClientMessage(ToolText.fail("msg.dn.door.no_world",
                    "拿不到当前世界的门禁配置。"), false);
            return InteractionResult.FAIL;
        }
        BlockPos lower = DoorStateService.lowerHalf(level, pos);
        if (lower == null) {
            player.displayClientMessage(ToolText.fail(KEY_DOOR_CARD_NOT_DOOR,
                    "目标不是门（请对准门的下半块）。"), false);
            return InteractionResult.FAIL;
        }
        String dimension = level.dimension().location().toString();
        String where = dimension + " " + lower.getX() + "," + lower.getY() + "," + lower.getZ();
        DoorEntry existing = store.doorAt(dimension, lower.getX(), lower.getY(), lower.getZ());
        if (player.isShiftKeyDown()) {
            if (existing == null) {
                player.displayClientMessage(ToolText.fail(KEY_DOOR_CARD_NOT_MANAGED,
                        "这扇门不在受管表里。"), false);
                return InteractionResult.FAIL;
            }
            store.removeDoor(dimension, lower.getX(), lower.getY(), lower.getZ());
            store.saveNow();
            player.displayClientMessage(ToolText.ok(KEY_DOOR_CARD_REMOVED,
                    "已解除登记：%s", where), false);
            return InteractionResult.CONSUME;
        }
        if (store.card(cardId) == null) {
            player.displayClientMessage(ToolText.fail("msg.dn.door.card.unknown",
                    "没有这张卡：%s", cardId), false);
            return InteractionResult.FAIL;
        }
        List<String> cards = new ArrayList<>();
        boolean onceOnly = false;
        if (existing != null) {
            cards.addAll(existing.cards);
            onceOnly = existing.onceOnly;
        }
        for (String known : cards) {
            if (known != null && known.equalsIgnoreCase(cardId)) {
                player.displayClientMessage(ToolText.info(KEY_DOOR_CARD_ALREADY,
                        "这扇门已经认卡「%s」，无需重复绑定。", cardId), false);
                return InteractionResult.CONSUME;
            }
        }
        cards.add(cardId);
        store.putDoor(new DoorEntry(dimension, lower.getX(), lower.getY(), lower.getZ(),
                List.copyOf(cards), onceOnly));
        store.saveNow();
        player.displayClientMessage(existing == null
                ? ToolText.ok(KEY_DOOR_CARD_REGISTERED,
                        "已登记受管门并绑定卡「%s」（%s）", cardId, where)
                : ToolText.ok(KEY_DOOR_CARD_BOUND, "已为受管门追加卡「%s」（%s）", cardId, where),
                false);
        return InteractionResult.CONSUME;
    }

    // ------------------------------------------------------------------
    // 刷兵点：spawners.json points（单点 / 矩形区域批量）
    // ------------------------------------------------------------------

    private InteractionResult useSpawnerPoint(ServerPlayer player, ItemStack stack, ServerLevel level,
                                              BlockPos pos, String spawnerName) {
        SpawnerWorldStore store = SpawnerManager.world(level);
        Spawner spawner = store == null ? null : store.get(spawnerName);
        if (spawner == null) {
            player.displayClientMessage(ToolText.fail(KEY_SPAWNER_MISSING,
                    "找不到刷兵器 %s。", spawnerName), false);
            return InteractionResult.FAIL;
        }
        if (!areaOf(stack)) {
            Spawner.SpawnerPoint point =
                    newSpawnerPoint(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 0.0D);
            String pointName = store.addPoint(store.uniquePointName("p_"), point);
            if (!spawner.points.contains(pointName)) {
                spawner.points.add(pointName);
            }
            if (!saveStore(player, store)) {
                return InteractionResult.FAIL;
            }
            player.displayClientMessage(ToolText.ok(KEY_POINT_ADDED, "刷兵器 %s 已添加点位 %s（%s）",
                    spawnerName, pointName,
                    String.format("%.1f, %.1f, %.1f", point.x, point.y, point.z)), false);
            return InteractionResult.CONSUME;
        }

        // 矩形区域：第一次右键记 A，第二次记 B 后按步长铺网格
        CompoundTag tag = stack.getOrCreateTag();
        String dimension = level.dimension().location().toString();
        int[] first = tag.contains(TAG_P1) ? tag.getIntArray(TAG_P1) : new int[0];
        if (first.length != 3 || !dimension.equals(tag.getString(TAG_DIM))) {
            tag.putIntArray(TAG_P1, new int[]{pos.getX(), pos.getY(), pos.getZ()});
            tag.putString(TAG_DIM, dimension);
            player.displayClientMessage(ToolText.step(KEY_EXTRACT_POS1,
                    "已记录角点 A（%s）。再右键一次点 B 圈出区域。", spawnerName), false);
            return InteractionResult.CONSUME;
        }
        int step = areaStepOf(stack);
        List<double[]> grid = areaGrid(first, pos, step);
        if (grid.isEmpty()) {
            player.displayClientMessage(ToolText.fail(KEY_POINT_AREA,
                    "区域太小，至少 1x1 格（步长 %s）。", step), false);
            return InteractionResult.FAIL;
        }
        double radius = Math.max(0.5D, step / 2.0D);
        int added = 0;
        for (double[] xz : grid) {
            String pointName = store.addPoint(store.uniquePointName("p_"),
                    newSpawnerPoint(xz[0], pos.getY(), xz[1], radius));
            if (!spawner.points.contains(pointName)) {
                spawner.points.add(pointName);
            }
            added++;
        }
        if (!saveStore(player, store)) {
            return InteractionResult.FAIL;
        }
        tag.remove(TAG_P1);
        tag.remove(TAG_DIM);
        player.displayClientMessage(ToolText.ok(KEY_POINT_AREA_DONE,
                "刷兵器 %s 已按 %s 格步长添加 %s 个区域点位（半径 %s）。",
                spawnerName, step, added, String.format("%.1f", radius)), false);
        return InteractionResult.CONSUME;
    }

    /**
     * 矩形区域的点位网格（纯逻辑，测试直接覆盖）。
     *
     * <p>两个角点按方块中心对齐，沿 X/Z 每 {@code step} 格取一点；总数超过
     * {@link #MAX_AREA_POINTS} 时返回空列表（宁可报错也不让服务端卡住）。</p>
     *
     * @param first 角点 A（方块坐标）
     * @param second 角点 B（方块坐标）
     * @param step  步长（格，≥1）
     * @return 每项 {x, z}（方块中心，double[2]）；超限返回空列表
     */
    public static List<double[]> areaGrid(int[] first, BlockPos second, int step) {
        List<double[]> out = new ArrayList<>();
        if (first == null || first.length != 3 || second == null) {
            return out;
        }
        int safeStep = Math.max(1, step);
        int x0 = Math.min(first[0], second.getX());
        int x1 = Math.max(first[0], second.getX());
        int z0 = Math.min(first[2], second.getZ());
        int z1 = Math.max(first[2], second.getZ());
        int count = 0;
        // 先 Z 后 X（行优先）：同一行的点连续写入，点位命名顺序与区域“行”一致。
        for (int z = z0; z <= z1; z += safeStep) {
            for (int x = x0; x <= x1; x += safeStep) {
                count++;
                if (count > MAX_AREA_POINTS) {
                    return new ArrayList<>();
                }
                out.add(new double[]{x + 0.5D, z + 0.5D});
            }
        }
        return out;
    }

    private static Spawner.SpawnerPoint newSpawnerPoint(double x, double y, double z, double radius) {
        Spawner.SpawnerPoint point = new Spawner.SpawnerPoint();
        point.x = x;
        point.y = y;
        point.z = z;
        point.radius = radius;
        point.enabled = true;
        return point;
    }

    /**
     * 确保 JSON 的某个字符串数组字段包含 {@code group}（已存在则不重复添加）。
     *
     * <p>纯 Gson 操作，测试可直接断言「往返后列表内容不变 + 缺省字段补空数组」。</p>
     *
     * @param definitionJson 定义 JSON（就地修改并返回）
     * @param key            字符串数组字段名（如 {@code extract_points}）
     * @param group          点位组名（空白直接返回）
     * @return 同一个 JSON 对象
     */
    public static JsonObject withGroup(JsonObject definitionJson, String key, String group) {
        if (definitionJson == null || key == null) {
            return definitionJson;
        }
        String safeGroup = group == null ? "" : group.trim();
        if (safeGroup.isEmpty()) {
            return definitionJson;
        }
        JsonArray array;
        JsonElement existing = definitionJson.get(key);
        if (existing != null && existing.isJsonArray()) {
            array = existing.getAsJsonArray();
        } else {
            array = new JsonArray();
            definitionJson.add(key, array);
        }
        for (JsonElement element : array) {
            if (element != null && element.isJsonPrimitive()
                    && safeGroup.equals(element.getAsString())) {
                return definitionJson;
            }
        }
        array.add(safeGroup);
        return definitionJson;
    }

    /**
     * 挑一个能承载该组点位的刷兵器：优先已在组里的点位所属刷兵器，最后取任意一个。
     *
     * @param store 世界刷兵配置（null → null）
     * @param group 点位组名
     * @return 刷兵器名；没有刷兵器时返回 null
     */
    public static String pickPointSpawner(SpawnerWorldStore store, String group) {
        if (store == null || store.spawnersMutable().isEmpty()) {
            return null;
        }
        List<String> members = group == null ? List.of() : store.groups().getOrDefault(group.trim(), List.of());
        for (String member : members) {
            for (var entry : store.spawnersMutable().entrySet()) {
                if (entry.getValue() != null
                        && store.resolvePointTargets(entry.getValue()).contains(member)) {
                    return entry.getKey();
                }
            }
        }
        return store.spawnersMutable().keySet().iterator().next();
    }

    // ------------------------------------------------------------------
    // 战利品试抽：只 roll 不发放
    // ------------------------------------------------------------------

    private InteractionResult useLootRoll(ServerPlayer player, ItemStack stack, ServerLevel level,
                                          BlockPos pos, String target) {
        String tableId = target;
        if (tableId.isEmpty()) {
            tableId = LootBinding.tableAt(level, pos);
        }
        if (tableId == null || tableId.isBlank()) {
            player.displayClientMessage(ToolText.fail(KEY_LOOT_MISSING,
                    "这个方块没绑定战利品表，也没在棒上选表。"), false);
            return InteractionResult.FAIL;
        }
        LootTable table = LootConfig.table(tableId.trim());
        if (table == null) {
            player.displayClientMessage(ToolText.fail(KEY_LOOT_TABLE_MISSING,
                    "找不到战利品表 %s。", tableId), false);
            return InteractionResult.FAIL;
        }
        // 只 roll，不调 LootService.grant（试抽不发放任何东西）
        List<LootRoll.LootDrop> drops = LootRoll.roll(table, player.getRandom());
        player.sendSystemMessage(ToolText.raw(KEY_LOOT_DRY_RUN,
                "试抽战利品表 %s（%s 个条目，本次 %s 条，未发放）：",
                table.id(), table.entryCount(), drops.size()).withStyle(ChatFormatting.AQUA));
        if (drops.isEmpty()) {
            player.sendSystemMessage(ToolText.info(KEY_LOOT_EMPTY, "（空结果）"));
            return InteractionResult.CONSUME;
        }
        int shown = 0;
        for (LootRoll.LootDrop drop : drops) {
            if (shown++ >= 16) {
                player.sendSystemMessage(Component.literal("…").withStyle(ChatFormatting.DARK_GRAY));
                break;
            }
            player.sendSystemMessage(Component.literal("· " + drop.describe())
                    .withStyle(ChatFormatting.GRAY));
        }
        return InteractionResult.CONSUME;
    }

    // ------------------------------------------------------------------
    // 价值棒
    // ------------------------------------------------------------------

    /**
     * 回显价值（读 {@link ItemValueService}，即 ItemValue 配置）。
     *
     * @param player 玩家
     * @param held   手持的物品棒（用于读 NBT 备份路径）
     * @param pos    右键的方块（null = 手持/看向的物品）
     * @return 交互结果
     */
    private InteractionResult showValue(ServerPlayer player, ItemStack held, BlockPos pos) {
        if (pos != null) {
            var state = player.serverLevel().getBlockState(pos);
            ItemStack asItem = new ItemStack(state.getBlock().asItem());
            if (asItem.isEmpty()) {
                player.displayClientMessage(ToolText.info(KEY_VALUE_NONE,
                        "%s 没有对应物品，无法估值。", state.getBlock().getName().getString()), false);
                return InteractionResult.CONSUME;
            }
            long value = ItemValueService.valueOf(asItem);
            player.displayClientMessage(ToolText.value(KEY_VALUE_BLOCK,
                    "%s 价值 %s（单价 %s）", asItem.getHoverName().getString(),
                    formatValue(value), formatValue(ItemValueService.unitValue(asItem))), false);
            return InteractionResult.CONSUME;
        }
        ItemStack inHand = player.getMainHandItem().is(held.getItem())
                ? player.getOffhandItem() : player.getMainHandItem();
        if (inHand.isEmpty()) {
            player.displayClientMessage(ToolText.info(KEY_VALUE_NONE_HAND, "手上没有可估值的物品。"), false);
            return InteractionResult.CONSUME;
        }
        long value = ItemValueService.valueOf(inHand);
        player.displayClientMessage(ToolText.value(KEY_VALUE_ITEM,
                "%s ×%s 价值 %s（单价 %s）", inHand.getHoverName().getString(), inHand.getCount(),
                formatValue(value), formatValue(ItemValueService.unitValue(inHand))), false);
        return InteractionResult.CONSUME;
    }

    private static String formatValue(long value) {
        return java.text.NumberFormat.getIntegerInstance(java.util.Locale.ROOT).format(value);
    }

    // ------------------------------------------------------------------
    // 世界规则快捷棒
    // ------------------------------------------------------------------

    private InteractionResult useWorldRule(ServerPlayer player, ItemStack stack) {
        String dimensionId = tagString(stack, TAG_RULE_DIM);
        String featureId = tagString(stack, TAG_RULE_FEATURE);
        WorldFeature feature = WorldFeature.byId(featureId);
        if (dimensionId.isEmpty() || feature == null) {
            player.displayClientMessage(ToolText.fail(KEY_RULE_MISSING,
                    "还没选维度+功能：手持右键重新选一次。"), false);
            return InteractionResult.FAIL;
        }
        WorldRuleConfig config = WorldRuleConfig.get();
        boolean next = !config.enabled(dimensionId, feature);
        config.setDimension(dimensionId, feature, next);
        config.save();
        WorldRuleService.reload();
        WorldRuleService.sendTo(player);
        player.displayClientMessage(ToolText.ok(KEY_RULE_TOGGLED,
                "%s 的 %s 已%s", dimensionId, feature.id(), next ? "开启" : "关闭"), false);
        return InteractionResult.CONSUME;
    }

    // ------------------------------------------------------------------
    // 传送/观察点棒
    // ------------------------------------------------------------------

    private void teleportToPoint(ServerPlayer player, ItemStack stack) {
        String raw = tagString(stack, TAG_TELEPORT);
        if (raw.isEmpty()) {
            ToolSelectionService.openFor(player, player.getMainHandItem() == stack
                    ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND);
            return;
        }
        String[] parts = raw.split("\\|", 5);
        if (parts.length < 4) {
            player.displayClientMessage(ToolText.fail(KEY_TELEPORT_NO_POINT,
                    "点位数据损坏：%s", raw), false);
            return;
        }
        if (!player.hasPermissions(2)) {
            player.displayClientMessage(ToolText.fail(KEY_TELEPORT_DENIED,
                    "传送需要 OP2 权限。"), false);
            return;
        }
        double x;
        double y;
        double z;
        try {
            x = Double.parseDouble(parts[1]);
            y = Double.parseDouble(parts[2]);
            z = Double.parseDouble(parts[3]);
        } catch (NumberFormatException e) {
            player.displayClientMessage(ToolText.fail(KEY_TELEPORT_NO_POINT,
                    "点位数据损坏：%s", raw), false);
            return;
        }
        String label = parts.length >= 5 ? parts[4] : "";
        ServerLevel target = resolveLevel(player, parts[0]);
        if (target == null) {
            player.displayClientMessage(ToolText.fail(KEY_TELEPORT_NO_POINT,
                    "维度 %s 未加载。", parts[0]), false);
            return;
        }
        player.teleportTo(target, x, y, z, player.getYRot(), player.getXRot());
        player.displayClientMessage(ToolText.ok(KEY_TELEPORT_DONE,
                "已传送到 %s（%s, %s, %s）", label.isEmpty() ? parts[0] : label,
                String.format("%.1f", x), String.format("%.1f", y), String.format("%.1f", z)), false);
    }

    /** 旁观视角：进入时记住原游戏模式，再按一次恢复并回到原位置。 */
    private void toggleSpectate(ServerPlayer player, ItemStack stack) {
        CompoundTag tag = stack.getOrCreateTag();
        GameType previous = player.gameMode.getGameModeForPlayer();
        if (previous == GameType.SPECTATOR && tag.contains(TAG_PREV_GAMEMODE)) {
            GameType restore;
            try {
                restore = GameType.valueOf(tag.getString(TAG_PREV_GAMEMODE));
            } catch (RuntimeException e) {
                restore = GameType.SURVIVAL;
            }
            player.setGameMode(restore);
            tag.remove(TAG_PREV_GAMEMODE);
            player.displayClientMessage(ToolText.ok(KEY_TELEPORT_RESTORE,
                    "已退出旁观视角（恢复 %s）。", restore.name().toLowerCase(java.util.Locale.ROOT)), false);
            return;
        }
        tag.putString(TAG_PREV_GAMEMODE, previous.name());
        player.setGameMode(GameType.SPECTATOR);
        player.displayClientMessage(ToolText.step(KEY_TELEPORT_SPECTATE,
                "已切到旁观视角；对着点位目标再按一次 Shift+右键可恢复。"), false);
        teleportToPoint(player, stack);
    }

    private static ServerLevel resolveLevel(ServerPlayer player, String dimensionId) {
        MinecraftServer server = player.getServer();
        if (server == null || dimensionId == null || dimensionId.isBlank()) {
            return null;
        }
        ResourceLocation key = ResourceLocation.tryParse(dimensionId);
        if (key == null) {
            return null;
        }
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, key));
    }

    // ------------------------------------------------------------------
    // 通用工具
    // ------------------------------------------------------------------

    /** 生成全库唯一的点位名（{@code prefix + n}，从 1 递增）。 */
    public static String uniquePointName(SpawnerWorldStore store, String prefix) {
        if (store == null) {
            return prefix + "1";
        }
        return store.uniquePointName(prefix);
    }

    private boolean saveStore(ServerPlayer player, SpawnerWorldStore store) {
        try {
            if (!store.saveNow()) {
                player.displayClientMessage(ToolText.fail(KEY_WRITE_FAILED,
                        "写盘失败：%s", store.dir()), false);
                return false;
            }
            return true;
        } catch (RuntimeException e) {
            player.displayClientMessage(ToolText.fail(KEY_WRITE_FAILED,
                    "写盘失败：%s", e.toString()), false);
            return false;
        }
    }

    /**
     * 写盘并回读校验（{@link JsonConfigWriter#writeJsonNow} 吞 IOException，
     * 必须回读确认文件存在且能解析）。
     *
     * @return 校验通过返回 true
     */
    private static boolean writeVerified(ServerPlayer player, Path file, JsonObject root) {
        try {
            JsonConfigWriter.writeJsonNow(file, root);
            if (Files.exists(file) && JsonConfigWriter.readJson(file) != null) {
                return true;
            }
        } catch (RuntimeException e) {
            DeltaNexus.LOGGER.warn("[DN] 配置标记棒写盘失败 {}：{}", file, e.toString());
        }
        if (player != null) {
            player.displayClientMessage(ToolText.fail(KEY_WRITE_FAILED,
                    "写盘失败：%s", file), false);
        }
        return false;
    }

    private void warnFailure(ServerPlayer player, ItemStack stack, RuntimeException e) {
        DeltaNexus.LOGGER.warn("[DN] 配置标记棒执行失败（{}）：{}", mode, e.toString());
        player.displayClientMessage(ToolText.fail(KEY_WRITE_FAILED,
                "写盘失败：%s", e.toString()), false);
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        // B6（§6-6）：先报「这根棒属于哪个场景组」——9 根棒分成四组后，玩家先认组再认棒。
        // 组名走语言键 gui.dn.tool.group.<id>，缺键时 translatableWithFallback 显示中文兜底。
        tooltip.add(Component.translatableWithFallback(mode.group().langKey(), groupFallback())
                .withStyle(ChatFormatting.DARK_AQUA));
        // 第二行说「这根棒怎么用」——9 根棒外观相近，靠用途行区分（W14 用户反馈）
        tooltip.add(usageLine());
        CompoundTag tag = stack.getTag();
        if (tag != null) {
            String target = tag.getString(TAG_TARGET);
            if (target != null && !target.isBlank()) {
                String shown = target;
                if (mode == Mode.EXTRACT) {
                    ExtractPoint point = ExtractConfig.points().get(target);
                    shown = ExtractNames.readable(point == null ? null : point.displayNameKey(), target);
                }
                tooltip.add(ToolText.info(KEY_TOOLTIP_TARGET, "目标：%s", shown));
            }
            String group = tag.getString(TAG_GROUP);
            if (group != null && !group.isBlank()) {
                tooltip.add(ToolText.info(KEY_TOOLTIP_GROUP, "点位组：%s", group));
            }
            Component state = stateLine(stack);
            if (!state.getString().isEmpty()) {
                tooltip.add(state);
            }
        }
        // 最后一行的通用操作提示：选择目标 → 对目标方块应用
        tooltip.add(ToolText.raw(KEY_TOOLTIP_SELECT, "手持右键选择目标，再对目标方块右键应用")
                .withStyle(ChatFormatting.DARK_GRAY));
        super.appendHoverText(stack, level, tooltip, flag);
    }

    /** @return 这根棒「怎么用」的一行说明（9 种模式各自的语言键，缺键回退中文） */
    private Component usageLine() {
        String id = mode.name().toLowerCase(java.util.Locale.ROOT);
        return Component.translatableWithFallback(KEY_TOOLTIP_USAGE_PREFIX + id, usageFallback())
                .withStyle(ChatFormatting.GOLD);
    }

    /** @return 分组名的内置中文兜底（语言键缺失时使用，保证不出现裸键名） */
    private String groupFallback() {
        return switch (mode.group()) {
            case RAID -> "搜打撤组";
            case LOOT -> "战利品组";
            case WORLD -> "世界组";
        };
    }

    /** @return 用途行的内置中文兜底（语言键缺失时使用，保证不出现裸键名） */
    private String usageFallback() {
        return switch (mode) {
            case EXTRACT -> "右键空气：选所属战局与撤离点 / 右键方块两次：圈出撤离点区域";
            case RAID_SPAWN -> "右键方块：追加战局出生点 / 右键空气：选择战局";
            case SPAWNER_POINT -> "右键方块：录入刷兵点 / 右键空气：选择刷兵器";
            case LOOT_ROLL -> "右键方块：试抽战利品（只回显，不发放）/ 右键空气：选择战利品表";
            case VALUE -> "右键方块：估算方块价值 / 右键空气：估算手持物品价值";
            case WORLD_RULE -> "右键方块：切换该维度下选中的功能开关";
            case TELEPORT -> "右键：传送到标记点 / 潜行右键：切换旁观视角";
            case DOOR_CARD -> "右键门：登记并绑定所选卡 / 潜行右键：解除登记 / 右键空气：选择卡";
        };
    }

    /** @return 一行状态摘要（形状/区域/规则/点位），没有可显示的返回空组件 */
    private Component stateLine(ItemStack stack) {
        return switch (mode) {
            case EXTRACT -> ToolText.info(KEY_STATE_EXTRACT, "形状：%s · %s · 需求：%s",
                    shapeLabel(shapeOf(stack)),
                    enabledOf(stack)
                            ? Component.translatableWithFallback(KEY_STATE_ENABLED, "启用")
                            : Component.translatableWithFallback(KEY_STATE_DISABLED, "停用"),
                    requirementLabel(requirementOf(stack)));
            case SPAWNER_POINT -> areaOf(stack)
                    ? ToolText.info(KEY_STATE_SPAWNER_AREA, "录入：矩形区域（步长 %s）", areaStepOf(stack))
                    : ToolText.info(KEY_STATE_SPAWNER_SINGLE, "录入：单点");
            case WORLD_RULE -> {
                String dimension = tagString(stack, TAG_RULE_DIM);
                String feature = tagString(stack, TAG_RULE_FEATURE);
                String featureLabel = feature.isEmpty() ? ""
                        : Component.translatableWithFallback("gui.dn.tool.feature." + feature, feature).getString();
                yield dimension.isEmpty() && feature.isEmpty()
                        ? Component.empty()
                        : ToolText.info(KEY_STATE_WORLD_RULE, "维度 %s · 功能 %s", dimension, featureLabel);
            }
            case TELEPORT -> {
                String point = tagString(stack, TAG_TELEPORT);
                if (point.isEmpty()) {
                    yield Component.empty();
                }
                PointMarkerService.TeleportTarget target = PointMarkerService.decodeOption(point);
                String shown = target == null
                        ? point
                        : String.format("%s（%.1f, %.1f, %.1f）",
                                target.label().isEmpty() ? target.dimension() : target.label(),
                                target.x(), target.y(), target.z());
                yield ToolText.info(KEY_STATE_TELEPORT, "目标点位 %s", shown);
            }
            default -> Component.empty();
        };
    }

    /** @return 形状的可读名（客户端按语言键翻译，缺键回退中文） */
    private static String shapeLabel(String shapeId) {
        return Component.translatableWithFallback("gui.dn.tool.shape." + shapeId,
                ExtractShape.CYLINDER.id().equals(shapeId) ? "圆柱区域" : "方形区域").getString();
    }

    /** @return 需求模式的可读名（客户端按语言键翻译，缺键回退中文） */
    private static String requirementLabel(String modeId) {
        String fallback = switch (modeId == null ? "" : modeId) {
            case "lever" -> "拉杆";
            case "item" -> "物品";
            case "currency" -> "货币";
            default -> "无条件";
        };
        return Component.translatableWithFallback("gui.dn.tool.req." + (modeId == null ? "none" : modeId),
                fallback).getString();
    }
}
