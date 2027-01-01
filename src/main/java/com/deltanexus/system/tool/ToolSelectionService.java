package com.deltanexus.system.tool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.door.DoorCardDef;
import com.deltanexus.system.door.DoorManager;
import com.deltanexus.system.door.DoorWorldStore;
import com.deltanexus.system.loot.LootBinderItem;
import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.match.core.MatchRegistry;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.PointMarkersTypes.MarkerPoint;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket;
import com.deltanexus.system.network.packet.S2CToolSelectOptionsPacket.Option;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * 配置辅助物品的「单列表选择界面」服务端逻辑（0.6.0Beta W9-B，33 期收口）。
 *
 * <p>36 期删除战利品组 / 世界组后，本类只服务：</p>
 * <ul>
 *   <li>战利品绑定器 → 选战利品表；</li>
 *   <li>战局出生点棒 → 选战局；</li>
 *   <li>门卡绑定棒 → 选卡定义。</li>
 * </ul>
 *
 * <p>{@link #openFor} 按手持物品分发（三根表单棒转交 {@link ToolFormService}）；
 * {@link #applySelection} 处理客户端回传的 {@code C2SToolSelectPacket}，校验后写 NBT 并同步手持槽位。</p>
 */
public final class ToolSelectionService {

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

    /** 门卡绑定棒：选要绑定的卡定义。 */
    public static final String KEY_TITLE_DOOR_CARD = "gui.dn.tool.select.door_card";

    /** 没有可选项（复用选择界面已有的空列表提示）。 */
    public static final String KEY_NO_OPTIONS = "gui.dn.tool.select.empty";

    /** 只有第一次发不出包时打 WARN，避免刷屏。 */
    private static volatile boolean networkWarned;

    private ToolSelectionService() {
    }

    // ------------------------------------------------------------------
    // 打开：按手持物品分发
    // ------------------------------------------------------------------

    /**
     * 按玩家手持物品打开对应的界面（服务端调用）。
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
                case EXTRACT, SPAWNER_POINT -> ToolFormService.open(player, effective);
                case RAID_SPAWN -> openRaid(player, effective, stack);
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
            options.add(new Option(id, ""));
        }
        String current = LootBinderItem.tableIdOf(stack);
        send(player, S2CToolSelectOptionsPacket.KIND_LOOT_TABLE, hand.ordinal(),
                KEY_TITLE_LOOT, current, options);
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

    // ------------------------------------------------------------------
    // 应用：校验 + 写物品 NBT
    // ------------------------------------------------------------------

    /**
     * 应用客户端回传的选择（服务端调用，主线程）。
     *
     * @param player      玩家
     * @param kind        {@link S2CToolSelectOptionsPacket} 的 {@code KIND_*} / {@link ToolSelectKinds}
     * @param handOrdinal 手持槽位 ordinal（0 = 主手，1 = 副手；越界视作主手）
     * @param value       选中的 id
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
            case S2CToolSelectOptionsPacket.KIND_RAID -> applyRaid(player, stack, selected);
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
    // 自动 id
    // ------------------------------------------------------------------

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
                    + "（S2CToolSelectOptionsPacket / S2CToolFormPacket / C2SToolSelectPacket / C2SToolFormActionPacket），"
                    + "请在 ToolPackets#register() 追加注册行：{}", e.toString());
        }
    }

    /** 发一条玩家提示（{@code arg == null} 时按无参翻译处理）。 */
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
