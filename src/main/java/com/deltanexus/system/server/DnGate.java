package com.deltanexus.system.server;

import com.deltanexus.system.api.IPlayerData;
import com.deltanexus.system.capability.CapabilityAttacher;
import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchPermissions;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;

/**
 * 功能门禁（0.5.1Beta / 0.6.0Beta B3）：把「全局功能开关 + 单项权限 + <b>战局内禁用</b> + 玩家数据」
 * 这套前导校验收敛到一处。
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
 *   <li>{@link #allowsSilent(ServerPlayer, Feature)} —— 全局功能开关 + 对应 {@code canOpenXxx}
 *       + 战局内禁用，静默；</li>
 *   <li>{@link #check(ServerPlayer, Feature, String)} —— 全局功能开关 + 对应 {@code canOpenXxx}
 *       + 战局内禁用，权限失败提示 {@code denyKey}（传入 {@code null} 即静默，
 *       战局内禁用固定提示 {@code msg.dn.perm.match_denied}）；</li>
 *   <li>{@link #data(ServerPlayer)} —— 玩家数据（无 capability / 玩家为 {@code null} 时返回 {@code null}）。</li>
 * </ul>
 *
 * <p>{@code player == null} 时所有门禁均返回 {@code true}，对应
 * {@link PermissionManager#canOpenWarehouse(ServerPlayer)} 等判定此前对 {@code null} 直接放行、
 * 而 {@link PermissionManager#canUseFeatures(ServerPlayer)} 亦然的行为，避免调用方因玩家为空而 NPE。</p>
 *
 * <p><b>B3 新增的第三层（§5 第 6/7/15 条）</b>：{@link PermissionManager} 回答「这个人能不能用仓库」，
 * {@link MatchPermissions} 回答「<b>进了战局之后</b>还能不能用仓库」。两层是「与」关系——
 * 战局规则只能收紧、不能放宽。判定见 {@link #inMatchAllowed(ServerPlayer, int)}。</p>
 */
public final class DnGate {

    /** 受全局功能开关与单项权限约束的功能。 */
    public enum Feature {
        TRADE(MatchPermissions.TRADE),
        WAREHOUSE(MatchPermissions.WAREHOUSE),
        WORKBENCH(MatchPermissions.WORKBENCH),
        SPECIAL(MatchPermissions.SPECIAL),
        SAFE_BOX(MatchPermissions.SAFE_BOX),
        GEAR(MatchPermissions.GEAR);

        /** 对应 {@link MatchPermissions} 的类型下标（战局内禁用表用）。 */
        private final int matchIndex;

        Feature(int matchIndex) {
            this.matchIndex = matchIndex;
        }

        /** @return 对应 {@link MatchPermissions} 的类型下标 */
        public int matchIndex() {
            return matchIndex;
        }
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
     * 全局功能开关 + 对应功能的 {@code canOpenXxx} + 战局内禁用，<b>完全静默</b>：对应原先
     * {@code if (!canUseFeatures(player)) return;} 紧跟 {@code if (!canOpenXxx(player)) return;} 的静默版本
     * （滚动仓库等伪造包防护路径）。
     */
    public static boolean allowsSilent(ServerPlayer player, Feature feature) {
        return player == null || (PermissionManager.canUseFeatures(player) && canOpen(feature, player));
    }

    /**
     * 校验全局功能开关 + 对应功能的 {@code canOpenXxx} 权限 + 战局内禁用。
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
        if (!inMatchAllowed(player, feature.matchIndex())) {
            // 战局内禁用是独立语义，固定用它自己的提示，避免和权限不足混在一起
            ServerFeedback.hotbar(player, "msg.dn.perm.match_denied");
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

    /**
     * 战局内是否允许某一类功能（B3，§5 第 6/7/15 条）。
     *
     * <p>三层回落：</p>
     * <ol>
     *   <li>玩家不在任何战局 → <b>允许</b>（战局规则只在战局内生效）；</li>
     *   <li>在搜打撤战局 → 战局定义覆盖优先，其次 {@code match/global.json} 的全局默认，
     *       最后 {@link MatchPermissions#factoryAllows(int)}；</li>
     *   <li>在爆破战局 → 只有全局默认（爆破定义没有覆盖字段）。</li>
     * </ol>
     *
     * <p><b>为什么每次现查而不缓存</b>：§5 第 7 条要求「管理员中途改动立即生效」。
     * {@link MatchGlobalConfig#get()} 返回不可变快照且已缓存，{@code raid()} 也是不可变对象，
     * 一次查表就是几次字段读取，热路径上足够便宜。</p>
     *
     * @param player 玩家（可空）
     * @param index  {@link MatchPermissions} 的类型下标
     * @return 战局内允许返回 true
     */
    public static boolean inMatchAllowed(@Nullable ServerPlayer player, int index) {
        if (player == null) {
            return true;
        }
        MatchInstance instance = MatchManager.byPlayer(player.getUUID()).orElse(null);
        if (instance == null) {
            return true;
        }
        if (instance instanceof RaidMatchInstance raid && raid.raid() != null) {
            return raid.raid().permitsInMatch(index);
        }
        MatchGlobalConfig global = MatchGlobalConfig.get();
        return global == null ? MatchPermissions.factoryAllows(index) : global.permissions().allows(index);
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
