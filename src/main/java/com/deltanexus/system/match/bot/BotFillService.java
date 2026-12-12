package com.deltanexus.system.match.bot;

import com.deltanexus.system.DeltaNexus;
import com.deltanexus.system.compat.dfs.DfsOperativeBridge;
import com.deltanexus.system.match.core.MatchTeam;
import com.deltanexus.system.match.core.MatchWorldProvider;
import com.deltanexus.system.match.raid.RaidDefinition;
import com.deltanexus.system.match.raid.RaidMatchInstance;
import com.deltanexus.system.match.raid.SpawnAllocator;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 战局人机填充服务（B14-B，用户 m21880）。
 *
 * <p><b>做什么</b>：战局进入 {@code RUNNING} 的那一刻，把「空着的队伍」用 Delta Force Skills 的
 * 干员人机填满到 {@code team.max_size}。有真人的队伍<b>一个也不填</b>——这是用户 m21983 的原话
 * 「有真人的队不填人机，空的队填满人机，不同队之间敌对」。</p>
 *
 * <p><b>为什么人机不进 {@code MatchTeam}</b>：{@code RaidMatchInstance.assignTeams()} 每次都会
 * 「清理失效成员」——凡是不在 {@code playersView()} 里的成员一律从队伍里摘掉。人机没有
 * {@code MatchPlayerView}，塞进 {@code MatchTeam} 下一 tick 就会被踢出来，还会连带打乱
 * {@code TeamAllocator} 的「未满且人数最少」判断。所以人机的队伍归属只体现在
 * <b>阵营标记 UUID</b> 上，队伍容器里始终只有真人。</p>
 *
 * <p><b>阵营怎么分</b>（DFS 的判定机制，字节码实证见 {@code DfsOperativeBridge}）：
 * {@code TargetingUtil.areOperativeAllies} 里有一句「两个人机 {@code hostileTo()} 非空且相等 →
 * 算盟友」，{@code OperativeEntity.hostileAffiliation} 里也有一句「{@code hostileTo} 不等 →
 * 互相敌对」。所以给同一队的人机写同一个「由 {@code 战局 id + 队伍 id} 派生的 UUID」，
 * 同队就不互打、异队就互打，不需要动 DFS 的任何代码。</p>
 *
 * <p><b>为什么人机不会打自己队的真人</b>：不会——{@code OperativeEntity.hostileAffiliation} 对
 * 真人玩家（既不是 {@code Enemy} 也不是 {@code Mob}）末尾两项都不成立，{@code hostileTo} 也不等于
 * 玩家 UUID，所以人机<b>默认不主动攻击真人</b>，只有玩家先动手才进 200 tick 的报复窗口。
 * 这是 DFS 自己的平衡设计，本模组不去改它。</p>
 *
 * <p><b>生命周期</b>：{@link #fill} 在开局时调用一次；{@link #release} 在战局 ENDED 时必须调用，
 * 否则空维度里会越堆越多实体（B13-C 的格子是要复用的）。</p>
 *
 * <p><b>线程模型</b>：只在服务端主线程调用。</p>
 */
public final class BotFillService {

    /** 单场战局人机数量硬上限（防止管理员把 {@code max_teams × max_size} 配成天文数字）。 */
    public static final int MAX_TOTAL_BOTS = 64;

    /** 阵营标记 UUID 的命名空间前缀（进 {@code UUID.nameUUIDFromBytes}，改它会让老标记失效）。 */
    private static final String FACTION_PREFIX = "deltanexus:bot_faction/";

    /** 战局 id → 本局造出来的人机 UUID（ENDED 时按它清理）。 */
    private static final Map<String, List<UUID>> ACTIVE = new ConcurrentHashMap<>();

    private BotFillService() {
    }

    // ------------------------------------------------------------------
    // 开局填充
    // ------------------------------------------------------------------

    /**
     * 给一局战局填充人机。
     *
     * <p>调用点：{@code MatchEvents.onServerTick} 的 {@code RUNNING} 分支，<b>在真人统一传送之后</b>。
     * 之所以要排在传送后面：人机的出生点按队伍分配，而队伍在 {@code onPhaseChanged}
     * 里才分好；排在传送后面还能保证日志里「先真人后人机」的顺序，排查时好读。</p>
     *
     * @param raid   战局实例（null 直接返回 0）
     * @param server 服务端（null 直接返回 0）
     * @return 实际造出的人机数量（0 = 没开、没装 DFS、池子空、或全部失败）
     */
    public static int fill(@Nullable RaidMatchInstance raid, @Nullable MinecraftServer server) {
        if (raid == null || server == null) {
            return 0;
        }
        if (!raid.raid().botFillActive()) {
            return 0;
        }
        if (!DfsOperativeBridge.isLoaded()) {
            // 装开关但没装 DFS：静默跳过，只在第一次记一条日志。
            DeltaNexus.LOGGER.info("[DN][人机] 战局 {} 开了人机填充，但没装 Delta Force Skills，跳过",
                    raid.id());
            return 0;
        }
        List<BotPreset> pool = BotPresetConfig.resolvePool(raid.raid().botFill().pool());
        if (pool.isEmpty()) {
            DeltaNexus.LOGGER.warn("[DN][人机] 战局 {} 的人机预设池全部失效（或为空），跳过填充", raid.id());
            return 0;
        }

        RaidDefinition.TeamSettings team = raid.raid().team();
        int maxSize = team == null ? 4 : Math.max(1, team.maxSize());
        int maxTeams = team == null ? 4 : Math.max(1, team.maxTeams());

        ServerLevel level = resolveLevel(raid, server);
        if (level == null) {
            return 0;
        }

        Map<String, MatchTeam> teams = raid.teams();
        List<UUID> spawned = new ArrayList<>();
        int index = 0;
        for (int slot = 1; slot <= maxTeams && spawned.size() < MAX_TOTAL_BOTS; slot++) {
            String teamId = MatchTeam.normalizeId("team-" + slot);
            MatchTeam existing = teams.get(teamId);
            if (existing != null && !existing.isEmpty()) {
                // 用户 m21983：有真人的队不填人机。
                continue;
            }
            int need = Math.min(maxSize, MAX_TOTAL_BOTS - spawned.size());
            spawned.addAll(fillTeam(raid, level, pool, teamId, need, index));
            index += need;
        }

        if (spawned.isEmpty()) {
            DeltaNexus.LOGGER.info("[DN][人机] 战局 {} 没有空队需要填充（已有 {} 支队伍）",
                    raid.id(), teams.size());
            return 0;
        }
        ACTIVE.computeIfAbsent(raid.id(), key -> new ArrayList<>()).addAll(spawned);
        DeltaNexus.LOGGER.info("[DN][人机] 战局 {} 填充 {} 个人机（预设池 {} 项）",
                raid.id(), spawned.size(), pool.size());
        return spawned.size();
    }

    /**
     * 填满一支队伍。
     *
     * @param raid   战局
     * @param level  人机要生成到的世界（已按空维度格子解析好）
     * @param pool   预设池（非空）
     * @param teamId 队伍 id（决定阵营标记与出生点）
     * @param need   这一队要造几个（已按上限夹过）
     * @param index  全局序号起点（喂给 {@link SpawnAllocator} 错开出生点）
     * @return 造出来的实体 UUID 列表
     */
    private static List<UUID> fillTeam(RaidMatchInstance raid,
                                       ServerLevel level,
                                       List<BotPreset> pool,
                                       String teamId,
                                       int need,
                                       int index) {
        List<UUID> out = new ArrayList<>();
        UUID faction = factionOf(raid.id(), teamId);
        int totalWeight = BotPreset.totalWeight(pool);
        Random random = new Random(SpawnAllocator.mixSeed(raid.spawnSeed()) ^ teamId.hashCode());
        int remaining = need;
        int cursor = index;
        // 按权重反复抽预设，直到这一队填满。预设自带 count，所以抽一次可能造好几个。
        // 防御性上限：最多转 need * 2 圈，避免「所有预设 count 都算出 0」时死循环。
        for (int guard = 0; remaining > 0 && guard < need * 2 + 8; guard++) {
            BotPreset preset = draw(pool, totalWeight, random);
            if (preset == null) {
                break;
            }
            int batch = Math.min(Math.max(1, preset.count()), remaining);
            for (int i = 0; i < batch; i++) {
                RaidDefinition.SpawnPoint spawn = pickSpawn(raid, cursor + i, teamId);
                String characterId = resolveCharacter(preset, random);
                double[] mapped = MatchWorldProvider.forDefinition(raid.raid())
                        .mapSpawn(raid.raid(), spawn.x(), spawn.y(), spawn.z());
                Entity entity = DfsOperativeBridge.spawn(level, characterId,
                        mapped[0], mapped[1], mapped[2], spawn.yaw(),
                        null, faction);
                if (entity == null) {
                    continue;
                }
                DfsOperativeBridge.applyDifficulty(entity, difficultyOf(preset));
                out.add(entity.getUUID());
            }
            remaining -= batch;
            cursor += batch;
        }
        return out;
    }

    /**
     * 按权重抽一个预设。
     *
     * @param pool        预设池（非空）
     * @param totalWeight 权重和（&lt;= 0 时退化为均匀随机）
     * @param random      随机源（每队一个，种子确定 → 同一局同一队结果可复现）
     * @return 抽中的预设；池为空返回 null
     */
    @Nullable
    private static BotPreset draw(List<BotPreset> pool, int totalWeight, Random random) {
        if (pool.isEmpty()) {
            return null;
        }
        if (totalWeight <= 0) {
            return pool.get(random.nextInt(pool.size()));
        }
        int roll = random.nextInt(totalWeight);
        int accumulated = 0;
        for (BotPreset preset : pool) {
            accumulated += Math.max(1, preset.weight());
            if (roll < accumulated) {
                return preset;
            }
        }
        return pool.get(pool.size() - 1);
    }

    /**
     * 决定这一只人机用哪个干员。
     *
     * @param preset 预设
     * @param random 随机源
     * @return DFS 干员 id；返回 null 表示让 DFS 自己挑（{@link DfsOperativeBridge#spawn} 会跳过
     *         {@code setCharacter}，DFS 用默认干员）
     */
    @Nullable
    private static String resolveCharacter(BotPreset preset, Random random) {
        String configured = preset.characterId();
        if (configured != null && !configured.isBlank()) {
            // 解析不到就是配错了：交给 DFS 自己挑，别让整只人机消失。
            String resolved = DfsOperativeBridge.resolveCharacterId(configured);
            if (resolved != null) {
                return resolved;
            }
            DeltaNexus.LOGGER.warn("[DN][人机] 预设 {} 的干员 {} 在 DFS 里找不到，改由 DFS 自选",
                    preset.id(), configured);
        }
        List<String> supported = new ArrayList<>(DfsOperativeBridge.supportedCharacters());
        if (supported.isEmpty()) {
            return null;
        }
        return supported.get(random.nextInt(supported.size()));
    }

    /**
     * 把预设的难度倍率摊成「DFS 属性名 → 倍率」。
     *
     * @param preset 预设
     * @return 不可变映射（覆盖全部 {@link DfsOperativeBridge#scalableAttributes()}）
     */
    private static Map<String, Double> difficultyOf(BotPreset preset) {
        Map<String, Double> scales = new LinkedHashMap<>();
        for (String attribute : DfsOperativeBridge.scalableAttributes()) {
            scales.put(attribute, preset.scaleOf(attribute));
        }
        return Map.copyOf(scales);
    }

    /**
     * 取一个出生点（按队伍策略，与真人同一套分配器）。
     *
     * <p>不走 {@code raid.spawnFor(uuid)}：那个方法会把结果写进 {@code spawnPoints} 缓存，
     * 而缓存按玩家 UUID 记、还参与 {@code spawnAssignments()} 的快照——塞进去会让
     * 「真人出生点分布」这类诊断数据被几十个虚构 UUID 污染。</p>
     *
     * @param raid   战局
     * @param index  序号（决定错开到哪个点）
     * @param teamId 队伍 id
     * @return 出生点；定义里没有出生点列表时回落到 {@code spawn_x/y/z}
     */
    private static RaidDefinition.SpawnPoint pickSpawn(RaidMatchInstance raid, int index, String teamId) {
        RaidDefinition.SpawnPoint picked = SpawnAllocator.pick(raid.raid().spawns(), index,
                raid.spawnSeed(), raid.raid().spawnStrategy(), teamId);
        if (picked != null) {
            return picked;
        }
        return new RaidDefinition.SpawnPoint(raid.raid().spawnX(), raid.raid().spawnY(),
                raid.raid().spawnZ(), raid.raid().spawnYaw(), raid.raid().spawnPitch(), 1);
    }

    /**
     * 解析本局真正所在的世界，并把出生点平移到空维度格子里。
     *
     * <p>照抄 {@code MatchEvents.teleportToSpawn} 的两步：先按
     * {@link MatchWorldProvider#forDefinition} 取 provider（决定是不是走空维度），
     * 再 {@link MatchWorldProvider#level} + {@link MatchWorldProvider#mapSpawn}。
     * <b>不能用 {@code definition.dimension()} 查表</b>——B13-C 之后战局可能被复制到
     * 模组自带的空维度里，那里根本没有定义里写的那个维度。</p>
     */
    @Nullable
    private static ServerLevel resolveLevel(RaidMatchInstance raid, MinecraftServer server) {
        MatchWorldProvider provider = MatchWorldProvider.forDefinition(raid.raid());
        ServerLevel level = provider.level(server, raid.raid());
        if (level == null) {
            DeltaNexus.LOGGER.warn("[DN][人机] 战局 {} 解析不到世界，跳过人机填充", raid.id());
        }
        return level;
    }

    // ------------------------------------------------------------------
    // 回收
    // ------------------------------------------------------------------

    /**
     * 回收一局战局造出的全部人机。
     *
     * <p>必须在 ENDED 调用（与 {@code MatchWorldProvider.release} 同一段），否则：
     * 空维度多实例下格子会被下一局复用，上一局的人机会站在新一局里继续开枪。</p>
     *
     * @param raid   战局实例（null 直接返回）
     * @param server 服务端（null 时退化为「只清记账、不删实体」）
     * @return 实际删掉的实体数量
     */
    public static int release(@Nullable RaidMatchInstance raid, @Nullable MinecraftServer server) {
        if (raid == null) {
            return 0;
        }
        List<UUID> tracked = ACTIVE.remove(raid.id());
        if (tracked == null || tracked.isEmpty()) {
            return 0;
        }
        if (server == null) {
            return 0;
        }
        int removed = 0;
        for (UUID uuid : tracked) {
            Entity entity = findEntity(server, uuid);
            if (entity != null) {
                entity.discard();
                removed++;
            }
        }
        DeltaNexus.LOGGER.info("[DN][人机] 战局 {} 回收人机 {}/{}", raid.id(), removed, tracked.size());
        return removed;
    }

    /**
     * 跨维度找实体：{@link net.minecraft.server.MinecraftServer#getLevel} 只能按维度拿，
     * 而人机在哪个维度由 provider 决定，所以遍历全部已加载维度。
     *
     * @return 找到的实体；已被卸载/从未生成返回 null
     */
    @Nullable
    private static Entity findEntity(MinecraftServer server, UUID uuid) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(uuid);
            if (entity != null) {
                return entity;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /**
     * @param raidId 战局 id（可为 null）
     * @return 这一局当前活着的人机数量（0 = 没填或已回收）
     */
    public static int botCount(@Nullable String raidId) {
        if (raidId == null) {
            return 0;
        }
        List<UUID> tracked = ACTIVE.get(raidId);
        return tracked == null ? 0 : tracked.size();
    }

    /**
     * @param raidId 战局 id（可为 null）
     * @return 这一局的人机 UUID 快照（不可变）
     */
    public static List<UUID> activeBots(@Nullable String raidId) {
        if (raidId == null) {
            return List.of();
        }
        List<UUID> tracked = ACTIVE.get(raidId);
        return tracked == null ? List.of() : List.copyOf(tracked);
    }

    /**
     * 队伍 → 阵营标记 UUID。
     *
     * <p>同队同标记 → DFS 判为盟友不互打；异队异标记 → 互相敌对。
     * 标记只由「战局 id + 队伍 id」决定，所以同一局重开（{@code reset} 换种子）不会串味，
     * 不同战局之间也绝不撞（战局 id 是唯一的）。</p>
     *
     * @param raidId 战局 id（null/空白时用 {@code "_"} 兜底）
     * @param teamId 队伍 id（null/空白时用 {@code "_"} 兜底）
     * @return 恒定 UUID（同输入同输出）
     */
    public static UUID factionOf(@Nullable String raidId, @Nullable String teamId) {
        String raidKey = raidId == null || raidId.isBlank() ? "_" : raidId.trim();
        String teamKey = teamId == null || teamId.isBlank() ? "_" : teamId.trim();
        return UUID.nameUUIDFromBytes((FACTION_PREFIX + raidKey + "/" + teamKey)
                .getBytes(StandardCharsets.UTF_8));
    }

    /** 清空全部记账（只应被 GameTest 调用）。 */
    public static void clearForTests() {
        ACTIVE.clear();
    }
}
