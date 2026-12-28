package com.deltanexus.system.server.handler;

import com.deltanexus.system.loot.LootConfig;
import com.deltanexus.system.loot.LootTable;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SLootConfigRequestPacket;
import com.deltanexus.system.network.packet.C2SLootTableDetailRequestPacket;
import com.deltanexus.system.network.packet.C2SLootTableEditPacket;
import com.deltanexus.system.network.packet.C2SSetLootTableFieldsPacket;
import com.deltanexus.system.network.packet.C2SSetLootTableLootListPacket;
import com.deltanexus.system.network.packet.DnPacket;
import com.deltanexus.system.network.packet.S2CLootTableDetailPacket;
import com.deltanexus.system.network.packet.S2CLootTablesPacket;
import com.deltanexus.system.server.PermissionManager;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** 31期 P2：LootHandlers 的 C2S 服务器侧处理逻辑（包只负责编解码与转发）。 */
public final class LootHandlers {

    private LootHandlers() {
    }

    public static void handleLootConfigRequest(C2SLootConfigRequestPacket msg, ServerPlayer player) {
        // 无权限也回一个空清单：客户端在「收到回包 → 再开界面」的流程里等这个包
        // （见 ClientConfigCommand#openLoot），不回包会让界面永远打不开、玩家也不知道为什么。
        // 空清单不会泄露任何东西（表 id 与标题本来就在玩家开箱子时可见）。
        boolean allowed = PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
        PacketHandler.sendToPlayer(player, new S2CLootTablesPacket(allowed ? rows() : List.of()));
    }

/**
     * 从 {@link LootConfig} 的快照拼出下发清单（抽成静态方法便于 GameTest 直接调用）。
     *
     * @return 每张表的 (id, display_name, reset_seconds, global)，按 id 字典序
     */

    public static List<S2CLootTablesPacket.Row> rows() {
        List<S2CLootTablesPacket.Row> out = new ArrayList<>();
        for (String id : LootConfig.tableIds()) {
            LootTable table = LootConfig.table(id);
            if (table == null) {
                continue;
            }
            out.add(new S2CLootTablesPacket.Row(id,
                    table.hasDisplayName() ? table.displayName() : "",
                    table.resetSeconds(), table.resetModeId(), table.global(), table.entryCount(),
                    String.join(", ", table.autoBindBlocks())));
        }
        return List.copyOf(out);
    
    }

    public static void handleLootTableDetailRequest(C2SLootTableDetailRequestPacket msg, ServerPlayer player) {
        boolean allowed = PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
        String id = msg.tableId == null ? "" : msg.tableId.trim();
        if (!allowed || id.isEmpty()) {
            // 无权限 / 没选表 → 回空数组，客户端据此结束「加载中」状态
            com.deltanexus.system.network.PacketHandler.sendToPlayer(player,
                    new S2CLootTableDetailPacket(id, "[]"));
            return;
        }
        com.deltanexus.system.network.PacketHandler.sendToPlayer(player,
                S2CLootTableDetailPacket.of(id));
    }

    public static void handleLootTableEdit(C2SLootTableEditPacket msg, ServerPlayer player) {
        String statusKey = apply(player, msg);
        if (statusKey != null) {
            player.displayClientMessage(
                    Component.translatable(statusKey, msg.tableId.trim()), true);
        }
        PacketHandler.sendToPlayer(player,
                new S2CLootTablesPacket(LootHandlers.rows()));
        String id = LootConfig.normalizeTableId(msg.tableId);
        if (!id.isEmpty() && LootConfig.table(id) != null) {
            PacketHandler.sendToPlayer(player, S2CLootTableDetailPacket.of(id));
        }
    }

/**
     * 执行一次建表 / 删表（抽成静态方法便于 GameTest 直接调用）。
     *
     * @param player 操作者
     * @param msg    请求
     * @return 回执语言键；参数为规范化后的表 id
     */

    public static String apply(ServerPlayer player, C2SLootTableEditPacket msg) {
        if (player == null || msg == null) {
            return null;
        }
        if (!PermissionManager.canUseFeatures(player) || !player.hasPermissions(2)) {
            return "msg.dn.config.loot.no_perm";
        }
        String id = LootConfig.normalizeTableId(msg.tableId);
        if (id.isEmpty()) {
            return "msg.dn.config.loot.bad_id";
        }
        if (C2SLootTableEditPacket.ACTION_CREATE.equals(msg.action)) {
            if (LootConfig.table(id) != null) {
                return "msg.dn.config.loot.create_exists";
            }
            return LootConfig.addTable(id)
                    ? "msg.dn.config.loot.created" : "msg.dn.config.loot.write_failed";
        }
        if (C2SLootTableEditPacket.ACTION_DELETE.equals(msg.action)) {
            if (LootConfig.table(id) == null) {
                return "msg.dn.config.loot.delete_missing";
            }
            return LootConfig.removeTable(id)
                    ? "msg.dn.config.loot.deleted" : "msg.dn.config.loot.write_failed";
        }
        return "msg.dn.config.loot.bad_action";
    
    }

