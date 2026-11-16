package com.deltanexus.system.extract;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.match.core.MatchInstance;
import com.deltanexus.system.match.core.MatchManager;
import com.deltanexus.system.match.core.MatchPhase;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.match.worldrule.WorldFeature;
import com.deltanexus.system.server.DnGate;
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
 * <p>B5 起撤离点<b>自带坐标列表</b>（{@code requirement.levers.points}），与刷兵系统解耦；
 * 没配自带坐标时仍回落到刷兵点位组（{@code pointgroups.json}），老配置继续可用。
 * 玩家在战局内右键 <b>拉杆或按钮</b>，且方块位置与某个目标点对齐时记一次激活：</p>
 * <ul>
 *   <li>同一撤离点 + 同一目标只计一次（重复点击不刷进度）；</li>
 *   <li>{@code need_all=true} 时需触发全部目标；否则按 {@code need_count}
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
        // B6（§5 第 21 条）：世界规则 EXTRACT 关掉的维度拉闸也不生效——
        // 否则「撤离被关」还能通过拉闸推进需求，等于半个后门。
        if (!DnGate.worldAllows(WorldFeature.EXTRACT, player)) {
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
                if (levers == null) {
                    continue;
                }
                if (!point.dimension().equals(dimension)) {
                    continue;
                }
                // B5（§5 第 9 条）：撤离点自带坐标优先；没配才回落刷兵点位组（老配置兼容）。
                List<LeverTarget> targets = levers.hasOwnPoints()
                        ? ownTargets(levers)
                        : groupTargets(level, levers.pointGroup());
                if (targets.isEmpty()) {
                    notify(raid, player, point, Component.translatable(KEY_NO_POINTS));
                    return true;
                }
                String matched = matchTarget(targets, pos);
                if (matched == null) {
                    continue;
                }
                int activated = ExtractLeverProgress.trigger(raid.id(), point.id(), matched);
                int total = targets.size();
                boolean done = ExtractLeverProgress.satisfied(
                        activated, total, levers.needAll(), levers.needCount());
                if (done) {
                    ExtractService.openLevers(raid.id(), point.id());
                    notify(raid, player, point, Component.translatable(KEY_DONE, pointName(point)));
                } else {
                    int need = levers.needAll() ? total
                            : (levers.needCount() <= 0 ? total : Math.min(levers.needCount(), total));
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

    /**
     * 一个可匹配的拉闸目标（B5 起统一「自带坐标」与「刷兵点位组」两种来源）。
     *
     * @param key      进度去重用的稳定键（自带坐标 = 点位名；点位组 = {@code 刷兵器名/点名}）
     * @param x        坐标 X
     * @param y        坐标 Y
     * @param z        坐标 Z
     * @param radius   水平匹配半径（0 = 只用默认容差）
     */
    public record LeverTarget(String key, double x, double y, double z, double radius) {
    }

    /** 撤离点自带的坐标列表（只取启用的点）。 */
    public static List<LeverTarget> ownTargets(ExtractRequirement.Levers levers) {
        List<LeverTarget> out = new ArrayList<>();
        if (levers == null) {
            return out;
        }
        for (ExtractRequirement.LeverPoint point : levers.points()) {
            if (point == null || !point.enabled() || point.name().isEmpty()) {
                continue;
            }
            out.add(new LeverTarget(point.name(), point.x(), point.y(), point.z(), point.radius()));
        }
        return out;
    }

    /** 组内全部点位（去重；组名也可直接写单个刷兵器名）。老配置的回落来源。 */
    public static List<LeverTarget> groupTargets(ServerLevel level, String group) {
        if (group == null || group.isBlank()) {
            return List.of();
        }
        SpawnerWorldStore store = SpawnerManager.world(level);
        Set<String> names = new LinkedHashSet<>();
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
                names.add(spawnerName + "/" + entry.getKey());
            }
        }
        List<LeverTarget> out = new ArrayList<>();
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
            out.add(new LeverTarget(key, point.x, point.y, point.z, point.radius));
        }
        return out;
    }

    /** 找出与方块坐标对齐的目标（最近者优先）。 */
    public static String matchTarget(List<LeverTarget> targets, BlockPos pos) {
        if (targets == null || targets.isEmpty() || pos == null) {
            return null;
        }
        String best = null;
        double bestDistance = Double.MAX_VALUE;
        double x = pos.getX() + 0.5D;
        double y = pos.getY() + 0.5D;
        double z = pos.getZ() + 0.5D;
        for (LeverTarget target : targets) {
            if (target == null) {
                continue;
            }
            double radius = Math.max(MATCH_RADIUS, target.radius());
            double dx = x - target.x();
            double dz = z - target.z();
            if (dx * dx + dz * dz > radius * radius || Math.abs(y - target.y()) > MATCH_Y) {
                continue;
            }
            double distance = dx * dx + dz * dz + (y - target.y()) * (y - target.y());
            if (distance < bestDistance) {
                bestDistance = distance;
                best = target.key();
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
