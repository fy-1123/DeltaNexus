package com.deltanexus.system.server;

import com.deltanexus.system.config.ModConfig;
import com.deltanexus.system.network.PacketHandler;
import com.deltanexus.system.network.packet.C2SBasicSettingsSavePacket;
import com.deltanexus.system.network.packet.S2CBasicSettingsPacket;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 「基本设置」的读 / 写服务（0.6.25 期，设置 → 基本设置）。
 *
 * <p>把 {@code ModConfig} 里管理员常用的服务端项收进一个界面对话：货币来源与计分板目标、
 * 价格 lore 关键字、制造计时模式与速度倍率、并行队列、保存防反抖、仓库行数、初始槽位、
 * 安全箱默认尺寸、服务端 GUI 白名单。{@link #apply} 会做范围校验与来源可用性校验，
 * 写完后落盘并广播白名单 / 仓库容量等需要即时生效的配置。</p>
 */
public final class BasicSettingsService {

    /** GUI 白名单条目上限（防手滑贴一大段）。 */
    private static final int WHITELIST_MAX = 256;
    /** 白名单单个条目长度上限。 */
    private static final int WHITELIST_ENTRY_MAX = 160;

    private BasicSettingsService() {
    }

    /** 组装一份当前配置快照；{@code editable} 表示请求者是否有 OP2。 */
    public static S2CBasicSettingsPacket snapshot(boolean editable) {
        List<String> whitelist = new ArrayList<>(ModConfig.serverUiWhitelist());
        return new S2CBasicSettingsPacket(
                ModConfig.currencyType(),
                ModConfig.currencyScoreboard(),
                ModConfig.priceLoreKeyword(),
                ModConfig.onlineMode() ? "online" : "offline",
                ModConfig.timeMultiplier(),
                ModConfig.maxQueueSize(),
                ModConfig.saveDebounceMs(),
                ModConfig.warehouseRows(),
                ModConfig.baseSlots(),
                ModConfig.safeBoxWidth(),
                ModConfig.safeBoxHeight(),
                whitelist,
                editable,
                CurrencyManager.isVaultAvailable(),
                CurrencyManager.isPlayerPointsAvailable());
    }

    /** 是否有权编辑基本设置（OP2 + 功能未禁用）。 */
    public static boolean canEdit(ServerPlayer player) {
        return player != null && PermissionManager.canUseFeatures(player) && player.hasPermissions(2);
    }

    /**
     * 应用一份来自管理界面的基本设置。校验失败时给玩家一条提示并返回 {@code false}
     * （不会写入任何字段）。
     */
    public static boolean apply(ServerPlayer player, C2SBasicSettingsSavePacket msg) {
        if (player == null || msg == null) {
            return false;
        }
        if (!canEdit(player)) {
            ServerFeedback.hotbar(player, "msg.dn.basic.no_permission");
            return false;
        }

        String currency = msg.currencyType == null ? "" : msg.currencyType.trim().toLowerCase(Locale.ROOT);
        switch (currency) {
            case "scoreboard" -> {
            }
            case "vault" -> {
                if (!CurrencyManager.isVaultAvailable()) {
                    ServerFeedback.hotbar(player, CurrencyManager.isVaultApiPresent()
                            ? "msg.dn.config.vault_no_provider" : "msg.dn.config.vault_missing");
                    return false;
                }
            }
            case "playerpoints" -> {
                if (!CurrencyManager.isPlayerPointsAvailable()) {
                    ServerFeedback.hotbar(player, "msg.dn.config.playerpoints_missing");
                    return false;
                }
            }
            case "nexus" -> {
                if (player.getServer() != null) {
                    InternalEconomy.ensureReady(player.getServer());
                }
            }
            default -> {
                ServerFeedback.hotbar(player, "msg.dn.basic.bad_currency");
                return false;
            }
        }

        String scoreboard = safeTrim(msg.currencyScoreboard);
        if (scoreboard.isEmpty()) {
            ServerFeedback.hotbar(player, "msg.dn.basic.bad_scoreboard");
            return false;
        }
        String lore = safeTrim(msg.priceLoreKeyword);
        if (lore.isEmpty()) {
            ServerFeedback.hotbar(player, "msg.dn.basic.bad_lore_keyword");
            return false;
        }
        String mode = "online".equalsIgnoreCase(safeTrim(msg.manufactureMode)) ? "online" : "offline";

        double mult = msg.timeMultiplier;
        if (!Double.isFinite(mult)) {
            mult = 1.0D;
        }
        mult = Math.max(0.01D, Math.min(100.0D, mult));

        int queue = clamp(msg.maxQueueSize, 1, 100);
        int debounce = clamp(msg.saveDebounceMs, 0, 5000);
        int rows = clamp(msg.warehouseRows, 1, ModConfig.WAREHOUSE_ROWS_MAX);
        int baseSlots = clamp(msg.baseSlots, 0, 576);
        int safeW = clamp(msg.safeBoxWidth, 1, 3);
        int safeH = clamp(msg.safeBoxHeight, 1, 3);

        int oldRows = ModConfig.warehouseRows();

        ModConfig.CURRENCY_TYPE.set(currency);
        ModConfig.CURRENCY_SCOREBOARD.set(scoreboard);
        ModConfig.PRICE_LORE_KEYWORD.set(lore);
        ModConfig.MANUFACTURE_MODE.set(mode);
        ModConfig.TIME_MULTIPLIER.set(mult);
        ModConfig.MAX_QUEUE_SIZE.set(queue);
        ModConfig.SAVE_DEBOUNCE_MS.set(debounce);
        ModConfig.WAREHOUSE_ROWS.set(rows);
        ModConfig.BASE_SLOTS.set(baseSlots);
        ModConfig.SAFE_BOX_WIDTH.set(safeW);
        ModConfig.SAFE_BOX_HEIGHT.set(safeH);
        ModConfig.UI_WHITELIST.set(cleanWhitelist(msg.uiWhitelist));
        ModConfig.saveSpec();

        MinecraftServer server = player.getServer();
        if (server != null) {
            // 仓库行数变更：升级树需求兜底扩容 + 在线玩家容量与滚动范围同步（与 /dn warehouse rows 同口径）
            if (rows != oldRows) {
                ManufacturingService.autoExpandRows();
                ManufacturingService.applyRowsToOnline(server);
            }
            // 白名单 / 功能开关变更即时广播
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                ManufacturingService.sendUiWhitelist(p);
            }
        }

        ServerFeedback.hotbar(player, "msg.dn.basic.saved");
        return true;
    }

    private static List<String> cleanWhitelist(List<String> raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        for (String s : raw) {
            String t = safeTrim(s);
            if (t.isEmpty()) {
                continue;
            }
            if (t.length() > WHITELIST_ENTRY_MAX) {
                t = t.substring(0, WHITELIST_ENTRY_MAX);
            }
            if (out.size() >= WHITELIST_MAX) {
                break;
            }
            out.add(t);
        }
        return out;
    }

    private static String safeTrim(String s) {
        return s == null ? "" : s.trim();
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
