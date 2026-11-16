package com.deltanexus.system.server;

import com.deltanexus.system.api.IPlayerData;
import com.deltanexus.system.capability.CapabilityAttacher;
import com.deltanexus.system.match.core.MatchGlobalConfig;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchPermissions;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.match.worldrule.WorldRuleService;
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
        TRADE(MatchPermissions.TRADE, WorldFeature.TRADE),
        WAREHOUSE(MatchPermissions.WAREHOUSE, WorldFeature.WAREHOUSE),
        WORKBENCH(MatchPermissions.WORKBENCH, WorldFeature.WORKBENCH),
        SPECIAL(MatchPermissions.SPECIAL, WorldFeature.SPECIAL),
        SAFE_BOX(MatchPermissions.SAFE_BOX, WorldFeature.SAFE_BOX),
        GEAR(MatchPermissions.GEAR, WorldFeature.GEAR),
        /**
         * 制造（B6，第 7 项）。
         *
         * <p>战局内禁用下标借 {@link MatchPermissions#WORKBENCH}——制造界面的底层是工作台，
         * 战局规则「禁工作台」理应连制造一起禁（B6 之前 {@code openManufacture} 传的就是
         * {@code Feature.WORKBENCH}）。但<b>世界规则位是独立的</b> {@link WorldFeature#MANUFACTURE}，
         * 管理员可以在 {@code /dn config world} 里只关制造、不动工作台。</p>
         */
        MANUFACTURE(MatchPermissions.WORKBENCH, WorldFeature.MANUFACTURE);

        /** 对应 {@link MatchPermissions} 的类型下标（战局内禁用表用）。 */
        private final int matchIndex;

        /** 对应 {@link WorldFeature}（B6：世界规则开关，按维度生效）。 */
        private final WorldFeature worldFeature;

        Feature(int matchIndex, WorldFeature worldFeature) {
            this.matchIndex = matchIndex;
            this.worldFeature = worldFeature;
        }

        /** @return 对应 {@link MatchPermissions} 的类型下标 */
        public int matchIndex() {
            return matchIndex;
        }

        /** @return 对应 {@link WorldFeature}（永不为 {@code null}） */
        public WorldFeature worldFeature() {
            return worldFeature;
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
     * 全局功能开关 + 世界规则 + 对应功能的 {@code canOpenXxx}，<b>完全静默</b>：对应原先
     * {@code if (!canUseFeatures(player)) return;} 紧跟 {@code if (!canOpenXxx(player)) return;} 的静默版本
     * （滚动仓库等伪造包防护路径）。
     */
    public static boolean allowsSilent(ServerPlayer player, Feature feature) {
        return player == null
                || (PermissionManager.canUseFeatures(player) && worldAllows(feature, player) && canOpen(feature, player));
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
        if (!worldAllows(feature, player)) {
            // 世界规则是「这个维度里该功能关了」，与「你没权限」是两件事，用独立提示
            ServerFeedback.hotbar(player, "msg.dn.world.feature.disabled");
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

    /**
     * 世界规则层（B6，§5 第 21 条）：当前维度是否开启该功能。
     *
     * <p><b>为什么 B6 才加</b>：这 6 项（+ {@link Feature#MANUFACTURE}）的开关此前只看
     * {@link PermissionManager}，管理员在 {@code /dn config world} 关掉 {@code warehouse}
     * 之后仓库照样能开——世界规则位图里那一位形同虚设。B6 把这一层接上，
     * 位序与协议不变，只多一次按维度的查表（{@link WorldRuleService} 已按维度缓存）。</p>
     *
     * @param feature 功能
     * @param player  玩家（取 {@code level()} 判维度）
     * @return 该维度允许返回 true；玩家为 {@code null} 也返回 true（与其它门禁一致）
     */
    public static boolean worldAllows(Feature feature, @Nullable ServerPlayer player) {
        if (player == null || feature == null) {
            return true;
        }
        return WorldRuleService.enabled(player.level(), feature.worldFeature());
    }

    /**
     * 世界规则层（按 {@link WorldFeature} 直接判定）。
     *
     * <p>给不经过 {@link Feature} 枚举的模块用：{@code LORE} / {@code GRID} / {@code RAID} /
     * {@code BOMB} / {@code EXTRACT} 这五位没有对应的 {@code canOpenXxx} 权限，
     * 只要问「这个维度开没开」就够了。</p>
     *
     * @param feature 世界功能位
     * @param player  玩家（取 {@code level()} 判维度）；{@code null} 视为允许
     * @return 该维度允许返回 true
     */
    public static boolean worldAllows(@Nullable WorldFeature feature, @Nullable ServerPlayer player) {
        if (player == null || feature == null) {
            return true;
        }
        return WorldRuleService.enabled(player.level(), feature);
    }

    /**
     * 世界规则层（按维度判定，不需要玩家）。
     *
     * <p>给拿不到 {@link ServerPlayer} 的调用点用（例如网格接管判定同时会被客户端问一次）。
     * 传 {@code null} 维度按「允许」处理，与 {@link WorldRuleService#enabled(net.minecraft.world.level.Level, WorldFeature)} 一致。</p>
     *
     * @param feature 世界功能位
     * @param level   维度；{@code null} 视为允许
     * @return 该维度允许返回 true
     */
    public static boolean worldAllows(@Nullable WorldFeature feature, @Nullable net.minecraft.world.level.Level level) {
        if (level == null || feature == null) {
            return true;
        }
        return WorldRuleService.enabled(level, feature);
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
            // 制造界面的底层是工作台，权限沿用工作台；世界规则位是独立的 MANUFACTURE
            case MANUFACTURE -> PermissionManager.canOpenWorkbench(player);
        };
    }
}
