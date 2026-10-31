package com.deltanexus.system.extract;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.spawner.Spawner;
import com.deltanexus.system.spawner.SpawnerManager;
import com.deltanexus.system.spawner.SpawnerWorldStore;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 撤离点拉杆/按钮接线（W14，用户反馈：「撤离点的拉杆不只是拉杆，按钮也行」）。
 *
 * <p>撤离点 {@code requirement.mode=lever} 的 {@code point_group} 复用刷兵系统的点位组
 * （{@code pointgroups.json} → {@code spawners.json} 的点位）。玩家在战局内右键
 * <b>拉杆或按钮</b>，且方块位置与组内某个点位对齐时记一次激活：</p>
 * <ul>
 *   <li>同一撤离点 + 同一点位只计一次（重复点击不刷进度）；</li>
 *   <li>{@code need_all=true} 时需触发组内全部点位；否则按 {@code need_count}
 *       （未配置则等同全部）；</li>
 *   <li>达成后调用 {@link ExtractService#openLevers(String, String)}，撤离点需求变为已满足；</li>
 *   <li>战局内永久有效、不回滚；战局结束/配置重载时清理。</li>
 * </ul>
 *
 * <p>只在服务端处理（事件在客户端与服务端都会触发）。</p>
 */
@Mod.EventBusSubscriber(modid = DeltaNexus.MODID)
public final class ExtractLeverService {

    /** 拉杆/按钮与点位的对齐容差（水平，块）。点位半径更大时取半径。 */
    private static final double MATCH_RADIUS = 1.5D;
    /** 垂直容差（块）。 */
    private static final double MATCH_Y = 3.0D;

    /** 进度提示。 */
    public static final String KEY_PROGRESS = "msg.dn.extract.levers.progress";
    /** 全部触发提示。 */
    public static final String KEY_DONE = "msg.dn.extract.levers.done";
    /** 点位组为空提示。 */
    public static final String KEY_NO_POINTS = "msg.dn.extract.levers.no_points";

    private ExtractLeverService() {
    }

    /** 玩家右键方块：只拦拉杆/按钮，其余原版行为不受影响。 */
    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        BlockState state = event.getLevel().getBlockState(event.getPos());
        if (!(state.getBlock() instanceof LeverBlock) && !(state.getBlock() instanceof ButtonBlock)) {
            return;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        handle(player, level, event.getPos());
    }

    /**
     * 处理一次拉杆/按钮点击。
     *
     * @param player 玩家
     * @param level  所在服务端世界
     * @param pos    方块坐标
     * @return 是否命中了某个撤离点的拉杆需求
     */
    public static boolean handle(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (player == null || level == null || pos == null) {
            return false;
        }
        String dimension = level.dimension().location().toString();
        for (MatchInstance instance : MatchManager.instances()) {
            if (!(instance instanceof RaidMatchInstance raid) || raid.phase() != MatchPhase.RUNNING) {
                continue;
            }
            if (!raid.playersView().containsKey(player.getUUID())) {
                continue;
            }
            var definition = raid.raid();
            if (definition == null) {
                continue;
            }
            // D4：只允许触发该玩家队伍可用的撤离点拉杆（全局点 ∪ 队伍专属点）
            List<String> pointRefs = definition.allowedExtractPoints(raid.teamIdOf(player.getUUID()));
            if (pointRefs.isEmpty()) {
                continue;
            }
            for (String pointRef : pointRefs) {
                ExtractPoint point = ExtractConfig.byId(pointRef);
                if (point == null || !point.enabled()
                        || point.requirement().mode() != ExtractRequirement.Mode.LEVER) {
                    continue;
                }
                ExtractRequirement.Levers levers = point.requirement().levers();
                if (levers == null || levers.pointGroup().isBlank()) {
                    continue;
                }
                if (!point.dimension().equals(dimension)) {
                    continue;
                }
                List<String> names = groupPointNames(level, levers.pointGroup());
                if (names.isEmpty()) {
                    notify(raid, player, point, Component.translatable(KEY_NO_POINTS));
                    return true;
                }
                String matched = matchPoint(level, names, pos);
                if (matched == null) {
                    continue;
                }
                int activated = ExtractLeverProgress.trigger(raid.id(), point.id(), matched);
                boolean done = ExtractLeverProgress.satisfied(
                        activated, names.size(), levers.needAll(), levers.needCount());
                if (done) {
                    ExtractService.openLevers(raid.id(), point.id());
                    notify(raid, player, point, Component.translatable(KEY_DONE, pointName(point)));
                } else {
                    int need = levers.needAll() ? names.size()
                            : (levers.needCount() <= 0 ? names.size() : Math.min(levers.needCount(), names.size()));
                    notify(raid, player, point, Component.translatable(KEY_PROGRESS, activated, need));
                }
                return true;
            }
        }
        return false;
    }

    /** 向战局内在线玩家推一行上方提示（动作栏）。 */
    private static void notify(RaidMatchInstance raid, ServerPlayer source, ExtractPoint point, Component message) {
        Set<UUID> players = raid.playersView().keySet();
        MinecraftServerHolder holder = new MinecraftServerHolder(source);
        for (UUID uuid : players) {
            ServerPlayer online = holder.get(uuid);
            if (online != null) {
                online.displayClientMessage(message, true);
            }
        }
    }

    /** 组内全部点位名（去重；组名也可直接写单个刷兵器名）。 */
    static List<String> groupPointNames(ServerLevel level, String group) {
        SpawnerWorldStore store = SpawnerManager.world(level);
        Set<String> out = new LinkedHashSet<>();
        List<String> members = store.groups().get(group);
        if (members == null || members.isEmpty()) {
            if (store.has(group)) {
                members = List.of(group);
            } else {
                return List.of();
            }
        }
        for (String spawnerName : members) {
            Spawner spawner = store.get(spawnerName);
            if (spawner == null) {
                continue;
            }
            for (Map.Entry<String, Spawner.SpawnerPoint> entry : spawner.points.entrySet()) {
                if (entry.getValue() == null || !entry.getValue().enabled) {
                    continue;
                }
                out.add(spawnerName + "/" + entry.getKey());
            }
        }
        return new ArrayList<>(out);
    }

    /** 找出与方块坐标对齐的点位（最近者优先）。 */
    static String matchPoint(ServerLevel level, List<String> names, BlockPos pos) {
        SpawnerWorldStore store = SpawnerManager.world(level);
        Map<String, double[]> coords = new HashMap<>();
        for (String key : names) {
            int slash = key.indexOf('/');
            String spawnerName = slash >= 0 ? key.substring(0, slash) : key;
            String pointName = slash >= 0 ? key.substring(slash + 1) : "";
            Spawner spawner = store.get(spawnerName);
            if (spawner == null) {
                continue;
            }
            Spawner.SpawnerPoint point = spawner.points.get(pointName);
            if (point == null) {
                continue;
            }
            coords.put(key, new double[]{point.x, point.y, point.z, point.radius});
        }
        String best = null;
        double bestDistance = Double.MAX_VALUE;
        double x = pos.getX() + 0.5D;
        double y = pos.getY() + 0.5D;
        double z = pos.getZ() + 0.5D;
        for (Map.Entry<String, double[]> entry : coords.entrySet()) {
            double[] c = entry.getValue();
            double radius = Math.max(MATCH_RADIUS, c[3]);
            double dx = x - c[0];
            double dz = z - c[2];
            if (dx * dx + dz * dz > radius * radius || Math.abs(y - c[1]) > MATCH_Y) {
                continue;
            }
            double distance = dx * dx + dz * dz + (y - c[1]) * (y - c[1]);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = entry.getKey();
            }
        }
        return best;
    }

    /** 撤离点显示名（字面量 / 旧键回退 id）。 */
    private static String pointName(ExtractPoint point) {
        return ExtractNames.resolve(point.displayNameKey(), point.id());
    }

    /** 极小的服务器句柄包装，避免静态事件里持有 MinecraftServer（仅用于查在线玩家）。 */
    private static final class MinecraftServerHolder {

        private final ServerPlayer source;

        private MinecraftServerHolder(ServerPlayer source) {
            this.source = source;
        }

        private ServerPlayer get(UUID uuid) {
            if (source == null || source.getServer() == null) {
                return null;
            }
            return source.getServer().getPlayerList().getPlayer(uuid);
        }
    }
}