    public static void handleSetLootTableFields(C2SSetLootTableFieldsPacket msg, ServerPlayer player) {
        // 权限门留在 lambda 体内，不进公共骨架（DnPacket 的约定）
        if (!PermissionManager.canUseFeatures(player)) {
            return;
        }
        if (!player.hasPermissions(2)) {
            return;
        }
        boolean ok = apply(player, msg.tableId, msg.displayName, msg.resetSeconds, msg.resetMode,
                msg.global, msg.autoBind);
        if (ok) {
            // 回一份最新清单（+ 表详情），界面里的表标题 / 自动绑定 / 字段才能同步刷新
            String key = msg.tableId == null ? "" : msg.tableId.trim();
            PacketHandler.sendToPlayer(player,
                    new S2CLootTablesPacket(LootHandlers.rows()));
            if (LootConfig.table(key) != null) {
                PacketHandler.sendToPlayer(player, S2CLootTableDetailPacket.of(key));
            }
        }
    }

/**
     * 校验 + 写盘。抽成静态方法便于 GameTest 直接调用（不经过网络）。
     *
     * @param player       操作的玩家（只用于日志）
     * @param tableId      表 id
     * @param displayName  容器标题（空白 = 清除）
     * @param resetSeconds 时间冷却秒数（非 time 模式会被归零）
     * @param resetMode    刷新方式：time / match / never
     * @param global       是否全服 / 全队共享
     * @return 是否真的写盘成功
     */

    public static boolean apply(ServerPlayer player, String tableId, String displayName, long resetSeconds, String resetMode, boolean global) {
        return apply(player, tableId, displayName, resetSeconds, resetMode, global, null);
    
    }

/**
     * 同上，另加自动绑定目标。
     *
     * @param autoBind 自动绑定文本（逗号 / 分号 / 换行分隔的方块 id 或 {@code #}方块标签）；
     *                 {@code null} = 不改动既有 auto_bind
     * @return 是否真的写盘成功（文本里有非法 id 时整体拒绝）
     */

    public static boolean apply(ServerPlayer player, String tableId, String displayName, long resetSeconds, String resetMode, boolean global, String autoBind) {
        String key = tableId == null ? "" : tableId.trim();
        if (key.isEmpty() || LootConfig.table(key) == null) {
            return false;
        }
        LootTable.ResetMode mode = LootTable.ResetMode.parse(resetMode);
        if (mode == null) {
            return false;
        }
        if (resetSeconds < 0L || resetSeconds > LootTable.MAX_RESET_SECONDS) {
            return false;
        }
        List<String> targets = null;
        if (autoBind != null) {
            if (autoBind.length() > C2SSetLootTableFieldsPacket.MAX_AUTO_BIND_TEXT) {
                return false;
            }
            targets = new ArrayList<>();
            for (String part : autoBind.split("[,，;；\\n\\r]+")) {
                if (part.isBlank()) {
                    continue;
                }
                String normalized = LootTable.normalizeBindTarget(part);
                if (normalized == null) {
                    com.deltanexus.system.DeltaNexus.LOGGER.warn(
                            "[DN] 战利品表 {} 自动绑定目标「{}」不是合法的方块 id / 标签，已拒绝保存",
                            key, part.trim());
                    return false;
                }
                targets.add(normalized);
            }
            if (targets.size() > LootTable.MAX_AUTO_BIND) {
                return false;
            }
        }
        long effectiveSeconds = mode == LootTable.ResetMode.TIME ? resetSeconds : 0L;
        boolean ok = LootConfig.updateTableFields(key, displayName, effectiveSeconds, mode.id(), global, targets);
        if (ok && player != null) {
            com.deltanexus.system.DeltaNexus.LOGGER.info(
                    "[DN] 战利品表级字段改自游戏内界面：{}（{}）", key,
                    player.getGameProfile().getName());
        }
        if (ok && targets != null) {
            for (String target : targets) {
                List<String> owners = LootConfig.autoBindOwners(target);
                if (owners.size() > 1) {
                    com.deltanexus.system.DeltaNexus.LOGGER.warn(
                            "[DN] 自动绑定目标 {} 同时出现在多张战利品表 {} 中，命中时按表 id 字典序第一张生效",
                            target, owners);
                }
            }
        }
        return ok;
    
    }

    public static void handleSetLootTableLootList(C2SSetLootTableLootListPacket msg, ServerPlayer player) {
        if (!PermissionManager.canUseFeatures(player)) {
            return;
        }
        if (!player.hasPermissions(2)) {
            return;
        }
        apply(player, msg.tableId, msg.lootJson);
    }

/**
     * 校验并落盘（抽成静态方法便于 GameTest 直接调用）。
     *
     * @param player   发起者（只用于日志）
     * @param tableId  表 id
     * @param lootJson 新的 {@code loot_list} JSON 数组文本
     * @return 是否写盘成功
     */

    public static boolean apply(ServerPlayer player, String tableId, String lootJson) {
        String key = tableId == null ? "" : tableId.trim();
        if (key.isEmpty() || LootConfig.table(key) == null) {
            return false;
        }
        JsonArray array = parseArray(lootJson);
        if (array == null) {
            return false;
        }
        if (!LootConfig.updateTableLootList(key, array)) {
            return false;
        }
        com.deltanexus.system.DeltaNexus.LOGGER.info("[DN] 战利品条目树改自游戏内界面：{}（{}）",
                key, player.getGameProfile().getName());
        return true;
    
    }

/**
     * 把传输文本解析成 JSON 数组。
     *
     * @param lootJson 文本（空白 = 空数组）
     * @return 数组；解析失败 / 不是数组返回 {@code null}
     */

    public static JsonArray parseArray(String lootJson) {
        String text = lootJson == null ? "" : lootJson.trim();
        if (text.isEmpty()) {
            return new JsonArray();
        }
        try {
            JsonElement element = JsonParser.parseString(text);
            return element.isJsonArray() ? element.getAsJsonArray() : null;
        } catch (RuntimeException e) {
            com.deltanexus.system.DeltaNexus.LOGGER.warn("[DN] 战利品条目树 JSON 解析失败：{}", e.toString());
            return null;
        }
    
    }
}
