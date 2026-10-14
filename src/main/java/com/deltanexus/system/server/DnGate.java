package com.deltanexus.system.server;

import com.deltanexus.system.api.IPlayerData;
import com.deltanexus.system.capability.CapabilityAttacher;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;

/**
 * 功能门禁（0.5.1Beta）：把「全局功能开关 + 单项权限 + 玩家数据」这套前导校验收敛到一处。
 *
 * <p>此前每个入口都要手写前导：</p>
 * <pre>{@code
 * if (!PermissionManager.canUseFeatures(player)) {
 *     msg(player, "msg.dn.feature.disabled");
 *     return;
 * }
 * IPlayerData data = data(player);
 * if (data == null) {
 *     return;
 * }
 * }</pre>
 *
 * <p>语义与原先逐字一致：</p>
 * <ul>
 *   <li>{@link #checkSwitch(ServerPlayer)} —— 仅全局功能开关，失败提示 {@code msg.dn.feature.disabled}；</li>
 *   <li>{@link #allows(ServerPlayer)} —— 仅全局功能开关，静默；</li>
 *   <li>{@link #allowsSilent(ServerPlayer, Feature)} —— 全局功能开关 + 对应 {@code canOpenXxx}，静默；</li>
 *   <li>{@link #check(ServerPlayer, Feature, String)} —— 全局功能开关 + 对应 {@code canOpenXxx}，权限失败提示 {@code denyKey}
 *       （传入 {@code null} 即静默，供原本不刷提示的入口使用）；</li>
 *   <li>{@link #data(ServerPlayer)} —— 玩家数据（无 capability / 玩家为 {@code null} 时返回 {@code null}）。</li>
 * </ul>
 *
 * <p>{@code player == null} 时所有门禁均返回 {@code true}，对应
 * {@link PermissionManager#canOpenWarehouse(ServerPlayer)} 等判定此前对 {@code null} 直接放行、
 * 而 {@link PermissionManager#canUseFeatures(ServerPlayer)} 亦然的行为，避免调用方因玩家为空而 NPE。</p>
 */
public final class DnGate {

    /** 受全局功能开关与单项权限约束的功能。 */
    public enum Feature {
        TRADE,
        WAREHOUSE,
        WORKBENCH,
        SPECIAL,
        SAFE_BOX,
        GEAR
    }

    private DnGate() {
    }

    /** 仅校验全局功能开关；失败时给玩家发 {@code msg.dn.feature.disabled} 并返回 {@code false}。 */
    public static boolean checkSwitch(ServerPlayer player) {
        if (player == null || PermissionManager.canUseFeatures(player)) {
            return true;
        }
        ServerFeedback.hotbar(player, "msg.dn.feature.disabled");
        return false;
    }

    /**
     * 仅全局功能开关，<b>静默</b>：对应原先的 {@code if (!canUseFeatures(player)) return;}。
     *
     * <p>被动路径（状态同步等）沿用「不刷提示」的旧行为。</p>
     */
    public static boolean allows(ServerPlayer player) {
        return player == null || PermissionManager.canUseFeatures(player);
    }

    /**
     * 全局功能开关 + 对应功能的 {@code canOpenXxx}，<b>完全静默</b>：对应原先
     * {@code if (!canUseFeatures(player)) return;} 紧跟 {@code if (!canOpenXxx(player)) return;} 的静默版本
     * （滚动仓库等伪造包防护路径）。
     */
    public static boolean allowsSilent(ServerPlayer player, Feature feature) {
        return player == null || (PermissionManager.canUseFeatures(player) && canOpen(feature, player));
    }

    /**
     * 校验全局功能开关 + 对应功能的 {@code canOpenXxx} 权限。
     *
     * @param denyKey 权限不足时发送的 lang 键；{@code null} 表示静默（不发提示）
     */
    public static boolean check(ServerPlayer player, Feature feature, @Nullable String denyKey) {
        if (player == null) {
            return true;
        }
        if (!PermissionManager.canUseFeatures(player)) {
            ServerFeedback.hotbar(player, "msg.dn.feature.disabled");
            return false;
        }
        if (!canOpen(feature, player)) {
            if (denyKey != null) {
                ServerFeedback.hotbar(player, denyKey);
            }
            return false;
        }
        return true;
    }

    /** 玩家数据（无 capability 或玩家为 {@code null} 时返回 {@code null}）。 */
    @Nullable
    public static IPlayerData data(@Nullable ServerPlayer player) {
        if (player == null) {
            return null;
        }
        return player.getCapability(CapabilityAttacher.PLAYER_DATA).resolve().orElse(null);
    }

    private static boolean canOpen(Feature feature, ServerPlayer player) {
        return switch (feature) {
            case TRADE -> PermissionManager.canOpenTrade(player);
            case WAREHOUSE -> PermissionManager.canOpenWarehouse(player);
            case WORKBENCH -> PermissionManager.canOpenWorkbench(player);
            case SPECIAL -> PermissionManager.canOpenSpecial(player);
            case SAFE_BOX -> PermissionManager.canOpenSafeBox(player);
            case GEAR -> PermissionManager.canOpenGear(player);
        };
    }
}
